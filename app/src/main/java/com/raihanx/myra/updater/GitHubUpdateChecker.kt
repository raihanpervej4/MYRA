package com.raihanx.myra.updater

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.raihanx.myra.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GitHubUpdateChecker(private val context: Context) {

    sealed class CheckOutcome {
        data class UpdateAvailable(val metadata: UpdateMetadata, val currentVersionName: String, val currentVersionCode: Long) : CheckOutcome()
        data class UpToDate(val currentVersionName: String, val currentVersionCode: Long) : CheckOutcome()
        data class Failed(val reason: String, val isRateLimit: Boolean = false) : CheckOutcome()
    }

    companion object {
        private const val TAG = "GitHubUpdateChecker"
        private const val PREF_NAME = "myra_updater_prefs"
        private const val KEY_LAST_CHECK_AT = "last_check_at"
        private const val KEY_DISMISSED_VERSION = "dismissed_version_code"
        private const val MIN_AUTO_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
    }

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun shouldRunAutoCheck(): Boolean {
        val last = prefs.getLong(KEY_LAST_CHECK_AT, 0L)
        return (System.currentTimeMillis() - last) >= MIN_AUTO_INTERVAL_MS
    }

    fun markDismissedVersion(versionCode: Long) {
        prefs.edit().putLong(KEY_DISMISSED_VERSION, versionCode).apply()
    }

    fun isVersionDismissed(versionCode: Long): Boolean {
        return prefs.getLong(KEY_DISMISSED_VERSION, -1L) == versionCode
    }

    fun installedVersionInfo(): Pair<String, Long> {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
            (info.versionName ?: BuildConfig.VERSION_NAME) to code
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME to BuildConfig.VERSION_CODE.toLong()
        }
    }

    suspend fun checkForUpdates(force: Boolean = false): CheckOutcome = withContext(Dispatchers.IO) {
        if (!force && !shouldRunAutoCheck()) {
            val (curName, curCode) = installedVersionInfo()
            return@withContext CheckOutcome.UpToDate(curName, curCode)
        }

        val (currentVersionName, currentVersionCode) = installedVersionInfo()

        try {
            val req = Request.Builder()
                .url(UpdateMetadata.RELEASES_LATEST_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MYRA-Android-Updater/${currentVersionName}")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext CheckOutcome.Failed("GitHub API rate limit reached. Try again later.", isRateLimit = true)
                }
                if (resp.code == 404) {
                    prefs.edit().putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis()).apply()
                    return@withContext CheckOutcome.UpToDate(currentVersionName, currentVersionCode)
                }
                if (!resp.isSuccessful) {
                    return@withContext CheckOutcome.Failed("GitHub API returned HTTP ${resp.code}")
                }

                val releaseJson = JSONObject(resp.body?.string().orEmpty())
                if (releaseJson.optBoolean("draft", false)) {
                    return@withContext CheckOutcome.UpToDate(currentVersionName, currentVersionCode)
                }

                val htmlUrl = releaseJson.optString("html_url").trim()
                val releaseTitle = releaseJson.optString("name").ifBlank { releaseJson.optString("tag_name") }
                val releaseBody = releaseJson.optString("body").trim()
                val assets = releaseJson.optJSONArray("assets") ?: JSONArray()

                var manifestAssetUrl = ""
                var apkAssetUrl = ""
                var apkAssetSize = 0L

                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name").trim()
                    val downloadUrl = asset.optString("browser_download_url").trim()
                    if (!UpdateMetadata.isTrustedGitHubUrl(downloadUrl)) continue
                    if (name.endsWith(".json", ignoreCase = true) && manifestAssetUrl.isBlank()) {
                        manifestAssetUrl = downloadUrl
                    } else if (name.endsWith(".apk", ignoreCase = true) && apkAssetUrl.isBlank()) {
                        apkAssetUrl = downloadUrl
                        apkAssetSize = asset.optLong("size", 0L)
                    }
                }

                if (manifestAssetUrl.isBlank()) {
                    return@withContext CheckOutcome.Failed("Release manifest JSON not published in latest GitHub Release.")
                }

                val metadata = fetchAndParseManifest(
                    manifestUrl = manifestAssetUrl,
                    fallbackTitle = releaseTitle,
                    fallbackBody = releaseBody,
                    fallbackApkUrl = apkAssetUrl,
                    fallbackSize = apkAssetSize,
                    htmlReleaseUrl = htmlUrl
                ) ?: return@withContext CheckOutcome.Failed("Invalid or untrusted release metadata manifest.")

                prefs.edit().putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis()).apply()

                // Enforce strict versionCode upgrade check (no downgrades)
                if (metadata.versionCode > currentVersionCode) {
                    CheckOutcome.UpdateAvailable(metadata, currentVersionName, currentVersionCode)
                } else {
                    CheckOutcome.UpToDate(currentVersionName, currentVersionCode)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed: ${e.message}")
            CheckOutcome.Failed(e.message ?: "Network error while checking for updates.")
        }
    }

    private fun fetchAndParseManifest(
        manifestUrl: String,
        fallbackTitle: String,
        fallbackBody: String,
        fallbackApkUrl: String,
        fallbackSize: Long,
        htmlReleaseUrl: String
    ): UpdateMetadata? {
        if (!UpdateMetadata.isTrustedGitHubUrl(manifestUrl)) return null
        val req = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", "MYRA-Android-Updater")
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val obj = JSONObject(resp.body?.string().orEmpty())
            val versionName = obj.optString("versionName").trim()
            val versionCode = obj.optLong("versionCode", -1L)
            val apkUrl = obj.optString("apkUrl").trim().ifBlank { fallbackApkUrl }
            val sha256 = obj.optString("sha256").replace(":", "").trim().uppercase()
            val mandatory = obj.optBoolean("mandatory", false)
            val title = obj.optString("releaseTitle").trim().ifBlank { fallbackTitle.ifBlank { "MYRA Update $versionName" } }
            val description = obj.optString("releaseDescription").trim().ifBlank { fallbackBody }
            val sizeBytes = obj.optLong("apkSizeBytes", fallbackSize).coerceAtLeast(fallbackSize)

            val notesArr = obj.optJSONArray("releaseNotes") ?: JSONArray()
            val notes = (0 until notesArr.length())
                .mapNotNull { notesArr.optString(it).trim().takeIf { s -> s.isNotEmpty() } }

            if (versionName.isBlank() || versionCode <= 0L) return@use null
            if (!UpdateMetadata.isTrustedGitHubUrl(apkUrl)) return@use null
            if (!sha256.matches(Regex("[A-F0-9]{64}"))) return@use null

            UpdateMetadata(
                versionName = versionName,
                versionCode = versionCode,
                releaseTitle = title,
                releaseDescription = description,
                releaseNotes = notes,
                apkUrl = apkUrl,
                sha256 = sha256,
                mandatory = mandatory,
                apkSizeBytes = sizeBytes,
                htmlReleaseUrl = htmlReleaseUrl
            )
        }
    }
}
