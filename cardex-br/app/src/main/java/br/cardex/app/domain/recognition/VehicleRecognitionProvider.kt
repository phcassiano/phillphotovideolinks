package br.cardex.app.domain.recognition

import br.cardex.app.domain.model.RecognitionOutcome
import java.io.File

/**
 * Identifica o veículo de uma imagem JÁ TRATADA (redimensionada, sem EXIF e com
 * placas/rostos borrados). Implementações nunca devem receber a foto original.
 *
 * Cancelamento: a coroutine pode ser cancelada pelo usuário a qualquer momento;
 * implementações devem ser cooperativas (suspend + I/O cancelável).
 */
interface VehicleRecognitionProvider {
    val id: String
    suspend fun recognize(sanitizedJpeg: File, clientScanId: String): RecognitionOutcome
}
