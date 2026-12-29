package com.backrooms.vhs.game

/**
 * Dynamic short-lived gameplay objects: thrown flares (Point Light), decoy cans (noise),
 * extinguisher white smoke clouds (blind/slow entity), noise pings, and persistent chalk marks.
 */
data class ThrownFlare(
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var lifeLeft: Float = 26f,
    var grounded: Boolean = false
)

data class ThrownCan(
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var bounced: Boolean = false,
    var lifeLeft: Float = 8f
)

data class SmokeCloud(
    val x: Float,
    val y: Float,
    val z: Float,
    var radius: Float = 0.7f,
    val maxRadius: Float = 3.2f,
    var lifeLeft: Float = 6.5f,
    val maxLife: Float = 6.5f
)

data class NoiseEvent(
    val x: Float,
    val z: Float,
    val radius: Float,
    var ttl: Float = 3.2f
)

data class ChalkMark(
    val id: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawRad: Float,
    val onWall: Boolean = false
)
