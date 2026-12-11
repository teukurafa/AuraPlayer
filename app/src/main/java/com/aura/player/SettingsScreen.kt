package com.aura.player

import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    controller: MediaController?,
    onBack: () -> Unit,
    onResetEffects: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auraPrefs = remember { AuraPrefs(context) }

    val savedSleepMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var showBatteryGuide by remember { mutableStateOf(false) }

    LaunchedEffect(savedSleepMinutes) {
        sleepTimerMinutes = savedSleepMinutes
    }

    if (showBatteryGuide) {
        BatteryGuideScreen(onBack = { showBatteryGuide = false })
        return
    }

    val sleepOptions = listOf("Off", "15 menit", "30 menit", "45 menit", "60 menit", "90 menit")
    val sleepValues = listOf(0, 15, 30, 45, 60, 90)
    var expanded by remember { mutableStateOf(false) }

    fun sendCommand(action: String, args: Bundle) {
        val cmd = SessionCommand(action, Bundle.EMPTY)
        controller?.sendCustomCommand(cmd, args)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pengaturan", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = Color.White
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // === SLEEP TIMER ===
            Text("Sleep Timer", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Musik otomatis berhenti setelah waktu tertentu.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded }
            ) {
                OutlinedTextField(
                    value = sleepOptions[sleepValues.indexOf(sleepTimerMinutes).coerceAtLeast(0)],
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Gray
                    )
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    sleepOptions.forEachIndexed { index, option ->
                        DropdownMenuItem(
                            text = { Text(option) },
                            onClick = {
                                val selected = sleepValues[index]
                                sleepTimerMinutes = selected
                                scope.launch { auraPrefs.setSleepTimerMinutes(selected) }
                                val args = Bundle().apply { putInt("minutes", selected) }
                                sendCommand("SET_SLEEP_TIMER", args)
                                expanded = false
                            }
                        )
                    }
                }
            }

            if (sleepTimerMinutes > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "⏱ Timer aktif: $sleepTimerMinutes menit",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // === OPTIMASI BATERAI ===
            Text("Optimasi Baterai", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Pastikan musik tidak terhenti di latar belakang.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { showBatteryGuide = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.BatteryChargingFull, null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Buka Panduan Optimasi Baterai", color = Color.White)
            }

            Spacer(modifier = Modifier.height(32.dp))

            // === RESET EFEK ===
            Text("Audio Effects", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Kembalikan semua efek audio ke posisi netral.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    scope.launch { auraPrefs.resetAllEffects() }
                    onResetEffects()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Text("Reset Semua Efek Audio", color = Color.White)
            }

            Spacer(modifier = Modifier.height(32.dp))

            // === TENTANG ===
            Text("Tentang AuraPlayer", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(12.dp))

                        Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282828))
            ) {
                Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("AuraPlayer v1.0.0", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))

                    Text("Pemutar audio & video premium all-in-one.", fontSize = 12.sp, color = Color.Gray)
                    Spacer(modifier = Modifier.height(16.dp))

                    Text(text = "Created by", fontSize = 11.sp, color = Color.Gray)
                    Text(
                        text = "TEUKU FAUZI",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "✦ Premium Edition ✦",
                        fontSize = 12.sp,
                        color = Color(0xFFFFD700),
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}
