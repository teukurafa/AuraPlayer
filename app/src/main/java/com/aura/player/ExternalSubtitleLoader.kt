package com.aura.player

import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.Charset

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class LoadedSubtitleResult(
    val cues: List<SubtitleCue>,
    val sourceLabel: String, // "Auto .srt", "Auto .vtt", "Manual Subtitle"
    val sourcePath: String? = null
)

object ExternalSubtitleLoader {

    private const val OFFSET_PREFS = "aura_subtitle_offsets"
    private const val MANUAL_SUB_PREFS = "aura_manual_subtitle_paths"

    fun getSubtitleOffsetMs(context: Context, mediaUri: String): Long {
        val prefs = context.getSharedPreferences(OFFSET_PREFS, Context.MODE_PRIVATE)
        return prefs.getLong(mediaUri.hashCode().toString(), 0L)
    }

    fun saveSubtitleOffsetMs(context: Context, mediaUri: String, offsetMs: Long) {
        val prefs = context.getSharedPreferences(OFFSET_PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong(mediaUri.hashCode().toString(), offsetMs).apply()
    }

    fun saveManualSubtitlePath(context: Context, mediaUri: String, subtitlePath: String) {
        val prefs = context.getSharedPreferences(MANUAL_SUB_PREFS, Context.MODE_PRIVATE)
        prefs.edit().putString(mediaUri.hashCode().toString(), subtitlePath).apply()
    }

    fun getManualSubtitlePath(context: Context, mediaUri: String): String? {
        val prefs = context.getSharedPreferences(MANUAL_SUB_PREFS, Context.MODE_PRIVATE)
        return prefs.getString(mediaUri.hashCode().toString(), null)
            ?.takeIf { it.isNotBlank() && File(it).exists() }
    }

    fun hasExternalSubtitleNearby(videoPath: String): Boolean {
        if (videoPath.isBlank()) return false
        return findMatchingSubtitleFile(videoPath = videoPath, videoTitle = "") != null
    }

    suspend fun loadSubtitleForVideo(
        context: Context,
        mediaUri: String,
        rawFilePath: String?,
        videoTitle: String
    ): LoadedSubtitleResult? = withContext(Dispatchers.IO) {
        val resolvedVideoPath = TagEditor.resolveActualFilePath(
            context = context,
            mediaUri = mediaUri,
            rawFilePath = rawFilePath,
            title = videoTitle
        ) ?: rawFilePath

        // 1. Cek subtitle yang pernah dipilih manual untuk video ini
        val manualPath = getManualSubtitlePath(context, mediaUri)
        if (manualPath != null) {
            val manualFile = File(manualPath)
            val raw = readTextSmartEncoding(manualFile)
            val cues = parseSubtitleContent(raw)
            if (cues.isNotEmpty()) {
                return@withContext LoadedSubtitleResult(
                    cues = cues,
                    sourceLabel = "Manual .${manualFile.extension.lowercase()}",
                    sourcePath = manualFile.absolutePath
                )
            }
        }

        // 2. Cari berkas .srt atau .vtt otomatis di folder video & folder subtitle umum
        if (!resolvedVideoPath.isNullOrBlank()) {
            val matched = findMatchingSubtitleFile(
                videoPath = resolvedVideoPath,
                videoTitle = videoTitle
            )
            if (matched != null) {
                val raw = readTextSmartEncoding(matched)
                val cues = parseSubtitleContent(raw)
                if (cues.isNotEmpty()) {
                    return@withContext LoadedSubtitleResult(
                        cues = cues,
                        sourceLabel = "Auto .${matched.extension.lowercase()}",
                        sourcePath = matched.absolutePath
                    )
                }
            }
        }

        null
    }

    suspend fun loadSubtitleFromUri(
        context: Context,
        mediaUri: String,
        subtitleUri: Uri
    ): LoadedSubtitleResult? = withContext(Dispatchers.IO) {
        try {
            val displayName = subtitleUri.lastPathSegment?.substringAfterLast("/") ?: "subtitle.srt"
            val ext = displayName.substringAfterLast(".", "srt").lowercase()
            val targetDir = File(context.filesDir, "imported_subtitles").apply {
                if (!exists()) mkdirs()
            }
            val copiedFile = File(targetDir, "sub_${mediaUri.hashCode()}.$ext")

            context.contentResolver.openInputStream(subtitleUri)?.use { input ->
                copiedFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            if (!copiedFile.exists() || copiedFile.length() == 0L) return@withContext null

            val raw = readTextSmartEncoding(copiedFile)
            val cues = parseSubtitleContent(raw)
            if (cues.isEmpty()) return@withContext null

            saveManualSubtitlePath(context, mediaUri, copiedFile.absolutePath)
            LoadedSubtitleResult(
                cues = cues,
                sourceLabel = "Manual .$ext",
                sourcePath = copiedFile.absolutePath
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun findMatchingSubtitleFile(
        videoPath: String,
        videoTitle: String
    ): File? {
        val candidateDirs = linkedSetOf<File>()
        val videoFile = File(videoPath)

        videoFile.parentFile?.let { parent ->
            if (parent.exists() && parent.isDirectory) {
                candidateDirs.add(parent)
                listOf("Subtitles", "Subtitle", "Subs").forEach { subName ->
                    val subDir = File(parent, subName)
                    if (subDir.exists() && subDir.isDirectory) candidateDirs.add(subDir)
                }
            }
        }

        val extRoot = Environment.getExternalStorageDirectory()
        listOf(
            File(extRoot, "Movies/Subtitles"),
            File(extRoot, "Subtitles"),
            File(extRoot, "Download"),
            File(extRoot, "AuraPlayer/Subtitles")
        ).forEach { dir ->
            if (dir.exists() && dir.isDirectory) candidateDirs.add(dir)
        }

        val baseName = videoFile.nameWithoutExtension.trim()
        val cleanTitle = videoTitle
            .replace(Regex("""[\\/:*?"<>|]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val nameCandidates = buildList {
            if (baseName.isNotBlank()) add(baseName)
            if (cleanTitle.isNotBlank() && !cleanTitle.equals(baseName, ignoreCase = true)) {
                add(cleanTitle)
            }
        }.distinct()

        val extensions = listOf("srt", "vtt")

        // 1. Cek kecocokan nama langsung (prioritas .srt lalu .vtt)
        for (ext in extensions) {
            for (dir in candidateDirs) {
                for (name in nameCandidates) {
                    val direct = File(dir, "$name.$ext")
                    if (direct.exists() && direct.isFile && direct.length() > 0L) {
                        return direct
                    }
                }
            }
        }

        // 2. Cek kecocokan case-insensitive / awalan nama di folder video utama
        val primaryDir = videoFile.parentFile
        if (primaryDir != null && primaryDir.exists() && primaryDir.isDirectory) {
            val files = primaryDir.listFiles().orEmpty()
            for (ext in extensions) {
                val matched = files.firstOrNull { f ->
                    f.isFile && f.extension.equals(ext, ignoreCase = true) && (
                        (baseName.isNotBlank() && f.nameWithoutExtension.equals(baseName, ignoreCase = true)) ||
                        (baseName.length >= 4 && f.nameWithoutExtension.startsWith(baseName, ignoreCase = true))
                    )
                }
                if (matched != null && matched.length() > 0L) return matched
            }
        }

        return null
    }

    fun parseSubtitleContent(rawContent: String): List<SubtitleCue> {
        if (rawContent.isBlank()) return emptyList()

        val normalized = rawContent
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .removePrefix("WEBVTT")
            .trim()

        val timeRangeRegex = Regex(
            """(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{2}):(\d{2})[,.](\d{1,3})"""
        )

        val blocks = normalized.split(Regex("""\n\s*\n+"""))
        val result = mutableListOf<SubtitleCue>()

        blocks.forEachIndexed { idx, block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return@forEachIndexed

            // Lewati blok header/note/style VTT jika bukan cue waktu
            val rangeLineIdx = lines.indexOfFirst { line ->
                !line.startsWith("NOTE", ignoreCase = true) &&
                    !line.startsWith("STYLE", ignoreCase = true) &&
                    timeRangeRegex.containsMatchIn(line)
            }
            if (rangeLineIdx < 0) return@forEachIndexed

            val rangeLine = lines[rangeLineIdx]
            val match = timeRangeRegex.find(rangeLine) ?: return@forEachIndexed

            val startMs = parseTimeGroups(
                hGroup = match.groupValues[1],
                mGroup = match.groupValues[2],
                sGroup = match.groupValues[3],
                msGroup = match.groupValues[4]
            )
            val endMs = parseTimeGroups(
                hGroup = match.groupValues[5],
                mGroup = match.groupValues[6],
                sGroup = match.groupValues[7],
                msGroup = match.groupValues[8]
            )

            val cueTextLines = lines.drop(rangeLineIdx + 1)
                .map { cleanCueText(it) }
                .filter { it.isNotEmpty() }

            if (cueTextLines.isNotEmpty() && endMs > startMs) {
                val cueNum = lines.getOrNull(rangeLineIdx - 1)?.toIntOrNull() ?: (idx + 1)
                result.add(
                    SubtitleCue(
                        index = cueNum,
                        startMs = startMs,
                        endMs = endMs,
                        text = cueTextLines.joinToString("\n")
                    )
                )
            }
        }

        return result.sortedBy { it.startMs }
    }

    private fun parseTimeGroups(
        hGroup: String,
        mGroup: String,
        sGroup: String,
        msGroup: String
    ): Long {
        val hours = hGroup.removeSuffix(":").toLongOrNull() ?: 0L
        val minutes = mGroup.toLongOrNull() ?: 0L
        val seconds = sGroup.toLongOrNull() ?: 0L
        val ms = when (msGroup.length) {
            0 -> 0L
            1 -> (msGroup.toLongOrNull() ?: 0L) * 100L
            2 -> (msGroup.toLongOrNull() ?: 0L) * 10L
            else -> msGroup.take(3).toLongOrNull() ?: 0L
        }
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + ms
    }

    private fun cleanCueText(line: String): String {
        return line
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .trim()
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
}
