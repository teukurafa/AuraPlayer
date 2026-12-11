package com.aura.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditTagDialog(
    media: ScannedMedia,
    controller: MediaController? = null,
    onDismiss: () -> Unit,
    onSaved: (message: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accentGreen = Color(0xFF1DB954)

    var title by remember { mutableStateOf(media.title) }
    var artist by remember { mutableStateOf(media.artist) }
    var album by remember { mutableStateOf(media.album) }
    var albumArtist by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var trackNumber by remember { mutableStateOf("") }
    var discNumber by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }

    var existingCoverBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pickedCoverBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var removeCover by remember { mutableStateOf(false) }

    var isLoadingTags by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    }.getOrNull()
                }
                if (decoded != null) {
                    pickedCoverBitmap = decoded
                    removeCover = false
                    statusError = null
                } else {
                    statusError = "Gagal memuat gambar sampul dari galeri."
                }
            }
        }
    }

    LaunchedEffect(media.path, media.uri) {
        isLoadingTags = true
        val info = TagEditor.readTags(
            filePath = media.path,
            context = context,
            mediaUri = media.uri
        )
        title = info.title.ifBlank { media.title }
        artist = info.artist.ifBlank { media.artist }
        album = info.album.ifBlank { media.album }
        albumArtist = info.albumArtist
        year = info.year
        genre = info.genre
        trackNumber = info.trackNumber
        discNumber = info.discNumber
        composer = info.composer
        comment = info.comment

        val cover = TagEditor.readCoverArt(
            filePath = media.path,
            context = context,
            mediaUri = media.uri
        )
        existingCoverBitmap = cover
        isLoadingTags = false
    }

    val previewBitmap = when {
        removeCover -> null
        pickedCoverBitmap != null -> pickedCoverBitmap
        else -> existingCoverBitmap
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = Color(0xFF1A1C20),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.EditNote, contentDescription = null, tint = accentGreen)
                Text(
                    text = "Tag & Cover Studio",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }
        },
        text = {
            if (isLoadingTags) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accentGreen)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Bagian Gambar Album / Sampul
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF121417))
                            .border(1.dp, Color(0xFF2B2F36), RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF24272E)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = "Pratinjau Cover",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Image(
                                    painter = painterResource(id = R.drawable.default_cover),
                                    contentDescription = "Default Cover",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gambar Album / Sampul",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = when {
                                    removeCover -> "Akan dihapus saat disimpan"
                                    pickedCoverBitmap != null -> "Gambar baru siap disimpan"
                                    existingCoverBitmap != null -> "Sampul tersedia"
                                    else -> "Menggunakan sampul bawaan"
                                },
                                color = if (removeCover) Color(0xFFFF6B6B) else Color.Gray,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { imagePickerLauncher.launch("image/*") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Default.Image, null, tint = accentGreen, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Ganti", color = Color.White, fontSize = 11.sp)
                                }

                                if (previewBitmap != null || existingCoverBitmap != null) {
                                    OutlinedButton(
                                        onClick = {
                                            pickedCoverBitmap = null
                                            removeCover = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Hapus", color = Color(0xFFFF6B6B), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    TagField(label = "Judul", value = title, onValueChange = { title = it }, accentGreen = accentGreen)
                    TagField(label = "Artis", value = artist, onValueChange = { artist = it }, accentGreen = accentGreen)
                    TagField(label = "Album", value = album, onValueChange = { album = it }, accentGreen = accentGreen)
                    TagField(label = "Artis Album", value = albumArtist, onValueChange = { albumArtist = it }, accentGreen = accentGreen)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(
                            label = "Tahun",
                            value = year,
                            onValueChange = { year = it },
                            accentGreen = accentGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TagField(
                            label = "Genre",
                            value = genre,
                            onValueChange = { genre = it },
                            accentGreen = accentGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(
                            label = "No. Trek",
                            value = trackNumber,
                            onValueChange = { trackNumber = it },
                            accentGreen = accentGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TagField(
                            label = "No. Disk",
                            value = discNumber,
                            onValueChange = { discNumber = it },
                            accentGreen = accentGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    TagField(label = "Komposer", value = composer, onValueChange = { composer = it }, accentGreen = accentGreen)
                    TagField(label = "Komentar / Catatan", value = comment, onValueChange = { comment = it }, accentGreen = accentGreen)

                    statusError?.let { err ->
                        Text(err, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && !isLoadingTags,
                onClick = {
                    isSaving = true
                    statusError = null
                    scope.launch {
                        val result = TagEditor.writeTags(
                            context = context,
                            mediaId = media.id,
                            filePath = media.path,
                            title = title,
                            artist = artist,
                            album = album,
                            albumArtist = albumArtist,
                            year = year,
                            genre = genre,
                            trackNumber = trackNumber,
                            discNumber = discNumber,
                            composer = composer,
                            comment = comment,
                            coverBitmap = pickedCoverBitmap,
                            removeCover = removeCover,
                            mediaUri = media.uri,
                            controller = controller
                        )
                        isSaving = false
                        result.fold(
                            onSuccess = { msg -> onSaved(msg) },
                            onFailure = { err -> statusError = err.message ?: "Gagal menyimpan tag." }
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentGreen,
                    contentColor = Color.Black
                )
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.Black,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Menyimpan...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                } else {
                    Text("Simpan", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSaving,
                onClick = onDismiss
            ) {
                Text("Batal", color = Color.Gray)
            }
        }
    )
}

@Composable
private fun TagField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    accentGreen: Color,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = accentGreen,
            unfocusedBorderColor = Color(0xFF343840),
            focusedLabelColor = accentGreen,
            unfocusedLabelColor = Color.Gray
        )
    )
}
