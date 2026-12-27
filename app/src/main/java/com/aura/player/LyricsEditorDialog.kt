package com.aura.player

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val fieldUnfocusedBorder = onSurfaceColor.copy(alpha = 0.25f)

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
        containerColor = surfaceColor,
        title = {
            Column {
                Text(
                    stringResource(R.string.lyrics_editor_title, title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
                Text(artist, color = mutedColor, fontSize = 12.sp)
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
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = primaryColor)
                    ) {
                        Icon(Icons.Default.AccessTime, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.lyrics_mark_time), fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch("*/*") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = onSurfaceColor)
                    ) {
                        Icon(Icons.Default.Upload, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.lyrics_upload_lrc), fontSize = 11.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = { showDownloadDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onSurfaceColor)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.lyrics_download_coming_soon), fontSize = 11.sp)
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Kotak teks lirik
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = primaryColor)
                    }
                } else {
                    OutlinedTextField(
                        value = lyricsText,
                        onValueChange = { lyricsText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp),
                        placeholder = {
                            Text(
                                stringResource(R.string.lyrics_placeholder),
                                color = mutedColor,
                                fontSize = 12.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = onSurfaceColor,
                            unfocusedTextColor = onSurfaceColor,
                            focusedBorderColor = primaryColor,
                            unfocusedBorderColor = fieldUnfocusedBorder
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                if (isSaving) CircularProgressIndicator(modifier = Modifier.size(16.dp), color = onPrimaryColor)
                else Text(stringResource(R.string.tag_save), color = onPrimaryColor)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tag_cancel), color = mutedColor)
            }
        }
    )

    // Dialog Download (placeholder untuk backend nanti)
    if (showDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadDialog = false },
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(R.string.lyrics_download_title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    stringResource(R.string.lyrics_download_desc),
                    color = mutedColor,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showDownloadDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(stringResource(R.string.lyrics_ok), color = onPrimaryColor)
                }
            }
        )
    }
}
