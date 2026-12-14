// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los archivos WAV: las muestras tal como las da Android, byte por byte, sin
 * tocarlas, detrás de una cabecera RIFF. Enteros de 16 y 24 bits (formato 1,
 * PCM) o coma flotante de 32 bits (formato 3, con su bloque “fact”), y los
 * datos de la grabación en un bloque LIST/INFO (título, fecha, programa,
 * comentario).
 *
 * La cabecera se reescribe cada pocos segundos mientras graba: si la app o
 * el teléfono se caen, el archivo se lee hasta ahí. Y repair() arregla, al
 * abrir la app otra vez, uno que quedó a medias.
 *
 * Un WAV no puede pasar de 4 GB (sus tamaños son de 32 bits). Por eso la
 * cabecera reserva desde el principio un bloque JUNK de 28 bytes, que se
 * vuelve “ds64” si la grabación pasa de ese tamaño: el archivo pasa a ser
 * RF64 (EBU Tech 3306), con los tamaños en 64 bits.
 */
package io.github.nivaca.pyrecord

import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavWriter(
    private val out: Sink,
    private val pcm: Pcm,
    info: List<Pair<String, String>> = emptyList(),
    // The most a 32-bit size can hold; the tests lower it to try RF64 without writing 4 GB
    private val limit: Long = Wav.LIMIT,
) {
    private val layout: Wav.Layout
    /** Bytes of samples written so far. */
    var dataBytes = 0L
        private set

    init {
        require(out.size == 0L) { "the file is not empty" }
        val (header, l) = Wav.header(pcm, info)
        out.append(header)
        layout = l
    }

    /** The frames written so far. */
    val frames: Long get() = dataBytes / pcm.frameBytes

    /** Appends the samples in B (whole frames, as Android gives them). */
    fun write(b: ByteBuffer) {
        dataBytes += b.remaining()
        out.append(b)
    }

    /** Puts the sizes so far in the header, so that the file can be read up to here. */
    fun update() {
        Wav.writeSizes(out, layout, dataBytes, pcm.frameBytes, limit)
        out.flush()
    }

    /** The last header, and the pad byte that RIFF asks for after a data chunk of odd length. */
    fun finish() {
        if (dataBytes % 2 == 1L) out.append(ByteBuffer.wrap(byteArrayOf(0)))
        update()
    }
}

object Wav {
    const val LIMIT = 0xFFFFFFFFL
    // Where the JUNK (or ds64) chunk is, right after "RIFF size WAVE"
    private const val JUNK_AT = 12L
    private const val DS64_BODY = 28

    /** Where the sizes go: the start of the samples, and the fact chunk's count (-1 if there is none). */
    data class Layout(val dataStart: Long, val factAt: Long)

    /** What read() finds: the layout, the bytes of a frame, and the format (rate, bits a sample, channels, and
     * whether the samples are floats). */
    data class Found(val layout: Layout, val frame: Int, val rate: Int, val bits: Int, val channels: Int,
                     val float: Boolean)

    private fun le(n: Int): ByteBuffer = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    private fun ByteBuffer.id(s: String): ByteBuffer = put(s.toByteArray(Charsets.US_ASCII))

    // (flip() da un Buffer en la API de Android; esto devuelve el ByteBuffer mismo)
    private fun ByteBuffer.done(): ByteBuffer { flip(); return this }

    /** The header of a new file for PCM, with INFO in a LIST chunk, and where its sizes go. */
    fun header(pcm: Pcm, info: List<Pair<String, String>>): Pair<ByteBuffer, Layout> {
        // Los textos del bloque INFO: cada uno con su NUL final y, si hace falta, un byte más para quedar par
        val items = info.filter { it.second.isNotEmpty() }.map { (id, text) ->
            val bytes = text.toByteArray(Charsets.UTF_8) + 0.toByte()
            id to bytes
        }
        val listBody = 4 + items.sumOf { 8 + it.second.size + it.second.size % 2 }
        val fmtBody = if (pcm.float) 18 else 16
        val size = 12 + (8 + DS64_BODY) + (8 + fmtBody) + (if (pcm.float) 12 else 0) +
            (if (items.isEmpty()) 0 else 8 + listBody) + 8
        val b = le(size)
        b.id("RIFF").putInt(0).id("WAVE")
        // Reserved for ds64, should the file pass 4 GB
        b.id("JUNK").putInt(DS64_BODY).put(ByteArray(DS64_BODY))
        b.id("fmt ").putInt(fmtBody)
        b.putShort((if (pcm.float) 3 else 1).toShort())
        b.putShort(pcm.channels.toShort())
        b.putInt(pcm.rate)
        b.putInt(pcm.rate * pcm.frameBytes)
        b.putShort(pcm.frameBytes.toShort())
        b.putShort(pcm.depth.toShort())
        // (formato 3: cbSize, y un bloque fact con el número de cuadros)
        var factAt = -1L
        if (pcm.float) {
            b.putShort(0)
            b.id("fact").putInt(4)
            factAt = b.position().toLong()
            b.putInt(0)
        }
        if (items.isNotEmpty()) {
            b.id("LIST").putInt(listBody).id("INFO")
            for ((id, bytes) in items) {
                b.id(id).putInt(bytes.size).put(bytes)
                if (bytes.size % 2 == 1) b.put(0)
            }
        }
        b.id("data").putInt(0)
        b.flip()
        return b to Layout(size.toLong(), factAt)
    }

