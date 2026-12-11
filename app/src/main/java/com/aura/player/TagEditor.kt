package com.aura.player

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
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

    private data class EmbeddedArtResult(
        val bitmap: Bitmap,
        val jpegBytes: ByteArray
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

        private fun clearOverride(context: Context, filePath: String, mediaUri: String?) {
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val key = buildOverrideKey(filePath, mediaUri)
            val coverFile = File(getCoverDir(context), "cover_$key.jpg")
            if (coverFile.exists()) coverFile.delete()
            prefs.edit().remove(key).apply()
        }
    }

    fun createWritePendingIntent(context: Context, mediaUri: String?): PendingIntent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || mediaUri.isNullOrBlank()) {
            return null
        }
        return runCatching {
            val uri = Uri.parse(mediaUri)
            MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
        }.getOrNull()
    }


    suspend fun resolveActualFilePath(
        context: Context,
        mediaUri: String?,
        rawFilePath: String?,
        title: String? = null
    ): String? = withContext(Dispatchers.IO) {
        if (!rawFilePath.isNullOrBlank()) {
            val f = File(rawFilePath)
            if (f.exists() && f.isFile) return@withContext f.absolutePath
        }

        val cached = runCatching { MediaCache.load(context) }.getOrNull().orEmpty()
        if (!mediaUri.isNullOrBlank()) {
            val byUri = cached.firstOrNull {
                it.uri == mediaUri || mediaUri.endsWith("/${it.id}")
            }
            if (byUri != null && byUri.path.isNotBlank() && File(byUri.path).exists()) {
                return@withContext byUri.path
            }
        }

        if (!title.isNullOrBlank() && title != "Media Tanpa Judul") {
            val byTitle = cached.firstOrNull {
                it.title.equals(title.trim(), ignoreCase = true) && File(it.path).exists()
            }
            if (byTitle != null) return@withContext byTitle.path
        }

        if (!mediaUri.isNullOrBlank()) {
            runCatching {
                val uri = Uri.parse(mediaUri)
                val projection = arrayOf(MediaStore.MediaColumns.DATA)
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                        if (idx >= 0) {
                            val dataPath = cursor.getString(idx)
                            if (!dataPath.isNullOrBlank() && File(dataPath).exists()) {
                                return@withContext dataPath
                            }
                        }
                    }
                }
            }
        }

        null
    }

    suspend fun loadCoverBitmapForPlayer(
        context: Context,
        mediaUri: String?,
        rawFilePath: String?,
        title: String? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val realPath = resolveActualFilePath(
            context = context,
            mediaUri = mediaUri,
            rawFilePath = rawFilePath,
            title = title
        )

        if (!realPath.isNullOrBlank()) {
            val embedded = readEmbeddedArtwork(realPath)
            if (embedded != null) return@withContext embedded.bitmap
        }

        val overrideInfo = getSavedOverride(context, realPath ?: rawFilePath.orEmpty(), mediaUri)
        if (!overrideInfo?.coverFilePath.isNullOrBlank()) {
            val f = File(overrideInfo!!.coverFilePath!!)
            if (f.exists()) {
                BitmapFactory.decodeFile(f.absolutePath)?.let { return@withContext it }
            }
        }

        null
    }

    suspend fun resolveCoverModel(
        context: Context,
        filePath: String,
        mediaUri: String?,
        fallbackUri: Uri?
    ): Any? = withContext(Dispatchers.IO) {
        val realPath = resolveActualFilePath(context, mediaUri, filePath, null) ?: filePath
        if (realPath.isNotBlank() && File(realPath).exists()) {
            val embedded = readEmbeddedArtwork(realPath)
            if (embedded != null) {
                return@withContext embedded.bitmap
            }
        }

        val overrideInfo = getSavedOverride(context, realPath, mediaUri)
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

        return@withContext fallbackUri
    }

    private fun readEmbeddedArtwork(filePath: String): EmbeddedArtResult? {
        val file = File(filePath)
        if (!file.exists() || !file.isFile) return null

        if (file.extension.equals("mp3", ignoreCase = true)) {
            runCatching {
                val mp3File = Mp3File(file)
                if (mp3File.hasId3v2Tag()) {
                    val bytes = mp3File.id3v2Tag.albumImage
                    if (bytes != null && bytes.isNotEmpty()) {
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) return EmbeddedArtResult(bmp, bytes)
                    }
                }
            }
        }

        runCatching {
            val audioFile = AudioFileIO.read(file)
            val artwork = audioFile.tag?.firstArtwork
            val bytes = artwork?.binaryData
            if (bytes != null && bytes.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) return EmbeddedArtResult(bmp, bytes)
            }
        }

        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val bytes = retriever.embeddedPicture
                if (bytes != null && bytes.isNotEmpty()) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) return EmbeddedArtResult(bmp, bytes)
                }
            } finally {
                retriever.release()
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

    private suspend fun saveFallbackOverride(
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

            clearCoilCacheFor(context, oldCoverUri, finalCoverUri, finalCoverPath, mediaUri, filePath)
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
        val file = File(filePath)
        val fallbackTitle = file.nameWithoutExtension.ifBlank { "Media" }

        if (file.exists() && file.isFile) {
            if (file.extension.equals("mp3", ignoreCase = true)) {
                runCatching {
                    val mp3File = Mp3File(file)
                    val id3v2 = if (mp3File.hasId3v2Tag()) mp3File.id3v2Tag else null
                    val id3v1 = if (mp3File.hasId3v1Tag()) mp3File.id3v1Tag else null
                    val hasCover = id3v2?.albumImage != null && id3v2.albumImage.isNotEmpty()

                    val title = id3v2?.title?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.title?.trim()?.takeIf { it.isNotEmpty() }
                        ?: fallbackTitle
                    val artist = id3v2?.artist?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.artist?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Unknown Artist"
                    val album = id3v2?.album?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.album?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""
                    val year = id3v2?.year?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.year?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""
                    val genre = id3v2?.genreDescription?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.genreDescription?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""
                    val track = id3v2?.track?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.track?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""
                    val composer = id3v2?.composer?.trim()?.takeIf { it.isNotEmpty() } ?: ""
                    val comment = id3v2?.comment?.trim()?.takeIf { it.isNotEmpty() }
                        ?: id3v1?.comment?.trim()?.takeIf { it.isNotEmpty() }
                        ?: ""

                    return@withContext TagInfo(
                        title = title,
                        artist = artist,
                        album = album,
                        year = year,
                        genre = genre,
                        trackNumber = track,
                        composer = composer,
                        comment = comment,
                        hasEmbeddedCover = hasCover
                    )
                }
            }

            runCatching {
                val audioFile = AudioFileIO.read(file)
                val tag = audioFile.tag
                val embeddedCover = readEmbeddedArtwork(filePath) != null

                return@withContext TagInfo(
                    title = tag?.getFirst(FieldKey.TITLE)?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle,
                    artist = tag?.getFirst(FieldKey.ARTIST)?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Artist",
                    album = tag?.getFirst(FieldKey.ALBUM)?.trim().orEmpty(),
                    albumArtist = tag?.getFirst(FieldKey.ALBUM_ARTIST)?.trim().orEmpty(),
                    year = tag?.getFirst(FieldKey.YEAR)?.trim().orEmpty(),
                    genre = tag?.getFirst(FieldKey.GENRE)?.trim().orEmpty(),
                    trackNumber = tag?.getFirst(FieldKey.TRACK)?.trim().orEmpty(),
                    discNumber = tag?.getFirst(FieldKey.DISC_NO)?.trim().orEmpty(),
                    composer = tag?.getFirst(FieldKey.COMPOSER)?.trim().orEmpty(),
                    comment = tag?.getFirst(FieldKey.COMMENT)?.trim().orEmpty(),
                    hasEmbeddedCover = embeddedCover
                )
            }
        }

        val overrideInfo = if (context != null) getSavedOverride(context, filePath, mediaUri) else null
        overrideInfo ?: TagInfo(title = fallbackTitle)
    }

    private fun writeMp3Permanently(
        file: File,
        cleanTitle: String,
        cleanArtist: String,
        cleanAlbum: String,
        cleanYear: String,
        cleanGenre: String,
        cleanTrack: String,
        cleanComposer: String,
        cleanComment: String,
        coverBitmap: Bitmap?,
        removeCover: Boolean
    ): Result<Boolean> {
        val tempFile = File(file.parentFile, ".${file.name}.aura_tmp")
        return try {
            val mp3File = Mp3File(file)
            val id3v2: ID3v2 = if (mp3File.hasId3v2Tag()) {
                mp3File.id3v2Tag
            } else {
                ID3v24Tag().also { mp3File.id3v2Tag = it }
            }

            id3v2.title = cleanTitle
            id3v2.artist = cleanArtist
            id3v2.album = cleanAlbum
            if (cleanYear.isNotEmpty()) id3v2.year = cleanYear else id3v2.clearFrameSet("TYER")
            if (cleanGenre.isNotEmpty()) id3v2.genreDescription = cleanGenre else id3v2.clearFrameSet("TCON")
            if (cleanTrack.isNotEmpty()) id3v2.track = cleanTrack else id3v2.clearFrameSet("TRCK")
            if (cleanComposer.isNotEmpty()) id3v2.composer = cleanComposer else id3v2.clearFrameSet("TCOM")
            if (cleanComment.isNotEmpty()) id3v2.comment = cleanComment else id3v2.clearFrameSet("COMM")

            if (removeCover) {
                id3v2.clearAlbumImage()
            } else if (coverBitmap != null) {
                val imgBytes = bitmapToJpegBytes(coverBitmap)
                id3v2.clearAlbumImage()
                id3v2.setAlbumImage(imgBytes, "image/jpeg")
            }

            if (tempFile.exists()) tempFile.delete()
            mp3File.save(tempFile.absolutePath)

            if (!tempFile.exists() || tempFile.length() <= 0L) {
                return Result.failure(Exception("Berkas sementara MP3 kosong"))
            }

            val verifiedTemp = Mp3File(tempFile)
            val tempHasCover = verifiedTemp.hasId3v2Tag() && verifiedTemp.id3v2Tag.albumImage != null
            if (coverBitmap != null && !removeCover && !tempHasCover) {
                return Result.failure(Exception("Verifikasi frame APIC gagal"))
            }

            val replaced = if (file.delete() && tempFile.renameTo(file)) {
                true
            } else {
                tempFile.inputStream().use { input ->
                    FileOutputStream(file, false).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                tempFile.delete()
                true
            }

            Result.success(replaced)
        } catch (e: Exception) {
            if (tempFile.exists()) runCatching { tempFile.delete() }
            Result.failure(e)
        }
    }

    private fun writeGenericAudioPermanently(
        file: File,
        extension: String,
        cleanTitle: String,
        cleanArtist: String,
        cleanAlbum: String,
        cleanAlbumArtist: String,
        cleanYear: String,
        cleanGenre: String,
        cleanTrack: String,
        cleanDisc: String,
        cleanComposer: String,
        cleanComment: String,
        coverBitmap: Bitmap?,
        removeCover: Boolean
    ): Result<Boolean> {
        return try {
            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tagOrCreateAndSetDefault

            tag.setField(FieldKey.TITLE, cleanTitle)
            tag.setField(FieldKey.ARTIST, cleanArtist)
            tag.setField(FieldKey.ALBUM, cleanAlbum)
            if (cleanAlbumArtist.isNotEmpty()) tag.setField(FieldKey.ALBUM_ARTIST, cleanAlbumArtist)
            if (cleanYear.isNotEmpty()) tag.setField(FieldKey.YEAR, cleanYear)
            if (cleanGenre.isNotEmpty()) tag.setField(FieldKey.GENRE, cleanGenre)
            if (cleanTrack.isNotEmpty()) tag.setField(FieldKey.TRACK, cleanTrack)
            if (cleanDisc.isNotEmpty()) tag.setField(FieldKey.DISC_NO, cleanDisc)
            if (cleanComposer.isNotEmpty()) tag.setField(FieldKey.COMPOSER, cleanComposer)
            if (cleanComment.isNotEmpty()) tag.setField(FieldKey.COMMENT, cleanComment)

            if (removeCover) {
                runCatching { tag.deleteArtworkField() }
            } else if (coverBitmap != null && extension != "wav") {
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
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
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
            val file = File(filePath)
            val cleanTitle = title.trim().ifBlank {
                file.nameWithoutExtension.ifBlank { "Media Tanpa Judul" }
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

            var permanentFileWritten = false
            var writeFailureReason: String? = null

            if (!file.exists() || !file.isFile) {
                writeFailureReason = "Berkas fisik tidak ditemukan"
            } else if (!file.canWrite()) {
                writeFailureReason = "Berkas dikunci izin sistem Android"
            } else {
                val extension = file.extension.lowercase()
                val writeResult = if (extension == "mp3") {
                    writeMp3Permanently(
                        file = file,
                        cleanTitle = cleanTitle,
                        cleanArtist = cleanArtist,
                        cleanAlbum = cleanAlbum,
                        cleanYear = cleanYear,
                        cleanGenre = cleanGenre,
                        cleanTrack = cleanTrack,
                        cleanComposer = cleanComposer,
                        cleanComment = cleanComment,
                        coverBitmap = coverBitmap,
                        removeCover = removeCover
                    )
                } else {
                    writeGenericAudioPermanently(
                        file = file,
                        extension = extension,
                        cleanTitle = cleanTitle,
                        cleanArtist = cleanArtist,
                        cleanAlbum = cleanAlbum,
                        cleanAlbumArtist = cleanAlbumArtist,
                        cleanYear = cleanYear,
                        cleanGenre = cleanGenre,
                        cleanTrack = cleanTrack,
                        cleanDisc = cleanDisc,
                        cleanComposer = cleanComposer,
                        cleanComment = cleanComment,
                        coverBitmap = coverBitmap,
                        removeCover = removeCover
                    )
                }

                writeResult.fold(
                    onSuccess = { ok ->
                        permanentFileWritten = ok
                        if (!ok) writeFailureReason = "Gagal mengganti berkas fisik"
                    },
                    onFailure = { err ->
                        writeFailureReason = err.message ?: "Gagal menulis tag ke berkas"
                    }
                )
            }

            var effectiveCoverUri: String? = null

            if (permanentFileWritten && file.exists()) {
                clearOverride(context, filePath, mediaUri)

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

                val embeddedAfterWrite = readEmbeddedArtwork(file.absolutePath)
                if (embeddedAfterWrite != null && !removeCover) {
                    val cacheCover = File(context.cacheDir, "player_art_${file.absolutePath.hashCode()}.jpg")
                    FileOutputStream(cacheCover).use { it.write(embeddedAfterWrite.jpegBytes) }
                    effectiveCoverUri = Uri.fromFile(cacheCover).toString()
                } else {
                    effectiveCoverUri = null
                }

                clearCoilCacheFor(context, mediaUri, filePath, effectiveCoverUri)
            } else {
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
                val (savedCoverUri, savedCoverPath) = saveFallbackOverride(
                    context = context,
                    filePath = filePath,
                    mediaUri = mediaUri,
                    info = tagInfo,
                    coverBitmap = coverBitmap,
                    removeCover = removeCover
                )
                effectiveCoverUri = if (removeCover) {
                    null
                } else {
                    savedCoverUri ?: savedCoverPath?.let { Uri.fromFile(File(it)).toString() }
                }
            }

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

            val resultMsg = if (permanentFileWritten) {
                "Tersimpan permanen ke file audio (ID3v2/Tag) & terbaca di player lain!"
            } else {
                "Tersimpan di aplikasi (${writeFailureReason ?: "file fisik dikunci sistem"})"
            }
            Result.success(resultMsg)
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
        if (filePath.isNotBlank() && File(filePath).exists()) {
            val embedded = readEmbeddedArtwork(filePath)
            if (embedded != null) return@withContext embedded.bitmap
        }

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
