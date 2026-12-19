package br.cardex.app.domain

import br.cardex.app.UTC
import br.cardex.app.car
import br.cardex.app.domain.game.AchievementEngine
import br.cardex.app.domain.game.MissionEngine
import br.cardex.app.domain.model.Rarity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MissionAndAchievementTest {
    private val today = LocalDate.of(2026, 12, 19)

    @Test fun `missoes do dia sao deterministicas e distintas`() {
        val a = MissionEngine.missionsFor(today)
        assertEquals(a, MissionEngine.missionsFor(today))
        assertEquals(MissionEngine.MISSIONS_PER_DAY, a.map { it.id }.distinct().size)
    }

    @Test fun `missoes mudam ao longo dos dias`() {
        val sets = (0L until 14L).map { MissionEngine.missionsFor(today.plusDays(it)).map { m -> m.id }.toSet() }.toSet()
        assertTrue(sets.size > 1)
    }

    @Test fun `progresso so conta carros de hoje e modelos ineditos`() {
        val cars = listOf(
            car("Fiat", "Uno", day = today.minusDays(1)),
            car("Fiat", "Uno", day = today, bodyType = "Hatch", color = "Vermelho"),
            car("Toyota", "Hilux", Rarity.INCOMUM, day = today, bodyType = "Picape"),
            car("Ford", "Mustang", Rarity.EPICO, day = today, bodyType = "Esportivo"),
        )
        val progress = MissionEngine.progressFor(today, cars, UTC)
        assertEquals(MissionEngine.MISSIONS_PER_DAY, progress.size)
        progress.forEach { p ->
            val expected = when (p.mission.id) {
                "scan_3", "scan_5" -> 3
                "pickup_1" -> 1
                "hatch_2" -> 1
                "suv_1", "sedan_1" -> 0
                "rare_1" -> 1
                "uncommon_2" -> 2
                "new_1", "new_3" -> 2 // Uno já existia ontem
                "makes_3" -> 3
                "red_1" -> 1
                "white_2" -> 2
                "blue_1" -> 0
                else -> error("missão desconhecida ${p.mission.id}")
            }
            assertEquals(p.mission.id, expected, p.progress)
        }
    }

    @Test fun `conquistas por estatisticas`() {
        val cars = listOf(
            car("Fiat", "Uno"), car("Fiat", "Uno"), car("Puma", "GTE", Rarity.LENDARIO, color = "Amarelo"),
        )
        val stats = AchievementEngine.statsOf(cars, bestStreak = 3)
        assertEquals(3, stats.totalCars)
        assertEquals(2, stats.distinctModels)
        assertEquals(2, stats.distinctMakes)
        assertEquals(Rarity.LENDARIO, stats.highestRarity)
        val p = AchievementEngine.progress(stats).associateBy { it.achievement.id }
        assertTrue(p.getValue("first_scan").unlocked)
        assertTrue(p.getValue("rare").unlocked)
        assertTrue(p.getValue("epic").unlocked)
        assertTrue(p.getValue("legendary").unlocked)
        assertTrue(p.getValue("streak_3").unlocked)
        assertFalse(p.getValue("streak_7").unlocked)
        assertFalse(p.getValue("cars_10").unlocked)
        assertEquals(3, p.getValue("cars_10").progress)
    }

    @Test fun `colecao vazia nao desbloqueia nada`() {
        val p = AchievementEngine.progress(AchievementEngine.statsOf(emptyList(), 0))
        assertTrue(p.none { it.unlocked })
    }
}
