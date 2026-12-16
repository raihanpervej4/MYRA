package com.raihanx.myra.devstudio.security

import java.io.File

object WorkspaceGuard {

    private val destructivePatterns = listOf(
        Regex("""\brm\s+-[a-zA-Z]*r[a-zA-Z]*f?\s+/"""),
        Regex("""\brm\s+-rf\b"""),
        Regex("""\bmkfs\b"""),
        Regex("""\bdd\s+if="""),
        Regex("""\bsu\b"""),
        Regex("""\breboot\b"""),
        Regex("""\bshutdown\b"""),
        Regex("""\bformat\b"""),
        Regex("""\bchmod\s+-R\s+777\s+/"""),
        Regex(""">\s*/dev/"""),
        Regex("""\bcurl\b.*\|\s*(?:sh|bash)"""),
        Regex("""\bwget\b.*\|\s*(?:sh|bash)""")
    )

    fun isPathInsideWorkspace(workspaceRoot: File, target: File): Boolean {
        return try {
            val rootCanonical = workspaceRoot.canonicalPath
            val targetCanonical = target.canonicalPath
            targetCanonical == rootCanonical || targetCanonical.startsWith("$rootCanonical${File.separator}")
        } catch (_: Exception) {
            false
        }
    }

    fun resolveSafeFile(workspaceRoot: File, relativePath: String): File? {
        val clean = relativePath.trim().trimStart('/', '\\')
        if (clean.isBlank()) return null
        val candidate = File(workspaceRoot, clean)
        return if (isPathInsideWorkspace(workspaceRoot, candidate)) candidate else null
    }

    fun requiresUserConfirmation(command: String): Boolean {
        val trimmed = command.trim().lowercase()
        return destructivePatterns.any { it.containsMatchIn(trimmed) } ||
            trimmed.startsWith("rm ") ||
            trimmed.contains(" rm ")
    }

    fun sanitizeProjectFolderName(name: String): String {
        val cleaned = name.trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        return cleaned.ifBlank { "myra_project_${System.currentTimeMillis()}" }
    }
}
