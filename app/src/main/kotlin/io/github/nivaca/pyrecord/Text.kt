// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los textos de la ventana que se arman con datos: el formato ("96 kHz ·
 * 24 bits · estéreo · FLAC"), la entrada en uso, y los avisos de lo que
 * Android hace con el sonido, sacados del informe del grabador (Report).
 */
package io.github.nivaca.pyrecord

import android.content.Context
import android.media.AudioFormat
import android.media.MediaRecorder

/** A note under the meters: one SHORT line on the screen, the FULL sentence when touched; WARNING in amber. */
data class Note(val short: String, val full: String, val warning: Boolean)

object Text {
    /** "44.1 kHz" (or "44,1 kHz"). */
    fun rate(rate: Int, comma: Boolean): String {
        val k = if (rate % 1000 == 0) (rate / 1000).toString() else String.format(java.util.Locale.ROOT, "%.1f", rate / 1000.0)
        return (if (comma) k.replace('.', ',') else k) + " kHz"
    }

    fun depth(context: Context, bits: String): String = when (bits) {
        "16" -> context.getString(R.string.bits_16)
        "24" -> context.getString(R.string.bits_24)
        "32f" -> context.getString(R.string.bits_32f)
        else -> context.getString(R.string.bits_n, bits)
    }

    fun channels(context: Context, n: Int): String = when (n) {
        1 -> context.getString(R.string.mono)
        2 -> context.getString(R.string.stereo)
        else -> context.getString(R.string.channels_n, n)
    }

    /** "96 kHz · 24-bit · stereo". */
    fun format(context: Context, rate: Int, bits: String, channels: Int, comma: Boolean): String =
        rate(rate, comma) + " · " + depth(context, bits) + " · " + channels(context, channels)

    private fun comma(context: Context) = context.resources.configuration.locales[0].language == "es"

    /** "96 kHz · 24-bit · stereo · FLAC", the line under the meters. */
    fun line(context: Context, s: Settings): String =
        (if (s.preset.isNotEmpty()) preset(context, s.preset) + " · " else "") +
            format(context, s.rate, s.bits, s.channels, comma(context)) + " · " + s.format.uppercase()

    /** The name of the preset KEY ("" for none: "Custom"). */
    fun preset(context: Context, key: String): String = context.getString(when (key) {
        "hq_music" -> R.string.preset_hq_music
        "hq_voice" -> R.string.preset_hq_voice
        "music" -> R.string.preset_music
        "voice" -> R.string.preset_voice
        "lq_voice" -> R.string.preset_lq_voice
        else -> R.string.preset_custom
    })

    /** What the preset KEY sets, for the help under its list. */
    fun presetHelp(context: Context, key: String): String {
        val values = when (key) {
            "hq_music" -> R.string.preset_hq_music_help
            "hq_voice" -> R.string.preset_hq_voice_help
            "music" -> R.string.preset_music_help
            "voice" -> R.string.preset_voice_help
            "lq_voice" -> R.string.preset_lq_voice_help
            else -> return context.getString(R.string.preset_custom_help)
        }
        // los valores del preajuste, y qué pasa si se toca uno
        return context.getString(values) + " " + context.getString(R.string.preset_change)
    }

    /** "96 kHz · 24-bit · FLAC", for the notification. */
    fun short(context: Context, s: Settings): String =
        rate(s.rate, comma(context)) + " · " + depth(context, s.bits) + " · " + s.format.uppercase()

    /** "Phone microphone · unprocessed": the input really in use and the source. */
    fun input(context: Context, s: Settings, report: Report?): String {
        val device = report?.routed ?: Inputs.find(context, s.device)
        val name = device?.let { Inputs.label(context, it) } ?: context.getString(R.string.input_automatic)
        val source = when (report?.source) {
            null -> ""
            MediaRecorder.AudioSource.UNPROCESSED -> " · " + context.getString(R.string.source_unprocessed)
            else -> " · " + context.getString(R.string.source_voice)
        }
        return name + source
    }

    /** A note in its short form (SHORT) and its full one (FULL), both filled with ARGS. */
    fun note(context: Context, short: Int, full: Int, warning: Boolean, vararg args: Any): Note =
        Note(context.getString(short, *args), context.getString(full, *args), warning)

    /** What to tell about how Android records: each note, short and full, and whether it is a warning. */
    fun notes(context: Context, s: Settings, r: Recorder?): List<Note> {
        val out = mutableListOf<Note>()
        val report = r?.report
        if (r != null && r.error != null) out += Note(r.error!!, r.error!!, true)
        if (report == null) return out
        val c = comma(context)
        // Android cambia la frecuencia: eso ya es tocar el sonido
        if (report.deviceRate > 0 && report.deviceRate != s.rate) {
            out += note(context, R.string.note_resampled_short, R.string.note_resampled, true, rate(report.deviceRate, c), rate(s.rate, c))
        }
        // Más bits de los que da la entrada: no se pierde nada, pero conviene saberlo
        val deviceBits = when (report.deviceEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_8BIT -> 8
            else -> 0
        }
        if (deviceBits in 1 until s.pcm.depth && s.bits != "16") {
            out += note(context, R.string.note_padded_short, R.string.note_padded, false, deviceBits)
        }
        if (report.deviceChannels in 1 until s.channels) {
            out += note(context, R.string.note_channels_short, R.string.note_channels, true, report.deviceChannels)
        }
        // Dos canales idénticos: la entrada es mono, y el estéreo solo dobla el archivo
        if (r.sameChannels && s.channels == 2) out += note(context, R.string.note_same_channels_short, R.string.note_same_channels, false)
        if (report.effects.isNotEmpty()) {
            out += note(context, R.string.note_effects_short, R.string.note_effects, true, report.effects.joinToString(", "))
        }
        if (report.stuck.isNotEmpty()) {
            out += note(context, R.string.note_stuck_short, R.string.note_stuck, true, report.stuck.joinToString(", "))
        }
        if (report.turnedOff.isNotEmpty()) {
            out += note(context, R.string.note_turned_off_short, R.string.note_turned_off, false, report.turnedOff.joinToString(", "))
        }
        if (report.source != MediaRecorder.AudioSource.UNPROCESSED) {
            out += note(context, R.string.note_no_unprocessed_short, R.string.note_no_unprocessed, false)
        }
        if (report.routed != null && Inputs.lowQuality(report.routed)) {
            out += note(context, R.string.note_bluetooth_short, R.string.note_bluetooth, true)
        }
        if (report.silenced) out += note(context, R.string.note_silenced_short, R.string.note_silenced, true)
        if (r.lost > 0) {
            out += note(context, R.string.note_lost_short, R.string.note_lost, true, Names.duration(maxOf(1, r.lost / s.rate)))
        }
        return out
    }
}
