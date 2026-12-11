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
    val SLEEP_TIMER_MINUTES = intPreferencesKey("sleep_timer_minutes")
    val AUDIO_ONLY_MODE = booleanPreferencesKey("audio_only_mode")

    // State Pemutaran & Antrean Permanen
    val SHUFFLE_ENABLED = booleanPreferencesKey("shuffle_enabled")
    val REPEAT_MODE = intPreferencesKey("repeat_mode")
    val SAVED_QUEUE_JSON = stringPreferencesKey("saved_queue_json")
    val LAST_MEDIA_INDEX = intPreferencesKey("last_media_index")
    val LAST_POSITION_MS = longPreferencesKey("last_position_ms")

    // Pengaturan Visualizer Profesional
    val VIS_STYLE = intPreferencesKey("vis_style")             // 0=Spectrum, 1=MirrorWave, 2=CircularHalo, 3=Nebula, 4=SilkWave, 5=Off
    val VIS_PLACEMENT = intPreferencesKey("vis_placement")     // 0=Both(Cover+Seekbar), 1=CoverOverlayOnly, 2=SeekbarOnly, 3=Off
    val VIS_INTENSITY = floatPreferencesKey("vis_intensity")   // Opasitas overlay (0.15f .. 1.0f)
    val VIS_SENSITIVITY = floatPreferencesKey("vis_sensitivity") // Penguatan tinggi gelombang (0.5f .. 2.5f)
    val VIS_THEME = intPreferencesKey("vis_theme")             // 0=Emerald, 1=Cyberpunk, 2=GoldLuxury, 3=SunsetFire, 4=IceCyan, 5=Rainbow
}

data class SavedPlaybackSnapshot(
    val bassLevel: Float = 0f,
    val virtualizerLevel: Float = 0f,
    val eqBands: List<Float> = listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f),
    val reverbPreset: Int = 0,
    val playbackSpeed: Float = 1f,
    val audioOnlyMode: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queueItems: List<MediaItem> = emptyList(),
    val lastIndex: Int = 0,
    val lastPositionMs: Long = 0L,
    val visStyle: Int = 0,
    val visPlacement: Int = 0,
    val visIntensity: Float = 0.72f,
    val visSensitivity: Float = 1.25f,
    val visTheme: Int = 0
)

class AuraPrefs(private val context: Context) {
    val bassLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.BASS_LEVEL] ?: 0f }
    val virtualizerLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.VIRTUALIZER_LEVEL] ?: 0f }
    val eqPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.EQ_PRESET] ?: 0 }
    val reverbPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.REVERB_PRESET] ?: 0 }
    val playbackSpeed: Flow<Float> = context.dataStore.data.map { it[PrefKeys.PLAYBACK_SPEED] ?: 1f }
    val sleepTimerMinutes: Flow<Int> = context.dataStore.data.map { it[PrefKeys.SLEEP_TIMER_MINUTES] ?: 0 }
    val audioOnlyMode: Flow<Boolean> = context.dataStore.data.map { it[PrefKeys.AUDIO_ONLY_MODE] ?: false }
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
        context.dataStore.edit { it[PrefKeys.BASS_LEVEL] = v }
    }

    suspend fun setVirtualizerLevel(v: Float) {
        context.dataStore.edit { it[PrefKeys.VIRTUALIZER_LEVEL] = v }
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

    suspend fun setSleepTimerMinutes(v: Int) {
        context.dataStore.edit { it[PrefKeys.SLEEP_TIMER_MINUTES] = v }
    }

    suspend fun setAudioOnlyMode(enabled: Boolean) {
        context.dataStore.edit { it[PrefKeys.AUDIO_ONLY_MODE] = enabled }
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

    suspend fun resetAllEffects() {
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
            audioOnlyMode = prefs[PrefKeys.AUDIO_ONLY_MODE] ?: false,
            shuffleEnabled = prefs[PrefKeys.SHUFFLE_ENABLED] ?: false,
            repeatMode = prefs[PrefKeys.REPEAT_MODE] ?: Player.REPEAT_MODE_OFF,
            queueItems = restoredItems,
            lastIndex = prefs[PrefKeys.LAST_MEDIA_INDEX] ?: 0,
            lastPositionMs = prefs[PrefKeys.LAST_POSITION_MS] ?: 0L,
            visStyle = prefs[PrefKeys.VIS_STYLE] ?: 0,
            visPlacement = prefs[PrefKeys.VIS_PLACEMENT] ?: 0,
            visIntensity = prefs[PrefKeys.VIS_INTENSITY] ?: 0.72f,
            visSensitivity = prefs[PrefKeys.VIS_SENSITIVITY] ?: 1.25f,
            visTheme = prefs[PrefKeys.VIS_THEME] ?: 0
        )
    }
}
