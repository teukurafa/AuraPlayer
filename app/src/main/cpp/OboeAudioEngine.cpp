#include <jni.h>
#include <oboe/Oboe.h>
#include <rnnoise.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstring>
#include <memory>
#include <vector>

#define LOG_TAG "AuraOboe"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

constexpr double kPi = 3.14159265358979323846;
// Kalibrasi input trim +6 dB (~2.0x) khusus jalur Oboe agar sensitivitas seimbang dengan ekspor
constexpr float kOboeInputTrim = 2.0f;
constexpr int kRnnoiseFrameSize = 480;
constexpr float kRnnoiseScale = 32768.0f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(v, hi));
}

inline float softLimit(float x) {
    if (std::fabs(x) <= 0.80f) return x;
    return std::tanh(x * 1.15f) / std::tanh(1.15f);
}

/**
 * Pembungkus RNNoise real-time berbasis FIFO ring-buffer 480 sampel.
 * Memproses frame 480 sampel (10 ms @ 48 kHz) dan menyediakan wet/dry blend halus.
 */
class RnnoiseProcessorCpp {
public:
    RnnoiseProcessorCpp() = default;
    ~RnnoiseProcessorCpp() { release(); }

    void prepare() {
        release();
        state_ = rnnoise_create(nullptr);
        inBuf_.assign(kRnnoiseFrameSize, 0.0f);
        outBuf_.assign(kRnnoiseFrameSize, 0.0f);
        outReady_.assign(kRnnoiseFrameSize, 0.0f);
        inCount_ = 0;
        outPos_ = kRnnoiseFrameSize;
        hasValidOut_ = false;
    }

    void release() {
        if (state_) {
            rnnoise_destroy(state_);
            state_ = nullptr;
        }
        inCount_ = 0;
        outPos_ = kRnnoiseFrameSize;
        hasValidOut_ = false;
    }

    float processSample(float sample, float amount) {
        const float mix = clampf(amount, 0.0f, 1.0f);
        if (!state_ || mix <= 0.01f) {
            return sample;
        }

        // RNNoise dilatih pada rentang int16 (±32768.0f)
        inBuf_[inCount_++] = clampf(sample * kRnnoiseScale, -32768.0f, 32767.0f);

        if (inCount_ >= kRnnoiseFrameSize) {
            rnnoise_process_frame(state_, outBuf_.data(), inBuf_.data());
            std::memcpy(outReady_.data(), outBuf_.data(), sizeof(float) * kRnnoiseFrameSize);
            inCount_ = 0;
            outPos_ = 0;
            hasValidOut_ = true;
        }

        float denoised = sample;
        if (hasValidOut_ && outPos_ < kRnnoiseFrameSize) {
            denoised = outReady_[outPos_++] / kRnnoiseScale;
        }

        return sample * (1.0f - mix) + denoised * mix;
    }

private:
    DenoiseState* state_ = nullptr;
    std::vector<float> inBuf_;
    std::vector<float> outBuf_;
    std::vector<float> outReady_;
    int inCount_ = 0;
    int outPos_ = kRnnoiseFrameSize;
    bool hasValidOut_ = false;
};

class Biquad {
public:
    float process(float x) {
        float y = b0_ * x + z1_;
        z1_ = b1_ * x - a1_ * y + z2_;
        z2_ = b2_ * x - a2_ * y;
        return y;
    }

    void reset() {
        z1_ = 0.0f;
        z2_ = 0.0f;
    }

    void setHighPass(int sr, float freqHz, float q = 0.707f) {
        double f = clampf(freqHz, 20.0f, sr * 0.45f);
        double w0 = 2.0 * kPi * f / sr;
        double cosW = std::cos(w0);
        double alpha = std::sin(w0) / (2.0 * q);
        double a0 = 1.0 + alpha;
        b0_ = static_cast<float>(((1.0 + cosW) * 0.5) / a0);
        b1_ = static_cast<float>(-(1.0 + cosW) / a0);
        b2_ = static_cast<float>(((1.0 + cosW) * 0.5) / a0);
        a1_ = static_cast<float>((-2.0 * cosW) / a0);
        a2_ = static_cast<float>((1.0 - alpha) / a0);
    }

