package com.phill.sonytether

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Tela cheia "foto com QR para baixar", deitada e em pé. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
class PhotoQrScreenshotTest {

    @Test
    fun landscape() = render("15-foto-com-qr.png", portrait = false)

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun portrait() = render("15-foto-com-qr-em-pe.png", portrait = true)

    private fun render(name: String, portrait: Boolean) {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var closed = false
        val content = PhotoQrScreen.Content(
            photo = photo(portrait), url = "http://192.168.0.12:8080/f/abc123",
            event = "Corrida da Cidade 10K", byline = "Phill Cassiano Fotografia",
            logo = logo(), date = LocalDate.of(2026, 12, 10),
        )
        val view = PhotoQrScreen.build(activity, content) { closed = true }
        activity.setContentView(view)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val root = activity.window.decorView
        assertNotNull(root.findViewWithContentDescription("QR Code para baixar a foto"))
        root.findViewWithContentDescription("Fechar")!!.performClick()
        assertTrue(closed)
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun View.findViewWithContentDescription(text: String): View? {
        val found = ArrayList<View>()
        findViewsWithText(found, text, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return found.firstOrNull()
    }

    /** A foto de PHOTO (recortada em pé quando for o caso) ou um pôr do sol de teste. */
    private fun photo(portrait: Boolean): Bitmap {
        val source = System.getenv("PHOTO")?.let { File(it) }?.takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.path) }
            ?: Bitmap.createBitmap(1800, 1200, Bitmap.Config.ARGB_8888).also {
                Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 1200f, 0xFF22305A.toInt(), 0xFFE07A4F.toInt(), Shader.TileMode.CLAMP) })
            }
        if (!portrait) return source
        val h = source.height
        val w = h * 2 / 3
        return Bitmap.createBitmap(source, (source.width - w) / 2, 0, w, h)
    }

    private fun logo(): Bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(0xFF1B1B20.toInt())
        c.drawText("PC", 40f, 130f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 96f; isFakeBoldText = true })
    }
}
