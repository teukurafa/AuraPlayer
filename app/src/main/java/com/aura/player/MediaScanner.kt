package com.aura.player

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScannedMedia(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val uri: String,
    val path: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val albumArtUri: String?
)

object MediaScanner {
    suspend fun scanMedia(
        context: Context,
        storageType: String = "Semua", // Internal, Eksternal, Semua
        type: String = "Semua", // Audio, Video, Semua
        minDurationMs: Long = 60000L // Default 1 menit
    ): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val mediaList = mutableListOf<ScannedMedia>()
        val internalPath = Environment.getExternalStorageDirectory().absolutePath
        val externalPath = context.getExternalFilesDir(null)?.absolutePath?.substringBefore("/Android/") ?: ""

        fun scanUri(uri: android.net.Uri, isVideo: Boolean) {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.TITLE,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DURATION,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID
            )

            val cursor = context.contentResolver.query(uri, projection, null, null, null)
            cursor?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.TITLE)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val durationCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val title = c.getString(titleCol) ?: "Unknown"
                    val path = c.getString(dataCol) ?: ""
                    val duration = c.getLong(durationCol)
                    val artist = c.getString(artistCol) ?: "Unknown Artist"
                    val album = c.getString(albumCol) ?: "Unknown Album"
                    val albumId = c.getLong(albumIdCol)
                    
                    if (duration < minDurationMs) continue
                    
                    if (storageType == "Internal" && !path.startsWith(internalPath)) continue
                    if (storageType == "Eksternal" && (path.startsWith(internalPath) || !path.contains("emulated"))) continue

                    val contentUri = if (isVideo) "content://media/external/video/media/$id" else "content://media/external/audio/media/$id"
                    val albumArtUri = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null

                    mediaList.add(
                        ScannedMedia(id, title, artist, album, contentUri, path, isVideo, duration, albumArtUri)
                    )
                }
            }
        }

        if (type == "Audio" || type == "Semua") scanUri(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, false)
        if (type == "Video" || type == "Semua") scanUri(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)

        mediaList.sortBy { it.title }
        mediaList
    }
}
