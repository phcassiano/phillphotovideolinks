package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.phill.sonytether.auto.AutoActivity
import com.phill.sonytether.auto.AutoOverlay
import com.phill.sonytether.auto.Box
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Capturas do Revela Auto num celular deitado (sem câmera de verdade: a prévia fica preta). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xxhdpi")
class AutoScreenshotTest {

    private fun save(root: View, file: File) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.width, root.height)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun field(activity: AutoActivity, name: String) =
        AutoActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)

    @Test
    fun screens() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("auto", android.content.Context.MODE_PRIVATE).edit().putBoolean("portrait", false).commit()
        val activity = Robolectric.buildActivity(AutoActivity::class.java).setup().get()
        val root = activity.window.decorView
        val line = field(activity, "lineView") as AutoOverlay
        line.boxes = listOf(Box(0.36f, 0.22f, 0.5f, 0.86f, 0.91f) to 3, Box(0.78f, 0.45f, 0.83f, 0.6f, 0.62f) to 4)
        save(root, File(dir, "auto-1-desarmado.png"))

        AutoActivity::class.java.getDeclaredMethod("setEditing", Boolean::class.java).apply { isAccessible = true }.invoke(activity, true)
        save(root, File(dir, "auto-2-linha.png"))
        AutoActivity::class.java.getDeclaredMethod("setEditing", Boolean::class.java).apply { isAccessible = true }.invoke(activity, false)

        AutoActivity::class.java.getDeclaredMethod("showTriggerSettings").apply { isAccessible = true }.invoke(activity)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(dialog.window!!.decorView, File(dir, "auto-3-disparo.png"))
        dialog.dismiss()

        val home = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        save(home.window.decorView, File(dir, "auto-0-inicio.png"))
    }

    /** Em pé, o padrão: a maioria das fotos de atleta é vertical. */
    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp-port-xxhdpi")
    fun portrait() {
        val dir = System.getProperty("screenshots")?.let(::File)
        assumeTrue(dir != null)
        val activity = Robolectric.buildActivity(AutoActivity::class.java).setup().get()
        val line = field(activity, "lineView") as AutoOverlay
        line.boxes = listOf(Box(0.3f, 0.25f, 0.48f, 0.8f, 0.88f) to 7)
        save(activity.window.decorView, File(dir, "auto-4-em-pe.png"))
    }
}
