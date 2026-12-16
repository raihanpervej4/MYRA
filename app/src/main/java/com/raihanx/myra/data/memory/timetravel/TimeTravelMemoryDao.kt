package com.raihanx.myra.data.memory.timetravel

import androidx.room.*

@Dao
interface TimeTravelMemoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: TimeTravelMemoryEntity)

    @Update
    suspend fun updateMemory(memory: TimeTravelMemoryEntity)

    @Query("SELECT * FROM time_travel_memories ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentMemories(limit: Int = 60): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE dateKey = :dateKey ORDER BY timestamp DESC")
    suspend fun getByDateKey(dateKey: String): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE timestamp BETWEEN :startMs AND :endMs ORDER BY timestamp DESC")
    suspend fun getByTimeRange(startMs: Long, endMs: Long): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE projectId = :projectId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getByProjectId(projectId: String, limit: Int = 40): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE completionStatus IN ('PENDING', 'IN_PROGRESS') AND isCurrent = 1 ORDER BY importanceScore DESC, timestamp DESC LIMIT :limit")
    suspend fun getUnfinishedTasks(limit: Int = 20): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE category = 'IMPORTANT_DECISIONS' ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getDecisions(limit: Int = 30): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE topicKey = :topicKey AND isCurrent = 1 ORDER BY timestamp DESC")
    suspend fun getCurrentByTopicKey(topicKey: String): List<TimeTravelMemoryEntity>

    @Query("SELECT * FROM time_travel_memories WHERE LOWER(content) LIKE '%' || LOWER(:query) || '%' OR LOWER(keywords) LIKE '%' || LOWER(:query) || '%' ORDER BY importanceScore DESC, timestamp DESC LIMIT :limit")
    suspend fun searchByKeyword(query: String, limit: Int = 30): List<TimeTravelMemoryEntity>

    @Query("DELETE FROM time_travel_memories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM time_travel_memories ORDER BY timestamp DESC")
    suspend fun exportAllMemories(): List<TimeTravelMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: MemorySummaryEntity)

    @Query("SELECT * FROM memory_summaries ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecentSummaries(limit: Int = 15): List<MemorySummaryEntity>

    @Query("SELECT * FROM memory_summaries WHERE projectId = :projectId ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getSummariesForProject(projectId: String, limit: Int = 10): List<MemorySummaryEntity>

    @Query("SELECT * FROM memory_summaries WHERE sessionDateKey = :dateKey ORDER BY createdAt DESC")
    suspend fun getSummariesForDate(dateKey: String): List<MemorySummaryEntity>
}
