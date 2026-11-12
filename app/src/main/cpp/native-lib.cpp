#include <jni.h>
#include <android/log.h>
#include "DspEngine.h"

#define LOG_TAG "AuraPlayerNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static DspEngine* gDspEngine = nullptr;
static bool gEnabled = true;

extern "C" JNIEXPORT jstring JNICALL
Java_com_aura_player_ViperEngine_nativeGetVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("AuraPlayer DSP v1.0");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_aura_player_ViperEngine_nativeInit(JNIEnv* env, jobject, jint sampleRate, jint channels) {
    if (gDspEngine == nullptr) {
        gDspEngine = new DspEngine();
    }
    gDspEngine->init(sampleRate, channels);
    LOGI("DspEngine initialized: %d Hz, %d ch", sampleRate, channels);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeRelease(JNIEnv* env, jobject) {
    if (gDspEngine != nullptr) {
        gDspEngine->release();
        delete gDspEngine;
        gDspEngine = nullptr;
        LOGI("DspEngine released");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeProcess(JNIEnv* env, jobject, jfloatArray buffer, jint numFrames) {
    if (gDspEngine == nullptr || !gEnabled) return;
    
    // Gunakan GetPrimitiveArrayCritical untuk performa
    jfloat* buf = (jfloat*)env->GetPrimitiveArrayCritical(buffer, nullptr);
    if (buf != nullptr) {
        gDspEngine->process(buf, numFrames);
        env->ReleasePrimitiveArrayCritical(buffer, buf, 0);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeSetBass(JNIEnv* env, jobject, jfloat gainDb) {
    if (gDspEngine) gDspEngine->setBass(gainDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeSetClarity(JNIEnv* env, jobject, jfloat gainDb) {
    if (gDspEngine) gDspEngine->setClarity(gainDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeSetEqBand(JNIEnv* env, jobject, jint band, jfloat gainDb) {
    if (gDspEngine) gDspEngine->setEqBand(band, gainDb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeSetEnabled(JNIEnv* env, jobject, jboolean enabled) {
    gEnabled = enabled;
    if (gDspEngine) gDspEngine->setEnabled(enabled);
}
