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
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember { PlaylistRepository(context) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    
    var playlists by remember { mutableStateOf<List<PlaylistEntity>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    
    var currentPlayingUri by remember { mutableStateOf<String?>(null) }
    
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentPlayingUri = mediaItem?.localConfiguration?.uri?.toString()
            }
        }
        controller?.addListener(listener)
        currentPlayingUri = controller?.currentMediaItem?.localConfiguration?.uri?.toString()
        onDispose { controller?.removeListener(listener) }
    }

    LaunchedEffect(Unit) {
        repo.getAllPlaylists().collectLatest { playlists = it }
    }

    if (selectedPlaylist == null) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Playlist Saya", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showCreateDialog = true }) {
                            Icon(Icons.Default.Add, "Buat Playlist", tint = Color.White)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
                )
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            if (playlists.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.PlaylistPlay, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Belum ada playlist", color = Color.Gray)
                        Text("Tekan + untuk membuat playlist baru", color = Color.DarkGray, fontSize = 12.sp)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(playlists) { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPlaylist = playlist }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.QueueMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(playlist.name, color = Color.White, fontWeight = FontWeight.Medium)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repo.deletePlaylist(playlist.id)
                                    snackbarHostState.showSnackbar("Playlist \"${playlist.name}\" dihapus")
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
    } else {
        val playlist = selectedPlaylist!!
        var items by remember { mutableStateOf<List<PlaylistItemEntity>>(emptyList()) }
        
        LaunchedEffect(playlist.id) {
            repo.getItems(playlist.id).collectLatest { items = it }
        }
        
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(playlist.name, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { selectedPlaylist = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (items.isNotEmpty()) {
                                val mediaItems = items.map { m ->
                                    MediaItem.Builder()
                                        .setUri(m.mediaUri)
                                        .setMediaMetadata(
                                            MediaMetadata.Builder()
                                                .setTitle(m.title)
                                                .setArtist(m.artist)
                                                .setAlbumTitle(m.album)
                                                .setArtworkUri(m.albumArtUri?.let { Uri.parse(it) })
                                                .build()
                                        ).build()
                                }
                                controller?.setMediaItems(mediaItems)
                                controller?.prepare()
                                controller?.play()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Memutar ${items.size} media dari \"${playlist.name}\"")
                                }
                            } else {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Playlist masih kosong")
                                }
                            }
                        }) {
                            Icon(Icons.Default.PlayArrow, "Putar Semua", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
                )
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text("Playlist masih kosong", color = Color.Gray)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    items(items) { item ->
                        val isThisPlaying = currentPlayingUri == item.mediaUri
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isThisPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) 
                                    else Color.Transparent
                                )
                                .clickable {
                                    val index = items.indexOf(item)
                                    val mediaItems = items.map { m ->
                                        MediaItem.Builder()
                                            .setUri(m.mediaUri)
                                            .setMediaMetadata(
                                                MediaMetadata.Builder()
                                                    .setTitle(m.title)
                                                    .setArtist(m.artist)
                                                    .setAlbumTitle(m.album)
                                                    .setArtworkUri(m.albumArtUri?.let { Uri.parse(it) })
                                                    .build()
                                            ).build()
                                    }
                                    controller?.setMediaItems(mediaItems, index, 0)
                                    controller?.prepare()
                                    controller?.play()
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                AsyncImage(
                                    model = item.albumArtUri,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray),
                                    contentScale = ContentScale.Crop
                                )
                                if (isThisPlaying) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.4f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AnimatedEqualizer(
                                            modifier = Modifier.size(20.dp),
                                            isPlaying = controller?.isPlaying ?: false
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        item.title, 
                                        color = if (isThisPlaying) MaterialTheme.colorScheme.primary else Color.White,
                                        fontWeight = if (isThisPlaying) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1, 
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isThisPlaying) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        AnimatedEqualizer(
                                            modifier = Modifier.size(12.dp),
                                            isPlaying = controller?.isPlaying ?: false
                                        )
                                    }
                                }
                                Text(item.artist, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repo.removeItem(item.id)
                                    snackbarHostState.showSnackbar("Dihapus dari playlist: ${item.title}")
                                }
                            }) {
                                Icon(Icons.Default.Close, "Hapus", tint = Color.Gray, modifier = Modifier.size(20.dp))
                            }
                        }
                        Divider(color = Color(0xFF282828))
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = Color(0xFF282828),
            title = { Text("Buat Playlist Baru", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text("Nama Playlist") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = MaterialTheme.colorScheme.primary
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmedName = newPlaylistName.trim()
                        if (trimmedName.isNotBlank()) {
                            scope.launch {
                                repo.createPlaylist(trimmedName)
                                newPlaylistName = ""
                                showCreateDialog = false
                                snackbarHostState.showSnackbar("Playlist \"$trimmedName\" dibuat")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text("Buat", color = Color.Black) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Batal", color = Color.Gray) }
            }
        )
    }
}
