package com.aura.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
class ViperAudioProcessor : BaseAudioProcessor() {

    private val TAG = "ViperAudioProcessor"
    
    private var sampleRate = 44100
    private var channelCount = 2
    private var inputEncoding = C.ENCODING_PCM_16BIT
    private var isNativeAvailable = false
    private var nativeFailed = false

    var nativeProcessing: Boolean = true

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

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        inputEncoding = inputAudioFormat.encoding
        isNativeAvailable = ViperEngine.init(sampleRate, channelCount)
        Log.i(TAG, "Configured: $sampleRate Hz, $channelCount ch, encoding=$inputEncoding, native=$isNativeAvailable")
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        // 1. Baca seluruh input ke ByteArray (konsumsi penuh)
        val inputBytes = ByteArray(remaining)
        inputBuffer.get(inputBytes)

        // 2. Siapkan output buffer
        val outputBuffer = replaceOutputBuffer(remaining)

        // 3. Jika native tidak aktif, passthrough
        if (!nativeProcessing || nativeFailed || !isNativeAvailable) {
            outputBuffer.put(inputBytes)
            outputBuffer.flip()
            return
        }

        try {
            // 4. Konversi ke FloatArray
            val floatSamples: FloatArray = if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val bb = ByteBuffer.wrap(inputBytes).order(ByteOrder.nativeOrder())
                val fb = bb.asFloatBuffer()
                FloatArray(fb.remaining()).also { fb.get(it) }
            } else {
                val bb = ByteBuffer.wrap(inputBytes).order(ByteOrder.nativeOrder())
                val sb = bb.asShortBuffer()
                ShortArray(sb.remaining()).also { sb.get(it) }
                    .let { shorts -> FloatArray(shorts.size) { shorts[it] / 32768.0f } }
            }

            // 5. Proses dengan native
            val numFrames = floatSamples.size / channelCount
            ViperEngine.process(floatSamples, numFrames)

            // 6. Konversi kembali ke ByteArray dan tulis ke outputBuffer
            if (inputEncoding == C.ENCODING_PCM_FLOAT) {
                val outBb = ByteBuffer.allocate(floatSamples.size * 4).order(ByteOrder.nativeOrder())
                outBb.asFloatBuffer().put(floatSamples)
                outputBuffer.put(outBb.array())
            } else {
                val outShorts = ShortArray(floatSamples.size) {
                    (floatSamples[it] * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
                }
                val outBb = ByteBuffer.allocate(outShorts.size * 2).order(ByteOrder.nativeOrder())
                outBb.asShortBuffer().put(outShorts)
                outputBuffer.put(outBb.array())
            }

            outputBuffer.flip()
        } catch (e: Exception) {
            Log.e(TAG, "Process failed: ${e.message}")
            nativeFailed = true
            // Fallback: tulis input ke output
            outputBuffer.put(inputBytes)
            outputBuffer.flip()
        }
    }

    override fun onFlush() {
        ViperEngine.release()
        isNativeAvailable = false
    }

    override fun onReset() {
        ViperEngine.release()
        isNativeAvailable = false
        nativeFailed = false
    }
}
