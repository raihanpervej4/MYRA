package com.raihanx.myra.devstudio.termux

import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import com.raihanx.myra.devstudio.terminal.TermuxResultService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

class TermuxBridgeManager(private val context: Context) {

    enum class ConnectionStatus(val label: String) {
        NOT_CONNECTED("Not Connected"),
        CONNECTING("Connecting"),
        CONNECTED("Connected"),
        ENVIRONMENT_NOT_READY("Environment Not Ready"),
        BUILD_RUNNING("Build Running"),
        CONNECTION_ERROR("Connection Error")
    }

    data class EnvironmentReport(
        val termuxInstalled: Boolean = false,
        val runCommandPermissionGranted: Boolean = false,
        val authVerified: Boolean = false,
        val javaInfo: String = "Not checked",
        val gradleInfo: String = "Not checked",
        val androidSdkPath: String = "Not checked",
        val installedPackagesSummary: String = "Not checked",
        val availableStorageMb: Long = 0L,
        val workspacePath: String = "~/MAYA_WORKSPACE",
        val lastError: String = ""
    ) {
        val isBuildEnvironmentReady: Boolean
            get() = termuxInstalled &&
                runCommandPermissionGranted &&
                authVerified &&
                !javaInfo.startsWith("Missing") &&
                !javaInfo.startsWith("Not ") &&
                !androidSdkPath.startsWith("Missing") &&
                !androidSdkPath.startsWith("Not ") &&
                availableStorageMb >= 500L
    }

    companion object {
        private const val PREF_NAME = "myra_termux_bridge_prefs"
        private const val KEY_CONNECTED = "termux_connected"
        private const val KEY_AUTH_TOKEN = "termux_auth_token"
        private const val KEY_WORKSPACE = "termux_workspace"
        private const val KEY_JAVA = "env_java"
        private const val KEY_GRADLE = "env_gradle"
        private const val KEY_SDK = "env_sdk"
        private const val KEY_PKGS = "env_pkgs"

        private val ALLOWED_COMMAND_PREFIXES = listOf(
            "./gradlew ",
            "gradle ",
            "flutter ",
            "java ",
            "javac ",
            "ls ",
            "find ",
            "chmod +x gradlew",
            "cp -r ",
            "mkdir -p "
        )

        fun isCommandAllowlisted(command: String): Boolean {
            val trimmed = command.trim()
            if (trimmed.contains(";") || trimmed.contains("&&") || trimmed.contains("||") ||
                trimmed.contains("`") || trimmed.contains("$(") || trimmed.contains("su ")
            ) {
                return false
            }
            return ALLOWED_COMMAND_PREFIXES.any { trimmed.startsWith(it) || trimmed == it.trim() }
        }

        fun redactSecrets(text: String): String {
            return text
                .replace(Regex("""AIza[0-9A-Za-z_-]{20,}"""), "[REDACTED_API_KEY]")
                .replace(Regex("""gh[opusr]_[0-9A-Za-z]{20,}"""), "[REDACTED_TOKEN]")
                .replace(Regex("""(?i)(storePassword|keyPassword|password)\s*[:=]\s*\S+"""), "$1=[REDACTED]")
        }
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(
        if (prefs.getBoolean(KEY_CONNECTED, false)) ConnectionStatus.CONNECTED else ConnectionStatus.NOT_CONNECTED
    )
    val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _environment = MutableStateFlow(loadSavedEnvironment())
    val environment: StateFlow<EnvironmentReport> = _environment.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)

    private fun loadSavedEnvironment(): EnvironmentReport {
        return EnvironmentReport(
            termuxInstalled = isTermuxInstalled(),
            runCommandPermissionGranted = hasRunCommandPermission(),
            authVerified = prefs.getBoolean(KEY_CONNECTED, false),
            javaInfo = prefs.getString(KEY_JAVA, "Not checked").orEmpty(),
            gradleInfo = prefs.getString(KEY_GRADLE, "Not checked").orEmpty(),
            androidSdkPath = prefs.getString(KEY_SDK, "Not checked").orEmpty(),
            installedPackagesSummary = prefs.getString(KEY_PKGS, "Not checked").orEmpty(),
            availableStorageMb = getAvailableStorageMb(),
            workspacePath = getConfiguredWorkspace()
        )
    }

    fun getOrCreateAuthToken(): String {
        val existing = prefs.getString(KEY_AUTH_TOKEN, null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_AUTH_TOKEN, token).apply()
        return token
    }

    fun getConfiguredWorkspace(): String {
        return prefs.getString(KEY_WORKSPACE, "~/MAYA_WORKSPACE")?.ifBlank { "~/MAYA_WORKSPACE" } ?: "~/MAYA_WORKSPACE"
    }

