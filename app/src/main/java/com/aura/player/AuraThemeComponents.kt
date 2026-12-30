package com.aura.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import java.io.File
import kotlin.math.abs

/**
 * Mendeteksi otomatis jenis file ikon:
 * - true  -> siluet monokrom berlatar transparan (aman diberi ColorFilter.tint).
 * - false -> gambar solid atau berwarna/3D (tampilkan warna asli tanpa tint).
 */
private fun shouldTintIconFile(file: File): Boolean {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching true

        var sample = 1
        while (bounds.outWidth / sample > 64 || bounds.outHeight / sample > 64) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: return@runCatching true

        val grid = 32
        val scaled = Bitmap.createScaledBitmap(decoded, grid, grid, false)
        if (scaled !== decoded) decoded.recycle()

        var transparentPixels = 0
        var opaquePixels = 0
        var colorfulPixels = 0
        val totalPixels = grid * grid
        val hsv = FloatArray(3)
        var minLuma = 255f
        var maxLuma = 0f

        for (y in 0 until grid) {
            for (x in 0 until grid) {
                val pixel = scaled.getPixel(x, y)
                val alpha = AndroidColor.alpha(pixel)

                if (alpha < 128) {
                    transparentPixels++
                    continue
                }

                opaquePixels++
                val r = AndroidColor.red(pixel)
                val g = AndroidColor.green(pixel)
                val b = AndroidColor.blue(pixel)

                AndroidColor.RGBToHSV(r, g, b, hsv)
                if (hsv[1] > 0.28f) {
                    colorfulPixels++
                }

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                if (luma < minLuma) minLuma = luma
                if (luma > maxLuma) maxLuma = luma
            }
        }

        scaled.recycle()

        // Tidak ada latar transparan -> gambar solid (jangan di-tint)
        if (transparentPixels < totalPixels * 0.08f) return@runCatching false

        // Banyak piksel berwarna -> ikon full-color / neon / 3D (jangan di-tint)
        if (opaquePixels > 0 && colorfulPixels > opaquePixels * 0.15f) return@runCatching false

        // Kontras terang-gelap lebar (mis. ikon 3D hitam-putih) -> jangan di-tint
        if (abs(maxLuma - minLuma) > 120f) return@runCatching false

        // Selain itu -> siluet transparan (tetap di-tint mengikuti tema)
        true
    }.getOrDefault(true)
}

/**
 * Latar belakang dinamis:
 * - Jika tema eksternal punya background.webp -> tampilkan penuh + lapisan gelap (scrim) agar teks tajam.
 * - Jika tidak ada -> fallback ke warna background bawaan/tema.
 */
@Composable
fun AuraThemedBackground(
    modifier: Modifier = Modifier,
    scrimAlpha: Float = 0.38f,
    content: @Composable BoxScope.() -> Unit
) {
    val pack = LocalAuraThemePack.current
    val bgFile = pack.assets.backgroundFile?.takeIf { it.exists() && it.isFile }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(pack.colors.background)
    ) {
        if (bgFile != null) {
            Image(
                painter = rememberAsyncImagePainter(model = bgFile),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (scrimAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    pack.colors.background.copy(alpha = scrimAlpha * 0.7f),
                                    pack.colors.background.copy(alpha = scrimAlpha),
                                    pack.colors.background.copy(alpha = (scrimAlpha + 0.25f).coerceAtMost(0.9f))
                                )
                            )
                        )
                )
            }
        }
        content()
    }
}

/**
 * Ikon modular dengan fallback otomatis dan deteksi mode gambar:
 * - Jika ikon transparan siluet -> otomatis diberi ColorFilter.tint(tint).
 * - Jika ikon solid/berwarna (atau preserveOriginalColors = true) -> tampilkan warna asli.
 * - Jika file tidak tersedia -> otomatis pakai ImageVector bawaan (Icons.Default.*).
 */
@Composable
fun AuraThemeIcon(
    key: String,
    fallback: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalAuraThemePack.current.colors.onBackground,
    preserveOriginalColors: Boolean = false
) {
    val pack = LocalAuraThemePack.current
    val customFile = pack.iconFile(key)

    if (customFile != null) {
        val useTint = remember(customFile.absolutePath, customFile.lastModified(), preserveOriginalColors) {
            if (preserveOriginalColors) false else shouldTintIconFile(customFile)
        }
        Image(
            painter = rememberAsyncImagePainter(model = customFile),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Fit,
            colorFilter = if (useTint) ColorFilter.tint(tint) else null
        )
    } else {
        Icon(
            imageVector = fallback,
            contentDescription = contentDescription,
            modifier = modifier,
            tint = tint
        )
    }
}

/**
 * Menghasilkan Shape kartu sesuai tema aktif.
 */
