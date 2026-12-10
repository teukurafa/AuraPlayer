package com.aura.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.random.Random

@Composable
fun AnimatedEqualizer(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF1DB954),
    isPlaying: Boolean = true
) {
    var target1 by remember { mutableFloatStateOf(0.45f) }
    var target2 by remember { mutableFloatStateOf(0.85f) }
    var target3 by remember { mutableFloatStateOf(0.35f) }
    var target4 by remember { mutableFloatStateOf(0.90f) }
    var target5 by remember { mutableFloatStateOf(0.55f) }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                target1 = 0.20f + Random.nextFloat() * 0.80f
                target2 = 0.25f + Random.nextFloat() * 0.75f
                target3 = 0.15f + Random.nextFloat() * 0.85f
                target4 = 0.25f + Random.nextFloat() * 0.75f
                target5 = 0.20f + Random.nextFloat() * 0.80f
                delay(150L + Random.nextLong(90L))
            }
        } else {
            target1 = 0.25f
            target2 = 0.25f
            target3 = 0.25f
            target4 = 0.25f
            target5 = 0.25f
        }
    }

    val h1 by animateFloatAsState(
        targetValue = target1,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "eq_bar_1"
    )
    val h2 by animateFloatAsState(
        targetValue = target2,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "eq_bar_2"
    )
    val h3 by animateFloatAsState(
        targetValue = target3,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "eq_bar_3"
    )
    val h4 by animateFloatAsState(
        targetValue = target4,
        animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
        label = "eq_bar_4"
    )
    val h5 by animateFloatAsState(
        targetValue = target5,
        animationSpec = tween(durationMillis = 155, easing = FastOutSlowInEasing),
        label = "eq_bar_5"
    )

    Canvas(modifier = modifier.size(20.dp)) {
        val barWidth = size.width / 9f
        val gap = barWidth / 2f

        drawBar(h1, 0f, barWidth, color)
        drawBar(h2, (barWidth + gap) * 1, barWidth, color)
        drawBar(h3, (barWidth + gap) * 2, barWidth, color)
        drawBar(h4, (barWidth + gap) * 3, barWidth, color)
        drawBar(h5, (barWidth + gap) * 4, barWidth, color)
    }
}

private fun DrawScope.drawBar(
    heightFactor: Float,
    offsetX: Float,
    barWidth: Float,
    color: Color
) {
    val barHeight = size.height * heightFactor
    val top = size.height - barHeight
    drawRoundRect(
        color = color,
        topLeft = Offset(offsetX, top),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
    )
}
