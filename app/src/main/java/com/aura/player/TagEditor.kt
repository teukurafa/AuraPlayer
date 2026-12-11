package com.aura.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.Coil
import coil.memory.MemoryCache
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
        val coverFilePath: String? = null,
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

    suspend fun getSavedOverride(
        context: Context,
        filePath: String,
        mediaUri: String? = null
    ): TagInfo? = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = buildOverrideKey(filePath, mediaUri)
            val rawJson = prefs.getString(key, null) ?: return@withContext null
            val obj = JSONObject(rawJson)
            val savedCoverPath = obj.optString("coverPath", "")
                .takeIf { it.isNotBlank() && File(it).exists() }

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
                coverUri = savedCoverPath?.let { Uri.fromFile(File(it)).toString() },
                coverFilePath = savedCoverPath,
                hasEmbeddedCover = savedCoverPath != null || obj.optBoolean("hasCover", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Mengambil model gambar sampul terbaik untuk ditampilkan di UI (Coil AsyncImage):
     * 1. File sampul hasil edit terbaru (jika ada)
     * 2. fallbackUri (dari MediaMetadata.artworkUri atau albumArtUri)
     */
    suspend fun resolveCoverModel(
        context: Context,
        filePath: String,
        mediaUri: String?,
        fallbackUri: Uri?
    ): Any? = withContext(Dispatchers.IO) {
        val overrideInfo = getSavedOverride(context, filePath, mediaUri)
        if (overrideInfo != null) {
            if (!overrideInfo.coverFilePath.isNullOrBlank()) {
                val f = File(overrideInfo.coverFilePath)
                if (f.exists() && f.length() > 0L) {
                    return@withContext f
                }
            }
            if (!overrideInfo.coverUri.isNullOrBlank()) {
                return@withContext Uri.parse(overrideInfo.coverUri)
            }
        }

        // Jika tidak ada override sampul, coba baca embedded cover dari file audio jika ada
        if (filePath.isNotBlank() && File(filePath).exists()) {
            val embeddedBmp = readEmbeddedBitmapOnly(filePath)
            if (embeddedBmp != null) {
                return@withContext embeddedBmp
            }
        }

        return@withContext fallbackUri
    }

    private fun readEmbeddedBitmapOnly(filePath: String): Bitmap? {
        val file = File(filePath)
        if (!file.exists()) return null

        try {
            val audioFile = AudioFileIO.read(file)
            val artwork = audioFile.tag?.firstArtwork
            if (artwork != null && artwork.binaryData != null && artwork.binaryData.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(artwork.binaryData, 0, artwork.binaryData.size)
                if (bmp != null) return bmp
            }
        } catch (_: Exception) {
        }

        if (file.extension.equals("mp3", ignoreCase = true)) {
            try {
                val mp3File = Mp3File(file)
                if (mp3File.hasId3v2Tag()) {
                    val bytes = mp3File.id3v2Tag.albumImage
                    if (bytes != null && bytes.isNotEmpty()) {
                        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

        private fun clearCoilCacheFor(context: Context, vararg keys: String?) {
        val imageLoader = Coil.imageLoader(context)
        keys.forEach { rawKey ->
            if (!rawKey.isNullOrBlank()) {
                runCatching {
                    imageLoader.memoryCache?.remove(MemoryCache.Key(rawKey))
                    imageLoader.diskCache?.remove(rawKey)
                }
            }
        }
    }


    suspend fun saveOverride(
        context: Context,
        filePath: String,
        mediaUri: String?,
        info: TagInfo,
        coverBitmap: Bitmap?,
        removeCover: Boolean
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = buildOverrideKey(filePath, mediaUri)
            val coverFile = File(getCoverDir(context), "cover_$key.jpg")
            val oldCoverUri = coverFile.takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

            var finalCoverUri: String? = null
            var finalCoverPath: String? = null

            if (removeCover) {
                if (coverFile.exists()) coverFile.delete()
                finalCoverUri = null
                finalCoverPath = null
            } else if (coverBitmap != null) {
                val bytes = bitmapToJpegBytes(coverBitmap)
                FileOutputStream(coverFile).use { it.write(bytes) }
                finalCoverPath = coverFile.absolutePath
                finalCoverUri = Uri.fromFile(coverFile).toString()
            } else {
                val existing = getSavedOverride(context, filePath, mediaUri)
                finalCoverPath = existing?.coverFilePath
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
                put("coverPath", finalCoverPath ?: "")
                put("hasCover", finalCoverPath != null || info.hasEmbeddedCover)
            }
            prefs.edit().putString(key, obj.toString()).apply()

            clearCoilCacheFor(
                context,
                oldCoverUri,
                finalCoverUri,
                finalCoverPath,
                mediaUri,
                filePath
            )

            Pair(finalCoverUri, finalCoverPath)
        } catch (_: Exception) {
            Pair(null, null)
        }
    }

    suspend fun readTags(
        filePath: String,
        context: Context? = null,
        mediaUri: String? = null
    ): TagInfo = withContext(Dispatchers.IO) {
        val overrideInfo = if (context != null) getSavedOverride(context, filePath, mediaUri) else null
        try {
            val file = File(filePath)
            if (!file.exists()) {
                return@withContext overrideInfo ?: TagInfo(title = file.nameWithoutExtension)
            }
            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tag
            val embeddedCover = readEmbeddedBitmapOnly(filePath) != null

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
                coverFilePath = overrideInfo?.coverFilePath,
                hasEmbeddedCover = embeddedCover || (overrideInfo?.coverFilePath != null)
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

            val (savedCoverUri, savedCoverPath) = saveOverride(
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
                            artwork.pictureType = 3
                            artwork.width = coverBitmap.width
                            artwork.height = coverBitmap.height
                            tag.deleteArtworkField()
                            tag.setField(artwork)
                        }

                        audioFile.commit()
                    }.onFailure {
                        fileWriteNote = "Aktif di player & pustaka (file fisik dikunci sistem)"
                    }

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
                                fileWriteNote = "Sampul aktif di player & pustaka"
                            }
                        }
                    }
                }

                var scanFinished = false
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    null
                ) { _, _ -> scanFinished = true }

                var waited = 0L
                while (!scanFinished && waited < 3500L) {
                    delay(150L)
                    waited += 150L
                }
            }

            val effectiveCoverUri = if (removeCover) null else (savedCoverUri ?: savedCoverPath?.let { Uri.fromFile(File(it)).toString() })

            val cached = MediaCache.load(context)
            if (cached != null) {
                val updatedCache = cached.map { item ->
                    val match = item.id == mediaId ||
                        (filePath.isNotBlank() && item.path.equals(filePath, ignoreCase = true)) ||
                        (!mediaUri.isNullOrBlank() && item.uri == mediaUri)
                    if (match) {
                        item.copy(
                            title = cleanTitle,
                            artist = cleanArtist.ifBlank { "Unknown Artist" },
                            album = cleanAlbum.ifBlank { item.album },
                            albumArtUri = effectiveCoverUri
                        )
                    } else {
                        item
                    }
                }
                MediaCache.save(context, updatedCache)
            }

            withContext(Dispatchers.Main) {
                refreshActivePlayerMetadata(
                    controller = controller,
                    targetUri = mediaUri,
                    targetPath = filePath,
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    artworkUri = effectiveCoverUri
                )
            }

            val message = if (fileWriteNote != null) {
                "Tag & sampul diperbarui! ($fileWriteNote)"
            } else {
                "Tag & gambar album berhasil disimpan dan diperbarui!"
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

        val targetFileName = File(targetPath).name.takeIf { it.isNotBlank() }

        for (i in 0 until count) {
            val item = ctrl.getMediaItemAt(i)
            val itemUriStr = item.localConfiguration?.uri?.toString() ?: ""
            val isMatch = (!targetUri.isNullOrBlank() && itemUriStr == targetUri) ||
                (targetPath.isNotBlank() && itemUriStr.equals(targetPath, ignoreCase = true)) ||
                (targetFileName != null && itemUriStr.contains(targetFileName, ignoreCase = true))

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

        runCatching {
            ctrl.sendCustomCommand(SessionCommand("REFRESH_METADATA", Bundle.EMPTY), Bundle.EMPTY)
        }
    }

    suspend fun readCoverArt(
        filePath: String,
        context: Context? = null,
        mediaUri: String? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (context != null) {
            val overrideInfo = getSavedOverride(context, filePath, mediaUri)
            if (!overrideInfo?.coverFilePath.isNullOrBlank()) {
                val f = File(overrideInfo!!.coverFilePath!!)
                if (f.exists()) {
                    val bmp = BitmapFactory.decodeFile(f.absolutePath)
                    if (bmp != null) return@withContext bmp
                }
            }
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
        readEmbeddedBitmapOnly(filePath)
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
