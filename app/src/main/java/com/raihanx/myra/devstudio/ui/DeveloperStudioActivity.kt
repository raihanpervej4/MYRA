package com.raihanx.myra.devstudio.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.databinding.ActivityDeveloperStudioBinding
import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import com.raihanx.myra.devstudio.voice.DevStudioVoiceRouter
import kotlinx.coroutines.launch
import java.io.File

class DeveloperStudioActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_TAB = "initial_tab"
        const val TAB_AI = 0
        const val TAB_EDITOR = 1
        const val TAB_TERMINAL = 2
        const val TAB_BUILD = 3
        const val TAB_APKS = 4
        const val TAB_HISTORY = 5
    }

    private lateinit var binding: ActivityDeveloperStudioBinding
    private val app by lazy { JarvisApp.instance }

    private var activeProject: DevProjectEntity? = null
    private var projectFiles: List<File> = emptyList()
    private var selectedFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDeveloperStudioBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        setupTabs()
        setupAiStudioControls()
        setupEditorControls()
        setupTerminalControls()
        setupBuildControls()
        observeMonitorAndProjects()

        val initialTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_AI)
        selectStudioTab(initialTab)
        refreshToolchainStatus()
    }

    private fun refreshToolchainStatus() {
        val termuxInstalled = app.terminalEngine.isTermuxInstalled()
        val hasPerm = termuxInstalled && app.terminalEngine.hasTermuxPermission()
        binding.tvToolchainBadge.text = when {
            hasPerm -> "TERMUX READY"
            termuxInstalled -> "GRANT TERMUX"
            else -> "LOCAL SHELL"
        }
        binding.tvToolchainBadge.setTextColor(
            Color.parseColor(if (hasPerm) "#10B981" else if (termuxInstalled) "#F59E0B" else "#38BDF8")
        )
    }

    private fun setupTabs() {
        binding.tabStudioAi.setOnClickListener { selectStudioTab(TAB_AI) }
        binding.tabStudioEditor.setOnClickListener { selectStudioTab(TAB_EDITOR) }
        binding.tabStudioTerminal.setOnClickListener { selectStudioTab(TAB_TERMINAL) }
        binding.tabStudioBuild.setOnClickListener { selectStudioTab(TAB_BUILD) }
        binding.tabStudioApks.setOnClickListener { selectStudioTab(TAB_APKS) }
        binding.tabStudioHistory.setOnClickListener { selectStudioTab(TAB_HISTORY) }
    }

    private fun selectStudioTab(tab: Int) {
        val panels = listOf(
            binding.panelAiStudio,
            binding.panelEditor,
            binding.panelTerminal,
            binding.panelBuild,
            binding.panelApks,
            binding.panelHistory
        )
        panels.forEachIndexed { idx, v ->
            v.visibility = if (idx == tab) View.VISIBLE else View.GONE
        }
        if (tab == TAB_EDITOR) loadProjectFilesIntoSpinner()
        if (tab == TAB_APKS) renderApkList()
        if (tab == TAB_HISTORY) renderProjectHistory()
        if (tab == TAB_TERMINAL) {
            binding.tvTerminalCwd.text = "cwd: ${app.terminalEngine.getWorkingDirectory().absolutePath}"
        }
    }

    private fun observeMonitorAndProjects() {
        lifecycleScope.launch {
            activeProject = app.devProjectRepository.getActiveProject()
            updateActiveProjectHeader()
            loadProjectFilesIntoSpinner()
        }
        lifecycleScope.launch {
            DevStudioVoiceRouter.monitor.collect { mon ->
                binding.tvMonitorTask.text = "${mon.projectName} • ${mon.currentTask}"
                binding.tvMonitorDetail.text = mon.statusMessage
            }
        }
        lifecycleScope.launch {
            app.devProjectRepository.observeProjects().collect { list ->
                if (activeProject == null && list.isNotEmpty()) {
                    activeProject = list.first()
                    updateActiveProjectHeader()
                }
                renderProjectHistory(list)
            }
        }
    }

    private fun updateActiveProjectHeader() {
        val p = activeProject
        if (p == null) {
            binding.tvStudioProjectMeta.text = "No active project • Ready"
        } else {
            binding.tvStudioProjectMeta.text = "${p.name} (${p.projectType}) • ${p.lastBuildStatus}"
            app.terminalEngine.setWorkingDirectory(File(p.rootPath))
        }
    }

    private fun setupAiStudioControls() {
        binding.btnCreateAndroidApp.setOnClickListener {
            val prompt = binding.etAiPrompt.text?.toString()?.trim().orEmpty()
            if (prompt.isBlank()) {
                Toast.makeText(this, "Describe the Android app to create", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setButtonsEnabled(false)
            binding.tvAiPlanOutput.text = "Planning Android application...\n"
            lifecycleScope.launch {
                val res = app.androidProjectGenerator.createOrUpdateAndroidProject(prompt) { step ->
                    runOnUiThread { binding.tvAiPlanOutput.append("• $step\n") }
                }
                activeProject = res.project
                updateActiveProjectHeader()
                binding.tvAiPlanOutput.append("\nSummary: ${res.summary}\nFiles (${res.generatedFiles.size}):\n")
                res.generatedFiles.forEach { binding.tvAiPlanOutput.append("  - ${it.name}\n") }
                setButtonsEnabled(true)
                loadProjectFilesIntoSpinner()
            }
        }

        binding.btnCreateWebsite.setOnClickListener {
            val prompt = binding.etAiPrompt.text?.toString()?.trim().orEmpty()
            if (prompt.isBlank()) {
                Toast.makeText(this, "Describe the website to build", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setButtonsEnabled(false)
            binding.tvAiPlanOutput.text = "Designing responsive website...\n"
            lifecycleScope.launch {
                val res = app.websiteBuilderEngine.createOrUpdateWebsite(prompt) { step ->
                    runOnUiThread { binding.tvAiPlanOutput.append("• $step\n") }
                }
                activeProject = res.project
                updateActiveProjectHeader()
                binding.tvAiPlanOutput.append("\nSummary: ${res.summary}\nEntry: ${res.entryHtml.absolutePath}\n")
                setButtonsEnabled(true)
                loadProjectFilesIntoSpinner()
            }
        }

        binding.btnAiEditActive.setOnClickListener {
            val prompt = binding.etAiPrompt.text?.toString()?.trim().orEmpty()
            val current = activeProject
            if (current == null || prompt.isBlank()) {
                Toast.makeText(this, "Select a project and enter your modification instruction", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setButtonsEnabled(false)
            binding.tvAiPlanOutput.text = "Updating '${current.name}'...\n"
            lifecycleScope.launch {
                if (current.projectType == "WEBSITE") {
                    val res = app.websiteBuilderEngine.createOrUpdateWebsite(prompt, current) { s ->
                        runOnUiThread { binding.tvAiPlanOutput.append("• $s\n") }
                    }
                    activeProject = res.project
                    binding.tvAiPlanOutput.append("\nUpdated: ${res.summary}\n")
                } else {
                    val res = app.androidProjectGenerator.createOrUpdateAndroidProject(prompt, current) { s ->
                        runOnUiThread { binding.tvAiPlanOutput.append("• $s\n") }
                    }
                    activeProject = res.project
                    binding.tvAiPlanOutput.append("\nUpdated: ${res.summary}\n")
                }
                updateActiveProjectHeader()
                setButtonsEnabled(true)
                loadProjectFilesIntoSpinner()
            }
        }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        binding.btnCreateAndroidApp.isEnabled = enabled
        binding.btnCreateWebsite.isEnabled = enabled
        binding.btnAiEditActive.isEnabled = enabled
    }

    private fun setupEditorControls() {
        binding.spinnerProjectFiles.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val f = projectFiles.getOrNull(position) ?: return
                selectedFile = f
                binding.etCodeEditor.setText(runCatching { f.readText() }.getOrDefault(""))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        binding.btnSaveCodeFile.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val target = selectedFile ?: return@setOnClickListener
            val projDir = File(proj.rootPath)
            app.backupManager.backupFile(projDir, target)
            target.writeText(binding.etCodeEditor.text.toString())
            Toast.makeText(this, "Saved ${target.name} (backup created)", Toast.LENGTH_SHORT).show()
        }

        binding.btnRestoreBackup.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val target = selectedFile ?: return@setOnClickListener
            val projDir = File(proj.rootPath)
            val rel = target.relativeTo(projDir).path
            if (app.backupManager.restoreLatestBackup(projDir, rel)) {
                binding.etCodeEditor.setText(target.readText())
                Toast.makeText(this, "Restored latest backup for ${target.name}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "No backup snapshot found for ${target.name}", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnNewFile.setOnClickListener {
            val proj = activeProject ?: run {
                Toast.makeText(this, "Create or open a project first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val input = EditText(this).apply { hint = "e.g. app/src/main/java/Helper.kt or script.py" }
            MaterialAlertDialogBuilder(this)
                .setTitle("Create New Project File")
                .setView(input)
                .setPositiveButton("Create") { _, _ ->
                    val rel = input.text.toString().trim()
                    val safe = WorkspaceGuard.resolveSafeFile(File(proj.rootPath), rel)
                    if (safe != null) {
                        safe.parentFile?.mkdirs()
                        if (!safe.exists()) safe.writeText("// Created in MYRA Developer Studio\n")
                        loadProjectFilesIntoSpinner()
                    } else {
                        Toast.makeText(this, "Invalid file path inside project", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun loadProjectFilesIntoSpinner() {
        val proj = activeProject ?: return
        val dir = File(proj.rootPath)
        if (!dir.exists()) return
        projectFiles = dir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".myra_backups") && !it.path.contains("/build/") }
            .sortedBy { it.relativeTo(dir).path }
            .toList()
        val names = projectFiles.map { it.relativeTo(dir).path }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        binding.spinnerProjectFiles.adapter = adapter
    }

    private fun setupTerminalControls() {
        binding.btnRunTerminal.setOnClickListener { runTerminalCommand() }
        binding.etTerminalInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                runTerminalCommand()
                true
            } else false
        }
        binding.btnCancelTerminal.setOnClickListener {
            app.terminalEngine.cancelRunningCommand()
            binding.tvTerminalOutput.append("\n[Process cancelled by user]\n")
        }
    }

    private fun runTerminalCommand() {
        val cmd = binding.etTerminalInput.text?.toString()?.trim().orEmpty()
        if (cmd.isBlank()) return
        if (WorkspaceGuard.requiresUserConfirmation(cmd)) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Confirm Shell Command")
                .setMessage("Potentially destructive command detected:\n\n$cmd\n\nExecute inside workspace?")
                .setPositiveButton("Execute") { _, _ -> executeTerminalNow(cmd) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        executeTerminalNow(cmd)
    }

    private fun executeTerminalNow(cmd: String) {
        binding.etTerminalInput.text?.clear()
        binding.tvTerminalOutput.append("\n$ $cmd\n")
        lifecycleScope.launch {
            val res = app.terminalEngine.execute(cmd) { line ->
                runOnUiThread {
                    binding.tvTerminalOutput.append("$line\n")
                    binding.scrollTerminal.post { binding.scrollTerminal.fullScroll(View.FOCUS_DOWN) }
                }
            }
            binding.tvTerminalCwd.text = "cwd: ${res.workingDirectory.absolutePath}"
            binding.tvTerminalOutput.append("[exit ${res.exitCode} via ${res.executedVia}]\n")
        }
    }

    private fun setupBuildControls() {
        binding.btnBuildDebugApk.setOnClickListener { triggerApkBuild(release = false) }
        binding.btnBuildReleaseApk.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Release APK Signing")
                .setMessage("Release builds use your Gradle signing configuration (JARVIS_RELEASE_STORE_FILE / environment properties). Keystore passwords are never exposed in logs or project files.\n\nProceed with assembleRelease?")
                .setPositiveButton("Build Release") { _, _ -> triggerApkBuild(release = true) }
                .setNegativeButton("Cancel", null)
                .show()
        }

        binding.btnPreviewWebsite.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val indexHtml = File(proj.rootPath, "index.html")
            if (!indexHtml.exists()) {
                Toast.makeText(this, "No index.html found in active project", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startActivity(Intent(this, WebsitePreviewActivity::class.java).apply {
                putExtra(WebsitePreviewActivity.EXTRA_ENTRY_HTML, indexHtml.absolutePath)
                putExtra(WebsitePreviewActivity.EXTRA_TITLE, proj.name)
            })
        }

        binding.btnExportWebsiteZip.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            lifecycleScope.launch {
                val zipFile = app.websiteBuilderEngine.exportWebsiteZip(proj)
                val uri = FileProvider.getUriForFile(this@DeveloperStudioActivity, "${packageName}.fileprovider", zipFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "Export Website ZIP (${zipFile.name})"))
            }
        }
    }

    private fun triggerApkBuild(release: Boolean) {
        val proj = activeProject
        if (proj == null || proj.projectType != "ANDROID") {
            Toast.makeText(this, "Select or create an Android project first", Toast.LENGTH_SHORT).show()
            return
        }
        binding.tvBuildConsole.text = "Starting ${if (release) "Release" else "Debug"} APK build for ${proj.name}...\n"
        lifecycleScope.launch {
            val res = app.gradleApkBuilder.buildApk(proj, releaseBuild = release, autoRepair = true) { line ->
                runOnUiThread {
                    binding.tvBuildConsole.append("$line\n")
                    binding.scrollBuildLog.post { binding.scrollBuildLog.fullScroll(View.FOCUS_DOWN) }
                }
            }
            activeProject = app.devProjectRepository.getActiveProject()
            updateActiveProjectHeader()
            if (res.success && res.apkFile != null) {
                binding.tvBuildConsole.append("\n[SUCCESS] APK ready: ${res.apkFile.absolutePath}\n")
                renderApkList()
            } else {
                binding.tvBuildConsole.append("\n[BUILD STOPPED] ${res.environmentMissingReason ?: "Check errors above."}\n")
            }
        }
    }

    private fun renderApkList() {
        val container = binding.listApksContainer
        container.removeAllViews()
        val apks = app.apkManagerEngine.listGeneratedApks()
        if (apks.isEmpty()) {
            container.addView(makeEmptyText("No APKs generated yet. Build an Android project in Build & Preview."))
            return
        }
        for (item in apks) {
            val card = makeDarkCard()
            card.addView(makeText(item.appName, 15f, "#FFFFFF", true))
            card.addView(makeText("${item.packageName} • v${item.versionName} (${item.versionCode})", 12f, "#F472B6", false))
            val kb = item.sizeBytes / 1024
            card.addView(makeText("${kb} KB • Built ${item.builtDate}", 11.5f, "#94A3B8", false))

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }
            row.addView(MaterialButton(this).apply {
                text = "Install"
                setOnClickListener {
                    val (_, msg) = app.apkManagerEngine.installApk(item.file)
                    Toast.makeText(this@DeveloperStudioActivity, msg, Toast.LENGTH_LONG).show()
                }
            })
            row.addView(MaterialButton(this).apply {
                text = "Export"
                setOnClickListener {
                    val (_, msg) = app.apkManagerEngine.exportApk(item.file)
                    Toast.makeText(this@DeveloperStudioActivity, msg, Toast.LENGTH_SHORT).show()
                }
            })
            row.addView(MaterialButton(this).apply {
                text = "Delete"
                setBackgroundColor(Color.parseColor("#991B1B"))
                setOnClickListener {
                    MaterialAlertDialogBuilder(this@DeveloperStudioActivity)
                        .setTitle("Delete APK?")
                        .setMessage("Delete ${item.file.name}?")
                        .setPositiveButton("Delete") { _, _ ->
                            app.apkManagerEngine.deleteApk(item.file)
                            renderApkList()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            })
            card.addView(row)
            container.addView(card)
        }
    }

    private fun renderProjectHistory(cached: List<DevProjectEntity>? = null) {
        lifecycleScope.launch {
            val list = cached ?: app.devProjectRepository.getAllProjects()
            val container = binding.listProjectsContainer
            container.removeAllViews()
            if (list.isEmpty()) {
                container.addView(makeEmptyText("No saved projects yet. Create an Android app or website in AI Studio."))
                return@launch
            }
            for (proj in list) {
                val card = makeDarkCard()
                card.addView(makeText("${proj.name} [${proj.projectType}]", 15f, "#FFFFFF", true))
                card.addView(makeText("${proj.languages} • Status: ${proj.lastBuildStatus}", 12f, "#38BDF8", false))
                if (proj.lastWorkingSummary.isNotBlank()) {
                    card.addView(makeText(proj.lastWorkingSummary, 11.5f, "#94A3B8", false))
                }
                card.addView(MaterialButton(this@DeveloperStudioActivity).apply {
                    text = "Open / Continue Project"
                    setOnClickListener {
                        lifecycleScope.launch {
                            app.devProjectRepository.setActiveProject(proj.id)
                            activeProject = proj
                            updateActiveProjectHeader()
                            selectStudioTab(TAB_EDITOR)
                        }
                    }
                })
                container.addView(card)
            }
        }
    }

    private fun makeDarkCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#131930"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#33EC4899"))
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
    }

    private fun makeText(txt: String, sp: Float, hex: String, bold: Boolean): TextView {
        return TextView(this).apply {
            text = txt
            textSize = sp
            setTextColor(Color.parseColor(hex))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(2))
        }
    }

    private fun makeEmptyText(txt: String): TextView {
        return TextView(this).apply {
            text = txt
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(12), dp(24), dp(12), dp(12))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