    /** Writes in OUT the sizes for DATA bytes of samples (frames of FRAME bytes): as RIFF while the file fits
     * in 32-bit sizes (LIMIT), as RF64 once it does not. */
    fun writeSizes(out: Sink, layout: Layout, data: Long, frame: Int, limit: Long = LIMIT) {
        val total = layout.dataStart + data + data % 2
        val riff = total - 8
        val frames = data / frame
        if (riff <= limit) {
            out.writeAt(0, le(8).id("RIFF").putInt(riff.toInt()).done())
            out.writeAt(layout.dataStart - 4, le(4).putInt(data.toInt()).done())
            if (layout.factAt >= 0) out.writeAt(layout.factAt, le(4).putInt(frames.toInt()).done())
            return
        }
        // RF64: los tamaños de 32 bits quedan en -1 y los de verdad van en ds64
        out.writeAt(0, le(8).id("RF64").putInt(-1).done())
        val ds64 = le(8 + DS64_BODY).id("ds64").putInt(DS64_BODY)
            .putLong(riff).putLong(data).putLong(frames).putInt(0)
        out.writeAt(JUNK_AT, ds64.done())
        out.writeAt(layout.dataStart - 4, le(4).putInt(-1).done())
        if (layout.factAt >= 0) out.writeAt(layout.factAt, le(4).putInt(-1).done())
    }

    /** What a WAV file in IN says about itself: where its samples start, the length of a frame, where its fact
     * count is, its format; null if it is not a WAV this app can read. */
    fun read(input: Sink): Found? {
        val head = le(12)
        if (input.readAt(0, head) < 12) return null
        head.flip()
        val riff = ByteArray(4).also { head.get(it) }.toString(Charsets.US_ASCII)
        head.getInt()
        val wave = ByteArray(4).also { head.get(it) }.toString(Charsets.US_ASCII)
        if (riff !in listOf("RIFF", "RF64") || wave != "WAVE") return null
        // Se recorren los bloques hasta “data”, anotando el tamaño de cuadro (fmt) y el fact
        var pos = 12L
        var frame = 0
        var factAt = -1L
        var fmt: ByteBuffer? = null
        while (pos + 8 <= input.size) {
            val c = le(8)
            if (input.readAt(pos, c) < 8) return null
            c.flip()
            val id = ByteArray(4).also { c.get(it) }.toString(Charsets.US_ASCII)
            val size = c.getInt().toLong() and 0xFFFFFFFFL
            when (id) {
                "data" -> {
                    val f = fmt ?: return null
                    if (frame <= 0) return null
                    return Found(Layout(pos + 8, factAt), frame, f.getInt(4), f.getShort(14).toInt(),
                        f.getShort(2).toInt(), f.getShort(0).toInt() == 3)
                }
                "fmt " -> {
                    val f = le(16)
                    if (input.readAt(pos + 8, f) < 16) return null
                    frame = f.getShort(12).toInt()
                    fmt = f
                }
                "fact" -> factAt = pos + 8
            }
            pos += 8 + size + size % 2
        }
        return null
    }

    /** Mends a WAV cut short by a crash: whole frames only, and the sizes of what is really there. False if
     * IN is not such a WAV. */
    fun repair(input: Sink, limit: Long = LIMIT): Boolean {
        val (layout, frame) = read(input) ?: return false
        val data = (input.size - layout.dataStart).coerceAtLeast(0) / frame * frame
        input.truncate(layout.dataStart + data)
        if (data % 2 == 1L) input.append(ByteBuffer.wrap(byteArrayOf(0)))
        writeSizes(input, layout, data, frame, limit)
        input.flush()
        return true
    }
}
