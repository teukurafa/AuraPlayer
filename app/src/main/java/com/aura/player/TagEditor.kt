package com.aura.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import com.mpatric.mp3agic.ID3v2
import com.mpatric.mp3agic.Mp3File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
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
        mediaId: Long,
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
                return@withContext Result.failure(Exception("File tidak ditemukan."))
            }
            if (!file.canWrite()) {
                return@withContext Result.failure(Exception("File tidak bisa ditulis. Cek izin akses file."))
            }
            
            val extension = file.extension.lowercase()
            val supportedFormats = listOf("mp3", "flac", "ogg", "m4a", "wav", "wma", "aiff", "dsf", "dff")
            if (extension !in supportedFormats) {
                return@withContext Result.failure(Exception("Format .$extension tidak didukung."))
            }
            
            // 1. Tulis tag TEKS menggunakan jaudiotagger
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
            
            try {
                AudioFileIO.write(audioFile)
            } catch (e: Exception) {
                return@withContext Result.failure(Exception("Gagal menulis tag teks: ${e.message}"))
            }
            
            // 2. Tulis cover art menggunakan mp3agic (khusus MP3)
            var coverWarning: String? = null
            if (coverBitmap != null) {
                if (extension == "mp3") {
                    try {
                        val mp3File = Mp3File(filePath)
                        val id3v2Tag: ID3v2 = com.mpatric.mp3agic.ID3v24Tag()
                        
                        val imageData = bitmapToBytes(coverBitmap)
                        id3v2Tag.setAlbumImage(imageData, "image/jpeg")
                        
                        id3v2Tag.setTitle(title)
                        id3v2Tag.setArtist(artist)
                        id3v2Tag.setAlbum(album)
                        id3v2Tag.setYear(year)
                        id3v2Tag.setGenreDescription(genre)
                        
                        mp3File.setId3v2Tag(id3v2Tag)
                        
                        val tempFile = File(filePath + ".tmp")
                        mp3File.save(tempFile.absolutePath)
                        
                        if (tempFile.exists()) {
                            file.delete()
                            tempFile.renameTo(file)
                        }
                    } catch (e: Exception) {
                        coverWarning = "Teks tersimpan, tapi cover gagal: ${e.message}"
                    }
                } else {
                    coverWarning = "Teks tersimpan. Cover hanya didukung untuk file MP3 (file Anda: .$extension)"
                }
            }
            
            // 3. Hapus cache MediaStore & scan ulang
            try {
                val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                val contentUri = android.content.ContentUris.withAppendedId(uri, mediaId)
                context.contentResolver.delete(contentUri, null, null)
            } catch (e: Exception) {
                // Abaikan jika gagal
            }
            
            var scanComplete = false
            MediaScannerConnection.scanFile(context, arrayOf(filePath), null) { _, _ ->
                scanComplete = true
            }
            
            var waited = 0L
            while (!scanComplete && waited < 5000L) {
                delay(200)
                waited += 200
            }
            
            // Tunggu sebentar untuk memastikan MediaStore benar-benar update
            delay(500)
            
            if (coverWarning != null) {
                Result.success(coverWarning)
            } else {
                Result.success("Berhasil disimpan!")
            }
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
