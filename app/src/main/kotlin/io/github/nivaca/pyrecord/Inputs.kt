// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las entradas de sonido del teléfono que sirven para grabar música: el
 * micrófono del teléfono (a veces varios), un micrófono o una interfaz USB,
 * el de unos auriculares con cable, una entrada de línea, y también los
 * Bluetooth, aunque estos dan poca calidad. Lo que es del teléfono mismo
 * (la llamada, la radio, el eco) queda fuera.
 *
 * De cada una se ofrecen solo las frecuencias y los canales que dice
 * admitir: pedirle otra frecuencia haría que Android la convirtiera, y eso
 * ya es tocar el sonido. Si una entrada no dice nada, se ofrecen todos.
 */
package io.github.nivaca.pyrecord

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build

object Inputs {
    // Los tipos de entrada que pueden traer música, con el nombre que se muestra
    private val TYPES: Map<Int, Int> = buildMap {
        put(AudioDeviceInfo.TYPE_BUILTIN_MIC, R.string.input_builtin)
        put(AudioDeviceInfo.TYPE_USB_DEVICE, R.string.input_usb)
        put(AudioDeviceInfo.TYPE_USB_HEADSET, R.string.input_usb)
        put(AudioDeviceInfo.TYPE_USB_ACCESSORY, R.string.input_usb)
        put(AudioDeviceInfo.TYPE_WIRED_HEADSET, R.string.input_headset)
        put(AudioDeviceInfo.TYPE_LINE_ANALOG, R.string.input_line)
        put(AudioDeviceInfo.TYPE_LINE_DIGITAL, R.string.input_line)
        put(AudioDeviceInfo.TYPE_AUX_LINE, R.string.input_line)
        put(AudioDeviceInfo.TYPE_DOCK, R.string.input_dock)
        put(AudioDeviceInfo.TYPE_HDMI, R.string.input_hdmi)
        put(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, R.string.input_bluetooth)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) put(AudioDeviceInfo.TYPE_BLE_HEADSET, R.string.input_bluetooth)
    }

    // Encodings with more than 16 bits, which make 24-bit and float worth offering
    private val WIDE = setOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_24BIT_PACKED,
        AudioFormat.ENCODING_PCM_32BIT)

    /** The inputs that can record music, the phone's own first. */
    fun list(context: Context): List<AudioDeviceInfo> =
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter { it.type in TYPES }
            .sortedBy { if (it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) 0 else 1 }

    /** What names an input across plugging it out and in: its type, its name and its address. */
    fun key(d: AudioDeviceInfo): String = "${d.type}|${d.productName}|${d.address}"

    /** The input KEY names, if it is there now; null for the automatic choice or an input not plugged in. */
    fun find(context: Context, key: String): AudioDeviceInfo? =
        if (key.isEmpty()) null else list(context).firstOrNull { key(it) == key }

    /** The input whose capabilities count when none is chosen: the phone's microphone. */
    fun reference(context: Context, key: String): AudioDeviceInfo? =
        find(context, key) ?: list(context).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

    /** "Phone microphone (bottom)", "USB: Scarlett 2i2". */
    fun label(context: Context, d: AudioDeviceInfo): String {
        val kind = context.getString(TYPES[d.type] ?: R.string.input_other)
        val name = d.productName?.toString()?.trim().orEmpty()
        return when {
            d.type == AudioDeviceInfo.TYPE_BUILTIN_MIC ->
                if (d.address.isNullOrEmpty()) kind else "$kind (${d.address})"
            // (el nombre del producto de lo interno suele ser el del teléfono: no dice nada)
            name.isNotEmpty() && name != Build.MODEL -> "$kind: $name"
            else -> kind
        }
    }

    /** Whether a Bluetooth input, which gives phone-call quality at most. */
    fun lowQuality(d: AudioDeviceInfo): Boolean = TYPES[d.type] == R.string.input_bluetooth

    /** The sample rates D says it takes, among Settings.RATES (all of them if it says nothing). */
    fun rates(d: AudioDeviceInfo?): List<Int> {
        val own = d?.sampleRates?.toSet().orEmpty()
        val r = Settings.RATES.filter { own.isEmpty() || it in own }
        return r.ifEmpty { listOf(Settings.RATES.first { it == 48000 }) }
    }

    /** The channel counts D says it takes, among Settings.CHANNELS. */
    fun channels(d: AudioDeviceInfo?): List<Int> {
        val own = d?.channelCounts?.toSet().orEmpty()
        val c = Settings.CHANNELS.filter { own.isEmpty() || it in own || (it == 2 && own.any { n -> n > 2 }) }
        return c.ifEmpty { listOf(1) }
    }

    /** The depths this Android can record: 24-bit packed from Android 12 on; float and 16-bit always. */
    fun depths(): List<String> = Settings.DEPTHS.filter { it != "24" || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }

    /** Whether D says it gives more than 16 bits (null: it does not say). */
    fun wide(d: AudioDeviceInfo?): Boolean? {
        val e = d?.encodings?.toSet().orEmpty()
        if (e.isEmpty()) return null
        return e.any { it in WIDE }
    }

    /** S made to fit the input it names (or the phone's microphone): the nearest rate, depth and channels that
     * input and this Android can record. */
    fun fit(context: Context, s: Settings): Settings {
        val d = reference(context, s.device)
        val rates = rates(d)
        // (la frecuencia más alta que no pase de la elegida, o la más baja que haya)
        val rate = if (s.rate in rates) s.rate else rates.lastOrNull { it <= s.rate } ?: rates.first()
        val chans = channels(d)
        val channels = if (s.channels in chans) s.channels else chans.max()
        val depths = depths().filter { s.format != "flac" || it != "32f" }
        val bits = if (s.bits in depths) s.bits else if ("24" in depths) "24" else "16"
        return s.copy(rate = rate, channels = channels, bits = bits).validated()
    }

    /** The settings for the very first start: the highest rate the phone's microphone takes, 24 bits (where
     * Android can), stereo if it can, WAV. */
    fun firstSettings(context: Context): Settings {
        val d = reference(context, "")
        val rates = rates(d)
        return fit(context, Settings(rate = rates.max(), bits = "24", channels = channels(d).max()))
    }
}
