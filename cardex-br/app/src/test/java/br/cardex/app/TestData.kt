package br.cardex.app

import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity
import java.time.LocalDate
import java.time.ZoneOffset

val UTC: ZoneOffset = ZoneOffset.UTC

fun car(
    make: String = "Fiat",
    model: String = "Uno",
    rarity: Rarity = Rarity.COMUM,
    day: LocalDate = LocalDate.of(2026, 12, 19),
    bodyType: String? = "Hatch",
    color: String? = "Branco",
    points: Int = 10,
    id: Long = 0,
) = GarageCar(
    id = id, scanId = "s$id", make = make, model = model, generation = null, yearRange = null,
    category = bodyType ?: "", bodyType = bodyType, color = color, confidence = 0.9f, rarity = rarity,
    value = null, points = points, manuallyEdited = false, imagePath = null, city = null,
    capturedAt = day.atTime(12, 0).toInstant(UTC),
)
