package br.cardex.app.domain

import br.cardex.app.domain.game.LevelCalculator
import br.cardex.app.domain.game.StreakCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LevelAndStreakTest {
    @Test fun `limiares de nivel`() {
        assertEquals(1, LevelCalculator.levelFor(0).number)
        assertEquals(1, LevelCalculator.levelFor(99).number)
        assertEquals(2, LevelCalculator.levelFor(100).number)
        assertEquals(3, LevelCalculator.levelFor(300).number)
        assertEquals(5, LevelCalculator.levelFor(1000).number)
        assertEquals(1, LevelCalculator.levelFor(-50).number)
    }

    @Test fun `progresso dentro do nivel`() {
        val l = LevelCalculator.levelFor(200) // nível 2: 100..300
        assertEquals(0.5f, l.progress, 0.001f)
        assertEquals(100, l.xpToNext)
    }

    private val today = LocalDate.of(2026, 12, 19)
    private fun d(n: Long) = today.minusDays(n)

    @Test fun `sequencia vazia`() {
        assertEquals(StreakCalculator.Streak(0, 0, false), StreakCalculator.compute(emptyList(), today))
    }

    @Test fun `sequencia termina hoje`() {
        val s = StreakCalculator.compute(listOf(d(0), d(1), d(2), d(5)), today)
        assertEquals(3, s.current)
        assertEquals(3, s.best)
        assertTrue(s.activeToday)
    }

    @Test fun `sequencia continua viva se o ultimo dia foi ontem`() {
        val s = StreakCalculator.compute(listOf(d(1), d(2)), today)
        assertEquals(2, s.current)
        assertFalse(s.activeToday)
    }

    @Test fun `sequencia quebrada`() {
        val s = StreakCalculator.compute(listOf(d(2), d(3), d(4), d(5)), today)
        assertEquals(0, s.current)
        assertEquals(4, s.best)
    }

    @Test fun `sequencia apos scan de hoje`() {
        assertEquals(3, StreakCalculator.streakAfterScan(listOf(d(1), d(2)), today))
        assertEquals(1, StreakCalculator.streakAfterScan(listOf(d(3)), today))
    }
}
