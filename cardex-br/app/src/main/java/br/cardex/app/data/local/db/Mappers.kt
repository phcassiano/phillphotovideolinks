package br.cardex.app.data.local.db

import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.YearRange
import java.time.Instant

fun CarEntity.toDomain(): GarageCar = GarageCar(
    id = id,
    scanId = scanId,
    make = make,
    model = model,
    generation = generation,
    yearRange = if (yearStart != null && yearEnd != null) YearRange(yearStart, yearEnd) else null,
    category = category,
    bodyType = bodyType,
    color = color,
    confidence = confidence,
    rarity = Rarity.parse(rarity) ?: Rarity.COMUM,
    value = if (valueMinBrl != null && valueMaxBrl != null) {
        ValueEstimate(
            minBrl = valueMinBrl,
            maxBrl = valueMaxBrl,
            sourceLabel = valueSourceLabel ?: "Estimativa por IA",
            disclaimer = valueDisclaimer ?: ValueEstimate.DEFAULT_DISCLAIMER,
        )
    } else null,
    points = points,
    manuallyEdited = manuallyEdited,
    imagePath = imagePath,
    city = city,
    capturedAt = Instant.ofEpochMilli(capturedAt),
)
