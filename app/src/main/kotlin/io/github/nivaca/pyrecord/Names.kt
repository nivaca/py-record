// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los nombres y los textos que no dependen de Android: el nombre de cada
 * grabación (su fecha y hora), los datos que se escriben dentro del archivo,
 * y los tiempos y tamaños como se muestran en la ventana.
 */
package io.github.nivaca.pyrecord

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Names {
    private val FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss", Locale.ROOT)
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)

    /** "2026-12-09 18-42-05", the name of a recording started at TIME (without its extension). */
    fun base(time: LocalDateTime): String = FILE.format(time)

    /** "96000 Hz, 24-bit, stereo": the format as written inside the file (in English, like the tags). */
    fun technical(pcm: Pcm): String {
        val depth = if (pcm.float) "32-bit float" else "${pcm.depth}-bit"
        val channels = when (pcm.channels) { 1 -> "mono"; 2 -> "stereo"; else -> "${pcm.channels} channels" }
        return "${pcm.rate} Hz, $depth, $channels"
    }

    /** The tags of a recording: its title, date, the program, and a comment with the format and the input. */
    fun tags(title: String, time: LocalDateTime, pcm: Pcm, input: String, version: String): Map<String, String> {
        val comment = technical(pcm) + (if (input.isNotEmpty()) "; input: $input" else "") +
            "; no effects, no gain, no compression"
        return linkedMapOf("title" to title, "date" to ISO.format(time), "software" to "py-record $version",
            "comment" to comment)
    }

    /** The tags as a WAV LIST/INFO chunk has them. */
    fun info(tags: Map<String, String>): List<Pair<String, String>> = listOf(
        "INAM" to (tags["title"] ?: ""), "ICRD" to (tags["date"] ?: ""), "ISFT" to (tags["software"] ?: ""),
        "ICMT" to (tags["comment"] ?: ""))

    /** The tags as FLAC's Vorbis comments have them. */
    fun vorbis(tags: Map<String, String>): List<Pair<String, String>> = listOf(
        "TITLE" to (tags["title"] ?: ""), "DATE" to (tags["date"] ?: ""), "ENCODER" to (tags["software"] ?: ""),
        "COMMENT" to (tags["comment"] ?: ""))

    /** "0:05", "12:34" or "1:02:03" for SECONDS. */
    fun duration(seconds: Long): String {
        val h = seconds / 3600
        val m = seconds / 60 % 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** "512 kB", "45.2 MB", "1.3 GB"; with a decimal comma if COMMA. */
    fun size(bytes: Long, comma: Boolean = false): String {
        val text = when {
            bytes < 1_000_000 -> String.format(Locale.ROOT, "%d kB", (bytes + 999) / 1000)
            bytes < 1_000_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1e6)
            else -> String.format(Locale.ROOT, "%.2f GB", bytes / 1e9)
        }
        return if (comma) text.replace('.', ',') else text
    }

    /** NAME made fit for a file: no slashes or other characters the storage refuses, no spaces at the ends, and
     * the extension EXT (".wav" or ".flac") kept or added; null if nothing is left. */
    fun cleanFileName(name: String, ext: String): String? {
        var n = name.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trim()
        if (n.endsWith(ext, ignoreCase = true)) n = n.dropLast(ext.length).trim()
        // (un nombre que empieza con punto quedaría oculto)
        n = n.trimStart('.')
        return if (n.isEmpty()) null else n + ext
    }
}
