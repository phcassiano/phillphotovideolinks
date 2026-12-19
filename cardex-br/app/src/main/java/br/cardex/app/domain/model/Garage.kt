package br.cardex.app.domain.model

import java.time.Instant

/** Um carro salvo na garagem virtual. */
data class GarageCar(
    val id: Long,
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
    val points: Int,
    val manuallyEdited: Boolean,
    val imagePath: String?,
    val city: String?,
    val capturedAt: Instant,
) {
    val displayName: String get() = "$make $model"
    /** Chave de coleção: mesmo modelo = mesma "carta" da coleção. */
    val collectionKey: String get() = collectionKey(make, model)

    companion object {
        fun collectionKey(make: String, model: String): String =
            "${make.trim().lowercase()}|${model.trim().lowercase()}"
    }
}
