package com.aura.player

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val playlistVideoExtensions = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v"
)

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

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val backgroundColor = MaterialTheme.colorScheme.background
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val subtleMutedColor = onBackgroundColor.copy(alpha = 0.45f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)

    var playlists by remember { mutableStateOf<List<PlaylistEntity>>(emptyList()) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var currentPlaylistItems by remember { mutableStateOf<List<PlaylistItemEntity>>(emptyList()) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    var currentPlayingUri by remember { mutableStateOf<String?>(null) }

    fun playPlaylistItems(itemsList: List<PlaylistItemEntity>, startIndex: Int) {
        val ctrl = controller ?: return
        if (itemsList.isEmpty()) return

        val modeBundle = Bundle().apply { putBoolean("is_external", false) }
        ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

        val mediaItems = itemsList.map { m ->
            MediaItem.Builder()
                .setMediaId(m.mediaUri)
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
        ctrl.setMediaItems(mediaItems, startIndex.coerceIn(0, mediaItems.lastIndex), 0L)
        ctrl.prepare()
        ctrl.play()
    }

    // Launcher Impor Playlist (.m3u / .m3u8)
    val importM3uLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri: Uri? ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = M3uPlaylistCodec.readFromUri(context, pickedUri)
            result.onSuccess { entries ->
                if (entries.isEmpty()) {
                    snackbarHostState.showSnackbar("File playlist kosong atau format tidak didukung")
                    return@onSuccess
                }
                val plName = queryDisplayName(context, pickedUri)
                    ?.substringBeforeLast('.')
                    ?.ifBlank { null }
                    ?: "Imported Playlist"
                val newPlaylistId = repo.createPlaylist(plName)
                withContext(Dispatchers.IO) {
                    val db = PlaylistDatabase.getDatabase(context).openHelper.writableDatabase
                    db.beginTransaction()
                    try {
                        entries.forEachIndexed { idx, entry ->
                            val cv = ContentValues().apply {
                                put("playlistId", newPlaylistId)
                                put("mediaUri", entry.uri)
                                put("title", entry.title)
                                put("artist", entry.artist)
                                put("album", "")
                                put("durationMs", entry.durationMs)
                                put("position", idx)
                                put("isVideo", 0)
                            }
                            db.insert("playlist_items", SQLiteDatabase.CONFLICT_REPLACE, cv)
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                }
                snackbarHostState.showSnackbar("Berhasil impor ${entries.size} lagu ke '$plName'")
            }.onFailure { err ->
                snackbarHostState.showSnackbar("Gagal impor: ${err.message ?: "Error"}")
            }
        }
    }

    // Launcher Ekspor Playlist (.m3u8)
    val exportM3uLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { targetUri: Uri? ->
        if (targetUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = M3uPlaylistCodec.encodeToM3u8(currentPlaylistItems)
            val result = M3uPlaylistCodec.writeToUri(context, targetUri, content)
            result.onSuccess {
                snackbarHostState.showSnackbar(
                    "Playlist diekspor (${currentPlaylistItems.size} lagu)"
                )
            }.onFailure { err ->
                snackbarHostState.showSnackbar("Gagal ekspor: ${err.message ?: "Error"}")
            }
        }
    }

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
                    title = {
                        Text(
                            stringResource(R.string.pl_title),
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
                        IconButton(onClick = {
                            importM3uLauncher.launch(
                                arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "*/*")
                            )
                        }) {
                            Icon(
                                Icons.Default.FileOpen,
                                contentDescription = "Impor .m3u / .m3u8",
                                tint = onBackgroundColor
                            )
                        }
                        IconButton(onClick = { showCreateDialog = true }) {
                            Icon(
                                Icons.Default.Add,
                                stringResource(R.string.pl_create_cd),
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
            if (playlists.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.PlaylistPlay,
                            null,
                            tint = mutedColor,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.pl_empty_title), color = mutedColor)
                        Text(
                            stringResource(R.string.pl_empty_subtitle),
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
                    items(playlists) { playlist ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPlaylist = playlist }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.QueueMusic,
                                null,
                                tint = primaryColor,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    playlist.name,
                                    color = onBackgroundColor,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repo.deletePlaylist(playlist.id)
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.pl_deleted_snack, playlist.name)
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
    } else {
        val playlist = selectedPlaylist!!
        var items by remember { mutableStateOf<List<PlaylistItemEntity>>(emptyList()) }

        LaunchedEffect(playlist.id) {
            repo.getItems(playlist.id).collectLatest {
                items = it
                currentPlaylistItems = it
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(playlist.name, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { selectedPlaylist = null }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                stringResource(R.string.action_back),
                                tint = onBackgroundColor
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (items.isEmpty()) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.pl_empty_items)
                                    )
                                }
                            } else {
                                val safeName = playlist.name
                                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                    .ifBlank { "playlist" }
                                exportM3uLauncher.launch("$safeName.m3u8")
                            }
                        }) {
                            Icon(
                                Icons.Default.FileUpload,
                                contentDescription = "Ekspor .m3u8",
                                tint = onBackgroundColor
                            )
                        }
                        IconButton(onClick = {
                            if (items.isNotEmpty()) {
                                playPlaylistItems(items, 0)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(
                                            R.string.pl_playing_all_snack,
                                            items.size,
                                            playlist.name
                                        )
                                    )
                                }
                            } else {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.pl_empty_items)
                                    )
                                }
                            }
                        }) {
                            Icon(
                                Icons.Default.PlayArrow,
                                stringResource(R.string.lib_play_all),
                                tint = primaryColor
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
            if (items.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.pl_empty_items), color = mutedColor)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(items) { item ->
                        val isThisPlaying = currentPlayingUri == item.mediaUri
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isThisPlaying) primaryColor.copy(alpha = 0.15f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    val index = items.indexOf(item)
                                    playPlaylistItems(items, index)
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaylistCoverThumbnail(
                                mediaUriStr = item.mediaUri,
                                albumArtUriStr = item.albumArtUri,
                                isVideoHint = item.isVideo,
                                isThisPlaying = isThisPlaying,
                                isCurrentlyPlaying = controller?.isPlaying ?: false
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        item.title,
                                        color = if (isThisPlaying) primaryColor else onBackgroundColor,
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
                                Text(
                                    item.artist,
                                    color = mutedColor,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    repo.removeItem(item.id)
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.pl_item_removed_snack, item.title)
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
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(R.string.pl_create_dialog_title),
                    color = onSurfaceColor
                )
            },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text(stringResource(R.string.pl_name_label)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = onSurfaceColor,
                        unfocusedTextColor = onSurfaceColor,
                        focusedBorderColor = primaryColor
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
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.pl_created_snack, trimmedName)
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(stringResource(R.string.pl_create_btn), color = onPrimaryColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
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
private fun PlaylistCoverThumbnail(
    mediaUriStr: String,
    albumArtUriStr: String?,
    isVideoHint: Boolean,
    isThisPlaying: Boolean,
    isCurrentlyPlaying: Boolean
) {
    val context = LocalContext.current
    val parsedMediaUri = remember(mediaUriStr) { runCatching { Uri.parse(mediaUriStr) }.getOrNull() }
    val artworkUri = remember(albumArtUriStr) { albumArtUriStr?.let { runCatching { Uri.parse(it) }.getOrNull() } }
    val isVideo = remember(mediaUriStr, isVideoHint) {
        val ext = mediaUriStr.substringBefore('?').substringAfterLast('.', "").lowercase()
        isVideoHint || mediaUriStr.contains("/video/media/") || ext in playlistVideoExtensions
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
            .size(48.dp)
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
        if (isVideo && !isThisPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "VIDEO",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (isThisPlaying) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center
            ) {
                AnimatedEqualizer(
                    modifier = Modifier.size(20.dp),
                    isPlaying = isCurrentlyPlaying
                )
            }
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
