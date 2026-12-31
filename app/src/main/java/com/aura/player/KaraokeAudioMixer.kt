package com.aura.player

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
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
import kotlin.math.tanh

data class KaraokeLyricLine(
    val timeMs: Long,
    val text: String
)

data class VocalEffectSettings(
    val pitchSemitones: Int = 0,       // -6 .. +6
    val musicVolume: Float = 0.85f,    // 0f .. 1f
    val guideVocalVolume: Float = 0.0f,// 0f .. 1f
    val micVolume: Float = 1.0f,       // 0f .. 1.5f
    val echoMix: Float = 0.25f,        // 0f .. 1f
    val echoDelayMs: Float = 180f,     // 60f .. 450f
    val reverbMix: Float = 0.30f,      // 0f .. 1f
    val reverbRoomSize: Float = 0.55f, // 0.1f .. 0.95f
    val reverbDamping: Float = 0.35f,  // 0.05f .. 0.9f
    val micOffsetMs: Int = 0           // -500 .. +500 ms (koreksi delay Bluetooth)
)

enum class VocalPreset(val label: String, val applyTo: (VocalEffectSettings) -> VocalEffectSettings) {
    DRY(
        "Kering / Asli",
        { it.copy(echoMix = 0f, reverbMix = 0f, reverbRoomSize = 0.2f, reverbDamping = 0.5f) }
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
        { it.copy(echoMix = 0.48f, echoDelayMs = 260f, reverbMix = 0.36f, reverbRoomSize = 0.60f, reverbDamping = 0.40f) }
    )
}

class MicRecorder {
    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null
    @Volatile private var isRecording = false

    companion object {
        const val SAMPLE_RATE = 44100
    }

    @SuppressLint("MissingPermission")
    fun start(outputFile: File): Boolean {
        if (isRecording) return false
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, channelConfig, encoding)
            .coerceAtLeast(4096)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            channelConfig,
            encoding,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        if (outputFile.exists()) outputFile.delete()
        audioRecord = recorder
        isRecording = true
        recorder.startRecording()

        recordingThread = Thread {
            val readBuffer = ByteArray(minBuf)
            var totalAudioBytes = 0L
            FileOutputStream(outputFile).use { out ->
                // Placeholder header WAV 44 byte
                out.write(ByteArray(44))
                while (isRecording) {
                    val read = recorder.read(readBuffer, 0, readBuffer.size)
                    if (read > 0) {
                        out.write(readBuffer, 0, read)
                        totalAudioBytes += read
                    }
                }
                out.flush()
            }
            writeWavHeader(outputFile, totalAudioBytes, SAMPLE_RATE, 1)
        }.apply { start() }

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
        outputBaseName: String,
        instFile: File,
        vocalFile: File,
        micRawFile: File,
        settings: VocalEffectSettings,
        onProgress: (percent: Int) -> Unit = {}
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val tempOut = File(context.cacheDir, "karaoke_mix_${System.currentTimeMillis()}.wav")
        try {
            onProgress(5)
            val instData = readWavStereoFloat(instFile)
            val vocalData = if (settings.guideVocalVolume > 0.01f && vocalFile.exists()) {
                readWavStereoFloat(vocalFile)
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

            // Parameter Reverb (Schroeder comb sederhana) & Ping-Pong Echo khusus vokal mic
            val combTunings = intArrayOf(1116, 1277, 1422)
            val combL = Array(3) { FloatArray(combTunings[it]) }
            val combR = Array(3) { FloatArray(combTunings[it] + 23) }
            val combIdxL = IntArray(3)
            val combIdxR = IntArray(3)
            val combStoreL = FloatArray(3)
            val combStoreR = FloatArray(3)
            val feedback = (0.62f + settings.reverbRoomSize.coerceIn(0.1f, 0.95f) * 0.30f).coerceAtMost(0.93f)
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

                    if (i < vocalData.first.size && settings.guideVocalVolume > 0.01f) {
                        mixL += vocalData.first[i] * settings.guideVocalVolume
                        mixR += vocalData.second[i] * settings.guideVocalVolume
                    }

                    val micIdx = i - offsetSamples
                    val dryMic = if (micIdx in micMono.indices) micMono[micIdx] * settings.micVolume else 0f

                    var vL = dryMic
                    var vR = dryMic

                    // Reverb pada suara mic
                    if (settings.reverbMix > 0.005f) {
                        val revIn = dryMic * 0.25f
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

                    // Ping-pong Echo pada suara mic
                    if (settings.echoMix > 0.005f) {
                        val rIdxL = (echoWrite - delaySamples + echoLen) % echoLen
                        val rIdxR = (echoWrite - (delaySamples * 3 / 4) + echoLen) % echoLen
                        val tapL = echoR[rIdxR]
                        val tapR = echoL[rIdxL]
                        echoL[echoWrite] = dryMic * 0.55f + tapL * 0.42f
                        echoR[echoWrite] = dryMic * 0.55f + tapR * 0.42f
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
            val safeName = outputBaseName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(50)
            val fileName = "AuraKaraoke_${safeName}_${System.currentTimeMillis()}.wav"
            val savedUri = saveToPublicMusic(context, tempOut, fileName)
            tempOut.delete()
            onProgress(100)
            Result.success(savedUri)
        } catch (e: Exception) {
            tempOut.delete()
            Result.failure(e)
        }
    }

    private fun saveToPublicMusic(context: Context, source: File, fileName: String): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/AuraPlayer_Karaoke")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file di MediaStore.")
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
                "AuraPlayer_Karaoke"
            ).apply { if (!exists()) mkdirs() }
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            Uri.fromFile(dest)
        }
    }

    private fun readWavStereoFloat(file: File): Pair<FloatArray, FloatArray> {
        val bytes = BufferedInputStream(FileInputStream(file)).use { it.readBytes() }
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
        if (abs(x) <= 0.82f) return x
        return tanh(x * 1.15f) / tanhNorm
    }
}
