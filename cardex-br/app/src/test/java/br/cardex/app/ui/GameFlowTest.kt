package br.cardex.app.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import br.cardex.app.CarDexApplication
import br.cardex.app.core.navigation.AppNavHost
import br.cardex.app.core.ui.theme.CarDexTheme
import br.cardex.app.data.local.prefs.MockScenario
import br.cardex.app.data.recognition.mock.MockVehicleRecognitionProvider
import br.cardex.app.data.repository.ScanDraft
import br.cardex.app.data.repository.ScanSession
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.feature.scanresult.ScanResultScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = CarDexApplication::class)
class GameFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val container get() = (rule.activity.application as CarDexApplication).container
    private val mock = MockVehicleRecognitionProvider(scenario = { MockScenario.SUCESSO }, simulatedLatencyMs = 0L..0L)

    private fun session(seed: Int, scenario: MockScenario): ScanSession {
        val photo = fakeSanitizedPhoto(File(rule.activity.cacheDir, "scans/safe-$seed.jpg"), seed)
        val outcome = mock.outcomeFor(MockVehicleRecognitionProvider.sha256("carro-$seed".toByteArray()), scenario)
        return ScanSession("client-$seed", photo, outcome, facesBlurred = seed % 2, platesBlurred = 1)
    }

    @Test fun `scan com baixa confianca, correcao, salvar e navegar pelo app`() {
        runBlocking { container.settings.completeOnboarding("Tester", cloudConsent = false) }

        // 1) Resultado com baixa confiança: alternativas + correção manual
        val low = session(7, MockScenario.BAIXA_CONFIANCA)
        val recognition = (low.outcome as RecognitionOutcome.Success).recognition
        assertTrue(recognition.isLowConfidence)
        container.scanSessions.put(low)
        var closed = false
        rule.setContent {
            CarDexTheme { ScanResultScreen(onClose = { closed = true }, onScanAgain = {}, onOpenCar = {}, onOpenSettings = {}) }
        }
        rule.onNodeWithText("Não temos certeza deste carro", substring = true).assertExists()
        rule.onNodeWithText("Pode ser também").assertExists()
        rule.onNodeWithText("Valor estimado. Não é avaliação oficial.", substring = true).performScrollTo().assertExists()
        rule.screenshot("05-resultado-baixa-confianca")

        rule.onNodeWithText("Corrigir marca, modelo ou ano").performScrollTo().performClick()
        rule.onNodeWithText("Marca").performTextClearance()
        rule.onNodeWithText("Marca").performTextInput("Volkswagen")
        rule.onNodeWithText("Modelo").performTextClearance()
        rule.onNodeWithText("Modelo").performTextInput("Fusca")
        rule.onNodeWithText("Ano de").performTextInput("1978")
        rule.screenshot("06-correcao-manual")
        rule.onNodeWithText("Aplicar").performScrollTo().performClick()
        rule.onNodeWithText("Fusca").assertExists()
        rule.onNodeWithText("corrigido por você", substring = true).assertExists()

        rule.onNodeWithText("Salvar na garagem").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextExists("Carro salvo na sua garagem") }
        rule.screenshot("07-capturado")
        rule.onNodeWithText("Correção manual (não verificada)").performScrollTo().assertExists()
        val saved = runBlocking { container.garage.observeCars().first() }
        assertEquals(1, saved.size)
        assertEquals("Fusca", saved[0].model)
        assertTrue(saved[0].manuallyEdited)
        assertTrue(saved[0].imagePath!!.contains("/garage/"))
        assertTrue(File(saved[0].imagePath!!).exists())
        assertTrue("imagem temporária deve ter sido movida", !low.sanitizedImage.exists())
        assertTrue(!closed)
    }

    @Test fun `erro sem internet e navegacao com garagem populada`() {
        runBlocking {
            container.settings.completeOnboarding("Tester", cloudConsent = false)
            // Popula a garagem com vários carros reconhecidos pelo mock
            (1..9).forEach { seed ->
                val s = session(seed * 13, MockScenario.SUCESSO)
                val r = (s.outcome as RecognitionOutcome.Success).recognition
                container.garage.save(ScanDraft.from(r), s.sanitizedImage, city = null)
            }
        }
        container.scanSessions.put(session(99, MockScenario.SEM_INTERNET))

        var screen by androidx.compose.runtime.mutableStateOf("result")
        rule.setContent {
            CarDexTheme {
                if (screen == "result") ScanResultScreen(onClose = {}, onScanAgain = {}, onOpenCar = {}, onOpenSettings = {})
                else AppNavHost(onboardingDone = true)
            }
        }
        rule.onNodeWithText("Sem internet").assertExists()
        rule.onNodeWithText("Abrir configurações").assertExists()
        rule.screenshot("08-erro-sem-internet")

        screen = "app"
        rule.waitUntil(5_000) { rule.onAllNodesWithTextExists("E aí, Tester!") }
        rule.onNodeWithText("Capturas recentes").assertExists()
        rule.screenshot("09-home")

        rule.onNodeWithText("Garagem").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextExists("9 carro(s)", substring = true) }
        rule.screenshot("10-garagem")

        rule.onNodeWithText("CarDex").performClick()
        rule.onNodeWithText("modelos descobertos", substring = true).assertExists()
        rule.screenshot("11-colecao")

        rule.onNodeWithText("Perfil").performClick()
        rule.onNodeWithText("Por raridade").assertExists()
        rule.screenshot("12-perfil")

        rule.onNodeWithText("Conquistas").performScrollTo().performClick()
        rule.onNodeWithText("Primeira captura").assertExists()
        rule.screenshot("13-conquistas")
        rule.activity.onBackPressedDispatcher.onBackPressed()

        rule.onNodeWithText("Configurações e privacidade").performScrollTo().performClick()
        rule.onNodeWithText("Apagar todos os dados").performScrollTo().assertExists()
        rule.onNodeWithText("Exportar meus dados").assertExists()
        rule.screenshot("14-configuracoes")
    }
}

fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextExists(text: String, substring: Boolean): Boolean =
    onAllNodes(androidx.compose.ui.test.hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
