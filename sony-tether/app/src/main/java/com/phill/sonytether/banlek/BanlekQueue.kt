package com.phill.sonytether.banlek

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri

/** Estados de um envio para a Banlek. No FTP o "226" do servidor já é a confirmação. */
enum class BanlekState(val id: String, val label: String) {
    WAITING("aguardando", "Na fila"),
    SENDING("enviando", "Enviando"),
    SENT("enviado", "Enviada"),
    RETRY("erro_recuperavel", "Erro: vai tentar de novo"),
    FAILED("erro_definitivo", "Erro"),
    CANCELED("cancelado", "Cancelada");

    companion object {
        fun of(id: String) = values().firstOrNull { it.id == id } ?: WAITING
    }
}

/** Um envio: a foto pronta (JPEG final), o hash dela e o álbum de destino. */
class BanlekUploadJob(
    val id: Long,
    val photo: String,
    val name: String,
    val sha256: String,
    val uri: Uri,
    val album: String,
    val state: BanlekState,
    val attempts: Int,
    val lastError: String?,
    val createdAt: Long,
    val sentAt: Long?,
    val nextAt: Long,
    /** A tentativa anterior caiu depois de mandar os bytes: antes de reenviar, confere se já chegou. */
    val maybeSent: Boolean,
)

/**
 * Fila persistente (SQLite): sobrevive a fechar o app, reiniciar o tablet e ficar sem internet.
 * Idempotente: a mesma foto (hash) ou o mesmo nome nunca vão duas vezes para o mesmo álbum.
 */
