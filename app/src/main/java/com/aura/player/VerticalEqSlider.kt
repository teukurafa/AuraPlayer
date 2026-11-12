package com.aura.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun VerticalEqSlider(
    label: String,
    value: Float, // 0.0 - 1.0 (0.5 = flat)
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var trackHeight by remember { mutableStateOf(0f) }
    
    val gainDb = ((value - 0.5f) * 24).toInt()
    
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
    ) {
        // Nilai dB
        Text(
            text = "${if (gainDb >= 0) "+" else ""}$gainDb",
            color = if (gainDb >= 0) Color(0xFF1DB954) else Color(0xFFFF6B6B),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        
        Spacer(modifier = Modifier.height(4.dp))
        
        // Track + Thumb
        Box(
            modifier = Modifier
                .width(32.dp)
                .height(120.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF3E3E3E))
                .onGloballyPositioned { coordinates ->
                    trackHeight = coordinates.size.height.toFloat()
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        // dragAmount negatif = naik (tambah nilai)
                        val delta = -dragAmount / trackHeight
                        onValueChange((value + delta).coerceIn(0f, 1f))
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            // Fill (warna hijau dari bawah)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(value)
                    .background(Color(0xFF1DB954), RoundedCornerShape(16.dp))
            )
        }
        
        Spacer(modifier = Modifier.height(4.dp))
        
        // Label frekuensi
        Text(
            text = label,
            color = Color.Gray,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
