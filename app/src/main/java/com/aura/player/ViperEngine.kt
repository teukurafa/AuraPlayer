package com.aura.player

import android.util.Log

object ViperEngine {
    private const val TAG = "ViperEngine"
    private var isLoaded = false

    init {
        try {
            System.loadLibrary("auraplayer")
            isLoaded = true
            Log.i(TAG, "Native library loaded: ${nativeGetVersion()}")
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load native library: ${e.message}")
            isLoaded = false
        }
    }

    fun isAvailable(): Boolean = isLoaded

    fun init(sampleRate: Int, channels: Int): Boolean {
        if (!isLoaded) return false
        return nativeInit(sampleRate, channels)
    }

    fun release() {
        if (isLoaded) nativeRelease()
    }

    private external fun nativeGetVersion(): String
    private external fun nativeInit(sampleRate: Int, channels: Int): Boolean
    private external fun nativeRelease()
}
