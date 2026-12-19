package br.cardex.app.data.export

import android.content.Context
import br.cardex.app.data.local.db.AppDatabase
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.data.repository.ScanSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.OutputStream
import java.time.Instant

/** Direitos do titular (LGPD art. 18): acesso/portabilidade e eliminação. */
class LocalDataManager(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    private val sessions: ScanSessionStore,
    private val garageDir: File,
    private val scanCacheDir: File,
) {
    @Serializable
    data class ExportFile(
        val app: String = "CarDex BR",
        val format_version: Int = 1,
        val exported_at: String,
        val profile: Profile,
        val cars: List<Car>,
        val rewards: List<Reward>,
        val note: String = "As imagens ficam no armazenamento interno do app e não são incluídas neste arquivo.",
    )

    @Serializable
    data class Profile(
        val nickname: String,
        val privacy_accepted_at: String?,
        val cloud_recognition_consent: Boolean,
        val approximate_city_consent: Boolean,
        val approximate_city: String?,
        val recognition_mode: String,
    )

    @Serializable
    data class Car(
        val scan_id: String, val make: String, val model: String, val generation: String?,
        val year_start: Int?, val year_end: Int?, val category: String, val body_type: String?,
        val color: String?, val confidence: Float, val rarity: String,
        val estimated_value_min_brl: Long?, val estimated_value_max_brl: Long?,
        val points: Int, val manually_edited: Boolean, val approximate_city: String?, val captured_at: String,
    )

    @Serializable
    data class Reward(val type: String, val key: String, val title: String, val points: Int, val earned_at: String)

    private val json = Json { prettyPrint = true }

    suspend fun exportTo(out: OutputStream) = withContext(Dispatchers.IO) {
        val s = settings.current()
        val file = ExportFile(
            exported_at = Instant.now().toString(),
            profile = Profile(
                nickname = s.nickname,
                privacy_accepted_at = s.privacyAcceptedAt?.let { Instant.ofEpochMilli(it).toString() },
                cloud_recognition_consent = s.cloudConsent,
                approximate_city_consent = s.cityConsent,
                approximate_city = s.city.ifBlank { null },
                recognition_mode = s.recognitionMode.name,
            ),
            cars = db.carDao().getAll().map {
                Car(
                    it.scanId, it.make, it.model, it.generation, it.yearStart, it.yearEnd, it.category,
                    it.bodyType, it.color, it.confidence, it.rarity, it.valueMinBrl, it.valueMaxBrl,
                    it.points, it.manuallyEdited, it.city, Instant.ofEpochMilli(it.capturedAt).toString(),
                )
            },
            rewards = db.rewardDao().getAll().map {
                Reward(it.type, it.key, it.title, it.points, Instant.ofEpochMilli(it.earnedAt).toString())
            },
        )
        out.bufferedWriter().use { it.write(json.encodeToString(ExportFile.serializer(), file)) }
    }

    /** Apaga TUDO que o app guardou neste aparelho. */
    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        sessions.discard()
        db.clearAllTables()
        garageDir.deleteRecursively()
        scanCacheDir.deleteRecursively()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        settings.clearAll()
    }
}
