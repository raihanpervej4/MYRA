package com.raihanx.myra.data.memory.timetravel

import org.json.JSONArray
import kotlin.math.sqrt

/**
 * Lightweight local 64-dimensional hashed token + trigram embedding for fast
 * offline semantic similarity search without extra network calls.
 */
object TimeTravelEmbeddings {
    private const val DIM = 64

    fun embed(text: String): FloatArray {
        val vec = FloatArray(DIM)
        val clean = text.lowercase()
            .replace(Regex("[^a-z0-9\\u0900-\\u097f\\u0980-\\u09ff\\s]"), " ")
            .trim()
        if (clean.isEmpty()) return vec

        val tokens = clean.split(Regex("\\s+")).filter { it.length >= 2 }
        for (tok in tokens) {
            val idx = (tok.hashCode() and 0x7FFFFFFF) % DIM
            vec[idx] += 2.0f
            if (tok.length >= 3) {
                for (i in 0..tok.length - 3) {
                    val tri = tok.substring(i, i + 3)
                    val tIdx = (tri.hashCode() and 0x7FFFFFFF) % DIM
                    vec[tIdx] += 1.0f
                }
            }
        }
        var norm = 0f
        for (v in vec) norm += v * v
        val denom = sqrt(norm)
        if (denom > 1e-6f) {
            for (i in vec.indices) vec[i] /= denom
        }
        return vec
    }

    fun toJson(vec: FloatArray): String {
        val arr = JSONArray()
        for (v in vec) arr.put(v.toDouble())
        return arr.toString()
    }

    fun fromJson(json: String): FloatArray {
        if (json.isBlank()) return FloatArray(DIM)
        return try {
            val arr = JSONArray(json)
            FloatArray(arr.length()) { i -> arr.getDouble(i).toFloat() }
        } catch (_: Exception) {
            FloatArray(DIM)
        }
    }

    fun cosine(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        if (len == 0) return 0f
        var dot = 0f
        for (i in 0 until len) dot += a[i] * b[i]
        return dot.coerceIn(0f, 1f)
    }

    fun extractKeywords(text: String): String {
        val stop = setOf(
            "the", "and", "for", "that", "this", "with", "from", "have", "what", "when",
            "where", "which", "about", "your", "mine", "mera", "meri", "karo", "hum", "kya", "tha"
        )
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in stop }
            .distinct()
            .take(16)
            .joinToString(",")
    }
}
