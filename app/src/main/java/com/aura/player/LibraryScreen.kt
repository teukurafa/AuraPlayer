package com.aura.player

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("aura_library_prefs", Context.MODE_PRIVATE) }
    val playlistRepo = remember { PlaylistRepository(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    var allMediaList by remember { mutableStateOf(MediaCache.load(context) ?: emptyList()) }
    var filteredList by remember { mutableStateOf<List<ScannedMedia>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var filterType by remember { mutableStateOf(prefs.getString("filter_type", "Semua") ?: "Semua") }
    var filterStorage by remember { mutableStateOf(prefs.getString("filter_storage", "Semua") ?: "Semua") }
    var hideShortMedia by remember { mutableStateOf(prefs.getBoolean("hide_short", true)) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember { mutableStateOf(prefs.getString("sort_option", "Judul A-Z") ?: "Judul A-Z") }
    var showSortMenu by remember { mutableStateOf(false) }

    var editingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var deletingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var addingToPlaylistMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var expandedMenuId by remember { mutableStateOf<Long?>(null) }

    var currentPlayingUri by remember { mutableStateOf<String?>(null) }
    var isCurrentlyPlaying by remember { mutableStateOf(false) }

    val sortOptions = listOf(
        "Judul A-Z", "Judul Z-A",
        "Artis A-Z", "Artis Z-A",
        "Terbaru Dulu", "Terlama Dulu",
        "Durasi Terpanjang", "Durasi Terpendek",
        "Ukuran Terbesar", "Ukuran Terkecil"
    )

    fun savePrefs() {
        prefs.edit()
            .putString("filter_type", filterType)
            .putString("filter_storage", filterStorage)
            .putBoolean("hide_short", hideShortMedia)
            .putString("sort_option", sortOption)
            .apply()
    }

    fun applyFilterAndSort() {
        var result = allMediaList

        result = when (filterType) {
            "Audio" -> result.filter { !it.isVideo }
            "Video" -> result.filter { it.isVideo }
            else -> result
        }

        result = when (filterStorage) {
            "Internal" -> result.filter { it.path.contains("/emulated/0/") }
            "Eksternal" -> result.filter { !it.path.contains("/emulated/0/") }
            else -> result
        }

        if (hideShortMedia) {
            result = result.filter { it.durationMs >= 60000L }
        }

        if (searchQuery.isNotBlank()) {
            result = result.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true)
            }
        }

        filteredList = when (sortOption) {
            "Judul A-Z" -> result.sortedBy { it.title.lowercase() }
            "Judul Z-A" -> result.sortedByDescending { it.title.lowercase() }
            "Artis A-Z" -> result.sortedBy { it.artist.lowercase() }
            "Artis Z-A" -> result.sortedByDescending { it.artist.lowercase() }
            "Terbaru Dulu" -> result.sortedByDescending { it.dateAdded }
            "Terlama Dulu" -> result.sortedBy { it.dateAdded }
            "Durasi Terpanjang" -> result.sortedByDescending { it.durationMs }
            "Durasi Terpendek" -> result.sortedBy { it.durationMs }
            "Ukuran Terbesar" -> result.sortedByDescending { it.sizeBytes }
            "Ukuran Terkecil" -> result.sortedBy { it.sizeBytes }
            else -> result
        }
    }

    fun buildMediaItemFromScanned(m: ScannedMedia): MediaItem {
        return MediaItem.Builder()
            .setMediaId(m.uri)
            .setUri(m.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(m.title)
                    .setArtist(m.artist)
                    .setAlbumTitle(m.album)
                    .setArtworkUri(m.albumArtUri?.let { Uri.parse(it) })
                    .build()
            )
            .build()
    }

    fun performFullScan() {
        isLoading = true
        errorMessage = null
        scope.launch {
            try {
                val scanned = MediaScanner.scanMedia(
                    context = context,
                    storageType = "Semua",
                    type = "Semua",
                    minDurationMs = 0L
                )
                allMediaList = scanned
                MediaCache.save(context, scanned)
                applyFilterAndSort()
            } catch (e: Exception) {
                errorMessage = "Gagal memindai: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    fun performIncrementalScan() {
        isRefreshing = true
        val lastScanTime = MediaCache.getLastScanTime(context)
        scope.launch {
            try {
                if (lastScanTime > 0) {
                    val newMedia = MediaScanner.scanNewMedia(context, lastScanTime)
                    if (newMedia.isNotEmpty()) {
                        val updatedList = allMediaList + newMedia
                        allMediaList = updatedList
                        MediaCache.save(context, updatedList)
                        applyFilterAndSort()
                    }
                }
            } catch (e: Exception) {
                // Abaikan error incremental
            } finally {
                isRefreshing = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) performFullScan() else errorMessage = "Izin ditolak."
    }

    val manualFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val items = uris.map { uri ->
                MediaItem.Builder()
                    .setMediaId(uri.toString())
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(uri.lastPathSegment?.substringAfterLast("/") ?: "File Manual")
                            .build()
                    ).build()
            }
            controller?.setMediaItems(items)
            controller?.prepare()
            controller?.play()
            onBack()
        }
    }

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentPlayingUri = mediaItem?.localConfiguration?.uri?.toString()
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isCurrentlyPlaying = playing
            }
        }
        controller?.addListener(listener)
        currentPlayingUri = controller?.currentMediaItem?.localConfiguration?.uri?.toString()
        isCurrentlyPlaying = controller?.isPlaying ?: false
        onDispose { controller?.removeListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (allMediaList.isEmpty()) {
            val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            val allGranted = permissions.all {
                ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            if (allGranted) {
                performFullScan()
            } else {
                permissionLauncher.launch(permissions)
            }
        } else {
            applyFilterAndSort()
            performIncrementalScan()
        }
    }

    LaunchedEffect(filterType, filterStorage, hideShortMedia, sortOption) {
        savePrefs()
        applyFilterAndSort()
    }

    LaunchedEffect(searchQuery, sortOption) { applyFilterAndSort() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Pustaka Media", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { manualFilePicker.launch("*/*") }) {
                        Icon(Icons.Default.FolderOpen, "Pilih File Manual", tint = Color.White)
                    }
                    IconButton(onClick = { performFullScan() }) {
                        Icon(Icons.Default.Refresh, "Refresh", tint = Color.White)
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, "Sort", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            modifier = Modifier.background(Color(0xFF282828))
                        ) {
                            sortOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(option, color = if (sortOption == option) MaterialTheme.colorScheme.primary else Color.White)
                                    },
                                    onClick = {
                                        sortOption = option
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Cari judul atau artis...", color = Color.Gray) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Color.Gray) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, null, tint = Color.Gray)
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color(0xFF282828)
                ),
                singleLine = true
            )

            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Semua", "Audio", "Video").forEach { mode ->
                        FilterChip(
                            selected = filterType == mode,
                            onClick = { filterType = mode },
                            label = { Text(mode, color = if (filterType == mode) Color.Black else Color.White, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                containerColor = Color(0xFF282828)
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Semua", "Internal", "Eksternal").forEach { mode ->
                        FilterChip(
                            selected = filterStorage == mode,
                            onClick = { filterStorage = mode },
                            label = { Text(mode, color = if (filterStorage == mode) Color.Black else Color.White, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                containerColor = Color(0xFF282828)
                            )
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = hideShortMedia,
                        onCheckedChange = { hideShortMedia = it },
                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                    )
                    Text("Sembunyikan media < 1 menit", color = Color.White, fontSize = 11.sp)
                }
            }

            HorizontalDivider(color = Color(0xFF282828), thickness = 1.dp)

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${filteredList.size} media", color = Color.Gray, fontSize = 12.sp)
                    if (isRefreshing) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 1.5.dp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Memeriksa file baru...", color = Color.Gray, fontSize = 10.sp)
                    }
                }
                Text("Sortir: $sortOption", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            }

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Memindai media...", color = Color.Gray, fontSize = 12.sp)
                    }
                }
            } else if (errorMessage != null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.Warning, null, tint = Color.Red, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(errorMessage!!, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            } else if (filteredList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Folder, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(if (searchQuery.isNotBlank()) "Tidak ada hasil" else "Tidak ada media", color = Color.Gray)
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { manualFilePicker.launch("*/*") }) {
                            Text("Pilih File Manual")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    items(filteredList, key = { it.id }) { media ->
                        val isThisPlaying = currentPlayingUri == media.uri

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isThisPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    val index = filteredList.indexOf(media)
                                    val items = filteredList.map { m -> buildMediaItemFromScanned(m) }
                                    controller?.setMediaItems(items, index, 0)
                                    controller?.prepare()
                                    controller?.play()
                                    scope.launch { playlistRepo.addToHistory(media) }

                                    if (media.isVideo) {
                                        onBack()
                                    }
                                }
                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                AsyncImage(
                                    model = if (media.isVideo && media.thumbnailPath != null)
                                        File(media.thumbnailPath)
                                    else media.albumArtUri,
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray),
                                    contentScale = ContentScale.Crop
                                )
                                if (isThisPlaying) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.Black.copy(alpha = 0.4f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AnimatedEqualizer(
                                            modifier = Modifier.size(24.dp),
                                            isPlaying = isCurrentlyPlaying
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        media.title,
                                        color = if (isThisPlaying) MaterialTheme.colorScheme.primary else Color.White,
                                        fontWeight = if (isThisPlaying) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isThisPlaying) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        AnimatedEqualizer(
                                            modifier = Modifier.size(14.dp),
                                            isPlaying = isCurrentlyPlaying
                                        )
                                    }
                                }
                                Text(
                                    "${media.artist} • ${formatTime(media.durationMs)} • ${formatSize(media.sizeBytes)}",
                                    color = Color.Gray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box {
                                IconButton(onClick = { expandedMenuId = media.id }) {
                                    Icon(Icons.Default.MoreVert, "Menu", tint = Color.LightGray)
                                }
                                DropdownMenu(
                                    expanded = expandedMenuId == media.id,
                                    onDismissRequest = { expandedMenuId = null },
                                    modifier = Modifier.background(Color(0xFF282828))
                                ) {
                                    // Sisipkan tepat setelah lagu yang sedang diputar
                                    DropdownMenuItem(
                                        text = { Text("Putar Berikutnya", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.PlaylistPlay, null, tint = Color.White) },
                                        onClick = {
                                            val ctrl = controller
                                            if (ctrl != null) {
                                                val item = buildMediaItemFromScanned(media)
                                                if (ctrl.mediaItemCount == 0) {
                                                    ctrl.setMediaItem(item)
                                                    ctrl.prepare()
                                                    ctrl.play()
                                                } else {
                                                    val insertIdx = (ctrl.currentMediaItemIndex + 1)
                                                        .coerceIn(0, ctrl.mediaItemCount)
                                                    ctrl.addMediaItem(insertIdx, item)
                                                }
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Disisipkan untuk diputar berikutnya: ${media.title}")
                                                }
                                            }
                                            expandedMenuId = null
                                        }
                                    )
                                    // Tambahkan ke ujung bawah antrean
                                    DropdownMenuItem(
                                        text = { Text("Tambahkan ke Antrean", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.PlaylistAdd, null, tint = Color.White) },
                                        onClick = {
                                            val ctrl = controller
                                            if (ctrl != null) {
                                                val item = buildMediaItemFromScanned(media)
                                                if (ctrl.mediaItemCount == 0) {
                                                    ctrl.setMediaItem(item)
                                                    ctrl.prepare()
                                                } else {
                                                    ctrl.addMediaItem(item)
                                                }
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Ditambahkan ke antrean: ${media.title}")
                                                }
                                            }
                                            expandedMenuId = null
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tambah ke Playlist", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.QueueMusic, null, tint = Color.White) },
                                        onClick = {
                                            addingToPlaylistMedia = media
                                            expandedMenuId = null
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tambah ke Favorit", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.Favorite, null, tint = Color(0xFFFF6B6B)) },
                                        onClick = {
                                            scope.launch {
                                                playlistRepo.toggleFavorite(media)
                                                snackbarHostState.showSnackbar("Status favorit diperbarui")
                                            }
                                            expandedMenuId = null
                                        }
                                    )
                                    HorizontalDivider(color = Color(0xFF3E3E3E))
                                    DropdownMenuItem(
                                        text = { Text("Edit Tag & Cover", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.Edit, null, tint = Color.White) },
                                        onClick = {
                                            editingMedia = media
                                            expandedMenuId = null
                                        }
                                    )
                                    HorizontalDivider(color = Color(0xFF3E3E3E))
                                    DropdownMenuItem(
                                        text = { Text("Hapus dari HP", color = Color(0xFFFF6B6B)) },
                                        leadingIcon = { Icon(Icons.Default.Delete, null, tint = Color(0xFFFF6B6B)) },
                                        onClick = {
                                            deletingMedia = media
                                            expandedMenuId = null
                                        }
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = Color(0xFF282828), thickness = 1.dp)
                    }
                }
            }
        }
    }

    editingMedia?.let { media ->
        EditTagDialog(
            media = media,
            onDismiss = { editingMedia = null },
            onSaved = {
                editingMedia = null
                scope.launch {
                    kotlinx.coroutines.delay(500)
                    performFullScan()
                }
            }
        )
    }

    addingToPlaylistMedia?.let { media ->
        AddToPlaylistDialog(
            media = media,
            repo = playlistRepo,
            onDismiss = { addingToPlaylistMedia = null }
        )
    }

    deletingMedia?.let { media ->
        AlertDialog(
            onDismissRequest = { deletingMedia = null },
            containerColor = Color(0xFF282828),
            title = { Text("Hapus File?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("Anda akan menghapus:", color = Color.White)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(media.title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("File akan dihapus PERMANEN dari HP. Tindakan ini tidak bisa dibatalkan.", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                val file = File(media.path)
                                if (file.exists()) {
                                    file.delete()
                                    performFullScan()
                                }
                            } catch (e: Exception) {
                                errorMessage = "Gagal menghapus: ${e.message}"
                            }
                            deletingMedia = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B6B))
                ) {
                    Text("Hapus Permanen", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMedia = null }) { Text("Batal", color = Color.Gray) }
            }
        )
    }
}

