package com.phill.sonytether

import android.net.Uri
import com.phill.sonytether.banlek.BanlekQueue
import com.phill.sonytether.banlek.BanlekSettings
import com.phill.sonytether.banlek.BanlekState
import com.phill.sonytether.banlek.BanlekUploader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** O FTP do app da Banlek, de mentira: porta qualquer, aceita qualquer usuário, guarda o que recebe. */
private class FakeBanlekFtp(var dropFirstStore: Boolean = false) : AutoCloseable {
    val server = ServerSocket(0)
    val files = ConcurrentHashMap<String, ByteArray>()
    val stores = AtomicInteger()
    val port get() = server.localPort

    init {
        Thread {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                Thread { serve(client) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun serve(control: Socket) = control.use {
        val input = BufferedReader(InputStreamReader(control.getInputStream()))
        val out = control.getOutputStream()
        fun reply(line: String) { out.write("$line\r\n".toByteArray()); out.flush() }
        var data: ServerSocket? = null
        reply("220 Banlek")
        while (true) {
            val line = input.readLine() ?: break
            val arg = line.substringAfter(' ', "")
            when (line.substringBefore(' ').uppercase()) {
                "USER" -> reply("331 Qualquer senha")
                "PASS" -> reply("230 Ok")
                "TYPE" -> reply("200 Ok")
                "PASV" -> {
                    data = ServerSocket(0)
                    val p = data.localPort
                    reply("227 Entering Passive Mode (0,0,0,0,${p / 256},${p % 256})")
                }
                "SIZE" -> files[arg]?.let { reply("213 ${it.size}") } ?: reply("550 Não existe")
                "STOR" -> {
                    reply("150 Ok")
                    val bytes = data!!.accept().use { it.getInputStream().readBytes() }
                    data.close()
                    files[arg] = bytes
                    stores.incrementAndGet()
                    // Queda logo depois dos bytes, antes do "226": o arquivo chegou, mas o app não sabe.
                    if (dropFirstStore) { dropFirstStore = false; return@use }
                    reply("226 Recebido")
                }
                "QUIT" -> { reply("221 Tchau"); return@use }
                else -> reply("502 Não")
            }
        }
    }

    override fun close() = server.close()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BanlekUploadTest {
    private val context = org.robolectric.RuntimeEnvironment.getApplication()
    private val photos = HashMap<Uri, ByteArray>()
    private val servers = ArrayList<FakeBanlekFtp>()

    private fun photo(i: Int): Pair<Uri, ByteArray> {
        val uri = Uri.parse("content://revela/banlek/$i")
        val data = ByteArray(5000 + i) { (it * 31 + i).toByte() }
        photos[uri] = data
        return uri to data
    }

    private fun ftp(drop: Boolean = false) = FakeBanlekFtp(drop).also { servers += it }

    private fun uploader(port: Int, album: String = "Benza no P10", db: String = "banlek-test.db") = BanlekUploader(
        context, BanlekQueue(context, db), BanlekSettings(context).apply {
            enabled = true; this.album = album; host = "127.0.0.1"; this.port = port; paused = false
        },
    ) { photos[it] }

    private fun waitFor(timeoutMs: Long = 15_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!ok() && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue("o envio não terminou a tempo", ok())
    }

    @After
    fun close() = servers.forEach { it.close() }

    @Test
    fun eachPhotoReachesTheAlbumOnce() {
        val server = ftp()
        val up = uploader(server.port)
        repeat(3) { i -> photo(i).let { (uri, data) -> up.enqueue("s/$i", "foto_$i.jpg", uri, data) } }
        waitFor { (up.queue.counts()[BanlekState.SENT] ?: 0) == 3 }
        // A mesma foto de novo (reconexão, reabrir o app): não sobe outra vez.
        repeat(3) { i -> photo(i).let { (uri, data) -> up.enqueue("s/$i", "foto_$i.jpg", uri, data) } }
        Thread.sleep(500)
        assertEquals(3, server.stores.get())
        assertEquals(setOf("foto_0.jpg", "foto_1.jpg", "foto_2.jpg"), server.files.keys)
        assertTrue(server.files["foto_1.jpg"]!!.contentEquals(photos.getValue(Uri.parse("content://revela/banlek/1"))))
    }

    @Test
    fun withoutTheBanlekAppOpenThePhotosWaitAndGoLaterOnce() {
        // Porta fechada: a fila guarda tudo, mesmo fechando e abrindo o app (nova fila, mesmo banco).
        val closed = ServerSocket(0).let { val p = it.localPort; it.close(); p }
        val first = uploader(closed, db = "banlek-offline.db")
        repeat(20) { i -> photo(i).let { (uri, data) -> first.enqueue("s/$i", "foto_$i.jpg", uri, data) } }
        waitFor { (first.queue.counts()[BanlekState.RETRY] ?: 0) >= 1 && (first.queue.counts()[BanlekState.WAITING] ?: 0) + (first.queue.counts()[BanlekState.RETRY] ?: 0) == 20 }
        val server = ftp()
        val again = uploader(server.port, db = "banlek-offline.db")
        again.queue.retryFailed()
        again.kick()
        waitFor { (again.queue.counts()[BanlekState.SENT] ?: 0) == 20 }
        assertEquals(20, server.stores.get())
    }

    @Test
    fun aDropAfterTheBytesDoesNotDuplicate() {
        val server = ftp(drop = true)
        val up = uploader(server.port, db = "banlek-drop.db")
        val (uri, data) = photo(7)
        up.enqueue("s/7", "foto_7.jpg", uri, data)
        // 1ª tentativa: chegou mas caiu antes do "226"; a 2ª confere pelo tamanho e não manda de novo.
        waitFor(20_000) { (up.queue.counts()[BanlekState.SENT] ?: 0) == 1 }
        assertEquals(1, server.stores.get())
    }

    @Test
    fun switchingAlbumsDoesNotMixDestinations() {
        val closed = ServerSocket(0).let { val p = it.localPort; it.close(); p }
        val a = uploader(closed, album = "Álbum A", db = "banlek-albums.db")
        a.settings.paused = true
        photo(1).let { (uri, data) -> a.enqueue("s/1", "foto_1.jpg", uri, data) }
        waitFor { (a.queue.counts()[BanlekState.WAITING] ?: 0) == 1 }
        val server = ftp()
        val b = uploader(server.port, album = "Álbum B", db = "banlek-albums.db")
        photo(2).let { (uri, data) -> b.enqueue("s/2", "foto_2.jpg", uri, data) }
        waitFor { (b.queue.counts()[BanlekState.SENT] ?: 0) == 1 }
        assertEquals(setOf("foto_2.jpg"), server.files.keys) // a do álbum A ficou parada
        assertEquals(1, b.queue.heldForOtherAlbums("Álbum B"))
    }

    @Test
    fun aPhotoTakenOutBeforeSendingDoesNotGo() {
        val q = BanlekQueue(context, "banlek-cancel.db")
        q.add("s/1", "foto_1.jpg", "aa", Uri.parse("content://x/1"), "A")
        q.cancel("A", "foto_1.jpg")
        assertEquals(null, q.next("A"))
        // Aprovada depois (de novo na seleção): volta para a fila uma vez.
        assertEquals(BanlekQueue.Added.UPDATED, q.add("s/1", "foto_1.jpg", "aa", Uri.parse("content://x/1"), "A"))
        assertTrue(q.next("A") != null)
    }

    /** Revela Auto: a mesma foto enfileirada de novo (app reaberto, rajada reprocessada) não sobe duas vezes. */
    @Test
    fun autoPhotoQueuedTwiceGoesOnce() {
        val q = BanlekQueue(org.robolectric.RuntimeEnvironment.getApplication(), "auto-idem.db")
        val uri = Uri.parse("content://teste/auto1")
        val sha = BanlekUploader.sha256(byteArrayOf(1, 2, 3))
        assertEquals(BanlekQueue.Added.QUEUED, q.add("auto/s1/1", "Prova_001.jpg", sha, uri, "Prova"))
        assertEquals(BanlekQueue.Added.DUPLICATE, q.add("auto/s1/1", "Prova_001.jpg", sha, uri, "Prova"))
        assertEquals(1, q.counts()[BanlekState.WAITING])
    }

    @Test
    fun backoffGrowsAndStaysBounded() {
        val r = Random(1)
        assertTrue(BanlekUploader.backoffMs(1, r) in 1_600L..2_400L)
        assertTrue(BanlekUploader.backoffMs(3, r) in 6_400L..9_600L)
        assertTrue(BanlekUploader.backoffMs(30, r) <= 360_000L)
    }
}
