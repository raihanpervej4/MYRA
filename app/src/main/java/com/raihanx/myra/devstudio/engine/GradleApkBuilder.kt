package com.raihanx.myra.devstudio.engine

import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.terminal.TerminalEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Executes real Gradle builds for Android projects inside MYRA's workspace via Termux/local Gradle,
 * parses compiler errors, and runs bounded AI error repair + rebuild cycles when errors occur.
 */
class GradleApkBuilder(
    private val repository: DevProjectRepository,
    private val terminalEngine: TerminalEngine,
    private val codingEngine: AutonomousCodingEngine
) {
    data class BuildResult(
        val success: Boolean,
        val apkFile: File?,
        val buildLog: String,
        val repairAttempts: Int,
        val environmentMissingReason: String? = null
    )

    suspend fun buildApk(
        project: DevProjectEntity,
        releaseBuild: Boolean = false,
        autoRepair: Boolean = true,
        onLogLine: ((String) -> Unit)? = null
    ): BuildResult = withContext(Dispatchers.IO) {
        val projectDir = File(project.rootPath)
        if (!projectDir.exists()) {
            return@withContext BuildResult(false, null, "Project directory missing: ${project.rootPath}", 0)
        }

        if (!terminalEngine.isTermuxInstalled()) {
            val envCheck = terminalEngine.execute("command -v gradle || which gradle", timeoutMs = 5000L)
            if (envCheck.exitCode != 0 || envCheck.output.isBlank()) {
                val reason = "On-device Gradle APK compilation requires Termux (com.termux) with OpenJDK 17, Gradle, and Android SDK installed, " +
                    "or a local `gradle` binary in PATH. Project source files were generated cleanly and saved at ${projectDir.absolutePath}."
                onLogLine?.invoke("[Build Environment Notice] $reason")
                repository.saveProject(
                    project.copy(
                        lastBuildStatus = "TOOLCHAIN_REQUIRED",
                        lastBuildError = reason
                    )
                )
                return@withContext BuildResult(false, null, reason, 0, reason)
            }
        }

        terminalEngine.setWorkingDirectory(projectDir)
        val task = if (releaseBuild) "assembleRelease" else "assembleDebug"
        val maxAttempts = if (autoRepair) 3 else 1
        val fullLog = StringBuilder()
        var repairs = 0

        for (attempt in 1..maxAttempts) {
            onLogLine?.invoke("=== MYRA Gradle Build Attempt #$attempt ($task) ===")
            repository.saveProject(project.copy(lastBuildStatus = "BUILDING", lastBuildError = ""))

            val cmd = if (File(projectDir, "gradlew").exists()) {
                "chmod +x gradlew && ./gradlew $task --no-daemon --stacktrace"
            } else {
                "gradle $task --no-daemon --stacktrace"
            }

            val res = terminalEngine.execute(
                rawCommand = cmd,
                timeoutMs = 600_000L,
                preferTermux = true,
                onOutputLine = { line ->
                    fullLog.appendLine(line)
                    onLogLine?.invoke(line)
                }
            )

            if (res.exitCode == 0) {
                val foundApk = locateBuiltApk(projectDir, releaseBuild)
                val copiedApk = foundApk?.let { copyApkToManager(project, it) }
                repository.saveProject(
                    project.copy(
                        lastBuildStatus = "SUCCESS",
                        lastBuildError = "",
                        latestApkPath = copiedApk?.absolutePath ?: foundApk?.absolutePath.orEmpty(),
                        pendingTasks = if (copiedApk != null) "APK ready to install" else "Build succeeded"
                    )
                )
                return@withContext BuildResult(true, copiedApk ?: foundApk, fullLog.toString(), repairs)
            }

            val errSnippet = extractRelevantErrors(res.output)
            repository.saveProject(
                project.copy(
                    lastBuildStatus = "FAILED",
                    lastBuildError = errSnippet.take(1000)
                )
            )

            if (res.executedVia == "TERMUX_PERMISSION_REQUIRED" || !autoRepair || attempt >= maxAttempts) {
                return@withContext BuildResult(false, null, fullLog.toString(), repairs)
            }

            onLogLine?.invoke("=== MYRA Autonomous Debugger analyzing compiler errors... ===")
            val candidates = collectCandidateSourceFiles(projectDir, errSnippet)
            val repair = codingEngine.repairBuildErrors(projectDir, errSnippet, candidates)
            if (!repair.success || repair.files.isEmpty()) {
                onLogLine?.invoke("[Debugger] Could not generate automatic patch: ${repair.errorMessage ?: repair.summary}")
                return@withContext BuildResult(false, null, fullLog.toString(), repairs)
            }

            codingEngine.applyGeneratedFilesSafely(projectDir, repair.files)
            repairs++
            onLogLine?.invoke("[Debugger] Applied fix (${repair.summary}); retrying build...")
        }

        BuildResult(false, null, fullLog.toString(), repairs)
    }

    private fun locateBuiltApk(projectDir: File, releaseBuild: Boolean): File? {
        val searchDir = File(projectDir, "app/build/outputs/apk")
        if (!searchDir.exists()) return null
        val preferredSubdir = if (releaseBuild) "release" else "debug"
        return searchDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }
            .sortedByDescending { it.path.contains(preferredSubdir) }
            .firstOrNull()
    }

    private fun copyApkToManager(project: DevProjectEntity, builtApk: File): File {
        val outDir = repository.getApkOutputDir()
        val safeName = project.name.replace(Regex("[^a-zA-Z0-9._-]"), "_").lowercase()
        val dest = File(outDir, "${safeName}_${System.currentTimeMillis()}.apk")
        builtApk.copyTo(dest, overwrite = true)
        return dest
    }

    private fun extractRelevantErrors(log: String): String {
        val lines = log.lines()
        val errorLines = lines.filter {
            it.contains("e: ") || it.contains("error:", ignoreCase = true) ||
                it.contains("FAILURE:", ignoreCase = true) || it.contains("Could not", ignoreCase = true) ||
                it.contains("Unresolved reference", ignoreCase = true)
        }
        return if (errorLines.isNotEmpty()) errorLines.take(40).joinToString("\n") else lines.takeLast(40).joinToString("\n")
    }

    private fun collectCandidateSourceFiles(projectDir: File, errorLog: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        projectDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "kts") && !it.path.contains("/build/") }
            .forEach { file ->
                val rel = file.relativeTo(projectDir).path
                if (errorLog.contains(file.name) || rel.endsWith("MainActivity.kt") || rel.endsWith("build.gradle.kts")) {
                    map[rel] = file.readText()
                }
            }
        return map
    }
}
