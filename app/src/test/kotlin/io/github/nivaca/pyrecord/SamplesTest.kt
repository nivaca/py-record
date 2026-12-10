// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los medidores y la conversión a enteros: el pico de cada canal, la
 * saturación justo en el tope (y no antes), los 24 bits con signo, y los dB.
 */
package io.github.nivaca.pyrecord

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SamplesTest {
    private fun buf(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    private fun put24(b: ByteBuffer, v: Int) { b.put(v.toByte()); b.put((v shr 8).toByte()); b.put((v shr 16).toByte()) }

    @Test fun peaks16() {
        val b = buf(8)
        b.putShort(16384).putShort(-100).putShort(-8192).putShort(32766)
        b.flip()
        val peaks = FloatArray(2)
        val clips = BooleanArray(2)
        Samples.measure(b, Pcm(48000, "16", 2), peaks, clips)
        assertEquals(0.5f, peaks[0], 1e-6f)
        assertEquals(32766f / 32768, peaks[1], 1e-6f)
        assertFalse(clips[0] || clips[1])
        // the position of the buffer is left as it was
        assertEquals(0, b.position())
    }

    @Test fun clipsAtFullScale() {
        val b = buf(4)
        b.putShort(32767).putShort(-32768)
        b.flip()
        val clips = BooleanArray(2)
        Samples.measure(b, Pcm(48000, "16", 2), FloatArray(2), clips)
        assertTrue(clips[0] && clips[1])
    }

    @Test fun twentyFourBits() {
        val b = buf(9)
        put24(b, -8388608); put24(b, 4194304); put24(b, -1)
        b.flip()
        val out = IntArray(3)
        assertEquals(3, Samples.toInts(b, Pcm(96000, "24", 1), out))
        assertArrayEquals(intArrayOf(-8388608, 4194304, -1), out)
        val peaks = FloatArray(1)
        val clips = BooleanArray(1)
        Samples.measure(b, Pcm(96000, "24", 1), peaks, clips)
        assertEquals(1f, peaks[0], 1e-6f)
        assertTrue(clips[0])
    }

    @Test fun float() {
        val b = buf(12)
        b.putFloat(0.25f).putFloat(-0.999f).putFloat(0.5f)
        b.flip()
        val peaks = FloatArray(1)
        val clips = BooleanArray(1)
        Samples.measure(b, Pcm(48000, "32f", 1), peaks, clips)
        assertEquals(0.999f, peaks[0], 1e-6f)
        assertFalse(clips[0])
        val over = buf(4).putFloat(-1.2f).flip() as ByteBuffer
        Samples.measure(over, Pcm(48000, "32f", 1), peaks, clips)
        assertTrue(clips[0])
    }

    // Los dos canales iguales, distintos por un paso, o en silencio
    @Test fun sameChannels() {
        val stereo = Pcm(48000, "24", 2)
        val b = buf(4 * 6)
        for (v in listOf(5, -300, 8388607, -8388608)) { put24(b, v); put24(b, v) }
        b.flip()
        assertEquals(true, Samples.sameChannels(b, stereo))
        assertEquals(0, b.position())
        // one step apart in a single frame is enough to tell them apart
        b.put(b.limit() - 3, 0x01.toByte())
        assertEquals(false, Samples.sameChannels(b, stereo))
        assertEquals(null, Samples.sameChannels(buf(4 * 6), stereo))
        assertEquals(null, Samples.sameChannels(buf(12), Pcm(48000, "24", 1)))
        // coma flotante: se compara byte a byte igual
        val f = buf(16)
        f.putFloat(0.25f); f.putFloat(0.25f); f.putFloat(-0.5f); f.putFloat(-0.5f)
        f.flip()
        assertEquals(true, Samples.sameChannels(f, Pcm(48000, "32f", 2)))
    }

    @Test fun decibels() {
        assertEquals(0f, Samples.db(1f), 1e-4f)
        assertEquals(-6.0206f, Samples.db(0.5f), 1e-3f)
        assertEquals(Samples.FLOOR_DB, Samples.db(0f), 0f)
        assertEquals(Samples.FLOOR_DB, Samples.db(1e-6f), 0f)
    }
}
