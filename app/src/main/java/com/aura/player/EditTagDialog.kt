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
import androidx.compose.ui.res.stringResource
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

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.14f)
    val fieldUnfocusedBorder = onSurfaceColor.copy(alpha = 0.25f)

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
                    statusError = context.getString(R.string.tag_cover_load_error)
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
        containerColor = surfaceColor,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.EditNote, contentDescription = null, tint = primaryColor)
                Text(
                    text = stringResource(R.string.tag_dialog_title),
                    color = onSurfaceColor,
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
                    CircularProgressIndicator(color = primaryColor)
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
                            .background(surfaceVariantColor.copy(alpha = 0.55f))
                            .border(1.dp, borderSubtle, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(surfaceVariantColor),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = stringResource(R.string.tag_cover_preview_cd),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Image(
                                    painter = painterResource(id = R.drawable.default_cover),
                                    contentDescription = stringResource(R.string.tag_cover_default_cd),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.tag_cover_section_title),
                                color = onSurfaceColor,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = when {
                                    removeCover -> stringResource(R.string.tag_cover_status_remove)
                                    pickedCoverBitmap != null -> stringResource(R.string.tag_cover_status_new)
                                    existingCoverBitmap != null -> stringResource(R.string.tag_cover_status_available)
                                    else -> stringResource(R.string.tag_cover_status_default)
                                },
                                color = if (removeCover) errorColor else mutedColor,
                                fontSize = 11.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { imagePickerLauncher.launch("image/*") },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Icon(Icons.Default.Image, null, tint = primaryColor, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.tag_cover_change), color = onSurfaceColor, fontSize = 11.sp)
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
                                        Icon(Icons.Default.DeleteOutline, null, tint = errorColor, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(stringResource(R.string.tag_cover_remove), color = errorColor, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    TagField(
                        label = stringResource(R.string.tag_field_title),
                        value = title,
                        onValueChange = { title = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )
                    TagField(
                        label = stringResource(R.string.tag_field_artist),
                        value = artist,
                        onValueChange = { artist = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )
                    TagField(
                        label = stringResource(R.string.tag_field_album),
                        value = album,
                        onValueChange = { album = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )
                    TagField(
                        label = stringResource(R.string.tag_field_album_artist),
                        value = albumArtist,
                        onValueChange = { albumArtist = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(
                            label = stringResource(R.string.tag_field_year),
                            value = year,
                            onValueChange = { year = it },
                            primaryColor = primaryColor,
                            textColor = onSurfaceColor,
                            unfocusedBorderColor = fieldUnfocusedBorder,
                            mutedColor = mutedColor,
                            modifier = Modifier.weight(1f)
                        )
                        TagField(
                            label = stringResource(R.string.tag_field_genre),
                            value = genre,
                            onValueChange = { genre = it },
                            primaryColor = primaryColor,
                            textColor = onSurfaceColor,
                            unfocusedBorderColor = fieldUnfocusedBorder,
                            mutedColor = mutedColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagField(
                            label = stringResource(R.string.tag_field_track),
                            value = trackNumber,
                            onValueChange = { trackNumber = it },
                            primaryColor = primaryColor,
                            textColor = onSurfaceColor,
                            unfocusedBorderColor = fieldUnfocusedBorder,
                            mutedColor = mutedColor,
                            modifier = Modifier.weight(1f)
                        )
                        TagField(
                            label = stringResource(R.string.tag_field_disc),
                            value = discNumber,
                            onValueChange = { discNumber = it },
                            primaryColor = primaryColor,
                            textColor = onSurfaceColor,
                            unfocusedBorderColor = fieldUnfocusedBorder,
                            mutedColor = mutedColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    TagField(
                        label = stringResource(R.string.tag_field_composer),
                        value = composer,
                        onValueChange = { composer = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )
                    TagField(
                        label = stringResource(R.string.tag_field_comment),
                        value = comment,
                        onValueChange = { comment = it },
                        primaryColor = primaryColor,
                        textColor = onSurfaceColor,
                        unfocusedBorderColor = fieldUnfocusedBorder,
                        mutedColor = mutedColor
                    )

                    statusError?.let { err ->
                        Text(err, color = errorColor, fontSize = 12.sp)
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
                            onFailure = { err ->
                                statusError = err.message ?: context.getString(R.string.tag_save_error)
                            }
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = onPrimaryColor,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.tag_saving), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                } else {
                    Text(stringResource(R.string.tag_save), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSaving,
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.tag_cancel), color = mutedColor)
            }
        }
    )
}

@Composable
private fun TagField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    primaryColor: Color,
    textColor: Color,
    unfocusedBorderColor: Color,
    mutedColor: Color,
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
            focusedTextColor = textColor,
            unfocusedTextColor = textColor,
            focusedBorderColor = primaryColor,
            unfocusedBorderColor = unfocusedBorderColor,
            focusedLabelColor = primaryColor,
            unfocusedLabelColor = mutedColor
        )
    )
}
