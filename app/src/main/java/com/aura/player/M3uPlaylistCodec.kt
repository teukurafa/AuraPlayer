package com.aura.player

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

data class M3uEntry(
    val uri: String,
    val title: String,
    val artist: String = "Unknown Artist",
    val durationMs: Long = 0L
)

data class M3uImportResult(
    val validEntries: List<M3uEntry>,
    val missingEntries: List<M3uEntry>
) {
    val totalCount: Int get() = validEntries.size + missingEntries.size
    val missingCount: Int get() = missingEntries.size
}

object M3uPlaylistCodec {

    /**
     * Mengubah daftar [PlaylistItemEntity] menjadi teks standar `.m3u8` (#EXTM3U / #EXTINF).
     */
    fun encodeToM3u8(items: List<PlaylistItemEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")
        items.forEach { item ->
            val durationSec = if (item.durationMs > 0L) item.durationMs / 1000L else -1L
            val displayArtist = item.artist.trim().ifBlank { "Unknown Artist" }
            val displayTitle = item.title.trim().ifBlank { guessTitleFromUri(item.mediaUri) }
            sb.appendLine("#EXTINF:$durationSec,$displayArtist - $displayTitle")
            sb.appendLine(item.mediaUri)
        }
        return sb.toString()
    }

    /**
     * Membaca dan mem-parsing file `.m3u` atau `.m3u8` dari [sourceUri].
     */
    suspend fun readFromUri(context: Context, sourceUri: Uri): Result<List<M3uEntry>> =
        withContext(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(sourceUri)
                    ?: return@withContext Result.failure(IllegalStateException("Tidak dapat membuka file playlist"))

                val rawText = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { it.readText() }
                val entries = parseM3u(rawText)
                Result.success(entries)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /**
     * Membaca `.m3u` / `.m3u8` sekaligus memisahkan entry yang file-nya masih ada vs sudah dipindah/dihapus.
     */
    suspend fun readValidFromUri(context: Context, sourceUri: Uri): Result<M3uImportResult> =
        withContext(Dispatchers.IO) {
            readFromUri(context, sourceUri).map { entries ->
                filterAccessibleEntries(context, entries)
            }
        }

    /**
     * Memeriksa keberadaan setiap entry agar impor playlist tidak gagal jika ada file yang hilang.
     */
    suspend fun filterAccessibleEntries(
        context: Context,
        entries: List<M3uEntry>
    ): M3uImportResult = withContext(Dispatchers.IO) {
        val valid = mutableListOf<M3uEntry>()
        val missing = mutableListOf<M3uEntry>()

        for (entry in entries) {
            if (isEntryAccessible(context, entry.uri)) {
                valid.add(entry)
            } else {
                missing.add(entry)
            }
        }
        M3uImportResult(validEntries = valid, missingEntries = missing)
    }

    private fun isEntryAccessible(context: Context, uriStr: String): Boolean {
        if (uriStr.isBlank()) return false
        return try {
            when {
                uriStr.startsWith("http://", ignoreCase = true) ||
                    uriStr.startsWith("https://", ignoreCase = true) -> true

                uriStr.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(uriStr).path ?: return false
                    File(path).exists()
                }

                uriStr.startsWith("/") -> File(uriStr).exists()

                uriStr.startsWith("content://", ignoreCase = true) -> {
                    val uri = Uri.parse(uriStr)
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                }

                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Menulis string `.m3u8` ke [targetUri] (hasil dari Storage Access Framework).
     */
    suspend fun writeToUri(context: Context, targetUri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val outputStream = context.contentResolver.openOutputStream(targetUri, "wt")
                    ?: return@withContext Result.failure(IllegalStateException("Tidak dapat menulis ke lokasi tujuan"))
                outputStream.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun parseM3u(rawText: String): List<M3uEntry> {
        val cleaned = rawText.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence().map { it.replace("\r", "").trim() }.toList()
        val result = mutableListOf<M3uEntry>()

        var pendingDurationMs = 0L
        var pendingTitle: String? = null
        var pendingArtist: String? = null

        for (line in lines) {
            if (line.isBlank()) continue

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val metaPart = line.substringAfter(":").trim()
                val commaIdx = metaPart.indexOf(',')
                val durStr = if (commaIdx >= 0) metaPart.substring(0, commaIdx).trim() else metaPart
                val durSec = durStr.toLongOrNull() ?: -1L
                pendingDurationMs = if (durSec > 0L) durSec * 1000L else 0L

                val label = if (commaIdx >= 0) metaPart.substring(commaIdx + 1).trim() else ""
                if (label.contains(" - ")) {
                    pendingArtist = label.substringBefore(" - ").trim().ifBlank { "Unknown Artist" }
                    pendingTitle = label.substringAfter(" - ").trim().ifBlank { null }
                } else {
                    pendingArtist = "Unknown Artist"
                    pendingTitle = label.ifBlank { null }
                }
                continue
            }

            if (line.startsWith("#")) continue

            val normalizedUri = normalizeMediaUri(line)
            if (normalizedUri.isBlank()) continue

            val finalTitle = pendingTitle ?: guessTitleFromUri(normalizedUri)
            val finalArtist = pendingArtist ?: "Unknown Artist"

            result.add(
                M3uEntry(
                    uri = normalizedUri,
                    title = finalTitle,
                    artist = finalArtist,
                    durationMs = pendingDurationMs
                )
            )

            pendingDurationMs = 0L
            pendingTitle = null
            pendingArtist = null
        }

        return result
    }

    private fun normalizeMediaUri(raw: String): String {
        val fixed = raw.trim().replace('\\', '/')
        return when {
            fixed.startsWith("content://", ignoreCase = true) -> fixed
            fixed.startsWith("file://", ignoreCase = true) -> fixed
            fixed.startsWith("http://", ignoreCase = true) -> fixed
            fixed.startsWith("https://", ignoreCase = true) -> fixed
            fixed.startsWith("/") -> "file://$fixed"
            else -> fixed
        }
    }

    private fun guessTitleFromUri(uriStr: String): String {
        val decoded = runCatching { Uri.decode(uriStr) }.getOrDefault(uriStr)
        val lastSegment = decoded.substringAfterLast('/').substringAfterLast(':')
        return lastSegment.substringBeforeLast('.').ifBlank { "Untitled Track" }
    }
}