    void setPeaking(int sr, float freqHz, float q, float gainDb) {
        double f = clampf(freqHz, 20.0f, sr * 0.45f);
        double a = std::pow(10.0, static_cast<double>(gainDb) / 40.0);
        double w0 = 2.0 * kPi * f / sr;
        double cosW = std::cos(w0);
        double alpha = std::sin(w0) / (2.0 * q);
        double a0 = 1.0 + alpha / a;
        b0_ = static_cast<float>((1.0 + alpha * a) / a0);
        b1_ = static_cast<float>((-2.0 * cosW) / a0);
        b2_ = static_cast<float>((1.0 - alpha * a) / a0);
        a1_ = static_cast<float>((-2.0 * cosW) / a0);
        a2_ = static_cast<float>((1.0 - alpha / a) / a0);
    }

    void setHighShelf(int sr, float freqHz, float gainDb, float slope = 0.707f) {
        double f = clampf(freqHz, 20.0f, sr * 0.45f);
        double a = std::pow(10.0, static_cast<double>(gainDb) / 40.0);
        double w0 = 2.0 * kPi * f / sr;
        double cosW = std::cos(w0);
        double sinW = std::sin(w0);
        double sqrtA = std::sqrt(a);
        double alpha = sinW * 0.5 * std::sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0);
        double twoSqrtAAlpha = 2.0 * sqrtA * alpha;
        double a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha;
        b0_ = static_cast<float>((a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)) / a0);
        b1_ = static_cast<float>((-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)) / a0);
        b2_ = static_cast<float>((a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)) / a0);
        a1_ = static_cast<float>((2.0 * ((a - 1.0) - (a + 1.0) * cosW)) / a0);
        a2_ = static_cast<float>(((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha) / a0);
    }

    void setBandPass(int sr, float freqHz, float q) {
        double f = clampf(freqHz, 20.0f, sr * 0.45f);
        double w0 = 2.0 * kPi * f / sr;
        double cosW = std::cos(w0);
        double alpha = std::sin(w0) / (2.0 * q);
        double a0 = 1.0 + alpha;
        b0_ = static_cast<float>(alpha / a0);
        b1_ = 0.0f;
        b2_ = static_cast<float>(-alpha / a0);
        a1_ = static_cast<float>((-2.0 * cosW) / a0);
        a2_ = static_cast<float>((1.0 - alpha) / a0);
    }

private:
    float b0_ = 1.0f, b1_ = 0.0f, b2_ = 0.0f;
    float a1_ = 0.0f, a2_ = 0.0f;
    float z1_ = 0.0f, z2_ = 0.0f;
};

class StudioVocalChainCpp {
public:
    void prepare(int sampleRate) {
        sampleRate_ = (sampleRate > 0) ? sampleRate : 48000;
        sibAttack_ = static_cast<float>(std::exp(-1.0 / (sampleRate_ * 0.002)));
        sibRelease_ = static_cast<float>(std::exp(-1.0 / (sampleRate_ * 0.045)));
        compAttack_ = static_cast<float>(std::exp(-1.0 / (sampleRate_ * 0.006)));
        compRelease_ = static_cast<float>(std::exp(-1.0 / (sampleRate_ * 0.095)));

        lowCut_.reset();
        warmth_.reset();
        presence_.reset();
        airShelf_.reset();
        sibDetector_.reset();
        sibDetector_.setBandPass(sampleRate_, 6500.0f, 2.2f);

        lastLowCut_ = -1.0f;
        lastWarmth_ = 999.0f;
        lastPresence_ = 999.0f;
        lastAir_ = 999.0f;
        sibEnv_ = 0.0f;
        compEnv_ = 0.0f;
    }

