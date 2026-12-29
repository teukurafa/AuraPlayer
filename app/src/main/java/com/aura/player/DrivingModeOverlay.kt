package com.aura.player

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale

@Composable
fun DrivingModeOverlay(
    controller: MediaController?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val accentColor = MaterialTheme.colorScheme.primary

    var title by remember { mutableStateOf("Tidak ada lagu") }
    var artist by remember { mutableStateOf("AuraPlayer") }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var mediaCount by remember { mutableIntStateOf(0) }
    var hasPrevious by remember { mutableStateOf(false) }
    var hasNext by remember { mutableStateOf(false) }

    // Tutup dengan tombol Back sistem
    BackHandler { onDismiss() }

    // Jaga layar tetap menyala selama Mode Berkendara aktif
    DisposableEffect(view) {
        val prevKeepScreenOn = view.keepScreenOn
        view.keepScreenOn = true
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            view.keepScreenOn = prevKeepScreenOn
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Sinkronisasi metadata, jumlah antrean, & status play/pause dari MediaController
    DisposableEffect(controller) {
        fun syncFromPlayer() {
            val count = controller?.mediaItemCount ?: 0
            mediaCount = count
            if (count == 0) {
                title = "Antrean kosong"
                artist = "Pilih lagu di Pustaka"
                isPlaying = false
                positionMs = 0L
                durationMs = 0L
                hasPrevious = false
                hasNext = false
                return
            }

            val meta = controller?.currentMediaItem?.mediaMetadata
            title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: "Tidak ada lagu"
            artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            isPlaying = controller?.isPlaying ?: false
            positionMs = (controller?.currentPosition ?: 0L).coerceAtLeast(0L)
            durationMs = (controller?.duration ?: 0L).coerceAtLeast(0L)
            hasPrevious = controller?.hasPreviousMediaItem() == true
            hasNext = controller?.hasNextMediaItem() == true
        }

        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncFromPlayer()
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                hasPrevious = controller?.hasPreviousMediaItem() == true
                hasNext = controller?.hasNextMediaItem() == true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                syncFromPlayer()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                syncFromPlayer()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                syncFromPlayer()
            }
        }

        controller?.addListener(listener)
        syncFromPlayer()
        onDispose {
            controller?.removeListener(listener)
        }
    }

    // Update posisi progress bar secara berkala
    LaunchedEffect(controller, isPlaying, mediaCount) {
        while (isActive) {
            if (mediaCount > 0) {
                positionMs = (controller?.currentPosition ?: 0L).coerceAtLeast(0L)
                durationMs = (controller?.duration ?: 0L).coerceAtLeast(0L)
            } else {
                positionMs = 0L
                durationMs = 0L
            }
            delay(if (isPlaying) 500L else 1000L)
        }
    }

    val progress = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val canPlayPause = mediaCount > 0
    val canPrev = mediaCount > 0 && (hasPrevious || positionMs > 3000L)
    val canNext = mediaCount > 1 && hasNext

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { /* Cegah sentuhan tembus ke layar belakang */ }
            .systemBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        val isLandscape = maxWidth > maxHeight

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // === HEADER ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "MODE BERKENDARA",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E1E1E))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Tutup Mode Berkendara",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            if (isLandscape) {
                // === LAYOUT LANDSCAPE (2 KOLOM) ===
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 26.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = artist,
                            color = accentColor,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp)),
                            color = accentColor,
                            trackColor = Color(0xFF2A2A2A)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatDrivingTime(positionMs),
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = formatDrivingTime(durationMs),
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    DrivingControlRow(
                        accentColor = accentColor,
                        isPlaying = isPlaying,
                        canPlayPause = canPlayPause,
                        canPrev = canPrev,
                        canNext = canNext,
                        compact = true,
                        onPrev = {
                            if (hasPrevious) controller?.seekToPreviousMediaItem()
                            else controller?.seekTo(0L)
                        },
                        onPlayPause = {
                            if (controller?.isPlaying == true) controller.pause()
                            else controller?.play()
                        },
                        onNext = {
                            if (hasNext) controller?.seekToNextMediaItem()
                        }
                    )
                }
            } else {
                // === LAYOUT PORTRAIT (VERTIKAL) ===
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = artist,
                        color = accentColor,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = accentColor,
                        trackColor = Color(0xFF2A2A2A)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDrivingTime(positionMs),
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = formatDrivingTime(durationMs),
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Spacer(modifier = Modifier.height(36.dp))

                    DrivingControlRow(
                        accentColor = accentColor,
                        isPlaying = isPlaying,
                        canPlayPause = canPlayPause,
                        canPrev = canPrev,
                        canNext = canNext,
                        compact = false,
                        onPrev = {
                            if (hasPrevious) controller?.seekToPreviousMediaItem()
                            else controller?.seekTo(0L)
                        },
                        onPlayPause = {
                            if (controller?.isPlaying == true) controller.pause()
                            else controller?.play()
                        },
                        onNext = {
                            if (hasNext) controller?.seekToNextMediaItem()
                        }
                    )

                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun DrivingControlRow(
    accentColor: Color,
    isPlaying: Boolean,
    canPlayPause: Boolean,
    canPrev: Boolean,
    canNext: Boolean,
    compact: Boolean,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit
) {
    val sideSize = if (compact) 76.dp else 88.dp
    val sideIcon = if (compact) 40.dp else 48.dp
    val centerSize = if (compact) 98.dp else 116.dp
    val centerIcon = if (compact) 54.dp else 64.dp
    val spacing = if (compact) 16.dp else 20.dp

    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledIconButton(
            onClick = onPrev,
            enabled = canPrev,
            modifier = Modifier.size(sideSize),
            shape = RoundedCornerShape(24.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Color(0xFF1F1F1F),
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF141414),
                disabledContentColor = Color.White.copy(alpha = 0.25f)
            )
        ) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = "Sebelumnya",
                modifier = Modifier.size(sideIcon)
            )
        }

        FilledIconButton(
            onClick = onPlayPause,
            enabled = canPlayPause,
            modifier = Modifier.size(centerSize),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = accentColor,
                contentColor = Color.Black,
                disabledContainerColor = Color(0xFF2A2A2A),
                disabledContentColor = Color.White.copy(alpha = 0.35f)
            )
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Jeda" else "Putar",
                modifier = Modifier.size(centerIcon)
            )
        }

        FilledIconButton(
            onClick = onNext,
            enabled = canNext,
            modifier = Modifier.size(sideSize),
            shape = RoundedCornerShape(24.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Color(0xFF1F1F1F),
                contentColor = Color.White,
                disabledContainerColor = Color(0xFF141414),
                disabledContentColor = Color.White.copy(alpha = 0.25f)
            )
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = "Berikutnya",
                modifier = Modifier.size(sideIcon)
            )
        }
    }
}

private fun formatDrivingTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val min = (totalSec % 3600L) / 60L
    val sec = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, min, sec)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", min, sec)
    }
}
