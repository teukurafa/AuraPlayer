package com.aura.player

import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ScannedMedia(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val uri: String,
    val path: String,
    val duration: Long,
    val isVideo: Boolean,
    val dateAdded: Long,
    val albumArtUri: String? = null
)

data class MediaGroup(
    val name: String,
    val subtitle: String,
    val items: List<ScannedMedia>
)

private enum class LibraryTab(val label: String) {
    ALL("Semua"),
    FOLDERS("Folder"),
    ALBUMS("Album"),
    ARTISTS("Artis")
}

private enum class LibraryFilter(val label: String) {
    ALL("Semua"),
    AUDIO("Audio"),
    VIDEO("Video"),
    FAVORITES("Favorit"),
    RECENT("Terbaru")
}

@Composable
fun LibraryScreen(
    controller: MediaController?,
    onBack: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { PlaylistRepository(context) }

    var allMediaList by remember { mutableStateOf<List<ScannedMedia>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var scanMessage by remember { mutableStateOf<String?>(null) }

    var selectedTab by remember { mutableStateOf(LibraryTab.ALL) }
    var selectedFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    var selectedGroup by remember { mutableStateOf<MediaGroup?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val favoriteUris by repository.getAllFavorites().collectAsState(initial = emptyList())
    val favSet by remember(favoriteUris) {
        mutableStateOf(favoriteUris.map { it.mediaUri }.toSet())
    }

    var mediaWithLyrics by remember { mutableStateOf<Set<String>>(emptySet()) }
    var mediaWithSubtitle by remember { mutableStateOf<Set<String>>(emptySet()) }

    var mediaForPlaylist by remember { mutableStateOf<ScannedMedia?>(null) }
    var mediaForTagEdit by remember { mutableStateOf<ScannedMedia?>(null) }
    var mediaForLyricsEdit by remember { mutableStateOf<ScannedMedia?>(null) }
    var mediaForDeleteConfirm by remember { mutableStateOf<ScannedMedia?>(null) }

    val allPlaylists by repository.getAllPlaylists().collectAsState(initial = emptyList())

    suspend fun refreshMedia(forceRescan: Boolean = false) {
        isLoading = true
        if (forceRescan) {
            scanMessage = "Memindai ulang penyimpanan audio & video..."
        }
        val list = withContext(Dispatchers.IO) {
            if (!forceRescan) {
                MediaCache.load(context)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
            }
            val result = mutableListOf<ScannedMedia>()
            val audioProj = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.ALBUM_ID
            )
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                audioProj,
                "${MediaStore.Audio.Media.DURATION} > 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol) ?: ""
                    val title = cursor.getString(titleCol)
                        ?: File(path).nameWithoutExtension.ifBlank { "Audio Tanpa Judul" }
                    val artist = cursor.getString(artistCol) ?: "Unknown Artist"
                    val album = cursor.getString(albumCol) ?: "Unknown Album"
                    val dur = cursor.getLong(durCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val albumId = cursor.getLong(albumIdCol)
                    val contentUri = Uri.withAppendedPath(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    ).toString()
                    val artUri = if (albumId > 0) {
                        Uri.parse("content://media/external/audio/albumart/$albumId").toString()
                    } else null

                    result.add(
                        ScannedMedia(
                            id = id,
                            title = title,
                            artist = artist,
                            album = album,
                            uri = contentUri,
                            path = path,
                            duration = dur,
                            isVideo = false,
                            dateAdded = dateAdded,
                            albumArtUri = artUri
                        )
                    )
                }
            }

            val videoProj = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.ARTIST,
                MediaStore.Video.Media.ALBUM,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_ADDED
            )
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                videoProj,
                "${MediaStore.Video.Media.DURATION} > 0",
                null,
                "${MediaStore.Video.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.ALBUM)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val path = cursor.getString(dataCol) ?: ""
                    val title = cursor.getString(titleCol)
                        ?: File(path).nameWithoutExtension.ifBlank { "Video Tanpa Judul" }
                    val artist = cursor.getString(artistCol) ?: "Video"
                    val album = cursor.getString(albumCol) ?: "Videos"
                    val dur = cursor.getLong(durCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val contentUri = Uri.withAppendedPath(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    ).toString()

                    result.add(
                        ScannedMedia(
                            id = id + 1_000_000_000L,
                            title = title,
                            artist = artist,
                            album = album,
                            uri = contentUri,
                            path = path,
                            duration = dur,
                            isVideo = true,
                            dateAdded = dateAdded,
                            albumArtUri = contentUri
                        )
                    )
                }
            }
            MediaCache.save(context, result)
            result
        }

        allMediaList = list
        isLoading = false
        if (forceRescan) {
            scanMessage = "Selesai memindai ${list.size} berkas media."
        }

        withContext(Dispatchers.IO) {
            val lrcSet = mutableSetOf<String>()
            val subSet = mutableSetOf<String>()
            list.forEach { m ->
                if (!m.isVideo) {
                    val hasLrc = LocalLyricsAutoLoader.hasAvailableLyrics(
                        context = context,
                        mediaUri = m.uri,
                        filePath = m.path,
                        title = m.title,
                        artist = m.artist,
                        repository = repository
                    )
                    if (hasLrc) lrcSet.add(m.uri)
                } else {
                    if (ExternalSubtitleLoader.hasExternalSubtitleNearby(m.path)) {
                        subSet.add(m.uri)
                    }
                }
            }
            mediaWithLyrics = lrcSet
            mediaWithSubtitle = subSet
        }
    }

    LaunchedEffect(Unit) {
        refreshMedia(forceRescan = false)
    }

    fun playMediaList(list: List<ScannedMedia>, startIndex: Int) {
        if (list.isEmpty()) return
        val ctrl = controller ?: return
        val safeIdx = startIndex.coerceIn(0, list.lastIndex)
        val items = list.map { m ->
            val metaBuilder = MediaMetadata.Builder()
                .setTitle(m.title)
                .setArtist(m.artist)
                .setAlbumTitle(m.album)
            m.albumArtUri?.let { art ->
                runCatching { metaBuilder.setArtworkUri(Uri.parse(art)) }
            }
            MediaItem.Builder()
                .setUri(Uri.parse(m.uri))
                .setMediaMetadata(metaBuilder.build())
                .build()
        }
        ctrl.setMediaItems(items, safeIdx, 0L)
        ctrl.prepare()
        ctrl.play()

        val target = list[safeIdx]
        scope.launch {
            repository.addToHistory(target.uri, target.title, target.artist, target.duration, target.isVideo)
        }
        onBack()
    }

    val baseSourceList = selectedGroup?.items ?: allMediaList

    val filteredMedia by remember(baseSourceList, selectedFilter, searchQuery, favSet) {
        mutableStateOf(
            baseSourceList.filter { item ->
                val matchesFilter = when (selectedFilter) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.AUDIO -> !item.isVideo
                    LibraryFilter.VIDEO -> item.isVideo
                    LibraryFilter.FAVORITES -> favSet.contains(item.uri)
                    LibraryFilter.RECENT -> {
                        val nowSec = System.currentTimeMillis() / 1000L
                        (nowSec - item.dateAdded) <= (14L * 86400L)
                    }
                }
                val q = searchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    item.title.contains(q, ignoreCase = true) ||
                    item.artist.contains(q, ignoreCase = true) ||
                    item.album.contains(q, ignoreCase = true) ||
                    item.path.contains(q, ignoreCase = true)
                matchesFilter && matchesQuery
            }
        )
    }

    val folderGroups by remember(allMediaList) {
        mutableStateOf(
            allMediaList
                .filter { it.path.isNotBlank() }
                .groupBy { File(it.path).parentFile?.name?.ifBlank { "Penyimpanan Internal" } ?: "Penyimpanan Internal" }
                .map { (folderName, items) ->
                    val sampleParent = File(items.first().path).parent ?: ""
                    MediaGroup(
                        name = folderName,
                        subtitle = "${items.size} berkas • $sampleParent",
                        items = items
                    )
                }
                .sortedBy { it.name.lowercase() }
        )
    }

    val albumGroups by remember(allMediaList) {
        mutableStateOf(
            allMediaList
                .filter { !it.isVideo }
                .groupBy { it.album.ifBlank { "Unknown Album" } }
                .map { (albumName, items) ->
                    val firstArtist = items.firstOrNull()?.artist ?: "Unknown Artist"
                    MediaGroup(
                        name = albumName,
                        subtitle = "$firstArtist • ${items.size} lagu",
                        items = items
                    )
                }
                .sortedBy { it.name.lowercase() }
        )
    }

    val artistGroups by remember(allMediaList) {
        mutableStateOf(
            allMediaList
                .filter { !it.isVideo }
                .groupBy { it.artist.ifBlank { "Unknown Artist" } }
                .map { (artistName, items) ->
                    MediaGroup(
                        name = artistName,
                        subtitle = "${items.size} lagu",
                        items = items
                    )
                }
                .sortedBy { it.name.lowercase() }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121212))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (selectedGroup != null) {
                        selectedGroup = null
                    } else {
                        onBack()
                    }
                }
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = Color.White)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedGroup?.name ?: "Pustaka Media",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = selectedGroup?.subtitle ?: "${allMediaList.size} berkas audio & video",
                    color = Color.Gray,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { scope.launch { refreshMedia(forceRescan = true) } }) {
                Icon(Icons.Default.Refresh, contentDescription = "Pindai Ulang", tint = Color(0xFF1DB954))
            }
            IconButton(onClick = onOpenPlaylist) {
                Icon(Icons.Filled.QueueMusic, contentDescription = "Playlist", tint = Color.White)
            }
            IconButton(onClick = onOpenFavorites) {
                Icon(Icons.Default.Favorite, contentDescription = "Favorit", tint = Color(0xFFFF6B6B))
            }
            IconButton(onClick = onOpenHistory) {
                Icon(Icons.Default.History, contentDescription = "Riwayat", tint = Color.White)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Pengaturan", tint = Color.White)
            }
        }

        if (scanMessage != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1E2A22))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF1DB954), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(scanMessage!!, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Default.Close,
                    null,
                    tint = Color.Gray,
                    modifier = Modifier.size(16.dp).clickable { scanMessage = null }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Cari judul, artis, album, atau folder...", color = Color.Gray, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Color.Gray) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, null, tint = Color.Gray)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF1E1E1E),
                unfocusedContainerColor = Color(0xFF1E1E1E),
                focusedBorderColor = Color(0xFF1DB954),
                unfocusedBorderColor = Color(0xFF2F2F2F)
            )
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (selectedGroup == null) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LibraryTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF1DB954),
                            selectedLabelColor = Color.Black,
                            containerColor = Color(0xFF222222),
                            labelColor = Color.White
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LibraryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF333333),
                        selectedLabelColor = Color(0xFF1DB954),
                        containerColor = Color(0xFF1B1B1B),
                        labelColor = Color.LightGray
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color(0xFF1DB954))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Memuat pustaka media...", color = Color.Gray, fontSize = 13.sp)
                }
            }
            return
        }

        if (selectedGroup == null && selectedTab != LibraryTab.ALL) {
            val activeGroups = when (selectedTab) {
                LibraryTab.FOLDERS -> folderGroups
                LibraryTab.ALBUMS -> albumGroups
                LibraryTab.ARTISTS -> artistGroups
                LibraryTab.ALL -> emptyList()
            }.filter { g ->
                searchQuery.isBlank() ||
                    g.name.contains(searchQuery.trim(), ignoreCase = true) ||
                    g.subtitle.contains(searchQuery.trim(), ignoreCase = true)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(activeGroups, key = { idx, g -> "${selectedTab.name}_${g.name}_$idx" }) { _, group ->
                    val firstMedia = group.items.firstOrNull()
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedGroup = group },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1C1C1C))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaCoverThumbnail(
                                media = firstMedia,
                                refreshKey = allMediaList.hashCode(),
                                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = group.name,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = group.subtitle,
                                    color = Color.Gray,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.Gray)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(filteredMedia, key = { _, m -> "${m.id}_${m.uri}" }) { index, media ->
                    val isFav = favSet.contains(media.uri)
                    val hasLrcBadge = !media.isVideo && mediaWithLyrics.contains(media.uri)
                    val hasSubBadge = media.isVideo && mediaWithSubtitle.contains(media.uri)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playMediaList(filteredMedia, index) },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1C1C1C))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaCoverThumbnail(
                                media = media,
                                refreshKey = allMediaList.hashCode(),
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = media.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (media.isVideo) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF3A2A5E))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("VID", color = Color(0xFFD0BCFF), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (hasLrcBadge) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF1B3B28))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("LRC", color = Color(0xFF1DB954), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (hasSubBadge) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF1D324A))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text("SUB", color = Color(0xFF64B5F6), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Text(
                                    text = "${media.artist} • ${formatTime(media.duration)}",
                                    color = Color.Gray,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = {
                                    scope.launch {
                                        repository.toggleFavorite(
                                            mediaUri = media.uri,
                                            title = media.title,
                                            artist = media.artist,
                                            duration = media.duration,
                                            isVideo = media.isVideo
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = "Favorit",
                                    tint = if (isFav) Color(0xFFFF6B6B) else Color.Gray
                                )
                            }

                            if (!media.isVideo) {
                                IconButton(onClick = { mediaForLyricsEdit = media }) {
                                    Icon(
                                        imageVector = Icons.Default.Lyrics,
                                        contentDescription = "Lirik",
                                        tint = if (hasLrcBadge) Color(0xFF1DB954) else Color.LightGray
                                    )
                                }
                                IconButton(onClick = { mediaForTagEdit = media }) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit Tag",
                                        tint = Color.LightGray
                                    )
                                }
                            }

                            IconButton(onClick = { mediaForPlaylist = media }) {
                                Icon(
                                    imageVector = Icons.Default.PlaylistAdd,
                                    contentDescription = "Tambah ke Playlist",
                                    tint = Color.LightGray
                                )
                            }

                            IconButton(onClick = { mediaForDeleteConfirm = media }) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Hapus Berkas",
                                    tint = Color(0xFFFF8A80)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    mediaForPlaylist?.let { target ->
        AlertDialog(
            onDismissRequest = { mediaForPlaylist = null },
            containerColor = Color(0xFF1E1E1E),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
            title = { Text("Tambahkan ke Playlist", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                if (allPlaylists.isEmpty()) {
                    Text("Belum ada playlist. Buat playlist baru di menu Playlist terlebih dahulu.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        allPlaylists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF2A2A2A))
                                    .clickable {
                                        scope.launch {
                                            repository.addTrackToPlaylist(
                                                playlistId = pl.id,
                                                mediaUri = target.uri,
                                                title = target.title,
                                                artist = target.artist,
                                                duration = target.duration,
                                                isVideo = target.isVideo
                                            )
                                            scanMessage = "Ditambahkan ke \"${pl.name}\""
                                            mediaForPlaylist = null
                                        }
                                    }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.QueueMusic, null, tint = Color(0xFF1DB954))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(pl.name, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { mediaForPlaylist = null }) {
                    Text("Tutup", color = Color(0xFF1DB954))
                }
            }
        )
    }

    mediaForTagEdit?.let { target ->
        EditTagDialog(
            media = target,
            controller = controller,
            onDismiss = { mediaForTagEdit = null },
            onSaved = { msg ->
                mediaForTagEdit = null
                scanMessage = msg
                scope.launch {
                    MediaCache.clear(context)
                    refreshMedia(forceRescan = true)
                }
            }
        )
    }

    mediaForLyricsEdit?.let { target ->
        LyricsEditorDialog(
            mediaUri = target.uri,
            title = target.title,
            artist = target.artist,
            controller = controller,
            repository = repository,
            onDismiss = { mediaForLyricsEdit = null },
            onSaved = {
                mediaForLyricsEdit = null
                scanMessage = "Lirik disimpan untuk \"${target.title}\""
                scope.launch { refreshMedia(forceRescan = false) }
            }
        )
    }

    mediaForDeleteConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { mediaForDeleteConfirm = null },
            containerColor = Color(0xFF1E1E1E),
            titleContentColor = Color.White,
            textContentColor = Color.LightGray,
            title = { Text("Hapus Berkas Media?", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text("Berkas \"${target.title}\" akan dihapus dari penyimpanan perangkat dan pustaka.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = target
                        mediaForDeleteConfirm = null
                        scope.launch(Dispatchers.IO) {
                            val deletedFromDisk = runCatching {
                                if (toDelete.path.isNotBlank()) {
                                    val f = File(toDelete.path)
                                    if (f.exists()) f.delete() else false
                                } else false
                            }.getOrDefault(false)

                            runCatching {
                                context.contentResolver.delete(Uri.parse(toDelete.uri), null, null)
                            }
                            if (toDelete.path.isNotBlank()) {
                                MediaScannerConnection.scanFile(
                                    context,
                                    arrayOf(toDelete.path),
                                    null,
                                    null
                                )
                            }
                            val updated = allMediaList.filterNot { it.uri == toDelete.uri }
                            MediaCache.save(context, updated)
                            withContext(Dispatchers.Main) {
                                allMediaList = updated
                                scanMessage = if (deletedFromDisk) {
                                    "Berkas \"${toDelete.title}\" dihapus."
                                } else {
                                    "Entri \"${toDelete.title}\" diperbarui di pustaka."
                                }
                            }
                        }
                    }
                ) {
                    Text("Hapus", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { mediaForDeleteConfirm = null }) {
                    Text("Batal", color = Color.Gray)
                }
            }
        )
    }
}

@Composable
private fun MediaCoverThumbnail(
    media: ScannedMedia?,
    refreshKey: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var coverModel by remember(media?.uri, media?.path, media?.albumArtUri, refreshKey) {
        mutableStateOf<Any?>(media?.albumArtUri)
    }

    LaunchedEffect(media?.uri, media?.path, media?.albumArtUri, refreshKey) {
        if (media == null) {
            coverModel = null
            return@LaunchedEffect
        }
        if (media.isVideo) {
            coverModel = media.albumArtUri ?: media.path.takeIf { it.isNotBlank() }
        } else {
            coverModel = TagEditor.resolveCoverModel(
                context = context,
                filePath = media.path,
                mediaUri = media.uri,
                fallbackUri = media.albumArtUri?.let { Uri.parse(it) }
            )
        }
    }

    if (media?.isVideo == true) {
        AsyncImage(
            model = coverModel,
            contentDescription = null,
            modifier = modifier.background(Color(0xFF252525)),
            contentScale = ContentScale.Crop,
            placeholder = painterResource(id = R.drawable.default_cover),
            error = painterResource(id = R.drawable.default_cover),
            fallback = painterResource(id = R.drawable.default_cover)
        )
    } else {
        AsyncImage(
            model = coverModel,
            contentDescription = null,
            modifier = modifier.background(Color(0xFF252525)),
            contentScale = ContentScale.Crop,
            placeholder = painterResource(id = R.drawable.default_cover),
            error = painterResource(id = R.drawable.default_cover),
            fallback = painterResource(id = R.drawable.default_cover)
        )
    }
}

@Suppress("UNUSED_PARAMETER")
private fun shareMediaIntent(uriString: String): Intent {
    return Intent(Intent.ACTION_SEND).apply {
        type = "audio/*"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(uriString))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
