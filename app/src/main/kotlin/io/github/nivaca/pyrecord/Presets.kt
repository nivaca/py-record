// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los preajustes: cinco juegos de valores con nombre, para no tener que
 * elegir la frecuencia, la profundidad y los canales uno por uno. Todos
 * son FLAC, sin pérdida. Cada uno se ajusta a lo que la entrada admite de
 * verdad (Inputs.fit): “Música HQ” toma la frecuencia más alta de la
 * entrada, y una frecuencia que la entrada no tiene pasa a la más cercana.
 */
package io.github.nivaca.pyrecord

/** A preset: its KEY (stored in the settings) and the values it asks for. */
data class Preset(val key: String, val format: String, val rate: Int, val bits: String, val channels: Int) {
    /** S with this preset's values, before they are fitted to the input. */
    fun on(s: Settings): Settings = s.copy(format = format, rate = rate, bits = bits, channels = channels, preset = key)

    /** Whether S has the values this preset gives once fitted (FITTED is on(s) fitted to the input). */
    fun matches(s: Settings, fitted: Settings): Boolean =
        s.format == fitted.format && s.rate == fitted.rate && s.bits == fitted.bits && s.channels == fitted.channels
}

object Presets {
    val ALL = listOf(
        // la frecuencia más alta que tenga la entrada
        Preset("hq_music", "flac", 192000, "24", 2),
        Preset("hq_voice", "flac", 48000, "24", 1),
        // CD quality
        Preset("music", "flac", 44100, "16", 2),
        Preset("voice", "flac", 32000, "16", 1),
        // la más pequeña: solo para la voz
        Preset("lq_voice", "flac", 16000, "16", 1),
    )

    /** The preset whose key is KEY, or null. */
    fun find(key: String): Preset? = ALL.firstOrNull { it.key == key }
}
