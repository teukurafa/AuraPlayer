package com.aura.player

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryGuideScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager
    var isIgnoringBattery by remember { mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName)) }
    
    val manufacturer = Build.MANUFACTURER.lowercase()
    val isXiaomi = manufacturer.contains("xiaomi")
    val isOppo = manufacturer.contains("oppo") || manufacturer.contains("realme")
    val isVivo = manufacturer.contains("vivo")
    val isSamsung = manufacturer.contains("samsung")
    val isHuawei = manufacturer.contains("huawei") || manufacturer.contains("honor")
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Optimasi Baterai", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = Color.White)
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
            // Status Utama
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isIgnoringBattery) Color(0xFF1B3D1B) else Color(0xFF3D2817)
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isIgnoringBattery) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isIgnoringBattery) Color(0xFF1DB954) else Color(0xFFFFAA00),
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            if (isIgnoringBattery) "Optimasi Baterai: Aktif" else "Optimasi Baterai: Nonaktif",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isIgnoringBattery) "AuraPlayer dikecualikan dari optimasi." else "AuraPlayer bisa dihentikan oleh sistem.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Tombol Minta Izin
            Button(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        intent.data = Uri.parse("package:${context.packageName}")
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
            ) {
                Text("Buka Pengaturan Optimasi Baterai", color = Color.Black)
            }
            
            Spacer(modifier = Modifier.height(24.dp))
            
            Divider(color = Color(0xFF282828))
            Spacer(modifier = Modifier.height(16.dp))
            
            // Panduan Vendor
            Text("Panduan Khusus ${Build.MANUFACTURER}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(8.dp))
            Text("HP ${Build.MANUFACTURER} memiliki manajemen baterai agresif. Ikuti langkah berikut:", color = Color.Gray, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(16.dp))
            
            when {
                isXiaomi -> {
                    VendorGuideItem("1. Buka Pengaturan → Aplikasi → Kelola Aplikasi → AuraPlayer")
                    VendorGuideItem("2. Aktifkan 'Autostart'")
                    VendorGuideItem("3. Buka 'Hemat Baterai' → pilih 'Tidak Ada Batasan'")
                    VendorGuideItem("4. Buka 'Izin Lainnya' → aktifkan 'Tampilkan di Latar Belakang'")
                    VendorGuideItem("5. Kunci AuraPlayer di Recent Apps (swipe ke bawah pada kartu aplikasi)")
                }
                isOppo -> {
                    VendorGuideItem("1. Buka Pengaturan → Baterai → Hemat Baterai → AuraPlayer")
                    VendorGuideItem("2. Pilih 'Izinkan Aktivitas Latar Belakang'")
                    VendorGuideItem("3. Buka 'Manajemen Peluncuran Otomatis' → aktifkan AuraPlayer")
                    VendorGuideItem("4. Kunci AuraPlayer di Recent Apps")
                }
                isVivo -> {
                    VendorGuideItem("1. Buka Pengaturan → Baterai → Konsumsi Daya Latar Belakang")
                    VendorGuideItem("2. Pilih AuraPlayer → 'Izinkan'")
                    VendorGuideItem("3. Buka 'Autostart' → aktifkan AuraPlayer")
                    VendorGuideItem("4. Kunci AuraPlayer di Recent Apps")
                }
                isSamsung -> {
                    VendorGuideItem("1. Buka Pengaturan → Baterai → Batas Penggunaan Latar Belakang")
                    VendorGuideItem("2. Pilih 'Aplikasi yang Tidak Pernah Tidur' → tambahkan AuraPlayer")
                    VendorGuideItem("3. Buka Pengaturan → Aplikasi → AuraPlayer → Baterai → 'Tidak Dibatasi'")
                }
                isHuawei -> {
                    VendorGuideItem("1. Buka Pengaturan → Baterai → Peluncuran Aplikasi")
                    VendorGuideItem("2. Kelola AuraPlayer → matikan 'Kelola Otomatis'")
                    VendorGuideItem("3. Aktifkan 'Peluncuran Otomatis', 'Peluncuran Sekunder', 'Berjalan di Latar Belakang'")
                }
                else -> {
                    VendorGuideItem("1. Buka Pengaturan → Aplikasi → AuraPlayer → Baterai → 'Tidak Dibatasi'")
                    VendorGuideItem("2. Kunci AuraPlayer di Recent Apps (jika ada)")
                }
            }
            
            Spacer(modifier = Modifier.height(32.dp))
            
            // Tombol Buka Pengaturan Aplikasi
            Button(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        intent.data = Uri.parse("package:${context.packageName}")
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_SETTINGS))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF282828))
            ) {
                Icon(Icons.Default.OpenInNew, null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Buka Pengaturan Aplikasi", color = Color.White)
            }
            
            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}

@Composable
fun VendorGuideItem(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF282828))
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}
