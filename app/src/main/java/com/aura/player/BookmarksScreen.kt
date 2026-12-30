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

private val bookmarkVideoExtensions = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember { PlaylistRepository(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var bookmarks by remember { mutableStateOf<List<BookmarkEntity>>(emptyList()) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val backgroundColor = MaterialTheme.colorScheme.background
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val subtleMutedColor = onBackgroundColor.copy(alpha = 0.45f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)

    LaunchedEffect(Unit) {
        repo.getAllBookmarks().collectLatest { bookmarks = it }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.player_bookmark),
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = onBackgroundColor
                )
            )
        },
        containerColor = backgroundColor
    ) { padding ->
        if (bookmarks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.BookmarkBorder,
                        null,
                        tint = mutedColor,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.bm_empty_title), color = mutedColor)
                    Text(
                        stringResource(R.string.bm_empty_subtitle),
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
                items(bookmarks) { bookmark ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val ctrl = controller ?: return@clickable
                                val modeBundle = Bundle().apply { putBoolean("is_external", false) }
                                ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

                                val item = MediaItem.Builder()
                                    .setMediaId(bookmark.mediaUri)
                                    .setUri(bookmark.mediaUri)
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(bookmark.title)
                                            .build()
                                    ).build()
                                ctrl.setMediaItem(item)
                                ctrl.prepare()
                                ctrl.seekTo(bookmark.positionMs)
                                ctrl.play()
                                onBack()
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BookmarkCoverThumbnail(
                            mediaUriStr = bookmark.mediaUri,
                            badgeColor = primaryColor
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                bookmark.title,
                                color = onBackgroundColor,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${bookmark.note} • ${formatTime(bookmark.positionMs)}",
                                color = mutedColor,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                repo.deleteBookmark(bookmark.id)
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.bm_deleted_snack, bookmark.title)
                                )
                            }
                        }) {
                            Icon(
                                Icons.Default.Delete,
                                stringResource(R.string.pl_delete_cd),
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
private fun BookmarkCoverThumbnail(
    mediaUriStr: String,
    badgeColor: Color
) {
    val context = LocalContext.current
    val parsedMediaUri = remember(mediaUriStr) { runCatching { Uri.parse(mediaUriStr) }.getOrNull() }
    val isVideo = remember(mediaUriStr) {
        val ext = mediaUriStr.substringBefore('?').substringAfterLast('.', "").lowercase()
        mediaUriStr.contains("/video/media/") || ext in bookmarkVideoExtensions
    }

    var resolvedModel by remember(mediaUriStr) {
        mutableStateOf<Any?>(null)
    }

    LaunchedEffect(mediaUriStr, isVideo) {
        if (mediaUriStr.isBlank()) return@LaunchedEffect

        val filePath = if (parsedMediaUri?.scheme == "file") parsedMediaUri.path.orEmpty() else ""

        if (isVideo) {
            val videoId = mediaUriStr.substringAfterLast('/').toLongOrNull()
                ?: mediaUriStr.hashCode().toLong()
            resolvedModel = MediaScanner.getOrCreateVideoThumbnail(
                context = context,
                videoId = videoId,
                videoUri = mediaUriStr,
                videoPath = filePath
            )
        } else {
            resolvedModel = TagEditor.resolveCoverModel(
                context = context,
                filePath = filePath,
                mediaUri = mediaUriStr,
                fallbackUri = null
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
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                .padding(2.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bookmark,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(12.dp)
            )
        }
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
