package com.raihanx.myra.devstudio.engine

import com.raihanx.myra.data.preferences.AppPreferences
import com.raihanx.myra.devstudio.security.BackupManager
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class AutonomousCodingEngine(
    private val preferences: AppPreferences,
    private val backupManager: BackupManager
) {
    data class GeneratedFile(val path: String, val content: String)

    data class CodingPlanResult(
        val success: Boolean,
        val planSteps: List<String>,
        val files: List<GeneratedFile>,
        val summary: String,
        val usedAiApi: Boolean,
        val errorMessage: String? = null
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun generateProjectChanges(
        projectDir: File,
        projectType: String,
        userInstruction: String,
        existingFilesPreview: String = ""
    ): CodingPlanResult = withContext(Dispatchers.IO) {
        val apiKey = preferences.apiKey.trim()
        if (apiKey.isBlank()) {
            return@withContext CodingPlanResult(
                success = false,
                planSteps = emptyList(),
                files = emptyList(),
                summary = "Gemini API key not configured; using built-in project generator.",
                usedAiApi = false,
                errorMessage = "NO_API_KEY"
            )
        }

        val systemInstruction = """
You are MYRA Autonomous AI Software Engineer.
Generate production-quality, compile-ready source code for the requested $projectType project.
Return ONLY valid JSON with this exact schema (no markdown fences):
{
  "plan": ["Step 1...", "Step 2..."],
  "summary": "Short summary of implemented code",
  "files": [
    { "path": "relative/path/to/file.ext", "content": "full file text" }
  ]
}
Rules:
- For ANDROID projects: include clean Kotlin code, XML layouts, AndroidManifest.xml updates or Gradle config if needed, minSdk 26, targetSdk 34, ViewBinding or standard findViewById with AndroidX AppCompat/Material.
- For WEBSITE projects: include responsive HTML5, modern CSS3, interactive ES6 JS, and Three.js (https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js) when 3D animation is requested.
- Never omit imports or leave TODO stubs.
""".trimIndent()

        val userPrompt = buildString {
            appendLine("Instruction: $userInstruction")
            appendLine("Project Type: $projectType")
            if (existingFilesPreview.isNotBlank()) {
                appendLine("Existing Project Context:")
                appendLine(existingFilesPreview.take(4000))
            }
        }

        callGeminiForJson(apiKey, "$systemInstruction\n\n$userPrompt")
    }

    suspend fun repairBuildErrors(
        projectDir: File,
        compilerLog: String,
        candidateFiles: Map<String, String>
    ): CodingPlanResult = withContext(Dispatchers.IO) {
        val apiKey = preferences.apiKey.trim()
        if (apiKey.isBlank()) {
            return@withContext CodingPlanResult(
                success = false,
                planSteps = emptyList(),
                files = emptyList(),
                summary = "Cannot run AI error analysis without Gemini API key.",
                usedAiApi = false,
                errorMessage = "NO_API_KEY"
            )
        }

        val filesSection = buildString {
            candidateFiles.entries.take(6).forEach { (path, content) ->
                appendLine("--- FILE: $path ---")
                appendLine(content.take(3500))
            }
        }

        val prompt = """
You are MYRA Autonomous Build Debugger.
Analyze the actual compiler/Gradle error log and fix the broken files cleanly.
Return ONLY valid JSON (no markdown fences):
{
  "plan": ["Identified error...", "Fixed..."],
  "summary": "Short explanation of the fix",
  "files": [
    { "path": "relative/path/to/fixed_file", "content": "complete corrected file content" }
  ]
}

COMPILER / GRADLE LOG:
${compilerLog.take(3500)}

RELEVANT SOURCE FILES:
$filesSection
""".trimIndent()

        callGeminiForJson(apiKey, prompt)
    }

    fun applyGeneratedFilesSafely(projectDir: File, files: List<GeneratedFile>): List<File> {
        val written = mutableListOf<File>()
        for (gf in files) {
            val target = WorkspaceGuard.resolveSafeFile(projectDir, gf.path) ?: continue
            if (target.exists()) {
                backupManager.backupFile(projectDir, target)
            }
            target.parentFile?.mkdirs()
            target.writeText(gf.content)
            written.add(target)
        }
        return written
    }

    private fun callGeminiForJson(apiKey: String, prompt: String): CodingPlanResult {
        return try {
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.25)
                    put("responseMimeType", "application/json")
                })
            }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return CodingPlanResult(
                        success = false,
                        planSteps = emptyList(),
                        files = emptyList(),
                        summary = "Gemini API returned HTTP ${resp.code}",
                        usedAiApi = true,
                        errorMessage = "HTTP ${resp.code}: ${raw.take(240)}"
                    )
                }
                val text = JSONObject(raw)
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    .orEmpty()

                val cleanedJson = stripCodeFences(text)
                val obj = JSONObject(cleanedJson)
                val planArr = obj.optJSONArray("plan") ?: JSONArray()
                val plan = (0 until planArr.length()).mapNotNull { planArr.optString(it).takeIf { s -> s.isNotBlank() } }
                val filesArr = obj.optJSONArray("files") ?: JSONArray()
                val files = mutableListOf<GeneratedFile>()
                for (i in 0 until filesArr.length()) {
                    val fObj = filesArr.optJSONObject(i) ?: continue
                    val p = fObj.optString("path").trim()
                    val c = fObj.optString("content")
                    if (p.isNotBlank() && c.isNotBlank()) {
                        files.add(GeneratedFile(p, c))
                    }
                }
                val summary = obj.optString("summary", "Generated ${files.size} source file(s).")
                CodingPlanResult(
                    success = files.isNotEmpty(),
                    planSteps = plan,
                    files = files,
                    summary = summary,
                    usedAiApi = true,
                    errorMessage = if (files.isEmpty()) "No files returned by AI" else null
                )
            }
        } catch (e: Exception) {
            CodingPlanResult(
                success = false,
                planSteps = emptyList(),
                files = emptyList(),
                summary = "AI coding request failed: ${e.message}",
                usedAiApi = true,
                errorMessage = e.message
            )
        }
    }

    private fun stripCodeFences(text: String): String {
        var s = text.trim()
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```").trim()
            if (s.endsWith("```")) {
                s = s.removeSuffix("```").trim()
            }
        }
        return s
    }
}
