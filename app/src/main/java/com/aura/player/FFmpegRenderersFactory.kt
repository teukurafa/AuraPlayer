package com.aura.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import java.util.ArrayList

@UnstableApi
class FFmpegRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    /**
     * Override ini untuk menambahkan FFmpegAudioRenderer sebagai "cadangan"
     * saat MediaCodec (hardware decoder) gagal menangani format audio.
     */
    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        // Biarkan default renderers dulu (MediaCodec)
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )

        // Tambahkan FFmpeg sebagai fallback
        if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER ||
            extensionRendererMode == EXTENSION_RENDERER_MODE_ON) {
            
            val extensionRendererIndex = out.size
            val ffmpegRenderer = FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
            
            // Sisipkan FFmpeg sebelum renderer terakhir (biasanya text/subtitle)
            if (extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
                out.add(extensionRendererIndex, ffmpegRenderer)
            } else {
                out.add(ffmpegRenderer)
            }
        }
    }
}
