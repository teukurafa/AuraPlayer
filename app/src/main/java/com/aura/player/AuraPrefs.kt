package com.aura.player

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

val Context.dataStore by preferencesDataStore(name = "aura_datastore")

object PrefKeys {
    val BASS_LEVEL = floatPreferencesKey("bass_level")
    val VIRTUALIZER_LEVEL = floatPreferencesKey("virtualizer_level")
    val EQ_PRESET = intPreferencesKey("eq_preset")
    val EQ_BAND_0 = floatPreferencesKey("eq_band_0")
    val EQ_BAND_1 = floatPreferencesKey("eq_band_1")
    val EQ_BAND_2 = floatPreferencesKey("eq_band_2")
    val EQ_BAND_3 = floatPreferencesKey("eq_band_3")
    val EQ_BAND_4 = floatPreferencesKey("eq_band_4")
    val REVERB_PRESET = intPreferencesKey("reverb_preset")
    val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
    val PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")
    val SLEEP_TIMER_MINUTES = intPreferencesKey("sleep_timer_minutes")
    val AUDIO_ONLY_MODE = booleanPreferencesKey("audio_only_mode")
    val APP_LANGUAGE = stringPreferencesKey("app_language")
    val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
    val FADE_IN_SECONDS = intPreferencesKey("fade_in_seconds")
    val FADE_OUT_SECONDS = intPreferencesKey("fade_out_seconds")
    val FADE_SMOOTH_CURVE = booleanPreferencesKey("fade_smooth_curve")
    val AUTO_PLAY_BLUETOOTH = booleanPreferencesKey("auto_play_bluetooth")
    val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
    val VOLUME_NORMALIZE_ENABLED = booleanPreferencesKey("volume_normalize_enabled")

    // State Pemutaran & Antrean Permanen
    val SHUFFLE_ENABLED = booleanPreferencesKey("shuffle_enabled")
    val REPEAT_MODE = intPreferencesKey("repeat_mode")
    val SAVED_QUEUE_JSON = stringPreferencesKey("saved_queue_json")
    val LAST_MEDIA_INDEX = intPreferencesKey("last_media_index")
    val LAST_POSITION_MS = longPreferencesKey("last_position_ms")

    // Pengaturan Visualizer Profesional
    val VIS_STYLE = intPreferencesKey("vis_style")
    val VIS_PLACEMENT = intPreferencesKey("vis_placement")
    val VIS_INTENSITY = floatPreferencesKey("vis_intensity")
    val VIS_SENSITIVITY = floatPreferencesKey("vis_sensitivity")
    val VIS_THEME = intPreferencesKey("vis_theme")

    // Pengaturan Mesin DSP 31-Band & Studio Reverb
    val DSP_ENABLED = booleanPreferencesKey("dsp_enabled")
    val DSP_PREAMP_DB = floatPreferencesKey("dsp_preamp_db")
    val DSP_SUB_BASS = floatPreferencesKey("dsp_sub_bass")
    val DSP_STEREO_WIDTH = floatPreferencesKey("dsp_stereo_width")
    val DSP_STEREO_BALANCE = floatPreferencesKey("dsp_stereo_balance")
    val DSP_LIMITER_ENABLED = booleanPreferencesKey("dsp_limiter_enabled")
    val DSP_REVERB_MIX = floatPreferencesKey("dsp_reverb_mix")
    val DSP_REVERB_ROOM = floatPreferencesKey("dsp_reverb_room")
    val DSP_REVERB_DAMP = floatPreferencesKey("dsp_reverb_damp")
    val DSP_ECHO_DELAY_MS = floatPreferencesKey("dsp_echo_delay_ms")
    val DSP_EQ31_JSON = stringPreferencesKey("dsp_eq31_json")
}

