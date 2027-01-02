package com.backrooms.vhs.world

import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Builds warped Level 0 chunk meshes (floors, ceilings, angled walls, diagonal chamfers,
 * standardized 1.15m doorways with lintels/fillers, dual lamp fixtures, furniture, stairs,
 * fake doors/EXIT signs, No-Clip props, and batched liminal debris).
 *
 * Strictly uses existing MaterialId textures with unified WALLPAPER/CARPET across all zones
 * and zero debug overlays (no zone highlight planes, no chunk edge lines, no flat halos).
 */
internal object Level0MeshBuilder {

    private class VBuf(initialFloats: Int = 2048) {
        var data = FloatArray(initialFloats)
        var size = 0

        fun ensure(extra: Int) {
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

        fun toBatch(mat: MaterialId) = CpuMeshBatch(mat, data.copyOf(size), size / MeshBuilder.FLOATS_PER_VERTEX)
    }

    /**
     * Compact 3x3 rotation matrix helper for oriented walls, tilted No-Clip props, and debris.
     * Applies local Rz -> Rx -> Ry (matching typical Euler composition around pivot).
     */
    private class Transform(
        var ox: Float = 0f,
        var oy: Float = 0f,
        var oz: Float = 0f,
        rotY: Float = 0f,
        tiltX: Float = 0f,
        tiltZ: Float = 0f
    ) {
        private val m00: Float; private val m01: Float; private val m02: Float
        private val m10: Float; private val m11: Float; private val m12: Float
        private val m20: Float; private val m21: Float; private val m22: Float

        init {
            val cy = cos(rotY); val sy = sin(rotY)
            val cx = cos(tiltX); val sx = sin(tiltX)
            val cz = cos(tiltZ); val sz = sin(tiltZ)
            // R = Ry * Rx * Rz
            m00 = cy * cz + sy * sx * sz
            m01 = -cy * sz + sy * sx * cz
            m02 = sy * cx
            m10 = cx * sz
            m11 = cx * cz
            m12 = -sx
            m20 = -sy * cz + cy * sx * sz
            m21 = sy * sz + cy * sx * cz
            m22 = cy * cx
        }

        fun box(buf: VBuf, lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, uvScale: Float = 1.0f, ao: Float = 0.92f) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            val uX = sx * uvScale; val uY = sy * uvScale; val uZ = sz * uvScale
            val lowAo = ao * 0.80f

            // Helper to transform local corner into world
            fun wx(x: Float, y: Float, z: Float) = ox + m00 * x + m01 * y + m02 * z
            fun wy(x: Float, y: Float, z: Float) = oy + m10 * x + m11 * y + m12 * z
            fun wz(x: Float, y: Float, z: Float) = oz + m20 * x + m21 * y + m22 * z

            val x0 = lx - hx; val x1 = lx + hx
            val y0 = ly - hy; val y1 = ly + hy
            val z0 = lz - hz; val z1 = lz + hz

            // +Z face
            buf.quad(
                wx(x0, y0, z1), wy(x0, y0, z1), wz(x0, y0, z1), 0f, uY, lowAo,
                wx(x1, y0, z1), wy(x1, y0, z1), wz(x1, y0, z1), uX, uY, lowAo,
                wx(x1, y1, z1), wy(x1, y1, z1), wz(x1, y1, z1), uX, 0f, ao,
                wx(x0, y1, z1), wy(x0, y1, z1), wz(x0, y1, z1), 0f, 0f, ao,
                m02, m12, m22
            )
            // -Z face
            buf.quad(
                wx(x1, y0, z0), wy(x1, y0, z0), wz(x1, y0, z0), 0f, uY, lowAo,
                wx(x0, y0, z0), wy(x0, y0, z0), wz(x0, y0, z0), uX, uY, lowAo,
                wx(x0, y1, z0), wy(x0, y1, z0), wz(x0, y1, z0), uX, 0f, ao,
                wx(x1, y1, z0), wy(x1, y1, z0), wz(x1, y1, z0), 0f, 0f, ao,
                -m02, -m12, -m22
            )
            // +X face
            buf.quad(
                wx(x1, y0, z1), wy(x1, y0, z1), wz(x1, y0, z1), 0f, uY, lowAo,
                wx(x1, y0, z0), wy(x1, y0, z0), wz(x1, y0, z0), uZ, uY, lowAo,
                wx(x1, y1, z0), wy(x1, y1, z0), wz(x1, y1, z0), uZ, 0f, ao,
                wx(x1, y1, z1), wy(x1, y1, z1), wz(x1, y1, z1), 0f, 0f, ao,
                m00, m10, m20
            )
            // -X face
            buf.quad(
                wx(x0, y0, z0), wy(x0, y0, z0), wz(x0, y0, z0), 0f, uY, lowAo,
                wx(x0, y0, z1), wy(x0, y0, z1), wz(x0, y0, z1), uZ, uY, lowAo,
                wx(x0, y1, z1), wy(x0, y1, z1), wz(x0, y1, z1), uZ, 0f, ao,
                wx(x0, y1, z0), wy(x0, y1, z0), wz(x0, y1, z0), 0f, 0f, ao,
                -m00, -m10, -m20
            )
            // +Y face
            buf.quad(
                wx(x0, y1, z1), wy(x0, y1, z1), wz(x0, y1, z1), 0f, uZ, ao,
                wx(x1, y1, z1), wy(x1, y1, z1), wz(x1, y1, z1), uX, uZ, ao,
                wx(x1, y1, z0), wy(x1, y1, z0), wz(x1, y1, z0), uX, 0f, ao,
                wx(x0, y1, z0), wy(x0, y1, z0), wz(x0, y1, z0), 0f, 0f, ao,
                m01, m11, m21
            )
            // -Y face
            buf.quad(
                wx(x0, y0, z0), wy(x0, y0, z0), wz(x0, y0, z0), 0f, uZ, lowAo,
                wx(x1, y0, z0), wy(x1, y0, z0), wz(x1, y0, z0), uX, uZ, lowAo,
                wx(x1, y0, z1), wy(x1, y0, z1), wz(x1, y0, z1), uX, 0f, lowAo,
                wx(x0, y0, z1), wy(x0, y0, z1), wz(x0, y0, z1), 0f, 0f, lowAo,
                -m01, -m11, -m21
            )
        }
    }

