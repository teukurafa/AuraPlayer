package com.aura.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.StandardArtwork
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
            val tag = audioFile.tag ?: return@withContext null
            TagInfo(
                title = tag.getFirst(FieldKey.TITLE) ?: "",
                artist = tag.getFirst(FieldKey.ARTIST) ?: "",
                album = tag.getFirst(FieldKey.ALBUM) ?: "",
                year = tag.getFirst(FieldKey.YEAR) ?: "",
                genre = tag.getFirst(FieldKey.GENRE) ?: ""
            )
        } catch (e: Exception) {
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
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(filePath)
            
            if (!file.exists()) {
                return@withContext Result.failure(Exception("File tidak ditemukan di path: $filePath"))
            }
            if (!file.canWrite()) {
                return@withContext Result.failure(Exception("File tidak bisa ditulis. Cek izin akses file."))
            }
            
            val extension = file.extension.lowercase()
            val supportedFormats = listOf("mp3", "flac", "ogg", "m4a", "wav", "wma", "aiff", "dsf", "dff")
            if (extension !in supportedFormats) {
                return@withContext Result.failure(Exception("Format .$extension tidak didukung."))
            }
            
            val audioFile = try {
                AudioFileIO.read(file)
            } catch (e: Exception) {
                return@withContext Result.failure(Exception("Gagal membaca file: ${e.message}"))
            }
            
            val tag = try {
                audioFile.tagOrCreateAndSetDefault
            } catch (e: Exception) {
                return@withContext Result.failure(Exception("Gagal membuat tag: ${e.message}"))
            }
            
            try { if (title.isNotBlank()) tag.setField(FieldKey.TITLE, title) } catch (e: Exception) { return@withContext Result.failure(Exception("Gagal set judul: ${e.message}")) }
            try { if (artist.isNotBlank()) tag.setField(FieldKey.ARTIST, artist) } catch (e: Exception) { return@withContext Result.failure(Exception("Gagal set artis: ${e.message}")) }
            try { if (album.isNotBlank()) tag.setField(FieldKey.ALBUM, album) } catch (e: Exception) { return@withContext Result.failure(Exception("Gagal set album: ${e.message}")) }
            try { if (year.isNotBlank()) tag.setField(FieldKey.YEAR, year) } catch (e: Exception) { return@withContext Result.failure(Exception("Gagal set tahun: ${e.message}")) }
            try { if (genre.isNotBlank()) tag.setField(FieldKey.GENRE, genre) } catch (e: Exception) { return@withContext Result.failure(Exception("Gagal set genre: ${e.message}")) }
            
            // PERBAIKAN COVER: Gunakan StandardArtwork dengan byte data langsung
            if (coverBitmap != null) {
                try {
                    tag.deleteArtworkField()
                    val artworkData = bitmapToBytes(coverBitmap)
                    val artwork = StandardArtwork()
                    artwork.binaryData = artworkData
                    artwork.mimeType = "image/jpeg"
                    artwork.description = "Cover"
                    tag.setField(FieldKey.COVER_ART, artwork)
                } catch (e: Exception) {
                    return@withContext Result.failure(Exception("Gagal set cover: ${e.message}"))
                }
            }
            
            try {
                AudioFileIO.write(audioFile)
            } catch (e: Exception) {
                return@withContext Result.failure(Exception("Gagal menulis file: ${e.message}"))
            }
            
            // PERBAIKAN RACE CONDITION: Tunggu sampai MediaStore selesai memindai
            var scanComplete = false
            MediaScannerConnection.scanFile(context, arrayOf(filePath), null) { _, _ ->
                scanComplete = true
            }
            
            // Tunggu maksimal 3 detik agar MediaStore selesai memperbarui
            var waited = 0L
            while (!scanComplete && waited < 3000L) {
                delay(100)
                waited += 100
            }
            
            Result.success("Berhasil disimpan!")
        } catch (e: Exception) {
            Result.failure(Exception("Error tidak terduga: ${e.message}"))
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
