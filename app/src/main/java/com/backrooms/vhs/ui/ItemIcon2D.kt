package com.backrooms.vhs.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.backrooms.vhs.game.ItemType

/**
 * Unified 2D Compose Canvas icon matching the exact silhouette & palette of all 20
 * redesigned flat-shaded 3D items (Pass 1 + Pass 2) and all 9 redesigned buildable
 * structures (v1.8.7).
 */
@Composable
fun ItemIcon(
    item: ItemType,
    contentDescription: String? = item.displayName,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tintFallback: Color = item.category.slotAccent(),
    highlighted: Boolean = false
) {
    if (isRedesignedIcon(item)) {
        Canvas(modifier = modifier.size(size)) {
            val s = this.size.minDimension
            val ox = (this.size.width - s) * 0.5f
            val oy = (this.size.height - s) * 0.5f
            drawRedesignedItem(item, ox, oy, s, highlighted)
        }
    } else {
        Icon(
            imageVector = item.iconVector(),
            contentDescription = contentDescription,
            tint = tintFallback,
            modifier = modifier.size(size)
        )
    }
}

private fun isRedesignedIcon(item: ItemType): Boolean = when (item) {
    ItemType.WOOD_PLANK,
    ItemType.SCRAP_METAL,
    ItemType.DUCT_TAPE,
    ItemType.OLD_CELL,
    ItemType.WIRE_PART,
    ItemType.RAG_CLEAN,
    ItemType.CHEM_TUBE,
    ItemType.PAPER_SHEET,
    ItemType.ALMOND_WATER,
    ItemType.BATTERY_CELL,
    ItemType.BANDAGE,
    ItemType.FLARE,
    ItemType.EMPTY_CAN,
    ItemType.CHALK_TAPE,
    ItemType.NOTE_ITEM,
    ItemType.FLASHLIGHT,
    ItemType.WALKIE_RADIO,
    ItemType.EXTINGUISHER,
    ItemType.CROWBAR,
    ItemType.VHS_TAPE,
    ItemType.WALL_MODULAR,
    ItemType.WALL_DOOR,
    ItemType.BARRICADE_HIGH,
    ItemType.BASE_CRATE,
    ItemType.REFUGE_COT,
    ItemType.STABLE_LAMP,
    ItemType.CRT_DESK,
    ItemType.CRAFTING_TABLE,
    ItemType.TAPE_BEACON -> true
}

