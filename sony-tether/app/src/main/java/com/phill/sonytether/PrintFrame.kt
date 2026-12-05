package com.phill.sonytether

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Moldura das fotos impressas (papel 10×15 da Canon Selphy): a arte do evento em PNG, uma
 * em pé e/ou uma deitada, com a área da foto transparente; sem arte, uma moldura branca com
 * o nome do evento, a data e o seu Instagram. Os textos ficam guardados.
 */
class PrintFrame(context: Context) {
    private val prefs = context.getSharedPreferences("sony-tether", Context.MODE_PRIVATE)
    private val portraitFile = File(context.filesDir, "print-frame-portrait.png")
    private val landscapeFile = File(context.filesDir, "print-frame-landscape.png")

    var title: String
        get() = prefs.getString("print.title", "") ?: ""
        set(value) = prefs.edit().putString("print.title", value.trim()).apply()

    var subtitle: String
        get() = prefs.getString("print.subtitle", null) ?: SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(Date())
        set(value) = prefs.edit().putString("print.subtitle", value.trim()).apply()

    var handle: String
        get() = prefs.getString("print.handle", "") ?: ""
        set(value) = prefs.edit().putString("print.handle", value.trim()).apply()

    /** Mandar para o app SELPHY Photo Layout em vez da impressão do Android. */
    var viaSelphyApp: Boolean
        get() = prefs.getBoolean("print.selphy", false)
        set(value) = prefs.edit().putBoolean("print.selphy", value).apply()

    val hasPortraitArt get() = portraitFile.exists()
    val hasLandscapeArt get() = landscapeFile.exists()

    /**
     * Guarda uma arte; a orientação vem da própria imagem (mais alta que larga = em pé).
     * Devolve "em pé"/"deitada", ou null se não for uma imagem.
     */
    fun setArt(bytes: ByteArray): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val portrait = bounds.outHeight >= bounds.outWidth
        (if (portrait) portraitFile else landscapeFile).writeBytes(bytes)
        return if (portrait) "em pé" else "deitada"
    }

    fun clearArt() {
        portraitFile.delete()
        landscapeFile.delete()
    }

    /**
     * Cópia fixa para montar as fotos fora da thread da tela; as artes são lidas na hora. Sem
     * nome do evento ou @, usa os da sua marca.
     */
    fun snapshot(fallbackTitle: String = "", fallbackHandle: String = "") = Snapshot(
        title.ifBlank { fallbackTitle },
        subtitle,
        handle.ifBlank { fallbackHandle },
        portraitFile.takeIf { it.exists() },
        landscapeFile.takeIf { it.exists() },
    )

    class Snapshot(val title: String, val subtitle: String, val handle: String, val portraitArt: File?, val landscapeArt: File?) {
        /** Assinatura para saber se uma foto já montada ainda vale. */
        val signature get() = "$title|$subtitle|$handle|${portraitArt?.lastModified()}|${landscapeArt?.lastModified()}"
    }
}

/** Monta a foto no papel 10×15 (1200 × 1800 px, 300 dpi), em pé ou deitada. */
object PrintLayout {
    const val SHORT = 1200
    const val LONG = 1800

    /**
     * Orientação do papel: a da foto, se houver arte para ela (ou nenhuma arte); se só houver
     * arte na outra orientação, a da arte (a foto é cortada para caber).
     */
    fun portraitFor(photoPortrait: Boolean, hasPortraitArt: Boolean, hasLandscapeArt: Boolean) = when {
        photoPortrait && (hasPortraitArt || !hasLandscapeArt) -> true
        !photoPortrait && (hasLandscapeArt || !hasPortraitArt) -> false
        else -> !photoPortrait
    }

    /** Selo no canto da foto impressa: número da foto e QR (WhatsApp para pedir a digital). */
    class Tag(val number: String, val qr: String?)

