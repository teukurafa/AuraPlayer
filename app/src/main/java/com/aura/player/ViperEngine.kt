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

    fun process(buffer: FloatArray, numFrames: Int) {
        if (!isLoaded) return
        nativeProcess(buffer, numFrames)
    }

    fun setBass(gainDb: Float) {
        if (isLoaded) nativeSetBass(gainDb)
    }

    fun setClarity(gainDb: Float) {
        if (isLoaded) nativeSetClarity(gainDb)
    }

    fun setEqBand(band: Int, gainDb: Float) {
        if (isLoaded) nativeSetEqBand(band, gainDb)
    }

    fun setEnabled(enabled: Boolean) {
        if (isLoaded) nativeSetEnabled(enabled)
    }

    private external fun nativeGetVersion(): String
    private external fun nativeInit(sampleRate: Int, channels: Int): Boolean
    private external fun nativeRelease()
    private external fun nativeProcess(buffer: FloatArray, numFrames: Int)
    private external fun nativeSetBass(gainDb: Float)
    private external fun nativeSetClarity(gainDb: Float)
    private external fun nativeSetEqBand(band: Int, gainDb: Float)
    private external fun nativeSetEnabled(enabled: Boolean)
}
