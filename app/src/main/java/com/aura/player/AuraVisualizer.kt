package com.aura.player

import android.Manifest
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.compose.AsyncImage
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object VisualizerCatalog {
    val styleResIds = listOf(
        R.string.vis_style_spectrum,
        R.string.vis_style_mirror,
        R.string.vis_style_halo,
        R.string.vis_style_nebula,
        R.string.vis_style_silk,
        R.string.vis_style_off
    )

    val placementResIds = listOf(
        R.string.vis_place_both,
        R.string.vis_place_album,
        R.string.vis_place_seekbar,
        R.string.vis_place_hide
    )

    data class ThemePalette(
        val name: String,
        val primary: Color,
        val secondary: Color,
        val glow: Color
    )

    val themes = listOf(
        ThemePalette("Emerald Aura", Color(0xFF1DB954), Color(0xFF00E5FF), Color(0xFF69F0AE)),
        ThemePalette("Neon Cyberpunk", Color(0xFFFF007F), Color(0xFF00F0FF), Color(0xFFBD00FF)),
        ThemePalette("Gold Luxury", Color(0xFFFFD700), Color(0xFFFF8C00), Color(0xFFFFF59D)),
        ThemePalette("Sunset Fire", Color(0xFFFF3D00), Color(0xFFFFAB00), Color(0xFFFF6E40)),
        ThemePalette("Ice Cyan", Color(0xFF00B0FF), Color(0xFF80D8FF), Color(0xFFE1F5FE)),
        ThemePalette("Royal Violet", Color(0xFF9C27B0), Color(0xFFE040FB), Color(0xFF7C4DFF))
    )

    fun getPalette(themeIndex: Int): ThemePalette {
        return themes.getOrElse(themeIndex) { themes[0] }
    }
}

