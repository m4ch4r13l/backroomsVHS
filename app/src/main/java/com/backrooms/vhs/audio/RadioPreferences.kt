package com.backrooms.vhs.audio

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Analog open band or 6-digit private band for the walkie-talkie radio.
 */
enum class RadioBand(val wire: String, val label: String) {
    OPEN("OPEN", "ABIERTA"),
    PRIVATE("PRIVATE", "PRIVADA");

    companion object {
        fun fromWire(raw: String?): RadioBand =
            if (raw.equals("PRIVATE", ignoreCase = true)) PRIVATE else OPEN
    }
}

/**
 * Local client representation of a radio tuning preset (never includes server channelKey).
 */
data class RadioFrequency(
    val band: RadioBand = RadioBand.OPEN,
    val openMhz: Float = RadioPreferences.DEFAULT_OPEN_MHZ,
    val privateCode: String = ""
) {
    fun shortLabel(): String = when (band) {
        RadioBand.OPEN -> "%.1f".format(normalizeOpenMhz(openMhz))
        RadioBand.PRIVATE -> if (isValidPrivateCode(privateCode)) "P·$privateCode" else "PRIV"
    }

    fun compactBadge(): String = when (band) {
        RadioBand.OPEN -> "%.1f".format(normalizeOpenMhz(openMhz))
        RadioBand.PRIVATE -> "PRIV"
    }

    companion object {
        const val OPEN_MIN_MHZ = 88.0f
        const val OPEN_MAX_MHZ = 108.0f
        const val OPEN_STEP_MHZ = 0.5f

        fun normalizeOpenMhz(raw: Float): Float {
            val clamped = raw.coerceIn(OPEN_MIN_MHZ, OPEN_MAX_MHZ)
            val steps = ((clamped - OPEN_MIN_MHZ) / OPEN_STEP_MHZ).roundToInt()
            return OPEN_MIN_MHZ + steps * OPEN_STEP_MHZ
        }

        fun normalizePrivateCode(raw: String): String {
            return raw.filter { it in '0'..'9' }.take(6)
        }

        fun isValidPrivateCode(raw: String): Boolean {
            return raw.length == 6 && raw.all { it in '0'..'9' }
        }
    }
}

/**
 * Persists radio power state, last tuned frequency, and 3 quick-tune favorite slots
 * in device-local SharedPreferences (zero extra dependencies, zero DB migrations).
 */
class RadioPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadLastEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun saveLastEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun loadLastFrequency(): RadioFrequency {
        val band = RadioBand.fromWire(prefs.getString(KEY_BAND, RadioBand.OPEN.wire))
        val mhz = RadioFrequency.normalizeOpenMhz(prefs.getFloat(KEY_OPEN_MHZ, DEFAULT_OPEN_MHZ))
        val code = RadioFrequency.normalizePrivateCode(prefs.getString(KEY_PRIVATE_CODE, "") ?: "")
        return if (band == RadioBand.PRIVATE && !RadioFrequency.isValidPrivateCode(code)) {
            RadioFrequency(RadioBand.OPEN, mhz, code)
        } else {
            RadioFrequency(band, mhz, code)
        }
    }

    fun saveLastFrequency(freq: RadioFrequency) {
        prefs.edit()
            .putString(KEY_BAND, freq.band.wire)
            .putFloat(KEY_OPEN_MHZ, RadioFrequency.normalizeOpenMhz(freq.openMhz))
            .putString(KEY_PRIVATE_CODE, RadioFrequency.normalizePrivateCode(freq.privateCode))
            .apply()
    }

    fun loadFavorites(): List<RadioFrequency?> {
        return (0 until FAVORITE_SLOTS).map { slot ->
            val rawBand = prefs.getString("${KEY_FAV_PREFIX}${slot}_band", null) ?: return@map null
            val band = RadioBand.fromWire(rawBand)
            val mhz = RadioFrequency.normalizeOpenMhz(
                prefs.getFloat("${KEY_FAV_PREFIX}${slot}_mhz", DEFAULT_OPEN_MHZ)
            )
            val code = RadioFrequency.normalizePrivateCode(
                prefs.getString("${KEY_FAV_PREFIX}${slot}_code", "") ?: ""
            )
            if (band == RadioBand.PRIVATE && !RadioFrequency.isValidPrivateCode(code)) null
            else RadioFrequency(band, mhz, code)
        }
    }

    fun saveFavorite(slot: Int, freq: RadioFrequency) {
        if (slot !in 0 until FAVORITE_SLOTS) return
        prefs.edit()
            .putString("${KEY_FAV_PREFIX}${slot}_band", freq.band.wire)
            .putFloat("${KEY_FAV_PREFIX}${slot}_mhz", RadioFrequency.normalizeOpenMhz(freq.openMhz))
            .putString("${KEY_FAV_PREFIX}${slot}_code", RadioFrequency.normalizePrivateCode(freq.privateCode))
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "backrooms_radio_prefs"
        private const val KEY_ENABLED = "radio_enabled"
        private const val KEY_BAND = "last_band"
        private const val KEY_OPEN_MHZ = "last_open_mhz"
        private const val KEY_PRIVATE_CODE = "last_private_code"
        private const val KEY_FAV_PREFIX = "fav_"

        const val FAVORITE_SLOTS = 3
        const val DEFAULT_OPEN_MHZ = 92.5f

        /**
         * Generates a random 6-digit private channel code ("000000"–"999999").
         */
        fun generateRandomPrivateCode(): String {
            val n = Random.nextInt(0, 1_000_000)
            return "%06d".format(n)
        }
    }
}
