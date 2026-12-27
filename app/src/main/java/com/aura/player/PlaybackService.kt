package com.aura.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.DefaultMediaNotificationProvider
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@UnstableApi
class PlaybackService : MediaSessionService() {

    private val TAG = "PlaybackService"

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var secondaryPlayer: ExoPlayer? = null
    private lateinit var auraPrefs: AuraPrefs
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Mesin DSP Profesional 31-Band & Studio Reverb/Echo (tersinkron di kedua player)
    private val auraDspProcessor = AuraDspProcessor()
    private val secondaryDspProcessor = AuraDspProcessor()
    private var activePresetIndex: Int = 0

    // Pengaturan True Crossfade (overlap 2 ExoPlayer)
    private var fadeInSeconds: Int = 0
    private var fadeOutSeconds: Int = 0
    private var fadeSmoothCurve: Boolean = true

    private var currentAudioSessionId: Int = 0
    private var sleepTimerJob: Job? = null
    private var positionSaverJob: Job? = null
    private var crossfadeMonitorJob: Job? = null
    private var crossfadeJob: Job? = null
    private var isCrossfading: Boolean = false
    private var isPerformingHandoff: Boolean = false
    private var crossfadeTargetIndex: Int = C.INDEX_UNSET
    private var isRestoringState = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        auraPrefs = AuraPrefs(this)

