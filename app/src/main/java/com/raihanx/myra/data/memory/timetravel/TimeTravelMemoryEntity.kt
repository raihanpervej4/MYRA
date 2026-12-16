package com.raihanx.myra.data.memory.timetravel

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "time_travel_memories",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["dateKey"]),
        Index(value = ["category"]),
        Index(value = ["projectId"]),
        Index(value = ["isCurrent"])
    ]
)
data class TimeTravelMemoryEntity(
    @PrimaryKey
    val id: String,
    val timestamp: Long,
    val dateKey: String,
    val category: String,
    val projectId: String = "",
    val projectName: String = "",
    val content: String,
    val importanceScore: Int = 5,
    val completionStatus: String = STATUS_NONE,
    val isCurrent: Boolean = true,
    val topicKey: String = "",
    val relatedMemoryIds: String = "",
    val keywords: String = "",
    val embeddingJson: String = ""
) {
    companion object {
        const val CAT_PERSONAL = "PERSONAL_CONTEXT"
        const val CAT_PROJECT = "PROJECT_CONTEXT"
        const val CAT_CONVERSATION = "CONVERSATION_CONTEXT"
        const val CAT_TASK = "TASK_CONTEXT"
        const val CAT_DECISION = "IMPORTANT_DECISIONS"
        const val CAT_PROBLEM_SOLUTION = "PROBLEM_SOLUTION"
        const val CAT_PREFERENCES = "USER_PREFERENCES"

        const val STATUS_NONE = "NONE"
        const val STATUS_PENDING = "PENDING"
        const val STATUS_IN_PROGRESS = "IN_PROGRESS"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_OBSOLETE = "OBSOLETE"
    }
}
