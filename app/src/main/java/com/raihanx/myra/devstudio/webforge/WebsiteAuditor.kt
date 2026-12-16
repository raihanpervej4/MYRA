package com.raihanx.myra.devstudio.webforge

import java.io.File

/**
 * Real static web code & SEO/accessibility/security inspector for generated websites.
 */
object WebsiteAuditor {

    private val HREF_SRC_REGEX = Regex("""(?:href|src)\s*=\s*["']([^"'#?]+)["']""", RegexOption.IGNORE_CASE)
    private val IMG_REGEX = Regex("""<img\b([^>]*)>""", RegexOption.IGNORE_CASE)

    fun auditProject(projectDir: File): List<WebsiteAuditIssue> {
        if (!projectDir.exists() || !projectDir.isDirectory) {
            return listOf(
                WebsiteAuditIssue("HIGH", "project", "Project directory does not exist.", "Create or regenerate the website.")
            )
        }

        val issues = mutableListOf<WebsiteAuditIssue>()
        val indexFile = File(projectDir, "index.html")
        if (!indexFile.exists()) {
            issues.add(
                WebsiteAuditIssue("HIGH", "index.html", "Missing entry index.html file.", "Regenerate entry HTML or restore a previous version.")
            )
        }

        val htmlFiles = projectDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".myra_versions") && it.extension.equals("html", true) }
            .toList()

        for (html in htmlFiles) {
            val rel = html.relativeTo(projectDir).path
            val content = html.readText()
            val lower = content.lowercase()

            if (!lower.contains("<meta name=\"viewport\"") && !lower.contains("name='viewport'")) {
                issues.add(
                    WebsiteAuditIssue("HIGH", rel, "Missing responsive viewport meta tag.", "Add <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />.")
                )
            }
            if (!lower.contains("<meta name=\"description\"") && !lower.contains("name='description'")) {
                issues.add(
                    WebsiteAuditIssue("INFO", rel, "Missing SEO meta description.", "Add a concise <meta name=\"description\" content=\"...\"> inside <head>.")
                )
            }
            if (!lower.contains("<html") || !lower.contains("lang=")) {
                issues.add(
                    WebsiteAuditIssue("MEDIUM", rel, "Missing language attribute on <html>.", "Set <html lang=\"en\"> for accessibility.")
                )
            }

            // Check broken local links/assets
            HREF_SRC_REGEX.findAll(content).forEach { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotBlank() &&
                    !target.startsWith("http://") &&
                    !target.startsWith("https://") &&
                    !target.startsWith("mailto:") &&
                    !target.startsWith("tel:") &&
                    !target.startsWith("data:")
                ) {
                    val resolved = File(html.parentFile ?: projectDir, target).canonicalFile
                    val rootCanon = projectDir.canonicalFile
                    if (!resolved.path.startsWith(rootCanon.path)) {
                        issues.add(
                            WebsiteAuditIssue("HIGH", rel, "Path '$target' escapes project root.", "Use relative paths within the website project.")
                        )
                    } else if (!resolved.exists()) {
                        issues.add(
                            WebsiteAuditIssue("MEDIUM", rel, "Broken local asset or link: '$target'.", "Create '$target' or update the href/src target.")
                        )
                    }
                }
            }

            // Accessibility alt attributes on <img>
            IMG_REGEX.findAll(content).forEach { m ->
                val attrs = m.groupValues[1].lowercase()
                if (!attrs.contains("alt=")) {
                    issues.add(
                        WebsiteAuditIssue("MEDIUM", rel, "An <img> tag is missing an alt description.", "Add descriptive alt=\"...\" to all images.")
                    )
                }
            }

            // Security check: unsafe eval or inline document.write
            if (lower.contains("eval(") || lower.contains("document.write(")) {
                issues.add(
                    WebsiteAuditIssue("HIGH", rel, "Potentially unsafe script usage (eval/document.write).", "Replace dynamic code execution with safe DOM APIs.")
                )
            }
        }

        // Check JS files too
        projectDir.walkTopDown()
            .filter { it.isFile && !it.path.contains(".myra_versions") && it.extension.equals("js", true) }
            .forEach { js ->
                val rel = js.relativeTo(projectDir).path
                val body = js.readText()
                if (body.contains("AIza") || body.contains("sk-") || body.contains("ghp_")) {
                    issues.add(
                        WebsiteAuditIssue("HIGH", rel, "Possible private API key/token detected in frontend JS.", "Remove secrets immediately; never embed private tokens in client code.")
                    )
                }
            }

        return issues
    }
}
