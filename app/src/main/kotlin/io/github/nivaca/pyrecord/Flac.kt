// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Un codificador FLAC propio, sin pérdida, para enteros de 16 y 24 bits,
 * escrito a partir de la especificación del formato (RFC 9639). El de
 * Android no sirve igual en todos los teléfonos con 24 bits; este sí, y las
 * pruebas comprueban que lo que escribe se decodifica idéntico, muestra por
 * muestra, también con el programa flac de referencia.
 *
 * Lo que hace, en cada bloque de 4096 cuadros:
 * - por canal, prueba los predictores fijos de orden 0 a 4 y guarda el
 *   residuo con códigos de Rice, partido en trozos con su propio parámetro;
 *   si no gana nada, guarda las muestras tal cual (verbatim);
 * - detecta los bits bajos que siempre son cero (por ejemplo, 24 bits que
 *   en verdad son 16) y no los guarda;
 * - en estéreo, elige entre izquierda/derecha, izquierda/diferencia,
 *   derecha/diferencia y media/diferencia, la que ocupe menos.
 *
 * La cabecera STREAMINFO se reescribe cada pocos segundos con los cuadros
 * escritos, y al final con la suma MD5 de las muestras. repair() arregla un
 * archivo que quedó a medias: busca el último cuadro entero (por sus CRC) y
 * corta lo que sobre.
 */
package io.github.nivaca.pyrecord

import java.nio.ByteBuffer
import java.security.MessageDigest

/** Bits written one after another, most significant first, into a growing byte array. */
class BitWriter(capacity: Int = 1 shl 16) {
    var bytes = ByteArray(capacity)
        private set
    var size = 0
        private set
    private var acc = 0L
    private var accBits = 0

    private fun room(n: Int) {
        if (size + n > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + n))
    }

    /** The N low bits of VALUE (N at most 32). */
    fun bits(value: Long, n: Int) {
        if (n == 0) return
        acc = (acc shl n) or (value and ((1L shl n) - 1))
        accBits += n
        room(5)
        while (accBits >= 8) {
            accBits -= 8
            bytes[size++] = (acc ushr accBits).toByte()
        }
        acc = acc and ((1L shl accBits) - 1)
    }

    /** Q zeros and a one. */
    fun unary(q: Long) {
        var left = q
        while (left >= 32) { bits(0, 32); left -= 32 }
        bits(1, left.toInt() + 1)
    }

    /** The signed V as a Rice code with parameter K. */
    fun rice(v: Int, k: Int) {
        val u = ((v shl 1) xor (v shr 31)).toLong() and 0xFFFFFFFFL
        unary(u ushr k)
        bits(u, k)
    }

    /** Zeros up to the next whole byte. */
    fun align() { if (accBits > 0) bits(0, 8 - accBits) }

    fun reset() { size = 0; acc = 0; accBits = 0 }
}

object Crc {
    // CRC-8 (polinomio 0x07) de la cabecera de cada cuadro, y CRC-16 (0x8005) del cuadro entero
    private val table8 = IntArray(256) { i ->
        var c = i
        repeat(8) { c = if (c and 0x80 != 0) ((c shl 1) xor 0x07) and 0xFF else (c shl 1) and 0xFF }
        c
    }
    private val table16 = IntArray(256) { i ->
        var c = i shl 8
        repeat(8) { c = if (c and 0x8000 != 0) ((c shl 1) xor 0x8005) and 0xFFFF else (c shl 1) and 0xFFFF }
        c
    }

    fun crc8(b: ByteArray, from: Int, to: Int): Int {
        var c = 0
        for (i in from until to) c = table8[c xor (b[i].toInt() and 0xFF)]
        return c
    }

    fun crc16(b: ByteArray, from: Int, to: Int): Int {
        var c = 0
        for (i in from until to) c = ((c shl 8) and 0xFFFF) xor table16[(c ushr 8) xor (b[i].toInt() and 0xFF)]
        return c
    }
}

