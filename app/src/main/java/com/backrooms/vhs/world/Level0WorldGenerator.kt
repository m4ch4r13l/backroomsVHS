package com.backrooms.vhs.world

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.map.ExplorationMapManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Faithful stateless Kotlin port of the Three.js Level 0 procedural generator (index.html).
 *
 * Uses FNV-1a + Mulberry32 deterministic PRNG keyed by (seed, chunk/border/vertex),
 * global organic vertex warping so neighboring 16x16 chunks stitch seamlessly,
 * BSP room subdivision with diagonal chamfers, standardized 1.15m doorways,
 * radial zone classification (with configurable minExitDist), dual fluorescent lamp grid,
 * interactive doors & loot containers, and safe stepped micro-AABB wall colliders.
 */
class Level0WorldGenerator(
    private val seed: Long,
    private val minExitDist: Int = DEFAULT_MIN_EXIT_DIST
) {
    private val seedStr = seed.toString()
    private val propIdGen = AtomicLong(100_000L)

    private class Float2(val x: Float, val z: Float)

    private class DiagWall(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val type: Int)

    private class RawProp(
        val x: Float,
        val y: Float,
        val kind: String,
        val rotY: Float = 0f,
        val tiltX: Float = 0f,
        val tiltZ: Float = 0f,
        val floatY: Float = 0f,
        val width: Float = 2.4f,
        val noclip: Boolean = false
    )

    private class RawFixture(
        val x: Float,
        val y: Float,
        val state: FixtureState,
        val kind: FixtureKind,
        val r: Float = 0f,
        val g: Float = 0f,
        val b: Float = 0f,
        val intensity: Float = 0f,
        val dist: Float = 11.5f
    )

    /**
     * Exact JS-compatible FNV-1a 32-bit hash + Mulberry32 PRNG.
     */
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

    private fun organicFactor(gx: Double, gy: Double): Double {
        val raw = (sin(gx * 0.14 + gy * 0.09) * cos(gy * 0.12 - gx * 0.07) - 0.35) / 0.45
        return raw.coerceIn(0.0, 1.0)
    }

    private fun getWorldVertex(gx: Double, gy: Double): Float2 {
        val f = organicFactor(gx, gy) * MAX_WARP
        if (f <= 0.005) {
            return Float2((gx * CS).toFloat(), (gy * CS).toFloat())
        }
        val kStr = if (gx == gx.toInt().toDouble() && gy == gy.toInt().toDouble()) {
            "$seedStr|V|${gx.toInt()}|${gy.toInt()}"
        } else {
            "$seedStr|V|$gx|$gy"
        }
        val rng = makeRng(kStr)
        val wx = (gx + (rng() * 2.0 - 1.0) * f) * CS
        val wz = (gy + (rng() * 2.0 - 1.0) * f) * CS
        return Float2(wx.toFloat(), wz.toFloat())
    }

    private fun getSharedBorder(axis: String, bx: Int, by: Int): IntArray {
        val rng = makeRng("$seedStr|B|$axis|$bx|$by")
        val arr = IntArray(C)
        val g1 = 1 + (rng() * 4.0).toInt()
        val g2 = 6 + (rng() * 4.0).toInt()
        val g3 = 11 + (rng() * 4.0).toInt()
        for (i in 0 until C) {
            arr[i] = if (i == g1 || i == g1 + 1 || i == g2 || i == g3 || i == g3 + 1) {
                0
            } else if (rng() < 0.08) {
                2
            } else {
                1
            }
        }
        return arr
    }

    fun pickZone(cx: Int, cz: Int, rng: () -> Double): Level0Zone {
        if (cx == 0 && cz == 0) return Level0Zone.SAFE
        val dist = hypot(cx.toDouble(), cz.toDouble())
        val r = rng()
        if (dist >= minExitDist.coerceAtLeast(1)) {
            if (r < 0.025) return Level0Zone.EXIT_STAIRS
            if (r < 0.050) return Level0Zone.NOCLIP
        }
        if (dist >= 2.5 && r < 0.07) return Level0Zone.ABANDONED
        if (dist < 2.2) {
            return when {
                r < 0.22 -> Level0Zone.SAFE
                r < 0.40 -> Level0Zone.PILLARS
                else -> Level0Zone.LIMINAL
            }
        }
        return when {
            r < 0.14 -> Level0Zone.SAFE
            r < 0.26 -> Level0Zone.PILLARS
            r < min(0.48, 0.30 + dist * 0.025) -> Level0Zone.ANOMALY
            r < min(0.70, 0.48 + dist * 0.025) -> Level0Zone.DARK
            else -> Level0Zone.LIMINAL
        }
    }

    /** Public deterministic zone classifier used by the CRT desk scanner and VHS exit hints. */
    fun classifyChunkZone(cx: Int, cz: Int): Level0Zone {
        val rng = makeRng("$seedStr|C|$cx|$cz")
        return pickZone(cx, cz, rng)
    }

    fun generateChunk(
        chunkX: Int,
        chunkZ: Int,
        mapManager: ExplorationMapManager? = null
    ): Chunk {
        val rng = makeRng("$seedStr|C|$chunkX|$chunkZ")
        val zone = pickZone(chunkX, chunkZ, rng)
        val gx0 = chunkX * C
        val gy0 = chunkZ * C
        val isSpawnChunk = (chunkX == 0 && chunkZ == 0)

        val mappedZoneType = when (zone) {
            Level0Zone.SAFE, Level0Zone.ABANDONED -> ZoneType.SAFE
            Level0Zone.ANOMALY, Level0Zone.NOCLIP, Level0Zone.EXIT_STAIRS -> ZoneType.ANOMALY
            Level0Zone.LIMINAL, Level0Zone.PILLARS, Level0Zone.DARK -> ZoneType.LIMINAL
        }

        val cells = Array(C) { lx ->
            Array(C) { lz ->
                ArchitectureCell(
                    localX = lx,
                    localZ = lz,
                    ceilingHeight = WALL_H,
                    zoneType = mappedZoneType,
                    isDarkZone = (zone == Level0Zone.DARK),
                    roomType = when (zone) {
                        Level0Zone.SAFE, Level0Zone.ABANDONED -> RoomType.OUTPOST
                        Level0Zone.DARK -> RoomType.DARK_VAULT
                        Level0Zone.ANOMALY -> RoomType.ANOMALY_CHAMBER
                        Level0Zone.EXIT_STAIRS, Level0Zone.NOCLIP -> RoomType.TRANSITION_ROOM
                        else -> RoomType.OFFICE_HALL
                    }
                )
            }
        }

        val chunk = Chunk(chunkX, chunkZ, LevelType.LEVEL_0, cells).apply {
            useLevel0Geometry = true
            level0Zone = zone
        }

        // Precompute 17x17 warped vertex grid in global world coordinates for exact seam continuity
        val vx = FloatArray((C + 1) * (C + 1))
        val vz = FloatArray((C + 1) * (C + 1))
        for (lz in 0..C) {
            for (lx in 0..C) {
                val p = getWorldVertex((gx0 + lx).toDouble(), (gy0 + lz).toDouble())
                val idx = lz * (C + 1) + lx
                vx[idx] = p.x
                vz[idx] = p.z
            }
        }
        val grid = WarpedFloorGrid(vx, vz)
        chunk.warpedGrid = grid

        val hWall = Array(C + 1) { IntArray(C) }
        val vWall = Array(C) { IntArray(C + 1) }
        val diagWalls = ArrayList<DiagWall>(16)
        val pillarCells = ArrayList<Pair<Int, Int>>(24)
        val rawProps = ArrayList<RawProp>(48)
        val rawFixtures = ArrayList<RawFixture>(12)

        // Shared borders guarantee seamless continuity & open passages between adjacent chunks
        val top = getSharedBorder("H", chunkX, chunkZ)
        val bottom = getSharedBorder("H", chunkX, chunkZ + 1)
        val left = getSharedBorder("V", chunkX, chunkZ)
        val right = getSharedBorder("V", chunkX + 1, chunkZ)
        for (i in 0 until C) {
            hWall[0][i] = top[i]
            hWall[C][i] = bottom[i]
            vWall[i][0] = left[i]
            vWall[i][C] = right[i]
        }

        data class RoomLeaf(val x: Int, val y: Int, val w: Int, val h: Int)
        var sealedRooms = 0
        val candidateLeaves = ArrayList<RoomLeaf>(16)
        val sealedRects = ArrayList<RoomLeaf>(8)
        val sealedDoorKeys = HashSet<String>(16)

        fun addChamfer(x: Int, y: Int, w: Int, h: Int, allowDoor: Boolean = false) {
            if (w < 4 || h < 4) return
            val corner = (rng() * 4.0).toInt()
            val type = if (allowDoor && rng() < 0.18) 2 else 1
            when {
                corner == 0 && x > 0 && y > 0 -> {
                    hWall[y][x] = 0; vWall[y][x] = 0
                    diagWalls.add(DiagWall(x, y + 1, x + 1, y, type))
                }
                corner == 1 && x + w < C && y > 0 -> {
                    hWall[y][x + w - 1] = 0; vWall[y][x + w] = 0
                    diagWalls.add(DiagWall(x + w - 1, y, x + w, y + 1, type))
                }
                corner == 2 && x > 0 && y + h < C -> {
                    hWall[y + h][x] = 0; vWall[y + h - 1][x] = 0
                    diagWalls.add(DiagWall(x, y + h - 1, x + 1, y + h, type))
                }
                corner == 3 && x + w < C && y + h < C -> {
                    hWall[y + h][x + w - 1] = 0; vWall[y + h - 1][x + w] = 0
                    diagWalls.add(DiagWall(x + w - 1, y + h, x + w, y + h - 1, type))
                }
            }
        }

        fun sideBordersSealedRoom(x: Int, y: Int, w: Int, h: Int, side: Char): Boolean {
            return sealedRects.any { r ->
                when (side) {
                    'N' -> r.y + r.h == y && r.x < x + w && r.x + r.w > x
                    'S' -> r.y == y + h && r.x < x + w && r.x + r.w > x
                    'W' -> r.x + r.w == x && r.y < y + h && r.y + r.h > y
                    'E' -> r.x == x + w && r.y < y + h && r.y + r.h > y
                    else -> false
                }
            }
        }

        fun hasExistingSealedDoor(x: Int, y: Int, w: Int, h: Int): Boolean {
            for (xx in x until x + w) {
                if (y > 0 && sealedDoorKeys.contains("H|$xx|$y")) return true
                if (y + h < C && sealedDoorKeys.contains("H|$xx|${y + h}")) return true
            }
            for (yy in y until y + h) {
                if (x > 0 && sealedDoorKeys.contains("V|$x|$yy")) return true
                if (x + w < C && sealedDoorKeys.contains("V|${x + w}|$yy")) return true
            }
            return false
        }

        fun sealRoom(x: Int, y: Int, w: Int, h: Int) {
            if (w < 3 || h < 3) return
            val rect = RoomLeaf(x, y, w, h)
            if (sealedRects.contains(rect)) return

            for (xx in x until x + w) {
                if (y > 0 && !sealedDoorKeys.contains("H|$xx|$y")) hWall[y][xx] = 1
                if (y + h < C && !sealedDoorKeys.contains("H|$xx|${y + h}")) hWall[y + h][xx] = 1
            }
            for (yy in y until y + h) {
                if (x > 0 && !sealedDoorKeys.contains("V|$x|$yy")) vWall[yy][x] = 1
                if (x + w < C && !sealedDoorKeys.contains("V|${x + w}|$yy")) vWall[yy][x + w] = 1
            }

            if (!hasExistingSealedDoor(x, y, w, h)) {
                val allSides = ArrayList<Char>(4)
                if (y > 0) allSides.add('N')
                if (y + h < C) allSides.add('S')
                if (x > 0) allSides.add('W')
                if (x + w < C) allSides.add('E')
                val openSides = allSides.filter { !sideBordersSealedRoom(x, y, w, h, it) }
                val candidates = if (openSides.isNotEmpty()) openSides else allSides
                if (candidates.isNotEmpty()) {
                    when (candidates[(rng() * candidates.size).toInt()]) {
                        'N' -> {
                            val dx = x + w / 2
                            hWall[y][dx] = 2
                            sealedDoorKeys.add("H|$dx|$y")
                        }
                        'S' -> {
                            val dx = x + w / 2
                            val dy = y + h
                            hWall[dy][dx] = 2
                            sealedDoorKeys.add("H|$dx|$dy")
                        }
                        'W' -> {
                            val dy = y + h / 2
                            vWall[dy][x] = 2
                            sealedDoorKeys.add("V|$x|$dy")
                        }
                        'E' -> {
                            val dx = x + w
                            val dy = y + h / 2
                            vWall[dy][dx] = 2
                            sealedDoorKeys.add("V|$dx|$dy")
                        }
                    }
                }
            }

            // Never chamfer or open corners on small (<= 3x3) refuge rooms; never add a 2nd door via chamfer
            if (w >= 4 && h >= 4 && rng() < 0.35) addChamfer(x, y, w, h, allowDoor = false)
            sealedRects.add(rect)
            sealedRooms++
        }

        fun populateLeaf(x: Int, y: Int, w: Int, h: Int) {
            if (w < 3 || h < 3) return
            val roomChance = when (zone) {
                Level0Zone.SAFE -> 0.72
                Level0Zone.ABANDONED -> 0.65
                Level0Zone.PILLARS -> 0.0
                else -> 0.58 // LIMINAL, DARK, ANOMALY (and fallback)
            }
            if (rng() >= roomChance) {
                candidateLeaves.add(RoomLeaf(x, y, w, h))
                if (w >= 4 && h >= 4 && rng() < (if (zone == Level0Zone.ANOMALY) 0.40 else 0.18)) {
                    val dx = x + 1 + (rng() * (w - 2)).toInt()
                    val dy = y + 1 + (rng() * (h - 2)).toInt()
                    val len = if (rng() < 0.6) 1 else 2
                    val flip = rng() < 0.5
                    if (dx + len < C && dy + len < C) {
                        diagWalls.add(
                            DiagWall(
                                x1 = dx,
                                y1 = if (flip) dy + len else dy,
                                x2 = dx + len,
                                y2 = if (flip) dy else dy + len,
                                type = 1
                            )
                        )
                    }
                }
                if (rng() < 0.14) rawProps.add(RawProp(x + 0.6f, y + h * 0.5f, "chair", rotY = (PI * 0.5).toFloat()))
                return
            }

            val sealProb = if (zone == Level0Zone.SAFE || zone == Level0Zone.ABANDONED) 1.0 else 0.90
            if (rng() < sealProb) {
                sealRoom(x, y, w, h)
            } else {
                candidateLeaves.add(RoomLeaf(x, y, w, h))
            }

            when (zone) {
                Level0Zone.SAFE -> {
                    rawProps.add(RawProp(x + 1.2f, y + 1.2f, "cot"))
                    if (w >= 4 && h >= 4) {
                        rawProps.add(RawProp(x + w - 1.2f, y + h - 1.1f, "fridge", rotY = PI.toFloat()))
                        rawProps.add(RawProp(x + w - 1.2f, y + 1.0f, "rack", rotY = (PI * 0.5).toFloat()))
                    }
                }
                Level0Zone.ANOMALY -> {
                    if (rng() < 0.45 && w * h >= 12) {
                        rawProps.add(RawProp(x + w * 0.5f, y + h * 0.5f, "anomaly"))
                    } else {
                        rawProps.add(
                            RawProp(
                                x + w * 0.5f, y + h * 0.5f,
                                kind = if (rng() < 0.5) "sofa" else "fridge",
                                floatY = if (rng() < 0.5) 0.55f else 0f,
                                tiltZ = (rng() * 0.4).toFloat(),
                                noclip = true
                            )
                        )
                    }
                }
                else -> {
                    val k = rng()
                    when {
                        k < 0.24 -> {
                            rawProps.add(RawProp(x + w * 0.5f, y + h * 0.5f - 0.25f, "desk", rotY = ((rng() - 0.5) * 0.15).toFloat()))
                            if (h >= 4) rawProps.add(RawProp(x + w * 0.5f - 0.2f, y + h * 0.5f + 0.42f, "chair", rotY = PI.toFloat()))
                            if (w >= 4 && h >= 4 && rng() < 0.70) {
                                rawProps.add(RawProp(x + 0.75f, y + 0.75f, if (rng() < 0.5) "cabinet" else "crate"))
                            }
                        }
                        k < 0.44 -> {
                            rawProps.add(RawProp(x + w * 0.5f, y + 0.85f, "sofa"))
                            if (h >= 4) rawProps.add(RawProp(x + w * 0.5f, y + 1.75f, "coffeeTable"))
                            if (w >= 4 && h >= 4) rawProps.add(RawProp(x + 0.9f, y + h - 1.0f, "armchair", rotY = (PI * 0.75).toFloat()))
                        }
                        k < 0.60 -> {
                            rawProps.add(RawProp(x + w * 0.5f - 0.35f, y + 0.7f, "fridge"))
                            rawProps.add(RawProp(x + w * 0.5f + 0.35f, y + 0.7f, "waterCooler"))
                            if (w >= 4 && h >= 4 && rng() < 0.65) {
                                rawProps.add(RawProp(x + w - 0.8f, y + h - 0.8f, "crate"))
                            }
                        }
                        k < 0.74 -> {
                            rawProps.add(RawProp(x + w * 0.5f - 0.3f, y + 0.7f, "cabinet"))
                            if (w >= 4) rawProps.add(RawProp(x + w * 0.5f + 0.4f, y + 0.7f, "cabinet"))
                            if (w >= 4 && h >= 4 && rng() < 0.65) {
                                rawProps.add(RawProp(x + 0.85f, y + h - 0.85f, "desk"))
                            }
                        }
                        k < 0.86 -> {
                            rawProps.add(RawProp(x + w * 0.5f, y + h * 0.5f, "rack", rotY = if (rng() < 0.5) 0f else (PI * 0.5).toFloat()))
                            if (w >= 4 && h >= 4 && rng() < 0.60) {
                                rawProps.add(RawProp(x + 0.75f, y + 0.75f, "crate"))
                            }
                        }
                        else -> {
                            rawProps.add(RawProp(x + w * 0.5f, y + 0.65f, if (rng() < 0.55) "locker" else "crate"))
                            if (w >= 4 && h >= 4 && rng() < 0.65) {
                                rawProps.add(RawProp(x + w - 0.8f, y + h - 0.8f, "locker"))
                            }
                        }
                    }
                }
            }
        }

        fun divide(x: Int, y: Int, w: Int, h: Int, depth: Int) {
            if (depth <= 0 || (w < 6 && h < 6) || w < 3 || h < 3) {
                populateLeaf(x, y, w, h)
                return
            }
            val horiz = when {
                w < 6 -> true
                h < 6 -> false
                w < h -> true
                h < w -> false
                else -> rng() > 0.5
            }
            if (horiz) {
                val sy = y + 3 + (rng() * (h - 5)).toInt()
                for (xx in x until x + w) hWall[sy][xx] = 1
                val gaps = if (w >= 8) 3 else 2
                for (i in 0 until gaps) {
                    hWall[sy][x + (rng() * w).toInt()] = if (i == 0 && rng() < 0.25) 2 else 0
                }
                divide(x, y, w, sy - y, depth - 1)
                divide(x, sy, w, y + h - sy, depth - 1)
            } else {
                val sx = x + 3 + (rng() * (w - 5)).toInt()
                for (yy in y until y + h) vWall[yy][sx] = 1
                val gaps = if (h >= 8) 3 else 2
                for (i in 0 until gaps) {
                    vWall[y + (rng() * h).toInt()][sx] = if (i == 0 && rng() < 0.25) 2 else 0
                }
                divide(x, y, sx - x, h, depth - 1)
                divide(sx, y, x + w - sx, h, depth - 1)
            }
        }

        when (zone) {
            Level0Zone.PILLARS -> {
                val pVariant = (rng() * 3.0).toInt().coerceIn(0, 2)
                when (pVariant) {
                    0 -> {
                        // Classic 3-cell pillar grid
                        for (y in 2 until C - 1 step 3) {
                            for (x in 2 until C - 1 step 3) pillarCells.add(x to y)
                        }
                    }
                    1 -> {
                        // Dense colonnade with clear central aisle (x = 7..8)
                        for (y in 2 until C - 1 step 2) {
                            for (x in 2 until C - 1 step 2) {
                                if (x !in 7..8) pillarCells.add(x to y)
                            }
                        }
                    }
                    else -> {
                        // Wide hall with half-partition walls & perimeter columns
                        for (y in 2 until C - 1 step 3) {
                            pillarCells.add(2 to y)
                            pillarCells.add(13 to y)
                        }
                        for (x in 5..10) {
                            if (x != 7 && x != 8) hWall[5][x] = 1
                        }
                        for (x in 5..10) {
                            if (x != 7 && x != 8) hWall[11][x] = 1
                        }
                    }
                }
                rawProps.add(RawProp(7.5f, 7.5f, "crate"))
                rawProps.add(RawProp(5.0f, 10.5f, "rack", rotY = 0.2f))
                if (rng() < 0.65) rawProps.add(RawProp(10.5f, 5.0f, "locker"))
            }

            Level0Zone.EXIT_STAIRS -> {
                divide(0, 0, C, C, 1)
                val stPos = getWorldVertex(gx0 + 8.0, gy0 + 8.0)
                chunk.decoProps.add(DecoProp(DecoPropKind.STAIRCASE, stPos.x, 0f, stPos.z))
                rawFixtures.add(RawFixture(8f, 8f, FixtureState.ON, FixtureKind.COLD, 0.878f, 0.949f, 0.996f, 1.58f, 19.0f))
                // Transition trigger to Level 1
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(stPos.x, 0f, stPos.z, 3.0f, 2.4f, 4.2f),
                        type = PropType.ARMORED_DOOR,
                        label = "ESCALERAS (→ NIVEL 1)",
                        isSolid = false,
                        isDismantlable = false,
                        isTransition = true,
                        targetLevel = LevelType.LEVEL_1
                    )
                )
                cells[8][8].north = WallType.GLITCH_PORTAL
            }

            Level0Zone.NOCLIP -> {
                divide(0, 0, C, C, 3)
                val na = getWorldVertex(gx0 + 6.0, gy0 + 8.0)
                val nb = getWorldVertex(gx0 + 9.0, gy0 + 8.0)
                chunk.warpedWalls.add(WarpedWallSegment(na.x, na.z, nb.x, nb.z, WallType.GLITCH_PORTAL, WALL_H, isDiagonal = false, isNoClipWall = true))
                val nmx = (na.x + nb.x) * 0.5f
                val nmz = (na.z + nb.z) * 0.5f
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(nmx, 0f, nmz, (hypot(nb.x - na.x, nb.z - na.z)).coerceAtLeast(2.2f), 2.5f, 1.0f),
                        type = PropType.GLITCH_WALL,
                        label = "MURO DE NO-CLIP (→ NIVEL 1)",
                        isSolid = false,
                        isDismantlable = false,
                        isTransition = true,
                        targetLevel = LevelType.LEVEL_1
                    )
                )
                rawProps.add(RawProp(7.5f, 8.0f, "sofa", rotY = 0.35f, tiltZ = 0.22f, noclip = true))
                rawProps.add(RawProp(6.4f, 8.0f, "fridge", tiltX = 0.25f, floatY = 0.25f, noclip = true))
                rawFixtures.add(RawFixture(7.5f, 8.0f, FixtureState.FLICKER, FixtureKind.RED, 0.753f, 0.518f, 0.988f, 1.35f, 16.0f))
                cells[7][8].north = WallType.GLITCH_PORTAL
            }

            Level0Zone.ABANDONED -> {
                rawProps.addAll(
                    listOf(
                        RawProp(8f, 8f, "beacon"),
                        RawProp(6.2f, 6.8f, "cot", rotY = 0.25f),
                        RawProp(9.8f, 6.6f, "cot", rotY = -0.4f),
                        RawProp(6.0f, 9.6f, "crate", rotY = 0.5f),
                        RawProp(6.8f, 10.1f, "fridge", rotY = 0.1f),
                        RawProp(9.5f, 9.5f, "barrel"),
                        RawProp(10.4f, 9.2f, "barrel", tiltZ = 0.35f),
                        RawProp(8.0f, 4.8f, "barricade", width = 2.6f, rotY = 0.08f),
                        RawProp(8.0f, 11.2f, "barricade", width = 2.4f, rotY = -0.12f),
                        RawProp(4.6f, 8.0f, "barricade", width = 2.5f, rotY = (PI * 0.5 + 0.06).toFloat()),
                        RawProp(11.4f, 8.0f, "barricade", width = 2.3f, rotY = (PI * 0.5 - 0.1).toFloat())
                    )
                )
                divide(0, 0, C, C, 2)
            }

            else -> divide(0, 0, C, C, if (zone == Level0Zone.SAFE) 2 else 4)
        }

        // Minimum refuge room guarantee: at least 2 closed rooms per chunk (except PILLARS, EXIT_STAIRS, NOCLIP)
        if (zone != Level0Zone.PILLARS && zone != Level0Zone.EXIT_STAIRS && zone != Level0Zone.NOCLIP && sealedRooms < 2) {
            candidateLeaves.sortByDescending { it.w * it.h }
            for (leaf in candidateLeaves) {
                if (sealedRooms >= 2) break
                sealRoom(leaf.x, leaf.y, leaf.w, leaf.h)
            }
        }

        // Guarantee spawn chunk (0,0) and EXIT_STAIRS/NOCLIP transition centers are always open and walkable
        if (isSpawnChunk || zone == Level0Zone.EXIT_STAIRS || zone == Level0Zone.NOCLIP) {
            hWall[8][7] = 0; hWall[8][8] = 0
            vWall[7][8] = 0; vWall[8][8] = 0
            hWall[7][7] = 0; hWall[7][8] = 0
            vWall[7][7] = 0; vWall[8][7] = 0
            if (zone == Level0Zone.EXIT_STAIRS) {
                hWall[9][7] = 0; hWall[9][8] = 0
                vWall[8][9] = 0; vWall[7][9] = 0
            }
            if (zone == Level0Zone.NOCLIP) {
                hWall[8][6] = 0; hWall[7][6] = 0
                vWall[7][7] = 0; vWall[8][7] = 0
            }
            diagWalls.removeAll { (it.x1 in 6..9 && it.y1 in 6..9) || (it.x2 in 6..9 && it.y2 in 6..9) }
        }

        // Dual fluorescent office lamp grid [2.5, 8.0, 13.5] (0 lights in DARK zones)
        if (zone == Level0Zone.ABANDONED) {
            rawFixtures.add(RawFixture(8f, 8f, FixtureState.ON, FixtureKind.WARM, 1.0f, 0.68f, 0.28f, 1.65f, 20.0f))
        } else if (zone != Level0Zone.DARK && zone != Level0Zone.EXIT_STAIRS && zone != Level0Zone.NOCLIP) {
            val gridPts = floatArrayOf(2.5f, 8.0f, 13.5f)
            for (gy in gridPts) {
                for (gx in gridPts) {
                    val r = rng()
                    when (zone) {
                        Level0Zone.SAFE -> rawFixtures.add(
                            RawFixture(gx, gy, FixtureState.ON, FixtureKind.WARM, 0.961f, 0.918f, 0.745f, 1.48f, 20.0f)
                        )
                        Level0Zone.ANOMALY -> if (r < 0.45) {
                            rawFixtures.add(RawFixture(gx, gy, FixtureState.FLICKER, FixtureKind.RED, 1.0f, 0.23f, 0.23f, 1.30f, 15.0f))
                        } else {
                            rawFixtures.add(RawFixture(gx, gy, FixtureState.OFF, FixtureKind.OFFICE))
                        }
                        else -> if (r < 0.14) {
                            rawFixtures.add(RawFixture(gx, gy, FixtureState.OFF, FixtureKind.OFFICE))
                        } else {
                            rawFixtures.add(
                                RawFixture(
                                    gx, gy,
                                    state = if (r < 0.28) FixtureState.FLICKER else FixtureState.ON,
                                    kind = FixtureKind.OFFICE,
                                    r = 0.961f, g = 0.949f, b = 0.863f,
                                    intensity = if (r < 0.28) 1.10f else 1.36f,
                                    dist = 18.5f
                                )
                            )
                        }
                    }
                }
            }
        }

        // Convert raw fixtures to Deco/Mesh descriptors + LightManager LampNodes (at WALL_H - 0.25m!)
        for (f in rawFixtures) {
            val wp = getWorldVertex((gx0 + f.x).toDouble(), (gy0 + f.y).toDouble())
            chunk.fixtures.add(CeilingFixture(wp.x, WALL_H - 0.03f, wp.z, f.state, f.kind))
            if (f.state != FixtureState.OFF) {
                val isStable = (f.state == FixtureState.ON && f.kind != FixtureKind.RED)
                chunk.lamps.add(
                    LampNode(
                        x = wp.x,
                        y = WALL_H - 0.25f,
                        z = wp.z,
                        r = f.r,
                        g = f.g,
                        b = f.b,
                        radius = f.dist,
                        intensity = f.intensity,
                        phase = (rng() * 6.28318).toFloat(),
                        speed = if (f.state == FixtureState.FLICKER) (5.2f + rng().toFloat() * 4.5f) else 0f,
                        isRedAnomaly = (f.kind == FixtureKind.RED),
                        isStableRefuge = isStable,
                        flareScale = if (f.kind == FixtureKind.WARM && zone == Level0Zone.ABANDONED) 0.92f else 0.72f
                    )
                )
            }
        }

        // Copy grid edges into ArchitectureCell for ExplorationMapManager fog-of-war
        for (lz in 0 until C) {
            for (lx in 0 until C) {
                val cell = cells[lx][lz]
                val nType = intToWallType(hWall[lz][lx])
                val sType = intToWallType(hWall[lz + 1][lx])
                val wType = intToWallType(vWall[lz][lx])
                val eType = intToWallType(vWall[lz][lx + 1])
                if (cell.north != WallType.GLITCH_PORTAL) cell.north = nType
                cell.south = sType
                cell.west = wType
                cell.east = eType
                if (nType == WallType.DOORWAY || sType == WallType.DOORWAY || wType == WallType.DOORWAY || eType == WallType.DOORWAY) {
                    cell.hasDoorFrame = true
                }
            }
        }

        // Build warped wall segments, micro-AABBs & interactive doors
        val doorwayCenters = ArrayList<Float2>(16)

        fun handleSeg(typeInt: Int, a: Float2, b: Float2, isDiagonal: Boolean, createDoorLeaf: Boolean, gx: Int, gz: Int, horizontal: Boolean) {
            if (typeInt == 0) return
            val wType = if (typeInt == 2) WallType.DOORWAY else WallType.SOLID
            chunk.warpedWalls.add(WarpedWallSegment(a.x, a.z, b.x, b.z, wType, WALL_H, isDiagonal = isDiagonal))

            val dx = b.x - a.x
            val dz = b.z - a.z
            val segLen = hypot(dx, dz)
            if (segLen < 0.05f) return

            if (wType != WallType.DOORWAY) {
                addWarpedSegmentColliders(chunk.wallColliders, a.x, a.z, b.x, b.z, WALL_H + 0.4f, Chunk.HALF_WALL)
            } else {
                val mx = (a.x + b.x) * 0.5f
                val mz = (a.z + b.z) * 0.5f
                doorwayCenters.add(Float2(mx, mz))
                val dw = min(DOOR_W, segLen)
                val sideLen = (segLen - dw) * 0.5f
                if (sideLen > 0.04f) {
                    val ux = dx / segLen
                    val uz = dz / segLen
                    // Left filler micro-AABBs
                    addWarpedSegmentColliders(
                        chunk.wallColliders,
                        a.x, a.z,
                        a.x + ux * sideLen, a.z + uz * sideLen,
                        WALL_H + 0.4f, Chunk.HALF_WALL
                    )
                    // Right filler micro-AABBs
                    addWarpedSegmentColliders(
                        chunk.wallColliders,
                        b.x - ux * sideLen, b.z - uz * sideLen,
                        b.x, b.z,
                        WALL_H + 0.4f, Chunk.HALF_WALL
                    )
                }
                if (createDoorLeaf && !isDiagonal) {
                    val id = "d_0_${gx}_${gz}_${if (horizontal) "H" else "V"}"
                    val savedOpen = mapManager?.getSavedDoorOpen(LevelType.LEVEL_0, id)
                    val dRng = makeRng("$seedStr|D|$gx|$gz|$horizontal")
                    val dRoll = dRng()
                    val isOpen: Boolean
                    val openAngle: Float
                    if (savedOpen != null) {
                        isOpen = savedOpen
                        openAngle = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f
                    } else if (dRoll < 0.58) {
                        isOpen = false
                        openAngle = 0f
                    } else {
                        isOpen = true
                        openAngle = if (dRoll < 0.84) DoorInstance.AJAR_ANGLE_RAD else DoorInstance.OPEN_ANGLE_RAD
                    }
                    val swingSign = if (dRng() > 0.5) 1f else -1f
                    val hingeX = if (horizontal) mx - dw * 0.5f else mx
                    val hingeZ = if (horizontal) mz else mz - dw * 0.5f
                    chunk.doors.add(
                        DoorInstance(
                            id = id,
                            chunkKey = chunk.key,
                            gx = gx,
                            gz = gz,
                            hingeX = hingeX,
                            hingeZ = hingeZ,
                            horizontal = horizontal,
                            isMetal = false,
                            swingSign = swingSign,
                            width = dw,
                            height = DOOR_H,
                            isOpen = isOpen,
                            openAngleRad = openAngle,
                            targetAngleRad = openAngle
                        )
                    )
                }
            }
        }

        // Emit horizontal & vertical walls (emit bottom/right only inside chunk; neighbor emits shared edge when needed)
        for (lz in 0..C) {
            for (lx in 0 until C) {
                val a = Float2(grid.xAt(lx, lz), grid.zAt(lx, lz))
                val b = Float2(grid.xAt(lx + 1, lz), grid.zAt(lx + 1, lz))
                // Avoid double-spawning DoorInstance on the far border (lz == C belongs to south neighbor's lz == 0)
                handleSeg(hWall[lz][lx], a, b, isDiagonal = false, createDoorLeaf = (lz < C), gx = gx0 + lx, gz = gy0 + lz, horizontal = true)
            }
        }
        for (lz in 0 until C) {
            for (lx in 0..C) {
                val a = Float2(grid.xAt(lx, lz), grid.zAt(lx, lz))
                val b = Float2(grid.xAt(lx, lz + 1), grid.zAt(lx, lz + 1))
                handleSeg(vWall[lz][lx], a, b, isDiagonal = false, createDoorLeaf = (lx < C), gx = gx0 + lx, gz = gy0 + lz, horizontal = false)
            }
        }
        for (d in diagWalls) {
            val a = Float2(grid.xAt(d.x1, d.y1), grid.zAt(d.x1, d.y1))
            val b = Float2(grid.xAt(d.x2, d.y2), grid.zAt(d.x2, d.y2))
            handleSeg(d.type, a, b, isDiagonal = true, createDoorLeaf = false, gx = gx0 + d.x1, gz = gy0 + d.y1, horizontal = true)
        }

        // Extra horror / liminal details: interactive fake floating door, fake EXIT sign, off-rhythm column, tactical extinguisher
        if (zone != Level0Zone.EXIT_STAIRS && rng() < 0.50) {
            val rx = 2 + (rng() * (C - 4)).toInt()
            val ry = 2 + (rng() * (C - 4)).toInt()
            if (hWall[ry][rx] == 1) {
                val a = Float2(grid.xAt(rx, ry), grid.zAt(rx, ry))
                val b = Float2(grid.xAt(rx + 1, ry), grid.zAt(rx + 1, ry))
                val segLen = hypot(b.x - a.x, b.z - a.z).coerceAtLeast(0.05f)
                val sideSign = if (rng() < 0.5) 1f else -1f
                val nx = (-(b.z - a.z) / segLen) * sideSign
                val nz = ((b.x - a.x) / segLen) * sideSign
                val wallOffset = Chunk.HALF_WALL + 0.03f
                val fx = (a.x + b.x) * 0.5f + nx * wallOffset
                val fy = if (rng() < 0.5) 0.55f else 0f
                val fz = (a.z + b.z) * 0.5f + nz * wallOffset
                val ang = -atan2(b.z - a.z, b.x - a.x)
                chunk.decoProps.add(
                    DecoProp(
                        DecoPropKind.FAKE_DOOR,
                        x = fx,
                        y = fy,
                        z = fz,
                        rotY = ang,
                        width = DOOR_W * 0.92f,
                        height = DOOR_H * 0.90f
                    )
                )
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(fx, fy, fz, DOOR_W * 0.95f, DOOR_H * 0.90f, 0.34f),
                        type = PropType.FAKE_DOOR,
                        label = "Puerta Anómala",
                        isSolid = false,
                        isDismantlable = false,
                        isFakeDoor = true
                    )
                )
            }
        }
        if (zone != Level0Zone.EXIT_STAIRS && rng() < 0.35) {
            val wp = getWorldVertex(gx0 + 2.5 + (rng() * (C - 4)).toInt(), gy0 + 2.5 + (rng() * (C - 4)).toInt())
            chunk.decoProps.add(
                DecoProp(
                    DecoPropKind.EXIT_SIGN_FAKE,
                    x = wp.x,
                    y = WALL_H * 0.88f,
                    z = wp.z,
                    rotY = ((rng() * 4.0).toInt() * (PI * 0.5)).toFloat()
                )
            )
        }
        if (zone != Level0Zone.SAFE && zone != Level0Zone.PILLARS && zone != Level0Zone.EXIT_STAIRS && rng() < 0.35) {
            pillarCells.add((2 + (rng() * (C - 4)).toInt()) to (2 + (rng() * (C - 4)).toInt()))
        }
        // Extinguishers are intentionally excluded from Level 0 to enforce scarcity & orientation focus.

        // Pillars (both visual DecoProp and small solid AABB)
        val spawnWorld = Float2((gx0 + 8.0f) * CS, (gy0 + 8.0f) * CS)
        for ((px, pz) in pillarCells) {
            val wp = getWorldVertex(gx0 + px + 0.5, gy0 + pz + 0.5)
            if (isSpawnChunk && hypot(wp.x - spawnWorld.x, wp.z - spawnWorld.z) < 2.5f) continue
            chunk.decoProps.add(DecoProp(DecoPropKind.PILLAR, wp.x, 0f, wp.z))
            chunk.wallColliders.add(AABB.fromCenter(wp.x, 0f, wp.z, 0.58f, WALL_H + 0.2f, 0.58f))
        }

        // No-Clip glitch props (kept strictly clear of real doorways and spawn!)
        val glitchKinds = arrayOf(
            "desk", "cot", "cabinet", "rack", "locker", "chair",
            "sofa", "armchair", "fridge", "coffeeTable", "waterCooler", "barrel", "crate"
        )
        val glitchCount = if (zone == Level0Zone.ANOMALY) 4 else 1 + (rng() * 2.0).toInt()
        for (g in 0 until glitchCount) {
            val rx = 1 + (rng() * (C - 2)).toInt()
            val ry = 1 + (rng() * (C - 2)).toInt()
            val gk = glitchKinds[(rng() * glitchKinds.size).toInt()]
            val mode = rng()
            val floatY = when {
                mode < 0.45 -> 0f
                mode < 0.75 -> -0.35f
                else -> (0.75 + rng() * 0.85).toFloat()
            }
            val tiltX = (if (mode >= 0.75) PI * (0.3 + rng() * 0.7) else (rng() - 0.5) * 0.45).toFloat()
            val tiltZ = ((rng() - 0.5) * 0.5).toFloat()
            when {
                mode < 0.45 && rng() < 0.5 && hWall[ry][rx] == 1 -> rawProps.add(RawProp(rx + 0.5f, ry.toFloat(), gk, ((rng() - 0.5) * 1.1).toFloat(), tiltX, tiltZ, floatY, noclip = true))
                mode < 0.45 && vWall[ry][rx] == 1 -> rawProps.add(RawProp(rx.toFloat(), ry + 0.5f, gk, ((rng() - 0.5) * 1.1).toFloat(), tiltX, tiltZ, floatY, noclip = true))
                else -> rawProps.add(RawProp((1.5 + rng() * (C - 3)).toFloat(), (1.5 + rng() * (C - 3)).toFloat(), gk, (rng() * PI * 2).toFloat(), tiltX, tiltZ, floatY, noclip = true))
            }
        }

        // Convert rawProps into interactive WorldProps (gameplay containers/desks/hiding spots) or DecoProps
        var containerSlot = 0
        var propSlot = 0
        for (p in rawProps) {
            val wp = getWorldVertex((gx0 + p.x).toDouble(), (gy0 + p.y).toDouble())
            if (isSpawnChunk && hypot(wp.x - spawnWorld.x, wp.z - spawnWorld.z) < 2.3f) continue
            if (doorwayCenters.any { hypot(wp.x - it.x, wp.z - it.z) < (if (p.noclip) 1.85f else 1.25f) }) continue

            if (!p.noclip) {
                val cellX = p.x.toInt().coerceIn(0, C - 1)
                val cellZ = p.y.toInt().coerceIn(0, C - 1)
                val alongX = kotlin.math.abs(cos(p.rotY)) >= kotlin.math.abs(sin(p.rotY))
                val pid = "p_0_${gx0 + cellX}_${gy0 + cellZ}_${propSlot++}"
                when (p.kind) {
                    "crate" -> {
                        if (mapManager?.isPropDismantled(LevelType.LEVEL_0, pid) == true) continue
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, 0.72f, 0.64f, 0.66f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = PropType.CARDBOARD_BOX,
                                    label = "Caja de Suministros",
                                    dismantleItem = ItemType.WOOD_PLANK,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.4f,
                                    isSolid = true,
                                    isDismantlable = true,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    persistentPropId = pid
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                    "locker" -> {
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (alongX) 0.76f else 0.48f, 1.84f, if (alongX) 0.48f else 0.76f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = PropType.METAL_LOCKER,
                                    label = "Locker Metálico",
                                    dismantleItem = ItemType.SCRAP_METAL,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.6f,
                                    isSolid = true,
                                    isDismantlable = false,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    isHideSpot = true
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                    "cabinet" -> {
                        if (mapManager?.isPropDismantled(LevelType.LEVEL_0, pid) == true) continue
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (alongX) 0.56f else 0.62f, 1.32f, if (alongX) 0.62f else 0.56f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = PropType.FILING_CABINET,
                                    label = "Archivero Metálico",
                                    dismantleItem = ItemType.SCRAP_METAL,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.5f,
                                    isSolid = true,
                                    isDismantlable = true,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    persistentPropId = pid
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                    "rack" -> {
                        if (mapManager?.isPropDismantled(LevelType.LEVEL_0, pid) == true) continue
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (alongX) 1.48f else 0.56f, 1.90f, if (alongX) 0.56f else 1.48f)
                        val isMetalShelf = ((gx0 + cellX + gy0 + cellZ) and 1) == 0
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = if (isMetalShelf) PropType.METAL_SHELF else PropType.SUPPLY_SHELF,
                                    label = if (isMetalShelf) "Estantería Metálica" else "Estantería de Suministros",
                                    dismantleItem = ItemType.SCRAP_METAL,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.6f,
                                    isSolid = true,
                                    isDismantlable = true,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    persistentPropId = pid
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                    "desk" -> {
                        if (mapManager?.isPropDismantled(LevelType.LEVEL_0, pid) == true) continue
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (alongX) 1.38f else 0.72f, 0.78f, if (alongX) 0.72f else 1.38f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = PropType.OFFICE_DESK,
                                    label = "Escritorio de Oficina",
                                    dismantleItem = ItemType.WOOD_PLANK,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.4f,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    isHideSpot = true,
                                    persistentPropId = pid
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                    "cot" -> {
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (alongX) 1.88f else 0.88f, 0.56f, if (alongX) 0.88f else 1.88f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            val isAnom = zone == Level0Zone.ANOMALY || zone == Level0Zone.NOCLIP ||
                                kotlin.math.abs(p.floatY) > 0.08f ||
                                kotlin.math.abs(p.tiltX) > 0.12f ||
                                kotlin.math.abs(p.tiltZ) > 0.12f
                            val bedYaw = if (alongX) (PI / 2.0).toFloat() else PI.toFloat()
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = PropType.COT_BED,
                                    label = "Catre",
                                    dismantleItem = ItemType.RAG_CLEAN,
                                    dismantleAmount = 1,
                                    isSolid = true,
                                    isDismantlable = false,
                                    alongX = alongX,
                                    isHideSpot = true,
                                    isAnomalousFurniture = isAnom,
                                    seatPosture = com.backrooms.vhs.game.FurniturePosture.LYING,
                                    seatX = wp.x,
                                    seatY = 0.54f,
                                    seatZ = wp.z,
                                    seatYawRad = bedYaw
                                )
                            )
                            continue
                        }
                    }
                    "fridge", "waterCooler" -> {
                        if (mapManager?.isPropDismantled(LevelType.LEVEL_0, pid) == true) continue
                        val cIdx = containerSlot++
                        val cid = "c_0_${gx0 + cellX}_${gy0 + cellZ}_$cIdx"
                        val isFridge = p.kind == "fridge"
                        val box = AABB.fromCenter(wp.x, 0f, wp.z, if (isFridge) 0.68f else 0.44f, if (isFridge) 1.38f else 1.12f, if (isFridge) 0.64f else 0.44f)
                        if (canPlaceGameplayProp(chunk, box)) {
                            chunk.props.add(
                                WorldProp(
                                    id = propIdGen.getAndIncrement(),
                                    chunkKey = chunk.key,
                                    aabb = box,
                                    type = if (isFridge) PropType.STORAGE_CRATE else PropType.SMALL_BOX,
                                    label = if (isFridge) "Minirefrigerador" else "Dispensador",
                                    dismantleItem = ItemType.SCRAP_METAL,
                                    dismantleAmount = 1,
                                    dismantleTime = 2.5f,
                                    isSolid = true,
                                    isDismantlable = true,
                                    alongX = alongX,
                                    isContainer = true,
                                    containerId = cid,
                                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true,
                                    isInspectedEmpty = mapManager?.isContainerInspectedEmpty(LevelType.LEVEL_0, cid) == true,
                                    containerFloor = 0,
                                    containerCx = chunkX,
                                    containerCz = chunkZ,
                                    containerPropIndex = cIdx,
                                    persistentPropId = pid
                                )
                            )
                            cells[cellX][cellZ].hasSupplyContainer = true
                            continue
                        }
                    }
                }
            }

            val decoKind = stringToDecoKind(p.kind) ?: continue
            chunk.decoProps.add(
                DecoProp(
                    kind = decoKind,
                    x = wp.x,
                    y = p.floatY,
                    z = wp.z,
                    rotY = p.rotY,
                    tiltX = p.tiltX,
                    tiltZ = p.tiltZ,
                    width = p.width,
                    isNoClip = p.noclip
                )
            )
            val isAnomDeco = p.noclip ||
                kotlin.math.abs(p.floatY) > 0.08f ||
                kotlin.math.abs(p.tiltX) > 0.12f ||
                kotlin.math.abs(p.tiltZ) > 0.12f ||
                zone == Level0Zone.ANOMALY ||
                zone == Level0Zone.NOCLIP
            if (!isAnomDeco) {
                val alongXDeco = kotlin.math.abs(cos(p.rotY)) >= kotlin.math.abs(sin(p.rotY))
                when (decoKind) {
                    DecoPropKind.SOFA -> chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = AABB.fromCenter(wp.x, 0f, wp.z, if (alongXDeco) 1.62f else 0.80f, 0.90f, if (alongXDeco) 0.80f else 1.62f),
                            type = PropType.SOFA_SEAT,
                            label = "Sofá",
                            isSolid = false,
                            isDismantlable = false,
                            isDecoHitbox = true,
                            seatPosture = com.backrooms.vhs.game.FurniturePosture.SITTING,
                            seatX = wp.x + sin(p.rotY) * 0.06f,
                            seatY = 0.47f,
                            seatZ = wp.z + cos(p.rotY) * 0.06f,
                            seatYawRad = PI.toFloat() - p.rotY
                        )
                    )
                    DecoPropKind.ARMCHAIR -> chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = AABB.fromCenter(wp.x, 0f, wp.z, if (alongXDeco) 0.90f else 0.78f, 0.90f, if (alongXDeco) 0.78f else 0.90f),
                            type = PropType.ARMCHAIR_SEAT,
                            label = "Sillón",
                            isSolid = false,
                            isDismantlable = false,
                            isDecoHitbox = true,
                            seatPosture = com.backrooms.vhs.game.FurniturePosture.SITTING,
                            seatX = wp.x + sin(p.rotY) * 0.06f,
                            seatY = 0.47f,
                            seatZ = wp.z + cos(p.rotY) * 0.06f,
                            seatYawRad = PI.toFloat() - p.rotY
                        )
                    )
                    DecoPropKind.CHAIR -> chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = AABB.fromCenter(wp.x, 0f, wp.z, 0.50f, 0.95f, 0.50f),
                            type = PropType.CHAIR_SEAT,
                            label = "Silla",
                            isSolid = false,
                            isDismantlable = false,
                            isDecoHitbox = true,
                            seatPosture = com.backrooms.vhs.game.FurniturePosture.SITTING,
                            seatX = wp.x,
                            seatY = 0.50f,
                            seatZ = wp.z,
                            seatYawRad = PI.toFloat() - p.rotY
                        )
                    )
                    DecoPropKind.COT -> chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = AABB.fromCenter(wp.x, 0f, wp.z, if (alongXDeco) 1.52f else 0.74f, 0.56f, if (alongXDeco) 0.74f else 1.52f),
                            type = PropType.COT_BED,
                            label = "Catre",
                            isSolid = false,
                            isDismantlable = false,
                            isDecoHitbox = true,
                            seatPosture = com.backrooms.vhs.game.FurniturePosture.LYING,
                            seatX = wp.x,
                            seatY = 0.39f,
                            seatZ = wp.z,
                            seatYawRad = p.rotY - (PI / 2.0).toFloat()
                        )
                    )
                    else -> Unit
                }
            }
            if (p.noclip) {
                val nid = "p_0_noclip_${gx0}_${gy0}_${propSlot++}"
                if (mapManager?.isPropDismantled(LevelType.LEVEL_0, nid) != true) {
                    chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = AABB.fromCenter(wp.x, (p.floatY).coerceAtLeast(0f), wp.z, 0.90f, 1.15f, 0.90f),
                            type = PropType.NOCLIP_RELIC,
                            label = "Reliquia No-Clip",
                            isSolid = false,
                            isDismantlable = false,
                            isNoClipRelic = true,
                            persistentPropId = nid
                        )
                    )
                }
            }
            if (decoKind == DecoPropKind.BEACON) {
                chunk.lamps.add(
                    LampNode(
                        x = wp.x, y = 1.25f, z = wp.z,
                        r = 1.0f, g = 0.65f, b = 0.16f,
                        radius = 7.0f, intensity = 1.0f,
                        phase = 0f, speed = 1.5f,
                        isBeacon = true, flareScale = 0.75f
                    )
                )
            }
        }

        // Starter refuge CRT Desk + starter supplies in spawn chunk (0,0) for immediate immersion
        if (isSpawnChunk) {
            val crtX = spawnWorld.x - 1.85f
            val crtZ = spawnWorld.z - 1.35f
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = AABB.fromCenter(crtX, 0f, crtZ, 1.32f, 1.22f, 0.72f),
                    type = PropType.CRT_DESK,
                    label = "Escritorio CRT",
                    isSolid = true,
                    isDismantlable = false,
                    alongX = true,
                    isCrtDesk = true
                )
            )
            // Warm monitor glow lamp
            chunk.lamps.add(
                LampNode(
                    x = crtX, y = 1.05f, z = crtZ + 0.15f,
                    r = 0.56f, g = 0.98f, b = 0.76f,
                    radius = 5.5f, intensity = 0.72f,
                    phase = 0f, speed = 0.8f,
                    isStableRefuge = true, flareScale = 0.36f
                )
            )
            val tapePid = "p_0_vhs_spawn"
            if (mapManager?.isPropDismantled(LevelType.LEVEL_0, tapePid) != true) {
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(crtX + 0.82f, 0f, crtZ + 0.45f, 0.34f, 0.22f, 0.26f),
                        type = PropType.VHS_TAPE_PICKUP,
                        label = "Cinta VHS #1",
                        isSolid = false,
                        isDismantlable = false,
                        pickupItem = com.backrooms.vhs.game.ItemType.VHS_TAPE,
                        vhsTapeId = 0,
                        persistentPropId = tapePid
                    )
                )
            }
            val canPid = "p_0_can_spawn"
            if (mapManager?.isPropDismantled(LevelType.LEVEL_0, canPid) != true) {
                chunk.props.add(
                    WorldProp(
                        id = propIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = AABB.fromCenter(spawnWorld.x + 1.4f, 0f, spawnWorld.z + 1.2f, 0.24f, 0.30f, 0.24f),
                        type = PropType.CAN_PICKUP,
                        label = "Lata vacía",
                        isSolid = false,
                        isDismantlable = false,
                        pickupItem = com.backrooms.vhs.game.ItemType.EMPTY_CAN,
                        persistentPropId = canPid
                    )
                )
            }
        } else if (zone == Level0Zone.ABANDONED) {
            val wp = getWorldVertex(gx0 + 8.0, gy0 + 8.0)
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = AABB.fromCenter(wp.x, 0f, wp.z, 1.32f, 1.22f, 0.72f),
                    type = PropType.CRT_DESK,
                    label = "Escritorio CRT",
                    isSolid = true,
                    isDismantlable = false,
                    alongX = true,
                    isCrtDesk = true
                )
            )
        }

        // Collectible VHS tapes in ABANDONED or ANOMALY chunks
        if ((zone == Level0Zone.ABANDONED || zone == Level0Zone.ANOMALY) && rng() < 0.72) {
            val tapePid = "p_0_vhs_${gx0}_${gy0}"
            if (mapManager?.isPropDismantled(LevelType.LEVEL_0, tapePid) != true) {
                val wp = getWorldVertex(gx0 + 3.0 + rng() * (C - 6.0), gy0 + 3.0 + rng() * (C - 6.0))
                val tapeBox = AABB.fromCenter(wp.x, 0f, wp.z, 0.34f, 0.22f, 0.26f)
                if (canPlaceGameplayProp(chunk, tapeBox)) {
                    val tapeIdx = kotlin.math.abs((chunkX * 31 + chunkZ * 17)) % com.backrooms.vhs.game.VhsLore.tapes.size
                    chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = tapeBox,
                            type = PropType.VHS_TAPE_PICKUP,
                            label = "Cinta VHS #${tapeIdx + 1}",
                            isSolid = false,
                            isDismantlable = false,
                            pickupItem = com.backrooms.vhs.game.ItemType.VHS_TAPE,
                            vhsTapeId = tapeIdx,
                            persistentPropId = tapePid
                        )
                    )
                }
            }
        }

        // Scatter pickable empty cans for stealth distraction
        if (rng() < 0.65) {
            val canPid = "p_0_can_${gx0}_${gy0}"
            if (mapManager?.isPropDismantled(LevelType.LEVEL_0, canPid) != true) {
                val wp = getWorldVertex(gx0 + 2.0 + rng() * (C - 4.0), gy0 + 2.0 + rng() * (C - 4.0))
                val canBox = AABB.fromCenter(wp.x, 0f, wp.z, 0.24f, 0.30f, 0.24f)
                if (canPlaceGameplayProp(chunk, canBox)) {
                    chunk.props.add(
                        WorldProp(
                            id = propIdGen.getAndIncrement(),
                            chunkKey = chunk.key,
                            aabb = canBox,
                            type = PropType.CAN_PICKUP,
                            label = "Lata vacía",
                            isSolid = false,
                            isDismantlable = false,
                            pickupItem = com.backrooms.vhs.game.ItemType.EMPTY_CAN,
                            persistentPropId = canPid
                        )
                    )
                }
            }
        }

        // Guarantee at least 1 starter crate in the safe spawn chunk (0,0) for immediate looting
        if (isSpawnChunk && chunk.props.none { it.isContainer }) {
            val sx = spawnWorld.x + 1.8f
            val sz = spawnWorld.z - 1.6f
            val cid = "c_0_spawn_starter_0"
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = AABB.fromCenter(sx, 0f, sz, 0.70f, 0.56f, 0.58f),
                    type = PropType.CARDBOARD_BOX,
                    label = "Caja de Suministros",
                    isSolid = true,
                    isDismantlable = false,
                    alongX = true,
                    isContainer = true,
                    containerId = cid,
                    isOpened = mapManager?.isContainerOpened(LevelType.LEVEL_0, cid) == true,
                    isLooted = mapManager?.isContainerLooted(LevelType.LEVEL_0, cid) == true
                )
            )
            cells[8][7].hasSupplyContainer = true
        }

        // Instanced/batched liminal debris (papers, trash bags, crushed cardboard, fallen ceiling tiles, cans, damp stains)
        populateDebris(chunk, gx0, gy0, zone, rng)

        chunk.rebuildColliders()
        chunk.dirtyMesh = true
        return chunk
    }

    private fun isClearForDebris(chunk: Chunk, wx: Float, wz: Float, pad: Float): Boolean {
        for (wc in chunk.wallColliders) {
            if (wx >= wc.minX - pad && wx <= wc.maxX + pad && wz >= wc.minZ - pad && wz <= wc.maxZ + pad) {
                return false
            }
        }
        for (pr in chunk.props) {
            if (pr.isSolid && wx >= pr.aabb.minX - pad && wx <= pr.aabb.maxX + pad && wz >= pr.aabb.minZ - pad && wz <= pr.aabb.maxZ + pad) {
                return false
            }
        }
        return true
    }

    private fun populateDebris(chunk: Chunk, gx0: Int, gy0: Int, zone: Level0Zone, rng: () -> Double) {
        val papers = 10 + (rng() * 14).toInt()
        for (i in 0 until papers) {
            val v = getWorldVertex(gx0 + 0.6 + rng() * (C - 1.2), gy0 + 0.6 + rng() * (C - 1.2))
            if (!isClearForDebris(chunk, v.x, v.z, 0.25f)) continue
            chunk.debrisItems.add(DebrisItem(DebrisKind.PAPER, v.x, 0.015f, v.z, (rng() * PI).toFloat(), 0f, 0f, (0.34 + rng() * 0.22).toFloat(), 0.015f, (0.42 + rng() * 0.22).toFloat()))
        }
        val bags = if (zone == Level0Zone.ABANDONED) 6 else 2 + (rng() * 4).toInt()
        for (i in 0 until bags) {
            val v = getWorldVertex(gx0 + 1.0 + rng() * (C - 2.0), gy0 + 1.0 + rng() * (C - 2.0))
            if (!isClearForDebris(chunk, v.x, v.z, 0.40f)) continue
            val sc = (0.75 + rng() * 0.55).toFloat()
            chunk.debrisItems.add(DebrisItem(DebrisKind.TRASH_BAG, v.x, 0.16f * sc, v.z, (rng() * PI).toFloat(), (rng() * 0.28).toFloat(), (rng() * 0.28).toFloat(), 0.52f * sc, 0.36f * sc, 0.46f * sc))
        }
        val boxes = 2 + (rng() * 5).toInt()
        for (i in 0 until boxes) {
            val v = getWorldVertex(gx0 + 1.0 + rng() * (C - 2.0), gy0 + 1.0 + rng() * (C - 2.0))
            if (!isClearForDebris(chunk, v.x, v.z, 0.40f)) continue
            val flat = rng() < 0.45
            chunk.debrisItems.add(DebrisItem(DebrisKind.CARDBOARD_FLAT, v.x, if (flat) 0.04f else 0.20f, v.z, (rng() * PI).toFloat(), 0f, if (flat) 0.05f else 0f, (0.52 + rng() * 0.26).toFloat(), if (flat) 0.07f else 0.40f, (0.48 + rng() * 0.26).toFloat()))
        }
        if (rng() < 0.75) {
            val tiles = 2 + (rng() * 4).toInt()
            for (i in 0 until tiles) {
                val v = getWorldVertex(gx0 + 1.0 + rng() * (C - 2.0), gy0 + 1.0 + rng() * (C - 2.0))
                if (!isClearForDebris(chunk, v.x, v.z, 0.45f)) continue
                chunk.debrisItems.add(DebrisItem(DebrisKind.CEILING_TILE, v.x, 0.03f, v.z, (rng() * PI).toFloat(), ((rng() - 0.5) * 0.16).toFloat(), ((rng() - 0.5) * 0.16).toFloat(), (0.62 + rng() * 0.35).toFloat(), 0.05f, (0.52 + rng() * 0.35).toFloat()))
            }
        }
        val cans = 3 + (rng() * 6).toInt()
        for (i in 0 until cans) {
            val v = getWorldVertex(gx0 + 1.0 + rng() * (C - 2.0), gy0 + 1.0 + rng() * (C - 2.0))
            if (!isClearForDebris(chunk, v.x, v.z, 0.20f)) continue
            chunk.debrisItems.add(DebrisItem(DebrisKind.CAN, v.x, 0.045f, v.z, (rng() * PI).toFloat(), (PI * 0.5).toFloat(), (rng() * PI).toFloat(), 0.10f, 0.18f, 0.10f))
        }
        val stains = 2 + (rng() * 3).toInt()
        for (i in 0 until stains) {
            val v = getWorldVertex(gx0 + 1.5 + rng() * (C - 3.0), gy0 + 1.5 + rng() * (C - 3.0))
            if (!isClearForDebris(chunk, v.x, v.z, 0.45f)) continue
            val sc = (1.1 + rng() * 1.4).toFloat()
            chunk.debrisItems.add(DebrisItem(DebrisKind.STAIN, v.x, 0.012f, v.z, (rng() * PI).toFloat(), 0f, 0f, sc, 0.01f, sc))
        }
    }

    /**
     * Emits a single AABB for straight axis-aligned walls and stepped micro-AABBs only when
     * warped or diagonal, cutting collider count significantly in unwarped zones.
     */
    private fun addWarpedSegmentColliders(
        out: MutableList<AABB>,
        ax: Float, az: Float,
        bx: Float, bz: Float,
        height: Float,
        halfThick: Float
    ) {
        val dx = kotlin.math.abs(bx - ax)
        val dz = kotlin.math.abs(bz - az)
        val len = hypot(dx, dz)
        if (len < 0.04f) return
        if (dx < 0.02f || dz < 0.02f) {
            out.add(
                AABB(
                    minOf(ax, bx) - halfThick,
                    0f,
                    minOf(az, bz) - halfThick,
                    maxOf(ax, bx) + halfThick,
                    height,
                    maxOf(az, bz) + halfThick
                )
            )
            return
        }
        val steps = ceil(len / 0.38f).toInt().coerceAtLeast(1)
        val stepLen = len / steps
        val r = (stepLen * 0.48f).coerceAtLeast(halfThick).coerceAtMost(0.24f)
        for (i in 0 until steps) {
            val t = (i + 0.5f) / steps
            val px = ax + (bx - ax) * t
            val pz = az + (bz - az) * t
            out.add(AABB(px - r, 0f, pz - r, px + r, height, pz + r))
        }
    }

    private fun canPlaceGameplayProp(chunk: Chunk, box: AABB): Boolean {
        val expanded = box.expandedXZ(0.08f)
        if (chunk.wallColliders.any { it.intersectsXZ(expanded) }) return false
        if (chunk.props.any { it.aabb.intersectsXZ(expanded) }) return false
        return true
    }

    private fun intToWallType(t: Int): WallType = when (t) {
        1 -> WallType.SOLID
        2 -> WallType.DOORWAY
        else -> WallType.OPEN
    }

    private fun stringToDecoKind(kind: String): DecoPropKind? = when (kind) {
        "sofa" -> DecoPropKind.SOFA
        "armchair" -> DecoPropKind.ARMCHAIR
        "fridge" -> DecoPropKind.FRIDGE
        "coffeeTable" -> DecoPropKind.COFFEE_TABLE
        "waterCooler" -> DecoPropKind.WATER_COOLER
        "cot" -> DecoPropKind.COT
        "cabinet" -> DecoPropKind.CABINET
        "rack" -> DecoPropKind.RACK
        "locker" -> DecoPropKind.LOCKER
        "desk" -> DecoPropKind.DESK
        "chair" -> DecoPropKind.CHAIR
        "crate" -> DecoPropKind.CRATE
        "barrel" -> DecoPropKind.BARREL
        "extinguisher" -> DecoPropKind.EXTINGUISHER
        "barricade" -> DecoPropKind.BARRICADE
        "beacon" -> DecoPropKind.BEACON
        "anomaly" -> DecoPropKind.ANOMALY
        else -> null
    }

    companion object {
        const val C = Chunk.CHUNK_SIZE // 16
        const val CS = Chunk.CELL_SIZE // 2.5m
        const val WALL_H = 3.05f
        const val DOOR_W = DoorInstance.DOOR_WIDTH // 1.15m human-scale door inside 2.5m cell
        const val DOOR_H = DoorInstance.DOOR_HEIGHT // 2.16m
        const val MAX_WARP = 0.30
        const val DEFAULT_MIN_EXIT_DIST = 100
    }
}
