package com.aura.player

import android.os.Bundle
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DspControlSheet(
    controller: MediaController?,
    auraPrefs: AuraPrefs,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val accentGreen = MaterialTheme.colorScheme.primary


    var selectedTab by remember { mutableIntStateOf(0) } // 0 = 31-Band EQ, 1 = Studio Reverb & Echo, 2 = Bass & Stage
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF16181D)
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
                            text = "AURA DSP STUDIO PRO",
                            color = accentGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            text = "31-Band EQ & Studio Reverb",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (dspEnabled) "AKTIF" else "BYPASS",
                            color = if (dspEnabled) accentGreen else Color.Gray,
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
                                checkedThumbColor = Color.Black,
                                checkedTrackColor = accentGreen
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Grafik Kurva Frekuensi 31-Band Real-Time
                Eq31FrequencyCurvePreview(
                    bandsDb = eq31Bands,
                    enabled = dspEnabled,
                    accentColor = accentGreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0E1014))
                        .border(1.dp, Color(0xFF282C34), RoundedCornerShape(12.dp))
                )

                Spacer(modifier = Modifier.height(12.dp))

                // 3 Tab Modul DSP
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF22252C))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf("31-Band EQ", "Reverb & Echo", "Bass & Stage")
                    tabs.forEachIndexed { idx, label ->
                        val isSelected = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSelected) accentGreen else Color.Transparent)
                                .clickable { selectedTab = idx }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.Black else Color.LightGray,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                when (selectedTab) {
                    // TAB 0: 31-BAND ISO GRAPHIC EQUALIZER + PRESETS
                    0 -> {
                        Text(
                            text = "Preset Audiophile (${if (activePreset >= 0) DspCatalog.presets[activePreset].name else "Custom"})",
                            color = Color.LightGray,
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
                                            color = if (activePreset == idx) Color.Black else Color.White,
                                            fontSize = 11.sp
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accentGreen,
                                        containerColor = Color(0xFF262A32)
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Geser 31 Pita Frekuensi (20Hz – 20kHz)", color = Color.Gray, fontSize = 11.sp)
                            Text("-15 dB s/d +15 dB", color = accentGreen, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Baris 31 Slider Vertikal Presisi Tinggi yang dapat digeser halus ke samping
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF101216))
                                .border(1.dp, Color(0xFF282C34), RoundedCornerShape(14.dp))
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
                                    accentColor = accentGreen,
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
                            text = "Preset Ruangan Gema Cepat",
                            color = Color.LightGray,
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
                                "Kering (Mati)" to Triple(0f, 0.35f, 100f),
                                "Studio Kamar" to Triple(0.22f, 0.42f, 110f),
                                "Masjid / Aula" to Triple(0.45f, 0.72f, 180f),
                                "Stadion Konser" to Triple(0.62f, 0.88f, 250f),
                                "Gema Karaoke" to Triple(0.50f, 0.68f, 290f)
                            )
                            roomPresets.forEach { (label, cfg) ->
                                FilterChip(
                                    selected = kotlin.math.abs(reverbMix - cfg.first) < 0.04f &&
                                            kotlin.math.abs(reverbRoomSize - cfg.second) < 0.05f,
                                    onClick = {
                                        reverbMix = cfg.first
                                        reverbRoomSize = cfg.second
                                        echoDelayMs = cfg.third
                                        pushDspUpdate()
                                    },
                                    label = { Text(label, color = Color.White, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = accentGreen.copy(alpha = 0.35f),
                                        containerColor = Color(0xFF262A32)
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        DspParameterSlider(
                            title = "Takaran Gema (Wet / Dry Mix)",
                            valueText = "${(reverbMix * 100).toInt()}%",
                            value = reverbMix,
                            range = 0f..1f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { reverbMix = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = "Ukuran Ruangan (Room Size & Ekor)",
                            valueText = "${(reverbRoomSize * 100).toInt()}%",
                            value = reverbRoomSize,
                            range = 0.1f..0.98f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { reverbRoomSize = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = "Redaman Pantulan Tinggi (Damping)",
                            valueText = "${(reverbDamping * 100).toInt()}%",
                            value = reverbDamping,
                            range = 0.05f..0.9f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { reverbDamping = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = "Jeda Pantulan Echo Stereo",
                            valueText = "${echoDelayMs.toInt()} ms",
                            value = echoDelayMs,
                            range = 30f..450f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { echoDelayMs = it; pushDspUpdate() }
                        )
                    }

                    // TAB 2: SUB-BASS HARMONIC, STEREO WIDENER 3D, BALANCE & PREAMP
                    2 -> {
                        DspParameterSlider(
                            title = "Sub-Bass Harmonic Boost (68Hz)",
                            valueText = "${(subBassBoost * 100).toInt()}%",
                            value = subBassBoost,
                            range = 0f..1f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { subBassBoost = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = "Stereo Widener (Panggung 3D)",
                            valueText = "${(stereoWidth * 100).toInt()}%",
                            value = stereoWidth,
                            range = 0.5f..2.0f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { stereoWidth = it; pushDspUpdate() }
                        )

                        DspParameterSlider(
                            title = "Pre-Amp Master Gain",
                            valueText = String.format("%+.1f dB", preampDb),
                            value = preampDb,
                            range = -12f..12f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { preampDb = it; pushDspUpdate() }
                        )

                        val balanceLabel = when {
                            stereoBalance < -0.05f -> "Kiri ${(-stereoBalance * 100).toInt()}%"
                            stereoBalance > 0.05f -> "Kanan ${(stereoBalance * 100).toInt()}%"
                            else -> "Tengah (0%)"
                        }
                        DspParameterSlider(
                            title = "Keseimbangan Kanal (Balance L/R)",
                            valueText = balanceLabel,
                            value = stereoBalance,
                            range = -1f..1f,
                            enabled = dspEnabled,
                            accentColor = accentGreen,
                            onValueChange = { stereoBalance = it; pushDspUpdate() }
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF22252C))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Anti-Clipping Limiter", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("Mencegah suara pecah saat Bass & EQ tinggi", color = Color.Gray, fontSize = 11.sp)
                            }
                            Switch(
                                checked = limiterEnabled,
                                onCheckedChange = { limiterEnabled = it; pushDspUpdate() },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.Black,
                                    checkedTrackColor = accentGreen
                                )
                            )
                        }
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
                            scope.launch {
                                auraPrefs.resetAllEffects()
                                snackbarHostState.showSnackbar("Efek DSP direset ke Flat")
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B6B))
                    ) {
                        Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset Flat", fontSize = 12.sp)
                    }

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = accentGreen, contentColor = Color.Black)
                    ) {
                        Text("Selesai", fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f

        // Garis referensi 0 dB
        drawLine(
            color = Color.White.copy(alpha = 0.14f),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.dp.toPx()
        )

        if (bandsDb.isEmpty()) return@Canvas

        val lineColor = if (enabled) accentColor else Color.Gray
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
    onGainChange: (Float) -> Unit
) {
    val activeColor = if (enabled) accentColor else Color.Gray

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(34.dp)
    ) {
        Text(
            text = String.format("%+.0f", gainDb),
            color = if (kotlin.math.abs(gainDb) >= 0.5f) activeColor else Color.Gray,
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
                    inactiveTrackColor = Color(0xFF2D313A)
                )
            )
        }

        Text(
            text = freqLabel,
            color = Color.LightGray,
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
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                valueText,
                color = if (enabled) accentColor else Color.Gray,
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
                inactiveTrackColor = Color(0xFF2C3038)
            )
        )
    }
}
