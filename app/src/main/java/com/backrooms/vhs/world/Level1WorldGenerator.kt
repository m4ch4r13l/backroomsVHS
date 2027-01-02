package com.backrooms.vhs.world

import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.map.ExplorationMapManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Upgraded Level 1 (Habitable Zone) procedural generator.
 *
 * Delivers cohesive, grounded industrial architecture across the 40m x 40m chunk grid:
 * - Multi-floor profiles (-1 Sótano, 0 Principal, +1 Entrepiso)
 * - Open 2x2 and 2x4 PARKING blocks with real 2.7x5.2m bays, lane arrows, wheel-stops, bollards & 10m column grid
 * - WAREHOUSE chunks with parallel rows of open shelving racks forming walkable aisles & cargo pallet clusters
 * - CORRIDORS chunks with realistic 3.5-5m concrete service corridors, pilasters, side shelves & alcoves
 * - SPLIT_3_ROOMS chunks with themed rooms (storage, office, infirmary) whose furniture sits flush against walls
 * - Rare settlements inside SPLIT_3_ROOMS (warm tripod beacon, 4-legged camp cot, crate stack & interactive NPC)
 * - Symmetric open-shaft bidirectional stairs aligned 1:1 between adjacent floors with clear landings & sightlines
 * - Structural ceiling beams, overhead utility pipes & dense rhythmic fluorescent fixtures (~10m bays)
 */
