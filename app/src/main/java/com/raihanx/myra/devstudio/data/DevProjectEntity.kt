package com.raihanx.myra.devstudio.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "dev_projects")
data class DevProjectEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val projectType: String, // "ANDROID", "WEBSITE", "PYTHON"
    val rootPath: String,
    val packageName: String = "",
    val languages: String = "",
    val frameworks: String = "",
    val dependenciesSummary: String = "",
    val lastBuildStatus: String = "NOT_BUILT", // NOT_BUILT, BUILDING, SUCCESS, FAILED
    val lastBuildError: String = "",
    val completedFeatures: String = "",
    val pendingTasks: String = "",
    val lastWorkingSummary: String = "",
    val latestApkPath: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)
