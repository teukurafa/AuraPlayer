package com.aura.player

import java.util.regex.Pattern

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

object LrcParser {
    // Format: [00:12.50]Baris lirik
    private val LRC_PATTERN: Pattern = Pattern.compile("\\[(\\d+):(\\d+\\.?\\d*)\\](.*)")
    
    fun parse(lrcText: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        lrcText.lines().forEach { line ->
            val matcher = LRC_PATTERN.matcher(line.trim())
            if (matcher.find()) {
                try {
                    val minutes = matcher.group(1)?.toLongOrNull() ?: 0L
                    val seconds = matcher.group(2)?.toDoubleOrNull() ?: 0.0
                    val text = matcher.group(3)?.trim() ?: ""
                    val timestampMs = (minutes * 60 * 1000) + (seconds * 1000).toLong()
                    if (text.isNotBlank()) {
                        lines.add(LyricLine(timestampMs, text))
                    }
                } catch (e: Exception) {
                    // Abaikan baris yang tidak valid
                }
            }
        }
        return lines.sortedBy { it.timestampMs }
    }
    
    fun formatTimestamp(ms: Long): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val centiseconds = (ms % 1000) / 10
        return String.format("[%02d:%02d.%02d]", minutes, seconds, centiseconds)
    }
}
