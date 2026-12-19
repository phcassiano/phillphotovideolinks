package br.cardex.app.data.recognition

import br.cardex.app.data.local.prefs.RecognitionMode
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.recognition.VehicleRecognitionProvider
import java.io.File

/** Escolhe o provedor conforme as configurações e o consentimento do usuário. */
class RecognitionService(
    private val settings: SettingsRepository,
    private val mock: VehicleRecognitionProvider,
    private val remote: VehicleRecognitionProvider?,
) {
    val isRemoteConfigured: Boolean get() = remote != null

    suspend fun recognize(sanitizedJpeg: File, clientScanId: String): RecognitionOutcome {
        val s = settings.current()
        return when (s.recognitionMode) {
            RecognitionMode.MOCK -> mock.recognize(sanitizedJpeg, clientScanId)
            RecognitionMode.REMOTE -> {
                // Sem consentimento explícito, a imagem nunca sai do aparelho.
                if (!s.cloudConsent || remote == null) RecognitionOutcome.NotConfigured
                else remote.recognize(sanitizedJpeg, clientScanId)
            }
        }
    }
}
