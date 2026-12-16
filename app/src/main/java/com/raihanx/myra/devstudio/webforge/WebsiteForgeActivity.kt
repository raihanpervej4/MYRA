package com.raihanx.myra.devstudio.webforge

import android.content.Intent
import android.os.Bundle
import android.view.View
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
import com.raihanx.myra.R
import com.raihanx.myra.databinding.ActivityWebsiteForgeBinding
import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.ui.WebsitePreviewActivity
import com.raihanx.myra.util.ThemeManager
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full 8-section Liquid Glass UI for MYRA WEBSITE FORGE.
 * Created by Raihan Sir.
 */
class WebsiteForgeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_TAB = "forge_initial_tab"
        const val EXTRA_PREFILL_PROMPT = "forge_prefill_prompt"
        const val TAB_CREATE = 0
        const val TAB_PROJECTS = 1
        const val TAB_TEMPLATES = 2
        const val TAB_EDITOR = 3
        const val TAB_PUBLISHED = 4
        const val TAB_EXPORT = 5
        const val TAB_SETTINGS = 6
    }

    private lateinit var binding: ActivityWebsiteForgeBinding
    private val forge by lazy { JarvisApp.instance.websiteForgeEngine }
    private val devRepo by lazy { JarvisApp.instance.devProjectRepository }

    private var activeProject: DevProjectEntity? = null
    private var lastExportedZip: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityWebsiteForgeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBackWebForge.setOnClickListener { finish() }

        setupSpinners()
        setupTabs()
        setupCreateSection()
        setupEditorSection()
        setupPublishSection()
        setupExportSection()
        setupSettingsSection()
        populateTemplatesSection()

        binding.btnForgeLivePreview.setOnClickListener { openLivePreview() }

        intent.getStringExtra(EXTRA_PREFILL_PROMPT)?.let {
            binding.etForgePrompt.setText(it)
        }
        val initialTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_CREATE)
        selectSection(initialTab)
        loadActiveAndProjects()
    }

    private fun setupSpinners() {
        val catNames = WebsiteCategory.values().map { it.displayName }
        binding.spinnerForgeCategory.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, catNames)

        val styleNames = WebsiteDesignStyle.values().map { it.displayName }
        binding.spinnerForgeStyle.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, styleNames)
    }

    private fun setupTabs() {
        binding.tabForgeCreate.setOnClickListener { selectSection(TAB_CREATE) }
        binding.tabForgeProjects.setOnClickListener { selectSection(TAB_PROJECTS) }
        binding.tabForgeTemplates.setOnClickListener { selectSection(TAB_TEMPLATES) }
        binding.tabForgeEditor.setOnClickListener { selectSection(TAB_EDITOR) }
        binding.tabForgePublished.setOnClickListener { selectSection(TAB_PUBLISHED) }
        binding.tabForgeExport.setOnClickListener { selectSection(TAB_EXPORT) }
        binding.tabForgeSettings.setOnClickListener { selectSection(TAB_SETTINGS) }
    }

    private fun selectSection(tab: Int) {
        val panels = listOf(
            binding.panelForgeCreate,
            binding.panelForgeProjects,
            binding.panelForgeTemplates,
            binding.panelForgeEditor,
            binding.panelForgePublished,
            binding.panelForgeExport,
            binding.panelForgeSettings
        )
        panels.forEachIndexed { idx, v -> v.visibility = if (idx == tab) View.VISIBLE else View.GONE }

        if (tab == TAB_PROJECTS) refreshProjectsList()
        if (tab == TAB_PUBLISHED) refreshDeploymentHistory()
    }

    private fun loadActiveAndProjects() {
        lifecycleScope.launch {
            val active = devRepo.getActiveProject()?.takeIf { it.projectType == "WEBSITE" }
                ?: forge.listWebsiteProjects().firstOrNull()
            setActiveProject(active)
            refreshProjectsList()
            refreshDeploymentHistory()
        }
    }

    private fun setActiveProject(project: DevProjectEntity?) {
        activeProject = project
        if (project == null) {
            binding.tvActiveSiteBanner.text = "AI Website Platform • Select or Create a Site"
        } else {
            binding.tvActiveSiteBanner.text = "Active: ${project.name} • ${project.frameworks}"
            lifecycleScope.launch { devRepo.saveProject(project) }
        }
    }

    private fun setupCreateSection() {
        binding.btnForgeAnalyzePlan.setOnClickListener {
            val prompt = binding.etForgePrompt.text?.toString()?.trim().orEmpty()
            if (prompt.isBlank()) {
                Toast.makeText(this, "Enter a website idea first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val cat = WebsiteCategory.values()[binding.spinnerForgeCategory.selectedItemPosition]
            val style = WebsiteDesignStyle.values()[binding.spinnerForgeStyle.selectedItemPosition]
            val plan = forge.analyzePlan(prompt, cat, style)
            val msg = buildString {
                appendLine("Category: ${plan.inferredCategory.displayName}")
                appendLine("Design Style: ${plan.inferredStyle.displayName}")
                appendLine("Pages: ${plan.suggestedPages.joinToString(", ")}")
                appendLine("Sections: ${plan.keySections.joinToString(", ")}")
                if (plan.clarificationNeeded != null) {
                    appendLine("\n${plan.clarificationNeeded}")
                }
            }.trim()
            MaterialAlertDialogBuilder(this)
                .setTitle("AI Website Plan")
                .setMessage(msg)
                .setPositiveButton("Build Now") { _, _ -> binding.btnForgeGenerateSite.performClick() }
                .setNegativeButton("Refine Prompt", null)
                .show()
        }

        binding.btnForgeGenerateSite.setOnClickListener {
            val prompt = binding.etForgePrompt.text?.toString()?.trim().orEmpty()
            if (prompt.isBlank()) {
                Toast.makeText(this, "Describe the website you want MYRA to build.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val siteName = binding.etForgeSiteName.text?.toString().orEmpty()
            val cat = WebsiteCategory.values()[binding.spinnerForgeCategory.selectedItemPosition]
            val style = WebsiteDesignStyle.values()[binding.spinnerForgeStyle.selectedItemPosition]

            binding.btnForgeGenerateSite.isEnabled = false
            binding.tvForgeProgressStatus.text = "Generating ${cat.displayName}..."
            lifecycleScope.launch {
                val res = forge.createWebsite(prompt, siteName, cat, style) { step ->
                    runOnUiThread { binding.tvForgeProgressStatus.text = step }
                }
                setActiveProject(res.project)
                binding.btnForgeGenerateSite.isEnabled = true
                binding.tvForgeProgressStatus.text = "${res.summary} (${res.filesWritten.size} files, ${res.auditIssues.size} audit notes)"
                refreshProjectsList()
                Toast.makeText(this@WebsiteForgeActivity, "Website '${res.project.name}' built!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupEditorSection() {
        binding.btnForgeApplyEdit.setOnClickListener {
            val proj = activeProject
            if (proj == null) {
                Toast.makeText(this, "Create or select a website project first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val instr = binding.etForgeEditInstruction.text?.toString()?.trim().orEmpty()
            if (instr.isBlank()) {
                Toast.makeText(this, "Enter edit instructions (e.g. 'Add a pricing section').", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            binding.btnForgeApplyEdit.isEnabled = false
            binding.tvForgeProgressStatus.text = "Editing ${proj.name}..."
            lifecycleScope.launch {
                val res = forge.editExistingWebsite(proj, instr) { step ->
                    runOnUiThread { binding.tvForgeProgressStatus.text = step }
                }
                setActiveProject(res.project)
                binding.etForgeEditInstruction.text?.clear()
                binding.btnForgeApplyEdit.isEnabled = true
                binding.tvForgeProgressStatus.text = res.summary
                val snaps = WebsiteVersionManager.listSnapshots(File(res.project.rootPath))
                binding.tvForgeEditorOutput.text = "${res.summary}\nSaved versions available for Undo: ${snaps.size}"
            }
        }

        binding.btnForgeUndoEdit.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val undone = WebsiteVersionManager.undoLastChange(File(proj.rootPath))
            if (undone != null) {
                binding.tvForgeProgressStatus.text = "Restored snapshot: ${undone.versionId} (${undone.note})"
                binding.tvForgeEditorOutput.text = "Undo succeeded → restored '${undone.note}'."
            } else {
                Toast.makeText(this, "No previous version snapshot to undo.", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnForgeRunAudit.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val issues = WebsiteAuditor.auditProject(File(proj.rootPath))
            binding.tvForgeEditorOutput.text = if (issues.isEmpty()) {
                "Static Audit: No broken links, missing viewport, or security warnings found."
            } else {
                issues.joinToString("\n") { "[${it.severity}] ${it.filePath}: ${it.message} → ${it.recommendation}" }
            }
        }

        binding.btnForgeAiFixAudit.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            binding.tvForgeProgressStatus.text = "Fixing detected code/SEO issues..."
            lifecycleScope.launch {
                val res = forge.fixAuditIssuesWithAi(proj)
                setActiveProject(res.project)
                binding.tvForgeProgressStatus.text = res.summary
                binding.tvForgeEditorOutput.text = "Post-fix remaining audit items: ${res.auditIssues.size}"
            }
        }
    }

    private fun populateTemplatesSection() {
        val templates = listOf(
            Triple("Business Startup", WebsiteCategory.BUSINESS, "Create a modern tech startup agency website with hero metrics, services, and contact form"),
            Triple("E-Commerce Store", WebsiteCategory.ECOMMERCE, "Build an online electronics and fashion e-commerce website with product cards and shopping cart"),
            Triple("Creator Portfolio", WebsiteCategory.PERSONAL, "Create a premium creator & YouTube portfolio website with project showcase and bio"),
            Triple("3D Gaming Esports", WebsiteCategory.GAMING, "Create a 3D animated cyberpunk esports gaming community website with tournament grid"),
            Triple("Creative Studio", WebsiteCategory.CREATIVE, "Build a luxury photography, animation, and music studio portfolio website"),
            Triple("Learning Platform", WebsiteCategory.EDUCATIONAL, "Create an online courses educational academy website with curriculum cards"),
            Triple("SaaS AI Dashboard", WebsiteCategory.ADVANCED, "Build a futuristic Liquid Glass SaaS AI analytics dashboard and landing page")
        )
        binding.panelForgeTemplates.removeAllViews()
        templates.forEach { (title, cat, prompt) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_myra_pill_card)
                setPadding(32, 24, 32, 24)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = 20
                layoutParams = lp
            }
            val tvTitle = TextView(this).apply {
                text = title
                textSize = 15.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val tvSub = TextView(this).apply {
                text = cat.subTypes
                textSize = 12f
            }
            val btn = MaterialButton(this).apply {
                text = "Create from Template"
                isAllCaps = false
                setOnClickListener {
                    selectSection(TAB_CREATE)
                    binding.etForgeSiteName.setText(title)
                    binding.etForgePrompt.setText(prompt)
                    binding.spinnerForgeCategory.setSelection(cat.ordinal)
                }
            }
            card.addView(tvTitle)
            card.addView(tvSub)
            card.addView(btn)
            binding.panelForgeTemplates.addView(card)
        }
    }

    private fun refreshProjectsList() {
        lifecycleScope.launch {
            val projects = forge.listWebsiteProjects()
            val container = binding.panelForgeProjects
            container.removeAllViews()
            if (projects.isEmpty()) {
                val empty = TextView(this@WebsiteForgeActivity).apply {
                    text = "No saved Website Forge projects yet. Create one in 'Create New'!"
                    setPadding(24, 32, 24, 32)
                }
                container.addView(empty)
                return@launch
            }
            projects.forEach { proj ->
                val card = LinearLayout(this@WebsiteForgeActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_myra_pill_card)
                    setPadding(30, 24, 30, 24)
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    lp.bottomMargin = 20
                    layoutParams = lp
                }
                val title = TextView(this@WebsiteForgeActivity).apply {
                    text = "${proj.name}${if (activeProject?.id == proj.id) " (Active)" else ""}"
                    textSize = 15.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                val meta = TextView(this@WebsiteForgeActivity).apply {
                    text = "${proj.frameworks}\n${proj.lastWorkingSummary}"
                    textSize = 12f
                }
                val row = LinearLayout(this@WebsiteForgeActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 14, 0, 0)
                }
                fun makeBtn(label: String, onClick: () -> Unit): MaterialButton = MaterialButton(this@WebsiteForgeActivity).apply {
                    text = label
                    isAllCaps = false
                    textSize = 11f
                    setOnClickListener { onClick() }
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 96)
                    lp.marginEnd = 10
                    layoutParams = lp
                }
                row.addView(makeBtn("Open") {
                    setActiveProject(proj)
                    selectSection(TAB_EDITOR)
                })
                row.addView(makeBtn("Preview") {
                    setActiveProject(proj)
                    openLivePreview()
                })
                row.addView(makeBtn("Duplicate") {
                    lifecycleScope.launch {
                        val copy = forge.duplicateProject(proj)
                        setActiveProject(copy)
                        refreshProjectsList()
                    }
                })
                row.addView(makeBtn("Rename") {
                    val input = EditText(this@WebsiteForgeActivity).apply { setText(proj.name) }
                    MaterialAlertDialogBuilder(this@WebsiteForgeActivity)
                        .setTitle("Rename Website Project")
                        .setView(input)
                        .setPositiveButton("Save") { _, _ ->
                            lifecycleScope.launch {
                                val updated = forge.renameProject(proj, input.text.toString())
                                if (activeProject?.id == updated.id) setActiveProject(updated)
                                refreshProjectsList()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                })
                row.addView(makeBtn("Delete") {
                    MaterialAlertDialogBuilder(this@WebsiteForgeActivity)
                        .setTitle("Confirm Delete")
                        .setMessage("Delete '${proj.name}' and all its source files?")
                        .setPositiveButton("Delete") { _, _ ->
                            lifecycleScope.launch {
                                forge.deleteProject(proj)
                                if (activeProject?.id == proj.id) setActiveProject(null)
                                refreshProjectsList()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                })

                card.addView(title)
                card.addView(meta)
                card.addView(row)
                container.addView(card)
            }
        }
    }

    private fun setupPublishSection() {
        binding.btnPublishNetlify.setOnClickListener { confirmAndPublish("Netlify") }
        binding.btnPublishVercel.setOnClickListener { confirmAndPublish("Vercel") }
        binding.btnPublishGitHub.setOnClickListener { confirmAndPublish("GitHub Pages") }
    }

    private fun confirmAndPublish(provider: String) {
        val proj = activeProject
        if (proj == null) {
            Toast.makeText(this, "Select a website project first.", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirm Website Publish")
            .setMessage("Deploy '${proj.name}' cleanly to $provider using your saved authorized credentials?")
            .setPositiveButton("Publish Now") { _, _ ->
                binding.tvForgeProgressStatus.text = "Deploying ${proj.name} to $provider..."
                lifecycleScope.launch {
                    val dir = File(proj.rootPath)
                    val res = when (provider) {
                        "Netlify" -> forge.publisher.publishToNetlify(proj.id, proj.name, dir)
                        "Vercel" -> forge.publisher.publishToVercel(proj.id, proj.name, dir)
                        else -> forge.publisher.publishToGitHubPages(proj.id, proj.name, dir)
                    }
                    when (res) {
                        is WebsitePublisher.PublishResult.Success -> {
                            binding.tvForgeProgressStatus.text = "Published live (${res.provider}): ${res.deployedUrl}"
                            refreshDeploymentHistory()
                            Toast.makeText(this@WebsiteForgeActivity, "Published: ${res.deployedUrl}", Toast.LENGTH_LONG).show()
                        }
                        is WebsitePublisher.PublishResult.MissingCredentials -> {
                            binding.tvForgeProgressStatus.text = res.message
                            selectSection(TAB_SETTINGS)
                            Toast.makeText(this@WebsiteForgeActivity, res.message, Toast.LENGTH_LONG).show()
                        }
                        is WebsitePublisher.PublishResult.Failed -> {
                            binding.tvForgeProgressStatus.text = "${res.provider} failed: ${res.reason}"
                            Toast.makeText(this@WebsiteForgeActivity, "Publish failed: ${res.reason}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshDeploymentHistory() {
        val records = forge.publisher.listDeploymentRecords()
        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        binding.tvPublishedHistory.text = if (records.isEmpty()) {
            "No verified live deployments yet. Connect a hosting provider in Settings and publish your active site."
        } else {
            records.joinToString("\n\n") { r ->
                "${r.projectName} • ${r.provider}\nURL: ${r.deployedUrl}\nDeployed: ${sdf.format(Date(r.deployedAt))}"
            }
        }
    }

    private fun setupExportSection() {
        binding.btnExportWebsiteZip.setOnClickListener {
            val proj = activeProject ?: run {
                Toast.makeText(this, "Select a website project first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val zip = forge.exportProjectZip(proj)
            lastExportedZip = zip
            binding.tvExportSummary.text = "Exported ZIP (${zip.length() / 1024} KB):\n${zip.absolutePath}"
            Toast.makeText(this, "Exported ${zip.name}", Toast.LENGTH_LONG).show()
        }

        binding.btnShareWebsiteZip.setOnClickListener {
            val proj = activeProject ?: return@setOnClickListener
            val zip = lastExportedZip?.takeIf { it.exists() } ?: forge.exportProjectZip(proj).also { lastExportedZip = it }
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", zip)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Share Website Source ZIP"))
        }
    }

    private fun setupSettingsSection() {
        binding.etSettingsGithubRepo.setText(forge.publisher.githubRepo)
        binding.etSettingsGithubToken.setText(forge.publisher.githubToken)
        binding.etSettingsNetlifyToken.setText(forge.publisher.netlifyToken)
        binding.etSettingsVercelToken.setText(forge.publisher.vercelToken)

        binding.btnSaveForgeSettings.setOnClickListener {
            forge.publisher.githubRepo = binding.etSettingsGithubRepo.text?.toString().orEmpty()
            forge.publisher.githubToken = binding.etSettingsGithubToken.text?.toString().orEmpty()
            forge.publisher.netlifyToken = binding.etSettingsNetlifyToken.text?.toString().orEmpty()
            forge.publisher.vercelToken = binding.etSettingsVercelToken.text?.toString().orEmpty()
            Toast.makeText(this, "Hosting credentials saved securely in private storage.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openLivePreview() {
        val proj = activeProject ?: run {
            Toast.makeText(this, "Create or select a website project first.", Toast.LENGTH_SHORT).show()
            return
        }
        val entry = File(proj.rootPath, "index.html")
        startActivity(
            Intent(this, WebsitePreviewActivity::class.java).apply {
                putExtra(WebsitePreviewActivity.EXTRA_ENTRY_HTML, entry.absolutePath)
                putExtra(WebsitePreviewActivity.EXTRA_TITLE, proj.name)
            }
        )
    }
}