@Composable
fun rememberAudioVisualizerState(
    controller: MediaController?,
    isPlaying: Boolean,
    sensitivity: Float,
    barCount: Int = 48
): State<FloatArray> {
    val context = LocalContext.current
    val magnitudesState = remember(barCount) { mutableStateOf(FloatArray(barCount) { 0.04f }) }
    var audioSessionId by remember { mutableIntStateOf(0) }
    var realFftBars by remember { mutableStateOf<FloatArray?>(null) }

    // Ambil audioSessionId dari PlaybackService secara aman
    LaunchedEffect(controller, isPlaying) {
        if (controller != null) {
            try {
                val future = controller.sendCustomCommand(
                    SessionCommand("GET_AUDIO_SESSION_ID", Bundle.EMPTY),
                    Bundle.EMPTY
                )
                future.addListener({
                    runCatching {
                        val res = future.get()
                        val sid = res.extras.getInt("session_id", 0)
                        if (sid != 0) audioSessionId = sid
                    }
                }, MoreExecutors.directExecutor())
            } catch (_: Exception) {
            }
        }
    }

    // Pasang Android Visualizer API jika izin RECORD_AUDIO tersedia
    DisposableEffect(audioSessionId, isPlaying, barCount) {
        var visualizer: Visualizer? = null
        val hasRecordPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (isPlaying && audioSessionId != 0 && hasRecordPermission) {
            try {
                visualizer = Visualizer(audioSessionId).apply {
                    captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                    setDataCaptureListener(
                        object : Visualizer.OnDataCaptureListener {
                            override fun onWaveFormDataCapture(
                                vis: Visualizer?,
                                waveform: ByteArray?,
                                samplingRate: Int
                            ) {
                            }

                            override fun onFftDataCapture(
                                vis: Visualizer?,
                                fft: ByteArray?,
                                samplingRate: Int
                            ) {
                                if (fft == null || fft.size < 4) return
                                val usableBins = (fft.size / 2).coerceAtMost(barCount * 2)
                                val out = FloatArray(barCount)
                                for (i in 0 until barCount) {
                                    val binIdx = ((i.toFloat() / barCount) * (usableBins - 1))
                                        .toInt()
                                        .coerceIn(1, (fft.size / 2) - 1)
                                    val re = fft[binIdx * 2].toFloat()
                                    val im = fft[binIdx * 2 + 1].toFloat()
                                    val mag = hypot(re, im) / 90f
                                    // Beri sedikit penguatan pada frekuensi menengah-tinggi agar seimbang
                                    val tilt = 1f + (i.toFloat() / barCount) * 0.65f
                                    out[i] = (mag * tilt).coerceIn(0.03f, 1.2f)
                                }
                                realFftBars = out
                            }
                        },
                        Visualizer.getMaxCaptureRate() / 2,
                        false,
                        true
                    )
                    enabled = true
                }
            } catch (_: Exception) {
                visualizer = null
                realFftBars = null
            }
        } else {
            realFftBars = null
        }

        onDispose {
            runCatching {
                visualizer?.enabled = false
                visualizer?.release()
            }
            realFftBars = null
        }
    }

    // Loop animasi 60fps: menghaluskan transisi (attack/decay) & fallback ritmis saat FFT tidak tersedia
    LaunchedEffect(isPlaying, sensitivity, barCount) {
        val current = FloatArray(barCount) { 0.03f }
        var phase = 0f

        while (true) {
            val fftSnapshot = realFftBars
            if (!isPlaying) {
                var allSettled = true
                for (i in 0 until barCount) {
                    current[i] = (current[i] * 0.82f).coerceAtLeast(0.02f)
                    if (current[i] > 0.025f) allSettled = false
                }
                magnitudesState.value = current.copyOf()
                if (allSettled) {
                    delay(120L)
                    continue
                }
            } else if (fftSnapshot != null && fftSnapshot.size == barCount) {
                for (i in 0 until barCount) {
                    val target = (fftSnapshot[i] * sensitivity).coerceIn(0.04f, 1.0f)
                    current[i] = if (target > current[i]) {
                        current[i] + (target - current[i]) * 0.55f
                    } else {
                        current[i] + (target - current[i]) * 0.22f
                    }
                }
                magnitudesState.value = current.copyOf()
            } else {
                // Fallback ritmis multi-harmonik super mulus saat izin audio tidak aktif
                phase += 0.14f
                val beatPulse = (sin(phase * 1.6f) * 0.5f + 0.5f)
                for (i in 0 until barCount) {
                    val norm = i.toFloat() / barCount
                    val wave1 = sin(phase + i * 0.35f) * 0.5f + 0.5f
                    val wave2 = cos(phase * 1.45f - i * 0.22f) * 0.5f + 0.5f
                    val bassBoost = if (norm < 0.25f) beatPulse * 0.45f else 0.15f
                    val raw = ((wave1 * 0.45f + wave2 * 0.35f + bassBoost) * sensitivity)
                        .coerceIn(0.06f, 1.0f)
                    current[i] = current[i] + (raw - current[i]) * 0.32f
                }
                magnitudesState.value = current.copyOf()
            }
            delay(24L)
        }
    }

    return magnitudesState
}

