package com.backrooms.vhs.world

import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * High-detail OpenGL ES 3.0 mesh builder for Level 1 (Habitable Zone).
 *
 * Key upgrades:
 * - True axis-aligned floor/ceiling stairwell cutouts so UP/DOWN stairs let you SEE straight into
 *   the neighboring floor (`isPortalPreview`) with a sealed inter-floor shaft collar (zero void gaps!).
 * - Real 16-step solid concrete staircases with dark risers, yellow anti-slip safety nosing strips,
 *   inclined concrete stringers, open steel tubular handrails with stanchions, and overhead exit signs.
 * - Baseboards along concrete walls, overhead structural beams & utility pipes, organic 12-vertex puddles,
 *   proper directional chevron arrows, and grounded multi-part industrial furniture (no floating slabs!).
 */
internal object Level1MeshBuilder {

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

        fun tri(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            vertex(x0, y0, z0, nx, ny, nz, u0, v0, ao0)
            vertex(x1, y1, z1, nx, ny, nz, u1, v1, ao1)
            vertex(x2, y2, z2, nx, ny, nz, u2, v2, ao2)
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

        fun boxRot(
            cx: Float, cy: Float, cz: Float,
            sx: Float, sy: Float, sz: Float,
            rotY: Float = 0f,
            ao: Float = 0.92f
        ) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            val c = cos(rotY); val s = sin(rotY)
            fun p(lx: Float, ly: Float, lz: Float): FloatArray =
                floatArrayOf(cx + lx * c + lz * s, cy + ly, cz - lx * s + lz * c)
            fun n(nx: Float, ny: Float, nz: Float): FloatArray =
                floatArrayOf(nx * c + nz * s, ny, -nx * s + nz * c)

            val f0 = p(-hx, -hy, hz); val f1 = p(hx, -hy, hz); val f2 = p(hx, hy, hz); val f3 = p(-hx, hy, hz); val fn = n(0f, 0f, 1f)
            quad(f0[0], f0[1], f0[2], 0f, 0f, ao * 0.90f, f1[0], f1[1], f1[2], 1f, 0f, ao * 0.90f, f2[0], f2[1], f2[2], 1f, 1f, ao, f3[0], f3[1], f3[2], 0f, 1f, ao, fn[0], fn[1], fn[2])
            val b0 = p(hx, -hy, -hz); val b1 = p(-hx, -hy, -hz); val b2 = p(-hx, hy, -hz); val b3 = p(hx, hy, -hz); val bn = n(0f, 0f, -1f)
            quad(b0[0], b0[1], b0[2], 0f, 0f, ao * 0.90f, b1[0], b1[1], b1[2], 1f, 0f, ao * 0.90f, b2[0], b2[1], b2[2], 1f, 1f, ao, b3[0], b3[1], b3[2], 0f, 1f, ao, bn[0], bn[1], bn[2])
            val r0 = p(hx, -hy, hz); val r1 = p(hx, -hy, -hz); val r2 = p(hx, hy, -hz); val r3 = p(hx, hy, hz); val rn = n(1f, 0f, 0f)
            quad(r0[0], r0[1], r0[2], 0f, 0f, ao * 0.90f, r1[0], r1[1], r1[2], 1f, 0f, ao * 0.90f, r2[0], r2[1], r2[2], 1f, 1f, ao, r3[0], r3[1], r3[2], 0f, 1f, ao, rn[0], rn[1], rn[2])
            val l0 = p(-hx, -hy, -hz); val l1 = p(-hx, -hy, hz); val l2 = p(-hx, hy, hz); val l3 = p(-hx, hy, -hz); val ln = n(-1f, 0f, 0f)
            quad(l0[0], l0[1], l0[2], 0f, 0f, ao * 0.90f, l1[0], l1[1], l1[2], 1f, 0f, ao * 0.90f, l2[0], l2[1], l2[2], 1f, 1f, ao, l3[0], l3[1], l3[2], 0f, 1f, ao, ln[0], ln[1], ln[2])
            val t0 = p(-hx, hy, hz); val t1 = p(hx, hy, hz); val t2 = p(hx, hy, -hz); val t3 = p(-hx, hy, -hz)
            quad(t0[0], t0[1], t0[2], 0f, 0f, ao, t1[0], t1[1], t1[2], 1f, 0f, ao, t2[0], t2[1], t2[2], 1f, 1f, ao, t3[0], t3[1], t3[2], 0f, 1f, ao, 0f, 1f, 0f)
            val d0 = p(-hx, -hy, -hz); val d1 = p(hx, -hy, -hz); val d2 = p(hx, -hy, hz); val d3 = p(-hx, -hy, hz)
            quad(d0[0], d0[1], d0[2], 0f, 0f, ao * 0.72f, d1[0], d1[1], d1[2], 1f, 0f, ao * 0.72f, d2[0], d2[1], d2[2], 1f, 1f, ao * 0.72f, d3[0], d3[1], d3[2], 0f, 1f, ao * 0.72f, 0f, -1f, 0f)
        }

        /** Inclined box oriented in stair-local coordinates along the pitch between (0, y0, z0) and (0, y1, z1). */
        fun slopedBeam(
            wx: Float, wz: Float, rotY: Float,
            lx: Float, thicknessX: Float, thicknessY: Float,
            y0: Float, z0: Float, y1: Float, z1: Float,
            ao: Float = 0.88f
        ) {
            val dy = y1 - y0
            val dz = z1 - z0
            val len = hypot(dy, dz)
            if (len < 0.05f) return
            val ty = dy / len
            val tz = dz / len
            // Normal perpendicular to slope in local YZ plane
            val nyLocal = tz
            val nzLocal = -ty
            val hX = thicknessX * 0.5f
            val hY = thicknessY * 0.5f
            val c = cos(rotY); val s = sin(rotY)

            fun worldPt(x: Float, y: Float, z: Float) = floatArrayOf(wx + x * c + z * s, y, wz - x * s + z * c)
            fun worldDir(nx: Float, ny: Float, nz: Float) = floatArrayOf(nx * c + nz * s, ny, -nx * s + nz * c)

            val p00 = worldPt(lx - hX, y0 - hY * nyLocal, z0 - hY * nzLocal)
            val p10 = worldPt(lx + hX, y0 - hY * nyLocal, z0 - hY * nzLocal)
            val p11 = worldPt(lx + hX, y0 + hY * nyLocal, z0 + hY * nzLocal)
            val p01 = worldPt(lx - hX, y0 + hY * nyLocal, z0 + hY * nzLocal)

            val q00 = worldPt(lx - hX, y1 - hY * nyLocal, z1 - hY * nzLocal)
            val q10 = worldPt(lx + hX, y1 - hY * nyLocal, z1 - hY * nzLocal)
            val q11 = worldPt(lx + hX, y1 + hY * nyLocal, z1 + hY * nzLocal)
            val q01 = worldPt(lx - hX, y1 + hY * nyLocal, z1 + hY * nzLocal)

            val nTop = worldDir(0f, nyLocal, nzLocal)
            val nBot = worldDir(0f, -nyLocal, -nzLocal)
            val nLeft = worldDir(-1f, 0f, 0f)
            val nRight = worldDir(1f, 0f, 0f)

            // Top face
            quad(p01[0], p01[1], p01[2], 0f, 0f, ao, p11[0], p11[1], p11[2], 1f, 0f, ao, q11[0], q11[1], q11[2], 1f, 1f, ao, q01[0], q01[1], q01[2], 0f, 1f, ao, nTop[0], nTop[1], nTop[2])
            // Bottom face
            quad(p10[0], p10[1], p10[2], 0f, 0f, ao * 0.72f, p00[0], p00[1], p00[2], 1f, 0f, ao * 0.72f, q00[0], q00[1], q00[2], 1f, 1f, ao * 0.72f, q10[0], q10[1], q10[2], 0f, 1f, ao * 0.72f, nBot[0], nBot[1], nBot[2])
            // Left face
            quad(p00[0], p00[1], p00[2], 0f, 0f, ao * 0.88f, p01[0], p01[1], p01[2], 1f, 0f, ao * 0.88f, q01[0], q01[1], q01[2], 1f, 1f, ao * 0.88f, q00[0], q00[1], q00[2], 0f, 1f, ao * 0.88f, nLeft[0], nLeft[1], nLeft[2])
            // Right face
            quad(p11[0], p11[1], p11[2], 0f, 0f, ao * 0.88f, p10[0], p10[1], p10[2], 1f, 0f, ao * 0.88f, q10[0], q10[1], q10[2], 1f, 1f, ao * 0.88f, q11[0], q11[1], q11[2], 0f, 1f, ao * 0.88f, nRight[0], nRight[1], nRight[2])
        }

