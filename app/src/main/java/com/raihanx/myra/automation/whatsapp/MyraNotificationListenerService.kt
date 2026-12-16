package com.raihanx.myra.automation.whatsapp

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.raihanx.myra.JarvisApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Listens to incoming WhatsApp notifications and sends safe AI auto-replies via Android RemoteInput
 * when enabled in MYRA Settings and Notification Access permission is granted by the user.
 */
class MyraNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val lastReplyTimes = ConcurrentHashMap<String, Long>()

    companion object {
        private const val TAG = "MyraWhatsAppListener"
        private const val COOLDOWN_MS = 45_000L
        private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

        @Volatile
        var isConnected: Boolean = false
            private set

        fun isNotificationAccessEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            val target = ComponentName(context, MyraNotificationListenerService::class.java).flattenToString()
            return flat.split(':').any { it.equals(target, ignoreCase = true) || it.contains(context.packageName) }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        Log.i(TAG, "WhatsApp Notification Listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName !in WHATSAPP_PACKAGES) return

        val prefs = try { JarvisApp.instance.preferences } catch (_: Exception) { null } ?: return
        if (!prefs.isWhatsAppAutoReplyEnabled) return

        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val message = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (sender.isBlank() || message.isBlank()) return
        if (sender.equals("You", ignoreCase = true) || message.contains("messages from", ignoreCase = true)) return

        val replyAction = findReplyAction(notification) ?: return
        val now = System.currentTimeMillis()
        val lastAt = lastReplyTimes[sender] ?: 0L
        if (now - lastAt < COOLDOWN_MS) return
        lastReplyTimes[sender] = now

        scope.launch {
            val replyText = generateAutoReply(sender, message, prefs.apiKey, prefs.language)
            if (replyText.isNotBlank()) {
                sendRemoteInputReply(replyAction.first, replyAction.second, replyText)
            }
        }
    }

    private fun findReplyAction(notification: Notification): Pair<Notification.Action, RemoteInput>? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val remoteInputs = action.remoteInputs ?: continue
            for (ri in remoteInputs) {
                if (ri.allowFreeFormInput) {
                    return action to ri
                }
            }
        }
        return null
    }

    private fun sendRemoteInputReply(action: Notification.Action, remoteInput: RemoteInput, reply: String) {
        try {
            val intent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, reply)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
            action.actionIntent.send(this, 0, intent)
            Log.i(TAG, "Auto-replied to WhatsApp notification: $reply")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send WhatsApp auto-reply: ${e.message}")
        }
    }

    private fun generateAutoReply(sender: String, incomingMessage: String, apiKey: String, language: String): String {
        if (apiKey.isBlank()) {
            return "Hi $sender, I'm currently away and MYRA received your message. I'll get back to you shortly."
        }
        return try {
            val prompt = "You are MYRA, replying politely on WhatsApp on behalf of RaihanOfficial7. " +
                "Sender: $sender. Message: \"$incomingMessage\". " +
                "Language preference: $language. Write a concise, warm, natural 1-sentence reply without markdown."
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
            }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return "Hi $sender, MYRA noted your message and Raihan will reply shortly."
                }
                val body = resp.body?.string().orEmpty()
                val text = JSONObject(body)
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    .orEmpty()
                text.ifBlank { "Hi $sender, MYRA received your message and will notify Raihan." }
            }
        } catch (_: Exception) {
            "Hi $sender, MYRA received your message and will notify Raihan."
        }
    }
}
