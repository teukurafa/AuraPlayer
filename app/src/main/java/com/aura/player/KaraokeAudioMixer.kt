package com.aura.player

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

data class KaraokeLyricLine(
    val timeMs: Long,
    val text: String
)

data class VocalEffectSettings(
    val pitchSemitones: Int = 0,       // -6 .. +6
    val musicVolume: Float = 0.72f,    // 0f .. 1f (patokan emas ~72%)
    val guideVocalVolume: Float = 0.0f,// 0f .. 1f (0f = mati total)
    val micVolume: Float = 1.35f,      // 0f .. 3.0f (0% .. 300%)
    val micPreAmpDb: Float = 6.0f,     // 0f .. 18f dB penguat sensitivitas mic
    val noiseReduction: Float = 0.35f, // 0f .. 1f peredam hiss/noise halus (soft expander)
    val echoMix: Float = 0.20f,        // 0f .. 1f
    val echoDelayMs: Float = 165f,     // 60f .. 450f
    val reverbMix: Float = 0.28f,      // 0f .. 1f
    val reverbRoomSize: Float = 0.50f, // 0.1f .. 0.95f
    val reverbDamping: Float = 0.38f,  // 0.05f .. 0.9f
    val micOffsetMs: Int = 0,          // -500 .. +500 ms (koreksi delay Bluetooth)
    val liveMonitorEnabled: Boolean = false
) {
    fun totalMicGain(): Float {
        val preAmp = 10.0.pow(micPreAmpDb.coerceIn(0f, 18f) / 20.0).toFloat()
        return preAmp * micVolume.coerceIn(0f, 3.0f)
    }
}

enum class VocalPreset(val label: String, val applyTo: (VocalEffectSettings) -> VocalEffectSettings) {
    DRY(
        "Kering / Asli",
        { it.copy(echoMix = 0f, echoDelayMs = 120f, reverbMix = 0f, reverbRoomSize = 0.2f, reverbDamping = 0.5f) }
    ),
    STUDIO_POP(
        "Studio Pop",
        { it.copy(echoMix = 0.18f, echoDelayMs = 135f, reverbMix = 0.28f, reverbRoomSize = 0.45f, reverbDamping = 0.35f) }
    ),
    HALL(
        "Karaoke Hall",
        { it.copy(echoMix = 0.28f, echoDelayMs = 210f, reverbMix = 0.52f, reverbRoomSize = 0.78f, reverbDamping = 0.28f) }
    ),
    DANGDUT_ECHO(
        "Dangdut Echo",
        { it.copy(echoMix = 0.45f, echoDelayMs = 250f, reverbMix = 0.34f, reverbRoomSize = 0.60f, reverbDamping = 0.40f) }
    ),
    CUSTOM(
        "Custom",
        { it }
    )
}

/**
 * Merekam vokal bersih (1x gain) ke file WAV dengan High-Pass Filter ringan (~85 Hz)
 * dan Soft Expander halus (bukan hard gate) sehingga suara pelan tetap sensitif namun
 * noise/desis saat jeda ikut diredam. Pre-Amp Boost & Volume Mic diterapkan pada
 * jalur Live Monitor maupun ekspor WAV agar bebas distorsi dan bisa diatur ulang.
 */
class MicRecorder {
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordingThread: Thread? = null

    @Volatile private var isRecording = false
    @Volatile private var liveSettings: VocalEffectSettings = VocalEffectSettings()

    companion object {
        const val SAMPLE_RATE = 44100
        private val tanhNorm = tanh(1.15f)
    }

    fun updateLiveSettings(settings: VocalEffectSettings) {
        liveSettings = settings
    }

    @SuppressLint("MissingPermission")
    fun start(outputFile: File, initialSettings: VocalEffectSettings = VocalEffectSettings()): Boolean {
        if (isRecording) stop()
        liveSettings = initialSettings

        val inChannelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minInBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, inChannelConfig, encoding)
            .coerceAtLeast(4096)