    fun buildChunkMeshes(chunk: Chunk): List<CpuMeshBatch> {
        val buffers = EnumMap<MaterialId, VBuf>(MaterialId::class.java)
        fun buf(m: MaterialId) = buffers.getOrPut(m) { VBuf(2048) }

        val grid = chunk.warpedGrid ?: return emptyList()
        val cSize = Chunk.CHUNK_SIZE
        val h = Level0WorldGenerator.WALL_H
        val uvTile = Chunk.CELL_SIZE * 0.55f

        // 1. Unified warped floor (CARPET) & ceiling (CEILING_TILE, with dark recesses above fallen ceiling tiles)
        val floorBuf = buf(MaterialId.CARPET)
        val ceilBuf = buf(MaterialId.CEILING_TILE)
        val missingTileBuf = buf(MaterialId.STAIR_PIT)
        val missingCells = HashSet<Int>(8)
        for (d in chunk.debrisItems) {
            if (d.kind == DebrisKind.CEILING_TILE) {
                val clx = kotlin.math.floor((d.x - chunk.worldOriginX) / Chunk.CELL_SIZE).toInt()
                val clz = kotlin.math.floor((d.z - chunk.worldOriginZ) / Chunk.CELL_SIZE).toInt()
                if (clx in 0 until cSize && clz in 0 until cSize) {
                    missingCells.add((clz shl 4) or clx)
                }
            }
        }
        for (lz in 0 until cSize) {
            for (lx in 0 until cSize) {
                val ax = grid.xAt(lx, lz); val az = grid.zAt(lx, lz)
                val bx = grid.xAt(lx + 1, lz); val bz = grid.zAt(lx + 1, lz)
                val cx = grid.xAt(lx + 1, lz + 1); val cz = grid.zAt(lx + 1, lz + 1)
                val dx = grid.xAt(lx, lz + 1); val dz = grid.zAt(lx, lz + 1)

                floorBuf.quad(
                    dx, 0f, dz, 0f, uvTile, 0.94f,
                    cx, 0f, cz, uvTile, uvTile, 0.94f,
                    bx, 0f, bz, uvTile, 0f, 0.94f,
                    ax, 0f, az, 0f, 0f, 0.94f,
                    0f, 1f, 0f
                )
                val isMissingTile = ((lz shl 4) or lx) in missingCells
                val targetCeil = if (isMissingTile) missingTileBuf else ceilBuf
                val ceilAo = if (isMissingTile) 0.30f else 0.88f
                targetCeil.quad(
                    ax, h, az, 0f, 0f, ceilAo,
                    bx, h, bz, uvTile, 0f, ceilAo,
                    cx, h, cz, uvTile, uvTile, ceilAo,
                    dx, h, dz, 0f, uvTile, ceilAo,
                    0f, -1f, 0f
                )
            }
        }

        // 2. Warped & diagonal walls + standardized 1.15m doorways (unified WALLPAPER + BASEBOARD)
        val wallThick = Chunk.WALL_THICKNESS
        val baseOut = wallThick + 0.056f
        val doorW = Level0WorldGenerator.DOOR_W
        val doorH = Level0WorldGenerator.DOOR_H

        for (seg in chunk.warpedWalls) {
            val dx = seg.bx - seg.ax
            val dz = seg.bz - seg.az
            val segLen = hypot(dx, dz)
            if (segLen < 0.04f) continue
            val ang = -atan2(dz, dx)
            val mx = (seg.ax + seg.bx) * 0.5f
            val mz = (seg.az + seg.bz) * 0.5f
            val tr = Transform(mx, 0f, mz, rotY = ang)

            if (seg.isNoClipWall) {
                tr.box(buf(MaterialId.GLITCH_PORTAL), 0f, seg.height * 0.5f, 0f, segLen + wallThick * 0.4f, seg.height, wallThick * 1.18f, 0.6f, 1.0f)
                continue
            }

            if (seg.type != WallType.DOORWAY) {
                val len = segLen + wallThick * 0.65f
                tr.box(buf(MaterialId.WALLPAPER), 0f, seg.height * 0.5f, 0f, len, seg.height, wallThick, 0.55f, 0.98f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.07f, 0f, len, 0.14f, baseOut, 0.7f, 0.84f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, seg.height - 0.04f, 0f, len, 0.08f, baseOut, 0.7f, 0.82f)
            } else {
                val dw = min(doorW, segLen)
                val sideLen = (segLen - dw) * 0.5f
                val lintelH = seg.height - doorH
                val frameOut = wallThick + 0.084f
                // Top lintel above standardized doorway
                if (lintelH > 0.05f) {
                    tr.box(buf(MaterialId.WALLPAPER), 0f, doorH + lintelH * 0.5f, 0f, segLen + wallThick * 0.6f, lintelH, wallThick, 0.55f, 0.96f)
                }
                // Left and right side wall fillers
                if (sideLen > 0.04f) {
                    val off = dw * 0.5f + sideLen * 0.5f
                    val fillLen = sideLen + wallThick * 0.45f
                    for (dir in floatArrayOf(-1f, 1f)) {
                        tr.box(buf(MaterialId.WALLPAPER), dir * off, seg.height * 0.5f, 0f, fillLen, seg.height, wallThick, 0.55f, 0.98f)
                        tr.box(buf(MaterialId.BASEBOARD), dir * off, 0.07f, 0f, fillLen, 0.14f, baseOut, 0.7f, 0.84f)
                    }
                }
                // Recessed wood jambs & lintel header
                tr.box(buf(MaterialId.WOOD_TRIM), -dw * 0.5f, doorH * 0.5f, 0f, 0.08f, doorH, frameOut, 0.9f, 0.90f)
                tr.box(buf(MaterialId.WOOD_TRIM), dw * 0.5f, doorH * 0.5f, 0f, 0.08f, doorH, frameOut, 0.9f, 0.90f)
                tr.box(buf(MaterialId.WOOD_TRIM), 0f, doorH + 0.02f, 0f, dw + 0.16f, 0.11f, frameOut, 0.9f, 0.88f)
            }
        }

        // 3. Dual fluorescent office lamp fixtures
        for (fx in chunk.fixtures) {
            val tr = Transform(fx.x, fx.y, fx.z)
            tr.box(buf(MaterialId.METAL), 0f, 0f, 0f, 1.56f, 0.06f, 0.44f, 1.0f, 0.85f)
            val tubeMat = if (fx.state == FixtureState.OFF) {
                MaterialId.BASEBOARD
            } else {
                when (fx.kind) {
                    FixtureKind.WARM -> MaterialId.LAMP_STABLE
                    FixtureKind.COLD -> MaterialId.LAMP_STABLE
                    FixtureKind.RED -> MaterialId.LAMP_RED
                    FixtureKind.OFFICE -> MaterialId.LAMP_EMISSIVE
                }
            }
            val tubeAo = if (fx.state == FixtureState.OFF) 0.35f else 1.0f
            tr.box(buf(tubeMat), 0f, -0.045f, -0.095f, 1.44f, 0.045f, 0.085f, 1.0f, tubeAo)
            tr.box(buf(tubeMat), 0f, -0.045f, 0.095f, 1.44f, 0.045f, 0.085f, 1.0f, tubeAo)
        }

        // 4. Decorative & index.html furniture props (including No-Clip tilted/floating props)
        for (prop in chunk.decoProps) {
            buildDecoProp(buffers, prop)
        }

        // 5. Batched liminal debris (papers, trash bags, crushed cardboard, fallen ceiling tiles, cans, damp stains)
        for (d in chunk.debrisItems) {
            val tr = Transform(d.x, d.y, d.z, rotY = d.rotY, tiltX = d.tiltX, tiltZ = d.tiltZ)
            when (d.kind) {
                DebrisKind.PAPER -> tr.box(buf(MaterialId.CARDBOARD), 0f, 0f, 0f, d.sx, d.sy, d.sz, 1.2f, 1.0f)
                DebrisKind.TRASH_BAG -> tr.box(buf(MaterialId.BASEBOARD), 0f, 0f, 0f, d.sx, d.sy, d.sz, 1.1f, 0.42f)
                DebrisKind.CARDBOARD_FLAT -> tr.box(buf(MaterialId.CARDBOARD), 0f, 0f, 0f, d.sx, d.sy, d.sz, 1.2f, 0.85f)
                DebrisKind.CEILING_TILE -> tr.box(buf(MaterialId.CEILING_TILE), 0f, 0f, 0f, d.sx, d.sy, d.sz, 1.0f, 0.90f)
                DebrisKind.CAN -> tr.box(buf(MaterialId.METAL), 0f, 0f, 0f, d.sx, d.sy, d.sz, 1.2f, 0.92f)
                DebrisKind.STAIN -> tr.box(buf(MaterialId.BASEBOARD), 0f, 0f, 0f, d.sx, d.sy, d.sz, 0.8f, 0.28f)
            }
        }

        return buffers.entries.filter { it.value.size > 0 }.map { it.value.toBatch(it.key) }
    }

