package br.cardex.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CarDao {
    @Query("SELECT * FROM cars ORDER BY capturedAt DESC")
    fun observeAll(): Flow<List<CarEntity>>

    @Query("SELECT * FROM cars ORDER BY capturedAt DESC")
    suspend fun getAll(): List<CarEntity>

    @Query("SELECT * FROM cars WHERE id = :id")
    fun observeById(id: Long): Flow<CarEntity?>

    @Query("SELECT * FROM cars WHERE id = :id")
    suspend fun getById(id: Long): CarEntity?

    @Insert
    suspend fun insert(car: CarEntity): Long

    @Query("DELETE FROM cars WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface RewardDao {
    @Query("SELECT * FROM rewards ORDER BY earnedAt DESC")
    fun observeAll(): Flow<List<RewardEntity>>

    @Query("SELECT * FROM rewards ORDER BY earnedAt DESC")
    suspend fun getAll(): List<RewardEntity>

    /** Retorna -1 se a recompensa já tinha sido paga. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(reward: RewardEntity): Long
}
