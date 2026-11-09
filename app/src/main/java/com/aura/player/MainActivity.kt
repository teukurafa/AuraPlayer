package com.aura.player

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF1DB954),
                    background = Color(0xFF121212),
                    surface = Color(0xFF282828)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AuraPlayerUI()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuraPlayerUI() {
    val context = LocalContext.current
    var controllerFuture by remember { mutableStateOf<ListenableFuture<MediaController>?>(null) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    
    var currentTitle by remember { mutableStateOf("Belum ada media") }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var isVideo by remember { mutableStateOf(false) }
    
    // Kontrol Tambahan
    var isShuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(Player.REPEAT_MODE_OFF) }
    var playbackSpeed by remember { mutableStateOf(1.0f) }
    
    var showEffectSheet by remember { mutableStateOf(false) }

    // State Efek
    var bassLevel by remember { mutableStateOf(0f) }
    var virtualizerLevel by remember { mutableStateOf(0f) }
    var eqPreset by remember { mutableStateOf(0) }
    var reverbPreset by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        
        future.addListener({
            controller = future.get()
            controller?.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentTitle = mediaItem?.mediaMetadata?.title?.toString() ?: "Media Tanpa Judul"
                    duration = controller?.duration?.coerceAtLeast(0L) ?: 0L
                    // Deteksi apakah ini video atau audio
                    isVideo = controller?.currentTracks?.groups?.any { group -> 
                        group.type == C.TRACK_TYPE_VIDEO 
                    } == true
                }
            })
        }, MoreExecutors.directExecutor())

        onDispose { controllerFuture?.let { MediaController.releaseFuture(it) } }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPosition = controller?.currentPosition ?: 0L
            duration = controller?.duration?.coerceAtLeast(0L) ?: 0L
            delay(500L)
        }
    }

    // --- PILIH BANYAK FILE SEKALIGUS (PLAYLIST) ---
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val mediaItems = uris.map { uri ->
                MediaItem.Builder()
                    .setUri(uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(uri.lastPathSegment?.substringAfterLast("/") ?: "Media File")
                            .build()
                    )
                    .build()
            }
            controller?.setMediaItems(mediaItems)
            controller?.prepare()
            controller?.play()
        }
    }

    fun sendCommand(action: String, key: String, value: Short) {
        val sessionCommand = SessionCommand(action, Bundle.EMPTY)
        val args = Bundle().apply { putShort(key, value) }
        controller?.sendCustomCommand(sessionCommand, args)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AuraPlayer", fontWeight = FontWeight.Bold) },
                actions = {
                    // Tombol Shuffle
                    IconButton(onClick = { 
                        isShuffleOn = !isShuffleOn
                        controller?.shuffleModeEnabled = isShuffleOn 
                    }) {
                        Icon(
                            Icons.Default.Shuffle, "Shuffle", 
                            tint = if (isShuffleOn) MaterialTheme.colorScheme.primary else Color.Gray
                        )
                    }
                    // Tombol Repeat
                    IconButton(onClick = { 
                        repeatMode = when (repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                        controller?.repeatMode = repeatMode
                    }) {
                        Icon(
                            if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, 
                            "Repeat",
                            tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else Color.Gray
                        )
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            // 1. Layar Video / Cover Album
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .aspectRatio(1f) // Bisa diubah 16f/9f untuk video
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1DB954), Color(0xFF191414))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isVideo && controller != null) {
                    // Render Video (Media3 Compose UI)
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = controller
                                useController = false // Sembunyikan kontrol bawaan
                                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Render Cover Album Placeholder
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(100.dp),
                        tint = Color.White.copy(alpha = 0.5f)
                    )
                }
            }

            // 2. Info Lagu
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = currentTitle,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Kecepatan: ${playbackSpeed}x",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        // Siklus kecepatan putar: 1x -> 1.25x -> 1.5x -> 2x -> 0.5x -> 1x
                        playbackSpeed = when(playbackSpeed) {
                            1f -> 1.25f
                            1.25f -> 1.5f
                            1.5f -> 2f
                            2f -> 0.5f
                            else -> 1f
                        }
                        controller?.setPlaybackSpeed(playbackSpeed)
                    }
                )
            }

            // 3. Seekbar
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = if (duration > 0) currentPosition.toFloat() / duration else 0f,
                    onValueChange = { 
                        val newPos = (it * duration).toLong()
                        controller?.seekTo(newPos)
                        currentPosition = newPos
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = formatTime(currentPosition), color = Color.Gray, fontSize = 12.sp)
                    Text(text = formatTime(duration), color = Color.Gray, fontSize = 12.sp)
                }
            }

            // 4. Tombol Kontrol
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Tombol Previous
                IconButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                    Icon(Icons.Default.SkipPrevious, "Prev", tint = Color.White, modifier = Modifier.size(40.dp))
                }
                
                // Tombol Play/Pause Besar
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = { 
                        if (isPlaying) controller?.pause() else controller?.play() 
                    }) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.Black,
                            modifier = Modifier.size(45.dp)
                        )
                    }
                }

                // Tombol Next
                IconButton(onClick = { controller?.seekToNextMediaItem() }) {
                    Icon(Icons.Default.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(40.dp))
                }
            }

            // 5. Tombol Buka Playlist & Efek
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { filePicker.launch("*/*") }, // Bisa pilih audio & video
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
                ) {
                    Icon(Icons.Default.PlaylistAdd, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Playlist", color = Color.White, fontSize = 12.sp)
                }
                Button(
                    onClick = { showEffectSheet = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
                ) {
                    Icon(Icons.Default.Equalizer, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Efek Audio", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }

    // Bottom Sheet untuk Efek (Sama seperti sebelumnya)
    if (showEffectSheet) {
        ModalBottomSheet(onDismissRequest = { showEffectSheet = false }, containerColor = Color(0xFF282828)) {
            Column(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                Text("Audio Effects", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(modifier = Modifier.height(20.dp))

                Text("Bass Boost (${(bassLevel * 100).toInt()}%)", color = Color.White)
                Slider(value = bassLevel, onValueChange = { 
                    bassLevel = it; sendCommand("SET_BASS_LEVEL", "level", (it * 1000).toInt().toShort()) 
                })

                Text("Virtualizer 3D (${(virtualizerLevel * 100).toInt()}%)", color = Color.White)
                Slider(value = virtualizerLevel, onValueChange = { 
                    virtualizerLevel = it; sendCommand("SET_VIRTUALIZER_LEVEL", "level", (it * 1000).toInt().toShort()) 
                })

                Spacer(modifier = Modifier.height(16.dp))
                Text("Equalizer Preset", color = Color.White)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val eqPresets = listOf("Normal" to 0, "Rock" to 1, "Pop" to 2, "Jazz" to 3)
                    eqPresets.forEach { (name, index) ->
                        FilterChip(selected = eqPreset == index, onClick = { 
                            eqPreset = index; sendCommand("SET_EQ_PRESET", "preset", index.toShort())
                        }, label = { Text(name, color = Color.White) })
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text("Efek Gema (Echo)", color = Color.White)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val reverbPresets = listOf("Mati" to 0, "Kecil" to 1, "Sedang" to 2, "Aula" to 4)
                    reverbPresets.forEach { (name, index) ->
                        FilterChip(selected = reverbPreset == index, onClick = { 
                            reverbPreset = index; sendCommand("SET_REVERB_PRESET", "preset", index.toShort())
                        }, label = { Text(name, color = Color.White) })
                    }
                }
                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }
}

// Fungsi pembantu format waktu (MM:SS)
fun formatTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
