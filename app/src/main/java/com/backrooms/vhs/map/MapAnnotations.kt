package com.backrooms.vhs.map

import com.backrooms.vhs.world.LevelType
import kotlin.math.hypot

/**
 * Icon types available for Project Zomboid-style map stickers.
 */
enum class StickerIconType(val label: String) {
    BASE("Base"),
    LOOT("Loot"),
    DANGER("Peligro"),
    DOOR("Puerta"),
    EXIT("Salida"),
    QUESTION("Duda"),
    CHECK("Limpio"),
    CROSS("Bloq.")
}

/**
 * Retro VHS 4-color palette shared by map stickers and freehand route strokes.
 */
enum class MapAnnotationColor(val colorHex: Long, val label: String) {
    GREEN(0xFF39D9A9L, "Seguro"),
    YELLOW(0xFFF5D061L, "Loot"),
    RED(0xFFE53935L, "Peligro"),
    CYAN(0xFF38D9F5L, "Ruta")
}

/**
 * Continuous world-space point (meters) so annotations stay locked across pan & zoom.
 */
data class WorldPoint(
    val x: Float,
    val z: Float
)

/**
 * User-placed sticker icon with an optional short note, anchored in world coordinates.
 */
data class MapSticker(
    val id: String,
    val level: LevelType,
    val worldX: Float,
    val worldZ: Float,
    val iconType: StickerIconType,
    val color: MapAnnotationColor,
    val label: String? = null
)

/**
 * Freehand polyline stroke anchored in world coordinates.
 */
data class MapStroke(
    val id: String,
    val level: LevelType,
    val color: MapAnnotationColor,
    val strokeWidth: Float = 2.8f,
    val points: List<WorldPoint>
)

/**
 * Active interaction tool inside the expanded 2D map.
 */
enum class MapToolMode(val label: String) {
    MOVE("MOVER"),
    STICKER("STICKER"),
    DRAW("DIBUJAR"),
    ERASE("BORRADOR")
}

enum class MapUndoKind {
    STICKER,
    STROKE
}

data class MapUndoEntry(
    val level: LevelType,
    val kind: MapUndoKind,
    val id: String
)

/**
 * Shortest distance from point (px, py) to line segment (x1, y1)-(x2, y2).
 */
fun pointToSegmentDistance(
    px: Float,
    py: Float,
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float
): Float {
    val dx = x2 - x1
    val dy = y2 - y1
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 1e-6f) return hypot(px - x1, py - y1)
    val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = x1 + t * dx
    val projY = y1 + t * dy
    return hypot(px - projX, py - projY)
}
