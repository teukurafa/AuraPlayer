package com.aura.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
        
        // Track + Thumb dengan draggable
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(140.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF3E3E3E))
                .onGloballyPositioned { coordinates ->
                    trackHeight = coordinates.size.height.toFloat()
                }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        // delta positif = turun (kurangi nilai)
                        // delta negatif = naik (tambah nilai)
                        if (trackHeight > 0) {
                            val newValue = (value - delta / trackHeight).coerceIn(0f, 1f)
                            onValueChange(newValue)
                        }
                    }
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            // Fill (warna hijau dari bawah)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(value.coerceIn(0f, 1f))
                    .background(Color(0xFF1DB954), RoundedCornerShape(20.dp))
            )
            // Thumb (lingkaran putih)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .offset(y = 0.dp)
                    .background(Color.White, RoundedCornerShape(20.dp))
                    .padding(2.dp)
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