    void updateParams(float eqLowCutHz, float eqWarmthDb, float eqPresenceDb, float eqAirDb) {
        float lc = clampf(eqLowCutHz, 60.0f, 180.0f);
        float w = clampf(eqWarmthDb, -6.0f, 6.0f);
        float p = clampf(eqPresenceDb, -6.0f, 6.0f);
        float a = clampf(eqAirDb, -6.0f, 6.0f);

        if (std::fabs(lc - lastLowCut_) > 0.1f) {
            lowCut_.setHighPass(sampleRate_, lc);
            lastLowCut_ = lc;
        }
        if (std::fabs(w - lastWarmth_) > 0.05f) {
            warmth_.setPeaking(sampleRate_, 300.0f, 1.2f, w);
            lastWarmth_ = w;
        }
        if (std::fabs(p - lastPresence_) > 0.05f) {
            presence_.setPeaking(sampleRate_, 3800.0f, 1.1f, p);
            lastPresence_ = p;
        }
        if (std::fabs(a - lastAir_) > 0.05f) {
            airShelf_.setHighShelf(sampleRate_, 10000.0f, a, 0.707f);
            lastAir_ = a;
        }
    }

    float processSample(float input, float compressorAmount, float deEsserAmount) {
        float x = lowCut_.process(input);
        x = warmth_.process(x);
        x = presence_.process(x);
        x = airShelf_.process(x);

        // 1. Dynamic De-Esser (6.5 kHz)
        float deEss = clampf(deEsserAmount, 0.0f, 1.0f);
        if (deEss > 0.01f) {
            float sib = sibDetector_.process(x);
            float sibAbs = std::fabs(sib);
            sibEnv_ = (sibAbs > sibEnv_)
                ? (sibAttack_ * sibEnv_ + (1.0f - sibAttack_) * sibAbs)
                : (sibRelease_ * sibEnv_ + (1.0f - sibRelease_) * sibAbs);

            float sibThreshold = 0.09f - deEss * 0.055f;
            if (sibEnv_ > sibThreshold) {
                float excess = (sibEnv_ - sibThreshold) / (sibEnv_ + 1e-6f);
                float reduction = clampf(excess * deEss * 0.90f, 0.0f, 0.72f);
                x -= sib * reduction;
            }
        }

        // 2. Soft-Knee Vocal Compressor + Auto Makeup Gain
        float comp = clampf(compressorAmount, 0.0f, 1.0f);
        if (comp > 0.01f) {
            float absX = std::fabs(x);
            compEnv_ = (absX > compEnv_)
                ? (compAttack_ * compEnv_ + (1.0f - compAttack_) * absX)
                : (compRelease_ * compEnv_ + (1.0f - compRelease_) * absX);

            float envDb = 20.0f * std::log10(std::max(compEnv_, 1e-5f));
            float thresholdDb = -10.0f - comp * 14.0f;
            float ratio = 1.0f + comp * 3.5f;
            float overDb = envDb - thresholdDb;
            float gainReductionDb = (overDb > 0.0f) ? (-overDb * (1.0f - 1.0f / ratio)) : 0.0f;
            float makeupDb = comp * 4.5f;
            float totalGain = static_cast<float>(std::pow(10.0, static_cast<double>(gainReductionDb + makeupDb) / 20.0));
            x *= totalGain;
        }

        return x;
    }

private:
    int sampleRate_ = 48000;
    Biquad lowCut_, warmth_, presence_, airShelf_, sibDetector_;
    float lastLowCut_ = -1.0f;
    float lastWarmth_ = 999.0f;
    float lastPresence_ = 999.0f;
    float lastAir_ = 999.0f;
    float sibEnv_ = 0.0f;
    float compEnv_ = 0.0f;
    float sibAttack_ = 0.99f, sibRelease_ = 0.999f;
    float compAttack_ = 0.995f, compRelease_ = 0.9995f;
};

