package br.cardex.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "cars", indices = [Index("capturedAt")])
data class CarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scanId: String,
    val make: String,
    val model: String,
    val generation: String?,
    val yearStart: Int?,
    val yearEnd: Int?,
    val category: String,
    val bodyType: String?,
    val color: String?,
    val confidence: Float,
    val rarity: String,
    val valueMinBrl: Long?,
    val valueMaxBrl: Long?,
    val valueSourceLabel: String?,
    val valueDisclaimer: String?,
    val points: Int,
    val manuallyEdited: Boolean,
    /** Caminho da imagem JÁ BORRADA, no armazenamento interno do app. */
    val imagePath: String?,
    /** Cidade aproximada digitada pelo usuário, só com consentimento. Nunca GPS. */
    val city: String?,
    val capturedAt: Long,
)

/** Pontos extras de missões e conquistas. (type, key) é único: não paga duas vezes. */
@Entity(tableName = "rewards", indices = [Index(value = ["type", "key"], unique = true)])
data class RewardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val key: String,
    val title: String,
    val points: Int,
    val earnedAt: Long,
) {
    companion object {
        const val TYPE_MISSION = "MISSION"
        const val TYPE_ACHIEVEMENT = "ACHIEVEMENT"
    }
}
