package com.aura.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
class ViperAudioProcessor : BaseAudioProcessor() {

    private var sampleRate = 44100
    private var channelCount = 2
    private var isNativeAvailable = false
    private var inputEncoding = C.ENCODING_PCM_16BIT

    // DEBUG: Set false untuk passthrough (uji apakah AudioProcessor menyebabkan musik berhenti)
    var nativeEnabled: Boolean = false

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

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        inputEncoding = inputAudioFormat.encoding
        isNativeAvailable = ViperEngine.init(sampleRate, channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        
        if (nativeEnabled && isNativeAvailable) {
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
            } catch (e: Exception) {
                outputBuffer.put(inputBuffer)
            }
        } else {
            // Passthrough
            outputBuffer.put(inputBuffer)
        }
        
        outputBuffer.flip()
    }

    override fun onFlush() {
        if (isNativeAvailable) ViperEngine.release()
    }

    override fun onReset() {
        if (isNativeAvailable) ViperEngine.release()
    }
}