class MasterPeakLimiterCpp {
public:
    void prepare(int sampleRate, float ceiling = 0.96f) {
        int sr = (sampleRate > 0) ? sampleRate : 48000;
        ceiling_ = ceiling;
        attack_ = static_cast<float>(std::exp(-1.0 / (sr * 0.0005)));
        release_ = static_cast<float>(std::exp(-1.0 / (sr * 0.060)));
        env_ = 0.0f;
    }

    void processStereo(float& left, float& right) {
        float peak = std::max(std::fabs(left), std::fabs(right));
        env_ = (peak > env_)
            ? (attack_ * env_ + (1.0f - attack_) * peak)
            : (release_ * env_ + (1.0f - release_) * peak);
        float gain = (env_ > ceiling_) ? (ceiling_ / (env_ + 1e-6f)) : 1.0f;
        left = clampf(left * gain, -1.0f, 1.0f);
        right = clampf(right * gain, -1.0f, 1.0f);
    }

private:
    float ceiling_ = 0.96f;
    float env_ = 0.0f;
    float attack_ = 0.95f;
    float release_ = 0.999f;
};

class OboeMonitorEngine : public oboe::AudioStreamDataCallback,
                          public oboe::AudioStreamErrorCallback {
public:
    bool start(int sampleRate) {
        stop();
        // Prioritaskan 48 kHz (sample rate native RNNoise & hardware Android modern)
        sampleRate_ = (sampleRate >= 48000) ? sampleRate : 48000;

        // 1. Buka output stream low-latency (stereo)
        oboe::AudioStreamBuilder outBuilder;
        outBuilder.setDirection(oboe::Direction::Output)
                  ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
                  ->setSharingMode(oboe::SharingMode::Exclusive)
                  ->setFormat(oboe::AudioFormat::Float)
                  ->setChannelCount(oboe::ChannelCount::Stereo)
                  ->setSampleRate(sampleRate_)
                  ->setDataCallback(this)
                  ->setErrorCallback(this);

        oboe::Result outRes = outBuilder.openStream(outStream_);
        if (outRes != oboe::Result::OK || !outStream_) {
            LOGE("Gagal membuka Oboe output stream: %s", oboe::convertToText(outRes));
            return false;
        }

        const int activeSr = outStream_->getSampleRate();

        // 2. Buka input stream low-latency (mono): coba Unprocessed dulu, fallback ke Generic
        oboe::Result inRes = openInputWithPreset(activeSr, oboe::InputPreset::Unprocessed);
        if (inRes != oboe::Result::OK || !inStream_) {
            LOGI("Unprocessed tidak tersedia (%s), fallback ke Generic.", oboe::convertToText(inRes));
            inRes = openInputWithPreset(activeSr, oboe::InputPreset::Generic);
        }
        if (inRes != oboe::Result::OK || !inStream_) {
            LOGE("Gagal membuka Oboe input stream: %s", oboe::convertToText(inRes));
            stop();
            return false;
        }

        // Siapkan RNNoise & DSP Studio
        rnnoise_.prepare();
        vocalChain_.prepare(activeSr);
        limiter_.prepare(activeSr, 0.96f);
        smoothGain_ = gain_.load();
        peakLevel_.store(0.0f);

        const float srScale = static_cast<float>(activeSr) / 44100.0f;
        const int baseCombTunings[3] = {1116, 1277, 1422};
        const int stereoSpread = std::max(1, static_cast<int>(23.0f * srScale));
        for (int c = 0; c < 3; ++c) {
            int lenL = std::max(64, static_cast<int>(baseCombTunings[c] * srScale));
            combL_[c].assign(lenL, 0.0f);
            combR_[c].assign(lenL + stereoSpread, 0.0f);
            combIdxL_[c] = 0;
            combIdxR_[c] = 0;
            combStoreL_[c] = 0.0f;
            combStoreR_[c] = 0.0f;
        }

        // Buffer echo 0.55 detik
        echoLen_ = std::max(256, static_cast<int>(activeSr * 0.55f));
        echoL_.assign(echoLen_, 0.0f);
        echoR_.assign(echoLen_, 0.0f);
        echoWrite_ = 0;

        if (inStream_->requestStart() != oboe::Result::OK) {
            stop();
            return false;
        }
        if (outStream_->requestStart() != oboe::Result::OK) {
            stop();
            return false;
        }

        running_.store(true);
        LOGI("Oboe Full DSP + RNNoise aktif: SR=%d, burst=%d, preset=%d",
             activeSr,
             outStream_->getFramesPerBurst(),
             static_cast<int>(inStream_->getInputPreset()));
        return true;
    }

    void stop() {
        running_.store(false);
        peakLevel_.store(0.0f);
        if (outStream_) {
            outStream_->stop();
            outStream_->close();
            outStream_.reset();
        }
        if (inStream_) {
            inStream_->stop();
            inStream_->close();
            inStream_.reset();
        }
        rnnoise_.release();
    }

    float getPeakLevel() const {
        return peakLevel_.load();
    }

    void updateParams(
        float gain,
        float noiseReduction,
        float eqLowCutHz,
        float eqWarmthCutDb,
        float eqPresenceDb,
        float eqAirDb,
        float compressorAmount,
        float deEsserAmount,
        bool masterLimiterEnabled,
        float echoMix,
        float echoDelayMs,
        float reverbMix,
        float reverbRoomSize,
        float reverbDamping,
        bool monitorEnabled
    ) {
        gain_.store(gain);
        noiseReduction_.store(noiseReduction);
        eqLowCutHz_.store(eqLowCutHz);
        eqWarmthCutDb_.store(eqWarmthCutDb);
        eqPresenceDb_.store(eqPresenceDb);
        eqAirDb_.store(eqAirDb);
        compressorAmount_.store(compressorAmount);
        deEsserAmount_.store(deEsserAmount);
        masterLimiterEnabled_.store(masterLimiterEnabled);
        echoMix_.store(echoMix);
        echoDelayMs_.store(echoDelayMs);
        reverbMix_.store(reverbMix);
        reverbRoomSize_.store(reverbRoomSize);
        reverbDamping_.store(reverbDamping);
        monitorEnabled_.store(monitorEnabled);
    }

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* /*audioStream*/,
        void* audioData,
        int32_t numFrames
    ) override {
        auto* out = static_cast<float*>(audioData);
        if (!running_.load() || !inStream_ || !monitorEnabled_.load()) {
            std::memset(out, 0, sizeof(float) * numFrames * 2);
            peakLevel_.store(0.0f);
            return oboe::DataCallbackResult::Continue;
        }

        if (static_cast<int32_t>(inScratch_.size()) < numFrames) {
            inScratch_.resize(numFrames, 0.0f);
        }

        auto readRes = inStream_->read(inScratch_.data(), numFrames, 0);
        int32_t framesRead = (readRes == oboe::Result::OK) ? readRes.value() : 0;

        const float targetGain = gain_.load();
        const float nrAmount = clampf(noiseReduction_.load(), 0.0f, 1.0f);
        const float lc = eqLowCutHz_.load();
        const float w = eqWarmthCutDb_.load();
        const float p = eqPresenceDb_.load();
        const float a = eqAirDb_.load();
        const float comp = compressorAmount_.load();
        const float deEss = deEsserAmount_.load();
        const bool useLimiter = masterLimiterEnabled_.load();

        const float eMix = clampf(echoMix_.load(), 0.0f, 1.0f);
        const float delayMs = clampf(echoDelayMs_.load(), 60.0f, 450.0f);

        const float rMix = clampf(reverbMix_.load(), 0.0f, 1.0f);
        const float room = clampf(reverbRoomSize_.load(), 0.1f, 0.95f);
        const float damp1 = clampf(reverbDamping_.load(), 0.05f, 0.9f);
        const float damp2 = 1.0f - damp1;
        const float feedback = std::min(0.90f, 0.60f + room * 0.28f);

        vocalChain_.updateParams(lc, w, p, a);

        const int sr = outStream_ ? outStream_->getSampleRate() : sampleRate_;
        int delaySamples = static_cast<int>((delayMs / 1000.0f) * sr);
        if (delaySamples < 64) delaySamples = 64;
        if (delaySamples >= echoLen_) delaySamples = echoLen_ - 1;

        float blockPeak = 0.0f;

        for (int32_t i = 0; i < numFrames; ++i) {
            smoothGain_ += (targetGain - smoothGain_) * 0.005f;

            float rawSample = (i < framesRead) ? inScratch_[i] : 0.0f;

            // Tahap 0: AI Noise Suppression (RNNoise) sebelum Pre-Amp agar bising tidak ikut diperbesar
            float cleanSample = rnnoise_.processSample(rawSample, nrAmount);

            float prepped = cleanSample * kOboeInputTrim * smoothGain_;
            float dry = softLimit(vocalChain_.processSample(prepped, comp, deEss));
            blockPeak = std::max(blockPeak, std::fabs(dry));

            float vL = dry;
            float vR = dry;

            // Stereo Reverb (3 parallel comb filters)
            if (rMix > 0.005f) {
                float revIn = dry * 0.22f;
                float accL = 0.0f;
                float accR = 0.0f;
                for (int c = 0; c < 3; ++c) {
                    auto& bL = combL_[c];
                    int idxL = combIdxL_[c];
                    float outL = bL[idxL];
                    combStoreL_[c] = outL * damp2 + combStoreL_[c] * damp1;
                    bL[idxL] = revIn + combStoreL_[c] * feedback;
                    combIdxL_[c] = (idxL + 1 >= static_cast<int>(bL.size())) ? 0 : (idxL + 1);
                    accL += outL;

                    auto& bR = combR_[c];
                    int idxR = combIdxR_[c];
                    float outR = bR[idxR];
                    combStoreR_[c] = outR * damp2 + combStoreR_[c] * damp1;
                    bR[idxR] = revIn + combStoreR_[c] * feedback;
                    combIdxR_[c] = (idxR + 1 >= static_cast<int>(bR.size())) ? 0 : (idxR + 1);
                    accR += outR;
                }
                vL += accL * rMix;
                vR += accR * rMix;
            }

            // Ping-pong Stereo Echo
            if (eMix > 0.005f && echoLen_ > 0) {
                int rIdxL = (echoWrite_ - delaySamples + echoLen_) % echoLen_;
                int rIdxR = (echoWrite_ - (delaySamples * 3 / 4) + echoLen_) % echoLen_;
                float tapL = echoR_[rIdxR];
                float tapR = echoL_[rIdxL];
                echoL_[echoWrite_] = dry * 0.50f + tapL * 0.40f;
                echoR_[echoWrite_] = dry * 0.50f + tapR * 0.40f;
                echoWrite_ = (echoWrite_ + 1 >= echoLen_) ? 0 : (echoWrite_ + 1);

                vL += tapL * eMix;
                vR += tapR * eMix;
            }

            if (useLimiter) {
                limiter_.processStereo(vL, vR);
            } else {
                vL = softLimit(vL);
                vR = softLimit(vR);
            }

            out[i * 2] = vL;
            out[i * 2 + 1] = vR;
        }

        float prevPeak = peakLevel_.load();
        float nextPeak = (blockPeak > prevPeak) ? blockPeak : (prevPeak * 0.85f);
        peakLevel_.store(clampf(nextPeak, 0.0f, 1.0f));

        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) override {
        LOGE("Oboe stream error: %s", oboe::convertToText(error));
        running_.store(false);
        peakLevel_.store(0.0f);
    }

