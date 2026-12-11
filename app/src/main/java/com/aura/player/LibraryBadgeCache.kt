package com.aura.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CachedBadgeState(
    val lrcUris: Set<String>,
    val subUris: Set<String>,
    val mediaFingerprint: String
)

object LibraryBadgeCache {
    private const val PREFS_NAME = "aura_library_badge_cache"
    private const val KEY_LRC_URIS = "lrc_uris_json"
    private const val KEY_SUB_URIS = "sub_uris_json"
    private const val KEY_FINGERPRINT = "media_fingerprint"

    fun computeFingerprint(list: List<ScannedMedia>): String {
        if (list.isEmpty()) return "empty"
        var hash = 17L
        hash = hash * 31L + list.size
        list.forEach { m ->
            hash = hash * 31L + m.uri.hashCode()
            hash = hash * 31L + m.dateAdded
        }
        return "${list.size}_$hash"
    }

    fun load(context: Context): CachedBadgeState? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lrcRaw = prefs.getString(KEY_LRC_URIS, null) ?: return null
            val subRaw = prefs.getString(KEY_SUB_URIS, "[]") ?: "[]"
            val fp = prefs.getString(KEY_FINGERPRINT, "") ?: ""

            val lrcSet = parseStringArray(lrcRaw)
            val subSet = parseStringArray(subRaw)
            CachedBadgeState(
                lrcUris = lrcSet,
                subUris = subSet,
                mediaFingerprint = fp
            )
        } catch (_: Exception) {
            null
        }
    }

    fun save(context: Context, lrcUris: Set<String>, subUris: Set<String>, fingerprint: String) {
        try {
            val lrcArr = JSONArray().apply { lrcUris.forEach { put(it) } }
            val subArr = JSONArray().apply { subUris.forEach { put(it) } }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LRC_URIS, lrcArr.toString())
                .putString(KEY_SUB_URIS, subArr.toString())
                .putString(KEY_FINGERPRINT, fingerprint)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun markLrcUri(context: Context, uri: String, hasLyrics: Boolean) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = parseStringArray(prefs.getString(KEY_LRC_URIS, "[]") ?: "[]").toMutableSet()
            if (hasLyrics) current.add(uri) else current.remove(uri)
            val arr = JSONArray().apply { current.forEach { put(it) } }
            prefs.edit().putString(KEY_LRC_URIS, arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun parseStringArray(raw: String): Set<String> {
        val arr = JSONArray(raw)
        val out = LinkedHashSet<String>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optString(i, "")
            if (item.isNotBlank()) out.add(item)
        }
        return out
    }
}