    private fun buildDecoProp(buffers: EnumMap<MaterialId, VBuf>, p: DecoProp) {
        fun buf(m: MaterialId) = buffers.getOrPut(m) { VBuf(512) }
        val tr = Transform(p.x, p.y, p.z, rotY = p.rotY, tiltX = p.tiltX, tiltZ = p.tiltZ)

        when (p.kind) {
            DecoPropKind.SOFA -> {
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.22f, 0f, 1.62f, 0.26f, 0.78f, 1.0f, 0.88f)
                for (lx in floatArrayOf(-0.72f, 0.72f)) for (lz in floatArrayOf(-0.30f, 0.30f)) {
                    tr.box(buf(MaterialId.WOOD_TRIM), lx, 0.05f, lz, 0.09f, 0.10f, 0.09f, 1f, 0.78f)
                }
                for (cx in floatArrayOf(-0.36f, 0.36f)) {
                    tr.box(buf(MaterialId.CARDBOARD), cx, 0.40f, 0.04f, 0.68f, 0.14f, 0.66f, 1f, 0.90f)
                }
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.62f, -0.29f, 1.62f, 0.60f, 0.20f, 1f, 0.86f)
                for (ax in floatArrayOf(-0.75f, 0.75f)) {
                    tr.box(buf(MaterialId.BASEBOARD), ax, 0.46f, 0f, 0.15f, 0.42f, 0.74f, 1f, 0.84f)
                }
            }

