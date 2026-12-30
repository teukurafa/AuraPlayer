package com.aura.player

import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val favVideoExtensions = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember { PlaylistRepository(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var favorites by remember { mutableStateOf<List<FavoriteEntity>>(emptyList()) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val backgroundColor = MaterialTheme.colorScheme.background
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val subtleMutedColor = onBackgroundColor.copy(alpha = 0.45f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)

    LaunchedEffect(Unit) {
        repo.getAllFavorites().collectLatest { favorites = it }
    }

    fun playFavorites(startIndex: Int) {
        val ctrl = controller ?: return
        val modeBundle = Bundle().apply { putBoolean("is_external", false) }
        ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

        val items = favorites.map { f ->
            MediaItem.Builder()
                .setMediaId(f.mediaUri)
                .setUri(f.mediaUri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(f.title)
                        .setArtist(f.artist)
                        .setAlbumTitle(f.album)
                        .setArtworkUri(f.albumArtUri?.let { Uri.parse(it) })
                        .build()
                ).build()
        }
        ctrl.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
        ctrl.prepare()
        ctrl.play()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.nav_favorites),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back),
                            tint = onBackgroundColor
                        )
                    }
                },
                actions = {
                    if (favorites.isNotEmpty()) {
                        IconButton(onClick = {
                            playFavorites(0)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.fav_playing_all_snack, favorites.size)
                                )
                            }
                        }) {
                            Icon(
                                Icons.Default.PlayArrow,
                                stringResource(R.string.lib_play_all),
                                tint = primaryColor
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = onBackgroundColor
                )
            )
        },
        containerColor = backgroundColor
    ) { padding ->
        if (favorites.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Favorite,
                        null,
                        tint = mutedColor,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.fav_empty_title), color = mutedColor)
                    Text(
                        stringResource(R.string.fav_empty_subtitle),
                        color = subtleMutedColor,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(favorites) { fav ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val index = favorites.indexOf(fav)
                                playFavorites(index)
                                onBack()
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FavoriteCoverThumbnail(
                            mediaUriStr = fav.mediaUri,
                            albumArtUriStr = fav.albumArtUri,
                            isVideoHint = fav.isVideo
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                fav.title,
                                color = onBackgroundColor,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${fav.artist} • ${formatTime(fav.durationMs)}",
                                color = mutedColor,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                val media = ScannedMedia(
                                    id = 0,
                                    title = fav.title,
                                    artist = fav.artist,
                                    album = fav.album,
                                    uri = fav.mediaUri,
                                    path = "",
                                    isVideo = fav.isVideo,
                                    durationMs = fav.durationMs,
                                    albumArtUri = fav.albumArtUri
                                )
                                repo.toggleFavorite(media)
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.fav_removed_snack, fav.title)
                                )
                            }
                        }) {
                            Icon(
                                Icons.Default.Favorite,
                                stringResource(R.string.fav_remove_cd),
                                tint = errorColor
                            )
                        }
                    }
                    HorizontalDivider(color = dividerColor)
                }
            }
        }
    }
}

@Composable
private fun FavoriteCoverThumbnail(
    mediaUriStr: String,
    albumArtUriStr: String?,
    isVideoHint: Boolean
) {
    val context = LocalContext.current
    val parsedMediaUri = remember(mediaUriStr) { runCatching { Uri.parse(mediaUriStr) }.getOrNull() }
    val artworkUri = remember(albumArtUriStr) { albumArtUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() } }
    val isVideo = remember(mediaUriStr, isVideoHint) {
        val ext = mediaUriStr.substringBefore('?').substringAfterLast('.', "").lowercase()
        isVideoHint || mediaUriStr.contains("/video/media/") || ext in favVideoExtensions
    }

    var resolvedModel by remember(mediaUriStr, albumArtUriStr) {
        mutableStateOf<Any?>(artworkUri)
    }

    LaunchedEffect(mediaUriStr, albumArtUriStr, isVideo) {
        if (mediaUriStr.isBlank()) {
            resolvedModel = artworkUri
            return@LaunchedEffect
        }

        val filePath = if (parsedMediaUri?.scheme == "file") parsedMediaUri.path.orEmpty() else ""

        if (isVideo) {
            val videoId = mediaUriStr.substringAfterLast('/').toLongOrNull()
                ?: mediaUriStr.hashCode().toLong()
            val thumbFile = MediaScanner.getOrCreateVideoThumbnail(
                context = context,
                videoId = videoId,
                videoUri = mediaUriStr,
                videoPath = filePath
            )
            resolvedModel = thumbFile ?: artworkUri
        } else {
            resolvedModel = TagEditor.resolveCoverModel(
                context = context,
                filePath = filePath,
                mediaUri = mediaUriStr,
                fallbackUri = artworkUri
            )
        }
    }

    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        AsyncImage(
            model = resolvedModel,
            contentDescription = null,
            placeholder = painterResource(id = R.drawable.default_cover),
            error = painterResource(id = R.drawable.default_cover),
            fallback = painterResource(id = R.drawable.default_cover),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "VIDEO",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
