package com.aura.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.AndroidArtwork
import java.io.File

object TagEditor {
    
    data class TagInfo(
        val title: String,
        val artist: String,
        val album: String,
        val year: String,
        val genre: String
    )
    
    suspend fun readTags(filePath: String): TagInfo? = withContext(Dispatchers.IO) {
        try {
            val audioFile = AudioFileIO.read(File(filePath))
            val tag = audioFile.tag
            TagInfo(
                title = tag.getFirst(FieldKey.TITLE) ?: "",
                artist = tag.getFirst(FieldKey.ARTIST) ?: "",
                album = tag.getFirst(FieldKey.ALBUM) ?: "",
                year = tag.getFirst(FieldKey.YEAR) ?: "",
                genre = tag.getFirst(FieldKey.GENRE) ?: ""
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
    
    suspend fun writeTags(
        context: Context,
        filePath: String,
        title: String,
        artist: String,
        album: String,
        year: String,
        genre: String,
        coverBitmap: Bitmap?
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = File(filePath)
            if (!file.exists() || !file.canWrite()) {
                return@withContext false
            }
            
            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tagOrCreateAndSetDefault
            
            tag.setField(FieldKey.TITLE, title)
            tag.setField(FieldKey.ARTIST, artist)
            tag.setField(FieldKey.ALBUM, album)
            tag.setField(FieldKey.YEAR, year)
            tag.setField(FieldKey.GENRE, genre)
            
            // Set cover art jika ada
            if (coverBitmap != null) {
                tag.deleteArtworkField()
                val artwork = AndroidArtwork()
                val artworkData = bitmapToBytes(coverBitmap)
                artwork.binaryData = artworkData
                artwork.mimeType = "image/jpeg"
                artwork.description = "Cover"
                tag.setField(FieldKey.COVER_ART, artwork.toString())
            }
            
            AudioFileIO.write(audioFile)
            
            // Beritahu MediaStore untuk refresh
            MediaScannerConnection.scanFile(context, arrayOf(filePath), null, null)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    private fun bitmapToBytes(bitmap: Bitmap): ByteArray {
        val stream = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        return stream.toByteArray()
    }
    
    suspend fun readCoverArt(filePath: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val audioFile = AudioFileIO.read(File(filePath))
            val artwork = audioFile.tag?.firstArtwork
            if (artwork != null) {
                BitmapFactory.decodeByteArray(artwork.binaryData, 0, artwork.binaryData.size)
            } else null
        } catch (e: Exception) {
            null
        }
    }
}
