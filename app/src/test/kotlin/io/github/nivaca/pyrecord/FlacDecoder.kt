// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Un decodificador FLAC mínimo, solo para las pruebas: lee lo que escribe
 * FlacWriter (subcuadros constantes, tal cual y de predictor fijo, bits
 * desperdiciados, Rice y Rice2, los cuatro modos estéreo) y comprueba cada
 * CRC. No comparte código con el codificador, para que un error en uno no
 * lo tape el otro.
 */
package io.github.nivaca.pyrecord

class BitReader(private val b: ByteArray, start: Int) {
    var bit = start.toLong() * 8

    val byte: Int get() = (bit / 8).toInt()

    fun bits(n: Int): Long {
        var v = 0L
        repeat(n) {
            val x = (b[(bit / 8).toInt()].toInt() ushr (7 - (bit % 8).toInt())) and 1
            v = (v shl 1) or x.toLong()
            bit++
        }
        return v
    }

    fun signed(n: Int): Long {
        if (n == 0) return 0
        val v = bits(n)
        return if (v and (1L shl (n - 1)) != 0L) v - (1L shl n) else v
    }

    fun unary(): Long {
        var q = 0L
        while (bits(1) == 0L) q++
        return q
    }

    fun align() { if (bit % 8 != 0L) bit += 8 - bit % 8 }
}

object FlacDecoder {
    class Decoded(
        val rate: Int, val channels: Int, val bps: Int, val total: Long, val md5: ByteArray,
        val samples: Array<IntArray>, val tags: Map<String, String>, val frames: Int,
    )

    private fun u32le(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
        ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)

    fun decode(file: ByteArray): Decoded {
        check(String(file, 0, 4, Charsets.US_ASCII) == "fLaC")
        var pos = 4
        var rate = 0; var channels = 0; var bps = 0; var total = 0L; var md5 = ByteArray(16)
        val tags = mutableMapOf<String, String>()
        // Metadata blocks
        while (true) {
            val last = file[pos].toInt() and 0x80 != 0
            val type = file[pos].toInt() and 0x7F
            val len = ((file[pos + 1].toInt() and 0xFF) shl 16) or ((file[pos + 2].toInt() and 0xFF) shl 8) or
                (file[pos + 3].toInt() and 0xFF)
            val body = pos + 4
            if (type == 0) {
                val r = BitReader(file, body)
                r.bits(16); r.bits(16); r.bits(24); r.bits(24)
                rate = r.bits(20).toInt(); channels = r.bits(3).toInt() + 1; bps = r.bits(5).toInt() + 1
                total = r.bits(36)
                md5 = file.copyOfRange(body + 18, body + 34)
            }
            if (type == 4) {
                var p = body
                val vendor = u32le(file, p); p += 4 + vendor
                val count = u32le(file, p); p += 4
                repeat(count) {
                    val n = u32le(file, p); p += 4
                    val text = String(file, p, n, Charsets.UTF_8); p += n
                    tags[text.substringBefore('=')] = text.substringAfter('=')
                }
            }
            pos = body + len
            if (last) break
        }
        val out = Array(channels) { ArrayList<Int>() }
        var frames = 0
        while (pos < file.size) {
            pos = frame(file, pos, channels, bps, out)
            frames++
        }
        return Decoded(rate, channels, bps, total, md5, Array(channels) { out[it].toIntArray() }, tags, frames)
    }

