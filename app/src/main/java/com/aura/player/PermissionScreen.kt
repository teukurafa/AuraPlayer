package com.aura.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

@Composable
fun PermissionScreen(onAllGranted: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentStep by remember { mutableStateOf(0) }
    var refreshTrigger by remember { mutableStateOf(0) }
    
    val permissions = listOf(
        PermissionItem("Notifikasi", "Untuk kontrol pemutar di layar kunci.", PermissionType.NOTIFICATION),
        PermissionItem("Akses Media", "Untuk memindai lagu dan video di perangkat.", PermissionType.MEDIA),
        PermissionItem("Akses Semua File", "Untuk mengedit tag & ganti cover lagu.", PermissionType.ALL_FILES),
        PermissionItem("Optimasi Baterai", "Agar musik tidak terhenti saat layar mati.", PermissionType.BATTERY)
    )
    
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { currentStep++ }
    
    val mediaLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { currentStep++ }
    
    fun checkPermission(item: PermissionItem): Boolean {
        return when (item.type) {
            PermissionType.NOTIFICATION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else true
            }
            PermissionType.MEDIA -> {
                val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            }
            PermissionType.ALL_FILES -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
            }
            PermissionType.BATTERY -> {
                val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                pm.isIgnoringBatteryOptimizations(context.packageName)
            }
        }
    }
    
    fun requestPermission(item: PermissionItem) {
        when (item.type) {
            PermissionType.NOTIFICATION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else currentStep++
            }
            PermissionType.MEDIA -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    mediaLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO))
                } else {
                    mediaLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                }
            }
            PermissionType.ALL_FILES -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        intent.data = Uri.parse("package:${context.packageName}")
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                } else currentStep++
            }
            PermissionType.BATTERY -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    try {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        intent.data = Uri.parse("package:${context.packageName}")
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                } else currentStep++
            }
        }
    }
    
    // KUNCI: Periksa ulang saat aplikasi kembali ke foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTrigger++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    
    // Tampilkan dialog untuk step saat ini
    if (currentStep < permissions.size) {
        val item = permissions[currentStep]
        val isGranted = checkPermission(item)
        
        if (isGranted) {
            LaunchedEffect(currentStep, refreshTrigger) { currentStep++ }
        } else {
            AlertDialog(
                onDismissRequest = { onAllGranted() },
                containerColor = Color(0xFF282828),
                title = { Text(item.title, color = Color.White, fontWeight = FontWeight.Bold) },
                text = { Text(item.description, color = Color.Gray) },
                confirmButton = {
                    Button(
                        onClick = { requestPermission(item) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
                    ) { Text("Izinkan", color = Color.Black) }
                },
                dismissButton = {
                    TextButton(onClick = { onAllGranted() }) { Text("Lewati", color = Color.Gray) }
                }
            )
        }
    } else {
        LaunchedEffect(Unit) { onAllGranted() }
    }
}

enum class PermissionType { NOTIFICATION, MEDIA, ALL_FILES, BATTERY }
data class PermissionItem(val title: String, val description: String, val type: PermissionType)
