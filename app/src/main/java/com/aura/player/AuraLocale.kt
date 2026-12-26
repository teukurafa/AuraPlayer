package com.aura.player

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import java.util.Locale

object AuraLocale {
    private const val PREFS_NAME = "aura_locale_prefs"
    private const val KEY_LANG = "app_language"

    const val SYSTEM = "system"
    const val INDONESIAN = "in"
    const val ENGLISH = "en"

    fun getSavedLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LANG, SYSTEM) ?: SYSTEM
    }

    fun getDisplayLabel(code: String): String {
        return when (code) {
            INDONESIAN -> "Bahasa Indonesia"
            ENGLISH -> "English"
            else -> "Ikuti Sistem"
        }
    }

    fun saveLanguage(context: Context, code: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANG, code)
            .apply()
    }

    fun applyAndRecreate(activity: Activity?, code: String) {
        if (activity == null) return
        saveLanguage(activity, code)
        activity.recreate()
    }

    fun wrapContext(base: Context): Context {
        val lang = getSavedLanguage(base)
        if (lang == SYSTEM) return base

        val locale = Locale(lang)
        Locale.setDefault(locale)

        val config = Configuration(base.resources.configuration)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            return base.createConfigurationContext(config)
        } else {
            @Suppress("DEPRECATION")
            config.locale = locale
            @Suppress("DEPRECATION")
            base.resources.updateConfiguration(config, base.resources.displayMetrics)
            return base
        }
    }
}