    private fun frame(file: ByteArray, start: Int, channels: Int, streamBps: Int, out: Array<ArrayList<Int>>): Int {
        val r = BitReader(file, start)
        check(r.bits(15) == 0x7FFCL) { "no sync at $start" }
        check(r.bits(1) == 0L) { "variable block size" }
        val sizeCode = r.bits(4).toInt()
        val rateCode = r.bits(4).toInt()
        val assignment = r.bits(4).toInt()
        val bps = when (r.bits(3).toInt()) { 0 -> streamBps; 4 -> 16; 6 -> 24; else -> error("sample size") }
        check(r.bits(1) == 0L)
        // the frame number, as UTF-8
        val lead = r.bits(8).toInt()
        var n = 0
        while ((lead shl n) and 0x80 != 0) n++
        repeat(if (n == 0) 0 else n - 1) { check(r.bits(8).toInt() and 0xC0 == 0x80) }
        val size = when (sizeCode) {
            1 -> 192
            in 2..5 -> 576 shl (sizeCode - 2)
            6 -> r.bits(8).toInt() + 1
            7 -> r.bits(16).toInt() + 1
            else -> 256 shl (sizeCode - 8)
        }
        when (rateCode) { 12 -> r.bits(8); 13, 14 -> r.bits(16) }
        val headerEnd = r.byte
        check(Crc.crc8(file, start, headerEnd) == r.bits(8).toInt()) { "header CRC" }

        val nch = if (assignment < 8) assignment + 1 else 2
        check(nch == channels)
        val ch = Array(nch) { c ->
            val extra = when (assignment) { 8, 10 -> if (c == 1) 1 else 0; 9 -> if (c == 0) 1 else 0; else -> 0 }
            subframe(r, size, bps + extra)
        }
        r.align()
        val end = r.byte
        check(Crc.crc16(file, start, end) == r.bits(16).toInt()) { "frame CRC" }
        for (i in 0 until size) {
            val a = ch[0][i]
            val b = if (nch > 1) ch[1][i] else 0
            when (assignment) {
                8 -> { out[0].add(a.toInt()); out[1].add((a - b).toInt()) }
                9 -> { out[0].add((a + b).toInt()); out[1].add(b.toInt()) }
                10 -> {
                    val mid = (a shl 1) or (b and 1)
                    out[0].add(((mid + b) shr 1).toInt()); out[1].add(((mid - b) shr 1).toInt())
                }
                else -> for (c in 0 until nch) out[c].add(ch[c][i].toInt())
            }
        }
        return r.byte
    }

    private fun subframe(r: BitReader, n: Int, bps: Int): LongArray {
        check(r.bits(1) == 0L)
        val type = r.bits(6).toInt()
        var wasted = 0
        if (r.bits(1) == 1L) wasted = r.unary().toInt() + 1
        val b = bps - wasted
        val x = LongArray(n)
        when {
            type == 0 -> { val v = r.signed(b); x.fill(v) }
            type == 1 -> for (i in 0 until n) x[i] = r.signed(b)
            type in 8..12 -> {
                val order = type - 8
                for (i in 0 until order) x[i] = r.signed(b)
                val res = residual(r, n, order)
                for (i in order until n) {
                    val e = res[i]
                    x[i] = e + when (order) {
                        0 -> 0
                        1 -> x[i - 1]
                        2 -> 2 * x[i - 1] - x[i - 2]
                        3 -> 3 * x[i - 1] - 3 * x[i - 2] + x[i - 3]
                        else -> 4 * x[i - 1] - 6 * x[i - 2] + 4 * x[i - 3] - x[i - 4]
                    }
                }
            }
            else -> error("subframe type $type")
        }
        if (wasted > 0) for (i in 0 until n) x[i] = x[i] shl wasted
        return x
    }

    private fun residual(r: BitReader, n: Int, order: Int): LongArray {
        val method = r.bits(2).toInt()
        val width = if (method == 0) 4 else 5
        val escape = (1 shl width) - 1
        val p = r.bits(4).toInt()
        val res = LongArray(n)
        val len = n shr p
        for (part in 0 until (1 shl p)) {
            val k = r.bits(width).toInt()
            val from = if (part == 0) order else part * len
            if (k == escape) {
                val raw = r.bits(5).toInt()
                for (i in from until (part + 1) * len) res[i] = r.signed(raw)
            } else {
                for (i in from until (part + 1) * len) {
                    val u = (r.unary() shl k) or r.bits(k)
                    res[i] = (u ushr 1) xor -(u and 1)
                }
            }
        }
        return res
    }
}
