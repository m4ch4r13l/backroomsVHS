package com.backrooms.vhs.world

import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.map.ExplorationMapManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Adaptive 0.70m modular office layout generator for Level 1 rooms.
 *
 * Uses 8 distinct architectural archetypes (Executive Suite, Conference Room,
 * Cubicle Islands, Call-Center Rows, L-Pod Clusters, U-Console Workstations,
 * Open Studio Perimeter, and Abandoned Clutter) combined with randomized
 * orientation, density, desk skipping, and per-desk prop variation so no two
 * rooms feel repetitive.
 */
internal object OfficeLayoutGenerator {

    const val CELL = 0.70f
    const val DESK_H = 0.75f
    const val DIV_H = 1.30f
    const val DIV_T = 0.08f

    enum class Archetype {
        EXECUTIVE_SUITE,
        CONFERENCE_ROOM,
        CUBICLE_ISLANDS,
        CALL_CENTER_ROWS,
        L_PODS_CLUSTER,
        U_CONSOLE_STATIONS,
        OPEN_STUDIO_PERIMETER,
        ABANDONED_CLUTTER
    }

    private enum class Density {
        SPARSE,
        MEDIUM,
        DENSE
    }

    private class Occupancy(
        val roomW: Int,
        val roomD: Int,
        val originX: Float,
        val originZ: Float
    ) {
        val desk = HashSet<Int>()
        val chair = HashSet<Int>()
        val walkway = HashSet<Int>()
        val door = HashSet<Int>()
        val box = HashSet<Int>()
        val divV = HashSet<Int>()

        fun key(gx: Int, gz: Int): Int = (gz shl 8) or gx

        fun inBounds(gx: Int, gz: Int): Boolean = gx in 0 until roomW && gz in 0 until roomD

        fun isBlocked(gx: Int, gz: Int): Boolean {
            val k = key(gx, gz)
            return k in desk || k in chair || k in door || k in box
        }

        fun canRect(
            gx: Int,
            gz: Int,
            w: Int,
            d: Int,
            allowWalkway: Boolean = true,
            allowOob: Boolean = false
        ): Boolean {
            for (dz in 0 until d) {
                for (dx in 0 until w) {
                    val x = gx + dx
                    val z = gz + dz
                    if (!inBounds(x, z)) {
                        if (!allowOob) return false
                        continue
                    }
                    if (isBlocked(x, z)) return false
                    if (!allowWalkway && key(x, z) in walkway) return false
                }
            }
            return true
        }

        fun markRect(target: HashSet<Int>, gx: Int, gz: Int, w: Int, d: Int) {
            for (dz in 0 until d) {
                for (dx in 0 until w) {
                    val x = gx + dx
                    val z = gz + dz
                    if (inBounds(x, z)) target.add(key(x, z))
                }
            }
        }

        fun isDoorWorld(wx: Float, wz: Float): Boolean {
            val gx = floor((wx - originX) / CELL).toInt()
            val gz = floor((wz - originZ) / CELL).toInt()
            return inBounds(gx, gz) && key(gx, gz) in door
        }
    }