class BanlekQueue(context: Context, dbName: String = "banlek.db") : SQLiteOpenHelper(context.applicationContext, dbName, null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE jobs (
                id INTEGER PRIMARY KEY AUTOINCREMENT, photo TEXT NOT NULL, name TEXT NOT NULL, sha TEXT NOT NULL,
                uri TEXT NOT NULL, album TEXT NOT NULL, state TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                error TEXT, created INTEGER NOT NULL, sent INTEGER, next_at INTEGER NOT NULL DEFAULT 0,
                maybe_sent INTEGER NOT NULL DEFAULT 0, UNIQUE(album, name))""",
        )
        db.execSQL("CREATE INDEX jobs_sha ON jobs(album, sha)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    /** O que aconteceu ao pôr uma foto na fila. */
    enum class Added { QUEUED, UPDATED, ALREADY_SENT, DUPLICATE }

    @Synchronized
    fun add(photo: String, name: String, sha256: String, uri: Uri, album: String, now: Long = System.currentTimeMillis()): Added {
        val db = writableDatabase
        db.rawQuery("SELECT id FROM jobs WHERE album = ? AND sha = ? AND state != ?", arrayOf(album, sha256, BanlekState.CANCELED.id)).use {
            if (it.moveToFirst()) return Added.DUPLICATE
        }
        val existing = db.rawQuery("SELECT id, state FROM jobs WHERE album = ? AND name = ?", arrayOf(album, name)).use {
            if (it.moveToFirst()) it.getLong(0) to BanlekState.of(it.getString(1)) else null
        }
        val values = ContentValues().apply {
            put("photo", photo); put("name", name); put("sha", sha256); put("uri", uri.toString()); put("album", album)
            put("state", BanlekState.WAITING.id); put("attempts", 0); putNull("error"); put("next_at", 0); put("maybe_sent", 0)
        }
        return when (existing?.second) {
            null -> {
                values.put("created", now)
                db.insertOrThrow("jobs", null, values)
                Added.QUEUED
            }
            // Já foi (ou está indo) para o álbum: a versão nova não sobe de novo, para não duplicar.
            BanlekState.SENT, BanlekState.SENDING -> Added.ALREADY_SENT
            else -> {
                db.update("jobs", values, "id = ?", arrayOf(existing.first.toString()))
                Added.UPDATED
            }
        }
    }

    /** O próximo a enviar: só do álbum atual (trocar de álbum não mistura os destinos). */
    @Synchronized
    fun next(album: String, now: Long = System.currentTimeMillis()): BanlekUploadJob? =
        readableDatabase.rawQuery(
            "SELECT * FROM jobs WHERE album = ? AND state IN (?, ?) AND next_at <= ? ORDER BY created, id LIMIT 1",
            arrayOf(album, BanlekState.WAITING.id, BanlekState.RETRY.id, now.toString()),
        ).use { if (it.moveToFirst()) job(it) else null }

    /** Quando o próximo envio de erro fica pronto para tentar de novo (null = nenhum esperando). */
    @Synchronized
    fun nextRetryAt(album: String): Long? =
        readableDatabase.rawQuery(
            "SELECT MIN(next_at) FROM jobs WHERE album = ? AND state = ?", arrayOf(album, BanlekState.RETRY.id),
        ).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    @Synchronized
    fun markSending(id: Long) = set(id, ContentValues().apply { put("state", BanlekState.SENDING.id) })

    @Synchronized
    fun markSent(id: Long, now: Long = System.currentTimeMillis()) = set(id, ContentValues().apply {
        put("state", BanlekState.SENT.id); put("sent", now); putNull("error"); put("maybe_sent", 0)
    })

    @Synchronized
    fun markError(id: Long, error: String, definitive: Boolean, nextAt: Long, maybeSent: Boolean) {
        writableDatabase.execSQL(
            "UPDATE jobs SET state = ?, error = ?, attempts = attempts + 1, next_at = ?, maybe_sent = maybe_sent OR ? WHERE id = ?",
            arrayOf<Any>(if (definitive) BanlekState.FAILED.id else BanlekState.RETRY.id, error, nextAt, if (maybeSent) 1 else 0, id),
        )
    }

    /** Ao abrir o app: o que estava "enviando" quando ele fechou volta para a fila, conferindo antes se chegou. */
    @Synchronized
    fun resumeInterrupted() {
        writableDatabase.execSQL(
            "UPDATE jobs SET state = ?, maybe_sent = 1 WHERE state = ?", arrayOf(BanlekState.WAITING.id, BanlekState.SENDING.id),
        )
    }

    /** "Tentar de novo": os com erro voltam para a fila, sem esperar. */
    @Synchronized
    fun retryFailed() {
        writableDatabase.execSQL(
            "UPDATE jobs SET state = ?, next_at = 0, attempts = 0 WHERE state IN (?, ?)",
            arrayOf(BanlekState.WAITING.id, BanlekState.FAILED.id, BanlekState.RETRY.id),
        )
    }

    /** A foto saiu da seleção (escondida, rejeitada…): se ainda não foi, não vai mais. */
    @Synchronized
    fun cancel(album: String, name: String) = set(
        "album = ? AND name = ? AND state IN (?, ?, ?)",
        arrayOf(album, name, BanlekState.WAITING.id, BanlekState.RETRY.id, BanlekState.FAILED.id),
        ContentValues().apply { put("state", BanlekState.CANCELED.id) },
    )

    @Synchronized
    fun clearSent() = writableDatabase.delete("jobs", "state IN (?, ?)", arrayOf(BanlekState.SENT.id, BanlekState.CANCELED.id))

    /** Cancela o que ainda não foi (de um álbum, ou de todos). */
    @Synchronized
    fun cancelPending(album: String? = null) {
        val where = "state IN (?, ?, ?)" + if (album != null) " AND album = ?" else ""
        val args = listOfNotNull(BanlekState.WAITING.id, BanlekState.RETRY.id, BanlekState.FAILED.id, album).toTypedArray()
        set(where, args, ContentValues().apply { put("state", BanlekState.CANCELED.id) })
    }

    @Synchronized
    fun counts(): Map<BanlekState, Int> =
        readableDatabase.rawQuery("SELECT state, COUNT(*) FROM jobs GROUP BY state", null).use {
            val map = HashMap<BanlekState, Int>()
            while (it.moveToNext()) map[BanlekState.of(it.getString(0))] = it.getInt(1)
            map
        }

    /** Fotos ainda na fila de OUTRO álbum (ficam paradas até voltar para ele). */
    @Synchronized
    fun heldForOtherAlbums(album: String): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM jobs WHERE album != ? AND state IN (?, ?)", arrayOf(album, BanlekState.WAITING.id, BanlekState.RETRY.id),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    @Synchronized
    fun recent(limit: Int = 40): List<BanlekUploadJob> =
        readableDatabase.rawQuery("SELECT * FROM jobs ORDER BY id DESC LIMIT $limit", null).use {
            val list = ArrayList<BanlekUploadJob>()
            while (it.moveToNext()) list += job(it)
            list
        }

    private fun set(id: Long, values: ContentValues) = set("id = ?", arrayOf(id.toString()), values)
    private fun set(where: String, args: Array<String>, values: ContentValues) = writableDatabase.update("jobs", values, where, args)

    private fun job(c: Cursor) = BanlekUploadJob(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        photo = c.getString(c.getColumnIndexOrThrow("photo")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        sha256 = c.getString(c.getColumnIndexOrThrow("sha")),
        uri = Uri.parse(c.getString(c.getColumnIndexOrThrow("uri"))),
        album = c.getString(c.getColumnIndexOrThrow("album")),
        state = BanlekState.of(c.getString(c.getColumnIndexOrThrow("state"))),
        attempts = c.getInt(c.getColumnIndexOrThrow("attempts")),
        lastError = c.getString(c.getColumnIndexOrThrow("error")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created")),
        sentAt = c.getColumnIndexOrThrow("sent").let { if (c.isNull(it)) null else c.getLong(it) },
        nextAt = c.getLong(c.getColumnIndexOrThrow("next_at")),
        maybeSent = c.getInt(c.getColumnIndexOrThrow("maybe_sent")) != 0,
    )
}
