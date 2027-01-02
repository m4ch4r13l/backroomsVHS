package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.OfficeDeskPropKind
import com.backrooms.vhs.world.OfficeModuleType
import com.backrooms.vhs.world.OfficePlacement
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * GPU VBO & micro-texture cache for the 10 modular Level 1 office pieces + 4 desk prop sets
 * ported from the Backrooms VHS office prototype.
 *
 * Guarantees:
 * - Zero per-frame allocations (uses pre-allocated scratch matrix).
 * - Single VBO per sub-part uploaded once at startup.
 * - Exact minY == 0.0f grounding on all floor-resting modules.
 */
class OfficeModuleMeshFactory {

    data class CpuOfficeStats(
        val type: OfficeModuleType,
        val triangleCount: Int,
        val minY: Float,
        val maxY: Float,
        val partCount: Int
    )

    private class CpuPart(
        val vertices: FloatArray,
        val vertexCount: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val isCrtScreen: Boolean = false,
        val isLampBulb: Boolean = false
    )

    private class GpuPart(
        val vboId: Int,
        val vertexCount: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val isCrtScreen: Boolean = false,
        val isLampBulb: Boolean = false
    )

    private class VBuf(initialFloats: Int = 1024) {
        var data = FloatArray(initialFloats)
        var size = 0

        private fun ensure(extra: Int) {
            if (size + extra > data.size) {
                var cap = data.size * 2
                while (cap < size + extra) cap *= 2
                data = data.copyOf(cap)
            }
        }

        fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
            ensure(MeshBuilder.FLOATS_PER_VERTEX)
            data[size++] = x; data[size++] = y; data[size++] = z
            data[size++] = nx; data[size++] = ny; data[size++] = nz
            data[size++] = u; data[size++] = v; data[size++] = ao
        }

