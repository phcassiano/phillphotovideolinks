package com.phill.sonytether

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class PhotoLinkTest {
    private val server = GalleryServer(GalleryServer.linksOnly { "Benza no P10" }).apply { start() }

    @After fun stop() = server.stop()

    private fun get(path: String): Pair<Int, ByteArray> {
        val c = URL("http://127.0.0.1:${server.port}$path").openConnection() as HttpURLConnection
        val code = c.responseCode
        val body = (if (code == 200) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
        return code to body
    }

    @Test
    fun servesThePageAndThePhotoOnlyByItsCode() {
        val jpeg = byteArrayOf(-1, -40, -1, 1, 2, 3)
        val id = server.publish("Cabine_007.jpg") { jpeg }
        assertEquals(10, id.length)
        val (code, page) = get("/f/$id")
        assertEquals(200, code)
        val html = String(page)
        assertTrue(html.contains("Benza no P10"))
        assertTrue(html.contains("/f/$id.jpg?dl=1"))
        assertArrayEquals(jpeg, get("/f/$id.jpg").second)
        assertEquals(404, get("/f/outrocodigo").first)
        assertEquals(404, get("/").first)
        assertEquals("http://192.168.43.1:${server.port}/f/$id", server.linkUrl(id, "192.168.43.1"))
    }

    @Test
    fun eachPhotoGetsItsOwnCode() {
        assertNotEquals(server.publish("a.jpg") { null }, server.publish("a.jpg") { null })
    }

    @Test
    fun wifiQrEscapesSpecialCharacters() {
        assertEquals("WIFI:T:WPA;S:Revela\\;Cabine;P:se\\:nha;;", GalleryServer.wifiQr("Revela;Cabine", "se:nha"))
        assertEquals("WIFI:T:nopass;S:Festa;;", GalleryServer.wifiQr("Festa", ""))
    }
}
