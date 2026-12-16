package com.raihanx.myra.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

class ApkInstaller(private val context: Context) {

    sealed class InstallOutcome {
        object LaunchedInstaller : InstallOutcome()
        object NeedsInstallPermission : InstallOutcome()
        data class Failed(val reason: String) : InstallOutcome()
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildOfficialInstallIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
    }

    fun launchInstaller(apkFile: File): InstallOutcome {
        if (!apkFile.exists()) return InstallOutcome.Failed("Verified APK file not found.")
        if (!canRequestPackageInstalls()) {
            return InstallOutcome.NeedsInstallPermission
        }
        return try {
            context.startActivity(buildOfficialInstallIntent(apkFile))
            InstallOutcome.LaunchedInstaller
        } catch (e: Exception) {
            InstallOutcome.Failed("Failed to launch Android installer: ${e.message}")
        }
    }
}