data class SavedPlaybackSnapshot(
    val bassLevel: Float = 0f,
    val virtualizerLevel: Float = 0f,
    val eqBands: List<Float> = listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f),
    val reverbPreset: Int = 0,
    val playbackSpeed: Float = 1f,
    val playbackPitch: Float = 1f,
    val audioOnlyMode: Boolean = false,
    val appLanguage: String = "system",
    val crossfadeSeconds: Int = 0,
    val fadeInSeconds: Int = 0,
    val fadeOutSeconds: Int = 0,
    val fadeSmoothCurve: Boolean = true,
    val autoPlayBluetooth: Boolean = false,
    val skipSilenceEnabled: Boolean = false,
    val volumeNormalizeEnabled: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queueItems: List<MediaItem> = emptyList(),
    val lastIndex: Int = 0,
    val lastPositionMs: Long = 0L,
    val visStyle: Int = 0,
    val visPlacement: Int = 0,
    val visIntensity: Float = 0.72f,
    val visSensitivity: Float = 1.25f,
    val visTheme: Int = 0,
    // DSP 31-Band Snapshot
    val dspEnabled: Boolean = true,
    val eqPreset: Int = 0,
    val preampDb: Float = 0f,
    val subBassBoost: Float = 0f,
    val stereoWidth: Float = 1.0f,
    val stereoBalance: Float = 0f,
    val limiterEnabled: Boolean = true,
    val reverbMix: Float = 0f,
    val reverbRoomSize: Float = 0.55f,
    val reverbDamping: Float = 0.35f,
    val echoDelayMs: Float = 140f,
    val eq31BandsDb: List<Float> = List(31) { 0f }
)