@Composable
fun AuraVisualizerCanvas(
    magnitudes: FloatArray,
    style: Int,
    themeIndex: Int,
    intensity: Float,
    modifier: Modifier = Modifier,
    isOverlay: Boolean = false
) {
    if (style == 5 || magnitudes.isEmpty()) return

    val palette = VisualizerCatalog.getPalette(themeIndex)
    val peakHold = remember(magnitudes.size) { FloatArray(magnitudes.size) { 0f } }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val alphaMain = intensity.coerceIn(0.15f, 1.0f)
        val count = magnitudes.size

        if (isOverlay) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.35f * alphaMain),
                        Color.Black.copy(alpha = 0.72f * alphaMain)
                    )
                )
            )
        }

        when (style) {
            // 0: Spectrum Bars + Peak Hold
            0 -> {
                val gap = (w / count) * 0.26f
                val barWidth = ((w - gap * (count - 1)) / count).coerceAtLeast(2f)
                val maxBarHeight = if (isOverlay) h * 0.55f else h * 0.85f

                for (i in 0 until count) {
                    val mag = magnitudes[i].coerceIn(0.03f, 1.0f)
                    if (mag > peakHold[i]) {
                        peakHold[i] = mag
                    } else {
                        peakHold[i] = (peakHold[i] - 0.015f).coerceAtLeast(mag)
                    }

                    val barH = mag * maxBarHeight
                    val left = i * (barWidth + gap)
                    val top = h - barH

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                palette.glow.copy(alpha = alphaMain),
                                palette.primary.copy(alpha = alphaMain),
                                palette.secondary.copy(alpha = alphaMain * 0.75f)
                            ),
                            startY = top,
                            endY = h
                        ),
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )

                    // Garis puncak jatuh (Peak Hold)
                    val peakY = (h - peakHold[i] * maxBarHeight - 4.dp.toPx()).coerceAtLeast(0f)
                    drawRoundRect(
                        color = palette.glow.copy(alpha = (alphaMain * 0.95f).coerceIn(0f, 1f)),
                        topLeft = Offset(left, peakY),
                        size = Size(barWidth, 2.5.dp.toPx()),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }

            // 1: Mirror Wave (Simetris Atas-Bawah)
            1 -> {
                val centerY = if (isOverlay) h * 0.68f else h * 0.5f
                val maxAmp = if (isOverlay) h * 0.28f else h * 0.44f
                val gap = (w / count) * 0.28f
                val barWidth = ((w - gap * (count - 1)) / count).coerceAtLeast(2f)

                for (i in 0 until count) {
                    val mag = magnitudes[i].coerceIn(0.04f, 1.0f)
                    val amp = mag * maxAmp
                    val left = i * (barWidth + gap)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                palette.secondary.copy(alpha = alphaMain * 0.85f),
                                palette.primary.copy(alpha = alphaMain),
                                palette.secondary.copy(alpha = alphaMain * 0.85f)
                            ),
                            startY = centerY - amp,
                            endY = centerY + amp
                        ),
                        topLeft = Offset(left, centerY - amp),
                        size = Size(barWidth, amp * 2f),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            // 2: Circular Halo (Lingkaran Energi Radial)
            2 -> {
                val center = Offset(w / 2f, h / 2f)
                val baseRadius = (minOf(w, h) * 0.24f)
                val maxRay = (minOf(w, h) * 0.21f)

                // Cincin bercahaya dalam
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.primary.copy(alpha = 0.25f * alphaMain),
                            Color.Transparent
                        ),
                        center = center,
                        radius = baseRadius + maxRay
                    ),
                    radius = baseRadius + maxRay,
                    center = center
                )

                drawCircle(
                    color = palette.primary.copy(alpha = 0.65f * alphaMain),
                    radius = baseRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                for (i in 0 until count) {
                    val angle = (i.toFloat() / count) * 2f * PI.toFloat() - (PI.toFloat() / 2f)
                    val mag = magnitudes[i].coerceIn(0.05f, 1.0f)
                    val rayLen = mag * maxRay

                    val startX = center.x + cos(angle) * (baseRadius + 3.dp.toPx())
                    val startY = center.y + sin(angle) * (baseRadius + 3.dp.toPx())
                    val endX = center.x + cos(angle) * (baseRadius + 3.dp.toPx() + rayLen)
                    val endY = center.y + sin(angle) * (baseRadius + 3.dp.toPx() + rayLen)

                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                palette.primary.copy(alpha = alphaMain),
                                palette.glow.copy(alpha = alphaMain)
                            ),
                            start = Offset(startX, startY),
                            end = Offset(endX, endY)
                        ),
                        start = Offset(startX, startY),
                        end = Offset(endX, endY),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 3: Nebula Particles (Partikel Cahaya Dinamis)
            3 -> {
                val bassEnergy = magnitudes.take(8).average().toFloat().coerceIn(0.05f, 1.0f)
                val center = Offset(w / 2f, h / 2f)

                // Aura pusat berdenyut mengikuti bass
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.primary.copy(alpha = (0.45f * bassEnergy * alphaMain).coerceIn(0f, 1f)),
                            palette.secondary.copy(alpha = (0.18f * bassEnergy * alphaMain).coerceIn(0f, 1f)),
                            Color.Transparent
                        ),
                        center = center,
                        radius = minOf(w, h) * (0.25f + bassEnergy * 0.25f)
                    ),
                    radius = minOf(w, h) * 0.5f,
                    center = center
                )

                for (i in 0 until count) {
                    val mag = magnitudes[i].coerceIn(0.04f, 1.0f)
                    val normX = ((i * 37) % 100) / 100f
                    val normY = ((i * 53 + (mag * 30).toInt()) % 100) / 100f
                    val px = w * (0.08f + normX * 0.84f)
                    val py = h * (0.12f + (1f - normY * 0.78f - mag * 0.14f).coerceIn(0.05f, 0.95f))
                    val radius = (2.5.dp.toPx() + mag * 7.dp.toPx())

                    drawCircle(
                        color = (if (i % 2 == 0) palette.primary else palette.secondary)
                            .copy(alpha = (mag * alphaMain).coerceIn(0.15f, 0.95f)),
                        radius = radius,
                        center = Offset(px, py)
                    )
                }
            }

            // 4: Silk Oscilloscope (Gelombang Sutra Berlapis Tiga)
            4 -> {
                val baseY = if (isOverlay) h * 0.74f else h * 0.52f
                val maxAmp = if (isOverlay) h * 0.22f else h * 0.36f

                for (layer in 0 until 3) {
                    val path = Path()
                    val layerAlpha = alphaMain * (1f - layer * 0.25f)
                    val layerScale = 1f - layer * 0.22f
                    val stepX = w / (count - 1).coerceAtLeast(1)

                    for (i in 0 until count) {
                        val mag = magnitudes[i].coerceIn(0.02f, 1.0f)
                        val sign = if ((i + layer) % 2 == 0) -1f else 1f
                        val y = baseY + sign * mag * maxAmp * layerScale
                        val x = i * stepX
                        if (i == 0) {
                            path.moveTo(x, y)
                        } else {
                            val prevX = (i - 1) * stepX
                            val midX = (prevX + x) / 2f
                            path.quadraticTo(prevX, baseY, midX, y)
                        }
                    }

                    val strokeColor = when (layer) {
                        0 -> palette.primary.copy(alpha = layerAlpha)
                        1 -> palette.secondary.copy(alpha = layerAlpha)
                        else -> palette.glow.copy(alpha = layerAlpha)
                    }

                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(width = (3.dp.toPx() - layer * 0.6.dp.toPx()), cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

@Composable
fun PowerampWaveformSeekbar(
    progress: Float,
    magnitudes: FloatArray,
    themeIndex: Int,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = VisualizerCatalog.getPalette(themeIndex)
    val clampedProgress = progress.coerceIn(0f, 1f)
    val unplayedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.22f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek(fraction)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val fraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onSeek(fraction)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerY = h / 2f
            val count = magnitudes.size.coerceAtLeast(32)
            val gap = 2.dp.toPx()
            val barWidth = ((w - gap * (count - 1)) / count).coerceAtLeast(2f)

            for (i in 0 until count) {
                val barFraction = i.toFloat() / count.toFloat()
                val baseWave = (sin(i * 0.55f) * 0.25f + 0.38f).coerceIn(0.18f, 0.65f)
                val liveBoost = if (i < magnitudes.size) magnitudes[i] * 0.55f else 0f
                val totalHeight = ((baseWave + liveBoost) * h).coerceIn(4.dp.toPx(), h * 0.92f)

                val isPlayed = barFraction <= clampedProgress
                val left = i * (barWidth + gap)

                drawRoundRect(
                    color = if (isPlayed) palette.primary else unplayedColor,
                    topLeft = Offset(left, centerY - totalHeight / 2f),
                    size = Size(barWidth, totalHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }

            // Jarum penunjuk posisi saat ini (Scrubber Thumb)
            val thumbX = (clampedProgress * w).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
            drawCircle(
                color = palette.glow,
                radius = 5.5.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
        }
    }
}

@Composable
fun FullscreenVisualizerStage(
    title: String,
    artist: String,
    artworkUri: Uri?,
    isPlaying: Boolean,
    magnitudes: FloatArray,
    visStyle: Int,
    visTheme: Int,
    visSensitivity: Float,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit
) {
    val palette = VisualizerCatalog.getPalette(visTheme)
    val effectiveStyle = if (visStyle == 5) 0 else visStyle
    val styleResId = VisualizerCatalog.styleResIds.getOrElse(effectiveStyle) { R.string.vis_stage_fallback }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF090B10),
                        Color(0xFF0E131D),
                        Color(0xFF06070A)
                    )
                )
            )
    ) {
        // Visualizer raksasa di latar belakang
        AuraVisualizerCanvas(
            magnitudes = magnitudes,
            style = effectiveStyle,
            themeIndex = visTheme,
            intensity = 0.95f,
            isOverlay = false,
            modifier = Modifier.fillMaxSize()
        )

        // Header atas
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.CloseFullscreen, stringResource(R.string.vis_stage_close), tint = Color.White)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.vis_stage_title),
                    color = palette.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = stringResource(styleResId),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp
                )
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
            ) {
                Icon(Icons.Default.Tune, stringResource(R.string.vis_stage_settings), tint = palette.primary)
            }
        }

        // Info lagu & kontrol di bagian bawah
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                    )
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AsyncImage(
                model = artworkUri,
                contentDescription = stringResource(R.string.vis_album_cover_cd),
                placeholder = painterResource(id = R.drawable.default_cover),
                error = painterResource(id = R.drawable.default_cover),
                fallback = painterResource(id = R.drawable.default_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(2.dp, palette.primary, CircleShape)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                text = artist,
                color = Color.LightGray,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrev) {
                    Icon(Icons.Default.SkipPrevious, stringResource(R.string.player_cd_prev), tint = Color.White, modifier = Modifier.size(34.dp))
                }
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(palette.primary),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = onPlayPause) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.player_cd_play_pause),
                            tint = Color.Black,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Default.SkipNext, stringResource(R.string.player_cd_next), tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualizerSettingsSheet(
    currentStyle: Int,
    currentPlacement: Int,
    currentIntensity: Float,
    currentSensitivity: Float,
    currentTheme: Int,
    onUpdate: (style: Int, placement: Int, intensity: Float, sensitivity: Float, theme: Int) -> Unit,
    onOpenFullscreenStage: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val chipContainerColor = onSurfaceColor.copy(alpha = 0.08f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.14f)

    var style by remember { mutableIntStateOf(currentStyle) }
    var placement by remember { mutableIntStateOf(currentPlacement) }
    var intensity by remember { mutableFloatStateOf(currentIntensity) }
    var sensitivity by remember { mutableFloatStateOf(currentSensitivity) }
    var theme by remember { mutableIntStateOf(currentTheme) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.vis_settings_title),
                    color = onSurfaceColor,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenFullscreenStage()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Icon(Icons.Default.Fullscreen, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.vis_fullscreen), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 1. Model / Jenis Visualizer
            Text(stringResource(R.string.vis_style_title), color = onSurfaceColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VisualizerCatalog.styleResIds.forEachIndexed { idx, resId ->
                    FilterChip(
                        selected = style == idx,
                        onClick = {
                            style = idx
                            onUpdate(style, placement, intensity, sensitivity, theme)
                        },
                        label = {
                            Text(
                                text = stringResource(resId),
                                color = if (style == idx) onPrimaryColor else onSurfaceColor,
                                fontSize = 12.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = primaryColor,
                            containerColor = chipContainerColor
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 2. Penempatan Tampilan
            Text(stringResource(R.string.vis_placement_title), color = onSurfaceColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VisualizerCatalog.placementResIds.forEachIndexed { idx, resId ->
                    FilterChip(
                        selected = placement == idx,
                        onClick = {
                            placement = idx
                            onUpdate(style, placement, intensity, sensitivity, theme)
                        },
                        label = {
                            Text(
                                text = stringResource(resId),
                                color = if (placement == idx) onPrimaryColor else onSurfaceColor,
                                fontSize = 12.sp
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = primaryColor,
                            containerColor = chipContainerColor
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 3. Tema Warna Visualizer
            Text(stringResource(R.string.vis_theme_title), color = onSurfaceColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VisualizerCatalog.themes.forEachIndexed { idx, palette ->
                    val isSelected = theme == idx
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isSelected) palette.primary.copy(alpha = 0.25f) else chipContainerColor)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) palette.primary else borderSubtle,
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clickable {
                                theme = idx
                                onUpdate(style, placement, intensity, sensitivity, theme)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(palette.primary)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = palette.name,
                            color = onSurfaceColor,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 4. Intensitas Overlay (Opasitas)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.vis_intensity), color = onSurfaceColor, fontSize = 13.sp)
                Text("${(intensity * 100).toInt()}%", color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Slider(
                value = intensity,
                onValueChange = {
                    intensity = it
                    onUpdate(style, placement, intensity, sensitivity, theme)
                },
                valueRange = 0.15f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor
                )
            )

            // 5. Sensitivitas Pantulan Frekuensi
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.vis_sensitivity), color = onSurfaceColor, fontSize = 13.sp)
                Text("${String.format("%.1f", sensitivity)}x", color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Slider(
                value = sensitivity,
                onValueChange = {
                    sensitivity = it
                    onUpdate(style, placement, intensity, sensitivity, theme)
                },
                valueRange = 0.5f..2.5f,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor
                )
            )

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}
