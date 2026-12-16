package com.raihanx.myra.updater

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.raihanx.myra.R
import com.raihanx.myra.ui.home.MainActivity
import java.io.File

class UpdateNotificationHelper(private val context: Context) {

    companion object {
        private const val CHANNEL_ID = "myra_app_updates"
        private const val NOTIF_ID_AVAILABLE = 4001
        private const val NOTIF_ID_DOWNLOAD = 4002
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "MYRA App Updates",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifications for MYRA GitHub Releases and APK installation"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun showUpdateAvailable(metadata: UpdateMetadata) {
        if (!canPostNotifications()) return
        ensureChannel()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("trigger_update_check", true)
        }
        val pi = PendingIntent.getActivity(
            context,
            101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sparkle)
            .setContentTitle("MYRA Update Available (v${metadata.versionName})")
            .setContentText(metadata.releaseTitle)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_AVAILABLE, notif)
    }

    fun showDownloadProgress(versionName: String, percent: Int, downloadedText: String) {
        if (!canPostNotifications()) return
        ensureChannel()
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sparkle)
            .setContentTitle("Downloading MYRA v$versionName")
            .setContentText(downloadedText)
            .setProgress(100, percent, percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_DOWNLOAD, notif)
    }

    fun showDownloadCompleted(versionName: String, apkFile: File) {
        if (!canPostNotifications()) return
        ensureChannel()
        val installer = ApkInstaller(context)
        val installIntent = if (installer.canRequestPackageInstalls()) {
            installer.buildOfficialInstallIntent(apkFile)
        } else {
            installer.buildInstallPermissionIntent()
        }
        val pi = PendingIntent.getActivity(
            context,
            102,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sparkle)
            .setContentTitle("MYRA v$versionName Ready to Install")
            .setContentText("APK verified. Tap to install update.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_DOWNLOAD, notif)
    }

    fun showUpdateFailed(reason: String) {
        if (!canPostNotifications()) return
        ensureChannel()
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle("MYRA Update Failed")
            .setContentText(reason)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_DOWNLOAD, notif)
    }

    fun cancelDownloadNotification() {
        NotificationManagerCompat.from(context).cancel(NOTIF_ID_DOWNLOAD)
    }
}
