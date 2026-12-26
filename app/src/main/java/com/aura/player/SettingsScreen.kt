package com.aura.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import kotlinx.coroutines.launch

private const val SUPPORT_EMAIL = "auraplayer.help@gmail.com"
private const val PRIVACY_POLICY_URL = "https://teukurafa.github.io/auraplayer-policy/privacy-policy.html"

private enum class SettingsPage(val title: String) {
    MAIN("Pengaturan"),
    THEME("Tampilan & Tema"),
    LANGUAGE("Bahasa"),
    SLEEP_TIMER("Sleep Timer"),
    AUDIO("Audio & Efek"),
    BATTERY("Optimasi Baterai"),
    DIAGNOSTICS("Diagnostik & Log Error"),
    SUPPORT("Dukungan & Masukan"),
    PRIVACY("Privasi & Legal"),
    ABOUT("Tentang AuraPlayer")
}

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

    val themeConfig by AuraThemePrefs.themeFlow.collectAsState()
    val savedSleepMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)

    var activePage by remember { mutableStateOf(SettingsPage.MAIN) }
    var currentLang by remember { mutableStateOf(AuraLocale.getSavedLanguage(context)) }
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var errorLogContent by remember { mutableStateOf("") }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }

    LaunchedEffect(savedSleepMinutes) {
        sleepTimerMinutes = savedSleepMinutes
    }

    // Jika sedang membuka panduan baterai, gunakan layar penuh BatteryGuideScreen
    if (activePage == SettingsPage.BATTERY) {
        BackHandler { activePage = SettingsPage.MAIN }
        BatteryGuideScreen(onBack = { activePage = SettingsPage.MAIN })
        return
    }

    BackHandler(enabled = activePage != SettingsPage.MAIN) {
        activePage = SettingsPage.MAIN
    }

    val sleepOptions = listOf("Off" to 0, "15 menit" to 15, "30 menit" to 30, "45 menit" to 45, "60 menit" to 60, "90 menit" to 90)
    val currentSleepLabel = sleepOptions.firstOrNull { it.second == sleepTimerMinutes }?.first ?: "Off"

    val languageOptions = listOf(
        Triple(AuraLocale.SYSTEM, "Ikuti Sistem", "Gunakan bahasa default perangkat"),
        Triple(AuraLocale.INDONESIAN, "Bahasa Indonesia", "Tampilkan antarmuka dalam Bahasa Indonesia"),
        Triple(AuraLocale.ENGLISH, "English", "Display interface in English")
    )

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
                title = { Text(activePage.title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (activePage == SettingsPage.MAIN) onBack() else activePage = SettingsPage.MAIN
                    }) {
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
                .verticalScroll(rememberScrollState())
        ) {
            when (activePage) {
                // === MENU UTAMA PENGATURAN (RINGKAS) ===
                SettingsPage.MAIN -> {
                    SettingsMenuItem(
                        icon = Icons.Default.Palette,
                        title = "Tampilan & Tema",
                        subtitle = "${themeConfig.accent.label} • ${themeConfig.bgMode.label}",
                        onClick = { activePage = SettingsPage.THEME }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Language,
                        title = "Bahasa",
                        subtitle = AuraLocale.getDisplayLabel(currentLang),
                        onClick = { activePage = SettingsPage.LANGUAGE }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Bedtime,
                        title = "Sleep Timer",
                        subtitle = if (sleepTimerMinutes > 0) "Aktif: $currentSleepLabel" else "Mati",
                        onClick = { activePage = SettingsPage.SLEEP_TIMER }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Equalizer,
                        title = "Audio & Efek",
                        subtitle = "Reset Equalizer, Bass, & Efek DSP",
                        onClick = { activePage = SettingsPage.AUDIO }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.BatteryChargingFull,
                        title = "Optimasi Baterai",
                        subtitle = "Agar musik tidak berhenti di latar belakang",
                        onClick = { activePage = SettingsPage.BATTERY }
                    )

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )

                    SettingsMenuItem(
                        icon = Icons.Default.BugReport,
                        iconTint = Color(0xFFFFB74D),
                        title = "Diagnostik & Log Error",
                        subtitle = "Lihat, salin, atau hapus catatan crash lokal",
                        onClick = {
                            errorLogContent = AuraErrorLogger.readLogs(context)
                            activePage = SettingsPage.DIAGNOSTICS
                        }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.SupportAgent,
                        title = "Dukungan & Masukan",
                        subtitle = "Beri rating, bagikan, atau kirim email",
                        onClick = { activePage = SettingsPage.SUPPORT }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.PrivacyTip,
                        title = "Privasi & Legal",
                        subtitle = "Kebijakan privasi & lisensi open-source",
                        onClick = { activePage = SettingsPage.PRIVACY }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Info,
                        title = "Tentang AuraPlayer",
                        subtitle = "Versi 1.0.0 • Premium Edition",
                        onClick = { activePage = SettingsPage.ABOUT }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                }

                // === SUB-HALAMAN: TAMPILAN & TEMA ===
                SettingsPage.THEME -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Warna Aksen",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Berlaku seketika untuk tombol aktif, indikator, dan mini player.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        AuraAccent.entries.forEach { accent ->
                            val isSelected = themeConfig.accent == accent
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) accent.color.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) accent.color else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        AuraThemePrefs.setAccent(context, accent)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(accent.color)
                                        .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = accent.label,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = accent.color)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "Mode Latar Belakang",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Pilih tingkat kegelapan layar sesuai kenyamanan mata dan baterai.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        AuraBgMode.entries.forEach { bgMode ->
                            val isSelected = themeConfig.bgMode == bgMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(bgMode.surface)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        AuraThemePrefs.setBgMode(context, bgMode)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bgMode.background)
                                        .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = bgMode.label,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }

                // === SUB-HALAMAN: BAHASA ===
                SettingsPage.LANGUAGE -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Pilih bahasa tampilan aplikasi. Layar akan dimuat ulang seketika untuk menerapkan perubahan.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        languageOptions.forEach { (code, label, desc) ->
                            val isSelected = currentLang == code
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        if (currentLang != code) {
                                            currentLang = code
                                            scope.launch {
                                                auraPrefs.setAppLanguage(code)
                                            }
                                            AuraLocale.applyAndRecreate(context as? Activity, code)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = desc,
                                        color = Color.Gray,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                // === SUB-HALAMAN: SLEEP TIMER ===
                SettingsPage.SLEEP_TIMER -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Musik akan otomatis berhenti setelah waktu yang dipilih.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        sleepOptions.forEach { (label, minutes) ->
                            val isSelected = sleepTimerMinutes == minutes
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        sleepTimerMinutes = minutes
                                        scope.launch {
                                            auraPrefs.setSleepTimerMinutes(minutes)
                                            snackbarHostState.showSnackbar(
                                                if (minutes > 0) "Sleep timer diatur: $label" else "Sleep timer dimatikan"
                                            )
                                        }
                                        val args = Bundle().apply { putInt("minutes", minutes) }
                                        sendCommand("SET_SLEEP_TIMER", args)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }

                // === SUB-HALAMAN: AUDIO & EFEK ===
                SettingsPage.AUDIO -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Kembalikan seluruh pengaturan Equalizer, Bass Boost, Virtualizer, dan Reverb ke posisi netral (Flat).",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = {
                                scope.launch {
                                    auraPrefs.resetAllEffects()
                                    snackbarHostState.showSnackbar("Semua efek audio direset ke netral")
                                }
                                onResetEffects()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Icon(Icons.Default.Refresh, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Reset Semua Efek Audio", color = Color.White)
                        }
                    }
                }

                // === SUB-HALAMAN: DIAGNOSTIK & LOG ERROR ===
                SettingsPage.DIAGNOSTICS -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = "Catatan crash dan error lokal untuk mempermudah pelacakan masalah.",
                            fontSize = 12.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(errorLogContent))
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Log error disalin ke clipboard")
                                    }
                                },
                                enabled = errorLogContent.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(Icons.Default.ContentCopy, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salin Log", color = Color.White, fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    AuraErrorLogger.clearLogs(context)
                                    errorLogContent = ""
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Log error berhasil dibersihkan")
                                    }
                                },
                                enabled = errorLogContent.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(Icons.Default.Delete, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Hapus Log", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp)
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
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }

                // === SUB-HALAMAN: DUKUNGAN & MASUKAN ===
                SettingsPage.SUPPORT -> {
                    SettingsMenuItem(
                        icon = Icons.Default.Star,
                        iconTint = Color(0xFFFFD700),
                        title = "Beri Rating 5 Bintang",
                        subtitle = "Buka halaman AuraPlayer di Google Play Store",
                        onClick = { openPlayStoreRating() }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Share,
                        title = "Bagikan Aplikasi",
                        subtitle = "Rekomendasikan AuraPlayer ke teman",
                        onClick = { shareApplication() }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Email,
                        title = "Kirim Saran / Laporkan Kendala",
                        subtitle = SUPPORT_EMAIL,
                        onClick = { sendFeedbackEmail() }
                    )
                }

                // === SUB-HALAMAN: PRIVASI & LEGAL ===
                SettingsPage.PRIVACY -> {
                    SettingsMenuItem(
                        icon = Icons.Default.PrivacyTip,
                        title = "Kebijakan Privasi",
                        subtitle = "Pemrosesan 100% lokal tanpa pengumpulan data",
                        onClick = { showPrivacyDialog = true }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Code,
                        iconTint = Color.LightGray,
                        title = "Lisensi Pustaka Open-Source",
                        subtitle = "Daftar pustaka yang digunakan AuraPlayer",
                        onClick = { showLicensesDialog = true }
                    )
                }

                // === SUB-HALAMAN: TENTANG ===
                SettingsPage.ABOUT -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("AuraPlayer v1.0.0", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text("Pemutar audio & video premium all-in-one.", fontSize = 13.sp, color = Color.Gray)
                                Spacer(modifier = Modifier.height(24.dp))

                                Text(text = "Created by", fontSize = 12.sp, color = Color.Gray)
                                Text(
                                    text = "TEUKU FAUZI",
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "✦ Premium Edition ✦",
                                    fontSize = 13.sp,
                                    color = Color(0xFFFFD700),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                SettingsPage.BATTERY -> Unit
            }
        }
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

@Composable
private fun SettingsMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = Color.Gray,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Color.Gray
        )
    }
}
