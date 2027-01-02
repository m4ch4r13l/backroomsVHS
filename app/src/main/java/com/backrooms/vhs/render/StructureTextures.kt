package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

enum class StructureTexId {
    WALLPAPER_MUSTARD,
    CRT_SCREEN,
    PEGBOARD,
    CELL_STRIPE,
    BEACON_VHS_LABEL,
    CONTACT_SHADOW
}

/**
 * Startup-only tiny procedural micro-textures (64-256 px) for the 9 redesigned buildable structures.
 * Zero text artifacts or illegible lettering copied from reference sheets.
 */
object StructureTextures {

    fun createBitmap(id: StructureTexId): Bitmap = when (id) {
        StructureTexId.WALLPAPER_MUSTARD -> createWallpaperMustard()
        StructureTexId.CRT_SCREEN -> createCrtScreen()
        StructureTexId.PEGBOARD -> createPegboard()
        StructureTexId.CELL_STRIPE -> createCellStripe()
        StructureTexId.BEACON_VHS_LABEL -> createBeaconVhsLabel()
        StructureTexId.CONTACT_SHADOW -> createContactShadow()
    }

    /** Aged mustard wallpaper (#B5A45B-#9B8B46) with soft vertical stripes, subtle diamonds, and damp base. */
    private fun createWallpaperMustard(): Bitmap {
        val w = 256
        val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.color = 0xFFB5A45B.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

        // Vertical alternating muted stripes
        val stripeW = 16f
        for (i in 0 until (w / stripeW).toInt()) {
            if (i % 2 == 1) {
                p.color = 0xFF9B8B46.toInt()
                p.alpha = 115
                c.drawRect(i * stripeW, 0f, (i + 1) * stripeW, h.toFloat(), p)
            }
        }
        p.alpha = 255

        // Subtle diamond damask motif centered on light stripes
        val dPath = Path()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.0f
        p.color = 0xFF887A3C.toInt()
        p.alpha = 85
        for (row in 0 until 8) {
            val cy = row * 32f + 16f
            for (col in 0 until 8) {
                val cx = col * 32f + 8f + (if (row % 2 == 1) 16f else 0f)
                dPath.reset()
                dPath.moveTo(cx, cy - 8f)
                dPath.lineTo(cx + 6f, cy)
                dPath.lineTo(cx, cy + 8f)
                dPath.lineTo(cx - 6f, cy)
                dPath.close()
                c.drawPath(dPath, p)
            }
        }
        p.style = Paint.Style.FILL
        p.alpha = 255

        // Damp humidity darkening toward the lower edge
        p.shader = LinearGradient(
            0f, h * 0.62f, 0f, h.toFloat(),
            intArrayOf(0x00544522, 0x4846381A, 0x99352912.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        return bmp
    }

    /** Crisp retro CRT screen: #0B1A15 bg, mint geometric bars (left) + amber circular radar (right). */
    private fun createCrtScreen(): Bitmap {
        val w = 256
        val h = 192
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.color = 0xFF0B1A15.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

        // Subtle CRT phosphor border frame
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF1F4E3C.toInt()
        c.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 10f, 10f, p)

        // Horizontal faint scanlines
        p.strokeWidth = 1f
        p.color = 0x16000000
        var sy = 12f
        while (sy < h - 10f) {
            c.drawLine(10f, sy, w - 10f, sy, p)
            sy += 4f
        }

        // Left side: crisp mint horizontal geometric telemetry bars
        p.style = Paint.Style.FILL
        val barWidths = floatArrayOf(78f, 64f, 84f, 52f, 70f, 44f, 62f)
        for (i in barWidths.indices) {
            val by = 32f + i * 19f
            p.color = 0xFF1A4032.toInt()
            c.drawRoundRect(RectF(22f, by, 108f, by + 10f), 2f, 2f, p)
            p.color = if (i == 2 || i == 4) 0xFF6EE7B7.toInt() else 0xFF34D399.toInt()
            c.drawRoundRect(RectF(22f, by, 22f + barWidths[i], by + 10f), 2f, 2f, p)
        }
        // Bottom thin status strip
        p.color = 0xFF34D399.toInt()
        c.drawRect(22f, 168f, 234f, 173f, p)

        // Right side: amber circular radar with concentric rings & crosshairs
        val rcx = 178f
        val rcy = 92f
        val maxR = 54f
        p.color = 0xFF192412.toInt()
        c.drawCircle(rcx, rcy, maxR, p)

        p.style = Paint.Style.STROKE
        p.color = 0xFFE5B84B.toInt()
        p.strokeWidth = 2.0f
        p.alpha = 230
        c.drawCircle(rcx, rcy, maxR, p)
        p.strokeWidth = 1.3f
        p.alpha = 165
        c.drawCircle(rcx, rcy, maxR * 0.68f, p)
        c.drawCircle(rcx, rcy, maxR * 0.36f, p)

        // Crosshair axes + 45° spokes
        c.drawLine(rcx - maxR, rcy, rcx + maxR, rcy, p)
        c.drawLine(rcx, rcy - maxR, rcx, rcy + maxR, p)
        val diag = maxR * 0.707f
        p.alpha = 95
        c.drawLine(rcx - diag, rcy - diag, rcx + diag, rcy + diag, p)
        c.drawLine(rcx - diag, rcy + diag, rcx + diag, rcy - diag, p)

        // Radar sweep wedge & blip dots
        p.style = Paint.Style.FILL
        p.alpha = 55
        val sweep = Path()
        sweep.moveTo(rcx, rcy)
        sweep.lineTo(rcx + cos(-0.75).toFloat() * maxR, rcy + sin(-0.75).toFloat() * maxR)
        sweep.lineTo(rcx + cos(-0.25).toFloat() * maxR, rcy + sin(-0.25).toFloat() * maxR)
        sweep.close()
        c.drawPath(sweep, p)
        p.alpha = 255
        p.color = 0xFFFDE68A.toInt()
        c.drawCircle(rcx + 22f, rcy - 18f, 3.2f, p)
        c.drawCircle(rcx - 16f, rcy + 24f, 2.5f, p)
        c.drawCircle(rcx, rcy, 3.0f, p)

        return bmp
    }

    /** Dark steel pegboard (#4B4E52) with clean grid of holes (#2E3134). */
    private fun createPegboard(): Bitmap {
        val w = 128
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF4B4E52.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)

        val step = 16f
        for (ry in 0 until 8) {
            for (cx in 0 until 8) {
                val px = cx * step + 8f
                val py = ry * step + 8f
                p.color = 0xFF2E3134.toInt()
                c.drawCircle(px, py, 2.7f, p)
                p.color = 0x446A6E73
                c.drawCircle(px, py + 0.8f, 2.2f, p)
            }
        }
        return bmp
    }

