package com.aura.player

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.media3.session.MediaController
import kotlin.math.abs

enum class GestureMode { NONE, BRIGHTNESS, VOLUME, SEEK }

@Composable
fun GestureOverlay(
    controller: MediaController?,
    onBrightnessChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSeekChange: (Long, Boolean) -> Unit,
    onSingleTap: () -> Unit,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.toFloat()
    val screenHeight = configuration.screenHeightDp.toFloat()
    
    var gestureMode by remember { mutableStateOf(GestureMode.NONE) }
    var initialX by remember { mutableStateOf(0f) }
    var initialY by remember { mutableStateOf(0f) }
    var accumulatedDelta by remember { mutableStateOf(0f) }
    var startPosition by remember { mutableStateOf(0L) }
    var currentZoom by remember { mutableStateOf(1f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() }
                )
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        initialX = offset.x
                        initialY = offset.y
                        accumulatedDelta = 0f
                        gestureMode = if (offset.x < size.width / 2) GestureMode.BRIGHTNESS else GestureMode.VOLUME
                    },
                    onDragEnd = {
                        gestureMode = GestureMode.NONE
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        accumulatedDelta += dragAmount
                        val deltaPercent = -accumulatedDelta / screenHeight
                        when (gestureMode) {
                            GestureMode.BRIGHTNESS -> onBrightnessChange(deltaPercent)
                            GestureMode.VOLUME -> onVolumeChange(deltaPercent)
                            else -> {}
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        initialX = offset.x
                        accumulatedDelta = 0f
                        startPosition = controller?.currentPosition ?: 0L
                        gestureMode = GestureMode.SEEK
                    },
                    onDragEnd = {
                        gestureMode = GestureMode.NONE
                        onSeekChange(startPosition, true)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumulatedDelta += dragAmount
                        val duration = controller?.duration ?: 0L
                        val deltaMs = (accumulatedDelta / screenWidth * duration).toLong()
                        val newPos = (startPosition + deltaMs).coerceIn(0L, duration)
                        onSeekChange(newPos, false)
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    currentZoom = (currentZoom * zoom).coerceIn(1f, 3f)
                    onZoomChange(currentZoom)
                }
            }
    )
}
