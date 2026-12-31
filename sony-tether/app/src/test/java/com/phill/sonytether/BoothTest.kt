package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.phill.sonytether.booth.BoothActivity
import com.phill.sonytether.booth.BoothLayout
import com.phill.sonytether.booth.LogoPlace
import com.phill.sonytether.booth.BoothSettings
import com.phill.sonytether.booth.BoothStrip
import com.phill.sonytether.booth.BoothTheme
import com.phill.sonytether.booth.Effect
import com.phill.sonytether.booth.Paper
import com.phill.sonytether.booth.PayMode
import com.phill.sonytether.booth.Payment
import com.phill.sonytether.booth.Stamp
import com.phill.sonytether.booth.StripPrint
import com.phill.sonytether.booth.StripStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/** Cabine de Fotos: cobrança, tirinha, story e as telas (capturas com -Pscreenshots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
class BoothTest {

    /** Foto de mentira: fundo colorido e "pessoas" (círculos), para não usar foto de cliente. */
    private fun fake(color: Int, seed: Int): Bitmap {
        val b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(color)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 3) {
            p.color = listOf(0xFFF2C9A0.toInt(), 0xFFB07A55.toInt(), 0xFF8A5A3B.toInt())[(i + seed) % 3]
            val x = 400f + i * 400f
            c.drawCircle(x, 520f, 150f, p)
            p.color = listOf(0xFF2B4C7E.toInt(), 0xFFE8E8E8.toInt(), 0xFF7E2B4C.toInt())[(i + seed) % 3]
            c.drawRect(x - 200f, 700f, x + 200f, 1200f, p)
        }
        return b
    }

    private val shots get() = listOf(fake(0xFF5FA8D3.toInt(), 0), fake(0xFFE9B45A.toInt(), 1), fake(0xFF7FB77E.toInt(), 2), fake(0xFFE07A9F.toInt(), 0))
    private val brand = BoothStrip.Brand("Phill Cassiano Fotografia · @phill", null)

    @Test
    fun freeNeverStopsTheGuest() {
        assertFalse(Payment.needsGate(PayMode.FREE))
        assertTrue(Payment.canDeliver(PayMode.FREE, unlocked = false))
    }

    @Test
    fun paidNeverDeliversBeforeConfirmation() {
        for (mode in listOf(PayMode.PAID, PayMode.CODE)) {
            assertTrue(Payment.needsGate(mode))
            assertFalse(Payment.canDeliver(mode, unlocked = false))
            assertTrue(Payment.canDeliver(mode, unlocked = true))
        }
    }

    @Test
    fun eachCodeUnlocksOneSession() {
        val s = BoothSettings(RuntimeEnvironment.getApplication())
        s.codes = "festa1\nFESTA2, festa3"
        s.resetCodes()
        assertEquals(3, s.codesLeft)
        assertNull(s.useCode(" Festa1 "))
        assertEquals("Esse código já foi usado.", s.useCode("festa1"))
        assertEquals("Código não encontrado. Confira com o fotógrafo.", s.useCode("outro"))
        assertEquals("Digite o código.", s.useCode("  "))
        assertEquals(2, s.codesLeft)
    }

    @Test
    fun themeTextFillsEventAndDate() {
        assertEquals("Ana e Leo · 31/12/2026", BoothTheme.fill("{evento} · {data}", "Ana e Leo", "31/12/2026"))
        assertEquals("31/12/2026", BoothTheme.fill("{evento} · {data}", "", "31/12/2026"))
        assertEquals("Feliz Ano Novo", BoothTheme.fill("Feliz Ano Novo", "x", "y"))
        assertEquals(6, BoothTheme.ALL.size)
        assertTrue(BoothTheme.ALL.all { it.poses.size >= 4 })
    }

    @Test
    fun customPosesAndTextPerTheme() {
        val s = BoothSettings(RuntimeEnvironment.getApplication())
        val t = BoothTheme.byId("casamento")
        s.setPoses(t, "Beijo\n\n  Abraço  \n")
        assertEquals(listOf("Beijo", "Abraço"), s.poses(t))
        s.setPoses(t, "")
        assertEquals(t.poses, s.poses(t))
        s.setText(t, "Ana & Leo")
        assertEquals("Ana & Leo", s.text(t))
    }

    @Test
    fun stripIsOneByThreeWithFourLandscapePhotos() {
        val strip = BoothStrip.render(shots, StripStyle(text = "Feliz Ano Novo"), BoothTheme.byId("ano-novo"), "Feliz Ano Novo", "2026", brand, 600)
        assertEquals(600, strip.width)
        assertEquals(1800, strip.height)
        val slots = BoothStrip.slots(600)
        assertEquals(4, slots.size)
        for (r in slots) assertEquals(4f / 3f, r.width() / r.height(), 0.01f)
        assertTrue(slots.last().bottom < 1800 * 0.9f)
        // Papel branco em volta, foto dentro.
        assertEquals(Color.WHITE, strip.getPixel(5, 5))
        assertTrue(strip.getPixel(slots[0].centerX().toInt(), (slots[0].top + 10).toInt()) != Color.WHITE)
    }

    @Test
    fun effectsChangeTheColors() {
        val src = intArrayOf(200, 120, 80)
        fun apply(e: Effect, bright: Int = 0): FloatArray {
            val m = BoothStrip.matrix(e, bright).array
            return FloatArray(3) { r -> m[r * 5] * src[0] + m[r * 5 + 1] * src[1] + m[r * 5 + 2] * src[2] + m[r * 5 + 4] }
        }
        val pb = apply(Effect.PB)
        assertTrue(abs(pb[0] - pb[1]) < 1f && abs(pb[1] - pb[2]) < 1f)
        assertTrue(apply(Effect.WARM)[0] > apply(Effect.COLD)[0])
        assertTrue(apply(Effect.COLD)[2] > apply(Effect.WARM)[2])
        assertTrue(apply(Effect.COLOR, 30)[1] > apply(Effect.COLOR)[1])
    }

    @Test
    fun centerCropKeepsTheMiddle() {
        val r = BoothStrip.centerCrop(3000, 4000, 4f / 3f)
        assertEquals(3000, r.width())
        assertEquals(2250, r.height())
        assertEquals(875, r.top)
    }

    @Test
    fun doublePrintAndStory() {
        val strip = BoothStrip.render(shots, StripStyle(paper = Paper.THEME, stamp = Stamp.YEAR), BoothTheme.byId("aniversario"), "Parabéns!", "2026", brand, 600)
        val page = BoothStrip.printPage(strip, StripPrint.DOUBLE)
        assertEquals(1200, page.width)
        assertEquals(1800, page.height)
        assertEquals(strip, BoothStrip.printPage(strip, StripPrint.STRIP))
        val story = BoothStrip.story(strip, BoothTheme.byId("aniversario"), "Festa da Ana", brand)
        assertEquals(1080, story.width)
        assertEquals(1920, story.height)
    }

    @Test
    fun postcardIsTenByFifteenWithPortraitPhotos() {
        for (layout in listOf(BoothLayout.GRID, BoothLayout.SINGLE)) {
            val page = BoothStrip.render(shots, StripStyle(stamp = Stamp.YEAR), BoothTheme.byId("ano-novo"), "Feliz Ano Novo", "2027", brand, 1200, layout)
            assertEquals(1200, page.width)
            assertEquals(1800, page.height)
            val slots = BoothStrip.slots(1200, layout)
            assertEquals(layout.shots, slots.size)
            slots.forEach { r ->
                assertEquals(3f / 4f, r.width() / r.height(), 0.01f)
                assertTrue(r.left >= 0f && r.right <= 1200f && r.bottom < 1800f * 0.9f)
            }
            // O 10×15 já é a folha: não duplica como a tirinha.
            assertEquals(1200, BoothStrip.printPage(page, StripPrint.DOUBLE, layout).width)
            assertEquals(1920, BoothStrip.story(page, BoothTheme.byId("ano-novo"), "Réveillon", brand).height)
        }
        assertEquals(1, BoothLayout.SINGLE.shots)
        val grid = BoothStrip.slots(1000, BoothLayout.GRID)
        assertTrue(grid[1].left > grid[0].right && grid[2].top > grid[0].bottom)
    }

    @Test
    fun filmTouchesDateAndThreePhotoStrip() {
        val theme = BoothTheme.byId("ano-novo")
        val plain = BoothStrip.render(shots, StripStyle(), theme, "Oi", "2027", brand, 300)
        val film = BoothStrip.render(shots, StripStyle(grain = true, light = true), theme, "Oi", "2027", brand, 300)
        val r = BoothStrip.slots(300)[0]
        assertTrue(plain.getPixel(r.left.toInt() + 3, r.top.toInt() + 3) != film.getPixel(r.left.toInt() + 3, r.top.toInt() + 3))
        // Mesma escolha, mesmo resultado: a prévia bate com a impressão.
        assertTrue(film.sameAs(BoothStrip.render(shots, StripStyle(grain = true, light = true), theme, "Oi", "2027", brand, 300)))
        val three = BoothStrip.slots(300, BoothLayout.STRIP3)
        assertEquals(3, three.size)
        assertEquals(900, BoothStrip.render(shots, StripStyle(stamp = Stamp.DATE), theme, "Oi", "2027", brand, 300, BoothLayout.STRIP3, "31.12.2026").height)
        for (font in com.phill.sonytether.booth.Font.values()) assertNotNull(BoothStrip.typeface(font))
    }

    @Test
    fun gifIsValidAndBoomerangGoesBackAndForth() {
        val theme = BoothTheme.byId("ano-novo")
        // Quadros que "andam": o grupo desliza para o lado, como num boomerang de verdade.
        val raw = (0 until 6).map { k ->
            Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b)
                c.drawColor(0xFF5FA8D3.toInt())
                c.drawCircle(80f + k * 25f, 120f, 40f, android.graphics.Paint().apply { color = 0xFFF2C9A0.toInt() })
            }
        }
        val frames = BoothStrip.gifFrames(raw, StripStyle(), theme, "Brinde!", "2027", "31.12.2026", brand, 240, BoothLayout.BOOMERANG)
        assertEquals(6 + 4, frames.size) // ida (6) e volta sem as pontas (4)
        assertEquals(240, frames[0].width)
        assertEquals(288, frames[0].height)
        assertTrue(frames[1].sameAs(frames[9]))
        val gif = com.phill.sonytether.booth.GifEncoder.encode(frames, List(frames.size) { 80 })
        assertEquals("GIF89a", String(gif, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, gif.last().toInt() and 0xFF)
        assertTrue(String(gif, Charsets.ISO_8859_1).contains("NETSCAPE2.0"))
        // 10 quadros = 10 descritores de imagem.
        assertEquals(10, Regex("\u0021\u00F9\u0004").findAll(String(gif, Charsets.ISO_8859_1)).count())
        System.getProperty("screenshots")?.let { File(it, "tirinha-9-boomerang.gif").writeBytes(gif) }
        assertEquals(4, BoothStrip.gifFrames(raw.take(4), StripStyle(), theme, "", "2027", "", brand, 200, BoothLayout.GIF).size)
    }

    @Test
    fun cameraFramesStandUpright() {
        // Quadro 4×2: Y crescente da esquerda para a direita; girado 90° fica 2×4 de pé.
        val w = 4
        val h = 2
        val y = ByteArray(w * h) { i -> (16 + (i % w) * 60).toByte() }
        val uv = ByteArray(4) { 128.toByte() }
        val (px, size) = com.phill.sonytether.booth.GifEncoder.yuvToArgb(w, h, y, w, uv, uv, 2, 1, 90)
        assertEquals(2 to 4, size)
        fun lum(c: Int) = c and 0xFF
        // Depois de girar 90° no sentido horário, o que era a esquerda fica em cima.
        assertTrue(lum(px[0]) < lum(px[3 * 2]))
        val (same, s0) = com.phill.sonytether.booth.GifEncoder.yuvToArgb(w, h, y, w, uv, uv, 2, 1, 0)
        assertEquals(4 to 2, s0)
        assertEquals(0, lum(same[0]))
    }

    /** Um logo de evento de mentira: anel dourado com "R&M" (PNG com fundo transparente). */
    private fun fakeLogo(): Bitmap = Bitmap.createBitmap(400, 220, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC9A227.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = 10f }
        c.drawOval(android.graphics.RectF(10f, 10f, 390f, 210f), p)
        p.style = android.graphics.Paint.Style.FILL
        p.textSize = 120f
        p.textAlign = android.graphics.Paint.Align.CENTER
        p.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
        c.drawText("R&M", 200f, 152f, p)
    }

    /** Uma moldura de evento feita sobre o modelo: borda colorida e as fotos transparentes. */
    private fun fakeFrame(layout: BoothLayout): Bitmap {
        val t = BoothStrip.template(layout)
        val out = Bitmap.createBitmap(t.width, t.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val w = t.width.toFloat()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A1F3D.toInt() }
        // Faixa de cima e de baixo e laterais finas, com folhas douradas nos cantos.
        c.drawRect(0f, 0f, w, w * 0.04f, paint)
        c.drawRect(0f, t.height - w * 0.04f, w, t.height.toFloat(), paint)
        c.drawRect(0f, 0f, w * 0.02f, t.height.toFloat(), paint)
        c.drawRect(w - w * 0.02f, 0f, w, t.height.toFloat(), paint)
        paint.color = 0xFFC9A227.toInt()
        for ((x, y) in listOf(0f to 0f, w to 0f, 0f to t.height.toFloat(), w to t.height.toFloat())) c.drawCircle(x, y, w * 0.08f, paint)
        return out
    }

    @Test
    fun eventLogoAndFrame() {
        val theme = BoothTheme.byId("ano-novo")
        val logo = fakeLogo()
        val corner = BoothStrip.render(shots, StripStyle(), theme, "Oi", "2027", BoothStrip.Brand("", null, logo, LogoPlace.CORNER), 300)
        val plain = BoothStrip.render(shots, StripStyle(), theme, "Oi", "2027", brand, 300)
        val r = BoothStrip.slots(300)[0]
        // O selo fica no canto de baixo à direita da foto (o centro da foto não muda).
        assertTrue(corner.getPixel(r.centerX().toInt(), r.centerY().toInt()) == plain.getPixel(r.centerX().toInt(), r.centerY().toInt()))
        val frame = fakeFrame(BoothLayout.GRID)
        val framed = BoothStrip.render(shots, StripStyle(), theme, "Oi", "2027", BoothStrip.Brand("", null, frames = mapOf(BoothLayout.GRID to frame)), 1200, BoothLayout.GRID)
        assertEquals(0xFF7A1F3D.toInt(), framed.getPixel(600, 5))
        val slot = BoothStrip.slots(1200, BoothLayout.GRID)[0]
        assertEquals(0, android.graphics.Color.alpha(BoothStrip.template(BoothLayout.GRID).getPixel(slot.left.toInt() + 40, slot.top.toInt() + 40)))
        // Guardar e tirar o logo e a moldura.
        val dir = java.nio.file.Files.createTempDirectory("arte").toFile()
        val art = com.phill.sonytether.booth.BoothArt(dir)
        val png = java.io.ByteArrayOutputStream().also { logo.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        assertTrue(art.setLogo(png))
        assertTrue(art.hasLogo)
        assertFalse(art.setFrame(BoothLayout.STRIP, "não é imagem".toByteArray()))
        assertTrue(art.setFrame(BoothLayout.STRIP, png))
        assertEquals(listOf(BoothLayout.STRIP), art.framed)
        art.clearLogo()
        assertFalse(art.hasLogo)
    }

    @Test
    fun onlineUploadSendsPreviewThenFinal() {
        // Servidor HTTP mínimo (uma conexão por vez) que imita o /api/upload do site.
        var got: ByteArray? = null
        val headers = HashMap<String, String>()
        var query = ""
        val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        Thread {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use { so ->
                    val inp = java.io.BufferedInputStream(so.getInputStream())
                    fun line(): String {
                        val sb = StringBuilder()
                        while (true) {
                            val c = inp.read()
                            if (c < 0 || c == '\n'.code) break
                            if (c != '\r'.code) sb.append(c.toChar())
                        }
                        return sb.toString()
                    }
                    query = line().split(" ")[1].substringAfter("?")
                    headers.clear()
                    while (true) {
                        val h = line()
                        if (h.isEmpty()) break
                        headers[h.substringBefore(":").lowercase()] = h.substringAfter(":").trim()
                    }
                    val n = headers["content-length"]!!.toInt()
                    got = ByteArray(n).also { buf -> var o = 0; while (o < n) o += inp.read(buf, o, n - o) }
                    val ok = headers["x-cabine-chave"] == "CAB-TEST"
                    val body = if (ok) "{\"id\":\"abc\",\"url\":\"https://cabinedophill.phillcassiano.com/f/abcdefghijkl\"}" else "{\"erro\":\"x\"}"
                    so.getOutputStream().write("HTTP/1.1 ${if (ok) "200 OK" else "401 X"}\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                }
            }
        }.start()
        try {
            val base = "http://127.0.0.1:${server.localPort}"
            val prev = byteArrayOf(-1, -40, 1, 2)
            val fin = byteArrayOf(-1, -40, 9, 9, 9)
            val link = com.phill.sonytether.booth.BoothOnline.upload(base, "CAB-TEST", prev, fin, false, "Casamento R&M", "@phill", "Phill")
            assertEquals("https://cabinedophill.phillcassiano.com/f/abcdefghijkl", link)
            assertTrue(got!!.contentEquals(prev + fin))
            assertEquals("4", headers["x-previa-tamanho"])
            assertEquals("image/jpeg", headers["x-tipo"])
            assertTrue(query.contains("evento=Casamento+R%26M") && query.contains("instagram=phill&"))
            assertEquals(null, com.phill.sonytether.booth.BoothOnline.upload(base, "ERRADA", prev, fin, true, "", "", ""))
            assertEquals(null, com.phill.sonytether.booth.BoothOnline.upload("http://127.0.0.1:1", "CAB-TEST", prev, fin, false, "", "", "", timeoutMs = 500))
        } finally {
            server.close()
        }
    }

    @Test
    fun layoutIsSaved() {
        val s = BoothSettings(RuntimeEnvironment.getApplication())
        assertEquals(BoothLayout.STRIP, s.layout)
        s.layout = BoothLayout.GRID
        assertEquals(BoothLayout.GRID, BoothSettings(RuntimeEnvironment.getApplication()).layout)
        s.layout = BoothLayout.STRIP
    }

    private fun save(root: View, file: File) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun call(activity: BoothActivity, name: String, vararg args: Pair<Class<*>, Any?>) =
        BoothActivity::class.java.getDeclaredMethod(name, *args.map { it.first }.toTypedArray()).apply { isAccessible = true }.invoke(activity, *args.map { it.second }.toTypedArray())

    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun prepareFitsPhonePortrait() {
        val app = RuntimeEnvironment.getApplication()
        BoothSettings(app).themeId = "ano-novo"
        val activity = Robolectric.buildActivity(BoothActivity::class.java).setup().get()
        call(activity, "showPrepare")
        val root = activity.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1233, 2673)
        // Todos os botões e textos inteiros, dentro da tela, sem um cobrir o outro.
        fun find(v: View, t: String): View? = when {
            v is android.widget.TextView && v.text.toString().contains(t) -> v
            v is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it), t) }
            else -> null
        }
        val boxes = listOf("Todo mundo no quadro?", "Começar as fotos", "Voltar", "Virar").map { t ->
            val v = find(root, t)!!
            val xy = IntArray(2).also { v.getLocationOnScreen(it) }
            assertTrue("$t cortado", (v as android.widget.TextView).layout.lineCount <= 2 && v.layout.getEllipsisCount(0) == 0)
            android.graphics.Rect(xy[0], xy[1], xy[0] + v.width, xy[1] + v.height).also { assertTrue("$t fora da tela: $it", it.left >= 0 && it.right <= 1233 && it.bottom <= 2673 && it.width() > 0) }
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) assertFalse("sobrepostos $i $j", android.graphics.Rect.intersects(boxes[i], boxes[j]))
        System.getProperty("screenshots")?.let { save(root, File(it, "tirinha-13-preparar-celular.png")) }
    }

    @Test
    fun screens() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val app = RuntimeEnvironment.getApplication()
        BoothSettings(app).apply {
            event = "Réveillon 2027"
            themeId = "ano-novo"
        }
        app.getSharedPreferences("sony-tether", android.content.Context.MODE_PRIVATE).edit().putString("brand.studio", "Phill Cassiano Fotografia").commit()
        val activity = Robolectric.buildActivity(BoothActivity::class.java).setup().get()
        val root = activity.window.decorView
        save(root, File(dir, "tirinha-1-inicio.png"))

        val photos = BoothActivity::class.java.getDeclaredField("photos").apply { isAccessible = true }.get(activity) as Array<Bitmap?>
        fun field(name: String) = BoothActivity::class.java.getDeclaredField(name).apply { isAccessible = true }

        // Hora das fotos: 2 prontas, contagem da 3ª (a câmera não existe aqui; o fundo fica escuro).
        call(activity, "startShooting")
        field("shooting").set(activity, true)
        photos[0] = shots[0]
        photos[1] = shots[1]
        field("index").set(activity, 2)
        call(activity, "refreshThumbs")
        (field("poseLabel").get(activity) as android.widget.TextView).text = "FOTO 3 DE 4"
        (field("poseText").get(activity) as android.widget.TextView).text = "Agora uma careta!"
        (field("countText").get(activity) as android.widget.TextView).apply { text = "2"; visibility = View.VISIBLE }
        save(root, File(dir, "tirinha-0-fotos.png"))

        // Personalização com 4 fotos (de mentira).
        shots.forEachIndexed { i, b -> photos[i] = b }
        call(activity, "showCustomize")
        Thread.sleep(1500)
        save(root, File(dir, "tirinha-2-personalizar.png"))

        val strip = BoothStrip.render(shots, StripStyle(paper = Paper.BLACK, effect = Effect.RETRO, stamp = Stamp.YEAR), BoothTheme.byId("ano-novo"), "Feliz Ano Novo", "2027", brand, 900)
        BoothActivity::class.java.getDeclaredField("strip").apply { isAccessible = true }.set(activity, strip)
        call(activity, "showDeliver", Bitmap::class.java to strip)
        save(root, File(dir, "tirinha-3-entrega.png"))
        File(dir, "tirinha-4-tirinha.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val story = BoothStrip.story(strip, BoothTheme.byId("ano-novo"), "Réveillon 2027", brand)
        File(dir, "tirinha-5-story.png").outputStream().use { story.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val logo = fakeLogo()
        val withLogo = BoothStrip.render(shots, StripStyle(paper = Paper.WHITE), BoothTheme.byId("casamento"), "Rafa & Mari", "2027", BoothStrip.Brand("Phill Cassiano Fotografia", null, logo, LogoPlace.ABOVE), 900)
        File(dir, "tirinha-10-logo-do-evento.png").outputStream().use { withLogo.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val framed = BoothStrip.render(shots, StripStyle(paper = Paper.WHITE), BoothTheme.byId("casamento"), "Rafa & Mari", "2027", BoothStrip.Brand("Phill Cassiano Fotografia", null, logo, LogoPlace.ABOVE, mapOf(BoothLayout.GRID to fakeFrame(BoothLayout.GRID))), 1200, BoothLayout.GRID)
        File(dir, "tirinha-11-moldura-10x15.png").outputStream().use { framed.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(dir, "tirinha-12-modelo-10x15.png").outputStream().use { BoothStrip.template(BoothLayout.GRID).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val film = BoothStrip.render(shots.take(3), StripStyle(paper = Paper.WHITE, effect = Effect.RETRO, grain = true, light = true, stamp = Stamp.DATE, font = com.phill.sonytether.booth.Font.SCRIPT), BoothTheme.byId("ano-novo"), "Amigos para sempre", "2027", brand, 900, BoothLayout.STRIP3, "31.12.2026")
        File(dir, "tirinha-8-3-fotos-filme.png").outputStream().use { film.compress(Bitmap.CompressFormat.PNG, 100, it) }
        for ((layout, name) in listOf(BoothLayout.GRID to "tirinha-6-10x15-grade.png", BoothLayout.SINGLE to "tirinha-7-10x15-uma.png")) {
            val card = BoothStrip.render(shots, StripStyle(paper = Paper.THEME, stamp = Stamp.YEAR), BoothTheme.byId("ano-novo"), "Feliz Ano Novo", "2027", brand, 1200, layout)
            File(dir, name).outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertNotNull(strip)
    }
}
