package com.aura.player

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

@Composable
fun AnimatedEqualizer(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF1DB954),
    isPlaying: Boolean = true
) {
    var h1 by remember { mutableFloatStateOf(0.5f) }
    var h2 by remember { mutableFloatStateOf(0.8f) }
    var h3 by remember { mutableFloatStateOf(0.3f) }
    var h4 by remember { mutableFloatStateOf(0.9f) }
    var h5 by remember { mutableFloatStateOf(0.6f) }
    
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                h1 = (0.2f + Math.random().toFloat() * 0.8f)
                h2 = (0.2f + Math.random().toFloat() * 0.8f)
                h3 = (0.2f + Math.random().toFloat() * 0.8f)
                h4 = (0.2f + Math.random().toFloat() * 0.8f)
                h5 = (0.2f + Math.random().toFloat() * 0.8f)
                delay(120L + (Math.random() * 80).toLong())
            }
        } else {
            h1 = 0.3f; h2 = 0.3f; h3 = 0.3f; h4 = 0.3f; h5 = 0.3f
        }
    }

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
