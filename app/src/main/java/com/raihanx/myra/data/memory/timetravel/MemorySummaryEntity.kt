package com.raihanx.myra.data.memory.timetravel

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "memory_summaries",
    indices = [
        Index(value = ["sessionDateKey"]),
        Index(value = ["projectId"]),
        Index(value = ["createdAt"])
    ]
)
data class MemorySummaryEntity(
    @PrimaryKey
    val id: String,
    val sessionDateKey: String,
    val projectId: String = "",
    val projectName: String = "",
    val mainDiscussion: String,
    val importantDecisions: String = "",
    val projectState: String = "",
    val completedWork: String = "",
    val pendingWork: String = "",
    val nextAction: String = "",
    val linkedMemoryIds: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
