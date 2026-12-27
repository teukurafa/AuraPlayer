package com.aura.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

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
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(bookmarks) { bookmark ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                // Putar lagu dari posisi bookmark
                                val item = MediaItem.Builder()
                                    .setUri(bookmark.mediaUri)
                                    .setMediaMetadata(
                                        MediaMetadata.Builder()
                                            .setTitle(bookmark.title)
                                            .build()
                                    ).build()
                                controller?.setMediaItem(item)
                                controller?.prepare()
                                controller?.seekTo(bookmark.positionMs)
                                controller?.play()
                                onBack()
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Bookmark,
                            null,
                            tint = primaryColor,
                            modifier = Modifier.size(40.dp)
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
