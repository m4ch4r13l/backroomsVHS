package com.backrooms.vhs.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.map.MapSticker
import com.backrooms.vhs.map.MapStroke
import com.backrooms.vhs.map.StickerIconType
import com.backrooms.vhs.map.WorldPoint
import com.backrooms.vhs.world.Chunk

private val MiniMapStickerTypes = setOf(
    StickerIconType.BASE,
    StickerIconType.DANGER,
    StickerIconType.EXIT
)

/**
 * Renders world-space freehand strokes as smooth quadratic Bezier paths.
 */
fun DrawScope.drawMapStrokes(
    strokes: List<MapStroke>,
    originX: Float,
    originZ: Float,
    cellPx: Float,
    zoom: Float,
    isMiniMap: Boolean
) {
    if (strokes.isEmpty()) return

    if (isMiniMap) {
        // Subtle dots along nearby route strokes so the radar stays legible and uncluttered.
        val pad = 8f
        for (stroke in strokes) {
            val dotColor = Color(stroke.color.colorHex).copy(alpha = 0.45f)
            val step = if (stroke.points.size > 40) 2 else 1
            var i = 0
            while (i < stroke.points.size) {
                val pt = stroke.points[i]
                val sx = originX + (pt.x / Chunk.CELL_SIZE) * cellPx
                val sy = originZ + (pt.z / Chunk.CELL_SIZE) * cellPx
                if (sx in -pad..(size.width + pad) && sy in -pad..(size.height + pad)) {
                    drawCircle(
                        color = dotColor,
                        radius = (1.1f * density).coerceIn(1.6f, 3.4f),
                        center = Offset(sx, sy)
                    )
                }
                i += step
            }
        }
        return
    }

    val widthScale = zoom.coerceIn(0.65f, 1.8f)
    for (stroke in strokes) {
        drawSmoothWorldStroke(
            points = stroke.points,
            color = Color(stroke.color.colorHex).copy(alpha = 0.78f),
            strokeWidthPx = (stroke.strokeWidth * density * 0.85f * widthScale).coerceIn(2.0f, 12.0f),
            originX = originX,
            originZ = originZ,
            cellPx = cellPx
        )
    }
}

/**
 * Draws a smooth continuous path from world-space points using quadratic Bezier midpoints.
 */
