// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La configuración de py-record: el formato del archivo (WAV o FLAC), la
 * frecuencia de muestreo, la profundidad, los canales, la entrada elegida y
 * si la pantalla se queda encendida mientras graba. Si los valores vienen
 * de un preajuste (Presets.kt), su clave se guarda también, para mostrarla.
 *
 * Se guarda en las preferencias de la app como JSON (Store.kt). Al leerla,
 * un valor que falte o no sirva vuelve al de fábrica, sin error. Qué
 * valores admite de verdad cada entrada lo dice Inputs.kt, en el teléfono.
 */
package io.github.nivaca.pyrecord

data class Settings(
    val format: String = "wav",
    val rate: Int = 48000,
    val bits: String = "24",
    val channels: Int = 2,
    // "" is the automatic choice; otherwise Inputs.key() of the chosen input
    val device: String = "",
    val keepScreenOn: Boolean = true,
    // los medidores solo mientras se graba: antes, el micrófono queda cerrado
    val metersOnlyRecording: Boolean = true,
    // stop only with a long press, so that a stray touch does not end a take
    val holdToStop: Boolean = false,
    // the preset the values came from ("" when chosen by hand)
    val preset: String = "",
) {
    companion object {
        val FORMATS = listOf("wav", "flac")
        // Las frecuencias que se ofrecen, si la entrada las admite
        // (las bajas, para la voz; muchas entradas no las admiten y no se ofrecen)
        val RATES = listOf(16000, 22050, 32000, 44100, 48000, 88200, 96000, 176400, 192000)
        // 16-bit and 24-bit integers, and 32-bit float (WAV only)
        val DEPTHS = listOf("16", "24", "32f")
        val CHANNELS = listOf(1, 2)
    }

    /** Una copia en la que cada valor que no sirve vuelve al de fábrica. */
    fun validated(): Settings {
        val good = Settings()
        val f = if (format in FORMATS) format else good.format
        var b = if (bits in DEPTHS) bits else good.bits
        // FLAC solo guarda enteros: la coma flotante pasa a 24 bits
        if (f == "flac" && b == "32f") b = "24"
        return Settings(
            format = f,
            rate = if (rate in RATES) rate else good.rate,
            bits = b,
            channels = if (channels in CHANNELS) channels else good.channels,
            device = device,
            keepScreenOn = keepScreenOn,
            metersOnlyRecording = metersOnlyRecording,
            holdToStop = holdToStop,
            preset = if (Presets.find(preset) != null) preset else "",
        )
    }

    /** The sample format of the recording. */
    val pcm: Pcm get() = Pcm(rate, bits, channels)

    /** The file's extension, without the dot. */
    val extension: String get() = format

    /** The MIME type of the file, as the MediaStore knows it. */
    val mime: String get() = if (format == "flac") "audio/flac" else "audio/x-wav"
}

/** A sample format: RATE frames a second, BITS ("16", "24" or "32f") per sample, CHANNELS samples a frame. */
data class Pcm(val rate: Int, val bits: String, val channels: Int) {
    /** Bytes per sample, as Android gives them and WAV stores them (little-endian, 24-bit packed). */
    val bytes: Int get() = when (bits) { "16" -> 2; "24" -> 3; else -> 4 }
    val float: Boolean get() = bits == "32f"
    val frameBytes: Int get() = bytes * channels
    /** Bits per sample as a number (32 for float). */
    val depth: Int get() = bytes * 8
    val bytesPerSecond: Long get() = rate.toLong() * frameBytes
}
