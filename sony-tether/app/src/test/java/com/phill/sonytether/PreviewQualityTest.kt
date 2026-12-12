package com.phill.sonytether

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/** A foto da tela não pode ser lida menor que a tela (o que deixava a visualização borrada). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PreviewQualityTest {

    private fun jpeg(w: Int, h: Int): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF808080.toInt()) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray().also { b.recycle() }
    }

    @Test
    fun screenPreviewFillsATabletScreen() {
        // 24 MP: antes saía com 1500 px (6000 ÷ 4) e era esticada na tela de 2560.
        val p = PhotoStore.decodePreview(jpeg(6000, 4000), Darkroom.DISPLAY_PX)!!
        assertEquals(2560, p.width)
        assertEquals(1706, p.height)
    }

    @Test
    fun smallPhotosAreNotEnlarged() {
        val p = PhotoStore.decodePreview(jpeg(1600, 1200), Darkroom.DISPLAY_PX)!!
        assertEquals(1600, p.width)
    }

    @Test
    fun exportKeepsItsSize() {
        val p = PhotoStore.decodePreview(jpeg(6000, 4000), Darkroom.EXPORT_PX)!!
        assertTrue(p.width <= Darkroom.EXPORT_PX)
        assertEquals(3000, p.width) // igual a antes: ler 24 MP inteiros não cabe com folga
    }

    @Test
    fun scaledHitsTheExactSizeAndNeverReturnsTheInput() {
        val b = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
        val s = PhotoStore.scaled(b, 1000)
        assertEquals(1000, s.width)
        assertEquals(750, s.height)
        val same = PhotoStore.scaled(Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888), 1000)
        assertEquals(1000, same.width)
        assertNotSame(b, PhotoStore.scaled(b, 1000))
        assertTrue(!b.isRecycled)
    }
}
