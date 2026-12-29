package com.backrooms.vhs.world

/**
 * Levels retain very low near-black global ambient light so real Point Lights,
 * crafted Stable Lamps, beacons, and the player's flashlight define visibility.
 * Level 0 uses pale warm-greenish fluorescent white (#F5F2DC) to prevent yellow blowout.
 */
enum class LevelType(
    val id: Int,
    val displayName: String,
    val subtitle: String,
    val fogR: Float,
    val fogG: Float,
    val fogB: Float,
    val fogDensity: Float,
    val ambientR: Float,
    val ambientG: Float,
    val ambientB: Float,
    val lampR: Float,
    val lampG: Float,
    val lampB: Float,
    val lampRadius: Float,
    val defaultCeiling: Float,
    val baseHumFreq: Float
) {
    LEVEL_0(
        id = 0,
        displayName = "LEVEL 0",
        subtitle = "THE LOBBY",
        fogR = 0.044f,
        fogG = 0.041f,
        fogB = 0.028f,
        fogDensity = 0.038f,
        ambientR = 0.072f,
        ambientG = 0.068f,
        ambientB = 0.050f,
        lampR = 0.961f, // #F5F2DC pale warm/greenish fluorescent white
        lampG = 0.949f,
        lampB = 0.863f,
        lampRadius = 18.5f,
        defaultCeiling = 3.10f,
        baseHumFreq = 60.0f
    ),
    LEVEL_1(
        id = 1,
        displayName = "LEVEL 1",
        subtitle = "HABITABLE ZONE",
        fogR = 0.026f,
        fogG = 0.029f,
        fogB = 0.035f,
        fogDensity = 0.046f,
        ambientR = 0.056f,
        ambientG = 0.060f,
        ambientB = 0.068f,
        lampR = 0.84f,
        lampG = 0.91f,
        lampB = 0.96f,
        lampRadius = 19.0f,
        defaultCeiling = 4.10f,
        baseHumFreq = 54.0f
    ),
    LEVEL_2(
        id = 2,
        displayName = "LEVEL 2",
        subtitle = "PIPE DREAMS",
        fogR = 0.024f,
        fogG = 0.015f,
        fogB = 0.012f,
        fogDensity = 0.068f,
        ambientR = 0.048f,
        ambientG = 0.034f,
        ambientB = 0.026f,
        lampR = 0.96f,
        lampG = 0.70f,
        lampB = 0.42f,
        lampRadius = 14.5f,
        defaultCeiling = 2.40f,
        baseHumFreq = 48.0f
    );

    fun nextLevel(): LevelType? = when (this) {
        LEVEL_0 -> LEVEL_1
        LEVEL_1 -> LEVEL_2
        LEVEL_2 -> null
    }
}
