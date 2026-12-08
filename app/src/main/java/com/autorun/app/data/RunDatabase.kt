package com.autorun.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.autorun.app.logic.RunSummary
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "runs")
data class RunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long,
    val durationMs: Long,
    val distanceM: Double,
    val best1kMs: Long?,
    val best5kMs: Long?,
    val best10kMs: Long?,
    val autoStarted: Boolean,
    val autoStopped: Boolean,
) {
    fun toSummary() = RunSummary(
        id = id,
        startTimeMs = startTime,
        durationMs = durationMs,
        distanceM = distanceM,
        efforts = mapOf(1000 to best1kMs, 5000 to best5kMs, 10000 to best10kMs),
    )
}

@Dao
interface RunDao {
    @Insert
    suspend fun insert(run: RunEntity): Long

    @Query("DELETE FROM runs WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM runs ORDER BY startTime DESC")
    fun observeAll(): Flow<List<RunEntity>>

    @Query("SELECT * FROM runs ORDER BY startTime DESC")
    suspend fun getAll(): List<RunEntity>
}

@Database(entities = [RunEntity::class], version = 1, exportSchema = false)
abstract class RunDatabase : RoomDatabase() {
    abstract fun runDao(): RunDao

    companion object {
        @Volatile private var instance: RunDatabase? = null

        fun get(context: Context): RunDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, RunDatabase::class.java, "autorun.db")
                .build().also { instance = it }
        }
    }
}
