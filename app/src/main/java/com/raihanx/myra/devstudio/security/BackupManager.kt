package com.raihanx.myra.devstudio.security

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BackupManager(private val workspaceRoot: File) {

    private val backupRoot: File
        get() = File(workspaceRoot, ".myra_backups").apply { mkdirs() }

    fun backupFile(projectDir: File, targetFile: File): File? {
        if (!targetFile.exists() || !targetFile.isFile) return null
        return try {
            val rel = targetFile.canonicalPath.removePrefix(projectDir.canonicalPath).trimStart(File.separatorChar)
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val dest = File(backupRoot, "${projectDir.name}/$stamp/$rel")
            dest.parentFile?.mkdirs()
            targetFile.copyTo(dest, overwrite = true)
            dest
        } catch (_: Exception) {
            null
        }
    }

    fun backupDirectory(projectDir: File): File? {
        if (!projectDir.exists() || !projectDir.isDirectory) return null
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val dest = File(backupRoot, "${projectDir.name}_snapshot_$stamp")
            projectDir.copyRecursively(dest, overwrite = true)
            dest
        } catch (_: Exception) {
            null
        }
    }

    fun restoreLatestBackup(projectDir: File, targetRelativePath: String): Boolean {
        val projectBackupDir = File(backupRoot, projectDir.name)
        if (!projectBackupDir.exists()) return false
        val snapshots = projectBackupDir.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name } ?: return false
        for (snap in snapshots) {
            val backed = File(snap, targetRelativePath)
            if (backed.exists() && backed.isFile) {
                val dest = WorkspaceGuard.resolveSafeFile(projectDir, targetRelativePath) ?: return false
                dest.parentFile?.mkdirs()
                backed.copyTo(dest, overwrite = true)
                return true
            }
        }
        return false
    }
}
