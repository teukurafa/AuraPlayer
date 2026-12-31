package com.aura.player

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class KaraokeModelSpec(
    val id: String,
    val displayName: String,
    val badge: String,
    val description: String,
    val fileName: String,
    val approxSizeMb: Float,
    val downloadUrl: String,
    val fallbackUrl: String? = null,
    val isRecommended: Boolean = false,
    val dimF: Int,
    val dimT: Int,
    val nFft: Int,
    val compensate: Float,
    val outputsVocal: Boolean // true = output ONNX adalah Vokal; false = output ONNX adalah Instrumen
)

sealed class ModelDownloadState {
    object Idle : ModelDownloadState()
    data class Downloading(
        val modelId: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val percent: Int
    ) : ModelDownloadState()
    data class Success(val modelId: String, val file: File) : ModelDownloadState()
    data class Error(val modelId: String, val message: String) : ModelDownloadState()
}

object KaraokeModelCatalog {
    const val DEFAULT_MODEL_ID = "inst_hq_3"

    val models: List<KaraokeModelSpec> = listOf(
        KaraokeModelSpec(
            id = "mdxnet_3_9662",
            displayName = "Cepat (Hemat Memori)",
            badge = "Ringan",
            description = "Paling ringan dan cepat diproses di HP spesifikasi standar.",
            fileName = "UVR_MDXNET_3_9662.onnx",
            approxSizeMb = 28.0f,
            downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR_MDXNET_3_9662.onnx",
            dimF = 2048,
            dimT = 512,
            nFft = 6144,
            compensate = 1.035f,
            outputsVocal = true
        ),
        KaraokeModelSpec(
            id = "kara_2",
            displayName = "Karaoke Seimbang",
            badge = "Karaoke",
            description = "Dirancang khusus karaoke: vokal utama hilang, sedikit harmoni tetap natural.",
            fileName = "UVR_MDXNET_KARA_2.onnx",
            approxSizeMb = 52.8f,
            downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR_MDXNET_KARA_2.onnx",
            fallbackUrl = "https://huggingface.co/notabilia/uvr5-models/resolve/main/UVR_MDXNET_KARA_2.onnx",
            dimF = 2048,
            dimT = 256,
            nFft = 5120,
            compensate = 1.035f,
            outputsVocal = false
        ),
        KaraokeModelSpec(
            id = "inst_hq_4",
            displayName = "Tinggi (Alternatif HQ)",
            badge = "HQ",
            description = "Karakter instrumen rapat dan tebal, cocok untuk pop, rock, & akustik.",
            fileName = "UVR-MDX-NET-Inst_HQ_4.onnx",
            approxSizeMb = 56.3f,
            downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR-MDX-NET-Inst_HQ_4.onnx",
            dimF = 2560,
            dimT = 256,
            nFft = 5120,
            compensate = 1.019f,
            outputsVocal = false
        ),
        KaraokeModelSpec(
            id = "inst_hq_3",
            displayName = "Tinggi — Minus-One Bersih",
            badge = "Direkomendasikan",
            description = "Pemisahan vokal sangat bersih sementara bass, drum, dan melodi tetap utuh.",
            fileName = "UVR-MDX-NET-Inst_HQ_3.onnx",
            approxSizeMb = 63.7f,
            downloadUrl = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR-MDX-NET-Inst_HQ_3.onnx",
            fallbackUrl = "https://huggingface.co/Blane187/all_public_uvr_models/resolve/main/UVR-MDX-NET-Inst_HQ_3.onnx",
            isRecommended = true,
            dimF = 3072,
            dimT = 256,
            nFft = 7680,
            compensate = 1.021f,
            outputsVocal = false
        )
    )

    fun getById(id: String): KaraokeModelSpec {
        return models.firstOrNull { it.id == id } ?: models.first { it.id == DEFAULT_MODEL_ID }
    }
}

class KaraokeModelManager(context: Context) {

