package com.phill.sonytether

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * Capturas da tela para conferir o design sem o tablet:
 * ./gradlew testReleaseUnitTest --tests ScreenshotTest -Pscreenshots  (imagens em design/)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
class ScreenshotTest {
    private lateinit var dir: File

    @Before
    fun setUp() {
        val path = System.getProperty("screenshots")
        assumeTrue(path != null)
        dir = File(path!!).apply { mkdirs() }
    }

    private fun save(view: View, name: String) {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Uma "foto" de teste: céu de fim de tarde com sol. */
    private fun fakePhoto(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF22305A.toInt(), 0xFFE07A4F.toInt(), 0xFFF3C27A.toInt()), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP) })
        c.drawCircle(w * 0.62f, h * 0.68f, h * 0.12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(w * 0.62f, h * 0.68f, h * 0.12f, Color.WHITE, 0xFFFFD27A.toInt(), Shader.TileMode.CLAMP) })
        c.drawRect(0f, h * 0.78f, w.toFloat(), h.toFloat(), Paint().apply { color = 0xFF1A1420.toInt() })
        return b
    }

    private fun call(target: Any, name: String, vararg args: Any?) {
        val m = target.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }
        m.isAccessible = true
        m.invoke(target, *args)
    }

    @Test
    fun screens() {
        val library = PresetLibrary(org.robolectric.RuntimeEnvironment.getApplication())
        fun xmp(name: String, settings: String) = """<x:xmpmeta><rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/" $settings>
            <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">$name</rdf:li></rdf:Alt></crs:Name></rdf:Description></x:xmpmeta>""".toByteArray()
        library.import("pb.xmp", xmp("P&B Contraste", """crs:Saturation="-100" crs:Contrast2012="+40" crs:Clarity2012="+30""""))
        library.import("quente.xmp", xmp("Casamento Quente", """crs:IncrementalTemperature="+35" crs:Exposure2012="+0.3" crs:Vibrance="+20""""))
        library.import("filme.xmp", xmp("Filme Fosco", """crs:Blacks2012="+40" crs:Saturation="-25" crs:GrainAmount="45" crs:Dehaze="-20""""))
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val root = activity.window.decorView
        save(root, "1-sem-fotos")

        val shoot = activity.javaClass.getDeclaredField("shoot").apply { isAccessible = true }.get(activity) as ShootSession
        val photos = (1..6).map { n ->
            SessionPhoto(n, "Ensaio_00$n.jpg").apply {
                width = 7952
                height = 5304
                rating = if (n == 6) 4 else n % 3
                favorite = n == 6 || n == 2
            }
        }
        photos.forEach { p ->
            shoot.photos += p
            activity.addTile(p, true)
            activity.setThumb(p, fakePhoto(360, 240))
        }
        val big = fakePhoto(1800, 1200)
        activity.show(photos.last(), big, big, true)
        activity.updateCounter()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        Thread.sleep(3000) // miniaturas dos presets
        shadowOf(android.os.Looper.getMainLooper()).idle()
        save(root, "2-com-foto")

        // Editor no estilo do Lightroom: painel na lateral com Luz, Cor e Efeitos.
        activity.openEditor()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        org.junit.Assert.assertTrue(ArrayList<View>().also { root.findViewsWithText(it, "Painel Cor", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.isNotEmpty())
        save(root, "16-editar")
        activity.closeEditor()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val viewer = activity.javaClass.getDeclaredField("viewer").apply { isAccessible = true }.get(activity) as ZoomImageView
        fun relayout() {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.width, root.height)
        }
        activity.selectTab(1)
        viewer.frame = 4 // story 9:16
        relayout()
        save(root, "3-aba-visual")

        viewer.frame = 0
        activity.selectTab(2)
        relayout()
        save(root, "4-aba-entregar")
        activity.selectTab(0)

        activity.showSettings()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val settings = ShadowDialog.getLatestDialog() as AlertDialog
        save(settings.window!!.decorView, "7-ajustes")
        settings.dismiss()

        activity.chooseEventMode()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val event = ShadowDialog.getLatestDialog() as AlertDialog
        save(event.window!!.decorView, "14-modo-evento")
        event.dismiss()

        // Vendas: selo na foto impressa e a tela de cobrança no Pix.
        SalesSettings(activity).apply {
            whatsapp = "61 99876-5432"
            pixKey = "phill@exemplo.com"
            pixName = "Phill Cassiano"
            pixCity = "Brasilia"
        }
        val printed = PrintLayout.compose(fakePhoto(1800, 1200), PrintFrame.Snapshot("Benza no P10", "06/12/2026", "@phill", null, null),
            PrintLayout.Tag("023", SalesSettings.whatsappLink("61 99876-5432", 23, "Benza no P10")))
        File(dir, "10-impressao-com-selo.png").outputStream().use { printed.compress(Bitmap.CompressFormat.PNG, 100, it) }
        activity.showPix("1 foto impressa", 2500L)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val pix = ShadowDialog.getLatestDialog() as AlertDialog
        save(pix.window!!.decorView, "11-cobrar-pix")
        pix.dismiss()

        // Exibição em tela cheia no tablet, com uma foto de exemplo e os controles abertos.
        val show = PresentationView(activity, Ui(activity), object : PresentationView.Source {
            override fun presentationPhotos() = photos
            override fun renderForPresentation(photo: SessionPhoto, done: (Bitmap?) -> Unit) = done(fakePhoto(1800, 1200))
            override fun exitPresentation() {}
        }).apply { showNumbers = true }
        // Sem relógio rodando: animações terminam na hora e a foto entra direto.
        PresentationView::class.java.getDeclaredField("running").apply { isAccessible = true }.setBoolean(show, true)
        call(show, "show", photos.last())
        @Suppress("UNCHECKED_CAST")
        (PresentationView::class.java.getDeclaredField("animators").apply { isAccessible = true }.get(show) as List<android.animation.Animator>)
            .toList().forEach { it.end() }
        call(show, "showControls")
        shadowOf(android.os.Looper.getMainLooper()).idle()
        show.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        show.layout(0, 0, root.width, root.height)
        PresentationView::class.java.getDeclaredField("waiting").apply { isAccessible = true }.let { (it.get(show) as View).visibility = View.GONE }
        save(show, "12-exibicao-tablet")
        call(show, "stop")

        activity.editLive(LiveTarget.BANLEK)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val liveDialog = ShadowDialog.getLatestDialog() as AlertDialog
        save(liveDialog.window!!.decorView, "13-upload-tempo-real")
        liveDialog.dismiss()

        activity.editPrintFrame()
        Thread.sleep(2000) // prévia da moldura
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val printDialog = ShadowDialog.getLatestDialog() as AlertDialog
        save(printDialog.window!!.decorView, "8-moldura-impressao")
        printDialog.dismiss()

        activity.editBrand()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        save(dialog.window!!.decorView, "5-dialogo-marca")
        dialog.dismiss()

        activity.ftpDialog()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        save((ShadowDialog.getLatestDialog() as AlertDialog).window!!.decorView, "6-dialogo-ftp")
    }
}
