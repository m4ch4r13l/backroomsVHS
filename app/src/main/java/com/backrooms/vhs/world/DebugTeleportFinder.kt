package com.backrooms.vhs.world

import com.backrooms.vhs.map.ExplorationMapManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

enum class TeleportGroup(val label: String) {
    EXITS_STAIRS("Salidas"),
    POIS_TRAILS("POIs"),
    BUILT_STRUCTURES("Construidas"),
    ZONES_ROOMS("Zonas")
}

enum class TeleportCategory(
    val group: TeleportGroup,
    val label: String,
    val isBuiltCategory: Boolean = false
) {
    // 1. Escaleras y Salidas
    STAIR_NEAREST(TeleportGroup.EXITS_STAIRS, "Escalera cercana"),
    STAIR_TO_PLUS1(TeleportGroup.EXITS_STAIRS, "Escalera → +1"),
    STAIR_TO_ZERO(TeleportGroup.EXITS_STAIRS, "Escalera → 0"),
    STAIR_TO_MINUS1(TeleportGroup.EXITS_STAIRS, "Escalera → -1"),
    EXIT_L0_TO_L1(TeleportGroup.EXITS_STAIRS, "Salida N0 → N1"),
    EXIT_L1_TO_L2_HOOK(TeleportGroup.EXITS_STAIRS, "Gancho N1 → N2"),

    // 2. POIs y Rastros
    TRADER_OUTPOST(TeleportGroup.POIS_TRAILS, "Comerciante"),
    ABANDONED_SHELTER(TeleportGroup.POIS_TRAILS, "Refugio aband."),
    NPC_EXPLORER_CORPSE(TeleportGroup.POIS_TRAILS, "Cadáver NPC"),
    TRAIL_SHELTER(TeleportGroup.POIS_TRAILS, "Rastro refugio"),
    TRAIL_MISDIRECTION(TeleportGroup.POIS_TRAILS, "Rastro despiste"),
    TRAIL_EXIT_ECHO(TeleportGroup.POIS_TRAILS, "Eco de salida"),
    OWN_PLAYER_CORPSE(TeleportGroup.POIS_TRAILS, "Cadáver propio"),

    // 3. Estructuras construidas y marcas
    BUILT_WALL(TeleportGroup.BUILT_STRUCTURES, "Pared modular", true),
    BUILT_DOOR(TeleportGroup.BUILT_STRUCTURES, "Pared puerta", true),
    BUILT_BARRICADE(TeleportGroup.BUILT_STRUCTURES, "Barricada alta", true),
    BUILT_CRATE(TeleportGroup.BUILT_STRUCTURES, "Caja base", true),
    BUILT_COT(TeleportGroup.BUILT_STRUCTURES, "Catre refugio", true),
    BUILT_LAMP(TeleportGroup.BUILT_STRUCTURES, "Lámpara estable", true),
    BUILT_CRT(TeleportGroup.BUILT_STRUCTURES, "Escritorio CRT", true),
    BUILT_CRAFTING(TeleportGroup.BUILT_STRUCTURES, "Mesa crafteo", true),
    BUILT_BEACON(TeleportGroup.BUILT_STRUCTURES, "Baliza cinta", true),
    BUILT_NOTES(TeleportGroup.BUILT_STRUCTURES, "Notas", true),
    BUILT_CHALK(TeleportGroup.BUILT_STRUCTURES, "Tiza / stickers", true),

    // 4. Zonas y Chunks
    ZONE_PARKING(TeleportGroup.ZONES_ROOMS, "PARKING"),
    ZONE_WAREHOUSE(TeleportGroup.ZONES_ROOMS, "WAREHOUSE"),
    ZONE_CORRIDORS(TeleportGroup.ZONES_ROOMS, "CORRIDORS"),
    ZONE_SPLIT_OFFICE(TeleportGroup.ZONES_ROOMS, "SPLIT · Oficina"),
    ZONE_SPLIT_INFIRMARY(TeleportGroup.ZONES_ROOMS, "SPLIT · Enfermería"),
    ZONE_SPLIT_STORAGE(TeleportGroup.ZONES_ROOMS, "SPLIT · Almacén"),
    ZONE_DARK_ROOM(TeleportGroup.ZONES_ROOMS, "Sala DARK"),
    ZONE_PUDDLES(TeleportGroup.ZONES_ROOMS, "Zona charcos"),
    ZONE_SPAWN(TeleportGroup.ZONES_ROOMS, "Spawn (0, 0)")
}

