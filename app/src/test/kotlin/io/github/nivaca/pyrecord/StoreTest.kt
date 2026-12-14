// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La configuración guardada y los nombres: ida y vuelta por JSON, los
 * valores que no sirven, FLAC sin coma flotante, y los nombres de archivo.
 */
package io.github.nivaca.pyrecord

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class StoreTest {
    @Test fun roundTrip() {
        val s = Settings(format = "flac", rate = 96000, bits = "16", channels = 1, device = "15|USB|card=1",
            keepScreenOn = false)
        assertEquals(s, Store.fromJson(Store.toJson(s).toString()))
    }

    @Test fun wrongValuesGoBack() {
        val s = Store.fromJson("""{"format":"mp3","rate":12345,"bits":"20","channels":2.5,"keep_screen_on":1}""")
        assertEquals(Settings(), s)
        assertEquals(Settings(), Store.fromJson("not json"))
    }

    @Test fun flacHasNoFloat() {
        assertEquals("24", Settings(format = "flac", bits = "32f").validated().bits)
        assertEquals("32f", Settings(format = "wav", bits = "32f").validated().bits)
    }

    @Test fun pcm() {
        val p = Settings(rate = 96000, bits = "24", channels = 2).pcm
        assertEquals(6, p.frameBytes)
        assertEquals(576000L, p.bytesPerSecond)
        assertEquals(32, Pcm(48000, "32f", 1).depth)
    }

    @Test fun names() {
        val t = LocalDateTime.of(2026, 12, 9, 8, 4, 5)
        assertEquals("2026-12-09 08-04-05", Names.base(t))
        assertEquals("96000 Hz, 32-bit float, mono", Names.technical(Pcm(96000, "32f", 1)))
        assertEquals("0:05", Names.duration(5))
        assertEquals("12:34", Names.duration(754))
        assertEquals("1:02:03", Names.duration(3723))
        assertEquals("45.2 MB", Names.size(45_200_000))
        assertEquals("45,2 MB", Names.size(45_200_000, comma = true))
        assertEquals("1 kB", Names.size(1))
        assertEquals("Take 1.flac", Names.cleanFileName("  Take 1.FLAC ", ".flac"))
        assertEquals("a_b.wav", Names.cleanFileName("a/b", ".wav"))
        assertEquals("hidden.wav", Names.cleanFileName(".hidden", ".wav"))
        assertNull(Names.cleanFileName(" .wav", ".wav"))
    }

    @Test fun tags() {
        val t = LocalDateTime.of(2026, 12, 9, 18, 42, 5)
        val tags = Names.tags("x", t, Pcm(48000, "24", 2), "", "1.0")
        assertEquals("48000 Hz, 24-bit, stereo; no effects, no gain, no compression", tags["comment"])
        assertEquals(listOf("INAM", "ICRD", "ISFT", "ICMT"), Names.info(tags).map { it.first })
    }

    // Los preajustes: se guardan, uno desconocido se olvida, y sus valores
    @Test fun presets() {
        val s = Presets.find("lq_voice")!!.on(Settings())
        assertEquals(s, Store.fromJson(Store.toJson(s).toString()))
        assertEquals("", Store.fromJson("""{"preset": "karaoke"}""").preset)
        assertEquals(listOf("hq_music", "hq_voice", "music", "voice", "lq_voice"), Presets.ALL.map { it.key })
        for (p in Presets.ALL) {
            val v = p.on(Settings(format = "wav", preset = ""))
            // all lossless FLAC, at a rate and depth the settings know
            assertEquals("flac", v.format)
            assertEquals(v, v.validated())
            assertTrue(p.matches(v, v))
        }
        assertEquals(16000, Presets.find("lq_voice")!!.rate)
        assertEquals(1, Presets.find("hq_voice")!!.channels)
        assertEquals(2, Presets.find("music")!!.channels)
    }

    // Los medidores solo al grabar: encendido de fábrica, y se guarda apagado
    @Test fun metersOnlyRecording() {
        assertTrue(Settings().metersOnlyRecording)
        assertTrue(Store.fromJson("{}").metersOnlyRecording)
        val off = Settings(metersOnlyRecording = false)
        assertEquals(off, Store.fromJson(Store.toJson(off).toString()))
        assertTrue(Store.fromJson("""{"meters_only_recording": 1}""").metersOnlyRecording)
    }

    // Parar con pulsación larga: apagado de fábrica, y se guarda encendido
    @Test fun holdToStop() {
        assertFalse(Settings().holdToStop)
        assertFalse(Store.fromJson("{}").holdToStop)
        val on = Settings(holdToStop = true)
        assertEquals(on, Store.fromJson(Store.toJson(on).toString()))
    }
}
