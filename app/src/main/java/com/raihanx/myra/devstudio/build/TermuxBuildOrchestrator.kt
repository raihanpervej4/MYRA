package com.raihanx.myra.devstudio.build

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.raihanx.myra.data.repository.ChatRepository
import com.raihanx.myra.devstudio.analyzer.BuildPlanner
import com.raihanx.myra.devstudio.analyzer.ProjectInspector
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.termux.TermuxBridgeManager
import com.raihanx.myra.devstudio.zip.ZipProjectReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat
import java.util.UUID

/**
 * Orchestrates the MAYA Autonomous Termux Developer Engine pipeline:
 * ZIP intake -> safe extraction -> project detection -> build plan approval ->
 * authenticated Termux build execution -> real stage updates -> error diagnosis ->
 * APK validation & chat attachment delivery.
 *
 * Created by Raihan Sir.
 */
class TermuxBuildOrchestrator(
    private val context: Context,
    private val termuxBridge: TermuxBridgeManager,
    private val zipReceiver: ZipProjectReceiver,
    private val devProjectRepository: DevProjectRepository,
    private val buildTaskDao: BuildTaskDao,
    private val chatRepository: ChatRepository
) {
    data class ValidatedApk(
        val file: File,
        val fileName: String,
        val sizeBytes: Long,
        val formattedSize: String,
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val hasSignatureBlock: Boolean,
        val buildVariant: String
    )

    data class BuildLiveState(
        val taskId: String? = null,
        val projectName: String = "",
        val stage: String = "Idle",
        val isRunning: Boolean = false,
        val awaitingApproval: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    private val _liveState = MutableStateFlow(BuildLiveState())
    val liveState: StateFlow<BuildLiveState> = _liveState.asStateFlow()

    private var activeBuildJob: Job? = null

    init {
        scope.launch {
            buildTaskDao.markInterruptedBuilds()
        }
    }

    fun observeBuildHistory(): Flow<List<BuildTaskEntity>> = buildTaskDao.observeRecentTasks()

    suspend fun getRecentBuilds(): List<BuildTaskEntity> = withContext(Dispatchers.IO) {
        buildTaskDao.getRecentTasks()
    }

    suspend fun getPendingApprovalTask(): BuildTaskEntity? = withContext(Dispatchers.IO) {
        buildTaskDao.getActiveTask()?.takeIf { it.status == "PENDING_APPROVAL" }
    }

    suspend fun getLatestBuildTask(): BuildTaskEntity? = withContext(Dispatchers.IO) {
        buildTaskDao.getRecentTasks(1).firstOrNull()
    }

    suspend fun getLatestGeneratedApkFile(): File? = withContext(Dispatchers.IO) {
        val task = buildTaskDao.getLatestSucceededBuild()
        val path = task?.apkOutputPath
        if (!path.isNullOrBlank()) {
            val f = File(path)
            if (f.exists() && f.length() > 0L) return@withContext f
        }
        null
    }

    /**
     * Step 1: Receive uploaded/shared ZIP project, safely extract it, inspect structure,
     * generate a build plan, and post an explicit approval card in chat.
     */
    fun receiveZipFromUri(
        uri: Uri,
        userMessage: String? = null,
        releaseBuild: Boolean = false
    ) {
        val displayZipName = resolveUriFileName(uri) ?: "uploaded_project.zip"
        chatRepository.addCustomTurn(
            userText = userMessage?.takeIf { it.isNotBlank() } ?: "Uploaded ZIP: $displayZipName",
            jarvisText = "Project received ($displayZipName).\nAnalyzing project structure..."
        )

        scope.launch {
            val extraction = zipReceiver.extractFromUri(uri)
            when (extraction) {
                is ZipProjectReceiver.ExtractionResult.Failed -> {
                    val securityNote = if (extraction.isZipSlipBlocked) {
                        "\nSecurity check blocked suspicious path traversal inside the archive."
                    } else ""
                    chatRepository.addCustomTurn(
                        userText = "",
                        jarvisText = "Unable to prepare ZIP project: ${extraction.reason}$securityNote"
                    )
                }

                is ZipProjectReceiver.ExtractionResult.Success -> {
                    val projectDir = extraction.projectDir
                    val inspected = ProjectInspector.inspect(projectDir)

                    // Probe Termux environment if installed & permitted so BuildPlan has live values
                    val env = if (termuxBridge.status.value == TermuxBridgeManager.ConnectionStatus.CONNECTED ||
                        (termuxBridge.isTermuxInstalled() && termuxBridge.hasRunCommandPermission())
                    ) {
                        termuxBridge.connectAndTestEnvironment()
                    } else {
                        termuxBridge.environment.value
                    }

                    val plan = BuildPlanner.createPlan(
                        project = inspected,
                        env = env,
                        releaseBuild = releaseBuild,
                        trustedProject = false
                    )

                    val taskId = "build_${UUID.randomUUID().toString().take(8)}"
                    val status = if (plan.canProceed) "PENDING_APPROVAL" else "FAILED"
                    val task = BuildTaskEntity(
                        taskId = taskId,
                        projectName = inspected.projectName,
                        projectPath = projectDir.absolutePath,
                        projectType = inspected.projectType.displayName,
                        packageName = inspected.applicationId,
                        buildType = if (releaseBuild) "release" else "debug",
                        status = status,
                        currentStage = if (plan.canProceed) "Awaiting user approval" else plan.blockerReason,
                        startTimeMs = System.currentTimeMillis(),
                        completionTimeMs = if (plan.canProceed) null else System.currentTimeMillis(),
                        errorSummary = if (plan.canProceed) null else plan.blockerReason,
                        commandListJson = gson.toJson(plan.commands),
                        zipSha256 = extraction.zipSha256
                    )
                    buildTaskDao.upsertTask(task)

                    val dupNotice = if (extraction.isDuplicateOfExisting != null) {
                        "Existing copy detected in ${extraction.isDuplicateOfExisting.name} (reused safely without overwriting).\n\n"
                    } else {
                        "Project extraction completed (${extraction.extractedFileCount} files in ${projectDir.name}).\n\n"
                    }

                    _liveState.value = BuildLiveState(
                        taskId = taskId,
                        projectName = inspected.projectName,
                        stage = task.currentStage,
                        isRunning = false,
                        awaitingApproval = plan.canProceed
                    )

                    chatRepository.addCustomTurn(
                        userText = "",
                        jarvisText = dupNotice + plan.formatForChat(env),
                        actionType = if (plan.canProceed) "TERMUX_BUILD_PLAN" else null,
                        taskId = taskId,
                        buildProjectName = inspected.projectName,
                        apkBuildVariant = plan.buildVariant
                    )
                }
            }
        }
    }

    /**
     * Step 2: Execute an approved build task using real allowlisted Termux commands.
     */
    fun approveAndRunBuild(taskId: String? = null, overrideRelease: Boolean? = null) {
        if (activeBuildJob?.isActive == true) {
            chatRepository.addTurn("", "A Termux build is already running (${_liveState.value.projectName}). Wait for completion or cancel it first.")
            return
        }

        activeBuildJob = scope.launch {
            val targetTask = (if (!taskId.isNullOrBlank()) buildTaskDao.getById(taskId) else null)
                ?: buildTaskDao.getActiveTask()
                ?: buildTaskDao.getRecentTasks(1).firstOrNull()

            if (targetTask == null) {
                chatRepository.addTurn("", "No extracted ZIP build task found. Attach a project ZIP first.")
                return@launch
            }

            val projectDir = File(targetTask.projectPath)
            if (!projectDir.exists() || !projectDir.isDirectory) {
                buildTaskDao.updateStatus(targetTask.taskId, "FAILED", "Project directory missing", System.currentTimeMillis(), "Workspace folder missing: ${projectDir.absolutePath}")
                chatRepository.addTurn("", "Project folder no longer exists at ${projectDir.name}.")
                return@launch
            }

            val inspected = ProjectInspector.inspect(projectDir)
            val useRelease = overrideRelease ?: (targetTask.buildType == "release")
            val env = termuxBridge.connectAndTestEnvironment()
            val plan = BuildPlanner.createPlan(
                project = inspected,
                env = env,
                releaseBuild = useRelease,
                trustedProject = true
            )

            if (!plan.canProceed) {
                buildTaskDao.updateStatus(targetTask.taskId, "FAILED", plan.blockerReason, System.currentTimeMillis(), plan.blockerReason)
                chatRepository.addTurn("", "Cannot start ${plan.buildVariant} build for ${targetTask.projectName}:\n${plan.blockerReason}")
                return@launch
            }

            updateStage(targetTask, "RUNNING", "Checking Java and Gradle...", awaitingApproval = false)
            chatRepository.addTurn("", "Starting ${plan.buildVariant} APK build for ${targetTask.projectName} through Termux...")

            val subDir = if (inspected.projectType == ProjectInspector.ProjectType.REACT_NATIVE_ANDROID &&
                File(projectDir, "android").exists()
            ) "android" else ""

            val cleanName = targetTask.projectName.lowercase().replace(Regex("[^a-z0-9._-]"), "_").ifBlank { "app" }
            val stagedDestApk = File(
                devProjectRepository.getApkOutputDir(),
                "${cleanName}_${plan.buildVariant.lowercase()}_${System.currentTimeMillis() / 1000}.apk"
            )

            updateStage(targetTask, "RUNNING", "Resolving dependencies & running ${plan.buildVariant} build in Termux...", awaitingApproval = false)
            chatRepository.addTurn("", "Resolving dependencies & running ${plan.buildVariant} build via authenticated Termux bridge...")

            val execResult = termuxBridge.executeProjectBuildThroughBridge(
                taskId = targetTask.taskId,
                validatedProjectDir = projectDir,
                executionSubdir = subDir,
                commands = plan.commands,
                requestedVariant = targetTask.buildType,
                destApkFile = stagedDestApk
            )

            val redactedOut = termuxBridge.redactSecrets(execResult.stdout)
            val redactedErr = termuxBridge.redactSecrets(execResult.stderr)
            val combinedLogs = buildString {
                plan.commands.forEach { appendLine("$ $it") }
                appendLine("(exit=${execResult.exitCode})")
                if (redactedOut.isNotBlank()) appendLine(redactedOut.takeLast(12_000))
                if (redactedErr.isNotBlank()) appendLine(redactedErr.takeLast(8_000))
            }

            if (execResult.exitCode == 130) {
                stagedDestApk.delete()
                buildTaskDao.upsertTask(
                    targetTask.copy(
                        status = "CANCELLED",
                        currentStage = "Build cancelled by user",
                        completionTimeMs = System.currentTimeMillis(),
                        buildLogs = combinedLogs.takeLast(24_000)
                    )
                )
                _liveState.value = BuildLiveState(targetTask.taskId, targetTask.projectName, "Cancelled", false, false)
                chatRepository.addTurn("", "Build cancelled for ${targetTask.projectName}.")
                return@launch
            }

            if (execResult.exitCode != 0) {
                stagedDestApk.delete()
                val diag = BuildErrorAnalyzer.analyze(redactedErr + "\n" + redactedOut)
                val summary = "${diag.category.title}: ${diag.headline}\nCause: ${diag.likelyCause}\nSuggested Fix: ${diag.suggestedFix}"
                finishWithFailure(targetTask, summary, combinedLogs)
                return@launch
            }

            updateStage(targetTask, "RUNNING", "Build completed. Validating transferred APK...", awaitingApproval = false)
            chatRepository.addTurn("", "Build completed in Termux. Validating transferred APK...")

            val validated = validateApkFile(stagedDestApk, targetTask.buildType)
            if (validated == null) {
                stagedDestApk.delete()
                finishWithFailure(
                    targetTask,
                    "Termux finished with exit 0, but the transferred APK was missing, empty, or failed Android package archive verification.",
                    combinedLogs
                )
                return@launch
            }

            val savedApk = stagedDestApk
            buildTaskDao.upsertTask(
                targetTask.copy(
                    status = "SUCCEEDED",
                    packageName = validated.packageName,
                    currentStage = "APK ready (${savedApk.name})",
                    completionTimeMs = System.currentTimeMillis(),
                    errorSummary = null,
                    apkOutputPath = savedApk.absolutePath,
                    apkSizeBytes = validated.sizeBytes,
                    buildLogs = combinedLogs.takeLast(24_000)
                )
            )
            _liveState.value = BuildLiveState(targetTask.taskId, targetTask.projectName, "Completed", false, false)

            val summaryText = buildString {
                appendLine("Your APK has been successfully built!")
                appendLine()
                appendLine("Project: ${targetTask.projectName}")
                appendLine("APK file: ${savedApk.name}")
                appendLine("File size: ${validated.formattedSize}")
                appendLine("Build variant: ${validated.buildVariant}")
                appendLine("Package name: ${validated.packageName}")
                appendLine("Version: ${validated.versionName} (${validated.versionCode})")
                appendLine("Signing check: ${if (validated.hasSignatureBlock) "Signing info present" else "Unsigned / verify signing"}")
            }.trim()

            chatRepository.addCustomTurn(
                userText = "",
                jarvisText = summaryText,
                actionType = "TERMUX_APK_READY",
                taskId = targetTask.taskId,
                apkPath = savedApk.absolutePath,
                apkFileName = savedApk.name,
                apkPackageName = validated.packageName,
                apkBuildVariant = validated.buildVariant,
                apkSizeLabel = validated.formattedSize,
                buildProjectName = targetTask.projectName
            )
        }
    }

    fun cancelActiveBuild() {
        termuxBridge.requestCancelBuild()
        activeBuildJob?.cancel()
        scope.launch {
            val active = buildTaskDao.getActiveTask()
            if (active != null && active.status == "RUNNING") {
                buildTaskDao.updateStatus(active.taskId, "CANCELLED", "Cancelled by user", System.currentTimeMillis(), "Cancelled")
            }
            _liveState.value = _liveState.value.copy(isRunning = false, awaitingApproval = false, stage = "Cancelled")
            chatRepository.addTurn("", "Termux build cancellation requested.")
        }
    }

    fun retryLatestBuild(releaseBuild: Boolean? = null) {
        scope.launch {
            val latest = buildTaskDao.getRecentTasks(1).firstOrNull()
            if (latest == null) {
                chatRepository.addTurn("", "No previous build task found to retry.")
                return@launch
            }
            if (latest.retryCount >= 3 && latest.status == "FAILED") {
                chatRepository.addTurn(
                    "",
                    "Automatic retry limit reached (3 attempts). Review the error diagnosis first:\n${latest.errorSummary ?: "Unknown error"}"
                )
                return@launch
            }
            val incremented = latest.copy(
                retryCount = latest.retryCount + 1,
                buildType = if (releaseBuild == true) "release" else if (releaseBuild == false) "debug" else latest.buildType,
                status = "PENDING_APPROVAL",
                currentStage = "Retry requested",
                completionTimeMs = null
            )
            buildTaskDao.upsertTask(incremented)
            approveAndRunBuild(incremented.taskId, releaseBuild)
        }
    }

    private suspend fun updateStage(
        task: BuildTaskEntity,
        status: String,
        stage: String,
        awaitingApproval: Boolean
    ) {
        buildTaskDao.updateStatus(task.taskId, status, stage, null, null)
        _liveState.value = BuildLiveState(
            taskId = task.taskId,
            projectName = task.projectName,
            stage = stage,
            isRunning = status == "RUNNING",
            awaitingApproval = awaitingApproval
        )
    }

    private suspend fun finishWithFailure(task: BuildTaskEntity, summary: String, logs: String) {
        buildTaskDao.upsertTask(
            task.copy(
                status = "FAILED",
                currentStage = "Build failed",
                completionTimeMs = System.currentTimeMillis(),
                errorSummary = summary,
                buildLogs = logs.takeLast(24_000)
            )
        )
        _liveState.value = BuildLiveState(task.taskId, task.projectName, "Failed", false, false)
        chatRepository.addTurn(
            "",
            "APK build failed for ${task.projectName}.\n\n$summary\n\nFix requires user confirmation before modifying project files or you can retry after adjusting your Termux environment."
        )
    }

    private fun validateApkFile(candidate: File, requestedVariant: String): ValidatedApk? {
        if (!candidate.exists() || !candidate.isFile || candidate.length() <= 0L) return null
        val info = readArchiveInfo(candidate.absolutePath) ?: return null
        val pkg = info.packageName?.takeIf { it.isNotBlank() } ?: return null
        val vName = info.versionName ?: "1.0"
        val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        val signed = hasAnySigningInfo(info)
        val variant = if (requestedVariant.equals("release", ignoreCase = true) ||
            candidate.name.contains("release", ignoreCase = true)
        ) "Release" else "Debug"
        return ValidatedApk(
            file = candidate,
            fileName = candidate.name,
            sizeBytes = candidate.length(),
            formattedSize = formatSize(candidate.length()),
            packageName = pkg,
            versionName = vName,
            versionCode = vCode,
            hasSignatureBlock = signed,
            buildVariant = variant
        )
    }

    private fun readArchiveInfo(apkPath: String): PackageInfo? {
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(
                    apkPath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun hasAnySigningInfo(info: PackageInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.isNotEmpty() == true ||
                info.signingInfo?.signingCertificateHistory?.isNotEmpty() == true
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.isNotEmpty() == true
        }
    }

    private fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) "${DecimalFormat("#.##").format(mb)} MB"
        else "${DecimalFormat("#.#").format(bytes / 1024.0)} KB"
    }

    private fun resolveUriFileName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            } ?: uri.lastPathSegment?.substringAfterLast('/')
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
