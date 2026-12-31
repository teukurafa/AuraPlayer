package com.aura.player

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class SeparatedTrackResult(
    val songFolderName: String,
    val instrumentalUri: Uri,
    val vocalUri: Uri?,
    val fromCache: Boolean,
    val detectedAsKaraoke: Boolean = false
)

class VocalSeparatorEngine(private val context: Context) {

    companion object {
        const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2
        private const val HOP_LENGTH = 1024
        private const val MARGIN_SAMPLES = 44100 // 1 detik overlap untuk mencegah sambungan kasar
        const val ROOT_KARAOKE_FOLDER = "AuraPlayer_Karaoke"

        private val KARAOKE_KEYWORDS = listOf(
            "karaoke",
            "minus one",
            "minusone",
            "minus_one",
            "minus-one",
            "instrumental",
            "instrumen",
            "off vocal",
            "off_vocal",
            "no vocal",
            "no_vocal",
            "backing track",
            "backing_track"
        )

        fun sanitizeFolderName(rawTitle: String): String {
            val cleaned = rawTitle
                .replace(Regex("[\\\\/:*?\"<>|]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(60)
            return cleaned.ifBlank { "Lagu_Karaoke" }
        }

        fun relativeFolderFor(songTitle: String): String {
            val safe = sanitizeFolderName(songTitle)
            return "${Environment.DIRECTORY_MUSIC}/$ROOT_KARAOKE_FOLDER/$safe"
        }
    }

    /**
     * Cek apakah hasil pemisahan (instrumen.wav) sudah tersedia di folder publik:
     * Music/AuraPlayer_Karaoke/<Judul Lagu>/instrumen.wav
     */
    fun findExistingSeparatedTrack(songTitle: String): SeparatedTrackResult? {
        val safeFolder = sanitizeFolderName(songTitle)
        val instUri = findPublicAudioUri(safeFolder, "instrumen.wav") ?: return null
        val vocalUri = findPublicAudioUri(safeFolder, "vokal.wav")
        return SeparatedTrackResult(
            songFolderName = safeFolder,
            instrumentalUri = instUri,
            vocalUri = vocalUri,
            fromCache = true,
            detectedAsKaraoke = false
        )
    }

    /**
     * Deteksi cepat apakah file yang dipilih sudah berupa karaoke/instrumental (tanpa vokal utama).
     * Lapis 1: Kata kunci nama/judul.
     * Lapis 2: Analisis rasio energi kanal tengah (Mid/Side) pada pita vokal (300–3400 Hz).
     */
    suspend fun detectIfAlreadyKaraoke(uri: Uri, songTitle: String): Boolean = withContext(Dispatchers.IO) {
        val lowerTitle = songTitle.lowercase()
        val lowerPath = (uri.lastPathSegment ?: "").lowercase()
        if (KARAOKE_KEYWORDS.any { lowerTitle.contains(it) || lowerPath.contains(it) }) {
            return@withContext true
        }
        return@withContext runCatching { analyzeAudioIsLikelyInstrumental(uri) }.getOrDefault(false)
    }

    private fun analyzeAudioIsLikelyInstrumental(uri: Uri): Boolean {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            return false
        }

        extractor.selectTrack(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        if (channelCount < 2) {
            extractor.release()
            return false
        }
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else 0L
        if (durationUs < 15_000_000L) {
            extractor.release()
            return false
        }

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        // Filter HP 300 Hz & LP 3400 Hz sederhana (one-pole) untuk pita vokal
        val hpAlpha = (1.0 / (1.0 + (2.0 * PI * 300.0 / sampleRate))).toFloat()
        val lpAlpha = ((2.0 * PI * 3400.0 / sampleRate) / (1.0 + (2.0 * PI * 3400.0 / sampleRate))).toFloat()

        val probePoints = listOf(0.25, 0.45, 0.65)
        var quietVocalWindows = 0
        var checkedWindows = 0

        try {
            val info = MediaCodec.BufferInfo()
            for (ratio in probePoints) {
                val targetUs = (durationUs * ratio).toLong()
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var midEnergy = 0.0
                var sideEnergy = 0.0
                var samples = 0
                val maxSamples = sampleRate * 2 // sampel 2 detik per titik

                var hpPrevIn = 0f; var hpPrevOut = 0f; var lpPrev = 0f
                var sideHpPrevIn = 0f; var sideHpPrevOut = 0f; var sideLpPrev = 0f
                var done = false
                var attempts = 0

                while (!done && samples < maxSamples && attempts < 120) {
                    attempts++
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val shortBuf = outBuf.asShortBuffer()
                        while (shortBuf.remaining() >= channelCount && samples < maxSamples) {
                            val l = shortBuf.get() / 32768f
                            val r = shortBuf.get() / 32768f
                            for (e in 2 until channelCount) shortBuf.get()

                            val mid = (l + r) * 0.5f
                            val side = (l - r) * 0.5f

                            hpPrevOut = hpAlpha * (hpPrevOut + mid - hpPrevIn)
                            hpPrevIn = mid
                            lpPrev += lpAlpha * (hpPrevOut - lpPrev)

                            sideHpPrevOut = hpAlpha * (sideHpPrevOut + side - sideHpPrevIn)
                            sideHpPrevIn = side
                            sideLpPrev += lpAlpha * (sideHpPrevOut - sideLpPrev)

                            midEnergy += (lpPrev * lpPrev).toDouble()
                            sideEnergy += (sideLpPrev * sideLpPrev).toDouble()
                            samples++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true
                    }
                }

                if (samples >= sampleRate / 2) {
                    val midRms = sqrt(midEnergy / samples)
                    val sideRms = sqrt(sideEnergy / samples)
                    checkedWindows++
                    // Jika sinyal kanal samping (stereo instrumen) kuat sementara pita tengah sangat tipis
                    if (sideRms > 0.015 && midRms < sideRms * 0.72) {
                        quietVocalWindows++
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        return checkedWindows >= 2 && quietVocalWindows >= 2
    }

    suspend fun separate(
        sourceUri: Uri,
        songTitle: String,
        modelFile: File,
        spec: KaraokeModelSpec,
        onProgress: (percent: Int, stage: String) -> Unit
    ): Result<SeparatedTrackResult> = withContext(Dispatchers.Default) {
        findExistingSeparatedTrack(songTitle)?.let {
            onProgress(100, "Memuat hasil minus-one dari Music/${ROOT_KARAOKE_FOLDER}/${it.songFolderName}...")
            return@withContext Result.success(it)
        }

        if (!modelFile.exists()) {
            return@withContext Result.failure(IllegalStateException("File model AI tidak ditemukan."))
        }

        val safeFolder = sanitizeFolderName(songTitle)
        val tmpDir = File(context.cacheDir, "karaoke_tmp").apply { if (!exists()) mkdirs() }
        val instTmp = File(tmpDir, "instrumen_tmp.wav")
        val vocalTmp = File(tmpDir, "vokal_tmp.wav")

        var ortSession: OrtSession? = null
        try {
            onProgress(3, "Membaca & mendekode audio lagu...")
            val (origL, origR, origSampleRate) = decodeToStereoFloat(sourceUri)
            coroutineContext.ensureActive()

            val left = if (origSampleRate == SAMPLE_RATE) origL else resampleLinear(origL, origSampleRate, SAMPLE_RATE)
            val right = if (origSampleRate == SAMPLE_RATE) origR else resampleLinear(origR, origSampleRate, SAMPLE_RATE)
            val totalSamples = min(left.size, right.size)
            if (totalSamples < SAMPLE_RATE) {
                return@withContext Result.failure(IllegalStateException("Durasi audio terlalu singkat."))
            }

            onProgress(10, "Menyiapkan mesin ONNX Runtime (${spec.displayName})...")
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            }
            ortSession = env.createSession(modelFile.absolutePath, opts)

            // Gunakan parameter resmi model dari KaraokeModelCatalog (dimF, dimT, nFft, compensate)
            val inputName = ortSession.inputNames.first()
            val inputInfo = ortSession.inputInfo[inputName]?.info
            val shape = (inputInfo as? ai.onnxruntime.TensorInfo)?.shape
            val dimF = shape?.getOrNull(2)?.toInt()?.takeIf { it > 0 } ?: spec.dimF
            val dimT = shape?.getOrNull(3)?.toInt()?.takeIf { it > 0 } ?: spec.dimT
            val nFft = spec.nFft
            val chunkSamples = (dimT - 1) * HOP_LENGTH

            val window = createHannWindow(nFft)
            val fft = Radix2OrMixedFft(nFft)

            val outPrimaryL = FloatArray(totalSamples)
            val outPrimaryR = FloatArray(totalSamples)

            val step = (chunkSamples - MARGIN_SAMPLES * 2).coerceAtLeast(HOP_LENGTH * 32)
            val totalChunks = ((totalSamples + step - 1) / step).coerceAtLeast(1)

            val specInput = FloatArray(4 * dimF * dimT)
            val inputShape = longArrayOf(1L, 4L, dimF.toLong(), dimT.toLong())

            var chunkIdx = 0
            var pos = 0
            while (pos < totalSamples) {
                coroutineContext.ensureActive()

                val chunkStart = (pos - MARGIN_SAMPLES).coerceAtLeast(0)
                val chunkL = FloatArray(chunkSamples)
                val chunkR = FloatArray(chunkSamples)
                val copyLen = min(chunkSamples, totalSamples - chunkStart)
                System.arraycopy(left, chunkStart, chunkL, 0, copyLen)
                System.arraycopy(right, chunkStart, chunkR, 0, copyLen)

                // 1. STFT ke tensor [1, 4, dimF, dimT]
                specInput.fill(0f)
                stftToMdxTensor(chunkL, chunkR, nFft, dimF, dimT, window, fft, specInput)

                // 2. Inferensi ONNX Runtime
                val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(specInput), inputShape)
                val outArray: FloatArray
                try {
                    ortSession.run(mapOf(inputName to tensor)).use { results ->
                        val outTensor = results[0] as OnnxTensor
                        val fb = outTensor.floatBuffer
                        outArray = FloatArray(fb.remaining())
                        fb.get(outArray)
                    }
                } finally {
                    tensor.close()
                }

                // 3. iSTFT kembali ke audio stereo + kompensasi gain resmi model
                val (sepL, sepR) = istftFromMdxTensor(
                    outArray, nFft, dimF, dimT, chunkSamples, window, fft, spec.compensate
                )

                // 4. Salin bagian tengah (hindari tepi margin) ke output akhir
                val validStart = if (pos == 0) 0 else MARGIN_SAMPLES
                val validLen = min(step, totalSamples - pos)
                for (i in 0 until validLen) {
                    val srcIdx = validStart + i
                    val dstIdx = pos + i
                    if (srcIdx < sepL.size && dstIdx < totalSamples) {
                        outPrimaryL[dstIdx] = sepL[srcIdx]
                        outPrimaryR[dstIdx] = sepR[srcIdx]
                    }
                }

                chunkIdx++
                val pct = 12 + ((chunkIdx * 76) / totalChunks).coerceIn(0, 76)
                onProgress(pct, "Memisahkan vokal... ($chunkIdx/$totalChunks)")
                pos += step
            }

            // Tutup sesi ONNX lebih awal agar RAM langsung lega
            runCatching { ortSession?.close() }
            ortSession = null

            // Tulis sesuai stem asli model agar instrumen.wav SELALU musik minus-one
            // dan vokal.wav SELALU vokal terpisah!
            if (spec.outputsVocal) {
                onProgress(90, "Menyimpan vokal.wav...")
                writeWav16BitStereo(vocalTmp, outPrimaryL, outPrimaryR, SAMPLE_RATE)

                onProgress(94, "Menyimpan instrumen.wav...")
                writeWav16BitStereoDiff(instTmp, left, right, outPrimaryL, outPrimaryR, SAMPLE_RATE)
            } else {
                onProgress(90, "Menyimpan instrumen.wav...")
                writeWav16BitStereo(instTmp, outPrimaryL, outPrimaryR, SAMPLE_RATE)

                onProgress(94, "Menyimpan vokal.wav...")
                writeWav16BitStereoDiff(vocalTmp, left, right, outPrimaryL, outPrimaryR, SAMPLE_RATE)
            }

            onProgress(97, "Memindahkan ke Music/$ROOT_KARAOKE_FOLDER/$safeFolder...")
            val instUri = saveWavToPublicFolder(instTmp, safeFolder, "instrumen.wav")
            val vocalUri = saveWavToPublicFolder(vocalTmp, safeFolder, "vokal.wav")

            instTmp.delete()
            vocalTmp.delete()

            onProgress(100, "Selesai! Instrumen & vokal tersimpan.")
            Result.success(
                SeparatedTrackResult(
                    songFolderName = safeFolder,
                    instrumentalUri = instUri,
                    vocalUri = vocalUri,
                    fromCache = false,
                    detectedAsKaraoke = false
                )
            )
        } catch (e: Exception) {
            instTmp.delete()
            vocalTmp.delete()
            Result.failure(e)
        } finally {
            runCatching { ortSession?.close() }
        }
    }

    private fun saveWavToPublicFolder(source: File, songFolderName: String, fileName: String): Uri {
        val relativePath = "${Environment.DIRECTORY_MUSIC}/$ROOT_KARAOKE_FOLDER/$songFolderName"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            // Hapus versi lama dengan nama persis sama jika sedang proses ulang
            findPublicAudioUri(songFolderName, fileName)?.let { old ->
                runCatching { resolver.delete(old, null, null) }
            }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat $fileName di MediaStore.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "$ROOT_KARAOKE_FOLDER/$songFolderName"
            ).apply { if (!exists()) mkdirs() }
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            Uri.fromFile(dest)
        }
    }

    private fun findPublicAudioUri(songFolderName: String, fileName: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val targetRel = "${Environment.DIRECTORY_MUSIC}/$ROOT_KARAOKE_FOLDER/$songFolderName/"
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.RELATIVE_PATH
            )
            val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND ${MediaStore.Audio.Media.RELATIVE_PATH} = ?"
            val args = arrayOf(fileName, targetRel)
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toString())
                } else null
            }
        } else {
            val f = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "$ROOT_KARAOKE_FOLDER/$songFolderName/$fileName"
            )
            if (f.exists() && f.length() > 44L) Uri.fromFile(f) else null
        }
    }

    /**
     * Buffer primitif pengganti ArrayList<Float> untuk mencegah boxing objek Float
     * dan mengurangi penggunaan memori hingga ~5x lebih hemat.
     */
    private class FloatList(initialCapacity: Int = 65536) {
        private var data = FloatArray(initialCapacity.coerceAtLeast(1024))
        var size: Int = 0
            private set

        fun add(value: Float) {
            if (size >= data.size) {
                val grow = (data.size / 2).coerceIn(65536, 1_000_000)
                data = data.copyOf(data.size + grow)
            }
            data[size++] = value
        }

        fun toFloatArray(): FloatArray = if (size == data.size) data else data.copyOf(size)
    }

    private fun decodeToStereoFloat(uri: Uri): Triple<FloatArray, FloatArray, Int> {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)

        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        require(trackIndex >= 0 && format != null) { "Track audio tidak ditemukan di file." }

        extractor.selectTrack(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val pcmL = FloatList(sampleRate * 30)
        val pcmR = FloatList(sampleRate * 30)
        val info = MediaCodec.BufferInfo()
        var sawInputEOS = false
        var sawOutputEOS = false

        try {
            while (!sawOutputEOS) {
                if (!sawInputEOS) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEOS = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)!!
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    outBuf.order(ByteOrder.LITTLE_ENDIAN)

                    val shortBuf = outBuf.asShortBuffer()
                    if (channelCount >= 2) {
                        while (shortBuf.remaining() >= channelCount) {
                            pcmL.add(shortBuf.get() / 32768f)
                            pcmR.add(shortBuf.get() / 32768f)
                            for (extra in 2 until channelCount) shortBuf.get()
                        }
                    } else {
                        while (shortBuf.hasRemaining()) {
                            val s = shortBuf.get() / 32768f
                            pcmL.add(s)
                            pcmR.add(s)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEOS = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        return Triple(pcmL.toFloatArray(), pcmR.toFloatArray(), sampleRate)
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (srcRate == dstRate || input.isEmpty()) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.lastIndex)
            val next = (idx + 1).coerceIn(0, input.lastIndex)
            val frac = (pos - idx).toFloat()
            out[i] = input[idx] * (1f - frac) + input[next] * frac
        }
        return out
    }

    private fun createHannWindow(size: Int): FloatArray {
        return FloatArray(size) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / size))).toFloat()
        }
    }

    private fun stftToMdxTensor(
        left: FloatArray,
        right: FloatArray,
        nFft: Int,
        dimF: Int,
        dimT: Int,
        window: FloatArray,
        fft: Radix2OrMixedFft,
        outTensor: FloatArray
    ) {
        val half = nFft / 2
        val realL = FloatArray(nFft)
        val imagL = FloatArray(nFft)
        val realR = FloatArray(nFft)
        val imagR = FloatArray(nFft)
        val planeSize = dimF * dimT

        for (t in 0 until dimT) {
            val center = t * HOP_LENGTH
            for (i in 0 until nFft) {
                val srcIdx = center + i - half
                val w = window[i]
                realL[i] = if (srcIdx in left.indices) left[srcIdx] * w else 0f
                realR[i] = if (srcIdx in right.indices) right[srcIdx] * w else 0f
                imagL[i] = 0f
                imagR[i] = 0f
            }
            fft.transform(realL, imagL, inverse = false)
            fft.transform(realR, imagR, inverse = false)

            val bins = min(dimF, nFft / 2 + 1)
            for (f in 0 until bins) {
                val offset = f * dimT + t
                outTensor[offset] = realL[f]
                outTensor[planeSize + offset] = imagL[f]
                outTensor[planeSize * 2 + offset] = realR[f]
                outTensor[planeSize * 3 + offset] = imagR[f]
            }
        }
    }

    private fun istftFromMdxTensor(
        tensor: FloatArray,
        nFft: Int,
        dimF: Int,
        dimT: Int,
        outputLength: Int,
        window: FloatArray,
        fft: Radix2OrMixedFft,
        compensate: Float
    ): Pair<FloatArray, FloatArray> {
        val half = nFft / 2
        val outL = FloatArray(outputLength)
        val outR = FloatArray(outputLength)
        val winSum = FloatArray(outputLength)
        val realL = FloatArray(nFft)
        val imagL = FloatArray(nFft)
        val realR = FloatArray(nFft)
        val imagR = FloatArray(nFft)
        val planeSize = dimF * dimT
        val bins = min(dimF, nFft / 2 + 1)

        for (t in 0 until dimT) {
            realL.fill(0f); imagL.fill(0f)
            realR.fill(0f); imagR.fill(0f)
            for (f in 0 until bins) {
                val offset = f * dimT + t
                val rL = tensor.getOrElse(offset) { 0f }
                val iL = tensor.getOrElse(planeSize + offset) { 0f }
                val rR = tensor.getOrElse(planeSize * 2 + offset) { 0f }
                val iR = tensor.getOrElse(planeSize * 3 + offset) { 0f }

                realL[f] = rL; imagL[f] = iL
                realR[f] = rR; imagR[f] = iR
                if (f in 1 until (nFft / 2)) {
                    realL[nFft - f] = rL; imagL[nFft - f] = -iL
                    realR[nFft - f] = rR; imagR[nFft - f] = -iR
                }
            }
            fft.transform(realL, imagL, inverse = true)
            fft.transform(realR, imagR, inverse = true)

            val center = t * HOP_LENGTH
            for (i in 0 until nFft) {
                val dstIdx = center + i - half
                if (dstIdx in 0 until outputLength) {
                    val w = window[i]
                    outL[dstIdx] += realL[i] * w
                    outR[dstIdx] += realR[i] * w
                    winSum[dstIdx] += w * w
                }
            }
        }

        for (i in 0 until outputLength) {
            val norm = if (winSum[i] > 1e-6f) winSum[i] else 1f
            outL[i] = ((outL[i] / norm) * compensate).coerceIn(-1f, 1f)
            outR[i] = ((outR[i] / norm) * compensate).coerceIn(-1f, 1f)
        }
        return outL to outR
    }

    private fun writeWav16BitStereo(file: File, left: FloatArray, right: FloatArray, sampleRate: Int) {
        val numSamples = min(left.size, right.size)
        val dataSize = numSamples * CHANNELS * 2
        val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(CHANNELS.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * CHANNELS * 2)
        buffer.putShort((CHANNELS * 2).toShort())
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)

        FileOutputStream(file).use { out ->
            out.write(buffer.array())
            val chunk = ByteBuffer.allocate(16 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numSamples) {
                chunk.putShort((left[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                chunk.putShort((right[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                if (chunk.remaining() < 4) {
                    out.write(chunk.array(), 0, chunk.position())
                    chunk.clear()
                }
            }
            if (chunk.position() > 0) {
                out.write(chunk.array(), 0, chunk.position())
            }
        }
    }

    private fun writeWav16BitStereoDiff(
        file: File,
        origL: FloatArray,
        origR: FloatArray,
        primaryL: FloatArray,
        primaryR: FloatArray,
        sampleRate: Int
    ) {
        val numSamples = min(min(origL.size, origR.size), min(primaryL.size, primaryR.size))
        val dataSize = numSamples * CHANNELS * 2
        val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(CHANNELS.toShort())
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * CHANNELS * 2)
        buffer.putShort((CHANNELS * 2).toShort())
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)

        FileOutputStream(file).use { out ->
            out.write(buffer.array())
            val chunk = ByteBuffer.allocate(16 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numSamples) {
                val dL = (origL[i] - primaryL[i]).coerceIn(-1f, 1f)
                val dR = (origR[i] - primaryR[i]).coerceIn(-1f, 1f)
                chunk.putShort((dL * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                chunk.putShort((dR * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                if (chunk.remaining() < 4) {
                    out.write(chunk.array(), 0, chunk.position())
                    chunk.clear()
                }
            }
            if (chunk.position() > 0) {
                out.write(chunk.array(), 0, chunk.position())
            }
        }
    }

    private class Radix2OrMixedFft(private val n: Int) {
        private val isPow2 = (n and (n - 1)) == 0
        private val m = nextPow2(n * 2 + 1)
        private val cosTable = if (isPow2) FloatArray(n / 2) else FloatArray(n)
        private val sinTable = if (isPow2) FloatArray(n / 2) else FloatArray(n)

        init {
            if (isPow2) {
                for (i in 0 until n / 2) {
                    cosTable[i] = cos(2.0 * PI * i / n).toFloat()
                    sinTable[i] = sin(2.0 * PI * i / n).toFloat()
                }
            } else {
                for (i in 0 until n) {
                    val j = ((i.toLong() * i.toLong()) % (n * 2L)).toDouble()
                    cosTable[i] = cos(PI * j / n).toFloat()
                    sinTable[i] = sin(PI * j / n).toFloat()
                }
            }
        }

        fun transform(real: FloatArray, imag: FloatArray, inverse: Boolean) {
            if (isPow2) {
                transformRadix2(real, imag, n, inverse)
            } else {
                transformBluestein(real, imag, inverse)
            }
            if (inverse) {
                val invN = 1f / n
                for (i in 0 until n) {
                    real[i] *= invN
                    imag[i] *= invN
                }
            }
        }

        private fun transformRadix2(real: FloatArray, imag: FloatArray, len: Int, inverse: Boolean) {
            var j = 0
            for (i in 1 until len) {
                var bit = len shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = real[i]; real[i] = real[j]; real[j] = tr
                    val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
                }
            }
            var size = 2
            val sign = if (inverse) 1f else -1f
            while (size <= len) {
                val half = size / 2
                val angleStep = 2.0 * PI / size
                for (start in 0 until len step size) {
                    for (k in 0 until half) {
                        val angle = sign * angleStep * k
                        val wr = cos(angle).toFloat()
                        val wi = sin(angle).toFloat()
                        val idx1 = start + k
                        val idx2 = idx1 + half
                        val tr = wr * real[idx2] - wi * imag[idx2]
                        val ti = wr * imag[idx2] + wi * real[idx2]
                        real[idx2] = real[idx1] - tr
                        imag[idx2] = imag[idx1] - ti
                        real[idx1] += tr
                        imag[idx1] += ti
                    }
                }
                size = size shl 1
            }
        }

        private fun transformBluestein(real: FloatArray, imag: FloatArray, inverse: Boolean) {
            val aR = FloatArray(m)
            val aI = FloatArray(m)
            val bR = FloatArray(m)
            val bI = FloatArray(m)
            val sign = if (inverse) 1f else -1f

            for (i in 0 until n) {
                val c = cosTable[i]
                val s = sign * sinTable[i]
                aR[i] = real[i] * c + imag[i] * s
                aI[i] = -real[i] * s + imag[i] * c
            }
            bR[0] = cosTable[0]
            bI[0] = sign * sinTable[0]
            for (i in 1 until n) {
                bR[i] = cosTable[i]; bI[i] = sign * sinTable[i]
                bR[m - i] = cosTable[i]; bI[m - i] = sign * sinTable[i]
            }

            transformRadix2(aR, aI, m, false)
            transformRadix2(bR, bI, m, false)
            for (i in 0 until m) {
                val tr = aR[i] * bR[i] - aI[i] * bI[i]
                val ti = aR[i] * bI[i] + aI[i] * bR[i]
                aR[i] = tr; aI[i] = ti
            }
            transformRadix2(aR, aI, m, true)
            val invM = 1f / m
            for (i in 0 until n) {
                val ar = aR[i] * invM
                val ai = aI[i] * invM
                val c = cosTable[i]
                val s = sign * sinTable[i]
                real[i] = ar * c + ai * s
                imag[i] = -ar * s + ai * c
            }
        }

        private fun nextPow2(x: Int): Int {
            var v = 1
            while (v < x) v = v shl 1
            return v
        }
    }
}
