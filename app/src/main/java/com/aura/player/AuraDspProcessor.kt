package com.aura.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

object DspCatalog {
    // 31 Frekuensi Tengah Standar ISO 1/3 Oktaf (20Hz - 20kHz)
    val bandFrequencies: FloatArray = floatArrayOf(
        20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f,
        200f, 250f, 315f, 400f, 500f, 630f, 800f, 1000f, 1250f, 1600f,
        2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f, 12500f, 16000f, 20000f
    )

    val bandLabels: List<String> = listOf(
        "20", "25", "31.5", "40", "50", "63", "80", "100", "125", "160",
        "200", "250", "315", "400", "500", "630", "800", "1k", "1.25k", "1.6k",
        "2k", "2.5k", "3.15k", "4k", "5k", "6.3k", "8k", "10k", "12.5k", "16k", "20k"
    )

    data class EqPreset31(
        val name: String,
        val gainsDb: List<Float>
    )

    val presets: List<EqPreset31> = listOf(
        EqPreset31(
            "Flat",
            List(31) { 0f }
        ),
        EqPreset31(
            "Bass Extreme",
            listOf(
                9.5f, 9.0f, 8.5f, 8.0f, 7.0f, 6.0f, 4.5f, 3.0f, 1.5f, 0.5f,
                0f, -0.5f, -1.0f, -1.0f, -0.5f, 0f, 0.5f, 1.0f, 1.5f, 2.0f,
                2.5f, 3.0f, 3.5f, 4.0f, 4.5f, 5.0f, 5.5f, 5.5f, 5.0f, 4.5f, 4.0f
            )
        ),
        EqPreset31(
            "Vokal & Ceramah",
            listOf(
                -5.0f, -4.5f, -4.0f, -3.5f, -2.5f, -1.5f, -0.5f, 0f, 0.5f, 1.5f,
                2.5f, 3.5f, 4.5f, 5.5f, 6.0f, 6.5f, 7.0f, 7.0f, 6.5f, 6.0f,
                5.5f, 4.5f, 3.5f, 2.5f, 1.5f, 0.5f, 0f, -1.0f, -2.0f, -3.0f, -4.0f
            )
        ),
        EqPreset31(
            "Rock",
            listOf(
                6.0f, 5.5f, 5.0f, 4.5f, 3.5f, 2.5f, 1.5f, 0.5f, -0.5f, -1.5f,
                -2.0f, -2.5f, -2.0f, -1.5f, -0.5f, 0.5f, 1.5f, 2.5f, 3.5f, 4.5f,
                5.0f, 5.5f, 6.0f, 6.5f, 6.5f, 6.0f, 5.5f, 5.0f, 4.5f, 4.0f, 3.5f
            )
        ),
        EqPreset31(
            "Pop",
            listOf(
                -1.5f, -1.0f, 0f, 1.0f, 2.0f, 3.0f, 3.5f, 3.0f, 2.0f, 1.0f,
                0f, -0.5f, -1.0f, -0.5f, 0.5f, 1.5f, 2.5f, 3.5f, 4.0f, 4.5f,
                4.5f, 4.0f, 3.5f, 3.0f, 2.5f, 2.0f, 1.5f, 1.0f, 0.5f, 0f, -0.5f
            )
        ),
        EqPreset31(
            "Jazz",
            listOf(
                4.0f, 3.5f, 3.0f, 2.5f, 2.0f, 1.5f, 1.0f, 0.5f, 0f, -0.5f,
                -1.0f, -1.5f, -1.0f, 0f, 1.0f, 2.0f, 3.0f, 3.5f, 3.0f, 2.0f,
                1.5f, 2.0f, 3.0f, 4.0f, 4.5f, 5.0f, 4.5f, 4.0f, 3.5f, 3.0f, 2.5f
            )
        ),
        EqPreset31(
            "Classical",
            listOf(
                5.0f, 4.5f, 4.0f, 3.5f, 2.5f, 1.5f, 0.5f, 0f, 0f, 0f,
                0f, 0f, 0f, 0f, 0f, 0f, -0.5f, -1.0f, -1.0f, -0.5f,
                0.5f, 1.5f, 2.5f, 3.5f, 4.5f, 5.0f, 5.5f, 6.0f, 6.0f, 5.5f, 5.0f
            )
        ),
        EqPreset31(
            "Live Concert",
            listOf(
                5.5f, 5.0f, 4.5f, 4.0f, 3.0f, 2.0f, 1.0f, 0f, -1.0f, -1.5f,
                -1.0f, 0f, 1.0f, 2.0f, 3.0f, 3.5f, 4.0f, 4.0f, 3.5f, 3.0f,
                3.5f, 4.5f, 5.5f, 6.0f, 6.5f, 6.0f, 5.5f, 5.0f, 4.5f, 4.0f, 3.5f
            )
        ),
        EqPreset31(
            "Club Dance",
            listOf(
                8.5f, 8.0f, 7.5f, 6.5f, 5.5f, 4.0f, 2.5f, 1.0f, 0f, -1.0f,
                -2.0f, -2.5f, -2.0f, -1.0f, 0f, 1.0f, 2.0f, 3.0f, 4.0f, 5.0f,
                5.5f, 6.0f, 6.5f, 7.0f, 7.0f, 6.5f, 6.0f, 5.5f, 5.0f, 4.5f, 4.0f
            )
        )
    )
}

