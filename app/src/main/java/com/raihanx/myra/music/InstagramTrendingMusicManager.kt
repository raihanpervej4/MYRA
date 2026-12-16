package com.raihanx.myra.music

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import com.raihanx.myra.data.preferences.AppPreferences
import com.raihanx.myra.util.ActivityLauncherHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Instagram Trending Music Discovery Manager.
 * Uses legitimate official Apple iTunes Chart/Search APIs and Gemini Search Grounding
 * (when configured), clearly labeling verified chart rankings vs grounded popular viral reports.
 * Never scrapes Instagram or fakes access to private internal Instagram APIs.
 *
 * Created by Raihan Sir.
 */
class InstagramTrendingMusicManager(
    private val context: Context,
    private val preferences: AppPreferences
) {
    enum class MusicCategory(val label: String) {
        REELS_VIRAL("Viral Reels Mix"),
        HINDI("Trending Hindi"),
        BENGALI("Trending Bengali"),
        ENGLISH("Trending English")
    }

    data class TrendingSongItem(
        val title: String,
        val artist: String,
        val popularityInfo: String, // e.g. "Verified Chart #3 • Official iTunes India"
        val sourceLabel: String,    // Clearly distinguishes verified charts vs grounded community recommendations
        val discoveryDate: String,
        val previewAudioUrl: String,
        val officialPlatformUrl: String,
        val categoryTag: String
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private var mediaPlayer: MediaPlayer? = null
    @Volatile
    private var currentlyPlayingUrl: String? = null

    private fun todayDate(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    suspend fun discoverByCategory(category: MusicCategory): List<TrendingSongItem> = withContext(Dispatchers.IO) {
        val date = todayDate()
        when (category) {
            MusicCategory.HINDI -> {
                val searchList = queryItunesSongs("top hindi hits bollywood viral", "in", 12, "Verified iTunes Catalog + Hindi Popular", date, "Hindi")
                enrichWithGroundedReels("trending hindi Instagram Reels songs", searchList, date, "Hindi")
            }
            MusicCategory.BENGALI -> {
                val searchList = queryItunesSongs("bengali hits latest viral", "in", 12, "Verified iTunes Catalog + Bengali Popular", date, "Bengali")
                enrichWithGroundedReels("trending bengali Instagram Reels songs", searchList, date, "Bengali")
            }
            MusicCategory.ENGLISH -> {
                val usCharts = queryItunesTopChartsRss("us", 15, "Verified Official US Top Charts", date, "English")
                if (usCharts.isNotEmpty()) usCharts
                else queryItunesSongs("top english pop viral hits", "us", 12, "Verified iTunes Catalog", date, "English")
            }
            MusicCategory.REELS_VIRAL -> {
                val indiaCharts = queryItunesTopChartsRss("in", 15, "Verified Official India Top Charts", date, "Reels / India")
                enrichWithGroundedReels("currently viral Instagram Reels trending songs India", indiaCharts, date, "Reels")
            }
        }
    }

    suspend fun searchSongs(query: String): List<TrendingSongItem> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext emptyList()
        val date = todayDate()
        queryItunesSongs(clean, "in", 15, "Verified iTunes Music Search", date, "Search")
    }

    private fun queryItunesTopChartsRss(
        country: String,
        limit: Int,
        sourceLabel: String,
        date: String,
        categoryTag: String
    ): List<TrendingSongItem> {
        return try {
            val url = "https://itunes.apple.com/$country/rss/topsongs/limit=$limit/json"
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string().orEmpty()
                val entries = JSONObject(raw).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
                val out = mutableListOf<TrendingSongItem>()
                for (i in 0 until entries.length()) {
                    val e = entries.optJSONObject(i) ?: continue
                    val title = e.optJSONObject("im:name")?.optString("label").orEmpty()
                    val artist = e.optJSONObject("im:artist")?.optString("label").orEmpty()
                    val genre = e.optJSONObject("category")?.optJSONObject("attributes")?.optString("label").orEmpty()
                    val linkArr = e.optJSONArray("link")
                    var previewUrl = ""
                    var pageUrl = ""
                    if (linkArr != null) {
                        for (j in 0 until linkArr.length()) {
                            val attrs = linkArr.optJSONObject(j)?.optJSONObject("attributes") ?: continue
                            val rel = attrs.optString("rel")
                            val type = attrs.optString("type")
                            val href = attrs.optString("href")
                            if (rel == "enclosure" && type.contains("audio")) previewUrl = href
                            if (rel == "alternate") pageUrl = href
                        }
                    }
                    if (title.isNotBlank()) {
                        out.add(
                            TrendingSongItem(
                                title = title,
                                artist = artist.ifBlank { "Unknown Artist" },
                                popularityInfo = "Chart Rank #${i + 1}${if (genre.isNotBlank()) " • $genre" else ""}",
                                sourceLabel = sourceLabel,
                                discoveryDate = date,
                                previewAudioUrl = previewUrl,
                                officialPlatformUrl = pageUrl,
                                categoryTag = categoryTag
                            )
                        )
                    }
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun queryItunesSongs(
        term: String,
        country: String,
        limit: Int,
        sourceLabel: String,
        date: String,
        categoryTag: String
    ): List<TrendingSongItem> {
        return try {
            val encoded = URLEncoder.encode(term, "UTF-8")
            val url = "https://itunes.apple.com/search?term=$encoded&country=$country&media=music&entity=song&limit=$limit"
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val results = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results") ?: return emptyList()
                val out = mutableListOf<TrendingSongItem>()
                for (i in 0 until results.length()) {
                    val o = results.optJSONObject(i) ?: continue
                    val title = o.optString("trackName").trim()
                    val artist = o.optString("artistName").trim()
                    val album = o.optString("collectionName").trim()
                    val preview = o.optString("previewUrl").trim()
                    val viewUrl = o.optString("trackViewUrl").trim()
                    if (title.isNotBlank()) {
                        out.add(
                            TrendingSongItem(
                                title = title,
                                artist = artist.ifBlank { "Unknown Artist" },
                                popularityInfo = if (album.isNotBlank()) "Official Track • $album" else "Official Catalog Match",
                                sourceLabel = sourceLabel,
                                discoveryDate = date,
                                previewAudioUrl = preview,
                                officialPlatformUrl = viewUrl,
                                categoryTag = categoryTag
                            )
                        )
                    }
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun enrichWithGroundedReels(
        query: String,
        baseline: List<TrendingSongItem>,
        date: String,
        categoryTag: String
    ): List<TrendingSongItem> {
        val apiKey = preferences.apiKey.trim()
        if (apiKey.isBlank()) return baseline

        val viralTitles = fetchGroundedViralTrackTitles(apiKey, query)
        if (viralTitles.isEmpty()) return baseline

        val merged = mutableListOf<TrendingSongItem>()
        for (pair in viralTitles.take(5)) {
            val matched = queryItunesSongs("${pair.first} ${pair.second}".trim(), "in", 1, "Grounded Viral Trend + Official iTunes", date, categoryTag)
                .firstOrNull()
            if (matched != null) {
                merged.add(
                    matched.copy(
                        popularityInfo = "Popular Viral Reels Trend • ${matched.popularityInfo}",
                        sourceLabel = "Grounded Public Viral Report + iTunes Audio"
                    )
                )
            }
        }
        return (merged + baseline).distinctBy { "${it.title.lowercase()}|${it.artist.lowercase()}" }
    }

    private fun fetchGroundedViralTrackTitles(apiKey: String, query: String): List<Pair<String, String>> {
        return try {
            val prompt = """
Find up to 5 real songs widely reported in public music charts/articles for: "$query".
Never claim private Instagram internal API access. Return ONLY valid JSON array:
[{"title":"Song Name","artist":"Artist Name"}]
            """.trimIndent()
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            }
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return emptyList()
                val text = JSONObject(r.body?.string().orEmpty())
                    .optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                    ?.optString("text").orEmpty()
                val start = text.indexOf('[')
                val end = text.lastIndexOf(']')
                if (start < 0 || end <= start) return emptyList()
                val arr = JSONArray(text.substring(start, end + 1))
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val t = o.optString("title").trim()
                    val a = o.optString("artist").trim()
                    if (t.isNotBlank()) t to a else null
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun togglePreview(song: TrendingSongItem, onStateChanged: (Boolean, String) -> Unit) {
        if (song.previewAudioUrl.isBlank()) {
            onStateChanged(false, "Official 30s preview audio is unavailable for this track.")
            return
        }
        if (currentlyPlayingUrl == song.previewAudioUrl && mediaPlayer?.isPlaying == true) {
            stopPreview()
            onStateChanged(false, "Paused preview.")
            return
        }
        stopPreview()
        try {
            currentlyPlayingUrl = song.previewAudioUrl
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(song.previewAudioUrl)
                setOnPreparedListener {
                    it.start()
                    onStateChanged(true, "Playing official 30s preview: ${song.title}")
                }
                setOnCompletionListener {
                    currentlyPlayingUrl = null
                    onStateChanged(false, "Preview finished.")
                }
                setOnErrorListener { _, _, _ ->
                    currentlyPlayingUrl = null
                    onStateChanged(false, "Unable to stream preview.")
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            currentlyPlayingUrl = null
            onStateChanged(false, "Preview failed: ${e.message}")
        }
    }

    fun stopPreview() {
        currentlyPlayingUrl = null
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    fun openOnInstagramOrMusicPlatform(song: TrendingSongItem): String {
        val searchTerm = URLEncoder.encode("${song.title} ${song.artist}".trim(), "UTF-8")
        return try {
            val ytMusicOrAudioUrl = if (song.officialPlatformUrl.startsWith("https://")) {
                song.officialPlatformUrl
            } else {
                "https://www.youtube.com/results?search_query=$searchTerm+instagram+reels+audio"
            }
            val igInstalled = runCatching {
                context.packageManager.getPackageInfo("com.instagram.android", 0)
                true
            }.getOrDefault(false)

            val intent = if (igInstalled && song.officialPlatformUrl.isBlank()) {
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/explore/search/keyword/?q=$searchTerm")).apply {
                    setPackage("com.instagram.android")
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(ytMusicOrAudioUrl))
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            ActivityLauncherHelper.startActivitySafely(context, intent)
            "Opening ${song.title} on ${if (intent.`package` == "com.instagram.android") "Instagram" else "authorized music platform"}."
        } catch (e: Exception) {
            "Could not open platform link: ${e.message}"
        }
    }
}