class FlacWriter(
    private val out: Sink,
    private val pcm: Pcm,
    tags: List<Pair<String, String>> = emptyList(),
    private val blockSize: Int = Flac.BLOCK,
) {
    private val channels = pcm.channels
    private val bps = pcm.depth
    private val block = Array(channels) { IntArray(blockSize) }
    private var filled = 0
    private var frameNumber = 0L
    /** Frames (samples per channel) already encoded in the file. */
    var encoded = 0L
        private set
    private var minFrame = Int.MAX_VALUE
    private var maxFrame = 0
    private val md5 = MessageDigest.getInstance("MD5")
    private val md5Bytes = ByteArray(blockSize * channels * (bps / 8))
    private val w = BitWriter()
    private val encoder = Flac.SubframeEncoder(blockSize)

    init {
        require(!pcm.float && (bps == 16 || bps == 24)) { "FLAC takes 16-bit or 24-bit integers" }
        require(out.size == 0L) { "the file is not empty" }
        out.append(ByteBuffer.wrap(Flac.header(pcm, tags)))
    }

    /** Frames received so far, encoded or still waiting to fill a block. */
    val frames: Long get() = encoded + filled

    /** Appends FRAMES frames of SAMPLES, interleaved. */
    fun write(samples: IntArray, frames: Int) {
        var i = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) block[c][filled] = samples[i++]
            if (++filled == blockSize) frame()
        }
    }

    /** Encodes the FILLED frames of the block. */
    private fun frame() {
        val n = filled
        if (n == 0) return
        // MD5 of the samples as they are, little-endian, before any coding
        var j = 0
        val bytes = bps / 8
        for (f in 0 until n) for (c in 0 until channels) {
            val v = block[c][f]
            md5Bytes[j++] = v.toByte()
            md5Bytes[j++] = (v shr 8).toByte()
            if (bytes == 3) md5Bytes[j++] = (v shr 16).toByte()
        }
        md5.update(md5Bytes, 0, j)
        Flac.encodeFrame(w, encoder, block, n, channels, bps, pcm.rate, frameNumber)
        out.append(ByteBuffer.wrap(w.bytes, 0, w.size))
        minFrame = minOf(minFrame, w.size)
        maxFrame = maxOf(maxFrame, w.size)
        frameNumber++
        encoded += n
        filled = 0
    }

    /** Puts the frames encoded so far in STREAMINFO, so that the file can be read up to here. */
    fun update() {
        writeInfo(null)
        out.flush()
    }

    /** Encodes what is left and writes the final STREAMINFO, with the MD5 of all the samples. */
    fun finish() {
        frame()
        writeInfo(md5.digest())
        out.flush()
    }

    private fun writeInfo(sum: ByteArray?) {
        val info = Flac.streamInfo(blockSize, if (maxFrame == 0) 0 else minFrame, maxFrame, pcm, encoded, sum)
        out.writeAt(8, ByteBuffer.wrap(info))
    }
}

object Flac {
    const val BLOCK = 4096
    private const val STREAMINFO = 0
    private const val PADDING = 1
    private const val VORBIS_COMMENT = 4
    // Espacio libre tras los metadatos, para que otro programa pueda añadir etiquetas sin reescribir todo
    private const val PAD = 4096

    // Códigos de la frecuencia en la cabecera de cada cuadro (las demás se leen de STREAMINFO: 0)
    private val RATE_CODES = mapOf(88200 to 1, 176400 to 2, 192000 to 3, 8000 to 4, 16000 to 5, 22050 to 6,
        24000 to 7, 32000 to 8, 44100 to 9, 48000 to 10, 96000 to 11)

    /** "fLaC", STREAMINFO (still empty), the tags as a VORBIS_COMMENT, and some padding. */
    fun header(pcm: Pcm, tags: List<Pair<String, String>>): ByteArray {
        val w = BitWriter()
        for (c in "fLaC") w.bits(c.code.toLong(), 8)
        w.bits(STREAMINFO.toLong(), 8)
        w.bits(34, 24)
        for (b in streamInfo(BLOCK, 0, 0, pcm, 0, null)) w.bits(b.toLong(), 8)
        val comment = vorbisComment(tags)
        w.bits(VORBIS_COMMENT.toLong(), 8)
        w.bits(comment.size.toLong(), 24)
        for (b in comment) w.bits(b.toLong(), 8)
        // the last metadata block has its top bit set
        w.bits((0x80 or PADDING).toLong(), 8)
        w.bits(PAD.toLong(), 24)
        repeat(PAD) { w.bits(0, 8) }
        return w.bytes.copyOf(w.size)
    }

