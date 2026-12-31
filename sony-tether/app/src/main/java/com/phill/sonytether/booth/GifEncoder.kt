package com.phill.sonytether.booth

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/**
 * GIF animado feito no aparelho, sem biblioteca: uma paleta de 256 cores para todos os quadros
 * (corte pela mediana sobre as cores de todos eles, então não pisca de um quadro para outro),
 * compressão LZW e repetição infinita.
 */
object GifEncoder {
    /** [frames] todos do mesmo tamanho; [delayMs] o tempo de cada um (o GIF conta em centésimos). */
    fun encode(frames: List<Bitmap>, delayMs: List<Int>): ByteArray {
        require(frames.isNotEmpty()) { "GIF sem quadros" }
        val w = frames[0].width
        val h = frames[0].height
        val pixels = frames.map { f ->
            IntArray(w * h).also { f.getPixels(it, 0, w, 0, 0, w, h) }
        }
        val palette = palette(pixels)
        val lookup = lookup(palette)
        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        short(out, w)
        short(out, h)
        out.write(0xF7) // tabela global de 256 cores
        out.write(0)
        out.write(0)
        for (i in 0 until 256) {
            val c = palette.getOrElse(i) { 0 }
            out.write((c shr 16) and 0xFF)
            out.write((c shr 8) and 0xFF)
            out.write(c and 0xFF)
        }
        // Repete para sempre (extensão NETSCAPE2.0).
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
        val indexes = ByteArray(w * h)
        pixels.forEachIndexed { f, px ->
            val cs = ((delayMs.getOrElse(f) { delayMs.last() } + 5) / 10).coerceAtLeast(2)
            out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04))
            short(out, cs)
            out.write(0)
            out.write(0)
            out.write(0x2C)
            short(out, 0)
            short(out, 0)
            short(out, w)
            short(out, h)
            out.write(0)
            for (i in px.indices) {
                val c = px[i]
                indexes[i] = lookup[((c shr 9) and 0x7C00) or ((c shr 6) and 0x3E0) or ((c shr 3) and 0x1F)]
            }
            lzw(out, indexes)
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun short(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }

    /** Paleta pelo corte da mediana sobre um histograma de cores de 15 bits (5 por canal). */
    fun palette(frames: List<IntArray>): IntArray {
        val hist = IntArray(32768)
        val step = maxOf(1, frames.sumOf { it.size } / 400_000)
        for (px in frames) {
            var i = 0
            while (i < px.size) {
                val c = px[i]
                hist[((c shr 9) and 0x7C00) or ((c shr 6) and 0x3E0) or ((c shr 3) and 0x1F)]++
                i += step
            }
        }
        val colors = (0 until 32768).filter { hist[it] > 0 }.toIntArray()
        if (colors.isEmpty()) return intArrayOf(0)
        val boxes = ArrayList<IntArray>().apply { add(colors) }
        while (boxes.size < 256) {
            // Corta a caixa mais "pesada" que ainda tem mais de uma cor, no canal mais espalhado.
            val idx = boxes.indices.filter { boxes[it].size > 1 }.maxByOrNull { b -> boxes[b].sumOf { hist[it].toLong() } * spread(boxes[b]) } ?: break
            val box = boxes.removeAt(idx)
            val ch = channelToSplit(box)
            val sorted = box.sortedBy { channel(it, ch) }.toIntArray()
            val total = sorted.sumOf { hist[it].toLong() }
            var acc = 0L
            var cut = 1
            for (k in sorted.indices) {
                acc += hist[sorted[k]]
                if (acc * 2 >= total) {
                    cut = (k + 1).coerceIn(1, sorted.size - 1)
                    break
                }
            }
            boxes += sorted.copyOfRange(0, cut)
            boxes += sorted.copyOfRange(cut, sorted.size)
        }
        return IntArray(boxes.size) { b ->
            var r = 0L
            var g = 0L
            var bl = 0L
            var n = 0L
            for (c in boxes[b]) {
                val k = hist[c].toLong()
                r += channel(c, 0) * k
                g += channel(c, 1) * k
                bl += channel(c, 2) * k
                n += k
            }
            fun to8(v: Long) = ((v / n) * 255 / 31).toInt()
            (to8(r) shl 16) or (to8(g) shl 8) or to8(bl)
        }
    }

    private fun channel(c15: Int, ch: Int) = when (ch) {
        0 -> (c15 shr 10) and 31
        1 -> (c15 shr 5) and 31
        else -> c15 and 31
    }

