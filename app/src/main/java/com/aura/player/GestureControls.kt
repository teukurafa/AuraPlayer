package com.aura.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs

enum class GestureMode { NONE, BRIGHTNESS, VOLUME, SEEK }

@Composable
fun GestureOverlay(
    onBrightnessChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onSeekChange: (Float, Boolean) -> Unit,
    onSingleTap: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onGestureStart: (GestureMode) -> Unit = {},
    onGestureEnd: (GestureMode) -> Unit = {},
    onDoubleTapLeft: () -> Unit = {},
    onDoubleTapRight: () -> Unit = {},
    isLocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    val currentOnBrightness = rememberUpdatedState(onBrightnessChange)
    val currentOnVolume = rememberUpdatedState(onVolumeChange)
    val currentOnSeek = rememberUpdatedState(onSeekChange)
    val currentOnTap = rememberUpdatedState(onSingleTap)
    val currentOnZoom = rememberUpdatedState(onZoomChange)
    val currentOnGestureStart = rememberUpdatedState(onGestureStart)
    val currentOnGestureEnd = rememberUpdatedState(onGestureEnd)
    val currentOnDoubleTapLeft = rememberUpdatedState(onDoubleTapLeft)
    val currentOnDoubleTapRight = rememberUpdatedState(onDoubleTapRight)
    val currentIsLocked = rememberUpdatedState(isLocked)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var lastTapTime = 0L
                var lastTapX = 0f

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    var lastPosition = down.position
                    var mode = GestureMode.NONE
                    val screenWidth = size.width.toFloat()
                    val screenHeight = size.height.toFloat()
                    val startX = down.position.x
                    var isTap = true

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break

                        if (!change.pressed) {
                            val now = System.currentTimeMillis()
                            if (isTap && now - downTime < 220) {
                                if (!currentIsLocked.value &&
                                    now - lastTapTime < 300 &&
                                    abs(startX - lastTapX) < screenWidth * 0.25f
                                ) {
                                    // Double tap terdeteksi
                                    lastTapTime = 0L
                                    if (startX < screenWidth / 2f) {
                                        currentOnDoubleTapLeft.value()
                                    } else {
                                        currentOnDoubleTapRight.value()
                                    }
                                } else {
                                    lastTapTime = now
                                    lastTapX = startX
                                    currentOnTap.value()
                                }
                            } else if (mode != GestureMode.NONE && !currentIsLocked.value) {
                                currentOnGestureEnd.value(mode)
                            }
                            break
                        }

                        if (currentIsLocked.value) {
                            change.consume()
                            continue
                        }

                        val delta = change.position - lastPosition
                        lastPosition = change.position

                        if (abs(delta.x) > 5f || abs(delta.y) > 5f) isTap = false

                        if (mode == GestureMode.NONE && (abs(delta.x) > 4f || abs(delta.y) > 4f)) {
                            mode = if (abs(delta.x) > abs(delta.y)) {
                                GestureMode.SEEK
                            } else {
                                if (startX < screenWidth / 2) GestureMode.BRIGHTNESS else GestureMode.VOLUME
                            }
                            currentOnGestureStart.value(mode)
                        }

                        when (mode) {
                            GestureMode.BRIGHTNESS -> {
                                val deltaPercent = -delta.y / screenHeight * 1.5f
                                currentOnBrightness.value(deltaPercent)
                            }
                            GestureMode.VOLUME -> {
                                val deltaPercent = -delta.y / screenHeight * 1.5f
                                currentOnVolume.value(deltaPercent)
                            }
                            GestureMode.SEEK -> {
                                val deltaFraction = delta.x / screenWidth * 2f
                                currentOnSeek.value(deltaFraction, false)
                            }
                            else -> {}
                        }

                        change.consume()
                    }
                }
            }
            // Pinch zoom terpisah (nonaktif jika layar dikunci)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (!currentIsLocked.value && event.changes.size >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                currentOnZoom.value(zoom)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (event.changes.all { !it.pressed }) break
                    }
                }
            }
    )
}
