package com.aura.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

@Composable
fun PermissionScreen(onAllGranted: () -> Unit) {
    val context = LocalContext.current
    var currentStep by remember { mutableIntStateOf(0) }

    val permissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermissionItem(
                        title = "Izin Notifikasi",
                        description = "Menampilkan kontrol pemutar musik dan video di bilah notifikasi serta layar kunci.",
                        type = PermissionType.NOTIFICATION
                    )
                )
            }
            add(
                PermissionItem(
                    title = "Akses Musik & Video",
                    description = "Memindai file lagu dan video lokal di perangkat Anda agar siap diputar.",
                    type = PermissionType.MEDIA
                )
            )
        }
    }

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
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                } else true
            }
            PermissionType.MEDIA -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.READ_MEDIA_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    ) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
    }

    fun requestPermission(item: PermissionItem) {
        when (item.type) {
            PermissionType.NOTIFICATION -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    currentStep++
                }
            }
            PermissionType.MEDIA -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    mediaLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_MEDIA_AUDIO,
                            Manifest.permission.READ_MEDIA_VIDEO
                        )
                    )
                } else {
                    mediaLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                }
            }
        }
    }

    LaunchedEffect(currentStep) {
        if (currentStep >= permissions.size) {
            onAllGranted()
            return@LaunchedEffect
        }
        val item = permissions[currentStep]
        while (true) {
            if (checkPermission(item)) {
                currentStep++
                return@LaunchedEffect
            }
            delay(300)
        }
    }

    if (currentStep < permissions.size) {
        val item = permissions[currentStep]
        AlertDialog(
            onDismissRequest = { onAllGranted() },
            containerColor = Color(0xFF282828),
            title = { Text(item.title, color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text(item.description, color = Color.LightGray) },
            confirmButton = {
                Button(
                    onClick = { requestPermission(item) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DB954))
                ) {
                    Text("Izinkan", color = Color.Black, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { currentStep++ }) {
                    Text("Nanti Saja", color = Color.Gray)
                }
            }
        )
    }
}

enum class PermissionType { NOTIFICATION, MEDIA }
data class PermissionItem(val title: String, val description: String, val type: PermissionType)
