// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los archivos WAV: la cabecera de cada formato, las muestras byte por byte
 * como llegaron, el bloque INFO, el paso a RF64, y el arreglo de un archivo
 * cortado. Si ffprobe está instalado, también lee cada archivo.
 */
package io.github.nivaca.pyrecord

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class WavTest {
    companion object {
        val ffprobe: Boolean = try {
            ProcessBuilder("ffprobe", "-version").redirectErrorStream(true).start().let {
                it.inputStream.readBytes(); it.waitFor() == 0
            }
        } catch (_: Exception) { false }
    }

    private fun le(b: ByteArray) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

    private fun text(b: ByteArray, at: Int) = String(b, at, 4, Charsets.US_ASCII)

    /** What ffprobe says of FILE: {key: value} of its stream (codec, rate, channels, samples). */
    private fun probe(file: File): Map<String, String> {
        val p = ProcessBuilder("ffprobe", "-v", "error", "-show_streams", "-count_packets", "-of", "flat", file.path)
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals(out, 0, p.waitFor())
        return out.lines().filter { '=' in it }.associate {
            it.substringBefore('=').substringAfterLast('.') to it.substringAfter('=').trim('"')
        }
    }

    private fun write(pcm: Pcm, data: ByteArray, info: List<Pair<String, String>> = emptyList(),
                      limit: Long = Wav.LIMIT): TempSink {
        val t = TempSink(".wav")
        val w = WavWriter(t.sink, pcm, info, limit)
        // in pieces, with an update between them, as while recording
        var at = 0
        while (at < data.size) {
            val n = minOf(pcm.frameBytes * 1000, data.size - at)
            w.write(ByteBuffer.wrap(data, at, n))
            w.update()
            at += n
        }
        w.finish()
        return t
    }

    @Test fun pcm16() {
        val pcm = Pcm(48000, "16", 2)
        val data = Random(1).nextBytes(pcm.frameBytes * 4800)
        write(pcm, data).use { t ->
            val b = t.bytes()
            assertEquals("RIFF", text(b, 0))
            assertEquals(b.size - 8, le(b).getInt(4))
            assertEquals("JUNK", text(b, 12))
            assertEquals("fmt ", text(b, 48))
            val f = le(b)
            assertEquals(1, f.getShort(56).toInt())
            assertEquals(2, f.getShort(58).toInt())
            assertEquals(48000, f.getInt(60))
            assertEquals(48000 * 4, f.getInt(64))
            assertEquals(4, f.getShort(68).toInt())
            assertEquals(16, f.getShort(70).toInt())
            // the samples, byte for byte as they came
            assertArrayEquals(data, b.copyOfRange(b.size - data.size, b.size))
            assertEquals("data", text(b, b.size - data.size - 8))
            assertEquals(data.size, f.getInt(b.size - data.size - 4))
            if (ffprobe) {
                val p = probe(t.file)
                assertEquals("pcm_s16le", p["codec_name"])
                assertEquals("48000", p["sample_rate"])
                assertEquals("2", p["channels"])
            }
        }
    }

    @Test fun pcm24WithOddLength() {
        // mono 24-bit, an odd number of frames: odd data, and the pad byte after it
        val pcm = Pcm(96000, "24", 1)
        val data = Random(2).nextBytes(3 * 1001)
        write(pcm, data).use { t ->
            val b = t.bytes()
            assertEquals(0, b.size % 2)
            assertEquals(b.size - 8, le(b).getInt(4))
            assertArrayEquals(data, b.copyOfRange(b.size - 1 - data.size, b.size - 1))
            assertEquals(data.size, le(b).getInt(b.size - 1 - data.size - 4))
            if (ffprobe) {
                val p = probe(t.file)
                assertEquals("pcm_s24le", p["codec_name"])
                assertEquals("96000", p["sample_rate"])
            }
            val found = Wav.read(ChannelSink(RandomAccessFile(t.file, "r").channel))!!
            assertEquals(listOf(96000, 24, 1, 3), listOf(found.rate, found.bits, found.channels, found.frame))
            assertFalse(found.float)
        }
    }

    @Test fun float32() {
        val pcm = Pcm(44100, "32f", 2)
        val data = ByteBuffer.allocate(8 * 500).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1000) { data.putFloat((it - 500) / 600f) }
        write(pcm, data.array()).use { t ->
            val b = t.bytes()
            val f = le(b)
            assertEquals(3, f.getShort(56).toInt())
            assertEquals(18, f.getInt(52))
            assertEquals("fact", text(b, 74))
            assertEquals(500, f.getInt(82))
            if (ffprobe) assertEquals("pcm_f32le", probe(t.file)["codec_name"])
        }
    }

    @Test fun infoChunk() {
        val pcm = Pcm(48000, "16", 1)
        val info = listOf("INAM" to "2026-12-09 18-42-05", "ISFT" to "py-record 1.0", "ICMT" to "ñandú", "IART" to "")
        write(pcm, ByteArray(200), info).use { t ->
            val b = t.bytes()
            val s = String(b, Charsets.ISO_8859_1)
            assertTrue(s.contains("LISTN\u0000\u0000\u0000INFO") || s.contains("LIST"))
            assertTrue(s.contains("INAM"))
            assertFalse("an empty item is left out", s.contains("IART"))
            assertTrue(String(b, Charsets.UTF_8).contains("ñandú"))
            if (ffprobe) assertEquals("pcm_s16le", probe(t.file)["codec_name"])
        }
    }

    @Test fun rf64PastTheLimit() {
        // A limit of 10 000 bytes stands for 4 GB
        val pcm = Pcm(48000, "24", 2)
        val data = Random(3).nextBytes(pcm.frameBytes * 3000)
        write(pcm, data, limit = 10_000).use { t ->
            val b = t.bytes()
            val f = le(b)
            assertEquals("RF64", text(b, 0))
            assertEquals(-1, f.getInt(4))
            assertEquals("ds64", text(b, 12))
            assertEquals((b.size - 8).toLong(), f.getLong(20))
            assertEquals(data.size.toLong(), f.getLong(28))
            assertEquals(3000L, f.getLong(36))
            assertEquals(-1, f.getInt(b.size - data.size - 4))
            if (ffprobe) assertEquals("pcm_s24le", probe(t.file)["codec_name"])
        }
    }

    @Test fun repairsACutFile() {
        // Lo que queda tras una caída: los tamaños de la última actualización y medio cuadro al final
        val pcm = Pcm(48000, "24", 2)
        TempSink(".wav").use { t ->
            val w = WavWriter(t.sink, pcm, listOf("INAM" to "x"))
            w.write(ByteBuffer.wrap(ByteArray(pcm.frameBytes * 100)))
            w.update()
            w.write(ByteBuffer.wrap(ByteArray(pcm.frameBytes * 50 + 4)))
            val sink = ChannelSink(RandomAccessFile(t.file, "rw").channel)
            assertTrue(Wav.repair(sink))
            val b = t.bytes()
            val (layout, frame) = Wav.read(ChannelSink(RandomAccessFile(t.file, "r").channel))!!
            assertEquals(6, frame)
            assertEquals(layout.dataStart + 150 * 6, b.size.toLong())
            assertEquals(b.size - 8, le(b).getInt(4))
            assertEquals(150 * 6, le(b).getInt((layout.dataStart - 4).toInt()))
        }
    }

    @Test fun repairsToRf64() {
        val pcm = Pcm(48000, "32f", 1)
        TempSink(".wav").use { t ->
            val w = WavWriter(t.sink, pcm)
            w.write(ByteBuffer.wrap(ByteArray(4 * 5000)))
            val sink = ChannelSink(RandomAccessFile(t.file, "rw").channel)
            assertTrue(Wav.repair(sink, limit = 10_000))
            val b = t.bytes()
            assertEquals("RF64", text(b, 0))
            assertEquals(5000L, le(b).getLong(36))
        }
    }

    @Test fun notWav() {
        TempSink(".wav").use { t ->
            t.file.writeBytes(ByteArray(100))
            assertFalse(Wav.repair(ChannelSink(RandomAccessFile(t.file, "rw").channel)))
        }
    }
}
