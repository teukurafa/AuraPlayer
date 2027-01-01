package com.aura.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Palet warna sapuan lirik khusus Papan Karaoke Studio (terisolasi dari main player).
 * Semua warna dipilih agar kontras tinggi di atas latar gelap #111620.
 */
enum class KaraokeSweepTheme(val label: String, val sweepColor: Color) {
    GOLD("Kuning Emas", Color(0xFFFFD600)),
    CYAN("Biru Cyan", Color(0xFF00E5FF)),
    GREEN("Hijau Neon", Color(0xFF4ADE80)),
    RED("Merah Coral", Color(0xFFFF5C72))
}

private data class KaraokeWordStamp(
    val timeMs: Long,
    val text: String,
    val startCharIndex: Int,
    val endCharIndex: Int
)

private data class ParsedKaraokeLine(
    val timeMs: Long,
    val cleanText: String,
    val words: List<KaraokeWordStamp>
)

private val wordTagRegex = Regex("""<(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?>""")

/**
 * Parser lokal di dalam Karaoke Studio:
 * - Jika baris mengandung tag Enhanced LRC (<mm:ss.xx>), ekstrak timestamp per kata.
 * - Jika LRC biasa, biarkan words kosong sehingga otomatis memakai Smooth Line Wipe.
 */
private fun parseKaraokeLine(line: KaraokeLyricLine): ParsedKaraokeLine {
    val raw = line.text
    val matches = wordTagRegex.findAll(raw).toList()
    if (matches.isEmpty()) {
        return ParsedKaraokeLine(
            timeMs = line.timeMs,
            cleanText = raw.trim(),
            words = emptyList()
        )
    }

    val cleanBuilder = StringBuilder()
    val wordList = mutableListOf<KaraokeWordStamp>()
    for (i in matches.indices) {
        val m = matches[i]
        val min = m.groupValues[1].toLongOrNull() ?: 0L
        val sec = m.groupValues[2].toLongOrNull() ?: 0L
        val fracStr = m.groupValues[3]
        val ms = when (fracStr.length) {
            0 -> 0L
            1 -> fracStr.toLong() * 100L
            2 -> fracStr.toLong() * 10L
            else -> fracStr.take(3).toLong()
        }
        val stampMs = (min * 60_000L) + (sec * 1_000L) + ms

        val segStart = m.range.last + 1
        val segEnd = if (i + 1 < matches.size) matches[i + 1].range.first else raw.length
        val chunk = raw.substring(segStart, segEnd)
        if (chunk.isNotEmpty()) {
            val startChar = cleanBuilder.length
            cleanBuilder.append(chunk)
            val endChar = cleanBuilder.length
            wordList.add(KaraokeWordStamp(stampMs, chunk, startChar, endChar))
        }
    }

    val cleaned = cleanBuilder.toString().trim()
    return ParsedKaraokeLine(
        timeMs = if (wordList.isNotEmpty()) minOf(line.timeMs, wordList.first().timeMs) else line.timeMs,
        cleanText = cleaned.ifEmpty { raw.replace(wordTagRegex, "").trim() },
        words = wordList
    )
}

/**
 * Menghitung progres sapuan warna horizontal (0f..1f) untuk satu baris lirik.
 * Otomatis memakai timestamp per-kata jika tersedia, atau interpolasi halus per-baris.
 */
