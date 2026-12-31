package com.aura.player

import android.Manifest
import android.app.Activity
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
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
import androidx.media3.session.SessionCommand
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LibraryTab(@StringRes val titleResId: Int) {
    SEMUA(R.string.lib_tab_all),
    AUDIO(R.string.lib_tab_audio),
    VIDEO(R.string.lib_tab_video),
    FOLDER(R.string.lib_tab_folder),
    ALBUM(R.string.lib_tab_album),
    ARTIS(R.string.lib_tab_artist)
}

private data class MediaGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val representativeMedia: ScannedMedia?,
    val items: List<ScannedMedia>
)

private data class ExtendedMediaInfo(
    val fileName: String,
    val displayPath: String,
    val format: String,
    val mimeType: String?,
    val genre: String?,
    val year: String?,
    val trackNumber: String?,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val resolution: String?,
    val dateModified: String?
)

@StringRes
private fun sortOptionLabelRes(key: String): Int = when (key) {
    "Judul A-Z" -> R.string.lib_sort_title_asc
    "Judul Z-A" -> R.string.lib_sort_title_desc
    "Artis A-Z" -> R.string.lib_sort_artist_asc
    "Artis Z-A" -> R.string.lib_sort_artist_desc
    "Terbaru Dulu" -> R.string.lib_sort_newest
    "Terlama Dulu" -> R.string.lib_sort_oldest
    "Durasi Terpanjang" -> R.string.lib_sort_longest
    "Durasi Terpendek" -> R.string.lib_sort_shortest
    "Ukuran Terbesar" -> R.string.lib_sort_largest
    "Ukuran Terkecil" -> R.string.lib_sort_smallest
    else -> R.string.lib_sort_title_asc
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    controller: MediaController?,
    onBack: () -> Unit,
    onOpenKaraoke: ((ScannedMedia) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("aura_library_prefs", Context.MODE_PRIVATE) }
    val playlistRepo = remember { PlaylistRepository(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val backgroundColor = MaterialTheme.colorScheme.background
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val bodyColor = onBackgroundColor.copy(alpha = 0.78f)
    val mutedColor = onBackgroundColor.copy(alpha = 0.62f)
    val subtleMutedColor = onSurfaceColor.copy(alpha = 0.45f)
    val dividerColor = onBackgroundColor.copy(alpha = 0.12f)
    val fieldBorderColor = onBackgroundColor.copy(alpha = 0.18f)

    val badgeBlue = Color(0xFF64B5F6)
    val badgeBlueBg = Color(0xFF2196F3).copy(alpha = 0.22f)

    val cachedInitial = remember { MediaCache.load(context) ?: emptyList() }
    var allMediaList by remember { mutableStateOf(cachedInitial) }
    var isLoading by remember { mutableStateOf(cachedInitial.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshStatusText by remember { mutableStateOf("Sedang memindai media baru...") }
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

    var infoMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var editingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var editingLyricsMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var ringtoneMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var deletingMedia by remember { mutableStateOf<ScannedMedia?>(null) }
    var pendingDeleteMedia by remember { mutableStateOf<ScannedMedia?>(null) }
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

    BackHandler(enabled = activeGroupKey != null && !isRefreshing) {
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

    // Hapus satu item langsung dari daftar, cache, badge, dan antrean pemutar (tanpa scan ulang)
    fun removeDeletedMediaLocally(target: ScannedMedia) {
        val updatedList = allMediaList.filterNot { it.uri == target.uri && it.id == target.id }
        allMediaList = updatedList
        mediaWithLyrics = mediaWithLyrics - target.uri
        mediaWithSubtitle = mediaWithSubtitle - target.uri

        if (lastPlayedUri == target.uri) {
            lastPlayedUri = null
            prefs.edit().remove("last_played_uri").apply()
        }

        // Bersihkan juga dari antrean pemutar aktif jika lagu yang dihapus sedang ada di queue
        controller?.let { ctrl ->
            for (i in ctrl.mediaItemCount - 1 downTo 0) {
                val itemUri = ctrl.getMediaItemAt(i).localConfiguration?.uri?.toString()
                if (itemUri == target.uri) {
                    ctrl.removeMediaItem(i)
                }
            }
        }

        scope.launch {
            withContext(Dispatchers.IO) {
                if (target.isVideo) {
                    MediaScanner.deleteVideoThumbnailCache(context, target.id)
                }
                val lrcPrefs = context.getSharedPreferences("aura_saved_lyrics", Context.MODE_PRIVATE)
                lrcPrefs.edit()
                    .remove(target.uri.hashCode().toString())
                    .remove(target.uri)
                    .apply()
                MediaCache.save(context, updatedList)
                val fp = LibraryBadgeCache.computeFingerprint(updatedList)
                LibraryBadgeCache.save(context, mediaWithLyrics, mediaWithSubtitle, fp)
            }
            snackbarHostState.showSnackbar(context.getString(R.string.lib_delete_success))
        }
    }

    val baseFilteredList by remember(allMediaList, hideShortMedia, searchQuery, sortOption, excludedFolders) {
        derivedStateOf {
            var res = allMediaList
            if (excludedFolders.isNotEmpty()) {
                res = res.filterNot { FolderFilterPrefs.isPathExcluded(it.path, excludedFolders) }
            }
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
                .groupBy { media -> File(media.path).parent ?: context.getString(R.string.lib_main_storage) }
                .map { (folderPath, items) ->
                    val folderName = File(folderPath).name.ifBlank { context.getString(R.string.lib_root_storage) }
                    val shortParent = folderPath
                        .replace("/storage/emulated/0", "Internal")
                        .substringBeforeLast("/", "")
                    MediaGroup(
                        key = "folder_$folderPath",
                        title = folderName,
                        subtitle = context.getString(
                            R.string.lib_folder_subtitle,
                            items.size,
                            shortParent.ifBlank { context.getString(R.string.lib_main_parent) }
                        ),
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
                .groupBy { it.album.trim().ifBlank { context.getString(R.string.lib_unknown_album) } }
                .map { (albumName, items) ->
                    val distinctArtists = items.map { it.artist.trim() }.filter { it.isNotBlank() }.distinct()
                    val artistLabel = when {
                        distinctArtists.isEmpty() -> context.getString(R.string.queue_unknown_artist)
                        distinctArtists.size == 1 -> distinctArtists.first()
                        else -> context.getString(R.string.lib_various_artists)
                    }
                    MediaGroup(
                        key = "album_${albumName.lowercase()}",
                        title = albumName,
                        subtitle = context.getString(R.string.lib_album_subtitle, artistLabel, items.size),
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
                .groupBy { it.artist.trim().ifBlank { context.getString(R.string.queue_unknown_artist) } }
                .map { (artistName, items) ->
                    val albumCount = items.map { it.album.trim().lowercase() }.distinct().size
                    MediaGroup(
                        key = "artist_${artistName.lowercase()}",
                        title = artistName,
                        subtitle = context.getString(R.string.lib_artist_subtitle, albumCount, items.size),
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
                snackbarHostState.showSnackbar(context.getString(R.string.lib_player_not_ready))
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

                // Kembalikan mode ke INTERNAL agar queue internal disimpan normal kembali
                val modeBundle = Bundle().apply { putBoolean("is_external", false) }
                ctrl.sendCustomCommand(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY), modeBundle)

                ctrl.shuffleModeEnabled = shuffle
                ctrl.setMediaItems(items, safeIndex, 0L)
                ctrl.prepare()
                ctrl.play()

                playlistRepo.addToHistory(chosen)
                if (chosen.isVideo) onBack()
            } catch (e: Exception) {
                val detail = e.message ?: context.getString(R.string.lib_unknown_error)
                snackbarHostState.showSnackbar(context.getString(R.string.lib_play_error, detail))
            }
        }
    }

    // Full scan (dipakai saat pustaka masih kosong atau filter folder berubah)
    fun performManualScan() {
        isRefreshing = true
        refreshStatusText = "Sedang memindai seluruh media..."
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
                snackbarHostState.showSnackbar(context.getString(R.string.lib_scan_done, scanned.size))
            } catch (e: Exception) {
                errorMessage = context.getString(R.string.lib_scan_error, e.message ?: "")
            } finally {
                isLoading = false
                isRefreshing = false
            }
        }
    }

    // Scan inkremental untuk tombol Pindai pojok kanan atas (cepat & bersihkan jejak file mati)
    fun performIncrementalScan() {
        if (isRefreshing) return
        val lastScanTime = MediaCache.getLastScanTime(context)
        if (allMediaList.isEmpty() || lastScanTime <= 0L) {
            performManualScan()
            return
        }

        isRefreshing = true
        refreshStatusText = "Sedang memindai media baru... mohon tunggu sebentar."
        errorMessage = null

        scope.launch {
            try {
                val (cleanedExisting, removedItems) = withContext(Dispatchers.IO) {
                    val kept = mutableListOf<ScannedMedia>()
                    val removed = mutableListOf<ScannedMedia>()
                    for (item in allMediaList) {
                        if (item.path.isBlank() || File(item.path).exists()) {
                            kept.add(item)
                        } else {
                            removed.add(item)
                        }
                    }
                    if (removed.isNotEmpty()) {
                        val lrcPrefs = context.getSharedPreferences("aura_saved_lyrics", Context.MODE_PRIVATE)
                        val lrcEditor = lrcPrefs.edit()
                        removed.forEach { dead ->
                            if (dead.isVideo) {
                                MediaScanner.deleteVideoThumbnailCache(context, dead.id)
                            }
                            lrcEditor.remove(dead.uri.hashCode().toString())
                            lrcEditor.remove(dead.uri)
                        }
                        lrcEditor.apply()
                    }
                    kept to removed
                }
                val removedCount = removedItems.size

                val newMedia = MediaScanner.scanNewMedia(context, lastScanTime)
                val existingUris = cleanedExisting.map { it.uri }.toSet()
                val uniqueNew = newMedia.filterNot { it.uri in existingUris }

                val updatedList = if (uniqueNew.isNotEmpty()) {
                    cleanedExisting + uniqueNew
                } else {
                    cleanedExisting
                }

                if (uniqueNew.isNotEmpty() || removedCount > 0) {
                    allMediaList = updatedList
                    MediaCache.save(context, updatedList)
                    refreshMediaBadgesFast(updatedList)
                }

                val summaryMessage = when {
                    uniqueNew.isNotEmpty() && removedCount > 0 ->
                        "Scan selesai: ${uniqueNew.size} media baru ditambahkan, $removedCount file dihapus dibersihkan."
                    uniqueNew.isNotEmpty() ->
                        "Scan selesai: ${uniqueNew.size} media baru ditemukan."
                    removedCount > 0 ->
                        "Scan selesai: $removedCount file lama dibersihkan, tidak ada media baru."
                    else ->
                        "Scan selesai: tidak ada media baru."
                }
                snackbarHostState.showSnackbar(summaryMessage)
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.lib_scan_error, e.message ?: "")
                )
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
        if (needsBadgeScan) {
            refreshStatusText = "Menyinkronkan info lirik & subtitle..."
        }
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
        if (allGranted) performManualScan()
        else errorMessage = context.getString(R.string.lib_perm_denied)
    }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val target = pendingDeleteMedia
        pendingDeleteMedia = null
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            removeDeletedMediaLocally(target)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.lib_delete_cancelled))
            }
        }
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
                            .setTitle(
                                uri.lastPathSegment?.substringAfterLast("/")
                                    ?: context.getString(R.string.lib_manual_file_title)
                            )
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

    Box(modifier = Modifier.fillMaxSize()) {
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
                                text = activeGroup?.title ?: stringResource(R.string.lib_title),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (activeGroup != null) {
                                Text(
                                    text = activeGroup!!.subtitle,
                                    color = primaryColor,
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
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                stringResource(R.string.battery_back_cd),
                                tint = onBackgroundColor
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { manualFilePicker.launch("*/*") }) {
                            Icon(
                                Icons.Default.FolderOpen,
                                stringResource(R.string.lib_pick_manual_cd),
                                tint = onBackgroundColor
                            )
                        }
                        FilledTonalButton(
                            onClick = { performIncrementalScan() },
                            enabled = !isRefreshing && !isLoading,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = primaryColor.copy(alpha = 0.16f),
                                contentColor = primaryColor
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.DocumentScanner,
                                contentDescription = stringResource(R.string.lib_scan_manual_cd),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Pindai", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = { showFilterDialog = true }) {
                            Icon(
                                Icons.Default.FilterList,
                                stringResource(R.string.lib_filter_cd),
                                tint = if (hideShortMedia || excludedFolders.isNotEmpty()) primaryColor else onBackgroundColor
                            )
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(
                                    Icons.Default.Sort,
                                    stringResource(R.string.lib_sort_cd),
                                    tint = onBackgroundColor
                                )
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                modifier = Modifier.background(surfaceColor)
                            ) {
                                sortOptions.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(sortOptionLabelRes(option)),
                                                color = if (sortOption == option) primaryColor else onSurfaceColor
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
                        titleContentColor = onBackgroundColor
                    )
                )
            },
            containerColor = backgroundColor
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = {
                        Text(
                            stringResource(R.string.lib_search_placeholder),
                            color = mutedColor,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = mutedColor) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, null, tint = mutedColor)
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = onBackgroundColor,
                        unfocusedTextColor = onBackgroundColor,
                        focusedContainerColor = surfaceVariantColor.copy(alpha = 0.55f),
                        unfocusedContainerColor = surfaceVariantColor.copy(alpha = 0.55f),
                        focusedBorderColor = primaryColor,
                        unfocusedBorderColor = fieldBorderColor
                    ),
                    singleLine = true
                )

                if (activeGroupKey == null) {
                    ScrollableTabRow(
                        selectedTabIndex = selectedTab.ordinal,
                        containerColor = Color.Transparent,
                        contentColor = primaryColor,
                        edgePadding = 16.dp,
                        indicator = { tabPositions ->
                            if (selectedTab.ordinal < tabPositions.size) {
                                TabRowDefaults.SecondaryIndicator(
                                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab.ordinal]),
                                    color = primaryColor
                                )
                            }
                        },
                        divider = { HorizontalDivider(color = dividerColor) }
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
                                        text = stringResource(tab.titleResId),
                                        color = if (isSelected) primaryColor else bodyColor,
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
                            activeGroup != null -> stringResource(R.string.lib_count_items, displayedMediaItems.size)
                            selectedTab == LibraryTab.FOLDER -> stringResource(R.string.lib_count_folders, folderGroups.size)
                            selectedTab == LibraryTab.ALBUM -> stringResource(R.string.lib_count_albums, albumGroups.size)
                            selectedTab == LibraryTab.ARTIS -> stringResource(R.string.lib_count_artists, artistGroups.size)
                            else -> stringResource(R.string.lib_count_media, displayedMediaItems.size)
                        }
                        Text(countLabel, color = mutedColor, fontSize = 12.sp)
                    }

                    if (!isGroupView && displayedMediaItems.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { playMediaList(displayedMediaItems, 0, shuffle = false) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = primaryColor,
                                    contentColor = onPrimaryColor
                                )
                            ) {
                                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.lib_play_all), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            FilledTonalButton(
                                onClick = {
                                    val randomStart = (0 until displayedMediaItems.size).random()
                                    playMediaList(displayedMediaItems, randomStart, shuffle = true)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = surfaceVariantColor,
                                    contentColor = onSurfaceColor
                                )
                            ) {
                                Icon(Icons.Default.Shuffle, null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.lib_shuffle), fontSize = 11.sp)
                            }
                        }
                    } else {
                        Text(
                            stringResource(R.string.lib_sort_prefix, stringResource(sortOptionLabelRes(sortOption))),
                            color = primaryColor,
                            fontSize = 11.sp
                        )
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
                                color = primaryColor,
                                strokeWidth = 3.dp
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.lib_loading_title),
                                color = onBackgroundColor,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.lib_loading_desc),
                                color = bodyColor,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else if (errorMessage != null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(Icons.Default.Warning, null, tint = errorColor, modifier = Modifier.size(56.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(errorMessage!!, color = onBackgroundColor, textAlign = TextAlign.Center)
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
                                            color = onBackgroundColor,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = group.subtitle,
                                            color = mutedColor,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    IconButton(onClick = { playMediaList(group.items, 0, shuffle = false) }) {
                                        Icon(
                                            Icons.Default.PlayCircleFilled,
                                            contentDescription = stringResource(R.string.lib_play_group_cd),
                                            tint = primaryColor,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = dividerColor, thickness = 1.dp)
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
                                        if (isThisPlaying) primaryColor.copy(alpha = 0.14f)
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
                                            color = if (isThisPlaying) primaryColor else onBackgroundColor,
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
                                                    .background(badgeBlueBg, RoundedCornerShape(4.dp))
                                                    .border(0.7.dp, badgeBlue, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "LRC",
                                                    color = badgeBlue,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        if (hasSub) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Box(
                                                modifier = Modifier
                                                    .background(badgeBlue.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                                                    .border(0.7.dp, badgeBlue, RoundedCornerShape(4.dp))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "SUB",
                                                    color = badgeBlue,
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
                                        color = mutedColor,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Box {
                                    IconButton(onClick = { expandedMenuId = media.id }) {
                                        Icon(
                                            Icons.Default.MoreVert,
                                            stringResource(R.string.lib_menu_cd),
                                            tint = bodyColor
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = expandedMenuId == media.id,
                                        onDismissRequest = { expandedMenuId = null },
                                        modifier = Modifier.background(surfaceColor)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Informasi", color = onSurfaceColor) },
                                            leadingIcon = { Icon(Icons.Default.Info, null, tint = primaryColor) },
                                            onClick = {
                                                infoMedia = media
                                                expandedMenuId = null
                                            }
                                        )
                                        HorizontalDivider(color = dividerColor)
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.lib_menu_play_next), color = onSurfaceColor) },
                                            leadingIcon = { Icon(Icons.Default.PlaylistPlay, null, tint = onSurfaceColor) },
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
                                                        snackbarHostState.showSnackbar(
                                                            context.getString(R.string.lib_snack_play_next, media.title)
                                                        )
                                                    }
                                                }
                                                expandedMenuId = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.lib_menu_add_queue), color = onSurfaceColor) },
                                            leadingIcon = { Icon(Icons.Default.PlaylistAdd, null, tint = onSurfaceColor) },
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
                                                        snackbarHostState.showSnackbar(
                                                            context.getString(R.string.lib_snack_added_queue, media.title)
                                                        )
                                                    }
                                                }
                                                expandedMenuId = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.lib_menu_add_playlist), color = onSurfaceColor) },
                                            leadingIcon = { Icon(Icons.Default.QueueMusic, null, tint = onSurfaceColor) },
                                            onClick = {
                                                addingToPlaylistMedia = media
                                                expandedMenuId = null
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.lib_menu_toggle_fav), color = onSurfaceColor) },
                                            leadingIcon = { Icon(Icons.Default.Favorite, null, tint = errorColor) },
                                            onClick = {
                                                scope.launch {
                                                    playlistRepo.toggleFavorite(media)
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.lib_snack_fav_updated, media.title)
                                                    )
                                                }
                                                expandedMenuId = null
                                            }
                                        )
                                        if (!media.isVideo) {
                                            HorizontalDivider(color = dividerColor)
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.lib_menu_edit_lyrics), color = onSurfaceColor) },
                                                leadingIcon = { Icon(Icons.Default.Subtitles, null, tint = badgeBlue) },
                                                onClick = {
                                                    editingLyricsMedia = media
                                                    expandedMenuId = null
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.lib_menu_edit_tag), color = onSurfaceColor) },
                                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = onSurfaceColor) },
                                                onClick = {
                                                    editingMedia = media
                                                    expandedMenuId = null
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.ringtone_menu_title), color = onSurfaceColor) },
                                                leadingIcon = { Icon(Icons.Default.ContentCut, null, tint = primaryColor) },
                                                onClick = {
                                                    ringtoneMedia = media
                                                    expandedMenuId = null
                                                }
                                            )
                                            if (onOpenKaraoke != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Mode Karaoke", color = onSurfaceColor) },
                                                    leadingIcon = { Icon(Icons.Default.Mic, null, tint = primaryColor) },
                                                    onClick = {
                                                        onOpenKaraoke(media)
                                                        expandedMenuId = null
                                                    }
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = dividerColor)
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.lib_menu_delete_device), color = errorColor) },
                                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = errorColor) },
                                            onClick = {
                                                deletingMedia = media
                                                expandedMenuId = null
                                            }
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = dividerColor, thickness = 1.dp)
                        }
                    }
                }
            }
        }

        // Overlay pengunci layar selama pemindaian berjalan
        if (isRefreshing && !isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(enabled = true, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = surfaceColor,
                    shape = RoundedCornerShape(16.dp),
                    tonalElevation = 6.dp,
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = primaryColor,
                            strokeWidth = 3.dp
                        )
                        Text(
                            text = "Harap Sabar",
                            color = onSurfaceColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = refreshStatusText,
                            color = bodyColor,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    infoMedia?.let { media ->
        MediaInfoDialog(
            media = media,
            onDismiss = { infoMedia = null },
            onCopyPath = { copiedPath ->
                scope.launch {
                    snackbarHostState.showSnackbar("Lokasi file disalin: $copiedPath")
                }
            }
        )
    }

    if (showFilterDialog) {
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(R.string.lib_filter_dialog_title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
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
                            colors = CheckboxDefaults.colors(checkedColor = primaryColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.lib_filter_hide_short),
                            color = onSurfaceColor,
                            fontSize = 13.sp
                        )
                    }

                    HorizontalDivider(color = dividerColor)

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
                            tint = primaryColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (excludedFolders.isEmpty()) {
                                stringResource(R.string.lib_filter_manage_folders_all)
                            } else {
                                stringResource(R.string.lib_filter_manage_folders_count, excludedFolders.size)
                            },
                            color = onSurfaceColor,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilterDialog = false }) {
                    Text(
                        stringResource(R.string.dsp_done),
                        color = primaryColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        )
    }

    if (showFolderFilterDialog) {
        var tempExcluded by remember(excludedFolders) { mutableStateOf(excludedFolders) }

        AlertDialog(
            onDismissRequest = { showFolderFilterDialog = false },
            containerColor = surfaceColor,
            title = {
                Column {
                    Text(
                        stringResource(R.string.lib_folder_dialog_title),
                        color = onSurfaceColor,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.lib_folder_dialog_desc),
                        color = mutedColor,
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
                        CircularProgressIndicator(color = primaryColor)
                    }
                } else if (availableFolders.isEmpty()) {
                    Text(
                        stringResource(R.string.lib_folder_empty),
                        color = mutedColor,
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(availableFolders, key = { it }) { folderPath ->
                            val isIncluded = !FolderFilterPrefs.isPathExcluded(folderPath, tempExcluded)
                            val folderName = File(folderPath).name.ifBlank { stringResource(R.string.lib_root_storage) }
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
                                    colors = CheckboxDefaults.colors(checkedColor = primaryColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folderName,
                                        color = if (isIncluded) onSurfaceColor else mutedColor,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = shortPath,
                                        color = subtleMutedColor,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = dividerColor)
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(stringResource(R.string.tag_save), color = onPrimaryColor, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFolderFilterDialog = false }) {
                    Text(stringResource(R.string.tag_cancel), color = mutedColor)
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
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.lib_snack_lyrics_saved, media.title)
                    )
                    refreshMediaBadgesFast(allMediaList)
                }
            }
        )
    }

    ringtoneMedia?.let { media ->
        RingtoneMakerDialog(
            mediaUri = Uri.parse(media.uri),
            title = media.title,
            durationMs = media.durationMs,
            onDismiss = { ringtoneMedia = null },
            onSaved = { msg ->
                ringtoneMedia = null
                scope.launch {
                    snackbarHostState.showSnackbar(msg)
                    performIncrementalScan()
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
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(R.string.lib_delete_dialog_title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(stringResource(R.string.lib_delete_dialog_prefix), color = onSurfaceColor)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(media.title, color = primaryColor, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.lib_delete_dialog_warning),
                        color = errorColor,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            try {
                                val targetUri = Uri.parse(media.uri)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && media.uri.startsWith("content://")) {
                                    pendingDeleteMedia = media
                                    deletingMedia = null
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
                                    deletingMedia = null
                                    removeDeletedMediaLocally(media)
                                }
                            } catch (e: Exception) {
                                pendingDeleteMedia = null
                                errorMessage = context.getString(R.string.lib_delete_error, e.message ?: "")
                                deletingMedia = null
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = errorColor,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.lib_delete_confirm_btn), color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMedia = null }) {
                    Text(stringResource(R.string.tag_cancel), color = mutedColor)
                }
            }
        )
    }
}