    /** The 34 bytes of STREAMINFO; SUM null leaves the MD5 at zero ("not known"). */
    fun streamInfo(block: Int, minFrame: Int, maxFrame: Int, pcm: Pcm, total: Long, sum: ByteArray?): ByteArray {
        val w = BitWriter(64)
        w.bits(block.toLong(), 16)
        w.bits(block.toLong(), 16)
        w.bits(minFrame.toLong(), 24)
        w.bits(maxFrame.toLong(), 24)
        w.bits(pcm.rate.toLong(), 20)
        w.bits((pcm.channels - 1).toLong(), 3)
        w.bits((pcm.depth - 1).toLong(), 5)
        // 36 bits of total samples, in two parts (bits() takes 32 at most)
        w.bits(total ushr 32, 4)
        w.bits(total, 32)
        val md5 = sum ?: ByteArray(16)
        for (b in md5) w.bits(b.toLong(), 8)
        return w.bytes.copyOf(w.size)
    }

    private fun vorbisComment(tags: List<Pair<String, String>>): ByteArray {
        // Little-endian lengths, unlike the rest of FLAC
        fun le(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())
        val vendor = "py-record".toByteArray(Charsets.UTF_8)
        var b = le(vendor.size) + vendor
        val items = tags.filter { it.second.isNotEmpty() }
        b += le(items.size)
        for ((k, v) in items) {
            val c = "$k=$v".toByteArray(Charsets.UTF_8)
            b += le(c.size) + c
        }
        return b
    }

    /** The frame number as FLAC codes it, like UTF-8 (up to 36 bits). */
    fun utf8(v: Long): ByteArray {
        if (v < 0x80) return byteArrayOf(v.toByte())
        // Cuántos bytes hacen falta: 2 llevan 11 bits, y cada uno más, 5 más
        var n = 2
        while (n < 7 && v >= (1L shl (5 * n + 1))) n++
        val out = ByteArray(n)
        var x = v
        for (i in n - 1 downTo 1) {
            out[i] = (0x80 or (x and 0x3F).toInt()).toByte()
            x = x ushr 6
        }
        val lead = (0xFF00 ushr n) and 0xFF
        out[0] = (lead or x.toInt()).toByte()
        return out
    }

    /** One frame of N samples of each channel of BLOCK into W (emptied first). */
    fun encodeFrame(w: BitWriter, enc: SubframeEncoder, block: Array<IntArray>, n: Int, channels: Int, bps: Int,
                    rate: Int, number: Long) {
        // En estéreo se miden las cuatro maneras de guardar los dos canales, y se queda la más corta
        var assignment = channels - 1
        val plans: List<SubframeEncoder.Plan>
        if (channels == 2) {
            val l = block[0]
            val r = block[1]
            val side = IntArray(n) { l[it] - r[it] }
            val mid = IntArray(n) { (l[it] + r[it]) shr 1 }
            val pl = enc.plan(l, n, bps)
            val pr = enc.plan(r, n, bps)
            val ps = enc.plan(side, n, bps + 1)
            val pm = enc.plan(mid, n, bps)
            val options = listOf(
                Triple(1, pl, pr), Triple(8, pl, ps), Triple(9, ps, pr), Triple(10, pm, ps))
            val best = options.minBy { it.second.bits + it.third.bits }
            assignment = best.first
            plans = listOf(best.second, best.third)
        } else {
            plans = (0 until channels).map { enc.plan(block[it], n, bps) }
        }

        w.reset()
        // Sync code, fixed block size
        w.bits(0xFFF8, 16)
        val sizeCode = when {
            n == 192 -> 1
            n in listOf(576, 1152, 2304, 4608) -> 2 + Integer.numberOfTrailingZeros(n / 576)
            n in listOf(256, 512, 1024, 2048, 4096, 8192, 16384, 32768) -> 8 + Integer.numberOfTrailingZeros(n / 256)
            n <= 256 -> 6
            else -> 7
        }
        w.bits(sizeCode.toLong(), 4)
        w.bits((RATE_CODES[rate] ?: 0).toLong(), 4)
        w.bits(assignment.toLong(), 4)
        w.bits((if (bps == 16) 4 else 6).toLong(), 3)
        w.bits(0, 1)
        for (b in utf8(number)) w.bits(b.toLong(), 8)
        if (sizeCode == 6) w.bits((n - 1).toLong(), 8)
        if (sizeCode == 7) w.bits((n - 1).toLong(), 16)
        w.bits(Crc.crc8(w.bytes, 0, w.size).toLong(), 8)

        for (p in plans) enc.write(w, p)
        w.align()
        w.bits(Crc.crc16(w.bytes, 0, w.size).toLong(), 16)
    }