@Composable
fun AddToPlaylistDialog(
    media: ScannedMedia,
    repo: PlaylistRepository,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistEntity>>(emptyList()) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repo.getAllPlaylists().collect { playlists = it }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF282828),
        title = { Text("Tambah ke Playlist", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                if (playlists.isEmpty() && !showCreate) {
                    Text("Belum ada playlist. Buat baru?", color = Color.Gray)
                } else if (showCreate) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text("Nama Playlist Baru") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = MaterialTheme.colorScheme.primary
                        )
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(playlists) { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            repo.addMediaToPlaylist(pl.id, media)
                                            onDismiss()
                                        }
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.QueueMusic, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(pl.name, color = Color.White)
                            }
                            HorizontalDivider(color = Color(0xFF3E3E3E))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (showCreate) {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            scope.launch {
                                val newId = repo.createPlaylist(newPlaylistName)
                                repo.addMediaToPlaylist(newId, media)
                                onDismiss()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text("Buat & Tambah", color = Color.Black) }
            } else {
                Button(
                    onClick = { showCreate = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) { Text("Playlist Baru", color = Color.Black) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = Color.Gray) }
        }
    )
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1 -> String.format("%.1f MB", mb)
        kb >= 1 -> String.format("%.0f KB", kb)
        else -> "$bytes B"
    }
}