@Composable
private fun MediaInfoDialog(
    media: ScannedMedia,
    onDismiss: () -> Unit,
    onCopyPath: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val dividerColor = onSurfaceColor.copy(alpha = 0.12f)

    var info by remember(media.uri) { mutableStateOf<ExtendedMediaInfo?>(null) }
    var isLoadingInfo by remember(media.uri) { mutableStateOf(true) }

    LaunchedEffect(media.uri) {
        isLoadingInfo = true
        info = withContext(Dispatchers.IO) {
            val file = File(media.path)
            val fileName = file.name.ifBlank { media.title }
            val ext = file.extension.uppercase(Locale.getDefault()).ifBlank {
                if (media.isVideo) "VIDEO" else "AUDIO"
            }
            val displayPath = media.path
                .replace("/storage/emulated/0", "Internal")
                .ifBlank { media.uri }

            val dateFormatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            val dateModifiedStr = when {
                file.exists() && file.lastModified() > 0L -> dateFormatter.format(Date(file.lastModified()))
                media.dateAdded > 0L -> {
                    val millis = if (media.dateAdded < 10_000_000_000L) media.dateAdded * 1000L else media.dateAdded
                    dateFormatter.format(Date(millis))
                }
                else -> null
            }

            var mime: String? = null
            var genre: String? = null
            var year: String? = null
            var trackNumber: String? = null
            var bitrateKbps: Int? = null
            var sampleRateHz: Int? = null
            var resolution: String? = null

            val retriever = MediaMetadataRetriever()
            try {
                if (file.exists() && file.canRead()) {
                    retriever.setDataSource(file.absolutePath)
                } else {
                    retriever.setDataSource(context, Uri.parse(media.uri))
                }
                mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    ?.takeIf { it.isNotBlank() }
                year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?.takeIf { it.isNotBlank() && it != "0" }
                trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.takeIf { it.isNotBlank() && it != "0" }
                bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                    ?.let { (it / 1000L).toInt() }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                        ?.toIntOrNull()
                        ?.takeIf { it > 0 }
                }

                if (media.isVideo) {
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    if (!w.isNullOrBlank() && !h.isNullOrBlank()) {
                        resolution = "${w} × ${h} px"
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }

            ExtendedMediaInfo(
                fileName = fileName,
                displayPath = displayPath,
                format = ext,
                mimeType = mime,
                genre = genre,
                year = year,
                trackNumber = trackNumber,
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRateHz,
                resolution = resolution,
                dateModified = dateModifiedStr
            )
        }
        isLoadingInfo = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, contentDescription = null, tint = primaryColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Informasi File",
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            if (isLoadingInfo && info == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = primaryColor)
                }
            } else {
                val data = info!!
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MediaInfoRow("Judul", media.title, onSurfaceColor, mutedColor)
                    MediaInfoRow("Artis", media.artist.ifBlank { "-" }, onSurfaceColor, mutedColor)
                    MediaInfoRow("Album", media.album.ifBlank { "-" }, onSurfaceColor, mutedColor)
                    data.genre?.let { MediaInfoRow("Genre", it, onSurfaceColor, mutedColor) }
                    data.year?.let { MediaInfoRow("Tahun", it, onSurfaceColor, mutedColor) }
                    data.trackNumber?.let { MediaInfoRow("Track", it, onSurfaceColor, mutedColor) }

                    HorizontalDivider(color = dividerColor, modifier = Modifier.padding(vertical = 2.dp))

                    MediaInfoRow("Durasi", formatInfoDuration(media.durationMs), onSurfaceColor, mutedColor)
                    MediaInfoRow("Ukuran File", formatSize(media.sizeBytes), onSurfaceColor, mutedColor)
                    MediaInfoRow(
                        "Format",
                        if (!data.mimeType.isNullOrBlank()) "${data.format} (${data.mimeType})" else data.format,
                        onSurfaceColor,
                        mutedColor
                    )
                    data.bitrateKbps?.let { MediaInfoRow("Bitrate", "$it kbps", onSurfaceColor, mutedColor) }
                    data.sampleRateHz?.let { MediaInfoRow("Sample Rate", "$it Hz", onSurfaceColor, mutedColor) }
                    data.resolution?.let { MediaInfoRow("Resolusi", it, onSurfaceColor, mutedColor) }
                    data.dateModified?.let { MediaInfoRow("Tanggal", it, onSurfaceColor, mutedColor) }

                    HorizontalDivider(color = dividerColor, modifier = Modifier.padding(vertical = 2.dp))

                    MediaInfoRow("Nama File", data.fileName, onSurfaceColor, mutedColor)
                    MediaInfoRow("Lokasi File", data.displayPath, onSurfaceColor, mutedColor)
                }
            }
        },
        dismissButton = {
            info?.let { data ->
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(data.displayPath))
                        onCopyPath(data.displayPath)
                    }
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Salin Lokasi", color = primaryColor)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup", color = onSurfaceColor, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun MediaInfoRow(
    label: String,
    value: String,
    valueColor: Color,
    labelColor: Color
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 13.sp
        )
    }
}

