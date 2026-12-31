package com.aura.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var externalIntentUri by mutableStateOf<Uri?>(null)

    private fun extractExternalUri(intent: Intent?): Uri? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_VIEW) return null
        return intent.data ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AuraLocale.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AuraErrorLogger.init(this)
        AuraThemePrefs.init(this)
        externalIntentUri = extractExternalUri(intent)
        setContent {
            val themeConfig by AuraThemePrefs.themeFlow.collectAsState()
            AuraTheme(config = themeConfig) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuraApp(
                        externalUri = externalIntentUri,
                        onExternalUriHandled = {
                            externalIntentUri = null
                            intent?.data = null
                            intent?.clipData = null
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        externalIntentUri = extractExternalUri(intent)
    }
}

@Composable
fun AuraApp(
    externalUri: Uri? = null,
    onExternalUriHandled: () -> Unit = {}
) {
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
        else -> AuraPlayerRoot(
            activity = activity,
            externalUri = externalUri,
            onExternalUriHandled = onExternalUriHandled
        )
    }
}

@Composable
fun AuraPlayerRoot(
    activity: ComponentActivity?,
    externalUri: Uri? = null,
    onExternalUriHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    var controllerFuture by remember { mutableStateOf<ListenableFuture<MediaController>?>(null) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var currentScreen by remember { mutableStateOf("player") }

    // Target lagu untuk AuraPlayer Karaoke Studio
    var karaokeTitle by remember { mutableStateOf("") }
    var karaokeArtist by remember { mutableStateOf("") }
    var karaokeUri by remember { mutableStateOf<Uri?>(null) }
    var karaokeLyrics by remember { mutableStateOf<List<KaraokeLyricLine>>(emptyList()) }

    fun openKaraokeFor(
        title: String,
        artist: String,
        uri: Uri,
        lyrics: List<KaraokeLyricLine> = emptyList()
    ) {
        controller?.pause()
        karaokeTitle = title
        karaokeArtist = artist
        karaokeUri = uri
        karaokeLyrics = lyrics
        currentScreen = "karaoke"
    }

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

    DisposableEffect(controller) {
        val ctrl = controller
        fun syncMiniPlayer() {
            if (ctrl == null) return
            val item = ctrl.currentMediaItem
            if (item != null) {
                miniHasMedia = true
                miniTitle = item.mediaMetadata.title?.toString()
                    ?: context.getString(R.string.player_untitled_media)
                miniArtist = item.mediaMetadata.artist?.toString()
                    ?: context.getString(R.string.app_name)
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

    LaunchedEffect(currentScreen, miniIsPlaying, controller) {
        while (currentScreen != "player" && currentScreen != "karaoke" && miniIsPlaying) {
            val ctrl = controller
            if (ctrl != null) {
                val dur = ctrl.duration.coerceAtLeast(1L)
                miniProgress = (ctrl.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
            }
            delay(500L)
        }
    }

    LaunchedEffect(controller, externalUri) {
        val ctrl = controller ?: return@LaunchedEffect
        val targetUri = externalUri ?: return@LaunchedEffect

        // Kunci mode ke EXTERNAL terlebih dahulu agar queue internal tidak tertimpa
        val modeBundle = Bundle().apply { putBoolean("is_external", true) }
        ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

        try {
            val (folderItems, startIndex) = MediaScanner.scanFolderForExternalPlayback(
                context = context,
                targetUri = targetUri
            )
            ctrl.setMediaItems(folderItems, startIndex, 0L)
            ctrl.prepare()
            ctrl.play()
        } catch (e: Exception) {
            AuraErrorLogger.log(context, "EXTERNAL", "Gagal memutar file eksternal: $targetUri", e)
            // Fallback langsung putar URI asli jika scan folder gagal
            val fallbackItem = MediaItem.Builder()
                .setMediaId(targetUri.toString())
                .setUri(targetUri)
                .build()
            ctrl.setMediaItem(fallbackItem)
            ctrl.prepare()
            ctrl.play()
        } finally {
            // Baru bersihkan URI SETELAH pemutaran dijalankan agar coroutine tidak batal di tengah jalan
            onExternalUriHandled()
        }
    }

    BackHandler(enabled = currentScreen != "player") {
        currentScreen = "player"
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                "library" -> LibraryScreen(
                    controller = controller,
                    onBack = { currentScreen = "player" },
                    onOpenKaraoke = { media ->
                        openKaraokeFor(
                            title = media.title,
                            artist = media.artist,
                            uri = Uri.parse(media.uri)
                        )
                    }
                )
                "playlist" -> PlaylistScreen(controller = controller, onBack = { currentScreen = "player" })
                "favorites" -> FavoritesScreen(controller = controller, onBack = { currentScreen = "player" })
                "history" -> HistoryScreen(controller = controller, onBack = { currentScreen = "player" })
                "bookmarks" -> BookmarksScreen(controller = controller, onBack = { currentScreen = "player" })
                "karaoke" -> KaraokeStudioScreen(
                    songTitle = karaokeTitle.ifBlank { "Pilih Lagu Karaoke" },
                    songArtist = karaokeArtist.ifBlank { "Belum ada lagu dipilih" },
                    sourceUri = karaokeUri,
                    lyrics = karaokeLyrics,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onSelectNewFile = { title, artist, uri ->
                        controller?.pause()
                        karaokeTitle = title
                        karaokeArtist = artist
                        karaokeUri = uri
                        karaokeLyrics = emptyList()
                    },
                    onBack = { currentScreen = "player" }
                )
                else -> PlayerScreen(
                    controller = controller,
                    activity = activity,
                    onOpenSettings = { currentScreen = "settings" },
                    onOpenLibrary = { currentScreen = "library" },
                    onOpenPlaylist = { currentScreen = "playlist" },
                    onOpenFavorites = { currentScreen = "favorites" },
                    onOpenHistory = { currentScreen = "history" },
                    onOpenBookmarks = { currentScreen = "bookmarks" },
                    onOpenKaraoke = { mappedLyrics ->
                        val item = controller?.currentMediaItem ?: return@PlayerScreen
                        val uri = item.localConfiguration?.uri ?: return@PlayerScreen
                        val title = item.mediaMetadata.title?.toString()
                            ?: context.getString(R.string.player_untitled_media)
                        val artist = item.mediaMetadata.artist?.toString()
                            ?: context.getString(R.string.app_name)
                        openKaraokeFor(
                            title = title,
                            artist = artist,
                            uri = uri,
                            lyrics = mappedLyrics
                        )
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = currentScreen != "player" && currentScreen != "settings" && currentScreen != "karaoke" && miniHasMedia,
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
    val accentColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val borderColor = onSurfaceColor.copy(alpha = 0.14f)
    val trackColor = onSurfaceColor.copy(alpha = 0.18f)
    val mutedColor = onSurfaceColor.copy(alpha = 0.62f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(surfaceColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onBarClick)
    ) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp),
            color = accentColor,
            trackColor = trackColor
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = artworkUri,
                contentDescription = stringResource(R.string.player_cd_cover),
                placeholder = painterResource(id = R.drawable.default_cover),
                error = painterResource(id = R.drawable.default_cover),
                fallback = painterResource(id = R.drawable.default_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(surfaceVariantColor)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = onSurfaceColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = artist,
                    color = mutedColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedEqualizer(
                isPlaying = isPlaying,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            IconButton(
                onClick = onPlayPauseClick,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.player_cd_play_pause),
                    tint = onSurfaceColor,
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = onNextClick,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.player_cd_next),
                    tint = onSurfaceColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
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
