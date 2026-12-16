package com.raihanx.myra.devstudio.webforge

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Snapshot & undo manager for continuous incremental website edits.
 * Snapshots are stored inside `.myra_versions` under each website root.
 */
object WebsiteVersionManager {

    private const val VERSIONS_DIR = ".myra_versions"
    private const val NOTE_FILE = ".snapshot_note"
    private const val MAX_VERSIONS_KEPT = 20

    fun createSnapshot(projectDir: File, note: String): WebsiteVersionSnapshot? {
        if (!projectDir.exists() || !projectDir.isDirectory) return null
        val versionsRoot = File(projectDir, VERSIONS_DIR).apply { mkdirs() }
        val ts = System.currentTimeMillis()
        val id = "v_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(ts))}"
        val snapDir = File(versionsRoot, id).apply { mkdirs() }

        var copied = 0
        projectDir.walkTopDown()
            .filter { file ->
                file.isFile &&
                    !file.path.contains(VERSIONS_DIR) &&
                    !file.path.contains(".myra_backups")
            }
            .forEach { file ->
                val rel = file.relativeTo(projectDir).path
                val dest = File(snapDir, rel)
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
                copied++
            }

        File(snapDir, NOTE_FILE).writeText(note.ifBlank { "Snapshot" })
        pruneOldSnapshots(versionsRoot)
        return WebsiteVersionSnapshot(id, ts, note, copied, snapDir.absolutePath)
    }

    fun listSnapshots(projectDir: File): List<WebsiteVersionSnapshot> {
        val versionsRoot = File(projectDir, VERSIONS_DIR)
        if (!versionsRoot.exists()) return emptyList()
        return versionsRoot.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("v_") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { dir ->
                val noteFile = File(dir, NOTE_FILE)
                val note = if (noteFile.exists()) noteFile.readText().trim() else "Saved version"
                val count = dir.walkTopDown().count { it.isFile && it.name != NOTE_FILE }
                WebsiteVersionSnapshot(dir.name, dir.lastModified(), note, count, dir.absolutePath)
            }
            .orEmpty()
    }

    fun restoreSnapshot(projectDir: File, versionId: String): Boolean {
        val snapDir = File(File(projectDir, VERSIONS_DIR), versionId)
        if (!snapDir.exists() || !snapDir.isDirectory) return false

        // Remove current working website files (keeping version history intact)
        projectDir.listFiles()?.forEach { child ->
            if (child.name != VERSIONS_DIR && child.name != ".myra_backups" && child.name != ".myra-project.json") {
                child.deleteRecursively()
            }
        }

        snapDir.walkTopDown()
            .filter { it.isFile && it.name != NOTE_FILE }
            .forEach { src ->
                val rel = src.relativeTo(snapDir).path
                val dest = File(projectDir, rel)
                dest.parentFile?.mkdirs()
                src.copyTo(dest, overwrite = true)
            }
        return true
    }

    fun undoLastChange(projectDir: File): WebsiteVersionSnapshot? {
        val latest = listSnapshots(projectDir).firstOrNull() ?: return null
        return if (restoreSnapshot(projectDir, latest.versionId)) {
            File(latest.directoryPath).deleteRecursively()
            latest
        } else null
    }

    private fun pruneOldSnapshots(versionsRoot: File) {
        val all = versionsRoot.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("v_") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (all.size > MAX_VERSIONS_KEPT) {
            all.drop(MAX_VERSIONS_KEPT).forEach { it.deleteRecursively() }
        }
    }
}
