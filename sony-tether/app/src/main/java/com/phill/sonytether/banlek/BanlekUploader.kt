package com.phill.sonytether.banlek

import android.content.Context
import android.net.Uri
import com.phill.sonytether.DiagLog
import com.phill.sonytether.PhotoStore
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Ajustes do envio direto pelo FTP da Banlek. Começa desligado: o fotógrafo escolhe o álbum e liga. */
class BanlekSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("banlek", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()

    /** O nome do álbum, igual ao escolhido em "Use this destination" no app da Banlek. */
    var album: String
        get() = prefs.getString("album", "") ?: ""
        set(value) = prefs.edit().putString("album", value.trim()).apply()

    /** O FTP da Banlek roda no próprio tablet. */
    var host: String
        get() = prefs.getString("host", DEFAULT_HOST) ?: DEFAULT_HOST
        set(value) = prefs.edit().putString("host", value.trim().ifEmpty { DEFAULT_HOST }).apply()

    var port: Int
        get() = prefs.getInt("port", DEFAULT_PORT)
        set(value) = prefs.edit().putInt("port", value.takeIf { it in 1..65535 } ?: DEFAULT_PORT).apply()

    var paused: Boolean
        get() = prefs.getBoolean("paused", false)
        set(value) = prefs.edit().putBoolean("paused", value).apply()

    val ready get() = enabled && album.isNotBlank()

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 2100
    }
}

/**
 * Sobe a fila para o FTP da Banlek, uma foto por vez (concorrência conservadora), em segundo
 * plano: a captura e a prévia nunca esperam o envio. Erro de rede tenta de novo com espera
 * crescente (com variação aleatória); erro definitivo fica para o fotógrafo resolver.
 */
class BanlekUploader(
    private val context: Context,
    val queue: BanlekQueue = BanlekQueue(context),
    val settings: BanlekSettings = BanlekSettings(context),
    /** Lê a foto pronta. Nos testes, de memória. */
    private val read: (Uri) -> ByteArray? = { PhotoStore.readBytes(context.applicationContext, it) },
) {
    private val app: Context get() = context.applicationContext
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "banlek").apply { isDaemon = true } }
    private var wake: ScheduledFuture<*>? = null

    /** Avisado (na thread de envio) sempre que a fila muda, para a tela atualizar os números. */
    @Volatile
    var onChange: (() -> Unit)? = null

    init {
        worker.execute { queue.resumeInterrupted() }
    }

    /** Põe a foto pronta na fila do álbum atual. O hash é calculado aqui, fora da tela. */
    fun enqueue(photo: String, name: String, uri: Uri, data: ByteArray? = null) {
        val album = settings.album
        if (!settings.ready) return
        worker.execute {
            val bytes = data ?: read(uri)
            if (bytes == null) {
                DiagLog.add("banlek: $name não pôde ser lida para a fila")
                return@execute
            }
            when (queue.add(photo, name, sha256(bytes), uri, album)) {
                BanlekQueue.Added.ALREADY_SENT -> DiagLog.add("banlek: $name já foi para o álbum; a versão nova não sobe de novo")
                BanlekQueue.Added.DUPLICATE -> {}
                else -> {}
            }
            onChange?.invoke()
            drain()
        }
    }

    /** Acorda o envio (ao abrir o app, ao voltar a internet, ao ligar ou retomar). */
    fun kick() = worker.execute { drain() }


    /** Testa a conexão com o FTP da Banlek; devolve a mensagem para mostrar. Roda fora da tela. */
    fun test(done: (ok: Boolean, message: String) -> Unit) = worker.execute {
        val result = runCatching { FtpSend(settings.host, settings.port, 5000).connect().use { } }
        done(result.isSuccess, result.exceptionOrNull()?.message ?: "FTP da Banlek respondeu em ${settings.host}:${settings.port}.")
    }

    /** Envia tudo o que está pronto, uma conexão para o lote. */
    private fun drain() {
        if (!settings.ready || settings.paused) return
        val album = settings.album
        var ftp: FtpSend? = null
        try {
            while (!Thread.currentThread().isInterrupted && settings.ready && !settings.paused && settings.album == album) {
                val job = queue.next(album) ?: break
                val data = read(job.uri)
                if (data == null) {
                    queue.markError(job.id, "A foto pronta não está mais no tablet", definitive = true, nextAt = 0, maybeSent = false)
                    onChange?.invoke()
                    continue
                }
                queue.markSending(job.id)
                onChange?.invoke()
                var started = false
                try {
                    val client = ftp ?: FtpSend(settings.host, settings.port).connect().also { ftp = it }
                    // Caiu da outra vez depois de mandar os bytes? Se já chegou inteira, não manda de novo.
                    if (job.maybeSent && client.size(job.name) == data.size.toLong()) {
                        DiagLog.add("banlek: ${job.name} já estava no álbum (conferido)")
                    } else {
                        started = true
                        client.store(job.name, data)
                        DiagLog.add("banlek: ${job.name} enviada (${data.size / 1024} KB)")
                    }
                    queue.markSent(job.id)
                } catch (e: FtpSend.FtpError) {
                    fail(job, e.message ?: "Erro no FTP", e.definitive, started)
                    runCatching { ftp?.close() }
                    ftp = null
                    if (!e.definitive) break
                } catch (e: java.io.IOException) {
                    fail(job, "Conexão com o FTP da Banlek caiu (${e.javaClass.simpleName})", false, started)
                    runCatching { ftp?.close() }
                    ftp = null
                    break
                }
                onChange?.invoke()
            }
        } finally {
            runCatching { ftp?.close() }
            schedule(album)
        }
    }

    private fun fail(job: BanlekUploadJob, message: String, definitive: Boolean, started: Boolean) {
        val attempt = job.attempts + 1
        val final = definitive || attempt >= MAX_ATTEMPTS
        DiagLog.add("banlek: ${job.name} tentativa $attempt: $message")
        queue.markError(job.id, message, final, System.currentTimeMillis() + backoffMs(attempt), maybeSent = started)
        onChange?.invoke()
    }

    /** Programa a próxima tentativa dos que deram erro. */
    private fun schedule(album: String) {
        val at = queue.nextRetryAt(album) ?: return
        wake?.cancel(false)
        wake = worker.schedule({ drain() }, (at - System.currentTimeMillis()).coerceAtLeast(500), TimeUnit.MILLISECONDS)
    }

    companion object {
        const val MAX_ATTEMPTS = 12

        @Volatile
        private var shared: BanlekUploader? = null

        /** Um só por processo: duas telas nunca mandam a mesma fila ao mesmo tempo. */
        fun get(context: Context): BanlekUploader = synchronized(this) {
            val app = context.applicationContext
            shared?.takeIf { it.app === app } ?: BanlekUploader(app).also { shared = it }
        }

        /** 2 s, 4 s, 8 s… até 5 min, com ±20% de variação para não bater todos juntos. */
        fun backoffMs(attempt: Int, random: Random = Random.Default): Long {
            val base = (2_000L shl (attempt - 1).coerceIn(0, 10)).coerceAtMost(300_000L)
            return (base * (0.8 + random.nextDouble() * 0.4)).toLong()
        }

        fun sha256(data: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    }
}