        fun toBatch(mat: MaterialId) = CpuMeshBatch(mat, data.copyOf(size), size / MeshBuilder.FLOATS_PER_VERTEX)
    }

    fun buildChunkMeshes(chunk: Chunk): List<CpuMeshBatch> {
        val bufs = EnumMap<MaterialId, VBuf>(MaterialId::class.java)
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(1024) }

        val floorMat = when (chunk.floor) {
            -1 -> MaterialId.FLOOR_L1_DARK
            1 -> MaterialId.FLOOR_L1_UPPER
            else -> MaterialId.FLOOR_L1_MAIN
        }
        val wallMat = when (chunk.floor) {
            -1 -> MaterialId.CONCRETE_DARK
            1 -> MaterialId.CONCRETE_UPPER
            else -> MaterialId.CONCRETE
        }

        val h = Level1FloorProfile.WALL_H
        val wallT = Level1FloorProfile.WALL_T
        val doorW = Level1FloorProfile.DOOR_W
        val doorH = Level1FloorProfile.DOOR_H
        val wx0 = chunk.chunkX * Chunk.CHUNK_WORLD_SIZE
        val wz0 = chunk.chunkZ * Chunk.CHUNK_WORLD_SIZE
        val wx1 = wx0 + Chunk.CHUNK_WORLD_SIZE
        val wz1 = wz0 + Chunk.CHUNK_WORLD_SIZE

        // Determine axis-aligned stairwell cutout so you can literally SEE the connected floor!
        val portal = chunk.stairPortal
        val cutFloorHole = portal != null && !portal.isUp
        val cutCeilHole = portal != null && portal.isUp
        val hole = portal?.holeBounds()

        // 1. Floor slab (cut cleanly around DOWN stairwell shaft)
        val fBuf = buf(floorMat)
        if (cutFloorHole && hole != null) {
            emitSlabWithHole(fBuf, wx0, wz0, wx1, wz1, 0f, upFacing = true, hole = hole, tileScale = 0.4f, ao = 0.96f)
        } else {
            emitTiledSlabRect(fBuf, wx0, wz0, wx1, wz1, 0f, upFacing = true, tileScale = 0.4f, ao = 0.96f)
        }

        // 2. Ceiling slab (cut cleanly around UP stairwell shaft)
        val cBuf = buf(wallMat)
        if (cutCeilHole && hole != null) {
            emitSlabWithHole(cBuf, wx0, wz0, wx1, wz1, h, upFacing = false, hole = hole, tileScale = 0.4f, ao = 0.80f)
        } else {
            emitTiledSlabRect(cBuf, wx0, wz0, wx1, wz1, h, upFacing = false, tileScale = 0.4f, ao = 0.80f)
        }

        // 3. Concrete walls with grounded dark baseboards & framed doorways with lintels
        val wBuf = buf(wallMat)
        val baseBuf = buf(MaterialId.CONCRETE_DARK)
        val trimBuf = buf(MaterialId.WOOD_TRIM)
        for (seg in chunk.warpedWalls) {
            val dx = seg.bx - seg.ax
            val dz = seg.bz - seg.az
            val len = hypot(dx, dz)
            if (len < 0.05f) continue
            val yaw = -atan2(dz, dx)
            val mx = (seg.ax + seg.bx) * 0.5f
            val mz = (seg.az + seg.bz) * 0.5f

            if (seg.type != WallType.DOORWAY) {
                wBuf.boxRot(mx, h * 0.5f, mz, len + wallT * 0.5f, h, wallT, yaw, 0.92f)
                // Grounded dark concrete baseboard along bottom of every wall
                baseBuf.boxRot(mx, 0.09f, mz, len + wallT * 0.5f, 0.18f, wallT + 0.05f, yaw, 0.80f)
            } else {
                val dw = minOf(doorW, len * 0.72f)
                val sideLen = ((len - dw) * 0.5f).coerceAtLeast(0.05f)
                val ux = dx / len; val uz = dz / len
                val leftX = seg.ax + ux * sideLen * 0.5f
                val leftZ = seg.az + uz * sideLen * 0.5f
                val rightX = seg.bx - ux * sideLen * 0.5f
                val rightZ = seg.bz - uz * sideLen * 0.5f
                wBuf.boxRot(leftX, h * 0.5f, leftZ, sideLen + wallT * 0.35f, h, wallT, yaw, 0.90f)
                wBuf.boxRot(rightX, h * 0.5f, rightZ, sideLen + wallT * 0.35f, h, wallT, yaw, 0.90f)
                baseBuf.boxRot(leftX, 0.09f, leftZ, sideLen + wallT * 0.35f, 0.18f, wallT + 0.05f, yaw, 0.80f)
                baseBuf.boxRot(rightX, 0.09f, rightZ, sideLen + wallT * 0.35f, 0.18f, wallT + 0.05f, yaw, 0.80f)
                val lh = h - doorH
                if (lh > 0.04f) {
                    wBuf.boxRot(mx, doorH + lh * 0.5f, mz, dw + wallT * 0.4f, lh, wallT, yaw, 0.88f)
                }
                trimBuf.boxRot(mx - ux * dw * 0.5f, doorH * 0.5f, mz - uz * dw * 0.5f, 0.08f, doorH, wallT + 0.06f, yaw, 0.86f)
                trimBuf.boxRot(mx + ux * dw * 0.5f, doorH * 0.5f, mz + uz * dw * 0.5f, 0.08f, doorH, wallT + 0.06f, yaw, 0.86f)
                trimBuf.boxRot(mx, doorH, mz, dw + 0.14f, 0.08f, wallT + 0.06f, yaw, 0.86f)
            }
        }

        // 4. Ceiling fluorescent fixtures with dark metal reflector frame & dual tubes
        val frameBuf = buf(MaterialId.METAL)
        val tubeOnBuf = buf(MaterialId.LAMP_EMISSIVE)
        val tubeOffBuf = buf(MaterialId.HAZMAT_DARK)
        for (fx in chunk.fixtures) {
            frameBuf.boxRot(fx.x, fx.y + 0.02f, fx.z, 1.85f, 0.08f, 0.46f, 0f, 0.82f)
            val tb = if (fx.state == FixtureState.OFF) tubeOffBuf else tubeOnBuf
            tb.boxRot(fx.x, fx.y - 0.02f, fx.z - 0.10f, 1.66f, 0.05f, 0.07f, 0f, 1.0f)
            tb.boxRot(fx.x, fx.y - 0.02f, fx.z + 0.10f, 1.66f, 0.05f, 0.07f, 0f, 1.0f)
        }

        // 5. Detailed architecture, props, puddles, arrows, furniture, NPC & bidirectional stairwell
        for (d in chunk.level1Decos) {
            when (d.kind) {
                Level1DecoKind.CEILING_BEAM -> {
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, d.y, d.z, d.sx, d.sy, d.sz, d.rotY, 0.82f)
                }
                Level1DecoKind.CEILING_PIPE -> {
                    buf(MaterialId.PIPE_RUST).boxRot(d.x, d.y, d.z, d.sx, d.sy, d.sz, d.rotY, 0.84f)
                }
                Level1DecoKind.BOLLARD -> {
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, 0.06f, d.z, 0.30f, 0.12f, 0.30f, 0f, 0.86f)
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x, 0.48f, d.z, 0.18f, 0.72f, 0.18f, 0f, 0.98f)
                    buf(MaterialId.METAL).boxRot(d.x, 0.86f, d.z, 0.20f, 0.08f, 0.20f, 0f, 0.90f)
                    buf(MaterialId.HAZMAT_DARK).boxRot(d.x, 0.56f, d.z, 0.19f, 0.12f, 0.19f, 0f, 0.92f)
                }
                Level1DecoKind.PUDDLE -> {
                    emitOrganicPuddle(buf(MaterialId.PUDDLE), d.x, d.y, d.z, d.sx, d.sz, d.rotY)
                }
                Level1DecoKind.LITTER -> {
                    buildFloorLitter(bufs, d.x, d.y, d.z, d.rotY, d.sy.toInt(), d.sx)
                }
                Level1DecoKind.CAMP_TABLE -> {
                    buildCampTable(bufs, d.x, d.z, d.rotY)
                }
                Level1DecoKind.CAMP_MAT -> {
                    buf(MaterialId.HAZMAT_DARK).boxRot(d.x, d.y, d.z, d.sx, 0.02f, d.sz, d.rotY, 0.80f)
                    buf(MaterialId.CARDBOARD).boxRot(d.x, d.y + 0.008f, d.z, d.sx - 0.35f, 0.015f, d.sz - 0.35f, d.rotY, 0.76f)
                }
                Level1DecoKind.PARK_STRIPE -> {
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x, d.y, d.z, d.sx, 0.015f, d.sz, d.rotY, 1.0f)
                }
                Level1DecoKind.DRIVE_ARROW -> {
                    emitLaneArrow(buf(MaterialId.DRIVE_ARROW), d.x, d.y, d.z, d.rotY)
                }
                Level1DecoKind.CURB -> {
                    buf(MaterialId.CONCRETE_UPPER).boxRot(d.x, 0.075f, d.z, 1.75f, 0.15f, 0.26f, d.rotY, 0.88f)
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x - 0.58f, 0.10f, d.z, 0.22f, 0.11f, 0.27f, d.rotY, 1.0f)
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x + 0.58f, 0.10f, d.z, 0.22f, 0.11f, 0.27f, d.rotY, 1.0f)
                }
                Level1DecoKind.PILLAR_STRIPED -> {
                    buf(wallMat).boxRot(d.x, h * 0.5f, d.z, 0.72f, h, 0.72f, 0f, 0.92f)
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, 0.14f, d.z, 0.84f, 0.28f, 0.84f, 0f, 0.84f)
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, h - 0.14f, d.z, 0.90f, 0.28f, 0.90f, 0f, 0.80f)
                    // Alternating hazard safety bands around column chest height
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x, 0.78f, d.z, 0.75f, 0.18f, 0.75f, 0f, 1.0f)
                    buf(MaterialId.HAZMAT_DARK).boxRot(d.x, 0.96f, d.z, 0.75f, 0.14f, 0.75f, 0f, 0.95f)
                    buf(MaterialId.PARK_STRIPE).boxRot(d.x, 1.12f, d.z, 0.75f, 0.18f, 0.75f, 0f, 1.0f)
                }
                Level1DecoKind.PILLAR_PLAIN -> {
                    buf(wallMat).boxRot(d.x, h * 0.5f, d.z, 0.72f, h, 0.72f, 0f, 0.90f)
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, 0.14f, d.z, 0.84f, 0.28f, 0.84f, 0f, 0.82f)
                    buf(MaterialId.CONCRETE_DARK).boxRot(d.x, h - 0.14f, d.z, 0.90f, 0.28f, 0.90f, 0f, 0.80f)
                }
                Level1DecoKind.RACK -> buildIndustrialRack(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.PALLET -> buildCargoPallet(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.BLUE_CRATE -> buildBlueCrate(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.DESK -> buildOfficeDesk(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.GURNEY -> buildMedicalGurney(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.CHAIR -> buildOfficeChair(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.COT -> buildCampCot(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.BEACON -> buildTripodBeacon(bufs, d.x, d.z)
                Level1DecoKind.NPC -> {
                    // Rendered dynamically with smooth sitting/walking animation by Level1NpcModel
                }
                Level1DecoKind.STAIRCASE -> {
                    // Only draw the full staircase mesh on the ACTIVE floor (preview chunk leaves the hole open
                    // so both floors line up in a single clean physical stairwell with zero overlapping steps!)
                    if (!chunk.isPortalPreview) {
                        buildOpenShaftStaircase(bufs, d.x, d.z, d.rotY, d.isUpStair, hole)
                    }
                }
                Level1DecoKind.TRADER_TARP -> buildTraderTarp(bufs, d.x, d.y, d.z, d.sx, d.sz)
                Level1DecoKind.TRADER_SIGN -> buildTraderSign(bufs, d.x, d.y, d.z, d.rotY)
                Level1DecoKind.TRADER_BACKPACK -> buildTraderBackpack(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.TRADER_BARRICADE -> buildTraderBarricade(bufs, d.x, d.z, d.rotY)
                Level1DecoKind.LEVEL2_HATCH -> buildLevel2ServiceHatch(bufs, d.x, d.z, d.rotY)
            }
        }

        val out = ArrayList<CpuMeshBatch>(bufs.size)
        for ((mat, vb) in bufs) {
            if (vb.size > 0) out.add(vb.toBatch(mat))
        }
        return out
    }

    /** Emits a tiled axis-aligned horizontal slab quad grid for clean concrete texture scale. */
    private fun emitTiledSlabRect(
        vbuf: VBuf,
        x0: Float, z0: Float, x1: Float, z1: Float,
        y: Float, upFacing: Boolean, tileScale: Float, ao: Float
    ) {
        if (x1 - x0 < 0.02f || z1 - z0 < 0.02f) return
        val u0 = x0 * tileScale; val u1 = x1 * tileScale
        val v0 = z0 * tileScale; val v1 = z1 * tileScale
        if (upFacing) {
            vbuf.quad(x0, y, z0, u0, v0, ao, x0, y, z1, u0, v1, ao, x1, y, z1, u1, v1, ao, x1, y, z0, u1, v0, ao, 0f, 1f, 0f)
        } else {
            vbuf.quad(x0, y, z0, u0, v0, ao, x1, y, z0, u1, v0, ao, x1, y, z1, u1, v1, ao, x0, y, z1, u0, v1, ao, 0f, -1f, 0f)
        }
    }

    /** Splits a chunk slab cleanly into 4 razor-sharp border strips surrounding [hole]. */
    private fun emitSlabWithHole(
        vbuf: VBuf,
        x0: Float, z0: Float, x1: Float, z1: Float,
        y: Float, upFacing: Boolean,
        hole: StairHoleBounds, tileScale: Float, ao: Float
    ) {
        val hx0 = hole.minX.coerceIn(x0, x1)
        val hx1 = hole.maxX.coerceIn(x0, x1)
        val hz0 = hole.minZ.coerceIn(z0, z1)
        val hz1 = hole.maxZ.coerceIn(z0, z1)

        emitTiledSlabRect(vbuf, x0, z0, x1, hz0, y, upFacing, tileScale, ao)     // North strip
        emitTiledSlabRect(vbuf, x0, hz1, x1, z1, y, upFacing, tileScale, ao)     // South strip
        emitTiledSlabRect(vbuf, x0, hz0, hx0, hz1, y, upFacing, tileScale, ao)   // West strip
        emitTiledSlabRect(vbuf, hx1, hz0, x1, hz1, y, upFacing, tileScale, ao)   // East strip
    }

    /** Organic 16-vertex radial puddle polygon with polar UVs aligned to the 128x128 wet-rim/ripple texture. */
    private fun emitOrganicPuddle(vbuf: VBuf, cx: Float, y: Float, cz: Float, rx: Float, rz: Float, rotY: Float) {
        val segs = 16
        val c = cos(rotY); val s = sin(rotY)
        fun pt(i: Int): Triple<Float, Float, Pair<Float, Float>> {
            val ang = (i.toFloat() / segs) * (PI.toFloat() * 2f)
            val wobble = 0.80f + 0.18f * sin(ang * 3f + rotY) + 0.10f * cos(ang * 5f - rotY * 1.7f)
            val lx = cos(ang) * rx * wobble
            val lz = sin(ang) * rz * wobble
            val u = (0.5f + cos(ang) * 0.48f).coerceIn(0.01f, 0.99f)
            val v = (0.5f + sin(ang) * 0.48f).coerceIn(0.01f, 0.99f)
            return Triple(cx + lx * c + lz * s, cz - lx * s + lz * c, Pair(u, v))
        }
        for (i in 0 until segs) {
            val p0 = pt(i)
            val p1 = pt((i + 1) % segs)
            vbuf.tri(
                cx, y, cz, 0.5f, 0.5f, 0.92f,
                p1.first, y, p1.second, p1.third.first, p1.third.second, 0.96f,
                p0.first, y, p0.second, p0.third.first, p0.third.second, 0.96f,
                0f, 1f, 0f
            )
        }
    }

    /** Grounded abandoned floor debris: crumpled paper, flattened cardboard, empty cans, dark stains. */
    private fun buildFloorLitter(
        bufs: EnumMap<MaterialId, VBuf>,
        wx: Float, y: Float, wz: Float,
        rotY: Float, variant: Int, scale: Float
    ) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(128) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        when (variant) {
            0 -> { // Scattered crumpled paper sheets
                val paper = buf(MaterialId.CONCRETE_UPPER)
                paper.boxRot(wx, y, wz, 0.30f * scale, 0.014f, 0.22f * scale, rotY, 0.95f)
                val p2 = p(0.28f * scale, 0.14f * scale)
                paper.boxRot(p2.first, y + 0.004f, p2.second, 0.18f * scale, 0.020f, 0.18f * scale, rotY + 0.9f, 0.92f)
            }
            1 -> { // Flattened damp cardboard scrap
                val card = buf(MaterialId.CARDBOARD)
                card.boxRot(wx, y, wz, 0.62f * scale, 0.022f, 0.44f * scale, rotY, 0.88f)
                val p2 = p(0.18f * scale, -0.10f * scale)
                card.boxRot(p2.first, y + 0.018f, p2.second, 0.30f * scale, 0.020f, 0.24f * scale, rotY - 0.5f, 0.84f)
            }
            2 -> { // Tipped metal ration cans
                val tin = buf(MaterialId.METAL)
                val red = buf(MaterialId.TOOLBOX_RED)
                tin.boxRot(wx, y + 0.045f, wz, 0.09f * scale, 0.09f * scale, 0.15f * scale, rotY, 0.86f)
                val p2 = p(0.22f * scale, 0.08f * scale)
                red.boxRot(p2.first, y + 0.045f, p2.second, 0.09f * scale, 0.09f * scale, 0.14f * scale, rotY + 1.1f, 0.88f)
            }
            else -> { // Dark oil / dirt stain with tiny wood splinter
                val dark = buf(MaterialId.CONCRETE_DARK)
                val wood = buf(MaterialId.BARRICADE_WOOD)
                dark.boxRot(wx, y - 0.003f, wz, 0.72f * scale, 0.010f, 0.52f * scale, rotY, 0.72f)
                wood.boxRot(wx + 0.08f, y + 0.015f, wz, 0.48f * scale, 0.028f, 0.07f * scale, rotY + 0.4f, 0.82f)
            }
        }
    }

    /** Improvised merchant camp workbench table cluttered with clipboard, radio box, and bottles. */
    private fun buildCampTable(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val wood = buf(MaterialId.WOOD_TRIM)
        val steel = buf(MaterialId.METAL)
        val card = buf(MaterialId.CARDBOARD)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val blue = buf(MaterialId.CRATE_BLUE)
        val paper = buf(MaterialId.CONCRETE_UPPER)

        // Tabletop & steel frame legs
        wood.boxRot(wx, 0.76f, wz, 1.76f, 0.07f, 0.82f, rotY, 0.94f)
        for (lx in listOf(-0.80f, 0.80f)) {
            for (lz in listOf(-0.34f, 0.34f)) {
                val lp = p(lx, lz)
                steel.boxRot(lp.first, 0.37f, lp.second, 0.06f, 0.74f, 0.06f, rotY, 0.84f)
            }
        }
        // Under-table storage shelf + box
        wood.boxRot(wx, 0.22f, wz, 1.56f, 0.04f, 0.62f, rotY, 0.86f)
        val sb = p(-0.35f, 0f); card.boxRot(sb.first, 0.38f, sb.second, 0.48f, 0.28f, 0.40f, rotY + 0.08f, 0.90f)
        // Table clutter: manifest clipboard, portable radio, almond water bottles, tin box
        val cl = p(-0.08f, 0.16f); paper.boxRot(cl.first, 0.81f, cl.second, 0.28f, 0.02f, 0.34f, rotY - 0.18f, 0.98f)
        val rd = p(-0.56f, -0.10f); dark.boxRot(rd.first, 0.88f, rd.second, 0.32f, 0.18f, 0.20f, rotY + 0.25f, 0.90f)
        val ant = p(-0.68f, -0.10f); steel.boxRot(ant.first, 1.08f, ant.second, 0.02f, 0.28f, 0.02f, rotY, 0.92f)
        val b1 = p(0.46f, -0.12f); blue.boxRot(b1.first, 0.88f, b1.second, 0.10f, 0.18f, 0.10f, rotY, 0.96f)
        val b2 = p(0.60f, -0.04f); blue.boxRot(b2.first, 0.87f, b2.second, 0.09f, 0.16f, 0.09f, rotY, 0.96f)
        val bx = p(0.32f, 0.18f); card.boxRot(bx.first, 0.86f, bx.second, 0.26f, 0.13f, 0.22f, rotY + 0.12f, 0.92f)
    }

    /** Crisp painted parking-lane directional arrow (shaft + triangular arrowhead). */
    private fun emitLaneArrow(vbuf: VBuf, cx: Float, y: Float, cz: Float, rotY: Float) {
        val c = cos(rotY); val s = sin(rotY)
        fun pt(lx: Float, lz: Float) = Pair(cx + lx * c + lz * s, cz - lx * s + lz * c)
        // Shaft
        vbuf.boxRot(cx + 0.45f * s, y, cz + 0.45f * c, 0.36f, 0.015f, 1.55f, rotY, 0.96f)
        // Arrowhead pointing along local -Z
        val tip = pt(0f, -1.45f)
        val bl = pt(-0.78f, -0.25f)
        val br = pt(0.78f, -0.25f)
        vbuf.tri(tip.first, y + 0.008f, tip.second, 0.5f, 0f, 1f, br.first, y + 0.008f, br.second, 1f, 1f, 1f, bl.first, y + 0.008f, bl.second, 0f, 1f, 1f, 0f, 1f, 0f)
    }

    /** Open industrial steel shelving rack with 4 uprights, 4 shelf decks, cross-bracing & varied shelf cargo. */
    private fun buildIndustrialRack(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(512) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)

        val steel = buf(MaterialId.METAL)
        val wood = buf(MaterialId.BARRICADE_WOOD)
        val blue = buf(MaterialId.CRATE_BLUE)
        val card = buf(MaterialId.CARDBOARD)
        val crate = buf(MaterialId.CRATE_WOOD)

        // 4 vertical steel angle posts anchored cleanly at y = 0
        for (lx in listOf(-1.02f, 1.02f)) {
            for (lz in listOf(-0.32f, 0.32f)) {
                val pt = p(lx, lz)
                steel.boxRot(pt.first, 1.12f, pt.second, 0.07f, 2.24f, 0.07f, rotY, 0.84f)
            }
        }
        // 4 horizontal shelf decks + side tie bars
        for (sy in listOf(0.14f, 0.78f, 1.42f, 2.04f)) {
            wood.boxRot(wx, sy, wz, 2.08f, 0.05f, 0.68f, rotY, 0.88f)
            for (lx in listOf(-1.02f, 1.02f)) {
                val pt = p(lx, 0f)
                steel.boxRot(pt.first, sy, pt.second, 0.05f, 0.06f, 0.68f, rotY, 0.82f)
            }
        }
        // Varied cargo boxes resting squarely on shelves
        val b1 = p(-0.52f, 0.02f); blue.boxRot(b1.first, 0.37f, b1.second, 0.56f, 0.42f, 0.46f, rotY, 0.94f)
        val b2 = p(0.46f, -0.02f); crate.boxRot(b2.first, 0.40f, b2.second, 0.62f, 0.48f, 0.50f, rotY, 0.92f)
        val b3 = p(-0.35f, -0.02f); card.boxRot(b3.first, 1.00f, b3.second, 0.52f, 0.38f, 0.44f, rotY + 0.06f, 0.94f)
        val b4 = p(0.55f, 0.04f); blue.boxRot(b4.first, 1.02f, b4.second, 0.48f, 0.42f, 0.42f, rotY - 0.05f, 0.94f)
        val b5 = p(-0.58f, 0.0f); crate.boxRot(b5.first, 1.66f, b5.second, 0.54f, 0.42f, 0.46f, rotY, 0.92f)
        val b6 = p(0.32f, 0.02f); card.boxRot(b6.first, 1.64f, b6.second, 0.58f, 0.38f, 0.48f, rotY + 0.08f, 0.94f)
        val b7 = p(-0.18f, 0.0f); blue.boxRot(b7.first, 2.26f, b7.second, 0.52f, 0.38f, 0.44f, rotY - 0.04f, 0.96f)
    }

    /** Slatted wooden shipping pallet on 3 runner skids with stacked cargo crates. */
    private fun buildCargoPallet(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(512) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val wood = buf(MaterialId.WOOD_TRIM)
        val blue = buf(MaterialId.CRATE_BLUE)
        val card = buf(MaterialId.CARDBOARD)
        val crate = buf(MaterialId.CRATE_WOOD)

        // 3 bottom runner skids
        for (lz in listOf(-0.46f, 0f, 0.46f)) {
            val pt = p(0f, lz)
            wood.boxRot(pt.first, 0.05f, pt.second, 1.46f, 0.10f, 0.12f, rotY, 0.80f)
        }
        // Top slatted deck planks
        for (lx in listOf(-0.56f, -0.28f, 0f, 0.28f, 0.56f)) {
            val pt = p(lx, 0f)
            wood.boxRot(pt.first, 0.12f, pt.second, 0.22f, 0.04f, 1.12f, rotY, 0.88f)
        }
        // Stacked crates
        val c1 = p(-0.30f, -0.14f); blue.boxRot(c1.first, 0.40f, c1.second, 0.58f, 0.52f, 0.56f, rotY, 0.94f)
        val c2 = p(0.32f, 0.12f); crate.boxRot(c2.first, 0.36f, c2.second, 0.54f, 0.44f, 0.52f, rotY + 0.05f, 0.92f)
        val c3 = p(-0.26f, -0.10f); card.boxRot(c3.first, 0.84f, c3.second, 0.48f, 0.36f, 0.46f, rotY - 0.08f, 0.96f)
    }

    /** Ribbed blue industrial supply crate with straps & recessed lid. */
    private fun buildBlueCrate(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        buf(MaterialId.CRATE_BLUE).boxRot(wx, 0.32f, wz, 0.78f, 0.64f, 0.78f, rotY, 0.94f)
        buf(MaterialId.CRATE_BLUE).boxRot(wx, 0.67f, wz, 0.82f, 0.08f, 0.82f, rotY, 0.98f)
        buf(MaterialId.METAL).boxRot(wx, 0.35f, wz, 0.82f, 0.06f, 0.14f, rotY, 0.86f)
        buf(MaterialId.METAL).boxRot(wx, 0.35f, wz, 0.14f, 0.06f, 0.82f, rotY, 0.86f)
    }

    /** Grounded office desk with drawer pedestal, legs, CRT monitor, keyboard & PC tower. */
    private fun buildOfficeDesk(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(512) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val wood = buf(MaterialId.BARRICADE_WOOD)
        val metal = buf(MaterialId.METAL)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val screen = buf(MaterialId.CONCRETE_UPPER)

        // Desktop overhang
        wood.boxRot(wx, 0.72f, wz, 1.44f, 0.06f, 0.72f, rotY, 0.92f)
        // Left drawer cabinet
        val cab = p(-0.46f, 0f); wood.boxRot(cab.first, 0.35f, cab.second, 0.42f, 0.68f, 0.62f, rotY, 0.86f)
        // Drawer handles
        for (dy in listOf(0.20f, 0.40f, 0.56f)) {
            val hp = p(-0.46f, 0.32f); metal.boxRot(hp.first, dy, hp.second, 0.16f, 0.03f, 0.03f, rotY, 0.92f)
        }
        // Right steel legs + rear modesty panel
        val rl1 = p(0.64f, -0.28f); metal.boxRot(rl1.first, 0.35f, rl1.second, 0.06f, 0.69f, 0.06f, rotY, 0.84f)
        val rl2 = p(0.64f, 0.28f); metal.boxRot(rl2.first, 0.35f, rl2.second, 0.06f, 0.69f, 0.06f, rotY, 0.84f)
        val mod = p(0.18f, -0.26f); metal.boxRot(mod.first, 0.42f, mod.second, 0.88f, 0.46f, 0.04f, rotY, 0.80f)
        // CRT monitor + stand + glass + keyboard + tower
        val mon = p(-0.08f, -0.10f)
        metal.boxRot(mon.first, 0.77f, mon.second, 0.24f, 0.04f, 0.20f, rotY, 0.86f)
        screen.boxRot(mon.first, 0.96f, mon.second, 0.40f, 0.34f, 0.34f, rotY, 0.94f)
        val scr = p(-0.08f, 0.075f); dark.boxRot(scr.first, 0.97f, scr.second, 0.32f, 0.24f, 0.02f, rotY, 0.95f)
        val kb = p(-0.08f, 0.19f); dark.boxRot(kb.first, 0.76f, kb.second, 0.38f, 0.025f, 0.14f, rotY, 0.92f)
        val tower = p(0.46f, -0.06f); metal.boxRot(tower.first, 0.94f, tower.second, 0.20f, 0.42f, 0.40f, rotY, 0.88f)
    }

    /** Grounded wheeled medical gurney (4 legs + wheels, lower tray, padded mattress & pillow). */
    private fun buildMedicalGurney(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(512) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val steel = buf(MaterialId.METAL)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val sheet = buf(MaterialId.CONCRETE_UPPER)

        // 4 legs + caster wheels grounded at y = 0
        for (lx in listOf(-0.74f, 0.74f)) {
            for (lz in listOf(-0.30f, 0.30f)) {
                val pt = p(lx, lz)
                dark.boxRot(pt.first, 0.055f, pt.second, 0.09f, 0.11f, 0.09f, rotY, 0.80f)
                steel.boxRot(pt.first, 0.36f, pt.second, 0.055f, 0.52f, 0.055f, rotY, 0.86f)
            }
        }
        steel.boxRot(wx, 0.28f, wz, 1.48f, 0.04f, 0.60f, rotY, 0.82f) // Lower shelf
        steel.boxRot(wx, 0.62f, wz, 1.80f, 0.08f, 0.78f, rotY, 0.88f) // Deck frame
        sheet.boxRot(wx, 0.72f, wz, 1.72f, 0.12f, 0.72f, rotY, 0.96f) // Mattress
        val pil = p(-0.62f, 0f); sheet.boxRot(pil.first, 0.82f, pil.second, 0.34f, 0.10f, 0.56f, rotY, 0.98f)
    }

    /** Grounded 4-legged office chair with seat cushion, uprights & backrest. */
    private fun buildOfficeChair(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val steel = buf(MaterialId.METAL)
        val dark = buf(MaterialId.HAZMAT_DARK)

        for (lx in listOf(-0.20f, 0.20f)) {
            for (lz in listOf(-0.19f, 0.19f)) {
                val pt = p(lx, lz)
                steel.boxRot(pt.first, 0.21f, pt.second, 0.04f, 0.42f, 0.04f, rotY, 0.82f)
            }
        }
        dark.boxRot(wx, 0.44f, wz, 0.46f, 0.07f, 0.44f, rotY, 0.90f)
        for (lx in listOf(-0.16f, 0.16f)) {
            val up = p(lx, -0.20f); steel.boxRot(up.first, 0.66f, up.second, 0.04f, 0.44f, 0.04f, rotY, 0.84f)
        }
        val back = p(0f, -0.20f); dark.boxRot(back.first, 0.78f, back.second, 0.42f, 0.28f, 0.06f, rotY, 0.92f)
    }

    /** Grounded 4-legged camp cot with olive canvas, pillow & folded blanket. */
    private fun buildCampCot(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val steel = buf(MaterialId.METAL)
        val fabric = buf(MaterialId.BARRICADE_WOOD)
        val pillow = buf(MaterialId.CONCRETE_UPPER)
        val blanket = buf(MaterialId.NPC_SUIT)

        for (lx in listOf(-0.62f, 0.62f)) {
            for (lz in listOf(-0.30f, 0.30f)) {
                val pt = p(lx, lz)
                steel.boxRot(pt.first, 0.19f, pt.second, 0.045f, 0.38f, 0.045f, rotY, 0.82f)
            }
        }
        steel.boxRot(wx, 0.38f, wz, 1.50f, 0.05f, 0.70f, rotY, 0.84f)
        fabric.boxRot(wx, 0.43f, wz, 1.44f, 0.08f, 0.64f, rotY, 0.92f)
        val pil = p(-0.50f, 0f); pillow.boxRot(pil.first, 0.51f, pil.second, 0.32f, 0.10f, 0.50f, rotY, 0.98f)
        val blk = p(0.36f, 0f); blanket.boxRot(blk.first, 0.50f, blk.second, 0.48f, 0.09f, 0.60f, rotY, 0.92f)
    }

    /** Settlement warm tripod lantern beacon. */
    private fun buildTripodBeacon(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val steel = buf(MaterialId.METAL)
        val glow = buf(MaterialId.BEACON_GLOW)
        steel.boxRot(wx, 0.04f, wz, 0.62f, 0.08f, 0.62f, 0f, 0.82f)
        steel.boxRot(wx, 0.56f, wz, 0.09f, 1.02f, 0.09f, 0f, 0.86f)
        glow.boxRot(wx, 1.24f, wz, 0.28f, 0.38f, 0.28f, 0f, 1.0f)
        steel.boxRot(wx, 1.46f, wz, 0.40f, 0.06f, 0.40f, 0f, 0.88f)
        for (ox in listOf(-0.17f, 0.17f)) {
            for (oz in listOf(-0.17f, 0.17f)) {
                steel.boxRot(wx + ox, 1.24f, wz + oz, 0.03f, 0.42f, 0.03f, 0f, 0.88f)
            }
        }
    }

    /** Detailed friendly settlement merchant/guide NPC silhouette. */
    private fun buildNpcFigure(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)
        val suit = buf(MaterialId.NPC_SUIT)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val skin = buf(MaterialId.NPC_SKIN)
        val vest = buf(MaterialId.BARRICADE_WOOD)

        // Boots & separated legs
        for (lx in listOf(-0.11f, 0.11f)) {
            val lp = p(lx, 0f)
            dark.boxRot(lp.first, 0.07f, lp.second, 0.14f, 0.14f, 0.22f, rotY, 0.86f)
            suit.boxRot(lp.first, 0.44f, lp.second, 0.15f, 0.62f, 0.16f, rotY, 0.92f)
        }
        // Torso + utility vest + backpack
        suit.boxRot(wx, 1.04f, wz, 0.46f, 0.58f, 0.26f, rotY, 0.96f)
        vest.boxRot(wx, 1.02f, wz, 0.48f, 0.42f, 0.28f, rotY, 0.92f)
        val pack = p(0f, -0.22f); vest.boxRot(pack.first, 1.08f, pack.second, 0.34f, 0.44f, 0.16f, rotY, 0.86f)
        // Arms
        val la = p(-0.30f, 0.02f); suit.boxRot(la.first, 1.00f, la.second, 0.13f, 0.52f, 0.14f, rotY, 0.92f)
        val ra = p(0.30f, 0.08f); suit.boxRot(ra.first, 1.02f, ra.second, 0.13f, 0.50f, 0.14f, rotY, 0.94f)
        // Neck, head & dark cap
        skin.boxRot(wx, 1.38f, wz, 0.14f, 0.10f, 0.14f, rotY, 0.95f)
        skin.boxRot(wx, 1.54f, wz, 0.26f, 0.26f, 0.26f, rotY, 0.98f)
        dark.boxRot(wx, 1.68f, wz, 0.28f, 0.10f, 0.30f, rotY, 0.92f)
        val brim = p(0f, 0.14f); dark.boxRot(brim.first, 1.64f, brim.second, 0.24f, 0.03f, 0.14f, rotY, 0.90f)
    }

    /**
     * Real 16-step open-shaft bidirectional concrete staircase connecting adjacent floors (-4.8m / +4.8m).
     * Features:
     * - Solid connected concrete treads + risers spanning the exact 4.8m floor height
     * - Bright yellow anti-slip step nosing strips
     * - Twin inclined concrete stringers + open tubular steel handrails with vertical posts
     * - Vertical concrete shaft collar bridging the 1.7m inter-floor slab (zero outside void seam!)
     * - Overhead emissive UP (cyan) / DOWN (green) portal sign with completely UNOBSTRUCTED sightline!
     */
    private fun buildOpenShaftStaircase(
        bufs: EnumMap<MaterialId, VBuf>,
        wx: Float,
        wz: Float,
        rotY: Float,
        isUp: Boolean,
        hole: StairHoleBounds?
    ) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(1024) }
        val c = cos(rotY); val s = sin(rotY)
        fun p(lx: Float, lz: Float) = Pair(wx + lx * c + lz * s, wz - lx * s + lz * c)

        val steps = 16
        val rampLen = 7.20f
        val halfLen = rampLen * 0.5f // 3.60m
        val stepDepth = rampLen / steps // 0.45m
        val stepWidth = 3.00f
        val totalRise = Level1FloorProfile.FLOOR_STEP_Y // 4.80m
        val stepRise = totalRise / steps // 0.30m

        val treadBuf = buf(MaterialId.CONCRETE_UPPER)
        val riserBuf = buf(MaterialId.CONCRETE_DARK)
        val stripeBuf = buf(MaterialId.PARK_STRIPE)
        val steelBuf = buf(MaterialId.METAL)
        val signBuf = buf(if (isUp) MaterialId.STAIR_SIGN_UP else MaterialId.STAIR_SIGN_DOWN)

        // 1. 16 solid concrete steps (tread + closed riser + yellow safety nosing)
        for (i in 0 until steps) {
            val zCenter = halfLen - (i + 0.5f) * stepDepth
            val topY = if (isUp) (i + 1) * stepRise else -(i + 1) * stepRise
            val botY = if (isUp) i * stepRise - 0.14f else -i * stepRise - stepRise - 0.14f
            val hStep = (topY - botY).coerceAtLeast(stepRise)
            val centerY = topY - hStep * 0.5f

            val sp = p(0f, zCenter)
            treadBuf.boxRot(sp.first, topY - 0.04f, sp.second, stepWidth, 0.08f, stepDepth + 0.03f, rotY, 0.95f)
            riserBuf.boxRot(sp.first, centerY, sp.second, stepWidth, hStep, stepDepth + 0.01f, rotY, 0.84f)

            // Anti-slip yellow nosing strip on front lip of every step
            val noseZ = zCenter + stepDepth * 0.46f
            val np = p(0f, noseZ)
            stripeBuf.boxRot(np.first, topY + 0.006f, np.second, stepWidth - 0.08f, 0.02f, 0.06f, rotY, 1.0f)
        }

        // 2. Twin inclined concrete stringers supporting both sides of the stair flight
        val endY = if (isUp) totalRise else -totalRise
        for (side in listOf(-1.58f, 1.58f)) {
            riserBuf.slopedBeam(wx, wz, rotY, side, 0.18f, 0.42f, -0.05f, halfLen, endY - 0.05f, -halfLen, 0.86f)
            // Open steel tubular handrails (top rail + mid rail + vertical stanchions every 3 steps)
            steelBuf.slopedBeam(wx, wz, rotY, side, 0.07f, 0.07f, 1.00f, halfLen, endY + 1.00f, -halfLen, 0.92f)
            steelBuf.slopedBeam(wx, wz, rotY, side, 0.045f, 0.045f, 0.58f, halfLen, endY + 0.58f, -halfLen, 0.86f)

            for (postIdx in 0..steps step 3) {
                val frac = postIdx.toFloat() / steps
                val pz = halfLen - frac * rampLen
                val baseY = frac * endY
                val pp = p(side, pz)
                steelBuf.boxRot(pp.first, baseY + 0.52f, pp.second, 0.06f, 1.04f, 0.06f, rotY, 0.88f)
            }
        }

        // 3. Protective railing guard around the sides of the stairwell floor opening (for DOWN stairs)
        if (!isUp) {
            for (side in listOf(-1.72f, 1.72f)) {
                val rp = p(side, 0f)
                steelBuf.boxRot(rp.first, 0.98f, rp.second, 0.08f, 0.08f, rampLen + 0.5f, rotY, 0.92f)
                steelBuf.boxRot(rp.first, 0.52f, rp.second, 0.05f, 0.05f, rampLen + 0.5f, rotY, 0.85f)
            }
            val backP = p(0f, -halfLen - 0.25f)
            steelBuf.boxRot(backP.first, 0.98f, backP.second, 3.55f, 0.08f, 0.08f, rotY, 0.92f)
        }

        // 4. Vertical inter-floor shaft collar bridging the 1.7m concrete slab gap cleanly (zero outside void!)
        if (hole != null) {
            val slabBot = if (isUp) Level1FloorProfile.WALL_H else -(Level1FloorProfile.FLOOR_STEP_Y - Level1FloorProfile.WALL_H)
            val slabTop = if (isUp) Level1FloorProfile.FLOOR_STEP_Y else 0f
            val slabH = slabTop - slabBot
            val slabCy = (slabBot + slabTop) * 0.5f
            val wt = 0.22f
            val hx = hole.maxX - hole.minX
            val hz = hole.maxZ - hole.minZ
            val hcx = (hole.minX + hole.maxX) * 0.5f
            val hcz = (hole.minZ + hole.maxZ) * 0.5f

            riserBuf.boxRot(hcx, slabCy, hole.minZ - wt * 0.5f, hx + wt * 2f, slabH, wt, 0f, 0.78f)
            riserBuf.boxRot(hcx, slabCy, hole.maxZ + wt * 0.5f, hx + wt * 2f, slabH, wt, 0f, 0.78f)
            riserBuf.boxRot(hole.minX - wt * 0.5f, slabCy, hcz, wt, slabH, hz, 0f, 0.78f)
            riserBuf.boxRot(hole.maxX + wt * 0.5f, slabCy, hcz, wt, slabH, hz, 0f, 0.78f)
        }

        // 5. Overhead glowing portal frame & sign at the stair ENTRANCE (high above eye level, NEVER blocks sightline!)
        val archP = p(0f, halfLen + 0.15f)
        steelBuf.boxRot(archP.first, 2.86f, archP.second, 3.60f, 0.14f, 0.18f, rotY, 0.88f)
        val signP = p(0f, halfLen + 0.24f)
        signBuf.boxRot(signP.first, 2.66f, signP.second, 1.32f, 0.30f, 0.10f, rotY, 1.0f)

        // Entry safety bollards flanking the stairwell entrance
        for (side in listOf(-1.82f, 1.82f)) {
            val bp = p(side, halfLen + 0.55f)
            riserBuf.boxRot(bp.first, 0.06f, bp.second, 0.26f, 0.12f, 0.26f, 0f, 0.86f)
            stripeBuf.boxRot(bp.first, 0.48f, bp.second, 0.16f, 0.72f, 0.16f, 0f, 0.98f)
        }
    }

    /** Overhead suspended plastic/canvas tarp canopy anchored by 4 steel poles over the trader outpost. */
    private fun buildTraderTarp(bufs: EnumMap<MaterialId, VBuf>, cx: Float, y: Float, cz: Float, sx: Float, sz: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val tarp = buf(MaterialId.CRATE_BLUE)
        val steel = buf(MaterialId.METAL)
        val stripe = buf(MaterialId.PARK_STRIPE)
        // Overhead tarp sheet with slight pitched center ridge
        tarp.boxRot(cx, y, cz, sx, 0.04f, sz, 0f, 0.88f)
        tarp.boxRot(cx, y + 0.06f, cz, sx * 0.65f, 0.04f, sz * 0.50f, 0f, 0.94f)
        // Corner support poles
        val hx = sx * 0.46f; val hz = sz * 0.46f
        for (ox in listOf(-hx, hx)) {
            for (oz in listOf(-hz, hz)) {
                steel.boxRot(cx + ox, y * 0.5f, cz + oz, 0.06f, y, 0.06f, 0f, 0.82f)
            }
        }
        // Hanging amber duct-tape pennants along front lip
        for (i in -2..2) {
            stripe.boxRot(cx + i * 0.85f, y - 0.12f, cz - hz, 0.22f, 0.18f, 0.03f, 0f, 0.98f)
        }
    }

    /** Hand-painted wooden outpost sign ("TRUEQUE - SEGURO") with orange marker beacon above the counter. */
    private fun buildTraderSign(bufs: EnumMap<MaterialId, VBuf>, wx: Float, y: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val wood = buf(MaterialId.BARRICADE_WOOD)
        val yellow = buf(MaterialId.PARK_STRIPE)
        val glow = buf(MaterialId.BEACON_GLOW)
        val steel = buf(MaterialId.METAL)
        // Signboard backing & safety trim
        wood.boxRot(wx, y, wz, 1.95f, 0.44f, 0.06f, rotY, 0.94f)
        yellow.boxRot(wx, y + 0.19f, wz - 0.035f, 1.84f, 0.05f, 0.02f, rotY, 1.0f)
        yellow.boxRot(wx, y - 0.19f, wz - 0.035f, 1.84f, 0.05f, 0.02f, rotY, 1.0f)
        // Symbolic bar lettering + double trade chevrons
        yellow.boxRot(wx - 0.55f, y, wz - 0.038f, 0.52f, 0.11f, 0.02f, rotY, 1.0f)
        yellow.boxRot(wx + 0.42f, y, wz - 0.038f, 0.62f, 0.11f, 0.02f, rotY, 1.0f)
        // Hanging steel chains & small orange beacon lamp above sign
        steel.boxRot(wx - 0.80f, y + 0.36f, wz, 0.03f, 0.32f, 0.03f, rotY, 0.85f)
        steel.boxRot(wx + 0.80f, y + 0.36f, wz, 0.03f, 0.32f, 0.03f, rotY, 0.85f)
        glow.boxRot(wx, y + 0.30f, wz - 0.06f, 0.18f, 0.14f, 0.14f, rotY, 1.0f)
    }

    /** Cutout timber airlock barricade framing the front of the trade counter. */
    private fun buildTraderBarricade(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(256) }
        val wood = buf(MaterialId.BARRICADE_WOOD)
        val steel = buf(MaterialId.METAL)
        val stripe = buf(MaterialId.PARK_STRIPE)
        // Left & right flank barricade walls leaving a trade window above the table
        for (side in listOf(-1.38f, 1.38f)) {
            wood.boxRot(wx + side, 0.92f, wz, 0.72f, 1.84f, 0.14f, rotY, 0.88f)
            steel.boxRot(wx + side, 0.92f, wz, 0.76f, 0.08f, 0.18f, rotY, 0.85f)
        }
        // Lower front kickboard below trade window
        wood.boxRot(wx, 0.42f, wz, 2.04f, 0.84f, 0.12f, rotY, 0.90f)
        stripe.boxRot(wx, 0.80f, wz - 0.07f, 1.98f, 0.06f, 0.02f, rotY, 1.0f)
        // Upper lintel beam framing the trade window
        wood.boxRot(wx, 1.72f, wz, 3.48f, 0.14f, 0.16f, rotY, 0.88f)
    }

    /** Heavy expedition canvas backpack with bedroll & side pouches resting behind the trader. */
    private fun buildTraderBackpack(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(192) }
        val canvas = buf(MaterialId.NPC_SUIT)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val red = buf(MaterialId.TOOLBOX_RED)
        canvas.boxRot(wx, 0.34f, wz, 0.48f, 0.64f, 0.32f, rotY, 0.90f)
        dark.boxRot(wx, 0.68f, wz, 0.50f, 0.14f, 0.24f, rotY, 0.88f) // rolled tarp on top
        dark.boxRot(wx, 0.34f, wz + 0.17f, 0.32f, 0.26f, 0.08f, rotY, 0.86f) // front pocket
        red.boxRot(wx + 0.26f, 0.28f, wz, 0.10f, 0.24f, 0.18f, rotY, 0.92f) // red pouch/medkit
    }

    /** Industrial sealed service hatch & hazard bulkhead for future Level 2 transition hook. */
    private fun buildLevel2ServiceHatch(bufs: EnumMap<MaterialId, VBuf>, wx: Float, wz: Float, rotY: Float) {
        fun buf(mat: MaterialId) = bufs.getOrPut(mat) { VBuf(384) }
        val steel = buf(MaterialId.METAL)
        val dark = buf(MaterialId.HAZMAT_DARK)
        val rust = buf(MaterialId.PIPE_RUST)
        val stripe = buf(MaterialId.PARK_STRIPE)
        val glow = buf(MaterialId.BEACON_GLOW)
        // Heavy bulkhead frame
        dark.boxRot(wx, 1.15f, wz, 2.35f, 2.30f, 0.36f, rotY, 0.84f)
        steel.boxRot(wx, 1.12f, wz + 0.06f, 1.82f, 2.02f, 0.28f, rotY, 0.90f)
        // Locking valve wheel + crowbar seam
        rust.boxRot(wx + 0.28f, 1.12f, wz + 0.24f, 0.42f, 0.42f, 0.08f, rotY, 0.92f)
        // Industrial hazard stripes along lintel & sides
        stripe.boxRot(wx, 2.24f, wz + 0.20f, 2.30f, 0.16f, 0.04f, rotY, 1.0f)
        stripe.boxRot(wx - 1.06f, 1.12f, wz + 0.20f, 0.14f, 2.00f, 0.04f, rotY, 0.96f)
        stripe.boxRot(wx + 1.06f, 1.12f, wz + 0.20f, 0.14f, 2.00f, 0.04f, rotY, 0.96f)
        // Amber status beacon above hatch
        glow.boxRot(wx, 2.46f, wz + 0.22f, 0.24f, 0.16f, 0.16f, rotY, 1.0f)
    }
}
