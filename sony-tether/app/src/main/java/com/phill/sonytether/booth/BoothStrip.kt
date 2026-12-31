package com.phill.sonytether.booth

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * Monta a tirinha (4 fotos em pé numa faixa 1:3, com o texto e o carimbo no pé), a página de
 * impressão e a versão story 1080×1920. Tudo no aparelho, com Canvas.
 */
object BoothStrip {
    /** Proporção de cada foto na tirinha: deitada 4:3, como nas cabines clássicas. */
    const val PHOTO_ASPECT = 4f / 3f

    /**
     * Marca do fotógrafo ([byline], [logo]) e arte do evento: [eventLogo] em [logoPlace] e a
     * moldura PNG de cada formato ([frames]), por cima de tudo.
     */
    class Brand(
        val byline: String,
        val logo: Bitmap?,
        val eventLogo: Bitmap? = null,
        val logoPlace: LogoPlace = LogoPlace.ABOVE,
        val frames: Map<BoothLayout, Bitmap> = emptyMap(),
    )

    /** Largura final de cada formato (a moldura PNG e o modelo usam esse tamanho). */
    fun outputWidth(layout: BoothLayout) = when {
        layout.isPostcard -> 1200
        layout.isGif -> 480
        else -> 900
    }

    private fun colors(style: StripStyle, theme: BoothTheme): Pair<Int, Int> = when (style.paper) {
        Paper.WHITE -> 0xFFFFFFFF.toInt() to 0xFF222222.toInt()
        Paper.BLACK -> 0xFF111111.toInt() to 0xFFFFFFFF.toInt()
        Paper.THEME -> theme.paper to theme.ink
    }

