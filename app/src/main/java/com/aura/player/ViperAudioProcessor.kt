package com.aura.player

import android.content.Context
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
class ViperAudioProcessor(private val context: Context) : BaseAudioProcessor() {

    private val TAG = "ViperAudioProcessor"
    
    private var sampleRate = 44100
    private var channelCount = 2
    private var isNativeAvailable = false
    private var nativeFailed = false
    private var inputEncoding = C.ENCODING_PCM_16BIT

    var nativeEnabled: Boolean = true

    var bassGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setBass(value) }
    var clarityGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setClarity(value) }
    var eqLowGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setEqBand(0, value) }
    var eqMidGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setEqBand(1, value) }
    var eqHighGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setEqBand(2, value) }
    var enabled: Boolean = true
        set(value) { field = value; if (isNativeAvailable && nativeEnabled) ViperEngine.setEnabled(value) }

    private fun updateStatus(status: String) {
        context.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)
            .edit().putString("viper_status", status).apply()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        inputEncoding = inputAudioFormat.encoding
        
        try {
            isNativeAvailable = ViperEngine.init(sampleRate, channelCount)
            Log.i(TAG, "Native init: $isNativeAvailable")
            if (isNativeAvailable) {
                updateStatus("Active (${inputEncodingName(inputEncoding)})")
            } else {
                updateStatus("Failed to init")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Native init failed: ${e.message}")
            isNativeAvailable = false
            updateStatus("Exception: ${e.message}")
        }
        
        return inputAudioFormat
    }

    private fun inputEncodingName(encoding: Int): String {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> "PCM16"
            C.ENCODING_PCM_FLOAT -> "Float"
            else -> "Unknown"
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        
        if (nativeFailed || !nativeEnabled || !isNativeAvailable) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }
        
        try {
            val originalPosition = inputBuffer.position()
            
            if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val floatBuffer = inputBuffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
                val samples = FloatArray(floatBuffer.remaining())
                floatBuffer.get(samples)
                
                val numFrames = samples.size / channelCount
                ViperEngine.process(samples, numFrames)
                
                outputBuffer.order(ByteOrder.nativeOrder()).asFloatBuffer().put(samples)
            } else {
                val shortBuffer = inputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                val shortSamples = ShortArray(shortBuffer.remaining())
                shortBuffer.get(shortSamples)
                
                val floatSamples = FloatArray(shortSamples.size) { shortSamples[it] / 32768.0f }
                val numFrames = floatSamples.size / channelCount
                ViperEngine.process(floatSamples, numFrames)
                
                val outShort = ShortArray(floatSamples.size) { 
                    (floatSamples[it] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort() 
                }
                outputBuffer.order(ByteOrder.nativeOrder()).asShortBuffer().put(outShort)
            }
            
            inputBuffer.position(originalPosition)
            outputBuffer.flip()
        } catch (e: Exception) {
            Log.e(TAG, "Native process failed: ${e.message}")
            nativeFailed = true
            updateStatus("Process failed: ${e.message}")
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
        }
    }

    override fun onFlush() {
        if (isNativeAvailable) ViperEngine.release()
    }

    override fun onReset() {
        if (isNativeAvailable) ViperEngine.release()
        nativeFailed = false
    }
}
