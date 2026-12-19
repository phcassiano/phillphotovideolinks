package br.cardex.app.data.repository

import br.cardex.app.domain.model.RecognitionOutcome
import java.io.File

/** Resultado do último scan, entregue da câmera para a tela de resultado. */
data class ScanSession(
    val clientScanId: String,
    val sanitizedImage: File,
    val outcome: RecognitionOutcome,
    val facesBlurred: Int,
    val platesBlurred: Int,
)

class ScanSessionStore {
    @Volatile var current: ScanSession? = null
        private set

    fun put(session: ScanSession) {
        discard()
        current = session
    }

    /** Descarta o scan não salvo e apaga a imagem temporária. */
    fun discard() {
        current?.sanitizedImage?.delete()
        current = null
    }

    /** Usado depois de salvar: a imagem já foi movida para a garagem. */
    fun consume() {
        current = null
    }
}