class AuraPrefs(private val context: Context) {
    val bassLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.BASS_LEVEL] ?: 0f }
    val virtualizerLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.VIRTUALIZER_LEVEL] ?: 0f }
    val eqPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.EQ_PRESET] ?: 0 }
    val reverbPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.REVERB_PRESET] ?: 0 }
    val playbackSpeed: Flow<Float> = context.dataStore.data.map { it[PrefKeys.PLAYBACK_SPEED] ?: 1f }
    val playbackPitch: Flow<Float> = context.dataStore.data.map { it[PrefKeys.PLAYBACK_PITCH] ?: 1f }
    val sleepTimerMinutes: Flow<Int> = context.dataStore.data.map { it[PrefKeys.SLEEP_TIMER_MINUTES] ?: 0 }
    val audioOnlyMode: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.AUDIO_ONLY_MODE] ?: false }
    val appLanguage: Flow<String> = context.dataStore.data.map { it[PrefKeys.APP_LANGUAGE] ?: "system" }
    val crossfadeSeconds: Flow<Int> = context.dataStore.data.map { it[PrefKeys.CROSSFADE_SECONDS] ?: 0 }
    val fadeInSeconds: Flow<Int> = context.dataStore.data.map { it[PrefKeys.FADE_IN_SECONDS] ?: 0 }
    val fadeOutSeconds: Flow<Int> = context.dataStore.data.map { it[PrefKeys.FADE_OUT_SECONDS] ?: 0 }
    val fadeSmoothCurve: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.FADE_SMOOTH_CURVE] ?: true }
    val autoPlayBluetooth: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.AUTO_PLAY_BLUETOOTH] ?: false }
    val skipSilenceEnabled: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.SKIP_SILENCE_ENABLED] ?: false }
    val volumeNormalizeEnabled: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.VOLUME_NORMALIZE_ENABLED] ?: false }
    val shuffleEnabled: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.SHUFFLE_ENABLED] ?: false }
    val repeatMode: Flow<Int> = context.dataStore.data.map { it[PrefKeys.REPEAT_MODE] ?: Player.REPEAT_MODE_OFF }

    val visStyle: Flow<Int> = context.dataStore.data.map { it[PrefKeys.VIS_STYLE] ?: 0 }
    val visPlacement: Flow<Int> = context.dataStore.data.map { it[PrefKeys.VIS_PLACEMENT] ?: 0 }
    val visIntensity: Flow<Float> = context.dataStore.data.map { it[PrefKeys.VIS_INTENSITY] ?: 0.72f }
    val visSensitivity: Flow<Float> = context.dataStore.data.map { it[PrefKeys.VIS_SENSITIVITY] ?: 1.25f }
    val visTheme: Flow<Int> = context.dataStore.data.map { it[PrefKeys.VIS_THEME] ?: 0 }

    val eqBands: Flow<List<Float>> = context.dataStore.data.map { prefs ->
        listOf(
            prefs[PrefKeys.EQ_BAND_0] ?: 0.5f,
            prefs[PrefKeys.EQ_BAND_1] ?: 0.5f,
            prefs[PrefKeys.EQ_BAND_2] ?: 0.5f,
            prefs[PrefKeys.EQ_BAND_3] ?: 0.5f,
            prefs[PrefKeys.EQ_BAND_4] ?: 0.5f
        )
    }

    suspend fun setBassLevel(v: Float) {
        context.dataStore.edit {
            it[PrefKeys.BASS_LEVEL] = v
            it[PrefKeys.DSP_SUB_BASS] = v
        }
    }

    suspend fun setVirtualizerLevel(v: Float) {
        context.dataStore.edit {
            it[PrefKeys.VIRTUALIZER_LEVEL] = v
            it[PrefKeys.DSP_STEREO_WIDTH] = 1.0f + v
        }
    }

    suspend fun setEqPreset(v: Int) {
        context.dataStore.edit { it[PrefKeys.EQ_PRESET] = v }
    }

    suspend fun setEqBand(band: Int, normalizedValue: Float) {
        context.dataStore.edit { prefs ->
            when (band) {
                0 -> prefs[PrefKeys.EQ_BAND_0] = normalizedValue
                1 -> prefs[PrefKeys.EQ_BAND_1] = normalizedValue
                2 -> prefs[PrefKeys.EQ_BAND_2] = normalizedValue
                3 -> prefs[PrefKeys.EQ_BAND_3] = normalizedValue
                4 -> prefs[PrefKeys.EQ_BAND_4] = normalizedValue
            }
        }
    }

    suspend fun setReverbPreset(v: Int) {
        context.dataStore.edit { it[PrefKeys.REVERB_PRESET] = v }
    }

    suspend fun setPlaybackSpeed(v: Float) {
        context.dataStore.edit { it[PrefKeys.PLAYBACK_SPEED] = v }
    }

    suspend fun setPlaybackPitch(v: Float) {
        context.dataStore.edit { it[PrefKeys.PLAYBACK_PITCH] = v.coerceIn(0.5f, 2.0f) }
    }

    suspend fun setSleepTimerMinutes(v: Int) {
        context.dataStore.edit { it[PrefKeys.SLEEP_TIMER_MINUTES] = v }
    }

    suspend fun setAudioOnlyMode(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.AUDIO_ONLY_MODE] = enabled }
    }

    suspend fun setAppLanguage(languageCode: String) {
        context.dataStore.edit { it[PrefKeys.APP_LANGUAGE] = languageCode }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        val safe = seconds.coerceIn(0, 12)
        context.dataStore.edit {
            it[PrefKeys.CROSSFADE_SECONDS] = safe
            it[PrefKeys.FADE_IN_SECONDS] = safe
            it[PrefKeys.FADE_OUT_SECONDS] = safe
        }
    }

    suspend fun setFadeConfig(fadeInSeconds: Int, fadeOutSeconds: Int, smoothCurve: Boolean) {
        val safeIn = fadeInSeconds.coerceIn(0, 12)
        val safeOut = fadeOutSeconds.coerceIn(0, 12)
        context.dataStore.edit {
            it[PrefKeys.FADE_IN_SECONDS] = safeIn
            it[PrefKeys.FADE_OUT_SECONDS] = safeOut
            it[PrefKeys.FADE_SMOOTH_CURVE] = smoothCurve
            it[PrefKeys.CROSSFADE_SECONDS] = maxOf(safeIn, safeOut)
        }
    }

    suspend fun setAutoPlayBluetooth(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.AUTO_PLAY_BLUETOOTH] = enabled }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.SKIP_SILENCE_ENABLED] = enabled }
    }

    suspend fun setVolumeNormalizeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.VOLUME_NORMALIZE_ENABLED] = enabled }
    }

    suspend fun setShuffleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.SHUFFLE_ENABLED] = enabled }
    }

    suspend fun setRepeatMode(mode: Int) {
        context.dataStore.edit { it[PrefKeys.REPEAT_MODE] = mode }
    }

    suspend fun setVisualizerConfig(
        style: Int,
        placement: Int,
        intensity: Float,
        sensitivity: Float,
        theme: Int
    ) {
        context.dataStore.edit { prefs ->
            prefs[PrefKeys.VIS_STYLE] = style
            prefs[PrefKeys.VIS_PLACEMENT] = placement
            prefs[PrefKeys.VIS_INTENSITY] = intensity.coerceIn(0.15f, 1.0f)
            prefs[PrefKeys.VIS_SENSITIVITY] = sensitivity.coerceIn(0.5f, 2.5f)
            prefs[PrefKeys.VIS_THEME] = theme
        }
    }

    suspend fun saveFullDspState(
        dspEnabled: Boolean,
        eqPreset: Int,
        preampDb: Float,
        subBassBoost: Float,
        stereoWidth: Float,
        stereoBalance: Float,
        limiterEnabled: Boolean,
        reverbMix: Float,
        reverbRoomSize: Float,
        reverbDamping: Float,
        echoDelayMs: Float,
        eq31BandsDb: List<Float>
    ) {
        val arr = JSONArray()
        for (i in 0 until 31) {
            arr.put(eq31BandsDb.getOrElse(i) { 0f }.toDouble())
        }
        context.dataStore.edit { prefs ->
            prefs[PrefKeys.DSP_ENABLED] = dspEnabled
            prefs[PrefKeys.EQ_PRESET] = eqPreset
            prefs[PrefKeys.DSP_PREAMP_DB] = preampDb.coerceIn(-12f, 12f)
            prefs[PrefKeys.DSP_SUB_BASS] = subBassBoost.coerceIn(0f, 1f)
            prefs[PrefKeys.BASS_LEVEL] = subBassBoost.coerceIn(0f, 1f)
            prefs[PrefKeys.DSP_STEREO_WIDTH] = stereoWidth.coerceIn(0.5f, 2.0f)
            prefs[PrefKeys.DSP_STEREO_BALANCE] = stereoBalance.coerceIn(-1f, 1f)
            prefs[PrefKeys.DSP_LIMITER_ENABLED] = limiterEnabled
            prefs[PrefKeys.DSP_REVERB_MIX] = reverbMix.coerceIn(0f, 1f)
            prefs[PrefKeys.DSP_REVERB_ROOM] = reverbRoomSize.coerceIn(0.1f, 0.98f)
            prefs[PrefKeys.DSP_REVERB_DAMP] = reverbDamping.coerceIn(0.05f, 0.9f)
            prefs[PrefKeys.DSP_ECHO_DELAY_MS] = echoDelayMs.coerceIn(30f, 450f)
            prefs[PrefKeys.DSP_EQ31_JSON] = arr.toString()
        }
    }

    suspend fun resetAllEffects() {
        val flatArr = JSONArray().apply { repeat(31) { put(0.0) } }
        context.dataStore.edit { prefs ->
            prefs[PrefKeys.BASS_LEVEL] = 0f
            prefs[PrefKeys.VIRTUALIZER_LEVEL] = 0f
            prefs[PrefKeys.EQ_PRESET] = 0
            prefs[PrefKeys.EQ_BAND_0] = 0.5f
            prefs[PrefKeys.EQ_BAND_1] = 0.5f
            prefs[PrefKeys.EQ_BAND_2] = 0.5f
            prefs[PrefKeys.EQ_BAND_3] = 0.5f
            prefs[PrefKeys.EQ_BAND_4] = 0.5f
            prefs[PrefKeys.REVERB_PRESET] = 0

            prefs[PrefKeys.DSP_ENABLED] = true
            prefs[PrefKeys.DSP_PREAMP_DB] = 0f
            prefs[PrefKeys.DSP_SUB_BASS] = 0f
            prefs[PrefKeys.DSP_STEREO_WIDTH] = 1.0f
            prefs[PrefKeys.DSP_STEREO_BALANCE] = 0f
            prefs[PrefKeys.DSP_LIMITER_ENABLED] = true
            prefs[PrefKeys.DSP_REVERB_MIX] = 0f
            prefs[PrefKeys.DSP_REVERB_ROOM] = 0.55f
            prefs[PrefKeys.DSP_REVERB_DAMP] = 0.35f
            prefs[PrefKeys.DSP_ECHO_DELAY_MS] = 140f
            prefs[PrefKeys.DSP_EQ31_JSON] = flatArr.toString()
        }
    }

    suspend fun saveQueueAndPosition(
        items: List<MediaItem>,
        currentIndex: Int,
        positionMs: Long
    ) {
        val jsonArray = JSONArray()
        items.forEach { item ->
            val uriString = item.localConfiguration?.uri?.toString() ?: return@forEach
            val obj = JSONObject().apply {
                put("mediaId", item.mediaId.ifEmpty { uriString })
                put("uri", uriString)
                put("title", item.mediaMetadata.title?.toString() ?: "Media Tanpa Judul")
                put("artist", item.mediaMetadata.artist?.toString() ?: "Unknown Artist")
                put("album", item.mediaMetadata.albumTitle?.toString() ?: "")
                put("artworkUri", item.mediaMetadata.artworkUri?.toString() ?: "")
            }
            jsonArray.put(obj)
        }

        context.dataStore.edit { prefs ->
            prefs[PrefKeys.SAVED_QUEUE_JSON] = jsonArray.toString()
            prefs[PrefKeys.LAST_MEDIA_INDEX] = currentIndex.coerceAtLeast(0)
            prefs[PrefKeys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun saveLastPositionOnly(currentIndex: Int, positionMs: Long) {
        context.dataStore.edit { prefs ->
            prefs[PrefKeys.LAST_MEDIA_INDEX] = currentIndex.coerceAtLeast(0)
            prefs[PrefKeys.LAST_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun getSnapshot(): SavedPlaybackSnapshot {
        val prefs = context.dataStore.data.first()
        val rawJson = prefs[PrefKeys.SAVED_QUEUE_JSON] ?: "[]"
        val restoredItems = mutableListOf<MediaItem>()

        try {
            val jsonArray = JSONArray(rawJson)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                val uriStr = obj.optString("uri", "")
                if (uriStr.isBlank()) continue

                val mediaId = obj.optString("mediaId", uriStr)
                val title = obj.optString("title", "Media Tanpa Judul")
                val artist = obj.optString("artist", "Unknown Artist")
                val album = obj.optString("album", "")
                val artworkStr = obj.optString("artworkUri", "")

                val metaBuilder = MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                if (album.isNotBlank()) metaBuilder.setAlbumTitle(album)
                if (artworkStr.isNotBlank()) {
                    runCatching { Uri.parse(artworkStr) }.getOrNull()?.let {
                        metaBuilder.setArtworkUri(it)
                    }
                }

                val mediaItem = MediaItem.Builder()
                    .setMediaId(mediaId)
                    .setUri(Uri.parse(uriStr))
                    .setMediaMetadata(metaBuilder.build())
                    .build()

                restoredItems.add(mediaItem)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val parsed31Bands = MutableList(31) { 0f }
        try {
            val eqJson = prefs[PrefKeys.DSP_EQ31_JSON]
            if (!eqJson.isNullOrBlank()) {
                val arr = JSONArray(eqJson)
                for (i in 0 until minOf(31, arr.length())) {
                    parsed31Bands[i] = arr.optDouble(i, 0.0).toFloat().coerceIn(-15f, 15f)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        val legacyCrossfade = prefs[PrefKeys.CROSSFADE_SECONDS] ?: 0
        return SavedPlaybackSnapshot(
            bassLevel = prefs[PrefKeys.BASS_LEVEL] ?: 0f,
            virtualizerLevel = prefs[PrefKeys.VIRTUALIZER_LEVEL] ?: 0f,
            eqBands = listOf(
                prefs[PrefKeys.EQ_BAND_0] ?: 0.5f,
                prefs[PrefKeys.EQ_BAND_1] ?: 0.5f,
                prefs[PrefKeys.EQ_BAND_2] ?: 0.5f,
                prefs[PrefKeys.EQ_BAND_3] ?: 0.5f,
                prefs[PrefKeys.EQ_BAND_4] ?: 0.5f
            ),
            reverbPreset = prefs[PrefKeys.REVERB_PRESET] ?: 0,
            playbackSpeed = prefs[PrefKeys.PLAYBACK_SPEED] ?: 1f,
            playbackPitch = prefs[PrefKeys.PLAYBACK_PITCH] ?: 1f,
            audioOnlyMode = prefs[PrefKeys.AUDIO_ONLY_MODE] ?: false,
            appLanguage = prefs[PrefKeys.APP_LANGUAGE] ?: "system",
            crossfadeSeconds = legacyCrossfade,
            fadeInSeconds = prefs[PrefKeys.FADE_IN_SECONDS] ?: legacyCrossfade,
            fadeOutSeconds = prefs[PrefKeys.FADE_OUT_SECONDS] ?: legacyCrossfade,
            fadeSmoothCurve = prefs[PrefKeys.FADE_SMOOTH_CURVE] ?: true,
            autoPlayBluetooth = prefs[PrefKeys.AUTO_PLAY_BLUETOOTH] ?: false,
            skipSilenceEnabled = prefs[PrefKeys.SKIP_SILENCE_ENABLED] ?: false,
            volumeNormalizeEnabled = prefs[PrefKeys.VOLUME_NORMALIZE_ENABLED] ?: false,
            shuffleEnabled = prefs[PrefKeys.SHUFFLE_ENABLED] ?: false,
            repeatMode = prefs[PrefKeys.REPEAT_MODE] ?: Player.REPEAT_MODE_OFF,
            queueItems = restoredItems,
            lastIndex = prefs[PrefKeys.LAST_MEDIA_INDEX] ?: 0,
            lastPositionMs = prefs[PrefKeys.LAST_POSITION_MS] ?: 0L,
            visStyle = prefs[PrefKeys.VIS_STYLE] ?: 0,
            visPlacement = prefs[PrefKeys.VIS_PLACEMENT] ?: 0,
            visIntensity = prefs[PrefKeys.VIS_INTENSITY] ?: 0.72f,
            visSensitivity = prefs[PrefKeys.VIS_SENSITIVITY] ?: 1.25f,
            visTheme = prefs[PrefKeys.VIS_THEME] ?: 0,
            dspEnabled = prefs[PrefKeys.DSP_ENABLED] ?: true,
            eqPreset = prefs[PrefKeys.EQ_PRESET] ?: 0,
            preampDb = prefs[PrefKeys.DSP_PREAMP_DB] ?: 0f,
            subBassBoost = prefs[PrefKeys.DSP_SUB_BASS] ?: 0f,
            stereoWidth = prefs[PrefKeys.DSP_STEREO_WIDTH] ?: 1.0f,
            stereoBalance = prefs[PrefKeys.DSP_STEREO_BALANCE] ?: 0f,
            limiterEnabled = prefs[PrefKeys.DSP_LIMITER_ENABLED] ?: true,
            reverbMix = prefs[PrefKeys.DSP_REVERB_MIX] ?: 0f,
            reverbRoomSize = prefs[PrefKeys.DSP_REVERB_ROOM] ?: 0.55f,
            reverbDamping = prefs[PrefKeys.DSP_REVERB_DAMP] ?: 0.35f,
            echoDelayMs = prefs[PrefKeys.DSP_ECHO_DELAY_MS] ?: 140f,
            eq31BandsDb = parsed31Bands
        )
    }
}
