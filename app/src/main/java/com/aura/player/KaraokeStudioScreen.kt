package com.aura.player

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KaraokeStudioScreen(
    songTitle: String,
    songArtist: String,
    sourceUri: Uri,
    lyrics: List<KaraokeLyricLine> = emptyList(),
    accentColor: Color = Color(0xFF00E5FF),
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
    var separatedResult by remember {
        mutableStateOf(separatorEngine.getCachedResult(sourceUri, KaraokeModelCatalog.DEFAULT_MODEL_ID))
    }

    var effects by remember { mutableStateOf(VocalEffectSettings()) }
    var isPlaying by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isPostEditMode by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showEffectsSheet by remember { mutableStateOf(false) }

    val micRawFile = remember(sourceUri) {
        File(context.cacheDir, "karaoke_mic_${sourceUri.hashCode()}.wav")
    }

    // Dual ExoPlayer: musik instrumen murni + vokal pemandu (sinkron)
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

    // Pantau hasil pemisahan dari Foreground Service
    LaunchedEffect(sepStatus) {
        val current = sepStatus
        if (current is SeparationStatus.Completed && current.songTitle == songTitle) {
            separatedResult = current.result
            KaraokeSeparationService.resetStatus()
        }
    }

    // Cek ulang cache saat user mengganti model AI
    LaunchedEffect(selectedModelId, sourceUri) {
        separatedResult = separatorEngine.getCachedResult(sourceUri, selectedModelId)
    }

    // Siapkan player ketika file _inst.wav & _vocal.wav siap
    LaunchedEffect(separatedResult) {
        val res = separatedResult ?: return@LaunchedEffect
        instPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(res.instrumentalFile)))
        instPlayer.prepare()
        vocalPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(res.vocalFile)))
        vocalPlayer.prepare()
        instPlayer.volume = effects.musicVolume
        vocalPlayer.volume = effects.guideVocalVolume
    }

    // Terapkan volume & Pitch (Key) secara real-time
    LaunchedEffect(effects.musicVolume, effects.guideVocalVolume, effects.micVolume, effects.pitchSemitones) {
        instPlayer.volume = effects.musicVolume
        vocalPlayer.volume = effects.guideVocalVolume
        micPreviewPlayer.volume = effects.micVolume.coerceIn(0f, 1f)
        val pitchFactor = 2.0.pow(effects.pitchSemitones / 12.0).toFloat()
        val params = PlaybackParameters(1.0f, pitchFactor)
        instPlayer.playbackParameters = params
        vocalPlayer.playbackParameters = params
    }

    // Sinkronisasi posisi untuk lirik & progress bar
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPosMs = instPlayer.currentPosition.coerceAtLeast(0L)
            if (instPlayer.duration > 0L) durationMs = instPlayer.duration
            if (instPlayer.playbackState == Player.STATE_ENDED) {
                isPlaying = false
                if (isRecording) {
                    micRecorder.stop()
                    isRecording = false
                    isPostEditMode = true
                }
            }
            delay(100L)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (micRecorder.start(micRawFile)) {
                isRecording = true
                isPostEditMode = false
                instPlayer.seekTo(0L)
                vocalPlayer.seekTo(0L)
                instPlayer.play()
                vocalPlayer.play()
                isPlaying = true
            } else {
                Toast.makeText(context, "Gagal mengaktifkan mikrofon.", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "Izin mikrofon diperlukan untuk merekam vokal.", Toast.LENGTH_SHORT).show()
        }
    }

    fun startMicRecording() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (micRecorder.start(micRawFile)) {
                isRecording = true
                isPostEditMode = false
                instPlayer.seekTo(0L)
                vocalPlayer.seekTo(0L)
                instPlayer.play()
                vocalPlayer.play()
                isPlaying = true
            }
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun togglePlayPause() {
        if (isPlaying) {
            instPlayer.pause()
            vocalPlayer.pause()
            micPreviewPlayer.pause()
            isPlaying = false
        } else {
            instPlayer.play()
            vocalPlayer.play()
            if (isPostEditMode && micRawFile.exists()) {
                val targetMic = (instPlayer.currentPosition - effects.micOffsetMs).coerceAtLeast(0L)
                micPreviewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(micRawFile)))
                micPreviewPlayer.prepare()
                micPreviewPlayer.seekTo(targetMic)
                micPreviewPlayer.play()
            }
            isPlaying = true
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0E14),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B0E14)),
                navigationIcon = {
                    IconButton(onClick = {
                        if (isRecording) micRecorder.stop()
                        instPlayer.pause()
                        vocalPlayer.pause()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = songTitle,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Karaoke Studio • $songArtist",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (separatedResult != null) {
                        IconButton(onClick = { showEffectsSheet = !showEffectsSheet }) {
                            Icon(Icons.Default.Tune, contentDescription = "Efek Vokal", tint = accentColor)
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
                // =====================================================
                // FASE 1: PILIH MESIN AI & PROSES PEMISAHAN VOKAL
                // =====================================================
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pilih Mesin Pemisah Vokal AI",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Vokal dipisahkan 100% offline di HP Anda. Sekali selesai, file minus-one tersimpan permanen untuk putar ulang instan.",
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
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            onClick = {
                                KaraokeSeparationService.startSeparation(
                                    context = context,
                                    sourceUri = sourceUri,
                                    songTitle = songTitle,
                                    modelId = selectedModelId
                                )
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color(0xFF081018))
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Mulai Pisahkan Vokal", fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            } else {
                // =====================================================
                // FASE 2: PANGGUNG KARAOKE & POST-EDIT
                // =====================================================
                val listState = rememberLazyListState()
                val activeLyricIdx = remember(currentPosMs, lyrics) {
                    lyrics.indexOfLast { it.timeMs <= currentPosMs }.coerceAtLeast(0)
                }

                LaunchedEffect(activeLyricIdx) {
                    if (lyrics.isNotEmpty()) {
                        listState.animateScrollToItem((activeLyricIdx - 1).coerceAtLeast(0))
                    }
                }

                // Tips headset kabel
                Surface(
                    color = Color(0xFF141923),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (isPostEditMode) {
                            "Mode Post-Edit aktif: atur gema, echo, atau geser offset lalu Simpan."
                        } else {
                            "Tips: gunakan headset kabel untuk suara mic tanpa jeda."
                        },
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Area Lirik Besar Sinkron
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF111620))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (lyrics.isEmpty()) {
                        Text(
                            "Lirik sinkron belum tersedia untuk lagu ini.\nMusik minus-one siap dinyanyikan!",
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center,
                            fontSize = 14.sp
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            itemsIndexed(lyrics) { idx, line ->
                                val isCurrent = idx == activeLyricIdx
                                Text(
                                    text = line.text,
                                    color = if (isCurrent) accentColor else Color(0xFF94A3B8).copy(alpha = 0.6f),
                                    fontSize = if (isCurrent) 20.sp else 15.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Panel Efek Vokal (Echo, Reverb, Pitch, Offset)
                if (showEffectsSheet || isPostEditMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 250.dp)
                            .verticalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF141923))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Preset Efek Vokal", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(VocalPreset.entries) { preset ->
                                FilterChip(
                                    selected = false,
                                    onClick = { effects = preset.applyTo(effects) },
                                    label = { Text(preset.label, fontSize = 11.sp) }
                                )
                            }
                        }

                        CompactSlider("Nada / Key: ${if (effects.pitchSemitones > 0) "+" else ""}${effects.pitchSemitones}", effects.pitchSemitones.toFloat(), -6f..6f, accentColor) {
                            effects = effects.copy(pitchSemitones = it.toInt())
                        }
                        CompactSlider("Guide Vocal: ${(effects.guideVocalVolume * 100).toInt()}%", effects.guideVocalVolume, 0f..1f, accentColor) {
                            effects = effects.copy(guideVocalVolume = it)
                        }
                        CompactSlider("Volume Musik: ${(effects.musicVolume * 100).toInt()}%", effects.musicVolume, 0f..1f, accentColor) {
                            effects = effects.copy(musicVolume = it)
                        }
                        CompactSlider("Volume Mic: ${(effects.micVolume * 100).toInt()}%", effects.micVolume, 0f..1.5f, accentColor) {
                            effects = effects.copy(micVolume = it)
                        }
                        CompactSlider("Echo Mix: ${(effects.echoMix * 100).toInt()}%", effects.echoMix, 0f..1f, accentColor) {
                            effects = effects.copy(echoMix = it)
                        }
                        CompactSlider("Echo Delay: ${effects.echoDelayMs.toInt()} ms", effects.echoDelayMs, 60f..450f, accentColor) {
                            effects = effects.copy(echoDelayMs = it)
                        }
                        CompactSlider("Reverb / Gema: ${(effects.reverbMix * 100).toInt()}%", effects.reverbMix, 0f..1f, accentColor) {
                            effects = effects.copy(reverbMix = it)
                        }
                        CompactSlider("Ukuran Ruangan: ${(effects.reverbRoomSize * 100).toInt()}%", effects.reverbRoomSize, 0.1f..0.95f, accentColor) {
                            effects = effects.copy(reverbRoomSize = it)
                        }
                        CompactSlider("Redaman Gema: ${(effects.reverbDamping * 100).toInt()}%", effects.reverbDamping, 0.05f..0.9f, accentColor) {
                            effects = effects.copy(reverbDamping = it)
                        }
                        if (isPostEditMode) {
                            CompactSlider("Offset Mic (Bluetooth): ${effects.micOffsetMs} ms", effects.micOffsetMs.toFloat(), -500f..500f, accentColor) {
                                effects = effects.copy(micOffsetMs = it.toInt())
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Seekbar Musik
                Slider(
                    value = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                    onValueChange = { frac ->
                        val target = (frac * durationMs).toLong()
                        instPlayer.seekTo(target)
                        vocalPlayer.seekTo(target)
                        currentPosMs = target
                    },
                    colors = SliderDefaults.colors(thumbColor = accentColor, activeTrackColor = accentColor)
                )

                // Baris Kontrol Utama
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        instPlayer.seekTo(0L)
                        vocalPlayer.seekTo(0L)
                        micPreviewPlayer.seekTo(0L)
                        currentPosMs = 0L
                    }) {
                        Icon(Icons.Default.Replay, contentDescription = "Ulang", tint = Color.White)
                    }

                    // Tombol Play / Pause
                    IconButton(
                        onClick = { togglePlayPause() },
                        modifier = Modifier.size(56.dp).clip(CircleShape).background(accentColor)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Putar",
                            tint = Color(0xFF081018),
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    // Tombol Rekam Mic / Stop
                    IconButton(
                        onClick = {
                            if (isRecording) {
                                micRecorder.stop()
                                instPlayer.pause()
                                vocalPlayer.pause()
                                isPlaying = false
                                isRecording = false
                                isPostEditMode = true
                                showEffectsSheet = true
                            } else {
                                startMicRecording()
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(if (isRecording) Color(0xFFFF5C72) else Color(0xFF1C2331))
                    ) {
                        Icon(
                            if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = "Rekam",
                            tint = Color.White
                        )
                    }
                }

                // Tombol Ekspor saat sudah selesai merekam
                if (isPostEditMode && !isRecording) {
                    Button(
                        enabled = !isExporting,
                        onClick = {
                            scope.launch {
                                isExporting = true
                                exportProgress = 0
                                val res = KaraokeAudioMixer.mixAndExportWav(
                                    context = context,
                                    outputBaseName = songTitle,
                                    instFile = activeSep.instrumentalFile,
                                    vocalFile = activeSep.vocalFile,
                                    micRawFile = micRawFile,
                                    settings = effects,
                                    onProgress = { exportProgress = it }
                                )
                                isExporting = false
                                res.onSuccess { uri ->
                                    Toast.makeText(
                                        context,
                                        "Rekaman tersimpan di Music/AuraPlayer_Karaoke!",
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
                        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E), contentColor = Color(0xFF081018))
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isExporting) "Menyimpan... $exportProgress%" else "Simpan & Ekspor Hasil Karaoke",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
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