        // Konfigurasi Notification Provider agar ikon & kontrol Lockscreen tampil rapi
        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_launcher_foreground)
            }
        setMediaNotificationProvider(notificationProvider)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // Primary player memegang AudioFocus dan terhubung ke MediaSession
        exoPlayer = ExoPlayer.Builder(this, buildDspRenderersFactory(auraDspProcessor))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        // Secondary player khusus untuk overlap True Crossfade (tanpa mengambil alih AudioFocus)
        secondaryPlayer = ExoPlayer.Builder(this, buildDspRenderersFactory(secondaryDspProcessor))
            .setAudioAttributes(audioAttributes, false)
            .build()

        exoPlayer?.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                super.onAudioSessionIdChanged(audioSessionId)
                if (audioSessionId != 0) {
                    currentAudioSessionId = audioSessionId
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    acquireLocks()
                    startPeriodicPositionSaver()
                    startCrossfadeMonitor()
                } else {
                    if (!isPerformingHandoff) {
                        cancelCrossfade(restorePrimaryVolume = true)
                    }
                    crossfadeMonitorJob?.cancel()
                    releaseLocks()
                    positionSaverJob?.cancel()
                    persistCurrentPositionOnly()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                // Jika user melakukan seek manual atau skip lagu saat overlap, batalkan crossfade
                if (isCrossfading && !isPerformingHandoff &&
                    (reason == Player.DISCONTINUITY_REASON_SEEK ||
                        reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT ||
                        reason == Player.DISCONTINUITY_REASON_SKIP)
                ) {
                    cancelCrossfade(restorePrimaryVolume = true)
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (!isRestoringState) {
                    persistFullQueueState()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (!isPerformingHandoff && isCrossfading) {
                    cancelCrossfade(restorePrimaryVolume = true)
                }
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
                secondaryPlayer?.setPlaybackSpeed(playbackParameters.speed)
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setPlaybackSpeed(playbackParameters.speed) }
                }
            }
        })

        currentAudioSessionId = exoPlayer?.audioSessionId ?: 0

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, exoPlayer!!)
            .setSessionActivity(pendingIntent)
            .setCallback(MySessionCallback())
            .build()

        restoreSavedPlaybackAndDspState()
    }

    private fun buildDspRenderersFactory(processor: AuraDspProcessor): DefaultRenderersFactory {
        return object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(processor))
                    .build()
            }
        }
    }

    private fun syncDspToSecondary() {
        secondaryDspProcessor.dspEnabled = auraDspProcessor.dspEnabled
        secondaryDspProcessor.preampDb = auraDspProcessor.preampDb
        secondaryDspProcessor.setSubBass(auraDspProcessor.subBassBoost)
        secondaryDspProcessor.stereoWidth = auraDspProcessor.stereoWidth
        secondaryDspProcessor.stereoBalance = auraDspProcessor.stereoBalance
        secondaryDspProcessor.limiterEnabled = auraDspProcessor.limiterEnabled
        secondaryDspProcessor.reverbMix = auraDspProcessor.reverbMix
        secondaryDspProcessor.reverbRoomSize = auraDspProcessor.reverbRoomSize
        secondaryDspProcessor.reverbDamping = auraDspProcessor.reverbDamping
        secondaryDspProcessor.echoDelayMs = auraDspProcessor.echoDelayMs
        secondaryDspProcessor.setAllBandsDb(auraDspProcessor.getAllBandsDb())
    }

    private fun computeFadeOutVolume(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (fadeSmoothCurve) {
            cos(p * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
        } else {
            (1f - p).coerceIn(0f, 1f)
        }
    }

    private fun computeFadeInVolume(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (fadeSmoothCurve) {
            sin(p * (PI / 2.0)).toFloat().coerceIn(0f, 1f)
        } else {
            p.coerceIn(0f, 1f)
        }
    }

    private fun isCrossfadeEnabled(): Boolean = fadeInSeconds > 0 || fadeOutSeconds > 0

    private fun startCrossfadeMonitor() {
        crossfadeMonitorJob?.cancel()
        crossfadeMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(150L)
                val primary = exoPlayer ?: continue
                if (!primary.isPlaying || isCrossfading || isPerformingHandoff) continue
                if (!isCrossfadeEnabled()) continue
                if (primary.mediaItemCount <= 1 && primary.repeatMode != Player.REPEAT_MODE_ALL) continue

                val duration = primary.duration
                if (duration == C.TIME_UNSET || duration <= 4000L) continue

                val fadeOutMs = fadeOutSeconds.coerceAtLeast(1) * 1000L
                val minRequiredDuration = maxOf(fadeOutMs, fadeInSeconds * 1000L) + 2500L
                if (duration <= minRequiredDuration) continue

                val remaining = duration - primary.currentPosition
                if (remaining in 400L..fadeOutMs) {
                    val nextIdx = primary.nextMediaItemIndex
                    if (nextIdx != C.INDEX_UNSET && nextIdx in 0 until primary.mediaItemCount) {
                        beginTrueCrossfade(nextIdx, remaining)
                    }
                }
            }
        }
    }

    private fun beginTrueCrossfade(nextIndex: Int, remainingMs: Long) {
        val primary = exoPlayer ?: return
        val secondary = secondaryPlayer ?: return
        val nextItem = runCatching { primary.getMediaItemAt(nextIndex) }.getOrNull() ?: return

        isCrossfading = true
        crossfadeTargetIndex = nextIndex
        syncDspToSecondary()

        val fadeOutDurationMs = remainingMs.coerceAtLeast(400L)
        val fadeInDurationMs = if (fadeInSeconds > 0) {
            (fadeInSeconds * 1000L).coerceAtMost(fadeOutDurationMs)
        } else {
            150L
        }

        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            try {
                secondary.stop()
                secondary.clearMediaItems()
                secondary.setMediaItem(nextItem)
                secondary.setPlaybackSpeed(primary.playbackParameters.speed)
                secondary.volume = if (fadeInSeconds > 0) 0f else 1f
                secondary.prepare()
                secondary.play()

                val tickMs = 40L
                val startTime = System.currentTimeMillis()
                while (isActive && isCrossfading) {
                    val elapsed = System.currentTimeMillis() - startTime
                    val outProgress = (elapsed.toFloat() / fadeOutDurationMs.toFloat()).coerceIn(0f, 1f)
                    val inProgress = (elapsed.toFloat() / fadeInDurationMs.toFloat()).coerceIn(0f, 1f)

                    primary.volume = if (fadeOutSeconds > 0) computeFadeOutVolume(outProgress) else 1f
                    secondary.volume = if (fadeInSeconds > 0) computeFadeInVolume(inProgress) else 1f

                    if (elapsed >= fadeOutDurationMs) break
                    delay(tickMs)
                }

                if (!isActive || !isCrossfading) return@launch

                // Handoff mulus ke primary player pada posisi yang sama dengan secondary player
                isPerformingHandoff = true
                val handoffPos = secondary.currentPosition.coerceAtLeast(0L)
                primary.seekTo(nextIndex, handoffPos)
                primary.volume = 1f
                if (!primary.isPlaying) primary.play()

                // Beri jeda mikro agar buffer primary langsung terdengar sebelum secondary dilepas
                delay(40L)
                secondary.stop()
                secondary.clearMediaItems()
                secondary.volume = 1f

                // Jika fadeInSeconds lebih panjang dari fadeOutSeconds, lanjutkan sisa fade-in di primary
                val remainingFadeInMs = (fadeInSeconds * 1000L) - fadeOutDurationMs
                if (remainingFadeInMs > 100L) {
                    val startExtra = System.currentTimeMillis()
                    while (isActive) {
                        val elapsedExtra = System.currentTimeMillis() - startExtra
                        val totalProgress = ((fadeOutDurationMs + elapsedExtra).toFloat() / (fadeInSeconds * 1000L).toFloat()).coerceIn(0f, 1f)
                        primary.volume = computeFadeInVolume(totalProgress)
                        if (elapsedExtra >= remainingFadeInMs) break
                        delay(tickMs)
                    }
                    primary.volume = 1f
                }
            } catch (e: Exception) {
                Log.e(TAG, "Crossfade error: ${e.message}")
                primary.volume = 1f
                secondary.stop()
                secondary.clearMediaItems()
            } finally {
                isPerformingHandoff = false
                isCrossfading = false
                crossfadeTargetIndex = C.INDEX_UNSET
            }
        }
    }

    private fun cancelCrossfade(restorePrimaryVolume: Boolean) {
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfading = false
        isPerformingHandoff = false
        crossfadeTargetIndex = C.INDEX_UNSET

        secondaryPlayer?.let {
            it.stop()
            it.clearMediaItems()
            it.volume = 1f
        }
        if (restorePrimaryVolume) {
            exoPlayer?.volume = 1f
        }
    }

    private fun restoreSavedPlaybackAndDspState() {
        serviceScope.launch {
            val player = exoPlayer ?: return@launch
            isRestoringState = true
            try {
                val snapshot = auraPrefs.getSnapshot()

                // 1. Pulihkan seluruh parameter mesin DSP 31-Band & Studio Reverb
                activePresetIndex = snapshot.eqPreset
                auraDspProcessor.dspEnabled = snapshot.dspEnabled
                auraDspProcessor.preampDb = snapshot.preampDb
                auraDspProcessor.setSubBass(snapshot.subBassBoost)
                auraDspProcessor.stereoWidth = snapshot.stereoWidth
                auraDspProcessor.stereoBalance = snapshot.stereoBalance
                auraDspProcessor.limiterEnabled = snapshot.limiterEnabled
                auraDspProcessor.reverbMix = snapshot.reverbMix
                auraDspProcessor.reverbRoomSize = snapshot.reverbRoomSize
                auraDspProcessor.reverbDamping = snapshot.reverbDamping
                auraDspProcessor.echoDelayMs = snapshot.echoDelayMs
                auraDspProcessor.setAllBandsDb(snapshot.eq31BandsDb)
                syncDspToSecondary()

                // 2. Pulihkan pengaturan True Crossfade (Fade-In / Fade-Out / Kurva)
                fadeInSeconds = snapshot.fadeInSeconds
                fadeOutSeconds = snapshot.fadeOutSeconds
                fadeSmoothCurve = snapshot.fadeSmoothCurve

                // 3. Pulihkan antrean, posisi detik, shuffle, repeat, & kecepatan putar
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
                Log.e(TAG, "Gagal memulihkan state pemutaran & DSP: ${e.message}")
            } finally {
                isRestoringState = false
            }
        }
    }

    private fun persistCurrentDspToPrefs() {
        syncDspToSecondary()
        val bandsSnapshot = auraDspProcessor.getAllBandsDb()
        serviceScope.launch {
            auraPrefs.saveFullDspState(
                dspEnabled = auraDspProcessor.dspEnabled,
                eqPreset = activePresetIndex,
                preampDb = auraDspProcessor.preampDb,
                subBassBoost = auraDspProcessor.subBassBoost,
                stereoWidth = auraDspProcessor.stereoWidth,
                stereoBalance = auraDspProcessor.stereoBalance,
                limiterEnabled = auraDspProcessor.limiterEnabled,
                reverbMix = auraDspProcessor.reverbMix,
                reverbRoomSize = auraDspProcessor.reverbRoomSize,
                reverbDamping = auraDspProcessor.reverbDamping,
                echoDelayMs = auraDspProcessor.echoDelayMs,
                eq31BandsDb = bandsSnapshot
            )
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
                @Suppress("DEPRECATION")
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

    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        serviceScope.launch { auraPrefs.setSleepTimerMinutes(minutes) }
        if (minutes > 0) {
            sleepTimerJob = serviceScope.launch {
                delay(minutes * 60 * 1000L)
                cancelCrossfade(restorePrimaryVolume = true)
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
                .add(SessionCommand("UPDATE_DSP_STATE", Bundle.EMPTY))
                .add(SessionCommand("SET_EQ31_BAND", Bundle.EMPTY))
                .add(SessionCommand("APPLY_EQ31_PRESET", Bundle.EMPTY))
                .add(SessionCommand("SET_BASS_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_EQ_BAND", Bundle.EMPTY))
                .add(SessionCommand("SET_REVERB_PRESET", Bundle.EMPTY))
                .add(SessionCommand("SET_VIRTUALIZER_LEVEL", Bundle.EMPTY))
                .add(SessionCommand("SET_SLEEP_TIMER", Bundle.EMPTY))
                .add(SessionCommand("SET_PREAMP", Bundle.EMPTY))
                .add(SessionCommand("RESET_EFFECTS", Bundle.EMPTY))
                .add(SessionCommand("GET_AUDIO_SESSION_ID", Bundle.EMPTY))
                .add(SessionCommand("SET_FADE_CONFIG", Bundle.EMPTY))
                .add(SessionCommand("GET_FADE_CONFIG", Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        @Suppress("DEPRECATION")
        override fun onMediaButtonEvent(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaButtonIntent: Intent
        ): Boolean {
            val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                when (keyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer?.isPlaying == true) exoPlayer?.pause() else exoPlayer?.play()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { exoPlayer?.play(); return true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { exoPlayer?.pause(); return true }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        cancelCrossfade(restorePrimaryVolume = true)
                        exoPlayer?.seekToNextMediaItem()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        cancelCrossfade(restorePrimaryVolume = true)
                        exoPlayer?.seekToPreviousMediaItem()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        cancelCrossfade(restorePrimaryVolume = true)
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

                "GET_FADE_CONFIG" -> {
                    val resultBundle = Bundle().apply {
                        putInt("fade_in_seconds", fadeInSeconds)
                        putInt("fade_out_seconds", fadeOutSeconds)
                        putBoolean("smooth_curve", fadeSmoothCurve)
                    }
                    return Futures.immediateFuture(
                        SessionResult(SessionResult.RESULT_SUCCESS, resultBundle)
                    )
                }

                "SET_FADE_CONFIG" -> {
                    fadeInSeconds = args.getInt("fade_in_seconds", fadeInSeconds).coerceIn(0, 12)
                    fadeOutSeconds = args.getInt("fade_out_seconds", fadeOutSeconds).coerceIn(0, 12)
                    fadeSmoothCurve = args.getBoolean("smooth_curve", fadeSmoothCurve)
                    if (!isCrossfadeEnabled()) {
                        cancelCrossfade(restorePrimaryVolume = true)
                    }
                    serviceScope.launch {
                        auraPrefs.setFadeConfig(fadeInSeconds, fadeOutSeconds, fadeSmoothCurve)
                    }
                }

                "UPDATE_DSP_STATE" -> {
                    if (args.containsKey("dsp_enabled")) {
                        auraDspProcessor.dspEnabled = args.getBoolean("dsp_enabled", true)
                    }
                    if (args.containsKey("preamp_db")) {
                        auraDspProcessor.preampDb = args.getFloat("preamp_db", 0f)
                    }
                    if (args.containsKey("sub_bass")) {
                        auraDspProcessor.setSubBass(args.getFloat("sub_bass", 0f))
                    }
                    if (args.containsKey("stereo_width")) {
                        auraDspProcessor.stereoWidth = args.getFloat("stereo_width", 1.0f)
                    }
                    if (args.containsKey("stereo_balance")) {
                        auraDspProcessor.stereoBalance = args.getFloat("stereo_balance", 0f)
                    }
                    if (args.containsKey("limiter_enabled")) {
                        auraDspProcessor.limiterEnabled = args.getBoolean("limiter_enabled", true)
                    }
                    if (args.containsKey("reverb_mix")) {
                        auraDspProcessor.reverbMix = args.getFloat("reverb_mix", 0f)
                    }
                    if (args.containsKey("reverb_room")) {
                        auraDspProcessor.reverbRoomSize = args.getFloat("reverb_room", 0.55f)
                    }
                    if (args.containsKey("reverb_damp")) {
                        auraDspProcessor.reverbDamping = args.getFloat("reverb_damp", 0.35f)
                    }
                    if (args.containsKey("echo_delay_ms")) {
                        auraDspProcessor.echoDelayMs = args.getFloat("echo_delay_ms", 140f)
                    }
                    persistCurrentDspToPrefs()
                }

                "SET_EQ31_BAND" -> {
                    val band = args.getInt("band", 0)
                    val gainDb = args.getFloat("gain_db", 0f)
                    auraDspProcessor.setBandGainDb(band, gainDb)
                    activePresetIndex = -1
                    persistCurrentDspToPrefs()
                }

                "APPLY_EQ31_PRESET" -> {
                    val presetIdx = args.getInt("preset_index", 0)
                    val preset = DspCatalog.presets.getOrNull(presetIdx)
                    if (preset != null) {
                        activePresetIndex = presetIdx
                        auraDspProcessor.setAllBandsDb(preset.gainsDb)
                        persistCurrentDspToPrefs()
                    }
                }

                "SET_BASS_LEVEL" -> {
                    val level = args.getShort("level", 0) / 1000f
                    auraDspProcessor.setSubBass(level)
                    persistCurrentDspToPrefs()
                }

                "SET_VIRTUALIZER_LEVEL" -> {
                    val level = args.getShort("level", 0) / 1000f
                    auraDspProcessor.stereoWidth = 1.0f + level
                    persistCurrentDspToPrefs()
                }

                "SET_REVERB_PRESET" -> {
                    val preset = args.getShort("preset", 0).toInt()
                    when (preset) {
                        0 -> auraDspProcessor.reverbMix = 0f
                        1 -> { auraDspProcessor.reverbMix = 0.22f; auraDspProcessor.reverbRoomSize = 0.35f }
                        2 -> { auraDspProcessor.reverbMix = 0.42f; auraDspProcessor.reverbRoomSize = 0.65f }
                        else -> { auraDspProcessor.reverbMix = 0.65f; auraDspProcessor.reverbRoomSize = 0.88f }
                    }
                    persistCurrentDspToPrefs()
                }

                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))

                "SET_PREAMP" -> {
                    val db = args.getFloat("preamp_db", (args.getShort("level", 0) / 1000f) * 12f)
                    auraDspProcessor.preampDb = db.coerceIn(-12f, 12f)
                    persistCurrentDspToPrefs()
                }

                "RESET_EFFECTS" -> {
                    activePresetIndex = 0
                    auraDspProcessor.resetAll()
                    syncDspToSecondary()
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
        val player = exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        persistFullQueueState()
        crossfadeMonitorJob?.cancel()
        cancelCrossfade(restorePrimaryVolume = false)
        positionSaverJob?.cancel()
        sleepTimerJob?.cancel()
        releaseLocks()
        secondaryPlayer?.release()
        secondaryPlayer = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
