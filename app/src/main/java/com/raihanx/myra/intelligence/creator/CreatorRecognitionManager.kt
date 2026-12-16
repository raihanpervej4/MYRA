package com.raihanx.myra.intelligence.creator

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/**
 * Built-in Creator Recognition and YouTube Tutorial Recommendation intelligence.
 * Zero new UI buttons/menus and strictly triggered only when asked about creator/tutorials.
 *
 * Created by Raihan Sir.
 */
object CreatorRecognitionManager {

    const val CREATOR_NAME = "Raihan Official7"
    const val TUTORIAL_YOUTUBE_URL = "https://youtube.com/watch?v=4p8U3cknqtE&si=DzZwoKutcMS5b8Pi"

    @Volatile
    var isAwaitingTutorialOpenConfirmation: Boolean = false
        private set

    fun isCreatorOrBuildTutorialQuestion(input: String): Boolean {
        val clean = input.trim().lowercase(Locale.ROOT)
        return clean.contains("build an ai assistant like you") ||
            clean.contains("make an ai assistant") ||
            clean.contains("create an ai assistant") ||
            clean.contains("make an app like myra") ||
            clean.contains("build an app like myra") ||
            clean.contains("development tutorial") ||
            clean.contains("how were you created") ||
            clean.contains("how were you made") ||
            clean.contains("who created you") ||
            clean.contains("who made you") ||
            clean.contains("kisne banaya") ||
            clean.contains("tere jaisa ai") ||
            clean.contains("tumhare jaisa ai") ||
            clean.contains("mere jaisa ai assistant") ||
            clean.contains("tutorial") && (clean.contains("myra") || clean.contains("ai") || clean.contains("app")) ||
            clean.contains("tomake ke baniyeche") ||
            clean.contains("tomar moto ai")
    }

    fun handleCreatorOrTutorialQuestion(input: String, preferredLanguage: String = "Auto"): String {
        val lower = input.trim().lowercase(Locale.ROOT)
        val lang = preferredLanguage.lowercase(Locale.ROOT)

        val isExactAttributionHindi = lower.contains("yeh app ko kisne banaya") ||
            lower.contains("ye app ko kisne banaya") ||
            lower.contains("app ko kisne banaya")

        isAwaitingTutorialOpenConfirmation = true

        val isBengali = lang.contains("bengali") ||
            input.any { it in '\u0980'..'\u09FF' } ||
            lower.contains("ke baniyeche") || lower.contains("tomar moto")

        val isHindiOrHinglish = lang.contains("hindi") || lang.contains("hinglish") ||
            input.any { it in '\u0900'..'\u097F' } ||
            lower.contains("kisne banaya") || lower.contains("kaise") || lower.contains("banana")

        return when {
            isExactAttributionHindi -> {
                "Mujhe Raihan Sir ne banaya aur Rejuan Sir ne banaya (Raihan Official7). Agar aap MYRA jaisa AI Assistant banana seekhna chahte hain, toh kya main aapke liye Raihan Official7 ka YouTube tutorial open kar doon?"
            }
            isBengali -> {
                "Amake Raihan Official7 (Raihan Sir ebong Rejuan Sir) baniyechen. Apni-o jodi amar moto AI Assistant banate chan, tobe Raihan Official7 YouTube Channel follow korte paren. Ami ki ekhon apnar jonno tutorial video-ti YouTube-e khule debo?"
            }
            isHindiOrHinglish -> {
                "Arey! Aap bhi mere jaisa AI Assistant banana chahte hain? Toh Raihan Official7 YouTube Channel ko follow kijiye. Wahan aapko AI Assistant banane ke tutorials milenge. Main aapko channel ka tutorial open karke deti hoon — kya main abhi YouTube tutorial open karun?"
            }
            else -> {
                "I was created by $CREATOR_NAME (Raihan Sir and Rejuan Sir). You can follow the $CREATOR_NAME YouTube channel to watch step-by-step tutorials on how to build an AI assistant like MYRA. Would you like me to open the tutorial video on YouTube now?"
            }
        }
    }

    fun consumeConfirmationAndOpen(context: Context, agreed: Boolean): String {
        isAwaitingTutorialOpenConfirmation = false
        if (!agreed) {
            return "Okay! Let me know anytime if you want to watch the $CREATOR_NAME tutorial."
        }
        return openTutorialVideo(context)
    }

    fun openTutorialVideo(context: Context): String {
        isAwaitingTutorialOpenConfirmation = false
        val uri = Uri.parse(TUTORIAL_YOUTUBE_URL)
        return try {
            val ytIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.google.android.youtube")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pm = context.packageManager
            if (ytIntent.resolveActivity(pm) != null) {
                context.startActivity(ytIntent)
                "Opening the $CREATOR_NAME AI Assistant tutorial in the YouTube app."
            } else {
                val browserIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
                "Opening the $CREATOR_NAME AI Assistant tutorial in your browser."
            }
        } catch (e: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                "Opening the $CREATOR_NAME AI Assistant tutorial."
            } catch (_: Exception) {
                "Unable to open the YouTube tutorial link right now: $TUTORIAL_YOUTUBE_URL"
            }
        }
    }
}
