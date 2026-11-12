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
    private var inputEncoding = C.ENCODING_PCM_16BIT

    var nativeProcessing: Boolean = false
    private var nativeFailed = false

    var bassGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable) ViperEngine.setBass(value) }
    var clarityGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable) ViperEngine.setClarity(value) }
    var eqLowGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable) ViperEngine.setEqBand(0, value) }
    var eqMidGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable) ViperEngine.setEqBand(1, value) }
    var eqHighGain: Float = 0f
        set(value) { field = value; if (isNativeAvailable) ViperEngine.setEqBand(2, value) }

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
            if (isNativeAvailable) {
                updateStatus("Active (PCM16)")
            } else {
                updateStatus("Failed to init")
            }
        } catch (e: Exception) {
            isNativeAvailable = false
            updateStatus("Exception: ${e.message}")
        }
        
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        
        // Jika native processing dimatikan, atau native gagal, passthrough
        if (!nativeProcessing || nativeFailed || !isNativeAvailable) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }
        
        try {
            // Salin input ke array byte (aman)
            val inputBytes = ByteArray(remaining)
            inputBuffer.get(inputBytes)
            
            // Konversi ke float
            val floatSamples = if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val byteBuffer = ByteBuffer.wrap(inputBytes).order(ByteOrder.nativeOrder())
                val floatBuffer = byteBuffer.asFloatBuffer()
                val samples = FloatArray(floatBuffer.remaining())
                floatBuffer.get(samples)
                samples
            } else {
                val byteBuffer = ByteBuffer.wrap(inputBytes).order(ByteOrder.nativeOrder())
                val shortBuffer = byteBuffer.asShortBuffer()
                val shortSamples = ShortArray(shortBuffer.remaining())
                shortBuffer.get(shortSamples)
                FloatArray(shortSamples.size) { shortSamples[it] / 32768.0f }
            }
            
            // Proses dengan native
            val numFrames = floatSamples.size / channelCount
            ViperEngine.process(floatSamples, numFrames)
            
            // Konversi kembali ke byte
            if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val outByteBuffer = ByteBuffer.allocate(floatSamples.size * 4).order(ByteOrder.nativeOrder())
                outByteBuffer.asFloatBuffer().put(floatSamples)
                outputBuffer.put(outByteBuffer.array())
            } else {
                val outShort = ShortArray(floatSamples.size) { 
                    (floatSamples[it] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort() 
                }
                val outByteBuffer = ByteBuffer.allocate(outShort.size * 2).order(ByteOrder.nativeOrder())
                outByteBuffer.asShortBuffer().put(outShort)
                outputBuffer.put(outByteBuffer.array())
            }
            
            outputBuffer.flip()
        } catch (e: Exception) {
            Log.e(TAG, "Process failed: ${e.message}")
            nativeFailed = true
            updateStatus("Process failed: ${e.message}")
            // Fallback: passthrough (input sudah terpakai, jadi kita tidak bisa mengembalikannya)
            // Kita isi output dengan silence (0)
            outputBuffer.put(ByteArray(remaining))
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