    /** The plan and the writing of each subframe. */
    class SubframeEncoder(block: Int) {
        // Los residuos de cada orden, para no calcularlos dos veces
        private val residual = Array(5) { IntArray(block) }
        private val shifted = IntArray(block)

        /** How a channel's samples will be stored, and how many bits that takes. */
        class Plan(
            val kind: Int,                   // 0 constant, 1 verbatim, 2 fixed
            val samples: IntArray,
            val n: Int,
            val bps: Int,                    // bits per sample after the wasted ones
            val wasted: Int,
            val order: Int,
            val residual: IntArray,
            val partitionOrder: Int,
            val params: IntArray,
            val bits: Long,
        )

        /** The cheapest way to store N samples X of BPS bits. */
        fun plan(x: IntArray, n: Int, bps: Int): Plan {
            // Todas iguales: un solo valor (el silencio digital, sobre todo)
            val first = x[0]
            var same = true
            var or = 0
            for (i in 0 until n) {
                if (x[i] != first) same = false
                or = or or x[i]
            }
            if (same) return Plan(0, intArrayOf(first), n, bps, 0, 0, IntArray(0), 0, IntArray(0), 8L + bps)
            // Bits bajos siempre en cero: no se guardan
            val wasted = Integer.numberOfTrailingZeros(or)
            val b = bps - wasted
            val s = if (wasted > 0) IntArray(n) { x[it] shr wasted } else x.copyOf(n)
            val head = 8L + (if (wasted > 0) wasted else 0)
            val verbatim = head + n.toLong() * b

            // The fixed predictor with the smallest sum of residuals (orders 0 to 4)
            var bestOrder = -1
            var bestSum = Long.MAX_VALUE
            for (order in 0..minOf(4, n - 1)) {
                val r = residual[order]
                var sum = 0L
                for (i in order until n) {
                    val v = when (order) {
                        0 -> s[i]
                        1 -> s[i] - s[i - 1]
                        2 -> s[i] - 2 * s[i - 1] + s[i - 2]
                        3 -> s[i] - 3 * s[i - 1] + 3 * s[i - 2] - s[i - 3]
                        else -> s[i] - 4 * s[i - 1] + 6 * s[i - 2] - 4 * s[i - 3] + s[i - 4]
                    }
                    r[i] = v
                    sum += Math.abs(v.toLong())
                }
                if (sum < bestSum) { bestSum = sum; bestOrder = order }
            }
            if (bestOrder < 0) return Plan(1, s, n, b, wasted, 0, IntArray(0), 0, IntArray(0), verbatim)
            val r = residual[bestOrder].copyOf(n)
            val (pOrder, params, rBits) = partition(r, n, bestOrder)
            val fixed = head + bestOrder.toLong() * b + rBits
            if (fixed >= verbatim) return Plan(1, s, n, b, wasted, 0, IntArray(0), 0, IntArray(0), verbatim)
            return Plan(2, s, n, b, wasted, bestOrder, r, pOrder, params, fixed)
        }

        /** The best partition order of the residual R (from ORDER on) and the Rice parameter of each part,
         * with the bits it all takes. */
        private fun partition(r: IntArray, n: Int, order: Int): Triple<Int, IntArray, Long> {
            // Partitions must split N evenly and the first must hold more than the warm-up samples
            var maxP = 0
            while (maxP < 8 && n % (1 shl (maxP + 1)) == 0 && (n shr (maxP + 1)) > order) maxP++
            // Las sumas de los residuos (ya sin signo) en las particiones más finas; las demás suman pares
            val parts = 1 shl maxP
            val len = n shr maxP
            var sums = LongArray(parts)
            for (p in 0 until parts) {
                var sum = 0L
                for (i in maxOf(p * len, order) until (p + 1) * len) {
                    val v = r[i]
                    sum += ((v shl 1) xor (v shr 31)).toLong() and 0xFFFFFFFFL
                }
                sums[p] = sum
            }
            var best: Triple<Int, IntArray, Long>? = null
            for (p in maxP downTo 0) {
                val count = 1 shl p
                val plen = n shr p
                val params = IntArray(count)
                var bits = 0L
                for (i in 0 until count) {
                    val c = (plen - if (i == 0) order else 0).toLong()
                    // the parameter with the fewest bits for this sum (an estimate: c(k+1) + sum/2^k)
                    var bk = 0
                    var bb = Long.MAX_VALUE
                    for (k in 0..30) {
                        val cost = c * (k + 1) + (sums[i] ushr k)
                        if (cost < bb) { bb = cost; bk = k }
                    }
                    params[i] = bk
                    bits += bb
                }
                val wide = params.any { it > 14 }
                bits += 2 + 4 + count.toLong() * (if (wide) 5 else 4)
                if (best == null || bits < best.third) best = Triple(p, params, bits)
                if (p > 0) sums = LongArray(count / 2) { sums[2 * it] + sums[2 * it + 1] }
            }
            return best!!
        }

