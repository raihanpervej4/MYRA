package com.raihanx.myra.devstudio.build

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Persistent task record for Termux Autonomous Developer Engine builds.
 * Created by Raihan Sir.
 */
@Entity(
    tableName = "build_tasks",
    indices = [
        Index(value = ["status"]),
        Index(value = ["zipSha256"])
    ]
)
data class BuildTaskEntity(
    @PrimaryKey
    val taskId: String,
    val projectName: String,
    val projectPath: String,
    val projectType: String,
    val packageName: String,
    val buildType: String, // "debug" or "release"
    val status: String, // PENDING_APPROVAL, RUNNING, SUCCEEDED, FAILED, CANCELLED, INTERRUPTED
    val currentStage: String,
    val startTimeMs: Long,
    val completionTimeMs: Long? = null,
    val errorSummary: String? = null,
    val apkOutputPath: String? = null,
    val apkSizeBytes: Long? = null,
    val buildLogs: String = "",
    val commandListJson: String = "[]",
    val zipSha256: String = "",
    val retryCount: Int = 0
)
