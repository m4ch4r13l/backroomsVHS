package com.backrooms.vhs.render

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.PropType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared flat-shaded low-poly primitives, reference palette, and layer containers
 * for the 13 redesigned loot containers (v1.8.9).
 */
object ContainerMeshPrimitives {

    fun hex(rgb: Int): FloatArray = floatArrayOf(
        ((rgb shr 16) and 0xFF) / 255f,
        ((rgb shr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f
    )

    // Unified reference palette
    val WOOD_BASE = hex(0x8C623D)
    val WOOD_MED = hex(0x7A5738)
    val WOOD_DARK = hex(0x5E4128)
    val WOOD_INNER = hex(0x4D3420)
    val WOOD_PALLET = hex(0x7A5A3A)

    val IRON_CORNER = hex(0x3C4043)
    val IRON_DARK = hex(0x2B2E31)
    val STEEL_MID = hex(0x64696B)
    val STEEL_LIGHT = hex(0x80868A)
    val STEEL_DARK = hex(0x424649)
    val RACK_POST = hex(0x54595D)
    val RACK_BEAM = hex(0x8E4F2C)
    val RUST = hex(0x8A4E32)

    val OLIVE_CACHE = hex(0x4E563B)
    val OLIVE_CACHE_DARK = hex(0x3E4630)
    val OLIVE_INNER = hex(0x2B3022)

    val CARDBOARD = hex(0xA68962)
    val CARDBOARD_LIGHT = hex(0xB3966F)
    val CARDBOARD_DARK = hex(0x846949)
    val TAPE_BEIGE = hex(0xC7B08A)

    val BLUE_CRATE = hex(0x3A5B78)
    val BLUE_CRATE_LIGHT = hex(0x466B8C)
    val BLUE_CRATE_DARK = hex(0x2B4358)

    val TOOLBOX_RED = hex(0x9E3C31)
    val TOOLBOX_DARK = hex(0x7B2E25)
    val TOOLBOX_TRAY = hex(0x575B5E)
    val TOOL_RED_GRIP = hex(0xB84434)
    val SCREW_YELLOW = hex(0xCCA038)

    val CABINET_OLIVE = hex(0x5A5F59)
    val CABINET_DARK = hex(0x414641)
    val LOCKER_OLIVE = hex(0x595E55)
    val LOCKER_DARK = hex(0x3B3F39)
    val FOLDER_BEIGE = hex(0xC9B996)
    val PAPER_CREAM = hex(0xDAD3C2)

    val PACK_KHAKI = hex(0x7E7558)
    val PACK_DARK = hex(0x59523E)
    val PACK_STRAP = hex(0x454031)
    val ZIPPER_METAL = hex(0x969A9C)
    val CLOTH_HANG = hex(0x6C6650)

    val JUG_CLEAR = hex(0x9AB8C8)
    val JUG_BLUE = hex(0x4E7EA3)
    val JUG_CAP = hex(0x2F4F6E)
    val WRAP_PLASTIC = hex(0xA4ACB0)
    val BATTERY_HEAVY = hex(0x4A4E52)
    val BATTERY_TOP = hex(0x2A2D30)
    val LABEL_CREAM = hex(0xD4CEBF)
    val LABEL_WHITE = hex(0xE0DBD0)
    val CAN_RED = hex(0xA64234)
    val CAN_GOLD = hex(0xBDA046)
    val HAZARD_AMBER = hex(0xD9A726)
    val BEACON_TAG = hex(0xE89B30)

    data class AttachedItemRef(
        val item: ItemType,
        val tx: Float,
        val ty: Float,
        val tz: Float,
        val rotXDeg: Float = 0f,
        val rotYDeg: Float = 0f,
        val rotZDeg: Float = 0f,
        val scale: Float = 1f
    )

    class CpuPart(
        val vertices: FloatArray,
        val color: FloatArray,
        val texId: ContainerTexId? = null,
        val isEmissive: Boolean = false,
        val doubleSided: Boolean = false
    )

    class CpuContainerDef(
        val type: PropType,
        val canonicalW: Float,
        val canonicalH: Float,
        val canonicalD: Float,
        val baseParts: List<CpuPart>,
        val closedParts: List<CpuPart>,
        val openParts: List<CpuPart>,
        val state0Parts: List<CpuPart> = emptyList(),
        val state0Items: List<AttachedItemRef> = emptyList(),
        val state1Parts: List<CpuPart> = emptyList(),
        val state1Items: List<AttachedItemRef> = emptyList(),
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float,
        val isOpenSurface: Boolean = false
    )

    fun buildContainer(type: PropType): CpuContainerDef {
        val raw = when (type) {
            PropType.WOOD_CRATE -> ContainerClosableBuilders.buildWoodCrate()
            PropType.SMALL_BOX -> ContainerClosableBuilders.buildSmallBox()
            PropType.SUPPLY_CACHE -> ContainerClosableBuilders.buildSupplyCache()
            PropType.CARDBOARD_BOX -> ContainerClosableBuilders.buildCardboardBox()
            PropType.BLUE_CRATE -> ContainerClosableBuilders.buildBlueCrate()
            PropType.TOOLBOX -> ContainerClosableBuilders.buildToolbox()
            PropType.FILING_CABINET -> ContainerClosableBuilders.buildFilingCabinet()
            PropType.METAL_LOCKER -> ContainerClosableBuilders.buildMetalLocker()
            PropType.CORPSE_BACKPACK -> ContainerClosableBuilders.buildCorpseBackpack()
            PropType.METAL_SHELF -> ContainerShelfBuilders.buildMetalShelf()
            PropType.SUPPLY_SHELF -> ContainerShelfBuilders.buildSupplyShelf()
            PropType.RACK -> ContainerShelfBuilders.buildRack()
            PropType.PALLET -> ContainerShelfBuilders.buildPallet()
            else -> throw IllegalArgumentException("Unsupported container PropType: $type")
        }
        return normalizeMinY(raw)
    }

    private fun normalizeMinY(def: CpuContainerDef): CpuContainerDef {
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var minY = Float.POSITIVE_INFINITY
        fun scan(list: List<CpuPart>) {
            for (pt in list) {
                var i = 1
                while (i < pt.vertices.size) {
                    val y = pt.vertices[i]
                    if (y < minY) minY = y
                    i += stride
                }
            }
        }
        scan(def.baseParts)
        scan(def.closedParts)
        scan(def.openParts)
        if (!minY.isFinite() || abs(minY) < 1e-5f) return def

        fun shift(list: List<CpuPart>): List<CpuPart> = list.map { pt ->
            val v = pt.vertices.copyOf()
            var i = 1
            while (i < v.size) {
                v[i] -= minY
                i += stride
            }
            CpuPart(v, pt.color, pt.texId, pt.isEmissive, pt.doubleSided)
        }
        fun shiftItems(list: List<AttachedItemRef>): List<AttachedItemRef> =
            list.map { it.copy(ty = it.ty - minY) }

        return CpuContainerDef(
            type = def.type,
            canonicalW = def.canonicalW,
            canonicalH = def.canonicalH,
            canonicalD = def.canonicalD,
            baseParts = shift(def.baseParts),
            closedParts = shift(def.closedParts),
            openParts = shift(def.openParts),
            state0Parts = shift(def.state0Parts),
            state0Items = shiftItems(def.state0Items),
            state1Parts = shift(def.state1Parts),
            state1Items = shiftItems(def.state1Items),
            shadowRadiusX = def.shadowRadiusX,
            shadowRadiusZ = def.shadowRadiusZ,
            isOpenSurface = def.isOpenSurface
        )
    }

    class PartMap {
        private class Bucket(
            val color: FloatArray,
            val texId: ContainerTexId?,
            val isEmissive: Boolean,
            val doubleSided: Boolean
        ) {
            val data = ArrayList<Float>(192)
        }

        private val buckets = ArrayList<Bucket>(8)

        private fun bucket(
            color: FloatArray,
            texId: ContainerTexId? = null,
            isEmissive: Boolean = false,
            doubleSided: Boolean = false
        ): Bucket {
            for (b in buckets) {
                if (b.texId == texId && b.isEmissive == isEmissive && b.doubleSided == doubleSided &&
                    abs(b.color[0] - color[0]) < 0.004f &&
                    abs(b.color[1] - color[1]) < 0.004f &&
                    abs(b.color[2] - color[2]) < 0.004f
                ) return b
            }
            return Bucket(color, texId, isEmissive, doubleSided).also { buckets.add(it) }
        }

        fun build(): List<CpuPart> = buckets.filter { it.data.isNotEmpty() }.map {
            CpuPart(it.data.toFloatArray(), it.color, it.texId, it.isEmissive, it.doubleSided)
        }

        private fun emitTri(
            b: Bucket,
            ax: Float, ay: Float, az: Float, au: Float, av: Float,
            bx: Float, by: Float, bz: Float, bu: Float, bv: Float,
            cx: Float, cy: Float, cz: Float, cu: Float, cv: Float,
            refX: Float, refY: Float, refZ: Float
        ) {
            val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
            val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
            var nx = e1y * e2z - e1z * e2y
            var ny = e1z * e2x - e1x * e2z
            var nz = e1x * e2y - e1y * e2x
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-6f) return
            val inv = 1f / len
            nx *= inv; ny *= inv; nz *= inv

            val mx = (ax + bx + cx) / 3f - refX
            val my = (ay + by + cy) / 3f - refY
            val mz = (az + bz + cz) / 3f - refZ
            val flip = (nx * mx + ny * my + nz * mz) < 0f
            if (flip) { nx = -nx; ny = -ny; nz = -nz }

            fun push(x: Float, y: Float, z: Float, u: Float, v: Float) {
                b.data.add(x); b.data.add(y); b.data.add(z)
                b.data.add(nx); b.data.add(ny); b.data.add(nz)
                b.data.add(u); b.data.add(v); b.data.add(1f)
            }
            push(ax, ay, az, au, av)
            if (flip) {
                push(cx, cy, cz, cu, cv)
                push(bx, by, bz, bu, bv)
            } else {
                push(bx, by, bz, bu, bv)
                push(cx, cy, cz, cu, cv)
            }
        }

        private fun quad(
            b: Bucket,
            ax: Float, ay: Float, az: Float, au: Float, av: Float,
            bx: Float, by: Float, bz: Float, bu: Float, bv: Float,
            cx: Float, cy: Float, cz: Float, cu: Float, cv: Float,
            dx: Float, dy: Float, dz: Float, du: Float, dv: Float,
            refX: Float, refY: Float, refZ: Float
        ) {
            emitTri(b, ax, ay, az, au, av, bx, by, bz, bu, bv, cx, cy, cz, cu, cv, refX, refY, refZ)
            emitTri(b, ax, ay, az, au, av, cx, cy, cz, cu, cv, dx, dy, dz, du, dv, refX, refY, refZ)
        }

        fun box(color: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, texId: ContainerTexId? = null) {
            val b = bucket(color, texId)
            val rx = (x0 + x1) * 0.5f; val ry = (y0 + y1) * 0.5f; val rz = (z0 + z1) * 0.5f
            quad(b, x0, y0, z1, 0f, 1f, x1, y0, z1, 1f, 1f, x1, y1, z1, 1f, 0f, x0, y1, z1, 0f, 0f, rx, ry, rz)
            quad(b, x1, y0, z0, 0f, 1f, x0, y0, z0, 1f, 1f, x0, y1, z0, 1f, 0f, x1, y1, z0, 0f, 0f, rx, ry, rz)
            quad(b, x0, y0, z0, 0f, 1f, x0, y0, z1, 1f, 1f, x0, y1, z1, 1f, 0f, x0, y1, z0, 0f, 0f, rx, ry, rz)
            quad(b, x1, y0, z1, 0f, 1f, x1, y0, z0, 1f, 1f, x1, y1, z0, 1f, 0f, x1, y1, z1, 0f, 0f, rx, ry, rz)
            quad(b, x0, y1, z1, 0f, 1f, x1, y1, z1, 1f, 1f, x1, y1, z0, 1f, 0f, x0, y1, z0, 0f, 0f, rx, ry, rz)
            quad(b, x0, y0, z0, 0f, 1f, x1, y0, z0, 1f, 1f, x1, y0, z1, 1f, 0f, x0, y0, z1, 0f, 0f, rx, ry, rz)
        }

        /** Axis-aligned box rotated around an arbitrary X pivot (great for hinged lids / flaps). */
        fun boxRotX(
            color: FloatArray,
            x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
            pivY: Float, pivZ: Float, angleDeg: Float,
            texId: ContainerTexId? = null
        ) {
            val rad = angleDeg * (PI / 180.0)
            val cs = cos(rad).toFloat(); val sn = sin(rad).toFloat()
            fun tf(x: Float, y: Float, z: Float): FloatArray {
                val dy = y - pivY; val dz = z - pivZ
                return floatArrayOf(x, pivY + dy * cs - dz * sn, pivZ + dy * sn + dz * cs)
            }
            val c = arrayOf(
                tf(x0, y0, z0), tf(x1, y0, z0), tf(x1, y1, z0), tf(x0, y1, z0),
                tf(x0, y0, z1), tf(x1, y0, z1), tf(x1, y1, z1), tf(x0, y1, z1)
            )
            emitHexa(bucket(color, texId), c)
        }

        /** Axis-aligned box rotated around an arbitrary Y pivot (great for hinged locker doors). */
        fun boxRotY(
            color: FloatArray,
            x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
            pivX: Float, pivZ: Float, angleDeg: Float
        ) {
            val rad = angleDeg * (PI / 180.0)
            val cs = cos(rad).toFloat(); val sn = sin(rad).toFloat()
            fun tf(x: Float, y: Float, z: Float): FloatArray {
                val dx = x - pivX; val dz = z - pivZ
                return floatArrayOf(pivX + dx * cs + dz * sn, y, pivZ - dx * sn + dz * cs)
            }
            val c = arrayOf(
                tf(x0, y0, z0), tf(x1, y0, z0), tf(x1, y1, z0), tf(x0, y1, z0),
                tf(x0, y0, z1), tf(x1, y0, z1), tf(x1, y1, z1), tf(x0, y1, z1)
            )
            emitHexa(bucket(color), c)
        }

        /** Axis-aligned box rotated around an arbitrary Z pivot (great for left/right cardboard flaps). */
        fun boxRotZ(
            color: FloatArray,
            x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float,
            pivX: Float, pivY: Float, angleDeg: Float
        ) {
            val rad = angleDeg * (PI / 180.0)
            val cs = cos(rad).toFloat(); val sn = sin(rad).toFloat()
            fun tf(x: Float, y: Float, z: Float): FloatArray {
                val dx = x - pivX; val dy = y - pivY
                return floatArrayOf(pivX + dx * cs - dy * sn, pivY + dx * sn + dy * cs, z)
            }
            val c = arrayOf(
                tf(x0, y0, z0), tf(x1, y0, z0), tf(x1, y1, z0), tf(x0, y1, z0),
                tf(x0, y0, z1), tf(x1, y0, z1), tf(x1, y1, z1), tf(x0, y1, z1)
            )
            emitHexa(bucket(color), c)
        }

        /** Hollow rectangular open-top shell with real inner walls and floor thickness. */
        fun hollowBox(
            outerColor: FloatArray,
            innerColor: FloatArray,
            hx: Float,
            y0: Float,
            y1: Float,
            hz: Float,
            wall: Float,
            floorH: Float = wall
        ) {
            // Outer shell bottom & 4 thick walls (front +Z, back -Z, left -X, right +X)
            box(outerColor, -hx, y0, -hz, hx, y0 + floorH, hz)
            box(innerColor, -hx + wall, y0 + floorH, -hz + wall, hx - wall, y0 + floorH + 0.008f, hz - wall)
            // Front wall
            box(outerColor, -hx, y0 + floorH, hz - wall, hx, y1, hz)
            box(innerColor, -hx + wall, y0 + floorH, hz - wall - 0.004f, hx - wall, y1 - 0.004f, hz - wall)
            // Back wall
            box(outerColor, -hx, y0 + floorH, -hz, hx, y1, -hz + wall)
            box(innerColor, -hx + wall, y0 + floorH, -hz + wall, hx - wall, y1 - 0.004f, -hz + wall + 0.004f)
            // Left wall
            box(outerColor, -hx, y0 + floorH, -hz + wall, -hx + wall, y1, hz - wall)
            box(innerColor, -hx + wall, y0 + floorH, -hz + wall, -hx + wall + 0.004f, y1 - 0.004f, hz - wall)
            // Right wall
            box(outerColor, hx - wall, y0 + floorH, -hz + wall, hx, y1, hz - wall)
            box(innerColor, hx - wall - 0.004f, y0 + floorH, -hz + wall, hx - wall, y1 - 0.004f, hz - wall)
        }

        fun texturedQuadZ(
            texId: ContainerTexId,
            x0: Float, y0: Float, x1: Float, y1: Float,
            z: Float,
            facePosZ: Boolean,
            u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f
        ) {
            val b = bucket(floatArrayOf(1f, 1f, 1f), texId, isEmissive = false, doubleSided = false)
            val rz = if (facePosZ) z - 0.05f else z + 0.05f
            val rx = (x0 + x1) * 0.5f; val ry = (y0 + y1) * 0.5f
            if (facePosZ) {
                quad(b, x0, y0, z, u0, v1, x1, y0, z, u1, v1, x1, y1, z, u1, v0, x0, y1, z, u0, v0, rx, ry, rz)
            } else {
                quad(b, x1, y0, z, u0, v1, x0, y0, z, u1, v1, x0, y1, z, u1, v0, x1, y1, z, u0, v0, rx, ry, rz)
            }
        }

        /** Oriented beam between 2 3D endpoints. */
        fun beam(
            color: FloatArray,
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            w: Float, h: Float
        ) {
            val dx = bx - ax; val dy = by - ay; val dz = bz - az
            val len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-5f) return
            val fx = dx / len; val fy = dy / len; val fz = dz / len
            var ux = 0f; var uy = 1f; var uz = 0f
            if (abs(fy) > 0.92f) { ux = 1f; uy = 0f }
            var rx = fy * uz - fz * uy
            var ry = fz * ux - fx * uz
            var rz = fx * uy - fy * ux
            val rl = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
            rx = rx / rl * (w * 0.5f); ry = ry / rl * (w * 0.5f); rz = rz / rl * (w * 0.5f)
            var tx = ry * fz - rz * fy
            var ty = rz * fx - rx * fz
            var tz = rx * fy - ry * fx
            val tl = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
            tx = tx / tl * (h * 0.5f); ty = ty / tl * (h * 0.5f); tz = tz / tl * (h * 0.5f)
            val c = arrayOf(
                floatArrayOf(ax - rx - tx, ay - ry - ty, az - rz - tz),
                floatArrayOf(ax + rx - tx, ay + ry - ty, az + rz - tz),
                floatArrayOf(ax + rx + tx, ay + ry + ty, az + rz + tz),
                floatArrayOf(ax - rx + tx, ay - ry + ty, az - rz + tz),
                floatArrayOf(bx - rx - tx, by - ry - ty, bz - rz - tz),
                floatArrayOf(bx + rx - tx, by + ry - ty, bz + rz - tz),
                floatArrayOf(bx + rx + tx, by + ry + ty, bz + rz + tz),
                floatArrayOf(bx - rx + tx, by - ry + ty, bz - rz + tz)
            )
            emitHexa(bucket(color), c)
        }

        fun cylinder(color: FloatArray, cx: Float, y0: Float, cz: Float, r0: Float, r1: Float, h: Float, sides: Int = 8) {
            val b = bucket(color)
            val ry = y0 + h * 0.5f
            val y1 = y0 + h
            for (i in 0 until sides) {
                val a0 = (i.toDouble() / sides) * 2.0 * PI
                val a1 = ((i + 1).toDouble() / sides) * 2.0 * PI
                val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat()
                val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
                quad(
                    b,
                    cx + c0 * r0, y0, cz + s0 * r0, 0f, 1f,
                    cx + c1 * r0, y0, cz + s1 * r0, 1f, 1f,
                    cx + c1 * r1, y1, cz + s1 * r1, 1f, 0f,
                    cx + c0 * r1, y1, cz + s0 * r1, 0f, 0f,
                    cx, ry, cz
                )
                emitTri(b, cx, y1, cz, 0.5f, 0.5f, cx + c1 * r1, y1, cz + s1 * r1, 1f, 0f, cx + c0 * r1, y1, cz + s0 * r1, 0f, 0f, cx, ry, cz)
                emitTri(b, cx, y0, cz, 0.5f, 0.5f, cx + c0 * r0, y0, cz + s0 * r0, 0f, 1f, cx + c1 * r0, y0, cz + s1 * r0, 1f, 1f, cx, ry, cz)
            }
        }

        private fun emitHexa(b: Bucket, c: Array<FloatArray>) {
            var rx = 0f; var ry = 0f; var rz = 0f
            for (v in c) { rx += v[0]; ry += v[1]; rz += v[2] }
            rx *= 0.125f; ry *= 0.125f; rz *= 0.125f
            fun f(i0: Int, i1: Int, i2: Int, i3: Int) {
                val a = c[i0]; val b0 = c[i1]; val c0 = c[i2]; val d = c[i3]
                quad(b, a[0], a[1], a[2], 0f, 1f, b0[0], b0[1], b0[2], 1f, 1f, c0[0], c0[1], c0[2], 1f, 0f, d[0], d[1], d[2], 0f, 0f, rx, ry, rz)
            }
            f(4, 5, 6, 7); f(1, 0, 3, 2); f(0, 4, 7, 3); f(5, 1, 2, 6); f(3, 7, 6, 2); f(0, 1, 5, 4)
        }
    }
}
