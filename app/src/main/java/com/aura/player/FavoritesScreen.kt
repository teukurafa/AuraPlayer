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

    LaunchedEffect(Unit) {
        repo.getAllFavorites().collectLatest { favorites = it }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Favorit", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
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
                                snackbarHostState.showSnackbar("Memutar ${favorites.size} media favorit")
                            }
                        }) {
                            Icon(Icons.Default.PlayArrow, "Putar Semua", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (favorites.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Favorite, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Belum ada favorit", color = Color.Gray)
                    Text("Tekan ikon hati di Pustaka untuk menambahkan", color = Color.DarkGray, fontSize = 12.sp)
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
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fav.title, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${fav.artist} • ${formatTime(fav.durationMs)}", color = Color.Gray, fontSize = 12.sp)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                val media = ScannedMedia(
                                    id = 0, title = fav.title, artist = fav.artist, album = fav.album,
                                    uri = fav.mediaUri, path = "", isVideo = fav.isVideo,
                                    durationMs = fav.durationMs, albumArtUri = fav.albumArtUri
                                )
                                repo.toggleFavorite(media)
                                snackbarHostState.showSnackbar("Dihapus dari favorit: ${fav.title}")
                            }
                        }) {
                            Icon(Icons.Default.Favorite, "Hapus dari Favorit", tint = Color(0xFFFF6B6B))
                        }
                    }
                    Divider(color = Color(0xFF282828))
                }
            }
        }
    }
}