class Level1WorldGenerator(
    private val seed: Long,
    private val minExitDist: Int = DEFAULT_MIN_EXIT_DIST
) {
    private val seedStr = "nivel-1-$seed"
    private val propIdGen = AtomicLong(400_000L)

    data class ParkingBlock(val id: String, val wide: Boolean)

    data class StairConnection(
        val targetFloor: Int,
        val gridLx: Float,
        val gridLz: Float,
        val rotY: Float
    )

    private class Float2(val x: Float, val z: Float)

    private fun makeRng(key: String): () -> Double {
        var h = 2166136261u.toInt()
        for (i in key.indices) {
            h = h xor key[i].code
            h *= 16777619
        }
        return {
            h += 0x6D2B79F5
            var t = (h xor (h ushr 15)) * (1 or h)
            t = t xor (t + ((t xor (t ushr 7)) * (61 or t)))
            ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
        }
    }

    private fun getWorldVertex(gx: Double, gy: Double, floor: Int): Float2 {
        val rng = makeRng("$seedStr|F$floor|V|${gx.toInt()}|${gy.toInt()}")
        val wx = (gx + (rng() * 2.0 - 1.0) * MAX_WARP) * CS
        val wz = (gy + (rng() * 2.0 - 1.0) * MAX_WARP) * CS
        return Float2(wx.toFloat(), wz.toFloat())
    }

    fun getParkingBlock(cx: Int, cy: Int, floor: Int): ParkingBlock? {
        val fp = Level1FloorProfile.fromFloor(floor)
        val bx = floor(cx / 2.0).toInt()
        val by = floor(cy / 2.0).toInt()
        val rng = makeRng("$seedStr|F$floor|P2|$bx|$by")
        if (rng() >= fp.parkingChance) return null
        val pairX = if (bx % 2 == 0) bx else bx - 1
        val rngWide = makeRng("$seedStr|F$floor|P2W|$pairX|$by")
        return if (rngWide() < 0.30) {
            ParkingBlock("f${floor}_p2x4_${pairX}_$by", wide = true)
        } else {
            ParkingBlock("f${floor}_p2x2_${bx}_$by", wide = false)
        }
    }

    fun getZone(cx: Int, cy: Int, floor: Int): Level1Zone {
        val fp = Level1FloorProfile.fromFloor(floor)
        if (cx == 0 && cy == 0) return Level1Zone.PARKING // Dramatic wide opening parking bay
        if (getParkingBlock(cx, cy, floor) != null) return Level1Zone.PARKING
        val rng = makeRng("$seedStr|F$floor|Z|$cx|$cy")
        val r = rng()
        return when {
            r < fp.corridorCutoff -> Level1Zone.CORRIDORS
            r < fp.warehouseCutoff -> Level1Zone.WAREHOUSE
            else -> Level1Zone.SPLIT_3_ROOMS
        }
    }

    /**
     * Symmetric bidirectional stair connection:
     * Both floors share the EXACT same chunk (cx, cy) and shaft position (lx, lz),
     * placed cleanly inside [5.2..10.8] grid cells so both landings remain well inside the chunk.
     * Lower floor (isUp = true) uses baseRot; upper floor (isUp = false) uses baseRot + PI,
     * aligning both openings and sightlines into one continuous physical stairwell!
     */
    fun getStairConnection(cx: Int, cy: Int, floor: Int): StairConnection? {
        val dist = hypot(cx.toDouble(), cy.toDouble())
        if (dist < minExitDist.coerceAtLeast(1)) return null

        val rUp = makeRng("$seedStr|STAIR_0_1|$cx|$cy")
        val hasStair01 = rUp() < 0.16
        if (hasStair01) {
            if (floor == 0 || floor == 1) {
                val lx = (5.6 + rUp() * 4.8).toFloat()
                val lz = (5.6 + rUp() * 4.8).toFloat()
                val baseRot = (floor(rUp() * 4.0).toInt()) * (PI.toFloat() * 0.5f)
                val rot = if (floor == 0) baseRot else baseRot + PI.toFloat()
                return StairConnection(
                    targetFloor = if (floor == 0) 1 else 0,
                    gridLx = lx,
                    gridLz = lz,
                    rotY = rot
                )
            }
            // Do not place a -1 <-> 0 stair in the exact same (cx, cy) as a 0 <-> +1 stair
            return null
        }

        if (floor == -1 || floor == 0) {
            val rDn = makeRng("$seedStr|STAIR_-1_0|$cx|$cy")
            if (rDn() < 0.16) {
                val lx = (5.6 + rDn() * 4.8).toFloat()
                val lz = (5.6 + rDn() * 4.8).toFloat()
                val baseRot = (floor(rDn() * 4.0).toInt()) * (PI.toFloat() * 0.5f)
                val rot = if (floor == -1) baseRot else baseRot + PI.toFloat()
                return StairConnection(
                    targetFloor = if (floor == 0) -1 else 0,
                    gridLx = lx,
                    gridLz = lz,
                    rotY = rot
                )
            }
        }
        return null
    }

    enum class SplitRoomRole {
        STORAGE,
        OFFICE,
        INFIRMARY
    }

    data class SplitRoomDef(
        val x0: Int,
        val z0: Int,
        val x1: Int,
        val z1: Int,
        val role: SplitRoomRole
    ) {
        val widthCells: Int get() = x1 - x0
        val depthCells: Int get() = z1 - z0
        val areaCells: Int get() = widthCells * depthCells
        fun centerWorld(wx0: Float, wz0: Float): Pair<Float, Float> =
            Pair(wx0 + (x0 + x1) * 0.5f * CS, wz0 + (z0 + z1) * 0.5f * CS)
        fun containsCell(lx: Int, lz: Int): Boolean = lx in x0 until x1 && lz in z0 until z1
    }

    data class SplitWallCut(
        val isHorizontal: Boolean,
        val fixedCoord: Int,
        val start: Int,
        val end: Int,
        val roomA: Int,
        val roomB: Int
    )

    data class Split3RoomsLayout(
        val topology: Int,
        val rooms: List<SplitRoomDef>,
        val wallCuts: List<SplitWallCut>,
        val traderRoomIndex: Int,
        val darkRoomIndex: Int
    )

    /**
     * Deterministically partitions a 16x16 SPLIT_3_ROOMS chunk into 3 non-overlapping rooms
     * using 6 distinct topologies (T-Left, T-Right, T-Top, T-Bottom, 3 Vertical Strips, 3 Horizontal Strips)
     * with widely varied room dimensions (4..11 cells) and shuffled room roles.
     */
    fun computeSplit3RoomsLayout(cx: Int, cy: Int, floor: Int): Split3RoomsLayout {
        val lrng = makeRng("$seedStr|F$floor|SPLIT3_V2|$cx|$cy")
        val topology = (lrng() * 6.0).toInt().coerceIn(0, 5)

        class RawRect(val x0: Int, val z0: Int, val x1: Int, val z1: Int)
        val rawRects: List<RawRect>
        val cuts: List<SplitWallCut>

        when (topology) {
            0 -> { // T_LEFT: West tall room + East 2 stacked
                val main = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                val sub = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                rawRects = listOf(RawRect(0, 0, main, C), RawRect(main, 0, C, sub), RawRect(main, sub, C, C))
                cuts = listOf(
                    SplitWallCut(false, main, 0, sub, 0, 1),
                    SplitWallCut(false, main, sub, C, 0, 2),
                    SplitWallCut(true, sub, main, C, 1, 2)
                )
            }
            1 -> { // T_RIGHT: West 2 stacked + East tall room
                val main = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                val sub = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                rawRects = listOf(RawRect(main, 0, C, C), RawRect(0, 0, main, sub), RawRect(0, sub, main, C))
                cuts = listOf(
                    SplitWallCut(false, main, 0, sub, 1, 0),
                    SplitWallCut(false, main, sub, C, 2, 0),
                    SplitWallCut(true, sub, 0, main, 1, 2)
                )
            }
            2 -> { // T_TOP: North wide room + South 2 side-by-side
                val main = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                val sub = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                rawRects = listOf(RawRect(0, 0, C, main), RawRect(0, main, sub, C), RawRect(sub, main, C, C))
                cuts = listOf(
                    SplitWallCut(true, main, 0, sub, 0, 1),
                    SplitWallCut(true, main, sub, C, 0, 2),
                    SplitWallCut(false, sub, main, C, 1, 2)
                )
            }
            3 -> { // T_BOTTOM: North 2 side-by-side + South wide room
                val main = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                val sub = 5 + (lrng() * 7.0).toInt().coerceIn(0, 6)
                rawRects = listOf(RawRect(0, main, C, C), RawRect(0, 0, sub, main), RawRect(sub, 0, C, main))
                cuts = listOf(
                    SplitWallCut(true, main, 0, sub, 1, 0),
                    SplitWallCut(true, main, sub, C, 2, 0),
                    SplitWallCut(false, sub, 0, main, 1, 2)
                )
            }
            4 -> { // STRIPS_V: 3 vertical bands of varying widths
                val s1 = 4 + (lrng() * 3.0).toInt().coerceIn(0, 2)
                val s2 = 10 + (lrng() * 3.0).toInt().coerceIn(0, 2)
                rawRects = listOf(RawRect(0, 0, s1, C), RawRect(s1, 0, s2, C), RawRect(s2, 0, C, C))
                cuts = listOf(
                    SplitWallCut(false, s1, 0, C, 0, 1),
                    SplitWallCut(false, s2, 0, C, 1, 2)
                )
            }
            else -> { // STRIPS_H: 3 horizontal bands of varying depths
                val s1 = 4 + (lrng() * 3.0).toInt().coerceIn(0, 2)
                val s2 = 10 + (lrng() * 3.0).toInt().coerceIn(0, 2)
                rawRects = listOf(RawRect(0, 0, C, s1), RawRect(0, s1, C, s2), RawRect(0, s2, C, C))
                cuts = listOf(
                    SplitWallCut(true, s1, 0, C, 0, 1),
                    SplitWallCut(true, s2, 0, C, 1, 2)
                )
            }
        }

        val areas = rawRects.map { (it.x1 - it.x0) * (it.z1 - it.z0) }
        val traderRoomIndex = areas.indices.maxByOrNull { areas[it] } ?: 0
        val hasOutpost = hasTraderOutpost(cx, cy, floor)
        val darkCandidates = areas.indices.filter { !hasOutpost || it != traderRoomIndex }
        val darkRoomIndex = darkCandidates.minByOrNull { areas[it] } ?: 2

        val roles = arrayOf(SplitRoomRole.OFFICE, SplitRoomRole.STORAGE, SplitRoomRole.INFIRMARY)
        if (hasOutpost) {
            val otherRoles = if (lrng() < 0.5) {
                arrayOf(SplitRoomRole.OFFICE, SplitRoomRole.INFIRMARY)
            } else {
                arrayOf(SplitRoomRole.INFIRMARY, SplitRoomRole.OFFICE)
            }
            var oi = 0
            for (i in 0..2) {
                roles[i] = if (i == traderRoomIndex) SplitRoomRole.STORAGE else otherRoles[oi++]
            }
        } else {
            val roleRoll = lrng()
            val pool = when {
                roleRoll < 0.44 -> mutableListOf(SplitRoomRole.OFFICE, SplitRoomRole.STORAGE, SplitRoomRole.INFIRMARY)
                roleRoll < 0.76 -> mutableListOf(SplitRoomRole.OFFICE, SplitRoomRole.OFFICE, SplitRoomRole.STORAGE)
                else -> mutableListOf(SplitRoomRole.OFFICE, SplitRoomRole.OFFICE, SplitRoomRole.INFIRMARY)
            }
            for (i in pool.size - 1 downTo 1) {
                val j = (lrng() * (i + 1)).toInt()
                val tmp = pool[i]; pool[i] = pool[j]; pool[j] = tmp
            }
            for (i in 0..2) roles[i] = pool[i]
        }

        val rooms = rawRects.mapIndexed { idx, r ->
            SplitRoomDef(r.x0, r.z0, r.x1, r.z1, roles[idx])
        }
        return Split3RoomsLayout(topology, rooms, cuts, traderRoomIndex, darkRoomIndex)
    }

    /**
     * Pure deterministic check for whether chunk (cx, cy, floor) hosts a trader_outpost
     * inside its enclosed SPLIT_3_ROOMS chamber. Used both during generation and by DebugTeleportFinder.
     */
    fun hasTraderOutpost(cx: Int, cy: Int, floor: Int): Boolean {
        if (getZone(cx, cy, floor) != Level1Zone.SPLIT_3_ROOMS) return false
        val fp = Level1FloorProfile.fromFloor(floor)
        val rOutpost = makeRng("$seedStr|F$floor|TRADER_OUTPOST|$cx|$cy")
        return rOutpost() < fp.settlementProb
    }

    fun getTraderOutpostCenter(cx: Int, cy: Int, floor: Int = 0): Pair<Float, Float> {
        val wx0 = cx * C * CS
        val wz0 = cy * C * CS
        val layout = computeSplit3RoomsLayout(cx, cy, floor)
        return layout.rooms[layout.traderRoomIndex].centerWorld(wx0, wz0)
    }

    fun getSplitRoomCenter(cx: Int, cy: Int, floor: Int, role: SplitRoomRole): Pair<Float, Float>? {
        val layout = computeSplit3RoomsLayout(cx, cy, floor)
        val room = layout.rooms.firstOrNull { it.role == role } ?: return null
        return room.centerWorld(cx * C * CS, cy * C * CS)
    }

    fun getDarkRoomCenter(cx: Int, cy: Int, floor: Int): Pair<Float, Float> {
        val wx0 = cx * C * CS
        val wz0 = cy * C * CS
        if (getZone(cx, cy, floor) == Level1Zone.SPLIT_3_ROOMS) {
            val layout = computeSplit3RoomsLayout(cx, cy, floor)
            return layout.rooms[layout.darkRoomIndex].centerWorld(wx0, wz0)
        }
        return Pair(wx0 + 20f, wz0 + 20f)
    }

    /**
     * Deterministic future Level 2 service hatch / industrial stair hook in PARKING or WAREHOUSE
     * at chunk distance >= minExitDist (locally configured, or 100 chunks on global Online).
     */
    fun hasLevel2ExitHook(cx: Int, cy: Int, floor: Int): Boolean {
        val dist = hypot(cx.toDouble(), cy.toDouble())
        if (dist < minExitDist.coerceAtLeast(1)) return false
        val zone = getZone(cx, cy, floor)
        if (zone != Level1Zone.PARKING && zone != Level1Zone.WAREHOUSE) return false
        if (getStairConnection(cx, cy, floor) != null) return false
        val rHook = makeRng("$seedStr|F$floor|L2_HOOK|$cx|$cy")
        return rHook() < 0.08
    }

    fun getLevel2ExitHookPos(cx: Int, cy: Int): Pair<Float, Float> {
        val wx0 = cx * C * CS
        val wz0 = cy * C * CS
        return Pair(wx0 + 20.0f, wz0 + 4.2f)
    }

    fun hasPuddlesInChunk(cx: Int, cy: Int, floor: Int): Boolean {
        val fp = Level1FloorProfile.fromFloor(floor)
        val rng = makeRng("$seedStr|F$floor|L1|C|$cx|$cy")
        return rng() < fp.puddleProb
    }

    fun hasDarkRoomInChunk(cx: Int, cy: Int, floor: Int): Boolean {
        if (floor == -1) return true
        if (getZone(cx, cy, floor) != Level1Zone.SPLIT_3_ROOMS) return false
        val rDark = makeRng("$seedStr|F$floor|DARK_RM|$cx|$cy")
        return rDark() < 0.34
    }

    fun findNearestStair(floor: Int, originCx: Int, originCz: Int): StairPortal? {
        val maxR = minExitDist.coerceAtLeast(1) + 24
        var best: StairPortal? = null
        var bestDistSq = Double.MAX_VALUE
        for (r in 0..maxR) {
            for (dx in -r..r) {
                for (dz in -r..r) {
                    if (maxOf(abs(dx), abs(dz)) != r) continue
                    val cx = originCx + dx
                    val cz = originCz + dz
                    val conn = getStairConnection(cx, cz, floor) ?: continue
                    val wx = (cx * C + conn.gridLx) * CS
                    val wz = (cz * C + conn.gridLz) * CS
                    val ox = (originCx * C + 8f) * CS
                    val oz = (originCz * C + 8f) * CS
                    val dSq = (wx - ox) * (wx - ox).toDouble() + (wz - oz) * (wz - oz).toDouble()
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq
                        best = StairPortal(
                            fromFloor = floor,
                            toFloor = conn.targetFloor,
                            chunkX = cx,
                            chunkZ = cz,
                            localX = conn.gridLx * CS,
                            localZ = conn.gridLz * CS,
                            worldX = wx,
                            worldZ = wz,
                            rotY = conn.rotY
                        )
                    }
                }
            }
            if (best != null && r >= minExitDist + 2) return best
        }
        return best
    }

    fun getSharedBorder(axis: Char, bx: Int, by: Int, floor: Int): IntArray {
        val arr = IntArray(C)
        val cAx = if (axis == 'H') bx else bx - 1
        val cAz = if (axis == 'H') by - 1 else by
        val zA = getZone(cAx, cAz, floor)
        val zB = getZone(bx, by, floor)

        if (zA == Level1Zone.PARKING && zB == Level1Zone.PARKING) {
            val pA = getParkingBlock(cAx, cAz, floor)
            val pB = getParkingBlock(bx, by, floor)
            if (pA != null && pB != null && pA.id == pB.id) return arr
        }
        if (zA == Level1Zone.WAREHOUSE && zB == Level1Zone.WAREHOUSE) return arr
        if (zA == Level1Zone.CORRIDORS && zB == Level1Zone.CORRIDORS) {
            arr.fill(1)
            for (i in 2..4) arr[i] = 0
            for (i in 7..8) arr[i] = 0
            for (i in 11..13) arr[i] = 0
            return arr
        }
        if (zA == Level1Zone.SPLIT_3_ROOMS || zB == Level1Zone.SPLIT_3_ROOMS) {
            arr.fill(1)
            // Fully closed walls on all 4 sides (no open wall holes).
            // Checkerboard border parity gives every chunk EXACTLY 1 horizontal door (N or S)
            // and 1 vertical door (W or E), keeping total exterior doors at 2 per chunk.
            val isEvenBorder = ((bx + by + floor) and 1) == 0
            if (isEvenBorder) {
                if (axis == 'H') {
                    val dH = 12 + (abs(bx * 7 + by * 13 + floor * 3) % 2) // 12..13 (aligns with CORRIDORS & right-side rooms)
                    arr[dH] = 2
                } else {
                    val dV = 2 + (abs(bx * 11 + by * 5 + floor * 7) % 2) // 2..3 (aligns with CORRIDORS & top-side rooms)
                    arr[dV] = 2
                }
            }
            return arr
        }
        for (i in 3..12) arr[i] = 0
        arr[0] = 1; arr[1] = 1; arr[14] = 1; arr[15] = 1
        return arr
    }

    fun generateChunk(
        chunkX: Int,
        chunkZ: Int,
        floor: Int,
        isPortalPreview: Boolean,
        powerState: Level1PowerState,
        mapManager: ExplorationMapManager? = null
    ): Chunk {
        val fp = Level1FloorProfile.fromFloor(floor)
        val rng = makeRng("$seedStr|F$floor|L1|C|$chunkX|$chunkZ")
        val zone = getZone(chunkX, chunkZ, floor)
        val gx0 = chunkX * C
        val gy0 = chunkZ * C
        val wx0 = gx0 * CS
        val wz0 = gy0 * CS
        val chunkSpan = C * CS // 40.0m

        val cells = Array(C) { lx ->
            Array(C) { lz ->
                ArchitectureCell(
                    localX = lx,
                    localZ = lz,
                    ceilingHeight = WALL_H,
                    zoneType = ZoneType.LIMINAL,
                    isDarkZone = (powerState == Level1PowerState.BLACKOUT || floor == -1),
                    roomType = when (zone) {
                        Level1Zone.PARKING -> RoomType.OFFICE_HALL
                        Level1Zone.WAREHOUSE -> RoomType.SUPPLY_ROOM
                        Level1Zone.CORRIDORS -> RoomType.CORRIDOR
                        Level1Zone.SPLIT_3_ROOMS -> RoomType.OFFICE_HALL
                    }
                )
            }
        }

        val chunk = Chunk(chunkX, chunkZ, LevelType.LEVEL_1, cells).apply {
            this.floor = floor
            this.isPortalPreview = isPortalPreview
            this.useLevel1Geometry = true
            this.level1Zone = zone
            this.level1FloorProfile = fp
        }

        val vx = FloatArray((C + 1) * (C + 1))
        val vz = FloatArray((C + 1) * (C + 1))
        for (lz in 0..C) {
            for (lx in 0..C) {
                val p = getWorldVertex((gx0 + lx).toDouble(), (gy0 + lz).toDouble(), floor)
                val idx = lz * (C + 1) + lx
                vx[idx] = p.x
                vz[idx] = p.z
            }
        }
        val grid = WarpedFloorGrid(vx, vz)
        chunk.warpedGrid = grid

        val hWall = Array(C + 1) { IntArray(C) }
        val vWall = Array(C) { IntArray(C + 1) }
        val top = getSharedBorder('H', chunkX, chunkZ, floor)
        val bottom = getSharedBorder('H', chunkX, chunkZ + 1, floor)
        val left = getSharedBorder('V', chunkX, chunkZ, floor)
        val right = getSharedBorder('V', chunkX + 1, chunkZ, floor)
        for (i in 0 until C) {
            hWall[0][i] = top[i]
            hWall[C][i] = bottom[i]
            vWall[i][0] = left[i]
            vWall[i][C] = right[i]
        }

        // Prepare symmetric bidirectional stair portal FIRST so we keep its shaft & landings 100% unobstructed
        val stairConn = getStairConnection(chunkX, chunkZ, floor)
        val stairPortal = if (stairConn != null) {
            StairPortal(
                fromFloor = floor,
                toFloor = stairConn.targetFloor,
                chunkX = chunkX,
                chunkZ = chunkZ,
                localX = stairConn.gridLx * CS,
                localZ = stairConn.gridLz * CS,
                worldX = (gx0 + stairConn.gridLx) * CS,
                worldZ = (gy0 + stairConn.gridLz) * CS,
                rotY = stairConn.rotY
            )
        } else null
        chunk.stairPortal = stairPortal

        val stairClearance = stairPortal?.holeBounds(extraWidthPad = 1.6f, extraLenPad = 2.6f)
        fun blocksStair(wx: Float, wz: Float, extraPad: Float = 0.4f): Boolean {
            val sb = stairClearance ?: return false
            return wx >= sb.minX - extraPad && wx <= sb.maxX + extraPad &&
                wz >= sb.minZ - extraPad && wz <= sb.maxZ + extraPad
        }

        fun blocksStairBox(wx: Float, wz: Float, halfW: Float, halfD: Float): Boolean {
            val sb = stairClearance ?: return false
            return (wx + halfW) >= sb.minX && (wx - halfW) <= sb.maxX &&
                (wz + halfD) >= sb.minZ && (wz - halfD) <= sb.maxZ
        }

        // 1. Structural ceiling beams & overhead industrial utility pipes (gives huge depth & scale!)
        val beamYs = listOf(10f, 20f, 30f)
        for (bz in beamYs) {
            val wz = wz0 + bz
            if (!blocksStairBox(wx0 + 20f, wz, 20f, 0.45f)) {
                chunk.level1Decos.add(
                    Level1DecoItem(Level1DecoKind.CEILING_BEAM, wx0 + 20f, WALL_H - 0.17f, wz, sx = chunkSpan, sy = 0.34f, sz = 0.46f)
                )
            } else {
                // Split beam cleanly around the stairwell cutout
                val sb = stairClearance!!
                val leftLen = (sb.minX - wx0).coerceAtLeast(0f)
                if (leftLen > 1.2f) {
                    chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CEILING_BEAM, wx0 + leftLen * 0.5f, WALL_H - 0.17f, wz, sx = leftLen, sy = 0.34f, sz = 0.46f))
                }
                val rightLen = ((wx0 + chunkSpan) - sb.maxX).coerceAtLeast(0f)
                if (rightLen > 1.2f) {
                    chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CEILING_BEAM, sb.maxX + rightLen * 0.5f, WALL_H - 0.17f, wz, sx = rightLen, sy = 0.34f, sz = 0.46f))
                }
            }
        }
        for (bx in beamYs) {
            val wx = wx0 + bx
            if (!blocksStairBox(wx, wz0 + 20f, 0.42f, 20f)) {
                chunk.level1Decos.add(
                    Level1DecoItem(Level1DecoKind.CEILING_BEAM, wx, WALL_H - 0.14f, wz0 + 20f, sx = 0.36f, sy = 0.28f, sz = chunkSpan)
                )
            }
        }
        // Overhead industrial pipes running along Z edges
        for (pxOff in listOf(3.2f, 36.8f)) {
            if (!blocksStairBox(wx0 + pxOff, wz0 + 20f, 0.35f, 20f)) {
                chunk.level1Decos.add(
                    Level1DecoItem(Level1DecoKind.CEILING_PIPE, wx0 + pxOff, WALL_H - 0.26f, wz0 + 20f, sx = 0.16f, sy = 0.16f, sz = chunkSpan)
                )
                chunk.level1Decos.add(
                    Level1DecoItem(Level1DecoKind.CEILING_PIPE, wx0 + pxOff + 0.32f, WALL_H - 0.22f, wz0 + 20f, sx = 0.10f, sy = 0.10f, sz = chunkSpan)
                )
            }
        }

        // 2. Zone-specific coherent architectural layout & grounded furniture clusters
        var hasSettlement = false
        when (zone) {
            Level1Zone.PARKING -> {
                val blk = getParkingBlock(chunkX, chunkZ, floor)
                val nsLane = blk != null && (makeRng("$seedStr|F$floor|PK_DIR|${blk.id}")() < 0.45)
                // Structural column grid every 10m supporting ceiling girders
                for (px in listOf(10f, 20f, 30f)) {
                    for (pz in listOf(10f, 30f)) {
                        val wx = wx0 + px
                        val wz = wz0 + pz
                        if (!blocksStair(wx, wz, 1.0f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PILLAR_STRIPED, wx, 0f, wz))
                            addSolidProp(chunk, wx, wz, 0.80f, WALL_H, 0.80f, PropType.WOOD_BARRICADE, "Columna de estacionamiento", null, 0, false)
                        }
                    }
                }
                val bayLines = listOf(4.4f, 7.2f, 10.0f, 12.8f, 15.6f, 24.4f, 27.2f, 30.0f, 32.8f, 35.6f)
                val bayCenters = listOf(5.8f, 8.6f, 11.4f, 14.2f, 25.8f, 28.6f, 31.4f, 34.2f)
                if (!nsLane) {
                    // Standard E-W driving lane along z = 20m, North/South parking bays
                    for (bx in bayLines) {
                        val wx = wx0 + bx
                        if (!blocksStair(wx, wz0 + 4.3f, 0.6f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PARK_STRIPE, wx, 0.016f, wz0 + 4.3f, sx = 0.14f, sy = 1f, sz = 5.4f))
                        }
                        if (!blocksStair(wx, wz0 + 35.7f, 0.6f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PARK_STRIPE, wx, 0.016f, wz0 + 35.7f, sx = 0.14f, sy = 1f, sz = 5.4f))
                        }
                    }
                    for (cxBay in bayCenters) {
                        val wx = wx0 + cxBay
                        if (!blocksStair(wx, wz0 + 2.5f, 0.6f) && rng() < 0.85) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CURB, wx, 0f, wz0 + 2.5f))
                        }
                        if (!blocksStair(wx, wz0 + 37.5f, 0.6f) && rng() < 0.85) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CURB, wx, 0f, wz0 + 37.5f))
                        }
                    }
                    for (ax in listOf(6f, 14f, 26f, 34f)) {
                        val wx = wx0 + ax
                        if (!blocksStair(wx, wz0 + 20f, 1.4f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.DRIVE_ARROW, wx, 0.018f, wz0 + 20f, rotY = (PI * 0.5).toFloat(), sx = 1.0f, sy = 1f, sz = 1.0f))
                        }
                    }
                } else {
                    // N-S driving lane along x = 20m, West/East parking bays
                    for (bz in bayLines) {
                        val wz = wz0 + bz
                        if (!blocksStair(wx0 + 4.3f, wz, 0.6f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PARK_STRIPE, wx0 + 4.3f, 0.016f, wz, sx = 5.4f, sy = 1f, sz = 0.14f))
                        }
                        if (!blocksStair(wx0 + 35.7f, wz, 0.6f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PARK_STRIPE, wx0 + 35.7f, 0.016f, wz, sx = 5.4f, sy = 1f, sz = 0.14f))
                        }
                    }
                    for (czBay in bayCenters) {
                        val wz = wz0 + czBay
                        if (!blocksStair(wx0 + 2.5f, wz, 0.6f) && rng() < 0.85) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CURB, wx0 + 2.5f, 0f, wz, rotY = (PI * 0.5).toFloat()))
                        }
                        if (!blocksStair(wx0 + 37.5f, wz, 0.6f) && rng() < 0.85) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CURB, wx0 + 37.5f, 0f, wz, rotY = (PI * 0.5).toFloat()))
                        }
                    }
                    for (az in listOf(6f, 14f, 26f, 34f)) {
                        val wz = wz0 + az
                        if (!blocksStair(wx0 + 20f, wz, 1.4f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.DRIVE_ARROW, wx0 + 20f, 0.018f, wz, rotY = 0f, sx = 1.0f, sy = 1f, sz = 1.0f))
                        }
                    }
                }
                // Safety bollards WITH solid physical colliders
                for ((cx, cz) in listOf(10f to 11.6f, 30f to 28.4f, 20f to 11.6f)) {
                    val wx = wx0 + cx; val wz = wz0 + cz
                    if (!blocksStair(wx, wz, 0.6f)) {
                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BOLLARD, wx, 0f, wz))
                        chunk.wallColliders.add(AABB.fromCenter(wx, 0f, wz, 0.30f, 0.90f, 0.30f))
                    }
                }
                // Storage cargo pallet + crates tucked inside a side parking bay
                if (rng() < (if (blk?.wide == true) 0.72 else 0.48)) {
                    val px = wx0 + (if (nsLane) 4.4f else 11.4f)
                    val pz = wz0 + (if (nsLane) 11.4f else 4.4f)
                    if (!blocksStair(px, pz, 1.2f)) {
                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PALLET, px, 0f, pz, rotY = 0.06f))
                        addSolidProp(chunk, px, pz, 1.55f, 1.0f, 1.25f, PropType.PALLET, "Tarima de suministros", ItemType.WOOD_PLANK, 2, true, isContainer = true, rotYDeg = 3.4f, mapManager = mapManager)
                    }
                }
                if (rng() < 0.55) {
                    val cx = wx0 + (if (nsLane) 35.6f else 28.6f)
                    val cz = wz0 + (if (nsLane) 28.6f else 35.6f)
                    if (!blocksStair(cx, cz, 1.0f)) {
                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BLUE_CRATE, cx, 0f, cz, rotY = -0.18f))
                        addSolidProp(chunk, cx, cz, 0.85f, 0.75f, 0.85f, PropType.BLUE_CRATE, "Caja de suministros", ItemType.CHEM_TUBE, 2, true, isContainer = true, rotYDeg = -10.3f, mapManager = mapManager)
                    }
                }
                if (rng() < 0.42) {
                    val rx = wx0 + 1.4f; val rz = wz0 + 16.0f
                    if (!blocksStair(rx, rz, 1.4f)) {
                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.RACK, rx, 0f, rz, rotY = (PI * 0.5).toFloat()))
                        addSolidProp(chunk, rx, rz, 0.78f, 2.15f, 2.15f, PropType.RACK, "Rack de mantenimiento", ItemType.SCRAP_METAL, 2, true, isContainer = true, alongX = false, rotYDeg = 90f, mapManager = mapManager)
                    }
                }
            }

            Level1Zone.WAREHOUSE -> {
                // Structural concrete columns every 10m
                for (px in listOf(10f, 20f, 30f)) {
                    for (pz in listOf(10f, 30f)) {
                        val wx = wx0 + px; val wz = wz0 + pz
                        if (!blocksStair(wx, wz, 1.0f)) {
                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PILLAR_PLAIN, wx, 0f, wz))
                            addSolidProp(chunk, wx, wz, 0.78f, WALL_H, 0.78f, PropType.WOOD_BARRICADE, "Columna de almacén", null, 0, false)
                        }
                    }
                }
                val verticalRacks = rng() < 0.50
                val rackMajor = listOf(6.2f, 14.4f, 25.6f, 33.8f)
                val rackMinor = listOf(8.0f, 11.4f, 18.6f, 22.0f, 28.6f, 32.0f)
                if (!verticalRacks) {
                    for (rz in rackMajor) {
                        val wz = wz0 + rz
                        for (rx in rackMinor) {
                            val wx = wx0 + rx
                            if (rng() < 0.80 && !blocksStairBox(wx, wz, 1.4f, 0.8f)) {
                                chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.RACK, wx, 0f, wz, rotY = 0f))
                                addSolidProp(chunk, wx, wz, 2.2f, 2.2f, 0.78f, PropType.RACK, "Rack de almacén", ItemType.SCRAP_METAL, 2, true, isContainer = true, mapManager = mapManager)
                            }
                        }
                    }
                } else {
                    for (rx in rackMajor) {
                        val wx = wx0 + rx
                        for (rz in rackMinor) {
                            val wz = wz0 + rz
                            if (rng() < 0.80 && !blocksStairBox(wx, wz, 0.8f, 1.4f)) {
                                chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.RACK, wx, 0f, wz, rotY = (PI * 0.5).toFloat()))
                                addSolidProp(chunk, wx, wz, 0.78f, 2.2f, 2.2f, PropType.RACK, "Rack de almacén", ItemType.SCRAP_METAL, 2, true, isContainer = true, alongX = false, rotYDeg = 90f, mapManager = mapManager)
                            }
                        }
                    }
                }
                val palletSpots = listOf(
                    4.4f to 20.0f, 15.2f to 19.6f, 25.2f to 20.4f, 35.6f to 19.8f,
                    14.8f to 10.4f, 25.4f to 29.6f
                )
                for ((px, pz) in palletSpots) {
                    val wx = wx0 + px; val wz = wz0 + pz
                    if (rng() < 0.65 && !blocksStair(wx, wz, 1.3f)) {
                        val ry = ((rng() - 0.5) * 0.25).toFloat()
                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PALLET, wx, 0f, wz, rotY = ry))
                        addSolidProp(chunk, wx, wz, 1.55f, 1.0f, 1.25f, PropType.PALLET, "Tarima de almacén", ItemType.WOOD_PLANK, 2, true, isContainer = true, rotYDeg = Math.toDegrees(ry.toDouble()).toFloat(), mapManager = mapManager)
                    }
                }
            }

            Level1Zone.CORRIDORS -> {
                // 4 procedural corridor topologies preserving border openings (2..4, 7..8, 11..13)
                val cVariant = (rng() * 4.0).toInt().coerceIn(0, 3)
                when (cVariant) {
                    0 -> {
                        // Classic cross-corridors + framed corner bays
                        for (x in 0 until C) {
                            if (x !in 2..3 && x !in 7..8 && x !in 12..13) { hWall[4][x] = 1; hWall[12][x] = 1 }
                            if (x !in 3..4 && x !in 11..12) { hWall[6][x] = 1; hWall[10][x] = 1 }
                        }
                        for (y in 0 until C) {
                            if (y !in 2..3 && y !in 7..8 && y !in 12..13) { vWall[y][4] = 1; vWall[y][12] = 1 }
                            if (y !in 3..4 && y !in 11..12) { vWall[y][6] = 1; vWall[y][10] = 1 }
                        }
                        hWall[6][7] = 2; hWall[10][8] = 2; vWall[7][6] = 2; vWall[8][10] = 2
                    }
                    1 -> {
                        // H-shaped dual spines with central alcove rooms
                        for (x in 0 until C) {
                            if (x !in 2..3 && x !in 7..8 && x !in 12..13) { hWall[5][x] = 1; hWall[11][x] = 1 }
                        }
                        for (y in 0 until C) {
                            if (y !in 2..3 && y !in 7..8 && y !in 12..13) { vWall[y][4] = 1; vWall[y][12] = 1 }
                            if (y in 5..10 && y != 8) { vWall[y][8] = 1 }
                        }
                        hWall[5][8] = 2; hWall[11][7] = 2; vWall[8][8] = 2
                    }
                    2 -> {
                        // Zig-zag maintenance corridor with staggered service alcoves
                        for (x in 0 until C) {
                            if (x !in 2..3 && x !in 12..13) { hWall[4][x] = 1; hWall[12][x] = 1 }
                            if (x in 4..11 && x !in 7..8) { hWall[8][x] = 1 }
                        }
                        for (y in 0 until C) {
                            if (y !in 2..3 && y !in 7..8 && y !in 12..13) { vWall[y][4] = 1; vWall[y][12] = 1 }
                        }
                        hWall[8][7] = 2; vWall[3][4] = 2; vWall[12][12] = 2
                    }
                    else -> {
                        // Perimeter ring corridor around central storage hub
                        for (x in 5..10) {
                            if (x != 7 && x != 8) { hWall[5][x] = 1; hWall[11][x] = 1 }
                        }
                        for (y in 5..10) {
                            if (y != 7 && y != 8) { vWall[y][5] = 1; vWall[y][11] = 1 }
                        }
                        hWall[5][7] = 2; hWall[11][8] = 2; vWall[7][5] = 2; vWall[8][11] = 2
                    }
                }

                // Corner cargo/utility clusters tucked flush against corridor walls
                val clusterSpots = listOf(
                    Triple(11.6f, 16.4f, Level1DecoKind.BLUE_CRATE),
                    Triple(28.4f, 23.6f, Level1DecoKind.PALLET),
                    Triple(16.4f, 28.4f, Level1DecoKind.RACK),
                    Triple(23.6f, 11.6f, Level1DecoKind.BLUE_CRATE),
                    Triple(6.0f, 6.0f, Level1DecoKind.PALLET),
                    Triple(34.0f, 34.0f, Level1DecoKind.RACK)
                )
                for ((cx, cz, kind) in clusterSpots) {
                    val wx = wx0 + cx; val wz = wz0 + cz
                    if (rng() < 0.72 && !blocksStair(wx, wz, 1.3f)) {
                        val rotR = if (kind == Level1DecoKind.RACK) 0f else 0.1f
                        chunk.level1Decos.add(Level1DecoItem(kind, wx, 0f, wz, rotY = rotR))
                        val (sx, sy, sz, pt, lbl, res) = when (kind) {
                            Level1DecoKind.RACK -> Sextuple(2.2f, 2.2f, 0.78f, PropType.RACK, "Rack de servicio", ItemType.SCRAP_METAL)
                            Level1DecoKind.PALLET -> Sextuple(1.55f, 1.0f, 1.25f, PropType.PALLET, "Tarima de servicio", ItemType.WOOD_PLANK)
                            else -> Sextuple(0.85f, 0.75f, 0.85f, PropType.BLUE_CRATE, "Caja de suministros", ItemType.DUCT_TAPE)
                        }
                        addSolidProp(chunk, wx, wz, sx, sy, sz, pt, lbl, res, 2, true, isContainer = true, rotYDeg = Math.toDegrees(rotR.toDouble()).toFloat(), mapManager = mapManager)
                    }
                }
            }

            Level1Zone.SPLIT_3_ROOMS -> {
                val layout = computeSplit3RoomsLayout(chunkX, chunkZ, floor)
                val rooms = layout.rooms

                // 1. Place all interior partition walls from the dynamic topology
                for (cut in layout.wallCuts) {
                    for (k in cut.start until cut.end) {
                        if (cut.isHorizontal) hWall[cut.fixedCoord][k] = 1
                        else vWall[k][cut.fixedCoord] = 1
                    }
                }

                // 2. Count exterior doors per room & collect all border door world points
                val extDoors = IntArray(rooms.size)
                val allDoors = ArrayList<Pair<Float, Float>>(8)
                fun findRoomAt(lx: Int, lz: Int): Int =
                    rooms.indexOfFirst { it.containsCell(lx, lz) }.coerceAtLeast(0)

                for (i in 0 until C) {
                    if (hWall[0][i] == 2) {
                        extDoors[findRoomAt(i, 0)]++
                        allDoors.add(wx0 + (i + 0.5f) * CS to wz0 + 0.35f)
                    }
                    if (hWall[C][i] == 2) {
                        extDoors[findRoomAt(i, C - 1)]++
                        allDoors.add(wx0 + (i + 0.5f) * CS to wz0 + chunkSpan - 0.35f)
                    }
                    if (vWall[i][0] == 2) {
                        extDoors[findRoomAt(0, i)]++
                        allDoors.add(wx0 + 0.35f to wz0 + (i + 0.5f) * CS)
                    }
                    if (vWall[i][C] == 2) {
                        extDoors[findRoomAt(C - 1, i)]++
                        allDoors.add(wx0 + chunkSpan - 0.35f to wz0 + (i + 0.5f) * CS)
                    }
                }

                // 3. Choose 2 interior wall cuts forming a guaranteed connected spanning tree with balanced degrees
                val cutsToOpen: List<SplitWallCut> = if (layout.wallCuts.size <= 2) {
                    layout.wallCuts
                } else {
                    var bestSkip = 0
                    var bestScore = Int.MAX_VALUE
                    for (skip in layout.wallCuts.indices) {
                        val deg = extDoors.copyOf()
                        for (ci in layout.wallCuts.indices) {
                            if (ci == skip) continue
                            val c = layout.wallCuts[ci]
                            deg[c.roomA]++
                            deg[c.roomB]++
                        }
                        val minD = deg.minOrNull() ?: 0
                        val maxD = deg.maxOrNull() ?: 0
                        // Heavily prefer no room having degree < 2, then minimize degree spread
                        val score = (if (minD < 2) 100 else 0) + (maxD - minD) * 10
                        if (score < bestScore) {
                            bestScore = score
                            bestSkip = skip
                        }
                    }
                    layout.wallCuts.filterIndexed { idx, _ -> idx != bestSkip }
                }

                // Place each interior door at a deterministic varied non-corner cell along its shared wall
                for (cut in cutsToOpen) {
                    val cStart = if (cut.end - cut.start >= 4) cut.start + 1 else cut.start
                    val cEnd = if (cut.end - cut.start >= 4) cut.end - 1 else cut.end
                    val candidates = (cStart until cEnd).toList()
                    val clearCandidates = candidates.filter { k ->
                        val wx = if (cut.isHorizontal) wx0 + (k + 0.5f) * CS else wx0 + cut.fixedCoord * CS
                        val wz = if (cut.isHorizontal) wz0 + cut.fixedCoord * CS else wz0 + (k + 0.5f) * CS
                        !blocksStair(wx, wz, 0.8f)
                    }
                    val pickList = if (clearCandidates.isNotEmpty()) clearCandidates else candidates
                    val doorCell = pickList[(rng() * pickList.size).toInt().coerceIn(0, pickList.lastIndex)]
                    if (cut.isHorizontal) {
                        hWall[cut.fixedCoord][doorCell] = 2
                        allDoors.add(wx0 + (doorCell + 0.5f) * CS to wz0 + cut.fixedCoord * CS)
                    } else {
                        vWall[doorCell][cut.fixedCoord] = 2
                        allDoors.add(wx0 + cut.fixedCoord * CS to wz0 + (doorCell + 0.5f) * CS)
                    }
                }

                // 4. Trader outpost check in the largest room
                val traderRoom = rooms[layout.traderRoomIndex]
                val (outpostX, outpostZ) = traderRoom.centerWorld(wx0, wz0)
                val outpostHere = hasTraderOutpost(chunkX, chunkZ, floor) && !blocksStair(outpostX, outpostZ, 3.8f)

                // 5. Populate each of the 3 dynamically sized rooms according to its assigned role
                var prevOfficeArch: OfficeLayoutGenerator.Archetype? = null
                rooms.forEachIndexed { rIdx, room ->
                    val rx0 = wx0 + room.x0 * CS
                    val rz0 = wz0 + room.z0 * CS
                    val rx1 = wx0 + room.x1 * CS
                    val rz1 = wz0 + room.z1 * CS
                    val rDoors = allDoors.filter { (dx, dz) ->
                        dx >= rx0 - 0.8f && dx <= rx1 + 0.8f && dz >= rz0 - 0.8f && dz <= rz1 + 0.8f
                    }
                    val isTraderRoom = outpostHere && rIdx == layout.traderRoomIndex
                    val roomRng = makeRng("$seedStr|F$floor|RM|$chunkX|$chunkZ|$rIdx|${room.role.name}")

                    fun isFreeInRoom(wx: Float, wz: Float, pad: Float): Boolean {
                        if (wx < rx0 + pad || wx > rx1 - pad || wz < rz0 + pad || wz > rz1 - pad) return false
                        if (blocksStair(wx, wz, pad)) return false
                        if (isTraderRoom && hypot(wx - outpostX, wz - outpostZ) < 4.4f + pad) return false
                        for ((dx, dz) in rDoors) {
                            if (hypot(wx - dx, wz - dz) < 1.85f + pad) return false
                        }
                        return true
                    }

                    when (room.role) {
                        SplitRoomRole.OFFICE -> {
                            val chosen = OfficeLayoutGenerator.populateRoom(
                                chunk = chunk,
                                minX = rx0 + 0.40f,
                                minZ = rz0 + 0.40f,
                                maxX = rx1 - 0.40f,
                                maxZ = rz1 - 0.40f,
                                doorWorldPoints = rDoors,
                                stairBounds = stairClearance,
                                rng = roomRng,
                                propIdGen = propIdGen,
                                roomTag = if (room.areaCells >= 110) "office_bullpen" else "office",
                                mapManager = mapManager,
                                excludeArchetype = prevOfficeArch
                            )
                            if (chosen != null) prevOfficeArch = chosen
                        }

                        SplitRoomRole.STORAGE -> {
                            val rW = rx1 - rx0
                            val rD = rz1 - rz0
                            val racksAlongZ = rD >= rW
                            if (racksAlongZ) {
                                // Line racks along West and/or East walls
                                val wallXs = if (rW >= 12f) listOf(rx0 + 1.4f, rx1 - 1.4f) else listOf(rx0 + 1.4f)
                                for (wx in wallXs) {
                                    var wz = rz0 + 3.0f
                                    while (wz <= rz1 - 3.0f) {
                                        if (roomRng() < 0.78 && isFreeInRoom(wx, wz, 1.15f)) {
                                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.RACK, wx, 0f, wz, rotY = (PI * 0.5).toFloat()))
                                            addSolidProp(chunk, wx, wz, 0.78f, 2.2f, 2.2f, PropType.RACK, "Rack de almacén", ItemType.SCRAP_METAL, 2, true, isContainer = true, roomTag = "storage", alongX = false, rotYDeg = 90f, mapManager = mapManager)
                                        }
                                        wz += 4.2f
                                    }
                                }
                            } else {
                                // Line racks along North and/or South walls
                                val wallZs = if (rD >= 12f) listOf(rz0 + 1.4f, rz1 - 1.4f) else listOf(rz0 + 1.4f)
                                for (wz in wallZs) {
                                    var wx = rx0 + 3.0f
                                    while (wx <= rx1 - 3.0f) {
                                        if (roomRng() < 0.78 && isFreeInRoom(wx, wz, 1.15f)) {
                                            chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.RACK, wx, 0f, wz, rotY = 0f))
                                            addSolidProp(chunk, wx, wz, 2.2f, 2.2f, 0.78f, PropType.RACK, "Rack de almacén", ItemType.SCRAP_METAL, 2, true, isContainer = true, roomTag = "storage", alongX = true, rotYDeg = 0f, mapManager = mapManager)
                                        }
                                        wx += 4.2f
                                    }
                                }
                            }
                            // Interior pallets & blue supply crates scaled to room area
                            val cargoCount = (room.areaCells / 36).coerceIn(1, 4)
                            for (cIdx in 0 until cargoCount) {
                                val px = rx0 + 3.2f + roomRng().toFloat() * (rW - 6.4f).coerceAtLeast(0.5f)
                                val pz = rz0 + 3.2f + roomRng().toFloat() * (rD - 6.4f).coerceAtLeast(0.5f)
                                if (isFreeInRoom(px, pz, 1.15f)) {
                                    val ry = ((roomRng() - 0.5) * 0.35).toFloat()
                                    if (cIdx % 2 == 0) {
                                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PALLET, px, 0f, pz, rotY = ry))
                                        addSolidProp(chunk, px, pz, 1.55f, 1.0f, 1.25f, PropType.PALLET, "Tarima de almacén", ItemType.WOOD_PLANK, 2, true, isContainer = true, roomTag = "storage", rotYDeg = Math.toDegrees(ry.toDouble()).toFloat(), mapManager = mapManager)
                                    } else {
                                        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BLUE_CRATE, px, 0f, pz, rotY = ry))
                                        addSolidProp(chunk, px, pz, 0.85f, 0.75f, 0.85f, PropType.BLUE_CRATE, "Caja de suministros", ItemType.DUCT_TAPE, 2, true, isContainer = true, roomTag = "storage", rotYDeg = Math.toDegrees(ry.toDouble()).toFloat(), mapManager = mapManager)
                                    }
                                }
                            }
                        }

                        SplitRoomRole.INFIRMARY -> {
                            val rW = rx1 - rx0
                            val rD = rz1 - rz0
                            val gurneyCount = (room.areaCells / 42).coerceIn(1, 3)
                            val alongX = rW >= rD
                            for (g in 0 until gurneyCount) {
                                val frac = (g + 1f) / (gurneyCount + 1f)
                                val gx = if (alongX) rx0 + rW * frac else rx0 + 2.4f
                                val gz = if (alongX) rz0 + 2.4f else rz0 + rD * frac
                                if (isFreeInRoom(gx, gz, 1.1f)) {
                                    val rotR = if (alongX) 0f else (PI * 0.5).toFloat()
                                    chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.GURNEY, gx, 0f, gz, rotY = rotR))
                                    addSolidProp(
                                        chunk, gx, gz,
                                        if (alongX) 1.75f else 0.78f, 0.85f, if (alongX) 0.78f else 1.75f,
                                        PropType.COT_BED, "Camilla de enfermería", ItemType.RAG_CLEAN, 2, true,
                                        seatPosture = FurniturePosture.LYING, roomTag = "infirmary",
                                        alongX = alongX, rotYDeg = if (alongX) 0f else 90f
                                    )
                                }
                            }
                            // Medical supply crates
                            val crateCount = if (room.areaCells >= 70) 2 else 1
                            for (c in 0 until crateCount) {
                                val cx = rx1 - 2.2f - c * 2.4f
                                val cz = rz1 - 2.2f
                                if (isFreeInRoom(cx, cz, 0.9f)) {
                                    val ry = ((roomRng() - 0.5) * 0.25).toFloat()
                                    chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BLUE_CRATE, cx, 0f, cz, rotY = ry))
                                    addSolidProp(chunk, cx, cz, 0.85f, 0.75f, 0.85f, PropType.BLUE_CRATE, "Botiquín de enfermería", ItemType.CHEM_TUBE, 2, true, isContainer = true, roomTag = "infirmary", rotYDeg = Math.toDegrees(ry.toDouble()).toFloat(), mapManager = mapManager)
                                }
                            }
                            // Doctor's reception desk & chair in medium/large infirmaries
                            if (rW >= 10f && rD >= 10f) {
                                val dx = rx0 + 2.4f
                                val dz = rz1 - 2.4f
                                if (isFreeInRoom(dx, dz, 1.15f)) {
                                    chunk.officePlacements.add(OfficePlacement(OfficeModuleType.OFFICE_DESK_STRAIGHT, dx, dz, 180f, false, OfficeDeskPropKind.PAPERS))
                                    addSolidProp(chunk, dx, dz, 1.40f, 0.75f, 0.70f, PropType.OFFICE_DESK, "Escritorio médico", ItemType.BANDAGE, 1, false, isContainer = true, roomTag = "infirmary", mapManager = mapManager)
                                    chunk.officePlacements.add(OfficePlacement(OfficeModuleType.CHAIR_SEAT, dx, dz - 0.78f, 10f))
                                    addSolidProp(chunk, dx, dz - 0.78f, 0.50f, 0.90f, 0.50f, PropType.CHAIR_SEAT, "Silla médica", null, 0, false, seatPosture = FurniturePosture.SITTING, roomTag = "infirmary")
                                }
                            }
                        }
                    }
                }

                // 6. Occasional DARK sub-room in SPLIT_3_ROOMS (smallest non-outpost room)
                if (hasDarkRoomInChunk(chunkX, chunkZ, floor)) {
                    val darkRoom = rooms[layout.darkRoomIndex]
                    for (lx in darkRoom.x0 until darkRoom.x1) {
                        for (lz in darkRoom.z0 until darkRoom.z1) {
                            cells[lx][lz].isDarkZone = true
                        }
                    }
                }

                // 7. Deterministic Trader Outpost inside the largest room
                if (outpostHere) {
                    hasSettlement = placeSettlement(chunk, cells, outpostX, outpostZ, floor)
                }
            }
        }

        // 3b. Future Level 2 Exit Hook (service hatch / industrial stair frame in PARKING or WAREHOUSE)
        if (hasLevel2ExitHook(chunkX, chunkZ, floor)) {
            val (hx, hz) = getLevel2ExitHookPos(chunkX, chunkZ)
            if (!blocksStair(hx, hz, 2.2f)) {
                chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.LEVEL2_HATCH, hx, 0f, hz, rotY = 0f))
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(hx, 0f, hz, 2.2f, 2.3f, 0.9f),
                        type = PropType.ARMORED_DOOR,
                        label = "Compuerta de Servicio — Nivel 2 (Próximamente)",
                        isSolid = true,
                        isDismantlable = false,
                        isLevel2Hook = true
                    )
                )
                chunk.lamps.add(
                    LampNode(
                        x = hx, y = 2.45f, z = hz + 0.65f,
                        r = 0.96f, g = 0.62f, b = 0.16f,
                        radius = 9.0f, intensity = 1.25f,
                        phase = 0f, speed = 1.2f,
                        isStableRefuge = false, flareScale = 0.55f, isBeacon = true
                    )
                )
            }
        }

        // 4. Staircase structure + thin side-rail colliders so players stay safely on the steps
        if (stairPortal != null) {
            chunk.level1Decos.add(
                Level1DecoItem(
                    kind = Level1DecoKind.STAIRCASE,
                    x = stairPortal.worldX,
                    y = 0f,
                    z = stairPortal.worldZ,
                    rotY = stairPortal.rotY,
                    isUpStair = stairPortal.isUp
                )
            )
            // Soft directional stair beacon so you can spot the stairwell even during BLACKOUT
            chunk.lamps.add(
                LampNode(
                    x = stairPortal.worldX,
                    y = if (stairPortal.isUp) 2.75f else 1.85f,
                    z = stairPortal.worldZ,
                    r = if (stairPortal.isUp) 0.28f else 0.18f,
                    g = if (stairPortal.isUp) 0.78f else 0.86f,
                    b = if (stairPortal.isUp) 0.98f else 0.42f,
                    radius = 12.5f,
                    intensity = 1.35f,
                    phase = 0f,
                    speed = 0.25f,
                    isStableRefuge = true,
                    flareScale = 0.65f,
                    isBeacon = true
                )
            )
            // Add flanking low handrail colliders along left & right edges of the staircase (only on active chunk)
            if (!isPortalPreview) {
                val c = cos(stairPortal.rotY)
                val s = sin(stairPortal.rotY)
                val sideOffset = stairPortal.rampHalfWidth + 0.18f
                val hl = stairPortal.rampLength * 0.5f
                for (side in listOf(-sideOffset, sideOffset)) {
                    val ax = stairPortal.worldX + side * c - hl * s
                    val az = stairPortal.worldZ - side * s - hl * c
                    val bx = stairPortal.worldX + side * c + hl * s
                    val bz = stairPortal.worldZ - side * s + hl * c
                    addWallMicroColliders(chunk, ax, az, bx, bz, 0.16f)
                }
            }
        }

        // 5. Weighted Level 1 Entity selection by power state & floor multiplier
        if (!isPortalPreview && !hasSettlement) {
            val baseChance = when (powerState) {
                Level1PowerState.BLACKOUT -> 0.58
                Level1PowerState.FLICKER -> 0.32
                Level1PowerState.LIGHT_ON -> 0.14
            }
            if (rng() < minOf(0.88, baseChance * fp.entityMult)) {
                chunk.level1EntitySpawn = Level1EntityKind.pickByPower(rng(), powerState)
            }
        }

        // 6. Dense rhythmic ceiling fluorescent fixtures aligned with structural bays (4x4 = 16 per chunk, ~10m apart)
        for (gzOff in listOf(5f, 15f, 25f, 35f)) {
            for (gxOff in listOf(5f, 15f, 25f, 35f)) {
                val fx = wx0 + gxOff
                val fz = wz0 + gzOff
                if (blocksStair(fx, fz, 0.8f)) continue // Keep fixtures out of the open stairwell cutout!
                val r = rng()
                val fState = when (powerState) {
                    Level1PowerState.BLACKOUT -> FixtureState.OFF
                    Level1PowerState.FLICKER -> if (r < 0.68) FixtureState.FLICKER else FixtureState.OFF
                    Level1PowerState.LIGHT_ON -> FixtureState.ON // Steady outside FLICKER event
                }
                chunk.fixtures.add(CeilingFixture(fx, WALL_H - 0.04f, fz, fState, FixtureKind.COLD))
                if (fState != FixtureState.OFF) {
                    val isFlick = fState == FixtureState.FLICKER
                    chunk.lamps.add(
                        LampNode(
                            x = fx,
                            y = WALL_H - 0.22f,
                            z = fz,
                            r = if (floor == -1) 0.72f else 0.88f,
                            g = if (floor == -1) 0.84f else 0.93f,
                            b = if (floor == -1) 0.93f else 0.98f,
                            radius = 15.5f,
                            intensity = if (floor == -1) 1.18f else 1.38f,
                            phase = (rng() * 100.0).toFloat(),
                            speed = if (isFlick) 6.5f else 0f,
                            isRedAnomaly = false,
                            isStableRefuge = false,
                            flareScale = 0.75f
                        )
                    )
                }
            }
        }

        // 7. Convert hWall / vWall grids into warped wall segments (canonical owner avoids double doors on chunk borders!)
        fun emitWall(x1: Int, z1: Int, x2: Int, z2: Int, t: Int, isHorizontal: Boolean) {
            if (t == 0) return
            val isFarBorder = (isHorizontal && z1 == C) || (!isHorizontal && x1 == C)
            val ax = grid.xAt(x1, z1)
            val az = grid.zAt(x1, z1)
            val bx = grid.xAt(x2, z2)
            val bz = grid.zAt(x2, z2)
            val mx = (ax + bx) * 0.5f
            val mz = (az + bz) * 0.5f
            if (blocksStair(mx, mz, 0.2f)) return

            val wType = if (t == 2) WallType.DOORWAY else WallType.SOLID
            // Only emit shared border doorway geometry on the canonical near border (x1==0 / z1==0) to eliminate overlapping double doors!
            if (!(t == 2 && isFarBorder)) {
                chunk.warpedWalls.add(WarpedWallSegment(ax, az, bx, bz, wType, WALL_H))
            }

            if (t == 1) {
                addWallMicroColliders(chunk, ax, az, bx, bz, WALL_T * 0.5f)
            } else if (t == 2) {
                val len = hypot(bx - ax, bz - az)
                val halfDoor = (DOOR_W * 0.5f).coerceAtMost(len * 0.45f)
                val dx = if (len > 0.001f) (bx - ax) / len else 1f
                val dz = if (len > 0.001f) (bz - az) / len else 0f
                val leftEndX = mx - dx * halfDoor
                val leftEndZ = mz - dz * halfDoor
                val rightStartX = mx + dx * halfDoor
                val rightStartZ = mz + dz * halfDoor
                addWallMicroColliders(chunk, ax, az, leftEndX, leftEndZ, WALL_T * 0.5f)
                addWallMicroColliders(chunk, rightStartX, rightStartZ, bx, bz, WALL_T * 0.5f)

                if (!isFarBorder) {
                    val doorId = "l1d_f${floor}_${chunkX}_${chunkZ}_${if (isHorizontal) "h" else "v"}_${x1}_${z1}"
                    val savedOpen = mapManager?.getSavedDoorOpen(LevelType.LEVEL_1, doorId) ?: false
                    chunk.doors.add(
                        DoorInstance(
                            id = doorId,
                            chunkKey = chunk.key,
                            gx = gx0 + x1,
                            gz = gy0 + z1,
                            hingeX = leftEndX,
                            hingeZ = leftEndZ,
                            horizontal = isHorizontal,
                            isMetal = false,
                            swingSign = 1f,
                            isOpen = savedOpen,
                            openAngleRad = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f,
                            targetAngleRad = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f
                        )
                    )
                }
            }

            if (isHorizontal) {
                if (z1 > 0 && x1 in 0 until C) cells[x1][z1 - 1].south = wType
                if (z1 < C && x1 in 0 until C) cells[x1][z1].north = wType
            } else {
                if (x1 > 0 && z1 in 0 until C) cells[x1 - 1][z1].east = wType
                if (x1 < C && z1 in 0 until C) cells[x1][z1].west = wType
            }
        }

        for (y in 0..C) {
            for (x in 0 until C) emitWall(x, y, x + 1, y, hWall[y][x], isHorizontal = true)
        }
        for (y in 0 until C) {
            for (x in 0..C) emitWall(x, y, x, y + 1, vWall[y][x], isHorizontal = false)
        }

        // 8. Place organic puddles and litter AFTER walls & furniture so they never clip into geometry
        fun isBlockedByWallOrProp(wx: Float, wz: Float, pad: Float): Boolean {
            if (blocksStair(wx, wz, pad)) return true
            for (wc in chunk.wallColliders) {
                if (wx >= wc.minX - pad && wx <= wc.maxX + pad && wz >= wc.minZ - pad && wz <= wc.maxZ + pad) {
                    return true
                }
            }
            for (pr in chunk.props) {
                if (pr.isSolid && wx >= pr.aabb.minX - pad && wx <= pr.aabb.maxX + pad && wz >= pr.aabb.minZ - pad && wz <= pr.aabb.maxZ + pad) {
                    return true
                }
            }
            return false
        }

        val puddleCount = if (rng() < fp.puddleProb) (if (floor == -1) 5 else 3) else 0
        for (i in 0 until puddleCount) {
            val px = wx0 + 4.5f + (rng() * 31.0).toFloat()
            val pz = wz0 + 4.5f + (rng() * 31.0).toFloat()
            if (!isBlockedByWallOrProp(px, pz, 0.9f)) {
                val sc = (1.35 + rng() * 1.45).toFloat()
                chunk.level1Decos.add(
                    Level1DecoItem(
                        kind = Level1DecoKind.PUDDLE,
                        x = px, y = 0.014f, z = pz,
                        rotY = (rng() * PI * 2.0).toFloat(),
                        sx = sc, sy = 1f, sz = sc * (0.65f + (rng() * 0.45).toFloat())
                    )
                )
            }
        }

        val litterCount = 8 + (rng() * 6.0).toInt()
        for (i in 0 until litterCount) {
            val edgeBias = rng() < 0.58
            val lx = if (edgeBias) {
                if (rng() < 0.5) 2.2f + (rng() * 5.8).toFloat() else 32.0f + (rng() * 5.8).toFloat()
            } else {
                3.5f + (rng() * 33.0).toFloat()
            }
            val lz = if (edgeBias) {
                3.5f + (rng() * 33.0).toFloat()
            } else {
                if (rng() < 0.5) 2.2f + (rng() * 5.8).toFloat() else 32.0f + (rng() * 5.8).toFloat()
            }
            val wx = wx0 + lx
            val wz = wz0 + lz
            if (!isBlockedByWallOrProp(wx, wz, 0.45f)) {
                val variant = (rng() * 4.0).toInt().toFloat()
                val scale = (0.75 + rng() * 0.65).toFloat()
                chunk.level1Decos.add(
                    Level1DecoItem(
                        kind = Level1DecoKind.LITTER,
                        x = wx, y = 0.018f, z = wz,
                        rotY = (rng() * PI * 2.0).toFloat(),
                        sx = scale, sy = variant, sz = scale
                    )
                )
            }
        }

        chunk.rebuildColliders()
        return chunk
    }

    fun placeSettlement(
        chunk: Chunk,
        cells: Array<Array<ArchitectureCell>>,
        centerX: Float,
        centerZ: Float,
        floor: Int
    ): Boolean {
        val bx = centerX - 1.85f
        val bz = centerZ - 0.65f
        val tableX = centerX - 0.10f
        val tableZ = centerZ - 0.10f
        val chairX = centerX - 0.10f
        val chairZ = centerZ + 0.92f
        val cotX = centerX + 2.15f
        val cotZ = centerZ - 0.90f
        val crateX = centerX + 2.00f
        val crateZ = centerZ + 1.25f
        val sideCrateX = centerX - 1.85f
        val sideCrateZ = centerZ + 1.15f
        val packX = centerX + 0.92f
        val packZ = centerZ + 1.18f

        // Improvised outpost perimeter: floor mat, overhead plastic tarp canopy, cutout barricade counter,
        // wooden sign ("TRUEQUE - SEGURO"), warm tripod lamp, large survivor backpack, cot & crates.
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CAMP_MAT, centerX, 0.015f, centerZ + 0.35f, sx = 5.8f, sy = 1f, sz = 4.9f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.TRADER_TARP, centerX, 2.52f, centerZ + 0.25f, sx = 5.4f, sy = 1f, sz = 4.4f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.TRADER_BARRICADE, tableX, 0f, tableZ - 0.62f, rotY = 0f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.TRADER_SIGN, tableX, 1.98f, tableZ - 0.58f, rotY = 0f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BEACON, bx, 0f, bz))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CAMP_TABLE, tableX, 0f, tableZ, rotY = 0f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.CHAIR, chairX, 0f, chairZ, rotY = PI.toFloat()))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.TRADER_BACKPACK, packX, 0f, packZ, rotY = -0.35f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.COT, cotX, 0f, cotZ, rotY = 0f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.BLUE_CRATE, crateX, 0f, crateZ, rotY = 0.28f))
        chunk.level1Decos.add(Level1DecoItem(Level1DecoKind.PALLET, sideCrateX, 0f, sideCrateZ, rotY = -0.18f))

        // Yellow double-arrow chalk markers guiding survivors to the trade counter
        chunk.proceduralChalkMarks.add(
            com.backrooms.vhs.game.ChalkMark(
                id = "trd_chk1_f${floor}_${chunk.chunkX}_${chunk.chunkZ}",
                x = tableX - 0.45f,
                y = 0.02f,
                z = tableZ - 2.35f,
                yawRad = 0f,
                onWall = false,
                floor = floor,
                stickerId = com.backrooms.vhs.game.ChalkStickerKind.ARROW.id,
                colorId = com.backrooms.vhs.game.ChalkColorKind.YELLOW.id,
                text = "TRUEQUE - SEGURO"
            )
        )
        chunk.proceduralChalkMarks.add(
            com.backrooms.vhs.game.ChalkMark(
                id = "trd_chk2_f${floor}_${chunk.chunkX}_${chunk.chunkZ}",
                x = tableX + 0.45f,
                y = 0.02f,
                z = tableZ - 2.35f,
                yawRad = 0f,
                onWall = false,
                floor = floor,
                stickerId = com.backrooms.vhs.game.ChalkStickerKind.REFUGE.id,
                colorId = com.backrooms.vhs.game.ChalkColorKind.YELLOW.id,
                text = "REFUGIO"
            )
        )

        // Solid/interactive outpost props (trader_npc anchored safely behind counter, immortal, never flees)
        addSolidProp(chunk, tableX, tableZ, 1.84f, 0.86f, 0.92f, PropType.OFFICE_DESK, "Mostrador de Trueque", null, 0, false)
        addSolidProp(chunk, cotX, cotZ, 1.55f, 0.72f, 0.80f, PropType.COT_BED, "Catre del Puesto", null, 0, false, seatPosture = FurniturePosture.LYING)
        addSolidProp(chunk, crateX, crateZ, 0.85f, 0.75f, 0.85f, PropType.BLUE_CRATE, "Caja con candado", null, 0, false, isContainer = false, rotYDeg = 16.0f)
        addSolidProp(chunk, sideCrateX, sideCrateZ, 1.35f, 0.92f, 1.10f, PropType.PALLET, "Suministros del puesto", null, 0, false, isContainer = false, rotYDeg = -10.3f)

        val npcId = "trader_f${floor}_${chunk.chunkX}_${chunk.chunkZ}"
        chunk.level1Npc = Level1Npc(
            id = npcId,
            chunkKey = chunk.key,
            role = "Comerciante",
            x = chairX,
            z = chairZ,
            floor = floor,
            rotY = PI.toFloat(),
            campCenterX = centerX,
            campCenterZ = centerZ,
            seatX = chairX,
            seatZ = chairZ,
            seatYawRad = PI.toFloat()
        )
        // Expanded interaction hitbox bridging across counter so player can talk cleanly from the front
        chunk.props.add(
            WorldProp(
                id = propIdGen.getAndIncrement(),
                chunkKey = chunk.key,
                aabb = AABB.fromCenter(tableX, 0f, tableZ + 0.35f, 1.90f, 1.95f, 1.90f),
                type = PropType.NPC_GUIDE,
                label = "Comerciante",
                isSolid = false,
                isDismantlable = false,
                isNpc = true,
                npcId = npcId
            )
        )

        // Passive SAFE zone (~9m radius), immune to BLACKOUT, recovers sanity & blocks hostiles
        val rlX = ((centerX - chunk.chunkX * C * CS) / CS).toInt().coerceIn(0, C - 1)
        val rlZ = ((centerZ - chunk.chunkZ * C * CS) / CS).toInt().coerceIn(0, C - 1)
        for (dx in -3..3) {
            for (dz in -3..3) {
                val lx = (rlX + dx).coerceIn(0, C - 1)
                val lz = (rlZ + dz).coerceIn(0, C - 1)
                cells[lx][lz].zoneType = ZoneType.SAFE
                cells[lx][lz].isDarkZone = false
            }
        }
        // Warm tungsten stable_lamp + orange beacon_node immune to blackout
        chunk.lamps.add(
            LampNode(
                x = bx, y = 1.38f, z = bz,
                r = 1.0f, g = 0.80f, b = 0.48f,
                radius = 16.5f, intensity = 2.15f,
                phase = 0f, speed = 0.25f,
                isRedAnomaly = false, isStableRefuge = true,
                flareScale = 0.98f, isBeacon = true
            )
        )
        chunk.lamps.add(
            LampNode(
                x = tableX, y = 2.15f, z = tableZ - 0.50f,
                r = 1.0f, g = 0.64f, b = 0.24f,
                radius = 9.5f, intensity = 1.25f,
                phase = 1.2f, speed = 0.6f,
                isRedAnomaly = false, isStableRefuge = true,
                flareScale = 0.55f, isBeacon = true
            )
        )
        return true
    }

    private data class Sextuple<A, B, C, D, E, F>(val a: A, val b: B, val c: C, val d: D, val e: E, val f: F)

    private fun addWallMicroColliders(chunk: Chunk, ax: Float, az: Float, bx: Float, bz: Float, halfThick: Float) {
        val len = hypot(bx - ax, bz - az)
        if (len < 0.05f) return
        val steps = maxOf(1, (len / 0.5f).toInt())
        for (i in 0 until steps) {
            val t0 = i.toFloat() / steps
            val t1 = (i + 1).toFloat() / steps
            val x0 = ax + (bx - ax) * t0
            val z0 = az + (bz - az) * t0
            val x1 = ax + (bx - ax) * t1
            val z1 = az + (bz - az) * t1
            chunk.wallColliders.add(
                AABB(
                    minX = minOf(x0, x1) - halfThick,
                    minY = 0f,
                    minZ = minOf(z0, z1) - halfThick,
                    maxX = maxOf(x0, x1) + halfThick,
                    maxY = WALL_H,
                    maxZ = maxOf(z0, z1) + halfThick
                )
            )
        }
    }

    private fun addSolidProp(
        chunk: Chunk,
        x: Float,
        z: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        type: PropType,
        label: String,
        res: ItemType?,
        amount: Int,
        dismantlable: Boolean,
        isContainer: Boolean = false,
        seatPosture: FurniturePosture = FurniturePosture.NONE,
        roomTag: String = "",
        alongX: Boolean = true,
        rotYDeg: Float = 0f,
        mapManager: ExplorationMapManager? = null
    ) {
        val id = propIdGen.getAndIncrement()
        val propIndex = chunk.props.size
        val cid = if (isContainer) "l1c_f${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_$propIndex" else null
        chunk.props.add(
            WorldProp(
                id = id,
                chunkKey = chunk.key,
                aabb = AABB.fromCenter(x, 0f, z, sx, sy, sz),
                type = type,
                label = label,
                dismantleItem = res,
                dismantleAmount = amount,
                dismantleTime = 1.25f,
                isSolid = true,
                isDismantlable = dismantlable,
                alongX = alongX,
                rotYDeg = rotYDeg,
                isContainer = isContainer,
                containerId = cid,
                isOpened = cid != null && mapManager?.isContainerOpened(LevelType.LEVEL_1, cid) == true,
                isLooted = cid != null && mapManager?.isContainerLooted(LevelType.LEVEL_1, cid) == true,
                isInspectedEmpty = cid != null && mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_1, cid) == true,
                containerFloor = chunk.floor,
                containerCx = chunk.chunkX,
                containerCz = chunk.chunkZ,
                containerPropIndex = propIndex,
                l1RoomTag = roomTag,
                seatPosture = seatPosture,
                seatX = x,
                seatY = if (seatPosture == FurniturePosture.LYING) 0.54f else 0.45f,
                seatZ = z
            )
        )
    }

    companion object {
        const val C = Chunk.CHUNK_SIZE
        const val CS = Chunk.CELL_SIZE // 2.5m per cell (40x40m chunk)
        const val WALL_H = Level1FloorProfile.WALL_H
        const val WALL_T = Level1FloorProfile.WALL_T
        const val DOOR_W = Level1FloorProfile.DOOR_W
        const val DOOR_H = Level1FloorProfile.DOOR_H
        const val MAX_WARP = 0.015
        const val DEFAULT_MIN_EXIT_DIST = 2
    }
}
