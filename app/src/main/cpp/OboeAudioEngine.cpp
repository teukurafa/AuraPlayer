#include <jni.h>
#include <oboe/Oboe.h>
#include <android/log.h>
#include <atomic>
#include <cmath>
#include <cstring>
#include <memory>
#include <vector>

#define LOG_TAG "AuraOboe"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

inline float softLimit(float x) {
    if (std::fabs(x) <= 0.80f) return x;
    return std::tanh(x * 1.15f) / std::tanh(1.15f);
}

class OboeMonitorEngine : public oboe::AudioStreamDataCallback,
                          public oboe::AudioStreamErrorCallback {
public:
    bool start(int sampleRate) {
        stop();
        sampleRate_ = (sampleRate > 0) ? sampleRate : 44100;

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

        // 2. Buka input stream low-latency (mono)
        oboe::AudioStreamBuilder inBuilder;
        inBuilder.setDirection(oboe::Direction::Input)
                 ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
                 ->setSharingMode(oboe::SharingMode::Exclusive)
                 ->setInputPreset(oboe::InputPreset::VoicePerformance)
                 ->setFormat(oboe::AudioFormat::Float)
                 ->setChannelCount(oboe::ChannelCount::Mono)
                 ->setSampleRate(outStream_->getSampleRate());

        oboe::Result inRes = inBuilder.openStream(inStream_);
        if (inRes != oboe::Result::OK || !inStream_) {
            LOGE("Gagal membuka Oboe input stream: %s", oboe::convertToText(inRes));
            stop();
            return false;
        }

        // Siapkan buffer echo kecil (0.55 detik)
        echoLen_ = static_cast<int>(outStream_->getSampleRate() * 0.55f);
        echoL_.assign(echoLen_, 0.0f);
        echoR_.assign(echoLen_, 0.0f);
        echoWrite_ = 0;

        // Mulai input lalu output
        if (inStream_->requestStart() != oboe::Result::OK) {
            stop();
            return false;
        }
        if (outStream_->requestStart() != oboe::Result::OK) {
            stop();
            return false;
        }

        running_.store(true);
        LOGI("Oboe duplex aktif: SR=%d, burst=%d", outStream_->getSampleRate(), outStream_->getFramesPerBurst());
        return true;
    }

    void stop() {
        running_.store(false);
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
    }

    void updateParams(float gain, float echoMix, float echoDelayMs, bool monitorEnabled) {
        gain_.store(gain);
        echoMix_.store(echoMix);
        echoDelayMs_.store(echoDelayMs);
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
            return oboe::DataCallbackResult::Continue;
        }

        if (static_cast<int32_t>(inScratch_.size()) < numFrames) {
            inScratch_.resize(numFrames, 0.0f);
        }

        auto readRes = inStream_->read(inScratch_.data(), numFrames, 0);
        int32_t framesRead = (readRes == oboe::Result::OK) ? readRes.value() : 0;

        const float g = gain_.load();
        const float eMix = echoMix_.load();
        const float delayMs = echoDelayMs_.load();
        const int sr = outStream_ ? outStream_->getSampleRate() : sampleRate_;
        int delaySamples = static_cast<int>((delayMs / 1000.0f) * sr);
        if (delaySamples < 64) delaySamples = 64;
        if (delaySamples >= echoLen_) delaySamples = echoLen_ - 1;

        for (int32_t i = 0; i < numFrames; ++i) {
            float sample = (i < framesRead) ? inScratch_[i] * g : 0.0f;
            float dry = softLimit(sample);
            float vL = dry;
            float vR = dry;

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

            out[i * 2] = softLimit(vL);
            out[i * 2 + 1] = softLimit(vR);
        }

        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) override {
        LOGE("Oboe stream error: %s", oboe::convertToText(error));
        running_.store(false);
    }

private:
    std::shared_ptr<oboe::AudioStream> inStream_;
    std::shared_ptr<oboe::AudioStream> outStream_;
    std::vector<float> inScratch_;
    std::vector<float> echoL_;
    std::vector<float> echoR_;
    int echoLen_ = 0;
    int echoWrite_ = 0;
    int sampleRate_ = 44100;

    std::atomic<bool> running_{false};
    std::atomic<bool> monitorEnabled_{false};
    std::atomic<float> gain_{1.0f};
    std::atomic<float> echoMix_{0.18f};
    std::atomic<float> echoDelayMs_{135.0f};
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

JNIEXPORT void JNICALL
Java_com_aura_player_OboeBridge_nativeUpdateParams(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jfloat gain,
    jfloat echoMix,
    jfloat echoDelayMs,
    jboolean monitorEnabled
) {
    gEngine.updateParams(gain, echoMix, echoDelayMs, monitorEnabled == JNI_TRUE);
}

}
