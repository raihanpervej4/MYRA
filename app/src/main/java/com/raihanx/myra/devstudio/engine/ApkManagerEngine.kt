package com.raihanx.myra.devstudio.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.raihanx.myra.devstudio.data.DevProjectRepository
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ApkManagerEngine(
    private val context: Context,
    private val repository: DevProjectRepository
) {
    data class ApkItem(
        val file: File,
        val appName: String,
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val sizeBytes: Long,
        val builtDate: String
    )

    fun listGeneratedApks(): List<ApkItem> {
        val candidates = mutableListOf<File>()
        repository.getApkOutputDir().listFiles()?.filter { it.isFile && it.extension.equals("apk", true) }?.let {
            candidates.addAll(it)
        }
        repository.getWorkspaceRoot().walkTopDown()
            .filter { it.isFile && it.extension.equals("apk", true) && !it.path.contains(".myra_backups") }
            .forEach { candidates.add(it) }

        val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
        return candidates.distinctBy { it.canonicalPath }
            .sortedByDescending { it.lastModified() }
            .map { file ->
                val info = getArchiveInfo(file.absolutePath)
                val pm = context.packageManager
                val appInfo = info?.applicationInfo?.apply {
                    sourceDir = file.absolutePath
                    publicSourceDir = file.absolutePath
                }
                val label = appInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                val pkg = info?.packageName ?: "unknown.package"
                val vName = info?.versionName ?: "1.0.0"
                val vCode = if (info != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                } else 1L
                ApkItem(
                    file = file,
                    appName = label,
                    packageName = pkg,
                    versionName = vName,
                    versionCode = vCode,
                    sizeBytes = file.length(),
                    builtDate = sdf.format(Date(file.lastModified()))
                )
            }
    }

    private fun getArchiveInfo(apkPath: String): PackageInfo? {
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkPath, 0)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun installApk(apkFile: File): Pair<Boolean, String> {
        if (!apkFile.exists()) return false to "APK file not found."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(permIntent)
            return false to "Please allow 'Install unknown apps' for MYRA, then tap Install again."
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true to "Launched Android Package Installer for ${apkFile.name}"
        } catch (e: Exception) {
            false to "Unable to start installer: ${e.message}"
        }
    }

    fun exportApk(apkFile: File): Pair<Boolean, String> {
        if (!apkFile.exists()) return false to "APK file not found."
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Export APK").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true to "Exporting ${apkFile.name}"
        } catch (e: Exception) {
            false to "Export failed: ${e.message}"
        }
    }

    fun deleteApk(apkFile: File): Boolean {
        return try {
            apkFile.exists() && apkFile.delete()
        } catch (_: Exception) {
            false
        }
    }
}
