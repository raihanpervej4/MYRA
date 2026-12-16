package com.raihanx.myra.automation.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.background.JarvisConversationService
import java.util.Calendar

/**
 * Proactive Smart Companion (Auto Speak) manager for contextual greetings,
 * battery alerts, and reminder prompts across Hindi, Bengali, and English.
 */
class SmartCompanionManager(private val context: Context) {

    private var isRegistered = false
    private var lastLowBatteryAlertAt = 0L

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val prefs = try { JarvisApp.instance.preferences } catch (_: Exception) { null } ?: return
            if (!prefs.isSmartCompanionEnabled || prefs.isSilentExecutionMode) return
            if (!JarvisConversationService.isSessionOn.value) return

            when (intent?.action) {
                Intent.ACTION_BATTERY_LOW -> {
                    val now = System.currentTimeMillis()
                    if (now - lastLowBatteryAlertAt > 10 * 60_000L) {
                        lastLowBatteryAlertAt = now
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        JarvisConversationService.sendTextMessage(
                            "[SYSTEM CONTEXT: Battery is low at ${level}%. Give a brief warm reminder to plug in the charger.]"
                        )
                    }
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    JarvisConversationService.sendTextMessage(
                        "[SYSTEM CONTEXT: Charger connected. Acknowledge briefly and warmly in 1 short sentence.]"
                    )
                }
            }
        }
    }

    fun start() {
        if (isRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_LOW)
            addAction(Intent.ACTION_POWER_CONNECTED)
        }
        context.registerReceiver(batteryReceiver, filter)
        isRegistered = true
    }

    fun stop() {
        if (!isRegistered) return
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {}
        isRegistered = false
    }

    fun buildGreetingSuggestion(userName: String): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val name = userName.ifBlank { "RaihanOfficial7" }
        return when {
            hour < 12 -> "Good morning, $name! What are we building today?"
            hour < 17 -> "Good afternoon, $name! Ready when you are."
            else -> "Good evening, $name! How can I help you tonight?"
        }
    }
}
