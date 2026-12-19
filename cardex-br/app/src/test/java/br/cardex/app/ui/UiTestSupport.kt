package br.cardex.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import java.io.File
import java.io.FileOutputStream

/** Salva um PNG da tela atual em build/screenshots, para revisão visual. */
fun ComposeContentTestRule.screenshot(name: String) {
    waitForIdle()
    val bmp = onRoot().captureToImage().asAndroidBitmap()
    val dir = File("build/screenshots").apply { mkdirs() }
    FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** Gera uma "foto" sintética (já tratada) para simular um scan. */
fun fakeSanitizedPhoto(file: File, seed: Int): File {
    val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val hue = (seed * 47 % 360).toFloat()
    c.drawColor(Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.35f)))
    val p = Paint().apply { color = Color.HSVToColor(floatArrayOf((hue + 180) % 360, 0.6f, 0.85f)) }
    c.drawRoundRect(120f, 220f, 520f, 360f, 40f, 40f, p)
    c.drawRoundRect(200f, 160f, 440f, 240f, 40f, 40f, p)
    p.color = Color.DKGRAY
    c.drawCircle(200f, 370f, 40f, p)
    c.drawCircle(440f, 370f, 40f, p)
    file.parentFile?.mkdirs()
    FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    return file
}
