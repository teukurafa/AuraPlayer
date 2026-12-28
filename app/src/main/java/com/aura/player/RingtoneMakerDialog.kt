package com.aura.player

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MIN_CLIP_DURATION_MS = 1000L
private const val TAIL_PREVIEW_WINDOW_MS = 1500L
private const val BOUNDARY_TICK_MS = 20L
private const val SCRUB_SEEK_INTERVAL_MS = 140L
private const val SEEK_GUARD_MS = 180L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RingtoneMakerDialog(
    mediaUri: Uri,
    title: String,
    durationMs: Long,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.14f)

    var totalDurationMs by remember(mediaUri) {
        mutableLongStateOf(durationMs.coerceAtLeast(2000L))
    }
    var range by remember(mediaUri) {
        val initTotal = durationMs.coerceAtLeast(2000L)
        mutableStateOf(0f..minOf(initTotal, 30_000L).toFloat())
    }
    var fileName by remember(mediaUri) {
        mutableStateOf("${title.take(36)}_Cut")
    }
    var selectedType by remember { mutableStateOf(AudioClipType.RINGTONE) }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // State pratinjau yang terpisah dari buffering sementara ExoPlayer
    var isPreviewActive by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isDragging by remember { mutableStateOf(false) }
    var activeThumb by remember { mutableIntStateOf(0) } // 0 = none, 1 = start, 2 = end
    var lastScrubSeekClock by remember { mutableLongStateOf(0L) }
    var seekGuardUntilClock by remember { mutableLongStateOf(0L) }

    val safeTotalMs = totalDurationMs.coerceAtLeast(2000L)
    val startMs = range.start.toLong().coerceIn(0L, safeTotalMs - MIN_CLIP_DURATION_MS)
    val endMs = range.endInclusive.toLong().coerceIn(startMs + MIN_CLIP_DURATION_MS, safeTotalMs)
    val clipDurationMs = (endMs - startMs).coerceAtLeast(0L)

    val latestStartMs by rememberUpdatedState(startMs)
    val latestEndMs by rememberUpdatedState(endMs)
    val latestIsPreviewActive by rememberUpdatedState(isPreviewActive)
    val latestIsDragging by rememberUpdatedState(isDragging)

    val previewPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            repeatMode = Player.REPEAT_MODE_OFF
            prepare()
        }
    }

    fun seekStrict(targetMs: Long) {
        val clamped = targetMs.coerceIn(0L, safeTotalMs)
        seekGuardUntilClock = SystemClock.uptimeMillis() + SEEK_GUARD_MS
        lastScrubSeekClock = SystemClock.uptimeMillis()
        previewPlayer.seekTo(clamped)
        playheadMs = clamped
    }

    fun stopPreviewToStart(resetTo: Long = latestStartMs) {
        isPreviewActive = false
        previewPlayer.playWhenReady = false
        previewPlayer.pause()
        val clamped = resetTo.coerceIn(0L, safeTotalMs)
        seekGuardUntilClock = SystemClock.uptimeMillis() + SEEK_GUARD_MS
        previewPlayer.seekTo(clamped)
        playheadMs = clamped
    }

    fun startPreviewFrom(fromMs: Long) {
        val clamped = fromMs.coerceIn(latestStartMs, (latestEndMs - 80L).coerceAtLeast(latestStartMs))
        seekStrict(clamped)
        isPreviewActive = true
        previewPlayer.playWhenReady = true
        previewPlayer.play()
    }

    DisposableEffect(previewPlayer) {
        val mainHandler = Handler(Looper.getMainLooper())

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val realDuration = previewPlayer.duration
                    if (realDuration != C.TIME_UNSET && realDuration >= 2000L && realDuration != totalDurationMs) {
                        val wasDefault = totalDurationMs <= 2000L
                        totalDurationMs = realDuration
                        if (wasDefault) {
                            range = 0f..minOf(realDuration, 30_000L).toFloat()
                        } else {
                            val clampedStart = range.start.toLong().coerceIn(0L, realDuration - MIN_CLIP_DURATION_MS)
                            val clampedEnd = range.endInclusive.toLong().coerceIn(clampedStart + MIN_CLIP_DURATION_MS, realDuration)
                            range = clampedStart.toFloat()..clampedEnd.toFloat()
                        }
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    if (latestIsPreviewActive) {
                        stopPreviewToStart(latestStartMs)
                    }
                }
            }
        }

        // Timer native Android main-thread agar tidak pernah ter-cancel oleh recomposition Compose
        val boundaryRunnable = object : Runnable {
            override fun run() {
                if (latestIsPreviewActive && !latestIsDragging) {
                    val now = SystemClock.uptimeMillis()
                    if (now >= seekGuardUntilClock) {
                        val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
                        val boundEnd = latestEndMs
                        val boundStart = latestStartMs

                        if (pos >= boundEnd) {
                            stopPreviewToStart(boundStart)
                        } else {
                            playheadMs = pos.coerceIn(boundStart, boundEnd)
                        }
                    }
                }
                mainHandler.postDelayed(this, BOUNDARY_TICK_MS)
            }
        }

        previewPlayer.addListener(listener)
        mainHandler.post(boundaryRunnable)

        onDispose {
            mainHandler.removeCallbacks(boundaryRunnable)
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!isProcessing) {
                isPreviewActive = false
                previewPlayer.pause()
                onDismiss()
            }
        },
        containerColor = surfaceColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(primaryColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ContentCut, null, tint = primaryColor)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.ringtone_sheet_title),
                        color = onSurfaceColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = title,
                        color = mutedColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Kartu Waktu Mulai / Akhir / Durasi
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(surfaceVariantColor.copy(alpha = 0.55f))
                    .border(1.dp, borderSubtle, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.ringtone_start_label),
                        fontSize = 11.sp,
                        color = mutedColor
                    )
                    Text(
                        text = formatClipTimePrecise(startMs),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = onSurfaceColor
                    )
                }
                Surface(
                    color = primaryColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.ringtone_duration_label,
                            formatClipTime(clipDurationMs)
                        ),
                        color = primaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(R.string.ringtone_end_label),
                        fontSize = 11.sp,
                        color = mutedColor
                    )
                    Text(
                        text = formatClipTimePrecise(endMs),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = onSurfaceColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            RangeSlider(
                value = startMs.toFloat()..endMs.toFloat(),
                onValueChange = { next ->
                    val oldStart = startMs.toFloat()
                    val oldEnd = endMs.toFloat()

                    val startDelta = abs(next.start - oldStart)
                    val endDelta = abs(next.endInclusive - oldEnd)
                    val movingStart = if (isDragging && activeThumb != 0) {
                        activeThumb == 1
                    } else {
                        startDelta >= endDelta
                    }

                    isDragging = true
                    activeThumb = if (movingStart) 1 else 2

                    var newStart = next.start.toLong().coerceIn(0L, safeTotalMs - MIN_CLIP_DURATION_MS)
                    var newEnd = next.endInclusive.toLong().coerceIn(MIN_CLIP_DURATION_MS, safeTotalMs)

                    if (newEnd - newStart < MIN_CLIP_DURATION_MS) {
                        if (movingStart) {
                            newStart = (newEnd - MIN_CLIP_DURATION_MS).coerceAtLeast(0L)
                        } else {
                            newEnd = (newStart + MIN_CLIP_DURATION_MS).coerceAtMost(safeTotalMs)
                        }
                    }

                    range = newStart.toFloat()..newEnd.toFloat()
                    errorMessage = null

                    val now = SystemClock.uptimeMillis()
                    if (movingStart) {
                        playheadMs = newStart
                        if (now - lastScrubSeekClock >= SCRUB_SEEK_INTERVAL_MS) {
                            seekStrict(newStart)
                        }
                    } else {
                        playheadMs = newEnd
                        // Saat kursor akhir digeser mundur melewati posisi putar saat ini,
                        // tahan langsung di batas baru supaya audio tidak pernah kebablasan
                        if (isPreviewActive && previewPlayer.currentPosition >= newEnd) {
                            previewPlayer.pause()
                        }
                    }
                },
                onValueChangeFinished = {
                    val finishedThumb = activeThumb
                    isDragging = false
                    activeThumb = 0

                    if (isPreviewActive) {
                        if (finishedThumb == 1) {
                            // Mulai ulang tepat dari kursor awal yang baru
                            startPreviewFrom(latestStartMs)
                        } else if (finishedThumb == 2) {
                            // Putar cuplikan akhir menuju kursor akhir baru lalu berhenti tepat di endMs
                            val tailStart = (latestEndMs - TAIL_PREVIEW_WINDOW_MS)
                                .coerceAtLeast(latestStartMs)
                            startPreviewFrom(tailStart)
                        }
                    } else {
                        seekStrict(if (finishedThumb == 2) latestEndMs else latestStartMs)
                    }
                },
                valueRange = 0f..safeTotalMs.toFloat(),
                enabled = !isProcessing,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor
                )
            )

            // Indikator posisi playhead relatif terhadap keseluruhan lagu
            val playheadProgress = (playheadMs.toFloat() / safeTotalMs.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { playheadProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = primaryColor,
                trackColor = borderSubtle
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatClipTimePrecise(playheadMs),
                    fontSize = 10.sp,
                    color = primaryColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = formatClipTime(safeTotalMs),
                    fontSize = 10.sp,
                    color = mutedColor
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Tombol Fine-Tune ±1 detik
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val newStart = (startMs - 1000L).coerceAtLeast(0L)
                            range = newStart.toFloat()..endMs.toFloat()
                            if (isPreviewActive) startPreviewFrom(newStart) else seekStrict(newStart)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("-1s", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            val newStart = (startMs + 1000L)
                                .coerceAtMost(endMs - MIN_CLIP_DURATION_MS)
                                .coerceAtLeast(0L)
                            range = newStart.toFloat()..endMs.toFloat()
                            if (isPreviewActive) startPreviewFrom(newStart) else seekStrict(newStart)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("+1s", fontSize = 11.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val newEnd = (endMs - 1000L)
                                .coerceAtLeast(startMs + MIN_CLIP_DURATION_MS)
                            range = startMs.toFloat()..newEnd.toFloat()
                            if (isPreviewActive) {
                                val tailStart = (newEnd - TAIL_PREVIEW_WINDOW_MS).coerceAtLeast(startMs)
                                startPreviewFrom(tailStart)
                            } else {
                                seekStrict(newEnd)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("-1s", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            val newEnd = (endMs + 1000L).coerceAtMost(safeTotalMs)
                            range = startMs.toFloat()..newEnd.toFloat()
                            if (isPreviewActive) {
                                val tailStart = (newEnd - TAIL_PREVIEW_WINDOW_MS).coerceAtLeast(startMs)
                                startPreviewFrom(tailStart)
                            } else {
                                seekStrict(newEnd)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("+1s", fontSize = 11.sp) }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Tombol Pratinjau
            OutlinedButton(
                onClick = {
                    if (isPreviewActive) {
                        stopPreviewToStart(startMs)
                    } else {
                        startPreviewFrom(startMs)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isProcessing
            ) {
                Icon(
                    imageVector = if (isPreviewActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (isPreviewActive) R.string.ringtone_preview_stop
                        else R.string.ringtone_preview_play
                    )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Nama File
            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text(stringResource(R.string.ringtone_filename_label)) },
                singleLine = true,
                enabled = !isProcessing,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Pilihan Tujuan Simpan
            Text(
                text = stringResource(R.string.ringtone_type_label),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = mutedColor
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioClipType.entries.forEach { type ->
                    val selected = selectedType == type
                    FilterChip(
                        selected = selected,
                        onClick = { if (!isProcessing) selectedType = type },
                        label = {
                            Text(
                                text = stringResource(type.labelRes),
                                fontSize = 11.sp,
                                color = if (selected) onPrimaryColor else onSurfaceColor
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = primaryColor,
                            containerColor = surfaceVariantColor
                        )
                    )
                }
            }

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (clipDurationMs < MIN_CLIP_DURATION_MS) {
                        errorMessage = context.getString(R.string.ringtone_invalid_range)
                        return@Button
                    }
                    stopPreviewToStart(startMs)
                    isProcessing = true
                    errorMessage = null
                    scope.launch {
                        val result = AudioTrimmer.trimAndSave(
                            context = context,
                            sourceUri = mediaUri,
                            startMs = startMs,
                            endMs = endMs,
                            outputBaseName = fileName,
                            clipType = selectedType
                        )
                        isProcessing = false
                        result.onSuccess { savedPath ->
                            onSaved(context.getString(R.string.ringtone_saved_msg, savedPath))
                            onDismiss()
                        }.onFailure { err ->
                            errorMessage = context.getString(
                                R.string.ringtone_error_msg,
                                err.message ?: "Error"
                            )
                        }
                    }
                },
                enabled = !isProcessing,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        color = onPrimaryColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.ringtone_saving))
                } else {
                    Icon(Icons.Default.Save, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.ringtone_save_btn), fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun formatClipTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}

private fun formatClipTimePrecise(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val min = totalSec / 60L
    val sec = totalSec % 60L
    val tenths = (safe % 1000L) / 100L
    return String.format("%02d:%02d.%d", min, sec, tenths)
}
