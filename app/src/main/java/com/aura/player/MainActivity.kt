package com.aura.player

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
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

@Composable
fun AuraPlayerUI() {
    val context = LocalContext.current
    var controllerFuture by remember { mutableStateOf<ListenableFuture<MediaController>?>(null) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    
    var currentTitle by remember { mutableStateOf("Belum ada media") }
    var isPlaying by remember { mutableStateOf(false) }
    
    // State untuk Efek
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
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentTitle = mediaItem?.mediaMetadata?.title?.toString() ?: "Media Tanpa Judul"
                }
            })
        }, MoreExecutors.directExecutor())

        onDispose {
            controllerFuture?.let { MediaController.releaseFuture(it) }
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            val mediaItem = MediaItem.Builder()
                .setUri(it)
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle("File Pilihan User").build()
                )
                .build()
            
            controller?.setMediaItem(mediaItem)
            controller?.prepare()
            controller?.play()
        }
    }

    // Fungsi pembantu untuk mengirim perintah
    fun sendCommand(action: String, key: String, value: Short) {
        val sessionCommand = SessionCommand(action, Bundle.EMPTY)
        val args = Bundle().apply { putShort(key, value) }
        controller?.sendCustomCommand(sessionCommand, args)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()), // Bisa digeser
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "AuraPlayer",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(20.dp))

        // Kotak Info
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = "Sedang Diputar:", fontSize = 12.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = currentTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Tombol Utama
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { filePicker.launch("audio/*") }, modifier = Modifier.weight(1f)) {
                Text("Pilih File")
            }
            Button(
                onClick = { if (isPlaying) controller?.pause() else controller?.play() },
                enabled = controller != null,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isPlaying) "PAUSE" else "PLAY")
            }
        }

        Spacer(modifier = Modifier.height(30.dp))

        // --- EFEK AUDIO ---
        Text("Bass Boost (${(bassLevel * 100).toInt()}%)", fontWeight = FontWeight.Medium)
        Slider(
            value = bassLevel,
            onValueChange = { 
                bassLevel = it
                sendCommand("SET_BASS_LEVEL", "level", (it * 1000).toInt().toShort()) 
            }
        )

        Text("Virtualizer 3D (${(virtualizerLevel * 100).toInt()}%)", fontWeight = FontWeight.Medium)
        Slider(
            value = virtualizerLevel,
            onValueChange = { 
                virtualizerLevel = it
                sendCommand("SET_VIRTUALIZER_LEVEL", "level", (it * 1000).toInt().toShort()) 
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        // --- PRESET EQUALIZER ---
        Text("Equalizer Preset", fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val eqPresets = listOf("Normal" to 0, "Rock" to 1, "Pop" to 2, "Jazz" to 3, "Classical" to 4)
            eqPresets.forEach { (name, index) ->
                FilterChip(
                    selected = eqPreset == index,
                    onClick = { 
                        eqPreset = index
                        sendCommand("SET_EQ_PRESET", "preset", index.toShort())
                    },
                    label = { Text(name) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // --- EFEK GEMA (REVERB) ---
        Text("Efek Gema (Echo)", fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val reverbPresets = listOf(
                "Mati" to 0, 
                "Kecil" to 1, 
                "Sedang" to 2, 
                "Besar" to 3, 
                "Aula" to 4
            )
            reverbPresets.forEach { (name, index) ->
                FilterChip(
                    selected = reverbPreset == index,
                    onClick = { 
                        reverbPreset = index
                        sendCommand("SET_REVERB_PRESET", "preset", index.toShort())
                    },
                    label = { Text(name) }
                )
            }
        }
        
        Spacer(modifier = Modifier.height(40.dp))
    }
}
