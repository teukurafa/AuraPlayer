package com.aura.player

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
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
        storageType: String = "Semua",
        type: String = "Semua",
        minDurationMs: Long = 60000L
    ): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val mediaList = mutableListOf<ScannedMedia>()
        val internalPath = Environment.getExternalStorageDirectory().absolutePath

        fun scanAudio() {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID
            )
            val cursor = context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection, null, null, null
            )
            cursor?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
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
                    if (storageType == "Internal" && !path.contains("/emulated/0/")) continue
                    if (storageType == "Eksternal" && path.contains("/emulated/0/")) continue

                    val contentUri = "content://media/external/audio/media/$id"
                    val albumArtUri = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null

                    mediaList.add(ScannedMedia(id, title, artist, album, contentUri, path, false, duration, albumArtUri))
                }
            }
        }

        fun scanVideo() {
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION
            )
            val cursor = context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection, null, null, null
            )
            cursor?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val durationCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)

                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val title = c.getString(titleCol) ?: "Unknown"
                    val path = c.getString(dataCol) ?: ""
                    val duration = c.getLong(durationCol)
                    
                    if (duration < minDurationMs) continue
                    if (storageType == "Internal" && !path.contains("/emulated/0/")) continue
                    if (storageType == "Eksternal" && path.contains("/emulated/0/")) continue

                    val contentUri = "content://media/external/video/media/$id"

                    mediaList.add(ScannedMedia(id, title, "Video", "Video Library", contentUri, path, true, duration, null))
                }
            }
        }

        if (type == "Audio" || type == "Semua") scanAudio()
        if (type == "Video" || type == "Semua") scanVideo()

        mediaList.sortBy { it.title.lowercase() }
        mediaList
    }
}
