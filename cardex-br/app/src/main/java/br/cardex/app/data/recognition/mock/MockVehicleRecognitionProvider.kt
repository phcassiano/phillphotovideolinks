package br.cardex.app.data.recognition.mock

import br.cardex.app.data.local.prefs.MockScenario
import br.cardex.app.data.recognition.CatalogEntry
import br.cardex.app.data.recognition.VehicleCatalog
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.ValueEstimate
import br.cardex.app.domain.model.VehicleAlternative
import br.cardex.app.domain.model.VehicleRecognition
import br.cardex.app.domain.model.VehicleSpecs
import br.cardex.app.domain.model.YearRange
import br.cardex.app.domain.recognition.VehicleRecognitionProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.random.Random

/**
 * Provedor 100% local, sem backend e sem chave. O resultado é determinístico:
 * a mesma imagem sempre gera o mesmo carro (seed = SHA-256 da imagem tratada).
 *
 * O cenário (sucesso, baixa confiança, falhas) é controlado pelas configurações
 * de desenvolvimento, para testar todos os fluxos de UI.
 */
class MockVehicleRecognitionProvider(
    private val scenario: suspend () -> MockScenario,
    private val simulatedLatencyMs: LongRange = 700L..1400L,
) : VehicleRecognitionProvider {

    override val id: String = "mock"

    override suspend fun recognize(sanitizedJpeg: File, clientScanId: String): RecognitionOutcome {
        val hash = withContext(Dispatchers.IO) { sha256(sanitizedJpeg.readBytes()) }
        val latencyRandom = Random(seedOf(hash, 16))
        delay(simulatedLatencyMs.first + latencyRandom.nextLong(simulatedLatencyMs.last - simulatedLatencyMs.first + 1))
        return outcomeFor(hash, scenario())
    }

    /** Público para testes: mesma entrada -> mesma saída. */
    fun outcomeFor(hash: ByteArray, scenario: MockScenario): RecognitionOutcome {
        val effective = if (scenario == MockScenario.AUTOMATICO) automaticScenario(hash) else scenario
        val random = Random(seedOf(hash, 0))
        return when (effective) {
            MockScenario.SUCESSO, MockScenario.AUTOMATICO ->
                RecognitionOutcome.Success(buildRecognition(random, hash, lowConfidence = false))
            MockScenario.BAIXA_CONFIANCA ->
                RecognitionOutcome.Success(buildRecognition(random, hash, lowConfidence = true))
            MockScenario.NENHUM_VEICULO -> RecognitionOutcome.NoVehicle
            MockScenario.VARIOS_VEICULOS -> RecognitionOutcome.MultipleVehicles
            MockScenario.SEM_INTERNET -> RecognitionOutcome.Offline
            MockScenario.TIMEOUT -> RecognitionOutcome.Timeout
            MockScenario.ERRO_SERVIDOR -> RecognitionOutcome.ServerError(503, "Serviço simulado indisponível")
        }
    }

    /** 70% sucesso, 15% baixa confiança, 6% sem veículo, 4% vários, 3% erro, 2% timeout. */
    private fun automaticScenario(hash: ByteArray): MockScenario {
        val roll = (hash[8].toInt() and 0xFF) * 100 / 256
        return when {
            roll < 70 -> MockScenario.SUCESSO
            roll < 85 -> MockScenario.BAIXA_CONFIANCA
            roll < 91 -> MockScenario.NENHUM_VEICULO
            roll < 95 -> MockScenario.VARIOS_VEICULOS
            roll < 98 -> MockScenario.ERRO_SERVIDOR
            else -> MockScenario.TIMEOUT
        }
    }

    private fun buildRecognition(random: Random, hash: ByteArray, lowConfidence: Boolean): VehicleRecognition {
        val entry = pickWeighted(random)
        val confidence = if (lowConfidence) 0.35f + random.nextFloat() * 0.23f else 0.75f + random.nextFloat() * 0.22f
        val span = (entry.yearEnd - entry.yearStart).coerceAtLeast(0)
        val start = entry.yearStart + if (span > 3) random.nextInt(span - 2) else 0
        val end = minOf(entry.yearEnd, start + 3)
        val jitter = 0.92 + random.nextDouble() * 0.16
        val alternatives = if (lowConfidence) {
            VehicleCatalog.entries
                .filter { it.bodyType == entry.bodyType && it.key != entry.key }
                .shuffled(random)
                .take(3)
                .mapIndexed { i, alt ->
                    VehicleAlternative(alt.make, alt.model, (confidence - 0.08f * (i + 1)).coerceAtLeast(0.1f))
                }
        } else emptyList()
        return VehicleRecognition(
            scanId = UUID.nameUUIDFromBytes(hash).toString(),
            make = entry.make,
            model = entry.model,
            generation = entry.generation,
            yearRange = YearRange(start, end),
            category = entry.category,
            bodyType = entry.bodyType,
            color = COLORS[random.nextInt(COLORS.size)],
            confidence = confidence,
            rarity = entry.rarity,
            value = ValueEstimate(
                minBrl = roundTo1000(entry.valueMin * jitter),
                maxBrl = roundTo1000(entry.valueMax * jitter),
                sourceLabel = "Estimativa simulada",
            ),
            specs = VehicleSpecs(seats = entry.seats, doors = entry.doors),
            alternatives = alternatives,
        )
    }

    private fun pickWeighted(random: Random): CatalogEntry {
        val weights = mapOf(
            Rarity.COMUM to 50, Rarity.INCOMUM to 28, Rarity.RARO to 14, Rarity.EPICO to 6, Rarity.LENDARIO to 2,
        )
        val total = weights.values.sum()
        var roll = random.nextInt(total)
        val rarity = Rarity.entries.first { r ->
            roll -= weights.getValue(r)
            roll < 0
        }
        val candidates = VehicleCatalog.entries.filter { it.rarity == rarity }
        return candidates[random.nextInt(candidates.size)]
    }

    companion object {
        private val COLORS = listOf(
            "Branco", "Branco", "Prata", "Prata", "Preto", "Preto", "Cinza", "Cinza",
            "Vermelho", "Azul", "Verde", "Amarelo", "Bege", "Laranja",
        )

        fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun seedOf(hash: ByteArray, offset: Int): Long {
            var s = 0L
            for (i in 0 until 8) s = (s shl 8) or (hash[offset + i].toLong() and 0xFF)
            return s
        }

        private fun roundTo1000(v: Double): Long = (Math.round(v / 1000.0) * 1000)
    }
}
