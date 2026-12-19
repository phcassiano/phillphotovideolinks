package br.cardex.app.data

import br.cardex.app.data.local.prefs.MockScenario
import br.cardex.app.data.recognition.VehicleCatalog
import br.cardex.app.data.recognition.mock.MockVehicleRecognitionProvider
import br.cardex.app.data.recognition.remote.RecognitionMapper
import br.cardex.app.data.recognition.remote.RecognizeResponseDto
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RecognitionTest {
    private val provider = MockVehicleRecognitionProvider(scenario = { MockScenario.AUTOMATICO }, simulatedLatencyMs = 0L..0L)
    private fun hashOf(i: Int) = MockVehicleRecognitionProvider.sha256("imagem-$i".toByteArray())

    @Test fun `mock e deterministico`() {
        repeat(50) { i ->
            assertEquals(provider.outcomeFor(hashOf(i), MockScenario.AUTOMATICO), provider.outcomeFor(hashOf(i), MockScenario.AUTOMATICO))
        }
    }

    @Test fun `mock automatico gera majoritariamente sucesso mas tambem falhas`() {
        val outcomes = (0 until 2000).map { provider.outcomeFor(hashOf(it), MockScenario.AUTOMATICO) }
        val success = outcomes.count { it is RecognitionOutcome.Success }
        assertTrue("sucessos: $success", success in 1600..1800)
        assertTrue(outcomes.any { it is RecognitionOutcome.NoVehicle })
        assertTrue(outcomes.any { it is RecognitionOutcome.MultipleVehicles })
        assertTrue(outcomes.any { it is RecognitionOutcome.ServerError })
        assertTrue(outcomes.any { it is RecognitionOutcome.Timeout })
        assertTrue(outcomes.any { (it as? RecognitionOutcome.Success)?.recognition?.isLowConfidence == true })
    }

    @Test fun `cenarios forcados`() {
        val h = hashOf(1)
        assertEquals(RecognitionOutcome.NoVehicle, provider.outcomeFor(h, MockScenario.NENHUM_VEICULO))
        assertEquals(RecognitionOutcome.MultipleVehicles, provider.outcomeFor(h, MockScenario.VARIOS_VEICULOS))
        assertEquals(RecognitionOutcome.Offline, provider.outcomeFor(h, MockScenario.SEM_INTERNET))
        assertEquals(RecognitionOutcome.Timeout, provider.outcomeFor(h, MockScenario.TIMEOUT))
        assertTrue(provider.outcomeFor(h, MockScenario.ERRO_SERVIDOR) is RecognitionOutcome.ServerError)
        val ok = (provider.outcomeFor(h, MockScenario.SUCESSO) as RecognitionOutcome.Success).recognition
        assertTrue(!ok.isLowConfidence)
        assertNotNull(VehicleCatalog.find(ok.make, ok.model))
        val low = (provider.outcomeFor(h, MockScenario.BAIXA_CONFIANCA) as RecognitionOutcome.Success).recognition
        assertTrue(low.isLowConfidence)
        assertTrue(low.alternatives.isNotEmpty())
    }

    @Test fun `mock le o arquivo e respeita o cenario`() = runTest {
        val f = File.createTempFile("scan", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)); deleteOnExit() }
        val p = MockVehicleRecognitionProvider(scenario = { MockScenario.SUCESSO }, simulatedLatencyMs = 0L..0L)
        val a = p.recognize(f, "id")
        assertTrue(a is RecognitionOutcome.Success)
        assertEquals(a, p.recognize(f, "id"))
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val sample = """
        {
          "scan_id": "abc", "is_vehicle": true, "make": "Volkswagen", "model": "Golf GTI", "generation": "MK7",
          "year_range": {"start": 2014, "end": 2019}, "category": "Hatch esportivo", "body_type": "Hatch",
          "color": "Cinza", "confidence": 0.91, "rarity": "RARO",
          "estimated_value_brl": {"min": 145000, "max": 185000, "currency": "BRL",
            "source_label": "Estimativa por IA", "disclaimer": "Valor estimado. Não é avaliação oficial."},
          "specs": {"seats": 5, "doors": 4, "fuel": null, "transmission": null, "engine": null},
          "alternatives": [{"make": "Volkswagen", "model": "Golf Highline", "confidence": 0.62}],
          "campo_novo": "ignorado"
        }
    """.trimIndent()

    @Test fun `mapeia o contrato do backend`() {
        val dto = json.decodeFromString<RecognizeResponseDto>(sample)
        val r = (RecognitionMapper.toOutcome(dto, "client") as RecognitionOutcome.Success).recognition
        assertEquals("abc", r.scanId)
        assertEquals("Golf GTI", r.model)
        assertEquals(2014, r.yearRange?.start)
        assertEquals(Rarity.RARO, r.rarity)
        assertEquals(145_000L, r.value?.minBrl)
        assertEquals(5, r.specs.seats)
        assertEquals(1, r.alternatives.size)
        assertTrue(!r.isLowConfidence)
    }

    @Test fun `nao veiculo, varios veiculos e aviso de valor obrigatorio`() {
        assertEquals(RecognitionOutcome.NoVehicle, RecognitionMapper.toOutcome(RecognizeResponseDto(isVehicle = false), "c"))
        assertEquals(
            RecognitionOutcome.MultipleVehicles,
            RecognitionMapper.toOutcome(RecognizeResponseDto(isVehicle = true, vehicleCount = 2, make = "A", model = "B"), "c"),
        )
        val noDisclaimer = sample.replace("\"disclaimer\": \"Valor estimado. Não é avaliação oficial.\"", "\"disclaimer\": \"\"")
        val r = (RecognitionMapper.toOutcome(json.decodeFromString(noDisclaimer), "c") as RecognitionOutcome.Success).recognition
        assertEquals(ValueEstimate.DEFAULT_DISCLAIMER, r.value?.disclaimer)
    }

    @Test fun `raridade aceita acentos e minusculas`() {
        assertEquals(Rarity.EPICO, Rarity.parse("Épico"))
        assertEquals(Rarity.LENDARIO, Rarity.parse("lendário"))
        assertEquals(null, Rarity.parse("mítico"))
    }
}

class CatalogTest {
    @Test fun `catalogo nao tem chaves duplicadas e faixas validas`() {
        val keys = VehicleCatalog.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(VehicleCatalog.entries.all { it.valueMin <= it.valueMax && it.yearStart <= it.yearEnd })
        Rarity.entries.forEach { r -> assertTrue(r.name, VehicleCatalog.entries.any { it.rarity == r }) }
    }
}