    /** Matriz de cor do efeito e do brilho escolhidos. */
    fun matrix(effect: Effect, brightness: Int): ColorMatrix {
        val m = ColorMatrix()
        when (effect) {
            Effect.COLOR -> {}
            Effect.PB -> {
                m.setSaturation(0f)
                m.postConcat(contrast(1.15f))
            }
            Effect.RETRO -> {
                m.setSaturation(0.55f)
                m.postConcat(ColorMatrix(floatArrayOf(1.08f, 0f, 0f, 0f, 18f, 0f, 1.0f, 0f, 0f, 10f, 0f, 0f, 0.82f, 0f, 4f, 0f, 0f, 0f, 1f, 0f)))
                m.postConcat(contrast(0.9f))
            }
            Effect.WARM -> m.set(floatArrayOf(1.08f, 0f, 0f, 0f, 6f, 0f, 1.02f, 0f, 0f, 2f, 0f, 0f, 0.88f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            Effect.COLD -> m.set(floatArrayOf(0.9f, 0f, 0f, 0f, 0f, 0f, 1.0f, 0f, 0f, 2f, 0f, 0f, 1.1f, 0f, 8f, 0f, 0f, 0f, 1f, 0f))
        }
        if (brightness != 0) {
            val b = brightness.coerceIn(-50, 50) * 1.4f
            m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, b, 0f, 1f, 0f, 0f, b, 0f, 0f, 1f, 0f, b, 0f, 0f, 0f, 1f, 0f)))
        }
        return m
    }

    private fun contrast(c: Float): ColorMatrix {
        val t = 128f * (1f - c)
        return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    }

    /** O pedaço central de [src] na proporção [aspect] (largura/altura). */
    fun centerCrop(w: Int, h: Int, aspect: Float): Rect {
        return if (w.toFloat() / h > aspect) {
            val cw = (h * aspect).toInt()
            Rect((w - cw) / 2, 0, (w - cw) / 2 + cw, h)
        } else {
            val ch = (w / aspect).toInt()
            Rect(0, (h - ch) / 2, w, (h - ch) / 2 + ch)
        }
    }

    /** Onde fica cada foto numa tirinha de largura [w] (altura 3w), ou no 10×15 do [layout]. */
    fun slots(w: Int, layout: BoothLayout = BoothLayout.STRIP): List<RectF> {
        when (layout) {
            BoothLayout.STRIP, BoothLayout.STRIP3 -> {
                val m = w * 0.09f
                val gap = w * 0.035f
                val pw = w - 2 * m
                val ph = pw / PHOTO_ASPECT
                return (0 until layout.shots).map { i ->
                    val top = m + i * (ph + gap)
                    RectF(m, top, m + pw, top + ph)
                }
            }
            BoothLayout.GRID -> {
                val m = w * 0.06f
                val gap = w * 0.03f
                val pw = (w - 2 * m - gap) / 2
                val ph = pw / layout.aspect
                return (0 until 4).map { i ->
                    val left = m + (i % 2) * (pw + gap)
                    val top = m + (i / 2) * (ph + gap)
                    RectF(left, top, left + pw, top + ph)
                }
            }
            BoothLayout.BOOMERANG, BoothLayout.GIF -> {
                val m = w * 0.05f
                return listOf(RectF(m, m, w - m, w - m))
            }
            BoothLayout.SINGLE -> {
                val m = w * 0.06f
                val pw = w - 2 * m
                return listOf(RectF(m, m, m + pw, m + pw / layout.aspect))
            }
        }
    }

    /**
     * A tirinha: [photos] (até 4; faltando, fica o espaço vazio), o [text] já preenchido e o carimbo.
     * [w] é a largura em pixels; a altura é 3w.
     */
    fun render(photos: List<Bitmap?>, style: StripStyle, theme: BoothTheme, text: String, year: String, brand: Brand, w: Int, layout: BoothLayout = BoothLayout.STRIP, date: String = year): Bitmap {
        val out = renderBase(photos, style, theme, text, year, brand, w, layout, date)
        // Moldura do evento por cima de tudo, esticada para a página (o modelo tem o tamanho certo).
        brand.frames[layout]?.let { art ->
            Canvas(out).drawBitmap(art, null, RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return out
    }

    /** O logo do evento dentro de [r], centrado, sem distorcer. */
    private fun drawLogo(c: Canvas, logo: Bitmap, r: RectF) {
        val scale = minOf(r.width() / logo.width, r.height() / logo.height)
        val lw = logo.width * scale
        val lh = logo.height * scale
        c.drawBitmap(logo, null, RectF(r.centerX() - lw / 2, r.centerY() - lh / 2, r.centerX() + lw / 2, r.centerY() + lh / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    private fun renderBase(photos: List<Bitmap?>, style: StripStyle, theme: BoothTheme, text: String, year: String, brand: Brand, w: Int, layout: BoothLayout, date: String): Bitmap {
        val h = (w * layout.pageRatio).toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val (bg, ink) = colors(style, theme)
        c.drawColor(bg)
        val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix(style.effect, style.brightness))
        }
        val empty = Paint().apply { color = if (bg == 0xFFFFFFFF.toInt()) 0xFFE6E6E6.toInt() else 0x33FFFFFF }
        val slots = slots(w, layout)
        slots.forEachIndexed { i, r ->
            val p = photos.getOrNull(i)
            if (p == null) c.drawRect(r, empty)
            else {
                c.drawBitmap(p, centerCrop(p.width, p.height, layout.aspect), r, photoPaint)
                if (style.light) lightLeak(c, r, i)
                if (style.grain) grain(c, r, w)
            }
            // Selo: o logo do evento no canto de baixo de cada foto.
            if (brand.logoPlace == LogoPlace.CORNER) brand.eventLogo?.let { logo ->
                val size = r.width() * 0.24f
                val m = r.width() * 0.035f
                drawLogo(c, logo, RectF(r.right - m - size, r.bottom - m - size, r.right - m, r.bottom - m))
            }
        }
        if (layout.isGif) {
            drawPostcardFoot(c, RectF(w * 0.06f, slots.maxOf { it.bottom } + w * 0.02f, w * 0.94f, h - w * 0.03f), style, theme, ink, text, year, date, brand, w)
            return out
        }
        if (layout.isPostcard) {
            drawPostcardFoot(c, RectF(w * 0.06f, slots.maxOf { it.bottom } + w * 0.025f, w * 0.94f, h - w * 0.035f), style, theme, ink, text, year, date, brand, w)
            return out
        }
        // Pé da tirinha: texto, carimbo e a marca do fotógrafo.
        val footTop = slots.last().bottom + w * 0.03f
        val foot = RectF(w * 0.09f, footTop, w * 0.91f, h - w * 0.05f)
        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = typeface(style.font)
            textAlign = Paint.Align.CENTER
        }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            alpha = 170
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = w * 0.04f
        }
        val hasStamp = style.stamp == Stamp.YEAR || style.stamp == Stamp.DATE || (style.stamp == Stamp.LOGO && brand.logo != null)
        // Com 3 fotos o pé fica alto: o carimbo não cresce além de um tamanho de carimbo.
        val stampH = if (hasStamp) minOf(foot.height() * 0.38f, w * 0.17f) else 0f
        val bylineH = if (brand.byline.isNotBlank()) small.textSize * 1.6f else 0f
        val textArea = foot.height() - stampH - bylineH
        val footLogo = brand.eventLogo?.takeIf { brand.logoPlace != LogoPlace.CORNER }
        when {
            footLogo != null && (brand.logoPlace == LogoPlace.FOOT || text.isBlank()) ->
                drawLogo(c, footLogo, RectF(foot.left, foot.top + textArea * 0.08f, foot.right, foot.top + textArea * 0.92f))
            footLogo != null -> {
                drawLogo(c, footLogo, RectF(foot.left, foot.top + textArea * 0.04f, foot.right, foot.top + textArea * 0.6f))
                fit(title, text, foot.width(), textArea * 0.3f)
                c.drawText(text, foot.centerX(), foot.top + textArea * 0.8f - (title.descent() + title.ascent()) / 2, title)
            }
            text.isNotBlank() -> {
                fit(title, text, foot.width(), textArea * 0.55f)
                val y = foot.top + textArea / 2 - (title.descent() + title.ascent()) / 2
                c.drawText(text, foot.centerX(), y, title)
            }
        }
        if (hasStamp) {
            val sTop = foot.top + textArea
            if (style.stamp == Stamp.YEAR || style.stamp == Stamp.DATE) {
                val label = if (style.stamp == Stamp.DATE) date else year
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = theme.accent.takeIf { style.paper == Paper.THEME } ?: ink
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                    letterSpacing = if (style.stamp == Stamp.DATE) 0.12f else 0.3f
                    textSize = stampH * 0.6f
                }
                fit(p, label, foot.width(), p.textSize)
                c.drawText(label, foot.centerX(), sTop + stampH / 2 - (p.descent() + p.ascent()) / 2, p)
            } else brand.logo?.let { logo ->
                val lh = stampH * 0.85f
                val lw = (lh * logo.width / logo.height).coerceAtMost(foot.width() * 0.6f)
                val lh2 = lw * logo.height / logo.width
                val r = RectF(foot.centerX() - lw / 2, sTop + (stampH - lh2) / 2, foot.centerX() + lw / 2, sTop + (stampH + lh2) / 2)
                c.drawBitmap(logo, null, r, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            }
        }
        if (brand.byline.isNotBlank()) {
            fit(small, brand.byline, foot.width(), small.textSize)
            c.drawText(brand.byline, foot.centerX(), foot.bottom - small.descent(), small)
        }
        return out
    }

    /**
     * Quadros do GIF: cada quadro de [frames] com a moldura, o texto e os efeitos escolhidos.
     * No boomerang os quadros voltam (ida e volta, sem repetir as pontas).
     */
    fun gifFrames(frames: List<Bitmap>, style: StripStyle, theme: BoothTheme, text: String, year: String, date: String, brand: Brand, w: Int, layout: BoothLayout): List<Bitmap> {
        val one = frames.map { render(listOf(it), style, theme, text, year, brand, w, layout, date) }
        return if (layout == BoothLayout.BOOMERANG && one.size > 2) one + one.subList(1, one.size - 1).reversed() else one
    }

    /** Tempo de cada quadro: rápido no boomerang, devagar nas fotos. */
    fun gifDelay(layout: BoothLayout) = if (layout == BoothLayout.BOOMERANG) 80 else 650

    /**
     * Modelo para criar a moldura (no Canva, Photoshop…): o tamanho final do formato, cinza
     * claro em volta e as áreas das fotos transparentes, com o nome de cada uma.
     */
    fun template(layout: BoothLayout): Bitmap {
        val w = outputWidth(layout)
        val h = (w * layout.pageRatio).toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFFE9E9E9.toInt())
        val clear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE9B45A.toInt()
            style = Paint.Style.STROKE
            strokeWidth = w * 0.004f
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(w * 0.02f, w * 0.012f), 0f)
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF9A9A9A.toInt()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        slots(w, layout).forEachIndexed { i, r ->
            c.drawRect(r, clear)
            c.drawRect(r, edge)
            val t = if (layout == BoothLayout.BOOMERANG) "BOOMERANG" else "FOTO ${i + 1}"
            label.textSize = r.width() * 0.08f
            c.drawText(t, r.centerX(), r.centerY() - (label.descent() + label.ascent()) / 2, label)
        }
        val note = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF7A7A7A.toInt()
            textAlign = Paint.Align.CENTER
        }
        val lines = listOf("Modelo Revela · ${layout.label} · ${w}×$h px", "Use como guia: apague o cinza, o tracejado e os textos; deixe as fotos transparentes e salve em PNG")
        val bottom = slots(w, layout).maxOf { it.bottom }
        lines.forEachIndexed { i, line ->
            fit(note, line, w * 0.86f, w * 0.032f)
            c.drawText(line, w / 2f, bottom + (h - bottom) * (0.4f + 0.25f * i), note)
        }
        return out
    }

    /** Pé do 10×15: faixa larga e baixa, então texto, carimbo e marca em linhas proporcionais. */
    private fun drawPostcardFoot(c: Canvas, foot: RectF, style: StripStyle, theme: BoothTheme, ink: Int, text: String, year: String, date: String, brand: Brand, w: Int) {
        val hasStamp = style.stamp == Stamp.YEAR || style.stamp == Stamp.DATE || (style.stamp == Stamp.LOGO && brand.logo != null)
        val hasByline = brand.byline.isNotBlank()
        val footLogo = brand.eventLogo?.takeIf { brand.logoPlace != LogoPlace.CORNER }
        val showText = text.isNotBlank() && !(footLogo != null && brand.logoPlace == LogoPlace.FOOT)
        val parts = listOfNotNull(
            if (footLogo != null) "logo" to (if (showText) 0.55f else 0.7f) else null,
            if (showText) "text" to (if (footLogo != null) 0.35f else 0.5f) else null,
            if (hasStamp) "stamp" to 0.3f else null,
            if (hasByline) "byline" to 0.2f else null,
        )
        val total = parts.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(0.01f)
        var top = foot.top
        for ((kind, share) in parts) {
            val rowH = foot.height() * share / total
            val cy = top + rowH / 2
            when (kind) {
                "logo" -> footLogo?.let { drawLogo(c, it, RectF(foot.left, top + rowH * 0.06f, foot.right, top + rowH * 0.94f)) }
                "text" -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ink
                        typeface = typeface(style.font)
                        textAlign = Paint.Align.CENTER
                    }
                    fit(p, text, foot.width(), (rowH * 0.8f).coerceAtMost(w * 0.09f))
                    c.drawText(text, foot.centerX(), cy - (p.descent() + p.ascent()) / 2, p)
                }
                "stamp" -> if (style.stamp == Stamp.YEAR || style.stamp == Stamp.DATE) {
                    val label = if (style.stamp == Stamp.DATE) date else year
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = theme.accent.takeIf { style.paper == Paper.THEME } ?: ink
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                        letterSpacing = 0.3f
                        textSize = (rowH * 0.7f).coerceAtMost(w * 0.05f)
                    }
                    fit(p, label, foot.width(), p.textSize)
                    c.drawText(label, foot.centerX(), cy - (p.descent() + p.ascent()) / 2, p)
                } else brand.logo?.let { logo ->
                    val lh = rowH * 0.85f
                    val lw = (lh * logo.width / logo.height).coerceAtMost(foot.width() * 0.5f)
                    val lh2 = lw * logo.height / logo.width
                    c.drawBitmap(logo, null, RectF(foot.centerX() - lw / 2, cy - lh2 / 2, foot.centerX() + lw / 2, cy + lh2 / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                }
                "byline" -> {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ink
                        alpha = 170
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                        textAlign = Paint.Align.CENTER
                    }
                    fit(p, brand.byline, foot.width(), (rowH * 0.6f).coerceAtMost(w * 0.03f))
                    c.drawText(brand.byline, foot.centerX(), cy - (p.descent() + p.ascent()) / 2, p)
                }
            }
            top += rowH
        }
    }

    fun typeface(font: Font): Typeface = when (font) {
        Font.CLASSIC -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        Font.SCRIPT -> Typeface.create("cursive", Typeface.BOLD)
        Font.MODERN -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Grão de filme: ruído fixo (sempre o mesmo, para a prévia bater com a final) em mosaico. */
    private val noise: Bitmap by lazy {
        val n = 160
        val rnd = java.util.Random(7)
        val px = IntArray(n * n) {
            val v = rnd.nextInt(256)
            val a = 18 + rnd.nextInt(34)
            (a shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    private fun grain(c: Canvas, r: RectF, w: Int) {
        val p = Paint().apply {
            shader = android.graphics.BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                // Mesmo tamanho de grão em relação à foto, na prévia pequena ou na impressão.
                setLocalMatrix(android.graphics.Matrix().apply { setScale(w / 900f, w / 900f) })
            }
        }
        c.drawRect(r, p)
    }

    /** Luz quente num canto (alterna de lado a cada foto) e um leve escurecer nas bordas. */
    private fun lightLeak(c: Canvas, r: RectF, i: Int) {
        val x = if (i % 2 == 0) r.left else r.right
        val radius = maxOf(r.width(), r.height()) * 0.85f
        c.save()
        c.clipRect(r)
        c.drawRect(r, Paint().apply {
            shader = android.graphics.RadialGradient(x, r.top, radius, intArrayOf(0x99FF9A3C.toInt(), 0x33FF6A2C, 0x00FF6A2C), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        })
        c.drawRect(r, Paint().apply {
            shader = android.graphics.RadialGradient(r.centerX(), r.centerY(), maxOf(r.width(), r.height()) * 0.75f, intArrayOf(0x00000000, 0x00000000, 0x55000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        })
        c.restore()
    }

    /** Diminui o texto até caber em [maxW] (começando em [maxSize]). */
    private fun fit(p: Paint, text: String, maxW: Float, maxSize: Float) {
        p.textSize = maxSize
        val tw = p.measureText(text)
        if (tw > maxW) p.textSize = maxSize * maxW / tw
    }

    /** Página para a impressora: duas tirinhas lado a lado (10×15 em pé) ou a tirinha sozinha. */
    fun printPage(strip: Bitmap, mode: StripPrint, layout: BoothLayout = BoothLayout.STRIP): Bitmap {
        // O 10×15 já é a página; a escolha de tirinha (dupla ou sozinha) vale só para a tirinha.
        if (!layout.isStrip || mode == StripPrint.STRIP) return strip
        val page = Bitmap.createBitmap(strip.width * 2, strip.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(page)
        c.drawBitmap(strip, 0f, 0f, null)
        c.drawBitmap(strip, strip.width.toFloat(), 0f, null)
        // Marca de corte bem fina no meio, só em cima e embaixo.
        val cut = Paint().apply { color = 0x55888888; strokeWidth = 2f }
        val x = strip.width.toFloat()
        c.drawLine(x, 0f, x, strip.height * 0.01f, cut)
        c.drawLine(x, strip.height * 0.99f, x, strip.height.toFloat(), cut)
        return page
    }

    /** Versão story 1080×1920: a tirinha (ou o 10×15) no meio, o texto do evento e a marca do fotógrafo. */
    fun story(strip: Bitmap, theme: BoothTheme, event: String, brand: Brand): Bitmap {
        val w = 1080
        val h = 1920
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val bg = Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), theme.paper, darker(theme.paper), Shader.TileMode.CLAMP) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        // Cabe a peça (tirinha ou 10×15) numa caixa de 860×1480 no meio, sem distorcer.
        val scale = minOf(860f / strip.width, 1480f / strip.height)
        val sw = strip.width * scale
        val sh = strip.height * scale
        val left = (w - sw) / 2
        val top = 170f + (1480f - sh) / 2
        c.save()
        c.rotate(-3f, w / 2f, top + sh / 2)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
        c.drawRect(left + 14, top + 20, left + sw + 14, top + sh + 20, shadow)
        c.drawBitmap(strip, null, RectF(left, top, left + sw, top + sh), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        c.restore()
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.ink
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        if (event.isNotBlank()) {
            fit(ink, event, w * 0.86f, 64f)
            c.drawText(event, w / 2f, 110f, ink)
        }
        var y = top + sh + 120f
        brand.logo?.let { logo ->
            val lh = 110f
            val lw = (lh * logo.width / logo.height).coerceAtMost(w * 0.5f)
            val lh2 = lw * logo.height / logo.width
            c.drawBitmap(logo, null, RectF(w / 2f - lw / 2, y - 60, w / 2f + lw / 2, y - 60 + lh2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            y += lh2
        }
        if (brand.byline.isNotBlank()) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = theme.ink
                alpha = 210
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            fit(p, brand.byline, w * 0.86f, 44f)
            c.drawText(brand.byline, w / 2f, y.coerceAtMost(h - 60f), p)
        }
        return out
    }

    private fun darker(color: Int): Int {
        val r = ((color shr 16) and 0xFF) * 6 / 10
        val g = ((color shr 8) and 0xFF) * 6 / 10
        val b = (color and 0xFF) * 6 / 10
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
