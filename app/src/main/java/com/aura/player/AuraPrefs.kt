package com.aura.player

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "aura_prefs")

object PrefKeys {
    val BASS_LEVEL = floatPreferencesKey("bass_level")
    val VIRTUALIZER_LEVEL = floatPreferencesKey("virtualizer_level")
    val EQ_PRESET = intPreferencesKey("eq_preset")
    val REVERB_PRESET = intPreferencesKey("reverb_preset")
    val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
    val SLEEP_TIMER_MINUTES = intPreferencesKey("sleep_timer_minutes")
}

class AuraPrefs(private val context: Context) {
    val bassLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.BASS_LEVEL] ?: 0f }
    val virtualizerLevel: Flow<Float> = context.dataStore.data.map { it[PrefKeys.VIRTUALIZER_LEVEL] ?: 0f }
    val eqPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.EQ_PRESET] ?: 0 }
    val reverbPreset: Flow<Int> = context.dataStore.data.map { it[PrefKeys.REVERB_PRESET] ?: 0 }
    val playbackSpeed: Flow<Float> = context.dataStore.data.map { it[PrefKeys.PLAYBACK_SPEED] ?: 1f }
    val sleepTimerMinutes: Flow<Int> = context.dataStore.data.map { it[PrefKeys.SLEEP_TIMER_MINUTES] ?: 0 }

    suspend fun setBassLevel(v: Float) = context.dataStore.edit { it[PrefKeys.BASS_LEVEL] = v }
    suspend fun setVirtualizerLevel(v: Float) = context.dataStore.edit { it[PrefKeys.VIRTUALIZER_LEVEL] = v }
    suspend fun setEqPreset(v: Int) = context.dataStore.edit { it[PrefKeys.EQ_PRESET] = v }
    suspend fun setReverbPreset(v: Int) = context.dataStore.edit { it[PrefKeys.REVERB_PRESET] = v }
    suspend fun setPlaybackSpeed(v: Float) = context.dataStore.edit { it[PrefKeys.PLAYBACK_SPEED] = v }
    suspend fun setSleepTimerMinutes(v: Int) = context.dataStore.edit { it[PrefKeys.SLEEP_TIMER_MINUTES] = v }
}
