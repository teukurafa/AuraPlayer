package com.aura.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private const val SUPPORT_EMAIL = "auraplayer.help@gmail.com"
private const val PRIVACY_POLICY_URL = "https://teukurafa.github.io/auraplayer-policy/privacy-policy.html"
private const val THEMES_CATALOG_URL = "https://teukurafa.github.io/auraplayer-policy/themes.html"

private enum class SettingsPage(val titleRes: Int) {
    MAIN(R.string.settings_title),
    THEME(R.string.settings_theme),
    THEME_CATALOG(R.string.theme_catalog_btn),
    LANGUAGE(R.string.settings_language),
    SLEEP_TIMER(R.string.settings_sleep_timer),
    AUDIO(R.string.settings_audio),
    BATTERY(R.string.settings_battery),
    BACKUP(R.string.backup_title),
    DIAGNOSTICS(R.string.settings_diagnostics),
    SUPPORT(R.string.settings_support),
    PRIVACY(R.string.settings_privacy),
    ABOUT(R.string.settings_about)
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

    val appVersion = remember(context) {
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    }

    val themeConfig by AuraThemePrefs.themeFlow.collectAsState()
    val activeThemePack by AuraThemeManager.activePack.collectAsState()
    val installedThemes by AuraThemeManager.installedThemes.collectAsState()
    val themePack = LocalAuraThemePack.current
    val brandFont = themePack.fonts.brand ?: themePack.fonts.display
    val aboutFont = themePack.fonts.about ?: themePack.fonts.display
    val bodyFont = themePack.fonts.body
    var isThemeBusy by remember { mutableStateOf(false) }
    var pendingDeleteTheme by remember { mutableStateOf<InstalledThemeMeta?>(null) }