    private fun range(box: IntArray, ch: Int): Int {
        var lo = 31
        var hi = 0
        for (c in box) {
            val v = channel(c, ch)
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        return hi - lo
    }

    private fun spread(box: IntArray) = maxOf(range(box, 0), range(box, 1), range(box, 2)) + 1
    private fun channelToSplit(box: IntArray) = (0..2).maxByOrNull { range(box, it) } ?: 0

    /** Para cada cor de 15 bits, o índice da cor mais próxima da paleta. */
    private fun lookup(palette: IntArray): ByteArray {
        val table = ByteArray(32768)
        for (c in 0 until 32768) {
            val r = channel(c, 0) * 255 / 31
            val g = channel(c, 1) * 255 / 31
            val b = channel(c, 2) * 255 / 31
            var best = 0
            var bestD = Int.MAX_VALUE
            for (i in palette.indices) {
                val p = palette[i]
                val dr = ((p shr 16) and 0xFF) - r
                val dg = ((p shr 8) and 0xFF) - g
                val db = (p and 0xFF) - b
                val d = 3 * dr * dr + 4 * dg * dg + 2 * db * db
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            table[c] = best.toByte()
        }
        return table
    }

    /** Compressão LZW do GIF (código mínimo de 8 bits), em blocos de até 255 bytes. */
    private fun lzw(out: ByteArrayOutputStream, data: ByteArray) {
        out.write(8)
        val blocks = Blocks(out)
        val clear = 256
        val eoi = 257
        var nBits = 9
        var maxCode = 511
        var next = 258
        var clearFlag = false
        val dict = HashMap<Int, Int>(8192)
        fun emit(code: Int) {
            blocks.bits(code, nBits)
            if (clearFlag) {
                nBits = 9
                maxCode = 511
                clearFlag = false
            } else if (next > maxCode) {
                nBits++
                maxCode = if (nBits == 12) 4096 else (1 shl nBits) - 1
            }
        }
        emit(clear)
        var prefix = data[0].toInt() and 0xFF
        for (i in 1 until data.size) {
            val k = data[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            val code = dict[key]
            if (code != null) {
                prefix = code
                continue
            }
            emit(prefix)
            if (next < 4096) {
                dict[key] = next++
            } else {
                dict.clear()
                next = 258
                clearFlag = true
                emit(clear)
            }
            prefix = k
        }
        emit(prefix)
        emit(eoi)
        blocks.finish()
    }

    private class Blocks(val out: ByteArrayOutputStream) {
        private val block = ByteArray(255)
        private var size = 0
        private var acc = 0
        private var count = 0

        fun bits(code: Int, n: Int) {
            acc = acc or (code shl count)
            count += n
            while (count >= 8) {
                byte(acc and 0xFF)
                acc = acc ushr 8
                count -= 8
            }
        }

        private fun byte(b: Int) {
            block[size++] = b.toByte()
            if (size == 255) flush()
        }

        private fun flush() {
            if (size == 0) return
            out.write(size)
            out.write(block, 0, size)
            size = 0
        }

        fun finish() {
            if (count > 0) byte(acc and 0xFF)
            acc = 0
            count = 0
            flush()
            out.write(0)
        }
    }

    /**
     * Quadro YUV_420_888 da câmera para ARGB, já girado de pé ([rotation] 0/90/180/270).
     * Os planos podem vir com passo de linha e de pixel quaisquer (cada aparelho entrega de um jeito).
     */
    fun yuvToArgb(
        w: Int, h: Int,
        y: ByteArray, yRow: Int,
        u: ByteArray, v: ByteArray, uvRow: Int, uvPixel: Int,
        rotation: Int,
    ): Pair<IntArray, Pair<Int, Int>> {
        val (ow, oh) = if (rotation % 180 == 0) w to h else h to w
        val out = IntArray(ow * oh)
        for (j in 0 until h) {
            val yr = j * yRow
            val uvr = (j shr 1) * uvRow
            for (i in 0 until w) {
                val yy = (y[yr + i].toInt() and 0xFF) - 16
                val uvi = uvr + (i shr 1) * uvPixel
                val uu = (u[uvi].toInt() and 0xFF) - 128
                val vv = (v[uvi].toInt() and 0xFF) - 128
                val c = 1192 * yy.coerceAtLeast(0)
                val r = ((c + 1634 * vv) shr 10).coerceIn(0, 255)
                val g = ((c - 833 * vv - 400 * uu) shr 10).coerceIn(0, 255)
                val b = ((c + 2066 * uu) shr 10).coerceIn(0, 255)
                val (x, yo) = when (rotation) {
                    90 -> (h - 1 - j) to i
                    180 -> (w - 1 - i) to (h - 1 - j)
                    270 -> j to (w - 1 - i)
                    else -> i to j
                }
                out[yo * ow + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out to (ow to oh)
    }
}