    fun compose(photo: Bitmap, frame: PrintFrame.Snapshot, tag: Tag? = null): Bitmap {
        val portrait = portraitFor(photo.height >= photo.width, frame.portraitArt != null, frame.landscapeArt != null)
        val w = if (portrait) SHORT else LONG
        val h = if (portrait) LONG else SHORT
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val art = (if (portrait) frame.portraitArt else frame.landscapeArt)?.let { BitmapFactory.decodeFile(it.path) }
        if (art != null) {
            // Arte do evento por cima; a foto vai inteira na área transparente da arte (a janela),
            // para nada importante ficar escondido atrás da faixa.
            val scaledArt = Bitmap.createScaledBitmap(art, w, h, true)
            if (scaledArt !== art) art.recycle()
            val window = window(scaledArt) ?: RectF(0f, 0f, w.toFloat(), h.toFloat())
            drawCover(canvas, photo, window)
            canvas.drawBitmap(scaledArt, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            scaledArt.recycle()
            tag?.let { drawTag(canvas, window, it) }
        } else {
            val window = drawDefault(canvas, photo, w, h, frame)
            tag?.let { drawTag(canvas, window, it) }
        }
        return out
    }

    /**
     * A janela da arte: o retângulo onde ela é transparente. Null se quase não houver parte
     * transparente (aí a foto ocupa o papel inteiro, por baixo da arte).
     */
    fun window(art: Bitmap): RectF? {
        val w = art.width
        val h = art.height
        val step = 4
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        val row = IntArray(w)
        for (y in 0 until h step step) {
            art.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w step step) {
                if ((row[x] ushr 24) < 128) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < 0) return null
        val box = RectF(left.toFloat(), top.toFloat(), minOf(w, right + step).toFloat(), minOf(h, bottom + step).toFloat())
        return if (box.width() * box.height() < w * h * 0.1f) null else box
    }

    /** Moldura padrão: borda branca fina e uma faixa embaixo com o evento, a data e o @. */
    private fun drawDefault(canvas: Canvas, photo: Bitmap, w: Int, h: Int, frame: PrintFrame.Snapshot): RectF {
        canvas.drawColor(Color.WHITE)
        val margin = SHORT * 0.045f
        val band = if (h > w) LONG * 0.15f else SHORT * 0.19f
        val window = RectF(margin, margin, w - margin, h - band)
        drawCover(canvas, photo, window)

        val title = frame.title.ifBlank { "Revela" }
        val details = listOf(frame.subtitle, frame.handle.let { if (it.isBlank() || it.startsWith("@")) it else "@$it" })
            .filter { it.isNotBlank() }.joinToString("  ·  ")
        val center = w / 2f
        val usable = w - margin * 4
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF16130D.toInt()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = band * 0.28f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.04f
        }
        val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7A7468.toInt()
            textSize = band * 0.15f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.GOLD_DEEP }
        val bandTop = h - band
        val titleY = bandTop + band * (if (details.isEmpty()) 0.58f else 0.47f)
        canvas.drawText(TextUtils.ellipsize(title, titlePaint, usable, TextUtils.TruncateAt.END).toString(), center, titleY, titlePaint)
        if (details.isNotEmpty()) {
            canvas.drawRect(center - band * 0.22f, titleY + band * 0.1f, center + band * 0.22f, titleY + band * 0.1f + band * 0.018f, accent)
            canvas.drawText(TextUtils.ellipsize(details.uppercase(Locale("pt", "BR")), detailPaint, usable, TextUtils.TruncateAt.END).toString(), center, titleY + band * 0.33f, detailPaint)
        }
        return window
    }

    /**
     * Selo branco no canto de baixo à direita da foto: "FOTO 023" e, se houver, o QR que abre
     * o WhatsApp do fotógrafo com o pedido da digital já escrito.
     */
    fun drawTag(canvas: Canvas, window: RectF, tag: Tag) {
        val unit = minOf(canvas.width, canvas.height) / 100f
        val qr = tag.qr?.let { runCatching { QrCode.encode(it) }.getOrNull() }
        val qrSize = if (qr != null) unit * 21 else 0f
        val pad = unit * 1.6f
        val numberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF16130D.toInt()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textSize = unit * 3.4f
            textAlign = Paint.Align.CENTER
        }
        val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5A554C.toInt()
            textSize = unit * 2.1f
            textAlign = Paint.Align.CENTER
        }
        val label = "FOTO ${tag.number}"
        val hint = if (qr != null) "peça a digital" else ""
        val boxW = maxOf(qrSize, numberPaint.measureText(label), hintPaint.measureText(hint)) + pad * 2
        val boxH = pad + (if (qr != null) qrSize + pad * 0.6f else 0f) + numberPaint.textSize + (if (hint.isNotEmpty()) hintPaint.textSize * 1.3f else 0f) + pad
        val right = window.right - unit * 1.8f
        val bottom = window.bottom - unit * 1.8f
        val box = RectF(right - boxW, bottom - boxH, right, bottom)
        canvas.drawRoundRect(box, unit * 1.2f, unit * 1.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        var y = box.top + pad
        if (qr != null) {
            val cell = qrSize / (qr.size + 2)
            val left = box.centerX() - qrSize / 2 + cell
            val dark = Paint().apply { color = Color.BLACK }
            for (qy in 0 until qr.size) for (qx in 0 until qr.size) {
                if (qr.get(qx, qy)) canvas.drawRect(left + qx * cell, y + cell + qy * cell, left + (qx + 1) * cell, y + cell + (qy + 1) * cell, dark)
            }
            y += qrSize + pad * 0.6f
        }
        canvas.drawText(label, box.centerX(), y + numberPaint.textSize * 0.85f, numberPaint)
        if (hint.isNotEmpty()) canvas.drawText(hint, box.centerX(), y + numberPaint.textSize + hintPaint.textSize * 1.05f, hintPaint)
    }

    /** Preenche [target] com a foto, cortando o que sobrar (centralizado). */
    fun drawCover(canvas: Canvas, photo: Bitmap, target: RectF) {
        val scale = maxOf(target.width() / photo.width, target.height() / photo.height)
        val srcW = target.width() / scale
        val srcH = target.height() / scale
        val left = (photo.width - srcW) / 2f
        val top = (photo.height - srcH) / 2f
        val src = Rect(left.toInt(), top.toInt(), (left + srcW).toInt(), (top + srcH).toInt())
        canvas.drawBitmap(photo, src, target, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
}
