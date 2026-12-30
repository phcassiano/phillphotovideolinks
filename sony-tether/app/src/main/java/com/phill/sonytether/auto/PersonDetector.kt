package com.phill.sonytether.auto

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.phill.sonytether.DiagLog

/**
 * Pessoas pelo detector de objetos do Google (MediaPipe, modelo EfficientDet-Lite treinado no
 * COCO), no próprio celular, sem internet. Acha várias pessoas por quadro, cada uma com a sua
 * caixa e confiança: um grupo de corredores lado a lado vira um rastro por atleta.
 *
 * Começa no modelo preciso, na placa de vídeo do celular quando dá. Se o aparelho não aguentar
 * (mais de [SLOW_MS] por quadro), passa sozinho para o rápido.
 */
class PersonDetector(private val context: Context) {
    private var detector: ObjectDetector? = null
    private var model = PRECISE
    private var gpu = true
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private var lastTs = 0L
    private var spent = 0L
    private var count = 0

    /** Para o diagnóstico: modelo, processador e tempo médio por quadro. */
    @Volatile var description = ""
        private set

    /** [nv21] no tamanho da câmera; [rotation] em graus para ficar de pé. Caixas já de pé, em 0..1. */
    fun detect(nv21: ByteArray, width: Int, height: Int, rotation: Int): List<Box> {
        val d = detector ?: open() ?: return emptyList()
        val bmp = toBitmap(nv21, width, height)
        val ts = maxOf(SystemClock.uptimeMillis(), lastTs + 1).also { lastTs = it }
        val t0 = SystemClock.elapsedRealtime()
        val result = runCatching { d.detectForVideo(BitmapImageBuilder(bmp).build(), ts) }
            .onFailure { DiagLog.add("auto: detector falhou: ${it.message}") }
            .getOrNull() ?: return emptyList()
        measure(SystemClock.elapsedRealtime() - t0)
        val w = width.toFloat()
        val h = height.toFloat()
        return result.detections().mapNotNull { det ->
            val r = det.boundingBox()
            val score = det.categories().firstOrNull()?.score() ?: return@mapNotNull null
            val raw = Box((r.left / w).coerceIn(0f, 1f), (r.top / h).coerceIn(0f, 1f), (r.right / w).coerceIn(0f, 1f), (r.bottom / h).coerceIn(0f, 1f), score)
            MotionDetector.rotate(raw, rotation).takeIf(::looksLikeAPerson)
        }
    }

    private fun open(): ObjectDetector? {
        for (useGpu in if (gpu) listOf(true, false) else listOf(false)) {
            val d = runCatching {
                val base = BaseOptions.builder().setModelAssetPath(model).setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU).build()
                ObjectDetector.createFromOptions(
                    context,
                    ObjectDetector.ObjectDetectorOptions.builder()
                        .setBaseOptions(base)
                        .setRunningMode(RunningMode.VIDEO)
                        .setScoreThreshold(MIN_SCORE)
                        .setMaxResults(MAX_PEOPLE)
                        .setCategoryAllowlist(listOf("person"))
                        .build(),
                )
            }.onFailure { DiagLog.add("auto: detector ${if (useGpu) "na GPU" else "no processador"} não abriu: ${it.message}") }.getOrNull()
            if (d != null) {
                gpu = useGpu
                detector = d
                description = "${if (model == PRECISE) "preciso" else "rápido"} ${if (useGpu) "(GPU)" else "(processador)"}"
                DiagLog.add("auto: detector de pessoas $description")
                return d
            }
        }
        return null
    }

    /** Média dos últimos quadros; lento demais no modelo preciso, troca para o rápido. */
    private fun measure(ms: Long) {
        spent += ms
        count++
        if (count < 20) return
        val avg = spent / count
        description = description.substringBefore(" ·") + " · $avg ms"
        if (avg > SLOW_MS && model == PRECISE) {
            DiagLog.add("auto: detector preciso levou $avg ms por quadro; passando para o rápido")
            close()
            model = FAST
        }
        spent = 0
        count = 0
    }

    /** NV21 (cor do celular) para uma imagem RGB que o detector lê. Reaproveita a memória. */
    private fun toBitmap(nv21: ByteArray, w: Int, h: Int): Bitmap {
        val bmp = bitmap?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bitmap?.recycle(); bitmap = it }
        if (pixels.size != w * h) pixels = IntArray(w * h)
        nv21ToArgb(nv21, w, h, pixels)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }

    fun close() {
        runCatching { detector?.close() }
        detector = null
    }

    companion object {
        const val PRECISE = "pessoas-preciso.tflite"
        const val FAST = "pessoas-rapido.tflite"
        const val MIN_SCORE = 0.3f
        const val MAX_PEOPLE = 12
        const val SLOW_MS = 90L

        /**
         * Corta o que não é corpo inteiro de pessoa: caixa mais larga que alta (carro, placa,
         * duas pessoas fundidas deitadas) ou minúscula (cabeça solta, ruído).
         */
        fun looksLikeAPerson(b: Box): Boolean {
            val w = b.right - b.left
            val h = b.bottom - b.top
            return h >= 0.04f && w > 0f && h / w >= 0.8f
        }

        fun nv21ToArgb(nv21: ByteArray, w: Int, h: Int, out: IntArray) {
            val frame = w * h
            var i = 0
            for (y in 0 until h) {
                val uv = frame + (y shr 1) * w
                for (x in 0 until w) {
                    val yy = ((nv21[i].toInt() and 0xFF) - 16).coerceAtLeast(0) * 1192
                    val o = uv + (x and 1.inv())
                    val v = (nv21[o].toInt() and 0xFF) - 128
                    val u = (nv21[o + 1].toInt() and 0xFF) - 128
                    val r = ((yy + 1634 * v) shr 10).coerceIn(0, 255)
                    val g = ((yy - 833 * v - 400 * u) shr 10).coerceIn(0, 255)
                    val b = ((yy + 2066 * u) shr 10).coerceIn(0, 255)
                    out[i++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }
    }
}
