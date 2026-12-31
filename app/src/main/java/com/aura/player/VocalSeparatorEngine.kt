package com.aura.player

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class SeparatedTrackResult(
    val cacheKey: String,
    val instrumentalFile: File,
    val vocalFile: File,
    val fromCache: Boolean
)

class VocalSeparatorEngine(private val context: Context) {

    private val cacheDir = File(context.applicationContext.filesDir, "karaoke_cache").apply {
        if (!exists()) mkdirs()
    }

    companion object {
        const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2
        private const val N_FFT = 6144
        private const val HOP_LENGTH = 1024
        private const val DEFAULT_DIM_T = 256
        private const val MARGIN_SAMPLES = 44100 // 1 detik overlap untuk mencegah sambungan kasar
    }

    fun buildCacheKey(sourceUri: Uri, modelId: String): String {
        val raw = "${sourceUri}|$modelId"
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(raw.toByteArray())
            .take(12)
            .joinToString("") { "%02x".format(it) }
    }

    fun getCachedResult(sourceUri: Uri, modelId: String): SeparatedTrackResult? {
        val key = buildCacheKey(sourceUri, modelId)
        val inst = File(cacheDir, "${key}_inst.wav")
        val vocal = File(cacheDir, "${key}_vocal.wav")
        return if (inst.exists() && inst.length() > 44L && vocal.exists() && vocal.length() > 44L) {
            SeparatedTrackResult(key, inst, vocal, fromCache = true)
        } else {
            null
        }
    }

    fun clearCacheForSong(sourceUri: Uri, modelId: String) {
        val key = buildCacheKey(sourceUri, modelId)
        File(cacheDir, "${key}_inst.wav").delete()
        File(cacheDir, "${key}_vocal.wav").delete()
    }

    suspend fun separate(
        sourceUri: Uri,
        modelFile: File,
        modelId: String,
        onProgress: (percent: Int, stage: String) -> Unit
    ): Result<SeparatedTrackResult> = withContext(Dispatchers.Default) {
        getCachedResult(sourceUri, modelId)?.let {
            onProgress(100, "Memuat hasil minus-one dari cache...")
            return@withContext Result.success(it)
        }

        if (!modelFile.exists()) {
            return@withContext Result.failure(IllegalStateException("File model AI tidak ditemukan."))
        }

        val cacheKey = buildCacheKey(sourceUri, modelId)
        val instFile = File(cacheDir, "${cacheKey}_inst.wav")
        val vocalFile = File(cacheDir, "${cacheKey}_vocal.wav")
        val instTmp = File(cacheDir, "${cacheKey}_inst.wav.part")
        val vocalTmp = File(cacheDir, "${cacheKey}_vocal.wav.part")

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

            onProgress(10, "Menyiapkan mesin ONNX Runtime...")
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            }
            ortSession = env.createSession(modelFile.absolutePath, opts)

            // Deteksi dimensi input model MDX-Net secara otomatis: [1, 4, dimF, dimT]
            val inputName = ortSession.inputNames.first()
            val inputInfo = ortSession.inputInfo[inputName]?.info
            val shape = (inputInfo as? ai.onnxruntime.TensorInfo)?.shape
            val dimF = shape?.getOrNull(2)?.toInt()?.takeIf { it > 0 } ?: 3072
            val dimT = shape?.getOrNull(3)?.toInt()?.takeIf { it > 0 } ?: DEFAULT_DIM_T
            val nFft = if (dimF <= 2048) 4096 else if (dimF <= 3072) 6144 else 7680
            val chunkSamples = (dimT - 1) * HOP_LENGTH

            val window = createHannWindow(nFft)
            val fft = Radix2OrMixedFft(nFft)

            val outInstL = FloatArray(totalSamples)
            val outInstR = FloatArray(totalSamples)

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

                // 3. iSTFT kembali ke audio stereo
                val (sepL, sepR) = istftFromMdxTensor(outArray, nFft, dimF, dimT, chunkSamples, window, fft)

                // 4. Salin bagian tengah (hindari tepi margin) ke output akhir
                val validStart = if (pos == 0) 0 else MARGIN_SAMPLES
                val validLen = min(step, totalSamples - pos)
                for (i in 0 until validLen) {
                    val srcIdx = validStart + i
                    val dstIdx = pos + i
                    if (srcIdx < sepL.size && dstIdx < totalSamples) {
                        outInstL[dstIdx] = sepL[srcIdx]
                        outInstR[dstIdx] = sepR[srcIdx]
                    }
                }

                chunkIdx++
                val pct = 12 + ((chunkIdx * 78) / totalChunks).coerceIn(0, 78)
                onProgress(pct, "Memisahkan vokal... ($chunkIdx/$totalChunks)")
                pos += step
            }

            // Tutup sesi ONNX lebih awal agar memori langsung lega
            runCatching { ortSession?.close() }
            ortSession = null

            onProgress(92, "Menyimpan file musik minus-one...")
            writeWav16BitStereo(instTmp, outInstL, outInstR, SAMPLE_RATE)

            onProgress(96, "Menyimpan file vokal pemandu...")
            writeWav16BitStereoDiff(vocalTmp, left, right, outInstL, outInstR, SAMPLE_RATE)

            if (instFile.exists()) instFile.delete()
            if (vocalFile.exists()) vocalFile.delete()
            instTmp.renameTo(instFile)
            vocalTmp.renameTo(vocalFile)

            onProgress(100, "Selesai! Siap bernyanyi.")
            Result.success(SeparatedTrackResult(cacheKey, instFile, vocalFile, fromCache = false))
        } catch (e: Exception) {
            instTmp.delete()
            vocalTmp.delete()
            Result.failure(e)
        } finally {
            runCatching { ortSession?.close() }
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
        fft: Radix2OrMixedFft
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
            outL[i] = (outL[i] / norm).coerceIn(-1f, 1f)
            outR[i] = (outR[i] / norm).coerceIn(-1f, 1f)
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
        buffer.putShort(1) // PCM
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
                val sL = (left[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                val sR = (right[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                chunk.putShort(sL)
                chunk.putShort(sR)
                if (chunk.remaining() < 4) {
                    out.write(chunk.array(), 0, chunk.position())
                    chunk.clear()
                }
            }
            if (chunk.position() > 0) {
                out.write(chunk.array(), 0, chunk.position())
            }
        }
        // Pastikan ukuran header rapi
        RandomAccessFile(file, "rw").use { it.length() }
    }

    private fun writeWav16BitStereoDiff(
        file: File,
        origL: FloatArray,
        origR: FloatArray,
        instL: FloatArray,
        instR: FloatArray,
        sampleRate: Int
    ) {
        val numSamples = min(min(origL.size, origR.size), min(instL.size, instR.size))
        val dataSize = numSamples * CHANNELS * 2
        val buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1) // PCM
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
                val vL = (origL[i] - instL[i]).coerceIn(-1f, 1f)
                val vR = (origR[i] - instR[i]).coerceIn(-1f, 1f)
                chunk.putShort((vL * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                chunk.putShort((vR * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                if (chunk.remaining() < 4) {
                    out.write(chunk.array(), 0, chunk.position())
                    chunk.clear()
                }
            }
            if (chunk.position() > 0) {
                out.write(chunk.array(), 0, chunk.position())
            }
        }
        RandomAccessFile(file, "rw").use { it.length() }
    }

    /**
     * FFT sederhana untuk ukuran umum MDX-Net (termasuk non-power-of-2 seperti 6144 = 3 * 2048).
     * Berjalan memakai Bluestein chirp-z saat ukuran bukan pangkat 2.
     */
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
