package com.aura.player

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF1DB954),
                    background = Color(0xFF121212),
                    surface = Color(0xFF282828)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuraApp()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
fun AuraApp() {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val uiPrefs = remember { context.getSharedPreferences("aura_ui_prefs", Context.MODE_PRIVATE) }

    var showSplash by remember { mutableStateOf(!uiPrefs.getBoolean("splash_shown", false)) }
    var showPermission by remember { mutableStateOf(!uiPrefs.getBoolean("permissions_shown", false)) }

    LaunchedEffect(Unit) {
        if (showSplash) {
            delay(2000)
            uiPrefs.edit().putBoolean("splash_shown", true).apply()
            showSplash = false
        }
    }

    when {
        showSplash -> SplashScreen()
        showPermission -> PermissionScreen(onAllGranted = {
            uiPrefs.edit().putBoolean("permissions_shown", true).apply()
            showPermission = false
        })
        else -> AuraPlayerRoot(activity)
    }
}

@Composable
fun AuraPlayerRoot(activity: ComponentActivity?) {
    val context = LocalContext.current
    var controllerFuture by remember { mutableStateOf<ListenableFuture<MediaController>?>(null) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var currentScreen by remember { mutableStateOf("player") }

    DisposableEffect(Unit) {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({ controller = future.get() }, MoreExecutors.directExecutor())
        onDispose { controllerFuture?.let { MediaController.releaseFuture(it) } }
    }

    LaunchedEffect(controller) {
        val ctrl = controller
        if (activity != null && ctrl != null) {
            val intentUri = activity.intent?.data
            if (intentUri != null) {
                val mediaItem = MediaItem.Builder()
                    .setMediaId(intentUri.toString())
                    .setUri(intentUri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(intentUri.lastPathSegment?.substringAfterLast("/") ?: "File dari Luar")
                            .build()
                    ).build()
                ctrl.setMediaItem(mediaItem)
                ctrl.prepare()
                ctrl.play()
                activity.intent.data = null
            }
        }
    }

    BackHandler(enabled = currentScreen != "player") {
        currentScreen = "player"
    }

    when (currentScreen) {
        "settings" -> SettingsScreen(
            controller = controller,
            onBack = { currentScreen = "player" },
            onResetEffects = {
                val cmd = SessionCommand("RESET_EFFECTS", Bundle.EMPTY)
                controller?.sendCustomCommand(cmd, Bundle.EMPTY)
            }
        )
        "library" -> LibraryScreen(controller = controller, onBack = { currentScreen = "player" })
        "playlist" -> PlaylistScreen(controller = controller, onBack = { currentScreen = "player" })
        "favorites" -> FavoritesScreen(controller = controller, onBack = { currentScreen = "player" })
        "history" -> HistoryScreen(controller = controller, onBack = { currentScreen = "player" })
        "bookmarks" -> BookmarksScreen(controller = controller, onBack = { currentScreen = "player" })
        else -> PlayerScreen(
            controller = controller,
            activity = activity,
            onOpenSettings = { currentScreen = "settings" },
            onOpenLibrary = { currentScreen = "library" },
            onOpenPlaylist = { currentScreen = "playlist" },
            onOpenFavorites = { currentScreen = "favorites" },
            onOpenHistory = { currentScreen = "history" },
            onOpenBookmarks = { currentScreen = "bookmarks" }
        )
    }
}

enum class PlayerCoverState { EMPTY, VIDEO, AUDIO_WITH_COVER, AUDIO_NO_COVER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    controller: MediaController?,
    activity: ComponentActivity?,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBookmarks: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auraPrefs = remember { AuraPrefs(context) }

    var currentTitle by remember { mutableStateOf("Tekan Pustaka") }
    var currentArtist by remember { mutableStateOf("AuraPlayer") }
    var currentArtwork by remember { mutableStateOf<Uri?>(null) }
    var currentMediaUri by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isVideo by remember { mutableStateOf(false) }
    var hasMedia by remember { mutableStateOf(false) }

    // Setelan yang selalu sinkron dengan AuraPrefs & MediaController
    var isAudioOnly by remember { mutableStateOf(false) }
    var isShuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var speedSliderValue by remember { mutableFloatStateOf(1.0f) }
    var bassLevel by remember { mutableFloatStateOf(0f) }
    var virtualizerLevel by remember { mutableFloatStateOf(0f) }
    var reverbPreset by remember { mutableIntStateOf(0) }
    var eqBands by remember { mutableStateOf(listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)) }

    var showEffectSheet by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showSpeedPanel by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    var lyricLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var isFullscreen by remember { mutableStateOf(false) }
    var pointA by remember { mutableStateOf<Long?>(null) }
    var pointB by remember { mutableStateOf<Long?>(null) }
    var abRepeatEnabled by remember { mutableStateOf(false) }

    val repository = remember { PlaylistRepository(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Muat seluruh setelan tersimpan saat PlayerScreen pertama kali dibuka
    LaunchedEffect(Unit) {
        val snapshot = auraPrefs.getSnapshot()
        bassLevel = snapshot.bassLevel
        virtualizerLevel = snapshot.virtualizerLevel
        reverbPreset = snapshot.reverbPreset
        eqBands = snapshot.eqBands
        playbackSpeed = snapshot.playbackSpeed
        speedSliderValue = snapshot.playbackSpeed
        isAudioOnly = snapshot.audioOnlyMode
        isShuffleOn = snapshot.shuffleEnabled
        repeatMode = snapshot.repeatMode
    }

    val coverState = when {
        !hasMedia -> PlayerCoverState.EMPTY
        isVideo -> PlayerCoverState.VIDEO
        currentArtwork != null -> PlayerCoverState.AUDIO_WITH_COVER
        else -> PlayerCoverState.AUDIO_NO_COVER
    }

    val currentLyricIndex = lyricLines.indexOfLast { it.timestampMs <= currentPosition }
    val currentLyric = lyricLines.getOrNull(currentLyricIndex)
    val nextLyric = lyricLines.getOrNull(currentLyricIndex + 1)

    fun syncStateFromController(ctrl: MediaController?) {
        if (ctrl == null) return
        isPlaying = ctrl.isPlaying
        currentPosition = ctrl.currentPosition
        duration = ctrl.duration.coerceAtLeast(0L)
        isShuffleOn = ctrl.shuffleModeEnabled
        repeatMode = ctrl.repeatMode
        playbackSpeed = ctrl.playbackParameters.speed
        speedSliderValue = playbackSpeed

        val item = ctrl.currentMediaItem
        if (item != null) {
            hasMedia = true
            val meta = item.mediaMetadata
            currentTitle = meta.title?.toString() ?: "Media Tanpa Judul"
            currentArtist = meta.artist?.toString() ?: "Unknown Artist"
            currentArtwork = meta.artworkUri
            currentMediaUri = item.localConfiguration?.uri?.toString()
        } else {
            hasMedia = false
            currentTitle = "Tekan Pustaka"
            currentArtist = "AuraPlayer"
            currentArtwork = null
            currentMediaUri = null
        }
        isVideo = ctrl.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
    }

    LaunchedEffect(controller) {
        if (controller != null) syncStateFromController(controller)
    }

    LaunchedEffect(currentMediaUri) {
        if (currentMediaUri != null) {
            val lyrics = repository.getLyrics(currentMediaUri!!)
            lyricLines = if (lyrics != null) LrcParser.parse(lyrics.lrcText) else emptyList()
        } else {
            lyricLines = emptyList()
        }
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
            try {
                val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                activity.enterPictureInPictureMode(params)
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                isShuffleOn = shuffleModeEnabled
            }
            override fun onRepeatModeChanged(newRepeatMode: Int) {
                repeatMode = newRepeatMode
            }
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                playbackSpeed = playbackParameters.speed
                speedSliderValue = playbackParameters.speed
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                syncStateFromController(controller)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentArtwork = null
                isVideo = false
                if (mediaItem != null) {
                    hasMedia = true
                    val meta = mediaItem.mediaMetadata
                    currentTitle = meta.title?.toString() ?: "Media Tanpa Judul"
                    currentArtist = meta.artist?.toString() ?: "Unknown Artist"
                    currentArtwork = meta.artworkUri
                    currentMediaUri = mediaItem.localConfiguration?.uri?.toString()
                } else {
                    hasMedia = false
                    currentMediaUri = null
                }
                duration = controller?.duration?.coerceAtLeast(0L) ?: 0L
                isVideo = controller?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_VIDEO } == true
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    duration = controller?.duration?.coerceAtLeast(0L) ?: 0L
                    isVideo = controller?.currentTracks?.groups?.any { it.type == C.TRACK_TYPE_VIDEO } == true
                    currentPosition = controller?.currentPosition ?: currentPosition
                }
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                isVideo = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
            }
        }
        controller?.addListener(listener)
        syncStateFromController(controller)
        onDispose { controller?.removeListener(listener) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) syncStateFromController(controller)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPosition = controller?.currentPosition ?: 0L
            delay(500L)
        }
        if (!isPlaying) {
            controller?.currentMediaItem?.localConfiguration?.uri?.toString()?.let { uri ->
                val pos = controller?.currentPosition ?: 0L
                if (pos > 0) scope.launch { repository.saveResumePosition(uri, pos) }
            }
        }
    }

    LaunchedEffect(isPlaying, isVideo, isAudioOnly) {
        activity?.window?.let { window ->
            if (isPlaying && isVideo && !isAudioOnly) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    LaunchedEffect(abRepeatEnabled, pointA, pointB, isPlaying) {
        while (isPlaying && abRepeatEnabled && pointA != null && pointB != null) {
            val pos = controller?.currentPosition ?: 0L
            val a = pointA!!
            val b = pointB!!
            if (b > a && pos >= b) controller?.seekTo(a)
            delay(100L)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val items = uris.map { uri ->
                MediaItem.Builder()
                    .setMediaId(uri.toString())
                    .setUri(uri)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(uri.lastPathSegment?.substringAfterLast("/") ?: "Media File").build())
                    .build()
            }
            controller?.setMediaItems(items)
            controller?.prepare()
            controller?.play()
        }
    }

    fun sendCommand(action: String, key: String, value: Short) {
        val cmd = SessionCommand(action, Bundle.EMPTY)
        controller?.sendCustomCommand(cmd, Bundle().apply { putShort(key, value) })
    }

    if (isFullscreen && isVideo && controller != null) {
        var brightness by remember { mutableFloatStateOf(1f) }
        var volume by remember { mutableFloatStateOf(0.5f) }
        var seekPreview by remember { mutableStateOf<Long?>(null) }
        var zoomLevel by remember { mutableFloatStateOf(1f) }
        var showControls by remember { mutableStateOf(true) }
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

        LaunchedEffect(lastInteractionTime) {
            delay(2000)
            if (System.currentTimeMillis() - lastInteractionTime >= 2000) showControls = false
        }

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = controller
                        useController = false
                        isClickable = false
                        isFocusable = false
                        keepScreenOn = true
                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    view.player = controller
                    view.isClickable = false
                    view.isFocusable = false
                    view.keepScreenOn = true
                    view.resizeMode = when {
                        zoomLevel < 1.1f -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                        zoomLevel < 1.8f -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                }
            )

            GestureOverlay(
                onBrightnessChange = { delta -> brightness = (brightness + delta).coerceIn(0.01f, 1f); lastInteractionTime = System.currentTimeMillis(); showControls = true },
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
                    if (isFinal) { seekPreview = null; seekAccum = 0f }
                    else {
                        if (seekPreview == null) seekStartPosition = controller.currentPosition
                        seekAccum += deltaFraction
                        val newPos = (seekStartPosition + (seekAccum * dur).toLong()).coerceIn(0L, dur)
                        seekPreview = newPos
                        controller.seekTo(newPos)
                    }
                    lastInteractionTime = System.currentTimeMillis()
                    showControls = true
                },
                onSingleTap = { showControls = !showControls; lastInteractionTime = System.currentTimeMillis() },
                onZoomChange = { zoom -> zoomLevel = (zoomLevel * zoom).coerceIn(1f, 3f); lastInteractionTime = System.currentTimeMillis(); showControls = true },
                onGestureStart = { mode -> activeGesture = mode; showControls = true; lastInteractionTime = System.currentTimeMillis(); volumeAccum = 0f },
                onGestureEnd = { mode -> activeGesture = GestureMode.NONE; if (mode == GestureMode.SEEK) { seekPreview = null; seekAccum = 0f }; volumeAccum = 0f },
                modifier = Modifier.fillMaxSize()
            )

            if (activeGesture == GestureMode.BRIGHTNESS) {
                Box(modifier = Modifier.align(Alignment.CenterStart).padding(32.dp).background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp)).padding(20.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Brightness6, null, tint = Color.White, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("${(brightness * 100).toInt()}%", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (activeGesture == GestureMode.VOLUME) {
                Box(modifier = Modifier.align(Alignment.CenterEnd).padding(32.dp).background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp)).padding(20.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.VolumeUp, null, tint = Color.White, modifier = Modifier.size(32.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("${(volume * 100).toInt()}%", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            seekPreview?.let { preview ->
                Box(modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp)).padding(horizontal = 24.dp, vertical = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Replay10, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("${formatTime(preview)} / ${formatTime(controller.duration)}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Default.Forward10, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            if (showSpeedPanel) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable { showSpeedPanel = false },
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clickable { },
                        colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.85f)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Kecepatan: ${String.format("%.2f", playbackSpeed)}x",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            Slider(
                                value = speedSliderValue,
                                onValueChange = { newValue ->
                                    speedSliderValue = newValue
                                    val rounded = (Math.round(newValue * 20) / 20.0f)
                                    controller.setPlaybackSpeed(rounded)
                                    playbackSpeed = rounded
                                    scope.launch { auraPrefs.setPlaybackSpeed(rounded) }
                                },
                                valueRange = 0.25f..4.0f,
                                steps = 74,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color(0xFF1DB954),
                                    activeTrackColor = Color(0xFF1DB954),
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f)
                            speeds.chunked(4).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                                ) {
                                    row.forEach { speed ->
                                        FilterChip(
                                            selected = playbackSpeed == speed,
                                            onClick = {
                                                speedSliderValue = speed
                                                playbackSpeed = speed
                                                controller.setPlaybackSpeed(speed)
                                                scope.launch { auraPrefs.setPlaybackSpeed(speed) }
                                            },
                                            label = {
                                                Text(
                                                    if (speed == 1f) "1x" else "${speed}x",
                                                    color = if (playbackSpeed == speed) Color.Black else Color.White,
                                                    fontSize = 12.sp
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = Color(0xFF1DB954),
                                                containerColor = Color.White.copy(alpha = 0.1f)
                                            )
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            TextButton(
                                onClick = { showSpeedPanel = false },
                                colors = ButtonDefaults.textButtonColors(contentColor = Color.Gray)
                            ) {
                                Text("Tutup")
                            }
                        }
                    }
                }
            }

            if (showControls) {
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 32.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { val newPos = (controller.currentPosition) - 10000L; controller.seekTo(if (newPos < 0) 0L else newPos) }) {
                        Icon(Icons.Default.Replay10, "Mundur 10s", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = { controller.seekToPreviousMediaItem() }) {
                        Icon(Icons.Default.SkipPrevious, "Prev", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    Box(modifier = Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF1DB954)), contentAlignment = Alignment.Center) {
                        IconButton(onClick = { if (controller.isPlaying) controller.pause() else controller.play() }) {
                            Icon(if (controller.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", tint = Color.Black, modifier = Modifier.size(36.dp))
                        }
                    }
                    IconButton(onClick = { controller.seekToNextMediaItem() }) {
                        Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = { val newPos = (controller.currentPosition) + 10000L; controller.seekTo(if (newPos > controller.duration) controller.duration else newPos) }) {
                        Icon(Icons.Default.Forward10, "Maju 10s", tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                }

                IconButton(
                    onClick = { isFullscreen = false; activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                ) {
                    Icon(Icons.Default.FullscreenExit, "Exit", tint = Color.White, modifier = Modifier.size(32.dp))
                }

                IconButton(
                    onClick = {
                        activity?.requestedOrientation = if (activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        } else {
                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 64.dp)
                ) {
                    Icon(Icons.Default.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(32.dp))
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 16.dp, end = 112.dp)
                ) {
                    TextButton(
                        onClick = {
                            speedSliderValue = playbackSpeed
                            showSpeedPanel = true
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                    ) {
                        Text(
                            text = "${playbackSpeed}x",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("AuraPlayer", fontWeight = FontWeight.Bold) },
                    actions = {
                        if (isVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            IconButton(onClick = { enterPipMode() }) { Icon(Icons.Default.PictureInPicture, "PiP", tint = Color.White) }
                        }
                        IconButton(onClick = {
                            val nextShuffle = !isShuffleOn
                            isShuffleOn = nextShuffle
                            controller?.shuffleModeEnabled = nextShuffle
                            scope.launch { auraPrefs.setShuffleEnabled(nextShuffle) }
                        }) {
                            Icon(Icons.Default.Shuffle, "Shuffle", tint = if (isShuffleOn) MaterialTheme.colorScheme.primary else Color.Gray)
                        }
                        IconButton(onClick = {
                            val nextRepeat = when (repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                            repeatMode = nextRepeat
                            controller?.repeatMode = nextRepeat
                            scope.launch { auraPrefs.setRepeatMode(nextRepeat) }
                        }) {
                            Icon(
                                if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                "Repeat",
                                tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else Color.Gray
                            )
                        }
                        IconButton(onClick = { if (currentMediaUri != null) showLyricsEditor = true }) {
                            Icon(Icons.Default.Subtitles, "Lirik", tint = if (lyricLines.isNotEmpty()) MaterialTheme.colorScheme.primary else Color.White)
                        }
                        IconButton(onClick = { showEffectSheet = true }) { Icon(Icons.Default.Equalizer, "Efek", tint = Color.White) }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Settings", tint = Color.White) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
                )
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(0.9f).aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF191414)),
                    contentAlignment = Alignment.Center
                ) {
                    when (coverState) {
                        PlayerCoverState.VIDEO -> {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        player = controller
                                        useController = false
                                        keepScreenOn = true
                                        resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                                update = { view -> view.player = controller; view.keepScreenOn = true }
                            )
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                                IconButton(
                                    onClick = { isFullscreen = true; activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE },
                                    modifier = Modifier.padding(8.dp)
                                ) {
                                    Icon(Icons.Default.Fullscreen, "Fullscreen", tint = Color.White, modifier = Modifier.size(32.dp))
                                }
                            }
                        }
                        PlayerCoverState.AUDIO_WITH_COVER -> {
                            AsyncImage(
                                model = currentArtwork,
                                contentDescription = "Cover",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                placeholder = painterResource(id = R.drawable.default_cover),
                                error = painterResource(id = R.drawable.default_cover),
                                fallback = painterResource(id = R.drawable.default_cover)
                            )
                        }
                        PlayerCoverState.AUDIO_NO_COVER -> {
                            Image(painter = painterResource(id = R.drawable.default_cover), contentDescription = "Default Cover", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        PlayerCoverState.EMPTY -> {
                            Image(painter = painterResource(id = R.drawable.default_cover), contentDescription = "Default Cover", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }

                    if (currentLyric != null && coverState != PlayerCoverState.VIDEO) {
                        Box(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .background(Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                                .padding(horizontal = 16.dp, vertical = 20.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = currentLyric.text,
                                    color = Color(0xFF1DB954),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (nextLyric != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = nextLyric.text,
                                        color = Color.White.copy(alpha = 0.6f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(currentTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(currentArtist, fontSize = 14.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Kecepatan: ${playbackSpeed}x", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            val nextSpeed = when (playbackSpeed) {
                                1f -> 1.25f; 1.25f -> 1.5f; 1.5f -> 2f; 2f -> 0.5f; else -> 1f
                            }
                            playbackSpeed = nextSpeed
                            controller?.setPlaybackSpeed(nextSpeed)
                            scope.launch { auraPrefs.setPlaybackSpeed(nextSpeed) }
                        }
                    )
                }

                if (isVideo) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        FilterChip(
                            selected = isAudioOnly,
                            onClick = {
                                val nextAudioOnly = !isAudioOnly
                                isAudioOnly = nextAudioOnly
                                scope.launch { auraPrefs.setAudioOnlyMode(nextAudioOnly) }
                            },
                            label = { Text(if (isAudioOnly) "Audio-Only: Aktif" else "Audio-Only: Nonaktif", color = if (isAudioOnly) Color.Black else Color.White, fontSize = 11.sp) },
                            leadingIcon = { Icon(Icons.Default.Headphones, null, tint = if (isAudioOnly) Color.Black else Color.Gray, modifier = Modifier.size(16.dp)) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primary, containerColor = Color(0xFF282828))
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = if (duration > 0) currentPosition.toFloat() / duration else 0f,
                        onValueChange = { val newPos = (it * duration).toLong(); controller?.seekTo(newPos); currentPosition = newPos },
                        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(currentPosition), color = Color.Gray, fontSize = 12.sp)
                        Text(formatTime(duration), color = Color.Gray, fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = pointA != null,
                        onClick = { pointA = controller?.currentPosition; if (pointB != null && pointB!! <= pointA!!) pointB = null },
                        label = { Text("A: ${pointA?.let { formatTime(it) } ?: "--:--"}", color = if (pointA != null) Color.Black else Color.White, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1DB954), containerColor = Color(0xFF282828))
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    FilterChip(
                        selected = pointB != null,
                        onClick = { val pos = controller?.currentPosition ?: 0L; if (pointA != null && pos > pointA!!) pointB = pos },
                        label = { Text("B: ${pointB?.let { formatTime(it) } ?: "--:--"}", color = if (pointB != null) Color.Black else Color.White, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF1DB954), containerColor = Color(0xFF282828))
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    FilterChip(
                        selected = abRepeatEnabled,
                        onClick = { abRepeatEnabled = !abRepeatEnabled },
                        label = { Text(if (abRepeatEnabled) "AB ON" else "AB OFF", color = if (abRepeatEnabled) Color.Black else Color.White, fontSize = 10.sp) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFFFAA00), containerColor = Color(0xFF282828))
                    )
                    IconButton(onClick = {
                        val uri = controller?.currentMediaItem?.localConfiguration?.uri?.toString() ?: return@IconButton
                        val pos = controller?.currentPosition ?: 0L
                        val title = controller?.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Bookmark"
                        scope.launch {
                            repository.addBookmark(uri, title, pos, "Bookmark di ${formatTime(pos)}")
                            snackbarHostState.showSnackbar("Bookmark tersimpan di ${formatTime(pos)}")
                        }
                    }) { Icon(Icons.Default.BookmarkAdd, "Bookmark", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { onOpenBookmarks() }) { Icon(Icons.Default.Bookmarks, "Daftar Bookmark", tint = Color.White, modifier = Modifier.size(20.dp)) }
                    IconButton(onClick = { pointA = null; pointB = null; abRepeatEnabled = false }) { Icon(Icons.Default.Refresh, "Reset AB", tint = Color.Gray, modifier = Modifier.size(20.dp)) }

                    IconButton(onClick = { showQueueSheet = true }) {
                        Icon(Icons.Filled.QueueMusic, "Antrean", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { val newPos = (controller?.currentPosition ?: 0L) - 10000L; controller?.seekTo(if (newPos < 0) 0L else newPos) }) {
                        Icon(Icons.Default.Replay10, "Mundur 10s", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { controller?.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, "Prev", tint = Color.White, modifier = Modifier.size(32.dp)) }
                    Box(modifier = Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        IconButton(onClick = {
                            val actuallyPlaying = controller?.isPlaying ?: isPlaying
                            if (actuallyPlaying) controller?.pause() else controller?.play()
                            isPlaying = !actuallyPlaying
                        }) {
                            Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play/Pause", tint = Color.Black, modifier = Modifier.size(40.dp))
                        }
                    }
                    IconButton(onClick = { controller?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(32.dp)) }
                    IconButton(onClick = { val newPos = (controller?.currentPosition ?: 0L) + 10000L; controller?.seekTo(if (newPos > duration) duration else newPos) }) {
                        Icon(Icons.Default.Forward10, "Maju 10s", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenLibrary, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))) {
                        Icon(Icons.Default.LibraryMusic, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pustaka", color = Color.White, fontSize = 11.sp)
                    }
                    Button(onClick = onOpenPlaylist, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))) {
                        Icon(Icons.Filled.QueueMusic, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Playlist", color = Color.White, fontSize = 11.sp)
                    }
                    Button(onClick = onOpenFavorites, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))) {
                        Icon(Icons.Default.Favorite, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Favorit", color = Color.White, fontSize = 11.sp)
                    }
                    Button(onClick = onOpenHistory, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))) {
                        Icon(Icons.Default.History, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Riwayat", color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }

        if (showEffectSheet) {
            ModalBottomSheet(onDismissRequest = { showEffectSheet = false }, containerColor = Color(0xFF282828)) {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState())) {
                    Text("Audio Effects", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(modifier = Modifier.height(20.dp))
                    Text("5-Band Equalizer", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        val bandLabels = listOf("60", "230", "910", "3.6k", "14k")
                        for (i in 0 until 5) {
                            VerticalEqSlider(
                                label = bandLabels[i],
                                value = eqBands[i],
                                onValueChange = { newValue ->
                                    eqBands = eqBands.toMutableList().also { it[i] = newValue }
                                    val gainDb = ((newValue - 0.5f) * 24).toInt().toShort()
                                    val args = Bundle().apply { putShort("band", i.toShort()); putShort("level", (gainDb * 100).toShort()) }
                                    val cmd = SessionCommand("SET_EQ_BAND", Bundle.EMPTY)
                                    controller?.sendCustomCommand(cmd, args)
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Bass Boost", color = Color.White, fontWeight = FontWeight.Medium)
                    Slider(value = bassLevel, onValueChange = { bassLevel = it; sendCommand("SET_BASS_LEVEL", "level", (it * 1000).toInt().toShort()) }, colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
                    Text("Virtualizer 3D", color = Color.White, fontWeight = FontWeight.Medium)
                    Slider(value = virtualizerLevel, onValueChange = { virtualizerLevel = it; sendCommand("SET_VIRTUALIZER_LEVEL", "level", (it * 1000).toInt().toShort()) }, colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
                    Text("Efek Gema (Echo)", color = Color.White, fontWeight = FontWeight.Medium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("Mati" to 0, "Kecil" to 1, "Sedang" to 2, "Aula" to 4).forEach { (name, index) ->
                            FilterChip(selected = reverbPreset == index, onClick = { reverbPreset = index; sendCommand("SET_REVERB_PRESET", "preset", index.toShort()) }, label = { Text(name, color = Color.White) })
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            val cmd = SessionCommand("RESET_EFFECTS", Bundle.EMPTY)
                            controller?.sendCustomCommand(cmd, Bundle.EMPTY)
                            eqBands = listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)
                            bassLevel = 0f
                            virtualizerLevel = 0f
                            reverbPreset = 0
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B6B))
                    ) { Text("Reset Semua Efek", color = Color.White) }
                    Spacer(modifier = Modifier.height(40.dp))
                }
            }
        }

        if (showQueueSheet) {
            QueueSheet(controller = controller, onDismiss = { showQueueSheet = false })
        }

        if (showLyricsEditor && currentMediaUri != null) {
            LyricsEditorDialog(
                mediaUri = currentMediaUri!!,
                title = currentTitle,
                artist = currentArtist,
                controller = controller,
                repository = repository,
                onDismiss = { showLyricsEditor = false },
                onSaved = {
                    showLyricsEditor = false
                    scope.launch {
                        val lyrics = repository.getLyrics(currentMediaUri!!)
                        lyricLines = if (lyrics != null) LrcParser.parse(lyrics.lrcText) else emptyList()
                    }
                }
            )
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
