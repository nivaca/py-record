// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La grabación misma: abre la entrada con AudioRecord y la lee en un hilo de
 * prioridad de audio; otro hilo escribe el archivo, para que una tarjeta
 * lenta no haga perder muestras.
 *
 * Nada toca el sonido. La fuente es UNPROCESSED, la que Android define sin
 * ningún procesamiento, si el teléfono la tiene; si no, VOICE_RECOGNITION,
 * que según las reglas de Android no lleva control automático de ganancia.
 * En las dos se apagan el control automático de ganancia, la supresión de
 * ruido y la cancelación de eco, si el teléfono los hubiera puesto. Y no hay
 * ganancia digital, ni normalización, ni limitador, ni compresión: las
 * muestras van al archivo como llegan.
 *
 * Después de arrancar, se le pregunta a Android cómo graba de verdad (el
 * formato del dispositivo frente al pedido, los efectos activos, si silenció
 * la entrada), y la ventana lo dice. Sin archivo, el mismo grabador sirve
 * solo para los medidores, antes de grabar.
 */
package io.github.nivaca.pyrecord

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.LinkedBlockingQueue

/** What the recording writes into: a WAV or FLAC writer behind one face. */
interface Encoder {
    /** Frames received so far. */
    val frames: Long
    fun write(b: ByteBuffer)
    fun update()
    fun finish()
}

class WavEncoder(private val w: WavWriter) : Encoder {
    override val frames: Long get() = w.frames
    override fun write(b: ByteBuffer) = w.write(b)
    override fun update() = w.update()
    override fun finish() = w.finish()
}

class FlacEncoder(private val w: FlacWriter, private val pcm: Pcm) : Encoder {
    private var ints = IntArray(0)
    override val frames: Long get() = w.frames
    override fun write(b: ByteBuffer) {
        val n = b.remaining() / pcm.bytes
        if (ints.size < n) ints = IntArray(n)
        w.write(ints, Samples.toInts(b, pcm, ints))
    }
    override fun update() = w.update()
    override fun finish() = w.finish()
}

/** How Android really records, as it says once the recording runs. */
data class Report(
    val source: Int,                       // MediaRecorder.AudioSource used
    val routed: AudioDeviceInfo?,
    val deviceRate: Int = 0,               // what the input itself runs at (0: not known)
    val deviceEncoding: Int = 0,
    val deviceChannels: Int = 0,
    val effects: List<String> = emptyList(),  // effects Android says are on
    val turnedOff: List<String> = emptyList(), // effects that were on and that this app turned off
    val stuck: List<String> = emptyList(),    // effects that would not turn off
    val silenced: Boolean = false,
)