        /** Writes the subframe planned in P. */
        fun write(w: BitWriter, p: Plan) {
            val type = when (p.kind) { 0 -> 0; 1 -> 1; else -> 8 or p.order }
            w.bits(0, 1)
            w.bits(type.toLong(), 6)
            if (p.wasted > 0) {
                w.bits(1, 1)
                w.unary((p.wasted - 1).toLong())
            } else {
                w.bits(0, 1)
            }
            when (p.kind) {
                0 -> w.bits(p.samples[0].toLong(), p.bps)
                1 -> for (i in 0 until p.n) w.bits(p.samples[i].toLong(), p.bps)
                else -> {
                    for (i in 0 until p.order) w.bits(p.samples[i].toLong(), p.bps)
                    // RICE (parámetros de 4 bits) o RICE2 (de 5), si alguno pasa de 14
                    val wide = p.params.any { it > 14 }
                    w.bits((if (wide) 1 else 0).toLong(), 2)
                    w.bits(p.partitionOrder.toLong(), 4)
                    val count = 1 shl p.partitionOrder
                    val len = p.n shr p.partitionOrder
                    for (part in 0 until count) {
                        val k = p.params[part]
                        w.bits(k.toLong(), if (wide) 5 else 4)
                        for (i in maxOf(part * len, p.order) until (part + 1) * len) w.rice(p.residual[i], k)
                    }
                }
            }
        }
    }

    /** What a FLAC file in IN says of itself: the offset of STREAMINFO's body, its 34 bytes, and where the
     * first frame starts; null if it is not FLAC. */
    fun read(input: Sink): Triple<Long, ByteArray, Long>? {
        val magic = ByteBuffer.allocate(4)
        if (input.readAt(0, magic) < 4 || String(magic.array(), Charsets.US_ASCII) != "fLaC") return null
        var pos = 4L
        var info: ByteArray? = null
        while (true) {
            val h = ByteBuffer.allocate(4)
            if (input.readAt(pos, h) < 4) return null
            val type = h.get(0).toInt() and 0x7F
            val last = h.get(0).toInt() and 0x80 != 0
            val len = ((h.get(1).toInt() and 0xFF) shl 16) or ((h.get(2).toInt() and 0xFF) shl 8) or
                (h.get(3).toInt() and 0xFF)
            if (type == STREAMINFO) {
                val b = ByteBuffer.allocate(34)
                if (input.readAt(pos + 4, b) < 34) return null
                info = b.array()
            }
            pos += 4 + len
            if (last) break
        }
        return Triple(8L, info ?: return null, pos)
    }

    /** The format and length of a FLAC file, from its STREAMINFO. */
    data class Info(val rate: Int, val channels: Int, val bits: Int, val total: Long)

    fun info(input: Sink): Info? {
        val (_, b, _) = read(input) ?: return null
        fun u(i: Int) = b[i].toLong() and 0xFF
        // 20 bits of rate, 3 of channels, 5 of bits, 36 of total samples, from byte 10 on
        val rate = ((u(10) shl 12) or (u(11) shl 4) or (u(12) ushr 4)).toInt()
        val channels = ((u(12) and 0x0E) ushr 1).toInt() + 1
        val bits = (((u(12) and 1) shl 4) or (u(13) ushr 4)).toInt() + 1
        val total = ((u(13) and 0x0F) shl 32) or (u(14) shl 24) or (u(15) shl 16) or (u(16) shl 8) or u(17)
        return Info(rate, channels, bits, total)
    }

