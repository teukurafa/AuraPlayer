package com.aura.player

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
 * Ikon modular dengan fallback otomatis:
 * Jika file ikon kustom (key) tersedia di paket tema, tampilkan file tersebut.
 * Jika tidak tersedia, otomatis pakai ImageVector bawaan (Icons.Default.*).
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
        Image(
            painter = rememberAsyncImagePainter(model = customFile),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Fit,
            colorFilter = if (preserveOriginalColors) null else ColorFilter.tint(tint)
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
