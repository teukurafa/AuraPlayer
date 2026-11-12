package com.aura.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@UnstableApi
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    
    // Legacy AudioEffect (fallback)
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null

    private var sleepTimerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioFocusManager: AudioFocusManager? = null
    
    // ViPER DSP
    private var viperProcessor: ViperAudioProcessor? = null

    override fun onCreate() {
        super.onCreate()
        
        // Buat ViperAudioProcessor
        viperProcessor = ViperAudioProcessor()
        val processors = arrayOf<AudioProcessor>(viperProcessor!!)
        
        // Buat AudioSink dengan processor kita
        val audioSink = DefaultAudioSink.Builder(this)
            .setAudioProcessors(processors)
            .build()
        
        // RenderersFactory dengan AudioSink kustom
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return audioSink
            }
        }
        
        exoPlayer = ExoPlayer.Builder(this)
            .setRenderersFactory(renderersFactory)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer?.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                super.onAudioSessionIdChanged(audioSessionId)
                initLegacyEffects(audioSessionId)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) acquireLocks() else releaseLocks()
            }
        })
        
        audioFocusManager = AudioFocusManager(this, exoPlayer!!)
        audioFocusManager?.requestFocus()

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, sessionActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, exoPlayer!!)
            .setSessionActivity(pendingIntent)
            .setCallback(MySessionCallback())
            .build()
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val powerManager = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "AuraPlayer::PlaybackWakeLock"
                ).apply { acquire(10 * 60 * 1000L) }
            }
            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
                wifiLock = wifiManager.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "AuraPlayer::PlaybackWifiLock"
                ).apply { acquire() }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun initLegacyEffects(sessionId: Int) {
        try {
            bassBoost = BassBoost(0, sessionId).apply { enabled = false }
            equalizer = Equalizer(0, sessionId).apply { 
                enabled = false
                val numBands = numberOfBands.toInt()
                for (band in 0 until numBands) {
                    setBandLevel(band.toShort(), 0)
                }
            }
            presetReverb = PresetReverb(0, sessionId).apply { enabled = false }
            virtualizer = Virtualizer(0, sessionId).apply { enabled = false }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes > 0) {
            sleepTimerJob = CoroutineScope(Dispatchers.Main).launch {
                delay(minutes * 60 * 1000L)
                exoPlayer?.pause()
            }
        }
    }

    private inner class MySessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand("SET_BASS_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_EQ_PRESET", Bundle.EMPTY))
                .add(SessionCommand("SET_EQ_BAND", Bundle.EMPTY))
                .add(SessionCommand("SET_REVERB_PRESET", Bundle.EMPTY))
                .add(SessionCommand("SET_VIRTUALIZER_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_SLEEP_TIMER", Bundle.EMPTY))
                .add(SessionCommand("SET_PREAMP", Bundle.EMPTY))
                .add(SessionCommand("SET_CLARITY", Bundle.EMPTY))
                .add(SessionCommand("RESET_EFFECTS", Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaButtonIntent: Intent
        ): Boolean {
            val keyEvent = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                when (keyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer?.isPlaying == true) exoPlayer?.pause() else exoPlayer?.play()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { exoPlayer?.play(); return true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { exoPlayer?.pause(); return true }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> { exoPlayer?.seekToNextMediaItem(); return true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { exoPlayer?.seekToPreviousMediaItem(); return true }
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        exoPlayer?.pause()
                        exoPlayer?.seekTo(0)
                        return true
                    }
                }
            }
            return super.onMediaButtonEvent(session, controller, mediaButtonIntent)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                "SET_BASS_LEVEL" -> viperProcessor?.bassGain = args.getShort("level", 0) / 100f
                "SET_EQ_BAND" -> {
                    val band = args.getShort("band", 0)
                    val level = args.getShort("level", 0) / 100f
                    when (band) {
                        0 -> viperProcessor?.eqLowGain = level
                        1 -> viperProcessor?.eqMidGain = level
                        2 -> viperProcessor?.eqHighGain = level
                    }
                }
                "SET_CLARITY" -> viperProcessor?.clarityGain = args.getShort("level", 0) / 100f
                "SET_REVERB_PRESET" -> {
                    // Fallback ke legacy
                    presetReverb?.preset = args.getShort("preset", 0)
                }
                "SET_VIRTUALIZER_LEVEL" -> {
                    // Fallback ke legacy
                    virtualizer?.setStrength(args.getShort("level", 0))
                }
                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))
                "SET_PREAMP" -> {
                    // Pre-amp via bass boost
                    val level = args.getShort("level", 0) / 100f
                    viperProcessor?.bassGain = level * 1.5f
                }
                "RESET_EFFECTS" -> {
                    viperProcessor?.bassGain = 0f
                    viperProcessor?.clarityGain = 0f
                    viperProcessor?.eqLowGain = 0f
                    viperProcessor?.eqMidGain = 0f
                    viperProcessor?.eqHighGain = 0f
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        releaseLocks()
        audioFocusManager?.abandonFocus()
        viperProcessor?.release()
        bassBoost?.release()
        equalizer?.release()
        presetReverb?.release()
        virtualizer?.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
