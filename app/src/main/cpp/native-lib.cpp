#include <jni.h>
#include <android/log.h>

#define LOG_TAG "AuraPlayerNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jstring JNICALL
Java_com_aura_player_ViperEngine_nativeGetVersion(JNIEnv* env, jobject /* this */) {
    LOGI("Native library loaded successfully");
    return env->NewStringUTF("AuraPlayer ViPER4 v0.1.0 (In Development)");
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_aura_player_ViperEngine_nativeInit(JNIEnv* env, jobject /* this */, jint sampleRate, jint channels) {
    LOGI("Initializing native DSP engine: sampleRate=%d, channels=%d", sampleRate, channels);
    // Nanti di sini kita inisialisasi JamesDSP
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_aura_player_ViperEngine_nativeRelease(JNIEnv* env, jobject /* this */) {
    LOGI("Releasing native DSP engine");
    // Nanti di sini kita release JamesDSP
}
