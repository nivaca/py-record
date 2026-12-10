// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * El grabador de toda la app, uno solo: la ventana lo pone a escuchar (solo
 * los medidores) o a grabar, lo pausa y lo para; el servicio (RecordService)
 * lo mantiene vivo mientras graba, aunque la ventana se cierre o la pantalla
 * se apague. La ventana es solo una vista de lo que pasa aquí.
 */
package io.github.nivaca.pyrecord

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.LocalDateTime

object Engine {
    @Volatile var recorder: Recorder? = null
        private set
    /** The file being written, if recording. */
    @Volatile var output: Output? = null
        private set
    /** What the window should say once, after a recording stops (a string), or null. */
    @Volatile var message: String? = null
    // the name of the file the last "Saved:" names, while its line is shown
    @Volatile var savedName: String? = null
    // The window, to be told when the recording starts or stops elsewhere (the notification, an error)
    var listener: (() -> Unit)? = null

    val recording: Boolean get() = output != null
    val paused: Boolean get() = recorder?.paused == true

    /** The version of the app, for the files' tags. */
    private fun version(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    /** Starts the meters with S, if nothing runs; throws if the input does not open. */
    fun monitor(context: Context, s: Settings) {
        if (recorder != null) return
        val r = Recorder(context.applicationContext, s, Inputs.find(context, s.device), null)
        r.start()
        recorder = r
    }

    /** Stops the meters, if they run without recording. */
    fun stopMonitor() {
        if (recording) return
        val r = recorder ?: return
        recorder = null
        r.stop()
    }

    /** Starts recording with S into a new file, and the service that keeps it going; throws if it cannot. */
    fun record(context: Context, s: Settings) {
        if (recording) return
        stopMonitor()
        val app = context.applicationContext
        val device = Inputs.find(app, s.device)
        val now = LocalDateTime.now()
        val base = Names.base(now)
        val out = Library.create(app, base + "." + s.extension, s.mime)
        val pcm = s.pcm
        val input = device?.let { Inputs.label(app, it) } ?: app.getString(R.string.input_automatic)
        val tags = Names.tags(base, now, pcm, input, version(app))
        val r: Recorder
        try {
            val encoder = if (s.format == "flac") FlacEncoder(FlacWriter(out.sink, pcm, Names.vorbis(tags)), pcm)
            else WavEncoder(WavWriter(out.sink, pcm, Names.info(tags)))
            r = Recorder(app, s, device, encoder)
            r.start()
        } catch (e: Exception) {
            out.close()
            Library.discard(app, out.uri)
            throw e
        }
        recorder = r
        output = out
        app.startForegroundService(Intent(app, RecordService::class.java))
        listener?.invoke()
    }

    fun pause(context: Context, on: Boolean) {
        val r = recorder ?: return
        if (!recording) return
        r.paused = on
        RecordService.refresh(context.applicationContext)
        listener?.invoke()
    }

    /** Stops the recording, finishes the file and shows it; MESSAGE says why, if it was not the person. */
    fun stop(context: Context, reason: String? = null) {
        val out = output ?: return
        val r = recorder ?: return
        output = null
        recorder = null
        val app = context.applicationContext
        r.stop()
        out.close()
        val err = reason ?: r.error
        if (r.frames == 0L) {
            // Nada grabado: el archivo vacío no se guarda
            Library.discard(app, out.uri)
            message = err ?: app.getString(R.string.nothing_recorded)
        } else {
            Library.publish(app, out.uri)
            val saved = app.getString(R.string.saved, out.name)
            savedName = out.name
            message = if (err != null) "$err\n$saved" else saved
        }
        app.stopService(Intent(app, RecordService::class.java))
        listener?.invoke()
    }

    /** The URI of the file being written, if any (recover() leaves it alone). */
    val writing: Uri? get() = output?.uri
}