    private fun localToWorld(cx: Float, cz: Float, lx: Float, lz: Float, rotDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(rotDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return Pair(cx + lx * c + lz * s, cz - lx * s + lz * c)
    }

    /**
     * Populates a rectangular room with a varied modular office layout and returns
     * the chosen [Archetype] so callers can avoid repeating the same archetype in
     * another room of the same chunk.
     */
    fun populateRoom(
        chunk: Chunk,
        minX: Float,
        minZ: Float,
        maxX: Float,
        maxZ: Float,
        doorWorldPoints: List<Pair<Float, Float>>,
        stairBounds: StairHoleBounds?,
        rng: () -> Double,
        propIdGen: AtomicLong,
        roomTag: String = "office",
        mapManager: ExplorationMapManager? = null,
        excludeArchetype: Archetype? = null
    ): Archetype? {
        val spanX = (maxX - minX).coerceAtLeast(0f)
        val spanZ = (maxZ - minZ).coerceAtLeast(0f)
        if (spanX < CELL * 4 || spanZ < CELL * 4) return null

        val roomW = (spanX / CELL).toInt().coerceIn(4, 38)
        val roomD = (spanZ / CELL).toInt().coerceIn(4, 38)
        val originX = minX + (spanX - roomW * CELL) * 0.5f
        val originZ = minZ + (spanZ - roomD * CELL) * 0.5f
        val mgr = Occupancy(roomW, roomD, originX, originZ)

        fun gridToWorldX(gx: Float): Float = originX + gx * CELL
        fun gridToWorldZ(gz: Float): Float = originZ + gz * CELL
        fun cellCenter(gx: Int, gz: Int): Pair<Float, Float> =
            Pair(gridToWorldX(gx + 0.5f), gridToWorldZ(gz + 0.5f))
        fun vertexPos(vx: Int, vz: Int): Pair<Float, Float> =
            Pair(gridToWorldX(vx.toFloat()), gridToWorldZ(vz.toFloat()))

        // Reserve door clearance (3x3 cell zone around each doorway opening)
        for ((dx, dz) in doorWorldPoints) {
            val cgx = ((dx - originX) / CELL).toInt().coerceIn(0, roomW - 1)
            val cgz = ((dz - originZ) / CELL).toInt().coerceIn(0, roomD - 1)
            mgr.markRect(mgr.door, cgx - 1, cgz - 1, 3, 3)
            mgr.markRect(mgr.walkway, cgx - 2, cgz - 2, 5, 5)
        }

        // Reserve staircase footprint if present inside this room
        if (stairBounds != null) {
            val sgx0 = floor((stairBounds.minX - originX) / CELL).toInt()
            val sgz0 = floor((stairBounds.minZ - originZ) / CELL).toInt()
            val sgx1 = floor((stairBounds.maxX - originX) / CELL).toInt()
            val sgz1 = floor((stairBounds.maxZ - originZ) / CELL).toInt()
            for (gz in sgz0..sgz1) {
                for (gx in sgx0..sgx1) {
                    if (mgr.inBounds(gx, gz)) {
                        mgr.desk.add(mgr.key(gx, gz))
                    }
                }
            }
        }

        fun addPlacement(
            type: OfficeModuleType,
            x: Float,
            z: Float,
            rotDeg: Float = 0f,
            mirror: Boolean = false,
            prop: OfficeDeskPropKind = OfficeDeskPropKind.NONE
        ) {
            val normRot = ((rotDeg % 360f) + 360f) % 360f
            chunk.officePlacements.add(OfficePlacement(type, x, z, normRot, mirror, prop))
        }

        fun addDeskCollider(
            x: Float,
            z: Float,
            localW: Float,
            localD: Float,
            rotDeg: Float,
            label: String,
            prop: OfficeDeskPropKind
        ) {
            val rad = Math.toRadians(rotDeg.toDouble())
            val c = abs(cos(rad)).toFloat()
            val s = abs(sin(rad)).toFloat()
            val sx = localW * c + localD * s
            val sz = localW * s + localD * c
            val isContainer = prop == OfficeDeskPropKind.CRT ||
                prop == OfficeDeskPropKind.BOX_VHS ||
                prop == OfficeDeskPropKind.CRT_LAMP
            val idx = chunk.props.size
            val cid = if (isContainer) "l1c_f${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_off_$idx" else null
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = AABB.fromCenter(x, 0f, z, sx, DESK_H, sz),
                    type = PropType.OFFICE_DESK,
                    label = label,
                    dismantleItem = ItemType.WOOD_PLANK,
                    dismantleAmount = 1,
                    dismantleTime = 1.25f,
                    isSolid = true,
                    isDismantlable = false,
                    alongX = c >= s,
                    rotYDeg = rotDeg,
                    isContainer = isContainer,
                    containerId = cid,
                    isOpened = cid != null && mapManager?.isContainerOpened(LevelType.LEVEL_1, cid) == true,
                    isLooted = cid != null && mapManager?.isContainerLooted(LevelType.LEVEL_1, cid) == true,
                    isInspectedEmpty = cid != null && mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_1, cid) == true,
                    containerFloor = chunk.floor,
                    containerCx = chunk.chunkX,
                    containerCz = chunk.chunkZ,
                    containerPropIndex = idx,
                    l1RoomTag = roomTag
                )
            )
        }

        fun addChairProp(x: Float, z: Float, rotDeg: Float) {
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = AABB.fromCenter(x, 0f, z, 0.50f, 0.90f, 0.50f),
                    type = PropType.CHAIR_SEAT,
                    label = "Silla de oficina",
                    isSolid = true,
                    isDismantlable = false,
                    rotYDeg = rotDeg,
                    l1RoomTag = roomTag,
                    seatPosture = FurniturePosture.SITTING,
                    seatX = x,
                    seatY = 0.45f,
                    seatZ = z
                )
            )
        }

        fun addDividerCollider(x: Float, z: Float, sx: Float, sz: Float) {
            chunk.wallColliders.add(AABB.fromCenter(x, 0f, z, sx, DIV_H, sz))
        }

        fun pickProp(crtBias: Double = 0.40): OfficeDeskPropKind {
            val r = rng()
            return when {
                r < crtBias * 0.55 -> OfficeDeskPropKind.CRT_LAMP
                r < crtBias -> OfficeDeskPropKind.CRT
                r < crtBias + 0.25 -> OfficeDeskPropKind.PAPERS
                r < crtBias + 0.43 -> OfficeDeskPropKind.BOX_VHS
                else -> OfficeDeskPropKind.NONE
            }
        }

        fun spawnDeskUnit(gx: Int, gz: Int, facing: Char, chairChance: Double = 0.84, crtBias: Double = 0.40) {
            val cx: Float
            val cz: Float
            val rot: Float
            val chairX: Float
            val chairZ: Float
            val pedX: Float
            val pedZ: Float
            val pedSide = if (rng() < 0.5) 1f else -1f

            when (facing) {
                'S' -> {
                    cx = gridToWorldX(gx + 1f); cz = gridToWorldZ(gz + 0.5f); rot = 0f
                    chairX = cx - pedSide * 0.16f + (rng().toFloat() - 0.5f) * 0.16f
                    chairZ = gridToWorldZ(gz + 1.48f) + (rng().toFloat() - 0.5f) * 0.14f
                    pedX = cx + pedSide * 0.44f; pedZ = cz + 0.04f
                }
                'N' -> {
                    cx = gridToWorldX(gx + 1f); cz = gridToWorldZ(gz + 0.5f); rot = 180f
                    chairX = cx + pedSide * 0.16f + (rng().toFloat() - 0.5f) * 0.16f
                    chairZ = gridToWorldZ(gz - 0.48f) + (rng().toFloat() - 0.5f) * 0.14f
                    pedX = cx - pedSide * 0.44f; pedZ = cz - 0.04f
                }
                'E' -> {
                    cx = gridToWorldX(gx + 0.5f); cz = gridToWorldZ(gz + 1f); rot = 90f
                    chairX = gridToWorldX(gx + 1.48f) + (rng().toFloat() - 0.5f) * 0.14f
                    chairZ = cz + pedSide * 0.16f + (rng().toFloat() - 0.5f) * 0.16f
                    pedX = cx + 0.04f; pedZ = cz - pedSide * 0.44f
                }
                else -> {
                    cx = gridToWorldX(gx + 0.5f); cz = gridToWorldZ(gz + 1f); rot = 270f
                    chairX = gridToWorldX(gx - 0.48f) + (rng().toFloat() - 0.5f) * 0.14f
                    chairZ = cz - pedSide * 0.16f + (rng().toFloat() - 0.5f) * 0.16f
                    pedX = cx - 0.04f; pedZ = cz + pedSide * 0.44f
                }
            }

            val prop = pickProp(crtBias)
            addPlacement(OfficeModuleType.OFFICE_DESK_STRAIGHT, cx, cz, rot, false, prop)
            addDeskCollider(cx, cz, 1.40f, 0.70f, rot, "Escritorio de oficina", prop)

            if (rng() < 0.62) {
                addPlacement(OfficeModuleType.OFFICE_PEDESTAL, pedX, pedZ, rot)
            }
            if (rng() < chairChance) {
                val chairRot = rot + 180f + ((rng() - 0.5) * 44.0).toFloat()
                addPlacement(OfficeModuleType.CHAIR_SEAT, chairX, chairZ, chairRot)
                addChairProp(chairX, chairZ, chairRot)
            }
        }

        fun placeStraightDesk(
            gx: Int,
            gz: Int,
            facing: Char,
            allowWalkwayForChair: Boolean = true,
            chairChance: Double = 0.84,
            crtBias: Double = 0.40
        ): Boolean {
            return when (facing) {
                'S' -> {
                    if (!mgr.canRect(gx, gz, 2, 1, false, false)) return false
                    if (!mgr.canRect(gx, gz + 1, 2, 1, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 2, 1)
                    mgr.markRect(mgr.chair, gx, gz + 1, 2, 1)
                    mgr.markRect(mgr.walkway, gx, gz + 2, 2, 1)
                    spawnDeskUnit(gx, gz, 'S', chairChance, crtBias)
                    true
                }
                'N' -> {
                    if (!mgr.canRect(gx, gz, 2, 1, false, false)) return false
                    if (!mgr.canRect(gx, gz - 1, 2, 1, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 2, 1)
                    mgr.markRect(mgr.chair, gx, gz - 1, 2, 1)
                    mgr.markRect(mgr.walkway, gx, gz - 2, 2, 1)
                    spawnDeskUnit(gx, gz, 'N', chairChance, crtBias)
                    true
                }
                'E' -> {
                    if (!mgr.canRect(gx, gz, 1, 2, false, false)) return false
                    if (!mgr.canRect(gx + 1, gz, 1, 2, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 1, 2)
                    mgr.markRect(mgr.chair, gx + 1, gz, 1, 2)
                    mgr.markRect(mgr.walkway, gx + 2, gz, 1, 2)
                    spawnDeskUnit(gx, gz, 'E', chairChance, crtBias)
                    true
                }
                else -> {
                    if (!mgr.canRect(gx, gz, 1, 2, false, false)) return false
                    if (!mgr.canRect(gx - 1, gz, 1, 2, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 1, 2)
                    mgr.markRect(mgr.chair, gx - 1, gz, 1, 2)
                    mgr.markRect(mgr.walkway, gx - 2, gz, 1, 2)
                    spawnDeskUnit(gx, gz, 'W', chairChance, crtBias)
                    true
                }
            }
        }

        fun placeBatteryH(x0: Int, zTop: Int, pairs: Int, useDividers: Boolean = true, skipChance: Double = 0.08): Boolean {
            if (pairs < 1) return false
            val w = pairs * 2
            if (!mgr.canRect(x0, zTop, w, 2, false, false)) return false
            if (!mgr.canRect(x0, zTop - 1, w, 1, false, false)) return false
            if (!mgr.canRect(x0, zTop + 2, w, 1, false, false)) return false
            if (!mgr.canRect(x0, zTop - 2, w, 1, true, false)) return false
            if (!mgr.canRect(x0, zTop + 3, w, 1, true, false)) return false
            if (!mgr.canRect(x0 - 1, zTop, 1, 2, true, true)) return false
            if (!mgr.canRect(x0 + w, zTop, 1, 2, true, true)) return false

            mgr.markRect(mgr.desk, x0, zTop, w, 2)
            mgr.markRect(mgr.chair, x0, zTop - 1, w, 1)
            mgr.markRect(mgr.chair, x0, zTop + 2, w, 1)
            mgr.markRect(mgr.walkway, x0, zTop - 2, w, 1)
            mgr.markRect(mgr.walkway, x0, zTop + 3, w, 1)
            mgr.markRect(mgr.walkway, x0 - 1, zTop, 1, 2)
            mgr.markRect(mgr.walkway, x0 + w, zTop, 1, 2)

            val vz = zTop + 1
            for (k in 0 until pairs) {
                val gx = x0 + k * 2
                if (rng() >= skipChance) spawnDeskUnit(gx, zTop, 'N')
                if (rng() >= skipChance) spawnDeskUnit(gx, zTop + 1, 'S')
            }

            if (useDividers) {
                for (k in 0..pairs) {
                    val vx = x0 + k * 2
                    val (vpx, vpz) = vertexPos(vx, vz)
                    when {
                        k == 0 && vx > 0 -> addPlacement(OfficeModuleType.DIVIDER_T, vpx, vpz, 90f)
                        k == pairs && vx < roomW -> addPlacement(OfficeModuleType.DIVIDER_T, vpx, vpz, -90f)
                        k in 1 until pairs -> addPlacement(OfficeModuleType.DIVIDER_X, vpx, vpz, 0f)
                    }
                    mgr.divV.add(mgr.key(vx, vz))
                }
                val spineCx = gridToWorldX(x0 + pairs.toFloat())
                val spineCz = gridToWorldZ(vz.toFloat())
                addDividerCollider(spineCx, spineCz, w * CELL, DIV_T)
                for (k in 0..pairs) {
                    val vx = x0 + k * 2
                    if ((k == 0 && vx == 0) || (k == pairs && vx == roomW)) continue
                    val (vpx, vpz) = vertexPos(vx, vz)
                    addDividerCollider(vpx, vpz, DIV_T, CELL * 2f)
                }
            }
            return true
        }

        fun placeBatteryV(xLeft: Int, z0: Int, pairs: Int, useDividers: Boolean = true, skipChance: Double = 0.08): Boolean {
            if (pairs < 1) return false
            val h = pairs * 2
            if (!mgr.canRect(xLeft, z0, 2, h, false, false)) return false
            if (!mgr.canRect(xLeft - 1, z0, 1, h, false, false)) return false
            if (!mgr.canRect(xLeft + 2, z0, 1, h, false, false)) return false
            if (!mgr.canRect(xLeft - 2, z0, 1, h, true, false)) return false
            if (!mgr.canRect(xLeft + 3, z0, 1, h, true, false)) return false
            if (!mgr.canRect(xLeft, z0 - 1, 2, 1, true, true)) return false
            if (!mgr.canRect(xLeft, z0 + h, 2, 1, true, true)) return false

            mgr.markRect(mgr.desk, xLeft, z0, 2, h)
            mgr.markRect(mgr.chair, xLeft - 1, z0, 1, h)
            mgr.markRect(mgr.chair, xLeft + 2, z0, 1, h)
            mgr.markRect(mgr.walkway, xLeft - 2, z0, 1, h)
            mgr.markRect(mgr.walkway, xLeft + 3, z0, 1, h)
            mgr.markRect(mgr.walkway, xLeft, z0 - 1, 2, 1)
            mgr.markRect(mgr.walkway, xLeft, z0 + h, 2, 1)

            val vx = xLeft + 1
            for (k in 0 until pairs) {
                val gz = z0 + k * 2
                if (rng() >= skipChance) spawnDeskUnit(xLeft, gz, 'W')
                if (rng() >= skipChance) spawnDeskUnit(xLeft + 1, gz, 'E')
            }

            if (useDividers) {
                for (k in 0..pairs) {
                    val vz = z0 + k * 2
                    val (vpx, vpz) = vertexPos(vx, vz)
                    when {
                        k == 0 && vz > 0 -> addPlacement(OfficeModuleType.DIVIDER_T, vpx, vpz, 0f)
                        k == pairs && vz < roomD -> addPlacement(OfficeModuleType.DIVIDER_T, vpx, vpz, 180f)
                        k in 1 until pairs -> addPlacement(OfficeModuleType.DIVIDER_X, vpx, vpz, 0f)
                    }
                    mgr.divV.add(mgr.key(vx, vz))
                }
                val spineCx = gridToWorldX(vx.toFloat())
                val spineCz = gridToWorldZ(z0 + pairs.toFloat())
                addDividerCollider(spineCx, spineCz, DIV_T, h * CELL)
                for (k in 0..pairs) {
                    val vz = z0 + k * 2
                    if ((k == 0 && vz == 0) || (k == pairs && vz == roomD)) continue
                    val (vpx, vpz) = vertexPos(vx, vz)
                    addDividerCollider(vpx, vpz, CELL * 2f, DIV_T)
                }
            }
            return true
        }

        fun placeWallRowH(x0: Int, gz: Int, count: Int, facing: Char, withDividers: Boolean = true, skipChance: Double = 0.12): Int {
            var placed = 0
            val startX = ArrayList<Int>()
            for (k in 0 until count) {
                if (rng() < skipChance) continue
                val gx = x0 + k * 2
                if (placeStraightDesk(gx, gz, facing, true)) {
                    startX.add(gx)
                    placed++
                }
            }
            if (placed >= 2 && withDividers) {
                val vz = if (facing == 'S') gz else gz + 1
                val zNudge = if (facing == 'S') 0.04f else -0.04f
                for (i in 0..startX.size) {
                    val vx = if (i < startX.size) startX[i] else startX.last() + 2
                    if (i > 0 && i < startX.size && vx != startX[i - 1] + 2) continue
                    if (vx <= 0 || vx >= roomW) continue
                    val (vpx, vpz) = vertexPos(vx, vz)
                    when (i) {
                        0 -> addPlacement(OfficeModuleType.DIVIDER_L, vpx, vpz + zNudge, if (facing == 'S') 0f else 90f)
                        startX.size -> addPlacement(OfficeModuleType.DIVIDER_L, vpx, vpz + zNudge, if (facing == 'S') -90f else 180f)
                        else -> addPlacement(OfficeModuleType.DIVIDER_T, vpx, vpz + zNudge, if (facing == 'S') 0f else 180f)
                    }
                    mgr.divV.add(mgr.key(vx, vz))
                }
            }
            return placed
        }

        fun placeWallRowV(gx: Int, z0: Int, count: Int, facing: Char, withDividers: Boolean = true, skipChance: Double = 0.12): Int {
            var placed = 0
            val startZ = ArrayList<Int>()
            for (k in 0 until count) {
                if (rng() < skipChance) continue
                val gz = z0 + k * 2
                if (placeStraightDesk(gx, gz, facing, true)) {
                    startZ.add(gz)
                    placed++
                }
            }
            if (placed >= 2 && withDividers) {
                val vx = if (facing == 'E') gx else gx + 1
                val xNudge = if (facing == 'E') 0.04f else -0.04f
                for (i in 0..startZ.size) {
                    val vz = if (i < startZ.size) startZ[i] else startZ.last() + 2
                    if (i > 0 && i < startZ.size && vz != startZ[i - 1] + 2) continue
                    if (vz <= 0 || vz >= roomD) continue
                    val (vpx, vpz) = vertexPos(vx, vz)
                    when (i) {
                        0 -> addPlacement(OfficeModuleType.DIVIDER_L, vpx + xNudge, vpz, if (facing == 'E') 0f else 270f)
                        startZ.size -> addPlacement(OfficeModuleType.DIVIDER_L, vpx + xNudge, vpz, if (facing == 'E') 90f else 180f)
                        else -> addPlacement(OfficeModuleType.DIVIDER_T, vpx + xNudge, vpz, if (facing == 'E') 90f else 270f)
                    }
                    mgr.divV.add(mgr.key(vx, vz))
                }
            }
            return placed
        }

        fun fillPerimeterRows(useDividers: Boolean, maxRows: Int, skipChance: Double = 0.14) {
            if (maxRows <= 0) return
            class SideDef(val axis: Char, val idx: Int, val facing: Char)
            val sides = mutableListOf(
                SideDef('H', 0, 'S'),
                SideDef('H', roomD - 1, 'N'),
                SideDef('V', 0, 'E'),
                SideDef('V', roomW - 1, 'W')
            )
            // Always shuffle wall order so perimeter rows vary in position too
            for (i in sides.size - 1 downTo 1) {
                val j = (rng() * (i + 1)).toInt()
                val tmp = sides[i]; sides[i] = sides[j]; sides[j] = tmp
            }
            var used = 0
            for (s in sides) {
                if (used >= maxRows) break
                var any = false
                if (s.axis == 'H') {
                    var gx = (rng() * 2.0).toInt()
                    while (gx + 2 <= roomW) {
                        val cnt = placeWallRowH(gx, s.idx, (roomW - gx) / 2, s.facing, useDividers && rng() < 0.65, skipChance)
                        if (cnt > 0) { gx += cnt * 2 + 1; any = true } else gx++
                    }
                } else {
                    var gz = (rng() * 2.0).toInt()
                    while (gz + 2 <= roomD) {
                        val cnt = placeWallRowV(s.idx, gz, (roomD - gz) / 2, s.facing, useDividers && rng() < 0.65, skipChance)
                        if (cnt > 0) { gz += cnt * 2 + 1; any = true } else gz++
                    }
                }
                if (any) used++
            }
        }

        fun placeLStation(gx: Int, gz: Int, rotDeg: Float, mirror: Boolean, withDividers: Boolean = true, withVisitorChair: Boolean = false): Boolean {
            if (!mgr.canRect(gx, gz, 2, 2, false, false)) return false
            val cx = gridToWorldX(gx + 1f)
            val cz = gridToWorldZ(gz + 1f)
            val sxOff = if (mirror) 0.26f else -0.26f
            val szOff = 0.34f + (rng().toFloat() - 0.5f) * 0.14f
            val (spx, spz) = localToWorld(cx, cz, sxOff, szOff, rotDeg)
            val sgx = floor((spx - originX) / CELL).toInt()
            val sgz = floor((spz - originZ) / CELL).toInt()
            if (mgr.inBounds(sgx, sgz) && (mgr.key(sgx, sgz) in mgr.door || mgr.key(sgx, sgz) in mgr.desk)) {
                return false
            }

            mgr.markRect(mgr.desk, gx, gz, 2, 2)
            mgr.markRect(mgr.walkway, gx - 1, gz - 1, 4, 4)
            val prop = pickProp(0.65)
            addPlacement(OfficeModuleType.OFFICE_DESK_L, cx, cz, rotDeg, mirror, prop)
            addDeskCollider(cx, cz, 1.40f, 1.40f, rotDeg, "Escritorio ejecutivo", prop)

            val chairRot = rotDeg + (if (mirror) -135f else 135f) + ((rng() - 0.5) * 30.0).toFloat()
            addPlacement(OfficeModuleType.CHAIR_SEAT, spx, spz, chairRot)
            addChairProp(spx, spz, chairRot)
            if (mgr.inBounds(sgx, sgz)) mgr.chair.add(mgr.key(sgx, sgz))

            if (withVisitorChair) {
                val (vx, vz) = localToWorld(cx, cz, -sxOff * 1.1f, -1.15f, rotDeg)
                val vgx = floor((vx - originX) / CELL).toInt()
                val vgz = floor((vz - originZ) / CELL).toInt()
                if (mgr.inBounds(vgx, vgz) && !mgr.isBlocked(vgx, vgz)) {
                    val vRot = rotDeg + ((rng() - 0.5) * 26.0).toFloat()
                    addPlacement(OfficeModuleType.CHAIR_SEAT, vx, vz, vRot)
                    addChairProp(vx, vz, vRot)
                    mgr.chair.add(mgr.key(vgx, vgz))
                }
            }

            if (withDividers) {
                val halfSpanX = roomW * CELL * 0.5f
                val halfSpanZ = roomD * CELL * 0.5f
                val centerRoomX = originX + halfSpanX
                val centerRoomZ = originZ + halfSpanZ

                val (b1x, b1z) = localToWorld(cx, cz, 0f, -0.735f, rotDeg)
                if (abs(b1x - centerRoomX) < halfSpanX - 0.14f && abs(b1z - centerRoomZ) < halfSpanZ - 0.14f && !mgr.isDoorWorld(b1x, b1z)) {
                    addPlacement(OfficeModuleType.DIVIDER_STRAIGHT, b1x, b1z, rotDeg)
                    val rad = Math.toRadians(rotDeg.toDouble())
                    val c = abs(cos(rad)).toFloat(); val s = abs(sin(rad)).toFloat()
                    addDividerCollider(b1x, b1z, 1.40f * c + DIV_T * s, 1.40f * s + DIV_T * c)
                }
                val sideLx = if (mirror) -0.735f else 0.735f
                val (b2x, b2z) = localToWorld(cx, cz, sideLx, 0f, rotDeg)
                if (abs(b2x - centerRoomX) < halfSpanX - 0.14f && abs(b2z - centerRoomZ) < halfSpanZ - 0.14f && !mgr.isDoorWorld(b2x, b2z)) {
                    addPlacement(OfficeModuleType.DIVIDER_STRAIGHT, b2x, b2z, rotDeg + 90f)
                    val rad = Math.toRadians((rotDeg + 90f).toDouble())
                    val c = abs(cos(rad)).toFloat(); val s = abs(sin(rad)).toFloat()
                    addDividerCollider(b2x, b2z, 1.40f * c + DIV_T * s, 1.40f * s + DIV_T * c)
                }
            }
            return true
        }

        /**
         * Places a flush wrap-around U-shaped monitoring workstation (4x3 or 3x4 cells) using
         * OFFICE_DESK_CORNER (45° connectors) + OFFICE_DESK_STRAIGHT + OFFICE_DESK_BRIDGE
         * with zero overlapping geometry.
         */
        fun placeUConsole(gx: Int, gz: Int, rotDeg: Float): Boolean {
            val normRot = ((rotDeg % 360f) + 360f) % 360f
            val rotated90 = normRot == 90f || normRot == 270f
            val w = if (rotated90) 3 else 4
            val d = if (rotated90) 4 else 3
            if (!mgr.canRect(gx, gz, w, d, false, false)) return false
            if (!mgr.canRect(gx - 1, gz - 1, w + 2, d + 2, true, true)) return false

            mgr.markRect(mgr.desk, gx, gz, w, d)
            mgr.markRect(mgr.walkway, gx - 1, gz - 1, w + 2, d + 2)

            val cx = gridToWorldX(gx + w * 0.5f)
            val cz = gridToWorldZ(gz + d * 0.5f)

            // Back bridge (1.40 x 0.70): local x in [-0.70..+0.70], z in [-1.05..-0.35]
            val (backX, backZ) = localToWorld(cx, cz, 0f, -CELL, normRot)
            val backProp = if (rng() < 0.75) OfficeDeskPropKind.CRT_LAMP else OfficeDeskPropKind.CRT
            addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, backX, backZ, normRot, false, backProp)
            addDeskCollider(backX, backZ, 1.40f, 0.70f, normRot, "Consola de monitoreo", backProp)

            // Left & right 45° corners (0.70 x 0.70): local x in [-1.40..-0.70] and [+0.70..+1.40]
            val (cLx, cLz) = localToWorld(cx, cz, -1.5f * CELL, -CELL, normRot)
            addPlacement(OfficeModuleType.OFFICE_DESK_CORNER, cLx, cLz, normRot + 90f, false, OfficeDeskPropKind.NONE)
            addDeskCollider(cLx, cLz, 0.70f, 0.70f, normRot + 90f, "Esquinero de consola", OfficeDeskPropKind.NONE)

            val (cRx, cRz) = localToWorld(cx, cz, 1.5f * CELL, -CELL, normRot)
            addPlacement(OfficeModuleType.OFFICE_DESK_CORNER, cRx, cRz, normRot, false, OfficeDeskPropKind.NONE)
            addDeskCollider(cRx, cRz, 0.70f, 0.70f, normRot, "Esquinero de consola", OfficeDeskPropKind.NONE)

            // Left & right wings (0.70 x 1.40): local z in [-0.35..+1.05], flush with corners, fronts facing INTO the bay
            val (wLx, wLz) = localToWorld(cx, cz, -1.5f * CELL, 0.5f * CELL, normRot)
            val lProp = pickProp(0.55)
            addPlacement(OfficeModuleType.OFFICE_DESK_STRAIGHT, wLx, wLz, normRot + 90f, false, lProp)
            addDeskCollider(wLx, wLz, 1.40f, 0.70f, normRot + 90f, "Ala de consola", lProp)

            val (wRx, wRz) = localToWorld(cx, cz, 1.5f * CELL, 0.5f * CELL, normRot)
            val rProp = pickProp(0.45)
            addPlacement(OfficeModuleType.OFFICE_DESK_STRAIGHT, wRx, wRz, normRot - 90f, false, rProp)
            addDeskCollider(wRx, wRz, 1.40f, 0.70f, normRot - 90f, "Ala de consola", rProp)

            // Optional under-desk pedestal tucked inside one of the side wings
            if (rng() < 0.70) {
                val leftPed = rng() < 0.5
                val (px, pz) = localToWorld(cx, cz, if (leftPed) -1.5f * CELL else 1.5f * CELL, 1.03f * CELL, normRot)
                addPlacement(OfficeModuleType.OFFICE_PEDESTAL, px, pz, if (leftPed) normRot + 90f else normRot - 90f)
            }

            // Swivel chair centered inside the 1.40m x 1.40m bay facing the monitors
            val (chX, chZ) = localToWorld(cx, cz, (rng().toFloat() - 0.5f) * 0.16f, 0.20f, normRot)
            val chRot = normRot + 180f + ((rng() - 0.5) * 45.0).toFloat()
            addPlacement(OfficeModuleType.CHAIR_SEAT, chX, chZ, chRot)
            addChairProp(chX, chZ, chRot)

            return true
        }

        fun placeMeetingTable(gx: Int, gz: Int, segments: Int = 2, vertical: Boolean = false): Boolean {
            val w = if (vertical) 2 else segments * 2
            val d = if (vertical) segments * 2 else 2
            if (!mgr.canRect(gx, gz, w, d, false, false)) return false
            if (!mgr.canRect(gx - 1, gz - 1, w + 2, d + 2, false, false)) return false
            if (!mgr.canRect(gx - 2, gz - 2, w + 4, d + 4, true, true)) return false

            mgr.markRect(mgr.desk, gx, gz, w, d)
            mgr.markRect(mgr.chair, gx - 1, gz - 1, w + 2, d + 2)
            mgr.markRect(mgr.walkway, gx - 2, gz - 2, w + 4, d + 4)

            if (!vertical) {
                val mz = gridToWorldZ(gz + 1f)
                for (s in 0 until segments) {
                    val propA = when {
                        s == 0 && rng() < 0.75 -> OfficeDeskPropKind.PAPERS
                        rng() < 0.35 -> OfficeDeskPropKind.CRT
                        else -> OfficeDeskPropKind.NONE
                    }
                    val propB = if (rng() < 0.35) OfficeDeskPropKind.PAPERS else OfficeDeskPropKind.NONE
                    val tx = gridToWorldX(gx + s * 2 + 1f)
                    addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, tx, mz - CELL * 0.5f, 180f, false, propA)
                    addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, tx, mz + CELL * 0.5f, 0f, false, propB)
                    addDeskCollider(tx, mz, 1.40f, 1.40f, 0f, "Mesa de juntas", propA)
                }
                val seatStep = 1.35f
                var off = 0.60f
                while (off < w - 0.3f) {
                    if (rng() < 0.84) {
                        val p = 0.22f + rng().toFloat() * 0.22f
                        val cr = 180f + ((rng() - 0.5) * 44.0).toFloat()
                        val sx = gridToWorldX(gx + off); val sz = mz + 0.70f + p
                        addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                        addChairProp(sx, sz, cr)
                    }
                    if (rng() < 0.84) {
                        val p = 0.22f + rng().toFloat() * 0.22f
                        val cr = ((rng() - 0.5) * 44.0).toFloat()
                        val sx = gridToWorldX(gx + off); val sz = mz - 0.70f - p
                        addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                        addChairProp(sx, sz, cr)
                    }
                    off += seatStep
                }
            } else {
                val mx = gridToWorldX(gx + 1f)
                for (s in 0 until segments) {
                    val propA = when {
                        s == 0 && rng() < 0.75 -> OfficeDeskPropKind.PAPERS
                        rng() < 0.35 -> OfficeDeskPropKind.CRT
                        else -> OfficeDeskPropKind.NONE
                    }
                    val propB = if (rng() < 0.35) OfficeDeskPropKind.PAPERS else OfficeDeskPropKind.NONE
                    val tz = gridToWorldZ(gz + s * 2 + 1f)
                    addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, mx - CELL * 0.5f, tz, 270f, false, propA)
                    addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, mx + CELL * 0.5f, tz, 90f, false, propB)
                    addDeskCollider(mx, tz, 1.40f, 1.40f, 90f, "Mesa de juntas", propA)
                }
                val seatStep = 1.35f
                var off = 0.60f
                while (off < d - 0.3f) {
                    if (rng() < 0.84) {
                        val p = 0.22f + rng().toFloat() * 0.22f
                        val cr = 270f + ((rng() - 0.5) * 44.0).toFloat()
                        val sx = mx + 0.70f + p; val sz = gridToWorldZ(gz + off)
                        addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                        addChairProp(sx, sz, cr)
                    }
                    if (rng() < 0.84) {
                        val p = 0.22f + rng().toFloat() * 0.22f
                        val cr = 90f + ((rng() - 0.5) * 44.0).toFloat()
                        val sx = mx - 0.70f - p; val sz = gridToWorldZ(gz + off)
                        addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                        addChairProp(sx, sz, cr)
                    }
                    off += seatStep
                }
            }
            return true
        }

        fun gapFill(maxBoxes: Int, allowInterior: Boolean = false) {
            var added = 0
            val candidates = ArrayList<Pair<Int, Int>>()
            for (gz in 0 until roomD) {
                for (gx in 0 until roomW) {
                    val isEdge = gx == 0 || gx == roomW - 1 || gz == 0 || gz == roomD - 1
                    if (!allowInterior && !isEdge) continue
                    if (mgr.canRect(gx, gz, 1, 1, false, false)) {
                        candidates.add(gx to gz)
                    }
                }
            }
            for (i in candidates.size - 1 downTo 1) {
                val j = (rng() * (i + 1)).toInt()
                val tmp = candidates[i]; candidates[i] = candidates[j]; candidates[j] = tmp
            }
            for ((gx, gz) in candidates) {
                if (added >= maxBoxes) break
                val (cx, cz) = cellCenter(gx, gz)
                mgr.markRect(mgr.box, gx, gz, 1, 1)
                val bx = cx + (rng().toFloat() - 0.5f) * 0.14f
                val bz = cz + (rng().toFloat() - 0.5f) * 0.14f
                val rotDeg = (rng() * 180.0).toFloat()
                val idx = chunk.props.size
                val cid = "l1c_f${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_offbox_$idx"
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(bx, 0f, bz, 0.52f, 0.44f, 0.52f),
                        type = PropType.CARDBOARD_BOX,
                        label = "Caja de archivo",
                        dismantleItem = ItemType.PAPER_SHEET,
                        dismantleAmount = 2,
                        dismantleTime = 1.0f,
                        isSolid = true,
                        isDismantlable = true,
                        rotYDeg = rotDeg,
                        isContainer = true,
                        containerId = cid,
                        isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_1, cid) == true,
                        isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_1, cid) == true,
                        isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_1, cid) == true,
                        containerFloor = chunk.floor,
                        containerCx = chunk.chunkX,
                        containerCz = chunk.chunkZ,
                        containerPropIndex = idx,
                        l1RoomTag = roomTag
                    )
                )
                added++
            }
        }

        // Choose archetype with strong spatial diversity & anti-repetition
        val minDim = min(roomW, roomD)
        val area = roomW * roomD
        val eligible = ArrayList<Archetype>(8)
        eligible.add(Archetype.EXECUTIVE_SUITE)
        eligible.add(Archetype.OPEN_STUDIO_PERIMETER)
        eligible.add(Archetype.ABANDONED_CLUTTER)
        if (minDim >= 7) {
            eligible.add(Archetype.CONFERENCE_ROOM)
            eligible.add(Archetype.L_PODS_CLUSTER)
        }
        if (minDim >= 8) {
            eligible.add(Archetype.U_CONSOLE_STATIONS)
            eligible.add(Archetype.CUBICLE_ISLANDS)
            eligible.add(Archetype.CALL_CENTER_ROWS)
        }
        val pool = if (excludeArchetype != null && eligible.size > 1) {
            eligible.filter { it != excludeArchetype }
        } else {
            eligible
        }
        val chosenArch = pool[(rng() * pool.size).toInt().coerceIn(0, pool.lastIndex)]

        val density = when {
            rng() < 0.25 -> Density.SPARSE
            rng() < 0.68 -> Density.MEDIUM
            else -> Density.DENSE
        }
        // Truly randomized orientation (independent of aspect ratio whenever both axes fit)
        val verticalFlip = when {
            roomW < 8 && roomD >= 8 -> true
            roomD < 8 && roomW >= 8 -> false
            else -> rng() < 0.50
        }
        val mirrorX = rng() < 0.50
        val maxBoxes = maxOf(2, (area / 50.0).toInt())

        when (chosenArch) {
            Archetype.EXECUTIVE_SUITE -> {
                // 1-2 spacious corner L-desks facing into the room with unobstructed visitor chairs + optional meeting table
                val corners = mutableListOf(
                    Triple(1, 1, 180f to false),
                    Triple(roomW - 3, 1, 180f to true),
                    Triple(1, roomD - 3, 0f to true),
                    Triple(roomW - 3, roomD - 3, 0f to false)
                )
                for (i in corners.size - 1 downTo 1) {
                    val j = (rng() * (i + 1)).toInt()
                    val t = corners[i]; corners[i] = corners[j]; corners[j] = t
                }
                val lTarget = if (area >= 140 && rng() < 0.65) 2 else 1
                var placedL = 0
                for (c in corners) {
                    if (placedL >= lTarget) break
                    if (placeLStation(c.first, c.second, c.third.first, c.third.second, withDividers = false, withVisitorChair = true)) {
                        placedL++
                    }
                }
                if (minDim >= 9 && rng() < 0.65) {
                    val vTab = rng() < 0.5
                    val segs = if (maxOf(roomW, roomD) >= 14) 2 else 1
                    val tw = if (vTab) 2 else segs * 2
                    val td = if (vTab) segs * 2 else 2
                    val mx = ((roomW - tw) / 2 + ((rng() - 0.5) * 4).toInt()).coerceIn(2, maxOf(2, roomW - tw - 2))
                    val mz = ((roomD - td) / 2 + ((rng() - 0.5) * 4).toInt()).coerceIn(2, maxOf(2, roomD - td - 2))
                    placeMeetingTable(mx, mz, segs, vertical = vTab)
                }
                fillPerimeterRows(useDividers = false, maxRows = if (density == Density.SPARSE) 1 else 2, skipChance = 0.35)
                gapFill(maxBoxes)
            }

            Archetype.CONFERENCE_ROOM -> {
                // Centerpiece long meeting table (horizontal or vertical) + credenza desks on 1-2 walls
                val vTab = verticalFlip
                val longAxis = if (vTab) roomD else roomW
                val segs = ((longAxis - 6) / 2).coerceIn(1, 4)
                val tw = if (vTab) 2 else segs * 2
                val td = if (vTab) segs * 2 else 2
                val mx = ((roomW - tw) / 2).coerceAtLeast(2)
                val mz = ((roomD - td) / 2).coerceAtLeast(2)
                placeMeetingTable(mx, mz, segs, vertical = vTab)

                // If room is huge, add a second parallel meeting table or side executive station
                if (minDim >= 15) {
                    if (!vTab) {
                        placeMeetingTable(mx, (mz - 6).coerceAtLeast(2), min(segs, 2), vertical = false)
                        placeMeetingTable(mx, (mz + 6).coerceAtMost(roomD - 4), min(segs, 2), vertical = false)
                    } else {
                        placeMeetingTable((mx - 6).coerceAtLeast(2), mz, min(segs, 2), vertical = true)
                        placeMeetingTable((mx + 6).coerceAtMost(roomW - 4), mz, min(segs, 2), vertical = true)
                    }
                }
                fillPerimeterRows(useDividers = false, maxRows = if (density == Density.DENSE) 2 else 1, skipChance = 0.45)
                gapFill(maxBoxes)
            }

            Archetype.L_PODS_CLUSTER -> {
                // Grid of staggered executive L-stations with acoustic dividers
                val step = if (density == Density.SPARSE) 6 else 5
                val startX = 1 + (rng() * 2.0).toInt()
                val startZ = 1 + (rng() * 2.0).toInt()
                val baseRot = listOf(0f, 90f, 180f, 270f)[(rng() * 4.0).toInt()]
                var gz = startZ
                var rowIdx = 0
                var placedPods = 0
                while (gz + 3 < roomD) {
                    var gx = startX + (if (rowIdx % 2 == 1) 1 else 0)
                    var colIdx = 0
                    while (gx + 3 < roomW) {
                        val rot = (baseRot + ((rowIdx + colIdx) % 2) * 180f) % 360f
                        val mir = ((rowIdx + colIdx) and 1) == (if (mirrorX) 0 else 1)
                        if (placedPods == 0 || rng() < (if (density == Density.SPARSE) 0.65 else 0.88)) {
                            if (placeLStation(gx, gz, rot, mir, withDividers = true, withVisitorChair = false)) {
                                placedPods++
                            }
                        }
                        gx += step
                        colIdx++
                    }
                    gz += step
                    rowIdx++
                }
                if (density == Density.DENSE) {
                    fillPerimeterRows(useDividers = true, maxRows = 1, skipChance = 0.25)
                }
                gapFill(maxBoxes)
            }

            Archetype.U_CONSOLE_STATIONS -> {
                // Wrap-around U-shaped CRT monitoring bays using OFFICE_DESK_CORNER
                val step = if (density == Density.SPARSE) 7 else 6
                val startX = 1 + (rng() * 2.0).toInt()
                val startZ = 1 + (rng() * 2.0).toInt()
                val rots = floatArrayOf(0f, 90f, 180f, 270f)
                val mainRot = rots[(rng() * 4.0).toInt()]
                var gz = startZ
                var rIdx = 0
                var placedU = 0
                while (gz + 3 < roomD) {
                    var gx = startX
                    while (gx + 3 < roomW) {
                        val rot = if (rIdx % 2 == 1 && rng() < 0.6) (mainRot + 180f) % 360f else mainRot
                        if (placedU == 0 || rng() < 0.85) {
                            if (placeUConsole(gx, gz, rot)) {
                                placedU++
                            }
                        }
                        gx += step
                    }
                    gz += step
                    rIdx++
                }
                fillPerimeterRows(useDividers = false, maxRows = if (density == Density.DENSE) 2 else 1, skipChance = 0.35)
                gapFill(maxBoxes)
            }

            Archetype.CUBICLE_ISLANDS -> {
                // Separated 4-person cubicle pods with varied offsets and breathing space
                val primaryLen = if (verticalFlip) roomD else roomW
                val crossLen = if (verticalFlip) roomW else roomD
                val stepPrimary = if (density == Density.SPARSE) 7 else 6
                val stepCross = if (density == Density.SPARSE) 6 else 5
                val startPrimary = 1 + (rng() * 2.0).toInt()
                val startCross = 2 + (rng() * 2.0).toInt()
                val useDiv = rng() < 0.82

                var b = startCross
                var rowIdx = 0
                var placedIslands = 0
                while (b + 3 < crossLen) {
                    var a = startPrimary + (if (rowIdx % 2 == 1 && mirrorX) 1 else 0)
                    while (a + 4 <= primaryLen - 1) {
                        if (placedIslands == 0 || rng() < (if (density == Density.SPARSE) 0.72 else 0.90)) {
                            val ok = if (!verticalFlip) placeBatteryH(a, b, 2, useDiv, skipChance = 0.14)
                            else placeBatteryV(b, a, 2, useDiv, skipChance = 0.14)
                            if (ok) placedIslands++
                        }
                        a += stepPrimary
                    }
                    b += stepCross
                    rowIdx++
                }
                fillPerimeterRows(useDividers = useDiv, maxRows = if (density == Density.DENSE) 2 else 1, skipChance = 0.25)
                gapFill(maxBoxes)
            }

            Archetype.CALL_CENTER_ROWS -> {
                // Long segmented batteries with staggered aisles (H or V) and mixed divider usage
                val longLen = if (verticalFlip) roomD else roomW
                val crossLen = if (verticalFlip) roomW else roomD
                val startCross = 2 + (rng() * 2.0).toInt()
                val stepCross = if (density == Density.DENSE) 5 else 6
                val useDiv = rng() < 0.75

                var b = startCross
                var idx = 0
                while (b + 3 < crossLen) {
                    val leftFirst = (idx % 2 == 0) != mirrorX
                    var cursor = 1 + (rng() * 2.0).toInt()
                    var seg = 0
                    while (cursor + 4 <= longLen - 1) {
                        val targetPairs = if ((seg + (if (leftFirst) 0 else 1)) % 2 == 0) 3 else 2
                        val fitPairs = min(targetPairs, (longLen - 1 - cursor) / 2)
                        if (fitPairs >= 1) {
                            if (!verticalFlip) placeBatteryH(cursor, b, fitPairs, useDiv, skipChance = 0.10)
                            else placeBatteryV(b, cursor, fitPairs, useDiv, skipChance = 0.10)
                            cursor += fitPairs * 2 + 2
                            seg++
                        } else break
                    }
                    b += stepCross
                    idx++
                }
                if (density == Density.DENSE) {
                    fillPerimeterRows(useDividers = useDiv, maxRows = 2, skipChance = 0.22)
                }
                gapFill(maxBoxes)
            }

            Archetype.OPEN_STUDIO_PERIMETER -> {
                // Open floor center with perimeter rows on 2-3 walls + 1-2 freestanding islands/tables
                fillPerimeterRows(useDividers = rng() < 0.55, maxRows = if (density == Density.SPARSE) 2 else 3, skipChance = 0.18)
                if (minDim >= 10) {
                    val cx = (roomW / 2 - 2).coerceAtLeast(3)
                    val cz = (roomD / 2 - 1).coerceAtLeast(3)
                    if (rng() < 0.5) {
                        placeMeetingTable(cx, cz, segments = if (roomW >= 14) 2 else 1, vertical = rng() < 0.5)
                    } else {
                        placeLStation(cx, cz, listOf(0f, 90f, 180f, 270f)[(rng() * 4).toInt()], rng() < 0.5, withDividers = false, withVisitorChair = true)
                    }
                }
                gapFill(maxBoxes + 2, allowInterior = false)
            }

            Archetype.ABANDONED_CLUTTER -> {
                // Half-emptied / moved-out office: scattered desks, freestanding pedestals, lone chairs & lots of moving boxes
                val scatterDesks = 2 + (rng() * 4.0).toInt()
                val facings = charArrayOf('N', 'S', 'E', 'W')
                for (i in 0 until scatterDesks * 3) {
                    val gx = 1 + (rng() * maxOf(1, roomW - 3)).toInt()
                    val gz = 1 + (rng() * maxOf(1, roomD - 3)).toInt()
                    val f = facings[(rng() * 4.0).toInt()]
                    placeStraightDesk(gx, gz, f, allowWalkwayForChair = true, chairChance = 0.55, crtBias = 0.30)
                }
                // Scatter a couple of freestanding mobile pedestals and lone chairs
                val extras = 3 + (rng() * 3.0).toInt()
                for (i in 0 until extras) {
                    val gx = 1 + (rng() * maxOf(1, roomW - 2)).toInt()
                    val gz = 1 + (rng() * maxOf(1, roomD - 2)).toInt()
                    if (mgr.canRect(gx, gz, 1, 1, true, false)) {
                        val (cx, cz) = cellCenter(gx, gz)
                        mgr.markRect(mgr.box, gx, gz, 1, 1)
                        val rDeg = (rng() * 360.0).toFloat()
                        if (rng() < 0.5) {
                            addPlacement(OfficeModuleType.OFFICE_PEDESTAL, cx, cz, rDeg)
                        } else {
                            addPlacement(OfficeModuleType.CHAIR_SEAT, cx, cz, rDeg)
                            addChairProp(cx, cz, rDeg)
                        }
                    }
                }
                gapFill(maxBoxes + 4, allowInterior = true)
            }
        }

        return chosenArch
    }
}
