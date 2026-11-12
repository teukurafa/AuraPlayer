package com.aura.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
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
    
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var virtualizer: Virtualizer? = null
    private var environmentalReverb: EnvironmentalReverb? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var sleepTimerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioFocusManager: AudioFocusManager? = null
    
    private var viperProcessor: ViperAudioProcessor? = null

    override fun onCreate() {
        super.onCreate()
        
        viperProcessor = ViperAudioProcessor(this).apply {
            nativeProcessing = false
        }
        val processors = arrayOf<AudioProcessor>(viperProcessor!!)
        
        val audioSink = DefaultAudioSink.Builder(this)
            .setAudioProcessors(processors)
            .build()
        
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
                initAudioEffects(audioSessionId)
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

    private fun initAudioEffects(sessionId: Int) {
        try {
            // Bass Boost: skala 0-2000 (2x lipat)
            bassBoost = BassBoost(0, sessionId).apply { enabled = true }
            
            // Equalizer: 5-band, gain 0-24 dB
            equalizer = Equalizer(0, sessionId).apply { 
                enabled = true
                val numBands = numberOfBands.toInt()
                for (band in 0 until numBands) {
                    setBandLevel(band.toShort(), 0)
                }
            }
            
            // Virtualizer: skala 0-2000 (2x lipat)
            virtualizer = Virtualizer(0, sessionId).apply { enabled = true }
            
            // EnvironmentalReverb: gema yang jauh lebih terasa
            environmentalReverb = EnvironmentalReverb(0, sessionId).apply {
                enabled = true
                // Default: tidak ada gema
                roomLevel = -1000  // -1000 = flat, 0 = max
                reverbLevel = -1000
                decayTime = 1000
                reflectionsLevel = -1000
            }
            
            // LoudnessEnhancer: volume boost
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                enabled = true
                setTargetGain(0) // 0 mB = flat
            }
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
                .add(SessionCommand("TOGGLE_NATIVE", Bundle.EMPTY))
                .add(SessionCommand("SET_LOUDNESS", Bundle.EMPTY))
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
                "SET_BASS_LEVEL" -> {
                    // Skala 0-2000 (2x lipat dari sebelumnya)
                    val level = args.getShort("level", 0)
                    bassBoost?.setStrength(level)
                }
                "SET_EQ_BAND" -> {
                    // Gain 0-24 dB (2x lipat)
                    val band = args.getShort("band", 0)
                    val level = args.getShort("level", 0)
                    equalizer?.setBandLevel(band, level)
                }
                "SET_VIRTUALIZER_LEVEL" -> {
                    // Skala 0-2000 (2x lipat)
                    val level = args.getShort("level", 0)
                    virtualizer?.setStrength(level)
                }
                "SET_REVERB_PRESET" -> {
                    // Gunakan EnvironmentalReverb dengan preset manual
                    val preset = args.getShort("preset", 0)
                    environmentalReverb?.let { reverb ->
                        when (preset.toInt()) {
                            0 -> { // Mati
                                reverb.roomLevel = -1000
                                reverb.reverbLevel = -1000
                                reverb.decayTime = 1000
                                reverb.reflectionsLevel = -1000
                            }
                            1 -> { // Kecil
                                reverb.roomLevel = -500
                                reverb.reverbLevel = -300
                                reverb.decayTime = 500
                                reverb.reflectionsLevel = -500
                            }
                            2 -> { // Sedang
                                reverb.roomLevel = 0
                                reverb.reverbLevel = 0
                                reverb.decayTime = 1500
                                reverb.reflectionsLevel = 0
                            }
                            3 -> { // Besar
                                reverb.roomLevel = 500
                                reverb.reverbLevel = 500
                                reverb.decayTime = 3000
                                reverb.reflectionsLevel = 300
                            }
                            4 -> { // Aula
                                reverb.roomLevel = 1000
                                reverb.reverbLevel = 1000
                                reverb.decayTime = 5000
                                reverb.reflectionsLevel = 500
                            }
                        }
                    }
                }
                "SET_LOUDNESS" -> {
                    // LoudnessEnhancer: 0-2000 mB (2x lipat)
                    val gain = args.getShort("level", 0).toInt()
                    loudnessEnhancer?.setTargetGain(gain)
                }
                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))
                "SET_PREAMP" -> bassBoost?.setStrength(args.getShort("level", 0))
                "SET_CLARITY" -> {
                    // Clarity tidak ada di AudioEffect Android, skip
                }
                "TOGGLE_NATIVE" -> {
                    val enabled = args.getBoolean("enabled", false)
                    viperProcessor?.nativeProcessing = enabled
                }
                "RESET_EFFECTS" -> {
                    bassBoost?.setStrength(0)
                    virtualizer?.setStrength(0)
                    equalizer?.usePreset(0)
                    environmentalReverb?.let { reverb ->
                        reverb.roomLevel = -1000
                        reverb.reverbLevel = -1000
                        reverb.decayTime = 1000
                        reverb.reflectionsLevel = -1000
                    }
                    loudnessEnhancer?.setTargetGain(0)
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
        bassBoost?.release()
        equalizer?.release()
        virtualizer?.release()
        environmentalReverb?.release()
        loudnessEnhancer?.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