@Composable
fun auraCardShape(radiusOverrideDp: Float? = null): Shape {
    val pack = LocalAuraThemePack.current
    val radius = (radiusOverrideDp ?: pack.shapes.cardRadiusDp).dp
    return RoundedCornerShape(radius)
}

/**
 * Wadah kaca (Glassmorphism) untuk bingkai Album Art, kartu Library, maupun Settings.
 */
@Composable
fun AuraGlassSurface(
    modifier: Modifier = Modifier,
    radiusDp: Float? = null,
    borderHighlight: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val pack = LocalAuraThemePack.current
    val shape = auraCardShape(radiusDp)
    val bgColor = pack.colors.surface.copy(alpha = pack.colors.surfaceAlpha)
    val borderWidth = pack.shapes.borderWidthDp.dp

    val borderStroke = if (borderHighlight) {
        BorderStroke(
            width = borderWidth,
            brush = Brush.linearGradient(
                colors = listOf(
                    pack.colors.primary,
                    pack.colors.secondary,
                    pack.colors.accentGold
                )
            )
        )
    } else {
        BorderStroke(
            width = borderWidth,
            color = pack.colors.border.copy(alpha = if (pack.shapes.useGlassmorphism) 0.55f else 1f)
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .then(
                if (borderWidth > 0.dp) Modifier.border(borderStroke, shape) else Modifier
            ),
        content = content
    )
}

/**
 * Tombol Play/Pause utama yang otomatis mengikuti gaya tema:
 * - HOLOGRAPHIC_ORB: bola bercahaya + cincin (mendukung gambar play_orb_bg.webp dari ZIP)
 * - OUTLINED_SQUARE: tombol kotak bezel tegas
 * - DEFAULT: lingkaran solid warna primary
 */
@Composable
fun AuraPlayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val pack = LocalAuraThemePack.current
    val orbFile = pack.assets.playOrbBgFile?.takeIf { it.exists() && it.isFile }

    when (pack.shapes.playButtonStyle) {
        PlayButtonStyle.HOLOGRAPHIC_ORB -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .shadow(
                        elevation = 16.dp,
                        shape = CircleShape,
                        ambientColor = pack.colors.primary,
                        spotColor = pack.colors.secondary
                    )
                    .clip(CircleShape)
                    .clickable(onClick = onClick)
            ) {
                if (orbFile != null) {
                    Image(
                        painter = rememberAsyncImagePainter(model = orbFile),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        pack.colors.onBackground.copy(alpha = 0.25f),
                                        pack.colors.primary,
                                        pack.colors.background
                                    )
                                )
                            )
                            .border(
                                width = 2.dp,
                                brush = Brush.sweepGradient(
                                    colors = listOf(
                                        pack.colors.primary,
                                        pack.colors.secondary,
                                        pack.colors.accentGold,
                                        pack.colors.primary
                                    )
                                ),
                                shape = CircleShape
                            )
                    )
                }
                content()
            }
        }

        PlayButtonStyle.OUTLINED_SQUARE -> {
            val shape = RoundedCornerShape(pack.shapes.buttonRadiusDp.dp)
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(pack.colors.surface)
                    .border(
                        width = maxOf(pack.shapes.borderWidthDp, 1.5f).dp,
                        color = pack.colors.primary,
                        shape = shape
                    )
                    .clickable(onClick = onClick),
                content = content
            )
        }

        PlayButtonStyle.DEFAULT -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(pack.colors.primary)
                    .clickable(onClick = onClick),
                content = content
            )
        }
    }
}

/**
 * Container navigasi bawah bergaya Floating Glass Dock.
 */
@Composable
fun AuraDockContainer(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val pack = LocalAuraThemePack.current
    val isFloating = pack.shapes.navBarStyle == NavBarStyle.FLOATING_GLASS_DOCK
    val shape = RoundedCornerShape(if (isFloating) pack.shapes.dockRadiusDp.coerceAtLeast(24f).dp else 0.dp)

    Box(
        modifier = modifier
            .then(if (isFloating) Modifier.padding(horizontal = 12.dp, vertical = 8.dp) else Modifier)
            .clip(shape)
            .background(pack.colors.surface.copy(alpha = if (isFloating) pack.colors.surfaceAlpha else 1f))
            .then(
                if (isFloating) {
                    Modifier.border(
                        BorderStroke(
                            width = 1.dp,
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    pack.colors.secondary.copy(alpha = 0.45f),
                                    pack.colors.border.copy(alpha = 0.6f),
                                    pack.colors.primary.copy(alpha = 0.45f)
                                )
                            )
                        ),
                        shape = shape
                    )
                } else {
                    Modifier
                }
            ),
        content = content
    )
}
