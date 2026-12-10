// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Adónde escriben WavWriter y FlacWriter: un archivo que crece por el final
 * y cuya cabecera se reescribe en su sitio cada pocos segundos. En el
 * teléfono es el descriptor que da el MediaStore; en las pruebas, un archivo
 * temporal. Así el mismo código escribe los dos.
 */
package io.github.nivaca.pyrecord

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A file that grows at its end, whose first bytes are written again in place, and that can be read back. */
interface Sink {
    /** Its length in bytes. */
    val size: Long
    fun append(b: ByteBuffer)
    fun writeAt(position: Long, b: ByteBuffer)
    /** Reads into B from POSITION until B is full or the file ends; the bytes read. */
    fun readAt(position: Long, b: ByteBuffer): Int
    fun truncate(size: Long)
    /** Puts what was written on the storage itself, not only in the system's cache. */
    fun flush()
}

/** A Sink on file channels: WRITE for writing and READ for reading (the same one, if it can do both). */
class ChannelSink(private val write: FileChannel, private val read: FileChannel = write) : Sink {
    // Se lleva la cuenta del final: append escribe siempre en su sitio, sin depender de la posición del canal
    private var end = write.size()

    override val size: Long get() = end

    // (writeAt mueve el final si escribe más allá)
    override fun append(b: ByteBuffer) = writeAt(end, b)

    override fun writeAt(position: Long, b: ByteBuffer) {
        var p = position
        while (b.hasRemaining()) {
            val n = write.write(b, p)
            if (n < 0) throw IOException("write failed")
            p += n
        }
        if (p > end) end = p
    }

    override fun readAt(position: Long, b: ByteBuffer): Int {
        var p = position
        var total = 0
        while (b.hasRemaining()) {
            val n = read.read(b, p)
            if (n <= 0) break
            p += n
            total += n
        }
        return total
    }

    override fun truncate(size: Long) {
        write.truncate(size)
        end = size
    }

    override fun flush() = write.force(false)
}
