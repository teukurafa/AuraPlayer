package com.aura.player

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln

private data class VoiceStylePreset(
    val label: String,
    val speed: Float,
    val pitch: Float,
    val reverbMix: Float,
    val reverbRoomSize: Float,
    val reverbDamping: Float,
    val echoDelayMs: Float
)

private val studioVoicePresets = listOf(
    VoiceStylePreset("Normal", 1.00f, 1.00f, 0.00f, 0.55f, 0.35f, 140f),
    VoiceStylePreset("Slowed + Reverb", 0.85f, 0.85f, 0.38f, 0.78f, 0.42f, 180f),
    VoiceStylePreset("Deep Slow", 0.78f, 0.82f, 0.48f, 0.88f, 0.50f, 220f),
    VoiceStylePreset("Chill Slowed", 0.92f, 0.92f, 0.20f, 0.58f, 0.36f, 130f),
    VoiceStylePreset("Nightcore", 1.22f, 1.18f, 0.08f, 0.35f, 0.30f, 90f),
    VoiceStylePreset("Chipmunk", 1.00f, 1.48f, 0.00f, 0.55f, 0.35f, 140f),
    VoiceStylePreset("Deep Voice", 1.00f, 0.74f, 0.00f, 0.55f, 0.35f, 140f)
)