private fun computeLineSweepProgress(
    line: ParsedKaraokeLine,
    nextLineTimeMs: Long,
    currentPosMs: Long
): Float {
    val lineLen = line.cleanText.length.coerceAtLeast(1)
    if (currentPosMs <= line.timeMs) return 0f

    val lineEndMs = if (nextLineTimeMs > line.timeMs) nextLineTimeMs else (line.timeMs + 4500L)
    if (currentPosMs >= lineEndMs) return 1f

    if (line.words.isNotEmpty()) {
        for (i in line.words.indices) {
            val w = line.words[i]
            val wEnd = if (i + 1 < line.words.size) line.words[i + 1].timeMs else lineEndMs
            if (currentPosMs < w.timeMs) {
                return (w.startCharIndex.toFloat() / lineLen).coerceIn(0f, 1f)
            }
            if (currentPosMs <= wEnd) {
                val dur = (wEnd - w.timeMs).coerceAtLeast(1L)
                val localFrac = ((currentPosMs - w.timeMs).toFloat() / dur).coerceIn(0f, 1f)
                val charPos = w.startCharIndex + (w.endCharIndex - w.startCharIndex) * localFrac
                return (charPos / lineLen).coerceIn(0f, 1f)
            }
        }
        return 1f
    }

    val dur = (lineEndMs - line.timeMs).coerceAtLeast(1L)
    return ((currentPosMs - line.timeMs).toFloat() / dur).coerceIn(0f, 1f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KaraokeStudioScreen(
    songTitle: String,
    songArtist: String,
    sourceUri: Uri?,
    lyrics: List<KaraokeLyricLine> = emptyList(),
    accentColor: Color = Color(0xFF00E5FF),
    onSelectNewFile: (title: String, artist: String, uri: Uri) -> Unit = { _, _, _ -> },
    onBack: () -> Unit,
    onExportComplete: ((Uri) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelManager = remember { KaraokeModelManager(context) }
    val separatorEngine = remember { VocalSeparatorEngine(context) }
    val micRecorder = remember { MicRecorder() }

    val sepStatus by KaraokeSeparationService.status.collectAsState()

    var selectedModelId by remember { mutableStateOf(KaraokeModelCatalog.DEFAULT_MODEL_ID) }
    var separatedResult by remember(sourceUri, songTitle) { mutableStateOf<SeparatedTrackResult?>(null) }
    var existingSeparated by remember(sourceUri, songTitle) { mutableStateOf<SeparatedTrackResult?>(null) }

    var isCheckingKaraoke by remember { mutableStateOf(false) }
    var isDetectedKaraoke by remember(sourceUri, songTitle) { mutableStateOf(false) }

    var effects by remember { mutableStateOf(VocalEffectSettings()) }
    var activePreset by remember { mutableStateOf(VocalPreset.STUDIO_POP) }
    var sweepTheme by remember { mutableStateOf(KaraokeSweepTheme.GOLD) }

    var isPlaying by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var hasRecording by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showEffectsSheet by remember { mutableStateOf(false) }
    var showInternalPicker by remember { mutableStateOf(false) }
    var showGuideDialog by remember { mutableStateOf(false) }

    // State VU Meter & status mesin audio real-time
    var micPeakLevel by remember { mutableFloatStateOf(0f) }
    var oboeEngineActive by remember { mutableStateOf(false) }

    // Auto-loader lirik lokal khusus Karaoke Studio:
    // Tetap membaca parameter `lyrics` dari main player jika tersedia,
    // atau otomatis mencari file .lrc / .txt di folder yang sama (Pustaka maupun File Manager).
    var fallbackLyrics by remember(sourceUri, songTitle, songArtist) {
        mutableStateOf<List<KaraokeLyricLine>>(emptyList())
    }

    LaunchedEffect(sourceUri, songTitle, songArtist, lyrics) {
        if (lyrics.isNotEmpty() || (sourceUri == null && songTitle.isBlank())) {
            fallbackLyrics = emptyList()
            return@LaunchedEffect
        }

        fallbackLyrics = withContext(Dispatchers.IO) {
            fun resolvePathFromUriOrCache(): String? {
                val uri = sourceUri
                if (uri != null) {
                    if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                        return uri.path
                    }
                    if (DocumentsContract.isDocumentUri(context, uri)) {
                        runCatching {
                            val docId = DocumentsContract.getDocumentId(uri)
                            if (docId.startsWith("primary:", ignoreCase = true)) {
                                val rel = docId.substringAfter(":")
                                val candidate = File(Environment.getExternalStorageDirectory(), rel)
                                if (candidate.exists()) return candidate.absolutePath
                            }
                        }
                    }
                }

                val cachedList = runCatching { MediaCache.load(context) }.getOrNull().orEmpty()
                val uriStr = uri?.toString().orEmpty()
                val matched = cachedList.firstOrNull {
                    uriStr.isNotBlank() && (it.uri == uriStr || uriStr.endsWith("/${it.id}"))
                } ?: cachedList.firstOrNull {
                    songTitle.isNotBlank() && it.title.equals(songTitle.trim(), ignoreCase = true)
                }
                return matched?.path?.takeIf { it.isNotBlank() }
            }

            fun readSmartText(file: File): String = runCatching {
                val bytes = file.readBytes()
                when {
                    bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                        String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                    bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                        String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                    bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                        String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                    else -> String(bytes, Charsets.UTF_8)
                }
            }.getOrDefault("")

            fun sanitize(input: String): String =
                input.replace(Regex("""[\\/:*?"<>|]"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()

            val resolvedPath = resolvePathFromUriOrCache()
            val audioFile = resolvedPath?.let { File(it) }

            val candidateDirs = linkedSetOf<File>()
            audioFile?.parentFile?.let { parent ->
                if (parent.exists() && parent.isDirectory) {
                    candidateDirs.add(parent)
                    File(parent, "Lyrics").takeIf { it.exists() && it.isDirectory }?.let(candidateDirs::add)
                }
            }
            val externalRoot = Environment.getExternalStorageDirectory()
            listOf("Music/Lyrics", "Lyrics", "Download", "AuraPlayer/Lyrics").forEach { rel ->
                File(externalRoot, rel).takeIf { it.exists() && it.isDirectory }?.let(candidateDirs::add)
            }

            val baseName = audioFile?.nameWithoutExtension?.trim().orEmpty()
            val cleanTitle = sanitize(songTitle)
            val cleanArtist = sanitize(songArtist)
            val exactNames = buildList {
                if (baseName.isNotBlank()) add(baseName)
                if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank() &&
                    !cleanArtist.equals("Unknown Artist", true) &&
                    !cleanArtist.equals("File Manager", true)
                ) {
                    add("$cleanArtist - $cleanTitle")
                    add("$cleanTitle - $cleanArtist")
                }
                if (cleanTitle.isNotBlank()) add(cleanTitle)
            }.distinct()

            var rawText = ""
            for (ext in listOf("lrc", "txt")) {
                if (rawText.isNotBlank()) break
                for (dir in candidateDirs) {
                    if (rawText.isNotBlank()) break
                    val files = dir.listFiles().orEmpty()
                    val matched = files.firstOrNull { f ->
                        f.isFile &&
                            f.length() > 0L &&
                            f.extension.equals(ext, ignoreCase = true) &&
                            exactNames.any { name ->
                                f.nameWithoutExtension.equals(name, ignoreCase = true)
                            }
                    } ?: files.firstOrNull { f ->
                        cleanTitle.length >= 4 &&
                            f.isFile &&
                            f.length() > 0L &&
                            f.extension.equals(ext, ignoreCase = true) &&
                            f.nameWithoutExtension.contains(cleanTitle, ignoreCase = true)
                    }
                    if (matched != null) {
                        rawText = readSmartText(matched)
                    }
                }
            }

            if (rawText.isBlank()) {
                emptyList()
            } else {
                LocalLyricsAutoLoader.parseAdvancedLrc(rawText).map {
                    KaraokeLyricLine(timeMs = it.timestampMs, text = it.text)
                }
            }
        }
    }

    val effectiveLyrics = if (lyrics.isNotEmpty()) lyrics else fallbackLyrics
    val parsedLyrics = remember(effectiveLyrics) {
        effectiveLyrics.map { parseKaraokeLine(it) }
    }

    val micRawFile = remember(sourceUri, songTitle) {
        val key = "${sourceUri}_${songTitle}".hashCode()
        File(context.cacheDir, "karaoke_mic_${key}.wav")
    }

    val instPlayer = remember {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }
    val vocalPlayer = remember {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }
    val micPreviewPlayer = remember {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_OFF }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecording) micRecorder.stop()
            instPlayer.release()
            vocalPlayer.release()
            micPreviewPlayer.release()
        }
    }

    fun syncGuideVocalState(posMs: Long = instPlayer.currentPosition.coerceAtLeast(0L)) {
        val hasVocalTrack = separatedResult?.vocalUri != null
        val activeGuide = hasVocalTrack && effects.guideVocalVolume > 0.005f
        if (!activeGuide) {
            vocalPlayer.volume = 0f
            if (vocalPlayer.isPlaying) vocalPlayer.pause()
        } else {
            vocalPlayer.volume = effects.guideVocalVolume.coerceIn(0f, 1f)
            if (isPlaying) {
                if (kotlin.math.abs(vocalPlayer.currentPosition - posMs) > 80L) {
                    vocalPlayer.seekTo(posMs)
                }
                if (!vocalPlayer.isPlaying) vocalPlayer.play()
            }
        }
    }

    fun resetAllToStart(showToast: Boolean = true) {
        if (isRecording) {
            micRecorder.stop()
            isRecording = false
            oboeEngineActive = false
            micPeakLevel = 0f
        }
        instPlayer.pause()
        vocalPlayer.pause()
        vocalPlayer.volume = 0f
        micPreviewPlayer.pause()
        micPreviewPlayer.clearMediaItems()
        instPlayer.seekTo(0L)
        if (separatedResult?.vocalUri != null) vocalPlayer.seekTo(0L)
        if (micRawFile.exists()) micRawFile.delete()
        isPlaying = false
        hasRecording = false
        currentPosMs = 0L
        if (showToast) {
            Toast.makeText(context, "Rekaman direset. Musik kembali ke 00:00.", Toast.LENGTH_SHORT).show()
        }
    }

    fun startFreshRecording() {
        resetAllToStart(showToast = false)
        if (micRecorder.start(micRawFile, effects)) {
            isRecording = true
            hasRecording = false
            oboeEngineActive = micRecorder.isOboeActive
            instPlayer.seekTo(0L)
            instPlayer.play()
            isPlaying = true
            syncGuideVocalState(0L)
        } else {
            Toast.makeText(context, "Gagal mengaktifkan mikrofon.", Toast.LENGTH_SHORT).show()
        }
    }

    fun stopActiveRecording() {
        if (!isRecording) return
        micRecorder.stop()
        instPlayer.pause()
        vocalPlayer.pause()
        isPlaying = false
        isRecording = false
        oboeEngineActive = false
        micPeakLevel = 0f
        hasRecording = micRawFile.exists() && micRawFile.length() > 44L
        if (hasRecording) {
            micPreviewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(micRawFile)))
            micPreviewPlayer.prepare()
            instPlayer.seekTo(0L)
            if (separatedResult?.vocalUri != null) vocalPlayer.seekTo(0L)
            micPreviewPlayer.seekTo(0L)
            currentPosMs = 0L
            Toast.makeText(context, "Rekaman selesai. Tekan Play untuk dengar hasil, Simpan, atau Reset.", Toast.LENGTH_SHORT).show()
        }
    }

    fun togglePreviewPlayPause() {
        if (isRecording) return
        if (isPlaying) {
            instPlayer.pause()
            vocalPlayer.pause()
            micPreviewPlayer.pause()
            isPlaying = false
        } else {
            val pos = instPlayer.currentPosition.coerceAtLeast(0L)
            if (hasRecording && micRawFile.exists() && micRawFile.length() > 44L) {
                if (micPreviewPlayer.mediaItemCount == 0) {
                    micPreviewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(micRawFile)))
                    micPreviewPlayer.prepare()
                }
                val targetMic = (pos - effects.micOffsetMs).coerceAtLeast(0L)
                micPreviewPlayer.seekTo(targetMic)
                micPreviewPlayer.volume = effects.totalMicGain().coerceIn(0f, 1f)
                micPreviewPlayer.play()
            }
            instPlayer.play()
            isPlaying = true
            syncGuideVocalState(pos)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startFreshRecording()
        } else {
            Toast.makeText(context, "Izin mikrofon diperlukan untuk merekam vokal.", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestStartRecording() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startFreshRecording()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val fileManagerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            var displayName: String? = null
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = cursor.getString(idx)
                    }
                }
            }
            val cleanTitle = (displayName ?: uri.lastPathSegment?.substringAfterLast("/") ?: "Lagu Karaoke")
                .substringBeforeLast(".")
                .ifBlank { "Lagu Karaoke" }

            resetAllToStart(showToast = false)
            onSelectNewFile(cleanTitle, "File Manager", uri)
        }
    }

    LaunchedEffect(sepStatus) {
        val current = sepStatus
        if (current is SeparationStatus.Completed && current.songTitle == songTitle) {
            existingSeparated = current.result
            separatedResult = current.result
            effects = effects.copy(musicVolume = 0.72f, guideVocalVolume = 0.0f)
            KaraokeSeparationService.resetStatus()
        }
    }

    LaunchedEffect(sourceUri, songTitle) {
        val target = sourceUri ?: run {
            existingSeparated = null
            separatedResult = null
            isDetectedKaraoke = false
            return@LaunchedEffect
        }
        if (songTitle.isBlank()) return@LaunchedEffect

        separatedResult = null
        val existing = separatorEngine.findExistingSeparatedTrack(songTitle)
        if (existing != null) {
            existingSeparated = existing
            isDetectedKaraoke = false
            return@LaunchedEffect
        }

        existingSeparated = null
        isCheckingKaraoke = true
        isDetectedKaraoke = separatorEngine.detectIfAlreadyKaraoke(target, songTitle)
        isCheckingKaraoke = false
    }

    LaunchedEffect(separatedResult) {
        val res = separatedResult ?: return@LaunchedEffect
        instPlayer.setMediaItem(MediaItem.fromUri(res.instrumentalUri))
        instPlayer.prepare()
        if (res.vocalUri != null) {
            vocalPlayer.setMediaItem(MediaItem.fromUri(res.vocalUri))
            vocalPlayer.prepare()
        } else {
            vocalPlayer.clearMediaItems()
        }
        instPlayer.volume = effects.musicVolume
        vocalPlayer.volume = 0f
        vocalPlayer.pause()
    }

    LaunchedEffect(effects, isPlaying) {
        micRecorder.updateLiveSettings(effects)
        oboeEngineActive = isRecording && micRecorder.isOboeActive
        instPlayer.volume = effects.musicVolume
        micPreviewPlayer.volume = effects.totalMicGain().coerceIn(0f, 1f)
        val pitchFactor = 2.0.pow(effects.pitchSemitones / 12.0).toFloat()
        val params = PlaybackParameters(1.0f, pitchFactor)
        instPlayer.playbackParameters = params
        vocalPlayer.playbackParameters = params
        syncGuideVocalState()
    }

    // Update posisi waktu setiap ~45 ms agar sapuan lirik VCD/DVD bergerak mulus
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPosMs = instPlayer.currentPosition.coerceAtLeast(0L)
            if (instPlayer.duration > 0L) durationMs = instPlayer.duration
            if (instPlayer.playbackState == Player.STATE_ENDED) {
                isPlaying = false
                if (isRecording) {
                    stopActiveRecording()
                } else {
                    micPreviewPlayer.pause()
                    vocalPlayer.pause()
                }
            }
            delay(45L)
        }
    }

    // Polling VU Meter & status mesin (~20 fps) hanya saat merekam
    LaunchedEffect(isRecording) {
        if (!isRecording) {
            micPeakLevel = 0f
            oboeEngineActive = false
            return@LaunchedEffect
        }
        while (isRecording) {
            micPeakLevel = micRecorder.getLivePeakLevel()
            oboeEngineActive = micRecorder.isOboeActive
            delay(50L)
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0E14),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B0E14)),
                navigationIcon = {
                    IconButton(onClick = {
                        if (separatedResult != null) {
                            resetAllToStart(showToast = false)
                            showEffectsSheet = false
                            separatedResult = null
                        } else {
                            if (isRecording) micRecorder.stop()
                            instPlayer.pause()
                            vocalPlayer.pause()
                            micPreviewPlayer.pause()
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = songTitle.ifBlank { "Pilih Lagu Karaoke" },
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Karaoke Studio • ${songArtist.ifBlank { "Belum ada lagu dipilih" }}",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    AuraInfoButton(
                        onClick = { showGuideDialog = true },
                        tint = accentColor
                    )
                    if (separatedResult != null) {
                        IconButton(onClick = { showEffectsSheet = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Rak Efek Vokal", tint = accentColor)
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            val activeSep = separatedResult
            if (activeSep == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showInternalPicker = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.LibraryMusic, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pustaka", color = Color.White, maxLines = 1)
                        }

                        Button(
                            onClick = { fileManagerLauncher.launch(arrayOf("audio/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF1C2331),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("File Manager", maxLines = 1)
                        }
                    }

                    if (isCheckingKaraoke) {
                        Surface(
                            color = Color(0xFF141923),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = accentColor, strokeWidth = 2.dp)
                                Text("Memeriksa apakah file sudah karaoke / minus-one...", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                            }
                        }
                    }

                    val savedSep = existingSeparated
                    if (savedSep != null) {
                        Surface(
                            color = Color(0xFF0E2A22),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "File ini sudah pernah dipisahkan vokalnya!",
                                    color = Color(0xFF4ADE80),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "Anda bisa langsung masuk ke Panggung Karaoke memakai hasil sebelumnya, atau pilih mesin AI yang lebih kuat di bawah lalu pisahkan ulang.",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 12.sp
                                )
                                Button(
                                    onClick = {
                                        separatedResult = savedSep
                                        effects = effects.copy(musicVolume = 0.72f, guideVocalVolume = 0f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF22C55E),
                                        contentColor = Color(0xFF081018)
                                    )
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Langsung ke Karaoke", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else if (isDetectedKaraoke && sourceUri != null) {
                        Surface(
                            color = Color(0xFF0E2A22),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "File terdeteksi sudah Karaoke / Tanpa Vokal!",
                                    color = Color(0xFF4ADE80),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "Anda bisa langsung masuk ke Panggung Karaoke tanpa menunggu AI, atau tetap jalankan pemisahan suara dengan mesin di bawah.",
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 12.sp
                                )
                                Button(
                                    onClick = {
                                        separatedResult = SeparatedTrackResult(
                                            songFolderName = VocalSeparatorEngine.sanitizeFolderName(songTitle),
                                            instrumentalUri = sourceUri,
                                            vocalUri = null,
                                            fromCache = true,
                                            detectedAsKaraoke = true
                                        )
                                        effects = effects.copy(musicVolume = 0.72f, guideVocalVolume = 0f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF22C55E),
                                        contentColor = Color(0xFF081018)
                                    )
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Langsung ke Karaoke (Tanpa AI)", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (sourceUri == null) {
                        Surface(
                            color = Color(0xFF141923),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.AudioFile, contentDescription = null, tint = accentColor, modifier = Modifier.size(36.dp))
                                Text("Belum ada file audio dipilih", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "Pilih lagu dari Pustaka atau File Manager.\nHasil pemisahan disimpan rapi di:\nMusic/${VocalSeparatorEngine.ROOT_KARAOKE_FOLDER}/<Judul Lagu>/",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    Text("Pilih Mesin Pemisah Vokal AI", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Setiap lagu disimpan di folder sendiri (instrumen.wav & vokal.wav) agar bisa dipakai ulang atau dipisahkan ulang kapan saja.",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )

                    KaraokeModelCatalog.models.forEach { spec ->
                        val isSelected = spec.id == selectedModelId
                        val isDownloaded = modelManager.isModelDownloaded(spec)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedModelId = spec.id },
                            color = if (isSelected) accentColor.copy(alpha = 0.14f) else Color(0xFF141923),
                            shape = RoundedCornerShape(14.dp),
                            border = if (isSelected) ButtonDefaults.outlinedButtonBorder.copy(width = 1.2.dp) else null
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedModelId = spec.id },
                                    colors = RadioButtonDefaults.colors(selectedColor = accentColor)
                                )
                                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(spec.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text(
                                            if (isDownloaded) "Siap" else spec.badge,
                                            color = if (isDownloaded) Color(0xFF22C55E) else accentColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(spec.description, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    val running = sepStatus as? SeparationStatus.Running
                    val failed = sepStatus as? SeparationStatus.Failed

                    if (running != null) {
                        Surface(
                            color = Color(0xFF141923),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(running.stage, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                LinearProgressIndicator(
                                    progress = { running.percent / 100f },
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)),
                                    color = accentColor,
                                    trackColor = Color(0xFF1C2331)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("${running.percent}%", color = accentColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    TextButton(onClick = { KaraokeSeparationService.cancel(context) }) {
                                        Text("Batalkan", color = Color(0xFFFF5C72))
                                    }
                                }
                            }
                        }
                    } else {
                        if (failed != null) {
                            Text(failed.error, color = Color(0xFFFF5C72), fontSize = 12.sp)
                        }
                        Button(
                            enabled = sourceUri != null,
                            onClick = {
                                val target = sourceUri ?: return@Button
                                KaraokeSeparationService.startSeparation(
                                    context = context,
                                    sourceUri = target,
                                    songTitle = songTitle,
                                    modelId = selectedModelId
                                )
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = Color(0xFF081018),
                                disabledContainerColor = Color(0xFF1C2331),
                                disabledContentColor = Color(0xFF64748B)
                            )
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    sourceUri == null -> "Pilih File Audio Dulu"
                                    existingSeparated != null -> "Pisahkan Ulang dengan AI"
                                    isDetectedKaraoke -> "Tetap Pisahkan dengan AI"
                                    else -> "Mulai Pisahkan Vokal"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            } else {
                // Status bar + Badge mesin audio (OBOE / FALLBACK / STANDBY)
                Surface(
                    color = Color(0xFF141923),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                when {
                                    isRecording -> "MEREKAM • Tekan Stop jika selesai."
                                    hasRecording -> "PREVIEW • Play, Simpan, atau Reset."
                                    else -> "SIAP • Play = tes • Mic = rekam."
                                },
                                color = when {
                                    isRecording -> Color(0xFFFF5C72)
                                    hasRecording -> Color(0xFF4ADE80)
                                    else -> Color(0xFF94A3B8)
                                },
                                fontSize = 11.sp,
                                fontWeight = if (isRecording || hasRecording) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            val badgeText: String
                            val badgeColor: Color
                            when {
                                isRecording && oboeEngineActive -> {
                                    badgeText = "OBOE • LOW LATENCY"
                                    badgeColor = Color(0xFF22C55E)
                                }
                                isRecording && effects.liveMonitorEnabled -> {
                                    badgeText = "FALLBACK • KOTLIN"
                                    badgeColor = Color(0xFFFACC15)
                                }
                                isRecording -> {
                                    badgeText = "MIC • DIRECT"
                                    badgeColor = accentColor
                                }
                                OboeBridge.isAvailable -> {
                                    badgeText = "OBOE READY"
                                    badgeColor = accentColor.copy(alpha = 0.85f)
                                }
                                else -> {
                                    badgeText = "KOTLIN AUDIO"
                                    badgeColor = Color(0xFF94A3B8)
                                }
                            }
                            Surface(
                                color = badgeColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = badgeText,
                                    color = badgeColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (isRecording) {
                            MicVuMeterBar(peakLevel = micPeakLevel)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Papan Lirik Gaya VCD/DVD (2 baris + sapuan warna kiri ke kanan + titik countdown)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF111620))
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (parsedLyrics.isEmpty()) {
                        Text(
                            "Lirik sinkron belum tersedia untuk lagu ini.\nMusik minus-one siap dinyanyikan!",
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center,
                            fontSize = 14.sp
                        )
                    } else {
                        val activeIdx = parsedLyrics.indexOfLast { it.timeMs <= currentPosMs }
                        val firstUpcomingIdx = if (activeIdx < 0) 0 else activeIdx
                        val currentLine = parsedLyrics[firstUpcomingIdx]
                        val nextLine = parsedLyrics.getOrNull(firstUpcomingIdx + 1)

                        val isBeforeFirstLine = activeIdx < 0
                        val nextLineTimeMs = nextLine?.timeMs ?: (currentLine.timeMs + 4500L)
                        val sweepProgress = if (isBeforeFirstLine) {
                            0f
                        } else {
                            computeLineSweepProgress(currentLine, nextLineTimeMs, currentPosMs)
                        }

                        // Countdown 4 titik saat intro sebelum baris pertama (> 3.5 detik)
                        val timeUntilFirst = currentLine.timeMs - currentPosMs
                        val showCountdown = isBeforeFirstLine && timeUntilFirst in 1L..4000L
                        val litDots = if (showCountdown) {
                            ((4000L - timeUntilFirst) / 1000L).toInt().coerceIn(1, 4)
                        } else {
                            0
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            if (showCountdown) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    for (d in 1..4) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (d <= litDots) sweepTheme.sweepColor
                                                    else Color.White.copy(alpha = 0.22f)
                                                )
                                        )
                                    }
                                }
                            } else if (currentLine.words.isNotEmpty()) {
                                Surface(
                                    color = sweepTheme.sweepColor.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "PER-KATA AKTIF",
                                        color = sweepTheme.sweepColor.copy(alpha = 0.85f),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            KaraokeSweepText(
                                text = currentLine.cleanText,
                                progress = sweepProgress,
                                baseColor = Color.White.copy(alpha = 0.90f),
                                sweepColor = sweepTheme.sweepColor,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (nextLine != null) {
                                Text(
                                    text = nextLine.cleanText,
                                    color = Color(0xFF94A3B8).copy(alpha = 0.72f),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(formatTime(currentPosMs), color = Color(0xFF94A3B8), fontSize = 11.sp)
                    Slider(
                        value = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                        onValueChange = { frac ->
                            if (!isRecording) {
                                val target = (frac * durationMs).toLong()
                                instPlayer.seekTo(target)
                                if (activeSep.vocalUri != null && effects.guideVocalVolume > 0.005f) {
                                    vocalPlayer.seekTo(target)
                                }
                                if (hasRecording && micPreviewPlayer.mediaItemCount > 0) {
                                    micPreviewPlayer.seekTo((target - effects.micOffsetMs).coerceAtLeast(0L))
                                }
                                currentPosMs = target
                            }
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                    )
                    Text(formatTime(durationMs), color = Color(0xFF94A3B8), fontSize = 11.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = { resetAllToStart(showToast = true) },
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF1C2331))
                        ) {
                            Icon(Icons.Default.Replay, contentDescription = "Reset Rekaman", tint = Color.White)
                        }
                        Text("Reset", color = Color(0xFF94A3B8), fontSize = 10.sp)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            enabled = !isRecording,
                            onClick = { togglePreviewPlayPause() },
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) Color(0xFF1C2331) else accentColor)
                        ) {
                            Icon(
                                if (isPlaying && !isRecording) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Tes Dengar",
                                tint = if (isRecording) Color(0xFF64748B) else Color(0xFF081018),
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Text(
                            if (hasRecording) "Dengar Hasil" else "Tes Musik",
                            color = if (isRecording) Color(0xFF64748B) else accentColor,
                            fontSize = 10.sp
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = {
                                if (isRecording) {
                                    stopActiveRecording()
                                } else {
                                    requestStartRecording()
                                }
                            },
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) Color(0xFFFF5C72) else Color(0xFF2D1C22))
                        ) {
                            Icon(
                                if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isRecording) "Stop Rekam" else "Mulai Rekam",
                                tint = if (isRecording) Color.White else Color(0xFFFF5C72)
                            )
                        }
                        Text(
                            if (isRecording) "Stop Rekam" else "Rekam",
                            color = Color(0xFFFF5C72),
                            fontSize = 10.sp
                        )
                    }
                }

                if (hasRecording && !isRecording) {
                    Button(
                        enabled = !isExporting,
                        onClick = {
                            scope.launch {
                                isExporting = true
                                exportProgress = 0
                                val res = KaraokeAudioMixer.mixAndExport(
                                    context = context,
                                    songFolderName = activeSep.songFolderName,
                                    instUri = activeSep.instrumentalUri,
                                    vocalUri = activeSep.vocalUri,
                                    micRawFile = micRawFile,
                                    settings = effects,
                                    onProgress = { exportProgress = it }
                                )
                                isExporting = false
                                res.onSuccess { uri ->
                                    Toast.makeText(
                                        context,
                                        "Rekaman tersimpan di Music/${VocalSeparatorEngine.ROOT_KARAOKE_FOLDER}/${activeSep.songFolderName}!",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    onExportComplete?.invoke(uri)
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        "Gagal mengekspor: ${err.message}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E), contentColor = Color(0xFF081018))
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isExporting) "Menyimpan... $exportProgress%" else "Simpan (${effects.exportFormat.extension.uppercase()})",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    // Bottom Sheet Rak Efek Vokal — hanya muncul saat klik ikon pengaturan di pojok kanan atas
    if (showEffectsSheet && separatedResult != null) {
        ModalBottomSheet(
            onDismissRequest = { showEffectsSheet = false },
            containerColor = Color(0xFF141923)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Rak Efek Vokal Studio",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (effects.liveMonitorEnabled) "Live ON" else "Live OFF",
                            color = if (effects.liveMonitorEnabled) accentColor else Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = effects.liveMonitorEnabled,
                            onCheckedChange = { effects = effects.copy(liveMonitorEnabled = it) }
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VocalPreset.entries) { preset ->
                        val isSelected = activePreset == preset
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                activePreset = preset
                                if (preset != VocalPreset.CUSTOM) {
                                    effects = preset.applyTo(effects)
                                }
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accentColor.copy(alpha = 0.22f),
                                selectedLabelColor = accentColor
                            ),
                            label = {
                                Text(
                                    preset.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                RackSectionTitle("Mic & Peredam Noise", accentColor)
                CompactSlider("Pre-Amp Boost Mic: +${effects.micPreAmpDb.toInt()} dB", effects.micPreAmpDb, 0f..18f, accentColor) {
                    effects = effects.copy(micPreAmpDb = it)
                }
                CompactSlider("Volume Mic: ${(effects.micVolume * 100).toInt()}%", effects.micVolume, 0f..3.0f, accentColor) {
                    effects = effects.copy(micVolume = it)
                }
                CompactSlider("Peredam Noise: ${(effects.noiseReduction * 100).toInt()}%", effects.noiseReduction, 0f..1f, accentColor) {
                    effects = effects.copy(noiseReduction = it)
                }

                RackSectionTitle("Vocal Chain Pro (EQ • Comp • De-Esser)", accentColor)
                CompactSlider("Low-Cut (Buang Dengung): ${effects.eqLowCutHz.toInt()} Hz", effects.eqLowCutHz, 60f..180f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(eqLowCutHz = it)
                }
                CompactSlider("Warmth 300 Hz: ${formatDb(effects.eqWarmthCutDb)}", effects.eqWarmthCutDb, -6f..6f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(eqWarmthCutDb = it)
                }
                CompactSlider("Clarity 3.8 kHz: ${formatDb(effects.eqPresenceDb)}", effects.eqPresenceDb, -6f..6f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(eqPresenceDb = it)
                }
                CompactSlider("Air / Jernih 10 kHz: ${formatDb(effects.eqAirDb)}", effects.eqAirDb, -6f..6f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(eqAirDb = it)
                }
                CompactSlider("Vocal Compressor: ${(effects.compressorAmount * 100).toInt()}%", effects.compressorAmount, 0f..1f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(compressorAmount = it)
                }
                CompactSlider("De-Esser (Redam Desis S): ${(effects.deEsserAmount * 100).toInt()}%", effects.deEsserAmount, 0f..1f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(deEsserAmount = it)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Master Limiter (Anti Pecah)", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                    Switch(
                        checked = effects.masterLimiterEnabled,
                        onCheckedChange = { effects = effects.copy(masterLimiterEnabled = it) }
                    )
                }

                RackSectionTitle("Ruang & Gema", accentColor)
                CompactSlider("Echo Mix: ${(effects.echoMix * 100).toInt()}%", effects.echoMix, 0f..1f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(echoMix = it)
                }
                CompactSlider("Echo Delay: ${effects.echoDelayMs.toInt()} ms", effects.echoDelayMs, 60f..450f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(echoDelayMs = it)
                }
                CompactSlider("Reverb / Gema: ${(effects.reverbMix * 100).toInt()}%", effects.reverbMix, 0f..1f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(reverbMix = it)
                }
                CompactSlider("Ukuran Ruangan: ${(effects.reverbRoomSize * 100).toInt()}%", effects.reverbRoomSize, 0.1f..0.95f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(reverbRoomSize = it)
                }
                CompactSlider("Redaman Gema: ${(effects.reverbDamping * 100).toInt()}%", effects.reverbDamping, 0.05f..0.9f, accentColor) {
                    activePreset = VocalPreset.CUSTOM
                    effects = effects.copy(reverbDamping = it)
                }

                RackSectionTitle("Musik & Sinkronisasi", accentColor)
                CompactSlider("Volume Musik: ${(effects.musicVolume * 100).toInt()}%", effects.musicVolume, 0f..1f, accentColor) {
                    effects = effects.copy(musicVolume = it)
                }
                if (separatedResult?.vocalUri != null) {
                    CompactSlider(
                        "Guide Vocal (Bantu): ${if (effects.guideVocalVolume <= 0.005f) "MATI (0%)" else "${(effects.guideVocalVolume * 100).toInt()}%"}",
                        effects.guideVocalVolume,
                        0f..1f,
                        accentColor
                    ) {
                        effects = effects.copy(guideVocalVolume = if (it < 0.01f) 0f else it)
                    }
                }
                CompactSlider("Nada / Key: ${if (effects.pitchSemitones > 0) "+" else ""}${effects.pitchSemitones}", effects.pitchSemitones.toFloat(), -6f..6f, accentColor) {
                    effects = effects.copy(pitchSemitones = it.toInt())
                }
                if (hasRecording) {
                    CompactSlider("Offset Mic (Sinkron): ${effects.micOffsetMs} ms", effects.micOffsetMs.toFloat(), -500f..500f, accentColor) {
                        effects = effects.copy(micOffsetMs = it.toInt())
                    }
                }

                RackSectionTitle("Warna Teks Lirik Berjalan (Khusus Karaoke)", accentColor)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(KaraokeSweepTheme.entries) { theme ->
                        val isSelected = sweepTheme == theme
                        FilterChip(
                            selected = isSelected,
                            onClick = { sweepTheme = theme },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = theme.sweepColor.copy(alpha = 0.20f),
                                selectedLabelColor = theme.sweepColor
                            ),
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(theme.sweepColor)
                                    )
                                    Text(
                                        theme.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        )
                    }
                }

                RackSectionTitle("Format Ekspor", accentColor)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportAudioFormat.entries.forEach { fmt ->
                        val isSelected = effects.exportFormat == fmt
                        FilterChip(
                            selected = isSelected,
                            onClick = { effects = effects.copy(exportFormat = fmt) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accentColor.copy(alpha = 0.22f),
                                selectedLabelColor = accentColor
                            ),
                            label = {
                                Text(
                                    fmt.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
            }
        }
    }

    if (showInternalPicker) {
        val internalAudioList = remember {
            MediaCache.load(context)?.filter { !it.isVideo }.orEmpty()
        }
        AlertDialog(
            onDismissRequest = { showInternalPicker = false },
            containerColor = Color(0xFF141923),
            title = {
                Text("Pilih Lagu dari Pustaka", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                if (internalAudioList.isEmpty()) {
                    Text(
                        "Belum ada daftar audio di cache. Gunakan tombol File Manager atau pindai media di halaman Pustaka.",
                        color = Color(0xFF94A3B8),
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(internalAudioList, key = { "${it.id}_${it.uri}" }) { media ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        resetAllToStart(showToast = false)
                                        onSelectNewFile(
                                            media.title,
                                            media.artist,
                                            Uri.parse(media.uri)
                                        )
                                        showInternalPicker = false
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                Text(
                                    text = media.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${media.artist} • ${formatTime(media.durationMs)}",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInternalPicker = false }) {
                    Text("Tutup", color = accentColor)
                }
            }
        )
    }

    if (showGuideDialog) {
        AuraFeatureGuideDialog(
            topic = AuraGuideTopic.KARAOKE,
            accentColor = accentColor,
            onDismiss = { showGuideDialog = false }
        )
    }
}

/**
 * Teks lirik karaoke bergaya VCD/DVD: 2 lapis teks identik,
 * lapisan atas disapu dari kiri ke kanan memakai clipRect sesuai progres (0f..1f).
 */
@Composable
private fun KaraokeSweepText(
    text: String,
    progress: Float,
    baseColor: Color,
    sweepColor: Color,
    modifier: Modifier = Modifier
) {
    val safeProgress = progress.coerceIn(0f, 1f)
    val style = TextStyle(
        fontSize = 23.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center,
        shadow = Shadow(color = Color.Black.copy(alpha = 0.85f), blurRadius = 6f)
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = style,
            color = baseColor,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = text,
            style = style,
            color = sweepColor,
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    clipRect(right = size.width * safeProgress) {
                        this@drawWithContent.drawContent()
                    }
                }
        )
    }
}

@Composable
private fun MicVuMeterBar(peakLevel: Float) {
    val safePeak = peakLevel.coerceIn(0f, 1f)
    val db = if (safePeak > 0.0001f) 20f * log10(max(safePeak, 1e-4f)) else -60f
    val displayDb = db.coerceIn(-48f, 0f)
    val segments = 20
    val activeSegments = ((displayDb + 48f) / 48f * segments).toInt().coerceIn(0, segments)
    val isClipping = displayDb >= -1.0f

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "MIC",
            color = Color(0xFF94A3B8),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
        Row(
            modifier = Modifier.weight(1f).height(8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until segments) {
                val active = i < activeSegments
                val segColor = when {
                    i >= 18 -> Color(0xFFFF5C72) // Merah: -1 s.d. 0 dB (Clip)
                    i >= 14 -> Color(0xFFFACC15) // Kuning: -6 s.d. -1 dB (Kuat)
                    else -> Color(0xFF22C55E)    // Hijau: aman & ideal
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) segColor else Color(0xFF1E293B))
                )
            }
        }
        Text(
            text = if (isClipping) "CLIP!" else "${displayDb.toInt()} dB",
            color = if (isClipping) Color(0xFFFF5C72) else Color(0xFFCBD5E1),
            fontSize = 9.sp,
            fontWeight = if (isClipping) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.width(42.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun RackSectionTitle(title: String, accentColor: Color) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            color = accentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun CompactSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color(0xFFCBD5E1), fontSize = 11.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.height(26.dp),
            colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
        )
    }
}

private fun formatDb(db: Float): String {
    val rounded = kotlin.math.round(db * 2f) / 2f
    val sign = if (rounded > 0f) "+" else ""
    return "$sign${rounded} dB"
}
