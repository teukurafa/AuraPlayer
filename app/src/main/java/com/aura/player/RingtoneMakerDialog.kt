package com.aura.player

import android.net.Uri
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val MIN_CLIP_DURATION_MS = 1000L
private const val TAIL_PREVIEW_WINDOW_MS = 1500L
private const val SCRUB_THROTTLE_MS = 45L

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

    val safeTotalMs = durationMs.coerceAtLeast(2000L)
    val defaultEndMs = minOf(safeTotalMs, 30_000L)

    var range by remember {
        mutableStateOf(0f..defaultEndMs.toFloat())
    }
    var fileName by remember {
        mutableStateOf("${title.take(36)}_Cut")
    }
    var selectedType by remember { mutableStateOf(AudioClipType.RINGTONE) }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Status pemutar pratinjau lokal
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var lastScrubTimeMs by remember { mutableLongStateOf(0L) }

    val startMs = range.start.toLong().coerceIn(0L, safeTotalMs - MIN_CLIP_DURATION_MS)
    val endMs = range.endInclusive.toLong().coerceIn(startMs + MIN_CLIP_DURATION_MS, safeTotalMs)
    val clipDurationMs = (endMs - startMs).coerceAtLeast(0L)

    // Selalu simpan referensi terbaru agar loop boundary tidak perlu di-cancel saat kursor digeser
    val latestStartMs by rememberUpdatedState(startMs)
    val latestEndMs by rememberUpdatedState(endMs)

    val previewPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            repeatMode = Player.REPEAT_MODE_OFF
            prepare()
        }
    }

    fun seekPreview(targetMs: Long, force: Boolean = false) {
        val clamped = targetMs.coerceIn(0L, safeTotalMs)
        playheadMs = clamped
        val now = System.currentTimeMillis()
        if (force || now - lastScrubTimeMs >= SCRUB_THROTTLE_MS) {
            previewPlayer.seekTo(clamped)
            lastScrubTimeMs = now
        }
    }

    fun stopPreviewAndReset() {
        previewPlayer.pause()
        isPreviewPlaying = false
        previewPlayer.seekTo(latestStartMs)
        playheadMs = latestStartMs
    }

    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPreviewPlaying = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    stopPreviewAndReset()
                }
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    // Loop penegak batas (boundary enforcement) presisi tinggi — tidak di-restart saat range digeser
    LaunchedEffect(previewPlayer, isPreviewPlaying) {
        while (isActive && isPreviewPlaying) {
            val currentPos = previewPlayer.currentPosition.coerceAtLeast(0L)
            val boundStart = latestStartMs
            val boundEnd = latestEndMs

            if (currentPos >= boundEnd) {
                previewPlayer.pause()
                previewPlayer.seekTo(boundStart)
                playheadMs = boundStart
                isPreviewPlaying = false
                break
            } else {
                playheadMs = currentPos
            }
            delay(25L)
        }
    }

    // Simpan info kursor mana yang terakhir digeser untuk sinkronisasi onValueChangeFinished
    var lastDraggedThumb by remember { mutableIntStateOf(0) } // 1 = start, 2 = end, 0 = none

    ModalBottomSheet(
        onDismissRequest = {
            if (!isProcessing) {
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

                    var newStart = next.start.toLong().coerceIn(0L, safeTotalMs - MIN_CLIP_DURATION_MS)
                    var newEnd = next.endInclusive.toLong().coerceIn(MIN_CLIP_DURATION_MS, safeTotalMs)

                    val startDelta = abs(next.start - oldStart)
                    val endDelta = abs(next.endInclusive - oldEnd)
                    val movingStart = startDelta >= endDelta

                    if (newEnd - newStart < MIN_CLIP_DURATION_MS) {
                        if (movingStart) {
                            newStart = (newEnd - MIN_CLIP_DURATION_MS).coerceAtLeast(0L)
                        } else {
                            newEnd = (newStart + MIN_CLIP_DURATION_MS).coerceAtMost(safeTotalMs)
                        }
                    }

                    range = newStart.toFloat()..newEnd.toFloat()
                    errorMessage = null

                    if (movingStart) {
                        lastDraggedThumb = 1
                        // Real-time scrub tepat di titik awal baru
                        seekPreview(newStart, force = false)
                    } else {
                        lastDraggedThumb = 2
                        if (isPreviewPlaying) {
                            val currentPos = previewPlayer.currentPosition
                            // Jika kursor akhir digeser melewati atau terlalu dekat dengan posisi suara,
                            // langsung putar bagian menjelang akhir potongan baru (tail-preview)
                            if (currentPos >= newEnd - 120L || currentPos < newStart) {
                                val tailStart = (newEnd - TAIL_PREVIEW_WINDOW_MS).coerceAtLeast(newStart)
                                seekPreview(tailStart, force = false)
                            }
                        } else {
                            playheadMs = newEnd
                        }
                    }
                },
                onValueChangeFinished = {
                    when (lastDraggedThumb) {
                        1 -> {
                            seekPreview(latestStartMs, force = true)
                        }
                        2 -> {
                            if (isPreviewPlaying) {
                                val tailStart = (latestEndMs - TAIL_PREVIEW_WINDOW_MS)
                                    .coerceAtLeast(latestStartMs)
                                seekPreview(tailStart, force = true)
                            }
                        }
                    }
                    lastDraggedThumb = 0
                },
                valueRange = 0f..safeTotalMs.toFloat(),
                enabled = !isProcessing,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor
                )
            )

            // Indikator posisi playhead di dalam rentang potongan
            val playheadProgress = if (clipDurationMs > 0L) {
                ((playheadMs - startMs).toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f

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

            // Tombol Fine-Tune ±1 detik (langsung ikut memindahkan playhead)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            val newStart = (startMs - 1000L).coerceAtLeast(0L)
                            range = newStart.toFloat()..endMs.toFloat()
                            seekPreview(newStart, force = true)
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
                            seekPreview(newStart, force = true)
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
                            if (isPreviewPlaying) {
                                val tailStart = (newEnd - TAIL_PREVIEW_WINDOW_MS).coerceAtLeast(startMs)
                                seekPreview(tailStart, force = true)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("-1s", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            val newEnd = (endMs + 1000L).coerceAtMost(safeTotalMs)
                            range = startMs.toFloat()..newEnd.toFloat()
                            if (isPreviewPlaying) {
                                val tailStart = (newEnd - TAIL_PREVIEW_WINDOW_MS).coerceAtLeast(startMs)
                                seekPreview(tailStart, force = true)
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
                    if (isPreviewPlaying) {
                        stopPreviewAndReset()
                    } else {
                        previewPlayer.seekTo(startMs)
                        playheadMs = startMs
                        previewPlayer.play()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isProcessing
            ) {
                Icon(
                    imageVector = if (isPreviewPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (isPreviewPlaying) R.string.ringtone_preview_stop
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
                    stopPreviewAndReset()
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
