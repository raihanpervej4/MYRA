package com.raihanx.myra.updater

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class ApkDownloader(
    private val context: Context,
    private val verifier: ApkSecurityVerifier
) {
    sealed class DownloadResult {
        data class Success(val apkFile: File, val reusedCached: Boolean) : DownloadResult()
        data class Failed(val reason: String, val cancelled: Boolean = false) : DownloadResult()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val activeCall = AtomicReference<Call?>(null)
    private val cancelled = AtomicBoolean(false)

    fun cancel() {
        cancelled.set(true)
        activeCall.getAndSet(null)?.cancel()
    }

    fun getUpdatesDir(): File {
        return File(context.filesDir, "myra_updates").apply { mkdirs() }
    }

    suspend fun downloadAndVerify(
        metadata: UpdateMetadata,
        installedVersionCode: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        cancelled.set(false)

        if (!UpdateMetadata.isTrustedGitHubUrl(metadata.apkUrl)) {
            return@withContext DownloadResult.Failed("Blocked untrusted download URL.")
        }

        val updatesDir = getUpdatesDir()
        val finalApk = File(updatesDir, "myra-update-${metadata.versionCode}.apk")
        val tempApk = File(updatesDir, "myra-update-${metadata.versionCode}.apk.part")

        // Reuse already downloaded & verified APK to avoid duplicate downloads
        if (finalApk.exists()) {
            val cachedVerify = verifier.verifyDownloadedApk(finalApk, metadata, installedVersionCode)
            if (cachedVerify.valid) {
                onProgress(finalApk.length(), finalApk.length(), 100)
                return@withContext DownloadResult.Success(finalApk, reusedCached = true)
            } else {
                finalApk.delete()
            }
        }

        // Check available internal storage before downloading
        val requiredBytes = (metadata.apkSizeBytes.takeIf { it > 0 } ?: (40L * 1024L * 1024L)) + 15L * 1024L * 1024L
        if (getAvailableBytes(updatesDir) < requiredBytes) {
            return@withContext DownloadResult.Failed("Insufficient internal storage space for update.")
        }

        try {
            val req = Request.Builder()
                .url(metadata.apkUrl)
                .header("User-Agent", "MYRA-Android-Updater")
                .build()
            val call = client.newCall(req)
            activeCall.set(call)

            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext DownloadResult.Failed("Download failed with HTTP ${resp.code}")
                }
                val finalRequestUrl = resp.request.url.toString()
                if (!UpdateMetadata.isTrustedGitHubUrl(finalRequestUrl)) {
                    return@withContext DownloadResult.Failed("Blocked redirect to untrusted host.")
                }

                val body = resp.body ?: return@withContext DownloadResult.Failed("Empty APK response body.")
                val total = if (body.contentLength() > 0) body.contentLength() else metadata.apkSizeBytes

                if (tempApk.exists()) tempApk.delete()
                val buf = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastReportedPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempApk).use { out ->
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            if (cancelled.get()) {
                                tempApk.delete()
                                return@withContext DownloadResult.Failed("Download cancelled.", cancelled = true)
                            }
                            out.write(buf, 0, read)
                            downloaded += read
                            val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(downloaded, total, pct)
                            }
                        }
                        out.flush()
                    }
                }

                if (!tempApk.renameTo(finalApk)) {
                    tempApk.copyTo(finalApk, overwrite = true)
                    tempApk.delete()
                }
            }

            // Mandatory security verification before exposing APK for installation
            val verify = verifier.verifyDownloadedApk(finalApk, metadata, installedVersionCode)
            if (!verify.valid) {
                finalApk.delete()
                return@withContext DownloadResult.Failed(verify.reason)
            }

            onProgress(finalApk.length(), finalApk.length(), 100)
            DownloadResult.Success(finalApk, reusedCached = false)
        } catch (e: Exception) {
            tempApk.delete()
            val isCancel = cancelled.get()
            DownloadResult.Failed(
                if (isCancel) "Download cancelled." else "Download failed: ${e.message}",
                cancelled = isCancel
            )
        } finally {
            activeCall.set(null)
        }
    }

    private fun getAvailableBytes(dir: File): Long {
        return try {
            val stat = StatFs(dir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }
}
