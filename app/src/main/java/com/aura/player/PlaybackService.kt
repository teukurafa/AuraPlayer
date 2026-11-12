package com.aura.player

import android.app.PendingIntent
import android.content.Intent
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.LoudnessEnhancer
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import androidx.annotation.RequiresApi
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
    
    // DynamicsProcessing (EQ, Bass, Limiter)
    private var dynamicsProcessing: DynamicsProcessing? = null
    
    // Reverb
    private var environmentalReverb: EnvironmentalReverb? = null
    
    // Volume Boost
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
            // Reverb
            environmentalReverb = EnvironmentalReverb(0, sessionId).apply {
                enabled = true
                roomLevel = -1000
                reverbLevel = -1000
                decayTime = 1000
                reflectionsLevel = -1000
            }
            
            // LoudnessEnhancer
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                enabled = true
                setTargetGain(0)
            }
            
            // DynamicsProcessing (API 28+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                initDynamicsProcessing(sessionId)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun initDynamicsProcessing(sessionId: Int) {
        try {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,      // 2 channel (stereo)
                true,   // preEQ
                3,      // 3 band preEQ (bass boost)
                true,   // multiBand
                5,      // 5 band multiBand (EQ)
                true,   // postEQ
                3,      // 3 band postEQ (clarity)
                true    // limiter
            ).build()
            
            dynamicsProcessing = DynamicsProcessing(0, sessionId, config).apply {
                enabled = true
            }
            
            // Setup PreEQ (Bass Boost)
            val preEq = dynamicsProcessing?.preEq
            preEq?.setEnabled(true)
            for (i in 0 until 3) {
                val band = preEq?.getBand(i)
                band?.setEnabled(true)
                band?.setFrequency(if (i == 0) 60f else if (i == 1) 120f else 250f)
                band?.setGain(0f)
            }
            
            // Setup MultiBand EQ (5 band)
            val mbEq = dynamicsProcessing?.mbEq
            mbEq?.setEnabled(true)
            val mbFreqs = listOf(60f, 230f, 910f, 3600f, 14000f)
            for (i in 0 until 5) {
                val band = mbEq?.getBand(i)
                band?.setEnabled(true)
                band?.setFrequency(mbFreqs[i])
                band?.setGain(0f)
            }
            
            // Setup PostEQ (Clarity)
            val postEq = dynamicsProcessing?.postEq
            postEq?.setEnabled(true)
            for (i in 0 until 3) {
                val band = postEq?.getBand(i)
                band?.setEnabled(true)
                band?.setFrequency(if (i == 0) 4000f else if (i == 1) 8000f else 12000f)
                band?.setGain(0f)
            }
            
            // Setup Limiter
            val limiter = dynamicsProcessing?.limiter
            limiter?.setEnabled(true)
            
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
                .add(SessionCommand("SET_EQ_BAND", Bundle.EMPTY))
                .add(SessionCommand("SET_REVERB_PRESET", Bundle.EMPTY))
                .add(SessionCommand("SET_VIRTUALIZER_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_SLEEP_TIMER", Bundle.EMPTY))
                .add(SessionCommand("SET_PREAMP", Bundle.EMPTY))
                .add(SessionCommand("SET_CLARITY", Bundle.EMPTY))
                .add(SessionCommand("SET_LOUDNESS", Bundle.EMPTY))
                .add(SessionCommand("RESET_EFFECTS", Bundle.EMPTY))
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
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
                        val level = args.getShort("level", 0).toInt() / 1000f
                        val preEq = dynamicsProcessing?.preEq
                        for (i in 0 until 3) {
                            preEq?.getBand(i)?.setGain(level * 15f)
                        }
                    }
                }
                "SET_EQ_BAND" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
                        val band = args.getShort("band", 0).toInt()
                        val level = args.getShort("level", 0).toInt() / 100f
                        dynamicsProcessing?.mbEq?.getBand(band)?.setGain(level)
                    }
                }
                "SET_CLARITY" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
                        val level = args.getShort("level", 0).toInt() / 100f
                        val postEq = dynamicsProcessing?.postEq
                        for (i in 0 until 3) {
                            postEq?.getBand(i)?.setGain(level)
                        }
                    }
                }
                "SET_REVERB_PRESET" -> {
                    val preset = args.getShort("preset", 0)
                    environmentalReverb?.let { reverb ->
                        when (preset.toInt()) {
                            0 -> {
                                reverb.roomLevel = -1000
                                reverb.reverbLevel = -1000
                                reverb.decayTime = 1000
                                reverb.reflectionsLevel = -1000
                            }
                            1 -> {
                                reverb.roomLevel = -500
                                reverb.reverbLevel = -300
                                reverb.decayTime = 500
                                reverb.reflectionsLevel = -500
                            }
                            2 -> {
                                reverb.roomLevel = 0
                                reverb.reverbLevel = 0
                                reverb.decayTime = 1500
                                reverb.reflectionsLevel = 0
                            }
                            3 -> {
                                reverb.roomLevel = 500
                                reverb.reverbLevel = 500
                                reverb.decayTime = 3000
                                reverb.reflectionsLevel = 300
                            }
                            4 -> {
                                reverb.roomLevel = 1000
                                reverb.reverbLevel = 1000
                                reverb.decayTime = 5000
                                reverb.reflectionsLevel = 500
                            }
                        }
                    }
                }
                "SET_LOUDNESS" -> {
                    val gain = args.getShort("level", 0).toInt()
                    loudnessEnhancer?.setTargetGain(gain)
                }
                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))
                "SET_PREAMP" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
                        val level = args.getShort("level", 0).toInt() / 100f
                        dynamicsProcessing?.inputGain = level
                    }
                }
                "RESET_EFFECTS" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynamicsProcessing != null) {
                        val preEq = dynamicsProcessing?.preEq
                        for (i in 0 until 3) preEq?.getBand(i)?.setGain(0f)
                        val mbEq = dynamicsProcessing?.mbEq
                        for (i in 0 until 5) mbEq?.getBand(i)?.setGain(0f)
                        val postEq = dynamicsProcessing?.postEq
                        for (i in 0 until 3) postEq?.getBand(i)?.setGain(0f)
                        dynamicsProcessing?.inputGain = 0f
                    }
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
        dynamicsProcessing?.release()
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