private fun formatInfoDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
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

    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val borderSubtle = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.14f)
    val primaryColor = MaterialTheme.colorScheme.primary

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
            .background(surfaceVariantColor)
            .border(
                1.dp,
                borderSubtle,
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
                tint = primaryColor,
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

    LaunchedEffect(media.id, media.path, media.uri, media.albumArtUri, media.thumbnailPath, refreshKey) {
        val videoThumbFile = if (media.isVideo) {
            val existing = media.thumbnailPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            existing ?: MediaScanner.getOrCreateVideoThumbnail(
                context = context,
                videoId = media.id,
                videoUri = media.uri,
                videoPath = media.path
            )
        } else {
            null
        }

        val fallback = when {
            videoThumbFile != null -> Uri.fromFile(videoThumbFile)
            media.albumArtUri != null -> Uri.parse(media.albumArtUri)
            else -> null
        }

        resolvedModel = if (media.isVideo && videoThumbFile != null) {
            videoThumbFile
        } else {
            TagEditor.resolveCoverModel(
                context = context,
                filePath = media.path,
                mediaUri = media.uri,
                fallbackUri = fallback
            )
        }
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
                .background(MaterialTheme.colorScheme.surfaceVariant),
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
                Text(
                    "VIDEO",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                )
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
    val mutedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.62f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.LibraryMusic, null, tint = mutedColor, modifier = Modifier.size(60.dp))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (searchQuery.isNotBlank()) stringResource(R.string.lib_empty_search, searchQuery)
                else stringResource(R.string.lib_empty_default),
                color = mutedColor,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onManualPick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                Text(
                    stringResource(R.string.lib_pick_manual_btn),
                    color = onPrimaryColor,
                    fontWeight = FontWeight.Bold
                )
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<PlaylistEntity>>(emptyList()) }
    var newPlaylistName by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val dividerColor = onSurfaceColor.copy(alpha = 0.14f)

    LaunchedEffect(Unit) {
        repo.getAllPlaylists().collect { playlists = it }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor,
        title = {
            Text(
                stringResource(R.string.lib_pl_dialog_title),
                color = onSurfaceColor,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                if (playlists.isEmpty() && !showCreate) {
                    Text(stringResource(R.string.lib_pl_empty), color = mutedColor)
                } else if (showCreate) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text(stringResource(R.string.lib_pl_new_label)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = onSurfaceColor,
                            unfocusedTextColor = onSurfaceColor,
                            focusedBorderColor = primaryColor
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
                                            onFeedback(context.getString(R.string.lib_pl_added_snack, pl.name))
                                            onDismiss()
                                        }
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.QueueMusic, null, tint = primaryColor)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(pl.name, color = onSurfaceColor)
                            }
                            HorizontalDivider(color = dividerColor)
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
                                onFeedback(context.getString(R.string.lib_pl_created_snack, newPlaylistName))
                                onDismiss()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(stringResource(R.string.lib_pl_create_add_btn), color = onPrimaryColor)
                }
            } else {
                Button(
                    onClick = { showCreate = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(stringResource(R.string.lib_pl_new_btn), color = onPrimaryColor)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tag_cancel), color = mutedColor)
            }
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
