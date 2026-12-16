package com.raihanx.myra.data.contacts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.min

/**
 * Local storage & smart multilingual recognition engine for MYRA Personal Contacts.
 * Keeps all personal contacts in private Room storage and resolves spoken/typed names across
 * English, Bengali, Hindi, and Hinglish without uploading contact data externally.
 *
 * Created by Raihan Sir.
 */
class PersonalContactRepository(
    private val dao: PersonalContactDao
) {
    sealed class SaveResult {
        data class Saved(val contact: PersonalContactEntity, val updatedExisting: Boolean) : SaveResult()
        data class ValidationError(val reason: String) : SaveResult()
        data class DuplicateConflict(val existing: PersonalContactEntity) : SaveResult()
    }

    sealed class LookupResult {
        data class Single(val contact: PersonalContactEntity) : LookupResult()
        data class Multiple(val candidates: List<PersonalContactEntity>) : LookupResult()
        object None : LookupResult()
    }

    fun observeAll(): Flow<List<PersonalContactEntity>> = dao.observeAll()

    suspend fun getAll(): List<PersonalContactEntity> = withContext(Dispatchers.IO) {
        dao.getAll()
    }

    suspend fun saveContact(
        existingId: String? = null,
        rawName: String,
        rawPhone: String,
        rawAliases: String = "",
        rawNotes: String = ""
    ): SaveResult = withContext(Dispatchers.IO) {
        val cleanName = rawName.trim().replace(Regex("\\s+"), " ")
        if (cleanName.isBlank()) {
            return@withContext SaveResult.ValidationError("Please enter a contact name.")
        }

        val validatedPhone = validateAndNormalizePhone(rawPhone)
            ?: return@withContext SaveResult.ValidationError(
                "Please enter a valid phone number (at least 5 digits, optional leading +)."
            )

        val cleanAliases = rawAliases
            .split(',', ';', '|')
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(cleanName, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(", ")

        val existingWithSamePhone = dao.findByNormalizedPhone(validatedPhone.normalizedKey)
        if (existingWithSamePhone != null && existingWithSamePhone.id != existingId) {
            return@withContext SaveResult.DuplicateConflict(existingWithSamePhone)
        }

        val existingById = existingId?.let { dao.getById(it) }
        val now = System.currentTimeMillis()
        val entity = if (existingById != null) {
            existingById.copy(
                name = cleanName,
                phoneNumber = validatedPhone.formattedDisplay,
                normalizedPhone = validatedPhone.normalizedKey,
                aliases = cleanAliases,
                notes = rawNotes.trim(),
                updatedAt = now
            )
        } else {
            PersonalContactEntity(
                name = cleanName,
                phoneNumber = validatedPhone.formattedDisplay,
                normalizedPhone = validatedPhone.normalizedKey,
                aliases = cleanAliases,
                notes = rawNotes.trim(),
                createdAt = now,
                updatedAt = now
            )
        }

        dao.upsert(entity)
        SaveResult.Saved(entity, updatedExisting = existingById != null)
    }

    suspend fun deleteContact(id: String) = withContext(Dispatchers.IO) {
        dao.deleteById(id)
    }

    suspend fun resolveQuery(query: String): LookupResult = withContext(Dispatchers.IO) {
        val all = dao.getAll()
        matchContacts(query, all)
    }

    data class ValidatedPhone(
        val formattedDisplay: String,
        val normalizedKey: String
    )

    companion object {
        private val KINSHIP_ALIASES = listOf(
            setOf("baba", "papa", "father", "dad", "daddy", "abbu", "abba", "bapi"),
            setOf("ma", "maa", "mom", "mother", "mummy", "ammi", "ammu", "mommy"),
            setOf("kaku", "chacha", "uncle", "chachu", "jethu", "mama", "mamu"),
            setOf("bhai", "bro", "brother", "dada", "bhaiya"),
            setOf("didi", "sis", "sister", "apu", "behen")
        )

        fun validateAndNormalizePhone(raw: String): ValidatedPhone? {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return null
            if (!trimmed.all { it.isDigit() || it in setOf('+', '-', ' ', '(', ')') }) {
                return null
            }
            val hasPlus = trimmed.startsWith("+")
            val digits = trimmed.filter { it.isDigit() }
            if (digits.length < 5 || digits.length > 16) return null

            val display = if (hasPlus) "+$digits" else trimmed.replace(Regex("\\s+"), " ")
            // Deduplicate numbers regardless of spacing/dashes or country prefix formatting
            val key = if (digits.length >= 10) digits.takeLast(10) else digits
            return ValidatedPhone(formattedDisplay = display, normalizedKey = key)
        }

        /**
         * Formats a saved phone number for WhatsApp API (`digits` without `+` or spaces).
         */
        fun formatForWhatsApp(rawPhone: String): String {
            val trimmed = rawPhone.trim()
            val digits = trimmed.filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            return when {
                trimmed.startsWith("+") -> digits
                // Bangladesh 11-digit mobile number starting with 01...
                digits.length == 11 && digits.startsWith("01") -> "88$digits"
                // India 11-digit number with leading trunk 0
                digits.length == 11 && digits.startsWith("0") -> "91${digits.substring(1)}"
                // 10-digit number -> default 91 if no country code provided
                digits.length == 10 -> "91$digits"
                else -> digits
            }
        }

        /**
         * Cleans multilingual fillers, honorifics, and action phrasing around a contact name.
         */
        fun cleanContactQuery(raw: String): String {
            var q = raw.trim().lowercase(Locale.ROOT)
            val prefixes = listOf(
                "find ", "search ", "show ", "get ",
                "message ", "send message to ", "send a whatsapp message to ",
                "send whatsapp message to ", "send whatsapp to ", "whatsapp message ",
                "whatsapp video call ", "whatsapp call ", "whatsapp ",
                "make a phone call to ", "make a call to ", "phone call to ",
                "open contact ", "open ", "call to ", "call ", "phone ", "dial ",
                "contact ", "to ", "my ", "please "
            )
            val suffixes = listOf(
                "'s phone number", "'s number", " phone number", " number",
                " ka phone number", " ka number", " ki number",
                " er number", " র নম্বর", " এর নম্বর",
                " ko whatsapp video call karo", " ko whatsapp call karo",
                " ko whatsapp message bhejo", " ko whatsapp message karo",
                " ko message bhejo", " ko whatsapp karo", " ko whatsapp",
                " ko call karo", " ko call lagao", " ko phone karo", " ko phone lagao",
                " ke call koro", " ke phone koro", " ke message pathao",
                " কে কল করো", " কে ফোন করো", " কে মেসেজ পাঠাও",
                " को फोन करो", " को कॉल करो", " को व्हाट्सएप करो",
                " को मैसेज भेजो", " का नंबर",
                " ko message karo", " ko message", " ko call", " ko phone",
                " ke paas", " ko", " ke", " karo", " koro", " lagao", " bhejo", " pathao"
            )
            var changed = true
            while (changed) {
                changed = false
                for (prefix in prefixes) {
                    if (q.startsWith(prefix)) {
                        q = q.removePrefix(prefix).trim()
                        changed = true
                    }
                }
                for (suffix in suffixes) {
                    if (q.endsWith(suffix)) {
                        q = q.removeSuffix(suffix).trim()
                        changed = true
                    }
                }
            }
            return q.trim('\'', '"', '.', ',', '?', '!')
        }

        /**
         * Translates Bengali and Devanagari words phonetically into ASCII/Latin so saved Latin names
         * (e.g., "Baba", "Kaku", "Rakib") match speech input across Bengali/Hindi scripts too.
         */
        fun normalizeIndicAndLatin(text: String): String {
            val cleaned = text.trim().lowercase(Locale.ROOT)
            val directMap = mapOf(
                "বাবা" to "baba", "পাপা" to "papa", "কাকু" to "kaku", "মামা" to "mama",
                "ভাই" to "bhai", "বন্ধু" to "friend", "মা" to "ma", "আম্মু" to "ammu",
                "আব্বু" to "abbu", "দিদি" to "didi", "দাদা" to "dada",
                "बाबा" to "baba", "पापा" to "papa", "काकू" to "kaku", "मामा" to "mama",
                "भाई" to "bhai", "दोस्त" to "friend", "माँ" to "ma", "मां" to "ma",
                "अब्बू" to "abbu", "दीदी" to "didi", "चाचा" to "chacha", "रकीब" to "rakib"
            )
            directMap[cleaned]?.let { return it }

            val words = cleaned.split(Regex("\\s+")).map { word ->
                directMap[word] ?: transliterateWord(word)
            }
            return words.joinToString(" ").trim()
        }

        private fun transliterateWord(word: String): String {
            val nfcWord = java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFC)
            var hasIndic = false
            for (ch in nfcWord) {
                if (ch in '\u0900'..'\u097F' || ch in '\u0980'..'\u09FF') {
                    hasIndic = true
                    break
                }
            }
            if (!hasIndic) return nfcWord

            val sb = StringBuilder()
            val chars = nfcWord.toCharArray()
            var i = 0
            while (i < chars.size) {
                val c = chars[i]
                val next = chars.getOrNull(i + 1)
                val mappedConsonant = INDIC_CONSONANTS[c]
                if (mappedConsonant != null) {
                    sb.append(mappedConsonant)
                    val matra = next?.let { INDIC_MATRAS[it] }
                    when {
                        next == '\u09CD' || next == '\u094D' -> i += 2 // virama suppresses vowel
                        matra != null -> {
                            sb.append(matra)
                            i += 2
                        }
                        else -> {
                            // Inherent 'a' unless final character of word (schwa drop in Hindi/Bengali)
                            if (i < chars.size - 1) sb.append('a')
                            i += 1
                        }
                    }
                } else {
                    val vowel = INDIC_VOWELS[c]
                    if (vowel != null) {
                        sb.append(vowel)
                    } else if (c.isLetterOrDigit()) {
                        sb.append(c)
                    }
                    i += 1
                }
            }
            return sb.toString()
        }

        private val INDIC_VOWELS = mapOf(
            // Bengali
            'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u", 'ঊ' to "u",
            'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
            // Devanagari
            'अ' to "a", 'आ' to "a", 'इ' to "i", 'ई' to "i", 'उ' to "u", 'ऊ' to "u",
            'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au"
        )

        private val INDIC_MATRAS = mapOf(
            // Bengali
            'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u",
            'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou", 'ং' to "ng", 'ঁ' to "n",
            // Devanagari
            'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
            'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ं' to "n", 'ँ' to "n"
        )

        private val INDIC_CONSONANTS = mapOf(
            // Bengali
            'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
            'চ' to "ch", 'ছ' to "ch", 'জ' to "j", 'ঝ' to "jh", 'ট' to "t", 'ঠ' to "th",
            'ড' to "d", 'ঢ' to "dh", 'ণ' to "n", 'ত' to "t", 'থ' to "th", 'দ' to "d",
            'ধ' to "dh", 'ন' to "n", 'প' to "p", 'ফ' to "f", 'ব' to "b", 'ভ' to "bh",
            'ম' to "m", 'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh",
            'স' to "s", 'হ' to "h", '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y", 'ৎ' to "t",
            // Devanagari
            'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh",
            'च' to "ch", 'छ' to "ch", 'ज' to "j", 'झ' to "jh", 'ट' to "t", 'ठ' to "th",
            'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d",
            'ध' to "dh", 'न' to "n", 'प' to "p", 'फ' to "f", 'ब' to "b", 'भ' to "bh",
            'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
            'ष' to "sh", 'स' to "s", 'ह' to "h", '\u0958' to "k", '\u095B' to "z", '\u095E' to "f"
        )

        fun matchContacts(rawQuery: String, contacts: List<PersonalContactEntity>): LookupResult {
            if (contacts.isEmpty()) return LookupResult.None
            val cleaned = cleanContactQuery(rawQuery)
            if (cleaned.isBlank()) return LookupResult.None
            val normQuery = normalizeIndicAndLatin(cleaned)

            fun aliasesOf(c: PersonalContactEntity): List<String> =
                c.aliases.split(',', ';', '|')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }

            // 1. Exact case-insensitive match on Contact Name
            val exactName = contacts.filter {
                it.name.equals(cleaned, ignoreCase = true) ||
                    normalizeIndicAndLatin(it.name) == normQuery
            }
            if (exactName.size == 1) return LookupResult.Single(exactName.first())
            if (exactName.size > 1) return LookupResult.Multiple(exactName)

            // 2. Exact match on saved Nickname / Alias
            val exactAlias = contacts.filter { c ->
                aliasesOf(c).any { alias ->
                    alias.equals(cleaned, ignoreCase = true) ||
                        normalizeIndicAndLatin(alias) == normQuery
                }
            }
            if (exactAlias.size == 1) return LookupResult.Single(exactAlias.first())
            if (exactAlias.size > 1) return LookupResult.Multiple(exactAlias)

            // 3. Word-boundary or prefix match on Name or Aliases
            val prefixOrWord = contacts.filter { c ->
                val terms = listOf(c.name) + aliasesOf(c)
                terms.any { term ->
                    val tokens = normalizeIndicAndLatin(term).split(Regex("[\\s._-]+")).filter { it.isNotBlank() }
                    tokens.any { tok -> tok == normQuery || (normQuery.length >= 2 && tok.startsWith(normQuery)) }
                }
            }
            if (prefixOrWord.size == 1) return LookupResult.Single(prefixOrWord.first())
            if (prefixOrWord.size > 1) return LookupResult.Multiple(prefixOrWord)

            // 4. Built-in kinship cluster match ONLY when no distinct individual matched above
            // (Note: "Mama" is separate from "Baba"; cluster only groups genuine synonyms like Papa<->Baba)
            val cluster = KINSHIP_ALIASES.firstOrNull { normQuery in it }
            if (cluster != null) {
                val kinMatches = contacts.filter { c ->
                    val terms = (listOf(c.name) + aliasesOf(c))
                        .flatMap { normalizeIndicAndLatin(it).split(Regex("[\\s._-]+")) }
                        .filter { it.isNotBlank() }
                    terms.any { it in cluster }
                }
                if (kinMatches.size == 1) return LookupResult.Single(kinMatches.first())
                if (kinMatches.size > 1) return LookupResult.Multiple(kinMatches)
            }

            // 5. Fuzzy Levenshtein similarity across Name and Aliases
            val scored = contacts.mapNotNull { c ->
                val bestScore = (listOf(c.name) + aliasesOf(c))
                    .maxOfOrNull { similarity(normQuery, normalizeIndicAndLatin(it)) } ?: 0f
                if (bestScore >= 0.72f) c to bestScore else null
            }.sortedByDescending { it.second }

            return when {
                scored.isEmpty() -> LookupResult.None
                scored.size == 1 -> LookupResult.Single(scored.first().first)
                scored.first().second - scored[1].second >= 0.15f -> LookupResult.Single(scored.first().first)
                else -> LookupResult.Multiple(scored.take(4).map { it.first })
            }
        }

        private fun similarity(a: String, b: String): Float {
            val longer = if (a.length >= b.length) a else b
            val shorter = if (a.length >= b.length) b else a
            if (longer.isEmpty()) return 1.0f
            val dist = levenshtein(longer, shorter)
            return (longer.length - dist).toFloat() / longer.length.toFloat()
        }

        private fun levenshtein(lhs: CharSequence, rhs: CharSequence): Int {
            var cost = IntArray(lhs.length + 1) { it }
            var newCost = IntArray(lhs.length + 1) { 0 }
            for (i in 1..rhs.length) {
                newCost[0] = i
                for (j in 1..lhs.length) {
                    val match = if (lhs[j - 1] == rhs[i - 1]) 0 else 1
                    newCost[j] = min(min(cost[j] + 1, newCost[j - 1] + 1), cost[j - 1] + match)
                }
                val tmp = cost
                cost = newCost
                newCost = tmp
            }
            return cost[lhs.length]
        }
    }
}
