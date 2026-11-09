package com.aura.player

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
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
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    controller: MediaController?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var mediaList by remember { mutableStateOf<List<ScannedMedia>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    
    // State Filter
    var filterType by remember { mutableStateOf("Semua") } // Semua, Audio, Video
    var filterStorage by remember { mutableStateOf("Semua") } // Semua, Internal, Eksternal
    var hideShortMedia by remember { mutableStateOf(true) } // Sembunyikan < 1 menit

    // Fungsi untuk memindai
    fun performScan() {
        isLoading = true
        errorMessage = null
        scope.launch {
            try {
                mediaList = MediaScanner.scanMedia(
                    context = context,
                    storageType = filterStorage,
                    type = filterType,
                    minDurationMs = if (hideShortMedia) 60000L else 0L
                )
            } catch (e: Exception) {
                errorMessage = "Gagal memindai: ${e.message}"
            } finally {
                isLoading = false
            }
        }
    }

    // Launcher Izin
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            performScan()
        } else {
            errorMessage = "Izin akses file ditolak. Buka Pengaturan untuk mengizinkan."
        }
    }

    // Cek izin saat layar dibuka
    LaunchedEffect(Unit) {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        
        val allGranted = permissions.all { 
            ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED 
        }
        
        if (allGranted) {
            performScan()
        } else {
            permissionLauncher.launch(permissions)
        }
    }

    // Scan ulang saat filter berubah
    LaunchedEffect(filterType, filterStorage, hideShortMedia) {
        if (mediaList.isNotEmpty() || errorMessage == null) {
            performScan()
        }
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
                actions = {
                    IconButton(onClick = { 
                        // Buka pengaturan izin
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            try {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                                intent.data = Uri.parse("package:${context.packageName}")
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                context.startActivity(Intent(Settings.ACTION_SETTINGS))
                            }
                        }
                    }) {
                        Icon(Icons.Default.Settings, "Pengaturan Izin", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            
            // --- FILTER BAR ---
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                // Filter Tipe (Audio/Video)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Semua", "Audio", "Video").forEach { mode ->
                        FilterChip(
                            selected = filterType == mode,
                            onClick = { filterType = mode },
                            label = { Text(mode, color = if (filterType == mode) Color.Black else Color.White) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                containerColor = Color(0xFF282828)
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                
                // Filter Storage
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Semua", "Internal", "Eksternal").forEach { mode ->
                        FilterChip(
                            selected = filterStorage == mode,
                            onClick = { filterStorage = mode },
                            label = { Text(mode, color = if (filterStorage == mode) Color.Black else Color.White) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                containerColor = Color(0xFF282828)
                            )
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                // Toggle Sembunyikan File Pendek
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = hideShortMedia,
                        onCheckedChange = { hideShortMedia = it },
                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                    )
                    Text("Sembunyikan media < 1 menit (Nada Dering)", color = Color.White, fontSize = 12.sp)
                }
            }

            Divider(color = Color(0xFF282828), thickness = 1.dp)

            // --- DAFTAR MEDIA ---
            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else if (errorMessage != null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Warning, null, tint = Color.Red, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(errorMessage!!, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { 
                            permissionLauncher.launch(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
                            } else {
                                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                            })
                        }) {
                            Text("Minta Izin Ulang")
                        }
                    }
                }
            } else if (mediaList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Folder, null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Tidak ada media ditemukan", color = Color.Gray)
                        Text("Coba ubah filter atau izinkan akses.", fontSize = 12.sp, color = Color.DarkGray)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(mediaList) { media ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val index = mediaList.indexOf(media)
                                    val items = mediaList.map { m ->
                                        MediaItem.Builder()
                                            .setUri(m.uri)
                                            .setMediaMetadata(
                                                MediaMetadata.Builder()
                                                    .setTitle(m.title)
                                                    .setArtist(m.artist)
                                                    .setAlbumTitle(m.album)
                                                    .setArtworkUri(m.albumArtUri?.let { Uri.parse(it) })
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
                            AsyncImage(
                                model = media.albumArtUri,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(media.title, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${media.artist} • ${formatTime(media.durationMs)}", color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