        val sourcesToTry = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT
        )

        var recorder: AudioRecord? = null
        for (src in sourcesToTry) {
            val candidate = runCatching {
                AudioRecord(
                    src,
                    SAMPLE_RATE,
                    inChannelConfig,
                    encoding,
                    minInBuf * 2
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                recorder = candidate
                break
            } else {
                candidate?.release()
            }
        }
        if (recorder == null) return false

        val outChannelConfig = AudioFormat.CHANNEL_OUT_STEREO
        val minOutBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, outChannelConfig, encoding)
            .coerceAtLeast(8192)

        val track = runCatching {
            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(outChannelConfig)
                        .build()
                )
                .setBufferSizeInBytes(minOutBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            builder.build()
        }.getOrNull()

        if (outputFile.exists()) outputFile.delete()
        audioRecord = recorder
        audioTrack = track
        isRecording = true

        runCatching { recorder.startRecording() }.onFailure {
            stop()
            return false
        }
        runCatching { track?.play() }

        recordingThread = Thread {
            val frameSamples = 1024
            val readShorts = ShortArray(frameSamples)
            val dryBytes = ByteArray(frameSamples * 2)
            val wetStereoShorts = ShortArray(frameSamples * 2)

            // High-Pass filter ringan (~85 Hz) untuk membuang dengung/rumble rendah
            val hpAlpha = (1.0 / (1.0 + (2.0 * Math.PI * 85.0 / SAMPLE_RATE))).toFloat()
            var hpPrevIn = 0f
            var hpPrevOut = 0f
            var expanderEnv = 1f

            // State DSP real-time (Echo & Reverb)
            val combTunings = intArrayOf(1116, 1277, 1422)
            val combL = Array(3) { FloatArray(combTunings[it]) }
            val combR = Array(3) { FloatArray(combTunings[it] + 23) }
            val combIdxL = IntArray(3)
            val combIdxR = IntArray(3)
            val combStoreL = FloatArray(3)
            val combStoreR = FloatArray(3)

            val echoLen = (SAMPLE_RATE * 0.55f).toInt()
            val echoL = FloatArray(echoLen)
            val echoR = FloatArray(echoLen)
            var echoWrite = 0

            var totalAudioBytes = 0L
            FileOutputStream(outputFile).use { out ->
                out.write(ByteArray(44))
                while (isRecording) {
                    val readCount = recorder.read(readShorts, 0, frameSamples)
                    if (readCount <= 0) continue

                    val cfg = liveSettings
                    val activeTrack = audioTrack
                    val doMonitor = cfg.liveMonitorEnabled && activeTrack != null
                    val totalGain = cfg.totalMicGain()

                    // Parameter soft expander (hanya menurunkan noise lantai, tidak memutus suara)
                    val nr = cfg.noiseReduction.coerceIn(0f, 1f)
                    val nrThreshold = 0.0015f + nr * 0.0055f // maks 0.007f (sangat aman untuk suara pelan)
                    val nrFloor = 1f - (nr * 0.82f)          // saat hening, noise turun hingga -15 dB

                    val feedback = (0.60f + cfg.reverbRoomSize.coerceIn(0.1f, 0.95f) * 0.28f).coerceAtMost(0.90f)
                    val damp1 = cfg.reverbDamping.coerceIn(0.05f, 0.9f)
                    val damp2 = 1f - damp1
                    val delaySamples = ((cfg.echoDelayMs.coerceIn(60f, 450f) / 1000f) * SAMPLE_RATE)
                        .toInt()
                        .coerceIn(64, echoLen - 1)

                    var bIdx = 0
                    for (i in 0 until readCount) {
                        val rawFloat = readShorts[i] / 32768f

                        // High-Pass Filter ringan (~85 Hz)
                        hpPrevOut = hpAlpha * (hpPrevOut + rawFloat - hpPrevIn)
                        hpPrevIn = rawFloat

                        // Soft Expander halus untuk mengurangi desis/noise tanpa memotong suara
                        val cleanDry = if (nr > 0.01f) {
                            val absVal = abs(hpPrevOut)
                            val targetGain = if (absVal >= nrThreshold) 1f else nrFloor
                            val coeff = if (targetGain > expanderEnv) 0.18f else 0.0020f
                            expanderEnv += (targetGain - expanderEnv) * coeff
                            hpPrevOut * expanderEnv
                        } else {
                            hpPrevOut
                        }

                        // 1. Simpan suara bersih (1x gain) agar Pre-Amp bisa diatur ulang di Post-Edit
                        val cleanShort = (cleanDry * 32767f).toInt().coerceIn(-32768, 32767)
                        dryBytes[bIdx++] = (cleanShort and 0xFF).toByte()
                        dryBytes[bIdx++] = ((cleanShort shr 8) and 0xFF).toByte()

                        // 2. Live DSP Monitoring (hanya jika Live ON)
                        if (doMonitor) {
                            val dry = softLimit(cleanDry * totalGain)
                            var vL = dry
                            var vR = dry

                            if (cfg.reverbMix > 0.005f) {
                                val revIn = dry * 0.22f
                                var accL = 0f
                                var accR = 0f
                                for (c in 0 until 3) {
                                    val bL = combL[c]
                                    val idxL = combIdxL[c]
                                    val outL = bL[idxL]
                                    combStoreL[c] = outL * damp2 + combStoreL[c] * damp1
                                    bL[idxL] = revIn + combStoreL[c] * feedback
                                    combIdxL[c] = if (idxL + 1 >= bL.size) 0 else idxL + 1
                                    accL += outL

                                    val bR = combR[c]
                                    val idxR = combIdxR[c]
                                    val outR = bR[idxR]
                                    combStoreR[c] = outR * damp2 + combStoreR[c] * damp1
                                    bR[idxR] = revIn + combStoreR[c] * feedback
                                    combIdxR[c] = if (idxR + 1 >= bR.size) 0 else idxR + 1
                                    accR += outR
                                }
                                vL += accL * cfg.reverbMix
                                vR += accR * cfg.reverbMix
                            }

                            if (cfg.echoMix > 0.005f) {
                                val rIdxL = (echoWrite - delaySamples + echoLen) % echoLen
                                val rIdxR = (echoWrite - (delaySamples * 3 / 4) + echoLen) % echoLen
                                val tapL = echoR[rIdxR]
                                val tapR = echoL[rIdxL]
                                echoL[echoWrite] = dry * 0.50f + tapL * 0.40f
                                echoR[echoWrite] = dry * 0.50f + tapR * 0.40f
                                echoWrite = if (echoWrite + 1 >= echoLen) 0 else echoWrite + 1

                                vL += tapL * cfg.echoMix
                                vR += tapR * cfg.echoMix
                            }

                            wetStereoShorts[i * 2] = (softLimit(vL) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                            wetStereoShorts[i * 2 + 1] = (softLimit(vR) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                        }
                    }

                    out.write(dryBytes, 0, readCount * 2)
                    totalAudioBytes += readCount * 2

                    if (doMonitor && activeTrack != null) {
                        runCatching {
                            activeTrack.write(wetStereoShorts, 0, readCount * 2, AudioTrack.WRITE_NON_BLOCKING)
                        }
                    }
                }
                out.flush()
            }
            writeWavHeader(outputFile, totalAudioBytes, SAMPLE_RATE, 1)
        }.apply {
            priority = Thread.MAX_PRIORITY
            start()
        }

        return true
    }

    fun stop() {
        isRecording = false
        try {
            recordingThread?.join(1500L)
        } catch (_: InterruptedException) {}
        recordingThread = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
    }

    private fun softLimit(x: Float): Float {
        if (abs(x) <= 0.80f) return x
        return tanh(x * 1.15f) / tanhNorm
    }

    private fun writeWavHeader(file: File, dataSize: Long, sampleRate: Int, channels: Int) {
        if (!file.exists()) return
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36L + dataSize).toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize.toInt())
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header.array())
        }
    }
}

