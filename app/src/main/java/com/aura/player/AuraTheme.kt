package com.aura.player

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AuraAccent(val labelRes: Int, val color: Color) {
    GREEN(R.string.theme_accent_green, Color(0xFF1DB954)),
    BLUE(R.string.theme_accent_blue, Color(0xFF29B6F6)),
    ORANGE(R.string.theme_accent_orange, Color(0xFFFF7043)),
    PURPLE(R.string.theme_accent_purple, Color(0xFFAB47BC)),
    RED(R.string.theme_accent_red, Color(0xFFEF5350)),
    GOLD(R.string.theme_accent_gold, Color(0xFFFFCA28))
}

enum class AuraBgMode(val labelRes: Int, val background: Color, val surface: Color) {
    DARK(R.string.theme_bg_dark, Color(0xFF121212), Color(0xFF282828)),
    AMOLED(R.string.theme_bg_amoled, Color(0xFF000000), Color(0xFF161616)),
    CHARCOAL(R.string.theme_bg_charcoal, Color(0xFF1B1D22), Color(0xFF2A2E37)),
    MIDNIGHT(R.string.theme_bg_midnight, Color(0xFF0D1321), Color(0xFF1D2D44))
}

data class AuraThemeConfig(
    val accent: AuraAccent = AuraAccent.GREEN,
    val bgMode: AuraBgMode = AuraBgMode.DARK
)

object AuraThemePrefs {
    private const val PREF_NAME = "aura_theme_prefs"
    private const val KEY_ACCENT = "accent"
    private const val KEY_BG_MODE = "bg_mode"

    private val _themeFlow = MutableStateFlow(AuraThemeConfig())
    val themeFlow: StateFlow<AuraThemeConfig> = _themeFlow.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val accentName = prefs.getString(KEY_ACCENT, AuraAccent.GREEN.name)
        val bgName = prefs.getString(KEY_BG_MODE, AuraBgMode.DARK.name)

        val accent = runCatching { AuraAccent.valueOf(accentName ?: "") }.getOrDefault(AuraAccent.GREEN)
        val bgMode = runCatching { AuraBgMode.valueOf(bgName ?: "") }.getOrDefault(AuraBgMode.DARK)

        _themeFlow.value = AuraThemeConfig(accent = accent, bgMode = bgMode)
        initialized = true
    }

    fun setAccent(context: Context, accent: AuraAccent) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACCENT, accent.name)
            .apply()
        _themeFlow.value = _themeFlow.value.copy(accent = accent)
    }

    fun setBgMode(context: Context, bgMode: AuraBgMode) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BG_MODE, bgMode.name)
            .apply()
        _themeFlow.value = _themeFlow.value.copy(bgMode = bgMode)
    }
}

@Composable
fun AuraTheme(
    config: AuraThemeConfig,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        AuraThemeManager.init(context)
    }

    val activePack by AuraThemeManager.activePack.collectAsState()

    val effectivePack = remember(activePack, config) {
        if (activePack.isExternal) {
            activePack
        } else {
            AuraThemePack.Default.copy(
                colors = AuraThemePack.Default.colors.copy(
                    background = config.bgMode.background,
                    surface = config.bgMode.surface,
                    primary = config.accent.color,
                    progressStart = config.accent.color
                )
            )
        }
    }

    val colorScheme = if (activePack.isExternal) {
        darkColorScheme(
            primary = activePack.colors.primary,
            secondary = activePack.colors.secondary,
            background = activePack.colors.background,
            surface = activePack.colors.surface,
            onBackground = activePack.colors.onBackground,
            onSurface = activePack.colors.onBackground
        )
    } else {
        darkColorScheme(
            primary = config.accent.color,
            background = config.bgMode.background,
            surface = config.bgMode.surface
        )
    }

    CompositionLocalProvider(LocalAuraThemePack provides effectivePack) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
