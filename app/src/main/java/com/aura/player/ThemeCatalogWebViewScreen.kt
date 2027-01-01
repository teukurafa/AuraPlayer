package com.aura.player

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

const val AURA_THEME_FOLDER = "Aura Thema"

private data class ThemePreviewState(
    val urls: List<String>,
    val captions: List<String>,
    val initialIndex: Int
)

private class AuraThemeJsBridge(
    private val onOpenPreview: (urls: List<String>, captions: List<String>, index: Int) -> Unit
) {
    @JavascriptInterface
    fun openPreview(urlsJson: String, captionsJson: String, index: Int) {
        runCatching {
            val urlsArr = JSONArray(urlsJson)
            val capsArr = JSONArray(captionsJson)
            val urls = List(urlsArr.length()) { urlsArr.optString(it) }.filter { it.isNotBlank() }
            val captions = List(urls.size) { capsArr.optString(it) }
            if (urls.isNotEmpty()) {
                val safeIdx = index.coerceIn(0, urls.lastIndex)
                onOpenPreview(urls, captions, safeIdx)
            }
        }
    }
}

private suspend fun loadPreviewBitmap(imageUrl: String): Result<ImageBitmap> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AuraPlayer/1.0")
            connect()
        }
        if (conn.responseCode !in 200..299) {
            error("HTTP ${conn.responseCode}")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Format gambar tidak terbaca")
        bmp.asImageBitmap()
    }
}

private suspend fun downloadAuraThemeToDownloadsFolder(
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

        val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/$AURA_THEME_FOLDER"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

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
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativeDir/")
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
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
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
    var isRefreshing by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var showGuideDialog by remember { mutableStateOf(false) }
    var previewState by remember { mutableStateOf<ThemePreviewState?>(null) }
    var pendingDownload by remember { mutableStateOf<Pair<String, String?>?>(null) }

    val hexAccent = remember(accentColor) {
        String.format("%06X", (accentColor.value.toLong() ushr 32) and 0xFFFFFFL)
    }
    val finalUrl = remember(url, hexAccent) {
        if (url.contains("accent=")) url
        else if (url.contains("?")) "$url&accent=$hexAccent"
        else "$url?accent=$hexAccent"
    }

    fun executeDownload(targetUrl: String, suggestedName: String? = null) {
        if (isDownloading) return
        isDownloading = true
        Toast.makeText(context, "Mengunduh tema...", Toast.LENGTH_SHORT).show()
        scope.launch {
            val res = downloadAuraThemeToDownloadsFolder(context, targetUrl, suggestedName)
            isDownloading = false
            res.onSuccess { savedName ->
                Toast.makeText(
                    context,
                    "Tersimpan di Download/$AURA_THEME_FOLDER/$savedName",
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

    // Minta izin penyimpanan otomatis khusus Android 9 ke bawah
    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownload
        pendingDownload = null
        if (granted && pending != null) {
            executeDownload(pending.first, pending.second)
        } else if (!granted) {
            Toast.makeText(
                context,
                "Izin penyimpanan diperlukan untuk mengunduh tema.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun triggerDownload(targetUrl: String, suggestedName: String? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                pendingDownload = targetUrl to suggestedName
                legacyPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        executeDownload(targetUrl, suggestedName)
    }

    BackHandler {
        when {
            previewState != null -> previewState = null
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
            else -> onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                removeJavascriptInterface("AuraThemeBridge")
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
                }
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                webViewRef?.clearCache(true)
                webViewRef?.reload()
            },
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
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            setSupportMultipleWindows(false)
                            javaScriptCanOpenWindowsAutomatically = false
                        }

                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        addJavascriptInterface(
                            AuraThemeJsBridge { urls, captions, idx ->
                                post {
                                    previewState = ThemePreviewState(urls, captions, idx)
                                }
                            },
                            "AuraThemeBridge"
                        )

                        setDownloadListener { dlUrl, _, _, _, _ ->
                            if (!dlUrl.isNullOrBlank()) {
                                triggerDownload(dlUrl)
                            }
                        }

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

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isRefreshing = false
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                                if (newProgress >= 100) {
                                    isRefreshing = false
                                }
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

    previewState?.let { state ->
        ThemeFullScreenPreviewDialog(
            state = state,
            accentColor = accentColor,
            onDismiss = { previewState = null }
        )
    }

    if (showGuideDialog) {
        AuraFeatureGuideDialog(
            topic = AuraGuideTopic.THEME_CATALOG,
            accentColor = accentColor,
            onDismiss = { showGuideDialog = false }
        )
    }
}

@Composable
private fun ThemeFullScreenPreviewDialog(
    state: ThemePreviewState,
    accentColor: Color,
    onDismiss: () -> Unit
) {
    var currentIndex by remember(state) { mutableIntStateOf(state.initialIndex) }
    val currentUrl = state.urls.getOrNull(currentIndex).orEmpty()
    val currentCaption = state.captions.getOrNull(currentIndex).orEmpty()

    val bitmapCache = remember(state) { mutableMapOf<String, ImageBitmap>() }
    var currentBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var scale by remember(currentIndex) { mutableFloatStateOf(1f) }
    var offsetX by remember(currentIndex) { mutableFloatStateOf(0f) }
    var offsetY by remember(currentIndex) { mutableFloatStateOf(0f) }

    LaunchedEffect(currentUrl) {
        if (currentUrl.isBlank()) {
            currentBitmap = null
            isLoading = false
            errorMsg = "URL gambar kosong."
            return@LaunchedEffect
        }
        val cached = bitmapCache[currentUrl]
        if (cached != null) {
            currentBitmap = cached
            isLoading = false
            errorMsg = null
            return@LaunchedEffect
        }
        isLoading = true
        errorMsg = null
        currentBitmap = null
        val res = loadPreviewBitmap(currentUrl)
        isLoading = false
        res.onSuccess { bmp ->
            bitmapCache[currentUrl] = bmp
            currentBitmap = bmp
        }.onFailure { err ->
            errorMsg = "Gagal memuat gambar (${err.message})"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF505070B))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Area Gambar Layar Penuh + Pinch-to-Zoom
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 72.dp)
                    .pointerInput(currentIndex) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            if (newScale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> {
                        CircularProgressIndicator(color = accentColor)
                    }
                    errorMsg != null -> {
                        Text(
                            text = errorMsg.orEmpty(),
                            color = Color(0xFFF87171),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                    currentBitmap != null -> {
                        Image(
                            bitmap = currentBitmap!!,
                            contentDescription = currentCaption,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(12.dp))
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offsetX,
                                    translationY = offsetY
                                )
                        )
                    }
                }
            }

            // Tombol Panah Kiri (Tengah Samping Kiri)
            if (state.urls.size > 1) {
                IconButton(
                    onClick = {
                        currentIndex = (currentIndex - 1 + state.urls.size) % state.urls.size
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 10.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xB31F2430))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Sebelumnya",
                        tint = accentColor
                    )
                }

                // Tombol Panah Kanan (Tengah Samping Kanan)
                IconButton(
                    onClick = {
                        currentIndex = (currentIndex + 1) % state.urls.size
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xB31F2430))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Berikutnya",
                        tint = accentColor
                    )
                }
            }

            // Header: Indikator 1 / 3 & Tombol Tutup
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color(0xFF1F2430),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "${currentIndex + 1} / ${state.urls.size}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1F2430))
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Tutup Preview",
                        tint = Color.White
                    )
                }
            }

            // Footer: Caption saja
            if (currentCaption.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = currentCaption,
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