        fun quad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            vertex(x0, y0, z0, nx, ny, nz, u0, v0, ao0)
            vertex(x1, y1, z1, nx, ny, nz, u1, v1, ao1)
            vertex(x2, y2, z2, nx, ny, nz, u2, v2, ao2)
            vertex(x0, y0, z0, nx, ny, nz, u0, v0, ao0)
            vertex(x2, y2, z2, nx, ny, nz, u2, v2, ao2)
            vertex(x3, y3, z3, nx, ny, nz, u3, v3, ao3)
        }

        fun boxBottom(
            w: Float, h: Float, d: Float,
            cx: Float, yBottom: Float, cz: Float,
            rotYDeg: Float = 0f,
            ao: Float = 0.94f
        ) {
            val hx = w * 0.5f
            val hz = d * 0.5f
            val cy = yBottom + h * 0.5f
            val hy = h * 0.5f
            val rad = Math.toRadians(rotYDeg.toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            fun p(lx: Float, ly: Float, lz: Float) =
                floatArrayOf(cx + lx * c + lz * s, cy + ly, cz - lx * s + lz * c)
            fun n(nx: Float, ny: Float, nz: Float) =
                floatArrayOf(nx * c + nz * s, ny, -nx * s + nz * c)

            val f0 = p(-hx, -hy, hz); val f1 = p(hx, -hy, hz); val f2 = p(hx, hy, hz); val f3 = p(-hx, hy, hz); val fn = n(0f, 0f, 1f)
            quad(f0[0], f0[1], f0[2], 0f, 0f, ao * 0.92f, f1[0], f1[1], f1[2], 1f, 0f, ao * 0.92f, f2[0], f2[1], f2[2], 1f, 1f, ao, f3[0], f3[1], f3[2], 0f, 1f, ao, fn[0], fn[1], fn[2])
            val b0 = p(hx, -hy, -hz); val b1 = p(-hx, -hy, -hz); val b2 = p(-hx, hy, -hz); val b3 = p(hx, hy, -hz); val bn = n(0f, 0f, -1f)
            quad(b0[0], b0[1], b0[2], 0f, 0f, ao * 0.92f, b1[0], b1[1], b1[2], 1f, 0f, ao * 0.92f, b2[0], b2[1], b2[2], 1f, 1f, ao, b3[0], b3[1], b3[2], 0f, 1f, ao, bn[0], bn[1], bn[2])
            val r0 = p(hx, -hy, hz); val r1 = p(hx, -hy, -hz); val r2 = p(hx, hy, -hz); val r3 = p(hx, hy, hz); val rn = n(1f, 0f, 0f)
            quad(r0[0], r0[1], r0[2], 0f, 0f, ao * 0.90f, r1[0], r1[1], r1[2], 1f, 0f, ao * 0.90f, r2[0], r2[1], r2[2], 1f, 1f, ao, r3[0], r3[1], r3[2], 0f, 1f, ao, rn[0], rn[1], rn[2])
            val l0 = p(-hx, -hy, -hz); val l1 = p(-hx, -hy, hz); val l2 = p(-hx, hy, hz); val l3 = p(-hx, hy, -hz); val ln = n(-1f, 0f, 0f)
            quad(l0[0], l0[1], l0[2], 0f, 0f, ao * 0.90f, l1[0], l1[1], l1[2], 1f, 0f, ao * 0.90f, l2[0], l2[1], l2[2], 1f, 1f, ao, l3[0], l3[1], l3[2], 0f, 1f, ao, ln[0], ln[1], ln[2])
            val t0 = p(-hx, hy, hz); val t1 = p(hx, hy, hz); val t2 = p(hx, hy, -hz); val t3 = p(-hx, hy, -hz)
            quad(t0[0], t0[1], t0[2], 0f, 0f, ao, t1[0], t1[1], t1[2], 1f, 0f, ao, t2[0], t2[1], t2[2], 1f, 1f, ao, t3[0], t3[1], t3[2], 0f, 1f, ao, 0f, 1f, 0f)
            val d0 = p(-hx, -hy, -hz); val d1 = p(hx, -hy, -hz); val d2 = p(hx, -hy, hz); val d3 = p(-hx, -hy, hz)
            quad(d0[0], d0[1], d0[2], 0f, 0f, ao * 0.72f, d1[0], d1[1], d1[2], 1f, 0f, ao * 0.72f, d2[0], d2[1], d2[2], 1f, 1f, ao * 0.72f, d3[0], d3[1], d3[2], 0f, 1f, ao * 0.72f, 0f, -1f, 0f)
        }

        fun toPart(rgb: FloatArray, isCrtScreen: Boolean = false, isLampBulb: Boolean = false): CpuPart =
            CpuPart(data.copyOf(size), size / MeshBuilder.FLOATS_PER_VERTEX, rgb[0], rgb[1], rgb[2], isCrtScreen, isLampBulb)
    }

    companion object {
        private const val CELL = 0.70f
        private const val DESK_H = 0.75f
        private const val TOP_T = 0.045f
        private const val DIV_H = 1.30f
        private const val DIV_T = 0.075f
        private const val KICK_H = 0.62f
        private const val MID_RAIL_H = 0.03f
        private const val TOP_RAIL_H = 0.04f

        private fun hex(rgb: Int): FloatArray = floatArrayOf(
            ((rgb shr 16) and 0xFF) / 255f,
            ((rgb shr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f
        )

        private val COL_WOOD = hex(0x825C39)
        private val COL_STEEL = hex(0x5B6058)
        private val COL_STEEL_DARK = hex(0x3D413C)
        private val COL_TRIM = hex(0x313430)
        private val COL_FABRIC = hex(0xC4B89B)
        private val COL_CHAIR_VINYL = hex(0x6B664A)
        private val COL_LABEL = hex(0xCBBFA2)
        private val COL_CRT_BEIGE = hex(0xC4BFA8)
        private val COL_LAMP_AMBER = hex(0xCFA034)
        private val COL_LAMP_GLOW = hex(0xFFE58C)
        private val COL_PAPER = hex(0xD8D2C2)
        private val COL_CARDBOARD = hex(0x9C7F5A)
        private val COL_TAPE = hex(0xCBB78E)
        private val COL_VHS = hex(0x242628)
    }

    private val moduleMeshes = EnumMap<OfficeModuleType, List<GpuPart>>(OfficeModuleType::class.java)
    private var deskLMirroredParts: List<GpuPart> = emptyList()
    private val propMeshes = EnumMap<OfficeDeskPropKind, List<GpuPart>>(OfficeDeskPropKind::class.java)
    private var crtScreenTexId = 0
    private var isUploaded = false
    private val worldMat = FloatArray(16)

    private fun buildPedestalInto(steel: VBuf, steelDark: VBuf, trim: VBuf, label: VBuf, ox: Float, oz: Float) {
        val w = 0.42f; val d = 0.50f; val bodyH = 0.54f; val wheelH = 0.05f
        for ((wx, wz) in listOf(-0.15f to -0.18f, 0.15f to -0.18f, -0.15f to 0.18f, 0.15f to 0.18f)) {
            trim.boxBottom(0.044f, wheelH, 0.044f, ox + wx, 0f, oz + wz)
        }
        steel.boxBottom(w, bodyH, d, ox, wheelH, oz)
        steelDark.boxBottom(w + 0.018f, 0.025f, d + 0.018f, ox, wheelH + bodyH, oz)
        val drawers = listOf(wheelH + 0.37f to 0.13f, wheelH + 0.22f to 0.13f, wheelH + 0.03f to 0.17f)
        drawers.forEachIndexed { idx, (dy, dh) ->
            steelDark.boxBottom(w - 0.05f, dh, 0.018f, ox, dy, oz + d * 0.5f + 0.004f)
            trim.boxBottom(0.14f, 0.018f, 0.026f, ox, dy + dh * 0.55f, oz + d * 0.5f + 0.02f)
            if (idx == 2) label.boxBottom(0.11f, 0.045f, 0.012f, ox, dy + dh * 0.22f, oz + d * 0.5f + 0.014f)
        }
    }

    private fun buildDividerWingInto(
        steel: VBuf,
        steelDark: VBuf,
        fabric: VBuf,
        trim: VBuf,
        ox: Float,
        oz: Float,
        len: Float,
        rotDeg: Float
    ) {
        val postW = 0.055f
        val innerLen = (len - postW).coerceAtLeast(0.1f)
        val cxLocal = innerLen * 0.5f
        val rad = Math.toRadians(rotDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        fun pt(lx: Float, lz: Float) = Pair(ox + lx * c + lz * s, oz - lx * s + lz * c)

        val (cx, cz) = pt(cxLocal, 0f)
        steel.boxBottom(innerLen, KICK_H - 0.04f, DIV_T - 0.015f, cx, 0.04f, cz, rotDeg)
        steelDark.boxBottom(innerLen + 0.02f, 0.04f, DIV_T, cx, 0f, cz, rotDeg)
        steelDark.boxBottom(innerLen + 0.01f, MID_RAIL_H, DIV_T + 0.006f, cx, KICK_H, cz, rotDeg)
        val fabY = KICK_H + MID_RAIL_H
        val fabH = DIV_H - fabY - TOP_RAIL_H
        fabric.boxBottom(innerLen, fabH, DIV_T - 0.022f, cx, fabY, cz, rotDeg)
        steelDark.boxBottom(innerLen + 0.02f, TOP_RAIL_H, DIV_T + 0.008f, cx, DIV_H - TOP_RAIL_H, cz, rotDeg)

        val (px, pz) = pt(len - postW * 0.5f, 0f)
        steelDark.boxBottom(postW, DIV_H, DIV_T + 0.012f, px, 0f, pz, rotDeg)
        trim.boxBottom(0.025f, 0.09f, DIV_T + 0.022f, px, 0.30f, pz, rotDeg)
        trim.boxBottom(0.025f, 0.09f, DIV_T + 0.022f, px, 0.60f, pz, rotDeg)
        trim.boxBottom(0.08f, 0.025f, 0.24f, px, 0f, pz, rotDeg)
    }

    private fun buildModuleCpuParts(type: OfficeModuleType, mirror: Boolean = false): List<CpuPart> {
        val wood = VBuf()
        val steel = VBuf()
        val steelDark = VBuf()
        val trim = VBuf()
        val fabric = VBuf()
        val vinyl = VBuf()
        val label = VBuf()

        when (type) {
            OfficeModuleType.OFFICE_DESK_STRAIGHT -> {
                wood.boxBottom(1.40f, TOP_T, 0.70f, 0f, DESK_H - TOP_T, 0f)
                trim.boxBottom(0.06f, 0.008f, 0.06f, 0f, DESK_H - 0.002f, -0.22f)
                val legH = DESK_H - TOP_T - 0.02f
                for (lx in listOf(-0.63f, 0.63f)) {
                    for (lz in listOf(-0.28f, 0.28f)) {
                        trim.boxBottom(0.045f, 0.02f, 0.045f, lx, 0f, lz)
                        steel.boxBottom(0.04f, legH, 0.04f, lx, 0.02f, lz)
                    }
                    steel.boxBottom(0.036f, 0.036f, 0.56f, lx, 0.14f, 0f)
                    steelDark.boxBottom(0.038f, 0.038f, 0.56f, lx, DESK_H - TOP_T - 0.04f, 0f)
                }
                steel.boxBottom(1.24f, 0.42f, 0.028f, 0f, DESK_H - TOP_T - 0.44f, -0.27f)
            }
            OfficeModuleType.OFFICE_DESK_L -> {
                val s = if (mirror) -1f else 1f
                // Compose L tabletop from two flush rectangular slabs (1.40 x 0.70 main + 0.70 x 0.70 return wing)
                wood.boxBottom(1.40f, TOP_T, 0.70f, 0f, DESK_H - TOP_T, -0.35f)
                wood.boxBottom(0.70f, TOP_T, 0.70f, s * 0.35f, DESK_H - TOP_T, 0.35f)
                trim.boxBottom(0.06f, 0.008f, 0.06f, s * 0.44f, DESK_H - 0.002f, -0.44f)
                val legH = DESK_H - TOP_T - 0.02f
                val legs = listOf(
                    -s * 0.63f to -0.62f, -s * 0.63f to -0.06f,
                    s * 0.63f to -0.62f, s * 0.63f to 0.62f,
                    s * 0.07f to 0.62f
                )
                for ((lx, lz) in legs) {
                    trim.boxBottom(0.045f, 0.02f, 0.045f, lx, 0f, lz)
                    steel.boxBottom(0.04f, legH, 0.04f, lx, 0.02f, lz)
                }
                steel.boxBottom(1.24f, 0.42f, 0.028f, 0f, DESK_H - TOP_T - 0.44f, -0.62f)
                steel.boxBottom(0.028f, 0.42f, 1.22f, s * 0.62f, DESK_H - TOP_T - 0.44f, 0f)
                buildPedestalInto(steel, steelDark, trim, label, s * 0.35f, 0.36f)
            }
            OfficeModuleType.OFFICE_DESK_CORNER -> {
                wood.boxBottom(0.70f, TOP_T, 0.70f, 0f, DESK_H - TOP_T, 0f)
                trim.boxBottom(0.06f, 0.008f, 0.06f, 0.16f, DESK_H - 0.002f, -0.16f)
                val legH = DESK_H - TOP_T - 0.02f
                for ((lx, lz) in listOf(-0.29f to -0.29f, 0.29f to -0.29f, 0.29f to 0.29f)) {
                    trim.boxBottom(0.045f, 0.02f, 0.045f, lx, 0f, lz)
                    steel.boxBottom(0.04f, legH, 0.04f, lx, 0.02f, lz)
                }
                steel.boxBottom(0.58f, 0.036f, 0.036f, 0f, 0.14f, -0.29f)
                steel.boxBottom(0.036f, 0.036f, 0.58f, 0.29f, 0.14f, 0f)
            }
            OfficeModuleType.OFFICE_DESK_BRIDGE -> {
                wood.boxBottom(1.40f, TOP_T, 0.70f, 0f, DESK_H - TOP_T, 0f)
                steelDark.boxBottom(1.36f, 0.045f, 0.045f, 0f, DESK_H - TOP_T - 0.045f, 0f)
                for (bx in listOf(-0.68f, 0.68f)) {
                    steelDark.boxBottom(0.03f, 0.045f, 0.54f, bx, DESK_H - TOP_T - 0.045f, 0f)
                }
                trim.boxBottom(0.06f, 0.02f, 0.50f, 0f, 0f, 0f)
                steel.boxBottom(0.055f, 0.04f, 0.44f, 0f, 0.02f, 0f)
                steel.boxBottom(0.055f, DESK_H - TOP_T - 0.09f, 0.055f, 0f, 0.06f, 0f)
            }
            OfficeModuleType.OFFICE_PEDESTAL -> {
                buildPedestalInto(steel, steelDark, trim, label, 0f, 0f)
            }
            OfficeModuleType.CHAIR_SEAT -> {
                for ((lx, lz) in listOf(-0.20f to -0.20f, 0.20f to -0.20f, -0.20f to 0.20f, 0.20f to 0.20f)) {
                    trim.boxBottom(0.036f, 0.02f, 0.036f, lx, 0f, lz)
                    steelDark.boxBottom(0.028f, 0.41f, 0.028f, lx, 0.02f, lz)
                }
                steelDark.boxBottom(0.40f, 0.022f, 0.022f, 0f, 0.19f, -0.20f)
                steelDark.boxBottom(0.022f, 0.022f, 0.40f, -0.20f, 0.19f, 0f)
                steelDark.boxBottom(0.022f, 0.022f, 0.40f, 0.20f, 0.19f, 0f)
                vinyl.boxBottom(0.46f, 0.07f, 0.44f, 0f, 0.42f, 0.01f)
                steelDark.boxBottom(0.026f, 0.34f, 0.026f, -0.14f, 0.43f, -0.20f)
                steelDark.boxBottom(0.026f, 0.34f, 0.026f, 0.14f, 0.43f, -0.20f)
                vinyl.boxBottom(0.44f, 0.29f, 0.065f, 0f, 0.56f, -0.22f)
            }
            OfficeModuleType.DIVIDER_STRAIGHT -> {
                val half = CELL
                steelDark.boxBottom(0.055f, DIV_H, DIV_T + 0.012f, -half + 0.028f, 0f, 0f)
                trim.boxBottom(0.08f, 0.025f, 0.24f, -half + 0.028f, 0f, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, -half, 0f, half * 2f, 0f)
            }
            OfficeModuleType.DIVIDER_L -> {
                steelDark.boxBottom(0.085f, DIV_H + 0.01f, 0.085f, 0f, 0f, 0f)
                trim.boxBottom(0.10f, 0.02f, 0.10f, 0f, DIV_H, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, -90f)
            }
            OfficeModuleType.DIVIDER_T -> {
                steelDark.boxBottom(0.085f, DIV_H + 0.01f, 0.085f, 0f, 0f, 0f)
                trim.boxBottom(0.10f, 0.02f, 0.10f, 0f, DIV_H, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 180f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, -90f)
            }
            OfficeModuleType.DIVIDER_X -> {
                steelDark.boxBottom(0.085f, DIV_H + 0.01f, 0.085f, 0f, 0f, 0f)
                trim.boxBottom(0.10f, 0.02f, 0.10f, 0f, DIV_H, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 0f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 180f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, -90f)
                buildDividerWingInto(steel, steelDark, fabric, trim, 0f, 0f, CELL, 90f)
            }
        }

        val out = ArrayList<CpuPart>(6)
        if (wood.size > 0) out.add(wood.toPart(COL_WOOD))
        if (steel.size > 0) out.add(steel.toPart(COL_STEEL))
        if (steelDark.size > 0) out.add(steelDark.toPart(COL_STEEL_DARK))
        if (trim.size > 0) out.add(trim.toPart(COL_TRIM))
        if (fabric.size > 0) out.add(fabric.toPart(COL_FABRIC))
        if (vinyl.size > 0) out.add(vinyl.toPart(COL_CHAIR_VINYL))
        if (label.size > 0) out.add(label.toPart(COL_LABEL))
        return out
    }

    private fun buildDeskPropCpuParts(prop: OfficeDeskPropKind): List<CpuPart> {
        if (prop == OfficeDeskPropKind.NONE) return emptyList()
        val y0 = DESK_H
        val crtBeige = VBuf()
        val crtScreen = VBuf()
        val lampAmber = VBuf()
        val lampBulb = VBuf()
        val steelDark = VBuf()
        val paper = VBuf()
        val cardboard = VBuf()
        val tape = VBuf()
        val vhs = VBuf()
        val label = VBuf()

        if (prop == OfficeDeskPropKind.CRT_LAMP || prop == OfficeDeskPropKind.CRT) {
            crtBeige.boxBottom(0.38f, 0.08f, 0.32f, -0.14f, y0, -0.08f)
            crtBeige.boxBottom(0.32f, 0.28f, 0.28f, -0.14f, y0 + 0.08f, -0.09f)
            // Front screen quad facing +Z
            val sx = -0.14f; val sy = y0 + 0.22f; val sz = 0.052f
            crtScreen.quad(
                sx - 0.125f, sy - 0.10f, sz, 0f, 1f, 1f,
                sx + 0.125f, sy - 0.10f, sz, 1f, 1f, 1f,
                sx + 0.125f, sy + 0.10f, sz, 1f, 0f, 1f,
                sx - 0.125f, sy + 0.10f, sz, 0f, 0f, 1f,
                0f, 0f, 1f
            )
            crtBeige.boxBottom(0.34f, 0.018f, 0.12f, -0.12f, y0, 0.16f)
            crtBeige.boxBottom(0.05f, 0.02f, 0.08f, 0.14f, y0, 0.16f)
        }
        if (prop == OfficeDeskPropKind.CRT_LAMP) {
            lampAmber.boxBottom(0.13f, 0.022f, 0.13f, 0.38f, y0, -0.12f)
            steelDark.boxBottom(0.02f, 0.28f, 0.02f, 0.38f, y0 + 0.02f, -0.12f)
            lampAmber.boxBottom(0.14f, 0.10f, 0.14f, 0.31f, y0 + 0.25f, -0.07f, 25f)
            lampBulb.boxBottom(0.06f, 0.05f, 0.06f, 0.28f, y0 + 0.22f, -0.05f)
        }
        if (prop == OfficeDeskPropKind.PAPERS) {
            paper.boxBottom(0.21f, 0.008f, 0.28f, -0.18f, y0, 0.04f, 10f)
            paper.boxBottom(0.21f, 0.008f, 0.28f, 0.08f, y0 + 0.005f, -0.06f, -18f)
            label.boxBottom(0.07f, 0.085f, 0.07f, 0.34f, y0, 0.10f)
        }
        if (prop == OfficeDeskPropKind.BOX_VHS) {
            cardboard.boxBottom(0.32f, 0.20f, 0.28f, -0.26f, y0, -0.06f)
            tape.boxBottom(0.325f, 0.014f, 0.045f, -0.26f, y0 + 0.195f, -0.06f)
            vhs.boxBottom(0.18f, 0.03f, 0.11f, 0.20f, y0, 0.05f, 20f)
            label.boxBottom(0.09f, 0.032f, 0.04f, 0.20f, y0, 0.05f, 20f)
        }

        val out = ArrayList<CpuPart>(6)
        if (crtBeige.size > 0) out.add(crtBeige.toPart(COL_CRT_BEIGE))
        if (crtScreen.size > 0) out.add(crtScreen.toPart(COL_CRT_BEIGE, isCrtScreen = true))
        if (lampAmber.size > 0) out.add(lampAmber.toPart(COL_LAMP_AMBER))
        if (lampBulb.size > 0) out.add(lampBulb.toPart(COL_LAMP_GLOW, isLampBulb = true))
        if (steelDark.size > 0) out.add(steelDark.toPart(COL_STEEL_DARK))
        if (paper.size > 0) out.add(paper.toPart(COL_PAPER))
        if (cardboard.size > 0) out.add(cardboard.toPart(COL_CARDBOARD))
        if (tape.size > 0) out.add(tape.toPart(COL_TAPE))
        if (vhs.size > 0) out.add(vhs.toPart(COL_VHS))
        if (label.size > 0) out.add(label.toPart(COL_LABEL))
        return out
    }

    fun buildCpuStats(type: OfficeModuleType, mirror: Boolean = false): CpuOfficeStats {
        val parts = buildModuleCpuParts(type, mirror)
        var tris = 0
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in parts) {
            tris += p.vertexCount / 3
            var i = 1
            while (i < p.vertices.size) {
                val y = p.vertices[i]
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += MeshBuilder.FLOATS_PER_VERTEX
            }
        }
        return CpuOfficeStats(type, tris, minY, maxY, parts.size)
    }

    fun markContextLost() {
        moduleMeshes.clear()
        deskLMirroredParts = emptyList()
        propMeshes.clear()
        crtScreenTexId = 0
        isUploaded = false
    }

    fun uploadToGpu() {
        if (isUploaded) return
        crtScreenTexId = uploadCrtBitmap()
        for (type in OfficeModuleType.entries) {
            moduleMeshes[type] = uploadParts(buildModuleCpuParts(type, mirror = false))
        }
        deskLMirroredParts = uploadParts(buildModuleCpuParts(OfficeModuleType.OFFICE_DESK_L, mirror = true))
        for (prop in OfficeDeskPropKind.entries) {
            if (prop != OfficeDeskPropKind.NONE) {
                propMeshes[prop] = uploadParts(buildDeskPropCpuParts(prop))
            }
        }
        isUploaded = true
    }

    private fun uploadParts(parts: List<CpuPart>): List<GpuPart> {
        val out = ArrayList<GpuPart>(parts.size)
        for (p in parts) {
            if (p.vertexCount <= 0) continue
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            val fb = ByteBuffer.allocateDirect(p.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            fb.put(p.vertices)
            fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, p.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
            out.add(GpuPart(ids[0], p.vertexCount, p.r, p.g, p.b, p.isCrtScreen, p.isLampBulb))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return out
    }

    private fun uploadCrtBitmap(): Int {
        val bmp = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF0B1A15.toInt())
        p.color = 0xFF34D399.toInt()
        for (idx in 0 until 4) {
            p.alpha = if (idx == 0) 242 else 115
            val y = 18f + idx * 14f
            c.drawRect(10f, y, if (idx == 0) 54f else 46f, y + 9f, p)
        }
        p.alpha = 255
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.5f
        p.color = 0xFFE5B84B.toInt()
        val cx = 92f; val cy = 48f
        for (r in listOf(10f, 20f, 29f)) c.drawCircle(cx, cy, r, p)
        c.drawLine(cx - 29f, cy, cx + 29f, cy, p)
        c.drawLine(cx, cy - 29f, cx, cy + 29f, p)
        p.style = Paint.Style.FILL
        p.color = 0x47E5B84B
        c.drawArc(RectF(cx - 29f, cy - 29f, cx + 29f, cy + 29f), -130f, 80f, true, p)

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return ids[0]
    }

    fun drawPlacement(
        placement: OfficePlacement,
        yOffset: Float,
        powerLit: Boolean,
        uModel: Int,
        uIsGlitch: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val parts = if (placement.type == OfficeModuleType.OFFICE_DESK_L && placement.mirror) {
            deskLMirroredParts
        } else {
            moduleMeshes[placement.type] ?: return 0
        }

        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, placement.x, yOffset, placement.z)
        if (placement.rotDeg != 0f) {
            Matrix.rotateM(worldMat, 0, placement.rotDeg, 0f, 1f, 0f)
        }
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glUniform1f(uAlpha, 1f)

        var drawCalls = 0
        drawCalls += drawPartList(parts, powerLit, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)

        if (placement.prop != OfficeDeskPropKind.NONE) {
            val pParts = propMeshes[placement.prop]
            if (pParts != null) {
                if (placement.type == OfficeModuleType.OFFICE_DESK_L) {
                    val s = if (placement.mirror) -1f else 1f
                    Matrix.translateM(worldMat, 0, -s * 0.08f, 0f, -0.34f)
                    GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
                }
                drawCalls += drawPartList(pParts, powerLit, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
            }
        }
        return drawCalls
    }

    private fun drawPartList(
        parts: List<GpuPart>,
        powerLit: Boolean,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int
    ): Int {
        var calls = 0
        for (i in parts.indices) {
            val p = parts[i]
            if (p.isCrtScreen && crtScreenTexId != 0) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, crtScreenTexId)
                GLES30.glUniform1i(uUseSolidColor, 0)
                GLES30.glUniform1i(uIsEmissive, if (powerLit) 1 else 0)
            } else {
                GLES30.glUniform1i(uUseSolidColor, 1)
                if (p.isLampBulb) {
                    if (powerLit) {
                        GLES30.glUniform3f(uSolidColor, p.r, p.g, p.b)
                        GLES30.glUniform1i(uIsEmissive, 1)
                    } else {
                        GLES30.glUniform3f(uSolidColor, 0.25f, 0.24f, 0.22f)
                        GLES30.glUniform1i(uIsEmissive, 0)
                    }
                } else {
                    GLES30.glUniform3f(uSolidColor, p.r, p.g, p.b)
                    GLES30.glUniform1i(uIsEmissive, 0)
                }
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
            calls++
        }
        return calls
    }
}
