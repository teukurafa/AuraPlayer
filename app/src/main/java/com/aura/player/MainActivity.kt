package com.aura.player

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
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
    
    // State untuk Bass Boost
    var bassLevel by remember { mutableStateOf(0f) }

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

    // Fungsi untuk mengirim perintah ke Service
    fun sendBassCommand(level: Float) {
        val sessionCommand = androidx.media3.session.SessionCommand("SET_BASS_LEVEL", Bundle.EMPTY)
        val args = Bundle().apply { putShort("level", (level * 1000).toInt().toShort()) }
        controller?.sendCustomCommand(sessionCommand, args)
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "AuraPlayer",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(30.dp))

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

        Spacer(modifier = Modifier.height(30.dp))

        Button(onClick = { filePicker.launch("audio/*") }, modifier = Modifier.fillMaxWidth()) {
            Text("Pilih File Audio")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { if (isPlaying) controller?.pause() else controller?.play() },
            enabled = controller != null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isPlaying) "PAUSE" else "PLAY")
        }

        Spacer(modifier = Modifier.height(30.dp))

        // --- FITUR BASS BOOST ---
        Text(text = "Bass Boost (${(bassLevel * 100).toInt()}%)", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Slider(
            value = bassLevel,
            onValueChange = { 
                bassLevel = it
                sendBassCommand(it) // Kirim perintah secara real-time
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
