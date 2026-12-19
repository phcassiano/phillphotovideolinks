package br.cardex.app.domain.game

import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity

/** Conquistas permanentes, calculadas a partir da coleção. */
object AchievementEngine {

    data class Stats(
        val totalCars: Int,
        val distinctModels: Int,
        val distinctMakes: Int,
        val distinctBodyTypes: Int,
        val distinctColors: Int,
        val highestRarity: Rarity?,
        val bestStreak: Int,
    )

    data class Achievement(
        val id: String,
        val title: String,
        val description: String,
        val target: Int,
        val reward: Int,
        val progressOf: (Stats) -> Int,
    )

    data class AchievementProgress(val achievement: Achievement, val progress: Int) {
        val unlocked: Boolean get() = progress >= achievement.target
    }

    private fun rarityReached(stats: Stats, r: Rarity): Int = if (stats.highestRarity != null && stats.highestRarity >= r) 1 else 0

    val all: List<Achievement> = listOf(
        Achievement("first_scan", "Primeira captura", "Salve seu primeiro carro na garagem.", 1, 20) { it.totalCars },
        Achievement("cars_10", "Garagem cheia", "Salve 10 carros.", 10, 60) { it.totalCars },
        Achievement("cars_50", "Pátio lotado", "Salve 50 carros.", 50, 250) { it.totalCars },
        Achievement("models_25", "Enciclopédia ambulante", "Colecione 25 modelos diferentes.", 25, 200) { it.distinctModels },
        Achievement("makes_5", "Multimarcas", "Colecione carros de 5 marcas.", 5, 60) { it.distinctMakes },
        Achievement("makes_10", "Salão do automóvel", "Colecione carros de 10 marcas.", 10, 150) { it.distinctMakes },
        Achievement("rare", "Olho clínico", "Capture um carro Raro.", 1, 50) { rarityReached(it, Rarity.RARO) },
        Achievement("epic", "Achado épico", "Capture um carro Épico.", 1, 120) { rarityReached(it, Rarity.EPICO) },
        Achievement("legendary", "Lenda viva", "Capture um carro Lendário.", 1, 300) { rarityReached(it, Rarity.LENDARIO) },
        Achievement("streak_3", "Constância", "Mantenha uma sequência de 3 dias.", 3, 40) { it.bestStreak },
        Achievement("streak_7", "Semana completa", "Mantenha uma sequência de 7 dias.", 7, 120) { it.bestStreak },
        Achievement("bodies_5", "Todo tipo de carroceria", "Colecione 5 tipos de carroceria.", 5, 80) { it.distinctBodyTypes },
        Achievement("colors_6", "Paleta completa", "Colecione carros de 6 cores.", 6, 60) { it.distinctColors },
    )

    fun statsOf(cars: List<GarageCar>, bestStreak: Int): Stats = Stats(
        totalCars = cars.size,
        distinctModels = cars.map { it.collectionKey }.distinct().size,
        distinctMakes = cars.map { it.make.lowercase() }.distinct().size,
        distinctBodyTypes = cars.mapNotNull { it.bodyType?.lowercase() }.distinct().size,
        distinctColors = cars.mapNotNull { it.color?.lowercase() }.distinct().size,
        highestRarity = cars.maxOfOrNull { it.rarity },
        bestStreak = bestStreak,
    )

    fun progress(stats: Stats): List<AchievementProgress> =
        all.map { AchievementProgress(it, it.progressOf(stats).coerceAtMost(it.target)) }
}
