package com.aura.player

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ScannedMedia(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val uri: String,
    val path: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val albumArtUri: String?,
    val sizeBytes: Long = 0L,
    val dateAdded: Long = 0L,
    val thumbnailPath: String? = null
)

object FolderFilterPrefs {
    private const val PREF_NAME = "aura_folder_filter_prefs"
    private const val KEY_EXCLUDED_FOLDERS = "excluded_folders"

    fun getExcludedFolders(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_EXCLUDED_FOLDERS, emptySet())
            ?.map { normalizePath(it) }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()
    }

    fun setExcludedFolders(context: Context, folders: Set<String>) {
        val cleaned = folders.map { normalizePath(it) }.filter { it.isNotBlank() }.toSet()
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_EXCLUDED_FOLDERS, cleaned)
            .apply()
    }

    fun isPathExcluded(filePath: String, excludedFolders: Set<String>): Boolean {
        if (filePath.isBlank() || excludedFolders.isEmpty()) return false
        val normalizedFile = normalizePath(filePath)
        return excludedFolders.any { excluded ->
            normalizedFile == excluded || normalizedFile.startsWith("$excluded/")
        }
    }

    fun normalizePath(path: String): String {
        return path.trim().trimEnd('/')
    }
}

object MediaScanner {
    suspend fun scanMedia(
        context: Context,
        storageType: String = "Semua",
        type: String = "Semua",
        minDurationMs: Long = 60000L,
        applyFolderFilter: Boolean = true
    ): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val mediaList = mutableListOf<ScannedMedia>()
        val excludedFolders = if (applyFolderFilter) {
            FolderFilterPrefs.getExcludedFolders(context)
        } else {
            emptySet()
        }

