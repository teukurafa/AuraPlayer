package com.aura.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

@Composable
fun AnimatedEqualizer(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF1DB954),
    isPlaying: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "equalizer")
    
    val height1 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.3f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ), label = "h1"
        )
    } else remember { mutableFloatStateOf(0.3f) }
    
    val height2 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ), label = "h2"
        )
    } else remember { mutableFloatStateOf(1f) }
    
    val height3 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.5f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ), label = "h3"
        )
    } else remember { mutableFloatStateOf(0.5f) }

    Canvas(modifier = modifier.size(20.dp)) {
        val barWidth = size.width / 5f
        val gap = barWidth / 2f
        
        drawBar(height1, 0f, barWidth, gap, color)
        drawBar(height2, barWidth + gap, barWidth, gap, color)
        drawBar(height3, (barWidth + gap) * 2, barWidth, gap, color)
    }
}

private fun DrawScope.drawBar(
    heightFactor: Float,
    offsetX: Float,
    barWidth: Float,
    gap: Float,
    color: Color
) {
    val barHeight = size.height * heightFactor
    val top = size.height - barHeight
    drawRect(
        color = color,
        topLeft = Offset(offsetX, top),
        size = Size(barWidth, barHeight)
    )
}
