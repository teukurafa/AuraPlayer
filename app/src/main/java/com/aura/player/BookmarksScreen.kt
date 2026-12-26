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
import androidx.compose.ui.platform.LocalContext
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

    LaunchedEffect(Unit) {
        repo.getAllBookmarks().collectLatest { bookmarks = it }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Bookmark", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (bookmarks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.BookmarkBorder, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Belum ada bookmark", color = Color.Gray)
                    Text("Tekan ikon Bookmark di player untuk menambahkan", color = Color.DarkGray, fontSize = 12.sp)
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
                            tint = MaterialTheme.colorScheme.primary, 
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                bookmark.title, 
                                color = Color.White, 
                                fontWeight = FontWeight.Medium, 
                                maxLines = 1, 
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${bookmark.note} • ${formatTime(bookmark.positionMs)}", 
                                color = Color.Gray, 
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                repo.deleteBookmark(bookmark.id)
                                snackbarHostState.showSnackbar("Bookmark dihapus: ${bookmark.title}")
                            }
                        }) {
                            Icon(Icons.Default.Delete, "Hapus", tint = Color(0xFFFF6B6B))
                        }
                    }
                    Divider(color = Color(0xFF282828))
                }
            }
        }
    }
}
