package br.cardex.app.data

import br.cardex.app.core.format.Formatters
import br.cardex.app.data.privacy.ImageQualityAnalyzer
import br.cardex.app.data.privacy.PlateHeuristics
import br.cardex.app.data.repository.ScanDraft
import br.cardex.app.domain.model.ImageQualityIssue
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.YearRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyAndDraftTest {
    @Test fun `reconhece formatos de placa para borrar`() {
        assertTrue(PlateHeuristics.looksLikePlate("ABC-1234", 200, 60))
        assertTrue(PlateHeuristics.looksLikePlate("BRA2E19", 200, 60))
        assertTrue(PlateHeuristics.looksLikePlate("bra 2e19", 200, 60))
        assertTrue(PlateHeuristics.looksLikePlate("RIO2A1", 180, 50)) // leitura parcial
        assertFalse(PlateHeuristics.looksLikePlate("VOLKSWAGEN", 300, 60))
        assertFalse(PlateHeuristics.looksLikePlate("2019", 100, 50))
        assertFalse(PlateHeuristics.looksLikePlate("AB12C", 50, 100)) // proporção vertical
    }

    @Test fun `qualidade escura e borrada`() {
        val w = 32; val h = 32
        val dark = IntArray(w * h) { 10 }
        assertEquals(ImageQualityIssue.TOO_DARK, ImageQualityAnalyzer.issueOf(ImageQualityAnalyzer.metrics(dark, w, h)))
        val flat = IntArray(w * h) { 128 }
        assertEquals(ImageQualityIssue.TOO_BLURRY, ImageQualityAnalyzer.issueOf(ImageQualityAnalyzer.metrics(flat, w, h)))
        val sharp = IntArray(w * h) { i -> if ((i % w + i / w) % 2 == 0) 30 else 230 }
        assertNull(ImageQualityAnalyzer.issueOf(ImageQualityAnalyzer.metrics(sharp, w, h)))
    }

    private val base = ScanDraft(
        scanId = "s", make = "Fiat", model = "Uno", generation = "Mille", yearRange = YearRange(2008, 2010),
        category = "Hatch compacto", bodyType = "Hatch", color = "Prata", confidence = 0.4f, rarity = Rarity.COMUM,
        value = ValueEstimate(14_000, 26_000), manuallyEdited = false,
    )

    @Test fun `correcao manual usa raridade do catalogo`() {
        val d = base.withManualCorrection("Puma", "GTE", YearRange(1975, 1975))
        assertEquals(Rarity.LENDARIO, d.rarity)
        assertTrue(d.manuallyEdited)
        assertEquals("Esportivo nacional", d.category)
    }

    @Test fun `modelo fora do catalogo vira Comum sem valor`() {
        val d = base.withManualCorrection("Marca X", "Supercarro Inventado", null)
        assertEquals(Rarity.COMUM, d.rarity)
        assertNull(d.value)
        assertTrue(d.manuallyEdited)
    }

    @Test fun `mudar so o ano mantem a identificacao`() {
        val d = base.withManualCorrection("Fiat", "Uno", YearRange(2011, 2012))
        assertEquals(Rarity.COMUM, d.rarity)
        assertEquals("Mille", d.generation)
        assertEquals(YearRange(2011, 2012), d.yearRange)
        assertTrue(d.manuallyEdited)
        assertEquals(base, base.withManualCorrection("Fiat", "Uno", YearRange(2008, 2010)))
    }

    @Test fun `alternativa da IA nao conta como correcao manual`() {
        val d = base.withAlternative("Volkswagen", "Gol", 0.35f)
        assertFalse(d.manuallyEdited)
        assertEquals("Gol", d.model)
        assertEquals(0.35f, d.confidence)
    }

    @Test fun `formata reais`() {
        assertEquals("R$ 145.000", Formatters.brl(145_000))
        assertEquals("R$ 145.000 – R$ 185.000", Formatters.brlRange(145_000, 185_000))
        assertEquals("91%", Formatters.percent(0.91f))
    }
}
