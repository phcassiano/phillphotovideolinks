package com.phill.sonytether

import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * Entrega de uma foto por QR Code, servida pelo próprio tablet na rede Wi-Fi (ou no roteador
 * do tablet), sem internet: cada foto ganha um link com código aleatório, então quem está na
 * mesma rede só vê a foto cujo QR escaneou. Usado pela Revela Cabine.
 */
class PhotoLinkServer(private val title: () -> String = { "" }) {

    /** Uma foto publicada: o nome do arquivo para baixar e quem lê os bytes (pode demorar). */
    private class Item(val fileName: String, val load: () -> ByteArray?)

    private val items = object : LinkedHashMap<String, Item>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Item>?) = size > MAX_ITEMS
    }
    private var socket: ServerSocket? = null
    private val workers = Executors.newFixedThreadPool(4)

    val port get() = socket?.localPort ?: 0
    val running get() = socket?.isClosed == false

    fun start() {
        if (running) return
        val server = PORTS.firstNotNullOfOrNull { runCatching { ServerSocket(it) }.getOrNull() } ?: ServerSocket(0)
        socket = server
        Thread({
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (e: SocketException) {
                    break
                }
                workers.execute { client.use { s -> runCatching { serve(s) } } }
            }
        }, "photo-links").start()
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
    }

    /** Publica uma foto e devolve o código do link ("/f/<código>"). */
    fun publish(fileName: String, load: () -> ByteArray?): String {
        val id = (1..10).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        synchronized(items) { items[id] = Item(fileName, load) }
        return id
    }

    /** Endereço do link para o QR, ou null se o tablet não estiver em nenhuma rede local. */
    fun url(id: String, host: String? = GalleryServer.localAddress()): String? = host?.let { "http://$it:$port/f/$id" }

    private fun serve(s: Socket) {
        s.soTimeout = 30_000
        val input = BufferedInputStream(s.getInputStream())
        val requestLine = readLine(input) ?: return
        var headers = 0
        while (readLine(input)?.isNotEmpty() == true) if (++headers > MAX_HEADERS) return
        val parts = requestLine.split(' ')
        val head = parts.getOrNull(0) == "HEAD"
        val target = parts.getOrNull(1) ?: "/"
        val path = target.substringBefore('?')
        val download = target.substringAfter('?', "").contains("dl=1")
        val out = s.getOutputStream()
        if (!path.startsWith("/f/")) return send(out, 404, "text/plain; charset=utf-8", "Não encontrado".toByteArray(), head)
        val rest = path.removePrefix("/f/")
        val id = rest.substringBefore('.')
        val item = synchronized(items) { items[id] } ?: return send(out, 404, "text/plain; charset=utf-8", "Foto indisponível".toByteArray(), head)
        if (rest.endsWith(".jpg")) {
            val data = item.load() ?: return send(out, 404, "text/plain; charset=utf-8", "Foto indisponível".toByteArray(), head)
            val disposition = if (download) "attachment" else "inline"
            return send(out, 200, "image/jpeg", data, head, "Content-Disposition: $disposition; filename=\"${item.fileName}\"\r\n")
        }
        send(out, 200, "text/html; charset=utf-8", page(id, item).toByteArray(), head)
    }

    private fun page(id: String, item: Item): String {
        val heading = escape(title().ifBlank { "Sua foto" })
        return """<!doctype html><html lang="pt-BR"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>$heading</title>
<style>
body{margin:0;background:#0d0d10;color:#f2f2f5;font-family:-apple-system,Roboto,sans-serif;text-align:center}
h1{font-size:20px;margin:20px 16px 12px;color:#e9b45a}
img{display:block;max-width:100%;max-height:72vh;margin:0 auto;border-radius:12px}
a.b{display:block;margin:18px 16px 8px;padding:16px;border-radius:14px;background:#e9b45a;color:#16130d;font-weight:700;font-size:18px;text-decoration:none}
p{color:#a1a1ad;font-size:14px;margin:8px 20px 28px}
</style></head><body>
<h1>$heading</h1>
<img src="/f/$id.jpg" alt="Sua foto">
<a class="b" href="/f/$id.jpg?dl=1" download="${escape(item.fileName)}">Baixar a foto</a>
<p>No iPhone: toque e segure a foto e escolha <b>Salvar na Fotos</b>.</p>
</body></html>"""
    }

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray, head: Boolean, extra: String = "") {
        val status = if (code == 200) "OK" else "Not Found"
        out.write(
            ("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" +
                "X-Frame-Options: DENY\r\n$extra" + "Connection: close\r\n\r\n").toByteArray(),
        )
        if (!head) out.write(body)
        out.flush()
    }

    private fun readLine(input: BufferedInputStream): String? {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (line.isEmpty()) null else line.toString()
            if (c == '\n'.code) return line.toString().trimEnd('\r')
            if (line.length > 8192) return null
            line.append(c.toChar())
        }
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        private val PORTS = 8090..8099
        private const val MAX_HEADERS = 100
        private const val MAX_ITEMS = 2000
        private const val ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
        private val random = SecureRandom()

        /** Texto do QR que conecta o celular no Wi-Fi (padrão lido pela câmera do Android e do iPhone). */
        fun wifiQr(ssid: String, password: String): String {
            fun esc(v: String) = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
            return if (password.isEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;" else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(password)};;"
        }
    }
}
