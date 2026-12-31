package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Captura da Revela Cabine com uma foto (a de PHOTO, se houver; senão uma de exemplo) e o
 * filtro escolhido: ./gradlew testCabineReleaseUnitTest --tests '*CabineScreenshot*' -Pscreenshots
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
class CabineScreenshotTest {

    @Test
    fun screens() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val photo = System.getenv("PHOTO")?.let { File(it).readBytes() } ?: run {
            val b = Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888)
            Canvas(b).drawColor(0xFFE07A4F.toInt())
            ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        val root = activity.window.decorView
        fun save(name: String) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.width, root.height)
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Fecha o pedido de chave do teste grátis, se abrir.
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        save("cabine-1-vazia")

        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 1, "Cabine_001.jpg"), photo, null)
        Thread.sleep(4000) // prévia e miniaturas dos filtros (outra thread)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
        val sepia = CabineFilters.ALL.first { it.id == "sepia" }
        val choose = CabineActivity::class.java.getDeclaredMethod("choose", CabineFilters.Filter::class.java).apply { isAccessible = true }
        choose.invoke(activity, sepia)
        Thread.sleep(2500)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        save("cabine-2-sepia")

        // Folha com os 6 filtros lado a lado, na mesma foto.
        val base = PhotoStore.decodePreview(photo, 900)!!
        val w = base.width
        val h = base.height
        val label = 70
        val sheet = Bitmap.createBitmap(w * 3, (h + label) * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xFF0D0D10.toInt())
        val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF2F2F5.toInt()
            textSize = 44f
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        CabineFilters.ALL.forEachIndexed { i, f ->
            val x = (i % 3) * w
            val y = (i / 3) * (h + label)
            val img = CabineFilters.look(f)?.apply(PhotoStore.scaled(base, 900)) ?: base
            canvas.drawBitmap(img, x.toFloat(), y.toFloat(), null)
            canvas.drawText(f.name, x + w / 2f, y + h + label * 0.68f, text)
        }
        File(dir, "cabine-3-filtros.jpg").outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Foto vertical: a cabine pede a tela em pé e a foto ocupa a tela. */
    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun verticalPhoto() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val source = System.getenv("PHOTO")?.let { File(it).readBytes() }?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
            ?: Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE07A4F.toInt()) }
        val portrait = portraitFrom(source)
        val data = ByteArrayOutputStream().also { portrait.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 1, "Cabine_002.jpg"), data, null)
        Thread.sleep(4000)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
        org.junit.Assert.assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, activity.requestedOrientation)
        val root = activity.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(dir, "cabine-4-vertical.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Uma foto em pé (2:3) tirada de dentro da foto de exemplo. A amostra do evento já sai com a
     * moldura deitada aplicada: recorta só a área da foto (a janela da moldura, 50..1750 × 50..900
     * numa amostra de 1800 × 1200), senão a moldura aparece cortada no meio da foto em pé.
     */
    private fun portraitFrom(source: Bitmap): Bitmap {
        val top = source.height * 50 / 1200
        val bottom = source.height * 900 / 1200
        val h = bottom - top
        val w = h * 2 / 3
        return Bitmap.createBitmap(source, (source.width - w) / 2, top, w, h)
    }

    /** Impressão em pé com a arte do evento em pé: a moldura sai inteira e a foto cabe na janela. */
    @Test
    fun portraitPrintWithPortraitArt() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val art = System.getenv("FRAME_PORTRAIT")?.let(::File)?.takeIf { it.exists() }
        assumeTrue(art != null)
        val source = System.getenv("PHOTO")?.let { File(it).readBytes() }?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        assumeTrue(source != null)
        val frame = PrintFrame(androidx_context())
        org.junit.Assert.assertEquals("em pé", frame.setArt(art!!.readBytes()))
        val page = PrintLayout.compose(portraitFrom(source!!), frame.snapshot())
        org.junit.Assert.assertEquals(PrintLayout.SHORT, page.width)
        org.junit.Assert.assertEquals(PrintLayout.LONG, page.height)
        val small = Bitmap.createScaledBitmap(page, 800, 1200, true)
        File(dir, "cabine-9-impressao-em-pe.jpg").outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        frame.clearArt()
    }

    /** Foto na moldura ligada: a tela mostra a foto já dentro da arte do evento (deitada). */
    @Test
    fun framedOnScreenLandscape() = framedOnScreen(portrait = false, "cabine-10-foto-na-moldura.png")

    /** O mesmo com a foto em pé: usa a arte em pé, inteira. */
    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun framedOnScreenPortrait() = framedOnScreen(portrait = true, "cabine-11-foto-na-moldura-em-pe.png")

    private fun framedOnScreen(portrait: Boolean, name: String) {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val arts = listOfNotNull(System.getenv("FRAME_PORTRAIT"), System.getenv("FRAME_LANDSCAPE")).map(::File).filter { it.exists() }
        assumeTrue(arts.size == 2)
        val source = System.getenv("PHOTO")?.let { File(it).readBytes() }?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        assumeTrue(source != null)
        val frame = PrintFrame(androidx_context())
        arts.forEach { frame.setArt(it.readBytes()) }
        androidx_context().getSharedPreferences("cabine", android.content.Context.MODE_PRIVATE).edit().putBoolean("framedOnScreen", true).commit()
        // A amostra já vem emoldurada: usa só a área da foto (a janela da arte deitada).
        val picture = if (portrait) portraitFrom(source!!) else Bitmap.createBitmap(source!!, 50, 50, 1700, 850)
        val data = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        try {
            val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
            activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 4, "Cabine_004.jpg"), data, null)
            Thread.sleep(4000)
            settle()
            val root = activity.window.decorView
            val shown = (root.findViewWithContentDescription("Foto") as? android.widget.ImageView)?.drawable
                ?: CabineActivity::class.java.getDeclaredField("photo").apply { isAccessible = true }.get(activity).let { (it as android.widget.ImageView).drawable }
            // A tela mostra a página montada (2:3), não a foto solta.
            val ratio = shown!!.intrinsicWidth.toFloat() / shown.intrinsicHeight
            org.junit.Assert.assertEquals(if (portrait) 2f / 3 else 3f / 2, ratio, 0.02f)
            save(root, File(dir, name))
        } finally {
            frame.clearArt()
            androidx_context().getSharedPreferences("cabine", android.content.Context.MODE_PRIVATE).edit().remove("framedOnScreen").commit()
        }
    }

    /** Apagar: pergunta antes e, confirmado, a tela volta a esperar a próxima foto. */
    @Test
    fun deletePhoto() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4F7AE0.toInt()) }
        val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 3, "Cabine_003.jpg"), data, null)
        Thread.sleep(3000)
        val looper = shadowOf(android.os.Looper.getMainLooper())
        looper.idleFor(java.time.Duration.ofMillis(800))
        val root = activity.window.decorView
        val trash = root.findViewWithContentDescription("Apagar")
        org.junit.Assert.assertNotNull(trash)
        trash!!.performClick()
        looper.idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        looper.idle()
        val current = CabineActivity::class.java.getDeclaredField("current").apply { isAccessible = true }
        org.junit.Assert.assertNull(current.get(activity))
        // O par RAW que chegar depois não reaparece na tela.
        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 3, "Cabine_003.ARW"), data, null)
        org.junit.Assert.assertNull(current.get(activity))
    }

    /** Cópia no Drive ligada: ao passar para a foto seguinte, a anterior (já salva) vai para a pasta do Drive. */
    @Test
    fun driveCopyFollowsTheSavedPhoto() {
        androidx_context().getSharedPreferences("cabine", android.content.Context.MODE_PRIVATE).edit().putBoolean("driveCopy", true).apply()
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4F7AE0.toInt()) }
        val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        val session = ShootSession("t", "Cabine", "t", 0)
        activity.onShot(ShotTarget(session, 1, "Cabine_001.jpg"), data, null)
        settle()
        activity.onShot(ShotTarget(session, 2, "Cabine_002.jpg"), data, null)
        settle()
        val history = CabineActivity::class.java.getDeclaredField("history").apply { isAccessible = true }.get(activity) as List<*>
        val first = history.first()!!
        fun field(name: String) = first.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(first)
        org.junit.Assert.assertNotNull("a primeira foto foi salva", field("saved"))
        org.junit.Assert.assertEquals("e copiada para o Drive com o mesmo filtro", field("savedFilter"), field("driveKey"))
        org.junit.Assert.assertNotNull("a cópia existe", field("drive"))
    }

    @Test
    fun banlekGetsThePhotoWhenTheGuestMovesOn() {
        androidx_context().getSharedPreferences("banlek", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", true).putString("album", "Benza no P10").apply()
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4F7AE0.toInt()) }
        val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        val session = ShootSession("t", "Cabine", "t", 0)
        activity.onShot(ShotTarget(session, 1, "Cabine_001.jpg"), data, null)
        settle()
        val history = CabineActivity::class.java.getDeclaredField("history").apply { isAccessible = true }.get(activity) as List<*>
        fun queued(i: Int) = history[i]!!.let { s -> s.javaClass.getDeclaredField("banlekQueued").apply { isAccessible = true }.get(s) as Boolean }
        org.junit.Assert.assertFalse("o convidado ainda está escolhendo o filtro", queued(0))
        activity.onShot(ShotTarget(session, 2, "Cabine_002.jpg"), data, null)
        settle()
        org.junit.Assert.assertTrue("passou para a próxima: a primeira vai para a Banlek", queued(0))
        org.junit.Assert.assertFalse(queued(1))
    }

    /** Passar entre as fotos: setas, arrastar com o dedo, foto nova pula para o fim, apagar mostra a vizinha. */
    @Test
    fun browsePhotos() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        val looper = shadowOf(android.os.Looper.getMainLooper())
        val session = ShootSession("t", "Cabine", "t", 0)
        val colors = listOf(0xFFD03030.toInt(), 0xFF30B040.toInt(), 0xFF3050D0.toInt(), 0xFFE0C020.toInt())
        // O original fica num arquivo, como no tablet: ao voltar numa foto ela é relida dele.
        fun shoot(n: Int) {
            val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(colors[n - 1]) }
            val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
            val file = File.createTempFile("cabine$n", ".jpg").apply { writeBytes(data); deleteOnExit() }
            activity.onShot(ShotTarget(session, n, "Cabine_00$n.jpg"), data, android.net.Uri.fromFile(file))
            settle()
        }
        val root = activity.window.decorView
        val photo = CabineActivity::class.java.getDeclaredField("photo").apply { isAccessible = true }.get(activity) as android.widget.ImageView
        val counter = CabineActivity::class.java.getDeclaredField("counter").apply { isAccessible = true }.get(activity) as android.widget.TextView
        fun shown(): Int {
            settle()
            val bmp = (photo.drawable as android.graphics.drawable.BitmapDrawable).bitmap
            return bmp.getPixel(bmp.width / 2, bmp.height / 2)
        }
        fun near(expected: Int, actual: Int) = listOf(16, 8, 0).all { sh -> abs(((expected shr sh) and 255) - ((actual shr sh) and 255)) < 24 }

        shoot(1); shoot(2); shoot(3)
        org.junit.Assert.assertTrue(counter.text.toString(), counter.text.contains("foto 3 de 3"))
        org.junit.Assert.assertTrue(near(colors[2], shown()))
        org.junit.Assert.assertEquals(View.GONE, root.findViewWithContentDescription("Próxima foto")!!.visibility)

        root.findViewWithContentDescription("Foto anterior")!!.performClick()
        org.junit.Assert.assertTrue("seta voltou para a 2", near(colors[1], shown()))
        org.junit.Assert.assertTrue(counter.text.contains("foto 2 de 3"))
        org.junit.Assert.assertEquals(View.VISIBLE, root.findViewWithContentDescription("Próxima foto")!!.visibility)

        // Arrastar para a direita: volta para a 1 (relida do arquivo original).
        val t = android.os.SystemClock.uptimeMillis()
        val y = photo.height / 2f
        photo.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 200f, y, 0))
        photo.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, 500f, y, 0))
        photo.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_MOVE, 800f, y, 0))
        photo.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 900f, y, 0))
        org.junit.Assert.assertTrue("arrastar voltou para a 1", near(colors[0], shown()))
        org.junit.Assert.assertTrue(counter.text.contains("foto 1 de 3"))
        save(root, File(dir, "cabine-5-passar-fotos.png"))

        // Foto nova enquanto mostra uma antiga: pula para a nova.
        shoot(4)
        org.junit.Assert.assertTrue(near(colors[3], shown()))
        org.junit.Assert.assertTrue(counter.text.contains("foto 4 de 4"))

        // Apagar a última mostra a anterior.
        root.findViewWithContentDescription("Apagar")!!.performClick()
        looper.idle()
        (org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.AlertDialog).getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        org.junit.Assert.assertTrue("apagar mostrou a 3", near(colors[2], shown()))
        org.junit.Assert.assertTrue(counter.text.contains("foto 3 de 3"))
    }

    /** Preset do Lightroom importado vira um card a mais e pinta a foto; removido, o card sai. */
    @Test
    fun importLightroomPreset() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val xmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about="" xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
               crs:Version="15.0" crs:Saturation="-100" crs:Contrast2012="+40">
               <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Noir do Phill</rdf:li></rdf:Alt></crs:Name>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()
        val file = File.createTempFile("noir", ".xmp").apply { writeText(xmp); deleteOnExit() }
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        val b = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFD03030.toInt()) }
        val data = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 1, "Cabine_001.jpg"), data, null)
        settle()
        val cards = CabineActivity::class.java.getDeclaredField("cards").apply { isAccessible = true }
        org.junit.Assert.assertEquals(CabineFilters.ALL.size, (cards.get(activity) as List<*>).size)

        // O que o seletor de arquivos devolve ao escolher o .xmp.
        val result = android.content.Intent().setData(android.net.Uri.fromFile(file))
        CabineActivity::class.java.getDeclaredMethod("onActivityResult", Int::class.java, Int::class.java, android.content.Intent::class.java)
            .apply { isAccessible = true }.invoke(activity, 8, android.app.Activity.RESULT_OK, result)
        settle()
        @Suppress("UNCHECKED_CAST")
        val list = cards.get(activity) as List<Pair<CabineFilters.Filter, android.widget.LinearLayout>>
        org.junit.Assert.assertEquals(CabineFilters.ALL.size + 1, list.size)
        val (noir, card) = list.last()
        org.junit.Assert.assertEquals("Noir do Phill", noir.name)
        card.performClick()
        settle()
        val photo = CabineActivity::class.java.getDeclaredField("photo").apply { isAccessible = true }.get(activity) as android.widget.ImageView
        val bmp = (photo.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        val px = bmp.getPixel(bmp.width / 2, bmp.height / 2)
        // Saturação -100: vermelho vira cinza.
        org.junit.Assert.assertTrue("cinza: ${Integer.toHexString(px)}", abs(((px shr 16) and 255) - (px and 255)) < 12)
        val root = activity.window.decorView
        // Rola a fileira até o fim para o card novo aparecer na captura.
        (card.parent.parent as android.widget.HorizontalScrollView).scrollTo(10000, 0)
        save(root, File(dir, "cabine-6-preset-importado.png"))

        val presets = CabineActivity::class.java.getDeclaredField("presets\$delegate").apply { isAccessible = true }.get(activity) as Lazy<*>
        val library = presets.value as PresetLibrary
        library.remove(library.all().single().file)
        CabineActivity::class.java.getDeclaredMethod("filtersChanged").apply { isAccessible = true }.invoke(activity)
        settle()
        org.junit.Assert.assertEquals(CabineFilters.ALL.size, (cards.get(activity) as List<*>).size)
    }

    /** Tela de abertura: escolher entre o Revela e a Revela Cabine. */
    @Test
    fun homeScreen() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        HomeActivity.remember(androidx_context(), HomeActivity.Mode.CABINE)
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        settle()
        save(activity.window.decorView, File(dir, "0-tela-de-abertura.png"))
        // Tocar na Cabine abre a Cabine e fecha a escolha.
        activity.window.decorView.findViewWithContentDescription("Eventos Pro")!!.performClick()
        val next = shadowOf(activity).nextStartedActivity
        org.junit.Assert.assertEquals(CabineActivity::class.java.name, next.component?.className)
        org.junit.Assert.assertTrue(activity.isFinishing)
    }

    /** Tablet em pé: os dois cartões ficam um embaixo do outro, inteiros na tela. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun homeScreenPortrait() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        settle()
        val root = activity.window.decorView
        for (name in listOf("Revela", "Eventos Pro", "Cabine de Fotos")) {
            val card = root.findViewWithContentDescription(name)!!
            val at = IntArray(2).also { card.getLocationInWindow(it) }
            org.junit.Assert.assertTrue("$name cabe na largura", at[0] >= 0 && at[0] + card.width <= root.width)
        }
        save(root, File(dir, "0-tela-de-abertura-em-pe.png"))
    }

    /** Celular: lista compacta, com o atalho do último modo em cima. */
    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xxhdpi")
    fun homeScreenPhone() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        HomeActivity.remember(androidx_context(), HomeActivity.Mode.AUTO)
        val activity = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        settle()
        val root = activity.window.decorView
        for (name in listOf("Revela", "Eventos Pro", "Cabine de Fotos", "Revela Auto", "Continuar em Revela Auto")) {
            org.junit.Assert.assertNotNull(name, root.findViewWithContentDescription(name))
        }
        save(root, File(dir, "0-tela-de-abertura-celular.png"))
    }

    /** QR na tela: primeiro o Wi-Fi do tablet, depois o link da foto. */
    @Test
    fun qrForTheGuest() = qrScreen("cabine-8-qr.png", buttons = true)

    /** Em pé: a foto em cima e o painel com os dois QRs embaixo. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun qrForTheGuestPortrait() = qrScreen("cabine-8-qr-em-pe.png", buttons = false)

    private fun qrScreen(name: String, buttons: Boolean) {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        androidx_context().getSharedPreferences("cabine", android.content.Context.MODE_PRIVATE).edit()
            .putString("wifiName", "Revela-Cabine").putString("wifiPassword", "festa2026").apply()
        val activity = Robolectric.buildActivity(CabineActivity::class.java).setup().get()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.dismiss()
        val photo = System.getenv("PHOTO")?.let { File(it).readBytes() } ?: run {
            val b = Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE07A4F.toInt()) }
            ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
        activity.onShot(ShotTarget(ShootSession("t", "Cabine", "t", 0), 1, "Cabine_001.jpg"), photo, null)
        settle()
        if (buttons) save(activity.window.decorView, File(dir, "cabine-7-botoes.png"))
        CabineActivity::class.java.getDeclaredMethod("showQrOverlay", String::class.java).apply { isAccessible = true }
            .invoke(activity, "http://192.168.43.1:8090/f/k3m9q2x7wa")
        settle()
        org.junit.Assert.assertNotNull(activity.window.decorView.findViewWithContentDescription("QR Code do Wi-Fi"))
        org.junit.Assert.assertNotNull(activity.window.decorView.findViewWithContentDescription("QR Code para baixar a foto"))
        save(activity.window.decorView, File(dir, name))
        // A seta fecha a tela e volta para a foto.
        activity.window.decorView.findViewWithContentDescription("Fechar")!!.performClick()
        org.junit.Assert.assertNull(activity.window.decorView.findViewWithContentDescription("QR Code para baixar a foto")?.takeIf { it.isShown })
    }

    private fun androidx_context(): android.content.Context = org.robolectric.RuntimeEnvironment.getApplication()

    private fun settle() {
        val looper = shadowOf(android.os.Looper.getMainLooper())
        repeat(15) {
            Thread.sleep(150)
            looper.idleFor(java.time.Duration.ofMillis(100))
        }
    }

    private fun abs(v: Int) = if (v < 0) -v else v

    private fun save(root: View, file: File) {
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun View.findViewWithContentDescription(text: String): View? {
        if (contentDescription == text) return this
        if (this is android.view.ViewGroup) for (i in 0 until childCount) getChildAt(i).findViewWithContentDescription(text)?.let { return it }
        return null
    }
}
