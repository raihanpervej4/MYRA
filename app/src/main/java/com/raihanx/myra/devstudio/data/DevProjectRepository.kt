package com.raihanx.myra.devstudio.data

import android.content.Context
import com.google.gson.GsonBuilder
import com.raihanx.myra.data.preferences.AppPreferences
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Persistent development memory combining Room database storage and on-disk `.myra-project.json`
 * manifests so MYRA always remembers project metadata, build states, errors, and next steps.
 */
class DevProjectRepository(
    private val context: Context,
    private val dao: DevProjectDao,
    private val preferences: AppPreferences
) {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun observeProjects(): Flow<List<DevProjectEntity>> = dao.observeAllProjects()

    fun getWorkspaceRoot(): File {
        return File(context.filesDir, "myra_workspace").apply { mkdirs() }
    }

    fun getApkOutputDir(): File {
        return File(context.filesDir, "myra_apks").apply { mkdirs() }
    }

    fun getExportDir(): File {
        return File(context.filesDir, "myra_exports").apply { mkdirs() }
    }

    suspend fun getAllProjects(): List<DevProjectEntity> = dao.getAllProjects()

    suspend fun getActiveProject(): DevProjectEntity? {
        val activeId = preferences.activeDevProjectId
        if (!activeId.isNullOrBlank()) {
            val found = dao.getProjectById(activeId)
            if (found != null && File(found.rootPath).exists()) return found
        }
        val recent = dao.getMostRecentProject()
        if (recent != null) {
            preferences.activeDevProjectId = recent.id
        }
        return recent
    }

    suspend fun findProjectForResume(hint: String): DevProjectEntity? {
        val clean = hint
            .replace(Regex("(?i)\\b(open|continue|resume|my|the|previous|last|yesterday's|yesterday|project|app|application|website)\\b"), "")
            .trim()
        if (clean.isNotBlank()) {
            val matched = dao.findBestMatchingProject(clean)
            if (matched != null) {
                preferences.activeDevProjectId = matched.id
                return matched
            }
        }
        return getActiveProject()
    }

    suspend fun saveProject(project: DevProjectEntity) {
        val updated = project.copy(updatedAt = System.currentTimeMillis())
        dao.upsertProject(updated)
        preferences.activeDevProjectId = updated.id
        writeManifest(updated)
    }

    suspend fun deleteProject(project: DevProjectEntity) {
        dao.deleteProject(project)
        if (preferences.activeDevProjectId == project.id) {
            preferences.activeDevProjectId = ""
        }
    }

    suspend fun setActiveProject(projectId: String) {
        preferences.activeDevProjectId = projectId
    }

    suspend fun getActiveProjectContextSummary(): String {
        val active = getActiveProject() ?: return ""
        return buildString {
            appendLine("- Active Project: ${active.name} (${active.projectType})")
            appendLine("- Path: ${active.rootPath}")
            if (active.packageName.isNotBlank()) appendLine("- Package: ${active.packageName}")
            if (active.languages.isNotBlank()) appendLine("- Languages: ${active.languages}")
            appendLine("- Last Build Status: ${active.lastBuildStatus}")
            if (active.lastBuildError.isNotBlank()) appendLine("- Last Error: ${active.lastBuildError.take(260)}")
            if (active.completedFeatures.isNotBlank()) appendLine("- Completed Features: ${active.completedFeatures}")
            if (active.pendingTasks.isNotBlank()) appendLine("- Pending Tasks: ${active.pendingTasks}")
            if (active.latestApkPath.isNotBlank()) appendLine("- Latest APK: ${active.latestApkPath}")
        }
    }

    private fun writeManifest(project: DevProjectEntity) {
        try {
            val dir = File(project.rootPath)
            if (!dir.exists()) dir.mkdirs()
            val manifest = File(dir, ".myra-project.json")
            manifest.writeText(gson.toJson(project))
        } catch (_: Exception) {}
    }
}
