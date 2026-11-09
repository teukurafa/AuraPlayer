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
    
    // 5 batang dengan fase berbeda
    val h1 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.2f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h1"
        )
    } else remember { mutableFloatStateOf(0.2f) }
    
    val h2 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(450, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h2"
        )
    } else remember { mutableFloatStateOf(1f) }
    
    val h3 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.4f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(350, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h3"
        )
    } else remember { mutableFloatStateOf(0.4f) }
    
    val h4 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.9f, targetValue = 0.2f,
            animationSpec = infiniteRepeatable(tween(500, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h4"
        )
    } else remember { mutableFloatStateOf(0.9f) }
    
    val h5 by if (isPlaying) {
        infiniteTransition.animateFloat(
            initialValue = 0.3f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "h5"
        )
    } else remember { mutableFloatStateOf(0.3f) }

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
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f)
    )
}
