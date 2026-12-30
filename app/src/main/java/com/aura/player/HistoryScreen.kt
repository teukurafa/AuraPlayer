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

private val historyVideoExtensions = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember { PlaylistRepository(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var history by remember { mutableStateOf<List<HistoryEntity>>(emptyList()) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val backgroundColor = MaterialTheme.colorScheme.background
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val errorColor = MaterialTheme.colorScheme.error
    val onErrorColor = MaterialTheme.colorScheme.onError
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)

    LaunchedEffect(Unit) {
        repo.getHistory().collectLatest { history = it }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.nav_history),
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
                    if (history.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                stringResource(R.string.history_clear_all_cd),
                                tint = errorColor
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
        if (history.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.History,
                        null,
                        tint = mutedColor,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.history_empty), color = mutedColor)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(history) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val ctrl = controller ?: return@clickable
                                val modeBundle = Bundle().apply { putBoolean("is_external", false) }
                                ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

                                val index = history.indexOf(item)
                                val items = history.map { h ->
                                    MediaItem.Builder()
                                        .setMediaId(h.mediaUri)
                                        .setUri(h.mediaUri)
                                        .setMediaMetadata(
                                            MediaMetadata.Builder()
                                                .setTitle(h.title)
                                                .setArtist(h.artist)
                                                .setAlbumTitle(h.album)
                                                .setArtworkUri(h.albumArtUri?.let { Uri.parse(it) })
                                                .build()
                                        ).build()
                                }
                                ctrl.setMediaItems(items, index.coerceIn(0, items.lastIndex), 0L)
                                ctrl.prepare()
                                ctrl.play()
                                onBack()
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HistoryCoverThumbnail(
                            mediaUriStr = item.mediaUri,
                            albumArtUriStr = item.albumArtUri,
                            isVideoHint = item.isVideo
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.title,
                                color = onBackgroundColor,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${item.artist} • ${formatTime(item.durationMs)}",
                                color = mutedColor,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                repo.deleteHistoryItem(item.id)
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.history_removed_snack, item.title)
                                )
                            }
                        }) {
                            Icon(
                                Icons.Default.Close,
                                stringResource(R.string.pl_delete_cd),
                                tint = mutedColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = dividerColor)
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(R.string.history_clear_dialog_title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    stringResource(R.string.history_clear_dialog_desc),
                    color = onSurfaceColor.copy(alpha = 0.78f)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        scope.launch {
                            repo.clearHistory()
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.history_cleared_snack)
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = errorColor,
                        contentColor = onErrorColor
                    )
                ) {
                    Text(stringResource(R.string.history_clear_all_cd), color = onErrorColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(
                        stringResource(R.string.tag_cancel),
                        color = onSurfaceColor.copy(alpha = 0.65f)
                    )
                }
            }
        )
    }
}

@Composable
private fun HistoryCoverThumbnail(
    mediaUriStr: String,
    albumArtUriStr: String?,
    isVideoHint: Boolean
) {
    val context = LocalContext.current
    val parsedMediaUri = remember(mediaUriStr) { runCatching { Uri.parse(mediaUriStr) }.getOrNull() }
    val artworkUri = remember(albumArtUriStr) { albumArtUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() } }
    val isVideo = remember(mediaUriStr, isVideoHint) {
        val ext = mediaUriStr.substringBefore('?').substringAfterLast('.', "").lowercase()
        isVideoHint || mediaUriStr.contains("/video/media/") || ext in historyVideoExtensions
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
