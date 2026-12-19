package br.cardex.app.data.local.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "cardex_settings")

enum class RecognitionMode(val label: String, val description: String) {
    MOCK("Simulado (offline)", "Resultados fictícios gerados no aparelho. Nenhuma imagem sai do celular."),
    REMOTE("Servidor CarDex", "Envia a imagem já borrada para o servidor de reconhecimento."),
}

/** Cenários do provedor simulado, para testar todos os fluxos de erro. */
enum class MockScenario(val label: String) {
    AUTOMATICO("Automático (varia pela imagem)"),
    SUCESSO("Sempre sucesso"),
    BAIXA_CONFIANCA("Baixa confiança"),
    NENHUM_VEICULO("Nenhum veículo"),
    VARIOS_VEICULOS("Vários veículos"),
    SEM_INTERNET("Sem internet"),
    TIMEOUT("Tempo esgotado"),
    ERRO_SERVIDOR("Erro do servidor"),
}

data class AppSettings(
    val onboardingDone: Boolean = false,
    val privacyAcceptedAt: Long? = null,
    /** Consentimento para enviar a imagem (já borrada) ao servidor. */
    val cloudConsent: Boolean = false,
    /** Consentimento para guardar a cidade aproximada junto dos carros. */
    val cityConsent: Boolean = false,
    val city: String = "",
    val nickname: String = "",
    val recognitionMode: RecognitionMode = RecognitionMode.MOCK,
    val mockScenario: MockScenario = MockScenario.AUTOMATICO,
    val skipQualityCheck: Boolean = false,
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val privacyAcceptedAt = longPreferencesKey("privacy_accepted_at")
        val cloudConsent = booleanPreferencesKey("cloud_consent")
        val cityConsent = booleanPreferencesKey("city_consent")
        val city = stringPreferencesKey("city")
        val nickname = stringPreferencesKey("nickname")
        val recognitionMode = stringPreferencesKey("recognition_mode")
        val mockScenario = stringPreferencesKey("mock_scenario")
        val skipQualityCheck = booleanPreferencesKey("skip_quality_check")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    private fun Preferences.toSettings() = AppSettings(
        onboardingDone = this[Keys.onboardingDone] ?: false,
        privacyAcceptedAt = this[Keys.privacyAcceptedAt],
        cloudConsent = this[Keys.cloudConsent] ?: false,
        cityConsent = this[Keys.cityConsent] ?: false,
        city = this[Keys.city] ?: "",
        nickname = this[Keys.nickname] ?: "",
        recognitionMode = this[Keys.recognitionMode]
            ?.let { runCatching { RecognitionMode.valueOf(it) }.getOrNull() } ?: RecognitionMode.MOCK,
        mockScenario = this[Keys.mockScenario]
            ?.let { runCatching { MockScenario.valueOf(it) }.getOrNull() } ?: MockScenario.AUTOMATICO,
        skipQualityCheck = this[Keys.skipQualityCheck] ?: false,
    )

    suspend fun completeOnboarding(nickname: String, cloudConsent: Boolean) {
        context.dataStore.edit {
            it[Keys.onboardingDone] = true
            it[Keys.privacyAcceptedAt] = System.currentTimeMillis()
            it[Keys.nickname] = nickname.trim().take(24)
            it[Keys.cloudConsent] = cloudConsent
        }
    }

    suspend fun setNickname(value: String) = context.dataStore.edit { it[Keys.nickname] = value.trim().take(24) }

    suspend fun setCloudConsent(value: Boolean) = context.dataStore.edit {
        it[Keys.cloudConsent] = value
        // Sem consentimento, nunca enviamos imagem: volta para o modo local.
        if (!value) it[Keys.recognitionMode] = RecognitionMode.MOCK.name
    }

    suspend fun setCityConsent(value: Boolean) = context.dataStore.edit {
        it[Keys.cityConsent] = value
        if (!value) it[Keys.city] = ""
    }

    suspend fun setCity(value: String) = context.dataStore.edit { it[Keys.city] = value.trim().take(60) }

    suspend fun setRecognitionMode(mode: RecognitionMode) =
        context.dataStore.edit { it[Keys.recognitionMode] = mode.name }

    suspend fun setMockScenario(s: MockScenario) = context.dataStore.edit { it[Keys.mockScenario] = s.name }

    suspend fun setSkipQualityCheck(v: Boolean) = context.dataStore.edit { it[Keys.skipQualityCheck] = v }

    suspend fun clearAll() = context.dataStore.edit { it.clear() }
}
