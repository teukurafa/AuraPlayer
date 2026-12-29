package com.aura.player

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import java.io.File

enum class PlayButtonStyle {
    DEFAULT,
    OUTLINED_SQUARE,
    HOLOGRAPHIC_ORB
}

enum class ProgressBarStyle {
    DEFAULT,
    WAVEFORM_GRADIENT
}

enum class NavBarStyle {
    DEFAULT,
    FLOATING_GLASS_DOCK
}

@Immutable
data class AuraThemeColors(
    val background: Color = Color(0xFF0A0A0F),
    val surface: Color = Color(0xFF16161F),
    val surfaceAlpha: Float = 1f,
    val primary: Color = Color(0xFF22C55E),
    val secondary: Color = Color(0xFF38BDF8),
    val accentGold: Color = Color(0xFFF3D08A),
    val onBackground: Color = Color(0xFFF8FAFC),
    val muted: Color = Color(0xFF94A3B8),
    val border: Color = Color(0xFF27273A),
    val progressStart: Color = Color(0xFF22C55E),
    val progressEnd: Color = Color(0xFF38BDF8)
)

@Immutable
data class AuraThemeShapes(
    val cardRadiusDp: Float = 16f,
    val buttonRadiusDp: Float = 12f,
    val dockRadiusDp: Float = 0f,
    val borderWidthDp: Float = 1f,
    val useGlassmorphism: Boolean = false,
    val playButtonStyle: PlayButtonStyle = PlayButtonStyle.DEFAULT,
    val progressStyle: ProgressBarStyle = ProgressBarStyle.DEFAULT,
    val navBarStyle: NavBarStyle = NavBarStyle.DEFAULT
)

@Immutable
data class AuraThemeAssets(
    val backgroundFile: File? = null,
    val playOrbBgFile: File? = null,
    val previewFile: File? = null
)

@Immutable
data class AuraThemeFonts(
    val brand: FontFamily? = null,
    val display: FontFamily? = null,
    val about: FontFamily? = null,
    val body: FontFamily? = null,
    val mono: FontFamily? = null
)

@Immutable
data class AuraThemePack(
    val id: String = DEFAULT_THEME_ID,
    val name: String = "Aura Default",
    val author: String = "AuraPlayer",
    val version: Int = 1,
    val isExternal: Boolean = false,
    val colors: AuraThemeColors = AuraThemeColors(),
    val shapes: AuraThemeShapes = AuraThemeShapes(),
    val assets: AuraThemeAssets = AuraThemeAssets(),
    val fonts: AuraThemeFonts = AuraThemeFonts(),
    val icons: Map<String, File> = emptyMap(),
    val installDir: File? = null
) {
    /**
     * Mengambil file ikon kustom jika tersedia dan valid di penyimpanan.
     * Jika tidak ada, mengembalikan null sehingga UI otomatis memakai ikon bawaan.
     */
    fun iconFile(key: String): File? {
        val file = icons[key] ?: return null
        return file.takeIf { it.exists() && it.isFile && it.length() > 0L }
    }

    companion object {
        const val DEFAULT_THEME_ID = "default"
        val Default = AuraThemePack()
    }
}

@Immutable
data class InstalledThemeMeta(
    val id: String,
    val name: String,
    val author: String,
    val version: Int,
    val dir: File,
    val previewFile: File?
)

/**
 * CompositionLocal global agar seluruh layar (MainPlayer, Library, Settings, dll.)
 * bisa membaca tema aktif secara real-time tanpa mengubah logika inti.
 */
val LocalAuraThemePack = staticCompositionLocalOf { AuraThemePack.Default }
