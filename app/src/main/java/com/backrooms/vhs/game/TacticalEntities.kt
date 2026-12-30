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

enum class ChalkStickerKind(val id: String, val label: String, val shortBadge: String) {
    ARROW("arrow", "Flecha", "→"),
    CROSS("cross", "Equis", "✕"),
    ALERT("alert", "Alerta", "!"),
    EXIT("exit", "Salida", "EXIT"),
    REFUGE("refuge", "Refugio", "⌂"),
    DOT("dot", "Punto", "●"),
    TEXT("text", "Texto", "TXT");

    companion object {
        fun fromId(raw: String?): ChalkStickerKind =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: ARROW
    }
}

enum class ChalkColorKind(
    val id: String,
    val label: String,
    val argb: Long,
    val r: Float,
    val g: Float,
    val b: Float
) {
    WHITE("white", "Blanca", 0xFFF2EFE4L, 0.95f, 0.94f, 0.89f),
    YELLOW("yellow", "Amarilla", 0xFFF2C94CL, 0.95f, 0.79f, 0.30f),
    RED("red", "Roja", 0xFFE5484DL, 0.90f, 0.28f, 0.30f);

    companion object {
        fun fromId(raw: String?): ChalkColorKind =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: YELLOW
    }
}

data class ChalkMark(
    val id: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawRad: Float,
    val onWall: Boolean = false,
    val floor: Int = 0,
    val nx: Float = 0f,
    val ny: Float = 1f,
    val nz: Float = 0f,
    val rotDeg: Float = 0f,
    val stickerId: String = ChalkStickerKind.ARROW.id,
    val colorId: String = ChalkColorKind.YELLOW.id,
    val text: String = ""
)
