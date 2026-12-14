package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoCheckTest {

    /** Uma "cena" com bordas e detalhes finos (como cabelo, roupa, texto). */
    private fun scene(seed: Int, w: Int = 2400, h: Int = 1600): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val r = Random(seed)
        c.drawColor(Color.rgb(60 + r.nextInt(80), 60 + r.nextInt(80), 60 + r.nextInt(80)))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(220) {
            p.color = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
            p.strokeWidth = 1f + r.nextInt(4)
            val x = r.nextInt(w).toFloat()
            val y = r.nextInt(h).toFloat()
            when (r.nextInt(3)) {
                0 -> c.drawLine(x, y, x + r.nextInt(-300, 300), y + r.nextInt(-300, 300), p)
                1 -> c.drawCircle(x, y, 10f + r.nextInt(120), p)
                else -> { p.textSize = 20f + r.nextInt(60); c.drawText("REVELA ${r.nextInt(999)}", x, y, p) }
            }
        }
        return b
    }

    /** Desfoque: reduz bastante e amplia de volta (como foto fora de foco). */
    private fun blur(b: Bitmap, factor: Int): Bitmap =
        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, b.width / factor, b.height / factor, true), b.width, b.height, true)

    /** Tremida na horizontal: média de cópias deslocadas. */
    private fun shake(b: Bitmap, px: Int): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint().apply { alpha = 255 / px }
        for (i in 0 until px) c.drawBitmap(b, (i - px / 2).toFloat(), 0f, if (i == 0) null else p.apply { alpha = 255 / (i + 1) })
        return out
    }

    @Test
    fun sharpPhotosPassBlurryAndShakenAreCaught() {
        val sharp = scene(1)
        val s = PhotoCheck.sharpness(sharp)
        val soft = PhotoCheck.sharpness(blur(sharp, 8))
        val veryBlurry = PhotoCheck.sharpness(blur(sharp, 20))
        val shaken = PhotoCheck.sharpness(shake(sharp, 24))
        assertFalse("nítida: $s", PhotoCheck.isBlurry(s, emptyList()))
        assertFalse("nítida no meio das outras: $s", PhotoCheck.isBlurry(s, List(10) { s * 1.1f }))
        assertTrue("bem borrada: $veryBlurry", PhotoCheck.isBlurry(veryBlurry, emptyList()))
        assertTrue("desfocada entre nítidas: $soft de $s", PhotoCheck.isBlurry(soft, List(10) { s }))
        assertTrue("tremida: $shaken < $s", shaken < s * 0.6f)
        // Bem abaixo das outras da sessão também conta como tremida.
        assertTrue(PhotoCheck.isBlurry(s * 0.25f, List(10) { s }))
    }

    @Test
    fun burstShotsAreSimilarDifferentScenesAreNot() {
        val a = scene(2)
        val nearlySame = Bitmap.createBitmap(a, 12, 8, a.width - 12, a.height - 8) // a câmera mexeu um pouco
        assertTrue(PhotoCheck.similar(PhotoCheck.hash(a), PhotoCheck.hash(nearlySame)))
        assertFalse(PhotoCheck.similar(PhotoCheck.hash(a), PhotoCheck.hash(scene(3))))
    }

    @Test
    fun inABurstOnlyTheSharpestStaysGood() {
        val a = scene(4)
        val photos = ArrayList<SessionPhoto>()
        fun add(n: Int, m: PhotoCheck.Measure): SessionPhoto = SessionPhoto(n, "F$n.jpg").also {
            photos += it
            PhotoCheck.apply(it, m, photos)
        }
        val hash = PhotoCheck.hash(a)
        val first = add(1, PhotoCheck.Measure(6f, hash, false))
        val sharper = add(2, PhotoCheck.Measure(9f, hash, false))
        val worse = add(3, PhotoCheck.Measure(5f, hash, false))
        assertEquals(PhotoCheck.DUPLICATE, first.issues)
        assertEquals(0, sharper.issues)
        assertEquals(PhotoCheck.DUPLICATE, worse.issues)
        // Outra cena: não é repetida; olhos fechados marcam.
        val eyes = add(4, PhotoCheck.Measure(8f, PhotoCheck.hash(scene(5)), true))
        assertEquals(PhotoCheck.EYES_CLOSED, eyes.issues)
        // "É boa": a seleção não marca mais.
        val kept = SessionPhoto(5, "F5.jpg").apply { keep = true }
        photos += kept
        PhotoCheck.apply(kept, PhotoCheck.Measure(0.5f, hash, true), photos)
        assertEquals(0, kept.issues)
    }

    @Test
    fun analysisSurvivesSavingTheSession() {
        val s = ShootSession("id", "Evento", "Evento", 0)
        s.photos += SessionPhoto(1, "A.jpg").apply { issues = PhotoCheck.BLURRY; sharpness = 1.2f; hash = -42L; keep = false }
        s.photos += SessionPhoto(2, "B.jpg")
        val back = ShootSession.fromJson(s.toJson())
        assertEquals(PhotoCheck.BLURRY, back.photos[0].issues)
        assertEquals(1.2f, back.photos[0].sharpness, 0.001f)
        assertEquals(-42L, back.photos[0].hash)
        assertTrue(back.photos[1].sharpness < 0)
    }
}
