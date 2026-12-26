package com.aura.player

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class LibraryTab(val title: String) {
    SEMUA("Semua"),
    AUDIO("Audio"),
    VIDEO("Video"),
    FOLDER("Folder"),
    ALBUM("Album"),
    ARTIS("Artis")
}

private data class MediaGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val representativeMedia: ScannedMedia?,
    val items: List<ScannedMedia>
)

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

    val cachedInitial = remember { MediaCache.load(context) ?: emptyList() }
    var allMediaList by remember { mutableStateOf(cachedInitial) }
    var isLoading by remember { mutableStateOf(cachedInitial.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var selectedTab by remember {
        mutableStateOf(
            runCatching {
                LibraryTab.valueOf(prefs.getString("selected_tab", LibraryTab.SEMUA.name) ?: LibraryTab.SEMUA.name)
            }.getOrDefault(LibraryTab.SEMUA)
        )
    }
    var activeGroupKey by remember { mutableStateOf<String?>(prefs.getString("active_group_key", null)) }

    var hideShortMedia by remember { mutableStateOf(prefs.getBoolean("hide_short", true)) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember { mutableStateOf(prefs.getString("sort_option", "Judul A-Z") ?: "Judul A-Z") }
    var showSortMenu by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var showFolderFilterDialog by remember { mutableStateOf(false) }
    var availableFolders by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoadingFolders by remember { mutableStateOf(false) }
    var excludedFolders by remember { mutableStateOf(FolderFilterPrefs.getExcludedFolders(context)) }

    var editingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var editingLyricsMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var deletingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var addingToPlaylistMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var expandedMenuId by remember { mutableStateOf<Long?>(null) }

    var currentPlayingUri by remember { mutableStateOf<String?>(null) }
    var lastPlayedUri by remember { mutableStateOf(prefs.getString("last_played_uri", null)) }
    var isCurrentlyPlaying by remember { mutableStateOf(false) }

    val mediaListState = rememberLazyListState()
    var hasAutoScrolled by remember { mutableStateOf(false) }

    val initialBadges = remember { LibraryBadgeCache.load(context) }
    var mediaWithLyrics by remember { mutableStateOf(initialBadges?.lrcUris ?: emptySet()) }
    var mediaWithSubtitle by remember { mutableStateOf(initialBadges?.subUris ?: emptySet()) }

    val sortOptions = listOf(
        "Judul A-Z", "Judul Z-A",
        "Artis A-Z", "Artis Z-A",
        "Terbaru Dulu", "Terlama Dulu",
        "Durasi Terpanjang", "Durasi Terpendek",
        "Ukuran Terbesar", "Ukuran Terkecil"
    )

    BackHandler(enabled = activeGroupKey != null) {
        activeGroupKey = null
        hasAutoScrolled = false
    }

    fun savePrefs() {
        prefs.edit()
            .putBoolean("hide_short", hideShortMedia)
            .putString("sort_option", sortOption)
            .putString("selected_tab", selectedTab.name)
            .putString("active_group_key", activeGroupKey)
            .apply()
    }

    fun sortMediaList(list: List<ScannedMedia>): List<ScannedMedia> {
        return when (sortOption) {
            "Judul A-Z" -> list.sortedBy { it.title.lowercase() }
            "Judul Z-A" -> list.sortedByDescending { it.title.lowercase() }
            "Artis A-Z" -> list.sortedBy { it.artist.lowercase() }
            "Artis Z-A" -> list.sortedByDescending { it.artist.lowercase() }
            "Terbaru Dulu" -> list.sortedByDescending { it.dateAdded }
            "Terlama Dulu" -> list.sortedBy { it.dateAdded }
            "Durasi Terpanjang" -> list.sortedByDescending { it.durationMs }
            "Durasi Terpendek" -> list.sortedBy { it.durationMs }
            "Ukuran Terbesar" -> list.sortedByDescending { it.sizeBytes }
            "Ukuran Terkecil" -> list.sortedBy { it.sizeBytes }
            else -> list
        }
    }

    suspend fun refreshMediaBadgesFast(list: List<ScannedMedia>) {
        withContext(Dispatchers.IO) {
            val lrcPrefs = context.getSharedPreferences("aura_saved_lyrics", Context.MODE_PRIVATE)
            val lrcSet = coroutineScope {
                list.filter { !it.isVideo }
                    .map { m ->
                        async {
                            val hasSaved = !lrcPrefs.getString(m.uri.hashCode().toString(), null).isNullOrBlank() ||
                                !lrcPrefs.getString(m.uri, null).isNullOrBlank()
                            val hasFile = fastHasLyricsCompanion(m.path)
                            if (hasSaved || hasFile) m.uri else null
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
                    .toSet()
            }

            val subSet = coroutineScope {
                list.filter { it.isVideo }
                    .map { m ->
                        async {
                            if (ExternalSubtitleLoader.hasExternalSubtitleNearby(m.path)) m.uri else null
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
                    .toSet()
            }

            val fp = LibraryBadgeCache.computeFingerprint(list)
            LibraryBadgeCache.save(context, lrcSet, subSet, fp)

            withContext(Dispatchers.Main) {
                mediaWithLyrics = lrcSet
                mediaWithSubtitle = subSet
            }
        }
    }

    val baseFilteredList by remember(allMediaList, hideShortMedia, searchQuery, sortOption) {
        derivedStateOf {
            var res = allMediaList
            if (hideShortMedia) {
                res = res.filter { it.durationMs >= 30000L }
            }
            if (searchQuery.isNotBlank()) {
                res = res.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                        it.artist.contains(searchQuery, ignoreCase = true) ||
                        it.album.contains(searchQuery, ignoreCase = true) ||
                        it.path.contains(searchQuery, ignoreCase = true)
                }
            }
            sortMediaList(res)
        }
    }

    val folderGroups by remember(baseFilteredList) {
        derivedStateOf {
            baseFilteredList
                .groupBy { media -> File(media.path).parent ?: "Penyimpanan Utama" }
                .map { (folderPath, items) ->
                    val folderName = File(folderPath).name.ifBlank { "Root Storage" }
                    val shortParent = folderPath
                        .replace("/storage/emulated/0", "Internal")
                        .substringBeforeLast("/", "")
                    MediaGroup(
                        key = "folder_$folderPath",
                        title = folderName,
                        subtitle = "${items.size} file • ${shortParent.ifBlank { "Utama" }}",
                        representativeMedia = items.firstOrNull(),
                        items = items
                    )
                }
                .sortedBy { it.title.lowercase() }
        }
    }

    val albumGroups by remember(baseFilteredList) {
        derivedStateOf {
            baseFilteredList
                .filter { !it.isVideo }
                .groupBy { it.album.trim().ifBlank { "Album Tidak Diketahui" } }
                .map { (albumName, items) ->
                    val distinctArtists = items.map { it.artist.trim() }.filter { it.isNotBlank() }.distinct()
                    val artistLabel = when {
                        distinctArtists.isEmpty() -> "Unknown Artist"
                        distinctArtists.size == 1 -> distinctArtists.first()
                        else -> "Various Artists"
                    }
                    MediaGroup(
                        key = "album_${albumName.lowercase()}",
                        title = albumName,
                        subtitle = "$artistLabel • ${items.size} lagu",
                        representativeMedia = items.firstOrNull { !it.albumArtUri.isNullOrBlank() } ?: items.firstOrNull(),
                        items = items
                    )
                }
                .sortedBy { it.title.lowercase() }
        }
    }

    val artistGroups by remember(baseFilteredList) {
        derivedStateOf {
            baseFilteredList
                .filter { !it.isVideo }
                .groupBy { it.artist.trim().ifBlank { "Artis Tidak Diketahui" } }
                .map { (artistName, items) ->
                    val albumCount = items.map { it.album.trim().lowercase() }.distinct().size
                    MediaGroup(
                        key = "artist_${artistName.lowercase()}",
                        title = artistName,
                        subtitle = "$albumCount album • ${items.size} lagu",
                        representativeMedia = items.firstOrNull { !it.albumArtUri.isNullOrBlank() } ?: items.firstOrNull(),
                        items = items
                    )
                }
                .sortedBy { it.title.lowercase() }
        }
    }

    val activeGroup by remember(activeGroupKey, folderGroups, albumGroups, artistGroups) {
        derivedStateOf {
            val key = activeGroupKey ?: return@derivedStateOf null
            (folderGroups + albumGroups + artistGroups).firstOrNull { it.key == key }
        }
    }

    val displayedMediaItems by remember(baseFilteredList, selectedTab, activeGroup, searchQuery, sortOption) {
        derivedStateOf {
            val currentGroup = activeGroup
            if (currentGroup != null) {
                sortMediaList(currentGroup.items.filter { item ->
                    searchQuery.isBlank() ||
                        item.title.contains(searchQuery, ignoreCase = true) ||
                        item.artist.contains(searchQuery, ignoreCase = true) ||
                        item.album.contains(searchQuery, ignoreCase = true)
                })
            } else {
                when (selectedTab) {
                    LibraryTab.SEMUA -> baseFilteredList
                    LibraryTab.AUDIO -> baseFilteredList.filter { !it.isVideo }
                    LibraryTab.VIDEO -> baseFilteredList.filter { it.isVideo }
                    else -> emptyList()
                }
            }
        }
    }

    LaunchedEffect(displayedMediaItems, currentPlayingUri, lastPlayedUri, isLoading, selectedTab, activeGroupKey) {
        if (!isLoading && displayedMediaItems.isNotEmpty() && !hasAutoScrolled) {
            val targetUri = currentPlayingUri ?: lastPlayedUri
            if (!targetUri.isNullOrBlank()) {
                val targetIndex = displayedMediaItems.indexOfFirst { it.uri == targetUri }
                if (targetIndex >= 0) {
                    mediaListState.scrollToItem((targetIndex - 2).coerceAtLeast(0))
                    hasAutoScrolled = true
                }
            }
        }
    }

    suspend fun buildMediaItemWithLatestCover(m: ScannedMedia): MediaItem {
        val override = TagEditor.getSavedOverride(context, m.path, m.uri)
        val resolvedArtworkUri: Uri? = when {
            !override?.coverFilePath.isNullOrBlank() && File(override!!.coverFilePath!!).exists() ->
                Uri.fromFile(File(override.coverFilePath!!))
            !override?.coverUri.isNullOrBlank() -> Uri.parse(override!!.coverUri)
            !m.albumArtUri.isNullOrBlank() -> Uri.parse(m.albumArtUri)
            else -> null
        }

        return MediaItem.Builder()
            .setMediaId(m.uri)
            .setUri(m.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(override?.title?.takeIf { it.isNotBlank() } ?: m.title)
                    .setArtist(override?.artist?.takeIf { it.isNotBlank() } ?: m.artist)
                    .setAlbumTitle(override?.album?.takeIf { it.isNotBlank() } ?: m.album)
                    .setArtworkUri(resolvedArtworkUri)
                    .build()
            )
            .build()
    }

    fun playMediaList(list: List<ScannedMedia>, startIndex: Int, shuffle: Boolean = false) {
        if (list.isEmpty()) return
        val ctrl = controller
        if (ctrl == null) {
            scope.launch {
                snackbarHostState.showSnackbar("Pemutar belum siap, coba ketuk sekali lagi")
            }
            return
        }

        val safeIndex = startIndex.coerceIn(0, list.lastIndex)
        val chosen = list[safeIndex]
        lastPlayedUri = chosen.uri
        prefs.edit().putString("last_played_uri", chosen.uri).apply()

        scope.launch {
            try {
                val items = withContext(Dispatchers.IO) {
                    list.map { m ->
                        try {
                            buildMediaItemWithLatestCover(m)
                        } catch (_: Exception) {
                            MediaItem.Builder()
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
                    }
                }

                ctrl.shuffleModeEnabled = shuffle
                ctrl.setMediaItems(items, safeIndex, 0L)
                ctrl.prepare()
                ctrl.play()

                playlistRepo.addToHistory(chosen)
                if (chosen.isVideo) onBack()
            } catch (e: Exception) {
                snackbarHostState.showSnackbar("Gagal memutar: ${e.message ?: "kesalahan tidak diketahui"}")
            }
        }
    }

    fun performManualScan() {
        isRefreshing = true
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
                refreshMediaBadgesFast(scanned)
                snackbarHostState.showSnackbar("Pindai selesai: ${scanned.size} media")
            } catch (e: Exception) {
                errorMessage = "Gagal memindai: ${e.message}"
            } finally {
                isLoading = false
                isRefreshing = false
            }
        }
    }

    fun performFastSync() {
        val lastScanTime = MediaCache.getLastScanTime(context)
        val currentFp = LibraryBadgeCache.computeFingerprint(allMediaList)
        val needsBadgeScan = initialBadges == null || initialBadges.mediaFingerprint != currentFp

        isRefreshing = needsBadgeScan
        scope.launch {
            try {
                if (needsBadgeScan && allMediaList.isNotEmpty()) {
                    refreshMediaBadgesFast(allMediaList)
                }
                if (lastScanTime > 0 && allMediaList.isNotEmpty()) {
                    val newMedia = MediaScanner.scanNewMedia(context, lastScanTime)
                    if (newMedia.isNotEmpty()) {
                        val existingUris = allMediaList.map { it.uri }.toSet()
                        val uniqueNew = newMedia.filterNot { it.uri in existingUris }
                        if (uniqueNew.isNotEmpty()) {
                            val updatedList = allMediaList + uniqueNew
                            allMediaList = updatedList
                            MediaCache.save(context, updatedList)
                            refreshMediaBadgesFast(updatedList)
                        }
                    }
                } else if (allMediaList.isEmpty()) {
                    performManualScan()
                }
            } catch (_: Exception) {
            } finally {
                isLoading = false
                isRefreshing = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) performManualScan() else errorMessage = "Izin akses media ditolak."
    }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            scope.launch {
                snackbarHostState.showSnackbar("File berhasil dihapus permanen")
                performManualScan()
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Penghapusan dibatalkan")
            }
        }
        deletingMedia = null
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
                val uri = mediaItem?.localConfiguration?.uri?.toString()
                currentPlayingUri = uri
                if (!uri.isNullOrBlank()) {
                    lastPlayedUri = uri
                    prefs.edit().putString("last_played_uri", uri).apply()
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isCurrentlyPlaying = playing
            }
        }
        controller?.addListener(listener)
        val initialUri = controller?.currentMediaItem?.localConfiguration?.uri?.toString()
        currentPlayingUri = initialUri
        if (!initialUri.isNullOrBlank()) {
            lastPlayedUri = initialUri
            prefs.edit().putString("last_played_uri", initialUri).apply()
        }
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
                performManualScan()
            } else {
                isLoading = false
                permissionLauncher.launch(permissions)
            }
        } else {
            performFastSync()
        }
    }

    LaunchedEffect(hideShortMedia, sortOption, selectedTab, activeGroupKey) {
        savePrefs()
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 88.dp)
            )
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = activeGroup?.title ?: "Pustaka Media",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (activeGroup != null) {
                            Text(
                                text = activeGroup!!.subtitle,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 11.sp
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (activeGroupKey != null) {
                            activeGroupKey = null
                            hasAutoScrolled = false
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { manualFilePicker.launch("*/*") }) {
                        Icon(Icons.Default.FolderOpen, "Pilih File Manual", tint = Color.White)
                    }
                    IconButton(onClick = { performManualScan() }) {
                        Icon(Icons.Default.Refresh, "Scan Manual", tint = Color.White)
                    }
                    IconButton(onClick = { showFilterDialog = true }) {
                        Icon(
                            Icons.Default.FilterList,
                            "Sembunyikan < 30 Detik",
                            tint = if (hideShortMedia || excludedFolders.isNotEmpty()) MaterialTheme.colorScheme.primary else Color.White
                        )
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, "Urutkan", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            modifier = Modifier.background(Color(0xFF282828))
                        ) {
                            sortOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            option,
                                            color = if (sortOption == option) MaterialTheme.colorScheme.primary else Color.White
                                        )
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                placeholder = { Text("Cari lagu, video, folder, album, artis...", color = Color.Gray, fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Color.Gray) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, null, tint = Color.Gray)
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = Color(0xFF1C1C1C),
                    unfocusedContainerColor = Color(0xFF1C1C1C),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color(0xFF2C2C2C)
                ),
                singleLine = true
            )

            if (activeGroupKey == null) {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab.ordinal,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    edgePadding = 16.dp,
                    indicator = { tabPositions ->
                        if (selectedTab.ordinal < tabPositions.size) {
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab.ordinal]),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    divider = { HorizontalDivider(color = Color(0xFF282828)) }
                ) {
                    LibraryTab.entries.forEach { tab ->
                        val isSelected = selectedTab == tab
                        Tab(
                            selected = isSelected,
                            onClick = {
                                selectedTab = tab
                                hasAutoScrolled = false
                            },
                            text = {
                                Text(
                                    text = tab.title,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.sp
                                )
                            }
                        )
                    }
                }
            }

            val isGroupView = activeGroupKey == null && (
                selectedTab == LibraryTab.FOLDER ||
                    selectedTab == LibraryTab.ALBUM ||
                    selectedTab == LibraryTab.ARTIS
                )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val countLabel = when {
                        activeGroup != null -> "${displayedMediaItems.size} item"
                        selectedTab == LibraryTab.FOLDER -> "${folderGroups.size} folder"
                        selectedTab == LibraryTab.ALBUM -> "${albumGroups.size} album"
                        selectedTab == LibraryTab.ARTIS -> "${artistGroups.size} artis"
                        else -> "${displayedMediaItems.size} media"
                    }
                    Text(countLabel, color = Color.Gray, fontSize = 12.sp)
                    if (isRefreshing) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 1.5.dp
                        )
                    }
                }

                if (!isGroupView && displayedMediaItems.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { playMediaList(displayedMediaItems, 0, shuffle = false) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.Black
                            )
                        ) {
                            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Putar Semua", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        FilledTonalButton(
                            onClick = {
                                val randomStart = (0 until displayedMediaItems.size).random()
                                playMediaList(displayedMediaItems, randomStart, shuffle = true)
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFF282828),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.Shuffle, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Acak", fontSize = 11.sp)
                        }
                    }
                } else {
                    Text("Urut: $sortOption", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 3.dp
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Memuat Pustaka Media",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Harap sabar sejenak, kami sedang menyusun koleksi musik dan video Anda agar pengalaman memutar media terasa lebih nyaman.",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (errorMessage != null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(Icons.Default.Warning, null, tint = Color.Red, modifier = Modifier.size(56.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(errorMessage!!, color = Color.White, textAlign = TextAlign.Center)
                    }
                }
            } else if (isGroupView) {
                val groups = when (selectedTab) {
                    LibraryTab.FOLDER -> folderGroups
                    LibraryTab.ALBUM -> albumGroups
                    LibraryTab.ARTIS -> artistGroups
                    else -> emptyList()
                }

                if (groups.isEmpty()) {
                    EmptyLibraryPlaceholder(searchQuery = searchQuery, onManualPick = { manualFilePicker.launch("*/*") })
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 88.dp)
                    ) {
                        items(groups, key = { it.key }) { group ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        activeGroupKey = group.key
                                        hasAutoScrolled = false
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GroupCoverThumbnail(
                                    group = group,
                                    selectedTab = selectedTab,
                                    refreshKey = allMediaList.hashCode()
                                )

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = group.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = group.subtitle,
                                        color = Color.Gray,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(onClick = { playMediaList(group.items, 0, shuffle = false) }) {
                                    Icon(
                                        Icons.Default.PlayCircleFilled,
                                        contentDescription = "Putar Grup",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = Color(0xFF222222), thickness = 1.dp)
                        }
                    }
                }
            } else if (displayedMediaItems.isEmpty()) {
                EmptyLibraryPlaceholder(searchQuery = searchQuery, onManualPick = { manualFilePicker.launch("*/*") })
            } else {
                LazyColumn(
                    state = mediaListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(displayedMediaItems, key = { "${it.id}_${it.uri}" }) { media ->
                        val isThisPlaying = currentPlayingUri == media.uri
                        val hasLrc = !media.isVideo && mediaWithLyrics.contains(media.uri)
                        val hasSub = media.isVideo && mediaWithSubtitle.contains(media.uri)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isThisPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    val idx = displayedMediaItems.indexOf(media)
                                    playMediaList(displayedMediaItems, idx, shuffle = false)
                                }
                                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaCoverThumbnail(
                                media = media,
                                isThisPlaying = isThisPlaying,
                                isCurrentlyPlaying = isCurrentlyPlaying,
                                refreshKey = allMediaList.hashCode()
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = media.title,
                                        color = if (isThisPlaying) MaterialTheme.colorScheme.primary else Color.White,
                                        fontWeight = if (isThisPlaying) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (hasLrc) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .background(Color(0xFF2196F3).copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                                                .border(0.7.dp, Color(0xFF64B5F6), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "LRC",
                                                color = Color(0xFF64B5F6),
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    if (hasSub) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .background(Color(0xFF64B5F6).copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                                                .border(0.7.dp, Color(0xFF64B5F6), RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "SUB",
                                                color = Color(0xFF64B5F6),
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    if (isThisPlaying) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        AnimatedEqualizer(
                                            modifier = Modifier.size(14.dp),
                                            isPlaying = isCurrentlyPlaying
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${media.artist} • ${formatTime(media.durationMs)} • ${formatSize(media.sizeBytes)}",
                                    color = Color.Gray,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
                                    DropdownMenuItem(
                                        text = { Text("Putar Berikutnya", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.PlaylistPlay, null, tint = Color.White) },
                                        onClick = {
                                            val ctrl = controller
                                            if (ctrl != null) {
                                                scope.launch {
                                                    val item = buildMediaItemWithLatestCover(media)
                                                    if (ctrl.mediaItemCount == 0) {
                                                        ctrl.setMediaItem(item)
                                                        ctrl.prepare()
                                                        ctrl.play()
                                                    } else {
                                                        val insertIdx = (ctrl.currentMediaItemIndex + 1)
                                                            .coerceIn(0, ctrl.mediaItemCount)
                                                        ctrl.addMediaItem(insertIdx, item)
                                                    }
                                                    snackbarHostState.showSnackbar("Disisipkan berikutnya: ${media.title}")
                                                }
                                            }
                                            expandedMenuId = null
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Tambahkan ke Antrean", color = Color.White) },
                                        leadingIcon = { Icon(Icons.Default.PlaylistAdd, null, tint = Color.White) },
                                        onClick = {
                                            val ctrl = controller
                                            if (ctrl != null) {
                                                scope.launch {
                                                    val item = buildMediaItemWithLatestCover(media)
                                                    if (ctrl.mediaItemCount == 0) {
                                                        ctrl.setMediaItem(item)
                                                        ctrl.prepare()
                                                    } else {
                                                        ctrl.addMediaItem(item)
                                                    }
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
                                                snackbarHostState.showSnackbar("Status favorit diperbarui: ${media.title}")
                                            }
                                            expandedMenuId = null
                                        }
                                    )
                                    if (!media.isVideo) {
                                        HorizontalDivider(color = Color(0xFF3E3E3E))
                                        DropdownMenuItem(
                                            text = { Text("Edit Lirik (.LRC)", color = Color.White) },
                                            leadingIcon = { Icon(Icons.Default.Subtitles, null, tint = Color(0xFF64B5F6)) },
                                            onClick = {
                                                editingLyricsMedia = media
                                                expandedMenuId = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Edit Tag & Cover", color = Color.White) },
                                            leadingIcon = { Icon(Icons.Default.Edit, null, tint = Color.White) },
                                            onClick = {
                                                editingMedia = media
                                                expandedMenuId = null
                                            }
                                        )
                                    }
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
                        HorizontalDivider(color = Color(0xFF222222), thickness = 1.dp)
                    }
                }
            }
        }
    }

    if (showFilterDialog) {
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            containerColor = Color(0xFF242424),
            title = { Text("Filter Pustaka", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { hideShortMedia = !hideShortMedia },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = hideShortMedia,
                            onCheckedChange = { hideShortMedia = it },
                            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sembunyikan audio/video pendek (< 30 detik)", color = Color.White, fontSize = 13.sp)
                    }

                    HorizontalDivider(color = Color(0xFF383838))

                    OutlinedButton(
                        onClick = {
                            showFilterDialog = false
                            excludedFolders = FolderFilterPrefs.getExcludedFolders(context)
                            showFolderFilterDialog = true
                            isLoadingFolders = true
                            scope.launch {
                                availableFolders = MediaScanner.scanAllMediaFolders(context)
                                isLoadingFolders = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.FolderOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (excludedFolders.isEmpty()) {
                                "Kelola Folder (Semua Tampil)"
                            } else {
                                "Kelola Folder (${excludedFolders.size} Disembunyikan)"
                            },
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilterDialog = false }) {
                    Text("Selesai", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showFolderFilterDialog) {
        var tempExcluded by remember(excludedFolders) { mutableStateOf(excludedFolders) }

        AlertDialog(
            onDismissRequest = { showFolderFilterDialog = false },
            containerColor = Color(0xFF242424),
            title = {
                Column {
                    Text("Kelola Folder", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Hapus centang untuk menyembunyikan folder dari Pustaka",
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                }
            },
            text = {
                if (isLoadingFolders) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else if (availableFolders.isEmpty()) {
                    Text("Tidak ada folder media ditemukan.", color = Color.Gray, fontSize = 13.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(availableFolders, key = { it }) { folderPath ->
                            val isIncluded = folderPath !in tempExcluded
                            val folderName = File(folderPath).name.ifBlank { "Root Storage" }
                            val shortPath = folderPath.replace("/storage/emulated/0", "Internal")

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        tempExcluded = if (isIncluded) {
                                            tempExcluded + folderPath
                                        } else {
                                            tempExcluded - folderPath
                                        }
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isIncluded,
                                    onCheckedChange = { checked ->
                                        tempExcluded = if (checked) {
                                            tempExcluded - folderPath
                                        } else {
                                            tempExcluded + folderPath
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folderName,
                                        color = if (isIncluded) Color.White else Color.Gray,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = shortPath,
                                        color = Color.DarkGray,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = Color(0xFF333333))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        excludedFolders = tempExcluded
                        FolderFilterPrefs.setExcludedFolders(context, tempExcluded)
                        showFolderFilterDialog = false
                        activeGroupKey = null
                        hasAutoScrolled = false
                        performManualScan()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Simpan", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFolderFilterDialog = false }) {
                    Text("Batal", color = Color.Gray)
                }
            }
        )
    }

    editingMedia?.let { media ->
        EditTagDialog(
            media = media,
            controller = controller,
            onDismiss = { editingMedia = null },
            onSaved = { msg ->
                editingMedia = null
                scope.launch {
                    snackbarHostState.showSnackbar(msg)
                    delay(250)
                    MediaCache.load(context)?.let { refreshedCache ->
                        if (refreshedCache.isNotEmpty()) {
                            allMediaList = refreshedCache
                        }
                    }
                    performFastSync()
                }
            }
        )
    }

    editingLyricsMedia?.let { media ->
        LyricsEditorDialog(
            mediaUri = media.uri,
            title = media.title,
            artist = media.artist,
            controller = controller,
            repository = playlistRepo,
            onDismiss = { editingLyricsMedia = null },
            onSaved = {
                editingLyricsMedia = null
                LibraryBadgeCache.markLrcUri(context, media.uri, true)
                mediaWithLyrics = mediaWithLyrics + media.uri
                scope.launch {
                    snackbarHostState.showSnackbar("Lirik disimpan untuk ${media.title}")
                    refreshMediaBadgesFast(allMediaList)
                }
            }
        )
    }

    addingToPlaylistMedia?.let { media ->
        AddToPlaylistDialog(
            media = media,
            repo = playlistRepo,
            onDismiss = { addingToPlaylistMedia = null },
            onFeedback = { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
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
                                val targetUri = Uri.parse(media.uri)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && media.uri.startsWith("content://")) {
                                    val pendingIntent = MediaStore.createDeleteRequest(
                                        context.contentResolver,
                                        listOf(targetUri)
                                    )
                                    deleteRequestLauncher.launch(
                                        IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                    )
                                } else {
                                    val file = File(media.path)
                                    if (file.exists()) {
                                        file.delete()
                                    }
                                    runCatching {
                                        context.contentResolver.delete(targetUri, null, null)
                                    }
                                    if (media.path.isNotBlank()) {
                                        MediaScannerConnection.scanFile(
                                            context,
                                            arrayOf(media.path),
                                            null,
                                            null
                                        )
                                    }
                                    snackbarHostState.showSnackbar("File berhasil dihapus permanen")
                                    performManualScan()
                                    deletingMedia = null
                                }
                            } catch (e: Exception) {
                                errorMessage = "Gagal menghapus: ${e.message}"
                                deletingMedia = null
                            }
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

private fun fastHasLyricsCompanion(audioPath: String): Boolean {
    if (audioPath.isBlank()) return false
    val audioFile = File(audioPath)
    val baseName = audioFile.nameWithoutExtension
    if (baseName.isBlank()) return false

    val parent = audioFile.parentFile
    if (parent != null && (
            File(parent, "$baseName.lrc").exists() ||
                File(parent, "$baseName.txt").exists() ||
                File(parent, "Lyrics/$baseName.lrc").exists()
            )
    ) {
        return true
    }

    val root = Environment.getExternalStorageDirectory()
    return listOf("Music/Lyrics", "Lyrics", "AuraPlayer/Lyrics").any { rel ->
        File(root, "$rel/$baseName.lrc").exists()
    }
}

@Composable
private fun GroupCoverThumbnail(
    group: MediaGroup,
    selectedTab: LibraryTab,
    refreshKey: Int
) {
    val context = LocalContext.current
    val rep = group.representativeMedia
    var resolvedModel by remember(group.key, rep?.albumArtUri, refreshKey) {
        mutableStateOf<Any?>(rep?.albumArtUri)
    }

    LaunchedEffect(group.key, rep?.path, rep?.uri, rep?.albumArtUri, refreshKey) {
        if (rep != null && selectedTab != LibraryTab.FOLDER) {
            resolvedModel = TagEditor.resolveCoverModel(
                context = context,
                filePath = rep.path,
                mediaUri = rep.uri,
                fallbackUri = rep.albumArtUri?.let { Uri.parse(it) }
            )
        } else {
            resolvedModel = null
        }
    }

    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(if (selectedTab == LibraryTab.ARTIS) CircleShape else RoundedCornerShape(12.dp))
            .background(Color(0xFF252525))
            .border(
                1.dp,
                Color(0xFF353535),
                if (selectedTab == LibraryTab.ARTIS) CircleShape else RoundedCornerShape(12.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (resolvedModel != null && selectedTab != LibraryTab.FOLDER) {
            AsyncImage(
                model = resolvedModel,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            val icon = when (selectedTab) {
                LibraryTab.FOLDER -> Icons.Default.Folder
                LibraryTab.ALBUM -> Icons.Default.Album
                else -> Icons.Default.Person
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun MediaCoverThumbnail(
    media: ScannedMedia,
    isThisPlaying: Boolean,
    isCurrentlyPlaying: Boolean,
    refreshKey: Int
) {
    val context = LocalContext.current
    var resolvedModel by remember(media.id, media.albumArtUri, refreshKey) {
        mutableStateOf<Any?>(
            if (media.isVideo && media.thumbnailPath != null) File(media.thumbnailPath)
            else media.albumArtUri
        )
    }

    LaunchedEffect(media.id, media.path, media.uri, media.albumArtUri, refreshKey) {
        val fallback = if (media.isVideo && media.thumbnailPath != null) {
            Uri.fromFile(File(media.thumbnailPath))
        } else {
            media.albumArtUri?.let { Uri.parse(it) }
        }
        resolvedModel = TagEditor.resolveCoverModel(
            context = context,
            filePath = media.path,
            mediaUri = media.uri,
            fallbackUri = fallback
        )
    }

    Box {
        AsyncImage(
            model = resolvedModel,
            contentDescription = null,
            placeholder = painterResource(id = R.drawable.default_cover),
            error = painterResource(id = R.drawable.default_cover),
            fallback = painterResource(id = R.drawable.default_cover),
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF242424)),
            contentScale = ContentScale.Crop
        )

        if (media.isVideo && !isThisPlaying) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
            Text("VIDEO", color = MaterialTheme.colorScheme.primary, fontSize = 8.sp, fontWeight = FontWeight.Bold)

            }
        }

        if (isThisPlaying) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                AnimatedEqualizer(
                    modifier = Modifier.size(24.dp),
                    isPlaying = isCurrentlyPlaying
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(
    searchQuery: String,
    onManualPick: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.LibraryMusic, null, tint = Color.Gray, modifier = Modifier.size(60.dp))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (searchQuery.isNotBlank()) "Tidak ada hasil untuk \"$searchQuery\"" else "Belum ada media ditemukan",
                color = Color.Gray,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onManualPick,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("Pilih File Manual", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    media: ScannedMedia,
    repo: PlaylistRepository,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit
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
                                            onFeedback("Ditambahkan ke playlist \"${pl.name}\"")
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
                                onFeedback("Playlist \"$newPlaylistName\" dibuat & media ditambahkan")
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
