package com.aura.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object MediaCache {
    private const val PREFS_NAME = "aura_media_cache"
    private const val KEY_MEDIA_LIST = "cached_media"
    private const val KEY_CACHE_VERSION = "cache_version"
    private const val KEY_LAST_SCAN = "last_scan_time"
    private const val CURRENT_VERSION = 1

    fun save(context: Context, mediaList: List<ScannedMedia>) {
        try {
            val jsonArray = JSONArray()
            mediaList.forEach { media ->
                val json = JSONObject().apply {
                    put("id", media.id)
                    put("title", media.title)
                    put("artist", media.artist)
                    put("album", media.album)
                    put("uri", media.uri)
                    put("path", media.path)
                    put("isVideo", media.isVideo)
                    put("durationMs", media.durationMs)
                    put("albumArtUri", media.albumArtUri ?: JSONObject.NULL)
                    put("sizeBytes", media.sizeBytes)
                    put("dateAdded", media.dateAdded)
                    put("thumbnailPath", media.thumbnailPath ?: JSONObject.NULL)
                }
                jsonArray.put(json)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_MEDIA_LIST, jsonArray.toString())
                .putInt(KEY_CACHE_VERSION, CURRENT_VERSION)
                .putLong(KEY_LAST_SCAN, System.currentTimeMillis())
                .apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun load(context: Context): List<ScannedMedia>? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val version = prefs.getInt(KEY_CACHE_VERSION, 0)
            if (version != CURRENT_VERSION) return null

            val json = prefs.getString(KEY_MEDIA_LIST, null) ?: return null
            val jsonArray = JSONArray(json)
            val mediaList = ArrayList<ScannedMedia>(jsonArray.length())

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                mediaList.add(
                    ScannedMedia(
                        id = obj.optLong("id", 0L),
                        title = obj.optString("title", "Unknown"),
                        artist = obj.optString("artist", "Unknown Artist"),
                        album = obj.optString("album", "Unknown Album"),
                        uri = obj.optString("uri", ""),
                        path = obj.optString("path", ""),
                        isVideo = obj.optBoolean("isVideo", false),
                        durationMs = obj.optLong("durationMs", 0L),
                        albumArtUri = if (obj.isNull("albumArtUri")) null else obj.optString("albumArtUri", null),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        dateAdded = obj.optLong("dateAdded", 0L),
                        thumbnailPath = if (obj.isNull("thumbnailPath")) null else obj.optString("thumbnailPath", null)
                    )
                )
            }
            mediaList
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // KUNCI: Dapatkan timestamp scan terakhir
    fun getLastScanTime(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SCAN, 0L)
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }
}
