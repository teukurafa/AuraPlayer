package com.aura.player

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

enum class AudioClipType(
    val directoryName: String,
    val labelRes: Int
) {
    RINGTONE(Environment.DIRECTORY_RINGTONES, R.string.ringtone_type_ringtone),
    NOTIFICATION(Environment.DIRECTORY_NOTIFICATIONS, R.string.ringtone_type_notification),
    ALARM(Environment.DIRECTORY_ALARMS, R.string.ringtone_type_alarm),
    MUSIC(Environment.DIRECTORY_MUSIC, R.string.ringtone_type_music)
}

object AudioTrimmer {

    /**
     * Memotong file audio dari [sourceUri] pada rentang [startMs]..[endMs]
     * dan menyimpannya sebagai file `.m4a` ke folder publik sesuai [clipType].
     */
    suspend fun trimAndSave(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        outputBaseName: String,
        clipType: AudioClipType
    ): Result<String> = withContext(Dispatchers.IO) {
        var tempOutputFile: File? = null
        try {
            val safeStartMs = startMs.coerceAtLeast(0L)
            val safeEndMs = endMs.coerceAtLeast(safeStartMs + 1000L)
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L

            val cleanName = sanitizeFileName(outputBaseName)
                .ifBlank { "AuraClip_${System.currentTimeMillis()}" }
            val finalFileName = "$cleanName.m4a"

            tempOutputFile = File(context.cacheDir, "aura_trim_${System.currentTimeMillis()}.m4a")

            val mime = detectAudioMime(context, sourceUri)
            if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                trimAacFastCopy(context, sourceUri, tempOutputFile, startUs, endUs)
            } else {
                transcodeTrimToAac(context, sourceUri, tempOutputFile, startUs, endUs)
            }

            if (!tempOutputFile.exists() || tempOutputFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("Output audio kosong"))
            }

            val savedDisplay = saveToMediaStore(
                context = context,
                tempFile = tempOutputFile,
                fileName = finalFileName,
                clipType = clipType
            )
            Result.success(savedDisplay)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { tempOutputFile?.delete() }
        }
    }

    private fun detectAudioMime(context: Context, uri: Uri): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    return mime
                }
            }
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Pemotongan cepat tanpa re-encode untuk file AAC/M4A.
     */
    private fun trimAacFastCopy(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        startUs: Long,
        endUs: Long
    ) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, uri = sourceUri, headers = null)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    trackIndex = i
                    trackFormat = fmt
                    break
                }
            }
            if (trackIndex == -1 || trackFormat == null) {
                throw IllegalStateException("Track AAC tidak ditemukan")
            }

            extractor.selectTrack(trackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(trackFormat)
            muxer.start()

            val maxInputSize = if (trackFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                trackFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
            } else {
                128 * 1024
            }
            val buffer = ByteBuffer.allocate(maxInputSize)
            val info = MediaCodec.BufferInfo()
            var basePtsUs = -1L

            while (true) {
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTime = extractor.sampleTime
                if (sampleTime > endUs) break

                if (sampleTime >= startUs - 50_000L) {
                    if (basePtsUs < 0L) basePtsUs = sampleTime
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = (sampleTime - basePtsUs).coerceAtLeast(0L)
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrack, buffer, info)
                }
                extractor.advance()
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Decode format apapun (MP3/FLAC/OGG/OPUS/WAV) -> encode ulang ke AAC `.m4a` (192 kbps).
     */
    private fun transcodeTrimToAac(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        startUs: Long,
        endUs: Long
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            extractor.setDataSource(context, sourceUri, null)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            var inputMime: String? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    inputFormat = fmt
                    inputMime = mime
                    break
                }
            }
            if (trackIndex == -1 || inputFormat == null || inputMime == null) {
                throw IllegalStateException("Track audio tidak ditemukan")
            }

            extractor.selectTrack(trackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val outputFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrackIndex = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var basePtsUs = -1L

            val timeoutUs = 10_000L

            while (!encoderDone) {
                // 1. Feed extractor -> decoder
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val sampleTime = extractor.sampleTime
                        if (sampleSize < 0 || sampleTime > endUs + 200_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2. Drain decoder -> feed encoder
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, timeoutUs)
                    if (outIdx >= 0) {
                        val decBuf = decoder.getOutputBuffer(outIdx)!!
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                        if (decInfo.size > 0 && decInfo.presentationTimeUs >= startUs && decInfo.presentationTimeUs <= endUs) {
                            if (basePtsUs < 0L) basePtsUs = decInfo.presentationTimeUs
                            val relPts = (decInfo.presentationTimeUs - basePtsUs).coerceAtLeast(0L)
                            feedEncoder(encoder, decBuf, decInfo.offset, decInfo.size, relPts, false, timeoutUs)
                        }

                        decoder.releaseOutputBuffer(outIdx, false)

                        if (isEos || decInfo.presentationTimeUs > endUs) {
                            decoderDone = true
                            feedEncoder(encoder, null, 0, 0, 0L, true, timeoutUs)
                        }
                    }
                }

                // 3. Drain encoder -> muxer
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, timeoutUs)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    encOutIdx >= 0 -> {
                        val encBuf = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            encInfo.size = 0
                        }
                        if (encInfo.size > 0 && muxerStarted) {
                            encBuf.position(encInfo.offset)
                            encBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxTrackIndex, encBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun feedEncoder(
        encoder: MediaCodec,
        srcBuf: ByteBuffer?,
        offset: Int,
        size: Int,
        ptsUs: Long,
        eos: Boolean,
        timeoutUs: Long
    ) {
        var remaining = if (eos) 0 else size
        var currentOffset = offset
        var currentPts = ptsUs

        if (eos) {
            val idx = encoder.dequeueInputBuffer(timeoutUs)
            if (idx >= 0) {
                encoder.queueInputBuffer(idx, 0, 0, currentPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            return
        }

        while (remaining > 0 && srcBuf != null) {
            val idx = encoder.dequeueInputBuffer(timeoutUs)
            if (idx < 0) continue
            val encInBuf = encoder.getInputBuffer(idx)!!
            encInBuf.clear()
            val chunk = minOf(remaining, encInBuf.capacity())
            srcBuf.position(currentOffset)
            srcBuf.limit(currentOffset + chunk)
            encInBuf.put(srcBuf)
            encoder.queueInputBuffer(idx, 0, chunk, currentPts, 0)
            currentOffset += chunk
            remaining -= chunk
            currentPts += 1L
        }
    }

    private fun saveToMediaStore(
        context: Context,
        tempFile: File,
        fileName: String,
        clipType: AudioClipType
    ): String {
        val relativeFolder = "${clipType.directoryName}/AuraPlayer"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativeFolder)
                put(MediaStore.Audio.Media.IS_RINGTONE, if (clipType == AudioClipType.RINGTONE) 1 else 0)
                put(MediaStore.Audio.Media.IS_NOTIFICATION, if (clipType == AudioClipType.NOTIFICATION) 1 else 0)
                put(MediaStore.Audio.Media.IS_ALARM, if (clipType == AudioClipType.ALARM) 1 else 0)
                put(MediaStore.Audio.Media.IS_MUSIC, if (clipType == AudioClipType.MUSIC) 1 else 0)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val insertedUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gagal membuat file tujuan di MediaStore")

            resolver.openOutputStream(insertedUri)?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Gagal menulis data audio")

            val publish = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publish, null, null)
            "$relativeFolder/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(clipType.directoryName), "AuraPlayer")
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, fileName)
            tempFile.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    }
}
