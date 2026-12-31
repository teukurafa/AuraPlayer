package com.aura.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    onOpenBookmarks: () -> Unit,
    onOpenKaraoke: ((List<KaraokeLyricLine>) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auraPrefs = remember { AuraPrefs(context) }

    val themePack = LocalAuraThemePack.current
    val bgColor = MaterialTheme.colorScheme.background
    val onBgColor = MaterialTheme.colorScheme.onBackground
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val borderSubtle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    val displayFont = themePack.fonts.display
    val brandFont = themePack.fonts.brand ?: displayFont
    val bodyFont = themePack.fonts.body
    val monoFont = themePack.fonts.mono ?: bodyFont

    var currentTitle by remember { mutableStateOf(context.getString(R.string.player_tap_library)) }
    var currentArtist by remember { mutableStateOf(context.getString(R.string.app_name)) }
    var currentArtwork by remember { mutableStateOf<Uri?>(null) }
    var currentMediaUri by remember { mutableStateOf<String?>(null) }
    var currentFilePath by remember { mutableStateOf<String?>(null) }
    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isVideo by remember { mutableStateOf(false) }
    var hasMedia by remember { mutableStateOf(false) }

    var isAudioOnly by remember { mutableStateOf(false) }
    var isShuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var hasActiveDsp by remember { mutableStateOf(false) }
    val sleepTimerMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)

    // State Konfigurasi Visualizer Pro
    var visStyle by remember { mutableIntStateOf(0) }
    var visPlacement by remember { mutableIntStateOf(0) }
    var visIntensity by remember { mutableFloatStateOf(0.72f) }
    var visSensitivity by remember { mutableFloatStateOf(1.25f) }
    var visTheme by remember { mutableIntStateOf(0) }
    var showVisualizerSettings by remember { mutableStateOf(false) }
    var showFullscreenVisualizer by remember { mutableStateOf(false) }

    // State True Crossfade (Fade-In / Fade-Out / Kurva Halus)
    var fadeInSeconds by remember { mutableIntStateOf(0) }
    var fadeOutSeconds by remember { mutableIntStateOf(0) }
    var fadeSmoothCurve by remember { mutableStateOf(true) }
    var showCrossfadeSheet by remember { mutableStateOf(false) }

    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showDrivingMode by remember { mutableStateOf(false) }
    var showEffectSheet by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showRingtoneMaker by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }

    // State Lirik Otomatis (.lrc / Embedded / .txt / DB) & Sync Offset
    var lyricLines by remember { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricSourceLabel by remember { mutableStateOf<String?>(null) }
    var lyricsOffsetMs by remember { mutableLongStateOf(0L) }

    // State Subtitle Eksternal (.srt / .vtt) & Sync Offset
    var subtitleCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var subtitleSourceLabel by remember { mutableStateOf<String?>(null) }
    var subtitleOffsetMs by remember { mutableLongStateOf(0L) }

    var isFullscreen by remember { mutableStateOf(false) }
    var isInPipMode by remember { mutableStateOf(false) }
    var pointA by remember { mutableStateOf<Long?>(null) }
    var pointB by remember { mutableStateOf<Long?>(null) }
    var abRepeatEnabled by remember { mutableStateOf(false) }

    val repository = remember { PlaylistRepository(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val actionsScrollState = rememberScrollState()
    LaunchedEffect(isVideo) {
        if (!isVideo && actionsScrollState.value > actionsScrollState.maxValue) {
            actionsScrollState.animateScrollTo(actionsScrollState.maxValue)
        }
    }

    fun applyFadeConfig(newIn: Int, newOut: Int, newSmooth: Boolean) {
        val safeIn = newIn.coerceIn(0, 12)
        val safeOut = newOut.coerceIn(0, 12)
        fadeInSeconds = safeIn
        fadeOutSeconds = safeOut
        fadeSmoothCurve = newSmooth

        val args = Bundle().apply {
            putInt("fade_in_seconds", safeIn)
            putInt("fade_out_seconds", safeOut)
            putBoolean("smooth_curve", newSmooth)
        }
        controller?.sendCustomCommand(SessionCommand("SET_FADE_CONFIG", Bundle.EMPTY), args)
        scope.launch {
            auraPrefs.setFadeConfig(safeIn, safeOut, newSmooth)
        }
    }

    fun applySleepTimer(minutes: Int, label: String) {
        val args = Bundle().apply { putInt("minutes", minutes) }
        controller?.sendCustomCommand(SessionCommand("SET_SLEEP_TIMER", Bundle.EMPTY), args)
        scope.launch {
            auraPrefs.setSleepTimerMinutes(minutes)
            snackbarHostState.showSnackbar(
                if (minutes != 0) {
                    context.getString(R.string.sleep_set_msg, label)
                } else {
                    context.getString(R.string.sleep_off_msg)
                }
            )
        }
    }

    DisposableEffect(activity) {
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            isInPipMode = activity.isInPictureInPictureMode
            val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
                isInPipMode = info.isInPictureInPictureMode
            }
            activity.addOnPictureInPictureModeChangedListener(listener)
            onDispose {
                activity.removeOnPictureInPictureModeChangedListener(listener)
            }
        } else {
            onDispose { }
        }
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { pickedUri: Uri? ->
        val mediaUri = currentMediaUri
        if (pickedUri != null && !mediaUri.isNullOrBlank()) {
            scope.launch {
                val loaded = ExternalSubtitleLoader.loadSubtitleFromUri(
                    context = context,
                    mediaUri = mediaUri,
                    subtitleUri = pickedUri
                )
                if (loaded != null) {
                    subtitleCues = loaded.cues
                    subtitleSourceLabel = loaded.sourceLabel
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.player_subtitle_loaded, loaded.cues.size)
                    )
                } else {
                    snackbarHostState.showSnackbar(context.getString(R.string.player_subtitle_invalid))
                }
            }
        }
    }

    // Mesin Spektrum Audio Real-Time
    val visualizerMagnitudes by rememberAudioVisualizerState(
        controller = controller,
        isPlaying = isPlaying,
        sensitivity = visSensitivity,
        barCount = 48
    )

    suspend fun refreshDspBadge() {
        val snapshot = auraPrefs.getSnapshot()
        hasActiveDsp = snapshot.dspEnabled && (
            snapshot.subBassBoost > 0.01f ||
            snapshot.reverbMix > 0.01f ||
            kotlin.math.abs(snapshot.stereoWidth - 1.0f) > 0.02f ||
            kotlin.math.abs(snapshot.preampDb) > 0.1f ||
            snapshot.eq31BandsDb.any { kotlin.math.abs(it) > 0.1f }
        )
    }

    suspend fun reloadLyricsAuto(forceExternal: Boolean = false) {
        val uri = currentMediaUri
        if (uri.isNullOrBlank()) {
            lyricLines = emptyList()
            lyricSourceLabel = null
            lyricsOffsetMs = 0L
            return
        }
        lyricsOffsetMs = LocalLyricsAutoLoader.getLyricsOffsetMs(context, uri)
        val loaded = if (forceExternal) {
            LocalLyricsAutoLoader.forceScanExternalLrc(
                context = context,
                mediaUri = uri,
                filePath = currentFilePath,
                title = currentTitle,
                artist = currentArtist,
                repository = repository
            )
        } else {
            LocalLyricsAutoLoader.loadBestLyrics(
                context = context,
                mediaUri = uri,
                filePath = currentFilePath,
                title = currentTitle,
                artist = currentArtist,
                repository = repository
            )
        }
        if (loaded != null) {
            lyricLines = loaded.lines
            lyricSourceLabel = loaded.sourceLabel
        } else {
            lyricLines = emptyList()
            lyricSourceLabel = null
        }
    }

    suspend fun reloadSubtitleAuto() {
        val uri = currentMediaUri
        if (uri.isNullOrBlank() || !isVideo) {
            subtitleCues = emptyList()
            subtitleSourceLabel = null
            subtitleOffsetMs = 0L
            return
        }
        subtitleOffsetMs = ExternalSubtitleLoader.getSubtitleOffsetMs(context, uri)
        val loaded = ExternalSubtitleLoader.loadSubtitleForVideo(
            context = context,
            mediaUri = uri,
            rawFilePath = currentFilePath,
            videoTitle = currentTitle
        )
        if (loaded != null) {
            subtitleCues = loaded.cues
            subtitleSourceLabel = loaded.sourceLabel
        } else {
            subtitleCues = emptyList()
            subtitleSourceLabel = null
        }
    }

    LaunchedEffect(Unit) {
        val snapshot = auraPrefs.getSnapshot()
        playbackSpeed = snapshot.playbackSpeed
        isAudioOnly = snapshot.audioOnlyMode
        isShuffleOn = snapshot.shuffleEnabled
        repeatMode = snapshot.repeatMode
        visStyle = snapshot.visStyle
        visPlacement = snapshot.visPlacement
        visIntensity = snapshot.visIntensity
        visSensitivity = snapshot.visSensitivity
        visTheme = snapshot.visTheme
        fadeInSeconds = snapshot.fadeInSeconds
        fadeOutSeconds = snapshot.fadeOutSeconds
        fadeSmoothCurve = snapshot.fadeSmoothCurve
        refreshDspBadge()
    }

    val effectiveCoverModel: Any? = coverBitmap ?: currentArtwork
    val coverState = when {
        !hasMedia -> PlayerCoverState.EMPTY
        isVideo -> PlayerCoverState.VIDEO
        effectiveCoverModel != null -> PlayerCoverState.AUDIO_WITH_COVER
        else -> PlayerCoverState.AUDIO_NO_COVER
    }

    val syncedPositionMs = (currentPosition + lyricsOffsetMs).coerceAtLeast(0L)
    val currentLyricIndex = lyricLines.indexOfLast { it.timestampMs <= syncedPositionMs }
    val currentLyric = lyricLines.getOrNull(currentLyricIndex)
    val nextLyric = lyricLines.getOrNull(currentLyricIndex + 1)

    val syncedSubtitlePosMs = (currentPosition + subtitleOffsetMs).coerceAtLeast(0L)
    val activeSubtitleCue = subtitleCues.firstOrNull { cue ->
        syncedSubtitlePosMs in cue.startMs..cue.endMs
    }

    fun syncStateFromController(ctrl: MediaController?) {
        if (ctrl == null) return
        isPlaying = ctrl.isPlaying
        currentPosition = ctrl.currentPosition
        duration = ctrl.duration.coerceAtLeast(0L)
        isShuffleOn = ctrl.shuffleModeEnabled
        repeatMode = ctrl.repeatMode
        playbackSpeed = ctrl.playbackParameters.speed

        val item = ctrl.currentMediaItem
        if (item != null) {
            hasMedia = true
            val meta = item.mediaMetadata
            currentTitle = meta.title?.toString() ?: context.getString(R.string.player_untitled_media)
            currentArtist = meta.artist?.toString() ?: context.getString(R.string.player_unknown_artist)
            currentArtwork = meta.artworkUri
            val uriObj = item.localConfiguration?.uri
            currentMediaUri = uriObj?.toString()
            currentFilePath = uriObj?.path ?: item.requestMetadata.mediaUri?.path
        } else {
            hasMedia = false
            currentTitle = context.getString(R.string.player_tap_library)
            currentArtist = context.getString(R.string.app_name)
            currentArtwork = null
            currentMediaUri = null
            currentFilePath = null
            coverBitmap = null
        }
        isVideo = ctrl.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
    }

    LaunchedEffect(controller) {
        if (controller != null) syncStateFromController(controller)
    }

    LaunchedEffect(currentMediaUri, currentFilePath, currentTitle, currentArtwork, hasMedia) {
        coverBitmap = if (hasMedia) {
            TagEditor.loadCoverBitmapForPlayer(
                context = context,
                mediaUri = currentMediaUri,
                rawFilePath = currentFilePath,
                title = currentTitle
            )
        } else {
            null
        }
    }

    LaunchedEffect(currentMediaUri, currentFilePath, currentTitle, currentArtist) {
        reloadLyricsAuto(forceExternal = false)
    }

    LaunchedEffect(currentMediaUri, currentFilePath, currentTitle, isVideo) {
        reloadSubtitleAuto()
    }

    LaunchedEffect(isFullscreen, showFullscreenVisualizer) {
        val window = activity?.window ?: return@LaunchedEffect
        val hideBars = isFullscreen || showFullscreenVisualizer
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insetsController = window.insetsController
            if (hideBars) {
                insetsController?.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                insetsController?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hideBars) {
                (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    BackHandler(enabled = isFullscreen || showFullscreenVisualizer) {
        if (showFullscreenVisualizer) {
            showFullscreenVisualizer = false
        } else {
            isFullscreen = false
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    fun enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity == null) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.player_pip_android_version))
            }
            return
        }
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.player_pip_unsupported))
            }
            return
        }
        if (!isVideo || isAudioOnly) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.player_pip_video_only))
            }
            return
        }
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            val success = activity.enterPictureInPictureMode(params)
            if (!success) {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.player_pip_failed_now))
                }
            }
        } catch (e: Exception) {
            scope.launch {
                val errDetail = e.message ?: context.getString(R.string.player_internal_error)
                snackbarHostState.showSnackbar(context.getString(R.string.player_pip_error, errDetail))
            }
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onShuffleModeEnabledChanged(enabled: Boolean) { isShuffleOn = enabled }
            override fun onRepeatModeChanged(mode: Int) { repeatMode = mode }
            override fun onPlaybackParametersChanged(params: PlaybackParameters) { playbackSpeed = params.speed }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) { syncStateFromController(controller) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncStateFromController(controller)
            }
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                syncStateFromController(controller)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) syncStateFromController(controller)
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
            delay(200L)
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
            if (pointB!! > pointA!! && pos >= pointB!!) controller?.seekTo(pointA!!)
            delay(100L)
        }
    }

    when {
        isInPipMode && isVideo && controller != null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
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
                    update = { view ->
                        view.player = controller
                        view.keepScreenOn = true
                    }
                )
            }
        }

        showFullscreenVisualizer -> {
            FullscreenVisualizerStage(
                title = currentTitle,
                artist = currentArtist,
                artworkUri = currentArtwork,
                isPlaying = isPlaying,
                magnitudes = visualizerMagnitudes,
                visStyle = visStyle,
                visTheme = visTheme,
                visSensitivity = visSensitivity,
                onPlayPause = {
                    if (controller?.isPlaying == true) controller.pause() else controller?.play()
                },
                onPrev = { controller?.seekToPreviousMediaItem() },
                onNext = { controller?.seekToNextMediaItem() },
                onOpenSettings = { showVisualizerSettings = true },
                onClose = { showFullscreenVisualizer = false }
            )
        }

        isFullscreen && isVideo && controller != null -> {
            FullscreenVideoPlayer(
                controller = controller,
                activity = activity,
                auraPrefs = auraPrefs,
                repository = repository,
                currentTitle = currentTitle,
                currentMediaUri = currentMediaUri,
                currentLyric = currentLyric,
                hasLyrics = lyricLines.isNotEmpty(),
                isPlaying = isPlaying,
                currentPosition = currentPosition,
                duration = duration,
                isAudioOnly = isAudioOnly,
                playbackSpeed = playbackSpeed,
                sleepTimerMinutes = sleepTimerMinutes,
                pointA = pointA,
                pointB = pointB,
                abRepeatEnabled = abRepeatEnabled,
                hasActiveEffects = hasActiveDsp,
                onPositionChange = { currentPosition = it },
                onToggleAudioOnly = { next ->
                    isAudioOnly = next
                    scope.launch { auraPrefs.setAudioOnlyMode(next) }
                },
                onSpeedChange = { playbackSpeed = it },
                onAbRepeatUpdate = { a, b, enabled ->
                    pointA = a
                    pointB = b
                    abRepeatEnabled = enabled
                },
                onOpenLyrics = { showLyricsEditor = true },
                onOpenEffects = { showEffectSheet = true },
                onOpenQueue = { showQueueSheet = true },
                onEnterPip = { enterPipMode() },
                onExitFullscreen = {
                    isFullscreen = false
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            )
        }

        else -> {
            val palette = VisualizerCatalog.getPalette(visTheme)
            val showCoverVisualizer = visStyle != 5 && (visPlacement == 0 || visPlacement == 1)
            val showWaveformSeekbar = visStyle != 5 && (visPlacement == 0 || visPlacement == 2)
            val isCrossfadeActive = fadeInSeconds > 0 || fadeOutSeconds > 0
            val crossfadeBadgeText = stringResource(
                R.string.crossfade_seconds_short,
                maxOf(fadeInSeconds, fadeOutSeconds)
            )
            val isSleepTimerActive = sleepTimerMinutes != 0
            val sleepBadgeText = when {
                sleepTimerMinutes == -1 -> "1"
                sleepTimerMinutes > 0 -> "${sleepTimerMinutes}m"
                else -> ""
            }
            val useGlassDock = themePack.shapes.navBarStyle == NavBarStyle.FLOATING_GLASS_DOCK

            AuraThemedBackground(
                scrimAlpha = if (themePack.isExternal) 0.30f else 0f
            ) {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .height(64.dp)
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                color = onBgColor,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = brandFont,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 10.dp)
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.End
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .horizontalScroll(actionsScrollState),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { showVisualizerSettings = true }) {
                                            AuraThemeIcon(
                                                key = "visualizer",
                                                fallback = Icons.Default.GraphicEq,
                                                contentDescription = stringResource(R.string.player_cd_visualizer),
                                                tint = if (visStyle != 5) palette.primary else mutedColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        Box(contentAlignment = Alignment.Center) {
                                            IconButton(onClick = { showCrossfadeSheet = true }) {
                                                AuraThemeIcon(
                                                    key = "crossfade",
                                                    fallback = Icons.Default.SwapHoriz,
                                                    contentDescription = stringResource(R.string.crossfade_title),
                                                    tint = if (isCrossfadeActive) primaryColor else mutedColor,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            if (isCrossfadeActive) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(top = 6.dp, end = 4.dp)
                                                        .background(primaryColor, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 3.dp, vertical = 0.5.dp)
                                                ) {
                                                    Text(
                                                        text = crossfadeBadgeText,
                                                        color = onPrimaryColor,
                                                        fontSize = 7.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        lineHeight = 8.sp
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(onClick = { showEffectSheet = true }) {
                                            AuraThemeIcon(
                                                key = AuraIconKeys.EQUALIZER,
                                                fallback = Icons.Default.Equalizer,
                                                contentDescription = stringResource(R.string.player_cd_dsp),
                                                tint = if (hasActiveDsp) primaryColor else onBgColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        IconButton(onClick = onOpenSettings) {
                                            AuraThemeIcon(
                                                key = AuraIconKeys.SETTINGS,
                                                fallback = Icons.Default.Settings,
                                                contentDescription = stringResource(R.string.action_settings),
                                                tint = onBgColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        IconButton(onClick = {
                                            val nextShuffle = !isShuffleOn
                                            isShuffleOn = nextShuffle
                                            controller?.shuffleModeEnabled = nextShuffle
                                            scope.launch { auraPrefs.setShuffleEnabled(nextShuffle) }
                                        }) {
                                            AuraThemeIcon(
                                                key = if (isShuffleOn) AuraIconKeys.SHUFFLE_ON else AuraIconKeys.SHUFFLE,
                                                fallback = Icons.Default.Shuffle,
                                                contentDescription = stringResource(R.string.player_cd_shuffle),
                                                tint = if (isShuffleOn) primaryColor else mutedColor,
                                                modifier = Modifier.size(22.dp)
                                            )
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
                                            AuraThemeIcon(
                                                key = when (repeatMode) {
                                                    Player.REPEAT_MODE_ONE -> AuraIconKeys.REPEAT_ONE
                                                    Player.REPEAT_MODE_ALL -> AuraIconKeys.REPEAT_ALL
                                                    else -> AuraIconKeys.REPEAT
                                                },
                                                fallback = if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                                contentDescription = stringResource(R.string.player_cd_repeat),
                                                tint = if (repeatMode != Player.REPEAT_MODE_OFF) primaryColor else mutedColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        IconButton(onClick = { if (currentMediaUri != null) showLyricsEditor = true }) {
                                            AuraThemeIcon(
                                                key = AuraIconKeys.LYRICS,
                                                fallback = Icons.Default.Subtitles,
                                                contentDescription = stringResource(R.string.action_lyrics),
                                                tint = if (lyricLines.isNotEmpty()) primaryColor else onBgColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        Box(contentAlignment = Alignment.Center) {
                                            IconButton(onClick = { showSleepTimerSheet = true }) {
                                                AuraThemeIcon(
                                                    key = AuraIconKeys.SLEEP_TIMER,
                                                    fallback = Icons.Default.Bedtime,
                                                    contentDescription = stringResource(R.string.settings_sleep_timer),
                                                    tint = if (isSleepTimerActive) primaryColor else mutedColor,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            if (isSleepTimerActive) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(top = 6.dp, end = 4.dp)
                                                        .background(primaryColor, RoundedCornerShape(4.dp))
                                                        .padding(horizontal = 3.dp, vertical = 0.5.dp)
                                                ) {
                                                    Text(
                                                        text = sleepBadgeText,
                                                        color = onPrimaryColor,
                                                        fontSize = 7.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        lineHeight = 8.sp
                                                    )
                                                }
                                            }
                                        }

                                        IconButton(onClick = { showDrivingMode = true }) {
                                            AuraThemeIcon(
                                                key = "driving",
                                                fallback = Icons.Default.DirectionsCar,
                                                contentDescription = stringResource(R.string.driving_title),
                                                tint = if (showDrivingMode) primaryColor else mutedColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }

                                        AnimatedVisibility(
                                            visible = hasMedia && !isVideo && currentMediaUri != null,
                                            enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                                            exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
                                        ) {
                                            IconButton(onClick = { showRingtoneMaker = true }) {
                                                AuraThemeIcon(
                                                    key = "ringtone",
                                                    fallback = Icons.Default.ContentCut,
                                                    contentDescription = stringResource(R.string.ringtone_menu_title),
                                                    tint = onBgColor,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        AnimatedVisibility(
                                            visible = hasMedia && !isVideo && currentMediaUri != null && onOpenKaraoke != null,
                                            enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                                            exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
                                        ) {
                                            IconButton(onClick = {
                                                val mappedLyrics = lyricLines.map { KaraokeLyricLine(it.timestampMs, it.text) }
                                                onOpenKaraoke?.invoke(mappedLyrics)
                                            }) {
                                                AuraThemeIcon(
                                                    key = "karaoke",
                                                    fallback = Icons.Default.Mic,
                                                    contentDescription = "Mode Karaoke",
                                                    tint = primaryColor,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        AnimatedVisibility(
                                            visible = isVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
                                            enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                                            exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut()
                                        ) {
                                            IconButton(onClick = { enterPipMode() }) {
                                                AuraThemeIcon(
                                                    key = "pip",
                                                    fallback = Icons.Default.PictureInPicture,
                                                    contentDescription = stringResource(R.string.player_cd_pip),
                                                    tint = onBgColor,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Fading edge hanya dipakai saat latar solid (agar tidak muncul kotak hitam di atas background aurora)
                                    if (!themePack.isExternal && actionsScrollState.canScrollBackward) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.CenterStart)
                                                .width(18.dp)
                                                .height(48.dp)
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(bgColor, Color.Transparent)
                                                    )
                                                )
                                        )
                                    }
                                    if (!themePack.isExternal && actionsScrollState.canScrollForward) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.CenterEnd)
                                                .width(18.dp)
                                                .height(48.dp)
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color.Transparent, bgColor)
                                                    )
                                                )
                                        )
                                    }
                                }

                                val canScrollAny = actionsScrollState.canScrollBackward || actionsScrollState.canScrollForward
                                if (canScrollAny) {
                                    val maxScroll = actionsScrollState.maxValue.coerceAtLeast(1)
                                    val scrollFraction = (actionsScrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .padding(end = 12.dp, bottom = 2.dp)
                                            .width(36.dp)
                                            .height(2.dp)
                                            .clip(CircleShape)
                                            .background(onBgColor.copy(alpha = 0.14f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = (18.dp * scrollFraction))
                                                .width(18.dp)
                                                .height(2.dp)
                                                .clip(CircleShape)
                                                .background(primaryColor.copy(alpha = 0.65f))
                                        )
                                    }
                                }
                            }
                        }
                    },
                    containerColor = Color.Transparent
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        // Bingkai Album Art kaca transparan dengan efek border cahaya saat tema eksternal aktif
                        AuraGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth(0.88f)
                                .aspectRatio(1f),
                            borderHighlight = themePack.isExternal,
                            content = {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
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
                                                    Icon(Icons.Default.Headphones, null, tint = primaryColor, modifier = Modifier.size(56.dp))
                                                    Spacer(modifier = Modifier.height(8.dp))
                                                    Text(
                                                        stringResource(R.string.player_audio_only_active),
                                                        color = onSurfaceColor,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontFamily = bodyFont
                                                    )
                                                }
                                            }

                                            if (!isAudioOnly && activeSubtitleCue != null) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomCenter)
                                                        .padding(bottom = 44.dp, start = 12.dp, end = 12.dp)
                                                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = activeSubtitleCue.text,
                                                        color = Color.White,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        fontFamily = bodyFont,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }

                                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                                                IconButton(
                                                    onClick = {
                                                        isFullscreen = true
                                                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                    },
                                                    modifier = Modifier.padding(8.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Fullscreen,
                                                        stringResource(R.string.vis_fullscreen),
                                                        tint = Color.White,
                                                        modifier = Modifier.size(32.dp)
                                                    )
                                                }
                                            }
                                        }
                                        PlayerCoverState.AUDIO_WITH_COVER -> {
                                            AsyncImage(
                                                model = effectiveCoverModel,
                                                contentDescription = stringResource(R.string.player_cd_cover),
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop,
                                                placeholder = painterResource(id = R.drawable.default_cover),
                                                error = painterResource(id = R.drawable.default_cover),
                                                fallback = painterResource(id = R.drawable.default_cover)
                                            )
                                        }
                                        else -> {
                                            Image(
                                                painter = painterResource(id = R.drawable.default_cover),
                                                contentDescription = stringResource(R.string.player_cd_default_cover),
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                    }

                                    if (showCoverVisualizer && (coverState != PlayerCoverState.VIDEO || isAudioOnly)) {
                                        AuraVisualizerCanvas(
                                            magnitudes = visualizerMagnitudes,
                                            style = visStyle,
                                            themeIndex = visTheme,
                                            intensity = visIntensity,
                                            isOverlay = true,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    if (coverState != PlayerCoverState.VIDEO || isAudioOnly) {
                                        IconButton(
                                            onClick = { showFullscreenVisualizer = true },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.52f))
                                        ) {
                                            Icon(
                                                Icons.Default.OpenInFull,
                                                contentDescription = stringResource(R.string.player_cd_vis_stage),
                                                tint = palette.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    if (currentLyric != null && coverState != PlayerCoverState.VIDEO) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                lyricSourceLabel?.let { src ->
                                                    Text(
                                                        text = if (lyricsOffsetMs != 0L) "$src • ${String.format("%+d ms", lyricsOffsetMs)}" else src,
                                                        color = Color.White.copy(alpha = 0.55f),
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        fontFamily = bodyFont,
                                                        modifier = Modifier.padding(bottom = 3.dp)
                                                    )
                                                }
                                                Text(
                                                    text = currentLyric.text,
                                                    color = palette.primary,
                                                    fontSize = 17.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = displayFont,
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                if (nextLyric != null) {
                                                    Spacer(modifier = Modifier.height(4.dp))
                                                    Text(
                                                        text = nextLyric.text,
                                                        color = Color.White.copy(alpha = 0.65f),
                                                        fontSize = 13.sp,
                                                        fontFamily = bodyFont,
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
                            }
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                currentTitle,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = displayFont,
                                color = onBgColor,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                currentArtist,
                                fontSize = 14.sp,
                                fontFamily = bodyFont,
                                color = mutedColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.player_speed_label, playbackSpeed.toString()),
                                    fontSize = 12.sp,
                                    fontFamily = monoFont,
                                    color = primaryColor,
                                    modifier = Modifier.clickable {
                                        val nextSpeed = when (playbackSpeed) {
                                            1f -> 1.25f; 1.25f -> 1.5f; 1.5f -> 2f; 2f -> 0.5f; else -> 1f
                                        }
                                        playbackSpeed = nextSpeed
                                        controller?.setPlaybackSpeed(nextSpeed)
                                        scope.launch { auraPrefs.setPlaybackSpeed(nextSpeed) }
                                    }
                                )

                                if (lyricLines.isNotEmpty() && currentMediaUri != null) {
                                    Text(
                                        text = stringResource(
                                            R.string.player_lyrics_sync,
                                            String.format("%+d", lyricsOffsetMs)
                                        ),
                                        fontSize = 12.sp,
                                        fontFamily = monoFont,
                                        color = primaryColor,
                                        modifier = Modifier.clickable {
                                            val nextOffset = when (lyricsOffsetMs) {
                                                0L -> 500L
                                                500L -> 1000L
                                                1000L -> -500L
                                                -500L -> -1000L
                                                else -> 0L
                                            }
                                            lyricsOffsetMs = nextOffset
                                            LocalLyricsAutoLoader.saveLyricsOffsetMs(context, currentMediaUri!!, nextOffset)
                                        }
                                    )
                                }

                                if (isVideo && subtitleCues.isNotEmpty() && currentMediaUri != null) {
                                    Text(
                                        text = stringResource(
                                            R.string.player_subtitle_sync,
                                            String.format("%+d", subtitleOffsetMs)
                                        ),
                                        fontSize = 12.sp,
                                        fontFamily = monoFont,
                                        color = primaryColor,
                                        modifier = Modifier.clickable {
                                            val nextOffset = when (subtitleOffsetMs) {
                                                0L -> 500L
                                                500L -> 1000L
                                                1000L -> -500L
                                                -500L -> -1000L
                                                else -> 0L
                                            }
                                            subtitleOffsetMs = nextOffset
                                            ExternalSubtitleLoader.saveSubtitleOffsetMs(context, currentMediaUri!!, nextOffset)
                                        }
                                    )
                                }
                            }
                        }

                        if (isVideo) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = isAudioOnly,
                                    onClick = {
                                        val nextAudioOnly = !isAudioOnly
                                        isAudioOnly = nextAudioOnly
                                        scope.launch { auraPrefs.setAudioOnlyMode(nextAudioOnly) }
                                    },
                                    label = {
                                        Text(
                                            if (isAudioOnly) stringResource(R.string.player_audio_only_active_short)
                                            else stringResource(R.string.player_audio_only),
                                            color = if (isAudioOnly) onPrimaryColor else onSurfaceColor,
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Headphones,
                                            null,
                                            tint = if (isAudioOnly) onPrimaryColor else mutedColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceColor.copy(alpha = themePack.colors.surfaceAlpha)
                                    )
                                )

                                FilterChip(
                                    selected = subtitleCues.isNotEmpty(),
                                    onClick = { subtitlePickerLauncher.launch("*/*") },
                                    label = {
                                        Text(
                                            text = if (subtitleCues.isNotEmpty()) {
                                                stringResource(
                                                    R.string.player_sub_active,
                                                    subtitleSourceLabel ?: stringResource(R.string.player_active_label),
                                                    String.format("%+d", subtitleOffsetMs)
                                                )
                                            } else {
                                                stringResource(R.string.player_select_subtitle)
                                            },
                                            color = if (subtitleCues.isNotEmpty()) onPrimaryColor else onSurfaceColor,
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Subtitles,
                                            null,
                                            tint = if (subtitleCues.isNotEmpty()) onPrimaryColor else mutedColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceColor.copy(alpha = themePack.colors.surfaceAlpha)
                                    )
                                )
                            }
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            val progressFraction = if (duration > 0) currentPosition.toFloat() / duration else 0f
                            if (showWaveformSeekbar) {
                                PowerampWaveformSeekbar(
                                    progress = progressFraction,
                                    magnitudes = visualizerMagnitudes,
                                    themeIndex = visTheme,
                                    onSeek = { fraction ->
                                        val newPos = (fraction * duration).toLong()
                                        controller?.seekTo(newPos)
                                        currentPosition = newPos
                                    }
                                )
                            } else {
                                Slider(
                                    value = progressFraction,
                                    onValueChange = {
                                        val newPos = (it * duration).toLong()
                                        controller?.seekTo(newPos)
                                        currentPosition = newPos
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = primaryColor,
                                        activeTrackColor = primaryColor
                                    )
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatTime(currentPosition), color = mutedColor, fontSize = 12.sp, fontFamily = monoFont)
                                Text(formatTime(duration), color = mutedColor, fontSize = 12.sp, fontFamily = monoFont)
                            }
                        }

                        // Baris A-B Repeat / Bookmark / Queue dibungkus kapsul kaca saat tema eksternal aktif
                        val abRowContent: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = if (themePack.isExternal) 10.dp else 0.dp, vertical = if (themePack.isExternal) 4.dp else 0.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = pointA != null,
                                    onClick = {
                                        pointA = controller?.currentPosition
                                        if (pointB != null && pointB!! <= pointA!!) pointB = null
                                    },
                                    label = {
                                        Text(
                                            "A: ${pointA?.let { formatTime(it) } ?: "--:--"}",
                                            color = if (pointA != null) onPrimaryColor else onSurfaceColor,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceColor.copy(alpha = themePack.colors.surfaceAlpha)
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                FilterChip(
                                    selected = pointB != null,
                                    onClick = {
                                        val pos = controller?.currentPosition ?: 0L
                                        if (pointA != null && pos > pointA!!) pointB = pos
                                    },
                                    label = {
                                        Text(
                                            "B: ${pointB?.let { formatTime(it) } ?: "--:--"}",
                                            color = if (pointB != null) onPrimaryColor else onSurfaceColor,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceColor.copy(alpha = themePack.colors.surfaceAlpha)
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                FilterChip(
                                    selected = abRepeatEnabled,
                                    onClick = { abRepeatEnabled = !abRepeatEnabled },
                                    leadingIcon = {
                                        AuraThemeIcon(
                                            key = when {
                                                abRepeatEnabled && pointA != null && pointB != null -> AuraIconKeys.AB_REPEAT_B
                                                pointA != null -> AuraIconKeys.AB_REPEAT_A
                                                else -> AuraIconKeys.AB_REPEAT
                                            },
                                            fallback = Icons.Default.Repeat,
                                            contentDescription = null,
                                            tint = if (abRepeatEnabled) Color.Black else onSurfaceColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            if (abRepeatEnabled) stringResource(R.string.player_ab_on)
                                            else stringResource(R.string.player_ab_off),
                                            color = if (abRepeatEnabled) Color.Black else onSurfaceColor,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = themePack.colors.accentGold,
                                        containerColor = surfaceColor.copy(alpha = themePack.colors.surfaceAlpha)
                                    )
                                )
                                IconButton(onClick = {
                                    val uri = controller?.currentMediaItem?.localConfiguration?.uri?.toString() ?: return@IconButton
                                    val pos = controller?.currentPosition ?: 0L
                                    val title = controller?.currentMediaItem?.mediaMetadata?.title?.toString()
                                        ?: context.getString(R.string.player_bookmark)
                                    scope.launch {
                                        val timeText = formatTime(pos)
                                        repository.addBookmark(uri, title, pos, context.getString(R.string.player_bookmark_at, timeText))
                                        snackbarHostState.showSnackbar(context.getString(R.string.player_bookmark_saved, timeText))
                                    }
                                }) {
                                    AuraThemeIcon(
                                        key = "bookmark_add",
                                        fallback = Icons.Default.BookmarkAdd,
                                        contentDescription = stringResource(R.string.player_bookmark),
                                        tint = onBgColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = onOpenBookmarks) {
                                    AuraThemeIcon(
                                        key = "bookmarks",
                                        fallback = Icons.Default.Bookmarks,
                                        contentDescription = stringResource(R.string.player_cd_bookmarks),
                                        tint = onBgColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = {
                                    pointA = null
                                    pointB = null
                                    abRepeatEnabled = false
                                    scope.launch {
                                        snackbarHostState.showSnackbar(context.getString(R.string.player_ab_reset))
                                    }
                                }) {
                                    AuraThemeIcon(
                                        key = "reset_ab",
                                        fallback = Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.player_cd_reset_ab),
                                        tint = mutedColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(onClick = { showQueueSheet = true }) {
                                    AuraThemeIcon(
                                        key = AuraIconKeys.QUEUE_MUSIC,
                                        fallback = Icons.Filled.QueueMusic,
                                        contentDescription = stringResource(R.string.action_queue),
                                        tint = onBgColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (themePack.isExternal) {
                            AuraGlassSurface(
                                modifier = Modifier.fillMaxWidth(),
                                radiusDp = themePack.shapes.buttonRadiusDp,
                                content = { abRowContent() }
                            )
                        } else {
                            abRowContent()
                        }

                        // Kontrol Transport Utama (mendukung HOLOGRAPHIC_ORB / OUTLINED_SQUARE / DEFAULT)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                val newPos = ((controller?.currentPosition ?: 0L) - 10000L).coerceAtLeast(0L)
                                controller?.seekTo(newPos)
                            }) {
                                AuraThemeIcon(
                                    key = AuraIconKeys.REPLAY_10,
                                    fallback = Icons.Default.Replay10,
                                    contentDescription = stringResource(R.string.player_cd_rewind_10),
                                    tint = onBgColor,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            IconButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                                AuraThemeIcon(
                                    key = AuraIconKeys.PREV,
                                    fallback = Icons.Default.SkipPrevious,
                                    contentDescription = stringResource(R.string.player_cd_prev),
                                    tint = onBgColor,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            AuraPlayButton(
                                onClick = {
                                    val actuallyPlaying = controller?.isPlaying ?: isPlaying
                                    if (actuallyPlaying) controller?.pause() else controller?.play()
                                    isPlaying = !actuallyPlaying
                                },
                                size = 76.dp
                            ) {
                                AuraThemeIcon(
                                    key = if (isPlaying) AuraIconKeys.PAUSE else AuraIconKeys.PLAY,
                                    fallback = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.player_cd_play_pause),
                                    tint = if (themePack.shapes.playButtonStyle == PlayButtonStyle.OUTLINED_SQUARE) primaryColor else onPrimaryColor,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            IconButton(onClick = { controller?.seekToNextMediaItem() }) {
                                AuraThemeIcon(
                                    key = AuraIconKeys.NEXT,
                                    fallback = Icons.Default.SkipNext,
                                    contentDescription = stringResource(R.string.player_cd_next),
                                    tint = onBgColor,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                            IconButton(onClick = {
                                val newPos = ((controller?.currentPosition ?: 0L) + 10000L).coerceAtMost(duration)
                                controller?.seekTo(newPos)
                            }) {
                                AuraThemeIcon(
                                    key = AuraIconKeys.FORWARD_10,
                                    fallback = Icons.Default.Forward10,
                                    contentDescription = stringResource(R.string.player_cd_forward_10),
                                    tint = onBgColor,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        // Navigasi Bawah (otomatis berubah jadi Floating Glass Dock saat tema eksternal aktif)
                        if (useGlassDock) {
                            AuraDockContainer(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DockNavItem(
                                        iconKey = AuraIconKeys.NAV_LIBRARY,
                                        fallback = Icons.Default.LibraryMusic,
                                        label = stringResource(R.string.nav_library),
                                        tint = onSurfaceColor,
                                        onClick = onOpenLibrary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DockNavItem(
                                        iconKey = AuraIconKeys.NAV_PLAYLIST,
                                        fallback = Icons.Filled.QueueMusic,
                                        label = stringResource(R.string.nav_playlist),
                                        tint = onSurfaceColor,
                                        onClick = onOpenPlaylist,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DockNavItem(
                                        iconKey = AuraIconKeys.NAV_FAVORITE,
                                        fallback = Icons.Default.Favorite,
                                        label = stringResource(R.string.nav_favorites),
                                        tint = Color(0xFFFF6B6B),
                                        onClick = onOpenFavorites,
                                        modifier = Modifier.weight(1f)
                                    )
                                    DockNavItem(
                                        iconKey = AuraIconKeys.NAV_HISTORY,
                                        fallback = Icons.Default.History,
                                        label = stringResource(R.string.nav_history),
                                        tint = onSurfaceColor,
                                        onClick = onOpenHistory,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onOpenLibrary, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = surfaceColor)) {
                                    Icon(Icons.Default.LibraryMusic, null, tint = onSurfaceColor, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.nav_library), color = onSurfaceColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(onClick = onOpenPlaylist, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = surfaceColor)) {
                                    Icon(Icons.Filled.QueueMusic, null, tint = onSurfaceColor, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.nav_playlist), color = onSurfaceColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(onClick = onOpenFavorites, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = surfaceColor)) {
                                    Icon(Icons.Default.Favorite, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.nav_favorites), color = onSurfaceColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(onClick = onOpenHistory, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = surfaceColor)) {
                                    Icon(Icons.Default.History, null, tint = onSurfaceColor, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.nav_history), color = onSurfaceColor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSleepTimerSheet) {
        SleepTimerQuickSheet(
            currentMinutes = sleepTimerMinutes,
            onSelect = { minutes, label ->
                applySleepTimer(minutes, label)
                showSleepTimerSheet = false
            },
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showCrossfadeSheet) {
        CrossfadeSettingsSheet(
            fadeInSeconds = fadeInSeconds,
            fadeOutSeconds = fadeOutSeconds,
            smoothCurve = fadeSmoothCurve,
            onUpdate = { newIn, newOut, newSmooth ->
                applyFadeConfig(newIn, newOut, newSmooth)
            },
            onDismiss = { showCrossfadeSheet = false }
        )
    }

    if (showVisualizerSettings) {
        VisualizerSettingsSheet(
            currentStyle = visStyle,
            currentPlacement = visPlacement,
            currentIntensity = visIntensity,
            currentSensitivity = visSensitivity,
            currentTheme = visTheme,
            onUpdate = { style, placement, intensity, sensitivity, theme ->
                visStyle = style
                visPlacement = placement
                visIntensity = intensity
                visSensitivity = sensitivity
                visTheme = theme
                scope.launch {
                    auraPrefs.setVisualizerConfig(style, placement, intensity, sensitivity, theme)
                }
            },
            onOpenFullscreenStage = { showFullscreenVisualizer = true },
            onDismiss = { showVisualizerSettings = false }
        )
    }

    if (showEffectSheet) {
        DspControlSheet(
            controller = controller,
            auraPrefs = auraPrefs,
            onDismiss = {
                showEffectSheet = false
                scope.launch { refreshDspBadge() }
            }
        )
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
                scope.launch { reloadLyricsAuto(forceExternal = false) }
            }
        )
    }

    if (showRingtoneMaker && currentMediaUri != null && !isVideo) {
        RingtoneMakerDialog(
            mediaUri = Uri.parse(currentMediaUri!!),
            title = currentTitle,
            durationMs = duration,
            onDismiss = { showRingtoneMaker = false },
            onSaved = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        )
    }

    if (showDrivingMode) {
        DrivingModeOverlay(
            controller = controller,
            onDismiss = { showDrivingMode = false }
        )
    }
}

@Composable
private fun DockNavItem(
    iconKey: String,
    fallback: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pack = LocalAuraThemePack.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        AuraThemeIcon(
            key = iconKey,
            fallback = fallback,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = pack.colors.onBackground.copy(alpha = 0.85f),
            fontSize = 10.sp,
            fontFamily = pack.fonts.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerQuickSheet(
    currentMinutes: Int,
    onSelect: (minutes: Int, label: String) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.08f)

    val sleepOptions = listOf(
        stringResource(R.string.settings_sleep_off) to 0,
        stringResource(R.string.sleep_after_track) to -1,
        stringResource(R.string.sleep_15m) to 15,
        stringResource(R.string.sleep_30m) to 30,
        stringResource(R.string.sleep_45m) to 45,
        stringResource(R.string.sleep_60m) to 60,
        stringResource(R.string.sleep_90m) to 90
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = null,
                    tint = primaryColor
                )
                Column {
                    Text(
                        text = stringResource(R.string.settings_sleep_timer),
                        color = onSurfaceColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.sleep_page_desc),
                        color = mutedColor,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            sleepOptions.forEach { (label, minutes) ->
                val isSelected = currentMinutes == minutes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) primaryColor.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) primaryColor else borderSubtle,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelect(minutes, label) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        color = onSurfaceColor,
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = primaryColor
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CrossfadeSettingsSheet(
    fadeInSeconds: Int,
    fadeOutSeconds: Int,
    smoothCurve: Boolean,
    onUpdate: (fadeInSeconds: Int, fadeOutSeconds: Int, smoothCurve: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val dividerColor = onSurfaceColor.copy(alpha = 0.12f)

    val presets = listOf(0, 3, 5, 8, 12)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.crossfade_title),
                        color = onSurfaceColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.crossfade_subtitle),
                        color = mutedColor,
                        fontSize = 12.sp
                    )
                }
                val isActive = fadeInSeconds > 0 || fadeOutSeconds > 0
                Box(
                    modifier = Modifier
                        .background(
                            if (isActive) primaryColor.copy(alpha = 0.18f) else dividerColor,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isActive) {
                            stringResource(R.string.crossfade_status_on)
                        } else {
                            stringResource(R.string.crossfade_status_off)
                        },
                        color = if (isActive) primaryColor else mutedColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presets.forEach { sec ->
                    val selected = fadeInSeconds == sec && fadeOutSeconds == sec
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdate(sec, sec, smoothCurve) },
                        label = {
                            Text(
                                text = if (sec == 0) {
                                    stringResource(R.string.crossfade_off)
                                } else {
                                    stringResource(R.string.crossfade_seconds_short, sec)
                                },
                                color = if (selected) onPrimaryColor else onSurfaceColor,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = primaryColor,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        )
                    )
                }
            }

            HorizontalDivider(color = dividerColor)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.crossfade_fade_out_label),
                        color = onSurfaceColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (fadeOutSeconds == 0) {
                            stringResource(R.string.crossfade_off)
                        } else {
                            stringResource(R.string.crossfade_seconds_label, fadeOutSeconds)
                        },
                        color = primaryColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = fadeOutSeconds.toFloat(),
                    onValueChange = { onUpdate(fadeInSeconds, it.toInt(), smoothCurve) },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = primaryColor,
                        activeTrackColor = primaryColor
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.crossfade_fade_in_label),
                        color = onSurfaceColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (fadeInSeconds == 0) {
                            stringResource(R.string.crossfade_off)
                        } else {
                            stringResource(R.string.crossfade_seconds_label, fadeInSeconds)
                        },
                        color = primaryColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = fadeInSeconds.toFloat(),
                    onValueChange = { onUpdate(it.toInt(), fadeOutSeconds, smoothCurve) },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = primaryColor,
                        activeTrackColor = primaryColor
                    )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .clickable { onUpdate(fadeInSeconds, fadeOutSeconds, !smoothCurve) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.crossfade_smooth_title),
                        color = onSurfaceColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.crossfade_smooth_desc),
                        color = mutedColor,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = smoothCurve,
                    onCheckedChange = { onUpdate(fadeInSeconds, fadeOutSeconds, it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = onPrimaryColor,
                        checkedTrackColor = primaryColor
                    )
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                Text(
                    text = stringResource(R.string.crossfade_done),
                    color = onPrimaryColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
