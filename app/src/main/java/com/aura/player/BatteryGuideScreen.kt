package com.aura.player

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryGuideScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val powerManager = context.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager
    var isIgnoringBattery by remember { mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName)) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val onBackgroundColor = MaterialTheme.colorScheme.onBackground
    val mutedColor = onBackgroundColor.copy(alpha = 0.65f)
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val warningColor = Color(0xFFFFAA00)

    val manufacturer = Build.MANUFACTURER.lowercase()
    val isXiaomi = manufacturer.contains("xiaomi")
    val isOppo = manufacturer.contains("oppo") || manufacturer.contains("realme")
    val isVivo = manufacturer.contains("vivo")
    val isSamsung = manufacturer.contains("samsung")
    val isHuawei = manufacturer.contains("huawei") || manufacturer.contains("honor")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.battery_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.battery_back_cd),
                            tint = onBackgroundColor
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = onBackgroundColor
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
            // Status Utama
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isIgnoringBattery) primaryColor.copy(alpha = 0.16f)
                    else warningColor.copy(alpha = 0.16f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isIgnoringBattery) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isIgnoringBattery) primaryColor else warningColor,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            if (isIgnoringBattery) stringResource(R.string.battery_status_active)
                            else stringResource(R.string.battery_status_inactive),
                            color = onBackgroundColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (isIgnoringBattery) stringResource(R.string.battery_status_active_desc)
                            else stringResource(R.string.battery_status_inactive_desc),
                            color = mutedColor,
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = onPrimaryColor
                )
            ) {
                Text(stringResource(R.string.battery_open_settings), color = onPrimaryColor)
            }

            Spacer(modifier = Modifier.height(24.dp))

            Divider(color = onBackgroundColor.copy(alpha = 0.14f))
            Spacer(modifier = Modifier.height(16.dp))

            // Panduan Vendor
            Text(
                stringResource(R.string.battery_vendor_title, Build.MANUFACTURER),
                color = onBackgroundColor,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                stringResource(R.string.battery_vendor_desc, Build.MANUFACTURER),
                color = mutedColor,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(16.dp))

            when {
                isXiaomi -> {
                    VendorGuideItem(stringResource(R.string.battery_xiaomi_1))
                    VendorGuideItem(stringResource(R.string.battery_xiaomi_2))
                    VendorGuideItem(stringResource(R.string.battery_xiaomi_3))
                    VendorGuideItem(stringResource(R.string.battery_xiaomi_4))
                    VendorGuideItem(stringResource(R.string.battery_xiaomi_5))
                }
                isOppo -> {
                    VendorGuideItem(stringResource(R.string.battery_oppo_1))
                    VendorGuideItem(stringResource(R.string.battery_oppo_2))
                    VendorGuideItem(stringResource(R.string.battery_oppo_3))
                    VendorGuideItem(stringResource(R.string.battery_oppo_4))
                }
                isVivo -> {
                    VendorGuideItem(stringResource(R.string.battery_vivo_1))
                    VendorGuideItem(stringResource(R.string.battery_vivo_2))
                    VendorGuideItem(stringResource(R.string.battery_vivo_3))
                    VendorGuideItem(stringResource(R.string.battery_vivo_4))
                }
                isSamsung -> {
                    VendorGuideItem(stringResource(R.string.battery_samsung_1))
                    VendorGuideItem(stringResource(R.string.battery_samsung_2))
                    VendorGuideItem(stringResource(R.string.battery_samsung_3))
                }
                isHuawei -> {
                    VendorGuideItem(stringResource(R.string.battery_huawei_1))
                    VendorGuideItem(stringResource(R.string.battery_huawei_2))
                    VendorGuideItem(stringResource(R.string.battery_huawei_3))
                }
                else -> {
                    VendorGuideItem(stringResource(R.string.battery_other_1))
                    VendorGuideItem(stringResource(R.string.battery_other_2))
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
                colors = ButtonDefaults.buttonColors(
                    containerColor = surfaceVariantColor,
                    contentColor = onSurfaceVariantColor
                )
            ) {
                Icon(Icons.Default.OpenInNew, null, tint = onSurfaceVariantColor)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.battery_open_app_settings), color = onSurfaceVariantColor)
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}

@Composable
fun VendorGuideItem(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}
