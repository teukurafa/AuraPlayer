# ============================================
# AuraPlayer — R8 Full Mode + Hardening
# ============================================

# --- Atribut Penting (Reflection) ---
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# --- Kotlin Metadata (Wajib untuk Compose & Coroutines) ---
-keep class kotlin.Metadata { *; }
-keepclassmembers class ** {
    @kotlin.Metadata <fields>;
}

# --- Enums (Mencegah crash pada switch) ---
-keepclassmembers class * extends java.lang.Enum {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# --- Parcelable (Data antar Activity) ---
-keep class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# --- Media3 ExoPlayer (Inti Pemutar) ---
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# --- Jetpack Compose (UI) ---
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**
-keep @androidx.compose.runtime.Composable class * { *; }
-keepclassmembers class * {
    @androidx.compose.runtime.Composable *;
}

# --- Room Database ---
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}

# --- Coil (Cover Art) ---
-keep class coil.** { *; }
-dontwarn coil.**

# --- Coroutines ---
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# --- Guava (MediaController Listener) ---
-keep class com.google.common.** { *; }
-dontwarn com.google.common.**

# --- Jauliotagger & MP3agic (Edit Tag) ---
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**
-keep class com.mpatric.mp3agic.** { *; }
-dontwarn com.mpatric.mp3agic.**

# --- Gson (Jika nanti dipakai untuk API) ---
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**

# --- Data Class Kita (ScannedMedia, LyricEntity, dll) ---
-keep class com.aura.player.** { *; }
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# ONNX Runtime Native (AuraPlayer Karaoke Studio)
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**