    private val modelsDir = File(context.applicationContext.filesDir, "karaoke_models").apply {
        if (!exists()) mkdirs()
    }

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    fun getModelFile(spec: KaraokeModelSpec): File = File(modelsDir, spec.fileName)

    fun isModelDownloaded(spec: KaraokeModelSpec): Boolean {
        val file = getModelFile(spec)
        return file.exists() && file.length() > 1_048_576L
    }

    fun getDownloadedModels(): List<KaraokeModelSpec> {
        return KaraokeModelCatalog.models.filter { isModelDownloaded(it) }
    }

    fun getTotalStorageUsedBytes(): Long {
        return modelsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".onnx") }
            ?.sumOf { it.length() } ?: 0L
    }

    fun deleteModel(spec: KaraokeModelSpec): Boolean {
        val target = getModelFile(spec)
        val temp = File(modelsDir, "${spec.fileName}.part")
        if (temp.exists()) temp.delete()
        return if (target.exists()) target.delete() else false
    }

    fun resetState() {
        _downloadState.value = ModelDownloadState.Idle
    }

    suspend fun downloadModel(
        spec: KaraokeModelSpec,
        onProgress: ((percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val targetFile = getModelFile(spec)
        if (isModelDownloaded(spec)) {
            _downloadState.value = ModelDownloadState.Success(spec.id, targetFile)
            return@withContext Result.success(targetFile)
        }

        val urlsToTry = listOfNotNull(spec.downloadUrl, spec.fallbackUrl)
        var lastError: Exception? = null

        for (urlStr in urlsToTry) {
            val tempFile = File(modelsDir, "${spec.fileName}.part")
            if (tempFile.exists()) tempFile.delete()

            var connection: HttpURLConnection? = null
            try {
                _downloadState.value = ModelDownloadState.Downloading(
                    modelId = spec.id,
                    downloadedBytes = 0L,
                    totalBytes = (spec.approxSizeMb * 1024L * 1024L).toLong(),
                    percent = 0
                )

                connection = openConnectionWithRedirects(urlStr)
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code saat mengunduh model")
                }

                val contentLength = connection.contentLengthLong
                    .takeIf { it > 0L }
                    ?: (spec.approxSizeMb * 1024L * 1024L).toLong()

                var downloaded = 0L
                var lastReportedPct = -1

                connection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val pct = if (contentLength > 0L) {
                                ((downloaded * 100L) / contentLength).toInt().coerceIn(0, 99)
                            } else 0

                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                _downloadState.value = ModelDownloadState.Downloading(
                                    modelId = spec.id,
                                    downloadedBytes = downloaded,
                                    totalBytes = contentLength,
                                    percent = pct
                                )
                                onProgress?.invoke(pct, downloaded, contentLength)
                            }
                        }
                        output.flush()
                    }
                }

                if (tempFile.length() < 1_048_576L) {
                    throw IllegalStateException("File hasil unduhan terlalu kecil atau tidak lengkap")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                onProgress?.invoke(100, downloaded, downloaded)
                _downloadState.value = ModelDownloadState.Success(spec.id, targetFile)
                return@withContext Result.success(targetFile)
            } catch (e: CancellationException) {
                if (tempFile.exists()) tempFile.delete()
                _downloadState.value = ModelDownloadState.Idle
                throw e
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                lastError = e
            } finally {
                connection?.disconnect()
            }
        }

        val errMsg = lastError?.message ?: "Gagal mengunduh model AI"
        _downloadState.value = ModelDownloadState.Error(spec.id, errMsg)
        Result.failure(lastError ?: IllegalStateException(errMsg))
    }

    private fun openConnectionWithRedirects(startUrl: String, maxRedirects: Int = 5): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "AuraPlayer-Android/1.0")
            }
            val status = conn.responseCode
            if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 || status == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect tanpa header Location")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            return conn
        }
        throw IllegalStateException("Terlalu banyak redirect saat mengunduh model")
    }
}
