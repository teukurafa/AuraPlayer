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

    // Parameter DSP
    var bassGain: Float = 0f
        set(value) { field = value; ViperEngine.setBass(value) }
    var clarityGain: Float = 0f
        set(value) { field = value; ViperEngine.setClarity(value) }
    var eqLowGain: Float = 0f
        set(value) { field = value; ViperEngine.setEqBand(0, value) }
    var eqMidGain: Float = 0f
        set(value) { field = value; ViperEngine.setEqBand(1, value) }
    var eqHighGain: Float = 0f
        set(value) { field = value; ViperEngine.setEqBand(2, value) }
    var enabled: Boolean = true
        set(value) { field = value; ViperEngine.setEnabled(value) }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        ViperEngine.init(sampleRate, channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        
        // Konversi ByteBuffer ke FloatBuffer
        val floatBuffer = outputBuffer.asFloatBuffer()
        val inputFloatBuffer = inputBuffer.asFloatBuffer()
        
        // Salin ke array float
        val samples = FloatArray(remaining / 4)
        inputFloatBuffer.get(samples)
        
        // Proses dengan DSP native
        val numFrames = samples.size / channelCount
        ViperEngine.process(samples, numFrames)
        
        // Kembalikan ke ByteBuffer
        floatBuffer.put(samples)
        outputBuffer.position(0)
        outputBuffer.limit(remaining)
        inputBuffer.position(inputBuffer.limit())
        
        outputBuffer.flip()
    }

    override fun onFlush() {
        ViperEngine.release()
    }

    override fun onReset() {
        ViperEngine.release()
    }
}