private:
    oboe::Result openInputWithPreset(int sampleRate, oboe::InputPreset preset) {
        oboe::AudioStreamBuilder inBuilder;
        inBuilder.setDirection(oboe::Direction::Input)
                 ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
                 ->setSharingMode(oboe::SharingMode::Exclusive)
                 ->setInputPreset(preset)
                 ->setFormat(oboe::AudioFormat::Float)
                 ->setChannelCount(oboe::ChannelCount::Mono)
                 ->setSampleRate(sampleRate);
        return inBuilder.openStream(inStream_);
    }

    std::shared_ptr<oboe::AudioStream> inStream_;
    std::shared_ptr<oboe::AudioStream> outStream_;
    std::vector<float> inScratch_;

    RnnoiseProcessorCpp rnnoise_;
    StudioVocalChainCpp vocalChain_;
    MasterPeakLimiterCpp limiter_;

    std::vector<float> combL_[3];
    std::vector<float> combR_[3];
    int combIdxL_[3] = {0, 0, 0};
    int combIdxR_[3] = {0, 0, 0};
    float combStoreL_[3] = {0.0f, 0.0f, 0.0f};
    float combStoreR_[3] = {0.0f, 0.0f, 0.0f};

    std::vector<float> echoL_;
    std::vector<float> echoR_;
    int echoLen_ = 0;
    int echoWrite_ = 0;
    int sampleRate_ = 48000;
    float smoothGain_ = 1.0f;

    std::atomic<bool> running_{false};
    std::atomic<bool> monitorEnabled_{false};
    std::atomic<float> peakLevel_{0.0f};
    std::atomic<float> gain_{1.0f};
    std::atomic<float> noiseReduction_{0.35f};
    std::atomic<float> eqLowCutHz_{85.0f};
    std::atomic<float> eqWarmthCutDb_{-2.0f};
    std::atomic<float> eqPresenceDb_{2.5f};
    std::atomic<float> eqAirDb_{2.0f};
    std::atomic<float> compressorAmount_{0.45f};
    std::atomic<float> deEsserAmount_{0.35f};
    std::atomic<bool> masterLimiterEnabled_{true};
    std::atomic<float> echoMix_{0.18f};
    std::atomic<float> echoDelayMs_{135.0f};
    std::atomic<float> reverbMix_{0.28f};
    std::atomic<float> reverbRoomSize_{0.45f};
    std::atomic<float> reverbDamping_{0.35f};
};

