package com.raihanx.myra.devstudio.build

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO for persistent Termux build tasks.
 */
@Dao
interface BuildTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: BuildTaskEntity)

    @Query("SELECT * FROM build_tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getById(taskId: String): BuildTaskEntity?

    @Query("SELECT * FROM build_tasks ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getRecentTasks(limit: Int = 25): List<BuildTaskEntity>

    @Query("SELECT * FROM build_tasks ORDER BY startTimeMs DESC LIMIT 25")
    fun observeRecentTasks(): Flow<List<BuildTaskEntity>>

    @Query("SELECT * FROM build_tasks WHERE status IN ('RUNNING', 'PENDING_APPROVAL') ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun getActiveTask(): BuildTaskEntity?

    @Query("SELECT * FROM build_tasks WHERE status = 'SUCCEEDED' AND apkOutputPath IS NOT NULL ORDER BY completionTimeMs DESC LIMIT 1")
    suspend fun getLatestSucceededBuild(): BuildTaskEntity?

    @Query("SELECT * FROM build_tasks WHERE zipSha256 = :sha256 ORDER BY startTimeMs DESC LIMIT 1")
    suspend fun findByZipSha256(sha256: String): BuildTaskEntity?

    @Query("UPDATE build_tasks SET status = :status, currentStage = :stage, completionTimeMs = :completedAt, errorSummary = :error WHERE taskId = :taskId")
    suspend fun updateStatus(
        taskId: String,
        status: String,
        stage: String,
        completedAt: Long?,
        error: String?
    )

    @Query("UPDATE build_tasks SET status = 'INTERRUPTED', currentStage = 'App restarted while build was active' WHERE status = 'RUNNING'")
    suspend fun markInterruptedBuilds()
}
