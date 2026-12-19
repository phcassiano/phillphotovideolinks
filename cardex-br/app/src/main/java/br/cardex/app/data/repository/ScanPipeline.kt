package br.cardex.app.data.repository

import br.cardex.app.data.privacy.ImagePrivacyProcessor
import br.cardex.app.data.recognition.RecognitionService
import br.cardex.app.domain.model.ImageQualityIssue
import java.io.File
import java.util.UUID

/** Orquestra: foto original -> privacidade -> qualidade -> reconhecimento. */
class ScanPipeline(
    private val privacy: ImagePrivacyProcessor,
    private val recognition: RecognitionService,
    private val scanCacheDir: File,
) {
    sealed interface Step {
        data class Protected(val sanitized: ImagePrivacyProcessor.Result, val clientScanId: String) : Step
        data class QualityProblem(val issue: ImageQualityIssue, val protectedStep: Protected) : Step
    }

    fun newCaptureFile(): File {
        scanCacheDir.mkdirs()
        return File(scanCacheDir, "capture-${UUID.randomUUID()}.jpg")
    }

    /** Etapa 1: borra rostos/placas e remove EXIF. Sempre roda antes de tudo. */
    suspend fun protect(original: File, checkQuality: Boolean): Step {
        val clientScanId = UUID.randomUUID().toString()
        val result = privacy.process(original, File(scanCacheDir, "safe-$clientScanId.jpg"))
        val step = Step.Protected(result, clientScanId)
        val issue = result.qualityIssue
        return if (checkQuality && issue != null) Step.QualityProblem(issue, step) else step
    }

    /** Etapa 2: identifica o veículo usando somente a imagem protegida. */
    suspend fun recognize(step: Step.Protected): ScanSession {
        val outcome = recognition.recognize(step.sanitized.sanitizedFile, step.clientScanId)
        return ScanSession(
            clientScanId = step.clientScanId,
            sanitizedImage = step.sanitized.sanitizedFile,
            outcome = outcome,
            facesBlurred = step.sanitized.facesBlurred,
            platesBlurred = step.sanitized.platesBlurred,
        )
    }
}