private fun DrawScope.drawRedesignedItem(item: ItemType, ox: Float, oy: Float, s: Float, hi: Boolean) {
    fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
    fun sz(w: Float, h: Float) = Size(w * s, h * s)
    val sw = (s * 0.045f).coerceAtLeast(1f)
    val outline = Color(0xFF141517)

    when (item) {
        ItemType.WOOD_PLANK -> rotate(-28f, p(0.5f, 0.5f)) {
            val path = Path().apply {
                moveTo(ox + 0.08f * s, oy + 0.36f * s)
                lineTo(ox + 0.90f * s, oy + 0.36f * s)
                lineTo(ox + 0.85f * s, oy + 0.45f * s)
                lineTo(ox + 0.92f * s, oy + 0.52f * s)
                lineTo(ox + 0.88f * s, oy + 0.64f * s)
                lineTo(ox + 0.10f * s, oy + 0.64f * s)
                lineTo(ox + 0.15f * s, oy + 0.53f * s)
                lineTo(ox + 0.08f * s, oy + 0.46f * s)
                close()
            }
            drawPath(path, Color(0xFF8C623D))
            drawLine(Color(0xFFA1744B), p(0.14f, 0.44f), p(0.84f, 0.44f), strokeWidth = s * 0.07f)
            drawLine(Color(0xFF734E2E), p(0.16f, 0.56f), p(0.82f, 0.56f), strokeWidth = s * 0.05f)
            drawPath(path, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.SCRAP_METAL -> {
            val plate = Path().apply {
                moveTo(ox + 0.14f * s, oy + 0.30f * s)
                lineTo(ox + 0.72f * s, oy + 0.16f * s)
                lineTo(ox + 0.88f * s, oy + 0.50f * s)
                lineTo(ox + 0.78f * s, oy + 0.80f * s)
                lineTo(ox + 0.24f * s, oy + 0.74f * s)
                close()
            }
            drawPath(plate, Color(0xFF666B6E))
            val shade = Path().apply {
                moveTo(ox + 0.24f * s, oy + 0.74f * s)
                lineTo(ox + 0.58f * s, oy + 0.52f * s)
                lineTo(ox + 0.88f * s, oy + 0.50f * s)
                lineTo(ox + 0.78f * s, oy + 0.80f * s)
                close()
            }
            drawPath(shade, Color(0xFF525659))
            drawCircle(Color(0xFF8A4E32), s * 0.09f, p(0.68f, 0.30f))
            drawCircle(Color(0xFF34373A), s * 0.035f, p(0.28f, 0.38f))
            drawCircle(Color(0xFF34373A), s * 0.035f, p(0.32f, 0.64f))
            drawPath(plate, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.DUCT_TAPE -> {
            drawOval(Color(0xFF65696D), p(0.12f, 0.26f), sz(0.76f, 0.56f))
            drawOval(Color(0xFF7E8387), p(0.12f, 0.18f), sz(0.76f, 0.54f))
            drawOval(outline, p(0.12f, 0.18f), sz(0.76f, 0.54f), style = Stroke(sw))
            drawOval(Color(0xFF8A6B4A), p(0.32f, 0.32f), sz(0.36f, 0.26f))
            drawOval(Color(0xFF1F2124), p(0.38f, 0.37f), sz(0.24f, 0.18f))
        }

        ItemType.OLD_CELL -> {
            // Distinct weathered mustard & rust horizontal/vertical vintage cell
            drawRoundRect(Color(0xFFB58A32), p(0.26f, 0.18f), sz(0.48f, 0.70f), CornerRadius(s * 0.06f))
            drawRect(Color(0xFF824B30), p(0.26f, 0.56f), sz(0.48f, 0.20f))
            drawRect(Color(0xFF505557), p(0.26f, 0.18f), sz(0.48f, 0.12f))
            drawRect(Color(0xFF686E6F), p(0.38f, 0.09f), sz(0.24f, 0.10f))
            drawRect(Color(0xFF505557), p(0.26f, 0.76f), sz(0.48f, 0.12f))
            drawLine(Color(0xFF2B2822), p(0.42f, 0.42f), p(0.58f, 0.42f), strokeWidth = sw)
            drawRoundRect(outline, p(0.26f, 0.18f), sz(0.48f, 0.70f), CornerRadius(s * 0.06f), style = Stroke(sw))
        }

        ItemType.WIRE_PART -> {
            drawLine(Color(0xFF466B8A), p(0.14f, 0.72f), p(0.34f, 0.36f), strokeWidth = s * 0.09f, cap = StrokeCap.Round)
            drawLine(Color(0xFF9E4A3E), p(0.34f, 0.36f), p(0.62f, 0.22f), strokeWidth = s * 0.09f, cap = StrokeCap.Round)
            drawLine(Color(0xFFB59B4C), p(0.50f, 0.58f), p(0.84f, 0.28f), strokeWidth = s * 0.085f, cap = StrokeCap.Round)
            drawLine(Color(0xFF4F7850), p(0.48f, 0.62f), p(0.82f, 0.74f), strokeWidth = s * 0.085f, cap = StrokeCap.Round)
            drawRoundRect(Color(0xFF35383B), p(0.28f, 0.42f), sz(0.32f, 0.32f), CornerRadius(s * 0.05f))
            drawRoundRect(outline, p(0.28f, 0.42f), sz(0.32f, 0.32f), CornerRadius(s * 0.05f), style = Stroke(sw))
            drawCircle(Color(0xFFB5764C), s * 0.05f, p(0.84f, 0.28f))
            drawCircle(Color(0xFFB5764C), s * 0.05f, p(0.82f, 0.74f))
        }

        ItemType.RAG_CLEAN -> {
            val fold = Path().apply {
                moveTo(ox + 0.14f * s, oy + 0.42f * s)
                lineTo(ox + 0.58f * s, oy + 0.20f * s)
                lineTo(ox + 0.88f * s, oy + 0.40f * s)
                lineTo(ox + 0.74f * s, oy + 0.80f * s)
                lineTo(ox + 0.22f * s, oy + 0.74f * s)
                close()
            }
            drawPath(fold, Color(0xFFCFCAC0))
            val crease = Path().apply {
                moveTo(ox + 0.14f * s, oy + 0.42f * s)
                lineTo(ox + 0.52f * s, oy + 0.54f * s)
                lineTo(ox + 0.88f * s, oy + 0.40f * s)
                lineTo(ox + 0.74f * s, oy + 0.80f * s)
                lineTo(ox + 0.22f * s, oy + 0.74f * s)
                close()
            }
            drawPath(crease, Color(0xFFABA59A))
            drawLine(Color(0xFF8A8478), p(0.28f, 0.65f), p(0.68f, 0.70f), strokeWidth = sw * 0.85f)
            drawPath(fold, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.CHEM_TUBE -> rotate(32f, p(0.5f, 0.5f)) {
            drawRoundRect(Color(0xFF90B2B8).copy(alpha = 0.78f), p(0.36f, 0.20f), sz(0.28f, 0.66f), CornerRadius(s * 0.14f))
            drawRoundRect(Color(0xFFC4702A), p(0.38f, 0.48f), sz(0.24f, 0.36f), CornerRadius(s * 0.12f))
            drawLine(Color(0xFFD98432), p(0.40f, 0.49f), p(0.60f, 0.49f), strokeWidth = s * 0.05f)
            drawRect(Color(0xFF6E543E), p(0.37f, 0.10f), sz(0.26f, 0.12f))
            drawRoundRect(outline, p(0.36f, 0.20f), sz(0.28f, 0.66f), CornerRadius(s * 0.14f), style = Stroke(sw))
        }

        ItemType.PAPER_SHEET -> {
            // Flat clean sheet with small folded top-right corner
            val sheet = Path().apply {
                moveTo(ox + 0.20f * s, oy + 0.12f * s)
                lineTo(ox + 0.66f * s, oy + 0.12f * s)
                lineTo(ox + 0.80f * s, oy + 0.26f * s)
                lineTo(ox + 0.80f * s, oy + 0.88f * s)
                lineTo(ox + 0.20f * s, oy + 0.88f * s)
                close()
            }
            drawPath(sheet, Color(0xFFD8D2C2))
            val ear = Path().apply {
                moveTo(ox + 0.66f * s, oy + 0.12f * s)
                lineTo(ox + 0.66f * s, oy + 0.26f * s)
                lineTo(ox + 0.80f * s, oy + 0.26f * s)
                close()
            }
            drawPath(ear, Color(0xFFC7C0AE))
            for (i in 0..3) {
                val y = 0.34f + i * 0.12f
                drawLine(Color(0xFFA0998A), p(0.30f, y), p(0.70f, y), strokeWidth = sw * 0.7f)
            }
            drawPath(sheet, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.ALMOND_WATER -> {
            drawRoundRect(Color(0xFF9EBAB7).copy(alpha = 0.85f), p(0.28f, 0.28f), sz(0.44f, 0.60f), CornerRadius(s * 0.10f))
            drawRect(Color(0xFFCBC69A), p(0.31f, 0.44f), sz(0.38f, 0.41f))
            drawRect(Color(0xFF9EBAB7), p(0.40f, 0.18f), sz(0.20f, 0.12f))
            drawRect(Color(0xFF6E655A), p(0.38f, 0.10f), sz(0.24f, 0.10f))
            drawRect(Color(0xFFDCD6C4), p(0.30f, 0.48f), sz(0.40f, 0.22f))
            drawLine(Color(0xFF9A8350), p(0.34f, 0.56f), p(0.66f, 0.56f), strokeWidth = sw * 0.9f)
            drawRoundRect(outline, p(0.28f, 0.28f), sz(0.44f, 0.60f), CornerRadius(s * 0.10f), style = Stroke(sw))
        }

        ItemType.BATTERY_CELL -> {
            // Distinct crisp navy & bright yellow alkaline battery
            drawRoundRect(Color(0xFF2B3E57), p(0.26f, 0.18f), sz(0.48f, 0.70f), CornerRadius(s * 0.06f))
            drawRect(Color(0xFFD9B036), p(0.26f, 0.18f), sz(0.48f, 0.24f))
            drawRect(Color(0xFF9EA2A5), p(0.38f, 0.09f), sz(0.24f, 0.10f))
            drawRect(Color(0xFF8C6440), p(0.26f, 0.78f), sz(0.48f, 0.10f))
            // Yellow bolt accent in center
            val bolt = Path().apply {
                moveTo(ox + 0.54f * s, oy + 0.45f * s)
                lineTo(ox + 0.40f * s, oy + 0.62f * s)
                lineTo(ox + 0.50f * s, oy + 0.62f * s)
                lineTo(ox + 0.45f * s, oy + 0.76f * s)
                lineTo(ox + 0.60f * s, oy + 0.58f * s)
                lineTo(ox + 0.50f * s, oy + 0.58f * s)
                close()
            }
            drawPath(bolt, Color(0xFFD9B036))
            drawRoundRect(outline, p(0.26f, 0.18f), sz(0.48f, 0.70f), CornerRadius(s * 0.06f), style = Stroke(sw))
        }

        ItemType.BANDAGE -> {
            drawOval(Color(0xFFB0A99A), p(0.18f, 0.26f), sz(0.64f, 0.54f))
            drawOval(Color(0xFFC9C2B2), p(0.18f, 0.20f), sz(0.64f, 0.48f))
            drawOval(outline, p(0.18f, 0.20f), sz(0.64f, 0.48f), style = Stroke(sw))
            // Cross emblem + clasp
            drawRect(Color(0xFFA84236), p(0.45f, 0.31f), sz(0.10f, 0.26f))
            drawRect(Color(0xFFA84236), p(0.37f, 0.39f), sz(0.26f, 0.10f))
            drawRect(Color(0xFF5D6062), p(0.64f, 0.54f), sz(0.18f, 0.10f))
        }

        ItemType.FLARE -> rotate(35f, p(0.5f, 0.5f)) {
            drawRoundRect(Color(0xFFAD442E), p(0.38f, 0.16f), sz(0.24f, 0.68f), CornerRadius(s * 0.04f))
            drawRect(Color(0xFF2D2F31), p(0.36f, 0.12f), sz(0.28f, 0.10f))
            drawRect(Color(0xFF2D2F31), p(0.36f, 0.78f), sz(0.28f, 0.10f))
            drawRect(Color(0xFFD9A736), p(0.38f, 0.28f), sz(0.24f, 0.06f))
            drawRect(Color(0xFFD9A736), p(0.38f, 0.68f), sz(0.24f, 0.06f))
            drawLine(Color(0xFFD8D2C2), p(0.41f, 0.46f), p(0.59f, 0.46f), strokeWidth = sw * 0.8f)
            drawLine(Color(0xFFD8D2C2), p(0.41f, 0.54f), p(0.59f, 0.54f), strokeWidth = sw * 0.8f)
            drawCircle(Color(0xFFFF8A28), s * 0.11f, p(0.50f, 0.10f))
            drawRoundRect(outline, p(0.38f, 0.16f), sz(0.24f, 0.68f), CornerRadius(s * 0.04f), style = Stroke(sw))
        }

        ItemType.EMPTY_CAN -> {
            // Open tilted lid + pull-tab
            val lid = Path().apply {
                moveTo(ox + 0.28f * s, oy + 0.28f * s)
                lineTo(ox + 0.72f * s, oy + 0.22f * s)
                lineTo(ox + 0.78f * s, oy + 0.12f * s)
                lineTo(ox + 0.36f * s, oy + 0.16f * s)
                close()
            }
            drawPath(lid, Color(0xFF9BA0A3))
            drawPath(lid, outline, style = Stroke(sw * 0.85f, join = StrokeJoin.Round))
            // Dented tin cylinder
            drawRoundRect(Color(0xFF7A7E80), p(0.24f, 0.28f), sz(0.52f, 0.58f), CornerRadius(s * 0.06f))
            drawOval(Color(0xFF1D1F21), p(0.25f, 0.23f), sz(0.50f, 0.12f))
            // Side peeled paper label
            drawRect(Color(0xFFCBBBA0), p(0.26f, 0.44f), sz(0.32f, 0.28f))
            drawRect(Color(0xFF8C4132), p(0.26f, 0.46f), sz(0.32f, 0.07f))
            // Rust accent on dented right edge
            drawCircle(Color(0xFF8A583D), s * 0.08f, p(0.68f, 0.62f))
            drawRoundRect(outline, p(0.24f, 0.28f), sz(0.52f, 0.58f), CornerRadius(s * 0.06f), style = Stroke(sw))
        }

        ItemType.CHALK_TAPE -> rotate(-32f, p(0.5f, 0.5f)) {
            val stick = Path().apply {
                moveTo(ox + 0.14f * s, oy + 0.42f * s)
                lineTo(ox + 0.28f * s, oy + 0.34f * s)
                lineTo(ox + 0.86f * s, oy + 0.34f * s)
                lineTo(ox + 0.86f * s, oy + 0.66f * s)
                lineTo(ox + 0.28f * s, oy + 0.66f * s)
                lineTo(ox + 0.14f * s, oy + 0.56f * s)
                close()
            }
            drawPath(stick, Color(0xFFDBD6C8))
            drawRect(Color(0xFF806244), p(0.38f, 0.33f), sz(0.30f, 0.34f))
            drawLine(Color(0xFF634A32), p(0.38f, 0.50f), p(0.68f, 0.50f), strokeWidth = sw * 0.85f)
            drawPath(stick, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.NOTE_ITEM -> {
            // Distinct quarter-folded note with crossed center creases, worn edges, wavy strokes & signature
            drawRect(Color(0xFFC4BAA5), p(0.18f, 0.16f), sz(0.66f, 0.72f))
            drawRect(Color(0xFFD8D0BE), p(0.16f, 0.12f), sz(0.66f, 0.72f))
            // Crossed fold creases
            drawLine(Color(0xFFAFA48D), p(0.49f, 0.12f), p(0.49f, 0.84f), strokeWidth = sw * 0.8f)
            drawLine(Color(0xFFAFA48D), p(0.16f, 0.48f), p(0.82f, 0.48f), strokeWidth = sw * 0.8f)
            // Ink lines + signature bottom-right
            for (i in 0..3) {
                val y = 0.24f + i * 0.11f
                drawLine(Color(0xFF4F4A42), p(0.24f, y), p(if (i == 0) 0.54f else 0.72f, y), strokeWidth = sw * 0.75f)
            }
            drawLine(Color(0xFF4F4A42), p(0.56f, 0.74f), p(0.75f, 0.72f), strokeWidth = sw * 0.9f)
            drawRect(outline, p(0.16f, 0.12f), sz(0.66f, 0.72f), style = Stroke(sw))
        }

        ItemType.FLASHLIGHT -> rotate(-40f, p(0.5f, 0.5f)) {
            drawRoundRect(Color(0xFF3B3E36), p(0.12f, 0.36f), sz(0.52f, 0.28f), CornerRadius(s * 0.06f))
            val head = Path().apply {
                moveTo(ox + 0.58f * s, oy + 0.36f * s)
                lineTo(ox + 0.84f * s, oy + 0.22f * s)
                lineTo(ox + 0.84f * s, oy + 0.78f * s)
                lineTo(ox + 0.58f * s, oy + 0.64f * s)
                close()
            }
            drawPath(head, Color(0xFF4A4E44))
            drawRect(Color(0xFFC99A2E), p(0.22f, 0.34f), sz(0.06f, 0.32f))
            drawRect(Color(0xFFC99A2E), p(0.70f, 0.27f), sz(0.06f, 0.46f))
            drawRect(Color(0xFFC99A2E), p(0.42f, 0.30f), sz(0.14f, 0.09f))
            drawRect(if (hi) Color(0xFFFFF6D6) else Color(0xFFB8C0C4), p(0.81f, 0.26f), sz(0.07f, 0.48f))
            drawPath(head, outline, style = Stroke(sw, join = StrokeJoin.Round))
        }

        ItemType.WALKIE_RADIO -> {
            // Antenna on top-left
            drawRect(Color(0xFF222426), p(0.26f, 0.06f), sz(0.09f, 0.30f))
            // Rotary knobs
            drawRect(Color(0xFF2B2D2F), p(0.46f, 0.20f), sz(0.10f, 0.12f))
            drawRect(Color(0xFF2B2D2F), p(0.62f, 0.23f), sz(0.08f, 0.09f))
            // Main body
            drawRoundRect(Color(0xFF383B3D), p(0.22f, 0.30f), sz(0.56f, 0.62f), CornerRadius(s * 0.08f))
            // Speaker slots
            for (i in 0..2) {
                val y = 0.40f + i * 0.065f
                drawLine(Color(0xFF1E2022), p(0.32f, y), p(0.68f, y), strokeWidth = sw * 0.8f)
            }
            // Sage-green LCD screen
            drawRect(Color(0xFF7E9E76), p(0.30f, 0.62f), sz(0.40f, 0.16f))
            // Tiny LEDs
            drawCircle(Color(0xFFC83E32), s * 0.032f, p(0.58f, 0.84f))
            drawCircle(Color(0xFF45B85C), s * 0.032f, p(0.68f, 0.84f))
            drawRoundRect(outline, p(0.22f, 0.30f), sz(0.56f, 0.62f), CornerRadius(s * 0.08f), style = Stroke(sw))
        }

        ItemType.EXTINGUISHER -> {
            // Side curved hose + nozzle
            drawLine(Color(0xFF2F3234), p(0.60f, 0.22f), p(0.80f, 0.30f), strokeWidth = s * 0.08f, cap = StrokeCap.Round)
            drawLine(Color(0xFF2F3234), p(0.80f, 0.30f), p(0.80f, 0.72f), strokeWidth = s * 0.08f, cap = StrokeCap.Round)
            // Brass valve + lever
            drawRect(Color(0xFF9A8350), p(0.40f, 0.14f), sz(0.20f, 0.12f))
            drawLine(Color(0xFF2F3234), p(0.28f, 0.14f), p(0.64f, 0.10f), strokeWidth = s * 0.08f, cap = StrokeCap.Round)
            // Main red tank
            drawRoundRect(Color(0xFFB83A2A), p(0.26f, 0.24f), sz(0.46f, 0.66f), CornerRadius(s * 0.14f))
            // Clean cream & amber front label
            drawRect(Color(0xFFDDD6C4), p(0.33f, 0.42f), sz(0.32f, 0.30f))
            drawRect(Color(0xFFD2A434), p(0.33f, 0.42f), sz(0.32f, 0.09f))
            drawRect(Color(0xFF2F3234), p(0.25f, 0.66f), sz(0.48f, 0.06f))
            drawRoundRect(outline, p(0.26f, 0.24f), sz(0.46f, 0.66f), CornerRadius(s * 0.14f), style = Stroke(sw))
        }

        ItemType.CROWBAR -> {
            val bar = Path().apply {
                moveTo(ox + 0.20f * s, oy + 0.84f * s)
                lineTo(ox + 0.68f * s, oy + 0.20f * s)
                lineTo(ox + 0.80f * s, oy + 0.24f * s)
                lineTo(ox + 0.82f * s, oy + 0.38f * s)
            }
            drawPath(bar, Color(0xFF4B4F52), style = Stroke(s * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // Worn red center shaft
            drawLine(Color(0xFF8F3426), p(0.32f, 0.68f), p(0.58f, 0.33f), strokeWidth = s * 0.09f, cap = StrokeCap.Square)
            // Bright steel chisel & claw ends
            drawLine(Color(0xFF7C7D7A), p(0.16f, 0.88f), p(0.25f, 0.76f), strokeWidth = s * 0.11f, cap = StrokeCap.Butt)
            drawLine(Color(0xFF7C7D7A), p(0.76f, 0.34f), p(0.86f, 0.40f), strokeWidth = s * 0.08f, cap = StrokeCap.Round)
        }

        ItemType.VHS_TAPE -> {
            drawRoundRect(Color(0xFF282A2C), p(0.08f, 0.24f), sz(0.84f, 0.52f), CornerRadius(s * 0.06f))
            drawRect(Color(0xFF1D1F21), p(0.08f, 0.24f), sz(0.84f, 0.12f))
            // Twin windows showing white toothed reels
            drawRoundRect(Color(0xFF141618), p(0.14f, 0.40f), sz(0.20f, 0.24f), CornerRadius(s * 0.03f))
            drawRoundRect(Color(0xFF141618), p(0.66f, 0.40f), sz(0.20f, 0.24f), CornerRadius(s * 0.03f))
            drawCircle(Color(0xFFB8B5AA), s * 0.075f, p(0.24f, 0.52f))
            drawCircle(Color(0xFFB8B5AA), s * 0.075f, p(0.76f, 0.52f))
            // Center cream label with red & blue retro stripes
            drawRect(Color(0xFFDCD5C4), p(0.36f, 0.38f), sz(0.28f, 0.28f))
            drawRect(Color(0xFFB83A2A), p(0.36f, 0.57f), sz(0.28f, 0.04f))
            drawRect(Color(0xFF3A5C88), p(0.36f, 0.62f), sz(0.28f, 0.04f))
            drawRoundRect(outline, p(0.08f, 0.24f), sz(0.84f, 0.52f), CornerRadius(s * 0.06f), style = Stroke(sw))
        }

        // -----------------------------------------------------------------
        // Buildable structures (9) — matching StructureMeshBuilder palettes
        // -----------------------------------------------------------------
        ItemType.WALL_MODULAR -> {
            // Slight 3/4 side edge revealing timber stud framing behind wallpaper
            drawRect(Color(0xFF785233), p(0.76f, 0.10f), sz(0.12f, 0.80f))
            drawRect(Color(0xFF3F4245), p(0.76f, 0.10f), sz(0.12f, 0.10f))
            drawRect(Color(0xFF3F4245), p(0.76f, 0.80f), sz(0.12f, 0.10f))
            // Mustard wallpaper face + vertical stripes + damp bottom band
            drawRect(Color(0xFFC5AF65), p(0.12f, 0.10f), sz(0.64f, 0.80f))
            for (i in 0..3) {
                val sx = 0.18f + i * 0.15f
                drawLine(Color(0xFFAE974F), p(sx, 0.18f), p(sx, 0.82f), strokeWidth = s * 0.045f)
            }
            drawRect(Color(0xFF8A763B).copy(alpha = 0.55f), p(0.12f, 0.70f), sz(0.64f, 0.12f))
            // Dark wood cap rail & baseboard
            drawRect(Color(0xFF6E4B2E), p(0.10f, 0.10f), sz(0.68f, 0.09f))
            drawRect(Color(0xFF5A3E27), p(0.10f, 0.81f), sz(0.68f, 0.10f))
            // Duct tape patch on right seam
            drawRect(Color(0xFF7E8387), p(0.71f, 0.44f), sz(0.14f, 0.11f))
            drawRect(outline, p(0.12f, 0.10f), sz(0.76f, 0.80f), style = Stroke(sw))
            drawLine(outline, p(0.76f, 0.10f), p(0.76f, 0.90f), strokeWidth = sw * 0.85f)
        }

        ItemType.WALL_DOOR -> {
            // Mustard wallpaper shell + vertical stripes + damp lower band
            drawRect(Color(0xFFC5AF65), p(0.10f, 0.10f), sz(0.80f, 0.80f))
            drawLine(Color(0xFFAE974F), p(0.18f, 0.18f), p(0.18f, 0.82f), strokeWidth = s * 0.04f)
            drawLine(Color(0xFFAE974F), p(0.82f, 0.18f), p(0.82f, 0.82f), strokeWidth = s * 0.04f)
            drawRect(Color(0xFF8A763B).copy(alpha = 0.5f), p(0.10f, 0.70f), sz(0.80f, 0.12f))
            // Cap rail & flanking baseboards
            drawRect(Color(0xFF6E4B2E), p(0.08f, 0.10f), sz(0.84f, 0.08f))
            drawRect(Color(0xFF5A3E27), p(0.08f, 0.82f), sz(0.18f, 0.09f))
            drawRect(Color(0xFF5A3E27), p(0.74f, 0.82f), sz(0.18f, 0.09f))
            // Thick dark wood door frame + upper L-brackets
            drawRect(Color(0xFF5A3E27), p(0.24f, 0.22f), sz(0.52f, 0.69f))
            drawRect(Color(0xFF3F4245), p(0.22f, 0.21f), sz(0.10f, 0.08f))
            drawRect(Color(0xFF3F4245), p(0.68f, 0.21f), sz(0.10f, 0.08f))
            // 6-panel wooden door leaf
            drawRect(Color(0xFF734E2E), p(0.30f, 0.27f), sz(0.40f, 0.63f))
            val panelColor = Color(0xFF7E5836)
            // Top short panels
            drawRect(panelColor, p(0.34f, 0.31f), sz(0.14f, 0.10f))
            drawRect(panelColor, p(0.52f, 0.31f), sz(0.14f, 0.10f))
            // Middle tall panels
            drawRect(panelColor, p(0.34f, 0.45f), sz(0.14f, 0.24f))
            drawRect(panelColor, p(0.52f, 0.45f), sz(0.14f, 0.24f))
            // Bottom short panels
            drawRect(panelColor, p(0.34f, 0.73f), sz(0.14f, 0.12f))
            drawRect(panelColor, p(0.52f, 0.73f), sz(0.14f, 0.12f))
            // Left pointed iron strap hinges & right metallic lever handle
            drawRect(Color(0xFF343739), p(0.28f, 0.35f), sz(0.12f, 0.045f))
            drawRect(Color(0xFF343739), p(0.28f, 0.75f), sz(0.12f, 0.045f))
            drawRect(Color(0xFF3F4245), p(0.63f, 0.54f), sz(0.045f, 0.10f))
            drawLine(Color(0xFF9EA4A8), p(0.57f, 0.58f), p(0.66f, 0.58f), strokeWidth = sw * 0.9f, cap = StrokeCap.Round)
            drawRect(outline, p(0.10f, 0.10f), sz(0.80f, 0.80f), style = Stroke(sw))
            drawRect(outline, p(0.30f, 0.27f), sz(0.40f, 0.63f), style = Stroke(sw * 0.75f))
        }

        ItemType.BARRICADE_HIGH -> {
            // Diagonal rear cross plank
            drawLine(Color(0xFF5D3E25), p(0.22f, 0.78f), p(0.78f, 0.20f), strokeWidth = s * 0.09f)
            // Floor skids & vertical timber posts
            drawRect(Color(0xFF734E2E), p(0.16f, 0.82f), sz(0.18f, 0.08f))
            drawRect(Color(0xFF734E2E), p(0.66f, 0.82f), sz(0.18f, 0.08f))
            drawRect(Color(0xFF785233), p(0.21f, 0.14f), sz(0.09f, 0.72f))
            drawRect(Color(0xFF785233), p(0.70f, 0.14f), sz(0.09f, 0.72f))
            // 4 rustic horizontal planks (slight staggered widths)
            val ys = floatArrayOf(0.18f, 0.36f, 0.54f, 0.72f)
            val xs = floatArrayOf(0.10f, 0.13f, 0.09f, 0.12f)
            val ws = floatArrayOf(0.78f, 0.77f, 0.80f, 0.77f)
            for (i in 0..3) {
                val c = if (i % 2 == 0) Color(0xFF8C623D) else Color(0xFF734E2E)
                drawRect(c, p(xs[i], ys[i]), sz(ws[i], 0.115f))
                drawRect(outline, p(xs[i], ys[i]), sz(ws[i], 0.115f), style = Stroke(sw * 0.75f))
                drawCircle(Color(0xFF343739), s * 0.022f, p(0.255f, ys[i] + 0.058f))
                drawCircle(Color(0xFF343739), s * 0.022f, p(0.745f, ys[i] + 0.058f))
            }
            // Tilted rusted scrap metal plate across 2nd plank from top
            rotate(-4f, p(0.50f, 0.415f)) {
                drawRect(Color(0xFF666B6E), p(0.24f, 0.355f), sz(0.52f, 0.105f))
                drawRect(Color(0xFF8A4E32), p(0.30f, 0.365f), sz(0.12f, 0.06f))
                drawRect(Color(0xFF8A4E32), p(0.58f, 0.385f), sz(0.13f, 0.05f))
                drawRect(outline, p(0.24f, 0.355f), sz(0.52f, 0.105f), style = Stroke(sw * 0.75f))
            }
            // Matte grey duct tape wrap on left post
            drawRect(Color(0xFF7E8387), p(0.19f, 0.28f), sz(0.13f, 0.09f))
            drawRect(outline, p(0.19f, 0.28f), sz(0.13f, 0.09f), style = Stroke(sw * 0.6f))
        }

        ItemType.BASE_CRATE -> {
            // Fixed sealed overhanging lid (3/4 top face)
            val lidTop = Path().apply {
                moveTo(ox + 0.12f * s, oy + 0.28f * s)
                lineTo(ox + 0.25f * s, oy + 0.14f * s)
                lineTo(ox + 0.88f * s, oy + 0.14f * s)
                lineTo(ox + 0.75f * s, oy + 0.28f * s)
                close()
            }
            drawPath(lidTop, Color(0xFF6E4B2E))
            val lidInset = Path().apply {
                moveTo(ox + 0.20f * s, oy + 0.25f * s)
                lineTo(ox + 0.28f * s, oy + 0.17f * s)
                lineTo(ox + 0.80f * s, oy + 0.17f * s)
                lineTo(ox + 0.72f * s, oy + 0.25f * s)
                close()
            }
            drawPath(lidInset, Color(0xFF8C623D))
            // Right 3D side face + iron handle
            val sideFace = Path().apply {
                moveTo(ox + 0.75f * s, oy + 0.28f * s)
                lineTo(ox + 0.88f * s, oy + 0.14f * s)
                lineTo(ox + 0.88f * s, oy + 0.72f * s)
                lineTo(ox + 0.75f * s, oy + 0.86f * s)
                close()
            }
            drawPath(sideFace, Color(0xFF5A3E27))
            drawRect(Color(0xFF343739), p(0.79f, 0.45f), sz(0.06f, 0.14f))
            // Front crate body + corner stiles + plank lines
            drawRect(Color(0xFF8C623D), p(0.12f, 0.28f), sz(0.63f, 0.58f))
            drawRect(Color(0xFF6E4B2E), p(0.12f, 0.28f), sz(0.63f, 0.08f))
            drawRect(Color(0xFF734E2E), p(0.12f, 0.28f), sz(0.08f, 0.58f))
            drawRect(Color(0xFF734E2E), p(0.67f, 0.28f), sz(0.08f, 0.58f))
            drawRect(Color(0xFF6E4C2F), p(0.12f, 0.78f), sz(0.63f, 0.08f))
            drawLine(Color(0xFF5A3E27), p(0.20f, 0.47f), p(0.67f, 0.47f), strokeWidth = sw * 0.7f)
            drawLine(Color(0xFF5A3E27), p(0.20f, 0.64f), p(0.67f, 0.64f), strokeWidth = sw * 0.7f)
            // Riveted iron corner brackets
            drawRect(Color(0xFF3D4043), p(0.11f, 0.27f), sz(0.11f, 0.10f))
            drawRect(Color(0xFF3D4043), p(0.65f, 0.27f), sz(0.11f, 0.10f))
            drawRect(Color(0xFF3D4043), p(0.11f, 0.77f), sz(0.11f, 0.10f))
            drawRect(Color(0xFF3D4043), p(0.65f, 0.77f), sz(0.11f, 0.10f))
            // Two front vertical latch clasps
            drawRect(Color(0xFF3F4245), p(0.28f, 0.27f), sz(0.07f, 0.15f))
            drawRect(Color(0xFF3F4245), p(0.52f, 0.27f), sz(0.07f, 0.15f))
            drawRect(Color(0xFF787D80), p(0.295f, 0.31f), sz(0.04f, 0.07f))
            drawRect(Color(0xFF787D80), p(0.535f, 0.31f), sz(0.04f, 0.07f))
            // Blank rectangular kraft label plate
            drawRect(Color(0xFFCBBFA2), p(0.30f, 0.52f), sz(0.27f, 0.14f))
            drawRect(outline, p(0.30f, 0.52f), sz(0.27f, 0.14f), style = Stroke(sw * 0.6f))
            drawPath(lidTop, outline, style = Stroke(sw, join = StrokeJoin.Round))
            drawPath(sideFace, outline, style = Stroke(sw, join = StrokeJoin.Round))
            drawRect(outline, p(0.12f, 0.28f), sz(0.63f, 0.58f), style = Stroke(sw))
        }

        ItemType.REFUGE_COT -> {
            // 3 pairs of X-folding charcoal steel legs
            val legXs = floatArrayOf(0.22f, 0.50f, 0.78f)
            for (lx in legXs) {
                drawLine(Color(0xFF3B3F42), p(lx - 0.10f, 0.50f), p(lx + 0.10f, 0.84f), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
                drawLine(Color(0xFF3B3F42), p(lx + 0.10f, 0.50f), p(lx - 0.10f, 0.84f), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
                drawCircle(Color(0xFF787D80), s * 0.025f, p(lx, 0.67f))
                drawRect(Color(0xFF343739), p(lx - 0.12f, 0.81f), sz(0.06f, 0.05f))
                drawRect(Color(0xFF343739), p(lx + 0.06f, 0.81f), sz(0.06f, 0.05f))
            }
            // Side steel frame rail
            drawRect(Color(0xFF3B3F42), p(0.08f, 0.45f), sz(0.84f, 0.07f))
            // Taut olive-sand canvas mattress
            val mat = Path().apply {
                moveTo(ox + 0.08f * s, oy + 0.45f * s)
                lineTo(ox + 0.18f * s, oy + 0.30f * s)
                lineTo(ox + 0.90f * s, oy + 0.30f * s)
                lineTo(ox + 0.92f * s, oy + 0.45f * s)
                close()
            }
            drawPath(mat, Color(0xFF7E7458))
            drawLine(Color(0xFF968B6C), p(0.20f, 0.34f), p(0.86f, 0.34f), strokeWidth = s * 0.045f)
            drawPath(mat, outline, style = Stroke(sw, join = StrokeJoin.Round))
            // Angular cream pillow at head (left)
            val pillow = Path().apply {
                moveTo(ox + 0.14f * s, oy + 0.36f * s)
                lineTo(ox + 0.22f * s, oy + 0.22f * s)
                lineTo(ox + 0.40f * s, oy + 0.24f * s)
                lineTo(ox + 0.36f * s, oy + 0.38f * s)
                close()
            }
            drawPath(pillow, Color(0xFFD4CEC0))
            drawPath(pillow, outline, style = Stroke(sw * 0.85f, join = StrokeJoin.Round))
            // Folded beige-khaki blanket draped over right side
            val blanket = Path().apply {
                moveTo(ox + 0.56f * s, oy + 0.28f * s)
                lineTo(ox + 0.80f * s, oy + 0.28f * s)
                lineTo(ox + 0.82f * s, oy + 0.62f * s)
                lineTo(ox + 0.58f * s, oy + 0.62f * s)
                close()
            }
            drawPath(blanket, Color(0xFFB5A88C))
            drawLine(Color(0xFF94876E), p(0.57f, 0.45f), p(0.81f, 0.45f), strokeWidth = sw * 0.8f)
            drawPath(blanket, outline, style = Stroke(sw * 0.85f, join = StrokeJoin.Round))
        }

        ItemType.STABLE_LAMP -> {
            // Wooden tripod legs + rubber feet + steel cross-brace
            drawLine(Color(0xFF734E2E), p(0.50f, 0.52f), p(0.24f, 0.88f), strokeWidth = s * 0.065f, cap = StrokeCap.Round)
            drawLine(Color(0xFF734E2E), p(0.50f, 0.52f), p(0.76f, 0.88f), strokeWidth = s * 0.065f, cap = StrokeCap.Round)
            drawLine(Color(0xFF5A3E27), p(0.50f, 0.52f), p(0.50f, 0.84f), strokeWidth = s * 0.055f, cap = StrokeCap.Round)
            drawRect(Color(0xFF343739), p(0.20f, 0.85f), sz(0.08f, 0.06f))
            drawRect(Color(0xFF343739), p(0.72f, 0.85f), sz(0.08f, 0.06f))
            drawLine(Color(0xFF3D4043), p(0.32f, 0.76f), p(0.68f, 0.76f), strokeWidth = s * 0.035f)
            // Small reused OLD_CELL resting on tray + green LED
            drawRect(Color(0xFFB58A32), p(0.41f, 0.62f), sz(0.18f, 0.16f))
            drawRect(Color(0xFF824B30), p(0.41f, 0.70f), sz(0.18f, 0.05f))
            drawCircle(Color(0xFF34D399), s * 0.03f, p(0.55f, 0.64f))
            // Mast + grey duct tape wraps + red/yellow coiled wires
            drawLine(Color(0xFF9E4A3E), p(0.44f, 0.62f), p(0.42f, 0.34f), strokeWidth = s * 0.03f)
            drawLine(Color(0xFFB59B4C), p(0.56f, 0.62f), p(0.58f, 0.34f), strokeWidth = s * 0.03f)
            drawRect(Color(0xFF734E2E), p(0.46f, 0.32f), sz(0.08f, 0.24f))
            drawRect(Color(0xFF7E8387), p(0.45f, 0.38f), sz(0.10f, 0.055f))
            drawRect(Color(0xFF3D4043), p(0.43f, 0.50f), sz(0.14f, 0.06f))
            // U-fork yoke
            drawRect(Color(0xFF3D4043), p(0.32f, 0.31f), sz(0.36f, 0.04f))
            drawRect(Color(0xFF3D4043), p(0.32f, 0.20f), sz(0.04f, 0.14f))
            drawRect(Color(0xFF3D4043), p(0.64f, 0.20f), sz(0.04f, 0.14f))
            // Warm glowing amber diffuser bulb + wire cage
            drawRoundRect(if (hi) Color(0xFFFFEEAC) else Color(0xFFF5C76B), p(0.37f, 0.16f), sz(0.26f, 0.18f), CornerRadius(s * 0.04f))
            drawLine(Color(0xFF343739), p(0.50f, 0.16f), p(0.50f, 0.34f), strokeWidth = sw * 0.7f)
            drawLine(Color(0xFF343739), p(0.36f, 0.25f), p(0.64f, 0.25f), strokeWidth = sw * 0.7f)
            // Dark octagonal reflector hood
            val hood = Path().apply {
                moveTo(ox + 0.26f * s, oy + 0.18f * s)
                lineTo(ox + 0.39f * s, oy + 0.08f * s)
                lineTo(ox + 0.61f * s, oy + 0.08f * s)
                lineTo(ox + 0.74f * s, oy + 0.18f * s)
                close()
            }
            drawPath(hood, Color(0xFF3B3F42))
            drawPath(hood, outline, style = Stroke(sw, join = StrokeJoin.Round))
            drawRoundRect(outline, p(0.37f, 0.16f), sz(0.26f, 0.18f), CornerRadius(s * 0.04f), style = Stroke(sw * 0.75f))
        }

        ItemType.CRT_DESK -> {
            // Wooden chair tucked under center of desk
            drawRect(Color(0xFF5D3E25), p(0.34f, 0.54f), sz(0.24f, 0.12f))
            drawRect(Color(0xFF5D3E25), p(0.36f, 0.66f), sz(0.05f, 0.22f))
            drawRect(Color(0xFF5D3E25), p(0.51f, 0.66f), sz(0.05f, 0.22f))
            // Desk legs & warm plank tabletop
            drawRect(Color(0xFF734E2E), p(0.11f, 0.55f), sz(0.08f, 0.34f))
            drawRect(Color(0xFF734E2E), p(0.81f, 0.55f), sz(0.08f, 0.34f))
            drawRect(Color(0xFF7E5836), p(0.06f, 0.48f), sz(0.88f, 0.09f))
            drawRect(outline, p(0.06f, 0.48f), sz(0.88f, 0.09f), style = Stroke(sw))
            // Articulated amber desk lamp (right)
            drawRect(Color(0xFFCFA034), p(0.73f, 0.44f), sz(0.14f, 0.045f))
            drawLine(Color(0xFF3D4043), p(0.80f, 0.44f), p(0.86f, 0.28f), strokeWidth = s * 0.03f, cap = StrokeCap.Round)
            drawLine(Color(0xFF3D4043), p(0.86f, 0.28f), p(0.76f, 0.20f), strokeWidth = s * 0.03f, cap = StrokeCap.Round)
            val shade = Path().apply {
                moveTo(ox + 0.70f * s, oy + 0.18f * s)
                lineTo(ox + 0.80f * s, oy + 0.18f * s)
                lineTo(ox + 0.84f * s, oy + 0.29f * s)
                lineTo(ox + 0.66f * s, oy + 0.29f * s)
                close()
            }
            drawPath(shade, Color(0xFFCFA034))
            drawCircle(if (hi) Color(0xFFFFF4C2) else Color(0xFFF5C76B), s * 0.04f, p(0.75f, 0.30f))
            drawPath(shade, outline, style = Stroke(sw * 0.7f, join = StrokeJoin.Round))
            // Beige horizontal desktop PC box + floppy + green LED
            drawRect(Color(0xFFC4BFA8), p(0.20f, 0.38f), sz(0.42f, 0.10f))
            drawLine(Color(0xFF47453F), p(0.44f, 0.43f), p(0.56f, 0.43f), strokeWidth = sw * 0.8f)
            drawCircle(Color(0xFF34D399), s * 0.018f, p(0.58f, 0.46f))
            drawRect(outline, p(0.20f, 0.38f), sz(0.42f, 0.10f), style = Stroke(sw * 0.75f))
            // Deep beige CRT monitor + dark screen + mint bars + amber radar ring
            drawRoundRect(Color(0xFFC4BFA8), p(0.22f, 0.12f), sz(0.38f, 0.28f), CornerRadius(s * 0.03f))
            drawRect(Color(0xFF0B1A15), p(0.26f, 0.16f), sz(0.30f, 0.20f))
            drawLine(Color(0xFF34D399), p(0.29f, 0.21f), p(0.38f, 0.21f), strokeWidth = sw * 0.75f)
            drawLine(Color(0xFF34D399), p(0.29f, 0.26f), p(0.36f, 0.26f), strokeWidth = sw * 0.75f)
            drawLine(Color(0xFF34D399), p(0.29f, 0.31f), p(0.39f, 0.31f), strokeWidth = sw * 0.75f)
            drawCircle(Color(0xFFE5B84B), s * 0.065f, p(0.475f, 0.26f), style = Stroke(sw * 0.65f))
            drawCircle(Color(0xFFE5B84B), s * 0.028f, p(0.475f, 0.26f), style = Stroke(sw * 0.5f))
            drawRoundRect(outline, p(0.22f, 0.12f), sz(0.38f, 0.28f), CornerRadius(s * 0.03f), style = Stroke(sw * 0.85f))
            // Keyboard strip
            drawRect(Color(0xFFC4BFA8), p(0.20f, 0.45f), sz(0.40f, 0.04f))
            drawLine(Color(0xFF47453F), p(0.23f, 0.47f), p(0.57f, 0.47f), strokeWidth = sw * 0.7f)
        }

        ItemType.CRAFTING_TABLE -> {
            // Charcoal perforated pegboard panel
            drawRect(Color(0xFF3B3F42), p(0.14f, 0.16f), sz(0.72f, 0.38f))
            drawRect(Color(0xFF282B2E), p(0.18f, 0.20f), sz(0.64f, 0.30f))
            // Mini hanging tools (hammer, saw, red pliers)
            drawLine(Color(0xFF8C623D), p(0.28f, 0.26f), p(0.28f, 0.44f), strokeWidth = s * 0.032f)
            drawRect(Color(0xFF666B6E), p(0.23f, 0.24f), sz(0.10f, 0.045f))
            drawRect(Color(0xFF8C623D), p(0.40f, 0.24f), sz(0.06f, 0.07f))
            drawRect(Color(0xFF787D80), p(0.41f, 0.31f), sz(0.045f, 0.14f))
            drawLine(Color(0xFFA44432), p(0.58f, 0.34f), p(0.56f, 0.45f), strokeWidth = s * 0.03f)
            drawLine(Color(0xFFA44432), p(0.61f, 0.34f), p(0.63f, 0.45f), strokeWidth = s * 0.03f)
            drawRect(Color(0xFF666B6E), p(0.57f, 0.26f), sz(0.055f, 0.08f))
            drawRect(outline, p(0.14f, 0.16f), sz(0.72f, 0.38f), style = Stroke(sw * 0.85f))
            // Amber clamp lamp top-right of pegboard
            drawLine(Color(0xFF3D4043), p(0.74f, 0.16f), p(0.69f, 0.08f), strokeWidth = s * 0.03f)
            val clampShade = Path().apply {
                moveTo(ox + 0.62f * s, oy + 0.08f * s)
                lineTo(ox + 0.72f * s, oy + 0.08f * s)
                lineTo(ox + 0.77f * s, oy + 0.18f * s)
                lineTo(ox + 0.58f * s, oy + 0.18f * s)
                close()
            }
            drawPath(clampShade, Color(0xFFCFA034))
            drawCircle(if (hi) Color(0xFFFFF4C2) else Color(0xFFF5C76B), s * 0.038f, p(0.675f, 0.19f))
            drawPath(clampShade, outline, style = Stroke(sw * 0.7f, join = StrokeJoin.Round))
            // Bench legs & lower shelf with stacked wood planks + scrap metal
            drawRect(Color(0xFF734E2E), p(0.11f, 0.58f), sz(0.09f, 0.32f))
            drawRect(Color(0xFF734E2E), p(0.80f, 0.58f), sz(0.09f, 0.32f))
            drawRect(Color(0xFF734E2E), p(0.16f, 0.74f), sz(0.68f, 0.06f))
            drawRect(Color(0xFF8C623D), p(0.22f, 0.67f), sz(0.28f, 0.07f))
            drawRect(Color(0xFF666B6E), p(0.56f, 0.69f), sz(0.20f, 0.05f))
            // Heavy tabletop + steel corner brackets
            drawRect(Color(0xFF8C623D), p(0.07f, 0.51f), sz(0.86f, 0.09f))
            drawRect(Color(0xFF3F4245), p(0.06f, 0.505f), sz(0.09f, 0.10f))
            drawRect(Color(0xFF3F4245), p(0.85f, 0.505f), sz(0.09f, 0.10f))
            // Bench vise (front-left), grey duct tape, tiny red crowbar
            drawRect(Color(0xFF3F4245), p(0.15f, 0.44f), sz(0.12f, 0.10f))
            drawRect(Color(0xFF666B6E), p(0.17f, 0.41f), sz(0.08f, 0.045f))
            drawRect(Color(0xFF7E8387), p(0.32f, 0.46f), sz(0.10f, 0.055f))
            drawLine(Color(0xFF8F3426), p(0.54f, 0.485f), p(0.72f, 0.485f), strokeWidth = s * 0.035f, cap = StrokeCap.Round)
            drawRect(outline, p(0.07f, 0.51f), sz(0.86f, 0.09f), style = Stroke(sw))
        }

        ItemType.TAPE_BEACON -> {
            // Compact steel tripod legs + bolted feet + cross strut
            drawLine(Color(0xFF3B3F42), p(0.50f, 0.56f), p(0.24f, 0.89f), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
            drawLine(Color(0xFF3B3F42), p(0.50f, 0.56f), p(0.76f, 0.89f), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
            drawLine(Color(0xFF3B3F42), p(0.50f, 0.34f), p(0.50f, 0.86f), strokeWidth = s * 0.045f)
            drawLine(Color(0xFF3D4043), p(0.34f, 0.77f), p(0.66f, 0.77f), strokeWidth = s * 0.03f)
            drawRect(Color(0xFF343739), p(0.20f, 0.86f), sz(0.08f, 0.05f))
            drawRect(Color(0xFF343739), p(0.72f, 0.86f), sz(0.08f, 0.05f))
            // Thin transmitter antenna rear-right + colored wires
            drawLine(Color(0xFF3B3F42), p(0.72f, 0.14f), p(0.72f, 0.44f), strokeWidth = s * 0.03f, cap = StrokeCap.Round)
            drawLine(Color(0xFF9E4A3E), p(0.45f, 0.42f), p(0.62f, 0.34f), strokeWidth = s * 0.025f)
            drawLine(Color(0xFFB59B4C), p(0.56f, 0.42f), p(0.68f, 0.36f), strokeWidth = s * 0.025f)
            // L-shelf metal ledge
            drawRect(Color(0xFF666B6E), p(0.22f, 0.62f), sz(0.56f, 0.05f))
            // Upright VHS cassette strapped with 2 duct tape strips + blank retro label
            drawRoundRect(Color(0xFF282A2C), p(0.25f, 0.42f), sz(0.50f, 0.22f), CornerRadius(s * 0.03f))
            drawCircle(Color(0xFFD8D4CA), s * 0.045f, p(0.33f, 0.53f))
            drawCircle(Color(0xFFD8D4CA), s * 0.045f, p(0.67f, 0.53f))
            drawRect(Color(0xFFDCD5C4), p(0.40f, 0.45f), sz(0.20f, 0.16f))
            drawRect(Color(0xFFB83A2A), p(0.40f, 0.55f), sz(0.20f, 0.025f))
            drawRect(Color(0xFF3A5C88), p(0.40f, 0.58f), sz(0.20f, 0.025f))
            drawRect(Color(0xFF7E8387), p(0.36f, 0.40f), sz(0.055f, 0.26f))
            drawRect(Color(0xFF7E8387), p(0.585f, 0.40f), sz(0.055f, 0.26f))
            drawRoundRect(outline, p(0.25f, 0.42f), sz(0.50f, 0.22f), CornerRadius(s * 0.03f), style = Stroke(sw * 0.8f))
            // Safety red collar + glowing orange-red beacon dome + dark cage
            drawRect(Color(0xFFAD442E), p(0.36f, 0.30f), sz(0.28f, 0.09f))
            drawRoundRect(if (hi) Color(0xFFFF8E64) else Color(0xFFF25C36), p(0.39f, 0.12f), sz(0.22f, 0.20f), CornerRadius(s * 0.09f))
            drawLine(Color(0xFF343739), p(0.50f, 0.11f), p(0.50f, 0.30f), strokeWidth = sw * 0.65f)
            drawRect(Color(0xFF343739), p(0.38f, 0.10f), sz(0.24f, 0.04f))
            drawRoundRect(outline, p(0.39f, 0.12f), sz(0.22f, 0.20f), CornerRadius(s * 0.09f), style = Stroke(sw * 0.8f))
        }

        else -> Unit
    }
}
