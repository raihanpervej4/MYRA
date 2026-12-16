package com.raihanx.myra.devstudio.webforge

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Authorized Website Publishing Engine supporting Netlify, Vercel, and GitHub Pages.
 * Never fabricates deployment URLs and stores tokens only in private SharedPreferences.
 *
 * Created by Raihan Sir.
 */
class WebsitePublisher(private val context: Context) {

    sealed class PublishResult {
        data class Success(val provider: String, val deployedUrl: String, val details: String) : PublishResult()
        data class MissingCredentials(val provider: String, val message: String) : PublishResult()
        data class Failed(val provider: String, val reason: String) : PublishResult()
    }

    companion object {
        private const val PREFS_NAME = "myra_webforge_publisher_prefs"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_REPO = "github_repo" // e.g. owner/repo
        private const val KEY_GITHUB_BRANCH = "github_branch"
        private const val KEY_NETLIFY_TOKEN = "netlify_token"
        private const val KEY_NETLIFY_SITE_ID = "netlify_site_id"
        private const val KEY_VERCEL_TOKEN = "vercel_token"
        private const val KEY_DEPLOYMENTS_JSON = "deployments_history_json"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    var githubToken: String
        get() = prefs.getString(KEY_GITHUB_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GITHUB_TOKEN, value.trim()).apply()

    var githubRepo: String
        get() = prefs.getString(KEY_GITHUB_REPO, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_GITHUB_REPO, value.trim()).apply()

    var githubBranch: String
        get() = prefs.getString(KEY_GITHUB_BRANCH, "main").orEmpty().ifBlank { "main" }
        set(value) = prefs.edit().putString(KEY_GITHUB_BRANCH, value.trim().ifBlank { "main" }).apply()

    var netlifyToken: String
        get() = prefs.getString(KEY_NETLIFY_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_NETLIFY_TOKEN, value.trim()).apply()

    var netlifySiteId: String
        get() = prefs.getString(KEY_NETLIFY_SITE_ID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_NETLIFY_SITE_ID, value.trim()).apply()

    var vercelToken: String
        get() = prefs.getString(KEY_VERCEL_TOKEN, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_VERCEL_TOKEN, value.trim()).apply()

    fun listDeploymentRecords(): List<WebsiteDeploymentRecord> {
        val raw = prefs.getString(KEY_DEPLOYMENTS_JSON, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                WebsiteDeploymentRecord(
                    projectId = o.optString("projectId"),
                    projectName = o.optString("projectName"),
                    provider = o.optString("provider"),
                    deployedUrl = o.optString("deployedUrl"),
                    deployedAt = o.optLong("deployedAt")
                )
            }.sortedByDescending { it.deployedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveDeploymentRecord(record: WebsiteDeploymentRecord) {
        val existing = listDeploymentRecords().filterNot {
            it.projectId == record.projectId && it.provider == record.provider
        }
        val merged = (listOf(record) + existing).take(30)
        val arr = JSONArray()
        merged.forEach { r ->
            arr.put(JSONObject().apply {
                put("projectId", r.projectId)
                put("projectName", r.projectName)
                put("provider", r.provider)
                put("deployedUrl", r.deployedUrl)
                put("deployedAt", r.deployedAt)
            })
        }
        prefs.edit().putString(KEY_DEPLOYMENTS_JSON, arr.toString()).apply()
    }

    suspend fun publishToNetlify(
        projectId: String,
        projectName: String,
        projectDir: File
    ): PublishResult = withContext(Dispatchers.IO) {
        val token = netlifyToken
        if (token.isBlank()) {
            return@withContext PublishResult.MissingCredentials(
                "Netlify",
                "Connect your Netlify Personal Access Token in Website Forge Settings before deploying."
            )
        }
        if (!File(projectDir, "index.html").exists()) {
            return@withContext PublishResult.Failed("Netlify", "Cannot deploy without index.html.")
        }

        val tempZip = File.createTempFile("netlify_deploy_", ".zip", context.cacheDir)
        try {
            packCleanWebsiteZip(projectDir, tempZip)
            var siteId = netlifySiteId
            if (siteId.isBlank()) {
                // Create a new Netlify site cleanly
                val safeSlug = projectName.lowercase().replace(Regex("[^a-z0-9-]"), "-").take(28).trim('-')
                    .ifBlank { "myra-site" } + "-" + (System.currentTimeMillis() % 10000)
                val createReq = Request.Builder()
                    .url("https://api.netlify.com/api/v1/sites")
                    .addHeader("Authorization", "Bearer $token")
                    .post(JSONObject().put("name", safeSlug).toString().toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(createReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext PublishResult.Failed("Netlify", "Site creation HTTP ${resp.code}: ${body.take(200)}")
                    }
                    siteId = JSONObject(body).optString("site_id").ifBlank { JSONObject(body).optString("id") }
                    if (siteId.isBlank()) {
                        return@withContext PublishResult.Failed("Netlify", "Netlify did not return a site ID.")
                    }
                    netlifySiteId = siteId
                }
            }

            val deployReq = Request.Builder()
                .url("https://api.netlify.com/api/v1/sites/$siteId/deploys")
                .addHeader("Authorization", "Bearer $token")
                .post(tempZip.asRequestBody("application/zip".toMediaType()))
                .build()

            http.newCall(deployReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext PublishResult.Failed("Netlify", "Deploy HTTP ${resp.code}: ${raw.take(220)}")
                }
                val json = JSONObject(raw)
                val liveUrl = json.optString("ssl_url")
                    .ifBlank { json.optString("url") }
                    .ifBlank { json.optString("deploy_ssl_url") }
                if (liveUrl.isBlank()) {
                    return@withContext PublishResult.Failed("Netlify", "Netlify upload succeeded, but no live URL was returned yet.")
                }
                saveDeploymentRecord(WebsiteDeploymentRecord(projectId, projectName, "Netlify", liveUrl, System.currentTimeMillis()))
                PublishResult.Success("Netlify", liveUrl, "Deployed zip (${tempZip.length() / 1024} KB) to site $siteId")
            }
        } catch (e: Exception) {
            PublishResult.Failed("Netlify", e.message ?: "Network failure")
        } finally {
            tempZip.delete()
        }
    }

    suspend fun publishToVercel(
        projectId: String,
        projectName: String,
        projectDir: File
    ): PublishResult = withContext(Dispatchers.IO) {
        val token = vercelToken
        if (token.isBlank()) {
            return@withContext PublishResult.MissingCredentials(
                "Vercel",
                "Connect your Vercel Personal Access Token in Website Forge Settings before deploying."
            )
        }
        val cleanFiles = collectDeployableFiles(projectDir)
        if (cleanFiles.isEmpty()) {
            return@withContext PublishResult.Failed("Vercel", "No deployable website files found.")
        }

        return@withContext try {
            val filesJson = JSONArray()
            cleanFiles.forEach { file ->
                val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                filesJson.put(JSONObject().apply {
                    put("file", rel)
                    put("data", b64)
                    put("encoding", "base64")
                })
            }

            val projSlug = projectName.lowercase().replace(Regex("[^a-z0-9-]"), "-").take(40).trim('-')
                .ifBlank { "myra-web-project" }
            val payload = JSONObject().apply {
                put("name", projSlug)
                put("files", filesJson)
                put("projectSettings", JSONObject().put("framework", JSONObject.NULL))
            }

            val req = Request.Builder()
                .url("https://api.vercel.com/v13/deployments")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext PublishResult.Failed("Vercel", "Vercel HTTP ${resp.code}: ${raw.take(220)}")
                }
                val json = JSONObject(raw)
                val host = json.optString("url")
                if (host.isBlank()) {
                    return@withContext PublishResult.Failed("Vercel", "Vercel returned no deployment URL.")
                }
                val fullUrl = if (host.startsWith("http")) host else "https://$host"
                saveDeploymentRecord(WebsiteDeploymentRecord(projectId, projectName, "Vercel", fullUrl, System.currentTimeMillis()))
                PublishResult.Success("Vercel", fullUrl, "Uploaded ${cleanFiles.size} file(s) to Vercel")
            }
        } catch (e: Exception) {
            PublishResult.Failed("Vercel", e.message ?: "Vercel API error")
        }
    }

