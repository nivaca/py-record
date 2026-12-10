// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que se mide y se convierte de las muestras, sin cambiarlas: el pico de
 * cada canal para los medidores, si alguna llegó al tope (saturación), y el
 * paso de bytes a enteros que necesita el codificador FLAC. Lo que va al
 * archivo WAV no pasa por aquí: va tal como llega.
 */
package io.github.nivaca.pyrecord

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10

object Samples {
    /** The lowest level the meters show, in dBFS. */
    const val FLOOR_DB = -60f

    /** The sample at frame-byte offset AT of B, as an integer (16-bit or 24-bit). */
    private fun int(b: ByteBuffer, at: Int, bytes: Int): Int =
        if (bytes == 2) b.getShort(at).toInt()
        // 24-bit packed: three bytes, little-endian, the top one signed
        else (b.get(at).toInt() and 0xFF) or ((b.get(at + 1).toInt() and 0xFF) shl 8) or (b.get(at + 2).toInt() shl 16)

    /** Raises PEAKS (0 to 1, per channel) to the loudest sample of each channel in B (from its position to its
     * limit, whole frames), and sets CLIPS where a sample reached full scale. */
    fun measure(b: ByteBuffer, pcm: Pcm, peaks: FloatArray, clips: BooleanArray) {
        val buf = b.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val start = buf.position()
        val frames = buf.remaining() / pcm.frameBytes
        val bytes = pcm.bytes
        // El tope de los enteros: 32767 o 8388607 (y su negativo, uno más)
        val max = if (pcm.float) 0 else (1 shl (pcm.depth - 1)) - 1
        val scale = if (pcm.float) 1f else 1f / (max + 1)
        for (c in 0 until pcm.channels) {
            var peak = 0f
            var clip = false
            var at = start + c * bytes
            for (f in 0 until frames) {
                val a: Float
                if (pcm.float) {
                    a = Math.abs(buf.getFloat(at))
                    if (a >= 1f) clip = true
                } else {
                    val v = int(buf, at, bytes)
                    if (v >= max || v <= -max - 1) clip = true
                    a = Math.abs(v) * scale
                }
                if (a > peak) peak = a
                at += pcm.frameBytes
            }
            if (peak > peaks[c]) peaks[c] = peak
            if (clip) clips[c] = true
        }
    }

    /** Whether the first two channels of B are the same, byte for byte: true or false, or null if B is all
     * zeros (silence says nothing) or has one channel. B itself is not moved. */
    fun sameChannels(b: ByteBuffer, pcm: Pcm): Boolean? {
        if (pcm.channels < 2) return null
        val frames = b.remaining() / pcm.frameBytes
        var at = b.position()
        var sound = false
        for (f in 0 until frames) {
            // byte a byte: vale igual para enteros y para coma flotante
            for (i in 0 until pcm.bytes) {
                val l = b.get(at + i)
                if (l != b.get(at + pcm.bytes + i)) return false
                if (l.toInt() != 0) sound = true
            }
            at += pcm.frameBytes
        }
        return if (sound) true else null
    }

    /** The integer samples in B (16-bit or 24-bit, little-endian), interleaved, into OUT; the frames read. */
    fun toInts(b: ByteBuffer, pcm: Pcm, out: IntArray): Int {
        val buf = b.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = buf.remaining() / pcm.frameBytes
        val n = frames * pcm.channels
        var at = buf.position()
        for (i in 0 until n) {
            out[i] = int(buf, at, pcm.bytes)
            at += pcm.bytes
        }
        return frames
    }

    /** A level of 0 to 1 in dBFS, no lower than FLOOR_DB. */
    fun db(level: Float): Float =
        if (level <= 0f) FLOOR_DB else (20 * log10(level.toDouble())).toFloat().coerceAtLeast(FLOOR_DB)
}
