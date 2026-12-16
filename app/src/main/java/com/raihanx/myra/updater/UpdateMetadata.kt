package com.raihanx.myra.updater

import java.net.URI

data class UpdateMetadata(
    val versionName: String,
    val versionCode: Long,
    val releaseTitle: String,
    val releaseDescription: String,
    val releaseNotes: List<String>,
    val apkUrl: String,
    val sha256: String,
    val mandatory: Boolean,
    val apkSizeBytes: Long = 0L,
    val htmlReleaseUrl: String = ""
) {
    companion object {
        const val GITHUB_OWNER = "raihanpervej4"
        const val GITHUB_REPO = "MYRA"
        const val RELEASES_LATEST_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        const val OFFICIAL_REPO_WEB_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"

        fun isTrustedGitHubUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("https://", ignoreCase = true)) return false
            return try {
                val uri = URI(trimmed)
                val host = uri.host?.lowercase().orEmpty()
                val path = uri.path.orEmpty()
                when (host) {
                    "github.com" -> path.startsWith("/$GITHUB_OWNER/$GITHUB_REPO/", ignoreCase = true)
                    "api.github.com" -> path.startsWith("/repos/$GITHUB_OWNER/$GITHUB_REPO/", ignoreCase = true)
                    "objects.githubusercontent.com",
                    "release-assets.githubusercontent.com",
                    "github-releases.githubusercontent.com" -> true
                    else -> false
                }
            } catch (_: Exception) {
                false
            }
        }
    }
}
