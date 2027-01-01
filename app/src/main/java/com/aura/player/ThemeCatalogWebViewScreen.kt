package com.aura.player

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

const val AURA_THEME_FOLDER = "Aura Thema"

private suspend fun downloadAuraThemeToMusicFolder(
    context: Context,
    fileUrl: String,
    suggestedName: String? = null
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val rawName = suggestedName?.takeIf { it.isNotBlank() }
            ?: Uri.parse(fileUrl).lastPathSegment
            ?: "theme.auratheme"
        val cleanName = rawName
            .substringBefore("?")
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .let { if (it.endsWith(".auratheme", ignoreCase = true)) it else "$it.auratheme" }

        val conn = (URL(fileUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            connect()
        }
        if (conn.responseCode !in 200..299) {
            error("HTTP ${conn.responseCode}")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        if (bytes.isEmpty()) error("File tema kosong.")

        val relativeDir = "${Environment.DIRECTORY_MUSIC}/$AURA_THEME_FOLDER"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri("external")

            // Hapus duplikat dengan nama sama agar tidak menumpuk (1), (2), dst.
            val existingCursor = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf("$relativeDir/", cleanName),
                null
            )
            existingCursor?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    runCatching {
                        resolver.delete(Uri.withAppendedPath(collection, id.toString()), null, null)
                    }
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, cleanName)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: error("Gagal membuat file di $relativeDir.")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("Gagal menulis file tema.")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                AURA_THEME_FOLDER
            )
            if (!dir.exists()) dir.mkdirs()
            File(dir, cleanName).writeBytes(bytes)
        }

        cleanName
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ThemeCatalogWebViewScreen(
    url: String = "https://teukurafa.github.io/auraplayer-policy/themes.html",
    title: String = "Aura Thema Katalog",
    accentColor: Color = Color(0xFF00E5FF),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isDownloading by remember { mutableStateOf(false) }
    var showGuideDialog by remember { mutableStateOf(false) }

    val hexAccent = remember(accentColor) {
        String.format("%06X", (accentColor.value.toLong() ushr 32) and 0xFFFFFFL)
    }
    val finalUrl = remember(url, hexAccent) {
        if (url.contains("accent=")) url
        else if (url.contains("?")) "$url&accent=$hexAccent"
        else "$url?accent=$hexAccent"
    }

    fun triggerDownload(targetUrl: String, suggestedName: String? = null) {
        if (isDownloading) return
        isDownloading = true
        Toast.makeText(context, "Mengunduh tema...", Toast.LENGTH_SHORT).show()
        scope.launch {
            val res = downloadAuraThemeToMusicFolder(context, targetUrl, suggestedName)
            isDownloading = false
            res.onSuccess { savedName ->
                Toast.makeText(
                    context,
                    "Tersimpan di Music/$AURA_THEME_FOLDER/$savedName",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    "Gagal mengunduh tema: ${err.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        containerColor = Color(0xFF0B0E14),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B0E14)),
                navigationIcon = {
                    IconButton(onClick = {
                        val wv = webViewRef
                        if (wv != null && wv.canGoBack()) {
                            wv.goBack()
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Kembali",
                            tint = Color.White
                        )
                    }
                },
                title = {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    AuraInfoButton(
                        onClick = { showGuideDialog = true },
                        tint = accentColor
                    )
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Muat Ulang",
                            tint = accentColor
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.parseColor("#0B0E14"))
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            allowFileAccess = true
                            allowContentAccess = true
                            loadsImagesAutomatically = true
                            blockNetworkImage = false
                            useWideViewPort = false
                            loadWithOverviewMode = false
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            setSupportMultipleWindows(false)
                            javaScriptCanOpenWindowsAutomatically = false
                        }

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        setDownloadListener { dlUrl, _, _, _, _ ->
                            if (!dlUrl.isNullOrBlank()) {
                                triggerDownload(dlUrl)
                            }
                        }

                        // Semua preview & navigasi tetap di dalam aplikasi (tidak lempar ke Chrome)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (reqUrl.substringBefore("?").endsWith(".auratheme", ignoreCase = true)) {
                                    triggerDownload(reqUrl)
                                    return true
                                }
                                return false
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                            }

                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                    Toast.makeText(
                                        ctx,
                                        "JS Error: ${consoleMessage.message()}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                                return super.onConsoleMessage(consoleMessage)
                            }
                        }

                        loadUrl(finalUrl)
                        webViewRef = this
                    }
                },
                update = { view ->
                    if (view.url.isNullOrBlank()) {
                        view.loadUrl(finalUrl)
                    }
                }
            )

            if (loadProgress in 1..99 || isDownloading) {
                LinearProgressIndicator(
                    progress = { if (isDownloading) 0.5f else loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    color = accentColor,
                    trackColor = Color(0xFF141923)
                )
            }
        }
    }

    if (showGuideDialog) {
        AuraFeatureGuideDialog(
            topic = AuraGuideTopic.THEME_CATALOG,
            accentColor = accentColor,
            onDismiss = { showGuideDialog = false }
        )
    }
}
