package com.aura.player

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupSummary(
    val playlists: Int,
    val playlistItems: Int,
    val favorites: Int,
    val history: Int,
    val bookmarks: Int,
    val lyrics: Int,
    val savedLocation: String = ""
)

object BackupRestoreManager {

    private const val BACKUP_FORMAT_VERSION = 1

    fun defaultBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(Date())
        return "AuraPlayer_Backup_$stamp.json"
    }

    fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim('.')
        val base = cleaned.ifBlank {
            defaultBackupFileName().removeSuffix(".json")
        }
        return if (base.lowercase(Locale.getDefault()).endsWith(".json")) base else "$base.json"
    }

    fun extractFolderLabel(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        return docId
            .replace("primary:", "Internal/")
            .ifBlank { treeUri.lastPathSegment ?: "Folder Pilihan" }
    }

    suspend fun createBackupJson(context: Context): String = withContext(Dispatchers.IO) {
        val db = PlaylistDatabase.getDatabase(context).openHelper.readableDatabase
        val prefs = AuraPrefs(context)
        val snap = prefs.getSnapshot()

        val root = JSONObject().apply {
            put("app", "AuraPlayer")
            put("version", BACKUP_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())

            // === PENGATURAN APLIKASI & DSP ===
            put("settings", JSONObject().apply {
                put("appLanguage", snap.appLanguage)
                put("audioOnlyMode", snap.audioOnlyMode)
                put("playbackSpeed", snap.playbackSpeed.toDouble())
                put("playbackPitch", snap.playbackPitch.toDouble())
                put("fadeInSeconds", snap.fadeInSeconds)
                put("fadeOutSeconds", snap.fadeOutSeconds)
                put("fadeSmoothCurve", snap.fadeSmoothCurve)
                put("autoPlayBluetooth", snap.autoPlayBluetooth)
                put("skipSilenceEnabled", snap.skipSilenceEnabled)
                put("volumeNormalizeEnabled", snap.volumeNormalizeEnabled)
                put("shuffleEnabled", snap.shuffleEnabled)
                put("repeatMode", snap.repeatMode)
                put("visStyle", snap.visStyle)
                put("visPlacement", snap.visPlacement)
                put("visIntensity", snap.visIntensity.toDouble())
                put("visSensitivity", snap.visSensitivity.toDouble())
                put("visTheme", snap.visTheme)
                put("dspEnabled", snap.dspEnabled)
                put("eqPreset", snap.eqPreset)
                put("preampDb", snap.preampDb.toDouble())
                put("subBassBoost", snap.subBassBoost.toDouble())
                put("stereoWidth", snap.stereoWidth.toDouble())
                put("stereoBalance", snap.stereoBalance.toDouble())
                put("limiterEnabled", snap.limiterEnabled)
                put("reverbMix", snap.reverbMix.toDouble())
                put("reverbRoomSize", snap.reverbRoomSize.toDouble())
                put("reverbDamping", snap.reverbDamping.toDouble())
                put("echoDelayMs", snap.echoDelayMs.toDouble())
                put("eq31BandsDb", JSONArray().apply {
                    for (i in 0 until 31) {
                        put(snap.eq31BandsDb.getOrElse(i) { 0f }.toDouble())
                    }
                })
            })

            // === DATABASE ROOM ===
            val playlistsArr = JSONArray()
            db.query("SELECT id, name, createdAt FROM playlists").use { c ->
                while (c.moveToNext()) {
                    playlistsArr.put(JSONObject().apply {
                        put("id", c.getLong(0))
                        put("name", c.getString(1))
                        put("createdAt", c.getLong(2))
                    })
                }
            }
            put("playlists", playlistsArr)

            val itemsArr = JSONArray()
            db.query(
                "SELECT playlistId, mediaUri, title, artist, album, durationMs, albumArtUri, position, isVideo FROM playlist_items"
            ).use { c ->
                while (c.moveToNext()) {
                    itemsArr.put(JSONObject().apply {
                        put("playlistId", c.getLong(0))
                        put("mediaUri", c.getString(1))
                        put("title", c.getString(2))
                        put("artist", c.getString(3))
                        put("album", c.getString(4))
                        put("durationMs", c.getLong(5))
                        if (!c.isNull(6)) put("albumArtUri", c.getString(6))
                        put("position", c.getInt(7))
                        put("isVideo", c.getInt(8) != 0)
                    })
                }
            }
            put("playlist_items", itemsArr)

            val favArr = JSONArray()
            db.query(
                "SELECT mediaUri, title, artist, album, durationMs, albumArtUri, isVideo, addedAt FROM favorites"
            ).use { c ->
                while (c.moveToNext()) {
                    favArr.put(JSONObject().apply {
                        put("mediaUri", c.getString(0))
                        put("title", c.getString(1))
                        put("artist", c.getString(2))
                        put("album", c.getString(3))
                        put("durationMs", c.getLong(4))
                        if (!c.isNull(5)) put("albumArtUri", c.getString(5))
                        put("isVideo", c.getInt(6) != 0)
                        put("addedAt", c.getLong(7))
                    })
                }
            }
            put("favorites", favArr)

            val histArr = JSONArray()
            db.query(
                "SELECT mediaUri, title, artist, album, durationMs, albumArtUri, isVideo, playedAt FROM history"
            ).use { c ->
                while (c.moveToNext()) {
                    histArr.put(JSONObject().apply {
                        put("mediaUri", c.getString(0))
                        put("title", c.getString(1))
                        put("artist", c.getString(2))
                        put("album", c.getString(3))
                        put("durationMs", c.getLong(4))
                        if (!c.isNull(5)) put("albumArtUri", c.getString(6))
                        put("isVideo", c.getInt(6) != 0)
                        put("playedAt", c.getLong(7))
                    })
                }
            }
            put("history", histArr)

            val bmArr = JSONArray()
            db.query(
                "SELECT mediaUri, title, positionMs, note, createdAt FROM bookmarks"
            ).use { c ->
                while (c.moveToNext()) {
                    bmArr.put(JSONObject().apply {
                        put("mediaUri", c.getString(0))
                        put("title", c.getString(1))
                        put("positionMs", c.getLong(2))
                        put("note", c.getString(3))
                        put("createdAt", c.getLong(4))
                    })
                }
            }
            put("bookmarks", bmArr)

            val resumeArr = JSONArray()
            db.query("SELECT mediaUri, positionMs, updatedAt FROM resume_positions").use { c ->
                while (c.moveToNext()) {
                    resumeArr.put(JSONObject().apply {
                        put("mediaUri", c.getString(0))
                        put("positionMs", c.getLong(1))
                        put("updatedAt", c.getLong(2))
                    })
                }
            }
            put("resume_positions", resumeArr)

            val lyricsArr = JSONArray()
            db.query("SELECT mediaUri, title, artist, lrcText, updatedAt FROM lyrics").use { c ->
                while (c.moveToNext()) {
                    lyricsArr.put(JSONObject().apply {
                        put("mediaUri", c.getString(0))
                        put("title", c.getString(1))
                        put("artist", c.getString(2))
                        put("lrcText", c.getString(3))
                        put("updatedAt", c.getLong(4))
                    })
                }
            }
            put("lyrics", lyricsArr)
        }

        root.toString(2)
    }

    suspend fun exportBackupToDownloads(
        context: Context,
        rawFileName: String
    ): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val fileName = sanitizeFileName(rawFileName)
            val jsonText = createBackupJson(context)
            val obj = JSONObject(jsonText)
            val bytes = jsonText.toByteArray(Charsets.UTF_8)

            val savedDisplayName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Gagal membuat file di folder Download"))

                resolver.openOutputStream(itemUri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: return@withContext Result.failure(IllegalStateException("Gagal membuka stream file Download"))

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)

                val actualName = resolver.query(
                    itemUri,
                    arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: fileName

                "Download/$actualName"
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()

                val baseName = fileName.removeSuffix(".json")
                var targetFile = File(downloadsDir, fileName)
                var counter = 1
                while (targetFile.exists()) {
                    targetFile = File(downloadsDir, "$baseName ($counter).json")
                    counter++
                }
                FileOutputStream(targetFile).use { out ->
                    out.write(bytes)
                    out.flush()
                }
                "Download/${targetFile.name}"
            }

            Result.success(buildSummaryFromJson(obj, savedDisplayName))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportBackupToFolder(
        context: Context,
        treeUri: Uri,
        rawFileName: String
    ): Result<BackupSummary> = withContext(Dispatchers.IO) {
        try {
            val fileName = sanitizeFileName(rawFileName)
            val jsonText = createBackupJson(context)
            val obj = JSONObject(jsonText)

            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/json",
                fileName
            ) ?: return@withContext Result.failure(IllegalStateException("Gagal membuat file di folder tujuan"))

            context.contentResolver.openOutputStream(createdUri, "wt")?.use { out ->
                out.write(jsonText.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext Result.failure(IllegalStateException("Gagal menulis ke file tujuan"))

            val folderLabel = extractFolderLabel(treeUri)
            Result.success(buildSummaryFromJson(obj, "$folderLabel/$fileName"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportBackupToUri(context: Context, targetUri: Uri): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            try {
                val jsonText = createBackupJson(context)
                val obj = JSONObject(jsonText)
                val out = context.contentResolver.openOutputStream(targetUri, "wt")
                    ?: return@withContext Result.failure(IllegalStateException("Gagal membuka file tujuan"))
                out.use {
                    it.write(jsonText.toByteArray(Charsets.UTF_8))
                    it.flush()
                }
                Result.success(buildSummaryFromJson(obj, targetUri.lastPathSegment ?: "backup.json"))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun buildSummaryFromJson(obj: JSONObject, savedLocation: String): BackupSummary {
        return BackupSummary(
            playlists = obj.optJSONArray("playlists")?.length() ?: 0,
            playlistItems = obj.optJSONArray("playlist_items")?.length() ?: 0,
            favorites = obj.optJSONArray("favorites")?.length() ?: 0,
            history = obj.optJSONArray("history")?.length() ?: 0,
            bookmarks = obj.optJSONArray("bookmarks")?.length() ?: 0,
            lyrics = obj.optJSONArray("lyrics")?.length() ?: 0,
            savedLocation = savedLocation
        )
    }

    suspend fun restoreBackupFromUri(context: Context, sourceUri: Uri): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            try {
                val input = context.contentResolver.openInputStream(sourceUri)
                    ?: return@withContext Result.failure(IllegalStateException("Gagal membuka file backup"))
                val raw = BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
                val root = JSONObject(raw)

                if (root.optString("app") != "AuraPlayer") {
                    return@withContext Result.failure(
                        IllegalArgumentException("File bukan backup AuraPlayer yang valid")
                    )
                }

                // 1. Pulihkan pengaturan & DSP
                val prefs = AuraPrefs(context)
                root.optJSONObject("settings")?.let { s ->
                    if (s.has("appLanguage")) prefs.setAppLanguage(s.optString("appLanguage", "system"))
                    if (s.has("audioOnlyMode")) prefs.setAudioOnlyMode(s.optBoolean("audioOnlyMode", false))
                    if (s.has("playbackSpeed")) prefs.setPlaybackSpeed(s.optDouble("playbackSpeed", 1.0).toFloat())
                    if (s.has("playbackPitch")) prefs.setPlaybackPitch(s.optDouble("playbackPitch", 1.0).toFloat())
                    prefs.setFadeConfig(
                        fadeInSeconds = s.optInt("fadeInSeconds", 0),
                        fadeOutSeconds = s.optInt("fadeOutSeconds", 0),
                        smoothCurve = s.optBoolean("fadeSmoothCurve", true)
                    )
                    if (s.has("autoPlayBluetooth")) prefs.setAutoPlayBluetooth(s.optBoolean("autoPlayBluetooth", false))
                    if (s.has("skipSilenceEnabled")) prefs.setSkipSilenceEnabled(s.optBoolean("skipSilenceEnabled", false))
                    if (s.has("volumeNormalizeEnabled")) prefs.setVolumeNormalizeEnabled(s.optBoolean("volumeNormalizeEnabled", false))
                    if (s.has("shuffleEnabled")) prefs.setShuffleEnabled(s.optBoolean("shuffleEnabled", false))
                    if (s.has("repeatMode")) prefs.setRepeatMode(s.optInt("repeatMode", 0))
                    prefs.setVisualizerConfig(
                        style = s.optInt("visStyle", 0),
                        placement = s.optInt("visPlacement", 0),
                        intensity = s.optDouble("visIntensity", 0.72).toFloat(),
                        sensitivity = s.optDouble("visSensitivity", 1.25).toFloat(),
                        theme = s.optInt("visTheme", 0)
                    )
                    val eqArr = s.optJSONArray("eq31BandsDb")
                    val eqList = List(31) { idx ->
                        eqArr?.optDouble(idx, 0.0)?.toFloat() ?: 0f
                    }
                    prefs.saveFullDspState(
                        dspEnabled = s.optBoolean("dspEnabled", true),
                        eqPreset = s.optInt("eqPreset", 0),
                        preampDb = s.optDouble("preampDb", 0.0).toFloat(),
                        subBassBoost = s.optDouble("subBassBoost", 0.0).toFloat(),
                        stereoWidth = s.optDouble("stereoWidth", 1.0).toFloat(),
                        stereoBalance = s.optDouble("stereoBalance", 0.0).toFloat(),
                        limiterEnabled = s.optBoolean("limiterEnabled", true),
                        reverbMix = s.optDouble("reverbMix", 0.0).toFloat(),
                        reverbRoomSize = s.optDouble("reverbRoomSize", 0.55).toFloat(),
                        reverbDamping = s.optDouble("reverbDamping", 0.35).toFloat(),
                        echoDelayMs = s.optDouble("echoDelayMs", 140.0).toFloat(),
                        eq31BandsDb = eqList
                    )
                }

                // 2. Pulihkan 7 tabel Room dalam satu transaksi
                val db = PlaylistDatabase.getDatabase(context).openHelper.writableDatabase
                var plCount = 0
                var plItemCount = 0
                var favCount = 0
                var histCount = 0
                var bmCount = 0
                var lyrCount = 0

                db.beginTransaction()
                try {
                    db.execSQL("DELETE FROM playlist_items")
                    db.execSQL("DELETE FROM playlists")
                    db.execSQL("DELETE FROM favorites")
                    db.execSQL("DELETE FROM history")
                    db.execSQL("DELETE FROM bookmarks")
                    db.execSQL("DELETE FROM resume_positions")
                    db.execSQL("DELETE FROM lyrics")

                    val idMap = HashMap<Long, Long>()
                    val playlistsArr = root.optJSONArray("playlists") ?: JSONArray()
                    for (i in 0 until playlistsArr.length()) {
                        val obj = playlistsArr.optJSONObject(i) ?: continue
                        val oldId = obj.optLong("id", -1L)
                        val cv = ContentValues().apply {
                            put("name", obj.optString("name", "Playlist"))
                            put("createdAt", obj.optLong("createdAt", System.currentTimeMillis()))
                        }
                        val newId = db.insert("playlists", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        if (oldId != -1L && newId != -1L) {
                            idMap[oldId] = newId
                        }
                        plCount++
                    }

                    val itemsArr = root.optJSONArray("playlist_items") ?: JSONArray()
                    for (i in 0 until itemsArr.length()) {
                        val obj = itemsArr.optJSONObject(i) ?: continue
                        val oldPlId = obj.optLong("playlistId", -1L)
                        val newPlId = idMap[oldPlId] ?: continue
                        val cv = ContentValues().apply {
                            put("playlistId", newPlId)
                            put("mediaUri", obj.optString("mediaUri"))
                            put("title", obj.optString("title", "Untitled"))
                            put("artist", obj.optString("artist", "Unknown Artist"))
                            put("album", obj.optString("album", ""))
                            put("durationMs", obj.optLong("durationMs", 0L))
                            if (obj.has("albumArtUri")) put("albumArtUri", obj.optString("albumArtUri"))
                            put("position", obj.optInt("position", i))
                            put("isVideo", if (obj.optBoolean("isVideo", false)) 1 else 0)
                        }
                        db.insert("playlist_items", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        plItemCount++
                    }

                    val favArr = root.optJSONArray("favorites") ?: JSONArray()
                    for (i in 0 until favArr.length()) {
                        val obj = favArr.optJSONObject(i) ?: continue
                        val cv = ContentValues().apply {
                            put("mediaUri", obj.optString("mediaUri"))
                            put("title", obj.optString("title", "Untitled"))
                            put("artist", obj.optString("artist", "Unknown Artist"))
                            put("album", obj.optString("album", ""))
                            put("durationMs", obj.optLong("durationMs", 0L))
                            if (obj.has("albumArtUri")) put("albumArtUri", obj.optString("albumArtUri"))
                            put("isVideo", if (obj.optBoolean("isVideo", false)) 1 else 0)
                            put("addedAt", obj.optLong("addedAt", System.currentTimeMillis()))
                        }
                        db.insert("favorites", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        favCount++
                    }

                    val histArr = root.optJSONArray("history") ?: JSONArray()
                    for (i in 0 until histArr.length()) {
                        val obj = histArr.optJSONObject(i) ?: continue
                        val cv = ContentValues().apply {
                            put("mediaUri", obj.optString("mediaUri"))
                            put("title", obj.optString("title", "Untitled"))
                            put("artist", obj.optString("artist", "Unknown Artist"))
                            put("album", obj.optString("album", ""))
                            put("durationMs", obj.optLong("durationMs", 0L))
                            if (obj.has("albumArtUri")) put("albumArtUri", obj.optString("albumArtUri"))
                            put("isVideo", if (obj.optBoolean("isVideo", false)) 1 else 0)
                            put("playedAt", obj.optLong("playedAt", System.currentTimeMillis()))
                        }
                        db.insert("history", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        histCount++
                    }

                    val bmArr = root.optJSONArray("bookmarks") ?: JSONArray()
                    for (i in 0 until bmArr.length()) {
                        val obj = bmArr.optJSONObject(i) ?: continue
                        val cv = ContentValues().apply {
                            put("mediaUri", obj.optString("mediaUri"))
                            put("title", obj.optString("title", "Bookmark"))
                            put("positionMs", obj.optLong("positionMs", 0L))
                            put("note", obj.optString("note", ""))
                            put("createdAt", obj.optLong("createdAt", System.currentTimeMillis()))
                        }
                        db.insert("bookmarks", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        bmCount++
                    }

                    val resumeArr = root.optJSONArray("resume_positions") ?: JSONArray()
                    for (i in 0 until resumeArr.length()) {
                        val obj = resumeArr.optJSONObject(i) ?: continue
                        val cv = ContentValues().apply {
                            put("mediaUri", obj.optString("mediaUri"))
                            put("positionMs", obj.optLong("positionMs", 0L))
                            put("updatedAt", obj.optLong("updatedAt", System.currentTimeMillis()))
                        }
                        db.insert("resume_positions", SQLiteDatabase.CONFLICT_REPLACE, cv)
                    }

                    val lyricsArr = root.optJSONArray("lyrics") ?: JSONArray()
                    for (i in 0 until lyricsArr.length()) {
                        val obj = lyricsArr.optJSONObject(i) ?: continue
                        val cv = ContentValues().apply {
                            put("mediaUri", obj.optString("mediaUri"))
                            put("title", obj.optString("title", ""))
                            put("artist", obj.optString("artist", ""))
                            put("lrcText", obj.optString("lrcText", ""))
                            put("updatedAt", obj.optLong("updatedAt", System.currentTimeMillis()))
                        }
                        db.insert("lyrics", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        lyrCount++
                    }

                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }

                Result.success(
                    BackupSummary(
                        playlists = plCount,
                        playlistItems = plItemCount,
                        favorites = favCount,
                        history = histCount,
                        bookmarks = bmCount,
                        lyrics = lyrCount
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
