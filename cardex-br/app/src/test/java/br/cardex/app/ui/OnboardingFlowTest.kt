package br.cardex.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import br.cardex.app.CarDexApplication
import br.cardex.app.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = CarDexApplication::class)
class OnboardingFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun `onboarding exige consentimentos e leva para a home`() {
        rule.onNodeWithText("As ruas são o seu álbum.").assertExists()
        rule.screenshot("01-onboarding-boas-vindas")
        rule.onNodeWithText("Continuar").performClick()

        rule.onNodeWithText("Segurança em primeiro lugar").assertExists()
        rule.onNodeWithText("Nunca use dirigindo").assertExists()
        rule.screenshot("02-onboarding-seguranca")
        rule.onNodeWithText("Continuar").performClick()

        rule.onNodeWithText("Seus dados, suas regras").assertExists()
        rule.onNodeWithText("Continuar").assertIsNotEnabled()
        rule.onNodeWithText("Tenho 18 anos ou mais, ou tenho autorização do meu responsável legal.").performScrollTo().performClick()
        rule.onNodeWithText("Continuar").assertIsNotEnabled()
        rule.onNodeWithText("Li e aceito a Política de Privacidade e os Termos de Uso.").performScrollTo().performClick()
        rule.screenshot("03-onboarding-privacidade")
        rule.onNodeWithText("Continuar").assertIsEnabled().performClick()

        rule.onNodeWithText("Apelido").performTextInput("Tester")
        rule.onNodeWithText("Começar a colecionar").performClick()

        rule.waitUntil(5_000) { rule.onAllNodesWithTextExists("E aí, Tester!") }
        rule.onNodeWithText("Missões de hoje").assertExists()
        rule.screenshot("04-home-vazia")

        val settings = runBlocking { (rule.activity.application as CarDexApplication).container.settings.current() }
        assertTrue(settings.onboardingDone)
        assertEquals("Tester", settings.nickname)
        // Consentimento da nuvem é opcional e começa desligado.
        assertEquals(false, settings.cloudConsent)
    }
}

fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextExists(text: String): Boolean =
    onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