object KaraokeAudioMixer {

    private val tanhNorm = tanh(1.15f)

    suspend fun mixAndExportWav(
        context: Context,
        songFolderName: String,
        instUri: Uri,
        vocalUri: Uri?,
        micRawFile: File,
        settings: VocalEffectSettings,
        onProgress: (percent: Int) -> Unit = {}
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val tempOut = File(context.cacheDir, "karaoke_mix_${System.currentTimeMillis()}.wav")
        try {
            onProgress(5)
            val instData = readWavStereoFloat(context, instUri)
            // Guide Vocal benar-benar tidak dibaca/dicampur jika <= 0.5%
            val includeGuide = settings.guideVocalVolume > 0.005f && vocalUri != null
            val vocalData = if (includeGuide) {
                readWavStereoFloat(context, vocalUri!!)
            } else {
                FloatArray(0) to FloatArray(0)
            }
            val micMono = if (micRawFile.exists() && micRawFile.length() > 44L) {
                readWavMonoFloat(micRawFile)
            } else {
                FloatArray(0)
            }

            val totalSamples = min(instData.first.size, instData.second.size)
            if (totalSamples <= 0) {
                return@withContext Result.failure(IllegalStateException("File instrumen kosong."))
            }

            val sampleRate = VocalSeparatorEngine.SAMPLE_RATE
            val offsetSamples = ((settings.micOffsetMs / 1000f) * sampleRate).toInt()
            val totalMicGain = settings.totalMicGain()

            val combTunings = intArrayOf(1116, 1277, 1422)
            val combL = Array(3) { FloatArray(combTunings[it]) }
            val combR = Array(3) { FloatArray(combTunings[it] + 23) }
            val combIdxL = IntArray(3)
            val combIdxR = IntArray(3)
            val combStoreL = FloatArray(3)
            val combStoreR = FloatArray(3)
            val feedback = (0.60f + settings.reverbRoomSize.coerceIn(0.1f, 0.95f) * 0.28f).coerceAtMost(0.90f)
            val damp1 = settings.reverbDamping.coerceIn(0.05f, 0.9f)
            val damp2 = 1f - damp1

            val echoLen = (sampleRate * 0.55f).toInt()
            val echoL = FloatArray(echoLen)
            val echoR = FloatArray(echoLen)
            var echoWrite = 0
            val delaySamples = ((settings.echoDelayMs.coerceIn(60f, 450f) / 1000f) * sampleRate)
                .toInt()
                .coerceIn(64, echoLen - 1)

            val dataSize = totalSamples * 4
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(2)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 4)
            header.putShort(4)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)

