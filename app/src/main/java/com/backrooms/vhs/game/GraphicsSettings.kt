package com.backrooms.vhs.game

import kotlin.math.abs

enum class GraphicsPreset(val id: String, val label: String) {
    LOW("low", "BAJA"),
    MEDIUM("medium", "MEDIA"),
    HIGH("high", "ALTA"),
    CUSTOM("custom", "PERSONALIZADO")
}

enum class FpsCapMode(val fps: Int, val label: String) {
    FPS_30(30, "30"),
    FPS_60(60, "60"),
    MAX(0, "MÁX");

    companion object {
        fun fromFps(value: Int): FpsCapMode = when (value) {
            30 -> FPS_30
            0 -> MAX
            else -> FPS_60
        }
    }
}

enum class VhsQualityMode(val isLite: Boolean, val label: String) {
    LITE(true, "LIGERO"),
    FULL(false, "COMPLETO");

    companion object {
        fun fromLite(lite: Boolean): VhsQualityMode = if (lite) LITE else FULL
    }
}

data class GraphicsSettings(
    val fpsCap: FpsCapMode = FpsCapMode.FPS_60,
    val renderScale: Float = 0.85f,
    val maxLights: Int = 6,
    val vhsQuality: VhsQualityMode = VhsQualityMode.FULL,
    val menuPowerSave: Boolean = true
) {
    val preset: GraphicsPreset
        get() = when {
            fpsCap == FpsCapMode.FPS_30 &&
                abs(renderScale - 0.70f) < 0.02f &&
                maxLights == 4 &&
                vhsQuality == VhsQualityMode.LITE -> GraphicsPreset.LOW

            fpsCap == FpsCapMode.FPS_60 &&
                abs(renderScale - 0.85f) < 0.02f &&
                maxLights == 6 &&
                vhsQuality == VhsQualityMode.FULL -> GraphicsPreset.MEDIUM

            fpsCap == FpsCapMode.FPS_60 &&
                abs(renderScale - 1.00f) < 0.02f &&
                maxLights == 8 &&
                vhsQuality == VhsQualityMode.FULL -> GraphicsPreset.HIGH

            else -> GraphicsPreset.CUSTOM
        }

    fun sanitized(): GraphicsSettings = copy(
        renderScale = when {
            renderScale < 0.77f -> 0.70f
            renderScale < 0.92f -> 0.85f
            else -> 1.00f
        },
        maxLights = when {
            maxLights <= 4 -> 4
            maxLights <= 6 -> 6
            else -> 8
        }
    )

    companion object {
        val SCALE_OPTIONS: List<Float> = listOf(0.70f, 0.85f, 1.00f)
        val LIGHT_OPTIONS: List<Int> = listOf(4, 6, 8)

        fun forPreset(preset: GraphicsPreset, menuPowerSave: Boolean = true): GraphicsSettings = when (preset) {
            GraphicsPreset.LOW -> GraphicsSettings(
                fpsCap = FpsCapMode.FPS_30,
                renderScale = 0.70f,
                maxLights = 4,
                vhsQuality = VhsQualityMode.LITE,
                menuPowerSave = menuPowerSave
            )
            GraphicsPreset.MEDIUM -> GraphicsSettings(
                fpsCap = FpsCapMode.FPS_60,
                renderScale = 0.85f,
                maxLights = 6,
                vhsQuality = VhsQualityMode.FULL,
                menuPowerSave = menuPowerSave
            )
            GraphicsPreset.HIGH -> GraphicsSettings(
                fpsCap = FpsCapMode.FPS_60,
                renderScale = 1.00f,
                maxLights = 8,
                vhsQuality = VhsQualityMode.FULL,
                menuPowerSave = menuPowerSave
            )
            GraphicsPreset.CUSTOM -> GraphicsSettings(menuPowerSave = menuPowerSave)
        }
    }
}

data class PerfMetricsSnapshot(
    val fps: Int = 0,
    val frameMs: Float = 0f,
    val renderScale: Float = 0.85f,
    val activeLights: Int = 0,
    val maxLights: Int = 6,
    val loadedChunks: Int = 0,
    val portalPreviewActive: Boolean = false,
    val drawCalls: Int = 0,
    val batteryTempC: Float = -1f
)
