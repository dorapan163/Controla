package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "task_runs")
data class TaskRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val modelName: String,
    val status: String,
    val stepCount: Int,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val summary: String,
)

@Entity(
    tableName = "action_steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("runId")],
)
data class ActionStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val stepIndex: Int,
    val thought: String,
    val actionType: String,
    val actionJson: String,
    val hidCommand: String,
    val latencyMs: Long,
    val diffPercent: Float,
    val success: Boolean,
    val errorText: String,
    val timestampMs: Long,
)

@Dao
interface TaskLogDao {
    @Query("SELECT * FROM task_runs ORDER BY startedAtMs DESC")
    fun observeRuns(): Flow<List<TaskRunEntity>>

    @Query("SELECT * FROM action_steps WHERE runId = :runId ORDER BY stepIndex ASC")
    fun observeStepsForRun(runId: Long): Flow<List<ActionStepEntity>>

    @Query("SELECT * FROM action_steps WHERE runId = :runId ORDER BY stepIndex ASC")
    suspend fun getStepsForRun(runId: Long): List<ActionStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: TaskRunEntity): Long

    @Query(
        "UPDATE task_runs SET status = :status, stepCount = :stepCount, finishedAtMs = :finishedAtMs, summary = :summary WHERE id = :runId"
    )
    suspend fun updateRunCompletion(
        runId: Long,
        status: String,
        stepCount: Int,
        finishedAtMs: Long,
        summary: String,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: ActionStepEntity)

    @Query("DELETE FROM task_runs WHERE id = :runId")
    suspend fun deleteRun(runId: Long)

    @Query("DELETE FROM task_runs")
    suspend fun clearAllRuns()
}

@Database(
    entities = [TaskRunEntity::class, ActionStepEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskLogDao(): TaskLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "s3_agent.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
        }
    }
}

class TaskLogRepository(private val dao: TaskLogDao) {
    val runs: Flow<List<TaskRunEntity>> = dao.observeRuns()

    fun observeSteps(runId: Long): Flow<List<ActionStepEntity>> = dao.observeStepsForRun(runId)

    suspend fun startRun(goal: String, modelName: String): Long {
        return dao.insertRun(
            TaskRunEntity(
                goal = goal,
                modelName = modelName,
                status = "运行中",
                stepCount = 0,
                startedAtMs = System.currentTimeMillis(),
                finishedAtMs = System.currentTimeMillis(),
                summary = "",
            )
        )
    }

    suspend fun recordStep(step: ActionStepEntity) = dao.insertStep(step)

    suspend fun finishRun(runId: Long, status: String, stepCount: Int, summary: String) {
        dao.updateRunCompletion(
            runId = runId,
            status = status,
            stepCount = stepCount,
            finishedAtMs = System.currentTimeMillis(),
            summary = summary,
        )
    }

    suspend fun deleteRun(runId: Long) = dao.deleteRun(runId)

    suspend fun clearAll() = dao.clearAllRuns()
}
