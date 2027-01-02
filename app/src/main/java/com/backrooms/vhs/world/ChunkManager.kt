package com.backrooms.vhs.world

import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.NoteSanitizer
import com.backrooms.vhs.game.WorldNote
import com.backrooms.vhs.map.CorpseRecord
import com.backrooms.vhs.map.ExplorationMapManager
import com.backrooms.vhs.map.PlacedStructureRecord
import com.backrooms.vhs.map.WorldDropRecord
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

class ChunkManager(
    seed: Long,
    initialLevel: LevelType = LevelType.LEVEL_0,
    val loadRadius: Int = 2,
    var mapManager: ExplorationMapManager? = null,
    initialMinExitDist: Int = Level0WorldGenerator.DEFAULT_MIN_EXIT_DIST
) {
    @Volatile
    var currentSeed: Long = seed
        private set

    @Volatile
    var currentLevel: LevelType = initialLevel
        private set

    @Volatile
    var currentFloor: Int = 0
        private set

    @Volatile
    var powerState: Level1PowerState = Level1PowerState.LIGHT_ON
        private set

    @Volatile
    var lastEntryPortal: EntryPortalRef? = null
        private set

    @Volatile
    var minExitDist: Int = initialMinExitDist.coerceAtLeast(1)
        private set

    @Volatile
    private var generationEpoch = 0L

    private var generator = WorldGenerator(seed, minExitDist)
    private val chunks = ConcurrentHashMap<ChunkKey, Chunk>()
    private val placedIdGen = AtomicLong(1_000_000L)

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BackroomsChunkGen").apply { isDaemon = true }
    }
    private val streamingInFlight = AtomicBoolean(false)
    private val targetChunkX = AtomicInteger(0)
    private val targetChunkZ = AtomicInteger(0)

    val pendingGpuDisposal: MutableList<Int> = java.util.Collections.synchronizedList(ArrayList())

    private fun activeKey(cx: Int, cz: Int): ChunkKey = ChunkKey(currentLevel.id, currentFloor, cx, cz)

    private fun findActiveChunkByLongKey(chunkKey: Long): Chunk? {
        for (c in chunks.values) {
            if (!c.isPortalPreview && c.level == currentLevel && c.floor == currentFloor && c.key == chunkKey) {
                return c
            }
        }
        return null
    }

    fun getLevel1FloorProfile(): Level1FloorProfile = Level1FloorProfile.fromFloor(currentFloor)

    fun getCurrentLevel1Zone(x: Float, z: Float): Level1Zone? = getChunkAtWorld(x, z)?.level1Zone

    fun getActiveChunkCount(): Int {
        var n = 0
        for (c in chunks.values) if (!c.isPortalPreview) n++
        return n
    }

    fun getPortalPreviewCount(): Int {
        var n = 0
        for (c in chunks.values) if (c.isPortalPreview) n++
        return n
    }

    fun findNearestLevel1Stair(originFloor: Int, nearX: Float, nearZ: Float): StairPortal? {
        val cx = Chunk.worldToChunkCoord(nearX)
        val cz = Chunk.worldToChunkCoord(nearZ)
        return generator.level1Gen.findNearestStair(originFloor, cx, cz)
    }

    fun getStairPortalAt(x: Float, z: Float): StairPortal? {
        return getChunkAtWorld(x, z)?.stairPortal
    }

    fun getLevel1Generator(): Level1WorldGenerator = generator.level1Gen

    fun getLevel0Generator(): Level0WorldGenerator = generator.level0Gen

    /**
     * Checks whether world point (x, z) lies inside a Level 1 condensation puddle.
     */
    fun isPointInPuddle(x: Float, z: Float): Boolean {
        if (currentLevel != LevelType.LEVEL_1) return false
        val chunk = getChunkAtWorld(x, z) ?: return false
        synchronized(chunk) {
            for (d in chunk.level1Decos) {
                if (d.kind != Level1DecoKind.PUDDLE) continue
                val dx = x - d.x
                val dz = z - d.z
                val rx = (d.sx * 0.92f).coerceAtLeast(0.4f)
                val rz = (d.sz * 0.92f).coerceAtLeast(0.4f)
                if ((dx * dx) / (rx * rx) + (dz * dz) / (rz * rz) <= 1.0f) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Applies damage to a player-built barricade_high. Destroys it when durability reaches 0.
     * Returns true if the barricade broke completely.
     */
    fun damageBarricade(prop: WorldProp, dmg: Float): Boolean {
        if (prop.type != PropType.WOOD_BARRICADE || !prop.isPlayerStructure) return false
        val chunk = findActiveChunkByLongKey(prop.chunkKey) ?: return false
        val broken = synchronized(chunk) {
            prop.durabilityHp = (prop.durabilityHp - dmg).coerceAtLeast(0f)
            prop.hitPoints = ((prop.durabilityHp / prop.maxDurabilityHp) * 4f).toInt().coerceAtLeast(0)
            prop.durabilityHp <= 0.1f
        }
        return if (broken) {
            removeProp(prop)
            true
        } else {
            rebuildChunkMeshAsync(chunk)
            false
        }
    }

    /**
     * Restores a damaged barricade_high back to 100% durability.
     */
    fun repairBarricade(prop: WorldProp): Boolean {
        if (!prop.isDamagedBarricade) return false
        val chunk = findActiveChunkByLongKey(prop.chunkKey) ?: return false
        synchronized(chunk) {
            prop.durabilityHp = prop.maxDurabilityHp
            prop.hitPoints = 4
        }
        rebuildChunkMeshAsync(chunk)
        return true
    }

    /**
     * Applies authoritative Online barricade durability/destruction updates by structureId.
     */
    fun applyRemoteBarricadeState(structureId: String, hp: Float, maxHp: Float, destroyed: Boolean) {
        if (destroyed) {
            applyRemoteStructureRemoved(currentLevel, structureId)
            return
        }
        for (chunk in chunks.values) {
            var matched = false
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.structureId == structureId && p.type == PropType.WOOD_BARRICADE) {
                        val denom = maxOf(p.maxDurabilityHp, maxHp, 20f)
                        p.durabilityHp = hp.coerceIn(0f, denom)
                        p.hitPoints = ((p.durabilityHp / denom) * 4f).toInt().coerceAtLeast(1)
                        matched = true
                        break
                    }
                }
            }
            if (matched) {
                rebuildChunkMeshAsync(chunk)
                return
            }
        }
    }

    /**
     * Spawns a local Debug Trader Outpost (counter, warm safe lamp, and interactive trader_npc)
     * directly in front of the player for instant barter testing without hunting a chunk.
     */
    fun spawnDebugTraderOutpostNear(px: Float, pz: Float, playerYawRad: Float): Level1Npc? {
        val fwdX = kotlin.math.sin(playerYawRad)
        val fwdZ = -kotlin.math.cos(playerYawRad)
        val tx = px + fwdX * 3.0f
        val tz = pz + fwdZ * 3.0f
        val (sx, sz) = findSafePositionNear(tx, tz, 0.55f, 1.8f)
        val chunk = getChunkAtWorld(sx, sz) ?: return null
        val npcYaw = kotlin.math.atan2(px - sx, -(pz - sz))
        val npcId = "dbg_trader_l1_${currentFloor}_${chunk.chunkX}_${chunk.chunkZ}_${System.currentTimeMillis() % 10000}"
        val npc = Level1Npc(
            id = npcId,
            chunkKey = chunk.key,
            role = "Comerciante · Puesto Debug",
            x = sx,
            z = sz,
            floor = currentFloor,
            rotY = npcYaw,
            campCenterX = sx,
            campCenterZ = sz,
            seatX = sx,
            seatZ = sz,
            seatYawRad = npcYaw
        )
        synchronized(chunk) {
            chunk.level1Npc = npc
            val lx = ((sx - chunk.worldOriginX) / Chunk.CELL_SIZE).toInt().coerceIn(0, Chunk.CHUNK_SIZE - 1)
            val lz = ((sz - chunk.worldOriginZ) / Chunk.CELL_SIZE).toInt().coerceIn(0, Chunk.CHUNK_SIZE - 1)
            for (dx in -1..1) {
                for (dz in -1..1) {
                    val nx = (lx + dx).coerceIn(0, Chunk.CHUNK_SIZE - 1)
                    val nz = (lz + dz).coerceIn(0, Chunk.CHUNK_SIZE - 1)
                    chunk.cells[nx][nz].zoneType = ZoneType.SAFE
                    chunk.cells[nx][nz].isDarkZone = false
                }
            }
            chunk.level1Decos.add(
                Level1DecoItem(
                    kind = Level1DecoKind.CAMP_TABLE,
                    x = sx + kotlin.math.sin(npcYaw) * 0.95f,
                    y = 0f,
                    z = sz - kotlin.math.cos(npcYaw) * 0.95f,
                    rotY = npcYaw,
                    sx = 1.6f,
                    sy = 0.85f,
                    sz = 0.65f
                )
            )
            chunk.level1Decos.add(
                Level1DecoItem(
                    kind = Level1DecoKind.BEACON,
                    x = sx - kotlin.math.cos(npcYaw) * 1.15f,
                    y = 0f,
                    z = sz - kotlin.math.sin(npcYaw) * 1.15f,
                    rotY = 0f
                )
            )
            chunk.lamps.add(
                LampNode(
                    x = sx,
                    y = 2.05f,
                    z = sz,
                    r = 1.0f,
                    g = 0.78f,
                    b = 0.42f,
                    radius = 12.5f,
                    intensity = 1.65f,
                    phase = 0f,
                    speed = 0f,
                    isStableRefuge = true
                )
            )
        }
        rebuildChunkMeshAsync(chunk)
        return npc
    }

    /**
     * Reveals 3-4 chunks around a CRT desk on the Auto-Map and returns a summary of nearby Level 1 stairs.
     */
    fun revealCrtMapArea(worldX: Float, worldZ: Float, radiusChunks: Int = 3): List<StairPortal> {
        val centerCx = Chunk.worldToChunkCoord(worldX)
        val centerCz = Chunk.worldToChunkCoord(worldZ)
        val mm = mapManager
        if (mm != null) {
            mm.revealAround(
                playerX = worldX,
                playerZ = worldZ,
                level = currentLevel,
                getCell = ::getCellGlobal,
                radiusCells = radiusChunks * Chunk.CHUNK_SIZE
            )
        }
        val discoveredStairs = ArrayList<StairPortal>()
        for (dcx in -radiusChunks..radiusChunks) {
            for (dcz in -radiusChunks..radiusChunks) {
                val cx = centerCx + dcx
                val cz = centerCz + dcz
                if (currentLevel == LevelType.LEVEL_1) {
                    val conn = generator.level1Gen.getStairConnection(cx, cz, currentFloor)
                    if (conn != null) {
                        val wx = (cx * Chunk.CHUNK_SIZE + conn.gridLx) * Chunk.CELL_SIZE
                        val wz = (cz * Chunk.CHUNK_SIZE + conn.gridLz) * Chunk.CELL_SIZE
                        discoveredStairs.add(
                            StairPortal(
                                fromFloor = currentFloor,
                                toFloor = conn.targetFloor,
                                chunkX = cx,
                                chunkZ = cz,
                                localX = conn.gridLx * Chunk.CELL_SIZE,
                                localZ = conn.gridLz * Chunk.CELL_SIZE,
                                worldX = wx,
                                worldZ = wz,
                                rotY = conn.rotY
                            )
                        )
                    }
                }
            }
        }
        return discoveredStairs
    }

    /**
     * Debug-only helper: spawns a temporary local trader_outpost + trader_npc cleanly in front of the player.
     */
    fun spawnTemporaryDebugOutpostNear(playerX: Float, playerZ: Float, yawRad: Float): Pair<Float, Float>? {
        if (currentLevel != LevelType.LEVEL_1) return null
        val fx = sin(yawRad)
        val fz = -cos(yawRad)
        val tx = playerX + fx * 6.5f
        val tz = playerZ + fz * 6.5f
        val chunk = getChunkAtWorld(tx, tz) ?: return null
        synchronized(chunk) {
            generator.level1Gen.placeSettlement(chunk, chunk.cells, tx, tz, currentFloor)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
        return Pair(tx, tz)
    }

    fun setLevelAndFloor(
        level: LevelType,
        floor: Int,
        entryPortal: EntryPortalRef? = null,
        reloadAroundX: Float? = null,
        reloadAroundZ: Float? = null
    ) {
        generationEpoch++
        currentLevel = level
        currentFloor = if (level == LevelType.LEVEL_1) floor.coerceIn(-1, 1) else 0
        lastEntryPortal = if (level == LevelType.LEVEL_1) entryPortal else null
        clearChunks()
        val (sx, sz) = if (reloadAroundX != null && reloadAroundZ != null) {
            Pair(reloadAroundX, reloadAroundZ)
        } else {
            getSafeSpawnPoint()
        }
        requestChunksAround(sx, sz)
    }

    /**
     * Seamless Level 1 floor swap without black fade or empty frames:
     * - Drops every chunk from previous floors immediately (freeing their GPU VBOs).
     * - Promotes any already-loaded destination preview chunk in-place (preserving its GPU VBOs on screen).
     * - Rebuilds promoted chunk geometry/colliders on the worker so the return staircase appears smoothly.
     * - Immediately requests surrounding destination-floor chunks behind the thick Level 1 fog.
     */
    fun promoteFloorSeamlessly(toFloor: Int, playerX: Float, playerZ: Float) {
        val lvl = currentLevel
        if (lvl != LevelType.LEVEL_1) return
        val nextFloor = toFloor.coerceIn(-1, 1)
        if (nextFloor == currentFloor) return

        val epoch = ++generationEpoch
        currentFloor = nextFloor
        lastEntryPortal = null

        val promoted = ArrayList<Chunk>(2)
        val iterator = chunks.entries.iterator()
        while (iterator.hasNext()) {
            val (ck, c) = iterator.next()
            if (ck.levelId == lvl.id && ck.floor != nextFloor) {
                for (batch in c.gpuBatches) {
                    pendingGpuDisposal.add(batch.vboId)
                }
                c.gpuBatches = emptyList()
                iterator.remove()
            } else if (ck.levelId == lvl.id && ck.floor == nextFloor && c.isPortalPreview) {
                c.isPortalPreview = false
                promoted.add(c)
            }
        }

        if (promoted.isNotEmpty()) {
            val gen = generator
            val activePower = powerState
            val mm = mapManager
            worker.execute {
                for (c in promoted) {
                    if (generationEpoch != epoch) return@execute
                    val rebuilt = gen.generateChunk(
                        c.chunkX, c.chunkZ, lvl, mm, nextFloor,
                        isPortalPreview = false, powerState = activePower
                    )
                    mm?.getStructuresInChunk(lvl, c.chunkX, c.chunkZ)?.forEach { rec ->
                        injectStructureIntoChunk(rebuilt, rec)
                    }
                    mm?.getCorpsesInChunk(lvl, nextFloor, c.chunkX, c.chunkZ)?.forEach { cre ->
                        injectCorpseBackpackIntoChunk(rebuilt, cre)
                    }
                    mm?.getWorldDropsInChunk(lvl, nextFloor, c.chunkX, c.chunkZ)?.forEach { dr ->
                        injectDroppedItemIntoChunk(rebuilt, dr)
                    }
                    rebuilt.rebuildColliders()
                    applyTrailEventToChunk(rebuilt, gen, mm)
                    val newBatches = MeshBuilder.buildChunkMeshes(rebuilt)
                    if (generationEpoch != epoch) return@execute
                    synchronized(c) {
                        c.wallColliders.clear()
                        c.wallColliders.addAll(rebuilt.wallColliders)
                        c.solidColliders.clear()
                        c.solidColliders.addAll(rebuilt.solidColliders)
                        c.props.clear()
                        c.props.addAll(rebuilt.props)
                        c.doors.clear()
                        c.doors.addAll(rebuilt.doors)
                        c.lamps.clear()
                        c.lamps.addAll(rebuilt.lamps)
                        c.level1Decos.clear()
                        c.level1Decos.addAll(rebuilt.level1Decos)
                        c.proceduralChalkMarks.clear()
                        c.proceduralChalkMarks.addAll(rebuilt.proceduralChalkMarks)
                        c.proceduralLoreNotes.clear()
                        c.proceduralLoreNotes.addAll(rebuilt.proceduralLoreNotes)
                        c.proceduralNpcCorpses.clear()
                        c.proceduralNpcCorpses.addAll(rebuilt.proceduralNpcCorpses)
                        c.stairPortal = rebuilt.stairPortal
                        c.level1Npc = rebuilt.level1Npc
                        c.level1EntitySpawn = rebuilt.level1EntitySpawn
                        c.cpuBatches = newBatches
                        c.dirtyMesh = true
                    }
                }
            }
        }

        requestChunksAround(playerX, playerZ)
    }

    fun setPowerState(next: Level1PowerState, reloadAroundX: Float, reloadAroundZ: Float) {
        if (next == powerState) return
        generationEpoch++
        powerState = next
        if (currentLevel == LevelType.LEVEL_1) {
            clearChunks()
            requestChunksAround(reloadAroundX, reloadAroundZ)
        }
    }

    fun reset(seed: Long, level: LevelType) {
        generationEpoch++
        currentSeed = seed
        currentLevel = level
        currentFloor = 0
        powerState = Level1PowerState.LIGHT_ON
        lastEntryPortal = null
        generator = WorldGenerator(seed, minExitDist)
        clearChunks()
        val (sx, sz) = getSafeSpawnPoint()
        requestChunksAround(sx, sz)
    }

    fun setMinExitDist(value: Int, reloadAroundX: Float, reloadAroundZ: Float) {
        val clamped = value.coerceIn(1, 200)
        if (clamped == minExitDist) return
        generationEpoch++
        minExitDist = clamped
        generator = WorldGenerator(currentSeed, minExitDist)
        clearChunks()
        requestChunksAround(reloadAroundX, reloadAroundZ)
    }

    fun clearChunks() {
        for (chunk in chunks.values) {
            for (batch in chunk.gpuBatches) {
                pendingGpuDisposal.add(batch.vboId)
            }
            chunk.gpuBatches = emptyList()
        }
        chunks.clear()
    }

    fun getLoadedChunks(): Collection<Chunk> = chunks.values

    fun requestChunksAround(playerX: Float, playerZ: Float) {
        val pcx = Chunk.worldToChunkCoord(playerX)
        val pcz = Chunk.worldToChunkCoord(playerZ)
        targetChunkX.set(pcx)
        targetChunkZ.set(pcz)

        val unloadDist = loadRadius + 1
        val lvl = currentLevel
        val flr = currentFloor
        val entry = lastEntryPortal
        val iterator = chunks.entries.iterator()
        while (iterator.hasNext()) {
            val (ck, c) = iterator.next()
            val isEntryRetained = lvl == LevelType.LEVEL_1 && entry != null &&
                entry.floor != flr && ck.levelId == lvl.id &&
                ck.floor == entry.floor && ck.cx == entry.chunkX && ck.cz == entry.chunkZ
            val outOfRange = ck.levelId != lvl.id ||
                abs(ck.cx - pcx) > unloadDist || abs(ck.cz - pcz) > unloadDist ||
                (ck.floor != flr && !c.isPortalPreview)
            if (outOfRange && !isEntryRetained) {
                for (batch in c.gpuBatches) {
                    pendingGpuDisposal.add(batch.vboId)
                }
                c.gpuBatches = emptyList()
                iterator.remove()
            }
        }

        if (!streamingInFlight.compareAndSet(false, true)) return

        val epoch = generationEpoch
        val gen = generator
        val activeLvl = currentLevel
        val activeFlr = currentFloor
        val activePower = powerState
        val mm = mapManager
        worker.execute {
            try {
                while (generationEpoch == epoch) {
                    val cxCenter = targetChunkX.get()
                    val czCenter = targetChunkZ.get()
                    var builtOne = false

                    // 1. Load active floor chunks inside loadRadius
                    outer@ for (ring in 0..loadRadius) {
                        for (dx in -ring..ring) {
                            for (dz in -ring..ring) {
                                if (maxOf(abs(dx), abs(dz)) != ring) continue
                                if (generationEpoch != epoch) break@outer
                                val cx = cxCenter + dx
                                val cz = czCenter + dz
                                val key = ChunkKey(activeLvl.id, activeFlr, cx, cz)
                                if (!chunks.containsKey(key)) {
                                    val chunk = gen.generateChunk(cx, cz, activeLvl, mm, activeFlr, isPortalPreview = false, powerState = activePower)
                                    mm?.getStructuresInChunk(activeLvl, cx, cz)?.forEach { rec ->
                                        injectStructureIntoChunk(chunk, rec)
                                    }
                                    mm?.getCorpsesInChunk(activeLvl, activeFlr, cx, cz)?.forEach { cre ->
                                        injectCorpseBackpackIntoChunk(chunk, cre)
                                    }
                                    mm?.getWorldDropsInChunk(activeLvl, activeFlr, cx, cz)?.forEach { dr ->
                                        injectDroppedItemIntoChunk(chunk, dr)
                                    }
                                    chunk.rebuildColliders()
                                    applyTrailEventToChunk(chunk, gen, mm)
                                    chunk.cpuBatches = MeshBuilder.buildChunkMeshes(chunk)
                                    if (generationEpoch == epoch) {
                                        chunks[key] = chunk
                                    }
                                    builtOne = true
                                    break@outer
                                }
                            }
                        }
                    }

                    // 2. Selective vertical streaming: ONLY preload the single connected (cx, cz) chunk
                    //    for visible Level 1 chunks that contain a bidirectional stair.
                    if (!builtOne && activeLvl == LevelType.LEVEL_1 && generationEpoch == epoch) {
                        portalLoop@ for (dx in -loadRadius..loadRadius) {
                            for (dz in -loadRadius..loadRadius) {
                                if (generationEpoch != epoch) break@portalLoop
                                val cx = cxCenter + dx
                                val cz = czCenter + dz
                                val sc = gen.level1Gen.getStairConnection(cx, cz, activeFlr) ?: continue
                                val pKey = ChunkKey(activeLvl.id, sc.targetFloor, cx, cz)
                                if (!chunks.containsKey(pKey)) {
                                    val preview = gen.generateChunk(cx, cz, activeLvl, mm, sc.targetFloor, isPortalPreview = true, powerState = activePower)
                                    preview.rebuildColliders()
                                    preview.cpuBatches = MeshBuilder.buildChunkMeshes(preview)
                                    if (generationEpoch == epoch) {
                                        chunks[pKey] = preview
                                    }
                                    builtOne = true
                                    break@portalLoop
                                }
                            }
                        }
                    }

                    // 3. Keep the entry portal chunk from the previous floor loaded so player can return
                    if (!builtOne && activeLvl == LevelType.LEVEL_1 && generationEpoch == epoch) {
                        val ep = lastEntryPortal
                        if (ep != null && ep.floor != activeFlr) {
                            val epKey = ChunkKey(activeLvl.id, ep.floor, ep.chunkX, ep.chunkZ)
                            if (!chunks.containsKey(epKey)) {
                                val preview = gen.generateChunk(ep.chunkX, ep.chunkZ, activeLvl, mm, ep.floor, isPortalPreview = true, powerState = activePower)
                                preview.rebuildColliders()
                                preview.cpuBatches = MeshBuilder.buildChunkMeshes(preview)
                                if (generationEpoch == epoch) {
                                    chunks[epKey] = preview
                                }
                                builtOne = true
                            }
                        }
                    }

                    if (!builtOne) break
                }
            } finally {
                streamingInFlight.set(false)
            }
        }
    }

    fun getChunkAtWorld(x: Float, z: Float): Chunk? {
        return chunks[activeKey(Chunk.worldToChunkCoord(x), Chunk.worldToChunkCoord(z))]
    }

    fun getCellGlobal(gx: Int, gz: Int): ArchitectureCell? {
        val cx = kotlin.math.floor(gx.toDouble() / Chunk.CHUNK_SIZE).toInt()
        val cz = kotlin.math.floor(gz.toDouble() / Chunk.CHUNK_SIZE).toInt()
        val chunk = chunks[activeKey(cx, cz)] ?: return null
        val lx = gx - cx * Chunk.CHUNK_SIZE
        val lz = gz - cz * Chunk.CHUNK_SIZE
        if (lx !in 0 until Chunk.CHUNK_SIZE || lz !in 0 until Chunk.CHUNK_SIZE) return null
        return chunk.cells[lx][lz]
    }

    fun getZoneAt(x: Float, z: Float, entityDistance: Float): ZoneType {
        if (entityDistance < 11.5f) return ZoneType.ANOMALY
        if (mapManager?.isNearSafeLamp(currentLevel, x, z, 20.0f) == true) return ZoneType.SAFE
        val gx = Chunk.worldToCellCoord(x)
        val gz = Chunk.worldToCellCoord(z)
        val cell = getCellGlobal(gx, gz) ?: return ZoneType.LIMINAL
        return cell.zoneType
    }

    /**
     * Collects static wall/prop colliders AND dynamic closed door AABBs near (x, z).
     * Used by both player movement and entity AI so closed doors block both!
     */
    fun getCollidersNear(x: Float, z: Float, margin: Float = 2.5f, out: MutableList<AABB>) {
        out.clear()
        val minCx = Chunk.worldToChunkCoord(x - margin)
        val maxCx = Chunk.worldToChunkCoord(x + margin)
        val minCz = Chunk.worldToChunkCoord(z - margin)
        val maxCz = Chunk.worldToChunkCoord(z + margin)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) {
                    out.addAll(chunk.solidColliders)
                    for (door in chunk.doors) {
                        val dx = door.hingeX - x
                        val dz = door.hingeZ - z
                        if (dx * dx + dz * dz < (margin + 2.2f) * (margin + 2.2f)) {
                            out.add(door.getSolidAabb())
                        }
                    }
                }
            }
        }
    }

    fun getWallCollidersNear(x: Float, z: Float, radius: Float, out: MutableList<AABB>) {
        out.clear()
        val minCx = Chunk.worldToChunkCoord(x - radius)
        val maxCx = Chunk.worldToChunkCoord(x + radius)
        val minCz = Chunk.worldToChunkCoord(z - radius)
        val maxCz = Chunk.worldToChunkCoord(z + radius)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                out.addAll(chunk.wallColliders)
            }
        }
    }

    fun getPropsNear(x: Float, z: Float, radius: Float = 4.5f, out: MutableList<WorldProp>) {
        out.clear()
        val minCx = Chunk.worldToChunkCoord(x - radius)
        val maxCx = Chunk.worldToChunkCoord(x + radius)
        val minCz = Chunk.worldToChunkCoord(z - radius)
        val maxCz = Chunk.worldToChunkCoord(z + radius)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) { out.addAll(chunk.props) }
            }
        }
    }

    fun getDoorsNear(x: Float, z: Float, radius: Float = 4.5f, out: MutableList<DoorInstance>) {
        out.clear()
        val minCx = Chunk.worldToChunkCoord(x - radius)
        val maxCx = Chunk.worldToChunkCoord(x + radius)
        val minCz = Chunk.worldToChunkCoord(z - radius)
        val maxCz = Chunk.worldToChunkCoord(z + radius)
        val rSq = (radius + 1.5f) * (radius + 1.5f)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) {
                    for (door in chunk.doors) {
                        val dx = door.hingeX - x
                        val dz = door.hingeZ - z
                        if (dx * dx + dz * dz <= rSq) {
                            out.add(door)
                        }
                    }
                }
            }
        }
    }

    fun updateDoorAnimations(dt: Float) {
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview) continue
            val doors = chunk.doors
            for (i in doors.indices) {
                doors[i].stepAnimation(dt)
            }
        }
    }

    fun toggleDoor(door: DoorInstance) {
        door.toggle()
        mapManager?.setDoorOpen(currentLevel, door.id, door.isOpen)
    }

    fun forceOpenDoor(door: DoorInstance) {
        door.forceOpen()
        mapManager?.setDoorOpen(currentLevel, door.id, true)
    }

    fun isSafeZoneForEntity(x: Float, z: Float): Boolean {
        if (mapManager?.isNearSafeLamp(currentLevel, x, z, 9.5f) == true) return true
        val chunk = getChunkAtWorld(x, z)
        return chunk != null && chunk.level0Zone == Level0Zone.SAFE
    }

    /**
     * Checks whether the line segment between (ax, az) and (bx, bz) crosses any diagonal chamfer wall.
     */
    fun isEdgeBlockedByDiagWall(ax: Float, az: Float, bx: Float, bz: Float): Boolean {
        val minCx = Chunk.worldToChunkCoord(minOf(ax, bx) - 0.5f)
        val maxCx = Chunk.worldToChunkCoord(maxOf(ax, bx) + 0.5f)
        val minCz = Chunk.worldToChunkCoord(minOf(az, bz) - 0.5f)
        val maxCz = Chunk.worldToChunkCoord(maxOf(az, bz) + 0.5f)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                val walls = chunk.warpedWalls
                for (i in walls.indices) {
                    val w = walls[i]
                    if (!w.isDiagonal) continue
                    if (segmentsIntersect2D(ax, az, bx, bz, w.ax, w.az, w.bx, w.bz)) return true
                }
            }
        }
        return false
    }

    fun getClosedDoorNear(x: Float, z: Float, radius: Float = 1.95f): DoorInstance? {
        val minCx = Chunk.worldToChunkCoord(x - radius)
        val maxCx = Chunk.worldToChunkCoord(x + radius)
        val minCz = Chunk.worldToChunkCoord(z - radius)
        val maxCz = Chunk.worldToChunkCoord(z + radius)
        val rSq = radius * radius
        var best: DoorInstance? = null
        var bestDSq = rSq
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) {
                    for (door in chunk.doors) {
                        if (door.isOpen || door.openAngleRad >= 0.55f) continue
                        val mx = if (door.horizontal) door.hingeX + door.width * 0.5f else door.hingeX
                        val mz = if (door.horizontal) door.hingeZ else door.hingeZ + door.width * 0.5f
                        val dx = mx - x
                        val dz = mz - z
                        val dSq = dx * dx + dz * dz
                        if (dSq < bestDSq) {
                            bestDSq = dSq
                            best = door
                        }
                    }
                }
            }
        }
        return best
    }

    fun hasClosedDoorOnEdge(gx: Int, gz: Int, ngx: Int, ngz: Int): Boolean {
        val ax = (gx + 0.5f) * Chunk.CELL_SIZE
        val az = (gz + 0.5f) * Chunk.CELL_SIZE
        val bx = (ngx + 0.5f) * Chunk.CELL_SIZE
        val bz = (ngz + 0.5f) * Chunk.CELL_SIZE
        val midX = (ax + bx) * 0.5f
        val midZ = (az + bz) * 0.5f
        return getClosedDoorNear(midX, midZ, 1.05f) != null
    }

    fun hasBarricadeOnEdge(gx: Int, gz: Int, ngx: Int, ngz: Int): Boolean {
        val midX = ((gx + ngx + 1) * 0.5f) * Chunk.CELL_SIZE
        val midZ = ((gz + ngz + 1) * 0.5f) * Chunk.CELL_SIZE
        val chunk = getChunkAtWorld(midX, midZ) ?: return false
        synchronized(chunk) {
            for (p in chunk.props) {
                if (p.type != PropType.WOOD_BARRICADE) continue
                val dx = p.aabb.centerX - midX
                val dz = p.aabb.centerZ - midZ
                if (dx * dx + dz * dz < 1.25f * 1.25f) return true
            }
        }
        return false
    }

    fun getClosedDoorAabbsNear(x: Float, z: Float, radius: Float, out: MutableList<AABB>) {
        val minCx = Chunk.worldToChunkCoord(x - radius)
        val maxCx = Chunk.worldToChunkCoord(x + radius)
        val minCz = Chunk.worldToChunkCoord(z - radius)
        val maxCz = Chunk.worldToChunkCoord(z + radius)
        val rSq = (radius + 1.5f) * (radius + 1.5f)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) {
                    for (door in chunk.doors) {
                        if (door.openAngleRad >= 0.55f) continue
                        val dx = door.hingeX - x
                        val dz = door.hingeZ - z
                        if (dx * dx + dz * dz <= rSq) {
                            out.add(door.getSolidAabb())
                        }
                    }
                }
            }
        }
    }

    private fun segmentsIntersect2D(
        ax: Float, az: Float, bx: Float, bz: Float,
        cx: Float, cz: Float, dx: Float, dz: Float
    ): Boolean {
        val abx = bx - ax; val abz = bz - az
        val cdx = dx - cx; val cdz = dz - cz
        val denom = abx * cdz - abz * cdx
        if (abs(denom) < 1e-6f) return false
        val t = ((cx - ax) * cdz - (cz - az) * cdx) / denom
        val u = ((cx - ax) * abz - (cz - az) * abx) / denom
        return t in 0f..1f && u in 0f..1f
    }

    fun markContainerLooted(prop: WorldProp): Boolean {
        if (!prop.isContainer || prop.isLooted) return false
        val chunk = findActiveChunkByLongKey(prop.chunkKey) ?: return false
        synchronized(chunk) {
            prop.isOpened = true
            prop.isLooted = true
        }
        if (prop.containerId != null) {
            mapManager?.markContainerLooted(chunk.level, prop.containerId)
        }
        if (!com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) {
            rebuildChunkMeshAsync(chunk)
        }
        return true
    }

    fun markContainerOpenedById(level: LevelType, containerId: String) {
        mapManager?.markContainerOpened(level, containerId)
        if (currentLevel != level) return
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview || chunk.level != level) continue
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.containerId == containerId || p.corpseId == containerId) {
                        p.isOpened = true
                    }
                }
            }
        }
    }

    fun markContainerInspectedEmptyById(level: LevelType, containerId: String) {
        mapManager?.markContainerInspectedEmpty(level, containerId)
        if (currentLevel != level) return
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview || chunk.level != level) continue
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.containerId == containerId || p.corpseId == containerId) {
                        p.isOpened = true
                        p.isInspectedEmpty = true
                        p.isLooted = true
                    }
                }
            }
        }
    }

    fun setContainerVisualStateById(level: LevelType, containerId: String, state: Int) {
        mapManager?.setContainerVisualState(level, containerId, state)
        if (currentLevel != level) return
        val toRebuild = ArrayList<Chunk>()
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview || chunk.level != level) continue
            var changedLegacy = false
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.containerId == containerId || p.corpseId == containerId) {
                        val oldLooted = p.isLooted
                        when (state) {
                            0 -> {
                                p.isOpened = false
                                p.isLooted = false
                                p.isInspectedEmpty = false
                            }
                            1 -> {
                                p.isOpened = true
                                p.isLooted = false
                                p.isInspectedEmpty = false
                            }
                            else -> {
                                p.isOpened = true
                                p.isLooted = true
                            }
                        }
                        if (oldLooted != p.isLooted &&
                            !com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(p)
                        ) {
                            changedLegacy = true
                        }
                    }
                }
            }
            if (changedLegacy) toRebuild.add(chunk)
        }
        for (chunk in toRebuild) {
            rebuildChunkMeshAsync(chunk)
        }
    }

    fun setContainerLootedStateById(level: LevelType, containerId: String, isEmpty: Boolean) {
        setContainerVisualStateById(level, containerId, if (isEmpty) 2 else 1)
    }

    fun removeProp(prop: WorldProp): Boolean {
        val chunk = findActiveChunkByLongKey(prop.chunkKey) ?: return false
        val removed = synchronized(chunk) {
            val ok = chunk.props.removeAll { it.id == prop.id }
            if (ok) {
                if (prop.isPlayerStructure && prop.structureId != null) {
                    mapManager?.removeStructure(chunk.level, prop.structureId)
                    chunk.lamps.removeAll {
                        abs(it.x - prop.aabb.centerX) < 0.25f && abs(it.z - prop.aabb.centerZ) < 0.25f &&
                            (it.isStableRefuge || it.isBeacon)
                    }
                    if (prop.type == PropType.DOOR_WALL) {
                        chunk.doors.removeAll { it.id == "bdoor_${prop.structureId}" }
                    }
                    if (prop.type == PropType.WALL_PANEL || prop.type == PropType.DOOR_WALL) {
                        syncArchitectureEdge(prop.aabb.centerX, prop.aabb.centerZ, prop.alongX, WallType.OPEN)
                        mapManager?.updateMapWallForStructure(chunk.level, prop.aabb.centerX, prop.aabb.centerZ, prop.alongX, WallType.OPEN)
                    }
                }
                if (prop.persistentPropId != null) {
                    mapManager?.markPropDismantled(chunk.level, prop.persistentPropId)
                }
                chunk.rebuildColliders()
            }
            ok
        }
        if (removed) rebuildChunkMeshAsync(chunk)
        return removed
    }

    fun placeStructureAt(x: Float, z: Float, alongX: Boolean, rotYDeg: Float, type: PropType): Boolean {
        val chunk = getChunkAtWorld(x, z) ?: return false
        val record = mapManager?.recordPlacedStructure(type, chunk.level, x, z, alongX, rotYDeg)
            ?: PlacedStructureRecord("local_${placedIdGen.getAndIncrement()}", chunk.level, type, x, z, alongX, rotYDeg)

        synchronized(chunk) {
            injectStructureIntoChunk(chunk, record)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
        return true
    }

    fun applyRemoteDoorState(level: LevelType, doorId: String, isOpen: Boolean) {
        mapManager?.setDoorOpen(level, doorId, isOpen)
        if (currentLevel != level) return
        for (chunk in chunks.values) {
            val found = chunk.doors.firstOrNull { it.id == doorId }
            if (found != null) {
                found.applyOpenState(isOpen)
                return
            }
        }
    }

    fun applyRemoteStructurePlaced(record: PlacedStructureRecord) {
        mapManager?.insertRemoteStructure(record)
        if (currentLevel != record.level) return
        val chunk = getChunkAtWorld(record.x, record.z) ?: return
        synchronized(chunk) {
            if (chunk.props.any { it.structureId == record.id }) return
            injectStructureIntoChunk(chunk, record)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
    }

    fun applyRemoteStructureRemoved(level: LevelType, structureId: String) {
        mapManager?.removeStructure(level, structureId)
        if (currentLevel != level) return
        for (chunk in chunks.values) {
            val target = synchronized(chunk) {
                chunk.props.firstOrNull { it.structureId == structureId }
            } ?: continue
            removeProp(target)
            return
        }
    }

    fun applyRemoteContainerLooted(level: LevelType, containerId: String) {
        setContainerVisualStateById(level, containerId, 2)
    }

    fun applyRemoteContainerState(level: LevelType, containerId: String, state: Int) {
        setContainerVisualStateById(level, containerId, state.coerceIn(0, 2))
    }

    fun placeStructureInFront(playerX: Float, playerZ: Float, yawRad: Float, type: PropType): Boolean {
        val fx = sin(yawRad)
        val fz = -cos(yawRad)
        val dist = if (type == PropType.MAP_BEACON) 1.25f else 1.85f
        val tx = playerX + fx * dist
        val tz = playerZ + fz * dist
        val alongX = abs(fx) < abs(fz)
        val rotYDeg = if (alongX) 0f else 90f
        val checkBox = BuildModeManager.computeFootprintAabb(type, tx, tz, alongX)
        if (type != PropType.MAP_BEACON) {
            val playerBox = AABB.fromCenter(playerX, 0f, playerZ, 0.56f, 1.72f, 0.56f)
            if (checkBox.intersectsXZ(playerBox)) return false
        }
        return placeStructureAt(tx, tz, alongX, rotYDeg, type)
    }

    private fun syncArchitectureEdge(x: Float, z: Float, alongX: Boolean, wallType: WallType) {
        val cs = Chunk.CELL_SIZE
        if (alongX) {
            val gx = Chunk.worldToCellCoord(x)
            val edgeZ = round(z / cs).toInt()
            getCellGlobal(gx, edgeZ - 1)?.let { it.south = wallType }
            getCellGlobal(gx, edgeZ)?.let { it.north = wallType }
        } else {
            val edgeX = round(x / cs).toInt()
            val gz = Chunk.worldToCellCoord(z)
            getCellGlobal(edgeX - 1, gz)?.let { it.east = wallType }
            getCellGlobal(edgeX, gz)?.let { it.west = wallType }
        }
    }

    fun isNearCraftingTable(x: Float, z: Float, radius: Float = 3.8f): Boolean {
        if (mapManager?.isNearCraftingTable(currentLevel, x, z, radius) == true) return true
        val rSq = radius * radius
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview) continue
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.type == PropType.CRAFTING_BENCH) {
                        val dx = p.aabb.centerX - x
                        val dz = p.aabb.centerZ - z
                        if (dx * dx + dz * dz <= rSq) return true
                    }
                }
            }
        }
        return false
    }

    fun spawnCorpseAndBackpack(
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        slots: List<InventorySlot>,
        customId: String? = null,
        expiresAtMs: Long? = null
    ): CorpseRecord? {
        if (slots.none { it.item != null }) return null
        // Place the interactable 3D backpack cleanly beside the fallen corpse
        val rightX = cos(yawRad)
        val rightZ = sin(yawRad)
        val rawBpX = x + rightX * 0.72f
        val rawBpZ = z + rightZ * 0.72f
        val (bpX, bpZ) = findSafePositionNear(rawBpX, rawBpZ, playerRadius = 0.22f, playerHeight = 0.5f, y = 0f)
        val now = System.currentTimeMillis()
        val rec = mapManager?.recordCorpse(
            level = currentLevel,
            floor = currentFloor,
            x = x,
            y = y,
            z = z,
            yawRad = yawRad,
            backpackX = bpX,
            backpackZ = bpZ,
            slots = slots,
            customId = customId,
            createdAtMs = now,
            expiresAtMs = expiresAtMs ?: (now + ExplorationMapManager.CORPSE_TTL_MS)
        ) ?: return null
        val chunk = getChunkAtWorld(bpX, bpZ) ?: return rec
        synchronized(chunk) {
            chunk.props.removeAll { it.corpseId == rec.id }
            injectCorpseBackpackIntoChunk(chunk, rec)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
        return rec
    }

    fun applyRemoteCorpse(rec: CorpseRecord) {
        mapManager?.recordCorpse(
            level = rec.level,
            floor = rec.floor,
            x = rec.x,
            y = rec.y,
            z = rec.z,
            yawRad = rec.yawRad,
            backpackX = rec.backpackX,
            backpackZ = rec.backpackZ,
            slots = rec.slots,
            customId = rec.id,
            createdAtMs = rec.createdAtMs,
            expiresAtMs = rec.expiresAtMs
        )
        if (rec.level != currentLevel || rec.floor != currentFloor) return
        val chunk = getChunkAtWorld(rec.backpackX, rec.backpackZ) ?: return
        synchronized(chunk) {
            chunk.props.removeAll { it.corpseId == rec.id }
            injectCorpseBackpackIntoChunk(chunk, rec)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
    }

    fun removeCorpse(level: LevelType, corpseId: String) {
        mapManager?.removeCorpse(level, corpseId)
        if (level != currentLevel) return
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview) continue
            val removed = synchronized(chunk) {
                val ok = chunk.props.removeAll { it.corpseId == corpseId }
                if (ok) chunk.rebuildColliders()
                ok
            }
            if (removed) {
                rebuildChunkMeshAsync(chunk)
            }
        }
    }

    fun pruneExpiredCorpses(): List<String> {
        val expired = mapManager?.pruneExpiredCorpses() ?: return emptyList()
        if (expired.isEmpty()) return emptyList()
        val removedIds = ArrayList<String>(expired.size)
        for ((lvl, cid) in expired) {
            removedIds.add(cid)
            if (lvl == currentLevel) {
                for (chunk in chunks.values) {
                    if (chunk.isPortalPreview) continue
                    val removed = synchronized(chunk) {
                        val ok = chunk.props.removeAll { it.corpseId == cid }
                        if (ok) chunk.rebuildColliders()
                        ok
                    }
                    if (removed) rebuildChunkMeshAsync(chunk)
                }
            }
        }
        return removedIds
    }

    fun spawnDroppedItem(
        playerX: Float,
        playerZ: Float,
        yawRad: Float,
        itemType: ItemType,
        count: Int,
        batteryPct: Float? = null,
        customId: String? = null
    ): WorldDropRecord? {
        val fx = sin(yawRad)
        val fz = -cos(yawRad)
        val rawX = playerX + fx * 0.95f
        val rawZ = playerZ + fz * 0.95f
        val (dx, dz) = findSafePositionNear(rawX, rawZ, playerRadius = 0.18f, playerHeight = 0.35f, y = 0f)
        val rec = mapManager?.recordWorldDrop(
            level = currentLevel,
            floor = currentFloor,
            x = dx,
            z = dz,
            itemType = itemType,
            count = count,
            batteryPct = batteryPct,
            customId = customId
        ) ?: return null
        val chunk = getChunkAtWorld(dx, dz) ?: return rec
        synchronized(chunk) {
            chunk.props.removeAll { it.dropId == rec.id }
            injectDroppedItemIntoChunk(chunk, rec)
            chunk.rebuildColliders()
        }
        rebuildChunkMeshAsync(chunk)
        return rec
    }

    fun removeDroppedItem(prop: WorldProp): Boolean {
        val dropId = prop.dropId
        if (dropId != null) {
            mapManager?.removeWorldDrop(currentLevel, dropId)
        }
        return removeProp(prop)
    }

    private fun injectCorpseBackpackIntoChunk(chunk: Chunk, rec: CorpseRecord) {
        val box = AABB.fromCenter(rec.backpackX, 0f, rec.backpackZ, 0.48f, 0.42f, 0.44f)
        chunk.props.add(
            WorldProp(
                id = placedIdGen.getAndIncrement(),
                chunkKey = chunk.key,
                aabb = box,
                type = PropType.CORPSE_BACKPACK,
                label = "Mochila de cadáver",
                isSolid = false,
                isDismantlable = false,
                corpseId = rec.id,
                isOpened = mapManager?.isContainerOpened(chunk.level, rec.id) == true,
                isLooted = mapManager?.isContainerLooted(chunk.level, rec.id) == true
            )
        )
    }

    private fun injectDroppedItemIntoChunk(chunk: Chunk, rec: WorldDropRecord) {
        val box = AABB.fromCenter(rec.x, 0f, rec.z, 0.34f, 0.28f, 0.34f)
        val label = if (rec.count > 1) "${rec.itemType.displayName} ×${rec.count}" else rec.itemType.displayName
        chunk.props.add(
            WorldProp(
                id = placedIdGen.getAndIncrement(),
                chunkKey = chunk.key,
                aabb = box,
                type = PropType.DROPPED_ITEM,
                label = label,
                isSolid = false,
                isDismantlable = false,
                pickupItem = rec.itemType,
                pickupCount = rec.count,
                pickupBatteryPct = rec.batteryPct,
                dropId = rec.id
            )
        )
    }

    fun placeChalkMark(
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        onWall: Boolean,
        customId: String? = null,
        floor: Int = currentFloor,
        nx: Float = if (onWall) kotlin.math.sin(yawRad) else 0f,
        ny: Float = if (onWall) 0f else 1f,
        nz: Float = if (onWall) kotlin.math.cos(yawRad) else 0f,
        rotDeg: Float = Math.toDegrees(yawRad.toDouble()).toFloat(),
        stickerId: String = com.backrooms.vhs.game.ChalkStickerKind.ARROW.id,
        colorId: String = com.backrooms.vhs.game.ChalkColorKind.YELLOW.id,
        text: String = ""
    ): com.backrooms.vhs.game.ChalkMark? {
        val mm = mapManager ?: return null
        val id = customId ?: "chk_${System.currentTimeMillis()}_${placedIdGen.getAndIncrement()}"
        val mark = com.backrooms.vhs.game.ChalkMark(
            id = id,
            x = x,
            y = y,
            z = z,
            yawRad = yawRad,
            onWall = onWall,
            floor = floor,
            nx = nx,
            ny = ny,
            nz = nz,
            rotDeg = rotDeg,
            stickerId = stickerId,
            colorId = colorId,
            text = text.trim().take(22)
        )
        mm.addChalkMark(currentLevel, mark)
        return mark
    }

    fun applyRemoteChalkMark(
        level: LevelType,
        id: String,
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        onWall: Boolean,
        floor: Int = 0,
        nx: Float = if (onWall) kotlin.math.sin(yawRad) else 0f,
        ny: Float = if (onWall) 0f else 1f,
        nz: Float = if (onWall) kotlin.math.cos(yawRad) else 0f,
        rotDeg: Float = Math.toDegrees(yawRad.toDouble()).toFloat(),
        stickerId: String = com.backrooms.vhs.game.ChalkStickerKind.ARROW.id,
        colorId: String = com.backrooms.vhs.game.ChalkColorKind.YELLOW.id,
        text: String = ""
    ) {
        val mm = mapManager ?: return
        mm.addChalkMark(
            level,
            com.backrooms.vhs.game.ChalkMark(
                id = id,
                x = x,
                y = y,
                z = z,
                yawRad = yawRad,
                onWall = onWall,
                floor = floor,
                nx = nx,
                ny = ny,
                nz = nz,
                rotDeg = rotDeg,
                stickerId = stickerId,
                colorId = colorId,
                text = text.trim().take(22)
            )
        )
    }

    /**
     * Applies a deterministic narrative TrailEvent to [chunk] AFTER colliders and border
     * openings are built. Injects procedural chalk marks, lore note, optional NPC explorer
     * corpse backpack (never for real players), broken barricade, and small bonus drops.
     */
    private fun applyTrailEventToChunk(chunk: Chunk, gen: WorldGenerator, mm: ExplorationMapManager?) {
        val out = TrailEventGenerator.generateForChunk(
            worldSeed = currentSeed,
            chunk = chunk,
            level0Gen = gen.level0Gen,
            level1Gen = gen.level1Gen
        ) ?: return

        chunk.proceduralChalkMarks.addAll(out.marks)
        out.loreNote?.let { chunk.proceduralLoreNotes.add(it) }

        var addedSolidProp = false
        out.npcCorpse?.let { spec ->
            mm?.getOrInitWorldContainerSlots(chunk.level, spec.corpseId, spec.loot)
            // Record the fallen NPC explorer body pose so BackroomsRenderer draws the worn/torn hazmat corpse
            chunk.proceduralNpcCorpses.add(
                NpcCorpseRenderPose(
                    corpseId = spec.corpseId,
                    x = spec.x,
                    y = 0f,
                    z = spec.z,
                    yawRad = spec.yawRad,
                    floor = chunk.floor
                )
            )
            // Place the lootable explorer backpack ~0.58m beside the fallen body (verified wall-free)
            val sideX = kotlin.math.cos(spec.yawRad.toDouble()).toFloat()
            val sideZ = kotlin.math.sin(spec.yawRad.toDouble()).toFloat()
            val candA = Pair(spec.x + sideX * 0.58f, spec.z + sideZ * 0.58f)
            val candB = Pair(spec.x - sideX * 0.58f, spec.z - sideZ * 0.58f)
            fun isClearOfWalls(px: Float, pz: Float): Boolean {
                val pad = 0.28f
                for (w in chunk.wallColliders) {
                    if (w.maxY - w.minY < 0.8f) continue
                    if (px + pad > w.minX && px - pad < w.maxX && pz + pad > w.minZ && pz - pad < w.maxZ) return false
                }
                return true
            }
            val (bpX, bpZ) = when {
                isClearOfWalls(candA.first, candA.second) -> candA
                isClearOfWalls(candB.first, candB.second) -> candB
                else -> Pair(spec.x + 0.30f, spec.z + 0.24f)
            }
            val box = AABB.fromCenter(bpX, 0f, bpZ, 0.50f, 0.44f, 0.46f)
            chunk.props.add(
                WorldProp(
                    id = placedIdGen.getAndIncrement(),
                    chunkKey = chunk.key,
                    aabb = box,
                    type = PropType.CORPSE_BACKPACK,
                    label = "Mochila de explorador",
                    isSolid = false,
                    isDismantlable = false,
                    corpseId = spec.corpseId,
                    isNpcExplorerCorpse = true,
                    isOpened = mm?.isContainerOpened(chunk.level, spec.corpseId) == true,
                    isLooted = mm?.isContainerLooted(chunk.level, spec.corpseId) == true,
                    isInspectedEmpty = mm?.isContainerInspectedEmpty(chunk.level, spec.corpseId) == true
                )
            )
        }

        out.brokenBarricadePos?.let { (bx, bz) ->
            val pid = "trail_bar_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}"
            if (mm?.isPropDismantled(chunk.level, pid) != true) {
                val box = BuildModeManager.computeFootprintAabb(PropType.WOOD_BARRICADE, bx, bz, true)
                chunk.props.add(
                    WorldProp(
                        id = placedIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = box,
                        type = PropType.WOOD_BARRICADE,
                        label = "Barricada rota",
                        dismantleItem = ItemType.WOOD_PLANK,
                        dismantleAmount = 1,
                        dismantleTime = 1.1f,
                        isSolid = true,
                        isDismantlable = true,
                        alongX = true,
                        persistentPropId = pid,
                        hitPoints = 1
                    )
                )
                addedSolidProp = true
            }
        }

        out.bonusDrops.forEachIndexed { idx, (itemType, dx, dz) ->
            val dropPid = "trail_drop_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_$idx"
            if (mm?.isContainerLooted(chunk.level, dropPid) != true) {
                val box = AABB.fromCenter(dx, 0f, dz, 0.34f, 0.28f, 0.34f)
                chunk.props.add(
                    WorldProp(
                        id = placedIdGen.getAndIncrement(),
                        chunkKey = chunk.key,
                        aabb = box,
                        type = PropType.DROPPED_ITEM,
                        label = itemType.displayName,
                        isSolid = false,
                        isDismantlable = false,
                        pickupItem = itemType,
                        pickupCount = 1,
                        persistentPropId = dropPid,
                        dropId = dropPid
                    )
                )
            }
        }

        if (addedSolidProp) {
            chunk.rebuildColliders()
        }
    }

    fun getAllVisibleChalkMarks(): List<ChalkMark> {
        val out = ArrayList<ChalkMark>(64)
        mapManager?.getChalkMarks(currentLevel)?.let { list ->
            for (m in list) {
                if (m.floor == currentFloor) out.add(m)
            }
        }
        for (c in chunks.values) {
            if (c.isPortalPreview || c.level != currentLevel || c.floor != currentFloor) continue
            synchronized(c) {
                if (c.proceduralChalkMarks.isNotEmpty()) {
                    out.addAll(c.proceduralChalkMarks)
                }
            }
        }
        return out
    }

    fun getAllVisibleWorldNotes(): List<WorldNote> {
        val out = ArrayList<WorldNote>(32)
        mapManager?.getWorldNotes(currentLevel)?.let { list ->
            for (n in list) {
                if (n.floor == currentFloor) out.add(n)
            }
        }
        for (c in chunks.values) {
            if (c.isPortalPreview || c.level != currentLevel || c.floor != currentFloor) continue
            synchronized(c) {
                if (c.proceduralLoreNotes.isNotEmpty()) {
                    out.addAll(c.proceduralLoreNotes)
                }
            }
        }
        return out
    }

    fun getAllVisibleNpcCorpses(): List<NpcCorpseRenderPose> {
        val out = ArrayList<NpcCorpseRenderPose>(8)
        for (c in chunks.values) {
            if (c.isPortalPreview || c.level != currentLevel || c.floor != currentFloor) continue
            synchronized(c) {
                if (c.proceduralNpcCorpses.isNotEmpty()) {
                    out.addAll(c.proceduralNpcCorpses)
                }
            }
        }
        return out
    }

    fun placePlayerNote(
        x: Float,
        y: Float,
        z: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        rotDeg: Float,
        text: String,
        authorTag: String,
        customId: String? = null,
        floor: Int = currentFloor,
        createdAtMs: Long = System.currentTimeMillis()
    ): WorldNote? {
        val mm = mapManager ?: return null
        val cleanText = NoteSanitizer.sanitize(text)
        if (cleanText.isBlank()) return null
        val id = customId ?: "note_${System.currentTimeMillis()}_${placedIdGen.getAndIncrement()}"
        val note = WorldNote(
            id = id,
            levelId = currentLevel.id,
            floor = floor,
            x = x,
            y = y,
            z = z,
            nx = nx,
            ny = ny,
            nz = nz,
            rotDeg = rotDeg,
            text = cleanText,
            authorTag = authorTag.trim().take(20),
            isLore = false,
            createdAt = createdAtMs
        )
        val ok = mm.addWorldNote(currentLevel, note, enforceChunkCap = true, addAutoMapMarker = true)
        return if (ok) note else null
    }

    fun applyRemoteWorldNote(level: LevelType, note: WorldNote) {
        mapManager?.addWorldNote(level, note, enforceChunkCap = false, addAutoMapMarker = false)
    }

    fun removePlayerNote(level: LevelType, noteId: String): WorldNote? {
        return mapManager?.removeWorldNote(level, noteId)
    }

    /**
     * Ray/cone targeting helper for 3D WorldNotes so aiming at any note shows "LEER NOTA" (E).
     */
    fun findTargetedWorldNote(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        dirX: Float,
        dirY: Float,
        dirZ: Float,
        maxDist: Float = 3.2f
    ): WorldNote? {
        val notes = getAllVisibleWorldNotes()
        if (notes.isEmpty()) return null
        var best: WorldNote? = null
        var bestScore = Float.MAX_VALUE
        for (n in notes) {
            val vx = n.x - eyeX
            val vy = n.y - eyeY
            val vz = n.z - eyeZ
            val proj = vx * dirX + vy * dirY + vz * dirZ
            if (proj < 0.15f || proj > maxDist) continue
            val px = vx - dirX * proj
            val py = vy - dirY * proj
            val pz = vz - dirZ * proj
            val perpSq = px * px + py * py + pz * pz
            // Allow generous pick radius (~0.34m) for small 0.28m paper sheet
            if (perpSq <= 0.34f * 0.34f) {
                val score = proj + perpSq * 2.5f
                if (score < bestScore) {
                    bestScore = score
                    best = n
                }
            }
        }
        return best
    }

    fun getFurnitureSurfaceBoxesNear(x: Float, z: Float, margin: Float = 4.0f, out: MutableList<AABB>) {
        out.clear()
        val minCx = Chunk.worldToChunkCoord(x - margin)
        val maxCx = Chunk.worldToChunkCoord(x + margin)
        val minCz = Chunk.worldToChunkCoord(z - margin)
        val maxCz = Chunk.worldToChunkCoord(z + margin)
        for (cx in minCx..maxCx) {
            for (cz in minCz..maxCz) {
                val chunk = chunks[activeKey(cx, cz)] ?: continue
                synchronized(chunk) {
                    for (p in chunk.props) {
                        when (p.type) {
                            PropType.OFFICE_DESK,
                            PropType.CRT_DESK,
                            PropType.CRAFTING_BENCH,
                            PropType.STORAGE_CRATE,
                            PropType.SUPPLY_CACHE,
                            PropType.FILING_CABINET,
                            PropType.METAL_LOCKER,
                            PropType.METAL_SHELF,
                            PropType.SUPPLY_SHELF -> {
                                val dx = p.aabb.centerX - x
                                val dz = p.aabb.centerZ - z
                                if (dx * dx + dz * dz <= (margin + 2.0f) * (margin + 2.0f)) {
                                    out.add(p.aabb)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun segmentIntersectsAabb2D(
        ax: Float,
        az: Float,
        bx: Float,
        bz: Float,
        box: AABB
    ): Boolean {
        var tMin = 0f
        var tMax = 1f
        val dx = bx - ax
        val dz = bz - az

        if (kotlin.math.abs(dx) < 1e-6f) {
            if (ax < box.minX || ax > box.maxX) return false
        } else {
            var t1 = (box.minX - ax) / dx
            var t2 = (box.maxX - ax) / dx
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = maxOf(tMin, t1)
            tMax = minOf(tMax, t2)
            if (tMin > tMax) return false
        }

        if (kotlin.math.abs(dz) < 1e-6f) {
            if (az < box.minZ || az > box.maxZ) return false
        } else {
            var t1 = (box.minZ - az) / dz
            var t2 = (box.maxZ - az) / dz
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = maxOf(tMin, t1)
            tMax = minOf(tMax, t2)
            if (tMin > tMax) return false
        }
        return true
    }

    fun isPositionBlocked(
        x: Float,
        z: Float,
        y: Float = 0f,
        playerRadius: Float = 0.28f,
        playerHeight: Float = 1.72f,
        colliders: List<AABB>
    ): Boolean {
        val box = AABB(
            minX = x - playerRadius,
            minY = y + 0.05f,
            minZ = z - playerRadius,
            maxX = x + playerRadius,
            maxY = y + playerHeight,
            maxZ = z + playerRadius
        )
        for (i in colliders.indices) {
            if (colliders[i].intersects(box)) return true
        }
        return false
    }

    /**
     * Checks if (targetX, targetZ) overlaps any solid collider (bed, locker, prop, door, wall).
     * If blocked, teleports/nudges cleanly to the closest unobstructed side spot without crossing walls.
     */
    fun findSafePositionNear(
        targetX: Float,
        targetZ: Float,
        playerRadius: Float = 0.28f,
        playerHeight: Float = 1.72f,
        y: Float = 0f,
        collidersHint: List<AABB>? = null
    ): Pair<Float, Float> {
        val colliders = collidersHint ?: ArrayList<AABB>(64).also {
            getCollidersNear(targetX, targetZ, 4.2f, it)
        }
        if (colliders.isEmpty()) return Pair(targetX, targetZ)

        if (!isPositionBlocked(targetX, targetZ, y, playerRadius, playerHeight, colliders)) {
            return Pair(targetX, targetZ)
        }

        // Gather broader collider set if hint radius was tight, plus wall colliders to avoid crossing walls
        val wideColliders = ArrayList<AABB>(96)
        getCollidersNear(targetX, targetZ, 4.5f, wideColliders)
        val checkColliders = if (wideColliders.isNotEmpty()) wideColliders else colliders
        val wallColliders = ArrayList<AABB>(48)
        getWallCollidersNear(targetX, targetZ, 4.5f, wallColliders)

        val safePad = playerRadius + 0.06f

        fun isClear(px: Float, pz: Float): Boolean {
            return !isPositionBlocked(px, pz, y, safePad, playerHeight, checkColliders)
        }

        fun crossesWall(px: Float, pz: Float): Boolean {
            if (isEdgeBlockedByDiagWall(targetX, targetZ, px, pz)) return true
            for (i in wallColliders.indices) {
                val w = wallColliders[i]
                // Ignore a wall only if the origin itself is already embedded inside that wall
                val originInWall = targetX >= w.minX - 0.02f && targetX <= w.maxX + 0.02f &&
                    targetZ >= w.minZ - 0.02f && targetZ <= w.maxZ + 0.02f
                if (!originInWall && segmentIntersectsAabb2D(targetX, targetZ, px, pz, w)) {
                    return true
                }
            }
            return false
        }

        var bestSameRoom: Pair<Float, Float>? = null
        var bestSameRoomDistSq = Float.MAX_VALUE
        var bestFallback: Pair<Float, Float>? = null
        var bestFallbackDistSq = Float.MAX_VALUE

        fun consider(px: Float, pz: Float) {
            if (!isClear(px, pz)) return
            val dx = px - targetX
            val dz = pz - targetZ
            val dSq = dx * dx + dz * dz
            if (!crossesWall(px, pz)) {
                if (dSq < bestSameRoomDistSq) {
                    bestSameRoomDistSq = dSq
                    bestSameRoom = Pair(px, pz)
                }
            } else if (dSq < bestFallbackDistSq) {
                bestFallbackDistSq = dSq
                bestFallback = Pair(px, pz)
            }
        }

        // 1. Direct side offsets right outside any overlapping prop/structure (locker, bed, crate, etc.)
        val originBox = AABB(
            targetX - playerRadius, y + 0.05f, targetZ - playerRadius,
            targetX + playerRadius, y + playerHeight, targetZ + playerRadius
        )
        val sideMargin = safePad + 0.14f
        for (i in checkColliders.indices) {
            val c = checkColliders[i]
            if (!c.intersects(originBox)) continue
            val cx = c.centerX
            val cz = c.centerZ
            consider(c.minX - sideMargin, cz)
            consider(c.maxX + sideMargin, cz)
            consider(cx, c.minZ - sideMargin)
            consider(cx, c.maxZ + sideMargin)
            consider(c.minX - sideMargin, c.minZ - sideMargin)
            consider(c.maxX + sideMargin, c.minZ - sideMargin)
            consider(c.minX - sideMargin, c.maxZ + sideMargin)
            consider(c.maxX + sideMargin, c.maxZ + sideMargin)
        }
        bestSameRoom?.let { return it }

        // 2. Concentric ring search around blocked coordinates
        val radii = floatArrayOf(0.55f, 0.90f, 1.25f, 1.65f, 2.15f, 2.75f, 3.45f)
        val angles = 12
        for (rad in radii) {
            for (k in 0 until angles) {
                val theta = (k * (2.0 * Math.PI / angles)).toFloat()
                val px = targetX + kotlin.math.cos(theta) * rad
                val pz = targetZ + kotlin.math.sin(theta) * rad
                consider(px, pz)
            }
            bestSameRoom?.let { return it }
        }

        return bestFallback ?: getRawSafeSpawnPoint()
    }

    fun findNearestCotOrSpawn(x: Float, z: Float): Pair<Float, Float> {
        var bestDist = Float.MAX_VALUE
        var bestProp: WorldProp? = null
        for (chunk in chunks.values) {
            if (chunk.isPortalPreview) continue
            synchronized(chunk) {
                for (p in chunk.props) {
                    if (p.type == PropType.COT_BED || p.isCrtDesk) {
                        val dx = p.aabb.centerX - x
                        val dz = p.aabb.centerZ - z
                        val d = dx * dx + dz * dz
                        if (d < bestDist) {
                            bestDist = d
                            bestProp = p
                        }
                    }
                }
            }
        }
        val chosen = bestProp
        if (chosen != null) {
            return findSafePositionNear(chosen.aabb.centerX, chosen.aabb.centerZ)
        }
        return getSafeSpawnPoint()
    }

    fun getChunkZoneAt(x: Float, z: Float): Level0Zone {
        val c = getChunkAtWorld(x, z)
        return c?.level0Zone ?: Level0Zone.LIMINAL
    }

    private fun injectStructureIntoChunk(chunk: Chunk, rec: PlacedStructureRecord) {
        val box: AABB
        val label: String
        val dismItem: ItemType?
        val isSolid: Boolean
        var isCrt = false
        var isHide = false
        var hitPoints = 3
        when (rec.type) {
            PropType.WALL_PANEL -> {
                box = BuildModeManager.computeFootprintAabb(PropType.WALL_PANEL, rec.x, rec.z, rec.alongX)
                label = "Pared Modular"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
                hitPoints = 8
                syncArchitectureEdge(rec.x, rec.z, rec.alongX, WallType.SOLID)
            }

            PropType.DOOR_WALL -> {
                box = BuildModeManager.computeFootprintAabb(PropType.DOOR_WALL, rec.x, rec.z, rec.alongX)
                label = "Pared c/ Puerta"
                dismItem = ItemType.WOOD_PLANK
                isSolid = false // Split into flanking jamb colliders inside Chunk.rebuildColliders()
                hitPoints = 6
                syncArchitectureEdge(rec.x, rec.z, rec.alongX, WallType.DOORWAY)
                val doorId = "bdoor_${rec.id}"
                if (chunk.doors.none { it.id == doorId }) {
                    val savedOpen = mapManager?.getSavedDoorOpen(chunk.level, doorId) ?: false
                    val halfDoor = DoorInstance.DOOR_WIDTH * 0.5f
                    val hingeX = if (rec.alongX) rec.x - halfDoor else rec.x
                    val hingeZ = if (rec.alongX) rec.z else rec.z - halfDoor
                    val gx = Chunk.worldToCellCoord(rec.x)
                    val gz = Chunk.worldToCellCoord(rec.z)
                    chunk.doors.add(
                        DoorInstance(
                            id = doorId,
                            chunkKey = chunk.key,
                            gx = gx,
                            gz = gz,
                            hingeX = hingeX,
                            hingeZ = hingeZ,
                            horizontal = rec.alongX,
                            isMetal = false,
                            swingSign = 1f,
                            isOpen = savedOpen,
                            openAngleRad = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f,
                            targetAngleRad = if (savedOpen) DoorInstance.OPEN_ANGLE_RAD else 0f
                        )
                    )
                }
            }

            PropType.COT_BED -> {
                box = BuildModeManager.computeFootprintAabb(PropType.COT_BED, rec.x, rec.z, rec.alongX)
                label = "Catre de Refugio"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
                isHide = true
            }

            PropType.WOOD_BARRICADE -> {
                box = BuildModeManager.computeFootprintAabb(PropType.WOOD_BARRICADE, rec.x, rec.z, rec.alongX)
                label = "Barricada Alta"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
                hitPoints = 4
            }

            PropType.STABLE_LAMP -> {
                box = BuildModeManager.computeFootprintAabb(PropType.STABLE_LAMP, rec.x, rec.z, rec.alongX)
                label = "Lámpara Estable"
                dismItem = ItemType.WIRE_PART
                isSolid = true
                chunk.lamps.add(
                    LampNode(
                        x = rec.x, y = 1.42f, z = rec.z,
                        r = 0.86f, g = 0.96f, b = 0.90f,
                        radius = 14.5f, intensity = 1.35f,
                        phase = 0f, speed = 0f,
                        isRedAnomaly = false, isStableRefuge = true,
                        flareScale = 0.95f
                    )
                )
            }

            PropType.CRAFTING_BENCH -> {
                box = BuildModeManager.computeFootprintAabb(PropType.CRAFTING_BENCH, rec.x, rec.z, rec.alongX)
                label = "Mesa de Crafteo"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
            }

            PropType.CRT_DESK -> {
                box = BuildModeManager.computeFootprintAabb(PropType.CRT_DESK, rec.x, rec.z, rec.alongX)
                label = "Escritorio CRT"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
                isCrt = true
                chunk.lamps.add(
                    LampNode(
                        x = rec.x, y = 1.05f, z = rec.z + 0.15f,
                        r = 0.56f, g = 0.98f, b = 0.76f,
                        radius = 5.5f, intensity = 0.72f,
                        phase = 0f, speed = 0.8f,
                        isStableRefuge = true, flareScale = 0.36f
                    )
                )
            }

            PropType.STORAGE_CRATE -> {
                box = BuildModeManager.computeFootprintAabb(PropType.STORAGE_CRATE, rec.x, rec.z, rec.alongX)
                label = "Caja de Base"
                dismItem = ItemType.WOOD_PLANK
                isSolid = true
            }

            PropType.MAP_BEACON -> {
                box = BuildModeManager.computeFootprintAabb(PropType.MAP_BEACON, rec.x, rec.z, rec.alongX)
                label = "Baliza de Cinta"
                dismItem = ItemType.DUCT_TAPE
                isSolid = false
                chunk.lamps.add(
                    LampNode(
                        x = rec.x, y = 0.36f, z = rec.z,
                        r = 0.98f, g = 0.78f, b = 0.38f,
                        radius = 5.5f, intensity = 0.95f,
                        phase = 0f, speed = 1.4f,
                        isRedAnomaly = false, isStableRefuge = false,
                        flareScale = 0.62f, isBeacon = true
                    )
                )
            }

            else -> return
        }

        val isBed = rec.type == PropType.COT_BED
        val bedYaw = if (rec.alongX) (Math.PI / 2.0).toFloat() else Math.PI.toFloat()
        chunk.props.add(
            WorldProp(
                id = placedIdGen.getAndIncrement(),
                chunkKey = chunk.key,
                aabb = box,
                type = rec.type,
                label = label,
                dismantleItem = dismItem,
                dismantleAmount = 1,
                dismantleTime = 1.3f,
                isSolid = isSolid,
                isDismantlable = true,
                alongX = rec.alongX,
                isPlayerStructure = true,
                structureId = rec.id,
                isHideSpot = isHide,
                isCrtDesk = isCrt,
                hitPoints = hitPoints,
                rotYDeg = rec.rotYDeg,
                seatPosture = if (isBed) com.backrooms.vhs.game.FurniturePosture.LYING else com.backrooms.vhs.game.FurniturePosture.NONE,
                seatX = box.centerX,
                seatY = if (isBed) 0.54f else 0f,
                seatZ = box.centerZ,
                seatYawRad = if (isBed) bedYaw else 0f
            )
        )
    }

    private fun rebuildChunkMeshAsync(chunk: Chunk) {
        val epoch = generationEpoch
        worker.execute {
            if (generationEpoch == epoch) {
                val batches = synchronized(chunk) { MeshBuilder.buildChunkMeshes(chunk) }
                chunk.cpuBatches = batches
                chunk.dirtyMesh = true
            }
        }
    }

    fun isInDarkZone(x: Float, z: Float): Boolean {
        val cell = getCellGlobal(Chunk.worldToCellCoord(x), Chunk.worldToCellCoord(z)) ?: return false
        return cell.isDarkZone && mapManager?.isNearSafeLamp(currentLevel, x, z, 12.0f) != true
    }

    data class ChunkNavDoor(val id: String, val mx: Float, val mz: Float, val open: Boolean)

    data class ChunkNavSnapshot(
        val levelId: Int,
        val floor: Int,
        val chunkX: Int,
        val chunkZ: Int,
        val maskBytes: ByteArray,
        val doors: List<ChunkNavDoor>
    )

    fun exportChunkNavGrid(cx: Int, cz: Int): ChunkNavSnapshot? {
        val chunk = chunks[activeKey(cx, cz)] ?: return null
        if (chunk.isPortalPreview) return null
        val cs = Chunk.CELL_SIZE
        val bytes = ByteArray(Chunk.CHUNK_SIZE * Chunk.CHUNK_SIZE)
        val doorList = ArrayList<ChunkNavDoor>()
        val isChunkSafe = chunk.level0Zone == Level0Zone.SAFE
        val baseGx = cx * Chunk.CHUNK_SIZE
        val baseGz = cz * Chunk.CHUNK_SIZE

        fun isPassable(w: WallType): Boolean = w == WallType.OPEN || w == WallType.DOORWAY

        synchronized(chunk) {
            for (lz in 0 until Chunk.CHUNK_SIZE) {
                for (lx in 0 until Chunk.CHUNK_SIZE) {
                    val cell = chunk.cells[lx][lz]
                    var mask = 0
                    val ax = (baseGx + lx + 0.5f) * cs
                    val az = (baseGz + lz + 0.5f) * cs
                    if (!isPassable(cell.north) || isEdgeBlockedByDiagWall(ax, az, ax, az - cs)) mask = mask or 1
                    if (!isPassable(cell.south) || isEdgeBlockedByDiagWall(ax, az, ax, az + cs)) mask = mask or 2
                    if (!isPassable(cell.east) || isEdgeBlockedByDiagWall(ax, az, ax + cs, az)) mask = mask or 4
                    if (!isPassable(cell.west) || isEdgeBlockedByDiagWall(ax, az, ax - cs, az)) mask = mask or 8
                    if (isChunkSafe || mapManager?.isNearSafeLamp(currentLevel, ax, az, 9.5f) == true) mask = mask or 16
                    bytes[lz * Chunk.CHUNK_SIZE + lx] = mask.toByte()
                }
            }
            for (door in chunk.doors) {
                if (doorList.size >= 32) break
                val mx = if (door.horizontal) door.hingeX + door.width * 0.5f else door.hingeX
                val mz = if (door.horizontal) door.hingeZ else door.hingeZ + door.width * 0.5f
                doorList.add(ChunkNavDoor(door.id, mx, mz, door.isOpen))
            }
        }
        return ChunkNavSnapshot(
            levelId = chunk.level.id,
            floor = chunk.floor,
            chunkX = cx,
            chunkZ = cz,
            maskBytes = bytes,
            doors = doorList
        )
    }

    private fun getRawSafeSpawnPoint(): Pair<Float, Float> {
        return if (currentLevel == LevelType.LEVEL_0) {
            Pair(8.0f * Chunk.CELL_SIZE, 8.0f * Chunk.CELL_SIZE)
        } else {
            Pair(7.5f * Chunk.CELL_SIZE, 8.2f * Chunk.CELL_SIZE)
        }
    }

    fun getSafeSpawnPoint(): Pair<Float, Float> {
        val (rx, rz) = getRawSafeSpawnPoint()
        return findSafePositionNear(rx, rz)
    }

    fun shutdown() {
        mapManager?.flushSave()
        worker.shutdownNow()
    }
}
