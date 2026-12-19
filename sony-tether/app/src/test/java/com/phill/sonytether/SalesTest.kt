package com.phill.sonytether

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SalesTest {

    @Test
    fun crcMatchesTheCentralBankExample() {
        // Exemplo do manual do BR Code (Banco Central): termina em 1D3D.
        val body = "00020126580014br.gov.bcb.pix0136123e4567-e12b-12d1-a456-4266554400005204000053039865802BR" +
            "5913Fulano de Tal6008BRASILIA62070503***6304"
        assertEquals("1D3D", "%04X".format(Pix.crc16(body)))
    }

    @Test
    fun pixPayloadHasAmountNameCityAndValidCrc() {
        val p = Pix.payload("phill@exemplo.com", "Phill Cassiano Fotógrafo Profissional", "Brasília", 2550)
        assertTrue(p.startsWith("000201"))
        assertTrue(p.contains("0014br.gov.bcb.pix0117phill@exemplo.com"))
        assertTrue(p.contains("540525.50"))
        assertTrue(p.contains("5925PHILL CASSIANO FOTOGRAFO"))
        assertTrue(p.contains("6008BRASILIA"))
        val body = p.dropLast(4)
        assertEquals("%04X".format(Pix.crc16(body)), p.takeLast(4))
        // Cabe no QR code do app.
        QrCode.encode(p)
    }

    @Test
    fun pricesAndMoney() {
        val list = SalesSettings.parsePrices("1 impressa = 25\nPacote = R$ 1.250,90\nlinha errada\nzero = 0")
        assertEquals(2, list.size)
        assertEquals(2500L, list[0].cents)
        assertEquals(125090L, list[1].cents)
        assertEquals("R$ 27,50", SalesSettings.money(2750))
        assertNull(SalesSettings.parseMoney("abc"))
    }

    @Test
    fun whatsappLinkAsksForTheNumberedPhoto() {
        val link = SalesSettings.whatsappLink("(61) 99876-5432", 23, "Benza no P10")!!
        assertTrue(link.startsWith("https://wa.me/5561998765432?text="))
        assertTrue(java.net.URLDecoder.decode(link.substringAfter("text="), "UTF-8").contains("Quero a foto 023 - Benza no P10"))
        assertNull(SalesSettings.whatsappLink("123", 1, ""))
        QrCode.encode(link)
    }

    @Test
    fun printedPhotoGetsTheTagInTheCorner() {
        val photo = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val frame = PrintFrame.Snapshot("Benza no P10", "06/12", "", null, null)
        val out = PrintLayout.compose(photo, frame, PrintLayout.Tag("023", "https://wa.me/5561998765432?text=oi"))
        // Canto de baixo à direita da janela da foto: selo branco; meio da foto continua vermelho.
        val margin = (PrintLayout.SHORT * 0.045f).toInt()
        val band = (PrintLayout.SHORT * 0.19f).toInt()
        val unit = PrintLayout.SHORT / 100
        assertEquals(Color.WHITE, out.getPixel(out.width - margin - unit * 3, out.height - band - unit * 3))
        assertEquals(Color.RED, out.getPixel(out.width / 3, out.height / 3))
    }
}