data class DebugTeleportTarget(
    val id: String,
    val label: String,
    val level: LevelType,
    val floor: Int,
    val cx: Int,
    val cz: Int,
    val landX: Float,
    val landZ: Float,
    val lookAtX: Float,
    val lookAtZ: Float,
    val distanceMeters: Float
)

data class SavedPlayerPosition(
    val level: LevelType,
    val floor: Int,
    val x: Float,
    val z: Float,
    val yawRad: Float
)

/**
 * Deterministic, non-blocking spiral chunk finder for the In-Game Debug Teleport panel.
 * Searches up to bounded chunk rings on Dispatchers.Default so the UI/GL threads never stutter.
 */
object DebugTeleportFinder {

    private const val MAX_RESULTS = 8
    private const val MAX_SPIRAL_RADIUS = 56

    suspend fun findTargets(
        category: TeleportCategory,
        currentLevel: LevelType,
        currentFloor: Int,
        playerX: Float,
        playerZ: Float,
        chunkManager: ChunkManager,
        mapManager: ExplorationMapManager?
    ): List<DebugTeleportTarget> = withContext(Dispatchers.Default) {
        val originCx = Chunk.worldToChunkCoord(playerX)
        val originCz = Chunk.worldToChunkCoord(playerZ)
        val l1Gen = chunkManager.getLevel1Generator()
        val l0Gen = chunkManager.getLevel0Generator()
        val seed = chunkManager.currentSeed

        if (category.isBuiltCategory) {
            return@withContext collectBuiltTargets(category, currentLevel, currentFloor, playerX, playerZ, mapManager)
        }

        if (category == TeleportCategory.OWN_PLAYER_CORPSE) {
            val corpses = mapManager?.getCorpses(currentLevel) ?: emptyList()
            return@withContext corpses.map { c ->
                val d = hypot(c.x - playerX, c.z - playerZ)
                DebugTeleportTarget(
                    id = "corpse_${c.id}",
                    label = "Cadáver propio",
                    level = c.level,
                    floor = c.floor,
                    cx = Chunk.worldToChunkCoord(c.x),
                    cz = Chunk.worldToChunkCoord(c.z),
                    landX = c.x - 1.4f,
                    landZ = c.z - 1.4f,
                    lookAtX = c.x,
                    lookAtZ = c.z,
                    distanceMeters = d
                )
            }.sortedBy { it.distanceMeters }.take(MAX_RESULTS)
        }

        if (category == TeleportCategory.ZONE_SPAWN) {
            val (sx, sz) = if (currentLevel == LevelType.LEVEL_0) Pair(20.0f, 20.0f) else Pair(18.75f, 20.5f)
            return@withContext listOf(
                DebugTeleportTarget(
                    id = "spawn_${currentLevel.id}_$currentFloor",
                    label = "Spawn (0, 0)",
                    level = currentLevel,
                    floor = if (currentLevel == LevelType.LEVEL_1) currentFloor else 0,
                    cx = 0,
                    cz = 0,
                    landX = sx,
                    landZ = sz,
                    lookAtX = sx,
                    lookAtZ = sz - 5f,
                    distanceMeters = hypot(sx - playerX, sz - playerZ)
                )
            )
        }

        if (category == TeleportCategory.EXIT_L0_TO_L1) {
            val results = ArrayList<DebugTeleportTarget>(MAX_RESULTS)
            val maxR = maxOf(MAX_SPIRAL_RADIUS, chunkManager.minExitDist + 24)
            l0ExitLoop@ for (r in 0..maxR) {
                for (dx in -r..r) {
                    for (dz in -r..r) {
                        if (maxOf(abs(dx), abs(dz)) != r) continue
                        val cx = originCx + dx
                        val cz = originCz + dz
                        val z = l0Gen.classifyChunkZone(cx, cz)
                        if (z == Level0Zone.EXIT_STAIRS || z == Level0Zone.NOCLIP) {
                            val ex = (cx + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                            val ez = (cz + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                            results.add(
                                DebugTeleportTarget(
                                    id = "l0_exit_${cx}_$cz",
                                    label = if (z == Level0Zone.EXIT_STAIRS) "Escalera N0 → N1" else "Zona Noclip N0 → N1",
                                    level = LevelType.LEVEL_0,
                                    floor = 0,
                                    cx = cx,
                                    cz = cz,
                                    landX = ex,
                                    landZ = ez + 3.0f,
                                    lookAtX = ex,
                                    lookAtZ = ez,
                                    distanceMeters = hypot(ex - playerX, ez - playerZ)
                                )
                            )
                            if (results.size >= MAX_RESULTS) break@l0ExitLoop
                        }
                    }
                }
            }
            return@withContext results.sortedBy { it.distanceMeters }
        }

        // Level 1 spiral deterministic searches
        val searchFloor = if (currentLevel == LevelType.LEVEL_1) currentFloor else 0
        val results = ArrayList<DebugTeleportTarget>(MAX_RESULTS)
        val effectiveMaxR = when (category) {
            TeleportCategory.EXIT_L1_TO_L2_HOOK -> maxOf(MAX_SPIRAL_RADIUS, chunkManager.minExitDist + 24)
            TeleportCategory.TRADER_OUTPOST -> 48
            else -> 36
        }

        spiralLoop@ for (r in 0..effectiveMaxR) {
            for (dx in -r..r) {
                for (dz in -r..r) {
                    if (maxOf(abs(dx), abs(dz)) != r) continue
                    val cx = originCx + dx
                    val cz = originCz + dz
                    val wx0 = cx * Chunk.CHUNK_WORLD_SIZE
                    val wz0 = cz * Chunk.CHUNK_WORLD_SIZE

                    val target: DebugTeleportTarget? = when (category) {
                        TeleportCategory.STAIR_NEAREST -> {
                            val sc = l1Gen.getStairConnection(cx, cz, searchFloor)
                            sc?.let { makeStairTarget(searchFloor, cx, cz, it, playerX, playerZ) }
                        }
                        TeleportCategory.STAIR_TO_PLUS1 -> {
                            val f = if (searchFloor == 1) 0 else searchFloor
                            val sc = l1Gen.getStairConnection(cx, cz, f)?.takeIf { it.targetFloor == 1 }
                            sc?.let { makeStairTarget(f, cx, cz, it, playerX, playerZ) }
                        }
                        TeleportCategory.STAIR_TO_ZERO -> {
                            val f = if (searchFloor == 0) -1 else searchFloor
                            val sc = l1Gen.getStairConnection(cx, cz, f)?.takeIf { it.targetFloor == 0 }
                            sc?.let { makeStairTarget(f, cx, cz, it, playerX, playerZ) }
                        }
                        TeleportCategory.STAIR_TO_MINUS1 -> {
                            val f = if (searchFloor == -1) 0 else searchFloor
                            val sc = l1Gen.getStairConnection(cx, cz, f)?.takeIf { it.targetFloor == -1 }
                            sc?.let { makeStairTarget(f, cx, cz, it, playerX, playerZ) }
                        }
                        TeleportCategory.EXIT_L1_TO_L2_HOOK -> {
                            if (l1Gen.hasLevel2ExitHook(cx, cz, searchFloor)) {
                                val (hx, hz) = l1Gen.getLevel2ExitHookPos(cx, cz)
                                DebugTeleportTarget(
                                    id = "l2hook_${searchFloor}_${cx}_$cz",
                                    label = "Compuerta N2 (Hook)",
                                    level = LevelType.LEVEL_1,
                                    floor = searchFloor,
                                    cx = cx,
                                    cz = cz,
                                    landX = hx,
                                    landZ = hz + 2.6f,
                                    lookAtX = hx,
                                    lookAtZ = hz,
                                    distanceMeters = hypot(hx - playerX, hz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.TRADER_OUTPOST -> {
                            if (l1Gen.hasTraderOutpost(cx, cz, searchFloor)) {
                                val (tx, tz) = l1Gen.getTraderOutpostCenter(cx, cz, searchFloor)
                                DebugTeleportTarget(
                                    id = "outpost_${searchFloor}_${cx}_$cz",
                                    label = "Puesto Comerciante",
                                    level = LevelType.LEVEL_1,
                                    floor = searchFloor,
                                    cx = cx,
                                    cz = cz,
                                    landX = tx - 0.1f,
                                    landZ = tz - 2.4f,
                                    lookAtX = tx - 0.1f,
                                    lookAtZ = tz + 0.8f,
                                    distanceMeters = hypot(tx - playerX, tz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.ABANDONED_SHELTER,
                        TeleportCategory.TRAIL_SHELTER -> {
                            val distO = hypot(cx.toDouble(), cz.toDouble())
                            if ((searchFloor == 0 || searchFloor == 1) && distO >= 1.4 &&
                                l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.SPLIT_3_ROOMS &&
                                !l1Gen.hasTraderOutpost(cx, cz, searchFloor) &&
                                deterministicTrailRoll(seed, 1, searchFloor, cx, cz) < 0.22
                            ) {
                                val tx = wx0 + 12.5f
                                val tz = wz0 + 18.0f
                                DebugTeleportTarget(
                                    id = "shelter_${searchFloor}_${cx}_$cz",
                                    label = "Refugio abandonado",
                                    level = LevelType.LEVEL_1,
                                    floor = searchFloor,
                                    cx = cx,
                                    cz = cz,
                                    landX = tx,
                                    landZ = tz - 2.2f,
                                    lookAtX = tx,
                                    lookAtZ = tz + 1.5f,
                                    distanceMeters = hypot(tx - playerX, tz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.NPC_EXPLORER_CORPSE -> {
                            val distO = hypot(cx.toDouble(), cz.toDouble())
                            if (distO >= 1.5 && (searchFloor == 0 || searchFloor == -1) &&
                                l1Gen.getZone(cx, cz, searchFloor) != Level1Zone.PARKING &&
                                deterministicTrailRoll(seed, 1, searchFloor, cx, cz, 0x3A17L) < 0.18
                            ) {
                                val tx = wx0 + 20.0f
                                val tz = wz0 + 20.0f
                                DebugTeleportTarget(
                                    id = "npccorpse_${searchFloor}_${cx}_$cz",
                                    label = "Cadáver explorador NPC",
                                    level = LevelType.LEVEL_1,
                                    floor = searchFloor,
                                    cx = cx,
                                    cz = cz,
                                    landX = tx - 2.0f,
                                    landZ = tz - 2.0f,
                                    lookAtX = tx,
                                    lookAtZ = tz,
                                    distanceMeters = hypot(tx - playerX, tz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.TRAIL_MISDIRECTION -> {
                            val distO = hypot(cx.toDouble(), cz.toDouble())
                            if (distO >= 1.6 && deterministicTrailRoll(seed, currentLevel.id, searchFloor, cx, cz, 0x91B3L) < 0.14) {
                                val tx = wx0 + 20.0f
                                val tz = wz0 + 20.0f
                                DebugTeleportTarget(
                                    id = "misdir_${currentLevel.id}_${searchFloor}_${cx}_$cz",
                                    label = "Rastro de despiste",
                                    level = currentLevel,
                                    floor = if (currentLevel == LevelType.LEVEL_1) searchFloor else 0,
                                    cx = cx,
                                    cz = cz,
                                    landX = tx - 2.2f,
                                    landZ = tz,
                                    lookAtX = tx + 2.0f,
                                    lookAtZ = tz,
                                    distanceMeters = hypot(tx - playerX, tz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.TRAIL_EXIT_ECHO -> {
                            val sc = l1Gen.getStairConnection(cx, cz, searchFloor)
                            if (sc != null) {
                                val wx = (cx * Chunk.CHUNK_SIZE + sc.gridLx) * Chunk.CELL_SIZE
                                val wz = (cz * Chunk.CHUNK_SIZE + sc.gridLz) * Chunk.CELL_SIZE
                                DebugTeleportTarget(
                                    id = "echo_${searchFloor}_${cx}_$cz",
                                    label = "Eco de escalera",
                                    level = LevelType.LEVEL_1,
                                    floor = searchFloor,
                                    cx = cx,
                                    cz = cz,
                                    landX = wx + sin(sc.rotY) * 5.8f,
                                    landZ = wz + cos(sc.rotY) * 5.8f,
                                    lookAtX = wx,
                                    lookAtZ = wz,
                                    distanceMeters = hypot(wx - playerX, wz - playerZ)
                                )
                            } else null
                        }
                        TeleportCategory.ZONE_PARKING -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.PARKING) {
                                makeZoneTarget("PARKING", searchFloor, cx, cz, wx0 + 20f, wz0 + 20f, playerX, playerZ)
                            } else null
                        }
                        TeleportCategory.ZONE_WAREHOUSE -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.WAREHOUSE) {
                                makeZoneTarget("WAREHOUSE", searchFloor, cx, cz, wx0 + 20f, wz0 + 20f, playerX, playerZ)
                            } else null
                        }
                        TeleportCategory.ZONE_CORRIDORS -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.CORRIDORS) {
                                makeZoneTarget("CORRIDORS", searchFloor, cx, cz, wx0 + 20f, wz0 + 20f, playerX, playerZ)
                            } else null
                        }
                        TeleportCategory.ZONE_SPLIT_OFFICE -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.SPLIT_3_ROOMS) {
                                l1Gen.getSplitRoomCenter(cx, cz, searchFloor, Level1WorldGenerator.SplitRoomRole.OFFICE)?.let { (ox, oz) ->
                                    makeZoneTarget("SPLIT · Oficina", searchFloor, cx, cz, ox, oz, playerX, playerZ)
                                }
                            } else null
                        }
                        TeleportCategory.ZONE_SPLIT_INFIRMARY -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.SPLIT_3_ROOMS) {
                                l1Gen.getSplitRoomCenter(cx, cz, searchFloor, Level1WorldGenerator.SplitRoomRole.INFIRMARY)?.let { (ix, iz) ->
                                    makeZoneTarget("SPLIT · Enfermería", searchFloor, cx, cz, ix, iz, playerX, playerZ)
                                }
                            } else null
                        }
                        TeleportCategory.ZONE_SPLIT_STORAGE -> {
                            if (l1Gen.getZone(cx, cz, searchFloor) == Level1Zone.SPLIT_3_ROOMS) {
                                l1Gen.getSplitRoomCenter(cx, cz, searchFloor, Level1WorldGenerator.SplitRoomRole.STORAGE)?.let { (sx, sz) ->
                                    makeZoneTarget("SPLIT · Almacén", searchFloor, cx, cz, sx, sz, playerX, playerZ)
                                }
                            } else null
                        }
                        TeleportCategory.ZONE_DARK_ROOM -> {
                            if (l1Gen.hasDarkRoomInChunk(cx, cz, searchFloor)) {
                                val (dx, dz) = l1Gen.getDarkRoomCenter(cx, cz, searchFloor)
                                makeZoneTarget("Sala DARK", searchFloor, cx, cz, dx, dz, playerX, playerZ)
                            } else null
                        }
                        TeleportCategory.ZONE_PUDDLES -> {
                            if (l1Gen.hasPuddlesInChunk(cx, cz, searchFloor)) {
                                makeZoneTarget("Zona con charcos", searchFloor, cx, cz, wx0 + 20.0f, wz0 + 20.0f, playerX, playerZ)
                            } else null
                        }
                        else -> null
                    }

                    if (target != null) {
                        results.add(target)
                        if (results.size >= MAX_RESULTS) break@spiralLoop
                    }
                }
            }
        }

        results.sortedBy { it.distanceMeters }
    }

    private fun makeStairTarget(
        floor: Int,
        cx: Int,
        cz: Int,
        sc: Level1WorldGenerator.StairConnection,
        playerX: Float,
        playerZ: Float
    ): DebugTeleportTarget {
        val wx = (cx * Chunk.CHUNK_SIZE + sc.gridLx) * Chunk.CELL_SIZE
        val wz = (cz * Chunk.CHUNK_SIZE + sc.gridLz) * Chunk.CELL_SIZE
        val portal = StairPortal(
            fromFloor = floor,
            toFloor = sc.targetFloor,
            chunkX = cx,
            chunkZ = cz,
            localX = sc.gridLx * Chunk.CELL_SIZE,
            localZ = sc.gridLz * Chunk.CELL_SIZE,
            worldX = wx,
            worldZ = wz,
            rotY = sc.rotY
        )
        val (lx, lz) = portal.entryWorldPoint(2.2f)
        val arrow = if (sc.targetFloor > floor) "↑" else "↓"
        val tf = if (sc.targetFloor > 0) "+${sc.targetFloor}" else "${sc.targetFloor}"
        return DebugTeleportTarget(
            id = "stair_${floor}_${sc.targetFloor}_${cx}_$cz",
            label = "Escalera $arrow P$tf",
            level = LevelType.LEVEL_1,
            floor = floor,
            cx = cx,
            cz = cz,
            landX = lx,
            landZ = lz,
            lookAtX = wx,
            lookAtZ = wz,
            distanceMeters = hypot(wx - playerX, wz - playerZ)
        )
    }

    private fun makeZoneTarget(
        label: String,
        floor: Int,
        cx: Int,
        cz: Int,
        tx: Float,
        tz: Float,
        playerX: Float,
        playerZ: Float
    ): DebugTeleportTarget = DebugTeleportTarget(
        id = "zone_${label}_${floor}_${cx}_$cz",
        label = label,
        level = LevelType.LEVEL_1,
        floor = floor,
        cx = cx,
        cz = cz,
        landX = tx,
        landZ = tz,
        lookAtX = tx,
        lookAtZ = tz - 4f,
        distanceMeters = hypot(tx - playerX, tz - playerZ)
    )

    private fun collectBuiltTargets(
        category: TeleportCategory,
        level: LevelType,
        floor: Int,
        playerX: Float,
        playerZ: Float,
        mapManager: ExplorationMapManager?
    ): List<DebugTeleportTarget> {
        val mm = mapManager ?: return emptyList()
        if (category == TeleportCategory.BUILT_NOTES) {
            return mm.getWorldNotes(level).map { n ->
                val d = hypot(n.x - playerX, n.z - playerZ)
                val ox = if (abs(n.nx) + abs(n.nz) > 0.1f) n.nx * 1.4f else 0f
                val oz = if (abs(n.nx) + abs(n.nz) > 0.1f) n.nz * 1.4f else 1.4f
                DebugTeleportTarget(
                    id = "note_${n.id}",
                    label = "Nota: ${n.text.take(18)}",
                    level = level,
                    floor = n.floor,
                    cx = Chunk.worldToChunkCoord(n.x),
                    cz = Chunk.worldToChunkCoord(n.z),
                    landX = n.x + ox,
                    landZ = n.z + oz,
                    lookAtX = n.x,
                    lookAtZ = n.z,
                    distanceMeters = d
                )
            }.sortedBy { it.distanceMeters }.take(MAX_RESULTS)
        }
        if (category == TeleportCategory.BUILT_CHALK) {
            return mm.getChalkMarks(level).map { m ->
                val d = hypot(m.x - playerX, m.z - playerZ)
                DebugTeleportTarget(
                    id = "chalk_${m.id}",
                    label = "Tiza (${m.stickerId})",
                    level = level,
                    floor = m.floor,
                    cx = Chunk.worldToChunkCoord(m.x),
                    cz = Chunk.worldToChunkCoord(m.z),
                    landX = m.x + sin(m.yawRad) * 1.5f,
                    landZ = m.z + cos(m.yawRad) * 1.5f,
                    lookAtX = m.x,
                    lookAtZ = m.z,
                    distanceMeters = d
                )
            }.sortedBy { it.distanceMeters }.take(MAX_RESULTS)
        }

        val wantedType = when (category) {
            TeleportCategory.BUILT_WALL -> PropType.WALL_PANEL
            TeleportCategory.BUILT_DOOR -> PropType.DOOR_WALL
            TeleportCategory.BUILT_BARRICADE -> PropType.WOOD_BARRICADE
            TeleportCategory.BUILT_CRATE -> PropType.STORAGE_CRATE
            TeleportCategory.BUILT_COT -> PropType.COT_BED
            TeleportCategory.BUILT_LAMP -> PropType.STABLE_LAMP
            TeleportCategory.BUILT_CRT -> PropType.CRT_DESK
            TeleportCategory.BUILT_CRAFTING -> PropType.CRAFTING_BENCH
            TeleportCategory.BUILT_BEACON -> PropType.MAP_BEACON
            else -> return emptyList()
        }
        return mm.getStructures(level)
            .filter { it.type == wantedType }
            .map { st ->
                val d = hypot(st.x - playerX, st.z - playerZ)
                DebugTeleportTarget(
                    id = "st_${st.id}",
                    label = category.label,
                    level = st.level,
                    floor = floor,
                    cx = Chunk.worldToChunkCoord(st.x),
                    cz = Chunk.worldToChunkCoord(st.z),
                    landX = st.x,
                    landZ = st.z + 2.1f,
                    lookAtX = st.x,
                    lookAtZ = st.z,
                    distanceMeters = d
                )
            }.sortedBy { it.distanceMeters }.take(MAX_RESULTS)
    }

    private fun deterministicTrailRoll(seed: Long, levelId: Int, floor: Int, cx: Int, cz: Int, salt: Long = 0x54524149L): Double {
        var h = seed xor salt
        h = (h * 6364136223846793005L) + levelId.toLong() * 1442695040888963407L
        h = (h xor (h ushr 29)) + floor.toLong() * 0x9E3779B97F4A7C15UL.toLong()
        h = (h xor (h ushr 27)) + ((cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL))
        return Random(h xor (h ushr 31)).nextDouble()
    }
}
