package com.aura.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var mediaList by remember { mutableStateOf<List<ScannedMedia>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var filterMode by remember { mutableStateOf("Semua") } // Semua, Audio, Video

    LaunchedEffect(filterMode) {
        isLoading = true
        // Scan ulang sesuai filter
        mediaList = if (filterMode == "Audio") {
            MediaScanner.scanMedia(context, videosOnly = false)
        } else if (filterMode == "Video") {
            MediaScanner.scanMedia(context, videosOnly = true)
        } else {
            MediaScanner.scanMedia(context, videosOnly = false) + MediaScanner.scanMedia(context, videosOnly = true)
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pustaka Media", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Filter Chip
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Semua", "Audio", "Video").forEach { mode ->
                    FilterChip(
                        selected = filterMode == mode,
                        onClick = { filterMode = mode },
                        label = { Text(mode, color = if (filterMode == mode) Color.Black else Color.White) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            containerColor = Color(0xFF282828)
                        )
                    )
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else if (mediaList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Folder, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Tidak ada media ditemukan", color = Color.Gray)
                        Text("Coba izinkan akses file di pengaturan.", fontSize = 12.sp, color = Color.DarkGray)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(mediaList) { media ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // Putar semua mulai dari lagu ini
                                    val index = mediaList.indexOf(media)
                                    val items = mediaList.map { m ->
                                        MediaItem.Builder()
                                            .setUri(m.uri)
                                            .setMediaMetadata(
                                                MediaMetadata.Builder()
                                                    .setTitle(m.title)
                                                    .setArtist(m.artist)
                                                    .setAlbumTitle(m.album)
                                                    .setArtworkUri(m.albumArtUri?.let { android.net.Uri.parse(it) })
                                                    .build()
                                            ).build()
                                    }
                                    controller?.setMediaItems(items, index, 0)
                                    controller?.prepare()
                                    controller?.play()
                                    onBack()
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Cover Art
                            AsyncImage(
                                model = media.albumArtUri,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = media.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${media.artist} • ${formatTime(media.durationMs)}",
                                    color = Color.Gray,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Default.PlayArrow, "Play", tint = MaterialTheme.colorScheme.primary)
                        }
                        Divider(color = Color(0xFF282828), thickness = 1.dp)
                    }
                }
            }
        }
    }
}
