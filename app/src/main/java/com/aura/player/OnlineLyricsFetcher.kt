package com.aura.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

object OnlineLyricsFetcher {

    private const val USER_AGENT = "AuraPlayer/1.0 (https://teukurafa.github.io/auraplayer-policy/)"

    data class FetchResult(
        val lrcText: String,
        val isSynced: Boolean,
        val matchedTitle: String,
        val matchedArtist: String
    )

    /**
     * Mencari lirik di LRCLIB:
     * 1. Coba /api/get (pencocokan presisi judul + artis + durasi)
     * 2. Jika 404 / gagal, fallback ke /api/search dan pilih selisih durasi terdekat
     */
    suspend fun fetchFromLrcLib(
        title: String,
        artist: String,
        durationMs: Long = 0L
    ): Result<FetchResult> = withContext(Dispatchers.IO) {
        try {
            val cleanTitle = cleanQuery(title)
            val cleanArtist = cleanArtist(artist)
            val durationSec = if (durationMs > 0L) (durationMs / 1000L).toInt() else 0

            if (cleanTitle.isBlank()) {
                return@withContext Result.failure(Exception("Judul lagu kosong"))
            }

            // 1. Pencarian presisi: /api/get
            val getParams = buildString {
                append("track_name=").append(enc(cleanTitle))
                if (cleanArtist.isNotBlank()) {
                    append("&artist_name=").append(enc(cleanArtist))
                }
                if (durationSec > 0) {
                    append("&duration=").append(durationSec)
                }
            }
            val exactObj = httpGetJsonObject("https://lrclib.net/api/get?$getParams")
            if (exactObj != null) {
                val parsed = parseCandidate(exactObj)
                if (parsed != null) return@withContext Result.success(parsed)
            }

            // 2. Fallback: /api/search
            val q = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
            val arr = httpGetJsonArray("https://lrclib.net/api/search?q=${enc(q)}")
            if (arr != null && arr.length() > 0) {
                var bestSynced: Pair<FetchResult, Int>? = null
                var bestPlain: Pair<FetchResult, Int>? = null

                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val candidate = parseCandidate(obj) ?: continue
                    val candDur = obj.optDouble("duration", 0.0).toInt()
                    val diff = if (durationSec > 0 && candDur > 0) abs(candDur - durationSec) else 999

                    if (candidate.isSynced) {
                        if (bestSynced == null || diff < bestSynced.second) {
                            bestSynced = candidate to diff
                        }
                    } else {
                        if (bestPlain == null || diff < bestPlain.second) {
                            bestPlain = candidate to diff
                        }
                    }
                }

                val winner = bestSynced?.first ?: bestPlain?.first
                if (winner != null) return@withContext Result.success(winner)
            }

            Result.failure(Exception("Lirik tidak ditemukan di LRCLIB"))
        } catch (e: Exception) {
            Result.failure(Exception("Gagal terhubung ke server lirik: ${e.message ?: "Error"}"))
        }
    }

    private fun parseCandidate(obj: JSONObject): FetchResult? {
        val synced = obj.optString("syncedLyrics", "").trim()
        val plain = obj.optString("plainLyrics", "").trim()
        val track = obj.optString("trackName", "")
        val artist = obj.optString("artistName", "")

        return when {
            synced.isNotEmpty() -> FetchResult(synced, true, track, artist)
            plain.isNotEmpty() -> FetchResult(plain, false, track, artist)
            else -> null
        }
    }

    private fun httpGetJsonObject(urlStr: String): JSONObject? {
        val conn = openConnection(urlStr)
        return try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(body)
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetJsonArray(urlStr: String): JSONArray? {
        val conn = openConnection(urlStr)
        return try {
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONArray(body)
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(urlStr: String): HttpURLConnection {
        return (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun cleanQuery(raw: String): String {
        return raw
            .replace(Regex("""^\d{1,3}[\s._-]+"""), "")
            .replace(Regex("""\([^)]*(official|audio|video|lyrics|lirik|hd|hq|mv|320|kbps|mp3|flac)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\[[^\]]*(official|audio|video|lyrics|lirik|hd|hq|mv|320|kbps|mp3|flac)[^\]]*]""", RegexOption.IGNORE_CASE), "")
            .replace("_", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun cleanArtist(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.equals("Unknown Artist", true) || cleaned.equals("<unknown>", true)) {
            return ""
        }
        return cleaned
    }
}
