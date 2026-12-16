package com.raihanx.myra.devstudio.voice

import android.content.Intent
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.devstudio.termux.TermuxConnectorActivity
import com.raihanx.myra.devstudio.ui.DeveloperStudioActivity
import com.raihanx.myra.devstudio.ui.WebsitePreviewActivity
import com.raihanx.myra.devstudio.webforge.WebsiteForgeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Connects MYRA's voice command pipeline directly to MYRA Developer Studio
 * and broadcasts live development progress for the Studio Dashboard.
 */
object DevStudioVoiceRouter {

    data class LiveDevMonitorState(
        val projectName: String = "No active project",
        val currentTask: String = "Idle",
        val statusMessage: String = "Ready for voice or editor commands",
        val isBusy: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _monitor = MutableStateFlow(LiveDevMonitorState())
    val monitor: StateFlow<LiveDevMonitorState> = _monitor.asStateFlow()

    fun handleOpenStudio(): String {
        val ctx = JarvisApp.instance
        ctx.startActivity(Intent(ctx, DeveloperStudioActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return "Opening MYRA Developer Studio."
    }

    fun handleCreateAndroidApp(prompt: String): String {
        val app = JarvisApp.instance
        _monitor.value = LiveDevMonitorState("New Android App", "Planning & Scaffolding", "Generating project...", true)
        scope.launch {
            val res = app.androidProjectGenerator.createOrUpdateAndroidProject(prompt) { step ->
                _monitor.value = LiveDevMonitorState(resName(prompt), "Coding Android App", step, true)
            }
            _monitor.value = LiveDevMonitorState(res.project.name, "Generated", res.summary, false)
        }
        return "Creating your Android application in MYRA Developer Studio. You can watch live progress in the studio."
    }

    fun handleCreateWebsite(prompt: String): String {
        val app = JarvisApp.instance
        _monitor.value = LiveDevMonitorState("New Website", "Website Forge", "Planning & generating site...", true)
        scope.launch {
            val res = app.websiteForgeEngine.createWebsite(prompt) { step ->
                _monitor.value = LiveDevMonitorState("Website Forge", "Generating Website", step, true)
            }
            _monitor.value = LiveDevMonitorState(res.project.name, "Website Ready", res.summary, false)
            app.chatRepository.addTurn(
                prompt,
                "${res.summary}\nPages & assets written: ${res.filesWritten.size}. Audit notes: ${res.auditIssues.size}."
            )
        }
        return "Creating your responsive website in MYRA Website Forge."
    }

    fun handleEditProject(instruction: String): String {
        val app = JarvisApp.instance
        scope.launch {
            val active = app.devProjectRepository.getActiveProject()
            if (active == null) {
                _monitor.value = LiveDevMonitorState("None", "No Active Project", "Create or open a project first.", false)
                return@launch
            }
            _monitor.value = LiveDevMonitorState(active.name, "Editing Project", instruction, true)
            if (active.projectType == "WEBSITE") {
                val res = app.websiteForgeEngine.editExistingWebsite(active, instruction) { step ->
                    _monitor.value = LiveDevMonitorState(active.name, "Website Forge Edit", step, true)
                }
                _monitor.value = LiveDevMonitorState(res.project.name, "Updated Website", res.summary, false)
                app.chatRepository.addTurn(instruction, res.summary)
            } else {
                val res = app.androidProjectGenerator.createOrUpdateAndroidProject(instruction, active)
                _monitor.value = LiveDevMonitorState(res.project.name, "Updated Android App", res.summary, false)
            }
        }
        return "Updating your active project cleanly while preserving existing structure."
    }

    fun handleBuildApk(): String {
        val app = JarvisApp.instance
        scope.launch {
            val active = app.devProjectRepository.getActiveProject()
            if (active == null || active.projectType != "ANDROID") {
                _monitor.value = LiveDevMonitorState("None", "Build Cancelled", "Select or create an Android project first.", false)
                return@launch
            }
            _monitor.value = LiveDevMonitorState(active.name, "Building Debug APK", "Running Gradle...", true)
            val result = app.gradleApkBuilder.buildApk(active, releaseBuild = false, autoRepair = true) { line ->
                _monitor.value = LiveDevMonitorState(active.name, "Gradle Build", line.take(120), true)
            }
            _monitor.value = if (result.success) {
                LiveDevMonitorState(active.name, "APK Ready", result.apkFile?.name ?: "Build succeeded", false)
            } else {
                LiveDevMonitorState(active.name, "Build Stopped", result.environmentMissingReason ?: "See build console", false)
            }
        }
        return "Starting Gradle APK build in MYRA Developer Studio."
    }

    fun handleFixBuildError(): String {
        return handleBuildApk()
    }

    fun handleShowApk(): String {
        val ctx = JarvisApp.instance
        ctx.startActivity(Intent(ctx, DeveloperStudioActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(DeveloperStudioActivity.EXTRA_INITIAL_TAB, DeveloperStudioActivity.TAB_APKS)
        })
        return "Opening APK Manager in MYRA Developer Studio."
    }

    fun handleOpenProject(hint: String): String {
        val app = JarvisApp.instance
        scope.launch {
            val proj = app.devProjectRepository.findProjectForResume(hint)
            if (proj != null) {
                _monitor.value = LiveDevMonitorState(proj.name, "Project Resumed", proj.lastWorkingSummary, false)
            }
        }
        app.startActivity(Intent(app, DeveloperStudioActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return "Resuming your previous project in MYRA Developer Studio."
    }

    private fun resName(prompt: String): String = prompt.take(28)

    // --- Termux Autonomous Developer Engine Handlers ---

    fun handleConnectTermux(): String {
        val app = JarvisApp.instance
        app.startActivity(Intent(app, TermuxConnectorActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        scope.launch {
            app.termuxBridgeManager.connectAndTestEnvironment()
        }
        return "Opening Termux Connector and checking the authenticated Termux bridge."
    }

    fun handleCheckTermuxEnvironment(): String {
        val app = JarvisApp.instance
        scope.launch {
            val report = app.termuxBridgeManager.connectAndTestEnvironment()
            val summary = buildString {
                appendLine("Termux Environment Report:")
                appendLine("• Installed: ${if (report.termuxInstalled) "Yes" else "No"}")
                appendLine("• Bridge Auth: ${if (report.authVerified) "Verified" else "Not verified"}")
                appendLine("• Java: ${report.javaInfo}")
                appendLine("• Gradle: ${report.gradleInfo}")
                appendLine("• Android SDK: ${report.androidSdkPath}")
                appendLine("• Storage free: ${report.availableStorageMb} MB")
                if (report.lastError.isNotBlank()) appendLine("• Note: ${report.lastError}")
            }.trim()
            app.chatRepository.addTurn("Check build environment", summary)
        }
        return "Checking Termux Java, Gradle, Android SDK, and free storage now."
    }

    fun handleBuildApkFromZip(releaseBuild: Boolean): String {
        val app = JarvisApp.instance
        scope.launch {
            val pending = app.termuxBuildOrchestrator.getPendingApprovalTask()
            val latest = pending ?: app.termuxBuildOrchestrator.getLatestBuildTask()
            if (latest == null) {
                app.chatRepository.addTurn(
                    "",
                    "Attach or share a project ZIP file first using the paperclip button in Chat, then ask me to build the APK."
                )
            } else {
                app.termuxBuildOrchestrator.approveAndRunBuild(latest.taskId, overrideRelease = releaseBuild)
            }
        }
        return if (releaseBuild) {
            "Preparing release APK build workflow from your uploaded ZIP project."
        } else {
            "Checking your uploaded ZIP project and starting the approved Termux APK build workflow."
        }
    }

    fun handleApproveTermuxBuild(): String {
        val app = JarvisApp.instance
        scope.launch {
            val pending = app.termuxBuildOrchestrator.getPendingApprovalTask()
            if (pending == null) {
                app.chatRepository.addTurn("", "There is no pending Termux build plan waiting for approval.")
            } else {
                app.termuxBuildOrchestrator.approveAndRunBuild(pending.taskId)
            }
        }
        return "Approval received. Starting the Termux build now."
    }

    fun handleShowTermuxBuildErrors(): String {
        val app = JarvisApp.instance
        scope.launch {
            val latest = app.termuxBuildOrchestrator.getLatestBuildTask()
            val msg = when {
                latest == null -> "No Termux build records found yet."
                !latest.errorSummary.isNullOrBlank() ->
                    "Last build (${latest.projectName}) failed:\n${latest.errorSummary}\n\nLog tail:\n${latest.buildLogs.takeLast(1200)}"
                latest.status == "SUCCEEDED" ->
                    "Your last build (${latest.projectName}) succeeded cleanly with no errors."
                else ->
                    "Current build status for ${latest.projectName}: ${latest.status} (${latest.currentStage})."
            }
            app.chatRepository.addTurn("Show build errors", msg)
        }
        return "Checking your latest Termux build error logs."
    }

    fun handleRetryTermuxBuild(): String {
        JarvisApp.instance.termuxBuildOrchestrator.retryLatestBuild()
        return "Retrying your latest Termux APK build."
    }

    fun handleCancelTermuxBuild(): String {
        JarvisApp.instance.termuxBuildOrchestrator.cancelActiveBuild()
        return "Cancelling the active Termux build."
    }

    // --- MYRA Website Forge Voice Handlers ---

    fun handleOpenWebsiteForge(): String {
        val ctx = JarvisApp.instance
        ctx.startActivity(Intent(ctx, WebsiteForgeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return "Opening MYRA Website Forge."
    }

    fun handlePreviewWebsite(): String {
        val app = JarvisApp.instance
        scope.launch {
            val site = app.devProjectRepository.getActiveProject()?.takeIf { it.projectType == "WEBSITE" }
                ?: app.websiteForgeEngine.listWebsiteProjects().firstOrNull()
            if (site == null) {
                app.chatRepository.addTurn("Preview website", "No saved website project found yet. Ask MYRA to create one first.")
                return@launch
            }
            app.startActivity(Intent(app, WebsitePreviewActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(WebsitePreviewActivity.EXTRA_ENTRY_HTML, java.io.File(site.rootPath, "index.html").absolutePath)
                putExtra(WebsitePreviewActivity.EXTRA_TITLE, site.name)
            })
        }
        return "Opening interactive Live Website Preview."
    }

    fun handlePublishWebsite(): String {
        val ctx = JarvisApp.instance
        ctx.startActivity(Intent(ctx, WebsiteForgeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(WebsiteForgeActivity.EXTRA_INITIAL_TAB, WebsiteForgeActivity.TAB_PUBLISHED)
        })
        return "Opening Website Forge Publish panel. Select Netlify, Vercel, or GitHub Pages and confirm deployment."
    }

    fun handleExportWebsite(): String {
        val app = JarvisApp.instance
        scope.launch {
            val site = app.devProjectRepository.getActiveProject()?.takeIf { it.projectType == "WEBSITE" }
                ?: app.websiteForgeEngine.listWebsiteProjects().firstOrNull()
            if (site == null) {
                app.chatRepository.addTurn("Export website", "No website project found to export.")
                return@launch
            }
            val zip = app.websiteForgeEngine.exportProjectZip(site)
            app.chatRepository.addTurn("Export website", "Exported ${site.name} ZIP (${zip.length() / 1024} KB) to:\n${zip.absolutePath}")
        }
        return "Exporting your active website project as a ZIP archive."
    }
}
