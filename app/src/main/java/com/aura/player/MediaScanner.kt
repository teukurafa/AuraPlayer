package com.aura.player

import android.content.Context
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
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
    val albumArtUri: String?
)

object MediaScanner {
    suspend fun scanMedia(context: Context, filterPath: String? = null, videosOnly: Boolean = false): List<ScannedMedia> = withContext(Dispatchers.IO) {
        val mediaList = mutableListOf<ScannedMedia>()
        
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID
        )

        val uri = if (videosOnly) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val cursor = context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.TITLE} ASC"
        )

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
                val title = c.getString(titleCol) ?: "Unknown Title"
                val path = c.getString(dataCol) ?: ""
                val duration = c.getLong(durationCol)
                val artist = c.getString(artistCol) ?: "Unknown Artist"
                val album = c.getString(albumCol) ?: "Unknown Album"
                val albumId = c.getLong(albumIdCol)
                
                // Filter path jika ada
                if (filterPath != null && !path.startsWith(filterPath)) continue

                val contentUri = if (videosOnly) {
                    "content://media/external/video/media/$id"
                } else {
                    "content://media/external/audio/media/$id"
                }
                
                // Cover Art URI
                val albumArtUri = "content://media/external/audio/albumart/$albumId"

                mediaList.add(
                    ScannedMedia(
                        id = id,
                        title = title,
                        artist = artist,
                        album = album,
                        uri = contentUri,
                        path = path,
                        isVideo = videosOnly,
                        durationMs = duration,
                        albumArtUri = if (albumId > 0) albumArtUri else null
                    )
                )
            }
        }
        mediaList
    }
}
