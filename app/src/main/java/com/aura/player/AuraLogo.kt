package com.aura.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun AuraLogo(
    modifier: Modifier = Modifier,
    primaryColor: Color = Color(0xFF1DB954),
    accentColor: Color = Color.White,
    animate: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "logo")
    
    val scale by if (animate) {
        infiniteTransition.animateFloat(
            initialValue = 0.9f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }

    Canvas(modifier = modifier.size(200.dp)) {
        val w = size.width
        val h = size.height
        val centerX = w / 2
        val centerY = h / 2
        
        // 1. Gambar "A" (dua garis miring + palang)
        val strokeWidth = w * 0.08f
        val topY = h * 0.15f
        val bottomY = h * 0.85f
        val leftX = w * 0.25f
        val rightX = w * 0.75f
        
        // Garis kiri (naik dari kiri bawah ke atas tengah)
        drawLine(
            color = primaryColor,
            start = Offset(leftX, bottomY),
            end = Offset(centerX, topY),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        
        // Garis kanan (naik dari kanan bawah ke atas tengah)
        drawLine(
            color = primaryColor,
            start = Offset(rightX, bottomY),
            end = Offset(centerX, topY),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        
        // Palang horizontal (tengah "A")
        val barY = h * 0.55f
        drawLine(
            color = primaryColor,
            start = Offset(w * 0.35f, barY),
            end = Offset(w * 0.65f, barY),
            strokeWidth = strokeWidth,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
        
        // 2. Gambar tombol Play di tengah (segitiga)
        val playSize = w * 0.15f * scale
        val playPath = Path().apply {
            moveTo(centerX - playSize * 0.5f, centerY - playSize * 0.7f)
            lineTo(centerX + playSize * 0.8f, centerY)
            lineTo(centerX - playSize * 0.5f, centerY + playSize * 0.7f)
            close()
        }
        drawPath(
            path = playPath,
            color = accentColor
        )
    }
}
