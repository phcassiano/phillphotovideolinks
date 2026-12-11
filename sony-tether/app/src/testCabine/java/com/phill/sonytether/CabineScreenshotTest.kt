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
        // Recorta um retrato (2:3) do meio da foto de exemplo.
        val w = source.height * 2 / 3
        val portrait = Bitmap.createBitmap(source, (source.width - w) / 2, 0, w, source.height)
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

    private fun View.findViewWithContentDescription(text: String): View? {
        if (contentDescription == text) return this
        if (this is android.view.ViewGroup) for (i in 0 until childCount) getChildAt(i).findViewWithContentDescription(text)?.let { return it }
        return null
    }
}