    /** Mends a FLAC cut short by a crash: cuts after the last whole frame (its two CRCs right) and puts in
     * STREAMINFO the samples that are really there (the MD5 stays at zero, "not known"). False if IN is not
     * FLAC. */
    fun repair(input: Sink): Boolean {
        val (infoAt, info, firstFrame) = read(input) ?: return false
        val block = ((info[0].toInt() and 0xFF) shl 8) or (info[1].toInt() and 0xFF)
        // El último cuadro entero está en la cola del archivo: se lee el último mega
        val tailStart = maxOf(firstFrame, input.size - (1 shl 20))
        val tail = ByteBuffer.allocate((input.size - tailStart).toInt())
        input.readAt(tailStart, tail)
        val t = tail.array()
        // Where a frame may start: the sync code and a header whose CRC-8 is right (a few may be false)
        val starts = (0 until t.size - 1).filter {
            (t[it].toInt() and 0xFF) == 0xFF && (t[it + 1].toInt() and 0xFE) == 0xF8 && frameHeader(t, it, t.size) != null
        }
        // Un cuadro nunca ocupa más que sus muestras tal cual, más su cabecera
        val channels = ((info[12].toInt() and 0x0E) ushr 1) + 1
        val longest = block * channels * 4 + 1024
        // Se prueba como final el del archivo y luego cada comienzo posible, del último hacia atrás; el primer
        // cuadro que llegue justo hasta ese final con su CRC-16 bien es el último entero
        var end = 0
        var total = 0L
        search@ for (e in listOf(t.size) + starts.reversed()) {
            for (s in starts.reversed()) {
                if (s >= e) continue
                if (e - s > longest) break
                if (e - s >= 2 && Crc.crc16(t, s, e - 2) ==
                    (((t[e - 2].toInt() and 0xFF) shl 8) or (t[e - 1].toInt() and 0xFF))) {
                    val (number, size) = frameHeader(t, s, e)!!
                    total = number * block + size
                    end = e
                    break@search
                }
            }
        }
        // (sin ningún cuadro entero en la cola, el archivo queda solo con su cabecera)
        input.truncate(if (total == 0L) firstFrame else tailStart + end)
        // Los 36 bits del total, en los bytes 13 a 17 de STREAMINFO, y la suma MD5 en cero
        val fixed = info.copyOf()
        fixed[13] = ((fixed[13].toInt() and 0xF0) or ((total ushr 32).toInt() and 0x0F)).toByte()
        for (k in 0 until 4) fixed[14 + k] = (total ushr (24 - 8 * k)).toByte()
        for (k in 18 until 34) fixed[k] = 0
        input.writeAt(infoAt, ByteBuffer.wrap(fixed))
        input.flush()
        return true
    }

    /** The frame number and the block size in the frame header at T[AT] (within T[..END]) if its CRC-8 is
     * right, else null. */
    private fun frameHeader(t: ByteArray, at: Int, end: Int): Pair<Long, Int>? {
        if (at + 6 > end) return null
        val sizeCode = (t[at + 2].toInt() and 0xF0) ushr 4
        val rateCode = t[at + 2].toInt() and 0x0F
        if (sizeCode == 0 || rateCode == 15) return null
        // El número del cuadro, codificado como UTF-8
        var p = at + 4
        val lead = t[p].toInt() and 0xFF
        var n = 0
        while (n < 8 && (lead shl n) and 0x80 != 0) n++
        if (n == 1 || n > 7) return null
        var number = if (n == 0) lead.toLong() else (lead and (0xFF ushr (n + 1))).toLong()
        val count = if (n == 0) 1 else n
        if (p + count > end) return null
        for (k in 1 until count) {
            val c = t[p + k].toInt() and 0xFF
            if (c and 0xC0 != 0x80) return null
            number = (number shl 6) or (c and 0x3F).toLong()
        }
        p += count
        val size = when (sizeCode) {
            1 -> 192
            in 2..5 -> 576 shl (sizeCode - 2)
            6 -> { if (p + 1 > end) return null; (t[p++].toInt() and 0xFF) + 1 }
            7 -> { if (p + 2 > end) return null; val v = ((t[p].toInt() and 0xFF) shl 8) or (t[p + 1].toInt() and 0xFF); p += 2; v + 1 }
            else -> 256 shl (sizeCode - 8)
        }
        // (frecuencias en la cabecera misma: 12 a 14)
        p += when (rateCode) { 12 -> 1; 13, 14 -> 2; else -> 0 }
        if (p + 1 > end || Crc.crc8(t, at, p) != (t[p].toInt() and 0xFF)) return null
        return number to size
    }
}
