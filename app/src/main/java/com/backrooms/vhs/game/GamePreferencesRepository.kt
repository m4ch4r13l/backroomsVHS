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
    val creativeMode: Boolean = false,
    val micSourceMode: Int = 2,        // 0=MIC, 1=VOICE_RECOGNITION, 2=VOICE_COMMUNICATION
    val micGain: Float = 2.4f,         // 1.0x..8.0x software capture preamp
    val voicePlaybackGain: Float = 2.8f, // 1.0x..6.0x incoming voice boost
    val micVadThreshold: Float = 0.014f, // 0.002..0.04 RMS trigger threshold
    val micAlwaysTransmit: Boolean = false,
    val micEchoCancel: Boolean = true, // Hardware AEC + NS + voice bandpass + adaptive gate
    val graphics: GraphicsSettings = GraphicsSettings()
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
        val MIC_SOURCE_MODE = intPreferencesKey("mic_source_mode")
        val MIC_GAIN = floatPreferencesKey("mic_gain")
        val VOICE_PLAYBACK_GAIN = floatPreferencesKey("voice_playback_gain")
        val MIC_VAD_THRESHOLD = floatPreferencesKey("mic_vad_threshold")
        val MIC_ALWAYS_TRANSMIT = booleanPreferencesKey("mic_always_transmit")
        val MIC_ECHO_CANCEL = booleanPreferencesKey("mic_echo_cancel")
        val GFX_FPS_CAP = intPreferencesKey("gfx_fps_cap")
        val GFX_RENDER_SCALE = floatPreferencesKey("gfx_render_scale")
        val GFX_MAX_LIGHTS = intPreferencesKey("gfx_max_lights")
        val GFX_VHS_LITE = booleanPreferencesKey("gfx_vhs_lite")
        val GFX_MENU_POWER_SAVE = booleanPreferencesKey("gfx_menu_power_save")
    }

    val settingsFlow: Flow<SavedSettings> = context.backroomsDataStore.data.map { prefs ->
        val graphics = GraphicsSettings(
            fpsCap = FpsCapMode.fromFps(prefs[Keys.GFX_FPS_CAP] ?: 60),
            renderScale = prefs[Keys.GFX_RENDER_SCALE] ?: 0.85f,
            maxLights = prefs[Keys.GFX_MAX_LIGHTS] ?: 6,
            vhsQuality = VhsQualityMode.fromLite(prefs[Keys.GFX_VHS_LITE] ?: false),
            menuPowerSave = prefs[Keys.GFX_MENU_POWER_SAVE] ?: true
        ).sanitized()

        SavedSettings(
            bestTimeSec = prefs[Keys.BEST_TIME_SEC] ?: 0,
            bestLevelId = prefs[Keys.BEST_LEVEL_ID] ?: 0,
            seed = prefs[Keys.WORLD_SEED] ?: 199807L,
            audioEnabled = prefs[Keys.AUDIO_ENABLED] ?: true,
            audioVolume = prefs[Keys.AUDIO_VOLUME] ?: 0.65f,
            lookSensitivity = prefs[Keys.LOOK_SENSITIVITY] ?: 1.0f,
            minExitDist = (prefs[Keys.MIN_EXIT_DIST] ?: 100).coerceIn(1, 200),
            creativeMode = prefs[Keys.CREATIVE_MODE] ?: false,
            micSourceMode = (prefs[Keys.MIC_SOURCE_MODE] ?: 2).coerceIn(0, 2),
            micGain = (prefs[Keys.MIC_GAIN] ?: 2.4f).coerceIn(1.0f, 8.0f),
            voicePlaybackGain = (prefs[Keys.VOICE_PLAYBACK_GAIN] ?: 2.8f).coerceIn(1.0f, 6.0f),
            micVadThreshold = (prefs[Keys.MIC_VAD_THRESHOLD] ?: 0.014f).coerceIn(0.002f, 0.04f),
            micAlwaysTransmit = prefs[Keys.MIC_ALWAYS_TRANSMIT] ?: false,
            micEchoCancel = prefs[Keys.MIC_ECHO_CANCEL] ?: true,
            graphics = graphics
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

    suspend fun updateMicSettings(
        sourceMode: Int,
        micGain: Float,
        voicePlaybackGain: Float,
        vadThreshold: Float,
        alwaysTransmit: Boolean,
        echoCancel: Boolean
    ) {
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.MIC_SOURCE_MODE] = sourceMode.coerceIn(0, 2)
            prefs[Keys.MIC_GAIN] = micGain.coerceIn(1.0f, 8.0f)
            prefs[Keys.VOICE_PLAYBACK_GAIN] = voicePlaybackGain.coerceIn(1.0f, 6.0f)
            prefs[Keys.MIC_VAD_THRESHOLD] = vadThreshold.coerceIn(0.002f, 0.04f)
            prefs[Keys.MIC_ALWAYS_TRANSMIT] = alwaysTransmit
            prefs[Keys.MIC_ECHO_CANCEL] = echoCancel
        }
    }

    suspend fun updateGraphics(graphics: GraphicsSettings) {
        val clean = graphics.sanitized()
        context.backroomsDataStore.edit { prefs ->
            prefs[Keys.GFX_FPS_CAP] = clean.fpsCap.fps
            prefs[Keys.GFX_RENDER_SCALE] = clean.renderScale
            prefs[Keys.GFX_MAX_LIGHTS] = clean.maxLights
            prefs[Keys.GFX_VHS_LITE] = clean.vhsQuality.isLite
            prefs[Keys.GFX_MENU_POWER_SAVE] = clean.menuPowerSave
        }
    }
}
