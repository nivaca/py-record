// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * El codificador FLAC: lo que escribe vuelve idéntico, muestra por muestra,
 * con el decodificador de las pruebas y con el programa flac de referencia
 * (si está instalado), con su MD5 y su total; ocupa menos que las muestras
 * tal cual; y un archivo cortado a medias se arregla.
 */
package io.github.nivaca.pyrecord

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** A temporary file with a Sink on it. */
class TempSink(suffix: String) : AutoCloseable {
    val file: File = File.createTempFile("py-record-test-", suffix).apply { deleteOnExit() }
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    val sink = ChannelSink(raf.channel)
    fun bytes(): ByteArray = file.readBytes()
    override fun close() = raf.close()
}

class FlacTest {
    companion object {
        val flac: Boolean = try {
            ProcessBuilder("flac", "--version").redirectErrorStream(true).start().waitFor() == 0
        } catch (_: Exception) { false }
    }

    /** CHANNELS channels of FRAMES samples of BPS bits made by MAKE(channel, frame). */
    private fun signal(channels: Int, frames: Int, make: (Int, Int) -> Int): Array<IntArray> =
        Array(channels) { c -> IntArray(frames) { make(c, it) } }

    private fun interleave(x: Array<IntArray>): IntArray {
        val n = x[0].size
        return IntArray(n * x.size) { x[it % x.size][it / x.size] }
    }

    private fun md5(x: Array<IntArray>, bps: Int): ByteArray {
        val d = MessageDigest.getInstance("MD5")
        for (i in x[0].indices) for (c in x.indices) {
            val v = x[c][i]
            d.update(v.toByte()); d.update((v shr 8).toByte())
            if (bps == 24) d.update((v shr 16).toByte())
        }
        return d.digest()
    }

    /** Encodes X in pieces of uneven length (as the recorder gives them) and returns the file. */
    private fun encode(x: Array<IntArray>, pcm: Pcm, tags: List<Pair<String, String>> = emptyList()): TempSink {
        val t = TempSink(".flac")
        val w = FlacWriter(t.sink, pcm, tags)
        val all = interleave(x)
        var at = 0
        val rnd = Random(7)
        while (at < x[0].size) {
            val n = minOf(rnd.nextInt(1, 3000), x[0].size - at)
            w.write(all.copyOfRange(at * pcm.channels, (at + n) * pcm.channels), n)
            at += n
        }
        w.finish()
        return t
    }

    private fun roundTrip(x: Array<IntArray>, pcm: Pcm) {
        encode(x, pcm).use { t ->
            val d = FlacDecoder.decode(t.bytes())
            assertEquals(pcm.rate, d.rate)
            assertEquals(pcm.channels, d.channels)
            assertEquals(pcm.depth, d.bps)
            assertEquals(x[0].size.toLong(), d.total)
            assertEquals(Flac.Info(pcm.rate, pcm.channels, pcm.depth, d.total),
                Flac.info(ChannelSink(RandomAccessFile(t.file, "r").channel)))
            for (c in x.indices) assertArrayEquals("channel $c", x[c], d.samples[c])
            assertArrayEquals(md5(x, pcm.depth), d.md5)
            if (flac) reference(t.file, x, pcm)
        }
    }

