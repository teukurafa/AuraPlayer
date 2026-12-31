package com.aura.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private var playerA: ExoPlayer? = null
    private var playerB: ExoPlayer? = null
    private var activePlayer: ExoPlayer? = null

    private lateinit var auraPrefs: AuraPrefs
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Deteksi Auto-Play Bluetooth (tanpa izin runtime BLUETOOTH_CONNECT)
    private var audioManager: AudioManager? = null
    private var autoPlayBluetooth: Boolean = false
    private var skipSilenceEnabled: Boolean = false
    private var volumeNormalizeEnabled: Boolean = false
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var loudnessSessionId: Int = 0
    private val normalizeTargetGainMb: Int = 350 // +3.5 dB perataan loudness yang halus
    private var audioCallbackInitialized: Boolean = false
    private var lastBtAutoPlayTimeMs: Long = 0L

    private val btDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            // Abaikan panggilan awal saat service baru didaftarkan
            if (!audioCallbackInitialized) return
            if (!autoPlayBluetooth) return

            val hasBtOutput = addedDevices.any { isBluetoothOutputDevice(it) }
            if (!hasBtOutput) return

            val now = System.currentTimeMillis()
            if (now - lastBtAutoPlayTimeMs < 3000L) return
            lastBtAutoPlayTimeMs = now

            serviceScope.launch {
                // Beri jeda singkat agar jalur audio A2DP/Bluetooth stabil
                delay(450L)
                val player = activePlayer ?: return@launch
                if (autoPlayBluetooth && player.mediaItemCount > 0 && !player.isPlaying) {
                    player.play()
                }
            }
        }
    }

    private fun isBluetoothOutputDevice(device: AudioDeviceInfo): Boolean {
        if (!device.isSink) return false
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
            AudioDeviceInfo.TYPE_HEARING_AID -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            else -> false
        }
    }

    private fun updateLoudnessEnhancer(sessionId: Int) {
        if (sessionId == 0) return
        if (!volumeNormalizeEnabled) {
            runCatching { loudnessEnhancer?.enabled = false }
            return
        }
        try {
            if (loudnessEnhancer == null || loudnessSessionId != sessionId) {
                releaseLoudnessEnhancer()
                loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                    setTargetGain(normalizeTargetGainMb)
                    enabled = true
                }
                loudnessSessionId = sessionId
            } else {
                loudnessEnhancer?.setTargetGain(normalizeTargetGainMb)
                loudnessEnhancer?.enabled = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "LoudnessEnhancer unavailable: ${e.message}")
            releaseLoudnessEnhancer()
        }
    }

    private fun releaseLoudnessEnhancer() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null
        loudnessSessionId = 0
    }

    private fun pushWidgetUpdate() {
        val player = activePlayer ?: return
        val currentItem = player.currentMediaItem
        val metadata = currentItem?.mediaMetadata
        val title = metadata?.title?.toString().orEmpty()
        val artist = metadata?.artist?.toString().orEmpty()
        val isPlaying = player.isPlaying
        val artworkUri = metadata?.artworkUri
        val mediaUri = currentItem?.localConfiguration?.uri
        val positionMs = player.currentPosition.coerceAtLeast(0L)
        val durationMs = if (player.duration != C.TIME_UNSET) player.duration.coerceAtLeast(0L) else 0L
        val totalTracks = player.mediaItemCount
        val trackIndex = if (totalTracks > 0) player.currentMediaItemIndex + 1 else 0
        val isShuffleOn = player.shuffleModeEnabled
        val repeatMode = player.repeatMode

        serviceScope.launch(Dispatchers.IO) {
            AuraWidgetProvider.updateAllWidgets(
                context = applicationContext,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                artworkUri = artworkUri,
                positionMs = positionMs,
                durationMs = durationMs,
                trackIndex = trackIndex,
                totalTracks = totalTracks,
                isShuffleOn = isShuffleOn,
                repeatMode = repeatMode,
                mediaUri = mediaUri
            )
        }
    }

    // Mesin DSP Profesional 31-Band & Studio Reverb/Echo untuk masing-masing deck
    private val dspA = AuraDspProcessor()
    private val dspB = AuraDspProcessor()
    private var activePresetIndex: Int = 0

    // State Tempo (Speed) & Nada (Pitch) independen untuk kedua deck
    private var currentPlaybackSpeed: Float = 1.0f
    private var currentPlaybackPitch: Float = 1.0f

    // Pengaturan True Crossfade (Fade-In / Fade-Out / Kurva Halus)
    private var fadeInSeconds: Int = 0
    private var fadeOutSeconds: Int = 0
    private var fadeSmoothCurve: Boolean = true

    private var currentAudioSessionId: Int = 0
    private var sleepTimerJob: Job? = null
    private var sleepAfterCurrentTrack: Boolean = false
    private var positionSaverJob: Job? = null
    private var crossfadeMonitorJob: Job? = null
    private var crossfadeJob: Job? = null

    private var isCrossfading: Boolean = false
    private var isSwappingSession: Boolean = false
    private var preloadedForNextIndex: Int = C.INDEX_UNSET
    private var preloadedForSourceMediaId: String? = null
    private var isRestoringState = false
    private var isExternalQueueMode: Boolean = false

    private var wakeLock: PowerManager.WakeLock? = null

    private fun getIdlePlayer(): ExoPlayer? {
        return if (activePlayer === playerA) playerB else playerA
    }

    private fun getActiveDsp(): AuraDspProcessor {
        return if (activePlayer === playerA) dspA else dspB
    }

    private fun applyPlaybackSpeedAndPitch(speed: Float, pitch: Float) {
        val safeSpeed = speed.coerceIn(0.25f, 4.0f)
        val safePitch = pitch.coerceIn(0.5f, 2.0f)
        currentPlaybackSpeed = safeSpeed
        currentPlaybackPitch = safePitch
        val params = PlaybackParameters(safeSpeed, safePitch)
        playerA?.playbackParameters = params
        playerB?.playbackParameters = params
        serviceScope.launch {
            auraPrefs.setPlaybackSpeed(safeSpeed)
            auraPrefs.setPlaybackPitch(safePitch)
        }
    }

    override fun onCreate() {
        super.onCreate()
        auraPrefs = AuraPrefs(this)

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

        // Dual Deck setara dengan WAKE_MODE_LOCAL agar CPU tidak tidur saat layar terkunci
        playerA = ExoPlayer.Builder(this, buildDspRenderersFactory(dspA))
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        playerB = ExoPlayer.Builder(this, buildDspRenderersFactory(dspB))
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .build()

        activePlayer = playerA

        playerA?.addListener(createDeckListener(playerA!!))
        playerB?.addListener(createDeckListener(playerB!!))

        currentAudioSessionId = activePlayer?.audioSessionId ?: 0

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, activePlayer!!)
            .setSessionActivity(pendingIntent)
            .setCallback(MySessionCallback())
            .build()

        audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager
        audioManager?.registerAudioDeviceCallback(
            btDeviceCallback,
            Handler(Looper.getMainLooper())
        )
        serviceScope.launch {
            delay(1000L)
            audioCallbackInitialized = true
        }

        restoreSavedPlaybackAndDspState()
    }

    private fun createDeckListener(deck: ExoPlayer): Player.Listener {
        return object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (deck !== activePlayer) return
                if (audioSessionId != 0) {
                    currentAudioSessionId = audioSessionId
                    updateLoudnessEnhancer(audioSessionId)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (deck !== activePlayer || isSwappingSession) return
                if (playbackState == Player.STATE_READY) {
                    pushWidgetUpdate()
                }
                if (isCrossfading && playbackState == Player.STATE_ENDED) {
                    val incoming = getIdlePlayer()
                    if (incoming != null && incoming.mediaItemCount > 0) {
                        completeCrossfadeSwap(outgoing = deck, incoming = incoming)
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (deck !== activePlayer) return
                if (isPlaying) {
                    acquireLocks()
                    startPeriodicPositionSaver()
                    startCrossfadeMonitor()
                    updateLoudnessEnhancer(deck.audioSessionId)
                    pushWidgetUpdate()
                } else {
                    if (isSwappingSession) return
                    if (sleepAfterCurrentTrack && deck.pauseAtEndOfMediaItems) {
                        val nearEnd = deck.duration == C.TIME_UNSET ||
                            (deck.duration - deck.currentPosition) <= 1500L ||
                            deck.playbackState == Player.STATE_ENDED
                        if (nearEnd) {
                            sleepAfterCurrentTrack = false
                            deck.pauseAtEndOfMediaItems = false
                            serviceScope.launch { auraPrefs.setSleepTimerMinutes(0) }
                        }
                    }
                    if (isCrossfading && deck.pauseAtEndOfMediaItems) {
                        val incoming = getIdlePlayer()
                        val nearEnd = deck.duration == C.TIME_UNSET ||
                            (deck.duration - deck.currentPosition) <= 1500L ||
                            deck.playbackState == Player.STATE_ENDED
                        if (nearEnd && incoming != null && incoming.mediaItemCount > 0) {
                            completeCrossfadeSwap(outgoing = deck, incoming = incoming)
                            return
                        }
                    }
                    cancelCrossfade(restoreActiveVolume = true)
                    crossfadeMonitorJob?.cancel()
                    releaseLocks()
                    positionSaverJob?.cancel()
                    persistCurrentPositionOnly()
                    pushWidgetUpdate()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (deck !== activePlayer || isSwappingSession) return
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT ||
                    reason == Player.DISCONTINUITY_REASON_SKIP
                ) {
                    if (isCrossfading) {
                        cancelCrossfade(restoreActiveVolume = true)
                    } else {
                        resetPreload()
                    }
                    pushWidgetUpdate()
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (deck !== activePlayer || isSwappingSession) return
                resetPreload()
                if (!isRestoringState) {
                    persistFullQueueState()
                }
                pushWidgetUpdate()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (deck !== activePlayer || isSwappingSession) return
                if (isCrossfading) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        val incoming = getIdlePlayer()
                        if (incoming != null && incoming.mediaItemCount > 0) {
                            completeCrossfadeSwap(outgoing = deck, incoming = incoming)
                            return
                        }
                    } else {
                        cancelCrossfade(restoreActiveVolume = true)
                    }
                }
                if (deck.isPlaying) {
                    acquireLocks()
                }
                resetPreload()
                if (!isRestoringState) {
                    persistCurrentPositionOnly()
                }
                pushWidgetUpdate()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (deck !== activePlayer || isSwappingSession) return
                resetPreload()
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setShuffleEnabled(shuffleModeEnabled) }
                }
                pushWidgetUpdate()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                if (deck !== activePlayer || isSwappingSession) return
                resetPreload()
                if (!isRestoringState) {
                    serviceScope.launch { auraPrefs.setRepeatMode(repeatMode) }
                }
                pushWidgetUpdate()
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                if (deck !== activePlayer || isSwappingSession) return
                currentPlaybackSpeed = playbackParameters.speed
                currentPlaybackPitch = playbackParameters.pitch
                getIdlePlayer()?.playbackParameters = playbackParameters
                if (!isRestoringState) {
                    serviceScope.launch {
                        auraPrefs.setPlaybackSpeed(playbackParameters.speed)
                        auraPrefs.setPlaybackPitch(playbackParameters.pitch)
                    }
                }
            }
        }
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

    private fun syncDspAcrossDecks(source: AuraDspProcessor) {
        val target = if (source === dspA) dspB else dspA
        target.dspEnabled = source.dspEnabled
        target.preampDb = source.preampDb
        target.setSubBass(source.subBassBoost)
        target.stereoWidth = source.stereoWidth
        target.stereoBalance = source.stereoBalance
        target.limiterEnabled = source.limiterEnabled
        target.reverbMix = source.reverbMix
        target.reverbRoomSize = source.reverbRoomSize
        target.reverbDamping = source.reverbDamping
        target.echoDelayMs = source.echoDelayMs
        target.setAllBandsDb(source.getAllBandsDb())
    }

    private fun applyDspToBoth(block: (AuraDspProcessor) -> Unit) {
        block(dspA)
        block(dspB)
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

    private fun resetPreload() {
        preloadedForNextIndex = C.INDEX_UNSET
        preloadedForSourceMediaId = null
        if (!isCrossfading) {
            getIdlePlayer()?.let {
                it.pauseAtEndOfMediaItems = false
                it.stop()
                it.clearMediaItems()
                it.volume = 1f
            }
        }
    }

    private fun preloadNextTrackIfNeeded(active: ExoPlayer, nextIndex: Int) {
        val idle = getIdlePlayer() ?: return
        val currentId = active.currentMediaItem?.mediaId ?: ""
        if (preloadedForNextIndex == nextIndex && preloadedForSourceMediaId == currentId) {
            return
        }

        val count = active.mediaItemCount
        if (nextIndex !in 0 until count) return

        val queueItems = ArrayList<MediaItem>(count)
        for (i in 0 until count) {
            queueItems.add(active.getMediaItemAt(i))
        }

        syncDspAcrossDecks(getActiveDsp())
        idle.pauseAtEndOfMediaItems = false
        idle.stop()
        idle.clearMediaItems()
        idle.volume = if (fadeInSeconds > 0) 0f else 1f
        idle.shuffleModeEnabled = active.shuffleModeEnabled
        idle.repeatMode = active.repeatMode
        idle.playbackParameters = active.playbackParameters
        idle.setMediaItems(queueItems, nextIndex, 0L)
        idle.prepare()
        idle.pause()

        preloadedForNextIndex = nextIndex
        preloadedForSourceMediaId = currentId
    }

    private fun startCrossfadeMonitor() {
        crossfadeMonitorJob?.cancel()
        if (!isCrossfadeEnabled()) return
        crossfadeMonitorJob = serviceScope.launch {
            while (isActive) {
                delay(150L)
                val active = activePlayer ?: continue
                if (!active.isPlaying || isCrossfading || isSwappingSession) continue
                if (sleepAfterCurrentTrack) continue
                if (!isCrossfadeEnabled()) continue
                if (active.mediaItemCount <= 1 && active.repeatMode != Player.REPEAT_MODE_ALL) continue

                val duration = active.duration
                if (duration == C.TIME_UNSET || duration <= 4000L) continue

                val fadeOutMs = fadeOutSeconds.coerceAtLeast(1) * 1000L
                val minRequiredDuration = maxOf(fadeOutMs, fadeInSeconds * 1000L) + 2500L
                if (duration <= minRequiredDuration) continue

                val nextIdx = active.nextMediaItemIndex
                if (nextIdx == C.INDEX_UNSET || nextIdx !in 0 until active.mediaItemCount) continue

                val remaining = duration - active.currentPosition

                if (remaining <= fadeOutMs + 4000L) {
                    preloadNextTrackIfNeeded(active, nextIdx)
                }

                if (remaining in 300L..fadeOutMs) {
                    beginPingPongCrossfade(active, getIdlePlayer() ?: continue, nextIdx, remaining)
                }
            }
        }
    }

    private fun completeCrossfadeSwap(outgoing: ExoPlayer, incoming: ExoPlayer) {
        if (isSwappingSession) return
        isSwappingSession = true
        crossfadeJob?.cancel()
        crossfadeJob = null

        try {
            if (!incoming.isPlaying) {
                incoming.play()
            }
            incoming.pauseAtEndOfMediaItems = false

            outgoing.pauseAtEndOfMediaItems = false
            outgoing.volume = 0f
            outgoing.pause()
            outgoing.stop()
            outgoing.clearMediaItems()
            outgoing.volume = 1f

            activePlayer = incoming
            currentAudioSessionId = incoming.audioSessionId
            updateLoudnessEnhancer(currentAudioSessionId)
            mediaSession?.setPlayer(incoming)

            preloadedForNextIndex = C.INDEX_UNSET
            preloadedForSourceMediaId = null
            persistCurrentPositionOnly()
            pushWidgetUpdate()
        } catch (e: Exception) {
            Log.e(TAG, "Swap error: ${e.message}")
        } finally {
            isSwappingSession = false
            isCrossfading = false
        }

        if (incoming.volume < 0.99f) {
            val startVol = incoming.volume.coerceIn(0f, 1f)
            val remainingRampMs = ((1f - startVol) * fadeInSeconds.coerceAtLeast(1) * 1000L)
                .toLong()
                .coerceIn(120L, 4000L)
            serviceScope.launch {
                val startTime = System.currentTimeMillis()
                while (isActive && activePlayer === incoming && incoming.isPlaying) {
                    val elapsed = System.currentTimeMillis() - startTime
                    val p = (elapsed.toFloat() / remainingRampMs.toFloat()).coerceIn(0f, 1f)
                    incoming.volume = (startVol + (1f - startVol) * p).coerceIn(0f, 1f)
                    if (elapsed >= remainingRampMs) break
                    delay(25L)
                }
                if (activePlayer === incoming) {
                    incoming.volume = 1f
                }
            }
        }
    }

    private fun beginPingPongCrossfade(
        outgoing: ExoPlayer,
        incoming: ExoPlayer,
        nextIndex: Int,
        remainingMs: Long
    ) {
        isCrossfading = true
        outgoing.pauseAtEndOfMediaItems = true

        val fadeOutDurationMs = remainingMs.coerceAtLeast(300L)
        val targetFadeInMs = if (fadeInSeconds > 0) fadeInSeconds * 1000L else 120L
        val overlapDurationMs = maxOf(fadeOutDurationMs, minOf(targetFadeInMs, fadeOutDurationMs))

        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            try {
                if (incoming.mediaItemCount == 0 || preloadedForNextIndex != nextIndex) {
                    preloadNextTrackIfNeeded(outgoing, nextIndex)
                }

                var waitMs = 0L
                while (isActive && isCrossfading &&
                    incoming.playbackState != Player.STATE_READY &&
                    waitMs < 1200L
                ) {
                    delay(20L)
                    waitMs += 20L
                }

                if (!isActive || !isCrossfading) return@launch

                incoming.volume = if (fadeInSeconds > 0) 0f else 1f
                incoming.play()

                var startWait = 0L
                while (isActive && isCrossfading && !incoming.isPlaying && startWait < 300L) {
                    delay(15L)
                    startWait += 15L
                }

                if (!isActive || !isCrossfading) return@launch

                val actualRemaining = (outgoing.duration - outgoing.currentPosition)
                    .takeIf { outgoing.duration != C.TIME_UNSET && it > 250L }
                    ?: overlapDurationMs
                val activeFadeOutMs = actualRemaining.coerceAtMost(fadeOutDurationMs).coerceAtLeast(250L)

                val tickMs = 25L
                val startTime = System.currentTimeMillis()
                while (isActive && isCrossfading) {
                    if (!outgoing.isPlaying || outgoing.playbackState == Player.STATE_ENDED) {
                        break
                    }
                    val elapsed = System.currentTimeMillis() - startTime
                    val outProgress = (elapsed.toFloat() / activeFadeOutMs.toFloat()).coerceIn(0f, 1f)
                    val inProgress = (elapsed.toFloat() / targetFadeInMs.toFloat()).coerceIn(0f, 1f)

                    outgoing.volume = if (fadeOutSeconds > 0) computeFadeOutVolume(outProgress) else 1f
                    incoming.volume = if (fadeInSeconds > 0) computeFadeInVolume(inProgress) else 1f

                    if (elapsed >= activeFadeOutMs) break
                    delay(tickMs)
                }

                if (!isActive || !isCrossfading) return@launch

                completeCrossfadeSwap(outgoing = outgoing, incoming = incoming)
            } catch (e: Exception) {
                Log.e(TAG, "Ping-pong crossfade error: ${e.message}")
                outgoing.pauseAtEndOfMediaItems = false
                activePlayer?.volume = 1f
                getIdlePlayer()?.let {
                    it.pauseAtEndOfMediaItems = false
                    it.stop()
                    it.clearMediaItems()
                    it.volume = 1f
                }
                isSwappingSession = false
                isCrossfading = false
            }
        }
    }

    private fun cancelCrossfade(restoreActiveVolume: Boolean) {
        crossfadeJob?.cancel()
        crossfadeJob = null
        isCrossfading = false
        isSwappingSession = false

        activePlayer?.pauseAtEndOfMediaItems = sleepAfterCurrentTrack
        getIdlePlayer()?.let {
            it.pauseAtEndOfMediaItems = false
            it.stop()
            it.clearMediaItems()
            it.volume = 1f
        }
        preloadedForNextIndex = C.INDEX_UNSET
        preloadedForSourceMediaId = null

        if (restoreActiveVolume) {
            activePlayer?.volume = 1f
        }
    }

    private fun restoreSavedPlaybackAndDspState() {
        serviceScope.launch {
            val player = activePlayer ?: return@launch
            isRestoringState = true
            try {
                val snapshot = auraPrefs.getSnapshot()

                // 1. Pulihkan seluruh parameter mesin DSP 31-Band & Studio Reverb ke kedua deck
                activePresetIndex = snapshot.eqPreset
                applyDspToBoth { dsp ->
                    dsp.dspEnabled = snapshot.dspEnabled
                    dsp.preampDb = snapshot.preampDb
                    dsp.setSubBass(snapshot.subBassBoost)
                    dsp.stereoWidth = snapshot.stereoWidth
                    dsp.stereoBalance = snapshot.stereoBalance
                    dsp.limiterEnabled = snapshot.limiterEnabled
                    dsp.reverbMix = snapshot.reverbMix
                    dsp.reverbRoomSize = snapshot.reverbRoomSize
                    dsp.reverbDamping = snapshot.reverbDamping
                    dsp.echoDelayMs = snapshot.echoDelayMs
                    dsp.setAllBandsDb(snapshot.eq31BandsDb)
                }

                // 2. Pulihkan True Crossfade, Auto-Play Bluetooth, Skip Silence, & Normalisasi Volume
                fadeInSeconds = snapshot.fadeInSeconds
                fadeOutSeconds = snapshot.fadeOutSeconds
                fadeSmoothCurve = snapshot.fadeSmoothCurve
                autoPlayBluetooth = snapshot.autoPlayBluetooth
                skipSilenceEnabled = snapshot.skipSilenceEnabled
                volumeNormalizeEnabled = snapshot.volumeNormalizeEnabled
                playerA?.skipSilenceEnabled = skipSilenceEnabled
                playerB?.skipSilenceEnabled = skipSilenceEnabled
                updateLoudnessEnhancer(player.audioSessionId)

                // 3. Pulihkan antrean, posisi detik, shuffle, repeat, speed, & pitch
                player.shuffleModeEnabled = snapshot.shuffleEnabled
                player.repeatMode = snapshot.repeatMode
                currentPlaybackSpeed = snapshot.playbackSpeed.coerceIn(0.25f, 4.0f)
                currentPlaybackPitch = snapshot.playbackPitch.coerceIn(0.5f, 2.0f)
                val restoredParams = PlaybackParameters(currentPlaybackSpeed, currentPlaybackPitch)
                playerA?.playbackParameters = restoredParams
                playerB?.playbackParameters = restoredParams

                if (player.mediaItemCount == 0 && snapshot.queueItems.isNotEmpty()) {
                    val safeIndex = snapshot.lastIndex.coerceIn(0, snapshot.queueItems.lastIndex)
                    val safePosition = snapshot.lastPositionMs.coerceAtLeast(0L)
                    player.setMediaItems(snapshot.queueItems, safeIndex, safePosition)
                    player.prepare()
                    player.pause()
                    pushWidgetUpdate()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gagal memulihkan state pemutaran & DSP: ${e.message}")
            } finally {
                isRestoringState = false
            }
        }
    }

    private fun persistCurrentDspToPrefs() {
        val activeDsp = getActiveDsp()
        syncDspAcrossDecks(activeDsp)
        val bandsSnapshot = activeDsp.getAllBandsDb()
        serviceScope.launch {
            auraPrefs.saveFullDspState(
                dspEnabled = activeDsp.dspEnabled,
                eqPreset = activePresetIndex,
                preampDb = activeDsp.preampDb,
                subBassBoost = activeDsp.subBassBoost,
                stereoWidth = activeDsp.stereoWidth,
                stereoBalance = activeDsp.stereoBalance,
                limiterEnabled = activeDsp.limiterEnabled,
                reverbMix = activeDsp.reverbMix,
                reverbRoomSize = activeDsp.reverbRoomSize,
                reverbDamping = activeDsp.reverbDamping,
                echoDelayMs = activeDsp.echoDelayMs,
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
        if (isExternalQueueMode) return
        val player = activePlayer ?: return
        if (player.mediaItemCount == 0) return
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition
        serviceScope.launch {
            auraPrefs.saveLastPositionOnly(idx, pos)
        }
    }

    private fun persistFullQueueState() {
        if (isExternalQueueMode) return
        val player = activePlayer ?: return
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
                ).apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60 * 60 * 1000L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock error: ${e.message}")
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        } catch (e: Exception) {
            Log.w(TAG, "ReleaseLock error: ${e.message}")
        }
    }

    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepAfterCurrentTrack = false
        if (!isCrossfading) {
            activePlayer?.pauseAtEndOfMediaItems = false
        }
        serviceScope.launch { auraPrefs.setSleepTimerMinutes(minutes) }
        when {
            minutes == -1 -> {
                sleepAfterCurrentTrack = true
                if (isCrossfading) {
                    cancelCrossfade(restoreActiveVolume = true)
                }
                activePlayer?.pauseAtEndOfMediaItems = true
            }
            minutes > 0 -> {
                sleepTimerJob = serviceScope.launch {
                    delay(minutes * 60 * 1000L)
                    cancelCrossfade(restoreActiveVolume = true)
                    activePlayer?.pause()
                    auraPrefs.setSleepTimerMinutes(0)
                }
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
                .add(SessionCommand("SET_AUTO_PLAY_BLUETOOTH", Bundle.EMPTY))
                .add(SessionCommand("SET_SKIP_SILENCE", Bundle.EMPTY))
                .add(SessionCommand("SET_VOLUME_NORMALIZE", Bundle.EMPTY))
                .add(SessionCommand("SET_PLAYBACK_PITCH", Bundle.EMPTY))
                .add(SessionCommand("SET_VOICE_STYLE", Bundle.EMPTY))
                .add(SessionCommand("SET_QUEUE_MODE", Bundle.EMPTY))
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
                        if (activePlayer?.isPlaying == true) activePlayer?.pause() else activePlayer?.play()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { activePlayer?.play(); return true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { activePlayer?.pause(); return true }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        cancelCrossfade(restoreActiveVolume = true)
                        activePlayer?.seekToNextMediaItem()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        cancelCrossfade(restoreActiveVolume = true)
                        activePlayer?.seekToPreviousMediaItem()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        cancelCrossfade(restoreActiveVolume = true)
                        activePlayer?.pause()
                        activePlayer?.seekTo(0)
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
                "SET_QUEUE_MODE" -> {
                    isExternalQueueMode = args.getBoolean("is_external", false)
                }

                "GET_AUDIO_SESSION_ID" -> {
                    val sessionId = activePlayer?.audioSessionId ?: currentAudioSessionId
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
                        crossfadeMonitorJob?.cancel()
                        cancelCrossfade(restoreActiveVolume = true)
                    } else {
                        resetPreload()
                        if (activePlayer?.isPlaying == true) {
                            startCrossfadeMonitor()
                        }
                    }
                    serviceScope.launch {
                        auraPrefs.setFadeConfig(fadeInSeconds, fadeOutSeconds, fadeSmoothCurve)
                    }
                }

                "SET_AUTO_PLAY_BLUETOOTH" -> {
                    autoPlayBluetooth = args.getBoolean("enabled", autoPlayBluetooth)
                    serviceScope.launch {
                        auraPrefs.setAutoPlayBluetooth(autoPlayBluetooth)
                    }
                }

                "SET_SKIP_SILENCE" -> {
                    skipSilenceEnabled = args.getBoolean("enabled", skipSilenceEnabled)
                    playerA?.skipSilenceEnabled = skipSilenceEnabled
                    playerB?.skipSilenceEnabled = skipSilenceEnabled
                    serviceScope.launch {
                        auraPrefs.setSkipSilenceEnabled(skipSilenceEnabled)
                    }
                }

                "SET_VOLUME_NORMALIZE" -> {
                    volumeNormalizeEnabled = args.getBoolean("enabled", volumeNormalizeEnabled)
                    updateLoudnessEnhancer(activePlayer?.audioSessionId ?: currentAudioSessionId)
                    serviceScope.launch {
                        auraPrefs.setVolumeNormalizeEnabled(volumeNormalizeEnabled)
                    }
                }

                "SET_PLAYBACK_PITCH" -> {
                    val speed = args.getFloat("speed", currentPlaybackSpeed)
                    val pitch = args.getFloat("pitch", currentPlaybackPitch)
                    applyPlaybackSpeedAndPitch(speed, pitch)
                }

                "SET_VOICE_STYLE" -> {
                    val speed = args.getFloat("speed", 1.0f)
                    val pitch = args.getFloat("pitch", 1.0f)
                    val revMix = args.getFloat("reverb_mix", 0f)
                    val revRoom = args.getFloat("reverb_room", 0.55f)
                    val revDamp = args.getFloat("reverb_damp", 0.35f)
                    val echoMs = args.getFloat("echo_delay_ms", 140f)
                    applyPlaybackSpeedAndPitch(speed, pitch)
                    applyDspToBoth { dsp ->
                        dsp.dspEnabled = true
                        dsp.reverbMix = revMix.coerceIn(0f, 1f)
                        dsp.reverbRoomSize = revRoom.coerceIn(0.1f, 0.98f)
                        dsp.reverbDamping = revDamp.coerceIn(0.05f, 0.9f)
                        dsp.echoDelayMs = echoMs.coerceIn(30f, 450f)
                    }
                    persistCurrentDspToPrefs()
                }

                "UPDATE_DSP_STATE" -> {
                    applyDspToBoth { dsp ->
                        if (args.containsKey("dsp_enabled")) {
                            dsp.dspEnabled = args.getBoolean("dsp_enabled", true)
                        }
                        if (args.containsKey("preamp_db")) {
                            dsp.preampDb = args.getFloat("preamp_db", 0f)
                        }
                        if (args.containsKey("sub_bass")) {
                            dsp.setSubBass(args.getFloat("sub_bass", 0f))
                        }
                        if (args.containsKey("stereo_width")) {
                            dsp.stereoWidth = args.getFloat("stereo_width", 1.0f)
                        }
                        if (args.containsKey("stereo_balance")) {
                            dsp.stereoBalance = args.getFloat("stereo_balance", 0f)
                        }
                        if (args.containsKey("limiter_enabled")) {
                            dsp.limiterEnabled = args.getBoolean("limiter_enabled", true)
                        }
                        if (args.containsKey("reverb_mix")) {
                            dsp.reverbMix = args.getFloat("reverb_mix", 0f)
                        }
                        if (args.containsKey("reverb_room")) {
                            dsp.reverbRoomSize = args.getFloat("reverb_room", 0.55f)
                        }
                        if (args.containsKey("reverb_damp")) {
                            dsp.reverbDamping = args.getFloat("reverb_damp", 0.35f)
                        }
                        if (args.containsKey("echo_delay_ms")) {
                            dsp.echoDelayMs = args.getFloat("echo_delay_ms", 140f)
                        }
                    }
                    persistCurrentDspToPrefs()
                }

                "SET_EQ31_BAND" -> {
                    val band = args.getInt("band", 0)
                    val gainDb = args.getFloat("gain_db", 0f)
                    applyDspToBoth { it.setBandGainDb(band, gainDb) }
                    activePresetIndex = -1
                    persistCurrentDspToPrefs()
                }

                "APPLY_EQ31_PRESET" -> {
                    val presetIdx = args.getInt("preset_index", 0)
                    val preset = DspCatalog.presets.getOrNull(presetIdx)
                    if (preset != null) {
                        activePresetIndex = presetIdx
                        applyDspToBoth { it.setAllBandsDb(preset.gainsDb) }
                        persistCurrentDspToPrefs()
                    }
                }

                "SET_BASS_LEVEL" -> {
                    val level = args.getShort("level", 0) / 1000f
                    applyDspToBoth { it.setSubBass(level) }
                    persistCurrentDspToPrefs()
                }

                "SET_VIRTUALIZER_LEVEL" -> {
                    val level = args.getShort("level", 0) / 1000f
                    applyDspToBoth { it.stereoWidth = 1.0f + level }
                    persistCurrentDspToPrefs()
                }

                "SET_REVERB_PRESET" -> {
                    val preset = args.getShort("preset", 0).toInt()
                    applyDspToBoth { dsp ->
                        when (preset) {
                            0 -> dsp.reverbMix = 0f
                            1 -> { dsp.reverbMix = 0.22f; dsp.reverbRoomSize = 0.35f }
                            2 -> { dsp.reverbMix = 0.42f; dsp.reverbRoomSize = 0.65f }
                            else -> { dsp.reverbMix = 0.65f; dsp.reverbRoomSize = 0.88f }
                        }
                    }
                    persistCurrentDspToPrefs()
                }

                "SET_SLEEP_TIMER" -> startSleepTimer(args.getInt("minutes", 0))

                "SET_PREAMP" -> {
                    val db = args.getFloat("preamp_db", (args.getShort("level", 0) / 1000f) * 12f)
                    applyDspToBoth { it.preampDb = db.coerceIn(-12f, 12f) }
                    persistCurrentDspToPrefs()
                }

                "RESET_EFFECTS" -> {
                    activePresetIndex = 0
                    applyDspToBoth { it.resetAll() }
                    applyPlaybackSpeedAndPitch(1.0f, 1.0f)
                    serviceScope.launch { auraPrefs.resetAllEffects() }
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            AuraWidgetProvider.ACTION_WIDGET_PLAY_PAUSE -> {
                val player = activePlayer
                if (player != null && player.mediaItemCount > 0) {
                    if (player.isPlaying) player.pause() else player.play()
                }
            }
            AuraWidgetProvider.ACTION_WIDGET_NEXT -> {
                cancelCrossfade(restoreActiveVolume = true)
                activePlayer?.seekToNextMediaItem()
            }
            AuraWidgetProvider.ACTION_WIDGET_PREV -> {
                cancelCrossfade(restoreActiveVolume = true)
                activePlayer?.seekToPreviousMediaItem()
            }
            AuraWidgetProvider.ACTION_WIDGET_REWIND_10 -> {
                val player = activePlayer
                if (player != null && player.mediaItemCount > 0) {
                    cancelCrossfade(restoreActiveVolume = true)
                    val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                    player.seekTo(target)
                    pushWidgetUpdate()
                }
            }
            AuraWidgetProvider.ACTION_WIDGET_FORWARD_10 -> {
                val player = activePlayer
                if (player != null && player.mediaItemCount > 0) {
                    cancelCrossfade(restoreActiveVolume = true)
                    val maxDur = if (player.duration != C.TIME_UNSET) player.duration else Long.MAX_VALUE
                    val target = (player.currentPosition + 10_000L).coerceAtMost(maxDur)
                    player.seekTo(target)
                    pushWidgetUpdate()
                }
            }
            AuraWidgetProvider.ACTION_WIDGET_REPEAT -> {
                val player = activePlayer
                if (player != null) {
                    player.repeatMode = when (player.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                    pushWidgetUpdate()
                }
            }
            AuraWidgetProvider.ACTION_WIDGET_SHUFFLE -> {
                val player = activePlayer
                if (player != null) {
                    player.shuffleModeEnabled = !player.shuffleModeEnabled
                    pushWidgetUpdate()
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistFullQueueState()
        val player = activePlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        persistFullQueueState()
        audioManager?.unregisterAudioDeviceCallback(btDeviceCallback)
        releaseLoudnessEnhancer()
        crossfadeMonitorJob?.cancel()
        cancelCrossfade(restoreActiveVolume = false)
        positionSaverJob?.cancel()
        sleepTimerJob?.cancel()
        releaseLocks()
        mediaSession?.release()
        mediaSession = null
        playerA?.release()
        playerA = null
        playerB?.release()
        playerB = null
        activePlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
