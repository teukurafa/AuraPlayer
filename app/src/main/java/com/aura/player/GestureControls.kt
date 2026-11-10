package com.aura.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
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
    modifier: Modifier = Modifier
) {
    val currentOnBrightness = rememberUpdatedState(onBrightnessChange)
    val currentOnVolume = rememberUpdatedState(onVolumeChange)
    val currentOnSeek = rememberUpdatedState(onSeekChange)
    val currentOnTap = rememberUpdatedState(onSingleTap)
    val currentOnZoom = rememberUpdatedState(onZoomChange)
    val currentOnGestureStart = rememberUpdatedState(onGestureStart)
    val currentOnGestureEnd = rememberUpdatedState(onGestureEnd)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    var lastPosition = down.position
                    var mode = GestureMode.NONE
                    val screenWidth = size.width.toFloat()
                    val screenHeight = size.height.toFloat()
                    val startX = down.position.x
                    var isTap = true
                    var initialZoomSet = false
                    
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        
                        if (!change.pressed) {
                            if (isTap && System.currentTimeMillis() - downTime < 200) {
                                currentOnTap.value()
                            } else if (mode != GestureMode.NONE) {
                                currentOnGestureEnd.value(mode)
                            }
                            break
                        }
                        
                        val delta = change.position - lastPosition
                        lastPosition = change.position
                        
                        if (abs(delta.x) > 5f || abs(delta.y) > 5f) isTap = false
                        
                        if (mode == GestureMode.NONE && (abs(delta.x) > 3f || abs(delta.y) > 3f)) {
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
            // Pinch zoom terpisah — lebih mulus
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var lastZoomAccum = 1f
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                // Kirim delta zoom relatif (bukan akumulasi)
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
