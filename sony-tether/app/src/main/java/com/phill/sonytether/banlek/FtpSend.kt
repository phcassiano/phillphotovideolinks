package com.phill.sonytether.banlek

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Cliente FTP mínimo para o FTP que o app da Banlek abre no próprio tablet ("Camera Connection ›
 * By Wi-Fi (FTP)": porta 2100, qualquer usuário e senha). É o mesmo caminho da câmera: protocolo
 * FTP público, dados que o app mostra ao fotógrafo. Modo passivo, binário, um arquivo por vez.
 */
class FtpSend(private val host: String, private val port: Int, private val timeoutMs: Int = 15_000) : AutoCloseable {
    class Reply(val code: Int, val text: String)

    /** Erro do FTP: [definitive] quando tentar de novo não adianta (o servidor recusou o arquivo). */
    class FtpError(message: String, val definitive: Boolean = false) : IOException(message)

    private val control = Socket()
    private lateinit var input: BufferedReader
    private lateinit var output: OutputStream

    fun connect(): FtpSend {
        try {
            control.connect(InetSocketAddress(host, port), timeoutMs)
        } catch (e: IOException) {
            throw FtpError("O FTP da Banlek não respondeu em $host:$port. Abra o app da Banlek e ligue o FTP do álbum.")
        }
        control.soTimeout = timeoutMs
        input = BufferedReader(InputStreamReader(control.getInputStream(), Charsets.UTF_8))
        output = control.getOutputStream()
        expect(read(), 220)
        // "Anyone, with any password": sem credencial de verdade para guardar.
        val user = command("USER revela")
        if (user.code == 331) expect(command("PASS revela"), 230, 202)
        else expect(user, 230)
        expect(command("TYPE I"), 200)
        return this
    }

    /** Tamanho do arquivo no servidor, ou null se ele não existir ou o servidor não informar. */
    fun size(name: String): Long? {
        val r = command("SIZE $name")
        return if (r.code == 213) r.text.trim().toLongOrNull() else null
    }

    fun store(name: String, data: ByteArray) {
        val (dataHost, dataPort) = passive()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(dataHost, dataPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val start = command("STOR $name")
            if (start.code != 150 && start.code != 125) {
                throw FtpError("A Banlek recusou ${name}: ${start.code} ${start.text}", definitive = start.code in 550..553)
            }
            socket.getOutputStream().apply { write(data); flush() }
        }
        val done = read()
        if (done.code != 226 && done.code != 250) throw FtpError("O envio de $name não foi confirmado: ${done.code} ${done.text}")
    }

    /**
     * PASV. O endereço que o servidor devolve pode ser o do Wi-Fi (ou 0.0.0.0, sem rede): usa
     * sempre o mesmo host da conexão de controle, que é o próprio tablet.
     */
    private fun passive(): Pair<String, Int> {
        val r = command("PASV")
        expect(r, 227)
        val numbers = Regex("(\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)").find(r.text)?.groupValues?.drop(1)?.map { it.toInt() }
            ?: throw FtpError("Resposta PASV inválida: ${r.text}")
        return host to (numbers[4] * 256 + numbers[5])
    }

    fun command(line: String): Reply {
        output.write("$line\r\n".toByteArray(Charsets.UTF_8))
        output.flush()
        return read()
    }

    private fun read(): Reply {
        var line = input.readLine() ?: throw FtpError("O FTP da Banlek fechou a conexão")
        val code = line.take(3).toIntOrNull() ?: throw FtpError("Resposta inválida do FTP: $line")
        // Resposta de várias linhas: "123-..." até "123 ...".
        if (line.length > 3 && line[3] == '-') {
            while (true) {
                line = input.readLine() ?: throw FtpError("O FTP da Banlek fechou a conexão")
                if (line.startsWith("$code ")) break
            }
        }
        return Reply(code, line.drop(4))
    }

    private fun expect(r: Reply, vararg codes: Int) {
        if (r.code !in codes) throw FtpError("FTP da Banlek: ${r.code} ${r.text}", definitive = r.code == 530)
    }

    override fun close() {
        runCatching { command("QUIT") }
        runCatching { control.close() }
    }
}
