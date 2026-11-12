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
import android.util.Log
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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

    private val TAG = "PlaybackService"
    
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    
    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null
    
    private var eqBandCount = 5
    private var eqMinLevel = -1500
    private var eqMaxLevel = 1500

    private var sleepTimerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioFocusManager: AudioFocusManager? = null

    override fun onCreate() {
        super.onCreate()
        
        exoPlayer = ExoPlayer.Builder(this)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer?.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                super.onAudioSessionIdChanged(audioSessionId)
                if (audioSessionId != 0) {
                    initAudioEffects(audioSessionId)
                }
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
        releaseAudioEffects()
        
        try {
            bassBoost = BassBoost(0, sessionId).apply { enabled = true }
            
            equalizer = Equalizer(0, sessionId).apply { 
                enabled = true
                eqBandCount = numberOfBands.toInt()
                val range = bandLevelRange
                eqMinLevel = range[0].toInt()
                eqMaxLevel = range[1].toInt()
                
                Log.i(TAG, "Equalizer: $eqBandCount bands, range $eqMinLevel to $eqMaxLevel mB")
                
                // Set semua band ke 0 (flat)
                for (band in 0 until eqBandCount) {
                    setBandLevel(band.toShort(), 0)
                }
            }
            
            presetReverb = PresetReverb(0, sessionId).apply { enabled = true }
            virtualizer = Virtualizer(0, sessionId).apply { enabled = true }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseAudioEffects() {
        try {
            bassBoost?.release()
            equalizer?.release()
            presetReverb?.release()
            virtualizer?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        bassBoost = null
        equalizer = null
        presetReverb = null
        virtualizer = null
    }

    private fun setEqBandLevel(band: Int, gainDb: Float) {
        try {
            equalizer?.let { eq ->
                // Petakan band 0-4 ke band yang tersedia (0..eqBandCount-1)
                val mappedBand = when {
                    eqBandCount <= 1 -> 0
                    band >= eqBandCount -> eqBandCount - 1
                    else -> band
                }
                
                // Konversi gainDb (-12..+12) ke mB (-1200..+1200)
                val levelMb = (gainDb * 100).toInt().coerceIn(eqMinLevel, eqMaxLevel)
                
                eq.setBandLevel(mappedBand.toShort(), levelMb.toShort())
                Log.i(TAG, "EQ band $mappedBand set to $levelMb mB")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set EQ band: ${e.message}")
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
                "SET_BASS_LEVEL" -> bassBoost?.setStrength(args.getShort("level", 0))
                "SET_EQ_BAND" -> {
                    val band = args.getShort("band", 0).toInt()
                    val levelMb = args.getShort("level", 0).toInt()
                    // levelMb sudah dalam mB (-1200..+1200)
                    setEqBandLevel(band, levelMb / 100f)
                }
                "SET_REVERB_PRESET" -> presetReverb?.preset = args.getShort("preset", 0)
                "SET_VIRTUALIZER_LEVEL" -> virtualizer?.setStrength(args.getShort("level", 0))
                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))
                "SET_PREAMP" -> bassBoost?.setStrength(args.getShort("level", 0))
                "RESET_EFFECTS" -> {
                    bassBoost?.setStrength(0)
                    virtualizer?.setStrength(0)
                    equalizer?.usePreset(0)
                    presetReverb?.preset = 0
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
        releaseAudioEffects()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
