package com.aura.player

import android.content.Context
import android.os.Environment
import com.mpatric.mp3agic.Mp3File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.nio.charset.Charset

object LocalLyricsAutoLoader {

    private const val OFFSET_PREFS = "aura_lyrics_offsets"

    data class LoadedLyricsResult(
        val rawText: String,
        val lines: List<LyricLine>,
        val sourceLabel: String, // "Tersimpan", "Auto .lrc", "Embedded Tag", "File .txt"
        val sourceFilePath: String? = null
    )

    fun getLyricsOffsetMs(context: Context, mediaUri: String): Long {
        val prefs = context.getSharedPreferences(OFFSET_PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(mediaUri.hashCode().toString(), 0L)
    }

    fun saveLyricsOffsetMs(context: Context, mediaUri: String, offsetMs: Long) {
        val prefs = context.getSharedPreferences(OFFSET_PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong(mediaUri.hashCode().toString(), offsetMs).apply()
    }

    private suspend fun persistLyricsToRepository(
        repository: PlaylistRepository,
        mediaUri: String,
        title: String,
        artist: String,
        lrcText: String
    ) {
        runCatching {
            repository.saveLyrics(
                mediaUri = mediaUri,
                title = title,
                artist = artist,
                lrcText = lrcText
            )
        }
    }

    private fun resolveAudioFilePath(
        context: Context,
        mediaUri: String,
        filePath: String?,
        title: String
    ): String? {
        if (!filePath.isNullOrBlank()) {
            val direct = File(filePath)
            if (direct.exists() && direct.parentFile != null) {
                return filePath
            }
        }

        val cachedList = runCatching { MediaCache.load(context) }.getOrNull().orEmpty()
        val byUri = cachedList.firstOrNull {
            it.uri == mediaUri || mediaUri.endsWith("/${it.id}")
        }
        if (byUri != null && byUri.path.isNotBlank()) {
            return byUri.path
        }

        val cleanTitle = title.trim()
        if (cleanTitle.isNotBlank() && cleanTitle != "Media Tanpa Judul") {
            val byTitle = cachedList.firstOrNull {
                it.title.equals(cleanTitle, ignoreCase = true)
            }
            if (byTitle != null && byTitle.path.isNotBlank()) {
                return byTitle.path
            }
        }

        return filePath
    }

    /**
     * Mencari dan memuat lirik secara otomatis dari:
     * 1. Database lokal (PlaylistRepository)
     * 2. File .lrc di folder yang sama atau folder Lyrics umum
     * 3. Embedded tag lirik di dalam file audio (ID3v2 / Vorbis / MP4)
     * 4. File .txt di folder yang sama
     */
    suspend fun loadBestLyrics(
        context: Context,
        mediaUri: String,
        filePath: String?,
        title: String,
        artist: String,
        repository: PlaylistRepository
    ): LoadedLyricsResult? = withContext(Dispatchers.IO) {
        val resolvedPath = resolveAudioFilePath(
            context = context,
            mediaUri = mediaUri,
            filePath = filePath,
            title = title
        )

        // 1. Cek lirik yang sudah tersimpan di database lokal aplikasi
        val savedDb = runCatching { repository.getLyrics(mediaUri) }.getOrNull()
        if (savedDb != null && savedDb.lrcText.isNotBlank()) {
            val parsed = parseAdvancedLrc(savedDb.lrcText)
            if (parsed.isNotEmpty()) {
                return@withContext LoadedLyricsResult(
                    rawText = savedDb.lrcText,
                    lines = parsed,
                    sourceLabel = "Tersimpan",
                    sourceFilePath = resolvedPath
                )
            }
        }

        // 2. Cari berkas .lrc lokal di folder lagu & folder lirik standar
        val matchedLrcFile = findMatchingLocalFile(
            filePath = resolvedPath,
            title = title,
            artist = artist,
            extensions = listOf("lrc")
        )
        if (matchedLrcFile != null) {
            val raw = readTextSmartEncoding(matchedLrcFile)
            if (raw.isNotBlank()) {
                val parsed = parseAdvancedLrc(raw)
                if (parsed.isNotEmpty()) {
                    persistLyricsToRepository(
                        repository = repository,
                        mediaUri = mediaUri,
                        title = title,
                        artist = artist,
                        lrcText = raw
                    )
                    return@withContext LoadedLyricsResult(
                        rawText = raw,
                        lines = parsed,
                        sourceLabel = "Auto .lrc",
                        sourceFilePath = matchedLrcFile.absolutePath
                    )
                }
            }
        }

        // 3. Baca lirik tertanam (Embedded Lyrics) di dalam file audio
        if (!resolvedPath.isNullOrBlank()) {
            val embeddedText = readEmbeddedLyrics(resolvedPath)
            if (!embeddedText.isNullOrBlank()) {
                val parsed = parseAdvancedLrc(embeddedText)
                if (parsed.isNotEmpty()) {
                    persistLyricsToRepository(
                        repository = repository,
                        mediaUri = mediaUri,
                        title = title,
                        artist = artist,
                        lrcText = embeddedText
                    )
                    return@withContext LoadedLyricsResult(
                        rawText = embeddedText,
                        lines = parsed,
                        sourceLabel = "Embedded Tag",
                        sourceFilePath = resolvedPath
                    )
                }
            }
        }

        // 4. Fallback: cari file .txt dengan nama sama di folder yang sama
        val matchedTxtFile = findMatchingLocalFile(
            filePath = resolvedPath,
            title = title,
            artist = artist,
            extensions = listOf("txt")
        )
        if (matchedTxtFile != null) {
            val raw = readTextSmartEncoding(matchedTxtFile)
            if (raw.isNotBlank()) {
                val parsed = parseAdvancedLrc(raw)
                if (parsed.isNotEmpty()) {
                    return@withContext LoadedLyricsResult(
                        rawText = raw,
                        lines = parsed,
                        sourceLabel = "File .txt",
                        sourceFilePath = matchedTxtFile.absolutePath
                    )
                }
            }
        }

        null
    }

    /**
     * Memindai ulang file .lrc di penyimpanan secara paksa (untuk tombol "Muat Ulang .lrc")
     */
    suspend fun forceScanExternalLrc(
        context: Context,
        mediaUri: String,
        filePath: String?,
        title: String,
        artist: String,
        repository: PlaylistRepository
    ): LoadedLyricsResult? = withContext(Dispatchers.IO) {
        val resolvedPath = resolveAudioFilePath(
            context = context,
            mediaUri = mediaUri,
            filePath = filePath,
            title = title
        )

        val matchedFile = findMatchingLocalFile(
            filePath = resolvedPath,
            title = title,
            artist = artist,
            extensions = listOf("lrc", "txt")
        )
        if (matchedFile != null) {
            val raw = readTextSmartEncoding(matchedFile)
            val parsed = parseAdvancedLrc(raw)
            if (parsed.isNotEmpty()) {
                persistLyricsToRepository(
                    repository = repository,
                    mediaUri = mediaUri,
                    title = title,
                    artist = artist,
                    lrcText = raw
                )
                return@withContext LoadedLyricsResult(
                    rawText = raw,
                    lines = parsed,
                    sourceLabel = if (matchedFile.extension.equals("lrc", true)) "Auto .lrc" else "File .txt",
                    sourceFilePath = matchedFile.absolutePath
                )
            }
        }

        if (!resolvedPath.isNullOrBlank()) {
            val embeddedText = readEmbeddedLyrics(resolvedPath)
            if (!embeddedText.isNullOrBlank()) {
                val parsed = parseAdvancedLrc(embeddedText)
                if (parsed.isNotEmpty()) {
                    persistLyricsToRepository(
                        repository = repository,
                        mediaUri = mediaUri,
                        title = title,
                        artist = artist,
                        lrcText = embeddedText
                    )
                    return@withContext LoadedLyricsResult(
                        rawText = embeddedText,
                        lines = parsed,
                        sourceLabel = "Embedded Tag",
                        sourceFilePath = resolvedPath
                    )
                }
            }
        }
        null
    }

    /**
     * Menyimpan lirik ke file .lrc fisik di folder yang sama dengan berkas audio
     */
    suspend fun exportLyricsToLrcFile(
        audioFilePath: String,
        lrcContent: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val audioFile = File(audioFilePath)
            val targetDir = audioFile.parentFile
                ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Lyrics")
            if (!targetDir.exists()) targetDir.mkdirs()

            val baseName = audioFile.nameWithoutExtension.ifBlank { "aura_lyrics" }
            val lrcFile = File(targetDir, "$baseName.lrc")
            lrcFile.writeText(lrcContent, Charsets.UTF_8)
            Result.success(lrcFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(Exception("Gagal ekspor .lrc: ${e.message}"))
        }
    }

    private fun findMatchingLocalFile(
        filePath: String?,
        title: String,
        artist: String,
        extensions: List<String>
    ): File? {
        val candidateDirs = linkedSetOf<File>()
        val audioFile = filePath?.takeIf { it.isNotBlank() }?.let { File(it) }

        audioFile?.parentFile?.let { parent ->
            if (parent.exists() && parent.isDirectory) {
                candidateDirs.add(parent)
                val subLyrics = File(parent, "Lyrics")
                if (subLyrics.exists() && subLyrics.isDirectory) candidateDirs.add(subLyrics)
            }
        }

        val externalRoot = Environment.getExternalStorageDirectory()
        listOf(
            File(externalRoot, "Music/Lyrics"),
            File(externalRoot, "Lyrics"),
            File(externalRoot, "Download"),
            File(externalRoot, "AuraPlayer/Lyrics")
        ).forEach { dir ->
            if (dir.exists() && dir.isDirectory) candidateDirs.add(dir)
        }

        val baseName = audioFile?.nameWithoutExtension?.trim().orEmpty()
        val cleanTitle = sanitizeName(title)
        val cleanArtist = sanitizeName(artist)

        val exactNames = buildList {
            if (baseName.isNotBlank()) add(baseName)
            if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank() && !cleanArtist.equals("Unknown Artist", true)) {
                add("$cleanArtist - $cleanTitle")
                add("$cleanTitle - $cleanArtist")
            }
            if (cleanTitle.isNotBlank()) add(cleanTitle)
        }.distinct()

        for (dir in candidateDirs) {
            for (name in exactNames) {
                for (ext in extensions) {
                    val direct = File(dir, "$name.$ext")
                    if (direct.exists() && direct.isFile && direct.length() > 0L) {
                        return direct
                    }
                }
            }
        }

        val primaryDir = audioFile?.parentFile
        if (primaryDir != null && primaryDir.exists() && primaryDir.isDirectory) {
            val filesInDir = primaryDir.listFiles().orEmpty()
            for (ext in extensions) {
                val matched = filesInDir.firstOrNull { f ->
                    f.isFile && f.extension.equals(ext, ignoreCase = true) && (
                        (baseName.isNotBlank() && f.nameWithoutExtension.equals(baseName, ignoreCase = true)) ||
                        (cleanTitle.length >= 4 && f.nameWithoutExtension.contains(cleanTitle, ignoreCase = true))
                    )
                }
                if (matched != null && matched.length() > 0L) return matched
            }
        }

        return null
    }

    private fun readEmbeddedLyrics(filePath: String): String? {
        val file = File(filePath)
        if (!file.exists()) return null

        runCatching {
            val audioFile = AudioFileIO.read(file)
            val lyrics = audioFile.tag?.getFirst(FieldKey.LYRICS)
            if (!lyrics.isNullOrBlank()) return lyrics.trim()
        }

        if (file.extension.equals("mp3", ignoreCase = true)) {
            runCatching {
                val mp3File = Mp3File(file)
                if (mp3File.hasId3v2Tag()) {
                    val lyrics = mp3File.id3v2Tag.lyrics
                    if (!lyrics.isNullOrBlank()) return lyrics.trim()
                }
            }
        }
        return null
    }

    private fun readTextSmartEncoding(file: File): String {
        return try {
            val bytes = file.readBytes()
            when {
                bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                    String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                else -> String(bytes, Charset.forName("UTF-8"))
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun parseAdvancedLrc(rawText: String): List<LyricLine> {
        if (rawText.isBlank()) return emptyList()

        val timeRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
        val offsetRegex = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

        var fileOffsetMs = 0L
        offsetRegex.find(rawText)?.let { match ->
            fileOffsetMs = match.groupValues[1].toLongOrNull() ?: 0L
        }

        val timedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<String>()

        rawText.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach

            if (trimmed.matches(Regex("""^\[(ar|ti|al|au|by|length|re|ve|offset):.*]$""", RegexOption.IGNORE_CASE))) {
                return@forEach
            }

            val matches = timeRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricBody = trimmed.replace(timeRegex, "").trim()
                if (lyricBody.isNotEmpty()) {
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = m.groupValues[3]
                        val msPart = when (fracStr.length) {
                            0 -> 0L
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            else -> fracStr.take(3).toLongOrNull() ?: 0L
                        }
                        val timestamp = (min * 60_000L + sec * 1_000L + msPart + fileOffsetMs)
                            .coerceAtLeast(0L)
                        timedLines.add(LyricLine(timestampMs = timestamp, text = lyricBody))
                    }
                }
            } else {
                plainLines.add(trimmed)
            }
        }

        if (timedLines.isNotEmpty()) {
            return timedLines.sortedBy { it.timestampMs }
        }

        return plainLines.mapIndexed { index, line ->
            LyricLine(timestampMs = index * 3500L, text = line)
        }
    }

    private fun sanitizeName(input: String): String {
        return input
            .replace(Regex("""[\\/:*?"<>|]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