@UnstableApi
class AuraDspProcessor : BaseAudioProcessor() {

    @Volatile var dspEnabled: Boolean = true
    @Volatile var preampDb: Float = 0f          // -12f .. +12f dB
    @Volatile var subBassBoost: Float = 0f      // 0f .. 1f (0% .. 100%)
    @Volatile var stereoWidth: Float = 1.0f     // 0.5f .. 2.0f (1.0f = normal)
    @Volatile var stereoBalance: Float = 0f     // -1f (Left) .. 0f (Center) .. +1f (Right)
    @Volatile var limiterEnabled: Boolean = true

    // Parameter Studio Reverb & Echo (0f .. 1f)
    @Volatile var reverbMix: Float = 0f         // Wet/Dry mix (0f .. 1f)
    @Volatile var reverbRoomSize: Float = 0.55f // Ukuran ruangan (0.1f .. 0.98f)
    @Volatile var reverbDamping: Float = 0.35f  // Redaman pantulan tinggi (0.05f .. 0.9f)
    @Volatile var echoDelayMs: Float = 140f     // Waktu pantulan echo stereo (30ms .. 450ms)

    private val eqGainsDb = FloatArray(31) { 0f }
    @Volatile private var coefficientsDirty = true

    // Koefisien & State Biquad untuk 31 Band EQ (Stereo: Left & Right)
    private val b0 = FloatArray(31) { 1f }
    private val b1 = FloatArray(31) { 0f }
    private val b2 = FloatArray(31) { 0f }
    private val a1 = FloatArray(31) { 0f }
    private val a2 = FloatArray(31) { 0f }

    private val x1L = FloatArray(31)
    private val x2L = FloatArray(31)
    private val y1L = FloatArray(31)
    private val y2L = FloatArray(31)

    private val x1R = FloatArray(31)
    private val x2R = FloatArray(31)
    private val y1R = FloatArray(31)
    private val y2R = FloatArray(31)

    // Koefisien & State Sub-Bass Low-Shelf Filter
    private var sbB0 = 1f
    private var sbB1 = 0f
    private var sbB2 = 0f
    private var sbA1 = 0f
    private var sbA2 = 0f
    private var sbX1L = 0f; private var sbX2L = 0f; private var sbY1L = 0f; private var sbY2L = 0f
    private var sbX1R = 0f; private var sbX2R = 0f; private var sbY1R = 0f; private var sbY2R = 0f

