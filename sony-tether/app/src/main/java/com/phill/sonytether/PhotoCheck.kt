package com.phill.sonytether

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.min

/**
 * Seleção automática: aponta as fotos tremidas ou fora de foco, com alguém de olhos fechados e
 * as repetidas de uma rajada (fica a melhor). Tudo no tablet, sem internet. Nada é apagado:
 * as fotos só ficam marcadas, e o fotógrafo pode dizer "esta é boa".
 */
object PhotoCheck {
    const val BLURRY = 1
    const val EYES_CLOSED = 2
    const val DUPLICATE = 4

    /** Abaixo disso a foto está borrada em qualquer cena (calibrado em fotos de evento). */
    const val MIN_SHARPNESS = 2.0f

    /** Ou bem menos nítida que as outras da sessão (mesma luz, mesma lente). */
    private const val RELATIVE = 0.4f

    /** Diferença máxima (em bits, de 64) entre duas fotos da mesma rajada. */
    private const val SIMILAR_BITS = 10

    private const val SIDE = 1024
    private const val GRID = 8

    /**
     * Nitidez da parte mais nítida da foto (o assunto em foco; o fundo desfocado não conta).
     * Mede a "aspereza" na horizontal e na vertical e fica com a menor: foto tremida perde uma
     * das direções mesmo com a outra nítida.
     */
    fun sharpness(bitmap: Bitmap): Float {
        val small = PhotoStore.scaled(bitmap, SIDE)
        val w = small.width
        val h = small.height
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        val gray = FloatArray(w * h) { i -> luma(px[i]) }
        val sumX = DoubleArray(GRID * GRID)
        val sumY = DoubleArray(GRID * GRID)
        val count = IntArray(GRID * GRID)
        for (y in 1 until h - 1) {
            val row = y * w
            val ty = min(GRID - 1, y * GRID / h)
            for (x in 1 until w - 1) {
                val i = row + x
                val c = 2 * gray[i]
                val t = ty * GRID + min(GRID - 1, x * GRID / w)
                sumX[t] += abs(gray[i - 1] - c + gray[i + 1])
                sumY[t] += abs(gray[i - w] - c + gray[i + w])
                count[t]++
            }
        }
        val tiles = (0 until GRID * GRID).filter { count[it] > 0 }.map { min(sumX[it], sumY[it]) / count[it] }.sortedDescending()
        return tiles.take(3).average().toFloat()
    }

    /** Borrada: abaixo do mínimo, ou bem abaixo da média recente da sessão. */
    fun isBlurry(sharpness: Float, recent: List<Float>): Boolean {
        if (sharpness < MIN_SHARPNESS) return true
        if (recent.size < 5) return false
        val median = recent.sorted()[recent.size / 2]
        return sharpness < median * RELATIVE
    }

    /** "Impressão digital" da imagem (dHash de 64 bits): fotos quase iguais têm valores próximos. */
    fun hash(bitmap: Bitmap): Long {
        val tiny = Bitmap.createScaledBitmap(PhotoStore.scaled(bitmap, 64), 9, 8, true)
        var bits = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            bits = bits shl 1
            if (luma(tiny.getPixel(x, y)) > luma(tiny.getPixel(x + 1, y))) bits = bits or 1
        }
        return bits
    }

    fun similar(a: Long, b: Long) = java.lang.Long.bitCount(a xor b) <= SIMILAR_BITS

    /** Os motivos, para mostrar ao fotógrafo. */
    fun describe(issues: Int): List<String> = listOfNotNull(
        if (issues and BLURRY != 0) "tremida ou fora de foco" else null,
        if (issues and EYES_CLOSED != 0) "olhos fechados" else null,
        if (issues and DUPLICATE != 0) "repetida (ficou a melhor da rajada)" else null,
    )

    /** Rótulo curto para a miniatura. */
    fun short(issues: Int): String? = when {
        issues and BLURRY != 0 -> "tremida"
        issues and EYES_CLOSED != 0 -> "olhos"
        issues and DUPLICATE != 0 -> "repetida"
        else -> null
    }

    private fun luma(c: Int) = 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)

    /** Resultado medido numa foto (fora da thread da tela). */
    class Measure(val sharpness: Float, val hash: Long, val eyesClosed: Boolean)

    fun measure(bitmap: Bitmap, eyes: EyeCheck?): Measure =
        Measure(sharpness(bitmap), hash(bitmap), eyes?.closed(bitmap) == true)

    /**
     * Junta a medida à sessão (na thread da tela): marca borrada e olhos fechados e, se for da
     * mesma rajada de uma das fotos anteriores, deixa marcada como repetida a pior das duas.
     * Devolve as outras fotos que mudaram de marca.
     */
    fun apply(photo: SessionPhoto, m: Measure, photos: List<SessionPhoto>): List<SessionPhoto> {
        photo.sharpness = m.sharpness
        photo.hash = m.hash
        val index = photos.indexOf(photo).let { if (it < 0) photos.size else it }
        val before = photos.subList(0, index).filter { it.sharpness >= 0 && !it.deleted }
        var issues = 0
        if (isBlurry(m.sharpness, before.takeLast(20).filter { it.issues and BLURRY == 0 }.map { it.sharpness })) issues = issues or BLURRY
        if (m.eyesClosed) issues = issues or EYES_CLOSED
        val changed = ArrayList<SessionPhoto>()
        val burst = before.takeLast(4).filter { similar(it.hash, m.hash) }
        if (burst.isNotEmpty()) {
            val best = burst.lastOrNull { it.issues and DUPLICATE == 0 } ?: burst.last()
            val bestOthers = best.issues and DUPLICATE.inv()
            val mineBetter = issues == 0 && (bestOthers != 0 || m.sharpness > best.sharpness)
            if (mineBetter && !best.keep) {
                best.issues = best.issues or DUPLICATE
                changed += best
            } else if (!mineBetter) {
                issues = issues or DUPLICATE
            }
        }
        photo.issues = if (photo.keep) 0 else issues
        return changed
    }
}

/**
 * Olhos fechados, com o detector de rostos do Google que roda no próprio tablet (ML Kit). Só
 * conta rostos de tamanho razoável, para não marcar a foto por alguém lá no fundo.
 */
class EyeCheck(@Suppress("unused") private val context: Context) {
    private var created: com.google.mlkit.vision.face.FaceDetector? = null
    private val detector by lazy {
        com.google.mlkit.vision.face.FaceDetection.getClient(
            com.google.mlkit.vision.face.FaceDetectorOptions.Builder()
                .setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setClassificationMode(com.google.mlkit.vision.face.FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.08f)
                .build(),
        ).also { created = it }
    }

    /** true se alguém em destaque está de olhos fechados; null se não deu para analisar. */
    fun closed(bitmap: Bitmap): Boolean? = runCatching {
        val image = com.google.mlkit.vision.common.InputImage.fromBitmap(PhotoStore.scaled(bitmap, 1280), 0)
        val faces = com.google.android.gms.tasks.Tasks.await(detector.process(image), 10, java.util.concurrent.TimeUnit.SECONDS)
        val big = faces.filter { it.boundingBox.width() >= image.width * MIN_FACE }
        big.any { face ->
            val l = face.leftEyeOpenProbability
            val r = face.rightEyeOpenProbability
            l != null && r != null && l < CLOSED && r < CLOSED
        }
    }.onFailure { DiagLog.add("olhos: ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()

    fun close() {
        runCatching { created?.close() }
    }

    private companion object {
        const val MIN_FACE = 0.07f
        const val CLOSED = 0.2f
    }
}