            var lastPct = -1
            FileOutputStream(tempOut).use { out ->
                out.write(header.array())
                val chunk = ByteBuffer.allocate(16 * 1024).order(ByteOrder.LITTLE_ENDIAN)

                for (i in 0 until totalSamples) {
                    var mixL = instData.first[i] * settings.musicVolume
                    var mixR = instData.second[i] * settings.musicVolume

                    if (includeGuide && i < vocalData.first.size) {
                        mixL += vocalData.first[i] * settings.guideVocalVolume
                        mixR += vocalData.second[i] * settings.guideVocalVolume
                    }

                    val micIdx = i - offsetSamples
                    val dryMic = if (micIdx in micMono.indices) {
                        softLimit(micMono[micIdx] * totalMicGain)
                    } else 0f

                    var vL = dryMic
                    var vR = dryMic

                    if (settings.reverbMix > 0.005f) {
                        val revIn = dryMic * 0.22f
                        var accL = 0f
                        var accR = 0f
                        for (c in 0 until 3) {
                            val bL = combL[c]
                            val idxL = combIdxL[c]
                            val outL = bL[idxL]
                            combStoreL[c] = outL * damp2 + combStoreL[c] * damp1
                            bL[idxL] = revIn + combStoreL[c] * feedback
                            combIdxL[c] = if (idxL + 1 >= bL.size) 0 else idxL + 1
                            accL += outL

                            val bR = combR[c]
                            val idxR = combIdxR[c]
                            val outR = bR[idxR]
                            combStoreR[c] = outR * damp2 + combStoreR[c] * damp1
                            bR[idxR] = revIn + combStoreR[c] * feedback
                            combIdxR[c] = if (idxR + 1 >= bR.size) 0 else idxR + 1
                            accR += outR
                        }
                        vL += accL * settings.reverbMix
                        vR += accR * settings.reverbMix
                    }

                    if (settings.echoMix > 0.005f) {
                        val rIdxL = (echoWrite - delaySamples + echoLen) % echoLen
                        val rIdxR = (echoWrite - (delaySamples * 3 / 4) + echoLen) % echoLen
                        val tapL = echoR[rIdxR]
                        val tapR = echoL[rIdxL]
                        echoL[echoWrite] = dryMic * 0.50f + tapL * 0.40f
                        echoR[echoWrite] = dryMic * 0.50f + tapR * 0.40f
                        echoWrite = if (echoWrite + 1 >= echoLen) 0 else echoWrite + 1

                        vL += tapL * settings.echoMix
                        vR += tapR * settings.echoMix
                    }

                    mixL = softLimit(mixL + vL)
                    mixR = softLimit(mixR + vR)

                    chunk.putShort((mixL * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                    chunk.putShort((mixR * 32767f).toInt().coerceIn(-32768, 32767).toShort())

                    if (chunk.remaining() < 4) {
                        out.write(chunk.array(), 0, chunk.position())
                        chunk.clear()
                    }

                    val pct = 10 + ((i.toLong() * 80L) / totalSamples).toInt()
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
                if (chunk.position() > 0) {
                    out.write(chunk.array(), 0, chunk.position())
                }
            }

            onProgress(92)
            val safeFolder = VocalSeparatorEngine.sanitizeFolderName(songFolderName)
            val fileName = "rekaman_${System.currentTimeMillis()}.wav"
            val savedUri = saveToSongFolder(context, tempOut, safeFolder, fileName)
            tempOut.delete()
            onProgress(100)
            Result.success(savedUri)
        } catch (e: Exception) {
            tempOut.delete()
            Result.failure(e)
        }
    }

    private fun saveToSongFolder(context: Context, source: File, songFolderName: String, fileName: String): Uri {
        val relativePath = "${Environment.DIRECTORY_MUSIC}/${VocalSeparatorEngine.ROOT_KARAOKE_FOLDER}/$songFolderName"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file rekaman di MediaStore.")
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
                "${VocalSeparatorEngine.ROOT_KARAOKE_FOLDER}/$songFolderName"
            ).apply { if (!exists()) mkdirs() }
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            Uri.fromFile(dest)
        }
    }

    private fun readWavStereoFloat(context: Context, uri: Uri): Pair<FloatArray, FloatArray> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return FloatArray(0) to FloatArray(0)
        if (bytes.size <= 44) return FloatArray(0) to FloatArray(0)
        val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        val frames = bb.remaining() / 4
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        for (i in 0 until frames) {
            left[i] = bb.short / 32768f
            right[i] = bb.short / 32768f
        }
        return left to right
    }

    private fun readWavMonoFloat(file: File): FloatArray {
        val bytes = BufferedInputStream(FileInputStream(file)).use { it.readBytes() }
        if (bytes.size <= 44) return FloatArray(0)
        val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        val frames = bb.remaining() / 2
        return FloatArray(frames) { bb.short / 32768f }
    }

    private fun softLimit(x: Float): Float {
        if (abs(x) <= 0.80f) return x
        return tanh(x * 1.15f) / tanhNorm
    }
}
