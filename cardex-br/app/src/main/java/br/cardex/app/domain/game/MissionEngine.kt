package br.cardex.app.domain.game

import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/** Missões diárias: 3 por dia, sorteadas de forma determinística pela data. */
object MissionEngine {
    const val MISSIONS_PER_DAY = 3

    sealed interface Rule {
        data object AnyCar : Rule
        data class BodyType(val keyword: String) : Rule
        data class MinRarity(val rarity: Rarity) : Rule
        data object NewModel : Rule
        data object DistinctMakes : Rule
        data class Color(val color: String) : Rule
    }

    data class Mission(
        val id: String,
        val title: String,
        val target: Int,
        val reward: Int,
        val rule: Rule,
    )

    data class MissionProgress(val mission: Mission, val progress: Int) {
        val completed: Boolean get() = progress >= mission.target
    }

    val pool: List<Mission> = listOf(
        Mission("scan_3", "Escaneie 3 carros", 3, 40, Rule.AnyCar),
        Mission("scan_5", "Escaneie 5 carros", 5, 70, Rule.AnyCar),
        Mission("suv_1", "Encontre um SUV", 1, 30, Rule.BodyType("SUV")),
        Mission("hatch_2", "Encontre 2 hatches", 2, 30, Rule.BodyType("Hatch")),
        Mission("sedan_1", "Encontre um sedã", 1, 30, Rule.BodyType("Sedã")),
        Mission("pickup_1", "Encontre uma picape", 1, 35, Rule.BodyType("Picape")),
        Mission("rare_1", "Capture um carro Raro ou superior", 1, 80, Rule.MinRarity(Rarity.RARO)),
        Mission("uncommon_2", "Capture 2 carros Incomuns ou superiores", 2, 50, Rule.MinRarity(Rarity.INCOMUM)),
        Mission("new_1", "Descubra um modelo inédito", 1, 50, Rule.NewModel),
        Mission("new_3", "Descubra 3 modelos inéditos", 3, 100, Rule.NewModel),
        Mission("makes_3", "Escaneie 3 marcas diferentes", 3, 50, Rule.DistinctMakes),
        Mission("red_1", "Encontre um carro vermelho", 1, 30, Rule.Color("Vermelho")),
        Mission("white_2", "Encontre 2 carros brancos", 2, 25, Rule.Color("Branco")),
        Mission("blue_1", "Encontre um carro azul", 1, 30, Rule.Color("Azul")),
    )

    fun missionsFor(date: LocalDate): List<Mission> =
        pool.shuffled(Random(date.toEpochDay())).take(MISSIONS_PER_DAY)

    fun progressFor(
        date: LocalDate,
        allCars: List<GarageCar>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<MissionProgress> {
        val today = allCars.filter { it.capturedAt.atZone(zone).toLocalDate() == date }
        val keysBefore = allCars
            .filter { it.capturedAt.atZone(zone).toLocalDate().isBefore(date) }
            .map { it.collectionKey }
            .toSet()
        return missionsFor(date).map { MissionProgress(it, evaluate(it.rule, today, keysBefore)) }
    }

    private fun evaluate(rule: Rule, today: List<GarageCar>, keysBefore: Set<String>): Int = when (rule) {
        Rule.AnyCar -> today.size
        is Rule.BodyType -> today.count { car ->
            listOfNotNull(car.bodyType, car.category).any { it.contains(rule.keyword, ignoreCase = true) }
        }
        is Rule.MinRarity -> today.count { it.rarity >= rule.rarity }
        Rule.NewModel -> today.map { it.collectionKey }.filter { it !in keysBefore }.distinct().size
        Rule.DistinctMakes -> today.map { it.make.lowercase() }.distinct().size
        is Rule.Color -> today.count { it.color.equals(rule.color, ignoreCase = true) }
    }
}
