package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

enum class ContainerTexId {
    SUPPLIES_STENCIL,
    CAUTION_STRIPES,
    CARDBOARD_FRONT,
    PERFORATED_POST,
    CONTACT_SHADOW
}

/**
 * Startup-only procedural micro-textures (64-128 px) for the 13 redesigned loot containers.
 * Strictly zero text artifacts or sheet headers; clean stencil, hazard stripes, shipping icons,
 * and perforated metal angle post pattern.
 */
object ContainerTextures {

    fun generate(id: ContainerTexId): Bitmap = when (id) {
        ContainerTexId.SUPPLIES_STENCIL -> buildSuppliesStencil()
        ContainerTexId.CAUTION_STRIPES -> buildCautionStripes()
        ContainerTexId.CARDBOARD_FRONT -> buildCardboardFront()
        ContainerTexId.PERFORATED_POST -> buildPerforatedPost()
        ContainerTexId.CONTACT_SHADOW -> buildContactShadow()
    }

    private fun buildSuppliesStencil(): Bitmap {
        val w = 128
        val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(78, 86, 59)) // #4E563B olive base

        val wear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(42, 42, 46, 32)
        }
        c.drawRect(0f, 0f, w.toFloat(), 6f, wear)
        c.drawRect(0f, h - 7f, w.toFloat(), h.toFloat(), wear)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(90, 214, 212, 198)
        }
        c.drawRect(4f, 6f, w - 4f, h - 6f, border)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 218, 206)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 23f
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.08f
        }
        val fm = textPaint.fontMetrics
        val baseline = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
        c.drawText("SUPPLIES", w * 0.5f, baseline, textPaint)

        // Subtle stencil bridge cuts so lettering reads authentically military
        val cut = Paint().apply { color = Color.rgb(78, 86, 59) }
        c.drawRect(0f, h * 0.5f - 0.8f, w.toFloat(), h * 0.5f + 0.8f, cut)
        return bmp
    }

    private fun buildCautionStripes(): Bitmap {
        val w = 128
        val h = 32
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(214, 168, 42)) // matte safety yellow

        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(34, 37, 40)
            style = Paint.Style.FILL
        }
        val p = Path()
        var x = -32f
        while (x < w + 32f) {
            p.reset()
            p.moveTo(x, h.toFloat())
            p.lineTo(x + 14f, h.toFloat())
            p.lineTo(x + 30f, 0f)
            p.lineTo(x + 16f, 0f)
            p.close()
            c.drawPath(p, dark)
            x += 28f
        }
        // Thin dark wear edge border
        val edge = Paint().apply { color = Color.argb(120, 20, 24, 28) }
        c.drawRect(0f, 0f, w.toFloat(), 2.5f, edge)
        c.drawRect(0f, h - 2.5f, w.toFloat(), h.toFloat(), edge)
        return bmp
    }

    private fun buildCardboardFront(): Bitmap {
        val w = 128
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(166, 137, 98)) // #A68962 kraft brown

        // Subtle horizontal corrugation / wear streaks
        val stripe = Paint().apply { color = Color.argb(18, 88, 66, 40) }
        var y = 6
        while (y < h) {
            c.drawRect(0f, y.toFloat(), w.toFloat(), (y + 2).toFloat(), stripe)
            y += 9
        }
        // Damp darker corner blotch near bottom
        val smudge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 82, 60, 36) }
        c.drawRect(0f, h - 18f, w.toFloat(), h.toFloat(), smudge)

        // Beige packing tape strip descending at top-center
        val tape = Paint().apply { color = Color.rgb(199, 176, 138) } // #C7B08A
        c.drawRect(52f, 0f, 76f, 26f, tape)
        val tapeBorder = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(110, 128, 102, 70)
        }
        c.drawRect(52f, -1f, 76f, 26f, tapeBorder)

        // Shipping pictograms in bottom-right corner: Twin "This Side Up" arrows + Umbrella
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(54, 42, 30)
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
        }
        val fillInk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(54, 42, 30)
            style = Paint.Style.FILL
        }

        // Box 1: Up Arrows (x=76..97, y=94..116)
        c.drawRect(76f, 94f, 97f, 116f, ink)
        c.drawLine(82f, 112f, 82f, 100f, ink)
        c.drawLine(91f, 112f, 91f, 100f, ink)
        val arrow = Path()
        for (ax in floatArrayOf(82f, 91f)) {
            arrow.reset()
            arrow.moveTo(ax, 97f)
            arrow.lineTo(ax - 3.6f, 103f)
            arrow.lineTo(ax + 3.6f, 103f)
            arrow.close()
            c.drawPath(arrow, fillInk)
        }
        c.drawLine(79f, 113f, 94f, 113f, ink)

        // Box 2: Keep Dry Umbrella (x=100..121, y=94..116)
        c.drawRect(100f, 94f, 121f, 116f, ink)
        c.drawArc(RectF(103f, 98f, 118f, 111f), 180f, 180f, true, fillInk)
        c.drawLine(110.5f, 104f, 110.5f, 112f, ink)
        c.drawArc(RectF(108f, 110f, 111f, 114f), 0f, 180f, false, ink)

        return bmp
    }

    private fun buildPerforatedPost(): Bitmap {
        val w = 64
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(96, 102, 105)) // #606669 steel angle post

        // Subtle vertical edge crease
        val edge = Paint().apply { color = Color.rgb(72, 76, 80) }
        c.drawRect(0f, 0f, 4f, h.toFloat(), edge)
        c.drawRect(w - 4f, 0f, w.toFloat(), h.toFloat(), edge)

        // Neat punched slot rows
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 30, 32) }
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(122, 128, 132) }
        var y = 10
        while (y < h - 6) {
            for (x in intArrayOf(18, 40)) {
                c.drawRect(x.toFloat() - 1f, y.toFloat() - 1f, (x + 7).toFloat(), (y + 10).toFloat(), rim)
                c.drawRoundRect(RectF(x.toFloat(), y.toFloat(), (x + 6).toFloat(), (y + 9).toFloat()), 2f, 2f, hole)
            }
            y += 20
        }
        return bmp
    }

    private fun buildContactShadow(): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                size * 0.5f, size * 0.5f, size * 0.5f,
                intArrayOf(
                    Color.argb(138, 8, 8, 8),
                    Color.argb(86, 8, 8, 8),
                    Color.argb(0, 8, 8, 8)
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return bmp
    }
}
