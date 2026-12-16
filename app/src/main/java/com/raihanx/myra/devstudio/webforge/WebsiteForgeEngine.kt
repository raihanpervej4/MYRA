package com.raihanx.myra.devstudio.webforge

import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.engine.AutonomousCodingEngine
import com.raihanx.myra.devstudio.engine.WebsiteBuilderEngine
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Core generation, continuous incremental editing, planning, template scaffolding,
 * and project management engine for MYRA WEBSITE FORGE.
 *
 * Reuses existing AutonomousCodingEngine (Gemini API), WebsiteBuilderEngine,
 * DevProjectRepository (Room persistence), and WebsiteVersionManager.
 * Created by Raihan Sir.
 */
class WebsiteForgeEngine(
    private val repository: DevProjectRepository,
    private val codingEngine: AutonomousCodingEngine,
    private val baseWebsiteEngine: WebsiteBuilderEngine,
    val publisher: WebsitePublisher
) {
    data class ForgeResult(
        val project: DevProjectEntity,
        val entryHtml: File,
        val filesWritten: List<File>,
        val usedGeminiAi: Boolean,
        val summary: String,
        val auditIssues: List<WebsiteAuditIssue>
    )

    data class WebsitePlan(
        val inferredCategory: WebsiteCategory,
        val inferredStyle: WebsiteDesignStyle,
        val suggestedPages: List<String>,
        val keySections: List<String>,
        val clarificationNeeded: String?
    )

    fun analyzePlan(
        idea: String,
        selectedCategory: WebsiteCategory? = null,
        selectedStyle: WebsiteDesignStyle? = null
    ): WebsitePlan {
        val lower = idea.lowercase()
        val category = selectedCategory ?: when {
            lower.contains("ecommerce") || lower.contains("e-commerce") || lower.contains("shop") || lower.contains("store") -> WebsiteCategory.ECOMMERCE
            lower.contains("game") || lower.contains("gaming") || lower.contains("esport") -> WebsiteCategory.GAMING
            lower.contains("portfolio") || lower.contains("resume") || lower.contains("creator") || lower.contains("youtube") -> WebsiteCategory.PERSONAL
            lower.contains("photo") || lower.contains("art") || lower.contains("music") || lower.contains("animation") || lower.contains("creative") -> WebsiteCategory.CREATIVE
            lower.contains("school") || lower.contains("course") || lower.contains("learn") || lower.contains("edu") -> WebsiteCategory.EDUCATIONAL
            lower.contains("saas") || lower.contains("dashboard") || lower.contains("admin") || lower.contains("ai tool") || lower.contains("web app") -> WebsiteCategory.ADVANCED
            lower.contains("business") || lower.contains("startup") || lower.contains("agency") || lower.contains("company") -> WebsiteCategory.BUSINESS
            else -> WebsiteCategory.CUSTOM
        }

        val style = selectedStyle ?: when {
            lower.contains("cyberpunk") -> WebsiteDesignStyle.CYBERPUNK
            lower.contains("apple") -> WebsiteDesignStyle.APPLE_INSPIRED
            lower.contains("liquid glass") -> WebsiteDesignStyle.LIQUID_GLASS
            lower.contains("glass") -> WebsiteDesignStyle.GLASSMORPHISM
            lower.contains("luxury") || lower.contains("gold") -> WebsiteDesignStyle.LUXURY_DESIGN
            lower.contains("3d") || lower.contains("webgl") || lower.contains("three") -> WebsiteDesignStyle.THREE_D_INTERACTIVE
            lower.contains("light") -> WebsiteDesignStyle.MODERN_LIGHT
            lower.contains("minimal") -> WebsiteDesignStyle.PREMIUM_MINIMALIST
            lower.contains("futuristic") -> WebsiteDesignStyle.FUTURISTIC_UI
            else -> WebsiteDesignStyle.LIQUID_GLASS
        }

        val pages = when (category) {
            WebsiteCategory.ECOMMERCE -> listOf("index.html", "products.html", "about.html", "contact.html")
            WebsiteCategory.EDUCATIONAL -> listOf("index.html", "courses.html", "about.html", "contact.html")
            WebsiteCategory.ADVANCED -> listOf("index.html", "dashboard.html", "about.html", "contact.html")
            else -> listOf("index.html", "about.html", "contact.html")
        }

        val sections = listOf("Responsive Header & Nav", "Animated Hero", "${category.displayName} Showcase", "Interactive Controls", "Footer & SEO Metadata")
        val clarification = if (idea.trim().split(Regex("\\s+")).size <= 2) {
            "Tip: You can add brand name, key sections, or preferred colors (e.g., 'Nexus Esports gaming site with tournament schedule & dark neon theme')."
        } else null

        return WebsitePlan(category, style, pages, sections, clarification)
    }

    suspend fun createWebsite(
        prompt: String,
        customName: String = "",
        category: WebsiteCategory? = null,
        style: WebsiteDesignStyle? = null,
        onProgress: ((String) -> Unit)? = null
    ): ForgeResult = withContext(Dispatchers.IO) {
        val plan = analyzePlan(prompt, category, style)
        val siteName = customName.trim().ifBlank { deriveSiteTitle(prompt, plan.inferredCategory) }
        val slug = WorkspaceGuard.sanitizeProjectFolderName(siteName).lowercase()
        var projectDir = File(repository.getWorkspaceRoot(), "forge_$slug")
        if (projectDir.exists()) {
            projectDir = File(repository.getWorkspaceRoot(), "forge_${slug}_${System.currentTimeMillis() % 10000}")
        }
        projectDir.mkdirs()

        onProgress?.invoke("Scaffolding ${plan.inferredCategory.displayName} (${plan.inferredStyle.displayName})...")
        val scaffolded = scaffoldStructuredWebsite(projectDir, siteName, prompt, plan)
        val written = scaffolded.toMutableList()

        onProgress?.invoke("Generating custom sections & interactive JS with Gemini AI...")
        val preview = readProjectPreview(projectDir)
        val aiPrompt = """
            Build a complete, responsive, multi-page ${plan.inferredCategory.displayName} titled "$siteName".
            Visual Style: ${plan.inferredStyle.displayName} (${plan.inferredStyle.cssTokenHint}).
            User Request: $prompt
            Requirements:
            - Include working responsive navigation across ${plan.suggestedPages.joinToString(", ")}.
            - Include proper <meta name="viewport">, SEO <meta name="description">, accessible alt attributes, and semantic HTML5.
            - Use css/style.css and js/app.js cleanly with smooth scroll reveal animations, interactive forms/buttons, and Three.js r128 WebGL 3D background if appropriate.
            - Never include private API keys or eval().
        """.trimIndent()

        val aiRes = codingEngine.generateProjectChanges(
            projectDir = projectDir,
            projectType = "WEBSITE",
            userInstruction = aiPrompt,
            existingFilesPreview = preview
        )

        var usedGemini = false
        if (aiRes.success && aiRes.files.isNotEmpty()) {
            val safeFiles = aiRes.files.map { gf ->
                gf.copy(content = sanitizeGeneratedCode(gf.content))
            }
            written.addAll(codingEngine.applyGeneratedFilesSafely(projectDir, safeFiles))
            usedGemini = true
        }

        // Write project documentation README
        val readmeFile = File(projectDir, "README.md")
        readmeFile.writeText(buildProjectDocumentation(siteName, plan, prompt))
        written.add(readmeFile)

        WebsiteVersionManager.createSnapshot(projectDir, "Initial build: $siteName")

        val entryHtml = File(projectDir, "index.html")
        val summary = if (usedGemini) {
            aiRes.summary.ifBlank { "Created ${plan.inferredCategory.displayName} '$siteName' using Gemini AI." }
        } else {
            "Created responsive multi-page ${plan.inferredCategory.displayName} '$siteName' (${plan.inferredStyle.displayName}). Configure Gemini API key in Settings for AI-custom content."
        }

        val entity = DevProjectEntity(
            id = UUID.randomUUID().toString(),
            name = siteName,
            projectType = "WEBSITE",
            rootPath = projectDir.absolutePath,
            languages = "HTML5, CSS3, JavaScript",
            frameworks = "${plan.inferredCategory.displayName} • ${plan.inferredStyle.displayName}",
            dependenciesSummary = "Three.js r128, Responsive CSS Grid",
            lastBuildStatus = "SUCCESS",
            completedFeatures = "${plan.inferredCategory.displayName} • ${plan.inferredStyle.displayName}",
            pendingTasks = "Preview, edit, or publish",
            lastWorkingSummary = summary
        )
        repository.saveProject(entity)

        val audit = WebsiteAuditor.auditProject(projectDir)
        ForgeResult(entity, entryHtml, written.distinctBy { it.absolutePath }, usedGemini, summary, audit)
    }

    suspend fun editExistingWebsite(
        project: DevProjectEntity,
        editInstruction: String,
        onProgress: ((String) -> Unit)? = null
    ): ForgeResult = withContext(Dispatchers.IO) {
        val projectDir = File(project.rootPath).apply { mkdirs() }
        onProgress?.invoke("Saving version snapshot before editing...")
        WebsiteVersionManager.createSnapshot(projectDir, "Before: ${editInstruction.take(50)}")

        onProgress?.invoke("Analyzing existing structure & applying targeted AI edits...")
        val preview = readProjectPreview(projectDir, maxChars = 6500)
        val incrementalPrompt = """
            CONTINUOUS INCREMENTAL WEBSITE EDIT:
            Edit ONLY the necessary sections/files to satisfy: "$editInstruction".
            CRITICAL RULES:
            - Preserve existing pages, header links, footer, and existing sections unless explicitly asked to remove them.
            - Maintain mobile responsiveness, <meta name="viewport">, and clean CSS/JS separation.
            - Return ONLY the modified or newly added files.
        """.trimIndent()

        val aiRes = codingEngine.generateProjectChanges(
            projectDir = projectDir,
            projectType = "WEBSITE",
            userInstruction = incrementalPrompt,
            existingFilesPreview = preview
        )

        val written = mutableListOf<File>()
        var usedGemini = false
        if (aiRes.success && aiRes.files.isNotEmpty()) {
            val safeFiles = aiRes.files.map { it.copy(content = sanitizeGeneratedCode(it.content)) }
            written.addAll(codingEngine.applyGeneratedFilesSafely(projectDir, safeFiles))
            usedGemini = true
        } else {
            // Deterministic targeted fallback edits when offline/no API key so voice editing still functions smoothly
            val fallbackEdited = applyDeterministicFallbackEdit(projectDir, editInstruction)
            written.addAll(fallbackEdited)
        }

        val summary = if (usedGemini) {
            aiRes.summary.ifBlank { "Updated ${project.name}: $editInstruction" }
        } else if (written.isNotEmpty()) {
            "Applied local structural update to ${project.name} for: $editInstruction"
        } else {
            aiRes.summary.ifBlank { "No changes applied (${aiRes.errorMessage ?: "check Gemini API key"})." }
        }

        val updatedEntity = project.copy(
            completedFeatures = "${project.completedFeatures}\n• $editInstruction".trim(),
            lastWorkingSummary = summary,
            updatedAt = System.currentTimeMillis()
        )
        repository.saveProject(updatedEntity)

        val audit = WebsiteAuditor.auditProject(projectDir)
        ForgeResult(updatedEntity, File(projectDir, "index.html"), written, usedGemini, summary, audit)
    }

    suspend fun fixAuditIssuesWithAi(project: DevProjectEntity): ForgeResult {
        val issues = WebsiteAuditor.auditProject(File(project.rootPath))
        if (issues.isEmpty()) {
            return ForgeResult(
                project = project,
                entryHtml = File(project.rootPath, "index.html"),
                filesWritten = emptyList(),
                usedGeminiAi = false,
                summary = "Audit passed with zero detected issues.",
                auditIssues = emptyList()
            )
        }
        val issuePrompt = "Fix all of these HTML/CSS/JS audit issues while preserving layout & content:\n" +
            issues.joinToString("\n") { "- [${it.severity}] ${it.filePath}: ${it.message} (${it.recommendation})" }
        return editExistingWebsite(project, issuePrompt)
    }

    suspend fun listWebsiteProjects(): List<DevProjectEntity> = withContext(Dispatchers.IO) {
        repository.getAllProjects().filter { it.projectType == "WEBSITE" }
    }

    suspend fun renameProject(project: DevProjectEntity, newName: String): DevProjectEntity = withContext(Dispatchers.IO) {
        val clean = newName.trim().ifBlank { project.name }
        val updated = project.copy(name = clean, updatedAt = System.currentTimeMillis())
        repository.saveProject(updated)
        updated
    }

    suspend fun duplicateProject(project: DevProjectEntity): DevProjectEntity = withContext(Dispatchers.IO) {
        val srcDir = File(project.rootPath)
        val newName = "${project.name} Copy"
        val slug = WorkspaceGuard.sanitizeProjectFolderName(newName).lowercase()
        val destDir = File(repository.getWorkspaceRoot(), "forge_${slug}_${System.currentTimeMillis() % 10000}").apply { mkdirs() }
        if (srcDir.exists()) {
            srcDir.walkTopDown()
                .filter { it.isFile && !it.path.contains(".myra_backups") }
                .forEach { file ->
                    val rel = file.relativeTo(srcDir).path
                    val dest = File(destDir, rel)
                    dest.parentFile?.mkdirs()
                    file.copyTo(dest, overwrite = true)
                }
        }
        val copyEntity = project.copy(
            id = UUID.randomUUID().toString(),
            name = newName,
            rootPath = destDir.absolutePath,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        repository.saveProject(copyEntity)
        copyEntity
    }

    suspend fun deleteProject(project: DevProjectEntity): Unit = withContext(Dispatchers.IO) {
        val dir = File(project.rootPath)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        repository.deleteProject(project)
    }

    fun exportProjectZip(project: DevProjectEntity): File = baseWebsiteEngine.exportWebsiteZip(project)

    private fun readProjectPreview(projectDir: File, maxChars: Int = 4500): String {
        val out = StringBuilder()
        projectDir.walkTopDown()
            .filter {
                it.isFile &&
                    !it.path.contains(".myra_versions") &&
                    !it.path.contains(".myra_backups") &&
                    it.extension in setOf("html", "css", "js", "jsx", "json")
            }
            .take(8)
            .forEach { file ->
                if (out.length < maxChars) {
                    val rel = file.relativeTo(projectDir).path
                    out.appendLine("=== FILE: $rel ===")
                    out.appendLine(file.readText().take(1200))
                }
            }
        return out.toString()
    }

    private fun sanitizeGeneratedCode(content: String): String {
        return content
            .replace(Regex("""AIza[0-9A-Za-z_-]{20,}"""), "YOUR_PUBLIC_CONFIG")
            .replace(Regex("""(?i)<script[^>]*>\s*eval\("""), "<script>/* blocked eval */ (")
    }

    private fun applyDeterministicFallbackEdit(projectDir: File, instruction: String): List<File> {
        val index = File(projectDir, "index.html")
        val css = File(projectDir, "css/style.css")
        val lower = instruction.lowercase()
        val touched = mutableListOf<File>()

        if (lower.contains("background") || lower.contains("theme") || lower.contains("color") || lower.contains("dark") || lower.contains("light")) {
            if (css.exists()) {
                val accent = when {
                    lower.contains("blue") || lower.contains("cyan") -> "#38BDF8"
                    lower.contains("gold") || lower.contains("luxury") -> "#F59E0B"
                    lower.contains("green") || lower.contains("emerald") -> "#10B981"
                    else -> "#EC4899"
                }
                val bg = if (lower.contains("light")) "#F8FAFC" else "#090B14"
                val fg = if (lower.contains("light")) "#0F172A" else "#F8FAFC"
                css.appendText("\n/* MYRA Theme Override */\n:root { --accent: $accent; --bg: $bg; --text: $fg; }\nbody { background: $bg; color: $fg; }\n")
                touched.add(css)
            }
        }
        if (lower.contains("contact form") && index.exists()) {
            val html = index.readText()
            if (!html.contains("id=\"myraContactForm\"")) {
                val formHtml = """
                    <section class="section" id="contact-section">
                      <h2>Contact Us</h2>
                      <form id="myraContactForm" class="card" onsubmit="event.preventDefault(); alert('Thank you! Your message has been validated.');">
                        <input type="text" placeholder="Your Name" required class="input" />
                        <input type="email" placeholder="Email Address" required class="input" />
                        <textarea placeholder="How can we help?" required class="input"></textarea>
                        <button type="submit" class="btn primary">Send Message</button>
                      </form>
                    </section>
                """.trimIndent()
                index.writeText(html.replace("</main>", "$formHtml\n</main>"))
                touched.add(index)
            }
        }
        return touched
    }

    private fun scaffoldStructuredWebsite(
        dir: File,
        siteTitle: String,
        prompt: String,
        plan: WebsitePlan
    ): List<File> {
        val cssDir = File(dir, "css").apply { mkdirs() }
        val jsDir = File(dir, "js").apply { mkdirs() }

        val (bgHex, cardBg, fgHex, accentHex) = when (plan.inferredStyle) {
            WebsiteDesignStyle.APPLE_INSPIRED, WebsiteDesignStyle.MODERN_LIGHT, WebsiteDesignStyle.PREMIUM_MINIMALIST ->
                listOf("#F8FAFC", "rgba(255,255,255,0.85)", "#0F172A", "#E91E78")
            WebsiteDesignStyle.CYBERPUNK ->
                listOf("#070412", "rgba(25,10,45,0.72)", "#F8FAFC", "#00F5D4")
            WebsiteDesignStyle.LUXURY_DESIGN ->
                listOf("#0B0B0F", "rgba(28,24,18,0.78)", "#FBF8F1", "#D4AF37")
            else ->
                listOf("#090B16", "rgba(255,255,255,0.08)", "#F8FAFC", "#EC4899")
        }

        val categoryCta = when (plan.inferredCategory) {
            WebsiteCategory.ECOMMERCE -> "Browse Catalog"
            WebsiteCategory.GAMING -> "Join Arena"
            WebsiteCategory.EDUCATIONAL -> "Explore Courses"
            WebsiteCategory.PERSONAL -> "View Portfolio"
            else -> "Get Started"
        }

        val secondaryPage = when (plan.inferredCategory) {
            WebsiteCategory.ECOMMERCE -> "products.html" to "Products"
            WebsiteCategory.EDUCATIONAL -> "courses.html" to "Courses"
            WebsiteCategory.ADVANCED -> "dashboard.html" to "Dashboard"
            else -> "about.html" to "About"
        }

        val navLinks = """
            <a href="index.html">Home</a>
            <a href="${secondaryPage.first}">${secondaryPage.second}</a>
            <a href="about.html">About</a>
            <a href="contact.html">Contact</a>
        """.trimIndent()

        val cardsHtml = when (plan.inferredCategory) {
            WebsiteCategory.ECOMMERCE -> """
                <div class="card"><h3>Featured Collection</h3><p>Curated flagship items with instant cart preview and responsive cards.</p><button class="btn primary add-cart" data-item="Signature Product">Add to Cart ($79)</button></div>
                <div class="card"><h3>Fast Checkout UI</h3><p>Clean shopping bag counter with interactive quantity updates.</p><button class="btn primary add-cart" data-item="Studio Edition">Add to Cart ($129)</button></div>
                <div class="card"><h3>Global Shipping</h3><p>Order tracking, warranty support &amp; verified customer reviews.</p></div>
            """.trimIndent()
            WebsiteCategory.GAMING -> """
                <div class="card"><h3>3D WebGL Arena</h3><p>Interactive Three.js backdrop reacting dynamically to cursor and touch.</p></div>
                <div class="card"><h3>Esports Tournaments</h3><p>Live match brackets, squad rosters &amp; leaderboard standings.</p></div>
                <div class="card"><h3>Creator Streams</h3><p>Highlight reels, community Discord links &amp; gear loadouts.</p></div>
            """.trimIndent()
            else -> """
                <div class="card"><h3>Modern Architecture</h3><p>${plan.inferredStyle.displayName} system engineered for clarity and speed.</p></div>
                <div class="card"><h3>Mobile-First Grid</h3><p>Responsive breakpoints tested for phone, tablet &amp; widescreen monitors.</p></div>
                <div class="card"><h3>Voice Editable</h3><p>Ask MYRA anytime to customize themes, add sections, or publish live.</p></div>
            """.trimIndent()
        }

        val indexHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta name="description" content="$siteTitle — ${plan.inferredCategory.displayName} created with MYRA Website Forge." />
              <title>$siteTitle</title>
              <link rel="stylesheet" href="css/style.css" />
            </head>
            <body>
              <canvas id="bg3d"></canvas>
              <header class="nav">
                <div class="brand">$siteTitle</div>
                <nav class="links">$navLinks</nav>
                <div class="cart-pill" id="statusPill">${if (plan.inferredCategory == WebsiteCategory.ECOMMERCE) "Cart: 0" else plan.inferredStyle.displayName}</div>
              </header>
              <main class="container">
                <section class="hero reveal">
                  <span class="badge">${plan.inferredCategory.displayName}</span>
                  <h1>$siteTitle</h1>
                  <p>${prompt.take(220)}</p>
                  <div class="cta-row">
                    <a href="${secondaryPage.first}" class="btn primary">$categoryCta</a>
                    <a href="contact.html" class="btn ghost">Contact Us</a>
                  </div>
                </section>
                <section class="cards reveal">$cardsHtml</section>
              </main>
              <footer class="footer">Crafted with MYRA Website Forge • ${plan.inferredStyle.displayName}</footer>
              <script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
              <script src="js/app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val aboutHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta name="description" content="About $siteTitle" />
              <title>About — $siteTitle</title>
              <link rel="stylesheet" href="css/style.css" />
            </head>
            <body>
              <canvas id="bg3d"></canvas>
              <header class="nav"><div class="brand">$siteTitle</div><nav class="links">$navLinks</nav></header>
              <main class="container">
                <section class="hero">
                  <h1>About $siteTitle</h1>
                  <p>Structured with ${plan.inferredStyle.displayName} design principles and responsive navigation.</p>
                </section>
              </main>
              <footer class="footer">$siteTitle • MYRA Website Forge</footer>
              <script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
              <script src="js/app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val contactHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <meta name="description" content="Contact $siteTitle" />
              <title>Contact — $siteTitle</title>
              <link rel="stylesheet" href="css/style.css" />
            </head>
            <body>
              <canvas id="bg3d"></canvas>
              <header class="nav"><div class="brand">$siteTitle</div><nav class="links">$navLinks</nav></header>
              <main class="container">
                <section class="hero">
                  <h1>Contact $siteTitle</h1>
                  <form id="myraContactForm" class="card form-card">
                    <label for="cName">Name</label>
                    <input id="cName" class="input" type="text" placeholder="Your name" required />
                    <label for="cEmail">Email</label>
                    <input id="cEmail" class="input" type="email" placeholder="you@example.com" required />
                    <label for="cMsg">Message</label>
                    <textarea id="cMsg" class="input" placeholder="Tell us about your inquiry..." required></textarea>
                    <button type="submit" class="btn primary">Send Message</button>
                  </form>
                </section>
              </main>
              <script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
              <script src="js/app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val styleCss = """
            :root { --bg: $bgHex; --card: $cardBg; --text: $fgHex; --accent: $accentHex; }
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body { font-family: system-ui, -apple-system, sans-serif; background: var(--bg); color: var(--text); min-height: 100vh; overflow-x: hidden; }
            #bg3d { position: fixed; inset: 0; width: 100%; height: 100%; z-index: -1; pointer-events: none; }
            .nav { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; padding: 16px 24px; backdrop-filter: blur(18px); border-bottom: 1px solid rgba(128,128,128,0.2); }
            .brand { font-weight: 800; font-size: 1.15rem; letter-spacing: 0.04em; color: var(--accent); }
            .links { display: flex; gap: 16px; flex-wrap: wrap; }
            .links a { color: var(--text); text-decoration: none; font-size: 0.92rem; opacity: 0.85; transition: opacity .2s, color .2s; }
            .links a:hover { opacity: 1; color: var(--accent); }
            .cart-pill { font-size: 0.78rem; padding: 6px 12px; border-radius: 999px; background: rgba(233,30,120,0.16); border: 1px solid var(--accent); }
            .container { max-width: 1120px; margin: 0 auto; padding: 48px 20px; }
            .hero { text-align: center; padding: 36px 16px; }
            .badge { display: inline-block; padding: 6px 14px; border-radius: 999px; border: 1px solid var(--accent); font-size: 0.78rem; margin-bottom: 16px; }
            .hero h1 { font-size: clamp(2rem, 5vw, 3.6rem); line-height: 1.15; margin-bottom: 14px; }
            .hero p { max-width: 680px; margin: 0 auto 24px; opacity: 0.84; line-height: 1.6; }
            .cta-row { display: flex; gap: 12px; justify-content: center; flex-wrap: wrap; }
            .btn { display: inline-block; padding: 12px 22px; border-radius: 999px; text-decoration: none; font-weight: 600; cursor: pointer; border: none; transition: transform .2s; }
            .btn:hover { transform: translateY(-2px); }
            .btn.primary { background: var(--accent); color: #fff; }
            .btn.ghost { background: transparent; border: 1px solid var(--accent); color: var(--text); }
            .cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 18px; margin-top: 34px; }
            .card { background: var(--card); backdrop-filter: blur(18px); border: 1px solid rgba(255,255,255,0.16); border-radius: 20px; padding: 22px; transition: transform .25s; }
            .card:hover { transform: translateY(-4px); }
            .card h3 { margin-bottom: 8px; }
            .card p { opacity: 0.82; line-height: 1.5; margin-bottom: 12px; }
            .form-card { max-width: 480px; margin: 20px auto 0; display: flex; flex-direction: column; gap: 10px; text-align: left; }
            .input { padding: 10px 14px; border-radius: 12px; border: 1px solid rgba(148,163,184,0.35); background: rgba(255,255,255,0.08); color: var(--text); }
            .footer { text-align: center; padding: 28px; opacity: 0.7; font-size: 0.85rem; }
        """.trimIndent()

        val appJs = """
            document.addEventListener('DOMContentLoaded', () => {
              let cartCount = 0;
              const pill = document.getElementById('statusPill');
              document.querySelectorAll('.add-cart').forEach(btn => {
                btn.addEventListener('click', () => {
                  cartCount++;
                  if (pill) pill.textContent = 'Cart: ' + cartCount;
                  btn.textContent = 'Added (' + cartCount + ')';
                });
              });
              const form = document.getElementById('myraContactForm');
              if (form) {
                form.addEventListener('submit', e => {
                  e.preventDefault();
                  const msg = document.createElement('p');
                  msg.textContent = 'Inquiry validated and ready (configure backend endpoint to submit).';
                  msg.style.color = '#10B981';
                  form.appendChild(msg);
                  form.reset();
                });
              }
              const canvas = document.getElementById('bg3d');
              if (canvas && window.THREE) {
                try {
                  const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
                  renderer.setSize(window.innerWidth, window.innerHeight);
                  const scene = new THREE.Scene();
                  const camera = new THREE.PerspectiveCamera(60, window.innerWidth / window.innerHeight, 0.1, 100);
                  camera.position.z = 5;
                  const geo = new THREE.TorusKnotGeometry(1.4, 0.35, 90, 16);
                  const mat = new THREE.MeshBasicMaterial({ color: '$accentHex', wireframe: true, transparent: true, opacity: 0.25 });
                  const mesh = new THREE.Mesh(geo, mat);
                  scene.add(mesh);
                  const animate = () => { requestAnimationFrame(animate); mesh.rotation.x += 0.003; mesh.rotation.y += 0.005; renderer.render(scene, camera); };
                  animate();
                  window.addEventListener('resize', () => {
                    camera.aspect = window.innerWidth / window.innerHeight;
                    camera.updateProjectionMatrix();
                    renderer.setSize(window.innerWidth, window.innerHeight);
                  });
                } catch (_) {}
              }
            });
        """.trimIndent()

        val outFiles = mutableListOf<File>()
        fun write(name: String, text: String) {
            val f = File(dir, name)
            f.parentFile?.mkdirs()
            f.writeText(text)
            outFiles.add(f)
        }
        write("index.html", indexHtml)
        write("about.html", aboutHtml)
        write("contact.html", contactHtml)
        if (secondaryPage.first != "about.html") {
            write(secondaryPage.first, aboutHtml.replace("About $siteTitle", "${secondaryPage.second} — $siteTitle"))
        }
        write("css/style.css", styleCss)
        write("js/app.js", appJs)
        return outFiles
    }

    private fun buildProjectDocumentation(siteTitle: String, plan: WebsitePlan, prompt: String): String = """
        # $siteTitle

        Generated with **MYRA Website Forge** (Created by Raihan Sir).

        - **Category**: ${plan.inferredCategory.displayName}
        - **Design Style**: ${plan.inferredStyle.displayName}
        - **Prompt**: $prompt

        ## Structure
        ${plan.suggestedPages.joinToString("\n") { "- `$it`" }}
        - `css/style.css`
        - `js/app.js`
    """.trimIndent()

    private fun deriveSiteTitle(instruction: String, category: WebsiteCategory): String {
        val cleaned = instruction
            .replace(Regex("(?i)\\b(create|make|build|design|ek|banao|professional|responsive|animated|3d|website|web\\s+app|for\\s+me|with|myra)\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.split(" ").filter { it.isNotBlank() }.take(3).joinToString(" ")
            .replaceFirstChar { it.uppercase() }
            .ifBlank { category.displayName.removeSuffix(" Websites") + " Site" }
    }
}
