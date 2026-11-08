package com.aura.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@UnstableApi
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    
    // Objek Efek Audio
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null

    override fun onCreate() {
        super.onCreate()
        
        exoPlayer = ExoPlayer.Builder(this)
            .setHandleAudioBecomingNoisy(true)
            .build()

        // Dengarkan saat ExoPlayer siap memutar audio
        exoPlayer?.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                super.onAudioSessionIdChanged(audioSessionId)
                // Ikatkan efek audio ke ID sesi ini
                initAudioEffects(audioSessionId)
            }
        })

        mediaSession = MediaSession.Builder(this, exoPlayer!!)
            .setCallback(MySessionCallback())
            .build()
    }

    private fun initAudioEffects(sessionId: Int) {
        try {
            // 1. Inisialisasi Bass Boost
            bassBoost = BassBoost(0, sessionId).apply {
                enabled = true
            }
            // 2. Inisialisasi Equalizer
            equalizer = Equalizer(0, sessionId).apply {
                enabled = true
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // Menangani perintah dari UI (MainActivity)
    private inner class MySessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand("SET_BASS_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_EQ_PRESET", Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                "SET_BASS_LEVEL" -> {
                    val level = args.getShort("level", 0)
                    bassBoost?.setStrength(level)
                }
                "SET_EQ_PRESET" -> {
                    val preset = args.getShort("preset", 0)
                    equalizer?.usePreset(preset)
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        bassBoost?.release()
        equalizer?.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