fun DrawScope.drawSmoothWorldStroke(
    points: List<WorldPoint>,
    color: Color,
    strokeWidthPx: Float,
    originX: Float,
    originZ: Float,
    cellPx: Float
) {
    if (points.size < 2) return
    val path = Path()
    val firstX = originX + (points[0].x / Chunk.CELL_SIZE) * cellPx
    val firstY = originZ + (points[0].z / Chunk.CELL_SIZE) * cellPx
    path.moveTo(firstX, firstY)

    var prevX = firstX
    var prevY = firstY
    for (i in 1 until points.size) {
        val sx = originX + (points[i].x / Chunk.CELL_SIZE) * cellPx
        val sy = originZ + (points[i].z / Chunk.CELL_SIZE) * cellPx
        val midX = (prevX + sx) * 0.5f
        val midY = (prevY + sy) * 0.5f
        path.quadraticTo(prevX, prevY, midX, midY)
        prevX = sx
        prevY = sy
    }
    path.lineTo(prevX, prevY)

    // Subtle dark halo improves contrast over pale yellow/gray walls.
    drawPath(
        path = path,
        color = Color(0x55000000),
        style = Stroke(width = strokeWidthPx + 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

/**
 * Renders world-space stickers with crisp vector icons and optional dark note pills.
 */
fun DrawScope.drawMapStickers(
    stickers: List<MapSticker>,
    originX: Float,
    originZ: Float,
    cellPx: Float,
    zoom: Float,
    showLabels: Boolean,
    isMiniMap: Boolean,
    textMeasurer: TextMeasurer?
) {
    if (stickers.isEmpty()) return

    val iconRadius = if (isMiniMap) {
        (4.2f * density).coerceIn(6.5f, 13.5f)
    } else {
        (cellPx * 0.48f).coerceIn(11f, 22f)
    }

    for (sticker in stickers) {
        if (isMiniMap && sticker.iconType !in MiniMapStickerTypes) continue

        val sx = originX + (sticker.worldX / Chunk.CELL_SIZE) * cellPx
        val sy = originZ + (sticker.worldZ / Chunk.CELL_SIZE) * cellPx
        val margin = if (isMiniMap) 12f else 64f
        if (sx < -margin || sx > size.width + margin || sy < -margin || sy > size.height + margin) continue

        val tint = Color(sticker.color.colorHex)

        // Dark circular backing plate with color rim so icons remain crisp over any zone.
        drawCircle(
            color = Color(0xDF0B0E0D),
            radius = iconRadius,
            center = Offset(sx, sy)
        )
        drawCircle(
            color = tint.copy(alpha = if (isMiniMap) 0.90f else 0.95f),
            radius = iconRadius,
            center = Offset(sx, sy),
            style = Stroke(width = if (isMiniMap) 1.2f else 1.8f)
        )

        drawStickerGlyph(
            iconType = sticker.iconType,
            center = Offset(sx, sy),
            glyphRadius = iconRadius * 0.62f,
            color = tint
        )

        if (!isMiniMap && showLabels && zoom >= 0.65f && textMeasurer != null && !sticker.label.isNullOrBlank()) {
            val fontSize = (10f * zoom.coerceIn(0.85f, 1.15f)).sp
            val style = TextStyle(
                color = Color(0xFFECEFE4),
                fontSize = fontSize,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
            val measured = textMeasurer.measure(text = sticker.label, style = style, maxLines = 1)
            val padH = 6f
            val padV = 3f
            val pillW = measured.size.width + padH * 2f
            val pillH = measured.size.height + padV * 2f
            val pillX = sx - pillW * 0.5f
            val pillY = sy + iconRadius + 3f
            val corner = CornerRadius(5f, 5f)

            drawRoundRect(
                color = Color(0xE60B0E0D),
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = tint.copy(alpha = 0.72f),
                topLeft = Offset(pillX, pillY),
                size = Size(pillW, pillH),
                cornerRadius = corner,
                style = Stroke(width = 1.1f)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(pillX + padH, pillY + padV)
            )
        }
    }
}

/**
 * Draws a standalone vector icon glyph for a [StickerIconType] (reused on both map and toolbar chips).
 */
fun DrawScope.drawStickerGlyph(
    iconType: StickerIconType,
    center: Offset,
    glyphRadius: Float,
    color: Color
) {
    val cx = center.x
    val cy = center.y
    val r = glyphRadius
    val strokeW = (r * 0.24f).coerceIn(1.3f, 2.8f)

    when (iconType) {
        StickerIconType.BASE -> {
            // House roof + body + small doorway notch
            val house = Path().apply {
                moveTo(cx, cy - r * 0.92f)
                lineTo(cx + r * 0.92f, cy - r * 0.05f)
                lineTo(cx + r * 0.65f, cy - r * 0.05f)
                lineTo(cx + r * 0.65f, cy + r * 0.80f)
                lineTo(cx - r * 0.65f, cy + r * 0.80f)
                lineTo(cx - r * 0.65f, cy - r * 0.05f)
                lineTo(cx - r * 0.92f, cy - r * 0.05f)
                close()
            }
            drawPath(house, color = color)
            drawRect(
                color = Color(0xFF0B0E0D),
                topLeft = Offset(cx - r * 0.20f, cy + r * 0.22f),
                size = Size(r * 0.40f, r * 0.58f)
            )
        }

        StickerIconType.LOOT -> {
            // Supply crate + lid seam + center latch
            val left = cx - r * 0.78f
            val top = cy - r * 0.68f
            val w = r * 1.56f
            val h = r * 1.36f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(w, h),
                cornerRadius = CornerRadius(r * 0.16f, r * 0.16f),
                style = Stroke(width = strokeW)
            )
            drawLine(
                color = color,
                start = Offset(left, cy - r * 0.14f),
                end = Offset(left + w, cy - r * 0.14f),
                strokeWidth = strokeW * 0.85f
            )
            drawRect(
                color = color,
                topLeft = Offset(cx - r * 0.18f, cy - r * 0.30f),
                size = Size(r * 0.36f, r * 0.36f)
            )
        }

        StickerIconType.DANGER -> {
            // Stylized skull: cranium + jaw + two dark eye sockets
            drawCircle(
                color = color,
                radius = r * 0.68f,
                center = Offset(cx, cy - r * 0.14f)
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(cx - r * 0.42f, cy + r * 0.20f),
                size = Size(r * 0.84f, r * 0.58f),
                cornerRadius = CornerRadius(r * 0.16f, r * 0.16f)
            )
            val eyeR = r * 0.19f
            drawCircle(Color(0xFF0B0E0D), radius = eyeR, center = Offset(cx - r * 0.24f, cy - r * 0.12f))
            drawCircle(Color(0xFF0B0E0D), radius = eyeR, center = Offset(cx + r * 0.24f, cy - r * 0.12f))
            drawLine(
                color = Color(0xFF0B0E0D),
                start = Offset(cx, cy + r * 0.46f),
                end = Offset(cx, cy + r * 0.72f),
                strokeWidth = (strokeW * 0.55f).coerceAtLeast(1.0f)
            )
        }

        StickerIconType.DOOR -> {
            // Doorway panel + handle dot
            val left = cx - r * 0.52f
            val top = cy - r * 0.86f
            val w = r * 1.04f
            val h = r * 1.72f
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(w, h),
                cornerRadius = CornerRadius(r * 0.12f, r * 0.12f),
                style = Stroke(width = strokeW)
            )
            drawCircle(color = color, radius = (r * 0.16f).coerceAtLeast(1.2f), center = Offset(cx + r * 0.24f, cy + r * 0.04f))
        }

        StickerIconType.EXIT -> {
            // Rising stair-step zig-zag + arrow head
            val stairs = Path().apply {
                moveTo(cx - r * 0.82f, cy + r * 0.68f)
                lineTo(cx - r * 0.28f, cy + r * 0.68f)
                lineTo(cx - r * 0.28f, cy + r * 0.18f)
                lineTo(cx + r * 0.24f, cy + r * 0.18f)
                lineTo(cx + r * 0.24f, cy - r * 0.34f)
                lineTo(cx + r * 0.78f, cy - r * 0.34f)
            }
            drawPath(
                path = stairs,
                color = color,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawLine(color, Offset(cx + r * 0.50f, cy - r * 0.68f), Offset(cx + r * 0.80f, cy - r * 0.68f), strokeWidth = strokeW * 0.85f, cap = StrokeCap.Round)
            drawLine(color, Offset(cx + r * 0.80f, cy - r * 0.68f), Offset(cx + r * 0.80f, cy - r * 0.38f), strokeWidth = strokeW * 0.85f, cap = StrokeCap.Round)
        }

        StickerIconType.QUESTION -> {
            // Hook arc + stem + dot
            val hook = Path().apply {
                moveTo(cx - r * 0.38f, cy - r * 0.38f)
                quadraticTo(cx - r * 0.36f, cy - r * 0.84f, cx + r * 0.04f, cy - r * 0.84f)
                quadraticTo(cx + r * 0.44f, cy - r * 0.84f, cx + r * 0.42f, cy - r * 0.42f)
                quadraticTo(cx + r * 0.40f, cy - r * 0.08f, cx, cy + r * 0.04f)
                lineTo(cx, cy + r * 0.30f)
            }
            drawPath(
                path = hook,
                color = color,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawCircle(color = color, radius = (strokeW * 0.62f).coerceAtLeast(1.4f), center = Offset(cx, cy + r * 0.66f))
        }

        StickerIconType.CHECK -> {
            val check = Path().apply {
                moveTo(cx - r * 0.72f, cy + r * 0.06f)
                lineTo(cx - r * 0.16f, cy + r * 0.62f)
                lineTo(cx + r * 0.76f, cy - r * 0.54f)
            }
            drawPath(
                path = check,
                color = color,
                style = Stroke(width = strokeW * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }

        StickerIconType.CROSS -> {
            drawLine(color, Offset(cx - r * 0.62f, cy - r * 0.62f), Offset(cx + r * 0.62f, cy + r * 0.62f), strokeWidth = strokeW * 1.15f, cap = StrokeCap.Round)
            drawLine(color, Offset(cx + r * 0.62f, cy - r * 0.62f), Offset(cx - r * 0.62f, cy + r * 0.62f), strokeWidth = strokeW * 1.15f, cap = StrokeCap.Round)
        }
    }
}
