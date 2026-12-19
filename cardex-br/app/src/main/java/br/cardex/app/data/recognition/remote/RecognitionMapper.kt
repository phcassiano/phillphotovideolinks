package br.cardex.app.data.recognition.remote

import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.VehicleAlternative
import br.cardex.app.domain.model.VehicleRecognition
import br.cardex.app.domain.model.VehicleSpecs
import br.cardex.app.domain.model.YearRange

object RecognitionMapper {
    fun toOutcome(dto: RecognizeResponseDto, clientScanId: String): RecognitionOutcome {
        if ((dto.vehicleCount ?: 1) > 1) return RecognitionOutcome.MultipleVehicles
        if (!dto.isVehicle || dto.make.isNullOrBlank() || dto.model.isNullOrBlank()) {
            return RecognitionOutcome.NoVehicle
        }
        val years = dto.yearRange?.let { yr ->
            val start = yr.start ?: yr.end
            val end = yr.end ?: yr.start
            if (start != null && end != null) YearRange(minOf(start, end), maxOf(start, end)) else null
        }
        val value = dto.estimatedValue?.let { v ->
            if (v.min != null && v.max != null && (v.currency == null || v.currency == "BRL")) {
                ValueEstimate(
                    minBrl = minOf(v.min, v.max),
                    maxBrl = maxOf(v.min, v.max),
                    sourceLabel = v.sourceLabel ?: "Estimativa por IA",
                    // Garante o aviso mesmo que o servidor esqueça de mandar.
                    disclaimer = v.disclaimer?.takeIf { it.isNotBlank() } ?: ValueEstimate.DEFAULT_DISCLAIMER,
                )
            } else null
        }
        return RecognitionOutcome.Success(
            VehicleRecognition(
                scanId = dto.scanId ?: clientScanId,
                make = dto.make.trim(),
                model = dto.model.trim(),
                generation = dto.generation?.takeIf { it.isNotBlank() },
                yearRange = years,
                category = dto.category?.takeIf { it.isNotBlank() } ?: dto.bodyType ?: "Não informada",
                bodyType = dto.bodyType,
                color = dto.color,
                confidence = dto.confidence.coerceIn(0f, 1f),
                rarity = Rarity.parse(dto.rarity) ?: Rarity.COMUM,
                value = value,
                specs = dto.specs?.let { VehicleSpecs(it.seats, it.doors, it.fuel, it.transmission, it.engine) }
                    ?: VehicleSpecs(),
                alternatives = dto.alternatives.map { VehicleAlternative(it.make, it.model, it.confidence.coerceIn(0f, 1f)) },
            )
        )
    }
}
