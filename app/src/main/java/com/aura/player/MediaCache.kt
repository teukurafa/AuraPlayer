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
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val version = prefs.getInt(KEY_CACHE_VERSION, 0)
            if (version != CURRENT_VERSION) return null
            
            val json = prefs.getString(KEY_MEDIA_LIST, null) ?: return null
            val jsonArray = JSONArray(json)
            val mediaList = mutableListOf<ScannedMedia>()
            
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                mediaList.add(
                    ScannedMedia(
                        id = obj.getLong("id"),
                        title = obj.getString("title"),
                        artist = obj.getString("artist"),
                        album = obj.getString("album"),
                        uri = obj.getString("uri"),
                        path = obj.getString("path"),
                        isVideo = obj.getBoolean("isVideo"),
                        durationMs = obj.getLong("durationMs"),
                        albumArtUri = if (obj.isNull("albumArtUri")) null else obj.getString("albumArtUri"),
                        sizeBytes = obj.getLong("sizeBytes"),
                        dateAdded = obj.getLong("dateAdded"),
                        thumbnailPath = if (obj.isNull("thumbnailPath")) null else obj.getString("thumbnailPath")
                    )
                )
            }
            return mediaList
        } catch (e: Exception) {
            e.printStackTrace()
            return null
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
