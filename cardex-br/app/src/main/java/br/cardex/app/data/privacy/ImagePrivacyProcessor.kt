package br.cardex.app.data.privacy

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import br.cardex.app.domain.model.ImageQualityIssue
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Pipeline de privacidade, executado 100% no aparelho ANTES de qualquer envio
 * ou de salvar a imagem na garagem:
 *
 * 1. Lê a foto, aplica a rotação EXIF e reduz para no máximo [MAX_EDGE] px.
 * 2. Detecta rostos (ML Kit) e regiões com aparência de placa (OCR local; o
 *    texto é descartado imediatamente).
 * 3. Borra essas regiões de forma irreversível (pixelização + desfoque).
 * 4. Grava um JPEG novo. Bitmap.compress não escreve EXIF: sem GPS, sem modelo
 *    do aparelho, sem data original.
 * 5. Apaga a foto original.
 *
 * Se a detecção falhar, o processamento falha: preferimos não enviar a enviar
 * uma imagem possivelmente sem proteção.
 */
class ImagePrivacyProcessor {

    data class Result(
        val sanitizedFile: File,
        val facesBlurred: Int,
        val platesBlurred: Int,
        val qualityIssue: ImageQualityIssue?,
    )

    class PrivacyProcessingException(cause: Throwable) : Exception("Falha ao proteger a imagem", cause)

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.05f)
                .build()
        )
    }
    private val textRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun process(original: File, output: File): Result = withContext(Dispatchers.Default) {
        try {
            val bitmap = decodeUpright(original)
            val image = InputImage.fromBitmap(bitmap, 0)

            val faceRects = faceDetector.process(image).await().map { it.boundingBox }
            val plateRects = textRecognizer.process(image).await().textBlocks
                .flatMap { block -> block.lines }
                .mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    // line.text só existe nesta expressão: não é guardado nem logado.
                    if (PlateHeuristics.looksLikePlate(line.text, box.width(), box.height())) box else null
                }

            val quality = ImageQualityAnalyzer.issueOf(measure(bitmap))

            val mutable = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            if (mutable !== bitmap) bitmap.recycle()
            faceRects.forEach { blurRegion(mutable, it.expand(0.25f)) }
            plateRects.forEach { blurRegion(mutable, it.expand(0.35f)) }

            withContext(Dispatchers.IO) {
                output.parentFile?.mkdirs()
                FileOutputStream(output).use { mutable.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            mutable.recycle()
            Result(output, faceRects.size, plateRects.size, quality)
        } catch (e: kotlinx.coroutines.CancellationException) {
            output.delete()
            throw e
        } catch (e: Exception) {
            output.delete()
            throw PrivacyProcessingException(e)
        } finally {
            // A foto original (com EXIF, sem borrões) nunca fica guardada.
            original.delete()
        }
    }

    private fun decodeUpright(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Imagem inválida")

        // Só lemos a orientação; nenhum outro metadado é usado ou copiado.
        val rotation = when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val longest = maxOf(decoded.width, decoded.height)
        val scale = if (longest > MAX_EDGE) MAX_EDGE.toFloat() / longest else 1f
        if (rotation == 0f && scale == 1f) return decoded
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
        if (out !== decoded) decoded.recycle()
        return out
    }

    private fun measure(bitmap: Bitmap): ImageQualityAnalyzer.Metrics {
        val w = 256
        val h = (bitmap.height * w.toFloat() / bitmap.width).toInt().coerceAtLeast(3)
        val small = bitmap.scale(w, h, filter = true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()
        val luma = IntArray(pixels.size) { i ->
            val c = pixels[i]
            (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)).toInt()
        }
        return ImageQualityAnalyzer.metrics(luma, w, h)
    }

    /** Pixeliza forte e depois suaviza: o conteúdo original não é recuperável. */
    private fun blurRegion(bitmap: Bitmap, rect: Rect) {
        val r = Rect(rect)
        if (!r.intersect(0, 0, bitmap.width, bitmap.height) || r.width() < 2 || r.height() < 2) return
        val region = Bitmap.createBitmap(bitmap, r.left, r.top, r.width(), r.height())
        val tinyW = (r.width() / 24).coerceAtLeast(2)
        val tinyH = (r.height() / 24).coerceAtLeast(2)
        val tiny = region.scale(tinyW, tinyH, filter = true)
        val medium = tiny.scale((tinyW * 3).coerceAtLeast(2), (tinyH * 3).coerceAtLeast(2), filter = true)
        val blurred = medium.scale(r.width(), r.height(), filter = true)
        Canvas(bitmap).drawBitmap(blurred, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        listOf(region, tiny, medium, blurred).distinct().forEach { if (it !== bitmap) it.recycle() }
    }

    private fun Rect.expand(fraction: Float): Rect {
        val dx = (width() * fraction / 2).toInt()
        val dy = (height() * fraction / 2).toInt()
        return Rect(left - dx, top - dy, right + dx, bottom + dy)
    }

    companion object {
        const val MAX_EDGE = 1280
    }
}
