package br.cardex.app.domain.valuation

import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.YearRange

/**
 * Interface futura para estimar valor de mercado a partir de uma fonte
 * licenciada (por exemplo, uma API paga ou um backend próprio).
 *
 * IMPORTANTE: não implementar scraping da Tabela FIPE ou de qualquer site.
 * Enquanto não houver fonte licenciada, o app usa a estimativa que já vem do
 * reconhecimento (rotulada como "Estimativa por IA").
 */
interface VehicleValuation {
    suspend fun estimate(make: String, model: String, years: YearRange?): ValueEstimate?
}

/** Implementação atual: não consulta nada, devolve a estimativa recebida. */
class PassThroughVehicleValuation : VehicleValuation {
    override suspend fun estimate(make: String, model: String, years: YearRange?): ValueEstimate? = null
}
