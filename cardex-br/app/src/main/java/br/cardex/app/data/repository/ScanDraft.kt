package br.cardex.app.data.repository

import br.cardex.app.data.recognition.VehicleCatalog
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.VehicleRecognition
import br.cardex.app.domain.model.YearRange

/** O que será salvo: o reconhecimento, possivelmente corrigido pelo usuário. */
data class ScanDraft(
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
    val manuallyEdited: Boolean,
) {
    companion object {
        fun from(r: VehicleRecognition) = ScanDraft(
            scanId = r.scanId, make = r.make, model = r.model, generation = r.generation,
            yearRange = r.yearRange, category = r.category, bodyType = r.bodyType, color = r.color,
            confidence = r.confidence, rarity = r.rarity, value = r.value, manuallyEdited = false,
        )
    }

    /**
     * Aplica uma correção manual. Raridade e valor passam a vir do catálogo
     * (ou Comum/sem valor, se o modelo não estiver no catálogo), para que a
     * correção não possa ser usada para "inventar" um carro lendário.
     */
    fun withManualCorrection(make: String, model: String, years: YearRange?): ScanDraft {
        val sameAsRecognized = make.equals(this.make, true) && model.equals(this.model, true)
        if (sameAsRecognized && years == yearRange) return this
        val entry = VehicleCatalog.find(make, model)
        return copy(
            make = make.trim(),
            model = model.trim(),
            yearRange = years,
            generation = if (sameAsRecognized) generation else entry?.generation,
            category = entry?.category ?: if (sameAsRecognized) category else "Não verificada",
            bodyType = entry?.bodyType ?: if (sameAsRecognized) bodyType else null,
            rarity = if (sameAsRecognized) rarity else entry?.rarity ?: Rarity.COMUM,
            value = if (sameAsRecognized) value else entry?.let {
                ValueEstimate(it.valueMin, it.valueMax, sourceLabel = "Faixa de referência do catálogo")
            },
            manuallyEdited = true,
        )
    }

    /** Usuário escolheu uma alternativa sugerida pela própria IA: não conta como correção manual. */
    fun withAlternative(make: String, model: String, confidence: Float): ScanDraft =
        withManualCorrection(make, model, yearRange).copy(manuallyEdited = false, confidence = confidence)
}
