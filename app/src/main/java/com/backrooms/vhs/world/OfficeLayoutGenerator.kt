package com.backrooms.vhs.world

import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.map.ExplorationMapManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

/**
 * Adaptive 0.70m modular office layout generator ported from the Backrooms VHS office prototype.
 * Populates any rectangular Level 1 room with connected desks, L-stations, meeting tables,
 * 1.30m acoustic dividers (providing crouch-height cover), chairs, and lootable containers
 * while preserving clear walkways around all doors and staircases.
 */
internal object OfficeLayoutGenerator {

    const val CELL = 0.70f
    const val DESK_H = 0.75f
    const val DIV_H = 1.30f
    const val DIV_T = 0.08f

    enum class Archetype {
        MINI,
        NARROW,
        BULLPEN,
        BATTERIES,
        MAZE,
        MIXED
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
        denseMode: Boolean = true
    ) {
        val spanX = (maxX - minX).coerceAtLeast(0f)
        val spanZ = (maxZ - minZ).coerceAtLeast(0f)
        if (spanX < CELL * 4 || spanZ < CELL * 4) return

        val roomW = (spanX / CELL).toInt().coerceIn(4, 34)
        val roomD = (spanZ / CELL).toInt().coerceIn(4, 34)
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
            val isContainer = prop == OfficeDeskPropKind.CRT || prop == OfficeDeskPropKind.BOX_VHS || prop == OfficeDeskPropKind.CRT_LAMP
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

        fun pickProp(): OfficeDeskPropKind {
            val r = rng()
            return when {
                r < 0.45 -> OfficeDeskPropKind.CRT_LAMP
                r < 0.72 -> OfficeDeskPropKind.PAPERS
                r < 0.90 -> OfficeDeskPropKind.BOX_VHS
                else -> OfficeDeskPropKind.CRT
            }
        }

        fun spawnDeskUnit(gx: Int, gz: Int, facing: Char) {
            val cx: Float
            val cz: Float
            val rot: Float
            val chairX: Float
            val chairZ: Float
            val pedX: Float
            val pedZ: Float

            when (facing) {
                'S' -> {
                    cx = gridToWorldX(gx + 1f); cz = gridToWorldZ(gz + 0.5f); rot = 0f
                    chairX = cx - 0.16f + (rng().toFloat() - 0.5f) * 0.12f
                    chairZ = gridToWorldZ(gz + 1.48f) + (rng().toFloat() - 0.5f) * 0.10f
                    pedX = cx + 0.44f; pedZ = cz + 0.04f
                }
                'N' -> {
                    cx = gridToWorldX(gx + 1f); cz = gridToWorldZ(gz + 0.5f); rot = 180f
                    chairX = cx + 0.16f + (rng().toFloat() - 0.5f) * 0.12f
                    chairZ = gridToWorldZ(gz - 0.48f) + (rng().toFloat() - 0.5f) * 0.10f
                    pedX = cx - 0.44f; pedZ = cz - 0.04f
                }
                'E' -> {
                    cx = gridToWorldX(gx + 0.5f); cz = gridToWorldZ(gz + 1f); rot = -90f
                    chairX = gridToWorldX(gx + 1.48f) + (rng().toFloat() - 0.5f) * 0.10f
                    chairZ = cz + 0.16f + (rng().toFloat() - 0.5f) * 0.12f
                    pedX = cx + 0.04f; pedZ = cz - 0.44f
                }
                else -> { // 'W'
                    cx = gridToWorldX(gx + 0.5f); cz = gridToWorldZ(gz + 1f); rot = 90f
                    chairX = gridToWorldX(gx - 0.48f) + (rng().toFloat() - 0.5f) * 0.10f
                    chairZ = cz - 0.16f + (rng().toFloat() - 0.5f) * 0.12f
                    pedX = cx - 0.04f; pedZ = cz + 0.44f
                }
            }

            val prop = pickProp()
            addPlacement(OfficeModuleType.OFFICE_DESK_STRAIGHT, cx, cz, rot, false, prop)
            addDeskCollider(cx, cz, 1.40f, 0.70f, rot, "Escritorio de oficina", prop)

            if (rng() < 0.72) {
                addPlacement(OfficeModuleType.OFFICE_PEDESTAL, pedX, pedZ, rot)
            }
            if (rng() < 0.90) {
                val chairRot = rot + 180f + ((rng() - 0.5) * 32.0).toFloat()
                addPlacement(OfficeModuleType.CHAIR_SEAT, chairX, chairZ, chairRot)
                addChairProp(chairX, chairZ, chairRot)
            }
        }

        fun placeStraightDesk(gx: Int, gz: Int, facing: Char, allowWalkwayForChair: Boolean = true): Boolean {
            return when (facing) {
                'S' -> {
                    if (!mgr.canRect(gx, gz, 2, 1, false, false)) return false
                    if (!mgr.canRect(gx, gz + 1, 2, 1, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 2, 1)
                    mgr.markRect(mgr.chair, gx, gz + 1, 2, 1)
                    mgr.markRect(mgr.walkway, gx, gz + 2, 2, 1)
                    spawnDeskUnit(gx, gz, 'S')
                    true
                }
                'N' -> {
                    if (!mgr.canRect(gx, gz, 2, 1, false, false)) return false
                    if (!mgr.canRect(gx, gz - 1, 2, 1, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 2, 1)
                    mgr.markRect(mgr.chair, gx, gz - 1, 2, 1)
                    mgr.markRect(mgr.walkway, gx, gz - 2, 2, 1)
                    spawnDeskUnit(gx, gz, 'N')
                    true
                }
                'E' -> {
                    if (!mgr.canRect(gx, gz, 1, 2, false, false)) return false
                    if (!mgr.canRect(gx + 1, gz, 1, 2, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 1, 2)
                    mgr.markRect(mgr.chair, gx + 1, gz, 1, 2)
                    mgr.markRect(mgr.walkway, gx + 2, gz, 1, 2)
                    spawnDeskUnit(gx, gz, 'E')
                    true
                }
                else -> {
                    if (!mgr.canRect(gx, gz, 1, 2, false, false)) return false
                    if (!mgr.canRect(gx - 1, gz, 1, 2, allowWalkwayForChair, false)) return false
                    mgr.markRect(mgr.desk, gx, gz, 1, 2)
                    mgr.markRect(mgr.chair, gx - 1, gz, 1, 2)
                    mgr.markRect(mgr.walkway, gx - 2, gz, 1, 2)
                    spawnDeskUnit(gx, gz, 'W')
                    true
                }
            }
        }

        fun placeBatteryH(x0: Int, zTop: Int, pairs: Int, useDividers: Boolean = true): Boolean {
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
                spawnDeskUnit(gx, zTop, 'N')
                spawnDeskUnit(gx, zTop + 1, 'S')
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
                // One continuous spine collider for the whole divider row + short cross ribs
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

        fun placeBatteryV(xLeft: Int, z0: Int, pairs: Int, useDividers: Boolean = true): Boolean {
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
                spawnDeskUnit(xLeft, gz, 'W')
                spawnDeskUnit(xLeft + 1, gz, 'E')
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

        fun placeWallRowH(x0: Int, gz: Int, count: Int, facing: Char, withDividers: Boolean = true): Int {
            var placed = 0
            val startX = ArrayList<Int>()
            for (k in 0 until count) {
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

        fun placeWallRowV(gx: Int, z0: Int, count: Int, facing: Char, withDividers: Boolean = true): Int {
            var placed = 0
            val startZ = ArrayList<Int>()
            for (k in 0 until count) {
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

        fun fillPerimeterRows(useDividers: Boolean, maxRows: Int) {
            data class SideDef(val axis: Char, val idx: Int, val facing: Char)
            val sides = mutableListOf(
                SideDef('H', 0, 'S'),
                SideDef('H', roomD - 1, 'N'),
                SideDef('V', 0, 'E'),
                SideDef('V', roomW - 1, 'W')
            )
            if (maxRows < 4) {
                for (i in sides.size - 1 downTo 1) {
                    val j = (rng() * (i + 1)).toInt()
                    val tmp = sides[i]; sides[i] = sides[j]; sides[j] = tmp
                }
            }
            var used = 0
            for (s in sides) {
                if (used >= maxRows) break
                var any = false
                if (s.axis == 'H') {
                    var gx = 0
                    while (gx + 2 <= roomW) {
                        val cnt = placeWallRowH(gx, s.idx, (roomW - gx) / 2, s.facing, useDividers && rng() < 0.72)
                        if (cnt > 0) { gx += cnt * 2; any = true } else gx++
                    }
                } else {
                    var gz = 0
                    while (gz + 2 <= roomD) {
                        val cnt = placeWallRowV(s.idx, gz, (roomD - gz) / 2, s.facing, useDividers && rng() < 0.72)
                        if (cnt > 0) { gz += cnt * 2; any = true } else gz++
                    }
                }
                if (any) used++
            }
        }

        fun placeCornerL(gx: Int, gz: Int, rotDeg: Float, mirror: Boolean): Boolean {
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
            val prop = if (rng() < 0.8) OfficeDeskPropKind.CRT_LAMP else OfficeDeskPropKind.PAPERS
            addPlacement(OfficeModuleType.OFFICE_DESK_L, cx, cz, rotDeg, mirror, prop)
            addDeskCollider(cx, cz, 1.40f, 1.40f, rotDeg, "Escritorio ejecutivo", prop)

            val chairRot = rotDeg + (if (mirror) -135f else 135f) + ((rng() - 0.5) * 28.0).toFloat()
            addPlacement(OfficeModuleType.CHAIR_SEAT, spx, spz, chairRot)
            addChairProp(spx, spz, chairRot)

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
            if (mgr.inBounds(sgx, sgz)) mgr.chair.add(mgr.key(sgx, sgz))
            return true
        }

        fun placeMeetingTable(gx: Int, gz: Int, segments: Int = 2): Boolean {
            val w = segments * 2
            if (!mgr.canRect(gx, gz, w, 2, false, false)) return false
            if (!mgr.canRect(gx, gz - 1, w, 1, false, false)) return false
            if (!mgr.canRect(gx, gz + 2, w, 1, false, false)) return false
            if (!mgr.canRect(gx, gz - 2, w, 1, true, false)) return false
            if (!mgr.canRect(gx, gz + 3, w, 1, true, false)) return false
            if (!mgr.canRect(gx - 1, gz, 1, 2, true, true)) return false
            if (!mgr.canRect(gx + w, gz, 1, 2, true, true)) return false

            mgr.markRect(mgr.desk, gx, gz, w, 2)
            mgr.markRect(mgr.chair, gx, gz - 1, w, 1)
            mgr.markRect(mgr.chair, gx, gz + 2, w, 1)
            mgr.markRect(mgr.walkway, gx, gz - 2, w, 1)
            mgr.markRect(mgr.walkway, gx, gz + 3, w, 1)
            mgr.markRect(mgr.walkway, gx - 1, gz, 1, 2)
            mgr.markRect(mgr.walkway, gx + w, gz, 1, 2)

            val mz = gridToWorldZ(gz + 1f)
            for (s in 0 until segments) {
                val prop = if (s == 0) OfficeDeskPropKind.PAPERS else if (rng() < 0.6) OfficeDeskPropKind.CRT else OfficeDeskPropKind.NONE
                val tx = gridToWorldX(gx + s * 2 + 1f)
                addPlacement(OfficeModuleType.OFFICE_DESK_BRIDGE, tx, mz, 0f, false, prop)
                addDeskCollider(tx, mz, 1.40f, 0.70f, 0f, "Mesa de juntas", prop)
            }

            val seatOffsets = if (segments == 2) listOf(0.65f, 2.0f, 3.35f) else listOf(0.55f, 1.45f)
            for (off in seatOffsets) {
                if (rng() < 0.88) {
                    val p = 0.24f + rng().toFloat() * 0.20f
                    val cr = 180f + ((rng() - 0.5) * 40.0).toFloat()
                    val sx = gridToWorldX(gx + off); val sz = mz + 0.70f + p
                    addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                    addChairProp(sx, sz, cr)
                }
                if (rng() < 0.88) {
                    val p = 0.24f + rng().toFloat() * 0.20f
                    val cr = ((rng() - 0.5) * 40.0).toFloat()
                    val sx = gridToWorldX(gx + off); val sz = mz - 0.70f - p
                    addPlacement(OfficeModuleType.CHAIR_SEAT, sx, sz, cr)
                    addChairProp(sx, sz, cr)
                }
            }
            return true
        }

        fun gapFill(maxBoxes: Int) {
            var added = 0
            val candidates = ArrayList<Pair<Int, Int>>()
            for (gz in 0 until roomD) {
                for (gx in 0 until roomW) {
                    val isEdge = gx == 0 || gx == roomW - 1 || gz == 0 || gz == roomD - 1
                    if (!isEdge) continue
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
                val bx = cx + (rng().toFloat() - 0.5f) * 0.12f
                val bz = cz + (rng().toFloat() - 0.5f) * 0.12f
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

        // Pick archetype adaptively from room dimensions
        val minDim = min(roomW, roomD)
        val maxDim = maxOf(roomW, roomD)
        val area = roomW * roomD
        val chosenArch = when {
            minDim <= 5 && maxDim <= 6 -> Archetype.MINI
            minDim <= 5 -> Archetype.NARROW
            area <= 56 -> if (rng() < 0.5) Archetype.MIXED else Archetype.BULLPEN
            else -> {
                val list = arrayOf(Archetype.BULLPEN, Archetype.BATTERIES, Archetype.MAZE, Archetype.MIXED)
                list[(rng() * list.size).toInt().coerceIn(0, list.lastIndex)]
            }
        }

        val verticalFlip = if (roomW != roomD) (roomD > roomW) else (rng() < 0.45)
        val mirrorX = rng() < 0.5
        val maxBoxes = maxOf(2, (area / 45.0).toInt())

        when (chosenArch) {
            Archetype.MINI, Archetype.NARROW -> {
                fillPerimeterRows(useDividers = denseMode, maxRows = if (denseMode) 4 else 2)
                gapFill(maxBoxes)
            }
            Archetype.BULLPEN -> {
                val primaryLen = if (verticalFlip) roomD else roomW
                val crossLen = if (verticalFlip) roomW else roomD
                val stepX = if (primaryLen >= 10 && primaryLen % 6 == 4) 6 else 5
                val marginStart = if (primaryLen >= 12) 1 else if (primaryLen % 2 == 0) 0 else 1
                val islandX = ArrayList<Int>()
                var a = marginStart
                while (a + 4 <= primaryLen) {
                    islandX.add(a)
                    a += stepX
                }
                var b = 2
                while (b + 3 < crossLen) {
                    for (ix in islandX) {
                        if (!verticalFlip) placeBatteryH(ix, b, 2, true)
                        else placeBatteryV(b, ix, 2, true)
                    }
                    b += 5
                }
                if (denseMode) fillPerimeterRows(useDividers = true, maxRows = 4)
                gapFill(maxBoxes)
            }
            Archetype.BATTERIES -> {
                val longLen = if (verticalFlip) roomD else roomW
                val crossLen = if (verticalFlip) roomW else roomD
                val pairs = maxOf(2, (longLen - 2) / 2)
                val startPos = maxOf(0, (longLen - pairs * 2) / 2)
                val bands = ArrayList<Int>()
                var b = 2
                while (b + 3 < crossLen) { bands.add(b); b += 5 }
                if (bands.isEmpty() && crossLen >= 6) bands.add((crossLen - 2) / 2)
                bands.forEachIndexed { idx, band ->
                    val shift = if (longLen - pairs * 2 >= 4 && idx % 2 == 1) (if (rng() < 0.5) -1 else 1) else 0
                    val pos = (startPos + shift).coerceIn(1, maxOf(1, longLen - pairs * 2 - 1))
                    if (!verticalFlip) placeBatteryH(pos, band, pairs, idx == 0 || rng() < 0.85)
                    else placeBatteryV(band, pos, pairs, idx == 0 || rng() < 0.85)
                }
                if (denseMode) fillPerimeterRows(useDividers = true, maxRows = 4)
                gapFill(maxBoxes)
            }
            Archetype.MAZE -> {
                val longLen = if (verticalFlip) roomD else roomW
                val crossLen = if (verticalFlip) roomW else roomD
                val bands = ArrayList<Int>()
                var b = 2
                while (b + 3 < crossLen) { bands.add(b); b += 5 }
                bands.forEachIndexed { idx, band ->
                    val leftFirst = (idx % 2 == 0) != mirrorX
                    var cursor = 1
                    var seg = 0
                    while (cursor + 4 <= longLen - 1) {
                        val targetPairs = if ((seg + (if (leftFirst) 0 else 1)) % 2 == 0) 3 else 2
                        val fitPairs = min(targetPairs, (longLen - 1 - cursor) / 2)
                        if (fitPairs >= 1) {
                            if (!verticalFlip) placeBatteryH(cursor, band, fitPairs, true)
                            else placeBatteryV(band, cursor, fitPairs, true)
                            cursor += fitPairs * 2 + 2
                            seg++
                        } else break
                    }
                }
                if (denseMode) fillPerimeterRows(useDividers = true, maxRows = 2)
                gapFill(maxBoxes + 1)
            }
            Archetype.MIXED -> {
                // Executive L-desk in a quiet corner + meeting table + perimeter rows
                val corners = listOf(
                    Triple(0, 0, 0f to true),
                    Triple(roomW - 2, 0, 0f to false),
                    Triple(0, roomD - 2, 180f to false),
                    Triple(roomW - 2, roomD - 2, 180f to true)
                )
                val pick = corners[(rng() * corners.size).toInt().coerceIn(0, corners.lastIndex)]
                placeCornerL(pick.first, pick.second, pick.third.first, pick.third.second)

                if (roomW >= 8 && roomD >= 8) {
                    val segs = if (roomW >= 12) 2 else 1
                    val mx = ((roomW - segs * 2) / 2).coerceAtLeast(1)
                    val mz = ((roomD - 2) / 2).coerceAtLeast(2)
                    placeMeetingTable(mx, mz, segs)
                }
                fillPerimeterRows(useDividers = true, maxRows = 4)
                gapFill(maxBoxes)
            }
        }
    }
}
