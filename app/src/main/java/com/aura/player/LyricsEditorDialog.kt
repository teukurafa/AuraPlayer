package com.aura.player

import android.net.Uri
import android.widget.Toast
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.session.MediaController
import kotlinx.coroutines.launch

private const val STUDIO_BASE_URL = "https://teukurafa.github.io/auraplayer-policy/studio/"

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
    var isFetchingOnline by remember { mutableStateOf(false) }
    var showStudioWebView by remember { mutableStateOf(false) }

    val studioUrl = remember(primaryColor) {
        val hexAccent = String.format("%06X", 0xFFFFFF and primaryColor.toArgb())
        "$STUDIO_BASE_URL?accent=$hexAccent"
    }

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

    // Tandai waktu di baris pertama yang belum memiliki timestamp [mm:ss.xx]
    fun markCurrentTime() {
        val currentPos = controller?.currentPosition ?: 0L
        val timestamp = LrcParser.formatTimestamp(currentPos)

        val timePrefixRegex = Regex("""^\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?].*""")
        val metaTagRegex = Regex("""^\[(ar|ti|al|au|by|length|re|ve|offset):.*]$""", RegexOption.IGNORE_CASE)

        val lines = lyricsText.lines().toMutableList()
        val nextUntimedIndex = lines.indexOfFirst { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !timePrefixRegex.matches(trimmed) && !metaTagRegex.matches(trimmed)
        }

        if (nextUntimedIndex >= 0) {
            lines[nextUntimedIndex] = "$timestamp ${lines[nextUntimedIndex].trim()}"
            lyricsText = lines.joinToString("\n")
        } else {
            val suffix = if (lyricsText.isNotEmpty() && !lyricsText.endsWith("\n")) "\n" else ""
            lyricsText = "$lyricsText$suffix$timestamp "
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
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Baris 1: Catat Waktu & Upload .lrc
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

                // Baris 2: Unduh Lirik Online (LRCLIB)
                OutlinedButton(
                    onClick = {
                        if (isFetchingOnline) return@OutlinedButton
                        isFetchingOnline = true
                        scope.launch {
                            val durationMs = controller?.duration?.takeIf { it > 0L } ?: 0L
                            val result = OnlineLyricsFetcher.fetchFromLrcLib(
                                title = title,
                                artist = artist,
                                durationMs = durationMs
                            )
                            result.onSuccess { fetched ->
                                lyricsText = fetched.lrcText
                                val label = if (fetched.isSynced) "Lirik sinkron (.lrc)" else "Lirik teks polos"
                                Toast.makeText(
                                    context,
                                    "$label ditemukan! Klik Simpan untuk mematenkan.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Lirik tidak ditemukan",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            isFetchingOnline = false
                        }
                    },
                    enabled = !isFetchingOnline,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = onSurfaceColor)
                ) {
                    if (isFetchingOnline) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = primaryColor
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mencari lirik online...", fontSize = 11.sp)
                    } else {
                        Icon(Icons.Default.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Unduh Lirik Online", fontSize = 11.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Baris 3: Buka AuraPlayer Studio AI di dalam WebView internal (tanpa Chrome/URL)
                Button(
                    onClick = { showStudioWebView = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor.copy(alpha = 0.16f),
                        contentColor = primaryColor
                    )
                ) {
                    Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buat Lirik / Subtitle (Studio AI)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Kotak teks lirik
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = primaryColor)
                    }
                } else {
                    OutlinedTextField(
                        value = lyricsText,
                        onValueChange = { lyricsText = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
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
                            // 1. Selalu simpan ke database lokal aplikasi (aman untuk Scoped Storage)
                            repository.saveLyrics(mediaUri, title, artist, lyricsText)

                            // 2. Smart Save: tulis juga ke <nama_file_master>.lrc di folder lagu jika path tersedia
                            val cached = runCatching { MediaCache.load(context) }.getOrNull().orEmpty()
                            val matchedPath = cached.firstOrNull {
                                it.uri == mediaUri || mediaUri.endsWith("/${it.id}")
                            }?.path
                            if (!matchedPath.isNullOrBlank() && lyricsText.isNotBlank()) {
                                val exportRes = LocalLyricsAutoLoader.exportLyricsToLrcFile(
                                    audioFilePath = matchedPath,
                                    lrcContent = lyricsText
                                )
                                exportRes.onSuccess { path ->
                                    Toast.makeText(context, "Tersimpan: ${path.substringAfterLast('/')}", Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    Toast.makeText(context, "Lirik tersimpan di aplikasi", Toast.LENGTH_SHORT).show()
                                }
                            }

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

    if (showStudioWebView) {
        Dialog(
            onDismissRequest = { showStudioWebView = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            LyricMakerWebViewScreen(
                url = studioUrl,
                title = "Lyric Maker",
                accentColor = primaryColor,
                onBack = { showStudioWebView = false }
            )
        }
    }
}
