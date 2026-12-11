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
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.media3.ui.AspectRatioFrameLayout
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

    // State global untuk Floating Mini-Player Bar di layar non-player
    var miniTitle by remember { mutableStateOf("") }
    var miniArtist by remember { mutableStateOf("") }
    var miniArtwork by remember { mutableStateOf<Uri?>(null) }
    var miniIsPlaying by remember { mutableStateOf(false) }
    var miniHasMedia by remember { mutableStateOf(false) }
    var miniProgress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({ controller = future.get() }, MoreExecutors.directExecutor())
        onDispose { controllerFuture?.let { MediaController.releaseFuture(it) } }
    }

    // Sinkronisasi state Mini-Player dengan MediaController
    DisposableEffect(controller) {
        val ctrl = controller
        fun syncMiniPlayer() {
            if (ctrl == null) return
            val item = ctrl.currentMediaItem
            if (item != null) {
                miniHasMedia = true
                miniTitle = item.mediaMetadata.title?.toString() ?: "Media Tanpa Judul"
                miniArtist = item.mediaMetadata.artist?.toString() ?: "AuraPlayer"
                miniArtwork = item.mediaMetadata.artworkUri
                miniIsPlaying = ctrl.isPlaying
                val dur = ctrl.duration.coerceAtLeast(1L)
                miniProgress = (ctrl.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
            } else {
                miniHasMedia = false
            }
        }

        syncMiniPlayer()

        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncMiniPlayer()
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                miniIsPlaying = isPlaying
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) = syncMiniPlayer()
        }
        ctrl?.addListener(listener)
        onDispose { ctrl?.removeListener(listener) }
    }

    // Perbarui garis progres Mini-Player saat layar selain player terbuka
    LaunchedEffect(currentScreen, miniIsPlaying, controller) {
        while (currentScreen != "player" && miniIsPlaying) {
            val ctrl = controller
            if (ctrl != null) {
                val dur = ctrl.duration.coerceAtLeast(1L)
                miniProgress = (ctrl.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
            }
            delay(500L)
        }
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

    Box(modifier = Modifier.fillMaxSize()) {
        // Transisi Layar Halus (AnimatedContent)
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                if (targetState == "player") {
                    (slideInHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeIn(tween(260)))
                        .togetherWith(slideOutHorizontally(animationSpec = tween(260)) { it / 3 } + fadeOut(tween(200)))
                } else {
                    (slideInHorizontally(animationSpec = tween(260)) { it / 3 } + fadeIn(tween(260)))
                        .togetherWith(slideOutHorizontally(animationSpec = tween(260)) { -it / 3 } + fadeOut(tween(200)))
                }
            },
            label = "screen_transition",
            modifier = Modifier.fillMaxSize()
        ) { screen ->
            when (screen) {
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

        // Persistent Floating Mini-Player Bar saat berada di luar layar Player
        AnimatedVisibility(
            visible = currentScreen != "player" && currentScreen != "settings" && miniHasMedia,
            enter = slideInVertically(animationSpec = tween(250)) { it } + fadeIn(tween(250)),
            exit = slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            FloatingMiniPlayerBar(
                title = miniTitle,
                artist = miniArtist,
                artworkUri = miniArtwork,
                isPlaying = miniIsPlaying,
                progress = miniProgress,
                onBarClick = { currentScreen = "player" },
                onPlayPauseClick = {
                    val ctrl = controller ?: return@FloatingMiniPlayerBar
                    if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
                },
                onNextClick = {
                    controller?.seekToNextMediaItem()
                }
            )
        }
    }
}

@Composable
private fun FloatingMiniPlayerBar(
    title: String,
    artist: String,
    artworkUri: Uri?,
    isPlaying: Boolean,
    progress: Float,
    onBarClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onNextClick: () -> Unit
) {
    val accentGreen = Color(0xFF1DB954)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1E1E1E))
            .border(1.dp, Color(0xFF323232), RoundedCornerShape(14.dp))
            .clickable(onClick = onBarClick)
    ) {
        // Garis progres tipis di bagian atas Mini-Player
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp),
            color = accentGreen,
            trackColor = Color(0xFF333333)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = artworkUri,
                contentDescription = "Mini Cover",
                placeholder = painterResource(id = R.drawable.default_cover),
                error = painterResource(id = R.drawable.default_cover),
                fallback = painterResource(id = R.drawable.default_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF282828))
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = artist,
                    color = Color.Gray,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedEqualizer(
                isPlaying = isPlaying,
                color = accentGreen,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            IconButton(
                onClick = onPlayPauseClick,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onNextClick,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Berikutnya",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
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

    var isAudioOnly by remember { mutableStateOf(false) }
    var isShuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var speedSliderValue by remember { mutableFloatStateOf(1.0f) }
    var bassLevel by remember { mutableFloatStateOf(0f) }
    var virtualizerLevel by remember { mutableFloatStateOf(0f) }
    var reverbPreset by remember { mutableIntStateOf(0) }
    var eqBands by remember { mutableStateOf(listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)) }
    val sleepTimerMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)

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

    LaunchedEffect(isFullscreen) {
        val window = activity?.window ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insetsController = window.insetsController
            if (isFullscreen) {
                insetsController?.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                insetsController?.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (isFullscreen) {
                (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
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
        var resizeModeState by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
        var aspectLabelToast by remember { mutableStateOf<String?>(null) }
        var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
        var bookmarkToast by remember { mutableStateOf<String?>(null) }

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
                            .background(Color(0xFF1DB954).copy(alpha = 0.15f))
                            .border(1.5.dp, Color(0xFF1DB954), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = Color(0xFF1DB954),
                            modifier = Modifier.size(44.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Mode Audio-Only Aktif",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Video diputar sebagai audio untuk menghemat baterai",
                        color = Color.Gray,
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
                        currentPosition = newPos
                        controller.seekTo(newPos)
                    }
                    lastInteractionTime = System.currentTimeMillis()
                    showControls = true
                },
                onSingleTap = {
                    if (isScreenLocked) {
                        showUnlockButton = !showUnlockButton
                    } else {
                        showControls = !showControls
                    }
                    lastInteractionTime = System.currentTimeMillis()
                },
                onDoubleTapLeft = {
                    val newPos = (controller.currentPosition - 10_000L).coerceAtLeast(0L)
                    controller.seekTo(newPos)
                    currentPosition = newPos
                    doubleTapFeedback = "⏪ -10 detik"
                },
                onDoubleTapRight = {
                    val dur = controller.duration.coerceAtLeast(0L)
                    val newPos = (controller.currentPosition + 10_000L).coerceAtMost(dur)
                    controller.seekTo(newPos)
                    currentPosition = newPos
                    doubleTapFeedback = "+10 detik ⏩"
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
                    Text(
                        text = "${formatTime(preview)} / ${formatTime(duration)}",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            aspectLabelToast?.let { label ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(label, color = Color(0xFF1DB954), fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
                        .background(Color(0xFF1DB954), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(msg, color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(20.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.78f),
                            contentColor = Color(0xFF1DB954)
                        ),
                        shape = RoundedCornerShape(24.dp)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = "Buka Kunci", modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Buka Kunci Layar", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            } else if (showControls) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            isFullscreen = false
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Keluar Fullscreen", tint = Color.White)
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
                                    .border(1.dp, Color(0xFF1DB954).copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Timer, null, tint = Color(0xFF1DB954), modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("${sleepTimerMinutes}m", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        IconButton(onClick = {
                            val uri = controller.currentMediaItem?.localConfiguration?.uri?.toString() ?: return@IconButton
                            val pos = controller.currentPosition
                            val title = controller.currentMediaItem?.mediaMetadata?.title?.toString() ?: "Bookmark"
                            scope.launch {
                                repository.addBookmark(uri, title, pos, "Bookmark di ${formatTime(pos)}")
                                bookmarkToast = "Bookmark tersimpan di ${formatTime(pos)}"
                            }
                        }) {
                            Icon(Icons.Default.BookmarkAdd, "Bookmark", tint = Color.White)
                        }

                        IconButton(onClick = { showQueueSheet = true }) {
                            Icon(Icons.Filled.QueueMusic, "Antrean", tint = Color.White)
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            IconButton(onClick = { enterPipMode() }) {
                                Icon(Icons.Default.PictureInPicture, "PiP", tint = Color.White)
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
                        FullscreenQuickPill(
                            icon = Icons.Default.Repeat,
                            label = when {
                                abRepeatEnabled && pointA != null && pointB != null ->
                                    "AB ${formatTime(pointA!!)}-${formatTime(pointB!!)}"
                                pointA != null -> "A: ${formatTime(pointA!!)} (Set B)"
                                else -> "A-B"
                            },
                            isActive = abRepeatEnabled || pointA != null,
                            onClick = {
                                val pos = controller.currentPosition
                                when {
                                    pointA == null -> pointA = pos
                                    pointB == null && pos > pointA!! -> {
                                        pointB = pos
                                        abRepeatEnabled = true
                                    }
                                    else -> {
                                        pointA = null
                                        pointB = null
                                        abRepeatEnabled = false
                                    }
                                }
                                lastInteractionTime = System.currentTimeMillis()
                            }
                        )

                        FullscreenQuickPill(
                            icon = Icons.Default.Speed,
                            label = "${playbackSpeed}x",
                            isActive = playbackSpeed != 1.0f,
                            onClick = {
                                speedSliderValue = playbackSpeed
                                showSpeedPanel = true
                                lastInteractionTime = System.currentTimeMillis()
                            }
                        )

                        FullscreenQuickPill(
                            icon = Icons.Default.Headphones,
                            label = if (isAudioOnly) "Audio-Only ON" else "Audio-Only",
                            isActive = isAudioOnly,
                            onClick = {
                                val nextAudioOnly = !isAudioOnly
                                isAudioOnly = nextAudioOnly
                                scope.launch { auraPrefs.setAudioOnlyMode(nextAudioOnly) }
                                lastInteractionTime = System.currentTimeMillis()
                            }
                        )

                        FullscreenQuickPill(
                            icon = Icons.Default.Subtitles,
                            label = "Subtitle/Lirik",
                            isActive = lyricLines.isNotEmpty(),
                            onClick = {
                                if (currentMediaUri != null) showLyricsEditor = true
                                lastInteractionTime = System.currentTimeMillis()
                            }
                        )

                        FullscreenQuickPill(
                            icon = Icons.Default.Equalizer,
                            label = "Efek Audio",
                            isActive = bassLevel > 0f || virtualizerLevel > 0f || reverbPreset > 0 || eqBands.any { it != 0.5f },
                            onClick = {
                                showEffectSheet = true
                                lastInteractionTime = System.currentTimeMillis()
                            }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                                currentPosition = newPos
                                controller.seekTo(newPos)
                                lastInteractionTime = System.currentTimeMillis()
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF1DB954),
                                activeTrackColor = Color(0xFF1DB954),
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
                            Icon(Icons.Default.Lock, "Kunci Layar", tint = Color.White, modifier = Modifier.size(24.dp))
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(onClick = {
                                val newPos = (controller.currentPosition - 10_000L).coerceAtLeast(0L)
                                controller.seekTo(newPos)
                                currentPosition = newPos
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(Icons.Default.Replay10, "Mundur 10d", tint = Color.White, modifier = Modifier.size(28.dp))
                            }

                            IconButton(onClick = {
                                controller.seekToPreviousMediaItem()
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(Icons.Default.SkipPrevious, "Sebelumnya", tint = Color.White, modifier = Modifier.size(30.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1DB954)),
                                contentAlignment = Alignment.Center
                            ) {
                                IconButton(onClick = {
                                    if (controller.isPlaying) controller.pause() else controller.play()
                                    lastInteractionTime = System.currentTimeMillis()
                                }) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Play/Pause",
                                        tint = Color.Black,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            IconButton(onClick = {
                                controller.seekToNextMediaItem()
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(Icons.Default.SkipNext, "Berikutnya", tint = Color.White, modifier = Modifier.size(30.dp))
                            }

                            IconButton(onClick = {
                                val dur = controller.duration.coerceAtLeast(0L)
                                val newPos = (controller.currentPosition + 10_000L).coerceAtMost(dur)
                                controller.seekTo(newPos)
                                currentPosition = newPos
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(Icons.Default.Forward10, "Maju 10d", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                resizeModeState = when (resizeModeState) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> {
                                        aspectLabelToast = "Rasio: Zoom (Potong Tepi)"
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    }
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> {
                                        aspectLabelToast = "Rasio: Stretch (Penuh)"
                                        AspectRatioFrameLayout.RESIZE_MODE_FILL
                                    }
                                    else -> {
                                        aspectLabelToast = "Rasio: Fit (Asli)"
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                }
                                lastInteractionTime = System.currentTimeMillis()
                            }) {
                                Icon(Icons.Default.AspectRatio, "Rasio Layar", tint = Color.White, modifier = Modifier.size(24.dp))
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
                                Icon(Icons.Default.ScreenRotation, "Putar Layar", tint = Color.White, modifier = Modifier.size(24.dp))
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
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .clickable { },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A1A)),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Kecepatan Putar: ${String.format("%.2f", playbackSpeed)}x",
                                color = Color.White,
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

                            Spacer(modifier = Modifier.height(10.dp))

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
                            if (!isAudioOnly) {
                                AndroidView(
                                    factory = { ctx ->
                                        PlayerView(ctx).apply {
                                            player = controller
                                            useController = false
                                            keepScreenOn = true
                                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    update = { view -> view.player = controller; view.keepScreenOn = true }
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Default.Headphones, null, tint = Color(0xFF1DB954), modifier = Modifier.size(56.dp))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("Mode Audio-Only Aktif", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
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

@Composable
private fun FullscreenQuickPill(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (isActive) Color(0xFF1DB954) else Color.Black.copy(alpha = 0.62f))
            .border(
                width = 1.dp,
                color = if (isActive) Color(0xFF1DB954) else Color.White.copy(alpha = 0.25f),
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isActive) Color.Black else Color.White,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = if (isActive) Color.Black else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format("%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}
