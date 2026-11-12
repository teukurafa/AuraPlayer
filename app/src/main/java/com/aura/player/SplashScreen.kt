package com.aura.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SplashScreen() {
    val infiniteTransition = rememberInfiniteTransition(label = "splash")
    
    val fadeAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "fade"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121212)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AuraLogo(
                modifier = Modifier.size(180.dp),
                animate = true
            )
            
            Spacer(modifier = Modifier.height(24.dp))
            
            Text(
                text = "AuraPlayer",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1DB954)
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            Text(
                text = "Premium Media Player",
                fontSize = 14.sp,
                color = Color.Gray.copy(alpha = fadeAlpha)
            )
        }
    }
}
