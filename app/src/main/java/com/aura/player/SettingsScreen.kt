package com.aura.player

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.launch

private const val SUPPORT_EMAIL = "auraplayer.help@gmail.com"
private const val PRIVACY_POLICY_URL = "https://teukurafa.github.io/auraplayer-policy/privacy-policy.html"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    controller: MediaController?,
    onBack: () -> Unit,
    onResetEffects: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val auraPrefs = remember { AuraPrefs(context) }

    val savedSleepMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var showBatteryGuide by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showErrorLogDialog by remember { mutableStateOf(false) }
    var errorLogContent by remember { mutableStateOf("") }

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

    fun openPlayStoreRating() {
        val pkgName = context.packageName
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkgName"))
            marketIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(marketIntent)
        } catch (_: ActivityNotFoundException) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$pkgName")
            )
            webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(webIntent) }
        }
    }

    fun shareApplication() {
        val pkgName = context.packageName
        val shareText = "Nikmati pengalaman memutar musik & video dengan Equalizer 31-Band, Lirik LRC sinkron, dan Visualizer di AuraPlayer!\n\nUnduh di Google Play Store:\nhttps://play.google.com/store/apps/details?id=$pkgName"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "AuraPlayer - Pemutar Musik & Video")
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, "Bagikan AuraPlayer melalui").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun sendFeedbackEmail() {
        val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
        val body = "Halo Tim AuraPlayer,\n\nTuliskan saran, pertanyaan, atau laporan kendala Anda di bawah ini:\n\n\n---\nInfo Perangkat: $deviceInfo\nVersi Aplikasi: AuraPlayer v1.0.0"
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, "Masukan Pengguna - AuraPlayer v1.0.0")
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(emailIntent) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(8.dp))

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
                    "Timer aktif: $sleepTimerMinutes menit",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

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

            Spacer(modifier = Modifier.height(28.dp))

            // === RESET EFEK ===
            Text("Audio Effects", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Kembalikan semua efek audio ke posisi netral.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    scope.launch {
                        auraPrefs.resetAllEffects()
                        snackbarHostState.showSnackbar("Semua efek audio direset ke netral")
                    }
                    onResetEffects()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Text("Reset Semua Efek Audio", color = Color.White)
            }

            Spacer(modifier = Modifier.height(28.dp))

            // === DUKUNGAN & KOMUNITAS ===
            Text("Dukungan & Masukan", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Bantu perkembangan AuraPlayer dengan ulasan dan saran Anda.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { openPlayStoreRating() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Beri Rating 5 Bintang di Play Store", color = Color.White)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = { shareApplication() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.Share, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Bagikan Aplikasi ke Teman", color = Color.White)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = { sendFeedbackEmail() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.Email, null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Kirim Saran / Laporkan Kendala", color = Color.White)
            }

            Spacer(modifier = Modifier.height(28.dp))

            // === PRIVASI & LISENSI ===
            Text("Privasi & Legal", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Transparansi pengelolaan data lokal dan lisensi perangkat lunak.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { showPrivacyDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.PrivacyTip, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Kebijakan Privasi", color = Color.White)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = { showLicensesDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.Code, null, tint = Color.LightGray)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Lisensi Pustaka Open-Source", color = Color.White)
            }

            Spacer(modifier = Modifier.height(28.dp))

            // === DIAGNOSTIK & LOG ERROR ===
            Text("Diagnostik & Log", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(modifier = Modifier.height(4.dp))
            Text("Catatan crash dan error lokal untuk mempermudah pelacakan masalah.", fontSize = 12.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    errorLogContent = AuraErrorLogger.readLogs(context)
                    showErrorLogDialog = true
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.BugReport, null, tint = Color(0xFFFFB74D))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Lihat Log Error Lokal", color = Color.White)
            }

            Spacer(modifier = Modifier.height(28.dp))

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

    if (showErrorLogDialog) {
        AlertDialog(
            onDismissRequest = { showErrorLogDialog = false },
            containerColor = Color(0xFF222222),
            title = {
                Text("Log Error Lokal", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (errorLogContent.isBlank()) {
                            "Belum ada catatan error atau crash. Aplikasi berjalan lancar."
                        } else {
                            errorLogContent
                        },
                        color = if (errorLogContent.isBlank()) Color.Gray else Color.LightGray,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (errorLogContent.isNotBlank()) {
                        TextButton(onClick = {
                            clipboardManager.setText(AnnotatedString(errorLogContent))
                            scope.launch {
                                snackbarHostState.showSnackbar("Log error disalin ke clipboard")
                            }
                        }) {
                            Icon(Icons.Default.ContentCopy, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Salin", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    TextButton(onClick = { showErrorLogDialog = false }) {
                        Text("Tutup", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                if (errorLogContent.isNotBlank()) {
                    TextButton(onClick = {
                        AuraErrorLogger.clearLogs(context)
                        errorLogContent = ""
                        scope.launch {
                            snackbarHostState.showSnackbar("Log error berhasil dibersihkan")
                        }
                    }) {
                        Icon(Icons.Default.Delete, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Hapus", color = Color(0xFFFF6B6B))
                    }
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = Color(0xFF222222),
            title = {
                Text("Kebijakan Privasi AuraPlayer", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Pembaruan Terakhir: Desember 2026\n\n" +
                            "1. Pemrosesan Lokal 100% Offline\n" +
                            "AuraPlayer memindai dan memutar berkas audio serta video yang tersimpan secara lokal di perangkat Anda. Seluruh daftar putar, lirik (.LRC), bookmark, dan pengaturan equalizer disimpan secara lokal di memori internal aplikasi.\n\n" +
                            "2. Tidak Ada Pengumpulan Data Pribadi\n" +
                            "Kami tidak mengumpulkan, menyimpan, menjual, maupun mengirimkan berkas media, riwayat pemutaran, atau data identitas pribadi Anda ke server eksternal mana pun.\n\n" +
                            "3. Penggunaan Izin Perangkat\n" +
                            "• Akses Media (Audio & Video): Hanya digunakan untuk menampilkan dan memutar koleksi lagu serta video di perangkat Anda.\n" +
                            "• Notifikasi & Layanan Latar Belakang: Digunakan agar musik tetap berjalan saat layar mati dan menampilkan kontrol pemutar di layar kunci.\n" +
                            "• Ubah Pengaturan Audio: Digunakan untuk memproses Equalizer 31-Band, Bass Boost, dan Virtualizer secara real-time.\n\n" +
                            "4. Kontak Pengembang\n" +
                            "Pertanyaan mengenai privasi dapat dikirimkan ke: $SUPPORT_EMAIL",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Tutup", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }) {
                    Icon(Icons.Default.OpenInBrowser, null, tint = Color.Gray, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Versi Web", color = Color.Gray)
                }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = Color(0xFF222222),
            title = {
                Text("Lisensi Pustaka Open-Source", color = Color.White, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "AuraPlayer dibangun menggunakan pustaka perangkat lunak sumber terbuka berikut:\n\n" +
                            "• AndroidX Media3 (ExoPlayer & MediaSession) — Apache License 2.0\n" +
                            "• Jetpack Compose & Material 3 — Apache License 2.0\n" +
                            "• AndroidX Room & DataStore — Apache License 2.0\n" +
                            "• Coil Image Loading — Apache License 2.0\n" +
                            "• Kotlin Coroutines — Apache License 2.0\n" +
                            "• JAudioTagger — LGPL License\n" +
                            "• mp3agic — MIT License\n" +
                            "• Compose Reorderable — Apache License 2.0",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text("Tutup", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
