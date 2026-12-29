package com.backrooms.vhs.game

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.backroomsDataStore: DataStore<Preferences> by preferencesDataStore(name = "backrooms_vhs_prefs")

data class SavedSettings(
    val bestTimeSec: Int = 0,
    val bestLevelId: Int = 0,
    val seed: Long = 199807L,
    val audioEnabled: Boolean = true,
    val audioVolume: Float = 0.65f,
    val lookSensitivity: Float = 1.0f,
    val minExitDist: Int = 100,
    val creativeMode: Boolean = false
)

class GamePreferencesRepository(private val context: Context) {
    private object Keys {
        val BEST_TIME_SEC = intPreferencesKey("best_time_sec")
        val BEST_LEVEL_ID = intPreferencesKey("best_level_id")
        val WORLD_SEED = longPreferencesKey("world_seed")
        val AUDIO_ENABLED = booleanPreferencesKey("audio_enabled")
        val AUDIO_VOLUME = floatPreferencesKey("audio_volume")
        val LOOK_SENSITIVITY = floatPreferencesKey("look_sensitivity")
        val MIN_EXIT_DIST = intPreferencesKey("min_exit_dist")
        val CREATIVE_MODE = booleanPreferencesKey("creative_mode")
    }

    val settingsFlow: Flow<SavedSettings> = context.backroomsDataStore.data.map { prefs ->
        SavedSettings(
            bestTimeSec = prefs[Keys.BEST_TIME_SEC] ?: 0,
            bestLevelId = prefs[Keys.BEST_LEVEL_ID] ?: 0,
            seed = prefs[Keys.WORLD_SEED] ?: 199807L,
            audioEnabled = prefs[Keys.AUDIO_ENABLED] ?: true,
            audioVolume = prefs[Keys.AUDIO_VOLUME] ?: 0.65f,
            lookSensitivity = prefs[Keys.LOOK_SENSITIVITY] ?: 1.0f,
            minExitDist = (prefs[Keys.MIN_EXIT_DIST] ?: 100).coerceIn(1, 200),
            creativeMode = prefs[Keys.CREATIVE_MODE] ?: false
        )
    }

    suspend fun recordRun(timeSec: Int, levelId: Int) {
        context.backroomsDataStore.edit { prefs ->
            val currentBest = prefs[Keys.BEST_TIME_SEC] ?: 0
            if (timeSec > currentBest) {
                prefs[Keys.BEST_TIME_SEC] = timeSec
            }
            val currentLvl = prefs[Keys.BEST_LEVEL_ID] ?: 0
            if (levelId > currentLvl) {
                prefs[Keys.BEST_LEVEL_ID] = levelId
            }
        }
    }

    suspend fun updateSeed(seed: Long) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.WORLD_SEED] = seed
        }
    }

    suspend fun updateAudio(enabled: Boolean, volume: Float) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.AUDIO_ENABLED] = enabled
            prefs[Keys.AUDIO_VOLUME] = volume.coerceIn(0f, 1f)
        }
    }

    suspend fun updateSensitivity(sensitivity: Float) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.LOOK_SENSITIVITY] = sensitivity.coerceIn(0.4f, 2.2f)
        }
    }

    suspend fun updateMinExitDist(dist: Int) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.MIN_EXIT_DIST] = dist.coerceIn(1, 200)
        }
    }

    suspend fun updateCreativeMode(enabled: Boolean) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.CREATIVE_MODE] = enabled
        }
    }
}
