package com.aura.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.Coil
import coil.request.ImageRequest
import com.mpatric.mp3agic.ID3v2
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object TagEditor {

    private const val PREFS_NAME = "aura_tag_overrides"
    private const val COVER_DIR_NAME = "edited_covers"

    data class TagInfo(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val albumArtist: String = "",
        val year: String = "",
        val genre: String = "",
        val trackNumber: String = "",
        val discNumber: String = "",
        val composer: String = "",
        val comment: String = "",
        val coverUri: String? = null,
        val hasEmbeddedCover: Boolean = false
    )

    private fun getCoverDir(context: Context): File {
        val dir = File(context.filesDir, COVER_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun buildOverrideKey(filePath: String, mediaUri: String?): String {
        val raw = if (filePath.isNotBlank()) filePath else (mediaUri ?: "")
        return raw.hashCode().toString()
    }

    suspend fun getSavedOverride(context: Context, filePath: String, mediaUri: String? = null): TagInfo? =
        withContext(Dispatchers.IO) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val key = buildOverrideKey(filePath, mediaUri)
                val rawJson = prefs.getString(key, null) ?: return@withContext null
                val obj = JSONObject(rawJson)
                val coverPath = obj.optString("coverPath", "").takeIf { it.isNotBlank() && File(it).exists() }
                TagInfo(
                    title = obj.optString("title", ""),
                    artist = obj.optString("artist", ""),
                    album = obj.optString("album", ""),
                    albumArtist = obj.optString("albumArtist", ""),
                    year = obj.optString("year", ""),
                    genre = obj.optString("genre", ""),
                    trackNumber = obj.optString("trackNumber", ""),
                    discNumber = obj.optString("discNumber", ""),
                    composer = obj.optString("composer", ""),
                    comment = obj.optString("comment", ""),
                    coverUri = coverPath?.let { Uri.fromFile(File(it)).toString() },
                    hasEmbeddedCover = coverPath != null || obj.optBoolean("hasCover", false)
                )
            } catch (_: Exception) {
                null
            }
        }

    suspend fun saveOverride(
        context: Context,
        filePath: String,
        mediaUri: String?,
        info: TagInfo,
        coverBitmap: Bitmap?,
        removeCover: Boolean
    ): String? = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = buildOverrideKey(filePath, mediaUri)
            val coverFile = File(getCoverDir(context), "cover_$key.jpg")

            var finalCoverUri: String? = null
            if (removeCover) {
                if (coverFile.exists()) coverFile.delete()
                finalCoverUri = null
            } else if (coverBitmap != null) {
                val bytes = bitmapToJpegBytes(coverBitmap)
                FileOutputStream(coverFile).use { it.write(bytes) }
                finalCoverUri = Uri.fromFile(coverFile).toString()
            } else {
                val existing = getSavedOverride(context, filePath, mediaUri)
                finalCoverUri = existing?.coverUri
            }

            val obj = JSONObject().apply {
                put("title", info.title)
                put("artist", info.artist)
                put("album", info.album)
                put("albumArtist", info.albumArtist)
                put("year", info.year)
                put("genre", info.genre)
                put("trackNumber", info.trackNumber)
                put("discNumber", info.discNumber)
                put("composer", info.composer)
                put("comment", info.comment)
                put("coverPath", if (finalCoverUri != null && coverFile.exists()) coverFile.absolutePath else "")
                put("hasCover", finalCoverUri != null || info.hasEmbeddedCover)
            }
            prefs.edit().putString(key, obj.toString()).apply()

            // Bersihkan cache Coil agar gambar sampul baru langsung tergambar
            finalCoverUri?.let { uriStr ->
                val imageLoader = Coil.imageLoader(context)
                imageLoader.memoryCache?.remove(coil.memory.MemoryCache.Key(uriStr))
                imageLoader.diskCache?.remove(uriStr)
            }
            if (mediaUri != null) {
                val imageLoader = Coil.imageLoader(context)
                imageLoader.memoryCache?.remove(coil.memory.MemoryCache.Key(mediaUri))
                imageLoader.diskCache?.remove(mediaUri)
            }

            finalCoverUri
        } catch (_: Exception) {
            null
        }
    }

    suspend fun readTags(filePath: String, context: Context? = null, mediaUri: String? = null): TagInfo =
        withContext(Dispatchers.IO) {
            val overrideInfo = if (context != null) getSavedOverride(context, filePath, mediaUri) else null
            try {
                val file = File(filePath)
                if (!file.exists()) {
                    return@withContext overrideInfo ?: TagInfo(title = file.nameWithoutExtension)
                }
                val audioFile = AudioFileIO.read(file)
                val tag = audioFile.tag
                val embeddedCover = readCoverArt(filePath, context, mediaUri) != null

                val fileTitle = tag?.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() }
                    ?: file.nameWithoutExtension
                val fileArtist = tag?.getFirst(FieldKey.ARTIST)?.takeIf { it.isNotBlank() }
                    ?: "Unknown Artist"
                val fileAlbum = tag?.getFirst(FieldKey.ALBUM)?.takeIf { it.isNotBlank() } ?: ""
                val fileAlbumArtist = tag?.getFirst(FieldKey.ALBUM_ARTIST)?.takeIf { it.isNotBlank() } ?: ""
                val fileYear = tag?.getFirst(FieldKey.YEAR)?.takeIf { it.isNotBlank() } ?: ""
                val fileGenre = tag?.getFirst(FieldKey.GENRE)?.takeIf { it.isNotBlank() } ?: ""
                val fileTrack = tag?.getFirst(FieldKey.TRACK)?.takeIf { it.isNotBlank() } ?: ""
                val fileDisc = tag?.getFirst(FieldKey.DISC_NO)?.takeIf { it.isNotBlank() } ?: ""
                val fileComposer = tag?.getFirst(FieldKey.COMPOSER)?.takeIf { it.isNotBlank() } ?: ""
                val fileComment = tag?.getFirst(FieldKey.COMMENT)?.takeIf { it.isNotBlank() } ?: ""

                TagInfo(
                    title = overrideInfo?.title?.takeIf { it.isNotBlank() } ?: fileTitle,
                    artist = overrideInfo?.artist?.takeIf { it.isNotBlank() } ?: fileArtist,
                    album = overrideInfo?.album?.takeIf { it.isNotBlank() } ?: fileAlbum,
                    albumArtist = overrideInfo?.albumArtist?.takeIf { it.isNotBlank() } ?: fileAlbumArtist,
                    year = overrideInfo?.year?.takeIf { it.isNotBlank() } ?: fileYear,
                    genre = overrideInfo?.genre?.takeIf { it.isNotBlank() } ?: fileGenre,
                    trackNumber = overrideInfo?.trackNumber?.takeIf { it.isNotBlank() } ?: fileTrack,
                    discNumber = overrideInfo?.discNumber?.takeIf { it.isNotBlank() } ?: fileDisc,
                    composer = overrideInfo?.composer?.takeIf { it.isNotBlank() } ?: fileComposer,
                    comment = overrideInfo?.comment?.takeIf { it.isNotBlank() } ?: fileComment,
                    coverUri = overrideInfo?.coverUri,
                    hasEmbeddedCover = embeddedCover || (overrideInfo?.coverUri != null)
                )
            } catch (_: Exception) {
                overrideInfo ?: TagInfo(title = File(filePath).nameWithoutExtension.ifBlank { "Media" })
            }
        }

    suspend fun writeTags(
        context: Context,
        mediaId: Long,
        filePath: String,
        title: String,
        artist: String,
        album: String,
        albumArtist: String = "",
        year: String = "",
        genre: String = "",
        trackNumber: String = "",
        discNumber: String = "",
        composer: String = "",
        comment: String = "",
        coverBitmap: Bitmap?,
        removeCover: Boolean = false,
        mediaUri: String? = null,
        controller: MediaController? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanTitle = title.trim().ifBlank {
                File(filePath).nameWithoutExtension.ifBlank { "Media Tanpa Judul" }
            }
            val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
            val cleanAlbum = album.trim()
            val cleanAlbumArtist = albumArtist.trim()
            val cleanYear = year.trim()
            val cleanGenre = genre.trim()
            val cleanTrack = trackNumber.trim()
            val cleanDisc = discNumber.trim()
            val cleanComposer = composer.trim()
            val cleanComment = comment.trim()

            val tagInfo = TagInfo(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                albumArtist = cleanAlbumArtist,
                year = cleanYear,
                genre = cleanGenre,
                trackNumber = cleanTrack,
                discNumber = cleanDisc,
                composer = cleanComposer,
                comment = cleanComment,
                hasEmbeddedCover = coverBitmap != null && !removeCover
            )

            // Simpan override lokal terlebih dahulu agar selalu tersedia sebagai jaminan instan
            val savedCoverUri = saveOverride(
                context = context,
                filePath = filePath,
                mediaUri = mediaUri,
                info = tagInfo,
                coverBitmap = coverBitmap,
                removeCover = removeCover
            )

            var fileWriteNote: String? = null
            val file = File(filePath)

            if (file.exists() && file.canWrite()) {
                val extension = file.extension.lowercase()
                val taggableFormats = setOf("mp3", "flac", "ogg", "m4a", "mp4", "wav", "wma", "aiff")

                if (extension in taggableFormats) {
                    runCatching {
                        val audioFile = AudioFileIO.read(file)
                        val tag = audioFile.tagOrCreateAndSetDefault

                        tag.setField(FieldKey.TITLE, cleanTitle)
                        tag.setField(FieldKey.ARTIST, cleanArtist)
                        if (cleanAlbum.isNotEmpty()) tag.setField(FieldKey.ALBUM, cleanAlbum)
                        if (cleanAlbumArtist.isNotEmpty()) tag.setField(FieldKey.ALBUM_ARTIST, cleanAlbumArtist)
                        if (cleanYear.isNotEmpty()) tag.setField(FieldKey.YEAR, cleanYear)
                        if (cleanGenre.isNotEmpty()) tag.setField(FieldKey.GENRE, cleanGenre)
                        if (cleanTrack.isNotEmpty()) tag.setField(FieldKey.TRACK, cleanTrack)
                        if (cleanDisc.isNotEmpty()) tag.setField(FieldKey.DISC_NO, cleanDisc)
                        if (cleanComposer.isNotEmpty()) tag.setField(FieldKey.COMPOSER, cleanComposer)
                        if (cleanComment.isNotEmpty()) tag.setField(FieldKey.COMMENT, cleanComment)

                        if (removeCover) {
                            runCatching { tag.deleteArtworkField() }
                        } else if (coverBitmap != null && extension != "mp3") {
                            val imgBytes = bitmapToJpegBytes(coverBitmap)
                            val artwork = ArtworkFactory.getNew()
                            artwork.binaryData = imgBytes
                            artwork.mimeType = "image/jpeg"
                            artwork.pictureType = 3 // Front cover
                            artwork.width = coverBitmap.width
                            artwork.height = coverBitmap.height
                            tag.deleteArtworkField()
                            tag.setField(artwork)
                        }

                        audioFile.commit()
                    }.onFailure {
                        fileWriteNote = "Disimpan di memori aplikasi (file fisik dikunci sistem)"
                    }

                    // Untuk MP3, gunakan mp3agic agar ID3v2 & gambar sampul terpasang rapi
                    if (extension == "mp3" && (coverBitmap != null || removeCover)) {
                        runCatching {
                            val mp3File = Mp3File(file)
                            val id3v2: ID3v2 = if (mp3File.hasId3v2Tag()) {
                                mp3File.id3v2Tag
                            } else {
                                ID3v24Tag().also { mp3File.id3v2Tag = it }
                            }

                            id3v2.title = cleanTitle
                            id3v2.artist = cleanArtist
                            if (cleanAlbum.isNotEmpty()) id3v2.album = cleanAlbum
                            if (cleanYear.isNotEmpty()) id3v2.year = cleanYear
                            if (cleanGenre.isNotEmpty()) id3v2.genreDescription = cleanGenre
                            if (cleanTrack.isNotEmpty()) id3v2.track = cleanTrack
                            if (cleanComposer.isNotEmpty()) id3v2.composer = cleanComposer
                            if (cleanComment.isNotEmpty()) id3v2.comment = cleanComment

                            if (removeCover) {
                                id3v2.clearAlbumImage()
                            } else if (coverBitmap != null) {
                                val imgBytes = bitmapToJpegBytes(coverBitmap)
                                id3v2.clearAlbumImage()
                                id3v2.setAlbumImage(imgBytes, "image/jpeg")
                            }

                            val tempFile = File(file.parentFile, "${file.name}.aura_tmp")
                            mp3File.save(tempFile.absolutePath)
                            if (tempFile.exists() && tempFile.length() > 0L) {
                                if (file.delete()) {
                                    tempFile.renameTo(file)
                                } else {
                                    tempFile.copyTo(file, overwrite = true)
                                    tempFile.delete()
                                }
                            }
                        }.onFailure {
                            if (fileWriteNote == null) {
                                fileWriteNote = "Tag teks tersimpan; sampul aktif di player & pustaka"
                            }
                        }
                    }
                }

                // Picu pemindaian ulang MediaScanner agar MediaStore ikut terbarui
                var scanFinished = false
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    null
                ) { _, _ -> scanFinished = true }

                var waited = 0L
                while (!scanFinished && waited < 4000L) {
                    delay(150L)
                    waited += 150L
                }
            } else if (file.exists()) {
                fileWriteNote = "Tersimpan & aktif di player/pustaka (akses tulis file dibatasi OS)"
            }

            // Segarkan MediaCache lokal agar daftar pustaka langsung memuat metadata baru
            val cached = MediaCache.load(context)
            if (cached != null) {
                val updatedCache = cached.map { item ->
                    val match = item.id == mediaId ||
                        item.path.equals(filePath, ignoreCase = true) ||
                        (!mediaUri.isNullOrBlank() && item.uri == mediaUri)
                    if (match) {
                        item.copy(
                            title = cleanTitle,
                            artist = cleanArtist.ifBlank { "Unknown Artist" },
                            album = cleanAlbum.ifBlank { item.album },
                            albumArtUri = if (removeCover) null else (savedCoverUri ?: item.albumArtUri)
                        )
                    } else {
                        item
                    }
                }
                MediaCache.save(context, updatedCache)
            }

            // Segarkan langsung MediaItem yang sedang ada di antrean / sedang diputar di player!
            withContext(Dispatchers.Main) {
                refreshActivePlayerMetadata(
                    controller = controller,
                    targetUri = mediaUri,
                    targetPath = filePath,
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    artworkUri = if (removeCover) null else savedCoverUri
                )
            }

            val message = if (fileWriteNote != null) {
                "Tag & sampul diperbarui! ($fileWriteNote)"
            } else {
                "Tag & gambar album berhasil disimpan dan langsung diperbarui!"
            }
            Result.success(message)
        } catch (e: Exception) {
            Result.failure(Exception("Gagal menyimpan tag: ${e.message}"))
        }
    }

    private fun refreshActivePlayerMetadata(
        controller: MediaController?,
        targetUri: String?,
        targetPath: String,
        title: String,
        artist: String,
        album: String,
        artworkUri: String?
    ) {
        val ctrl = controller ?: return
        val count = ctrl.mediaItemCount
        if (count == 0) return

        for (i in 0 until count) {
            val item = ctrl.getMediaItemAt(i)
            val itemUriStr = item.localConfiguration?.uri?.toString() ?: ""
            val isMatch = (!targetUri.isNullOrBlank() && itemUriStr == targetUri) ||
                (targetPath.isNotBlank() && itemUriStr.contains(File(targetPath).name, ignoreCase = true))

            if (isMatch) {
                val newMeta = item.mediaMetadata.buildUpon()
                    .setTitle(title)
                    .setArtist(artist)
                    .apply {
                        if (album.isNotBlank()) setAlbumTitle(album)
                        if (artworkUri != null) {
                            setArtworkUri(Uri.parse(artworkUri))
                        } else {
                            setArtworkUri(null)
                        }
                    }
                    .build()

                val updatedItem = item.buildUpon()
                    .setMediaMetadata(newMeta)
                    .build()

                ctrl.replaceMediaItem(i, updatedItem)
            }
        }

        // Minta layar pemutar menyinkronkan ulang metadata aktif
        runCatching {
            ctrl.sendCustomCommand(SessionCommand("REFRESH_METADATA", Bundle.EMPTY), Bundle.EMPTY)
        }
    }

    suspend fun readCoverArt(
        filePath: String,
        context: Context? = null,
        mediaUri: String? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        // 1. Cek sampul override lokal terbaru terlebih dahulu
        if (context != null) {
            val overrideInfo = getSavedOverride(context, filePath, mediaUri)
            if (overrideInfo?.coverUri != null) {
                runCatching {
                    val uri = Uri.parse(overrideInfo.coverUri)
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bmp = BitmapFactory.decodeStream(stream)
                        if (bmp != null) return@withContext bmp
                    }
                }
            }
        }

        val file = File(filePath)
        if (!file.exists()) return@withContext null

        // 2. Baca embedded artwork via jaudiotagger
        try {
            val audioFile = AudioFileIO.read(file)
            val artwork = audioFile.tag?.firstArtwork
            if (artwork != null && artwork.binaryData != null && artwork.binaryData.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(artwork.binaryData, 0, artwork.binaryData.size)
                if (bmp != null) return@withContext bmp
            }
        } catch (_: Exception) {
        }

        // 3. Fallback baca album image via mp3agic untuk file MP3
        if (file.extension.equals("mp3", ignoreCase = true)) {
            try {
                val mp3File = Mp3File(file)
                if (mp3File.hasId3v2Tag()) {
                    val bytes = mp3File.id3v2Tag.albumImage
                    if (bytes != null && bytes.isNotEmpty()) {
                        return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
            } catch (_: Exception) {
            }
        }

        null
    }

    private fun bitmapToJpegBytes(bitmap: Bitmap): ByteArray {
        val scaled = if (bitmap.width > 1200 || bitmap.height > 1200) {
            val ratio = minOf(1200f / bitmap.width, 1200f / bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        return stream.toByteArray()
    }
}
