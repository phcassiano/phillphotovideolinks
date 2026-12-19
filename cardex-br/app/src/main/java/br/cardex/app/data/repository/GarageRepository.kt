package br.cardex.app.data.repository

import br.cardex.app.data.local.db.AppDatabase
import br.cardex.app.data.local.db.CarEntity
import br.cardex.app.data.local.db.RewardEntity
import br.cardex.app.data.local.db.toDomain
import br.cardex.app.domain.game.AchievementEngine
import br.cardex.app.domain.game.LevelCalculator
import br.cardex.app.domain.game.MissionEngine
import br.cardex.app.domain.game.ScoringEngine
import br.cardex.app.domain.game.StreakCalculator
import br.cardex.app.domain.model.GarageCar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

data class PlayerProgress(
    val xp: Int,
    val level: LevelCalculator.Level,
    val streak: StreakCalculator.Streak,
    val missions: List<MissionEngine.MissionProgress>,
    val achievements: List<AchievementEngine.AchievementProgress>,
    val achievementUnlockedAt: Map<String, Long>,
    val stats: AchievementEngine.Stats,
    val scansToday: Int,
)

data class SaveResult(
    val carId: Long,
    val score: ScoringEngine.Result,
    val missionsCompleted: List<MissionEngine.Mission>,
    val achievementsUnlocked: List<AchievementEngine.Achievement>,
    val levelBefore: Int,
    val levelAfter: Int,
) {
    val totalPoints: Int
        get() = score.total + missionsCompleted.sumOf { it.reward } + achievementsUnlocked.sumOf { it.reward }
}

class GarageRepository(
    private val db: AppDatabase,
    private val garageDir: File,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val zone: ZoneId get() = clock.zone
    private fun today(): LocalDate = LocalDate.now(clock)
    private fun GarageCar.day(): LocalDate = capturedAt.atZone(zone).toLocalDate()

    fun observeCars(): Flow<List<GarageCar>> = db.carDao().observeAll().map { list -> list.map { it.toDomain() } }

    fun observeCar(id: Long): Flow<GarageCar?> = db.carDao().observeById(id).map { it?.toDomain() }

    fun observeProgress(): Flow<PlayerProgress> =
        combine(observeCars(), db.rewardDao().observeAll()) { cars, rewards -> buildProgress(cars, rewards) }

    private fun buildProgress(cars: List<GarageCar>, rewards: List<RewardEntity>): PlayerProgress {
        val today = today()
        val xp = cars.sumOf { it.points } + rewards.sumOf { it.points }
        val streak = StreakCalculator.compute(cars.map { it.day() }, today)
        val stats = AchievementEngine.statsOf(cars, streak.best)
        return PlayerProgress(
            xp = xp,
            level = LevelCalculator.levelFor(xp),
            streak = streak,
            missions = MissionEngine.progressFor(today, cars, zone),
            achievements = AchievementEngine.progress(stats),
            achievementUnlockedAt = rewards.filter { it.type == RewardEntity.TYPE_ACHIEVEMENT }
                .associate { it.key to it.earnedAt },
            stats = stats,
            scansToday = cars.count { it.day() == today },
        )
    }

    /**
     * Salva o carro e aplica toda a progressão: pontos, missões, conquistas.
     * [sanitizedImage] é movida para o armazenamento interno do app.
     */
    suspend fun save(draft: ScanDraft, sanitizedImage: File?, city: String?): SaveResult = withContext(Dispatchers.IO) {
        val now = clock.instant()
        val today = today()
        val before = db.carDao().getAll().map { it.toDomain() }
        val rewardsBefore = db.rewardDao().getAll()
        val levelBefore = LevelCalculator.levelFor(before.sumOf { it.points } + rewardsBefore.sumOf { it.points }).number

        val key = GarageCar.collectionKey(draft.make, draft.model)
        val score = ScoringEngine.score(
            ScoringEngine.Input(
                rarity = draft.rarity,
                isNewModel = before.none { it.collectionKey == key },
                manuallyEdited = draft.manuallyEdited,
                streakDays = StreakCalculator.streakAfterScan(before.map { it.day() }, today),
                scansTodayBefore = before.count { it.day() == today },
            )
        )

        val storedImage = sanitizedImage?.takeIf { it.exists() }?.let { src ->
            garageDir.mkdirs()
            val dest = File(garageDir, "${draft.scanId}-${now.toEpochMilli()}.jpg")
            if (!src.renameTo(dest)) {
                src.copyTo(dest, overwrite = true)
                src.delete()
            }
            dest.absolutePath
        }

        val id = db.carDao().insert(
            CarEntity(
                scanId = draft.scanId,
                make = draft.make,
                model = draft.model,
                generation = draft.generation,
                yearStart = draft.yearRange?.start,
                yearEnd = draft.yearRange?.end,
                category = draft.category,
                bodyType = draft.bodyType,
                color = draft.color,
                confidence = draft.confidence,
                rarity = draft.rarity.name,
                valueMinBrl = draft.value?.minBrl,
                valueMaxBrl = draft.value?.maxBrl,
                valueSourceLabel = draft.value?.sourceLabel,
                valueDisclaimer = draft.value?.disclaimer,
                points = score.total,
                manuallyEdited = draft.manuallyEdited,
                imagePath = storedImage,
                city = city?.takeIf { it.isNotBlank() },
                capturedAt = now.toEpochMilli(),
            )
        )

        val after = db.carDao().getAll().map { it.toDomain() }

        val missionsCompleted = MissionEngine.progressFor(today, after, zone)
            .filter { it.completed }
            .map { it.mission }
            .filter { m ->
                db.rewardDao().insertIfAbsent(
                    RewardEntity(
                        type = RewardEntity.TYPE_MISSION, key = "${m.id}@$today", title = m.title,
                        points = m.reward, earnedAt = now.toEpochMilli(),
                    )
                ) != -1L
            }

        val streak = StreakCalculator.compute(after.map { it.day() }, today)
        val achievementsUnlocked = AchievementEngine.progress(AchievementEngine.statsOf(after, streak.best))
            .filter { it.unlocked }
            .map { it.achievement }
            .filter { a ->
                db.rewardDao().insertIfAbsent(
                    RewardEntity(
                        type = RewardEntity.TYPE_ACHIEVEMENT, key = a.id, title = a.title,
                        points = a.reward, earnedAt = now.toEpochMilli(),
                    )
                ) != -1L
            }

        val xpAfter = after.sumOf { it.points } + db.rewardDao().getAll().sumOf { it.points }
        SaveResult(id, score, missionsCompleted, achievementsUnlocked, levelBefore, LevelCalculator.levelFor(xpAfter).number)
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        db.carDao().getById(id)?.imagePath?.let { File(it).delete() }
        db.carDao().delete(id)
    }
}
