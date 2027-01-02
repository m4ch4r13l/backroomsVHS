package com.backrooms.vhs.world

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.map.ExplorationMapManager
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Room-first deterministic procedural generator for 16x16 (40m x 40m) chunks.
 * Generates large open rooms (4x4 to 6x6 cells) linked by long straight 2-cell corridors
 * with continuous walls, interactive hinged doors, and supply rooms with loot containers.
 */
class WorldGenerator(
    private val seed: Long,
    minExitDist: Int = Level0WorldGenerator.DEFAULT_MIN_EXIT_DIST
) {
    private val propIdGen = AtomicLong(1L)
    val level0Gen = Level0WorldGenerator(seed, minExitDist)
    val level1Gen = Level1WorldGenerator(seed, minExitDist)

    private data class RoomRect(
        val x0: Int,
        val z0: Int,
        val x1: Int,
        val z1: Int,
        val type: RoomType,
        val zone: ZoneType,
        val ceilingHeight: Float,
        val isLit: Boolean
    ) {
        val width: Int get() = x1 - x0 + 1
        val depth: Int get() = z1 - z0 + 1
        val centerX: Int get() = (x0 + x1) / 2
        val centerZ: Int get() = (z0 + z1) / 2
    }

    fun generateChunk(
        chunkX: Int,
        chunkZ: Int,
        level: LevelType,
        mapManager: ExplorationMapManager? = null,
        floor: Int = 0,
        isPortalPreview: Boolean = false,
        powerState: Level1PowerState = Level1PowerState.LIGHT_ON
    ): Chunk {
        if (level == LevelType.LEVEL_0) {
            return level0Gen.generateChunk(chunkX, chunkZ, mapManager)
        }
        if (level == LevelType.LEVEL_1) {
            return level1Gen.generateChunk(chunkX, chunkZ, floor, isPortalPreview, powerState, mapManager)
        }
        val size = Chunk.CHUNK_SIZE
        val cells = Array(size) { lx ->
            Array(size) { lz ->
                ArchitectureCell(
                    localX = lx,
                    localZ = lz,
                    north = WallType.OPEN,
                    south = WallType.OPEN,
                    east = WallType.OPEN,
                    west = WallType.OPEN,
                    ceilingHeight = corridorHeight(level),
                    roomType = RoomType.SOLID_VOID,
                    zoneType = ZoneType.LIMINAL
                )
            }
        }
        val chunk = Chunk(chunkX, chunkZ, level, cells)

        val isSpawnChunk = (chunkX == 0 && chunkZ == 0)
        val isTransitionChunk = isSpecialTransitionChunk(chunkX, chunkZ, level)
        val chunkRoll = hashFloat(chunkX, chunkZ, level.id, 777)

        val rooms = ArrayList<RoomRect>(5)

        // Carve main long straight cross-corridor spine (lx in 7..8 full length, lz in 7..8 full length)
        val spineType = if (level == LevelType.LEVEL_2) RoomType.PIPE_TUNNEL else RoomType.CORRIDOR
        val cHeight = corridorHeight(level)
        for (lx in 0 until size) {
            for (lz in 7..8) {
                carveFloorCell(cells[lx][lz], spineType, ZoneType.LIMINAL, cHeight)
            }
        }
        for (lz in 0 until size) {
            for (lx in 7..8) {
                carveFloorCell(cells[lx][lz], spineType, ZoneType.LIMINAL, cHeight)
            }
        }

        // Plan quadrant open rooms (4x4 to 6x6 cells) around the central spine
        if (isSpawnChunk) {
            // Spacious central safe refuge spanning across the spine intersection
            val spawnH = when (level) {
                LevelType.LEVEL_0 -> 3.55f
                LevelType.LEVEL_1 -> 4.30f
                LevelType.LEVEL_2 -> 2.60f
            }
            val spawnRoom = RoomRect(5, 5, 10, 10, RoomType.OUTPOST, ZoneType.SAFE, spawnH, isLit = true)
            rooms.add(spawnRoom)
            // Side closed office with loot & hinged door (NW quadrant)
            rooms.add(RoomRect(1, 1, 5, 5, RoomType.OFFICE_HALL, ZoneType.LIMINAL, roomHeight(level, RoomType.OFFICE_HALL, 0.3f), isLit = true))
            // Side supply room with lockers, cardboard boxes & toolbox (NE quadrant)
            rooms.add(RoomRect(10, 1, 14, 5, RoomType.SUPPLY_ROOM, ZoneType.LIMINAL, roomHeight(level, RoomType.SUPPLY_ROOM, 0.6f), isLit = true))
            // Dark vault storage (SW quadrant)
            rooms.add(RoomRect(1, 10, 5, 14, RoomType.DARK_VAULT, ZoneType.LIMINAL, roomHeight(level, RoomType.DARK_VAULT, 0.4f), isLit = false))
            // Quiet office hall (SE quadrant)
            rooms.add(RoomRect(10, 10, 14, 14, RoomType.OFFICE_HALL, ZoneType.SAFE, roomHeight(level, RoomType.OFFICE_HALL, 0.7f), isLit = true))
        } else if (isTransitionChunk) {
            // Transition chamber sits near the north end of the central corridor
            val tHeight = if (level == LevelType.LEVEL_1) 3.60f else 2.65f
            rooms.add(RoomRect(5, 2, 10, 6, RoomType.TRANSITION_ROOM, ZoneType.ANOMALY, tHeight, isLit = false))
            // Flanking supply rooms
            rooms.add(RoomRect(1, 10, 5, 14, RoomType.SUPPLY_ROOM, ZoneType.LIMINAL, roomHeight(level, RoomType.SUPPLY_ROOM, 0.2f), isLit = true))
            rooms.add(RoomRect(10, 10, 14, 14, RoomType.OFFICE_HALL, ZoneType.LIMINAL, roomHeight(level, RoomType.OFFICE_HALL, 0.5f), isLit = true))
        } else {
            // Procedural 4 quadrant rooms with varied open sizes (4x4 to 6x6)
            val quads = listOf(
                Pair(1, 1),  // NW
                Pair(10, 1), // NE
                Pair(1, 10), // SW
                Pair(10, 10) // SE
            )
            quads.forEachIndexed { idx, (qx, qz) ->
                val activeRoll = hashFloat(chunkX * 3 + idx, chunkZ * 3 + qx, level.id, 19)
                // Always carve at least 3 rooms per chunk; occasionally leave a narrow corridor alcove
                if (activeRoll < 0.14f && idx != 0) return@forEachIndexed

                val w = 4 + (hashLong(chunkX + idx, chunkZ, level.id, 29 + idx) and 1L).toInt() // 4..5 (or 6 if fits)
                val d = 4 + (hashLong(chunkX, chunkZ + idx, level.id, 41 + idx) and 1L).toInt()
                val rw = if (activeRoll > 0.72f) 6 else w
                val rd = if (activeRoll > 0.80f) 6 else d
                val x0 = if (qx == 1) (6 - rw).coerceAtLeast(1) else 9
                val z0 = if (qz == 1) (6 - rd).coerceAtLeast(1) else 9
                val x1 = (x0 + rw - 1).coerceAtMost(14)
                val z1 = (z0 + rd - 1).coerceAtMost(14)
                // Don't overlap the 7..8 cross-corridor spine
                val clampedX0 = if (qx >= 9) x0.coerceAtLeast(9) else x0
                val clampedX1 = if (qx < 9) x1.coerceAtMost(6) else x1
                val clampedZ0 = if (qz >= 9) z0.coerceAtLeast(9) else z0
                val clampedZ1 = if (qz < 9) z1.coerceAtMost(6) else z1

                val tRoll = hashFloat(chunkX, chunkZ, level.id, 311 + idx * 17)
                val (rType, zType, isLit) = when {
                    chunkRoll > 0.86f && idx == 0 -> Triple(RoomType.OUTPOST, ZoneType.SAFE, true)
                    chunkRoll < 0.16f && idx == 1 -> Triple(RoomType.ANOMALY_CHAMBER, ZoneType.ANOMALY, false)
                    level == LevelType.LEVEL_2 && tRoll < 0.45f -> Triple(RoomType.SUPPLY_ROOM, ZoneType.LIMINAL, tRoll > 0.22f)
                    level == LevelType.LEVEL_1 && tRoll < 0.40f -> Triple(RoomType.STORAGE, ZoneType.LIMINAL, tRoll > 0.18f)
                    tRoll < 0.28f -> Triple(RoomType.SUPPLY_ROOM, ZoneType.LIMINAL, true)
                    tRoll < 0.56f -> Triple(RoomType.OFFICE_HALL, ZoneType.SAFE, true)
                    tRoll < 0.80f -> Triple(RoomType.DARK_VAULT, ZoneType.LIMINAL, false)
                    else -> Triple(RoomType.MAINTENANCE, ZoneType.LIMINAL, false)
                }
                rooms.add(
                    RoomRect(
                        clampedX0, clampedZ0, clampedX1, clampedZ1,
                        rType, zType,
                        roomHeight(level, rType, hashFloat(chunkX + idx, chunkZ - idx, level.id, 83)),
                        isLit = isLit
                    )
                )
            }
        }

        // Paint room interiors into grid (open space, uniform ceiling height per room!)
        for (room in rooms) {
            for (lx in room.x0..room.x1) {
                for (lz in room.z0..room.z1) {
                    carveFloorCell(cells[lx][lz], room.type, room.zone, room.ceilingHeight)
                    if (!room.isLit) {
                        cells[lx][lz].isDarkZone = true
                    }
                }
            }
        }

        // Mark unlit corridors (balanced: main rooms softly lit, corridors predominantly dark!)
        for (lx in 0 until size) {
            for (lz in 0 until size) {
                val cell = cells[lx][lz]
                if (cell.roomType == RoomType.CORRIDOR || cell.roomType == RoomType.PIPE_TUNNEL) {
                    // Only keep rare faint corridor lights near intersections or spawn threshold
                    cell.isDarkZone = !(isSpawnChunk && lx in 7..8 && lz in 5..10)
                }
            }
        }

        // Derive walls cleanly from room/corridor boundaries — continuous walls, zero 1x1 clutter!
        for (lx in 0 until size) {
            for (lz in 0 until size) {
                val cell = cells[lx][lz]
                if (cell.roomType == RoomType.SOLID_VOID) continue

                // North edge
                if (lz > 0) {
                    val nb = cells[lx][lz - 1]
                    val wall = edgeBetween(cell, nb)
                    cell.north = wall
                    nb.south = wall
                } else {
                    cell.north = if (lx in 7..8) WallType.OPEN else WallType.SOLID
                }
                // South edge
                if (lz < size - 1) {
                    val nb = cells[lx][lz + 1]
                    val wall = edgeBetween(cell, nb)
                    cell.south = wall
                    nb.north = wall
                } else {
                    cell.south = if (lx in 7..8) WallType.OPEN else WallType.SOLID
                }
                // West edge
                if (lx > 0) {
                    val nb = cells[lx - 1][lz]
                    val wall = edgeBetween(cell, nb)
                    cell.west = wall
                    nb.east = wall
                } else {
                    cell.west = if (lz in 7..8) WallType.OPEN else WallType.SOLID
                }
                // East edge
                if (lx < size - 1) {
                    val nb = cells[lx + 1][lz]
                    val wall = edgeBetween(cell, nb)
                    cell.east = wall
                    nb.west = wall
                } else {
                    cell.east = if (lz in 7..8) WallType.OPEN else WallType.SOLID
                }
            }
        }

        // Connect every room to the spine with 1 or 2 deliberate doorways (and windows ONLY in Level 1/2!)
        for ((rIdx, room) in rooms.withIndex()) {
            if (room.type == RoomType.OUTPOST && isSpawnChunk) {
                // Spawn refuge opens wide north/south/east/west into the spine corridors
                setSharedEdge(cells, 7, 5, 7, 4, WallType.OPEN)
                setSharedEdge(cells, 8, 5, 8, 4, WallType.OPEN)
                setSharedEdge(cells, 7, 10, 7, 11, WallType.OPEN)
                setSharedEdge(cells, 8, 10, 8, 11, WallType.OPEN)
                setSharedEdge(cells, 5, 7, 4, 7, WallType.DOORWAY)
                setSharedEdge(cells, 5, 8, 4, 8, WallType.OPEN)
                setSharedEdge(cells, 10, 7, 11, 7, WallType.DOORWAY)
                setSharedEdge(cells, 10, 8, 11, 8, WallType.OPEN)
                continue
            }

            if (room.type == RoomType.TRANSITION_ROOM) {
                // Double entrance from southern spine into transition room
                setSharedEdge(cells, 7, 6, 7, 7, WallType.OPEN)
                setSharedEdge(cells, 8, 6, 8, 7, WallType.OPEN)
                continue
            }

            // Connect room to horizontal spine (lz = 7..8)
            val dx = room.centerX.coerceIn(room.x0, room.x1)
            if (room.z1 <= 6) {
                setSharedEdge(cells, dx, room.z1, dx, 7, WallType.DOORWAY)
                // Optional secondary grated window ONLY for Level 1/2 (NEVER Level 0!)
                if (level != LevelType.LEVEL_0 && dx + 1 <= room.x1 && hashFloat(chunkX, chunkZ, level.id, 501 + rIdx) < 0.55f) {
                    setSharedEdge(cells, dx + 1, room.z1, dx + 1, 7, WallType.WINDOW_GRATE)
                }
            } else if (room.z0 >= 9) {
                setSharedEdge(cells, dx, room.z0, dx, 8, WallType.DOORWAY)
                if (level != LevelType.LEVEL_0 && dx + 1 <= room.x1 && hashFloat(chunkX, chunkZ, level.id, 509 + rIdx) < 0.55f) {
                    setSharedEdge(cells, dx + 1, room.z0, dx + 1, 8, WallType.WINDOW_GRATE)
                }
            }

            // Connect room to vertical spine (lx = 7..8) for loop flow on larger rooms
            val dz = room.centerZ.coerceIn(room.z0, room.z1)
            val wantSideDoor = room.type == RoomType.OFFICE_HALL || room.type == RoomType.STORAGE ||
                hashFloat(chunkX + rIdx, chunkZ, level.id, 521) < 0.55f
            if (wantSideDoor) {
                if (room.x1 <= 6) {
                    setSharedEdge(cells, room.x1, dz, 7, dz, WallType.DOORWAY)
                } else if (room.x0 >= 9) {
                    setSharedEdge(cells, room.x0, dz, 8, dz, WallType.DOORWAY)
                }
            }
        }

        // Fill exterior corner voids with occasional dead-end supply alcoves? No, keep solid walls clean
        // around rooms so corridors feel unmistakably straight and liminal!
        if (isTransitionChunk) {
            placeTransitionPortal(chunk, cells, level)
        }

        // Step 3: Architecture details (spaced columns, beams, pipes, balanced pale fluorescent lights)
        populateRoomLightingAndDetails(chunk, cells, rooms, isSpawnChunk, isTransitionChunk)

        // Step 4: Wall colliders + Interactive Hinged Doors (persisted states per seed!)
        rebuildWallColliders(chunk)
        populateInteractiveDoors(chunk, cells, mapManager)

        // Step 5: Props & interactive lootable supply containers inside closed rooms & corridor ends
        populatePropsAndContainers(chunk, cells, rooms, isSpawnChunk, isTransitionChunk, mapManager)

        chunk.rebuildColliders()
        chunk.dirtyMesh = true
        return chunk
    }

    private fun corridorHeight(level: LevelType): Float = when (level) {
        LevelType.LEVEL_0 -> 2.60f
        LevelType.LEVEL_1 -> 3.20f
        LevelType.LEVEL_2 -> 2.38f
    }

    private fun roomHeight(level: LevelType, type: RoomType, r: Float): Float = when (type) {
        RoomType.MAINTENANCE -> if (level == LevelType.LEVEL_1) 2.95f else 2.35f
        RoomType.SUPPLY_ROOM -> if (level == LevelType.LEVEL_1) 3.70f else 2.85f
        RoomType.STORAGE -> 4.15f + r * 0.35f
        RoomType.OUTPOST -> if (level == LevelType.LEVEL_1) 4.10f else 3.45f
        RoomType.ANOMALY_CHAMBER -> if (level == LevelType.LEVEL_2) 2.35f else 2.90f
        RoomType.DARK_VAULT -> if (level == LevelType.LEVEL_1) 4.00f else 3.20f
        else -> when (level) {
            LevelType.LEVEL_0 -> 3.45f + r * 0.30f
            LevelType.LEVEL_1 -> 4.10f + r * 0.35f
            LevelType.LEVEL_2 -> 2.55f + r * 0.25f
        }
    }

    private fun carveFloorCell(cell: ArchitectureCell, type: RoomType, zone: ZoneType, ceilH: Float) {
        cell.roomType = type
        cell.zoneType = zone
        cell.ceilingHeight = ceilH
        cell.isDarkZone = false
    }

    private fun edgeBetween(a: ArchitectureCell, b: ArchitectureCell): WallType {
        if (a.roomType == RoomType.SOLID_VOID || b.roomType == RoomType.SOLID_VOID) return WallType.SOLID
        // Same room or corridor spine: keep completely open (zero 1x1 clutter!)
        if (a.roomType == b.roomType && abs(a.ceilingHeight - b.ceilingHeight) < 0.05f) return WallType.OPEN
        // Border between a room and a corridor (or different room): solid continuous wall by default
        return WallType.SOLID
    }

    private fun setSharedEdge(
        cells: Array<Array<ArchitectureCell>>,
        ax: Int, az: Int, bx: Int, bz: Int,
        wall: WallType
    ) {
        val size = Chunk.CHUNK_SIZE
        if (ax !in 0 until size || az !in 0 until size || bx !in 0 until size || bz !in 0 until size) return
        val a = cells[ax][az]
        val b = cells[bx][bz]
        when {
            bx == ax && bz == az - 1 -> { a.north = wall; b.south = wall }
            bx == ax && bz == az + 1 -> { a.south = wall; b.north = wall }
            bx == ax - 1 && bz == az -> { a.west = wall; b.east = wall }
            bx == ax + 1 && bz == az -> { a.east = wall; b.west = wall }
        }
        if (wall == WallType.DOORWAY) {
            a.hasDoorFrame = true
            b.hasDoorFrame = true
        }
    }

    private fun isSpecialTransitionChunk(cx: Int, cz: Int, level: LevelType): Boolean {
        if (level == LevelType.LEVEL_2) return false
        if (cx == 0 && cz == -1) return true
        if (cx == 0 && cz == 0) return false
        val h = hashLong(cx, cz, level.id, 991)
        return (h and 0x7FFFFFFFL) % 9L == 0L
    }

    private fun placeTransitionPortal(
        chunk: Chunk,
        cells: Array<Array<ArchitectureCell>>,
        level: LevelType
    ) {
        val portalWall = if (level == LevelType.LEVEL_0) WallType.GLITCH_PORTAL else WallType.ARMORED_EXIT
        val targetLevel = level.nextLevel() ?: return

        // Put anomaly wall / armored exit at the north wall of the transition chamber (lx = 7, lz = 2)
        cells[7][2].north = portalWall
        cells[7][1].south = portalWall

        val portalWorldX = chunk.worldOriginX + (7 + 0.5f) * Chunk.CELL_SIZE
        val portalWorldZ = chunk.worldOriginZ + 2 * Chunk.CELL_SIZE + 0.16f
        val propType = if (level == LevelType.LEVEL_0) PropType.GLITCH_WALL else PropType.ARMORED_DOOR
        val label = if (level == LevelType.LEVEL_0) "GRIETAS ANÓMALAS (→ NIVEL 1)" else "PUERTA BLINDADA (→ NIVEL 2)"

        chunk.props.add(
            WorldProp(
                id = propIdGen.getAndIncrement(),
                chunkKey = chunk.key,
                aabb = AABB.fromCenter(portalWorldX, 0f, portalWorldZ, 1.85f, 2.35f, 0.55f),
                type = propType,
                label = label,
                isSolid = false,
                isDismantlable = false,
                isTransition = true,
                targetLevel = targetLevel,
                alongX = true
            )
        )
        // Subtle dim deep-red (Level 0 anomaly) or amber (Level 1 exit) light below ceiling
        chunk.lamps.add(
            LampNode(
                x = portalWorldX,
                y = 1.65f,
                z = portalWorldZ + 0.55f,
                r = if (level == LevelType.LEVEL_0) 0.90f else 0.96f,
                g = if (level == LevelType.LEVEL_0) 0.18f else 0.62f,
                b = if (level == LevelType.LEVEL_0) 0.16f else 0.28f,
                radius = 9.0f,
                intensity = 1.05f,
                phase = 0f,
                speed = 2.6f,
                isRedAnomaly = true,
                flareScale = 0.85f
            )
        )
    }

    private fun populateRoomLightingAndDetails(
        chunk: Chunk,
        cells: Array<Array<ArchitectureCell>>,
        rooms: List<RoomRect>,
        isSpawnChunk: Boolean,
        isTransitionChunk: Boolean
    ) {
        val level = chunk.level

        // Room interior lighting & spaced structural columns (every 2-3 cells!)
        for (room in rooms) {
            // Spaced structural columns on wide open rooms (width >= 5 && depth >= 5)
            if (room.width >= 5 && room.depth >= 5 && level != LevelType.LEVEL_2) {
                val colXs = listOf(room.x0 + 1, room.x1 - 1)
                val colZs = listOf(room.z0 + 1, room.z1 - 1)
                for (cx in colXs) {
                    for (cz in colZs) {
                        if (isSpawnChunk && cx in 7..8 && cz in 7..8) continue
                        val cell = cells[cx][cz]
                        cell.hasColumn = true
                        cell.columnHalfSize = if (level == LevelType.LEVEL_1) 0.26f else 0.19f
                    }
                }
            }

            // Beams across tall rooms
            if (room.ceilingHeight >= 3.35f) {
                for (lx in room.x0..room.x1) {
                    if ((lx - room.x0) % 2 == 0) {
                        for (lz in room.z0..room.z1) cells[lx][lz].hasBeamX = true
                    }
                }
                if (level == LevelType.LEVEL_1) {
                    for (lz in room.z0..room.z1) {
                        if ((lz - room.z0) % 3 == 0) {
                            for (lx in room.x0..room.x1) cells[lx][lz].hasBeamZ = true
                        }
                    }
                }
            }

            // Balanced ceiling lamps positioned y - 0.25m below the ceiling!
            when {
                room.type == RoomType.OUTPOST -> {
                    val lampCells = listOf(Pair(room.centerX, room.centerZ))
                    for ((lx, lz) in lampCells) {
                        val c = cells[lx][lz]
                        c.hasCeilingLamp = true
                        c.isStableLamp = true
                        c.isDarkZone = false
                        // Pale warm-white refuge lamp (#F5F2DC blended slightly with calm mint)
                        addCellLamp(chunk, c, lx, lz, 0.90f, 0.96f, 0.88f, 13.5f, 1.18f, 0f, false, true, 0.90f)
                    }
                }

                room.type == RoomType.ANOMALY_CHAMBER -> {
                    val c = cells[room.centerX][room.centerZ]
                    c.hasCeilingLamp = true
                    c.isRedAnomalyLamp = true
                    c.isDarkZone = false
                    c.lampFlickerPhase = hashFloat(chunk.chunkX, chunk.chunkZ, level.id, 197) * 6.283f
                    c.lampFlickerSpeed = 3.8f + hashFloat(chunk.chunkX, chunk.chunkZ, level.id, 223) * 4.5f
                    addCellLamp(chunk, c, room.centerX, room.centerZ, 0.95f, 0.16f, 0.14f, 10.5f, 1.15f, c.lampFlickerSpeed, true, false, 0.95f)
                }

                room.isLit -> {
                    // Place 1-2 pale fluorescent lamps evenly spaced inside main lit rooms
                    val lx0 = room.x0 + 1
                    val lz0 = room.z0 + 1
                    val positions = ArrayList<Pair<Int, Int>>(2)
                    positions.add(Pair(room.centerX, room.centerZ))
                    if (room.width >= 6 && room.depth >= 5) {
                        positions.clear()
                        positions.add(Pair(lx0, room.centerZ))
                        positions.add(Pair((room.x1 - 1).coerceAtLeast(lx0 + 1), room.centerZ))
                    }
                    for ((lx, lz) in positions) {
                        val c = cells[lx][lz]
                        c.hasCeilingLamp = true
                        c.isDarkZone = false
                        val gx = chunk.chunkX * Chunk.CHUNK_SIZE + lx
                        val gz = chunk.chunkZ * Chunk.CHUNK_SIZE + lz
                        val flicker = hashFloat(gx, gz, level.id, 211) < 0.22f
                        c.lampFlickerPhase = hashFloat(gx, gz, level.id, 197) * 6.283f
                        c.lampFlickerSpeed = if (flicker) 5.0f + hashFloat(gx, gz, level.id, 223) * 6.5f else 0f
                        addCellLamp(
                            chunk, c, lx, lz,
                            level.lampR, level.lampG, level.lampB,
                            level.lampRadius,
                            if (flicker) 0.95f else 1.10f,
                            c.lampFlickerSpeed,
                            flicker,
                            !flicker,
                            0.78f
                        )
                    }
                }
            }
        }

        // Pipes for Level 1 & Level 2 and sparse dim junction light in long dark corridors
        for (lx in 0 until Chunk.CHUNK_SIZE) {
            for (lz in 0 until Chunk.CHUNK_SIZE) {
                val cell = cells[lx][lz]
                if (cell.roomType == RoomType.SOLID_VOID) continue
                val gx = chunk.chunkX * Chunk.CHUNK_SIZE + lx
                val gz = chunk.chunkZ * Chunk.CHUNK_SIZE + lz
                val h = hashFloat(gx, gz, level.id, 131)

                if (level == LevelType.LEVEL_1) {
                    if (cell.north == WallType.SOLID && h < 0.45f) cell.hasPipesNorth = true
                    if (cell.west == WallType.SOLID && h > 0.50f) cell.hasPipesWest = true
                    if (cell.east == WallType.SOLID && h < 0.30f) cell.hasPipesEast = true
                    if (cell.ceilingHeight > 3.6f && lx % 4 == 1) cell.hasCeilingPipe = true
                } else if (level == LevelType.LEVEL_2) {
                    if (cell.north == WallType.SOLID) cell.hasPipesNorth = true
                    if (cell.south == WallType.SOLID) cell.hasPipesSouth = true
                    if (cell.west == WallType.SOLID) cell.hasPipesWest = true
                    if (cell.east == WallType.SOLID) cell.hasPipesEast = true
                    cell.hasCeilingPipe = (lx + lz) % 3 == 0
                }

                // Very sparse ceiling lamp at outer corridor ends (most corridor spans stay dark!)
                if (!isSpawnChunk && !isTransitionChunk && cell.roomType == RoomType.CORRIDOR && !cell.hasCeilingLamp) {
                    val atFarEnd = (lx == 7 && (lz == 1 || lz == 14)) || (lz == 7 && (lx == 1 || lx == 14))
                    if (atFarEnd && hashFloat(gx, gz, level.id, 617) > 0.58f) {
                        cell.hasCeilingLamp = true
                        cell.isDarkZone = false
                        addCellLamp(
                            chunk, cell, lx, lz,
                            level.lampR, level.lampG, level.lampB,
                            level.lampRadius * 0.85f, 0.92f, 0f, false, true, 0.68f
                        )
                    }
                }
            }
        }
    }

    private fun addCellLamp(
        chunk: Chunk,
        cell: ArchitectureCell,
        lx: Int,
        lz: Int,
        r: Float,
        g: Float,
        b: Float,
        radius: Float,
        intensity: Float,
        speed: Float,
        isRedAnomaly: Boolean,
        isStable: Boolean,
        flareScale: Float
    ) {
        val cx = chunk.worldOriginX + (lx + 0.5f) * Chunk.CELL_SIZE
        val cz = chunk.worldOriginZ + (lz + 0.5f) * Chunk.CELL_SIZE
        chunk.lamps.add(
            LampNode(
                x = cx,
                y = cell.ceilingHeight - 0.25f, // Placed 0.25m below ceiling to prevent ceiling blowout
                z = cz,
                r = r,
                g = g,
                b = b,
                radius = radius,
                intensity = intensity,
                phase = cell.lampFlickerPhase,
                speed = speed,
                isRedAnomaly = isRedAnomaly,
                isStableRefuge = isStable,
                flareScale = flareScale
            )
        )
    }

    private fun populateInteractiveDoors(
        chunk: Chunk,
        cells: Array<Array<ArchitectureCell>>,
        mapManager: ExplorationMapManager?
    ) {
        val ox = chunk.worldOriginX
        val oz = chunk.worldOriginZ
        val cs = Chunk.CELL_SIZE
        val isMetal = chunk.level != LevelType.LEVEL_0
        val doorWidth = DoorInstance.DOOR_WIDTH
        val offset = (cs - doorWidth) * 0.5f

        fun maybeAddDoor(lx: Int, lz: Int, horizontal: Boolean) {
            val gx = chunk.chunkX * Chunk.CHUNK_SIZE + lx
            val gz = chunk.chunkZ * Chunk.CHUNK_SIZE + lz
            val id = "d_${chunk.level.id}_${gx}_${gz}_${if (horizontal) "H" else "V"}"

            val savedOpen = mapManager?.getSavedDoorOpen(chunk.level, id)
            val roll = hashFloat(gx, gz, chunk.level.id, 733)
            val initialOpen: Boolean
            val initialAngle: Float
            if (savedOpen != null) {
                initialOpen = savedOpen
                initialAngle = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f
            } else {
                // Mix of closed (~60%) and ajar/open (~40%) doors
                if (roll < 0.60f) {
                    initialOpen = false
                    initialAngle = 0f
                } else {
                    initialOpen = true
                    initialAngle = if (roll < 0.85f) DoorInstance.AJAR_ANGLE_RAD else DoorInstance.OPEN_ANGLE_RAD
                }
            }
            val swingSign = if (hashFloat(gx, gz, chunk.level.id, 739) > 0.5f) 1f else -1f
            val hingeX = if (horizontal) ox + lx * cs + offset else ox + lx * cs
            val hingeZ = if (horizontal) oz + lz * cs else oz + lz * cs + offset

            chunk.doors.add(
                DoorInstance(
                    id = id,
                    chunkKey = chunk.key,
                    gx = gx,
                    gz = gz,
                    hingeX = hingeX,
                    hingeZ = hingeZ,
                    horizontal = horizontal,
                    isMetal = isMetal,
                    swingSign = swingSign,
                    isOpen = initialOpen,
                    openAngleRad = initialAngle,
                    targetAngleRad = initialAngle
                )
            )
        }

        for (lx in 0 until Chunk.CHUNK_SIZE) {
            for (lz in 0 until Chunk.CHUNK_SIZE) {
                val cell = cells[lx][lz]
                if (cell.north == WallType.DOORWAY) maybeAddDoor(lx, lz, true)
                if (cell.west == WallType.DOORWAY) maybeAddDoor(lx, lz, false)
            }
        }
    }

    private fun rebuildWallColliders(chunk: Chunk) {
        chunk.wallColliders.clear()
        val ox = chunk.worldOriginX
        val oz = chunk.worldOriginZ
        val cs = Chunk.CELL_SIZE
        val hw = Chunk.HALF_WALL
        val doorWidth = DoorInstance.DOOR_WIDTH
        for (lx in 0 until Chunk.CHUNK_SIZE) {
            for (lz in 0 until Chunk.CHUNK_SIZE) {
                val cell = chunk.cells[lx][lz]
                if (cell.roomType == RoomType.SOLID_VOID) continue
                val x0 = ox + lx * cs
                val z0 = oz + lz * cs
                val x1 = x0 + cs
                val z1 = z0 + cs
                val h = cell.ceilingHeight + 0.5f
                addEdgeColliders(chunk.wallColliders, cell.north, x0, z0, x1, z0, h, hw, doorWidth, true)
                addEdgeColliders(chunk.wallColliders, cell.west, x0, z0, x0, z1, h, hw, doorWidth, false)
                if (lz == Chunk.CHUNK_SIZE - 1) {
                    addEdgeColliders(chunk.wallColliders, cell.south, x0, z1, x1, z1, h, hw, doorWidth, true)
                }
                if (lx == Chunk.CHUNK_SIZE - 1) {
                    addEdgeColliders(chunk.wallColliders, cell.east, x1, z0, x1, z1, h, hw, doorWidth, false)
                }
                if (cell.hasColumn) {
                    val cx = x0 + cs * 0.5f
                    val cz = z0 + cs * 0.5f
                    val r = cell.columnHalfSize + 0.04f
                    chunk.wallColliders.add(AABB(cx - r, 0f, cz - r, cx + r, h, cz + r))
                }
            }
        }
    }

    private fun addEdgeColliders(
        out: MutableList<AABB>,
        type: WallType,
        x0: Float, z0: Float, x1: Float, z1: Float,
        h: Float, hw: Float, doorWidth: Float, horizontal: Boolean
    ) {
        when (type) {
            WallType.OPEN -> Unit
            WallType.SOLID, WallType.WINDOW_GRATE, WallType.GLITCH_PORTAL, WallType.ARMORED_EXIT -> {
                if (horizontal) out.add(AABB(x0, 0f, z0 - hw, x1, h, z0 + hw))
                else out.add(AABB(x0 - hw, 0f, z0, x0 + hw, h, z1))
            }

            WallType.DOORWAY -> {
                val side = (Chunk.CELL_SIZE - doorWidth) * 0.5f
                if (horizontal) {
                    out.add(AABB(x0, 0f, z0 - hw, x0 + side, h, z0 + hw))
                    out.add(AABB(x1 - side, 0f, z0 - hw, x1, h, z0 + hw))
                } else {
                    out.add(AABB(x0 - hw, 0f, z0, x0 + hw, h, z0 + side))
                    out.add(AABB(x0 - hw, 0f, z1 - side, x0 + hw, h, z1))
                }
            }
        }
    }

    private fun populatePropsAndContainers(
        chunk: Chunk,
        cells: Array<Array<ArchitectureCell>>,
        rooms: List<RoomRect>,
        isSpawnChunk: Boolean,
        isTransitionChunk: Boolean,
        mapManager: ExplorationMapManager?
    ) {
        val level = chunk.level
        val ox = chunk.worldOriginX
        val oz = chunk.worldOriginZ
        val cs = Chunk.CELL_SIZE

        fun addContainer(lx: Int, lz: Int, slot: Int, wx: Float, wz: Float, type: PropType, label: String, alongX: Boolean, w: Float, h: Float, d: Float) {
            val gx = chunk.chunkX * Chunk.CHUNK_SIZE + lx
            val gz = chunk.chunkZ * Chunk.CHUNK_SIZE + lz
            val cid = "c_${level.id}_${gx}_${gz}_$slot"
            val looted = mapManager?.isContainerLooted(level, cid) == true
            val box = AABB.fromCenter(wx, 0f, wz, if (alongX) w else d, h, if (alongX) d else w)
            if (chunk.wallColliders.any { it.intersects(box.expandedXZ(0.06f)) }) return
            if (chunk.props.any { it.aabb.intersects(box.expandedXZ(0.10f)) }) return
            chunk.props.add(
                WorldProp(
                    id = propIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = box,
                    type = type,
                    label = label,
                    isSolid = true,
                    isDismantlable = false,
                    alongX = alongX,
                    isContainer = true,
                    containerId = cid,
                    isOpened = mapManager?.isContainerOpened(level, cid) == true,
                    isLooted = looted
                )
            )
            cells[lx][lz].hasSupplyContainer = true
        }

        // Populate every planned room with coherent props & lootable containers
        for ((rIdx, room) in rooms.withIndex()) {
            if (room.type == RoomType.TRANSITION_ROOM) continue

            if (room.type == RoomType.OUTPOST && isSpawnChunk) {
                // Safe spawn starter room props + 1 obvious cardboard loot box + toolbox
                chunk.props.add(
                    WorldProp(
                        propIdGen.getAndIncrement(), chunk.key,
                        AABB.fromCenter(ox + 6.45f * cs, 0f, oz + 5.75f * cs, 1.32f, 0.76f, 0.66f),
                        PropType.OFFICE_DESK, "Escritorio de Puesto", ItemType.WOOD_PLANK, 2, ItemType.WIRE_PART, 1, 1.15f, alongX = true, isHideSpot = true
                    )
                )
                addContainer(9, 6, 0, ox + 9.45f * cs, oz + 6.50f * cs, PropType.CARDBOARD_BOX, "Caja de Cartón", true, 0.68f, 0.54f, 0.56f)
                addContainer(6, 9, 1, ox + 6.40f * cs, oz + 9.40f * cs, PropType.TOOLBOX, "Caja de Herramientas", true, 0.56f, 0.38f, 0.34f)
                chunk.props.add(
                    WorldProp(
                        propIdGen.getAndIncrement(), chunk.key,
                        AABB.fromCenter(ox + 9.35f * cs, 0f, oz + 9.35f * cs, 0.76f, 0.70f, 0.70f),
                        PropType.WOOD_CRATE, "Caja de Madera", ItemType.WOOD_PLANK, 3, ItemType.DUCT_TAPE, 1, 0.90f
                    )
                )
                continue
            }

            // Fill supply rooms, offices, storage, dark vaults with varied loot containers near walls
            val cornerCandidates = listOf(
                Triple(room.x0, room.z0, 0),
                Triple(room.x1, room.z0, 1),
                Triple(room.x0, room.z1, 2),
                Triple(room.x1, room.z1, 3)
            )
            val maxContainers = when (room.type) {
                RoomType.SUPPLY_ROOM, RoomType.STORAGE -> 3
                RoomType.OFFICE_HALL, RoomType.OUTPOST -> 2
                else -> 1
            }
            var placed = 0
            for ((cx, cz, slot) in cornerCandidates) {
                if (placed >= maxContainers) break
                val cell = cells[cx][cz]
                if (cell.hasColumn) continue
                // Skip doorway cells so entrances never get blocked!
                if (cell.north == WallType.DOORWAY || cell.south == WallType.DOORWAY ||
                    cell.east == WallType.DOORWAY || cell.west == WallType.DOORWAY
                ) continue

                val wx = ox + (cx + 0.5f) * cs
                val wz = oz + (cz + 0.5f) * cs
                val alongX = (cx == room.x0 || cx == room.x1)
                val roll = hashFloat(chunk.chunkX + rIdx + cx, chunk.chunkZ + cz, level.id, 853 + slot)

                when {
                    room.type == RoomType.SUPPLY_ROOM || room.type == RoomType.STORAGE -> when {
                        roll < 0.28f -> addContainer(cx, cz, slot, wx, wz, PropType.METAL_LOCKER, "Locker Metálico", alongX, 0.64f, 1.88f, 0.52f)
                        roll < 0.56f -> addContainer(cx, cz, slot, wx, wz, PropType.SUPPLY_SHELF, "Estantería de Suministros", alongX, 1.48f, 1.92f, 0.54f)
                        roll < 0.78f -> addContainer(cx, cz, slot, wx, wz, PropType.TOOLBOX, "Caja de Herramientas", alongX, 0.58f, 0.40f, 0.36f)
                        else -> addContainer(cx, cz, slot, wx, wz, PropType.CARDBOARD_BOX, "Caja de Cartón", alongX, 0.66f, 0.52f, 0.54f)
                    }

                    room.type == RoomType.OFFICE_HALL -> when {
                        roll < 0.45f -> addContainer(cx, cz, slot, wx, wz, PropType.FILING_CABINET, "Gabinete de Archivo", alongX, 0.54f, 1.32f, 0.58f)
                        roll < 0.75f -> addContainer(cx, cz, slot, wx, wz, PropType.CARDBOARD_BOX, "Caja de Cartón", alongX, 0.64f, 0.50f, 0.52f)
                        else -> addContainer(cx, cz, slot, wx, wz, PropType.TOOLBOX, "Caja de Herramientas", alongX, 0.56f, 0.38f, 0.34f)
                    }

                    else -> when {
                        roll < 0.50f -> addContainer(cx, cz, slot, wx, wz, PropType.CARDBOARD_BOX, "Caja de Cartón", alongX, 0.64f, 0.50f, 0.52f)
                        else -> addContainer(cx, cz, slot, wx, wz, PropType.METAL_LOCKER, "Locker Metálico", alongX, 0.62f, 1.85f, 0.50f)
                    }
                }
                placed++
            }

            // Add 1 dismantlable office desk or crate inside larger rooms for material gathering
            val mx = room.centerX
            val mz = room.centerZ
            if (!cells[mx][mz].hasColumn && !cells[mx][mz].hasSupplyContainer &&
                cells[mx][mz].north != WallType.DOORWAY && cells[mx][mz].south != WallType.DOORWAY &&
                room.width >= 4 && room.depth >= 4
            ) {
                val wx = ox + (mx + 0.5f) * cs
                val wz = oz + (mz + 0.5f) * cs
                val box = AABB.fromCenter(wx, 0f, wz, 1.28f, 0.76f, 0.66f)
                if (chunk.props.none { it.aabb.intersects(box.expandedXZ(0.15f)) }) {
                    val prop = if (level == LevelType.LEVEL_0) {
                        WorldProp(propIdGen.getAndIncrement(), chunk.key, box, PropType.OFFICE_DESK, "Escritorio", ItemType.WOOD_PLANK, 2, ItemType.WIRE_PART, 1, 1.25f, alongX = true)
                    } else {
                        WorldProp(propIdGen.getAndIncrement(), chunk.key, AABB.fromCenter(wx, 0f, wz, 0.80f, 0.74f, 0.74f), PropType.WOOD_CRATE, "Palet / Caja", ItemType.WOOD_PLANK, 3, ItemType.CHEM_TUBE, 1, 1.0f)
                    }
                    chunk.props.add(prop)
                }
            }
        }

        // Occasional corridor-end supply container (keeps straight hallways clear while rewarding exploration!)
        if (!isSpawnChunk && !isTransitionChunk) {
            val endCandidates = listOf(Pair(7, 1), Pair(8, 14), Pair(1, 7), Pair(14, 8))
            for ((idx, pos) in endCandidates.withIndex()) {
                val (cx, cz) = pos
                if (hashFloat(chunk.chunkX + idx, chunk.chunkZ, level.id, 907) < 0.35f) {
                    val wx = ox + (cx + 0.5f) * cs + (if (cx == 1 || cx == 14) 0f else -0.65f)
                    val wz = oz + (cz + 0.5f) * cs + (if (cz == 1 || cz == 14) 0f else -0.65f)
                    addContainer(cx, cz, 5 + idx, wx, wz, PropType.CARDBOARD_BOX, "Caja Abandonada", true, 0.60f, 0.48f, 0.50f)
                }
            }
        }
    }

    private fun hashLong(x: Int, z: Int, levelId: Int, salt: Int): Long {
        var h = seed
        h = h xor (x.toLong() * 0x9E3779B97F4A7C15UL.toLong())
        h = h xor (z.toLong() * 0xBF58476D1CE4E5B9UL.toLong())
        h = h xor (levelId.toLong() * 0x94D049BB133111EBUL.toLong())
        h = h xor (salt.toLong() * 0x517CC1B727220A95UL.toLong())
        h = (h xor (h ushr 30)) * 0xBF58476D1CE4E5B9UL.toLong()
        h = (h xor (h ushr 27)) * 0x94D049BB133111EBUL.toLong()
        return h xor (h ushr 31)
    }

    private fun hashFloat(x: Int, z: Int, levelId: Int, salt: Int): Float {
        val v = hashLong(x, z, levelId, salt) and 0xFFFFFFL
        return v.toFloat() / 0x1000000.toFloat()
    }
}
