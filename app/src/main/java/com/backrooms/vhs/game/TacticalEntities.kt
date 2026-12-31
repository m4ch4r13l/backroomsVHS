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

enum class NoiseType(
    val wireId: String,
    val defaultRadius: Float,
    val priority: Int
) {
    STEALTH("stealth", 2.5f, 1),
    WALK("walk", 8.0f, 2),
    SPRINT("sprint", 18.0f, 3),
    DISMANTLE("dismantle", 22.0f, 4),
    EMPTY_CAN("empty_can", 29.0f, 5);

    companion object {
        fun fromWireId(id: String?): NoiseType =
            entries.firstOrNull { it.wireId.equals(id, ignoreCase = true) } ?: WALK
    }
}

data class NoiseEvent(
    val x: Float,
    val z: Float,
    val radius: Float,
    var ttl: Float = 1.2f,
    val type: NoiseType = NoiseType.WALK,
    val priority: Int = type.priority,
    val ts: Long = System.currentTimeMillis()
) {
    companion object {
        fun create(type: NoiseType, x: Float, z: Float, ttl: Float = 1.2f): NoiseEvent =
            NoiseEvent(
                x = x,
                z = z,
                radius = type.defaultRadius,
                ttl = ttl,
                type = type,
                priority = type.priority,
                ts = System.currentTimeMillis()
            )
    }
}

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
    val text: String = "",
    val alpha: Float = 0.94f,
    val isProcedural: Boolean = false
)

/**
 * Persistent readable note placed on a floor, wall, or desk surface.
 * Lore notes (`isLore = true`) are immutable procedural artifacts; player notes (`isLore = false`)
 * carry a discreet `authorTag`, can be removed by any player, and obey Online chunk/TTL limits.
 */
data class WorldNote(
    val id: String,
    val levelId: Int,
    val floor: Int = 0,
    val x: Float,
    val y: Float,
    val z: Float,
    val nx: Float = 0f,
    val ny: Float = 1f,
    val nz: Float = 0f,
    val rotDeg: Float = 0f,
    val text: String,
    val authorTag: String = "",
    val isLore: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object NoteSanitizer {
    const val MAX_NOTE_CHARS = 160
    const val MAX_PLAYER_NOTES_PER_CHUNK = 8
    const val PLAYER_NOTE_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days

    private val htmlTagRegex = Regex("<[^>]*>")
    private val multiNewlineRegex = Regex("\\n{3,}")

    fun sanitize(raw: String): String {
        val noTags = htmlTagRegex.replace(raw, "")
        val normalized = noTags
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filter { ch -> ch == '\n' || !ch.isISOControl() }
        val compactLines = multiNewlineRegex.replace(normalized, "\n\n")
        return compactLines.trim().take(MAX_NOTE_CHARS)
    }
}
