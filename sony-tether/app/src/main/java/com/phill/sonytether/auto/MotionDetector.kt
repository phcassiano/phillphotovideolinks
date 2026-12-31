package com.phill.sonytether.auto

import kotlin.math.abs

/**
 * Detector por movimento, sem modelo: compara cada quadro (o canal de brilho) com o fundo
 * aprendido e junta os pontos que mudaram em caixas. Bom com o celular parado no tripé; vê
 * várias pessoas ao mesmo tempo. Não sabe se é gente: a altura mínima e a zona filtram.
 */
class MotionDetector(private val gridW: Int = 160, private val gridH: Int = 120) {
    private var background: FloatArray? = null
    private val small = FloatArray(gridW * gridH)
    private val mask = BooleanArray(gridW * gridH)
    private val label = IntArray(gridW * gridH)
    private val stack = IntArray(gridW * gridH)

    /** 0 (pouco sensível) a 1 (muito sensível). */
    var sensitivity = 0.5f

    fun reset() {
        background = null
    }

    /**
     * [y] é o plano de brilho do quadro ([width]×[height], [rowStride] bytes por linha).
     * As caixas saem nas coordenadas do quadro (0..1), antes de girar para a tela.
     */
    fun detect(y: ByteArray, width: Int, height: Int, rowStride: Int = width): List<Box> {
        for (gy in 0 until gridH) {
            val row = (gy * height / gridH) * rowStride
            for (gx in 0 until gridW) small[gy * gridW + gx] = (y[row + gx * width / gridW].toInt() and 0xFF).toFloat()
        }
        val bg = background ?: small.copyOf().also { background = it; return emptyList() }
        val threshold = 12f + (1f - sensitivity.coerceIn(0f, 1f)) * 40f
        for (i in small.indices) {
            mask[i] = abs(small[i] - bg[i]) > threshold
            // O fundo aprende devagar (luz mudando, sombra do sol), mais devagar onde há movimento.
            bg[i] += (small[i] - bg[i]) * if (mask[i]) 0.01f else 0.06f
        }
        java.util.Arrays.fill(label, 0)
        val boxes = ArrayList<Box>()
        val minArea = gridW * gridH / 400
        var next = 1
        for (start in mask.indices) {
            if (!mask[start] || label[start] != 0) continue
            var top = 0
            stack[top++] = start
            label[start] = next
            var count = 0
            var minX = gridW; var maxX = 0; var minY = gridH; var maxY = 0
            while (top > 0) {
                val i = stack[--top]
                count++
                val x = i % gridW
                val yy = i / gridW
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (yy < minY) minY = yy
                if (yy > maxY) maxY = yy
                // Vizinhos a até 2 células: junta braço, tronco e perna de uma mesma pessoa.
                for (dy in -2..2) for (dx in -2..2) {
                    val nx = x + dx
                    val ny = yy + dy
                    if (nx < 0 || ny < 0 || nx >= gridW || ny >= gridH) continue
                    val j = ny * gridW + nx
                    if (mask[j] && label[j] == 0) {
                        label[j] = next
                        stack[top++] = j
                    }
                }
            }
            next++
            if (count < minArea) continue
            val area = (maxX - minX + 1) * (maxY - minY + 1)
            boxes += Box(
                minX.toFloat() / gridW, minY.toFloat() / gridH, (maxX + 1f) / gridW, (maxY + 1f) / gridH,
                (count.toFloat() / area * 2f).coerceIn(0f, 1f),
            )
        }
        // Mudou a imagem inteira (luz acendeu, alguém mexeu no tripé): não é pessoa.
        if (boxes.sumOf { ((it.right - it.left) * (it.bottom - it.top)).toDouble() } > 0.7) {
            reset()
            return emptyList()
        }
        return boxes
    }

    companion object {
        /** Gira uma caixa do quadro da câmera ([degrees] no sentido horário) para ficar de pé como na tela. */
        fun rotate(b: Box, degrees: Int): Box = when ((degrees % 360 + 360) % 360) {
            90 -> Box(1 - b.bottom, b.left, 1 - b.top, b.right, b.confidence)
            180 -> Box(1 - b.right, 1 - b.bottom, 1 - b.left, 1 - b.top, b.confidence)
            270 -> Box(b.top, 1 - b.right, b.bottom, 1 - b.left, b.confidence)
            else -> b
        }
    }
}
