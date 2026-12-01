package com.aura.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    controller: MediaController?,
    onDismiss: () -> Unit
) {
    if (controller == null) return

    var mediaItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var currentIndex by remember { mutableStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleMode by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(Player.REPEAT_MODE_OFF) }

    // Sinkronisasi state dengan MediaController
    DisposableEffect(controller) {
        fun updateState() {
            val count = controller.mediaItemCount
            val items = mutableListOf<MediaItem>()
            for (i in 0 until count) {
                items.add(controller.getMediaItemAt(i))
            }
            mediaItems = items
            currentIndex = controller.currentMediaItemIndex
            isPlaying = controller.isPlaying
            shuffleMode = controller.shuffleModeEnabled
            repeatMode = controller.repeatMode
        }

        updateState()

        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updateState()
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                shuffleMode = shuffleModeEnabled
            }
            override fun onRepeatModeChanged(newRepeatMode: Int) {
                repeatMode = newRepeatMode
            }
        }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }

    val listState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        controller.moveMediaItem(from.index, to.index)
        // Update local list instantly to avoid flicker
        val list = mediaItems.toMutableList()
        list.add(to.index, list.removeAt(from.index))
        mediaItems = list
        
        // Update currentIndex if the playing track was moved
        if (currentIndex == from.index) {
            currentIndex = to.index
        } else if (from.index < currentIndex && to.index >= currentIndex) {
            currentIndex--
        } else if (from.index > currentIndex && to.index <= currentIndex) {
            currentIndex++
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121212),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.Gray) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "Tutup", tint = Color.White)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Antrean Main", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("${mediaItems.size}", color = Color.Gray, fontSize = 14.sp)
                }
                
                // Tombol Siklus Mode (Shuffle -> Repeat One -> Repeat All -> Off)
                var showModeMenu by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { showModeMenu = true }) {
                        val (text, icon) = when {
                            shuffleMode -> "Acak" to Icons.Default.Shuffle
                            repeatMode == Player.REPEAT_MODE_ONE -> "Ulangi 1" to Icons.Default.RepeatOne
                            repeatMode == Player.REPEAT_MODE_ALL -> "Ulangi" to Icons.Default.Repeat
                            else -> "Mati" to Icons.Default.Pause
                        }
                        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text, color = Color.White, fontSize = 14.sp)
                    }
                    DropdownMenu(
                        expanded = showModeMenu,
                        onDismissRequest = { showModeMenu = false },
                        modifier = Modifier.background(Color(0xFF282828))
                    ) {
                        DropdownMenuItem(
                            text = { Text("Acak", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Shuffle, null, tint = Color.White) },
                            onClick = {
                                controller.shuffleModeEnabled = true
                                controller.repeatMode = Player.REPEAT_MODE_OFF
                                showModeMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Ulangi Satu", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.RepeatOne, null, tint = Color.White) },
                            onClick = {
                                controller.shuffleModeEnabled = false
                                controller.repeatMode = Player.REPEAT_MODE_ONE
                                showModeMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Ulangi Semua", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Repeat, null, tint = Color.White) },
                            onClick = {
                                controller.shuffleModeEnabled = false
                                controller.repeatMode = Player.REPEAT_MODE_ALL
                                showModeMenu = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Berhenti (Tanpa Otomatis)", color = Color.White) },
                            leadingIcon = { Icon(Icons.Default.Pause, null, tint = Color.White) },
                            onClick = {
                                controller.shuffleModeEnabled = false
                                controller.repeatMode = Player.REPEAT_MODE_OFF
                                showModeMenu = false
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0xFF282828), thickness = 1.dp)

            // List Antrean
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(mediaItems, key = { index, item -> item.mediaId + index }) { index, item ->
                    ReorderableItem(reorderableState, key = item.mediaId + index) { isDragging ->
                        val isCurrent = index == currentIndex
                        val bgColor = if (isCurrent) Color(0xFF1DB954).copy(alpha = 0.15f) else Color.Transparent
                        
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bgColor)
                                .clickable {
                                    controller.seekToDefaultPosition(index)
                                    controller.play()
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle()
                            ) {
                                Icon(Icons.Default.DragHandle, "Geser", tint = Color.Gray)
                            }
                            
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.mediaMetadata.title?.toString() ?: "Unknown",
                                    color = if (isCurrent) Color(0xFF1DB954) else Color.White,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 14.sp
                                )
                                if (isCurrent) {
                                    Text("Sedang diputar", color = Color(0xFF1DB954), fontSize = 11.sp)
                                }
                            }

                            IconButton(
                                onClick = { controller.removeMediaItem(index) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Close, "Hapus dari antrean", tint = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    }
}
