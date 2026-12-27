package com.aura.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.session.MediaController
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun FullscreenVideoPlayer(
    controller: MediaController,
    activity: ComponentActivity?,
    auraPrefs: AuraPrefs,
    repository: PlaylistRepository,
    currentTitle: String,
    currentMediaUri: String?,
    currentLyric: LyricLine?,
    hasLyrics: Boolean,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    isAudioOnly: Boolean,
    playbackSpeed: Float,
    sleepTimerMinutes: Int,
    pointA: Long?,
    pointB: Long?,
    abRepeatEnabled: Boolean,
    hasActiveEffects: Boolean,
    onPositionChange: (Long) -> Unit,
    onToggleAudioOnly: (Boolean) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onAbRepeatUpdate: (Long?, Long?, Boolean) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenEffects: () -> Unit,
    onOpenQueue: () -> Unit,
    onEnterPip: () -> Unit,
    onExitFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)

    var brightness by remember { mutableFloatStateOf(1f) }
    var volume by remember { mutableFloatStateOf(0.5f) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var zoomLevel by remember { mutableFloatStateOf(1f) }
    var resizeModeState by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var aspectLabelToast by remember { mutableStateOf<String?>(null) }
    var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
    var bookmarkToast by remember { mutableStateOf<String?>(null) }

    var showSpeedPanel by remember { mutableStateOf(false) }
    var speedSliderValue by remember { mutableFloatStateOf(playbackSpeed) }
    var isScreenLocked by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var showUnlockButton by remember { mutableStateOf(true) }
    var lastInteractionTime by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var activeGesture by remember { mutableStateOf(GestureMode.NONE) }
    var seekStartPosition by remember { mutableLongStateOf(0L) }
    var seekAccum by remember { mutableFloatStateOf(0f) }
    var volumeAccum by remember { mutableFloatStateOf(0f) }
    val volumeStep = 0.02f

    LaunchedEffect(brightness) {
        activity?.window?.let { window ->
            val params = window.attributes
            params.screenBrightness = brightness.coerceIn(0.01f, 1f)
            window.attributes = params
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { window ->
                val params = window.attributes
                params.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = params
            }
        }
    }

    LaunchedEffect(lastInteractionTime, isScreenLocked) {
        delay(3200)
        if (System.currentTimeMillis() - lastInteractionTime >= 3200) {
            showControls = false
            showUnlockButton = false
        }
    }

    LaunchedEffect(aspectLabelToast) {
        if (aspectLabelToast != null) {
            delay(1200)
            aspectLabelToast = null
        }
    }

    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(900)
            doubleTapFeedback = null
        }
    }

    LaunchedEffect(bookmarkToast) {
        if (bookmarkToast != null) {
            delay(1600)
            bookmarkToast = null
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (!isAudioOnly) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = controller
                        useController = false
                        isClickable = false
                        isFocusable = false
                        keepScreenOn = true
                        resizeMode = resizeModeState
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.player = controller
                    view.isClickable = false
                    view.isFocusable = false
                    view.keepScreenOn = true
                    view.resizeMode = resizeModeState
                }
            )
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(primaryColor.copy(alpha = 0.15f))
                        .border(1.5.dp, primaryColor, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(44.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    stringResource(R.string.player_audio_only_active),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    stringResource(R.string.video_audio_only_desc),
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
            }
        }

        if (currentLyric != null && !isAudioOnly) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showControls && !isScreenLocked) 115.dp else 28.dp)
                    .padding(horizontal = 24.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = currentLyric.text,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }
        }

        GestureOverlay(
            isLocked = isScreenLocked,
            onBrightnessChange = { delta ->
                brightness = (brightness + delta).coerceIn(0.01f, 1f)
                lastInteractionTime = System.currentTimeMillis()
                showControls = true
            },
            onVolumeChange = { delta ->
                volumeAccum += delta
                if (kotlin.math.abs(volumeAccum) >= volumeStep) {
                    val steps = (volumeAccum / volumeStep).toInt()
                    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                    val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    val currentVol = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                    val newVol = (currentVol + steps).coerceIn(0, maxVol)
                    audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, newVol, android.media.AudioManager.FLAG_SHOW_UI)
                    volume = newVol.toFloat() / maxVol
                    volumeAccum -= steps * volumeStep
                }
                lastInteractionTime = System.currentTimeMillis()
                showControls = true
            },
            onSeekChange = { deltaFraction, isFinal ->
                val dur = controller.duration.coerceAtLeast(0L)
                if (isFinal) {
                    seekPreview = null
                    seekAccum = 0f
                } else {
                    if (seekPreview == null) seekStartPosition = controller.currentPosition
                    seekAccum += deltaFraction
                    val newPos = (seekStartPosition + (seekAccum * dur).toLong()).coerceIn(0L, dur)
                    seekPreview = newPos
                    onPositionChange(newPos)
                    controller.seekTo(newPos)
                }
                lastInteractionTime = System.currentTimeMillis()
                showControls = true
            },
            onSingleTap = {
                if (isScreenLocked) showUnlockButton = !showUnlockButton else showControls = !showControls
                lastInteractionTime = System.currentTimeMillis()
            },
            onDoubleTapLeft = {
                val newPos = (controller.currentPosition - 10_000L).coerceAtLeast(0L)
                controller.seekTo(newPos)
                onPositionChange(newPos)
                doubleTapFeedback = context.getString(R.string.video_seek_back_10)
            },
            onDoubleTapRight = {
                val dur = controller.duration.coerceAtLeast(0L)
                val newPos = (controller.currentPosition + 10_000L).coerceAtMost(dur)
                controller.seekTo(newPos)
                onPositionChange(newPos)
                doubleTapFeedback = context.getString(R.string.video_seek_forward_10)
            },
            onZoomChange = { zoom ->
                zoomLevel = (zoomLevel * zoom).coerceIn(1f, 3f)
                resizeModeState = when {
                    zoomLevel < 1.15f -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    zoomLevel < 1.85f -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
                lastInteractionTime = System.currentTimeMillis()
            },
            onGestureStart = { mode ->
                activeGesture = mode
                showControls = true
                lastInteractionTime = System.currentTimeMillis()
                volumeAccum = 0f
            },
            onGestureEnd = { mode ->
                activeGesture = GestureMode.NONE
                if (mode == GestureMode.SEEK) {
                    seekPreview = null
                    seekAccum = 0f
                }
                volumeAccum = 0f
            },
            modifier = Modifier.fillMaxSize()
        )

        if (activeGesture == GestureMode.BRIGHTNESS) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(32.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(20.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Brightness6, null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("${(brightness * 100).toInt()}%", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (activeGesture == GestureMode.VOLUME) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(32.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(20.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.VolumeUp, null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("${(volume * 100).toInt()}%", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        seekPreview?.let { preview ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Text("${formatTime(preview)} / ${formatTime(duration)}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }

        aspectLabelToast?.let { label ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(label, color = primaryColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }

        doubleTapFeedback?.let { label ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }

        bookmarkToast?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp)
                    .background(primaryColor, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(msg, color = onPrimaryColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (isScreenLocked) {
            if (showUnlockButton) {
                FilledTonalButton(
                    onClick = {
                        isScreenLocked = false
                        showControls = true
                        lastInteractionTime = System.currentTimeMillis()
                    },
                    modifier = Modifier.align(Alignment.TopStart).padding(20.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.78f),
                        contentColor = primaryColor
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Icon(Icons.Default.LockOpen, stringResource(R.string.video_unlock_cd), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.video_unlock_screen), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        } else if (showControls) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onExitFullscreen) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.video_exit_fullscreen),
                            tint = Color.White
                        )
                    }
                    Text(
                        text = currentTitle,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    if (sleepTimerMinutes > 0) {
                        Row(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                                .border(1.dp, primaryColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Timer, null, tint = primaryColor, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("${sleepTimerMinutes}m", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(onClick = {
                        val uri = controller.currentMediaItem?.localConfiguration?.uri?.toString() ?: return@IconButton
                        val pos = controller.currentPosition
                        val title = controller.currentMediaItem?.mediaMetadata?.title?.toString()
                            ?: context.getString(R.string.player_bookmark)
                        scope.launch {
                            val timeText = formatTime(pos)
                            repository.addBookmark(uri, title, pos, context.getString(R.string.player_bookmark_at, timeText))
                            bookmarkToast = context.getString(R.string.player_bookmark_saved, timeText)
                        }
                    }) {
                        Icon(Icons.Default.BookmarkAdd, stringResource(R.string.player_bookmark), tint = Color.White)
                    }
                    IconButton(onClick = onOpenQueue) {
                        Icon(Icons.Filled.QueueMusic, stringResource(R.string.action_queue), tint = Color.White)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        IconButton(onClick = onEnterPip) {
                            Icon(Icons.Default.PictureInPicture, stringResource(R.string.player_cd_pip), tint = Color.White)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 2.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoQuickPill(
                        icon = Icons.Default.Repeat,
                        label = when {
                            abRepeatEnabled && pointA != null && pointB != null ->
                                "AB ${formatTime(pointA)}-${formatTime(pointB)}"
                            pointA != null -> stringResource(R.string.video_ab_set_b, formatTime(pointA))
                            else -> stringResource(R.string.video_ab_short)
                        },
                        isActive = abRepeatEnabled || pointA != null,
                        onClick = {
                            val pos = controller.currentPosition
                            when {
                                pointA == null -> onAbRepeatUpdate(pos, null, false)
                                pointB == null && pos > pointA -> onAbRepeatUpdate(pointA, pos, true)
                                else -> onAbRepeatUpdate(null, null, false)
                            }
                            lastInteractionTime = System.currentTimeMillis()
                        }
                    )
                    VideoQuickPill(
                        icon = Icons.Default.Speed,
                        label = "${playbackSpeed}x",
                        isActive = playbackSpeed != 1.0f,
                        onClick = {
                            speedSliderValue = playbackSpeed
                            showSpeedPanel = true
                            lastInteractionTime = System.currentTimeMillis()
                        }
                    )
                    VideoQuickPill(
                        icon = Icons.Default.Headphones,
                        label = if (isAudioOnly) stringResource(R.string.video_audio_only_on)
                        else stringResource(R.string.player_audio_only),
                        isActive = isAudioOnly,
                        onClick = {
                            onToggleAudioOnly(!isAudioOnly)
                            lastInteractionTime = System.currentTimeMillis()
                        }
                    )
                    VideoQuickPill(
                        icon = Icons.Default.Subtitles,
                        label = stringResource(R.string.video_subtitle_lyrics),
                        isActive = hasLyrics,
                        onClick = {
                            if (currentMediaUri != null) onOpenLyrics()
                            lastInteractionTime = System.currentTimeMillis()
                        }
                    )
                    VideoQuickPill(
                        icon = Icons.Default.Equalizer,
                        label = stringResource(R.string.action_effects),
                        isActive = hasActiveEffects,
                        onClick = {
                            onOpenEffects()
                            lastInteractionTime = System.currentTimeMillis()
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatTime(currentPosition),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(end = 10.dp)
                    )
                    Slider(
                        value = if (duration > 0) currentPosition.toFloat() / duration else 0f,
                        onValueChange = { fraction ->
                            val newPos = (fraction * duration).toLong()
                            onPositionChange(newPos)
                            controller.seekTo(newPos)
                            lastInteractionTime = System.currentTimeMillis()
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = primaryColor,
                            activeTrackColor = primaryColor,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.weight(1f).height(28.dp)
                    )
                    Text(
                        text = formatTime(duration),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = {
                        isScreenLocked = true
                        showControls = false
                        showUnlockButton = true
                        lastInteractionTime = System.currentTimeMillis()
                    }) {
                        Icon(Icons.Default.Lock, stringResource(R.string.video_lock_screen), tint = Color.White, modifier = Modifier.size(24.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconButton(onClick = {
                            val newPos = (controller.currentPosition - 10_000L).coerceAtLeast(0L)
                            controller.seekTo(newPos)
                            onPositionChange(newPos)
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.Replay10, stringResource(R.string.player_cd_rewind_10), tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        IconButton(onClick = {
                            controller.seekToPreviousMediaItem()
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.SkipPrevious, stringResource(R.string.player_cd_prev), tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(
                            modifier = Modifier.size(54.dp).clip(CircleShape).background(primaryColor),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(onClick = {
                                if (controller.isPlaying) controller.pause() else controller.play()
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.player_cd_play_pause),
                                    tint = onPrimaryColor,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                        IconButton(onClick = {
                            controller.seekToNextMediaItem()
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.SkipNext, stringResource(R.string.player_cd_next), tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = {
                            val dur = controller.duration.coerceAtLeast(0L)
                            val newPos = (controller.currentPosition + 10_000L).coerceAtMost(dur)
                            controller.seekTo(newPos)
                            onPositionChange(newPos)
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.Forward10, stringResource(R.string.player_cd_forward_10), tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            resizeModeState = when (resizeModeState) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> {
                                    aspectLabelToast = context.getString(R.string.video_aspect_zoom)
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                }
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> {
                                    aspectLabelToast = context.getString(R.string.video_aspect_stretch)
                                    AspectRatioFrameLayout.RESIZE_MODE_FILL
                                }
                                else -> {
                                    aspectLabelToast = context.getString(R.string.video_aspect_fit)
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            }
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.AspectRatio, stringResource(R.string.video_aspect_cd), tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        IconButton(onClick = {
                            activity?.requestedOrientation =
                                if (activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                }
                            lastInteractionTime = System.currentTimeMillis()
                        }) {
                            Icon(Icons.Default.ScreenRotation, stringResource(R.string.video_rotate_cd), tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }

        if (showSpeedPanel) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable { showSpeedPanel = false },
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(0.85f).clickable { },
                    colors = CardDefaults.cardColors(containerColor = surfaceColor),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.video_playback_speed, String.format("%.2f", playbackSpeed)),
                            color = onSurfaceColor,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Slider(
                            value = speedSliderValue,
                            onValueChange = { newValue ->
                                speedSliderValue = newValue
                                val rounded = (Math.round(newValue * 20) / 20.0f)
                                controller.setPlaybackSpeed(rounded)
                                onSpeedChange(rounded)
                                scope.launch { auraPrefs.setPlaybackSpeed(rounded) }
                            },
                            valueRange = 0.25f..4.0f,
                            steps = 74,
                            colors = SliderDefaults.colors(
                                thumbColor = primaryColor,
                                activeTrackColor = primaryColor,
                                inactiveTrackColor = onSurfaceColor.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            speeds.forEach { speed ->
                                FilterChip(
                                    selected = playbackSpeed == speed,
                                    onClick = {
                                        speedSliderValue = speed
                                        controller.setPlaybackSpeed(speed)
                                        onSpeedChange(speed)
                                        scope.launch { auraPrefs.setPlaybackSpeed(speed) }
                                    },
                                    label = {
                                        Text(
                                            if (speed == 1f) "1x" else "${speed}x",
                                            color = if (playbackSpeed == speed) onPrimaryColor else onSurfaceColor,
                                            fontSize = 12.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = onSurfaceColor.copy(alpha = 0.1f)
                                    )
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = { showSpeedPanel = false }) {
                            Text(stringResource(R.string.action_close), color = mutedColor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoQuickPill(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (isActive) primaryColor else Color.Black.copy(alpha = 0.62f))
            .border(
                width = 1.dp,
                color = if (isActive) primaryColor else Color.White.copy(alpha = 0.25f),
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, label, tint = if (isActive) onPrimaryColor else Color.White, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            label,
            color = if (isActive) onPrimaryColor else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
