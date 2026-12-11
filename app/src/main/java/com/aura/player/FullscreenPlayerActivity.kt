package com.aura.player

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

class FullscreenPlayerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = intent?.data
        }
        startActivity(mainIntent)
        finish()
    }
}
