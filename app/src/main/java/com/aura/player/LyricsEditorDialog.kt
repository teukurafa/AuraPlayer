package com.aura.player

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsEditorDialog(
    mediaUri: String,
    title: String,
    artist: String,
    controller: MediaController?,
    repository: PlaylistRepository,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var lyricsText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    
    // Muat lirik yang sudah ada
    LaunchedEffect(mediaUri) {
        val existing = repository.getLyrics(mediaUri)
        if (existing != null) {
            lyricsText = existing.lrcText
        }
        isLoading = false
    }
    
    // Upload .lrc dari penyimpanan
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val content = context.contentResolver.openInputStream(it)?.bufferedReader()?.readText()
                if (content != null) {
                    lyricsText = content
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
    
    // Tandai waktu di baris yang sedang aktif
    fun markCurrentTime() {
        val currentPos = controller?.currentPosition ?: 0L
        val timestamp = LrcParser.formatTimestamp(currentPos)
        
        val lines = lyricsText.lines()
        val lastLineIndex = lines.indexOfLast { it.isNotBlank() }
        
        if (lastLineIndex >= 0) {
            val newLines = lines.toMutableList()
            newLines[lastLineIndex] = "$timestamp ${newLines[lastLineIndex].trim()}"
            lyricsText = newLines.joinToString("\n")
        } else {
            lyricsText = "$timestamp "
        }
    }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF282828),
        title = {
            Column {
                Text("Lirik — $title", color = Color.White, fontWeight = FontWeight.Bold)
                Text(artist, color = Color.Gray, fontSize = 12.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Tombol Aksi
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { markCurrentTime() },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF1DB954))
                    ) {
                        Icon(Icons.Default.AccessTime, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tandai Waktu", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch("*/*") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Upload, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Upload .lrc", fontSize = 11.sp)
                    }
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                OutlinedButton(
                    onClick = { showDownloadDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Download Lirik (Segera Hadir)", fontSize = 11.sp)
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Kotak teks lirik
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color(0xFF1DB954))
                    }
                } else {
                    OutlinedTextField(
                        value = lyricsText,
                        onValueChange = { lyricsText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
                        placeholder = { 
                            Text(
                                "Ketik lirik di sini...\n\n" +
                                "Tekan 'Tandai Waktu' saat lagu mencapai baris tertentu.\n\n" +
                                "Format otomatis:\n[00:12.50] Baris lirik",
                                color = Color.Gray,
                                fontSize = 12.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF1DB954),
                            unfocusedBorderColor = Color(0xFF3E3E3E)
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    isSaving = true
                    scope.launch {
                        try {
                            repository.saveLyrics(mediaUri, title, artist, lyricsText)
                            onSaved()
                        } catch (e: Exception) {
                            e.printStackTrace()
                        } finally {
                            isSaving = false
                        }
                    }
                },
                enabled = !isSaving,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
            ) {
                if (isSaving) CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black)
                else Text("Simpan", color = Color.Black)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal", color = Color.Gray) }
        }
    )
    
    // Dialog Download (placeholder untuk backend nanti)
    if (showDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            containerColor = Color(0xFF282828),
            title = { Text("Download Lirik", color = Color.White, fontWeight = FontWeight.Bold) },
            text = { 
                Text(
                    "Fitur download lirik dari internet akan hadir di versi mendatang.\n\n" +
                    "Saat ini, Anda bisa:\n" +
                    "• Menulis lirik manual\n" +
                    "• Upload file .lrc\n" +
                    "• Menggunakan tombol 'Tandai Waktu'",
                    color = Color.Gray,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showDownloadDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
                ) { Text("OK", color = Color.Black) }
            }
        )
    }
}