OboeMonitorEngine gEngine;

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_aura_player_OboeBridge_nativeStart(JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate) {
    return gEngine.start(sampleRate) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_aura_player_OboeBridge_nativeStop(JNIEnv* /*env*/, jobject /*thiz*/) {
    gEngine.stop();
}

JNIEXPORT jfloat JNICALL
Java_com_aura_player_OboeBridge_nativeGetPeakLevel(JNIEnv* /*env*/, jobject /*thiz*/) {
    return gEngine.getPeakLevel();
}

JNIEXPORT void JNICALL
Java_com_aura_player_OboeBridge_nativeUpdateParams(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat gain,
    jfloat noiseReduction,
    jfloat eqLowCutHz,
    jfloat eqWarmthCutDb,
    jfloat eqPresenceDb,
    jfloat eqAirDb,
    jfloat compressorAmount,
    jfloat deEsserAmount,
    jboolean masterLimiterEnabled,
    jfloat echoMix,
    jfloat echoDelayMs,
    jfloat reverbMix,
    jfloat reverbRoomSize,
    jfloat reverbDamping,
    jboolean monitorEnabled
) {
    gEngine.updateParams(
        gain,
        noiseReduction,
        eqLowCutHz,
        eqWarmthCutDb,
        eqPresenceDb,
        eqAirDb,
        compressorAmount,
        deEsserAmount,
        masterLimiterEnabled == JNI_TRUE,
        echoMix,
        echoDelayMs,
        reverbMix,
        reverbRoomSize,
        reverbDamping,
        monitorEnabled == JNI_TRUE
    );
}

}