private fun pitchToSemitones(pitch: Float): Float {
    val safe = pitch.coerceIn(0.5f, 2.0f)
    return (12.0 * (ln(safe.toDouble()) / ln(2.0))).toFloat()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DspControlSheet(
    controller: MediaController?,
    auraPrefs: AuraPrefs,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val bodyColor = onSurfaceColor.copy(alpha = 0.78f)
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)
    val borderSubtle = onSurfaceColor.copy(alpha = 0.14f)
    val trackInactive = onSurfaceColor.copy(alpha = 0.18f)
    val panelBg = surfaceVariantColor.copy(alpha = 0.45f)

    // 0 = 31-Band EQ, 1 = Studio Reverb & Echo, 2 = Bass & Stage, 3 = Pitch & Gaya
    var selectedTab by remember { mutableIntStateOf(0) }
    var dspEnabled by remember { mutableStateOf(true) }
    var activePreset by remember { mutableIntStateOf(0) }
    var eq31Bands by remember { mutableStateOf(List(31) { 0f }) }

    var preampDb by remember { mutableFloatStateOf(0f) }
    var subBassBoost by remember { mutableFloatStateOf(0f) }
    var stereoWidth by remember { mutableFloatStateOf(1.0f) }
    var stereoBalance by remember { mutableFloatStateOf(0f) }
    var limiterEnabled by remember { mutableStateOf(true) }

    var reverbMix by remember { mutableFloatStateOf(0f) }
    var reverbRoomSize by remember { mutableFloatStateOf(0.55f) }
    var reverbDamping by remember { mutableFloatStateOf(0.35f) }
    var echoDelayMs by remember { mutableFloatStateOf(140f) }

    // State Tempo (Speed) & Nada (Pitch)
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var playbackPitch by remember { mutableFloatStateOf(1.0f) }
    var linkSpeedAndPitch by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val snap = auraPrefs.getSnapshot()
        dspEnabled = snap.dspEnabled
        activePreset = snap.eqPreset
        eq31Bands = snap.eq31BandsDb
        preampDb = snap.preampDb
        subBassBoost = snap.subBassBoost
        stereoWidth = snap.stereoWidth
        stereoBalance = snap.stereoBalance
        limiterEnabled = snap.limiterEnabled
        reverbMix = snap.reverbMix
        reverbRoomSize = snap.reverbRoomSize
        reverbDamping = snap.reverbDamping
        echoDelayMs = snap.echoDelayMs
        playbackSpeed = snap.playbackSpeed.coerceIn(0.5f, 2.0f)
        playbackPitch = snap.playbackPitch.coerceIn(0.5f, 2.0f)
    }

    fun pushDspUpdate() {
        val args = Bundle().apply {
            putBoolean("dsp_enabled", dspEnabled)
            putFloat("preamp_db", preampDb)
            putFloat("sub_bass", subBassBoost)
            putFloat("stereo_width", stereoWidth)
            putFloat("stereo_balance", stereoBalance)
            putBoolean("limiter_enabled", limiterEnabled)
            putFloat("reverb_mix", reverbMix)
            putFloat("reverb_room", reverbRoomSize)
            putFloat("reverb_damp", reverbDamping)
            putFloat("echo_delay_ms", echoDelayMs)
        }
        controller?.sendCustomCommand(SessionCommand("UPDATE_DSP_STATE", Bundle.EMPTY), args)
    }

    fun pushSpeedAndPitch(speed: Float, pitch: Float) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitch.coerceIn(0.5f, 2.0f)
        playbackSpeed = safeSpeed
        playbackPitch = safePitch
        val args = Bundle().apply {
            putFloat("speed", safeSpeed)
            putFloat("pitch", safePitch)
        }
        controller?.sendCustomCommand(SessionCommand("SET_PLAYBACK_PITCH", Bundle.EMPTY), args)
    }

    fun applyVoicePreset(preset: VoiceStylePreset) {
        dspEnabled = true
        playbackSpeed = preset.speed
        playbackPitch = preset.pitch
        reverbMix = preset.reverbMix
        reverbRoomSize = preset.reverbRoomSize
        reverbDamping = preset.reverbDamping
        echoDelayMs = preset.echoDelayMs
        val args = Bundle().apply {
            putFloat("speed", preset.speed)
            putFloat("pitch", preset.pitch)
            putFloat("reverb_mix", preset.reverbMix)
            putFloat("reverb_room", preset.reverbRoomSize)
            putFloat("reverb_damp", preset.reverbDamping)
            putFloat("echo_delay_ms", preset.echoDelayMs)
        }
        controller?.sendCustomCommand(SessionCommand("SET_VOICE_STYLE", Bundle.EMPTY), args)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = surfaceColor
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header Utama & Master Switch DSP
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.dsp_pro_badge),
                            color = primaryColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            text = stringResource(R.string.dsp_sheet_title),
                            color = onSurfaceColor,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (dspEnabled) stringResource(R.string.dsp_status_active)
                            else stringResource(R.string.dsp_status_bypass),
                            color = if (dspEnabled) primaryColor else mutedColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Switch(
                            checked = dspEnabled,
                            onCheckedChange = { enabled ->
                                dspEnabled = enabled
                                pushDspUpdate()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = onPrimaryColor,
                                checkedTrackColor = primaryColor
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Grafik Kurva Frekuensi 31-Band Real-Time
                Eq31FrequencyCurvePreview(
                    bandsDb = eq31Bands,
                    enabled = dspEnabled,
                    accentColor = primaryColor,
                    disabledColor = mutedColor,
                    referenceLineColor = onSurfaceColor.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(panelBg)
                        .border(1.dp, borderSubtle, RoundedCornerShape(12.dp))
                )

                Spacer(modifier = Modifier.height(12.dp))

                // 4 Tab Modul DSP (scrollable agar tetap rapi di HP layar kecil)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(surfaceVariantColor)
                        .horizontalScroll(rememberScrollState())
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf(
                        stringResource(R.string.dsp_tab_eq),
                        stringResource(R.string.dsp_tab_reverb),
                        stringResource(R.string.dsp_tab_bass),
                        stringResource(R.string.dsp_tab_voice)
                    )
                    tabs.forEachIndexed { idx, label ->
                        val isSelected = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) primaryColor else Color.Transparent)
                                .clickable { selectedTab = idx }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) onPrimaryColor else bodyColor,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                when (selectedTab) {
                    // TAB 0: 31-BAND ISO GRAPHIC EQUALIZER + PRESETS
                    0 -> {
                        val presetName = if (activePreset >= 0) DspCatalog.presets[activePreset].name
                        else stringResource(R.string.dsp_preset_custom)
                        Text(
                            text = stringResource(R.string.dsp_preset_audiophile, presetName),
                            color = bodyColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DspCatalog.presets.forEachIndexed { idx, preset ->
                                FilterChip(
                                    selected = activePreset == idx,
                                    onClick = {
                                        activePreset = idx
                                        eq31Bands = preset.gainsDb
                                        controller?.sendCustomCommand(
                                            SessionCommand("APPLY_EQ31_PRESET", Bundle.EMPTY),
                                            Bundle().apply { putInt("preset_index", idx) }
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = preset.name,
                                            color = if (activePreset == idx) onPrimaryColor else onSurfaceColor,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceVariantColor
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.dsp_eq_scroll_hint), color = mutedColor, fontSize = 11.sp)
                            Text(
                                stringResource(R.string.dsp_eq_range_hint),
                                color = primaryColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Baris 31 Slider Vertikal Presisi Tinggi yang dapat digeser halus ke samping
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(panelBg)
                                .border(1.dp, borderSubtle, RoundedCornerShape(14.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            for (band in 0 until 31) {
                                val gainDb = eq31Bands.getOrElse(band) { 0f }
                                DspBandColumn31(
                                    freqLabel = DspCatalog.bandLabels[band],
                                    gainDb = gainDb,
                                    enabled = dspEnabled,
                                    accentColor = primaryColor,
                                    mutedColor = mutedColor,
                                    labelColor = bodyColor,
                                    inactiveTrackColor = trackInactive,
                                    onGainChange = { newGain ->
                                        activePreset = -1
                                        eq31Bands = eq31Bands.toMutableList().also { it[band] = newGain }
                                        controller?.sendCustomCommand(
                                            SessionCommand("SET_EQ31_BAND", Bundle.EMPTY),
                                            Bundle().apply {
                                                putInt("band", band)
                                                putFloat("gain_db", newGain)
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // TAB 1: STUDIO REVERB & STEREO ECHO ENGINE
                    1 -> {
                        Text(
                            text = stringResource(R.string.dsp_room_presets_title),
                            color = bodyColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val roomPresets = listOf(
                                stringResource(R.string.dsp_room_dry) to Triple(0f, 0.35f, 100f),
                                stringResource(R.string.dsp_room_studio) to Triple(0.22f, 0.42f, 110f),
                                stringResource(R.string.dsp_room_hall) to Triple(0.45f, 0.72f, 180f),
                                stringResource(R.string.dsp_room_stadium) to Triple(0.62f, 0.88f, 250f),
                                stringResource(R.string.dsp_room_karaoke) to Triple(0.50f, 0.68f, 290f)
                            )
                            roomPresets.forEach { (label, cfg) ->
                                FilterChip(
                                    selected = abs(reverbMix - cfg.first) < 0.04f &&
                                        abs(reverbRoomSize - cfg.second) < 0.05f,
                                    onClick = {
                                        reverbMix = cfg.first
                                        reverbRoomSize = cfg.second
                                        echoDelayMs = cfg.third
                                        pushDspUpdate()
                                    },
                                    label = { Text(label, color = onSurfaceColor, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor.copy(alpha = 0.35f),
                                        containerColor = surfaceVariantColor
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_reverb_mix),
                            valueText = "${(reverbMix * 100).toInt()}%",
                            value = reverbMix,
                            range = 0f..1f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { reverbMix = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_reverb_room_size),
                            valueText = "${(reverbRoomSize * 100).toInt()}%",
                            value = reverbRoomSize,
                            range = 0.1f..0.98f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { reverbRoomSize = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_reverb_damping),
                            valueText = "${(reverbDamping * 100).toInt()}%",
                            value = reverbDamping,
                            range = 0.05f..0.9f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { reverbDamping = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_echo_delay),
                            valueText = "${echoDelayMs.toInt()} ms",
                            value = echoDelayMs,
                            range = 30f..450f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { echoDelayMs = it; pushDspUpdate() }
                        )
                    }

                    // TAB 2: SUB-BASS HARMONIC, STEREO WIDENER 3D, BALANCE & PREAMP
                    2 -> {
                        DspParameterSlider(
                            title = stringResource(R.string.dsp_sub_bass),
                            valueText = "${(subBassBoost * 100).toInt()}%",
                            value = subBassBoost,
                            range = 0f..1f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { subBassBoost = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_stereo_widener),
                            valueText = "${(stereoWidth * 100).toInt()}%",
                            value = stereoWidth,
                            range = 0.5f..2.0f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { stereoWidth = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_preamp_gain),
                            valueText = String.format("%+.1f dB", preampDb),
                            value = preampDb,
                            range = -12f..12f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { preampDb = it; pushDspUpdate() }
                        )

                        val balanceLabel = when {
                            stereoBalance < -0.05f -> stringResource(R.string.dsp_balance_left, (-stereoBalance * 100).toInt())
                            stereoBalance > 0.05f -> stringResource(R.string.dsp_balance_right, (stereoBalance * 100).toInt())
                            else -> stringResource(R.string.dsp_balance_center)
                        }
                        DspParameterSlider(
                            title = stringResource(R.string.dsp_stereo_balance),
                            valueText = balanceLabel,
                            value = stereoBalance,
                            range = -1f..1f,
                            enabled = dspEnabled,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { stereoBalance = it; pushDspUpdate() }
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(surfaceVariantColor)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.dsp_limiter_title),
                                    color = onSurfaceColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    stringResource(R.string.dsp_limiter_desc),
                                    color = mutedColor,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = limiterEnabled,
                                onCheckedChange = { limiterEnabled = it; pushDspUpdate() },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = onPrimaryColor,
                                    checkedTrackColor = primaryColor
                                )
                            )
                        }
                    }

                    // TAB 3: PITCH SHIFT, TEMPO & STUDIO VOICE STYLE PRESETS
                    3 -> {
                        Text(
                            text = stringResource(R.string.dsp_voice_presets_title),
                            color = bodyColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            studioVoicePresets.forEach { preset ->
                                val isPresetActive =
                                    abs(playbackSpeed - preset.speed) < 0.02f &&
                                        abs(playbackPitch - preset.pitch) < 0.02f &&
                                        abs(reverbMix - preset.reverbMix) < 0.04f
                                FilterChip(
                                    selected = isPresetActive,
                                    onClick = { applyVoicePreset(preset) },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            color = if (isPresetActive) onPrimaryColor else onSurfaceColor,
                                            fontSize = 11.sp,
                                            fontWeight = if (isPresetActive) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = primaryColor,
                                        containerColor = surfaceVariantColor
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        DspParameterSlider(
                            title = stringResource(R.string.dsp_speed_label),
                            valueText = String.format("%.2fx", playbackSpeed),
                            value = playbackSpeed,
                            range = 0.5f..2.0f,
                            enabled = true,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { raw ->
                                val snapped = (Math.round(raw * 100f) / 100f)
                                val nextPitch = if (linkSpeedAndPitch) snapped else playbackPitch
                                pushSpeedAndPitch(snapped, nextPitch)
                            }
                        )

                        val semitones = pitchToSemitones(playbackPitch)
                        DspParameterSlider(
                            title = stringResource(R.string.dsp_pitch_label),
                            valueText = String.format("%.2fx (%+.1f st)", playbackPitch, semitones),
                            value = playbackPitch,
                            range = 0.5f..2.0f,
                            enabled = true,
                            accentColor = primaryColor,
                            textColor = onSurfaceColor,
                            mutedColor = mutedColor,
                            inactiveTrackColor = trackInactive,
                            onValueChange = { raw ->
                                val snapped = (Math.round(raw * 100f) / 100f)
                                val nextSpeed = if (linkSpeedAndPitch) snapped else playbackSpeed
                                pushSpeedAndPitch(nextSpeed, snapped)
                            }
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(surfaceVariantColor)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.dsp_link_tape_title),
                                    color = onSurfaceColor,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    stringResource(R.string.dsp_link_tape_desc),
                                    color = mutedColor,
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = linkSpeedAndPitch,
                                onCheckedChange = { linked ->
                                    linkSpeedAndPitch = linked
                                    if (linked) {
                                        pushSpeedAndPitch(playbackSpeed, playbackSpeed)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = onPrimaryColor,
                                    checkedTrackColor = primaryColor
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = { applyVoicePreset(studioVoicePresets.first()) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.dsp_voice_reset_btn), fontSize = 12.sp)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.dsp_voice_note),
                            color = mutedColor,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Tombol Reset & Tutup
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            controller?.sendCustomCommand(SessionCommand("RESET_EFFECTS", Bundle.EMPTY), Bundle.EMPTY)
                            activePreset = 0
                            eq31Bands = List(31) { 0f }
                            preampDb = 0f
                            subBassBoost = 0f
                            stereoWidth = 1.0f
                            stereoBalance = 0f
                            limiterEnabled = true
                            reverbMix = 0f
                            reverbRoomSize = 0.55f
                            reverbDamping = 0.35f
                            echoDelayMs = 140f
                            playbackSpeed = 1.0f
                            playbackPitch = 1.0f
                            linkSpeedAndPitch = false
                            scope.launch {
                                auraPrefs.resetAllEffects()
                                auraPrefs.setPlaybackSpeed(1.0f)
                                auraPrefs.setPlaybackPitch(1.0f)
                                snackbarHostState.showSnackbar(context.getString(R.string.dsp_reset_snackbar))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = errorColor)
                    ) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.dsp_reset_flat), fontSize = 12.sp)
                    }

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryColor,
                            contentColor = onPrimaryColor
                        )
                    ) {
                        Text(stringResource(R.string.dsp_done), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun Eq31FrequencyCurvePreview(
    bandsDb: List<Float>,
    enabled: Boolean,
    accentColor: Color,
    disabledColor: Color,
    referenceLineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        // Garis referensi 0 dB
        drawLine(
            color = referenceLineColor,
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.dp.toPx()
        )

        if (bandsDb.isEmpty()) return@Canvas

        val lineColor = if (enabled) accentColor else disabledColor
        val path = Path()
        val fillPath = Path()
        val stepX = w / (bandsDb.size - 1).coerceAtLeast(1)

        bandsDb.forEachIndexed { idx, gainDb ->
            val norm = (gainDb.coerceIn(-15f, 15f) / 15f)
            val y = midY - (norm * (h * 0.42f))
            val x = idx * stepX
            if (idx == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, midY)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (idx == bandsDb.lastIndex) {
                fillPath.lineTo(x, midY)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    lineColor.copy(alpha = 0.28f),
                    Color.Transparent
                )
            )
        )

        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun DspBandColumn31(
    freqLabel: String,
    gainDb: Float,
    enabled: Boolean,
    accentColor: Color,
    mutedColor: Color,
    labelColor: Color,
    inactiveTrackColor: Color,
    onGainChange: (Float) -> Unit
) {
    val activeColor = if (enabled) accentColor else mutedColor

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(34.dp)
    ) {
        Text(
            text = String.format("%+.0f", gainDb),
            color = if (abs(gainDb) >= 0.5f) activeColor else mutedColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Box(
            modifier = Modifier
                .height(145.dp)
                .width(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Slider(
                value = gainDb,
                onValueChange = { raw ->
                    val snapped = (Math.round(raw * 2f) / 2f).coerceIn(-15f, 15f)
                    onGainChange(snapped)
                },
                valueRange = -15f..15f,
                enabled = enabled,
                modifier = Modifier
                    .requiredWidth(138.dp)
                    .graphicsLayer {
                        rotationZ = 270f
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                    },
                colors = SliderDefaults.colors(
                    thumbColor = activeColor,
                    activeTrackColor = activeColor,
                    inactiveTrackColor = inactiveTrackColor
                )
            )
        }

        Text(
            text = freqLabel,
            color = labelColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun DspParameterSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    accentColor: Color,
    textColor: Color,
    mutedColor: Color,
    inactiveTrackColor: Color,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                valueText,
                color = if (enabled) accentColor else mutedColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = inactiveTrackColor
            )
        )
    }
}
