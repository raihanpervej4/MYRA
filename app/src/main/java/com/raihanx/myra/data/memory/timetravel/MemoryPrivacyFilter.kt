package com.raihanx.myra.data.memory.timetravel

/**
 * Prevents passwords, OTPs, API keys, tokens, and private credentials from ever
 * entering persistent Time Travel Memory.
 */
object MemoryPrivacyFilter {

    private val sensitivePatterns = listOf(
        Regex("""AIza[0-9A-Za-z_-]{20,}"""),
        Regex("""gh[opusr]_[0-9A-Za-z]{20,}"""),
        Regex("""sk-[0-9A-Za-z]{20,}"""),
        Regex("""(?i)\b(password|passcode|pin\s+is|otp|one[-\s]?time\s+password|secret\s+key|bearer\s+[a-z0-9._-]+|cvv)\b"""),
        Regex("""\b\d{4}[\s-]?\d{4}[\s-]?\d{4}[\s-]?\d{4}\b""")
    )

    fun containsSensitiveCredential(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        return sensitivePatterns.any { it.containsMatchIn(clean) }
    }

    fun isInsignificantFiller(text: String): Boolean {
        val clean = text.trim().lowercase()
        if (clean.length < 6) return true
        val fillers = setOf(
            "ok", "okay", "hmm", "yes", "no", "haan", "theek hai",
            "hello", "hi", "hey myra", "myra", "thanks", "thank you", "bye"
        )
        return clean in fillers
    }
}