        fun scanAudio() {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DATE_ADDED
                )
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, null, null, null
                )?.use { c ->
                    mediaList.addAll(parseAudioCursor(c, minDurationMs, storageType, excludedFolders))
                }
            }.onFailure { e ->
                AuraErrorLogger.log(context, "SCANNER", "Gagal memindai audio", e)
            }
        }

        fun scanVideo() {
            runCatching {
                val projection = arrayOf(
                    MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE,
                    MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED
                )
                context.contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null, null
                )?.use { c ->
                    mediaList.addAll(parseVideoCursor(context, c, minDurationMs, storageType, excludedFolders))
                }
            }.onFailure { e ->
                AuraErrorLogger.log(context, "SCANNER", "Gagal memindai video", e)
            }
        }

        if (type == "Audio" || type == "Semua") scanAudio()
        if (type == "Video" || type == "Semua") scanVideo()

        mediaList
    }

    // KUNCI: Incremental scan — hanya file baru (DATE_ADDED > lastScanTime)
    suspend fun scanNewMedia(
        context: Context,
        lastScanTimeMs: Long
    ): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val mediaList = mutableListOf<ScannedMedia>()
        val lastScanSeconds = lastScanTimeMs / 1000L
        val excludedFolders = FolderFilterPrefs.getExcludedFolders(context)

        runCatching {
            val audioProjection = arrayOf(
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_ADDED
            )
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                audioProjection,
                "${MediaStore.Audio.Media.DATE_ADDED} > ?",
                arrayOf(lastScanSeconds.toString()),
                null
            )?.use { c ->
                mediaList.addAll(parseAudioCursor(c, 60000L, "Semua", excludedFolders))
            }
        }.onFailure { e ->
            AuraErrorLogger.log(context, "SCANNER", "Gagal incremental scan audio", e)
        }

        runCatching {
            val videoProjection = arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DATA, MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DATE_ADDED
            )
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                videoProjection,
                "${MediaStore.Video.Media.DATE_ADDED} > ?",
                arrayOf(lastScanSeconds.toString()),
                null
            )?.use { c ->
                mediaList.addAll(parseVideoCursor(context, c, 60000L, "Semua", excludedFolders))
            }
        }.onFailure { e ->
            AuraErrorLogger.log(context, "SCANNER", "Gagal incremental scan video", e)
        }

        mediaList
    }

    // Daftar seluruh folder yang memiliki media (tanpa menerapkan filter exclude)
    suspend fun scanAllMediaFolders(context: Context): List<String> = withContext(Dispatchers.IO) {
        val all = scanMedia(
            context = context,
            storageType = "Semua",
            type = "Semua",
            minDurationMs = 0L,
            applyFolderFilter = false
        )
        all.mapNotNull { media ->
            File(media.path).parent?.let { FolderFilterPrefs.normalizePath(it) }
        }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedBy { it.lowercase() }
    }

    private fun parseAudioCursor(
        c: Cursor,
        minDurationMs: Long,
        storageType: String,
        excludedFolders: Set<String>
    ): List<ScannedMedia> {
        val out = mutableListOf<ScannedMedia>()
        val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
        val dateCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

        while (c.moveToNext()) {
            val id = c.getLong(idCol)
            val title = c.getString(titleCol) ?: "Unknown"
            val path = c.getString(dataCol) ?: ""
            val duration = c.getLong(durationCol)
            val artist = c.getString(artistCol) ?: "Unknown Artist"
            val album = c.getString(albumCol) ?: "Unknown Album"
            val albumId = c.getLong(albumIdCol)
            val size = c.getLong(sizeCol)
            val dateAdded = c.getLong(dateCol) * 1000L

            if (duration < minDurationMs) continue
            if (storageType == "Internal" && !path.contains("/emulated/0/")) continue
            if (storageType == "Eksternal" && path.contains("/emulated/0/")) continue
            if (FolderFilterPrefs.isPathExcluded(path, excludedFolders)) continue

            val contentUri = "content://media/external/audio/media/$id"
            val albumArtUri = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null
            out.add(
                ScannedMedia(
                    id = id,
                    title = title,
                    artist = artist,
                    album = album,
                    uri = contentUri,
                    path = path,
                    isVideo = false,
                    durationMs = duration,
                    albumArtUri = albumArtUri,
                    sizeBytes = size,
                    dateAdded = dateAdded
                )
            )
        }
        return out
    }

    private fun parseVideoCursor(
        context: Context,
        c: Cursor,
        minDurationMs: Long,
        storageType: String,
        excludedFolders: Set<String>
    ): List<ScannedMedia> {
        val out = mutableListOf<ScannedMedia>()
        val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
        val titleCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
        val dataCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
        val durationCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
        val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
        val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

        while (c.moveToNext()) {
            val id = c.getLong(idCol)
            val title = c.getString(titleCol) ?: "Unknown"
            val path = c.getString(dataCol) ?: ""
            val duration = c.getLong(durationCol)
            val size = c.getLong(sizeCol)
            val dateAdded = c.getLong(dateCol) * 1000L

            if (duration < minDurationMs) continue
            if (storageType == "Internal" && !path.contains("/emulated/0/")) continue
            if (storageType == "Eksternal" && path.contains("/emulated/0/")) continue
            if (FolderFilterPrefs.isPathExcluded(path, excludedFolders)) continue

            val contentUri = "content://media/external/video/media/$id"
            val cacheFile = File(context.cacheDir, "thumb_vid_$id.jpg")
            val thumbnailPath: String? = if (cacheFile.exists() && cacheFile.length() > 0L) {
                cacheFile.absolutePath
            } else {
                null
            }

            out.add(
                ScannedMedia(
                    id = id,
                    title = title,
                    artist = "Video",
                    album = "Video Library",
                    uri = contentUri,
                    path = path,
                    isVideo = true,
                    durationMs = duration,
                    albumArtUri = null,
                    sizeBytes = size,
                    dateAdded = dateAdded,
                    thumbnailPath = thumbnailPath
                )
            )
        }
        return out
    }
}
