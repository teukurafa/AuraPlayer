package com.aura.player

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private val queueVideoExtensions = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "m4v"
)

private data class QueueEntry(
    val uid: String,
    val mediaItem: MediaItem
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun QueueSheet(
    controller: MediaController?,
    onDismiss: () -> Unit
) {
    if (controller == null) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auraPrefs = remember { AuraPrefs(context) }
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val dividerColor = onSurfaceColor.copy(alpha = 0.14f)
    val cardBgNormal = surfaceVariantColor.copy(alpha = 0.45f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.12f)

    var queueEntries by remember { mutableStateOf<List<QueueEntry>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleMode by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }

    var isDraggingAny by remember { mutableStateOf(false) }
    var dragStartIndex by remember { mutableIntStateOf(-1) }
    var dragLastIndex by remember { mutableIntStateOf(-1) }

    fun buildEntriesFromController(): List<QueueEntry> {
        val count = controller.mediaItemCount
        val occurrenceMap = mutableMapOf<String, Int>()
        val result = ArrayList<QueueEntry>(count)
        for (i in 0 until count) {
            val item = controller.getMediaItemAt(i)
            val baseId = item.mediaId.ifEmpty { "track_$i" }
            val occurrence = (occurrenceMap[baseId] ?: 0) + 1
            occurrenceMap[baseId] = occurrence
            result.add(
                QueueEntry(
                    uid = "${baseId}__occ_$occurrence",
                    mediaItem = item
                )
            )
        }
        return result
    }

    DisposableEffect(controller) {
        fun updateState(forceRebuildList: Boolean = true) {
            if (forceRebuildList && !isDraggingAny) {
                queueEntries = buildEntriesFromController()
            }
            currentIndex = controller.currentMediaItemIndex
            isPlaying = controller.isPlaying
            shuffleMode = controller.shuffleModeEnabled
            repeatMode = controller.repeatMode
        }

        updateState(forceRebuildList = true)

        val listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                updateState(forceRebuildList = true)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                updateState(forceRebuildList = false)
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

    LaunchedEffect(Unit) {
        val target = controller.currentMediaItemIndex
        if (target > 1 && target < controller.mediaItemCount) {
            listState.scrollToItem(target - 1)
        }
    }

    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        if (dragStartIndex == -1) {
            dragStartIndex = from.index
        }
        dragLastIndex = to.index

        val updatedList = queueEntries.toMutableList()
        if (from.index in updatedList.indices && to.index in updatedList.indices) {
            updatedList.add(to.index, updatedList.removeAt(from.index))
            queueEntries = updatedList

            if (currentIndex == from.index) {
                currentIndex = to.index
            } else if (from.index < currentIndex && to.index >= currentIndex) {
                currentIndex--
            } else if (from.index > currentIndex && to.index <= currentIndex) {
                currentIndex++
            }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor,
        dragHandle = { BottomSheetDefaults.DragHandle(color = mutedColor) }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                // Header Antrean + Kontrol Mode Selaras dengan Layar Player
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Default.Close,
                                stringResource(R.string.action_close),
                                tint = onSurfaceColor
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.queue_title),
                                color = onSurfaceColor,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.queue_count, queueEntries.size),
                                color = mutedColor,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Tombol Acak & Ulangi terpisah dan identik dengan Layar Player
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = {
                                val nextShuffle = !shuffleMode
                                shuffleMode = nextShuffle
                                controller.shuffleModeEnabled = nextShuffle
                                scope.launch { auraPrefs.setShuffleEnabled(nextShuffle) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = stringResource(R.string.queue_shuffle_cd),
                                tint = if (shuffleMode) primaryColor else mutedColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        TextButton(
                            onClick = {
                                val nextRepeat = when (repeatMode) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                                repeatMode = nextRepeat
                                controller.repeatMode = nextRepeat
                                scope.launch { auraPrefs.setRepeatMode(nextRepeat) }
                            },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = surfaceVariantColor,
                                contentColor = if (repeatMode != Player.REPEAT_MODE_OFF) primaryColor else onSurfaceColor
                            ),
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            val (label, icon) = when (repeatMode) {
                                Player.REPEAT_MODE_ONE -> stringResource(R.string.queue_repeat_one) to Icons.Default.RepeatOne
                                Player.REPEAT_MODE_ALL -> stringResource(R.string.queue_repeat_all) to Icons.Default.Repeat
                                else -> stringResource(R.string.queue_repeat_off) to Icons.Default.Repeat
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = label,
                                tint = if (repeatMode != Player.REPEAT_MODE_OFF) primaryColor else mutedColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (repeatMode != Player.REPEAT_MODE_OFF) primaryColor else onSurfaceColor
                            )
                        }
                    }
                }

                HorizontalDivider(color = dividerColor, thickness = 1.dp)
                Spacer(modifier = Modifier.height(8.dp))

                // Daftar Antrean Lagu & Video
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = queueEntries,
                        key = { _, entry -> entry.uid }
                    ) { index, entry ->
                        ReorderableItem(
                            state = reorderableState,
                            key = entry.uid
                        ) { isDragging ->
                            val isCurrent = index == currentIndex
                            val item = entry.mediaItem

                            val elevation by animateDpAsState(
                                targetValue = if (isDragging) 10.dp else 0.dp,
                                animationSpec = tween(150),
                                label = "card_elevation"
                            )

                            val cardBgColor by animateColorAsState(
                                targetValue = when {
                                    isDragging -> surfaceVariantColor
                                    isCurrent -> primaryColor.copy(alpha = 0.14f)
                                    else -> cardBgNormal
                                },
                                animationSpec = tween(150),
                                label = "card_bg"
                            )

                            val borderColor by animateColorAsState(
                                targetValue = when {
                                    isDragging -> primaryColor
                                    isCurrent -> primaryColor.copy(alpha = 0.45f)
                                    else -> borderSubtle
                                },
                                animationSpec = tween(150),
                                label = "card_border"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(elevation, RoundedCornerShape(12.dp))
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(cardBgColor)
                                    .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isDragging) {
                                        controller.seekToDefaultPosition(index)
                                        controller.play()
                                    }
                                    .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .draggableHandle(
                                            onDragStarted = {
                                                isDraggingAny = true
                                                dragStartIndex = index
                                                dragLastIndex = index
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                val from = dragStartIndex
                                                val to = dragLastIndex
                                                isDraggingAny = false
                                                dragStartIndex = -1
                                                dragLastIndex = -1

                                                if (from != -1 && to != -1 && from != to) {
                                                    controller.moveMediaItem(from, to)
                                                }
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = stringResource(R.string.queue_drag_cd),
                                        tint = if (isDragging) primaryColor else mutedColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Text(
                                    text = "${index + 1}",
                                    color = if (isCurrent) primaryColor else mutedColor,
                                    fontSize = 11.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.width(22.dp)
                                )

                                QueueCoverThumbnail(mediaItem = item)

                                Spacer(modifier = Modifier.width(10.dp))

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 6.dp)
                                ) {
                                    Text(
                                        text = item.mediaMetadata.title?.toString()
                                            ?: stringResource(R.string.queue_unknown_title),
                                        color = if (isCurrent) primaryColor else onSurfaceColor,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 13.5.sp
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val artistName = item.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.queue_unknown_artist)
                                    Text(
                                        text = if (isCurrent) stringResource(R.string.queue_now_playing, artistName)
                                        else artistName,
                                        color = if (isCurrent) primaryColor.copy(alpha = 0.85f) else mutedColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 11.5.sp
                                    )
                                }

                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .size(30.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AnimatedEqualizer(
                                            isPlaying = isPlaying,
                                            color = primaryColor
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = {
                                            val removedTitle = item.mediaMetadata.title?.toString()
                                                ?: context.getString(R.string.queue_unknown_title)
                                            if (index in 0 until controller.mediaItemCount) {
                                                controller.removeMediaItem(index)
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.queue_removed_snackbar, removedTitle)
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.queue_remove_cd),
                                            tint = mutedColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun QueueCoverThumbnail(mediaItem: MediaItem) {
    val context = LocalContext.current
    val mediaUri = mediaItem.localConfiguration?.uri
    val uriStr = mediaUri?.toString().orEmpty()
    val artworkUri = mediaItem.mediaMetadata.artworkUri
    val isVideo = remember(uriStr) {
        val ext = uriStr.substringBefore('?').substringAfterLast('.', "").lowercase()
        uriStr.contains("/video/media/") || ext in queueVideoExtensions
    }

    var resolvedModel by remember(uriStr, artworkUri) {
        mutableStateOf<Any?>(artworkUri)
    }

    LaunchedEffect(uriStr, artworkUri, isVideo) {
        if (uriStr.isBlank()) {
            resolvedModel = artworkUri
            return@LaunchedEffect
        }

        val filePath = if (mediaUri?.scheme == "file") mediaUri.path.orEmpty() else ""

        if (isVideo) {
            val videoId = uriStr.substringAfterLast('/').toLongOrNull()
                ?: uriStr.hashCode().toLong()
            val thumbFile = MediaScanner.getOrCreateVideoThumbnail(
                context = context,
                videoId = videoId,
                videoUri = uriStr,
                videoPath = filePath
            )
            resolvedModel = thumbFile ?: artworkUri
        } else {
            resolvedModel = TagEditor.resolveCoverModel(
                context = context,
                filePath = filePath,
                mediaUri = uriStr,
                fallbackUri = artworkUri
            )
        }
    }

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        AsyncImage(
            model = resolvedModel,
            contentDescription = null,
            placeholder = painterResource(id = R.drawable.default_cover),
            error = painterResource(id = R.drawable.default_cover),
            fallback = painterResource(id = R.drawable.default_cover),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        if (isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "VIDEO",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
