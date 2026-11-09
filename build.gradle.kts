// Konfigurasi repository global dengan fallback
buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://repo1.maven.org/maven2") // Mirror Maven jika mavenCentral() gagal
    }
}

plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0" apply false
}