            DecoPropKind.ARMCHAIR -> {
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.22f, 0f, 0.90f, 0.26f, 0.76f, 1f, 0.88f)
                tr.box(buf(MaterialId.CARDBOARD), 0f, 0.40f, 0.04f, 0.64f, 0.14f, 0.64f, 1f, 0.90f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.62f, -0.28f, 0.90f, 0.60f, 0.20f, 1f, 0.86f)
                for (ax in floatArrayOf(-0.39f, 0.39f)) {
                    tr.box(buf(MaterialId.BASEBOARD), ax, 0.46f, 0f, 0.14f, 0.42f, 0.72f, 1f, 0.84f)
                }
            }

            DecoPropKind.FRIDGE -> {
                tr.box(buf(MaterialId.CONCRETE), 0f, 0.48f, 0f, 0.62f, 0.88f, 0.58f, 1f, 0.96f)
                tr.box(buf(MaterialId.METAL), 0f, 0.48f, 0.31f, 0.58f, 0.82f, 0.05f, 1f, 0.92f)
                tr.box(buf(MaterialId.BASEBOARD), 0.22f, 0.64f, 0.34f, 0.05f, 0.28f, 0.05f, 1f, 0.8f)
            }

            DecoPropKind.COFFEE_TABLE -> {
                tr.box(buf(MaterialId.WOOD_TRIM), 0f, 0.40f, 0f, 0.98f, 0.06f, 0.58f, 1f, 0.92f)
                for (lx in floatArrayOf(-0.42f, 0.42f)) for (lz in floatArrayOf(-0.22f, 0.22f)) {
                    tr.box(buf(MaterialId.BASEBOARD), lx, 0.19f, lz, 0.06f, 0.38f, 0.06f, 1f, 0.82f)
                }
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.15f, 0f, 0.82f, 0.04f, 0.42f, 1f, 0.82f)
            }

            DecoPropKind.WATER_COOLER -> {
                tr.box(buf(MaterialId.CONCRETE), 0f, 0.50f, 0f, 0.40f, 1.00f, 0.40f, 1f, 0.96f)
                tr.box(buf(MaterialId.METAL), 0f, 0.74f, 0.19f, 0.30f, 0.26f, 0.05f, 1f, 0.86f)
                tr.box(buf(MaterialId.LAMP_STABLE), 0f, 1.24f, 0f, 0.32f, 0.48f, 0.32f, 1f, 0.95f)
            }

            DecoPropKind.COT -> {
                for (lx in floatArrayOf(-0.56f, 0f, 0.56f)) {
                    tr.box(buf(MaterialId.PIPE_RUST), lx, 0.18f, -0.24f, 0.05f, 0.36f, 0.05f, 1f, 0.8f)
                    tr.box(buf(MaterialId.PIPE_RUST), lx, 0.18f, 0.24f, 0.05f, 0.36f, 0.05f, 1f, 0.8f)
                }
                tr.box(buf(MaterialId.CARDBOARD), 0f, 0.36f, 0f, 1.48f, 0.06f, 0.68f, 1f, 0.88f)
                tr.box(buf(MaterialId.BASEBOARD), 0.38f, 0.42f, 0f, 0.52f, 0.10f, 0.64f, 1f, 0.78f)
            }

            DecoPropKind.CABINET -> {
                tr.box(buf(MaterialId.METAL), 0f, 0.66f, 0f, 0.56f, 1.32f, 0.64f, 0.9f, 0.88f)
                for (y in floatArrayOf(0.24f, 0.66f, 1.06f)) {
                    tr.box(buf(MaterialId.PIPE_RUST), 0f, y, 0.34f, 0.48f, 0.30f, 0.06f, 1f, 0.92f)
                }
            }

            DecoPropKind.RACK -> {
                for (px in floatArrayOf(-0.66f, 0.66f)) for (pz in floatArrayOf(-0.24f, 0.24f)) {
                    tr.box(buf(MaterialId.PIPE_RUST), px, 0.90f, pz, 0.06f, 1.80f, 0.06f, 1f, 0.8f)
                }
                for (sy in floatArrayOf(0.24f, 0.90f, 1.56f)) {
                    tr.box(buf(MaterialId.METAL), 0f, sy, 0f, 1.40f, 0.05f, 0.54f, 0.9f, 0.9f)
                }
                tr.box(buf(MaterialId.CARDBOARD), -0.34f, 0.44f, 0f, 0.42f, 0.36f, 0.36f, 1f, 0.95f)
                tr.box(buf(MaterialId.CRATE_WOOD), 0.28f, 1.08f, 0f, 0.40f, 0.32f, 0.34f, 1f, 0.94f)
            }

            DecoPropKind.LOCKER -> {
                tr.box(buf(MaterialId.METAL), 0f, 0.90f, 0f, 0.78f, 1.80f, 0.46f, 0.9f, 0.86f)
                tr.box(buf(MaterialId.BASEBOARD), -0.19f, 0.90f, 0.24f, 0.34f, 1.66f, 0.03f, 1f, 0.8f)
                tr.box(buf(MaterialId.BASEBOARD), 0.19f, 0.90f, 0.24f, 0.34f, 1.66f, 0.03f, 1f, 0.8f)
            }

            DecoPropKind.DESK -> {
                tr.box(buf(MaterialId.WOOD_TRIM), 0f, 0.74f, 0f, 1.38f, 0.07f, 0.70f, 1.1f, 0.96f)
                for (lx in floatArrayOf(-0.62f, 0.62f)) for (lz in floatArrayOf(-0.28f, 0.28f)) {
                    tr.box(buf(MaterialId.BASEBOARD), lx, 0.35f, lz, 0.07f, 0.70f, 0.07f, 1f, 0.82f)
                }
                // Classic retro CRT monitor
                tr.box(buf(MaterialId.CONCRETE), -0.24f, 0.94f, -0.06f, 0.38f, 0.34f, 0.34f, 1f, 0.90f)
                tr.box(buf(MaterialId.BASEBOARD), -0.24f, 0.95f, 0.115f, 0.30f, 0.24f, 0.03f, 1f, 0.35f)
            }

            DecoPropKind.CHAIR -> {
                tr.box(buf(MaterialId.METAL), 0f, 0.06f, 0f, 0.44f, 0.05f, 0.44f, 1f, 0.75f)
                tr.box(buf(MaterialId.METAL), 0f, 0.25f, 0f, 0.08f, 0.36f, 0.08f, 1f, 0.82f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.46f, 0f, 0.46f, 0.08f, 0.44f, 1f, 0.86f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.78f, -0.20f, 0.42f, 0.38f, 0.07f, 1f, 0.86f)
            }

            DecoPropKind.CRATE -> {
                tr.box(buf(MaterialId.CRATE_WOOD), 0f, 0.34f, 0f, 0.72f, 0.68f, 0.72f, 1.2f, 0.94f)
                tr.box(buf(MaterialId.WOOD_TRIM), 0f, 0.66f, 0f, 0.78f, 0.08f, 0.78f, 1.2f, 0.90f)
            }

            DecoPropKind.BARREL -> {
                tr.box(buf(MaterialId.PIPE_RUST), 0f, 0.46f, 0f, 0.58f, 0.92f, 0.58f, 1.1f, 0.88f)
                for (ry in floatArrayOf(0.10f, 0.46f, 0.82f)) {
                    tr.box(buf(MaterialId.BASEBOARD), 0f, ry, 0f, 0.62f, 0.06f, 0.62f, 1.1f, 0.80f)
                }
            }

            DecoPropKind.EXTINGUISHER -> {
                tr.box(buf(MaterialId.TOOLBOX_RED), 0f, 0.28f, 0f, 0.24f, 0.56f, 0.24f, 1.2f, 0.95f)
                tr.box(buf(MaterialId.METAL), 0f, 0.62f, 0f, 0.09f, 0.14f, 0.09f, 1f, 0.90f)
                tr.box(buf(MaterialId.METAL), -0.14f, 0.42f, 0f, 0.04f, 0.34f, 0.04f, 1f, 0.85f)
            }

            DecoPropKind.BARRICADE -> {
                val w = p.width
                for (px in floatArrayOf(-w * 0.38f, w * 0.38f)) {
                    tr.box(buf(MaterialId.WOOD_TRIM), px, 0.52f, 0f, 0.12f, 1.04f, 0.12f, 1.2f, 0.85f)
                }
                for (py in floatArrayOf(0.28f, 0.58f, 0.88f)) {
                    tr.box(buf(MaterialId.BARRICADE_WOOD), 0f, py, 0.07f, w, 0.16f, 0.07f, 1.2f, 0.96f)
                }
            }

            DecoPropKind.BEACON -> {
                tr.box(buf(MaterialId.METAL), 0f, 0.36f, 0f, 0.26f, 0.72f, 0.26f, 1f, 0.86f)
                tr.box(buf(MaterialId.METAL), 0f, 0.78f, 0f, 0.09f, 0.92f, 0.09f, 1f, 0.86f)
                tr.box(buf(MaterialId.BEACON_GLOW), 0f, 1.28f, 0f, 0.30f, 0.30f, 0.30f, 1f, 1.0f)
            }

            DecoPropKind.FAKE_DOOR -> {
                val w = p.width
                val h = p.height
                tr.box(buf(MaterialId.WOOD_TRIM), 0f, h * 0.5f, 0f, w - 0.08f, h - 0.04f, 0.09f, 1f, 0.90f)
                tr.box(buf(MaterialId.BASEBOARD), -w * 0.5f + 0.04f, h * 0.5f, 0f, 0.07f, h, 0.14f, 1f, 0.82f)
                tr.box(buf(MaterialId.BASEBOARD), w * 0.5f - 0.04f, h * 0.5f, 0f, 0.07f, h, 0.14f, 1f, 0.82f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, h - 0.04f, 0f, w, 0.08f, 0.14f, 1f, 0.82f)
                tr.box(buf(MaterialId.LAMP_AMBER), w * 0.30f, h * 0.46f, 0.08f, 0.08f, 0.08f, 0.08f, 1f, 1.0f)
            }

            DecoPropKind.PILLAR -> {
                val h = Level0WorldGenerator.WALL_H
                tr.box(buf(MaterialId.WALLPAPER), 0f, h * 0.5f, 0f, 0.46f, h - 0.24f, 0.46f, 0.65f, 0.94f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.09f, 0f, 0.58f, 0.18f, 0.58f, 0.8f, 0.80f)
                tr.box(buf(MaterialId.BASEBOARD), 0f, h - 0.08f, 0f, 0.58f, 0.16f, 0.58f, 0.8f, 0.82f)
            }

            DecoPropKind.STAIRCASE -> {
                // Dark stairwell pit & concrete descending steps to Level 1 + EXIT sign
                tr.box(buf(MaterialId.BASEBOARD), 0f, 0.01f, 0f, 3.2f, 0.02f, 4.6f, 1f, 0.12f)
                for (i in 0 until 8) {
                    val mat = if (i % 2 == 0) MaterialId.CONCRETE else MaterialId.METAL
                    tr.box(buf(mat), 0f, 0.04f - i * 0.01f, -1.75f + i * 0.48f, 2.6f, 0.12f + (7 - i) * 0.06f, 0.48f, 0.9f, 0.82f - i * 0.06f)
                }
                for (sx in floatArrayOf(-1.42f, 1.42f)) {
                    tr.box(buf(MaterialId.CONCRETE), sx, 0.72f, 0f, 0.20f, 1.44f, 4.4f, 0.7f, 0.90f)
                }
                tr.box(buf(MaterialId.CONCRETE), 0f, 0.76f, -2.2f, 3.04f, 1.52f, 0.20f, 0.7f, 0.90f)
                // EXIT sign above stair entry
                val signY = Level0WorldGenerator.WALL_H * 0.82f
                tr.box(buf(MaterialId.METAL), 0f, signY, -2.18f, 1.15f, 0.42f, 0.12f, 1f, 0.85f)
                tr.box(buf(MaterialId.LAMP_STABLE), 0f, signY, -2.10f, 0.98f, 0.28f, 0.04f, 1f, 1.0f)
            }

            DecoPropKind.ANOMALY -> {
                val diamond = Transform(p.x, p.y + 0.85f, p.z, rotY = (PI * 0.25).toFloat(), tiltX = (PI * 0.22).toFloat(), tiltZ = (PI * 0.18).toFloat())
                diamond.box(buf(MaterialId.LAMP_RED), 0f, 0f, 0f, 0.62f, 0.62f, 0.62f, 1f, 1.0f)
            }

            DecoPropKind.EXIT_SIGN_FAKE -> {
                tr.box(buf(MaterialId.METAL), 0f, 0f, 0f, 0.72f, 0.28f, 0.09f, 1f, 0.85f)
                tr.box(buf(MaterialId.LAMP_STABLE), 0f, 0f, 0.05f, 0.60f, 0.19f, 0.03f, 1f, 1.0f)
            }
        }
    }
}
