package com.raihanx.myra.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ChatTurn(
    val id: String = UUID.randomUUID().toString(),
    val userTranscript: String,
    val jarvisResponse: String,
    val timestamp: Long = System.currentTimeMillis(),
    val actionType: String? = null, // "TERMUX_BUILD_PLAN", "TERMUX_APK_READY"
    val taskId: String? = null,
    val apkPath: String? = null,
    val apkFileName: String? = null,
    val apkPackageName: String? = null,
    val apkBuildVariant: String? = null,
    val apkSizeLabel: String? = null,
    val buildProjectName: String? = null,
    val shoppingProductsJson: String? = null
) {
    val formattedTime: String
        get() {
            val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }
}
