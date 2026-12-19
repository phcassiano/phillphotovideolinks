package br.cardex.app.domain.model

/** Faixa de valor estimada em reais. Nunca é uma avaliação oficial. */
data class ValueEstimate(
    val minBrl: Long,
    val maxBrl: Long,
    val sourceLabel: String = "Estimativa por IA",
    val disclaimer: String = DEFAULT_DISCLAIMER,
) {
    companion object {
        const val DEFAULT_DISCLAIMER = "Valor estimado. Não é avaliação oficial."
    }
}

data class YearRange(val start: Int, val end: Int) {
    val label: String get() = if (start == end) "$start" else "$start–$end"
}

data class VehicleSpecs(
    val seats: Int? = null,
    val doors: Int? = null,
    val fuel: String? = null,
    val transmission: String? = null,
    val engine: String? = null,
)

data class VehicleAlternative(
    val make: String,
    val model: String,
    val confidence: Float,
)

/** Resultado do reconhecimento de UM veículo. */
data class VehicleRecognition(
    val scanId: String,
    val make: String,
    val model: String,
    val generation: String?,
    val yearRange: YearRange?,
    val category: String,
    val bodyType: String?,
    val color: String?,
    val confidence: Float,
    val rarity: Rarity,
    val value: ValueEstimate?,
    val specs: VehicleSpecs = VehicleSpecs(),
    val alternatives: List<VehicleAlternative> = emptyList(),
) {
    val isLowConfidence: Boolean get() = confidence < LOW_CONFIDENCE_THRESHOLD
    val displayName: String get() = "$make $model"

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.6f
    }
}

/** Todos os desfechos possíveis de um scan. A UI trata cada um explicitamente. */
sealed interface RecognitionOutcome {
    data class Success(val recognition: VehicleRecognition) : RecognitionOutcome
    data object NoVehicle : RecognitionOutcome
    data object MultipleVehicles : RecognitionOutcome
    data object Offline : RecognitionOutcome
    data object Timeout : RecognitionOutcome
    data class ServerError(val code: Int?, val message: String? = null) : RecognitionOutcome
    data object NotConfigured : RecognitionOutcome
}

/** Problemas de qualidade detectados localmente, antes de qualquer envio. */
enum class ImageQualityIssue(val message: String) {
    TOO_DARK("A imagem ficou escura demais."),
    TOO_BLURRY("A imagem parece tremida ou fora de foco."),
}
