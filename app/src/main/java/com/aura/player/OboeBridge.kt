package com.aura.player

/**
 * Jembatan JNI aman ke mesin low-latency Google Oboe (C++/NDK) Full DSP + RNNoise.
 * Jika library native gagal dimuat di perangkat tertentu, aplikasi tetap berjalan
 * menggunakan jalur fallback Kotlin (AudioRecord/AudioTrack).
 */
object OboeBridge {

    val isAvailable: Boolean = try {
        System.loadLibrary("aura_audio_engine")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    fun start(sampleRate: Int = 48000): Boolean {
        if (!isAvailable) return false
        return runCatching { nativeStart(sampleRate) }.getOrDefault(false)
    }

    fun stop() {
        if (!isAvailable) return
        runCatching { nativeStop() }
    }

    fun getPeakLevel(): Float {
        if (!isAvailable) return 0f
        return runCatching { nativeGetPeakLevel() }.getOrDefault(0f)
    }

    fun updateParams(
        gain: Float,
        noiseReduction: Float,
        eqLowCutHz: Float,
        eqWarmthCutDb: Float,
        eqPresenceDb: Float,
        eqAirDb: Float,
        compressorAmount: Float,
        deEsserAmount: Float,
        masterLimiterEnabled: Boolean,
        echoMix: Float,
        echoDelayMs: Float,
        reverbMix: Float,
        reverbRoomSize: Float,
        reverbDamping: Float,
        monitorEnabled: Boolean
    ) {
        if (!isAvailable) return
        runCatching {
            nativeUpdateParams(
                gain,
                noiseReduction,
                eqLowCutHz,
                eqWarmthCutDb,
                eqPresenceDb,
                eqAirDb,
                compressorAmount,
                deEsserAmount,
                masterLimiterEnabled,
                echoMix,
                echoDelayMs,
                reverbMix,
                reverbRoomSize,
                reverbDamping,
                monitorEnabled
            )
        }
    }

    private external fun nativeStart(sampleRate: Int): Boolean
    private external fun nativeStop()
    private external fun nativeGetPeakLevel(): Float
    private external fun nativeUpdateParams(
        gain: Float,
        noiseReduction: Float,
        eqLowCutHz: Float,
        eqWarmthCutDb: Float,
        eqPresenceDb: Float,
        eqAirDb: Float,
        compressorAmount: Float,
        deEsserAmount: Float,
        masterLimiterEnabled: Boolean,
        echoMix: Float,
        echoDelayMs: Float,
        reverbMix: Float,
        reverbRoomSize: Float,
        reverbDamping: Float,
        monitorEnabled: Boolean
    )
}
