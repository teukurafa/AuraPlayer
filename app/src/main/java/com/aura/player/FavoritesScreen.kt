package com.aura.player

import android.net.Uri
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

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
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val subtleMutedColor = onBackgroundColor.copy(alpha = 0.45f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)

    LaunchedEffect(Unit) {
        repo.getAllFavorites().collectLatest { favorites = it }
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
                            val items = favorites.map { f ->
                                MediaItem.Builder()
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
                            controller?.setMediaItems(items)
                            controller?.prepare()
                            controller?.play()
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
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(favorites) { fav ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val index = favorites.indexOf(fav)
                                val items = favorites.map { f ->
                                    MediaItem.Builder()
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
                                controller?.setMediaItems(items, index, 0)
                                controller?.prepare()
                                controller?.play()
                                onBack()
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = fav.albumArtUri,
                            contentDescription = null,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(surfaceVariantColor),
                            contentScale = ContentScale.Crop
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
