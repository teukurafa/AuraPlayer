package com.aura.player

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File

private const val AURA_LYRIC_FOLDER = "Aura_Liryc"

private data class PendingLyricSave(
    val fileName: String,
    val mimeType: String,
    val content: String
)

private class AuraStudioJsBridge(
    private val onSaveTextFile: (fileName: String, mimeType: String, content: String) -> Unit,
    private val onCopyText: (text: String) -> Unit
) {
    @JavascriptInterface
    fun saveTextFile(fileName: String, mimeType: String, content: String): Boolean {
        onSaveTextFile(fileName, mimeType, content)
        return true
    }

    @JavascriptInterface
    fun copyText(text: String) {
        onCopyText(text)
    }
}

private fun saveLyricFileToDownloads(
    context: Context,
    fileName: String,
    mimeType: String,
    content: String
): Result<String> = runCatching {
    val safeName = fileName
        .replace(Regex("""[\\/:*?"<>|]"""), "_")
        .ifBlank { "auraplayer_lyrics.lrc" }
    val safeMime = mimeType.ifBlank { "text/plain" }
    val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/$AURA_LYRIC_FOLDER"

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI

        // Hapus file duplikat dengan nama sama agar tidak menumpuk (1), (2), dst.
        val existingCursor = resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf("$relativeDir/", safeName),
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
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, safeMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativeDir/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("Gagal membuat file di $relativeDir.")
        resolver.openOutputStream(uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Gagal menulis file lirik.")
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } else {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            AURA_LYRIC_FOLDER
        )
        if (!dir.exists()) dir.mkdirs()
        File(dir, safeName).writeText(content, Charsets.UTF_8)
    }

    safeName
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LyricMakerWebViewScreen(
    url: String = "https://teukurafa.github.io/auraplayer-policy/studio/?accent=A855F7",
    title: String = "Lyric Maker",
    accentColor: Color = Color(0xFFA855F7),
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var showGuideDialog by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<PendingLyricSave?>(null) }

    fun executeSave(fileName: String, mimeType: String, content: String) {
        val res = saveLyricFileToDownloads(context, fileName, mimeType, content)
        res.onSuccess { savedName ->
            Toast.makeText(
                context,
                "Tersimpan di Download/$AURA_LYRIC_FOLDER/$savedName",
                Toast.LENGTH_LONG
            ).show()
        }.onFailure { err ->
            Toast.makeText(
                context,
                "Gagal menyimpan file: ${err.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Minta izin penyimpanan otomatis khusus Android 9 ke bawah
    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingSave
        pendingSave = null
        if (granted && pending != null) {
            executeSave(pending.fileName, pending.mimeType, pending.content)
        } else if (!granted) {
            Toast.makeText(
                context,
                "Izin penyimpanan diperlukan untuk menyimpan lirik.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun triggerSave(fileName: String, mimeType: String, content: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPerm) {
                pendingSave = PendingLyricSave(fileName, mimeType, content)
                legacyPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        executeSave(fileName, mimeType, content)
    }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        filePathCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
        filePathCallback = null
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
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            webViewRef?.apply {
                removeJavascriptInterface("AuraBridge")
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
            Box(modifier = Modifier.fillMaxSize()) {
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
                                mediaPlaybackRequiresUserGesture = false
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                setSupportMultipleWindows(false)
                                javaScriptCanOpenWindowsAutomatically = false
                            }

                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            addJavascriptInterface(
                                AuraStudioJsBridge(
                                    onSaveTextFile = { name, mime, content ->
                                        post { triggerSave(name, mime, content) }
                                    },
                                    onCopyText = { text ->
                                        post {
                                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("AuraPlayer Lyrics", text))
                                            Toast.makeText(ctx, "Teks lirik disalin!", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ),
                                "AuraBridge"
                            )

                            // Semua navigasi dikunci di dalam WebView (tidak lempar ke Chrome)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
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

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    callback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    filePathCallback?.onReceiveValue(null)
                                    filePathCallback = callback
                                    val acceptTypes = fileChooserParams?.acceptTypes
                                        ?.filter { it.isNotBlank() }
                                        ?.toTypedArray()
                                        ?.ifEmpty { arrayOf("audio/*", "video/*") }
                                        ?: arrayOf("audio/*", "video/*")
                                    return runCatching {
                                        fileChooserLauncher.launch(acceptTypes)
                                        true
                                    }.getOrElse {
                                        filePathCallback = null
                                        false
                                    }
                                }
                            }

                            loadUrl(url)
                            webViewRef = this
                        }
                    },
                    update = { view ->
                        if (view.url.isNullOrBlank()) {
                            view.loadUrl(url)
                        }
                    }
                )

                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                        color = accentColor,
                        trackColor = Color(0xFF141923)
                    )
                }
            }
        }
    }

    if (showGuideDialog) {
        AuraFeatureGuideDialog(
            topic = AuraGuideTopic.LYRIC_MAKER,
            accentColor = accentColor,
            onDismiss = { showGuideDialog = false }
        )
    }
}