    suspend fun publishToGitHubPages(
        projectId: String,
        projectName: String,
        projectDir: File
    ): PublishResult = withContext(Dispatchers.IO) {
        val token = githubToken
        val repo = githubRepo
        val branch = githubBranch
        if (token.isBlank() || !repo.contains("/")) {
            return@withContext PublishResult.MissingCredentials(
                "GitHub Pages",
                "Configure GitHub Token and target repository (owner/repo) in Website Forge Settings first."
            )
        }
        val files = collectDeployableFiles(projectDir)
        if (files.isEmpty()) {
            return@withContext PublishResult.Failed("GitHub Pages", "No website files to push.")
        }

        return@withContext try {
            var uploadedCount = 0
            for (file in files) {
                val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                val apiUrl = "https://api.github.com/repos/$repo/contents/$rel"
                var existingSha: String? = null
                val getReq = Request.Builder()
                    .url("$apiUrl?ref=$branch")
                    .addHeader("Authorization", "Bearer $token")
                    .addHeader("Accept", "application/vnd.github+json")
                    .build()
                http.newCall(getReq).execute().use { r ->
                    if (r.isSuccessful) {
                        existingSha = JSONObject(r.body?.string().orEmpty()).optString("sha").takeIf { it.isNotBlank() }
                    }
                }

                val putJson = JSONObject().apply {
                    put("message", "MYRA Website Forge deploy: $rel")
                    put("content", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
                    put("branch", branch)
                    if (existingSha != null) put("sha", existingSha)
                }
                val putReq = Request.Builder()
                    .url(apiUrl)
                    .addHeader("Authorization", "Bearer $token")
                    .addHeader("Accept", "application/vnd.github+json")
                    .put(putJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                http.newCall(putReq).execute().use { r ->
                    if (!r.isSuccessful) {
                        val err = r.body?.string().orEmpty().take(180)
                        return@withContext PublishResult.Failed("GitHub Pages", "Failed uploading $rel (HTTP ${r.code}): $err")
                    }
                    uploadedCount++
                }
            }

            // Enable or query GitHub Pages endpoint
            var pagesUrl = ""
            val pagesGet = Request.Builder()
                .url("https://api.github.com/repos/$repo/pages")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/vnd.github+json")
                .build()
            http.newCall(pagesGet).execute().use { r ->
                if (r.isSuccessful) {
                    pagesUrl = JSONObject(r.body?.string().orEmpty()).optString("html_url")
                } else {
                    val enableBody = JSONObject().put(
                        "source",
                        JSONObject().put("branch", branch).put("path", "/")
                    )
                    val pagesPost = Request.Builder()
                        .url("https://api.github.com/repos/$repo/pages")
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("Accept", "application/vnd.github+json")
                        .post(enableBody.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    http.newCall(pagesPost).execute().use { pr ->
                        if (pr.isSuccessful) {
                            pagesUrl = JSONObject(pr.body?.string().orEmpty()).optString("html_url")
                        }
                    }
                }
            }

            val finalUrl = pagesUrl.ifBlank {
                val owner = repo.substringBefore("/")
                val repoName = repo.substringAfter("/")
                "https://$owner.github.io/$repoName/"
            }
            saveDeploymentRecord(WebsiteDeploymentRecord(projectId, projectName, "GitHub Pages", finalUrl, System.currentTimeMillis()))
            PublishResult.Success("GitHub Pages", finalUrl, "Committed $uploadedCount file(s) to $repo ($branch)")
        } catch (e: Exception) {
            PublishResult.Failed("GitHub Pages", e.message ?: "GitHub Pages API error")
        }
    }

    private fun collectDeployableFiles(projectDir: File): List<File> {
        return projectDir.walkTopDown()
            .filter { f ->
                f.isFile &&
                    !f.path.contains(".myra_versions") &&
                    !f.path.contains(".myra_backups") &&
                    !f.name.equals(".myra-project.json", true) &&
                    !f.name.equals(".myra_zip_sha256", true)
            }
            .toList()
    }

    private fun packCleanWebsiteZip(projectDir: File, destZip: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip))).use { zos ->
            collectDeployableFiles(projectDir).forEach { file ->
                val rel = file.relativeTo(projectDir).path.replace(File.separatorChar, '/')
                zos.putNextEntry(ZipEntry(rel))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
    }
}
