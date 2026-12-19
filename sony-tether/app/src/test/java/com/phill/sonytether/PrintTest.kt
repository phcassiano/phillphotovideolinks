package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrintTest {

    private fun photo(w: Int, h: Int, color: Int = Color.RED) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun frame(portrait: File? = null, landscape: File? = null) = PrintFrame.Snapshot("Domingo de Pagode", "07/12/2026", "@phill", portrait, landscape)

    @Test
    fun paperFollowsThePhotoUnlessOnlyTheOtherArtExists() {
        assertTrue(PrintLayout.portraitFor(photoPortrait = true, hasPortraitArt = false, hasLandscapeArt = false))
        assertFalse(PrintLayout.portraitFor(photoPortrait = false, hasPortraitArt = false, hasLandscapeArt = false))
        assertFalse(PrintLayout.portraitFor(photoPortrait = true, hasPortraitArt = false, hasLandscapeArt = true))
        assertTrue(PrintLayout.portraitFor(photoPortrait = false, hasPortraitArt = true, hasLandscapeArt = false))
        assertFalse(PrintLayout.portraitFor(photoPortrait = false, hasPortraitArt = true, hasLandscapeArt = true))
    }

    @Test
    fun defaultFrameIsTenByFifteenWithWhiteBorderAndThePhotoInside() {
        val out = PrintLayout.compose(photo(3000, 2000), frame())
        assertEquals(PrintLayout.LONG, out.width)
        assertEquals(PrintLayout.SHORT, out.height)
        assertEquals(Color.WHITE, out.getPixel(5, 5))
        assertEquals(Color.RED, out.getPixel(out.width / 2, out.height / 3))

        val tall = PrintLayout.compose(photo(2000, 3000), frame())
        assertEquals(PrintLayout.SHORT, tall.width)
        assertEquals(PrintLayout.LONG, tall.height)
    }

    @Test
    fun eventArtGoesOverThePhoto() {
        // Arte em pé: borda azul e o meio transparente.
        val art = Bitmap.createBitmap(120, 180, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLUE)
            for (x in 20 until 100) for (y in 20 until 160) setPixel(x, y, Color.TRANSPARENT)
        }
        val file = File.createTempFile("arte", ".png").apply { outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val out = PrintLayout.compose(photo(2000, 3000), frame(portrait = file))
        assertEquals(Color.BLUE, out.getPixel(10, 10))
        assertEquals(Color.RED, out.getPixel(out.width / 2, out.height / 2))
        // A foto vai inteira na janela: a borda dela (verde) aparece logo dentro da arte.
        val bordered = photo(2000, 3000).apply { for (x in 0 until 2000) for (y in 0 until 3000) if (y < 40) setPixel(x, y, Color.GREEN) }
        val framed = PrintLayout.compose(bordered, frame(portrait = file))
        val edge = framed.getPixel(framed.width / 2, 20 * PrintLayout.LONG / 180 + 2)
        assertTrue("verde: ${Integer.toHexString(edge)}", Color.green(edge) > 150 && Color.red(edge) < 80)
        // Foto deitada com só a arte em pé: o papel fica em pé e a foto é cortada para caber.
        assertEquals(PrintLayout.SHORT, PrintLayout.compose(photo(3000, 2000), frame(portrait = file)).width)
    }

    @Test
    fun landscapePrintIsRotatedToFillAPortraitPage() {
        val m = PhotoPrinting.fill(1800, 1200, 288f, 425f)
        val corners = floatArrayOf(0f, 0f, 1800f, 0f, 0f, 1200f, 1800f, 1200f)
        m.mapPoints(corners)
        val xs = corners.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = corners.filterIndexed { i, _ -> i % 2 == 1 }
        // Girada, cobre a página inteira (pode sobrar um pouco fora, nunca faltar).
        assertTrue(xs.min() <= 0.5f && xs.max() >= 287.5f)
        assertTrue(ys.min() <= 0.5f && ys.max() >= 424.5f)
        val center = floatArrayOf(900f, 600f).also { m.mapPoints(it) }
        assertEquals(PointF(144f, 212.5f).x, center[0], 0.5f)
    }
}
