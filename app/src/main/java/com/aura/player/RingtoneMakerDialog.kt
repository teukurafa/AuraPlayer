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

    // Pemutar pratinjau lokal agar tidak mengganggu antrean utama
    var isPreviewPlaying by remember { mutableStateOf(false) }
    val previewPlayer = remember(mediaUri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
        }
    }

    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPreviewPlaying = isPlaying
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    // Hentikan pratinjau otomatis ketika melewati titik akhir potongan
    LaunchedEffect(isPreviewPlaying, range) {
        while (isActive && isPreviewPlaying) {
            if (previewPlayer.currentPosition >= range.endInclusive.toLong()) {
                previewPlayer.pause()
                previewPlayer.seekTo(range.start.toLong())
                break
            }
            delay(80L)
        }
    }

    val startMs = range.start.toLong().coerceIn(0L, safeTotalMs)
    val endMs = range.endInclusive.toLong().coerceIn(startMs, safeTotalMs)
    val clipDurationMs = (endMs - startMs).coerceAtLeast(0L)

    ModalBottomSheet(
        onDismissRequest = {
            if (!isProcessing) onDismiss()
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
                    Text(stringResource(R.string.ringtone_start_label), fontSize = 11.sp, color = mutedColor)
                    Text(formatClipTime(startMs), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = onSurfaceColor)
                }
                Surface(
                    color = primaryColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.ringtone_duration_label, formatClipTime(clipDurationMs)),
                        color = primaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.ringtone_end_label), fontSize = 11.sp, color = mutedColor)
                    Text(formatClipTime(endMs), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = onSurfaceColor)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            RangeSlider(
                value = range,
                onValueChange = { next ->
                    range = next
                    errorMessage = null
                },
                valueRange = 0f..safeTotalMs.toFloat(),
                enabled = !isProcessing,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor
                )
            )

            // Tombol Fine-Tune ±1 detik
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { range = (startMs - 1000L).coerceAtLeast(0L).toFloat()..endMs.toFloat() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("-1s", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { range = (startMs + 1000L).coerceAtMost(endMs - 1000L).coerceAtLeast(0L).toFloat()..endMs.toFloat() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("+1s", fontSize = 11.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { range = startMs.toFloat()..(endMs - 1000L).coerceAtLeast(startMs + 1000L).toFloat() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        enabled = !isProcessing
                    ) { Text("-1s", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { range = startMs.toFloat()..(endMs + 1000L).coerceAtMost(safeTotalMs).toFloat() },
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
                        previewPlayer.pause()
                    } else {
                        previewPlayer.seekTo(startMs)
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
                    if (clipDurationMs < 1000L) {
                        errorMessage = context.getString(R.string.ringtone_invalid_range)
                        return@Button
                    }
                    previewPlayer.pause()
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