    /** The reference decoder: the file tests well, and decodes to the same samples. */
    private fun reference(file: File, x: Array<IntArray>, pcm: Pcm) {
        val test = ProcessBuilder("flac", "--test", "--silent", file.path).redirectErrorStream(true).start()
        val msg = test.inputStream.bufferedReader().readText()
        assertEquals("flac --test: $msg", 0, test.waitFor())
        val raw = File.createTempFile("py-record-test-", ".raw").apply { deleteOnExit() }
        val dec = ProcessBuilder("flac", "--decode", "--silent", "--force", "--force-raw-format", "--endian=little",
            "--sign=signed", "-o", raw.path, file.path).redirectErrorStream(true).start()
        dec.inputStream.readBytes()
        assertEquals(0, dec.waitFor())
        val b = ByteBuffer.wrap(raw.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val got = IntArray(b.remaining() / pcm.bytes)
        Samples.toInts(b, Pcm(pcm.rate, pcm.bits, 1), got)
        assertArrayEquals(interleave(x), got)
    }

    @Test fun noise16Stereo() {
        val r = Random(1)
        roundTrip(signal(2, 20000) { _, _ -> r.nextInt(-32768, 32768) }, Pcm(48000, "16", 2))
    }

    @Test fun fullScale24() {
        // los extremos mismos, que es donde se desborda un residuo mal calculado
        val r = Random(2)
        roundTrip(signal(2, 9000) { _, i -> if (i % 3 == 0) 8388607 else if (i % 3 == 1) -8388608 else r.nextInt(-8388608, 8388608) },
            Pcm(96000, "24", 2))
    }

    @Test fun musicLike24Mono() {
        roundTrip(signal(1, 50000) { _, i ->
            (3_000_000 * sin(2 * PI * 440 * i / 44100) + 1_000_000 * sin(2 * PI * 1250 * i / 44100)).roundToInt()
        }, Pcm(44100, "24", 1))
    }

    @Test fun silenceAndConstant() {
        roundTrip(signal(2, 10000) { c, _ -> if (c == 0) 0 else -5 }, Pcm(48000, "16", 2))
    }

    @Test fun wastedBits() {
        // 24 bits that are 16 bits in truth: the low byte always zero
        val r = Random(3)
        roundTrip(signal(2, 12000) { _, _ -> r.nextInt(-32768, 32768) shl 8 }, Pcm(48000, "24", 2))
    }

    @Test fun correlatedStereo() {
        // casi el mismo sonido en los dos canales: debe ganar la media/diferencia o izquierda/diferencia
        val x = signal(2, 30000) { c, i -> (20000 * sin(2 * PI * 220 * i / 48000)).roundToInt() + c }
        roundTrip(x, Pcm(48000, "16", 2))
        encode(x, Pcm(48000, "16", 2)).use { t -> assertTrue(t.file.length() < 30000 * 4 / 4) }
    }

    @Test fun otherRatesAndShortBlocks() {
        // 192 kHz, a rate with no code of its own (64 kHz), and lengths that leave a short last block
        val r = Random(4)
        for (rate in listOf(192000, 176400, 88200, 64000, 22050)) {
            roundTrip(signal(1, 4096 * 2 + 77) { _, _ -> r.nextInt(-1000, 1000) }, Pcm(rate, "16", 1))
        }
        roundTrip(signal(2, 5) { _, i -> i * 100 }, Pcm(48000, "24", 2))
    }

    @Test fun compresses() {
        val x = signal(2, 100000) { c, i ->
            (5_000_000 * sin(2 * PI * 330 * i / 48000 + c)).roundToInt() + Random(i).nextInt(-300, 300)
        }
        encode(x, Pcm(48000, "24", 2)).use { t -> assertTrue("${t.file.length()}", t.file.length() < 100000 * 6 * 0.7) }
    }

    @Test fun tagsAreWritten() {
        val time = LocalDateTime.of(2026, 12, 9, 18, 42, 5)
        val pcm = Pcm(48000, "24", 2)
        val tags = Names.vorbis(Names.tags("2026-12-09 18-42-05", time, pcm, "Built-in microphone", "1.0"))
        encode(signal(2, 100) { _, _ -> 0 }, pcm, tags).use { t ->
            val d = FlacDecoder.decode(t.bytes())
            assertEquals("2026-12-09 18-42-05", d.tags["TITLE"])
            assertEquals("2026-12-09T18:42:05", d.tags["DATE"])
            assertEquals("py-record 1.0", d.tags["ENCODER"])
            assertTrue(d.tags["COMMENT"]!!.startsWith("48000 Hz, 24-bit, stereo; input: Built-in microphone"))
        }
    }

    @Test fun updateGivesTheFramesSoFar() {
        TempSink(".flac").use { t ->
            val pcm = Pcm(48000, "16", 1)
            val w = FlacWriter(t.sink, pcm)
            w.write(IntArray(10000) { it % 100 }, 10000)
            w.update()
            // two whole blocks are in the file; the rest waits for the next one
            assertEquals(8192L, FlacDecoder.decode(t.bytes()).total)
            assertEquals(10000L, w.frames)
        }
    }

    @Test fun utf8Numbers() {
        assertArrayEquals(byteArrayOf(0x7F), Flac.utf8(0x7F))
        assertArrayEquals(byteArrayOf(0xC2.toByte(), 0x80.toByte()), Flac.utf8(0x80))
        assertArrayEquals(byteArrayOf(0xEF.toByte(), 0xBF.toByte(), 0xBF.toByte()), Flac.utf8(0xFFFF))
        assertEquals(7, Flac.utf8((1L shl 36) - 1).size)
    }

    @Test fun repairsACutFile() {
        val r = Random(5)
        val pcm = Pcm(48000, "24", 2)
        val x = signal(2, 4096 * 6) { _, _ -> r.nextInt(-2_000_000, 2_000_000) }
        val whole = encode(x, pcm).use { it.bytes() }
        val first = Flac.read(TempSink(".flac").also { it.file.writeBytes(whole) }.sink)!!.third.toInt()
        // Cut in the middle of the fourth frame, with STREAMINFO saying nothing yet (as after a crash)
        for (cut in listOf(whole.size - 1, whole.size - 2000, (whole.size + first) / 2, first + 10)) {
            TempSink(".flac").use { t ->
                val broken = whole.copyOf(cut)
                // the total and the MD5 of the crash: zero
                for (k in 8 + 13 until 8 + 34) broken[k] = 0
                broken[8 + 13] = (whole[8 + 13].toInt() and 0xF0).toByte()
                t.file.writeBytes(broken)
                val sink = ChannelSink(RandomAccessFile(t.file, "rw").channel)
                assertTrue(Flac.repair(sink))
                val d = FlacDecoder.decode(t.file.readBytes())
                assertEquals(d.samples[0].size.toLong(), d.total)
                assertEquals(0L, d.total % 4096)
                for (c in 0 until 2) assertArrayEquals(x[c].copyOf(d.total.toInt()), d.samples[c])
                if (flac) reference(t.file, Array(2) { x[it].copyOf(d.total.toInt()) }, pcm)
            }
        }
    }

    @Test fun repairLeavesAWholeFileWhole() {
        val pcm = Pcm(44100, "16", 1)
        val x = signal(1, 4096 * 3 + 100) { _, i -> (i * 37) % 2000 - 1000 }
        encode(x, pcm).use { t ->
            assertTrue(Flac.repair(ChannelSink(RandomAccessFile(t.file, "rw").channel)))
            val d = FlacDecoder.decode(t.bytes())
            assertEquals(x[0].size.toLong(), d.total)
            assertArrayEquals(x[0], d.samples[0])
        }
    }

    @Test fun notFlac() {
        TempSink(".flac").use { t ->
            t.file.writeBytes("RIFF0000WAVE".toByteArray())
            assertEquals(false, Flac.repair(ChannelSink(RandomAccessFile(t.file, "rw").channel)))
        }
    }

    @Test fun referenceDecoderPresent() {
        // (solo para que el informe diga si se probó contra flac)
        assumeTrue("flac is not installed: the reference checks were skipped", flac)
    }
}
