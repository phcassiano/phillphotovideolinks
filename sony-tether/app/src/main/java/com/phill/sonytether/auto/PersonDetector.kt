package com.phill.sonytether.auto

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.TimeUnit

/**
 * Pessoa pelo detector de pose do Google (ML Kit), que roda no próprio celular, sem internet.
 * Acha a pessoa mais visível do quadro (uma por vez) e devolve a caixa em volta do corpo, com a
 * confiança média dos pontos do corpo que estão na imagem.
 */
class PersonDetector {
    private val detector = PoseDetection.getClient(
        PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build(),
    )

    /** [nv21] no tamanho da câmera; [rotation] em graus para ficar de pé. Caixa já de pé, em 0..1. */
    fun detect(nv21: ByteArray, width: Int, height: Int, rotation: Int): List<Box> {
        val image = InputImage.fromByteArray(nv21, width, height, rotation, InputImage.IMAGE_FORMAT_NV21)
        val pose = runCatching { Tasks.await(detector.process(image), 2, TimeUnit.SECONDS) }.getOrNull() ?: return emptyList()
        val seen = pose.allPoseLandmarks.filter { it.inFrameLikelihood >= 0.5f }
        if (seen.size < MIN_POINTS) return emptyList()
        val w = (if (rotation % 180 == 0) width else height).toFloat()
        val h = (if (rotation % 180 == 0) height else width).toFloat()
        val xs = seen.map { it.position.x / w }
        val ys = seen.map { it.position.y / h }
        // Os pontos vão da cabeça ao tornozelo: alarga um pouco para a caixa pegar o corpo inteiro.
        val padX = (xs.max() - xs.min()) * 0.15f
        val padY = (ys.max() - ys.min()) * 0.1f
        return listOf(
            Box(
                (xs.min() - padX).coerceIn(0f, 1f), (ys.min() - padY * 1.5f).coerceIn(0f, 1f),
                (xs.max() + padX).coerceIn(0f, 1f), (ys.max() + padY).coerceIn(0f, 1f),
                seen.map { it.inFrameLikelihood }.average().toFloat(),
            ),
        )
    }

    fun close() = detector.close()

    private companion object {
        const val MIN_POINTS = 6
    }
}
