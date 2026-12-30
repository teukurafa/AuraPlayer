package com.aura.player

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object AuraThemeManager {
    private const val PREFS_NAME = "aura_theme_pack_prefs"
    private const val KEY_ACTIVE_THEME_ID = "active_theme_id"
    private const val THEMES_DIR_NAME = "themes"
    private const val MANIFEST_FILE = "theme.json"
    private const val MAX_THEME_SIZE_BYTES = 25L * 1024L * 1024L // Batas aman 25 MB per tema

    private val _activePack = MutableStateFlow(AuraThemePack.Default)
    val activePack: StateFlow<AuraThemePack> = _activePack.asStateFlow()

    private val _installedThemes = MutableStateFlow<List<InstalledThemeMeta>>(emptyList())
    val installedThemes: StateFlow<List<InstalledThemeMeta>> = _installedThemes.asStateFlow()

    private var initialized = false

    private fun themesRootDir(context: Context): File =
        File(context.filesDir, THEMES_DIR_NAME).apply { mkdirs() }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Panggil sekali saat aplikasi mulai (atau di AuraTheme).
     * Otomatis fallback ke Default jika tema sebelumnya terhapus/rusak.
     */
    fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        refreshInstalledThemes(appContext)
        val savedId = prefs(appContext).getString(KEY_ACTIVE_THEME_ID, AuraThemePack.DEFAULT_THEME_ID)
            ?: AuraThemePack.DEFAULT_THEME_ID

        _activePack.value = if (savedId == AuraThemePack.DEFAULT_THEME_ID) {
            AuraThemePack.Default
        } else {
            loadThemeById(appContext, savedId) ?: run {
                prefs(appContext).edit().putString(KEY_ACTIVE_THEME_ID, AuraThemePack.DEFAULT_THEME_ID).apply()
                AuraThemePack.Default
            }
        }
        initialized = true
    }

    fun refreshInstalledThemes(context: Context): List<InstalledThemeMeta> {
        val root = themesRootDir(context)
        val list = root.listFiles()
            ?.filter { it.isDirectory && File(it, MANIFEST_FILE).exists() }
            ?.mapNotNull { dir ->
                runCatching {
                    val json = JSONObject(File(dir, MANIFEST_FILE).readText(Charsets.UTF_8))
                    val id = sanitizeId(json.optString("id", dir.name))
                    val previewPath = json.optJSONObject("assets")?.optString("preview")
                        ?.takeIf { it.isNotBlank() }
                        ?: "preview.webp"
                    val preview = resolveSafeFile(dir, previewPath)?.takeIf { it.exists() }
                    InstalledThemeMeta(
                        id = id,
                        name = json.optString("name", id),
                        author = json.optString("author", "Unknown"),
                        version = json.optInt("version", 1),
                        dir = dir,
                        previewFile = preview
                    )
                }.getOrNull()
            }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

        _installedThemes.value = list
        return list
    }

    /**
     * Mengimpor file .auratheme (ZIP) dari Uri File Picker Android.
     * Jika valid, tema langsung tersimpan dan bisa langsung diaktifkan.
     */
    suspend fun importTheme(
        context: Context,
        uri: Uri,
        activateImmediately: Boolean = true
    ): Result<AuraThemePack> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val root = themesRootDir(appContext)
            val tempDir = File(root, "_tmp_import_${System.currentTimeMillis()}").apply { mkdirs() }

            try {
                // 1. Ekstrak ZIP dengan proteksi Zip Slip & batas ukuran total
                var totalExtracted = 0L
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(context.getString(R.string.theme_err_cannot_open))

                input.use { stream ->
                    ZipInputStream(BufferedInputStream(stream)).use { zis ->
                        val buffer = ByteArray(8192)
                        var entry = zis.nextEntry
                        while (entry != null) {
                            val name = entry.name.replace('\\', '/')
                            if (!name.startsWith("__MACOSX/") && !name.contains("..")) {
                                val outFile = resolveSafeFile(tempDir, name)
                                    ?: throw SecurityException(
                                        context.getString(R.string.theme_err_unsafe_path, name)
                                    )
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        var count = zis.read(buffer)
                                        while (count != -1) {
                                            totalExtracted += count
                                            if (totalExtracted > MAX_THEME_SIZE_BYTES) {
                                                throw IllegalStateException(
                                                    context.getString(R.string.theme_err_too_large)
                                                )
                                            }
                                            fos.write(buffer, 0, count)
                                            count = zis.read(buffer)
                                        }
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }

                // 2. Cari theme.json (di root atau di dalam 1 subfolder pembungkus)
                val themeRoot = findThemeRoot(tempDir)
                    ?: throw IllegalArgumentException(
                        context.getString(R.string.theme_err_manifest_missing)
                    )

                val manifestFile = File(themeRoot, MANIFEST_FILE)
                val json = JSONObject(manifestFile.readText(Charsets.UTF_8))
                val themeId = sanitizeId(json.optString("id"))
                require(themeId.isNotBlank() && themeId != AuraThemePack.DEFAULT_THEME_ID) {
                    context.getString(R.string.theme_err_invalid_id)
                }

                // 3. Pindahkan ke folder permanen filesDir/themes/<id>/
                val targetDir = File(root, themeId)
                if (targetDir.exists()) {
                    targetDir.deleteRecursively()
                }
                themeRoot.copyRecursively(targetDir, overwrite = true)

                // 4. Parse & validasi hasil akhir
                val pack = parseThemeDir(targetDir)
                    ?: throw IllegalStateException(context.getString(R.string.theme_err_load_failed))

                refreshInstalledThemes(appContext)
                if (activateImmediately) {
                    applyTheme(appContext, pack.id)
                }
                pack
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    fun applyTheme(context: Context, themeId: String): Boolean {
        val appContext = context.applicationContext
        if (themeId == AuraThemePack.DEFAULT_THEME_ID) {
            resetToDefault(appContext)
            return true
        }
        val pack = loadThemeById(appContext, themeId) ?: return false
        prefs(appContext).edit().putString(KEY_ACTIVE_THEME_ID, pack.id).apply()
        _activePack.value = pack
        return true
    }

    fun resetToDefault(context: Context) {
        val appContext = context.applicationContext
        prefs(appContext).edit().putString(KEY_ACTIVE_THEME_ID, AuraThemePack.DEFAULT_THEME_ID).apply()
        _activePack.value = AuraThemePack.Default
    }

    fun deleteTheme(context: Context, themeId: String): Boolean {
        val appContext = context.applicationContext
        val safeId = sanitizeId(themeId)
        if (safeId.isBlank() || safeId == AuraThemePack.DEFAULT_THEME_ID) return false

        val dir = File(themesRootDir(appContext), safeId)
        val deleted = if (dir.exists()) dir.deleteRecursively() else false

        if (_activePack.value.id == safeId) {
            resetToDefault(appContext)
        }
        refreshInstalledThemes(appContext)
        return deleted
    }

    private fun loadThemeById(context: Context, themeId: String): AuraThemePack? {
        val dir = File(themesRootDir(context), sanitizeId(themeId))
        if (!dir.exists() || !dir.isDirectory) return null
        return parseThemeDir(dir)
    }

    private fun parseThemeDir(dir: File): AuraThemePack? = runCatching {
        val manifestFile = File(dir, MANIFEST_FILE)
        if (!manifestFile.exists()) return@runCatching null

        val json = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val id = sanitizeId(json.optString("id", dir.name))
        val name = json.optString("name", id)
        val author = json.optString("author", "Unknown")
        val version = json.optInt("version", 1)

        val defaultColors = AuraThemeColors()
        val colorsJson = json.optJSONObject("colors")
        val colors = AuraThemeColors(
            background = parseColor(colorsJson?.optString("background"), defaultColors.background),
            surface = parseColor(colorsJson?.optString("surface"), defaultColors.surface),
            surfaceAlpha = colorsJson?.optDouble("surfaceAlpha", defaultColors.surfaceAlpha.toDouble())
                ?.toFloat()?.coerceIn(0.15f, 1f) ?: defaultColors.surfaceAlpha,
            primary = parseColor(colorsJson?.optString("primary"), defaultColors.primary),
            secondary = parseColor(colorsJson?.optString("secondary"), defaultColors.secondary),
            accentGold = parseColor(colorsJson?.optString("accentGold"), defaultColors.accentGold),
            onBackground = parseColor(colorsJson?.optString("onBackground"), defaultColors.onBackground),
            muted = parseColor(colorsJson?.optString("muted"), defaultColors.muted),
            border = parseColor(colorsJson?.optString("border"), defaultColors.border),
            progressStart = parseColor(colorsJson?.optString("progressStart"), defaultColors.primary),
            progressEnd = parseColor(colorsJson?.optString("progressEnd"), defaultColors.secondary)
        )

        val defaultShapes = AuraThemeShapes()
        val shapesJson = json.optJSONObject("shapes")
        val shapes = AuraThemeShapes(
            cardRadiusDp = shapesJson?.optDouble("cardRadiusDp", defaultShapes.cardRadiusDp.toDouble())
                ?.toFloat()?.coerceIn(0f, 40f) ?: defaultShapes.cardRadiusDp,
            buttonRadiusDp = shapesJson?.optDouble("buttonRadiusDp", defaultShapes.buttonRadiusDp.toDouble())
                ?.toFloat()?.coerceIn(0f, 48f) ?: defaultShapes.buttonRadiusDp,
            dockRadiusDp = shapesJson?.optDouble("dockRadiusDp", defaultShapes.dockRadiusDp.toDouble())
                ?.toFloat()?.coerceIn(0f, 48f) ?: defaultShapes.dockRadiusDp,
            borderWidthDp = shapesJson?.optDouble("borderWidthDp", defaultShapes.borderWidthDp.toDouble())
                ?.toFloat()?.coerceIn(0f, 4f) ?: defaultShapes.borderWidthDp,
            useGlassmorphism = shapesJson?.optBoolean("useGlassmorphism", false) ?: false,
            playButtonStyle = parseEnum(shapesJson?.optString("playButtonStyle"), PlayButtonStyle.DEFAULT),
            progressStyle = parseEnum(shapesJson?.optString("progressStyle"), ProgressBarStyle.DEFAULT),
            navBarStyle = parseEnum(shapesJson?.optString("navBarStyle"), NavBarStyle.DEFAULT)
        )

        val assetsJson = json.optJSONObject("assets")
        val assets = AuraThemeAssets(
            backgroundFile = assetsJson?.optString("background")?.let { resolveSafeFile(dir, it) }
                ?.takeIf { it.exists() },
            playOrbBgFile = assetsJson?.optString("playOrbBg")?.let { resolveSafeFile(dir, it) }
                ?.takeIf { it.exists() },
            previewFile = (assetsJson?.optString("preview")?.takeIf { it.isNotBlank() } ?: "preview.webp")
                .let { resolveSafeFile(dir, it) }?.takeIf { it.exists() }
        )

        val fontsJson = json.optJSONObject("fonts")
        val fonts = AuraThemeFonts(
            brand = loadFont(dir, fontsJson?.optString("brand")),
            display = loadFont(dir, fontsJson?.optString("display")),
            about = loadFont(dir, fontsJson?.optString("about")),
            body = loadFont(dir, fontsJson?.optString("body")),
            mono = loadFont(dir, fontsJson?.optString("mono"))
        )

        val iconsMap = mutableMapOf<String, File>()
        val iconsJson = json.optJSONObject("icons")
        if (iconsJson != null) {
            val keys = iconsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val path = iconsJson.optString(key)
                val file = resolveSafeFile(dir, path)
                if (file != null && file.exists() && file.isFile) {
                    iconsMap[key] = file
                }
            }
        }

        AuraThemePack(
            id = id,
            name = name,
            author = author,
            version = version,
            isExternal = true,
            colors = colors,
            shapes = shapes,
            assets = assets,
            fonts = fonts,
            icons = iconsMap,
            installDir = dir
        )
    }.getOrNull()

    private fun findThemeRoot(tempDir: File): File? {
        if (File(tempDir, MANIFEST_FILE).exists()) return tempDir
        val subDirs = tempDir.listFiles()?.filter { it.isDirectory } ?: return null
        return subDirs.firstOrNull { File(it, MANIFEST_FILE).exists() }
    }

    private fun resolveSafeFile(baseDir: File, relativePath: String): File? {
        if (relativePath.isBlank()) return null
        return runCatching {
            val baseCanonical = baseDir.canonicalFile
            val target = File(baseCanonical, relativePath).canonicalFile
            if (target.path.startsWith(baseCanonical.path + File.separator) || target == baseCanonical) {
                target
            } else {
                null
            }
        }.getOrNull()
    }

    private fun loadFont(dir: File, relativePath: String?): FontFamily? {
        if (relativePath.isNullOrBlank()) return null
        val file = resolveSafeFile(dir, relativePath) ?: return null
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            FontFamily(Typeface.createFromFile(file))
        }.getOrNull()
    }

    private fun parseColor(hex: String?, fallback: Color): Color {
        if (hex.isNullOrBlank()) return fallback
        return runCatching {
            Color(android.graphics.Color.parseColor(hex.trim()))
        }.getOrDefault(fallback)
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw.trim().uppercase()) }.getOrDefault(fallback)
    }

    private fun sanitizeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_").trim('_')
}