    /** Industrial battery band (#686E6F steel + #A89444 mustard hazard stripe). */
    private fun createCellStripe(): Bitmap {
        val w = 128
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF686E6F.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.color = 0xFFA89444.toInt()
        c.drawRect(0f, 16f, w.toFloat(), 48f, p)
        p.color = 0xFF4E5254.toInt()
        c.drawRect(0f, 14f, w.toFloat(), 17f, p)
        c.drawRect(0f, 47f, w.toFloat(), 50f, p)
        return bmp
    }

    /** Blank retro VHS label for MAP_BEACON: cream center with clean blue & red stripes (ZERO letters). */
    private fun createBeaconVhsLabel(): Bitmap {
        val w = 128
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFE6DFCA.toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.color = 0xFF3A6690.toInt()
        c.drawRect(0f, 4f, w.toFloat(), 16f, p)
        p.color = 0xFFB54232.toInt()
        c.drawRect(0f, 48f, w.toFloat(), 60f, p)
        p.color = 0xFFB9B096.toInt()
        c.drawRect(10f, 26f, w - 10f, 28f, p)
        c.drawRect(10f, 36f, w - 10f, 38f, p)
        return bmp
    }

    /** Soft grounded contact shadow decal. */
    private fun createContactShadow(): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            s * 0.5f, s * 0.5f, s * 0.48f,
            intArrayOf(0xAA000000.toInt(), 0x55000000, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
        return bmp
    }
}