    val importThemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isThemeBusy = true
                val result = AuraThemeManager.importTheme(context, uri, activateImmediately = true)
                isThemeBusy = false
                result.onSuccess { pack ->
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.theme_import_success, pack.name)
                    )
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(
                        context.getString(
                            R.string.theme_import_error,
                            err.message ?: context.getString(R.string.theme_invalid_file)
                        )
                    )
                }
            }
        }
    }

    val savedSleepMinutes by auraPrefs.sleepTimerMinutes.collectAsState(initial = 0)
    val savedAutoPlayBt by auraPrefs.autoPlayBluetooth.collectAsState(initial = false)
    val savedSkipSilence by auraPrefs.skipSilenceEnabled.collectAsState(initial = false)
    val savedVolumeNormalize by auraPrefs.volumeNormalizeEnabled.collectAsState(initial = false)

    var activePage by remember { mutableStateOf(SettingsPage.MAIN) }
    var currentLang by remember { mutableStateOf(AuraLocale.getSavedLanguage(context)) }
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var autoPlayBluetooth by remember { mutableStateOf(false) }
    var skipSilenceEnabled by remember { mutableStateOf(false) }
    var volumeNormalizeEnabled by remember { mutableStateOf(false) }
    var errorLogContent by remember { mutableStateOf("") }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }

    // State Backup & Restore
    var isBackupBusy by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var backupFileName by remember { mutableStateOf(BackupRestoreManager.defaultBackupFileName()) }
    var customBackupFolderUri by remember { mutableStateOf<Uri?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    fun sendCommand(action: String, args: Bundle) {
        val cmd = SessionCommand(action, Bundle.EMPTY)
        controller?.sendCustomCommand(cmd, args)
    }

    suspend fun syncPlaybackServiceAfterRestore() {
        val snap = auraPrefs.getSnapshot()
        currentLang = snap.appLanguage
        autoPlayBluetooth = snap.autoPlayBluetooth
        skipSilenceEnabled = snap.skipSilenceEnabled
        volumeNormalizeEnabled = snap.volumeNormalizeEnabled

        sendCommand("SET_FADE_CONFIG", Bundle().apply {
            putInt("fade_in_seconds", snap.fadeInSeconds)
            putInt("fade_out_seconds", snap.fadeOutSeconds)
            putBoolean("smooth_curve", snap.fadeSmoothCurve)
        })
        sendCommand("SET_AUTO_PLAY_BLUETOOTH", Bundle().apply {
            putBoolean("enabled", snap.autoPlayBluetooth)
        })
        sendCommand("SET_SKIP_SILENCE", Bundle().apply {
            putBoolean("enabled", snap.skipSilenceEnabled)
        })
        sendCommand("SET_VOLUME_NORMALIZE", Bundle().apply {
            putBoolean("enabled", snap.volumeNormalizeEnabled)
        })
        sendCommand("SET_PLAYBACK_PITCH", Bundle().apply {
            putFloat("speed", snap.playbackSpeed)
            putFloat("pitch", snap.playbackPitch)
        })
        sendCommand("UPDATE_DSP_STATE", Bundle().apply {
            putBoolean("dsp_enabled", snap.dspEnabled)
            putFloat("preamp_db", snap.preampDb)
            putFloat("sub_bass", snap.subBassBoost)
            putFloat("stereo_width", snap.stereoWidth)
            putFloat("stereo_balance", snap.stereoBalance)
            putBoolean("limiter_enabled", snap.limiterEnabled)
            putFloat("reverb_mix", snap.reverbMix)
            putFloat("reverb_room", snap.reverbRoomSize)
            putFloat("reverb_damp", snap.reverbDamping)
            putFloat("echo_delay_ms", snap.echoDelayMs)
        })
        if (snap.eqPreset >= 0) {
            sendCommand("APPLY_EQ31_PRESET", Bundle().apply {
                putInt("preset_index", snap.eqPreset)
            })
        } else {
            snap.eq31BandsDb.forEachIndexed { idx, db ->
                sendCommand("SET_EQ31_BAND", Bundle().apply {
                    putInt("band", idx)
                    putFloat("gain_db", db)
                })
            }
        }
        controller?.shuffleModeEnabled = snap.shuffleEnabled
        controller?.repeatMode = snap.repeatMode
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            customBackupFolderUri = treeUri
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { sourceUri: Uri? ->
        if (sourceUri != null) {
            pendingRestoreUri = sourceUri
        }
    }

    LaunchedEffect(savedSleepMinutes) {
        sleepTimerMinutes = savedSleepMinutes
    }

    LaunchedEffect(savedAutoPlayBt) {
        autoPlayBluetooth = savedAutoPlayBt
    }

    LaunchedEffect(savedSkipSilence) {
        skipSilenceEnabled = savedSkipSilence
    }

    LaunchedEffect(savedVolumeNormalize) {
        volumeNormalizeEnabled = savedVolumeNormalize
    }

    if (activePage == SettingsPage.BATTERY) {
        BackHandler { activePage = SettingsPage.MAIN }
        BatteryGuideScreen(onBack = { activePage = SettingsPage.MAIN })
        return
    }

    if (activePage == SettingsPage.THEME_CATALOG) {
        BackHandler { activePage = SettingsPage.THEME }
        ThemeCatalogWebViewScreen(
            url = THEMES_CATALOG_URL,
            title = "Aura Thema Katalog",
            accentColor = MaterialTheme.colorScheme.primary,
            onBack = { activePage = SettingsPage.THEME }
        )
        return
    }

    BackHandler(enabled = activePage != SettingsPage.MAIN) {
        activePage = SettingsPage.MAIN
    }

    val sleepOptions = listOf(
        stringResource(R.string.settings_sleep_off) to 0,
        stringResource(R.string.sleep_after_track) to -1,
        stringResource(R.string.sleep_15m) to 15,
        stringResource(R.string.sleep_30m) to 30,
        stringResource(R.string.sleep_45m) to 45,
        stringResource(R.string.sleep_60m) to 60,
        stringResource(R.string.sleep_90m) to 90
    )
    val currentSleepLabel = sleepOptions.firstOrNull { it.second == sleepTimerMinutes }?.first
        ?: stringResource(R.string.settings_sleep_off)

    val languageOptions = listOf(
        Triple(AuraLocale.SYSTEM, stringResource(R.string.lang_system), stringResource(R.string.lang_system_desc)),
        Triple(AuraLocale.INDONESIAN, stringResource(R.string.lang_id), stringResource(R.string.lang_id_desc)),
        Triple(AuraLocale.ENGLISH, stringResource(R.string.lang_en), stringResource(R.string.lang_en_desc))
    )
    val currentLangLabel = when (currentLang) {
        AuraLocale.INDONESIAN -> stringResource(R.string.lang_id)
        AuraLocale.ENGLISH -> stringResource(R.string.lang_en)
        else -> stringResource(R.string.lang_system)
    }

    val onBgColor = MaterialTheme.colorScheme.onBackground
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val mutedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val borderSubtle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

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
        val shareText = context.getString(R.string.share_text, pkgName)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_subject))
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, context.getString(R.string.share_chooser)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun sendFeedbackEmail() {
        val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
        val body = context.getString(R.string.email_body, deviceInfo)
        val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.email_subject))
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(emailIntent) }
    }

    val topTitle = stringResource(activePage.titleRes)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(topTitle, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (activePage == SettingsPage.MAIN) onBack() else activePage = SettingsPage.MAIN
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = onBgColor
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = onBgColor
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
                // === MENU UTAMA PENGATURAN ===
                SettingsPage.MAIN -> {
                    SettingsMenuItem(
                        icon = Icons.Default.Palette,
                        title = stringResource(R.string.settings_theme),
                        subtitle = if (activeThemePack.isExternal) {
                            stringResource(R.string.theme_custom_subtitle, activeThemePack.name)
                        } else {
                            "${stringResource(themeConfig.accent.labelRes)} • ${stringResource(themeConfig.bgMode.labelRes)}"
                        },
                        onClick = { activePage = SettingsPage.THEME }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Language,
                        title = stringResource(R.string.settings_language),
                        subtitle = currentLangLabel,
                        onClick = { activePage = SettingsPage.LANGUAGE }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Bedtime,
                        title = stringResource(R.string.settings_sleep_timer),
                        subtitle = if (sleepTimerMinutes != 0) {
                            stringResource(R.string.settings_sleep_active, currentSleepLabel)
                        } else {
                            stringResource(R.string.settings_sleep_off)
                        },
                        onClick = { activePage = SettingsPage.SLEEP_TIMER }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Equalizer,
                        title = stringResource(R.string.settings_audio),
                        subtitle = stringResource(R.string.settings_audio_subtitle),
                        onClick = { activePage = SettingsPage.AUDIO }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.BatteryChargingFull,
                        title = stringResource(R.string.settings_battery),
                        subtitle = stringResource(R.string.settings_battery_subtitle),
                        onClick = { activePage = SettingsPage.BATTERY }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Save,
                        title = stringResource(R.string.backup_title),
                        subtitle = stringResource(R.string.backup_subtitle),
                        onClick = { activePage = SettingsPage.BACKUP }
                    )

                    HorizontalDivider(
                        color = borderSubtle,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )

                    SettingsMenuItem(
                        icon = Icons.Default.BugReport,
                        iconTint = Color(0xFFFFB74D),
                        title = stringResource(R.string.settings_diagnostics),
                        subtitle = stringResource(R.string.settings_diagnostics_subtitle),
                        onClick = {
                            errorLogContent = AuraErrorLogger.readLogs(context)
                            activePage = SettingsPage.DIAGNOSTICS
                        }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.SupportAgent,
                        title = stringResource(R.string.settings_support),
                        subtitle = stringResource(R.string.settings_support_subtitle),
                        onClick = { activePage = SettingsPage.SUPPORT }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.PrivacyTip,
                        title = stringResource(R.string.settings_privacy),
                        subtitle = stringResource(R.string.settings_privacy_subtitle),
                        onClick = { activePage = SettingsPage.PRIVACY }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Info,
                        title = stringResource(R.string.settings_about),
                        subtitle = stringResource(R.string.settings_about_subtitle),
                        onClick = { activePage = SettingsPage.ABOUT }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                }

                // === SUB-HALAMAN: BACKUP & RESTORE ===
                SettingsPage.BACKUP -> {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.backup_desc),
                            fontSize = 12.sp,
                            color = mutedColor,
                            lineHeight = 18.sp
                        )

                        Button(
                            onClick = {
                                backupFileName = BackupRestoreManager.defaultBackupFileName()
                                customBackupFolderUri = null
                                showExportDialog = true
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = onPrimaryColor
                            )
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isBackupBusy) {
                                    stringResource(R.string.backup_processing)
                                } else {
                                    stringResource(R.string.backup_export_btn)
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                restoreBackupLauncher.launch(arrayOf("application/json", "*/*"))
                            },
                            enabled = !isBackupBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, tint = primaryColor)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isBackupBusy) {
                                    stringResource(R.string.backup_processing)
                                } else {
                                    stringResource(R.string.backup_restore_btn)
                                },
                                color = onSurfaceColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (isBackupBusy) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = primaryColor,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.backup_processing),
                                    fontSize = 12.sp,
                                    color = mutedColor
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.backup_note),
                            fontSize = 11.sp,
                            color = mutedColor,
                            lineHeight = 16.sp
                        )
                    }
                }

                // === SUB-HALAMAN: TAMPILAN & TEMA ===
                SettingsPage.THEME -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        // === PANEL TEMA MODULAR (.auratheme) ===
                        Text(
                            text = stringResource(R.string.theme_modular_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.theme_modular_desc),
                            fontSize = 12.sp,
                            color = mutedColor
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { importThemeLauncher.launch(arrayOf("*/*")) },
                                enabled = !isThemeBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = primaryColor,
                                    contentColor = onPrimaryColor
                                )
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isThemeBusy) {
                                        stringResource(R.string.theme_processing)
                                    } else {
                                        stringResource(R.string.theme_import_btn)
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    activePage = SettingsPage.THEME_CATALOG
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = primaryColor, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.theme_catalog_btn),
                                    color = onSurfaceColor,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Pilihan Tema Bawaan (Reset)
                        val isDefaultActive = !activeThemePack.isExternal
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isDefaultActive) primaryColor.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    width = if (isDefaultActive) 1.5.dp else 1.dp,
                                    color = if (isDefaultActive) primaryColor else borderSubtle,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    AuraThemeManager.resetToDefault(context)
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.theme_reset_success)
                                        )
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Palette, contentDescription = null, tint = primaryColor, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.theme_default_title),
                                    color = onSurfaceColor,
                                    fontSize = 14.sp,
                                    fontWeight = if (isDefaultActive) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(R.string.theme_default_desc),
                                    color = mutedColor,
                                    fontSize = 11.sp
                                )
                            }
                            if (isDefaultActive) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = primaryColor)
                            }
                        }

                        // Daftar Tema Eksternal yang Terpasang
                        if (installedThemes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            installedThemes.forEach { meta ->
                                val isActive = activeThemePack.isExternal && activeThemePack.id == meta.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isActive) primaryColor.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .border(
                                            width = if (isActive) 1.5.dp else 1.dp,
                                            color = if (isActive) primaryColor else borderSubtle,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable {
                                            val ok = AuraThemeManager.applyTheme(context, meta.id)
                                            if (ok) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.theme_activated, meta.name)
                                                    )
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Thumbnail preview.webp
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            .border(1.dp, borderSubtle, RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (meta.previewFile != null && meta.previewFile.exists()) {
                                            AsyncImage(
                                                model = meta.previewFile,
                                                contentDescription = meta.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Palette,
                                                contentDescription = null,
                                                tint = primaryColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = meta.name,
                                            color = onSurfaceColor,
                                            fontSize = 14.sp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stringResource(R.string.theme_meta_info, meta.author, meta.version),
                                            color = mutedColor,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isActive) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = primaryColor,
                                            modifier = Modifier.padding(end = 4.dp)
                                        )
                                    }
                                    IconButton(onClick = { pendingDeleteTheme = meta }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.theme_delete_cd),
                                            tint = Color(0xFFFF6B6B),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                        HorizontalDivider(color = borderSubtle)
                        Spacer(modifier = Modifier.height(20.dp))

                        Text(
                            text = stringResource(R.string.theme_accent_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.theme_accent_desc),
                            fontSize = 12.sp,
                            color = mutedColor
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
                                        color = if (isSelected) accent.color else borderSubtle,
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
                                        .border(1.dp, onSurfaceColor.copy(alpha = 0.4f), CircleShape)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Text(
                                    text = stringResource(accent.labelRes),
                                    color = onSurfaceColor,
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
                            text = stringResource(R.string.theme_bg_title),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.theme_bg_desc),
                            fontSize = 12.sp,
                            color = mutedColor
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
                                        color = if (isSelected) primaryColor else borderSubtle,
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
                                    text = stringResource(bgMode.labelRes),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = primaryColor)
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
                            text = stringResource(R.string.lang_page_desc),
                            fontSize = 12.sp,
                            color = mutedColor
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
                                        if (isSelected) primaryColor.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) primaryColor else borderSubtle,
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
                                        color = onSurfaceColor,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = desc,
                                        color = mutedColor,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = primaryColor)
                                }
                            }
                        }
                    }
                }

                // === SUB-HALAMAN: SLEEP TIMER ===
                SettingsPage.SLEEP_TIMER -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = stringResource(R.string.sleep_page_desc),
                            fontSize = 12.sp,
                            color = mutedColor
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
                                        if (isSelected) primaryColor.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) primaryColor else borderSubtle,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        sleepTimerMinutes = minutes
                                        scope.launch {
                                            auraPrefs.setSleepTimerMinutes(minutes)
                                            snackbarHostState.showSnackbar(
                                                if (minutes != 0) {
                                                    context.getString(R.string.sleep_set_msg, label)
                                                } else {
                                                    context.getString(R.string.sleep_off_msg)
                                                }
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
                                    color = onSurfaceColor,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(Icons.Default.Check, null, tint = primaryColor)
                                }
                            }
                        }
                    }
                }

                // === SUB-HALAMAN: AUDIO & EFEK ===
                SettingsPage.AUDIO -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        val toggleAutoPlayBt: (Boolean) -> Unit = { next ->
                            autoPlayBluetooth = next
                            val args = Bundle().apply { putBoolean("enabled", next) }
                            sendCommand("SET_AUTO_PLAY_BLUETOOTH", args)
                            scope.launch {
                                auraPrefs.setAutoPlayBluetooth(next)
                                snackbarHostState.showSnackbar(
                                    if (next) context.getString(R.string.audio_bt_autoplay_on_msg)
                                    else context.getString(R.string.audio_bt_autoplay_off_msg)
                                )
                            }
                        }

                        AudioToggleCard(
                            icon = Icons.Default.BluetoothAudio,
                            title = stringResource(R.string.audio_bt_autoplay_title),
                            description = stringResource(R.string.audio_bt_autoplay_desc),
                            checked = autoPlayBluetooth,
                            onCheckedChange = toggleAutoPlayBt
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        val toggleSkipSilence: (Boolean) -> Unit = { next ->
                            skipSilenceEnabled = next
                            val args = Bundle().apply { putBoolean("enabled", next) }
                            sendCommand("SET_SKIP_SILENCE", args)
                            scope.launch {
                                auraPrefs.setSkipSilenceEnabled(next)
                                snackbarHostState.showSnackbar(
                                    if (next) context.getString(R.string.audio_skip_silence_on_msg)
                                    else context.getString(R.string.audio_skip_silence_off_msg)
                                )
                            }
                        }

                        AudioToggleCard(
                            icon = Icons.Default.FastForward,
                            title = stringResource(R.string.audio_skip_silence_title),
                            description = stringResource(R.string.audio_skip_silence_desc),
                            checked = skipSilenceEnabled,
                            onCheckedChange = toggleSkipSilence
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        val toggleVolumeNormalize: (Boolean) -> Unit = { next ->
                            volumeNormalizeEnabled = next
                            val args = Bundle().apply { putBoolean("enabled", next) }
                            sendCommand("SET_VOLUME_NORMALIZE", args)
                            scope.launch {
                                auraPrefs.setVolumeNormalizeEnabled(next)
                                snackbarHostState.showSnackbar(
                                    if (next) context.getString(R.string.audio_normalize_on_msg)
                                    else context.getString(R.string.audio_normalize_off_msg)
                                )
                            }
                        }

                        AudioToggleCard(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            title = stringResource(R.string.audio_normalize_title),
                            description = stringResource(R.string.audio_normalize_desc),
                            checked = volumeNormalizeEnabled,
                            onCheckedChange = toggleVolumeNormalize
                        )

                        Spacer(modifier = Modifier.height(20.dp))
                        HorizontalDivider(color = borderSubtle)
                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = stringResource(R.string.audio_reset_desc),
                            fontSize = 12.sp,
                            color = mutedColor
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = {
                                scope.launch {
                                    auraPrefs.resetAllEffects()
                                    snackbarHostState.showSnackbar(context.getString(R.string.audio_reset_msg))
                                }
                                onResetEffects()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Icon(Icons.Default.Refresh, null, tint = primaryColor)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.audio_reset_btn), color = onSurfaceColor)
                        }
                    }
                }

                // === SUB-HALAMAN: DIAGNOSTIK & LOG ERROR ===
                SettingsPage.DIAGNOSTICS -> {
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            text = stringResource(R.string.diag_page_desc),
                            fontSize = 12.sp,
                            color = mutedColor
                        )
                        Spacer(modifier = Modifier.height(14.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(errorLogContent))
                                    scope.launch {
                                        snackbarHostState.showSnackbar(context.getString(R.string.diag_copied_msg))
                                    }
                                },
                                enabled = errorLogContent.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(Icons.Default.ContentCopy, null, tint = primaryColor, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.diag_copy_btn), color = onSurfaceColor, fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    AuraErrorLogger.clearLogs(context)
                                    errorLogContent = ""
                                    scope.launch {
                                        snackbarHostState.showSnackbar(context.getString(R.string.diag_cleared_msg))
                                    }
                                },
                                enabled = errorLogContent.isNotBlank(),
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Icon(Icons.Default.Delete, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.diag_clear_btn), color = Color(0xFFFF6B6B), fontSize = 12.sp)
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
                                    stringResource(R.string.diag_empty)
                                } else {
                                    errorLogContent
                                },
                                color = if (errorLogContent.isBlank()) mutedColor else onSurfaceColor.copy(alpha = 0.85f),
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
                        title = stringResource(R.string.support_rate_title),
                        subtitle = stringResource(R.string.support_rate_subtitle),
                        onClick = { openPlayStoreRating() }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Share,
                        title = stringResource(R.string.support_share_title),
                        subtitle = stringResource(R.string.support_share_subtitle),
                        onClick = { shareApplication() }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Email,
                        title = stringResource(R.string.support_email_title),
                        subtitle = SUPPORT_EMAIL,
                        onClick = { sendFeedbackEmail() }
                    )
                }

                // === SUB-HALAMAN: PRIVASI & LEGAL ===
                SettingsPage.PRIVACY -> {
                    SettingsMenuItem(
                        icon = Icons.Default.PrivacyTip,
                        title = stringResource(R.string.privacy_policy_title),
                        subtitle = stringResource(R.string.privacy_policy_subtitle),
                        onClick = { showPrivacyDialog = true }
                    )
                    SettingsMenuItem(
                        icon = Icons.Default.Code,
                        iconTint = mutedColor,
                        title = stringResource(R.string.licenses_title),
                        subtitle = stringResource(R.string.licenses_subtitle),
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
                                Text(
                                    "AuraPlayer v$appVersion",
                                    color = onSurfaceColor,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = brandFont
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    stringResource(R.string.about_tagline),
                                    fontSize = 13.sp,
                                    color = mutedColor,
                                    fontFamily = bodyFont
                                )
                                Spacer(modifier = Modifier.height(24.dp))

                                Text(
                                    text = stringResource(R.string.about_created_by),
                                    fontSize = 12.sp,
                                    color = mutedColor,
                                    fontFamily = bodyFont
                                )
                                Text(
                                    text = "TEUKU FAUZI",
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = aboutFont,
                                    color = primaryColor,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.about_edition),
                                    fontSize = 13.sp,
                                    fontFamily = bodyFont,
                                    color = Color(0xFFFFD700),
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                SettingsPage.BATTERY -> Unit
                SettingsPage.THEME_CATALOG -> Unit
            }
        }
    }

    // === DIALOG SIMPAN BACKUP (UBAH NAMA & PILIH FOLDER) ===
    if (showExportDialog) {
        val folderDisplay = customBackupFolderUri?.let {
            BackupRestoreManager.extractFolderLabel(it)
        } ?: stringResource(R.string.backup_default_download)

        AlertDialog(
            onDismissRequest = { if (!isBackupBusy) showExportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.backup_dialog_save_title),
                    color = onSurfaceColor,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = backupFileName,
                        onValueChange = { backupFileName = it },
                        label = { Text(stringResource(R.string.backup_filename_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = onSurfaceColor,
                            unfocusedTextColor = onSurfaceColor,
                            focusedBorderColor = primaryColor
                        )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, borderSubtle, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.backup_location_label),
                            fontSize = 11.sp,
                            color = mutedColor,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = folderDisplay,
                            fontSize = 13.sp,
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = { pickFolderLauncher.launch(null) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = primaryColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.backup_pick_folder),
                                    fontSize = 12.sp,
                                    color = onSurfaceColor
                                )
                            }
                            if (customBackupFolderUri != null) {
                                TextButton(
                                    onClick = { customBackupFolderUri = null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.backup_reset_download),
                                        fontSize = 12.sp,
                                        color = mutedColor
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosenName = backupFileName
                        val targetTree = customBackupFolderUri
                        showExportDialog = false
                        scope.launch {
                            isBackupBusy = true
                            val result = if (targetTree != null) {
                                BackupRestoreManager.exportBackupToFolder(context, targetTree, chosenName)
                            } else {
                                BackupRestoreManager.exportBackupToDownloads(context, chosenName)
                            }
                            isBackupBusy = false
                            result.onSuccess { summary ->
                                snackbarHostState.showSnackbar(
                                    context.getString(
                                        R.string.backup_saved_snack,
                                        summary.savedLocation,
                                        summary.playlists,
                                        summary.favorites,
                                        summary.lyrics
                                    )
                                )
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    context.getString(
                                        R.string.backup_error_snack,
                                        err.message ?: "Error"
                                    )
                                )
                            }
                        }
                    },
                    enabled = !isBackupBusy && backupFileName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(
                        text = stringResource(R.string.backup_save_btn),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showExportDialog = false },
                    enabled = !isBackupBusy
                ) {
                    Text(stringResource(R.string.tag_cancel), color = mutedColor)
                }
            }
        )
    }

    // === DIALOG KONFIRMASI RESTORE ===
    pendingRestoreUri?.let { sourceUri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFFB74D)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.backup_restore_confirm_title),
                        color = onSurfaceColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Text(
                    text = stringResource(R.string.backup_restore_confirm_body),
                    color = onSurfaceColor.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreUri = null
                        scope.launch {
                            isBackupBusy = true
                            val result = BackupRestoreManager.restoreBackupFromUri(context, sourceUri)
                            if (result.isSuccess) {
                                syncPlaybackServiceAfterRestore()
                            }
                            isBackupBusy = false
                            result.onSuccess { summary ->
                                snackbarHostState.showSnackbar(
                                    context.getString(
                                        R.string.backup_restored_snack,
                                        summary.playlists,
                                        summary.favorites,
                                        summary.lyrics
                                    )
                                )
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar(
                                    context.getString(
                                        R.string.backup_restore_error_snack,
                                        err.message ?: "Error"
                                    )
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = primaryColor,
                        contentColor = onPrimaryColor
                    )
                ) {
                    Text(
                        text = stringResource(R.string.backup_restore_confirm_btn),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) {
                    Text(stringResource(R.string.tag_cancel), color = mutedColor)
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(stringResource(R.string.privacy_dialog_title), color = onSurfaceColor, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = stringResource(R.string.privacy_dialog_body, SUPPORT_EMAIL),
                        color = onSurfaceColor.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text(stringResource(R.string.action_close), color = primaryColor, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(intent) }
                }) {
                    Icon(Icons.Default.OpenInBrowser, null, tint = mutedColor, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.privacy_web_version), color = mutedColor)
                }
            }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(stringResource(R.string.licenses_title), color = onSurfaceColor, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = stringResource(R.string.licenses_dialog_body),
                        color = onSurfaceColor.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicensesDialog = false }) {
                    Text(stringResource(R.string.action_close), color = primaryColor, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    pendingDeleteTheme?.let { meta ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTheme = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFFFB74D))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.theme_delete_dialog_title),
                        color = onSurfaceColor,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Text(
                    text = stringResource(R.string.theme_delete_dialog_body, meta.name),
                    color = onSurfaceColor.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = meta
                        pendingDeleteTheme = null
                        AuraThemeManager.deleteTheme(context, target.id)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.theme_deleted, target.name)
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFF6B6B),
                        contentColor = Color.White
                    )
                ) {
                    Text(stringResource(R.string.theme_delete_btn), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTheme = null }) {
                    Text(stringResource(R.string.tag_cancel), color = mutedColor)
                }
            }
        )
    }
}

@Composable
private fun AudioToggleCard(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
    val borderSubtle = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, borderSubtle, RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(primaryColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = primaryColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = onSurfaceColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                color = mutedColor,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = onPrimaryColor,
                checkedTrackColor = primaryColor
            )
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
    val onSurfaceColor = MaterialTheme.colorScheme.onBackground
    val mutedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)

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
                color = onSurfaceColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = mutedColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = mutedColor
        )
    }
}
