package br.cardex.app.domain

import br.cardex.app.domain.game.ScoringEngine
import br.cardex.app.domain.model.Rarity
import org.junit.Assert.assertEquals
import org.junit.Test

class ScoringEngineTest {
    private fun score(rarity: Rarity, new: Boolean = true, edited: Boolean = false, streak: Int = 0, today: Int = 0) =
        ScoringEngine.score(ScoringEngine.Input(rarity, new, edited, streak, today)).total

    @Test fun `modelo inedito ganha 50 por cento de bonus`() {
        assertEquals(15, score(Rarity.COMUM))
        assertEquals(90, score(Rarity.RARO))
        assertEquals(600, score(Rarity.LENDARIO))
    }

    @Test fun `modelo repetido vale metade da base`() {
        assertEquals(5, score(Rarity.COMUM, new = false))
        assertEquals(75, score(Rarity.EPICO, new = false))
    }

    @Test fun `correcao manual corta pela metade`() {
        assertEquals(45, score(Rarity.RARO, edited = true))
    }

    @Test fun `sequencia da bonus limitado a 50 por cento`() {
        assertEquals(90, score(Rarity.RARO, streak = 1)) // primeiro dia: sem bônus
        assertEquals(95, score(Rarity.RARO, streak = 2)) // 90 + 5%
        assertEquals(131, score(Rarity.RARO, streak = 10)) // 90 + 45%
        assertEquals(135, score(Rarity.RARO, streak = 11)) // 90 + 50%
        assertEquals(135, score(Rarity.RARO, streak = 40)) // limitado
    }

    @Test fun `limite diario zera pontos`() {
        assertEquals(0, score(Rarity.LENDARIO, today = ScoringEngine.DAILY_SCAN_LIMIT))
        assertEquals(600, score(Rarity.LENDARIO, today = ScoringEngine.DAILY_SCAN_LIMIT - 1))
    }

    @Test fun `breakdown soma o total`() {
        val r = ScoringEngine.score(ScoringEngine.Input(Rarity.EPICO, true, true, 3, 0))
        assertEquals(r.total, r.lines.sumOf { it.points })
    }
}
