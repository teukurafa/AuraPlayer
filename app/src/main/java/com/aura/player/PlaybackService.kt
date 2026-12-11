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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@UnstableApi
class PlaybackService : MediaSessionService() {

    private val TAG = "PlaybackService"

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private lateinit var auraPrefs: AuraPrefs
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var bassBoost: BassBoost? = null
    private var equalizer: Equalizer? = null
    private var presetReverb: PresetReverb? = null
    private var virtualizer: Virtualizer? = null

    private var currentAudioSessionId: Int = 0
    private var eqBandCount = 5
    private var eqMinLevel = -1500
    private var eqMaxLevel = 1500

    private var sleepTimerJob: Job? = null
    private var positionSaverJob: Job? = null
    private var isRestoringState = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioFocusManager: AudioFocusManager? = null

    override fun onCreate() {
        super.onCreate()
        auraPrefs = AuraPrefs(this)

        exoPlayer = ExoPlayer.Builder(this)
            .setHandleAudioBecomingNoisy(true)
            .build()

        exoPlayer?.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                super.onAudioSessionIdChanged(audioSessionId)
                if (audioSessionId != 0) {
                    currentAudioSessionId = audioSessionId
                    initAudioEffects(audioSessionId)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    acquireLocks()
                    startPeriodicPositionSaver()
                } else {
                    releaseLocks()
                    positionSaverJob?.cancel()
                    persistCurrentPositionOnly()
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (!isRestoringState) {
                    persistFullQueueState()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!isRestoringState) {
                    persistCurrentPositionOnly()
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setShuffleEnabled(shuffleModeEnabled) }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setRepeatMode(repeatMode) }
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setPlaybackSpeed(playbackParameters.speed) }
                }
            }
        })

        currentAudioSessionId = exoPlayer?.audioSessionId ?: 0
        if (currentAudioSessionId != 0) {
            initAudioEffects(currentAudioSessionId)
        }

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

        restoreSavedPlaybackState()
    }

    private fun restoreSavedPlaybackState() {
        serviceScope.launch {
            val player = exoPlayer ?: return@launch
            isRestoringState = true
            try {
                val snapshot = auraPrefs.getSnapshot()

                player.shuffleModeEnabled = snapshot.shuffleEnabled
                player.repeatMode = snapshot.repeatMode
                player.setPlaybackSpeed(snapshot.playbackSpeed.coerceIn(0.25f, 4.0f))

                if (player.mediaItemCount == 0 && snapshot.queueItems.isNotEmpty()) {
                    val safeIndex = snapshot.lastIndex.coerceIn(0, snapshot.queueItems.lastIndex)
                    val safePosition = snapshot.lastPositionMs.coerceAtLeast(0L)
                    player.setMediaItems(snapshot.queueItems, safeIndex, safePosition)
                    player.prepare()
                    player.pause()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gagal memulihkan state pemutaran: ${e.message}")
            } finally {
                isRestoringState = false
            }
        }
    }

    private fun startPeriodicPositionSaver() {
        positionSaverJob?.cancel()
        positionSaverJob = serviceScope.launch {
            while (isActive) {
                delay(5000L)
                persistCurrentPositionOnly()
            }
        }
    }

    private fun persistCurrentPositionOnly() {
        val player = exoPlayer ?: return
        if (player.mediaItemCount == 0) return
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition
        serviceScope.launch {
            auraPrefs.saveLastPositionOnly(idx, pos)
        }
    }

    private fun persistFullQueueState() {
        val player = exoPlayer ?: return
        val count = player.mediaItemCount
        val items = ArrayList<MediaItem>(count)
        for (i in 0 until count) {
            items.add(player.getMediaItemAt(i))
        }
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition
        serviceScope.launch {
            auraPrefs.saveQueueAndPosition(items, idx, pos)
        }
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
            }

            presetReverb = PresetReverb(0, sessionId).apply { enabled = true }
            virtualizer = Virtualizer(0, sessionId).apply { enabled = true }

            serviceScope.launch {
                val snapshot = auraPrefs.getSnapshot()
                bassBoost?.setStrength((snapshot.bassLevel * 1000).toInt().coerceIn(0, 1000).toShort())
                virtualizer?.setStrength((snapshot.virtualizerLevel * 1000).toInt().coerceIn(0, 1000).toShort())
                presetReverb?.preset = snapshot.reverbPreset.toShort()
                snapshot.eqBands.forEachIndexed { bandIndex, normalized ->
                    val gainDb = (normalized - 0.5f) * 24f
                    setEqBandLevel(bandIndex, gainDb)
                }
            }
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
                val mappedBand = when {
                    eqBandCount <= 1 -> 0
                    band >= eqBandCount -> eqBandCount - 1
                    else -> band
                }
                val levelMb = (gainDb * 100).toInt().coerceIn(eqMinLevel, eqMaxLevel)
                eq.setBandLevel(mappedBand.toShort(), levelMb.toShort())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set EQ band: ${e.message}")
        }
    }

    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        serviceScope.launch { auraPrefs.setSleepTimerMinutes(minutes) }
        if (minutes > 0) {
            sleepTimerJob = serviceScope.launch {
                delay(minutes * 60 * 1000L)
                exoPlayer?.pause()
                auraPrefs.setSleepTimerMinutes(0)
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
                .add(SessionCommand("GET_AUDIO_SESSION_ID", Bundle.EMPTY))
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
                "GET_AUDIO_SESSION_ID" -> {
                    val sessionId = exoPlayer?.audioSessionId ?: currentAudioSessionId
                    val resultBundle = Bundle().apply {
                        putInt("session_id", sessionId)
                    }
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, resultBundle)
                    )
                }
                "SET_BASS_LEVEL" -> {
                    val level = args.getShort("level", 0)
                    bassBoost?.setStrength(level)
                    serviceScope.launch { auraPrefs.setBassLevel(level / 1000f) }
                }
                "SET_EQ_BAND" -> {
                    val band = args.getShort("band", 0).toInt()
                    val levelMb = args.getShort("level", 0).toInt()
                    val gainDb = levelMb / 100f
                    setEqBandLevel(band, gainDb)
                    val normalized = ((gainDb / 24f) + 0.5f).coerceIn(0f, 1f)
                    serviceScope.launch { auraPrefs.setEqBand(band, normalized) }
                }
                "SET_REVERB_PRESET" -> {
                    val preset = args.getShort("preset", 0)
                    presetReverb?.preset = preset
                    serviceScope.launch { auraPrefs.setReverbPreset(preset.toInt()) }
                }
                "SET_VIRTUALIZER_LEVEL" -> {
                    val level = args.getShort("level", 0)
                    virtualizer?.setStrength(level)
                    serviceScope.launch { auraPrefs.setVirtualizerLevel(level / 1000f) }
                }
                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))
                "SET_PREAMP" -> {
                    val level = args.getShort("level", 0)
                    bassBoost?.setStrength(level)
                    serviceScope.launch { auraPrefs.setBassLevel(level / 1000f) }
                }
                "RESET_EFFECTS" -> {
                    bassBoost?.setStrength(0)
                    virtualizer?.setStrength(0)
                    for (band in 0 until eqBandCount) {
                        equalizer?.setBandLevel(band.toShort(), 0)
                    }
                    presetReverb?.preset = 0
                    serviceScope.launch { auraPrefs.resetAllEffects() }
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistFullQueueState()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        persistFullQueueState()
        positionSaverJob?.cancel()
        sleepTimerJob?.cancel()
        releaseLocks()
        audioFocusManager?.abandonFocus()
        releaseAudioEffects()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
