package com.raihanx.myra.devstudio.terminal

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Real Android-compatible terminal execution engine.
 * - Executes local POSIX shell commands inside the sandboxed project workspace via ProcessBuilder.
 * - Bridges Termux RUN_COMMAND when Termux is installed for Gradle/JDK/Python/Node toolchains.
 */
class TerminalEngine(
    private val context: Context,
    private val workspaceRoot: File
) {
    data class CommandResult(
        val exitCode: Int,
        val output: String,
        val workingDirectory: File,
        val executedVia: String
    )

    private var currentDir: File = workspaceRoot.apply { mkdirs() }
    private val activeProcess = AtomicReference<Process?>(null)
    private val history = mutableListOf<String>()

    fun getWorkingDirectory(): File = currentDir

    fun setWorkingDirectory(dir: File): Boolean {
        if (dir.exists() && dir.isDirectory && WorkspaceGuard.isPathInsideWorkspace(workspaceRoot, dir)) {
            currentDir = dir
            return true
        }
        return false
    }

    fun getHistory(): List<String> = history.toList()

    fun isTermuxInstalled(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo("com.termux", PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo("com.termux", 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasTermuxPermission(): Boolean {
        return context.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
    }

    fun cancelRunningCommand() {
        activeProcess.getAndSet(null)?.let { proc ->
            try {
                proc.destroyForcibly()
            } catch (_: Exception) {}
        }
    }

    suspend fun execute(
        rawCommand: String,
        timeoutMs: Long = 120_000L,
        preferTermux: Boolean = false,
        onOutputLine: ((String) -> Unit)? = null
    ): CommandResult = withContext(Dispatchers.IO) {
        val cmd = rawCommand.trim()
        if (cmd.isBlank()) {
            return@withContext CommandResult(0, "", currentDir, "SHELL")
        }
        history.add(cmd)
        if (history.size > 100) history.removeAt(0)

        // Handle built-in directory navigation safely inside workspace
        if (cmd == "pwd") {
            val p = currentDir.absolutePath
            onOutputLine?.invoke(p)
            return@withContext CommandResult(0, p, currentDir, "BUILTIN")
        }
        if (cmd.startsWith("cd ")) {
            val targetArg = cmd.removePrefix("cd ").trim()
            val candidate = if (targetArg == "~" || targetArg.isBlank()) {
                workspaceRoot
            } else {
                File(currentDir, targetArg).canonicalFile
            }
            return@withContext if (setWorkingDirectory(candidate)) {
                val msg = "Directory changed to: ${currentDir.absolutePath}"
                onOutputLine?.invoke(msg)
                CommandResult(0, msg, currentDir, "BUILTIN")
            } else {
                val err = "Access denied or directory not found inside MYRA workspace: $targetArg"
                onOutputLine?.invoke(err)
                CommandResult(1, err, currentDir, "BUILTIN")
            }
        }

        // Route toolchain commands to Termux when requested or required
        val needsToolchain = preferTermux || isToolchainCommand(cmd)
        if (needsToolchain && isTermuxInstalled()) {
            val termuxRes = executeViaTermux(cmd, timeoutMs, onOutputLine)
            if (termuxRes != null) return@withContext termuxRes
        } else if (needsToolchain && !isTermuxInstalled()) {
            val msg = "[MYRA Terminal] Toolchain command '$cmd' requires Termux (com.termux) with JDK/Gradle/Python installed.\n" +
                "Attempting local Android shell execution..."
            onOutputLine?.invoke(msg)
        }

        executeLocalShell(cmd, timeoutMs, onOutputLine)
    }

    private fun isToolchainCommand(cmd: String): Boolean {
        val first = cmd.trim().split(Regex("\\s+")).firstOrNull()?.lowercase().orEmpty()
        return first in setOf(
            "gradle", "./gradlew", "gradlew", "java", "javac", "kotlinc",
            "python", "python3", "pip", "node", "npm", "pnpm", "pkg", "apt", "git"
        )
    }

    private suspend fun executeLocalShell(
        cmd: String,
        timeoutMs: Long,
        onOutputLine: ((String) -> Unit)?
    ): CommandResult {
        val outBuilder = StringBuilder()
        return try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", cmd).apply {
                directory(currentDir)
                redirectErrorStream(true)
                environment()["HOME"] = workspaceRoot.absolutePath
                environment()["MYRA_WORKSPACE"] = workspaceRoot.absolutePath
                environment()["TMPDIR"] = context.cacheDir.absolutePath
            }
            val process = pb.start()
            activeProcess.set(process)

            val reader = BufferedReader(InputStreamReader(process.inputStream))
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line ?: continue
                outBuilder.appendLine(l)
                onOutputLine?.invoke(l)
            }

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            val exitCode = if (finished) process.exitValue() else {
                process.destroyForcibly()
                outBuilder.appendLine("[Command timed out after ${timeoutMs / 1000}s]")
                onOutputLine?.invoke("[Command timed out after ${timeoutMs / 1000}s]")
                124
            }
            activeProcess.compareAndSet(process, null)
            CommandResult(exitCode, outBuilder.toString().trimEnd(), currentDir, "ANDROID_SH")
        } catch (e: Exception) {
            val msg = "Shell execution error: ${e.message}"
            onOutputLine?.invoke(msg)
            CommandResult(1, msg, currentDir, "ANDROID_SH")
        }
    }

    private suspend fun executeViaTermux(
        cmd: String,
        timeoutMs: Long,
        onOutputLine: ((String) -> Unit)?
    ): CommandResult? {
        if (!hasTermuxPermission()) {
            val msg = "[Termux] Grant 'com.termux.permission.RUN_COMMAND' in Android App Permissions and enable 'allow-external-apps=true' in ~/.termux/termux.properties."
            onOutputLine?.invoke(msg)
            return CommandResult(126, msg, currentDir, "TERMUX_PERMISSION_REQUIRED")
        }

        return try {
            val resultIntent = Intent(context, TermuxResultService::class.java)
            val pendingFlags = PendingIntent.FLAG_ONE_SHOT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getService(
                context,
                (System.currentTimeMillis() and 0x7FFF).toInt(),
                resultIntent,
                pendingFlags
            )

            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", cmd))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", currentDir.absolutePath)
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
                putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }

            onOutputLine?.invoke("[Termux] Dispatched: $cmd")
            val result = withTimeoutOrNull(timeoutMs) {
                TermuxResultService.results.first()
            }
            if (result == null) {
                val msg = "[Termux] Timed out waiting for Termux RUN_COMMAND result. Ensure Termux 'allow-external-apps=true' is enabled."
                onOutputLine?.invoke(msg)
                CommandResult(124, msg, currentDir, "TERMUX")
            } else {
                val combined = buildString {
                    if (result.stdout.isNotBlank()) appendLine(result.stdout.trimEnd())
                    if (result.stderr.isNotBlank()) appendLine(result.stderr.trimEnd())
                    if (result.errMsg.isNotBlank()) appendLine(result.errMsg.trimEnd())
                }.trimEnd()
                combined.lines().forEach { if (it.isNotBlank()) onOutputLine?.invoke(it) }
                CommandResult(result.exitCode, combined, currentDir, "TERMUX")
            }
        } catch (e: Exception) {
            val msg = "[Termux] Integration error: ${e.message}"
            onOutputLine?.invoke(msg)
            null
        }
    }
}