class Recorder(
    private val context: Context,
    val settings: Settings,
    private val device: AudioDeviceInfo?,
    // null: only the meters, no file
    val encoder: Encoder?,
) {
    companion object {
        // Cada lectura, unos 20 ms; el búfer de Android, medio segundo
        private const val READ_MS = 20
        private const val BUFFER_MS = 500
        // la espera antes del segundo intento de abrir la entrada
        private const val RETRY_MS = 300L
        // Cuántos trozos pueden esperar al escritor: unos 20 s
        private const val MAX_WAITING = 1000
        // La cabecera se pone al día cada 2 s
        private const val UPDATE_MS = 2000L

        /** Whether this phone has the UNPROCESSED source. */
        fun unprocessed(context: Context): Boolean =
            context.getSystemService(AudioManager::class.java)
                .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    }

    val pcm = settings.pcm
    private val chunk = maxOf(1, pcm.rate * READ_MS / 1000) * pcm.frameBytes
    private lateinit var record: AudioRecord
    private val effects = mutableListOf<AudioEffect>()
    private var turnedOff = listOf<String>()
    private var stuck = listOf<String>()
    private var source = MediaRecorder.AudioSource.UNPROCESSED

    // Los trozos libres y los que esperan al escritor (un trozo vacío marca el final)
    private val free = ArrayBlockingQueue<ByteBuffer>(MAX_WAITING + 1)
    private val waiting = LinkedBlockingQueue<ByteBuffer>()
    private val end = ByteBuffer.allocate(0)
    private var made = 0

    @Volatile private var running = false
    @Volatile var paused = false
    /** Why the recording broke off, if it did. */
    @Volatile var error: String? = null
        private set
    /** Frames lost because the storage could not keep up. */
    @Volatile var lost = 0L
        private set
    @Volatile var report: Report? = null
        private set
    /** Frames written into the file. */
    @Volatile var frames = 0L
        private set

    /** True once the two channels were the same for a few seconds of sound: the input is mono. */
    @Volatile var sameChannels = false
        private set
    // Cuadros leídos, y cuadros con sonido en que los canales fueron iguales
    private var read = 0L
    private var same = 0L
    // Un solo bloque distinto basta: es estéreo de verdad
    private var differ = false

    private val peaks = FloatArray(pcm.channels)
    private val clips = BooleanArray(pcm.channels)
    private var reader: Thread? = null
    private var writer: Thread? = null

    /** Compares the channels of a block just read. The first quarter second is left out: some phones (the
     * Moto g55) differ there by one step, while the input settles, and are identical after. */
    private fun compare(block: ByteBuffer) {
        val frames = block.remaining() / pcm.frameBytes
        read += frames
        if (differ || pcm.channels != 2 || read <= pcm.rate / 4) return
        when (Samples.sameChannels(block, pcm)) {
            false -> { differ = true; sameChannels = false }
            true -> { same += frames; if (same >= 3L * pcm.rate) sameChannels = true }
            null -> {}
        }
    }

    /** The loudest level of each channel since the last call (0 to 1), and whether any clipped. */
    fun takeLevels(): Pair<FloatArray, BooleanArray> = synchronized(peaks) {
        val p = peaks.copyOf()
        val c = clips.copyOf()
        peaks.fill(0f)
        clips.fill(false)
        p to c
    }

    /** Opens the input and starts reading; throws if Android refuses this format or input. */
    fun start() {
        try {
            open()
        } catch (e: Exception) {
            // Android a veces niega el micrófono un instante (justo después de instalar, al arrancar):
            // un segundo intento, antes de rendirse
            Thread.sleep(RETRY_MS)
            open()
        }
        repeat(32) { free.offer(newChunk()) }
        running = true
        reader = Thread({ read() }, "py-record reader").apply { start() }
        if (encoder != null) writer = Thread({ write() }, "py-record writer").apply { start() }
    }

    /** The input opened and started, or an exception (with nothing left open). */
    @SuppressLint("MissingPermission")         // (la ventana pide el permiso antes)
    private fun open() {
        source = if (unprocessed(context)) MediaRecorder.AudioSource.UNPROCESSED
        else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val encoding = when (settings.bits) {
            "16" -> AudioFormat.ENCODING_PCM_16BIT
            "24" -> AudioFormat.ENCODING_PCM_24BIT_PACKED
            else -> AudioFormat.ENCODING_PCM_FLOAT
        }
        val mask = if (pcm.channels == 1) AudioFormat.CHANNEL_IN_MONO else AudioFormat.CHANNEL_IN_STEREO
        val min = AudioRecord.getMinBufferSize(pcm.rate, mask, encoding)
        if (min <= 0) throw IllegalStateException(context.getString(R.string.format_refused))
        val size = maxOf(min * 2, (pcm.rate * BUFFER_MS / 1000) * pcm.frameBytes)
        record = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(pcm.rate)
                .setChannelMask(mask).build())
            .setBufferSizeInBytes(size)
            .build()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException(context.getString(R.string.format_refused))
        }
        device?.let { record.setPreferredDevice(it) }
        effectsOff()
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            release()
            throw IllegalStateException(context.getString(R.string.input_busy))
        }
    }

    private fun newChunk(): ByteBuffer {
        made++
        return ByteBuffer.allocateDirect(chunk).order(ByteOrder.LITTLE_ENDIAN)
    }

    /** Turns off the automatic gain, the noise suppressor and the echo canceller on this recording's session,
     * should the phone have put any of them there. */
    private fun effectsOff() {
        val session = record.audioSessionId
        val off = mutableListOf<String>()
        val on = mutableListOf<String>()
        fun handle(name: String, make: () -> AudioEffect?) {
            val e = try { make() } catch (_: Exception) { null } ?: return
            effects += e
            try {
                val was = e.enabled
                e.enabled = false
                if (e.enabled) on += name else if (was) off += name
            } catch (_: Exception) {
                on += name
            }
        }
        if (AutomaticGainControl.isAvailable()) handle(context.getString(R.string.effect_agc)) { AutomaticGainControl.create(session) }
        if (NoiseSuppressor.isAvailable()) handle(context.getString(R.string.effect_ns)) { NoiseSuppressor.create(session) }
        if (AcousticEchoCanceler.isAvailable()) handle(context.getString(R.string.effect_aec)) { AcousticEchoCanceler.create(session) }
        turnedOff = off
        stuck = on
    }

    /** What Android says about this recording now. */
    private fun ask(): Report {
        val config = record.activeRecordingConfiguration
        val format = config?.format
        val found = mutableListOf<String>()
        if (config != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Los efectos de la entrada misma y los de esta grabación
            for (d in config.effects + config.clientEffects) found += d.name
        }
        return Report(
            source = source,
            routed = record.routedDevice,
            deviceRate = format?.sampleRate ?: 0,
            deviceEncoding = format?.encoding ?: 0,
            deviceChannels = format?.channelCount ?: 0,
            effects = found.distinct(),
            turnedOff = turnedOff,
            stuck = stuck,
            silenced = config?.isClientSilenced ?: false,
        )
    }

    private fun read() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val spare = newChunk()
        var nextAsk = SystemClock.elapsedRealtime() + 300
        while (running) {
            // Un trozo libre; si se acabaron (la tarjeta va lenta), se hace otro, hasta el tope
            var b = free.poll()
            if (b == null && encoder != null && made < MAX_WAITING) b = newChunk()
            val into = b ?: spare
            into.clear()
            val n = record.read(into, chunk, AudioRecord.READ_BLOCKING)
            if (n < 0) {
                error = context.getString(R.string.read_failed, n)
                running = false
                b?.let { free.offer(it) }
                break
            }
            into.position(0).limit(n - n % pcm.frameBytes)
            synchronized(peaks) { Samples.measure(into, pcm, peaks, clips) }
            compare(into)
            if (encoder != null && !paused) {
                if (b != null) waiting.put(b) else lost += n / pcm.frameBytes
            } else if (b != null) {
                free.offer(b)
            }
            // Lo que dice Android, poco después de arrancar y luego cada segundo (puede silenciar la entrada)
            val now = SystemClock.elapsedRealtime()
            if (now >= nextAsk) {
                report = ask()
                nextAsk = now + 1000
            }
        }
        waiting.put(end)
    }

    private fun write() {
        val e = encoder ?: return
        var nextUpdate = SystemClock.elapsedRealtime() + UPDATE_MS
        while (true) {
            val b = waiting.take()
            if (b === end) break
            if (error == null) {
                try {
                    e.write(b)
                    frames = e.frames
                    val now = SystemClock.elapsedRealtime()
                    if (now >= nextUpdate) {
                        e.update()
                        nextUpdate = now + UPDATE_MS
                    }
                } catch (x: Exception) {
                    // (sobre todo, la memoria llena)
                    error = context.getString(R.string.write_failed, x.message ?: x.javaClass.simpleName)
                    running = false
                }
            }
            free.offer(b)
        }
    }

    /** Stops reading, writes what is left and closes the file's header; the input is let go. */
    fun stop() {
        running = false
        try { record.stop() } catch (_: IllegalStateException) {}
        reader?.join()
        writer?.join()
        try {
            encoder?.finish()
            frames = encoder?.frames ?: 0
        } catch (x: Exception) {
            if (error == null) error = context.getString(R.string.write_failed, x.message ?: x.javaClass.simpleName)
        }
        release()
    }

    private fun release() {
        for (e in effects) try { e.release() } catch (_: Exception) {}
        effects.clear()
        record.release()
    }
}