    // Jaringan Freeverb/Schroeder Reverb + Stereo Echo Delay Line
    private val combTunings = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491)
    private val allPassTunings = intArrayOf(556, 441, 341)
    private var combBuffersL = Array(6) { FloatArray(1600) }
    private var combBuffersR = Array(6) { FloatArray(1600) }
    private val combIndicesL = IntArray(6)
    private val combIndicesR = IntArray(6)
    private val combFilterStoreL = FloatArray(6)
    private val combFilterStoreR = FloatArray(6)

    private var allPassBuffersL = Array(3) { FloatArray(600) }
    private var allPassBuffersR = Array(3) { FloatArray(600) }
    private val allPassIndicesL = IntArray(3)
    private val allPassIndicesR = IntArray(3)

    private var echoBufferL = FloatArray(24000)
    private var echoBufferR = FloatArray(24000)
    private var echoWriteIdx = 0

    fun setBandGainDb(bandIndex: Int, gainDb: Float) {
        if (bandIndex in 0 until 31) {
            eqGainsDb[bandIndex] = gainDb.coerceIn(-15f, 15f)
            coefficientsDirty = true
        }
    }

    fun setAllBandsDb(gains: List<Float>) {
        for (i in 0 until 31) {
            eqGainsDb[i] = gains.getOrElse(i) { 0f }.coerceIn(-15f, 15f)
        }
        coefficientsDirty = true
    }

    fun getAllBandsDb(): List<Float> = eqGainsDb.toList()

    fun setSubBass(level: Float) {
        subBassBoost = level.coerceIn(0f, 1f)
        coefficientsDirty = true
    }

    fun resetAll() {
        preampDb = 0f
        subBassBoost = 0f
        stereoWidth = 1.0f
        stereoBalance = 0f
        reverbMix = 0f
        reverbRoomSize = 0.55f
        reverbDamping = 0.35f
        echoDelayMs = 140f
        for (i in 0 until 31) eqGainsDb[i] = 0f
        coefficientsDirty = true
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        coefficientsDirty = true
        allocateReverbBuffers(inputAudioFormat.sampleRate.coerceAtLeast(8000))
        return inputAudioFormat
    }

    private fun allocateReverbBuffers(sampleRate: Int) {
        val scale = sampleRate / 44100f
        combBuffersL = Array(6) { idx ->
            FloatArray((combTunings[idx] * scale).toInt().coerceAtLeast(64))
        }
        combBuffersR = Array(6) { idx ->
            FloatArray(((combTunings[idx] + 23) * scale).toInt().coerceAtLeast(64))
        }
        allPassBuffersL = Array(3) { idx ->
            FloatArray((allPassTunings[idx] * scale).toInt().coerceAtLeast(32))
        }
        allPassBuffersR = Array(3) { idx ->
            FloatArray(((allPassTunings[idx] + 23) * scale).toInt().coerceAtLeast(32))
        }
        val maxEchoSamples = (sampleRate * 0.6f).toInt().coerceAtLeast(4096)
        echoBufferL = FloatArray(maxEchoSamples)
        echoBufferR = FloatArray(maxEchoSamples)
        echoWriteIdx = 0
        clearStates()
    }

    private fun clearStates() {
        x1L.fill(0f); x2L.fill(0f); y1L.fill(0f); y2L.fill(0f)
        x1R.fill(0f); x2R.fill(0f); y1R.fill(0f); y2R.fill(0f)
        sbX1L = 0f; sbX2L = 0f; sbY1L = 0f; sbY2L = 0f
        sbX1R = 0f; sbX2R = 0f; sbY1R = 0f; sbY2R = 0f
        combIndicesL.fill(0); combIndicesR.fill(0)
        combFilterStoreL.fill(0f); combFilterStoreR.fill(0f)
        allPassIndicesL.fill(0); allPassIndicesR.fill(0)
        combBuffersL.forEach { it.fill(0f) }
        combBuffersR.forEach { it.fill(0f) }
        allPassBuffersL.forEach { it.fill(0f) }
        allPassBuffersR.forEach { it.fill(0f) }
        echoBufferL.fill(0f)
        echoBufferR.fill(0f)
    }

    override fun onFlush() {
        clearStates()
    }

    override fun onReset() {
        clearStates()
    }

    private fun recalculateBiquadCoefficients(sampleRate: Float) {
        val qIso = 4.318f // Q standar untuk 1/3 oktaf (31 band)
        val nyquist = sampleRate * 0.48f

        for (i in 0 until 31) {
            val gain = eqGainsDb[i]
            if (abs(gain) < 0.05f) {
                b0[i] = 1f; b1[i] = 0f; b2[i] = 0f; a1[i] = 0f; a2[i] = 0f
                continue
            }
            val freq = min(DspCatalog.bandFrequencies[i], nyquist)
            val a = 10.0.pow(gain / 40.0).toFloat()
            val omega = (2.0 * PI * freq / sampleRate).toFloat()
            val sn = sin(omega)
            val cs = cos(omega)
            val alpha = sn / (2f * qIso)

            val b0Raw = 1f + alpha * a
            val b1Raw = -2f * cs
            val b2Raw = 1f - alpha * a
            val a0Raw = 1f + alpha / a
            val a1Raw = -2f * cs
            val a2Raw = 1f - alpha / a

            b0[i] = b0Raw / a0Raw
            b1[i] = b1Raw / a0Raw
            b2[i] = b2Raw / a0Raw
            a1[i] = a1Raw / a0Raw
            a2[i] = a2Raw / a0Raw
        }

        // Low-Shelf Filter pada 68Hz untuk Sub-Bass Boost nyata
        val subGainDb = subBassBoost * 13.5f
        if (subGainDb < 0.05f) {
            sbB0 = 1f; sbB1 = 0f; sbB2 = 0f; sbA1 = 0f; sbA2 = 0f
        } else {
            val a = 10.0.pow(subGainDb / 40.0).toFloat()
            val omega = (2.0 * PI * 68.0 / sampleRate).toFloat()
            val sn = sin(omega)
            val cs = cos(omega)
            val beta = sqrt(a) / 0.75f

            val b0Raw = a * ((a + 1f) - (a - 1f) * cs + beta * sn)
            val b1Raw = 2f * a * ((a - 1f) - (a + 1f) * cs)
            val b2Raw = a * ((a + 1f) - (a - 1f) * cs - beta * sn)
            val a0Raw = (a + 1f) + (a - 1f) * cs + beta * sn
            val a1Raw = -2f * ((a - 1f) + (a + 1f) * cs)
            val a2Raw = (a + 1f) + (a - 1f) * cs - beta * sn

            sbB0 = b0Raw / a0Raw
            sbB1 = b1Raw / a0Raw
            sbB2 = b2Raw / a0Raw
            sbA1 = a1Raw / a0Raw
            sbA2 = a2Raw / a0Raw
        }

        coefficientsDirty = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000).toFloat()
        val channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)

        if (coefficientsDirty) {
            recalculateBiquadCoefficients(sampleRate)
        }

        val outBuffer = replaceOutputBuffer(remaining)

        if (!dspEnabled) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val preampLinear = 10.0.pow(preampDb / 20.0).toFloat()
        val bal = stereoBalance.coerceIn(-1f, 1f)
        val gainL = preampLinear * (if (bal > 0f) 1f - bal else 1f)
        val gainR = preampLinear * (if (bal < 0f) 1f + bal else 1f)

        val width = stereoWidth.coerceIn(0.5f, 2.0f)
        val wet = reverbMix.coerceIn(0f, 1f)
        val dry = 1f - (wet * 0.42f)
        val feedback = (0.68f + reverbRoomSize.coerceIn(0f, 1f) * 0.28f).coerceAtMost(0.96f)
        val damp1 = reverbDamping.coerceIn(0.05f, 0.9f)
        val damp2 = 1f - damp1

        val echoLen = echoBufferL.size
        val delaySamples = ((echoDelayMs.coerceIn(30f, 450f) / 1000f) * sampleRate)
            .toInt()
            .coerceIn(64, echoLen - 1)

        if (channelCount == 2) {
            while (inputBuffer.remaining() >= 4) {
                var inL = (inputBuffer.short / 32768f) * gainL
                var inR = (inputBuffer.short / 32768f) * gainR

                // 1. Sub-Bass Low-Shelf Filter
                if (subBassBoost > 0.01f) {
                    val outSbL = sbB0 * inL + sbB1 * sbX1L + sbB2 * sbX2L - sbA1 * sbY1L - sbA2 * sbY2L
                    sbX2L = sbX1L; sbX1L = inL; sbY2L = sbY1L; sbY1L = outSbL
                    inL = outSbL

                    val outSbR = sbB0 * inR + sbB1 * sbX1R + sbB2 * sbX2R - sbA1 * sbY1R - sbA2 * sbY2R
                    sbX2R = sbX1R; sbX1R = inR; sbY2R = sbY1R; sbY1R = outSbR
                    inR = outSbR
                }

                // 2. 31-Band ISO Parametric/Graphic Equalizer
                for (b in 0 until 31) {
                    if (b1[b] == 0f && b2[b] == 0f && b0[b] == 1f) continue

                    val outEqL = b0[b] * inL + b1[b] * x1L[b] + b2[b] * x2L[b] - a1[b] * y1L[b] - a2[b] * y2L[b]
                    x2L[b] = x1L[b]; x1L[b] = inL; y2L[b] = y1L[b]; y1L[b] = outEqL
                    inL = outEqL

                    val outEqR = b0[b] * inR + b1[b] * x1R[b] + b2[b] * x2R[b] - a1[b] * y1R[b] - a2[b] * y2R[b]
                    x2R[b] = x1R[b]; x1R[b] = inR; y2R[b] = y1R[b]; y1R[b] = outEqR
                    inR = outEqR
                }

                // 3. Stereo Widener (Mid/Side 3D Stage)
                if (abs(width - 1.0f) > 0.01f) {
                    val mid = (inL + inR) * 0.5f
                    val side = (inL - inR) * 0.5f * width
                    inL = mid + side
                    inR = mid - side
                }

                // 4. Studio Reverb + Stereo Ping-Pong Echo
                if (wet > 0.005f) {
                    val monoInput = (inL + inR) * 0.16f
                    var accL = 0f
                    var accR = 0f

                    for (c in 0 until 6) {
                        val bufL = combBuffersL[c]
                        val idxL = combIndicesL[c]
                        val outCL = bufL[idxL]
                        combFilterStoreL[c] = (outCL * damp2) + (combFilterStoreL[c] * damp1)
                        bufL[idxL] = monoInput + (combFilterStoreL[c] * feedback)
                        combIndicesL[c] = (idxL + 1) % bufL.size
                        accL += outCL

                        val bufR = combBuffersR[c]
                        val idxR = combIndicesR[c]
                        val outCR = bufR[idxR]
                        combFilterStoreR[c] = (outCR * damp2) + (combFilterStoreR[c] * damp1)
                        bufR[idxR] = monoInput + (combFilterStoreR[c] * feedback)
                        combIndicesR[c] = (idxR + 1) % bufR.size
                        accR += outCR
                    }

                    for (ap in 0 until 3) {
                        val apBufL = allPassBuffersL[ap]
                        val apIdxL = allPassIndicesL[ap]
                        val bufOutL = apBufL[apIdxL]
                        val newOutL = -accL + bufOutL
                        apBufL[apIdxL] = accL + (bufOutL * 0.5f)
                        allPassIndicesL[ap] = (apIdxL + 1) % apBufL.size
                        accL = newOutL

                        val apBufR = allPassBuffersR[ap]
                        val apIdxR = allPassIndicesR[ap]
                        val bufOutR = apBufR[apIdxR]
                        val newOutR = -accR + bufOutR
                        apBufR[apIdxR] = accR + (bufOutR * 0.5f)
                        allPassIndicesR[ap] = (apIdxR + 1) % apBufR.size
                        accR = newOutR
                    }

                    val readIdxL = (echoWriteIdx - delaySamples + echoLen) % echoLen
                    val readIdxR = (echoWriteIdx - (delaySamples * 3 / 4) + echoLen) % echoLen
                    val echoTapL = echoBufferR[readIdxR]
                    val echoTapR = echoBufferL[readIdxL]

                    echoBufferL[echoWriteIdx] = (inL * 0.45f) + (echoTapL * 0.42f)
                    echoBufferR[echoWriteIdx] = (inR * 0.45f) + (echoTapR * 0.42f)
                    echoWriteIdx = (echoWriteIdx + 1) % echoLen

                    inL = (inL * dry) + ((accL + echoTapL * 0.55f) * wet)
                    inR = (inR * dry) + ((accR + echoTapR * 0.55f) * wet)
                }

                // 5. Soft-Knee Anti-Clipping Limiter
                if (limiterEnabled) {
                    inL = softLimit(inL)
                    inR = softLimit(inR)
                } else {
                    inL = inL.coerceIn(-1f, 1f)
                    inR = inR.coerceIn(-1f, 1f)
                }

                outBuffer.putShort((inL * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                outBuffer.putShort((inR * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        } else {
            // Fallback untuk audio Mono (1 channel)
            while (inputBuffer.remaining() >= 2) {
                var sample = (inputBuffer.short / 32768f) * preampLinear
                for (b in 0 until 31) {
                    if (b1[b] == 0f && b2[b] == 0f && b0[b] == 1f) continue
                    val outEq = b0[b] * sample + b1[b] * x1L[b] + b2[b] * x2L[b] - a1[b] * y1L[b] - a2[b] * y2L[b]
                    x2L[b] = x1L[b]; x1L[b] = sample; y2L[b] = y1L[b]; y1L[b] = outEq
                    sample = outEq
                }
                sample = if (limiterEnabled) softLimit(sample) else sample.coerceIn(-1f, 1f)
                outBuffer.putShort((sample * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }

        outBuffer.flip()
    }

    private fun softLimit(x: Float): Float {
        val absX = abs(x)
        if (absX <= 0.82f) return x
        // Kurva kompresi lembut di atas -1.7 dBFS untuk mencegah suara pecah
        return tanh(x * 1.15f) / tanh(1.15f)
    }
}