    fun setConfiguredWorkspace(path: String) {
        val clean = path.trim().ifBlank { "~/MAYA_WORKSPACE" }
        prefs.edit().putString(KEY_WORKSPACE, clean).apply()
        _environment.value = _environment.value.copy(workspacePath = clean)
    }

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

    fun hasRunCommandPermission(): Boolean {
        return context.checkSelfPermission("com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
    }

    fun getAvailableStorageMb(): Long {
        return try {
            val stat = StatFs(context.filesDir.absolutePath)
            (stat.availableBlocksLong * stat.blockSizeLong) / (1024L * 1024L)
        } catch (_: Exception) {
            0L
        }
    }

    fun generateSetupScript(): String {
        val token = getOrCreateAuthToken()
        return """
            mkdir -p ~/.termux ~/.myra_worker ~/MAYA_WORKSPACE/projects ~/MAYA_WORKSPACE/apks && \
            grep -q 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties && \
            printf '%s\n' '$token' > ~/.myra_worker/auth.token && chmod 600 ~/.myra_worker/auth.token && \
            cat <<'EOF' > ~/.myra_worker/myra_worker.sh
            #!/data/data/com.termux/files/usr/bin/sh
            set -e
            TOKEN_FILE="${'$'}HOME/.myra_worker/auth.token"
            EXPECTED="${'$'}(cat "${'$'}TOKEN_FILE" 2>/dev/null || true)"
            if [ "${'$'}1" != "${'$'}EXPECTED" ] || [ -z "${'$'}EXPECTED" ]; then
              echo "MYRA_AUTH_ERROR"
              exit 401
            fi
            shift
            exec "${'$'}@"
            EOF
            chmod +x ~/.myra_worker/myra_worker.sh && \
            termux-reload-settings 2>/dev/null || true && \
            echo "MYRA Termux Worker initialized!"
        """.trimIndent()
    }

    fun copySetupScriptToClipboard(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("MYRA Termux Setup", generateSetupScript()))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openTermuxApp(): Boolean {
        return try {
            val launch = context.packageManager.getLaunchIntentForPackage("com.termux")?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return false
            context.startActivity(launch)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun connectAndTestEnvironment(): EnvironmentReport = withContext(Dispatchers.IO) {
        _status.value = ConnectionStatus.CONNECTING
        val installed = isTermuxInstalled()
        val permOk = hasRunCommandPermission()
        val storageMb = getAvailableStorageMb()

        if (!installed) {
            val report = EnvironmentReport(
                termuxInstalled = false,
                runCommandPermissionGranted = false,
                availableStorageMb = storageMb,
                workspacePath = getConfiguredWorkspace(),
                lastError = "Termux (com.termux) is not installed on this device."
            )
            prefs.edit().putBoolean(KEY_CONNECTED, false).apply()
            _environment.value = report
            _status.value = ConnectionStatus.NOT_CONNECTED
            return@withContext report
        }

        if (!permOk) {
            val report = EnvironmentReport(
                termuxInstalled = true,
                runCommandPermissionGranted = false,
                availableStorageMb = storageMb,
                workspacePath = getConfiguredWorkspace(),
                lastError = "Grant 'Run commands in Termux environment' permission to MYRA."
            )
            prefs.edit().putBoolean(KEY_CONNECTED, false).apply()
            _environment.value = report
            _status.value = ConnectionStatus.CONNECTION_ERROR
            return@withContext report
        }

        val token = getOrCreateAuthToken()
        val probeCmd = buildString {
            append("STORED=$(cat \"\$HOME/.myra_worker/auth.token\" 2>/dev/null || true); ")
            append("if [ \"\$STORED\" = \"$token\" ]; then echo \"MYRA_PING_OK:$token\"; else echo \"MYRA_PING_UNAUTH\"; fi; ")
            append("echo \"JAVA:\$(java -version 2>&1 | head -n1 || echo Missing)\"; ")
            append("echo \"GRADLE:\$(gradle --version 2>/dev/null | grep -m1 '^Gradle ' || echo WrapperOnly)\"; ")
            append("echo \"SDK:\${ANDROID_HOME:-\${ANDROID_SDK_ROOT:-Missing}}\"; ")
            append("echo \"PKGS:\$(pkg list-installed 2>/dev/null | wc -l | tr -d ' ' || echo 0)\"")
        }

        val probeResult = dispatchRawTermuxCommand(probeCmd, "/data/data/com.termux/files/home", timeoutMs = 15_000L)
        if (probeResult == null || !probeResult.stdout.contains("MYRA_PING_OK:$token")) {
            val unauth = probeResult?.stdout?.contains("MYRA_PING_UNAUTH") == true
            val err = if (unauth) {
                "Termux responded, but worker auth token was not initialized yet. Tap 'Copy Setup Script', paste in Termux, then tap Test Connection."
            } else {
                probeResult?.errMsg?.ifBlank { probeResult.stderr }.orEmpty()
                    .ifBlank { "No authenticated response from Termux. Ensure Termux 'allow-external-apps=true' is enabled and setup script was run." }
            }
            val report = EnvironmentReport(
                termuxInstalled = true,
                runCommandPermissionGranted = true,
                authVerified = false,
                availableStorageMb = storageMb,
                workspacePath = getConfiguredWorkspace(),
                lastError = err
            )
            prefs.edit().putBoolean(KEY_CONNECTED, false).apply()
            _environment.value = report
            _status.value = ConnectionStatus.CONNECTION_ERROR
            return@withContext report
        }

        val lines = probeResult.stdout.lines()
        val javaVal = lines.firstOrNull { it.startsWith("JAVA:") }?.removePrefix("JAVA:")?.trim().orEmpty().ifBlank { "Missing" }
        val gradleVal = lines.firstOrNull { it.startsWith("GRADLE:") }?.removePrefix("GRADLE:")?.trim().orEmpty().ifBlank { "WrapperOnly" }
        val sdkVal = lines.firstOrNull { it.startsWith("SDK:") }?.removePrefix("SDK:")?.trim().orEmpty().ifBlank { "Missing" }
        val pkgVal = lines.firstOrNull { it.startsWith("PKGS:") }?.removePrefix("PKGS:")?.trim().orEmpty().ifBlank { "0" }

        val report = EnvironmentReport(
            termuxInstalled = true,
            runCommandPermissionGranted = true,
            authVerified = true,
            javaInfo = javaVal,
            gradleInfo = gradleVal,
            androidSdkPath = sdkVal,
            installedPackagesSummary = "$pkgVal Termux packages installed",
            availableStorageMb = storageMb,
            workspacePath = getConfiguredWorkspace(),
            lastError = ""
        )

        prefs.edit()
            .putBoolean(KEY_CONNECTED, true)
            .putString(KEY_JAVA, javaVal)
            .putString(KEY_GRADLE, gradleVal)
            .putString(KEY_SDK, sdkVal)
            .putString(KEY_PKGS, report.installedPackagesSummary)
            .apply()

        _environment.value = report
        _status.value = if (report.isBuildEnvironmentReady) {
            ConnectionStatus.CONNECTED
        } else {
            ConnectionStatus.ENVIRONMENT_NOT_READY
        }
        return@withContext report
    }

    fun disconnect() {
        prefs.edit().putBoolean(KEY_CONNECTED, false).apply()
        _status.value = ConnectionStatus.NOT_CONNECTED
        _environment.value = _environment.value.copy(authVerified = false)
    }

    fun requestCancelBuild() {
        cancelRequested.set(true)
    }

    fun isCommandAllowlisted(command: String): Boolean = Companion.isCommandAllowlisted(command)

    suspend fun executeAllowlistedBuildCommand(
        workingDir: File,
        command: String,
        timeoutMs: Long = 600_000L
    ): TermuxResultService.TermuxExecResult? = withContext(Dispatchers.IO) {
        if (!isCommandAllowlisted(command)) {
            return@withContext TermuxResultService.TermuxExecResult(
                exitCode = 403,
                stdout = "",
                stderr = "Blocked non-allowlisted build command: $command",
                errMsg = "Security policy rejected command"
            )
        }
        if (!isTermuxInstalled() || !hasRunCommandPermission()) {
            return@withContext TermuxResultService.TermuxExecResult(
                exitCode = 126,
                stdout = "",
                stderr = "Termux is not installed or RUN_COMMAND permission is not granted.",
                errMsg = "Termux permission missing"
            )
        }
        cancelRequested.set(false)
        _status.value = ConnectionStatus.BUILD_RUNNING
        try {
            val result = dispatchRawTermuxCommand(command, workDir = workingDir.absolutePath, timeoutMs = timeoutMs)
            if (cancelRequested.get()) {
                TermuxResultService.TermuxExecResult(130, "", "Build cancelled by user.", "Cancelled")
            } else {
                result
            }
        } finally {
            _status.value = if (_environment.value.isBuildEnvironmentReady) {
                ConnectionStatus.CONNECTED
            } else if (_environment.value.authVerified) {
                ConnectionStatus.ENVIRONMENT_NOT_READY
            } else {
                ConnectionStatus.NOT_CONNECTED
            }
        }
    }

    /**
     * Stages an already validated local project directory to Termux over 127.0.0.1 loopback HTTP,
     * executes strictly allowlisted build commands in Termux's workspace, and streams the built APK back.
     */
    suspend fun executeProjectBuildThroughBridge(
        taskId: String,
        validatedProjectDir: File,
        executionSubdir: String,
        commands: List<String>,
        requestedVariant: String,
        destApkFile: File,
        timeoutMs: Long = 900_000L
    ): TermuxResultService.TermuxExecResult = withContext(Dispatchers.IO) {
        for (cmd in commands) {
            if (!isCommandAllowlisted(cmd)) {
                return@withContext TermuxResultService.TermuxExecResult(
                    403, "", "Blocked non-allowlisted command: $cmd", "Security policy rejected command"
                )
            }
        }
        if (!isTermuxInstalled() || !hasRunCommandPermission()) {
            return@withContext TermuxResultService.TermuxExecResult(
                126, "", "Termux not installed or RUN_COMMAND permission missing.", "Termux unavailable"
            )
        }

        val workerToken = getOrCreateAuthToken()
        val sessionBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val sessionToken = sessionBytes.joinToString("") { "%02x".format(it) }
        val safeTask = taskId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val safeSub = executionSubdir.replace(Regex("[^a-zA-Z0-9_./-]"), "").trim('/')

        cancelRequested.set(false)
        _status.value = ConnectionStatus.BUILD_RUNNING

        val bridge = LocalLoopbackBridge(sessionToken, validatedProjectDir, destApkFile)
        try {
            val port = bridge.start()
            val workRoot = "\$HOME/MAYA_WORKSPACE/projects/$safeTask"
            val execDir = if (safeSub.isNotBlank()) "$workRoot/$safeSub" else workRoot

            val buildScript = buildString {
                append("set -e; ")
                append("rm -rf \"$workRoot\" && mkdir -p \"$workRoot\"; ")
                append("curl -fsS -H \"Authorization: Bearer $sessionToken\" \"http://127.0.0.1:$port/project.zip\" -o \"$workRoot/_src.zip\"; ")
                append("(unzip -oq \"$workRoot/_src.zip\" -d \"$workRoot\" || python3 -m zipfile -e \"$workRoot/_src.zip\" \"$workRoot\"); ")
                append("rm -f \"$workRoot/_src.zip\"; ")
                append("cd \"$execDir\"; ")
                commands.forEach { cmd ->
                    append("$cmd; ")
                }
                append("APK_FILE=$(find \"$workRoot\" -type f -name '*.apk' -path \"*/$requestedVariant/*\" | head -n1); ")
                append("if [ -z \"\$APK_FILE\" ]; then APK_FILE=$(find \"$workRoot\" -type f -name '*.apk' | head -n1); fi; ")
                append("if [ -z \"\$APK_FILE\" ] || [ ! -s \"\$APK_FILE\" ]; then echo 'NO_APK_GENERATED' >&2; exit 2; fi; ")
                append("curl -fsS -X POST -H \"Authorization: Bearer $sessionToken\" -H \"Content-Type: application/octet-stream\" --data-binary \"@\$APK_FILE\" \"http://127.0.0.1:$port/upload-apk\"; ")
                append("echo \"APK_UPLOADED:\$(basename \"\$APK_FILE\")\"")
            }

            // Route through the authenticated myra_worker.sh gate in Termux
            val wrapped = "\"\$HOME/.myra_worker/myra_worker.sh\" \"$workerToken\" sh -c ${shellQuote(buildScript)}"
            val rawResult = dispatchRawTermuxCommand(wrapped, "/data/data/com.termux/files/home", timeoutMs)
                ?: return@withContext TermuxResultService.TermuxExecResult(124, "", "Termux build timed out.", "Timed out")

            if (cancelRequested.get()) {
                TermuxResultService.TermuxExecResult(130, rawResult.stdout, "Build cancelled by user.", "Cancelled")
            } else {
                rawResult.copy(
                    stdout = redactSecrets(rawResult.stdout).replace(sessionToken, "[SESSION]").replace(workerToken, "[TOKEN]"),
                    stderr = redactSecrets(rawResult.stderr).replace(sessionToken, "[SESSION]").replace(workerToken, "[TOKEN]")
                )
            }
        } finally {
            bridge.close()
            _status.value = if (_environment.value.isBuildEnvironmentReady) {
                ConnectionStatus.CONNECTED
            } else if (_environment.value.authVerified) {
                ConnectionStatus.ENVIRONMENT_NOT_READY
            } else {
                ConnectionStatus.NOT_CONNECTED
            }
        }
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    fun redactSecrets(text: String): String = Companion.redactSecrets(text)

    private suspend fun dispatchRawTermuxCommand(
        cmd: String,
        workDir: String,
        timeoutMs: Long
    ): TermuxResultService.TermuxExecResult? {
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
                putExtra("com.termux.RUN_COMMAND_WORKDIR", workDir)
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
                putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }

            withTimeoutOrNull(timeoutMs) {
                TermuxResultService.results.first()
            }
        } catch (e: Exception) {
            TermuxResultService.TermuxExecResult(-1, "", "", e.message ?: "Termux bridge error")
        }
    }
}
