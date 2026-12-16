package com.raihanx.myra.devstudio.engine

import com.raihanx.myra.devstudio.data.DevProjectEntity
import com.raihanx.myra.devstudio.data.DevProjectRepository
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates multi-page responsive HTML/CSS/JS + Three.js 3D animated websites,
 * supports non-destructive incremental edits, and exports complete website projects as ZIP archives.
 */
class WebsiteBuilderEngine(
    private val repository: DevProjectRepository,
    private val codingEngine: AutonomousCodingEngine
) {
    data class WebsiteBuildResult(
        val project: DevProjectEntity,
        val entryHtml: File,
        val filesWritten: List<File>,
        val summary: String
    )

    suspend fun createOrUpdateWebsite(
        instruction: String,
        existingProject: DevProjectEntity? = null,
        onProgress: ((String) -> Unit)? = null
    ): WebsiteBuildResult {
        val isNew = existingProject == null
        val siteTitle = if (isNew) deriveSiteTitle(instruction) else existingProject!!.name
        val slug = WorkspaceGuard.sanitizeProjectFolderName(siteTitle).lowercase()
        val projectDir = if (isNew) {
            File(repository.getWorkspaceRoot(), "web_$slug").apply { mkdirs() }
        } else {
            File(existingProject!!.rootPath).apply { mkdirs() }
        }

        val written = mutableListOf<File>()
        if (isNew) {
            onProgress?.invoke("Generating responsive 3D website scaffold for '$siteTitle'...")
            written.addAll(scaffoldResponsiveThreeJsWebsite(projectDir, siteTitle, instruction))
        }

        onProgress?.invoke("Refining HTML/CSS/JS & animations with MYRA Coding Engine...")
        val previewContext = projectDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("html", "css", "js") }
            .take(5)
            .joinToString("\n") { f -> "FILE ${f.relativeTo(projectDir).path}:\n${f.readText().take(900)}" }

        val aiResult = codingEngine.generateProjectChanges(
            projectDir = projectDir,
            projectType = "WEBSITE",
            userInstruction = "$instruction. Preserve existing pages/navigation where editing.",
            existingFilesPreview = previewContext
        )

        if (aiResult.success && aiResult.files.isNotEmpty()) {
            written.addAll(codingEngine.applyGeneratedFilesSafely(projectDir, aiResult.files))
        }

        val indexFile = File(projectDir, "index.html")
        val entity = (existingProject ?: DevProjectEntity(
            id = UUID.randomUUID().toString(),
            name = siteTitle,
            projectType = "WEBSITE",
            rootPath = projectDir.absolutePath,
            languages = "HTML5, CSS3, JavaScript",
            frameworks = "Three.js WebGL"
        )).copy(
            lastBuildStatus = "SUCCESS",
            completedFeatures = if (existingProject?.completedFeatures.isNullOrBlank()) instruction.take(80)
            else "${existingProject?.completedFeatures}\n• ${instruction.take(80)}",
            pendingTasks = "Preview or export ZIP",
            lastWorkingSummary = aiResult.summary.ifBlank { "Built responsive website $siteTitle" }
        )
        repository.saveProject(entity)

        return WebsiteBuildResult(
            project = entity,
            entryHtml = indexFile,
            filesWritten = written,
            summary = entity.lastWorkingSummary
        )
    }

    fun exportWebsiteZip(project: DevProjectEntity): File {
        val projectDir = File(project.rootPath)
        val exportDir = repository.getExportDir()
        val safeName = WorkspaceGuard.sanitizeProjectFolderName(project.name).lowercase()
        val zipFile = File(exportDir, "${safeName}_${System.currentTimeMillis()}.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            projectDir.walkTopDown()
                .filter { it.isFile && !it.path.contains(".myra_backups") }
                .forEach { file ->
                    val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                    zos.putNextEntry(ZipEntry(rel))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
        }
        return zipFile
    }

    private fun scaffoldResponsiveThreeJsWebsite(dir: File, title: String, instruction: String): List<File> {
        val isGaming = instruction.contains("gaming", ignoreCase = true) || instruction.contains("game", ignoreCase = true)
        val headline = if (isGaming) "$title — Next-Gen 3D Arena" else "$title — Interactive 3D Studio"
        val sub = if (isGaming) {
            "Real-time WebGL particle arena, tournament leaderboards & reactive neon HUD."
        } else {
            "Crafted by MYRA Autonomous Developer Studio with responsive glassmorphism and WebGL."
        }

        val indexHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$title</title>
              <link rel="stylesheet" href="css/style.css" />
            </head>
            <body>
              <canvas id="bg3d"></canvas>
              <nav class="nav">
                <div class="brand">MYRA<span>STUDIO</span></div>
                <div class="links">
                  <a href="index.html" class="active">Home</a>
                  <a href="arena.html">Explore</a>
                </div>
              </nav>
              <main class="hero">
                <div class="badge">LIVE 3D WEBGL ENGINE</div>
                <h1>$headline</h1>
                <p>$sub</p>
                <div class="cta-row">
                  <button id="boostBtn" class="btn primary">Boost 3D Core</button>
                  <a href="arena.html" class="btn ghost">Open Features</a>
                </div>
                <div class="cards">
                  <div class="card"><h3>60 FPS WebGL</h3><p>GPU-accelerated Three.js geometry with touch &amp; mouse parallax.</p></div>
                  <div class="card"><h3>Responsive Grid</h3><p>Fluid layout tailored for mobile, tablet, and desktop displays.</p></div>
                  <div class="card"><h3>Voice Editable</h3><p>Tell MYRA to add sections, change colors, or build extra pages.</p></div>
                </div>
              </main>
              <script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
              <script src="js/app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val arenaHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>$title • Explore</title>
              <link rel="stylesheet" href="css/style.css" />
            </head>
            <body>
              <canvas id="bg3d"></canvas>
              <nav class="nav">
                <div class="brand">MYRA<span>STUDIO</span></div>
                <div class="links">
                  <a href="index.html">Home</a>
                  <a href="arena.html" class="active">Explore</a>
                </div>
              </nav>
              <main class="hero">
                <h1>Interactive Modules</h1>
                <p>Built by MYRA for RaihanX Official7.</p>
                <div class="cards">
                  <div class="card"><h3>Module 01</h3><p>Dynamic particle shaders &amp; live speed controls.</p></div>
                  <div class="card"><h3>Module 02</h3><p>Multi-page routing with shared design tokens.</p></div>
                </div>
              </main>
              <script src="https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js"></script>
              <script src="js/app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val styleCss = """
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
              background: #070510;
              color: #f8fafc;
              min-height: 100vh;
              overflow-x: hidden;
            }
            #bg3d {
              position: fixed;
              inset: 0;
              width: 100%;
              height: 100%;
              z-index: 0;
            }
            .nav {
              position: relative;
              z-index: 2;
              display: flex;
              justify-content: space-between;
              align-items: center;
              padding: 18px 24px;
              backdrop-filter: blur(14px);
              background: rgba(15, 10, 28, 0.55);
              border-bottom: 1px solid rgba(255, 255, 255, 0.12);
            }
            .brand { font-weight: 800; letter-spacing: 0.12em; font-size: 1.05rem; }
            .brand span { color: #ec4899; margin-left: 4px; }
            .links a { color: #cbd5e1; text-decoration: none; margin-left: 16px; font-weight: 600; font-size: 0.9rem; }
            .links a.active { color: #f472b6; }
            .hero {
              position: relative;
              z-index: 2;
              max-width: 960px;
              margin: 48px auto;
              padding: 0 20px;
              text-align: center;
            }
            .badge {
              display: inline-block;
              padding: 6px 14px;
              border-radius: 999px;
              background: rgba(236, 72, 153, 0.2);
              border: 1px solid rgba(244, 114, 182, 0.5);
              color: #f9a8d4;
              font-size: 0.72rem;
              font-weight: 700;
              letter-spacing: 0.12em;
              margin-bottom: 16px;
            }
            h1 {
              font-size: clamp(2rem, 5vw, 3.4rem);
              line-height: 1.1;
              margin-bottom: 14px;
              background: linear-gradient(135deg, #ffffff, #f472b6);
              -webkit-background-clip: text;
              color: transparent;
            }
            p { color: #cbd5e1; max-width: 620px; margin: 0 auto 24px; line-height: 1.6; }
            .cta-row { display: flex; gap: 12px; justify-content: center; flex-wrap: wrap; margin-bottom: 36px; }
            .btn {
              padding: 12px 24px;
              border-radius: 999px;
              border: 1px solid rgba(255,255,255,0.22);
              font-weight: 700;
              cursor: pointer;
              text-decoration: none;
              color: #fff;
              transition: transform 0.2s;
            }
            .btn:active { transform: scale(0.96); }
            .btn.primary { background: linear-gradient(135deg, #ec4899, #8b5cf6); border: none; }
            .btn.ghost { background: rgba(255,255,255,0.08); }
            .cards {
              display: grid;
              grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
              gap: 16px;
              text-align: left;
            }
            .card {
              padding: 20px;
              border-radius: 20px;
              background: rgba(22, 16, 40, 0.72);
              border: 1px solid rgba(244, 114, 182, 0.28);
              backdrop-filter: blur(12px);
            }
            .card h3 { color: #f9a8d4; margin-bottom: 8px; }
            .card p { margin: 0; font-size: 0.9rem; }
        """.trimIndent()

        val appJs = """
            (function () {
              const canvas = document.getElementById("bg3d");
              let boost = 1;
              const btn = document.getElementById("boostBtn");
              if (btn) {
                btn.addEventListener("click", () => {
                  boost = boost === 1 ? 3.5 : 1;
                  btn.textContent = boost > 1 ? "Turbo Active" : "Boost 3D Core";
                });
              }

              if (window.THREE) {
                const renderer = new THREE.WebGLRenderer({ canvas, alpha: true, antialias: true });
                const scene = new THREE.Scene();
                const camera = new THREE.PerspectiveCamera(60, window.innerWidth / window.innerHeight, 0.1, 100);
                camera.position.z = 5;

                const geo = new THREE.TorusKnotGeometry(1.3, 0.36, 110, 16);
                const mat = new THREE.MeshBasicMaterial({ color: 0xec4899, wireframe: true });
                const mesh = new THREE.Mesh(geo, mat);
                scene.add(mesh);

                const resize = () => {
                  renderer.setSize(window.innerWidth, window.innerHeight);
                  camera.aspect = window.innerWidth / window.innerHeight;
                  camera.updateProjectionMatrix();
                };
                window.addEventListener("resize", resize);
                resize();

                const tick = () => {
                  mesh.rotation.x += 0.006 * boost;
                  mesh.rotation.y += 0.011 * boost;
                  renderer.render(scene, camera);
                  requestAnimationFrame(tick);
                };
                tick();
              } else {
                // Offline Canvas2D particle fallback when Three.js CDN is unreachable
                const ctx = canvas.getContext("2d");
                const resize = () => { canvas.width = window.innerWidth; canvas.height = window.innerHeight; };
                window.addEventListener("resize", resize);
                resize();
                let t = 0;
                const draw = () => {
                  t += 0.02 * boost;
                  ctx.fillStyle = "rgba(7,5,16,0.24)";
                  ctx.fillRect(0, 0, canvas.width, canvas.height);
                  for (let i = 0; i < 36; i++) {
                    const ang = t + i * 0.4;
                    const x = canvas.width / 2 + Math.cos(ang) * (80 + i * 5);
                    const y = canvas.height / 2 + Math.sin(ang * 1.3) * (60 + i * 4);
                    ctx.fillStyle = i % 2 === 0 ? "#ec4899" : "#8b5cf6";
                    ctx.beginPath();
                    ctx.arc(x, y, 2.4, 0, Math.PI * 2);
                    ctx.fill();
                  }
                  requestAnimationFrame(draw);
                };
                draw();
              }
            })();
        """.trimIndent()

        val files = listOf(
            "index.html" to indexHtml,
            "arena.html" to arenaHtml,
            "css/style.css" to styleCss,
            "js/app.js" to appJs
        )
        return files.map { (rel, content) ->
            File(dir, rel).apply {
                parentFile?.mkdirs()
                writeText(content)
            }
        }
    }

    private fun deriveSiteTitle(instruction: String): String {
        val cleaned = instruction
            .replace(Regex("(?i)\\b(hey myra|myra|create|build|make|develop|generate|a|an|new|premium|responsive|website|web|page|site)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isBlank()) "MyraSite" else cleaned.split(" ").take(3).joinToString(" ") {
            it.replaceFirstChar { c -> c.uppercaseChar() }
        }
    }
}
