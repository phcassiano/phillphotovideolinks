package br.cardex.app.data.privacy

import br.cardex.app.domain.model.ImageQualityIssue

/**
 * Checagem local e barata de qualidade, sobre uma matriz de luminância (0..255).
 * - Escura: luminância média baixa.
 * - Borrada: variância do Laplaciano baixa (pouca borda nítida).
 */
object ImageQualityAnalyzer {
    const val DARK_MEAN_THRESHOLD = 35.0
    const val BLUR_VARIANCE_THRESHOLD = 25.0

    data class Metrics(val meanLuminance: Double, val laplacianVariance: Double)

    fun metrics(luma: IntArray, width: Int, height: Int): Metrics {
        require(luma.size == width * height)
        val mean = luma.average()
        if (width < 3 || height < 3) return Metrics(mean, 0.0)
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val lap = (luma[i - 1] + luma[i + 1] + luma[i - width] + luma[i + width] - 4 * luma[i]).toDouble()
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        val m = sum / n
        return Metrics(mean, sumSq / n - m * m)
    }

    fun issueOf(metrics: Metrics): ImageQualityIssue? = when {
        metrics.meanLuminance < DARK_MEAN_THRESHOLD -> ImageQualityIssue.TOO_DARK
        metrics.laplacianVariance < BLUR_VARIANCE_THRESHOLD -> ImageQualityIssue.TOO_BLURRY
        else -> null
    }
}
