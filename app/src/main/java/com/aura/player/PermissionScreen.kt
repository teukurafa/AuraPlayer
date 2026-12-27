package com.aura.player

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

@Composable
fun PermissionScreen(onAllGranted: () -> Unit) {
    val context = LocalContext.current
    var currentStep by remember { mutableIntStateOf(0) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val bodyColor = onSurfaceColor.copy(alpha = 0.78f)
    val mutedColor = onSurfaceColor.copy(alpha = 0.65f)

    val permissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(
                    PermissionItem(
                        titleResId = R.string.perm_notif_title,
                        descriptionResId = R.string.perm_notif_desc,
                        type = PermissionType.NOTIFICATION
                    )
                )
            }
            add(
                PermissionItem(
                    titleResId = R.string.perm_media_title,
                    descriptionResId = R.string.perm_media_desc,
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
            containerColor = surfaceColor,
            title = {
                Text(
                    stringResource(item.titleResId),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    stringResource(item.descriptionResId),
                    color = bodyColor
                )
            },
            confirmButton = {
                Button(
                    onClick = { requestPermission(item) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(
                        stringResource(R.string.perm_allow),
                        color = onPrimaryColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { currentStep++ }) {
                    Text(stringResource(R.string.perm_later), color = mutedColor)
                }
            }
        )
    }
}

enum class PermissionType { NOTIFICATION, MEDIA }
data class PermissionItem(
    @StringRes val titleResId: Int,
    @StringRes val descriptionResId: Int,
    val type: PermissionType
)
