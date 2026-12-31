package com.backrooms.vhs.world

import com.backrooms.vhs.game.ChalkColorKind
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.ChalkStickerKind
import com.backrooms.vhs.game.ItemStack
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.WorldNote
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

enum class TrailEventType(val id: String) {
    SHELTER_TRAIL("shelter_trail"),
    NPC_CORPSE_TRAIL("npc_corpse_trail"),
    MISDIRECTION_TRAIL("misdirection_trail"),
    EXIT_ECHO_TRAIL("exit_echo_trail")
}

data class TrailTemplate(
    val id: String,
    val type: TrailEventType,
    val levels: Set<Int>,
    val floors: Set<Int> = setOf(-1, 0, 1),
    val steps: List<String>, // e.g. "arrow:white", "alert:yellow", "x:red", "shelter:yellow", "exit:white", "dot:red"
    val noteChance: Double,
    val texts: List<String>
)

data class NpcExplorerCorpseSpec(
    val corpseId: String,
    val x: Float,
    val z: Float,
    val yawRad: Float,
    val loot: List<ItemStack>
)

data class TrailEventOutput(
    val type: TrailEventType,
    val templateId: String,
    val marks: List<ChalkMark>,
    val loreNote: WorldNote?,
    val npcCorpse: NpcExplorerCorpseSpec? = null,
    val bonusDrops: List<Triple<ItemType, Float, Float>> = emptyList(),
    val brokenBarricadePos: Pair<Float, Float>? = null
)

/**
 * Deterministic post-chunk narrative TrailEvent generator.
 * Always runs AFTER chunk wall layout & shared border openings (`getSharedBorder`) are resolved,
 * tracing walkable BFS paths (2–4 rooms / ~15–35 m) backward from real POIs so no arrow ever
 * points into a solid wall or leads to a nonexistent destination.
 *
 * Strictly NEVER generates trails, arrows, or notes for real player corpses.
 */
object TrailEventGenerator {

    val trailTemplates: List<TrailTemplate> = listOf(
        TrailTemplate(
            id = "n0_loop_warning",
            type = TrailEventType.MISDIRECTION_TRAIL,
            levels = setOf(0),
            floors = setOf(0),
            steps = listOf("arrow:white", "arrow:white", "arrow:white", "x:red"),
            noteChance = 0.65,
            texts = listOf(
                "Pensé que las flechas llevaban a la salida. Volví al mismo escritorio con la taza rota. No sigas la tiza blanca.",
                "Dejé marcas en cada esquina y sigo escuchando el mismo zumbido."
            )
        ),
        TrailTemplate(
            id = "n1_shelter_hint",
            type = TrailEventType.SHELTER_TRAIL,
            levels = setOf(1),
            floors = setOf(0, 1),
            steps = listOf("arrow:white", "arrow:white", "shelter:yellow"),
            noteChance = 0.60,
            texts = listOf(
                "Dejé cinta y agua detrás de la puerta. Cuando parpadeen las luces no abras aunque escuches voces.",
                "Aquí arriba es más seco. Si bajas al -1 lleva pilas de sobra."
            )
        ),
        TrailTemplate(
            id = "n1_explorer_down",
            type = TrailEventType.NPC_CORPSE_TRAIL,
            levels = setOf(1),
            floors = setOf(0, -1),
            steps = listOf("arrow:white", "alert:yellow", "arrow:red", "dot:red"),
            noteChance = 0.85,
            texts = listOf(
                "Se apagó la lámpara justo al bajar. Escuché patas en el agua. Si alguien lee esto, la pila de repuesto está en mi mochila.",
                "No corras por el estacionamiento cuando se corta la luz."
            )
        ),
        TrailTemplate(
            id = "imitation_warning",
            type = TrailEventType.MISDIRECTION_TRAIL,
            levels = setOf(0, 1),
            floors = setOf(-1, 0, 1),
            steps = listOf("arrow:white", "exit:white", "alert:red"),
            noteChance = 0.50,
            texts = listOf(
                "Aquello también imita las marcas.",
                "Si ves una salida pintada donde antes había un muro, da la vuelta."
            )
        ),
        TrailTemplate(
            id = "n0_explorer_rare",
            type = TrailEventType.NPC_CORPSE_TRAIL,
            levels = setOf(0),
            floors = setOf(0),
            steps = listOf("arrow:white", "alert:yellow", "x:red", "dot:red"),
            noteChance = 0.80,
            texts = listOf(
                "Llevo horas buscando las escaleras. Dejo mi lámpara casi descargada junto a la mochila.",
                "No rompas muebles aquí; el ruido atrae algo detrás del papel tapiz."
            )
        ),
        TrailTemplate(
            id = "exit_echo_n0",
            type = TrailEventType.EXIT_ECHO_TRAIL,
            levels = setOf(0),
            floors = setOf(0),
            steps = listOf("arrow:white", "exit:white"),
            noteChance = 0.25,
            texts = listOf(
                "El olor cambia a concreto húmedo más adelante. Las escaleras están cerca.",
                "Si encuentras esta marca, ya casi sales del Nivel 0."
            )
        ),
        TrailTemplate(
            id = "exit_echo_n1",
            type = TrailEventType.EXIT_ECHO_TRAIL,
            levels = setOf(1),
            floors = setOf(-1, 0, 1),
            steps = listOf("arrow:white", "arrow:white", "exit:white"),
            noteChance = 0.25,
            texts = listOf(
                "Rampa y escalera del estacionamiento a pocos metros. Revisa tu batería antes de bajar.",
                "Marca vieja hacia la escalera de piso. Escucha bien antes de cruzar."
            )
        )
    )

    private fun hashSeed(worldSeed: Long, levelId: Int, floor: Int, cx: Int, cz: Int, salt: Long = 0x54524149L): Long {
        var h = worldSeed xor salt
        h = (h * 6364136223846793005L) + levelId.toLong() * 1442695040888963407L
        h = (h xor (h ushr 29)) + floor.toLong() * 0x9E3779B97F4A7C15UL.toLong()
        h = (h xor (h ushr 27)) + ((cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL))
        return h xor (h ushr 31)
    }

    /**
     * Generates at most ONE coherent TrailEvent for [chunk] after its colliders and border
     * openings are fully built. Returns null for spawn chunk or chunks without a qualifying POI.
     */
    fun generateForChunk(
        worldSeed: Long,
        chunk: Chunk,
        level0Gen: Level0WorldGenerator?,
        level1Gen: Level1WorldGenerator?
    ): TrailEventOutput? {
        if (chunk.isPortalPreview) return null
        if (chunk.level != LevelType.LEVEL_0 && chunk.level != LevelType.LEVEL_1) return null
        // Never hand out free trails in the spawn chunk (0, 0)
        if (chunk.chunkX == 0 && chunk.chunkZ == 0) return null

        val rng = Random(hashSeed(worldSeed, chunk.level.id, chunk.floor, chunk.chunkX, chunk.chunkZ))
        val distFromOrigin = hypot(chunk.chunkX.toDouble(), chunk.chunkZ.toDouble())

        // 1. Exit / Stair Echo Trail (2–3 faded distant marks near real exit or Level 1 PARKING stairs)
        val exitAnchor = findExitOrStairAnchor(chunk, level0Gen, level1Gen)
        if (exitAnchor != null && rng.nextDouble() < 0.72) {
            val tpl = trailTemplates.first {
                it.type == TrailEventType.EXIT_ECHO_TRAIL && chunk.level.id in it.levels
            }
            return buildTrailFromAnchor(
                chunk = chunk,
                anchorCell = exitAnchor,
                template = tpl,
                rng = rng,
                minStepsBack = 4,
                maxStepsBack = 9,
                farAlpha = 0.28f,
                nearAlpha = 0.52f
            )
        }

        // 2. Shelter Trail (Level 1 floors 0 and +1: NPC settlements or abandoned SPLIT_3_ROOMS bases)
        if (chunk.level == LevelType.LEVEL_1 && (chunk.floor == 0 || chunk.floor == 1)) {
            val isNpcSettlement = chunk.level1Npc != null
            val isAbandonedBase = chunk.level1Zone == Level1Zone.SPLIT_3_ROOMS && distFromOrigin >= 1.4 && rng.nextDouble() < 0.22
            if (isNpcSettlement || isAbandonedBase) {
                val anchor = if (isNpcSettlement) {
                    val npc = chunk.level1Npc!!
                    worldToLocalCell(chunk, npc.x, npc.z)
                } else {
                    pickWalkableInteriorCell(chunk, rng)
                }
                if (anchor != null) {
                    val tpl = trailTemplates.first { it.id == "n1_shelter_hint" }
                    val out = buildTrailFromAnchor(
                        chunk = chunk,
                        anchorCell = anchor,
                        template = tpl,
                        rng = rng,
                        minStepsBack = 5,
                        maxStepsBack = 12,
                        farAlpha = 0.36f,
                        nearAlpha = 0.78f,
                        addDoorwayDoubleArrow = true
                    )
                    if (out != null) {
                        val drops = if (!isNpcSettlement) {
                            val ax = cellCenterX(chunk, anchor.first)
                            val az = cellCenterZ(chunk, anchor.second)
                            val reward = when (rng.nextInt(3)) {
                                0 -> ItemType.DUCT_TAPE
                                1 -> ItemType.ALMOND_WATER
                                else -> ItemType.BANDAGE
                            }
                            listOf(Triple(reward, ax + 0.45f, az - 0.35f))
                        } else emptyList()
                        return out.copy(bonusDrops = drops)
                    }
                }
            }
        }

        // 3. NPC Explorer Corpse Trail (Level 0 very rare; Level 1 floors 0 and -1)
        val allowNpcCorpse = when (chunk.level) {
            LevelType.LEVEL_0 -> distFromOrigin >= 2.0 && rng.nextDouble() < 0.05
            LevelType.LEVEL_1 -> (chunk.floor == 0 || chunk.floor == -1) && distFromOrigin >= 1.5 && rng.nextDouble() < 0.11
            else -> false
        }
        if (allowNpcCorpse) {
            val anchor = pickWalkableInteriorCell(chunk, rng)
            if (anchor != null) {
                val tpl = if (chunk.level == LevelType.LEVEL_0) {
                    trailTemplates.first { it.id == "n0_explorer_rare" }
                } else {
                    trailTemplates.first { it.id == "n1_explorer_down" }
                }
                val out = buildTrailFromAnchor(
                    chunk = chunk,
                    anchorCell = anchor,
                    template = tpl,
                    rng = rng,
                    minStepsBack = 6,
                    maxStepsBack = 12,
                    farAlpha = 0.38f,
                    nearAlpha = 0.84f
                )
                if (out != null) {
                    val ax = cellCenterX(chunk, anchor.first)
                    val az = cellCenterZ(chunk, anchor.second)
                    val corpseId = "npc_corpse_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}"
                    val wornBattery = rng.nextInt(14, 39).toFloat()
                    val loot = mutableListOf(
                        ItemStack(ItemType.OLD_CELL, rng.nextInt(1, 3)),
                        ItemStack(ItemType.RAG_CLEAN, 1),
                        ItemStack(ItemType.FLASHLIGHT, 1, maxStack = 1, batteryPct = wornBattery)
                    )
                    if (rng.nextDouble() < 0.55) {
                        loot.add(ItemStack(ItemType.PAPER_SHEET, rng.nextInt(1, 3)))
                    }
                    if (chunk.level == LevelType.LEVEL_1 && rng.nextDouble() < 0.45) {
                        loot.add(ItemStack(ItemType.BATTERY_CELL, 1))
                    }
                    val corpseSpec = NpcExplorerCorpseSpec(
                        corpseId = corpseId,
                        x = ax,
                        z = az,
                        yawRad = rng.nextFloat() * (2f * PI.toFloat()),
                        loot = loot
                    )
                    return out.copy(npcCorpse = corpseSpec)
                }
            }
        }

        // 4. Misdirection / Micro-Story Trail (Level 0 & Level 1 dead-ends / DARK rooms)
        val misdirectionChance = when {
            chunk.level == LevelType.LEVEL_0 && (chunk.level0Zone == Level0Zone.DARK || chunk.level0Zone == Level0Zone.ABANDONED) -> 0.24
            chunk.level == LevelType.LEVEL_0 && distFromOrigin >= 1.4 -> 0.12
            chunk.level == LevelType.LEVEL_1 && distFromOrigin >= 1.4 -> 0.10
            else -> 0.0
        }
        if (misdirectionChance > 0.0 && rng.nextDouble() < misdirectionChance) {
            val anchor = pickDeadEndOrDarkAnchor(chunk, rng) ?: pickWalkableInteriorCell(chunk, rng)
            if (anchor != null) {
                val candidates = trailTemplates.filter {
                    it.type == TrailEventType.MISDIRECTION_TRAIL && chunk.level.id in it.levels
                }
                val tpl = candidates[rng.nextInt(candidates.size)]
                val out = buildTrailFromAnchor(
                    chunk = chunk,
                    anchorCell = anchor,
                    template = tpl,
                    rng = rng,
                    minStepsBack = 6,
                    maxStepsBack = 13,
                    farAlpha = 0.35f,
                    nearAlpha = 0.80f
                )
                if (out != null) {
                    val ax = cellCenterX(chunk, anchor.first)
                    val az = cellCenterZ(chunk, anchor.second)
                    val drops = if (rng.nextDouble() < 0.65) {
                        listOf(Triple(ItemType.EMPTY_CAN, ax + 0.38f, az + 0.28f))
                    } else emptyList()
                    val barricadePos = if (rng.nextDouble() < 0.50) Pair(ax - 0.35f, az - 0.30f) else null
                    return out.copy(bonusDrops = drops, brokenBarricadePos = barricadePos)
                }
            }
        }

        return null
    }

    private fun findExitOrStairAnchor(
        chunk: Chunk,
        level0Gen: Level0WorldGenerator?,
        level1Gen: Level1WorldGenerator?
    ): Pair<Int, Int>? {
        if (chunk.level == LevelType.LEVEL_0 && level0Gen != null) {
            if (chunk.level0Zone == Level0Zone.EXIT_STAIRS || chunk.level0Zone == Level0Zone.NOCLIP) {
                val transition = chunk.props.firstOrNull { it.isTransition }
                return if (transition != null) {
                    worldToLocalCell(chunk, transition.aabb.centerX, transition.aabb.centerZ)
                } else {
                    Pair(8, 8)
                }
            }
            // Also check immediately neighboring chunks for an exit, pointing toward the shared open border!
            val dirs = arrayOf(
                Triple(0, -1, Direction.NORTH),
                Triple(0, 1, Direction.SOUTH),
                Triple(1, 0, Direction.EAST),
                Triple(-1, 0, Direction.WEST)
            )
            for ((dx, dz, dir) in dirs) {
                val nz = level0Gen.classifyChunkZone(chunk.chunkX + dx, chunk.chunkZ + dz)
                if (nz == Level0Zone.EXIT_STAIRS || nz == Level0Zone.NOCLIP) {
                    findOpenBorderCell(chunk, dir)?.let { return it }
                }
            }
        } else if (chunk.level == LevelType.LEVEL_1 && level1Gen != null) {
            val sp = chunk.stairPortal
            if (sp != null) {
                return worldToLocalCell(chunk, sp.worldX, sp.worldZ)
            }
            val dirs = arrayOf(
                Triple(0, -1, Direction.NORTH),
                Triple(0, 1, Direction.SOUTH),
                Triple(1, 0, Direction.EAST),
                Triple(-1, 0, Direction.WEST)
            )
            for ((dx, dz, dir) in dirs) {
                if (level1Gen.getStairConnection(chunk.chunkX + dx, chunk.chunkZ + dz, chunk.floor) != null) {
                    findOpenBorderCell(chunk, dir)?.let { return it }
                }
            }
        }
        return null
    }

    private fun findOpenBorderCell(chunk: Chunk, side: Direction): Pair<Int, Int>? {
        val candidates = ArrayList<Pair<Int, Int>>(8)
        for (i in 1 until Chunk.CHUNK_SIZE - 1) {
            val (lx, lz) = when (side) {
                Direction.NORTH -> Pair(i, 0)
                Direction.SOUTH -> Pair(i, Chunk.CHUNK_SIZE - 1)
                Direction.WEST -> Pair(0, i)
                Direction.EAST -> Pair(Chunk.CHUNK_SIZE - 1, i)
            }
            val wall = chunk.cells[lx][lz].getWall(side)
            if (wall == WallType.OPEN || wall == WallType.DOORWAY) {
                if (isCellCenterFree(chunk, lx, lz)) {
                    candidates.add(Pair(lx, lz))
                }
            }
        }
        return if (candidates.isEmpty()) null else candidates[candidates.size / 2]
    }

    private fun pickDeadEndOrDarkAnchor(chunk: Chunk, rng: Random): Pair<Int, Int>? {
        val deadEnds = ArrayList<Pair<Int, Int>>()
        val darkCells = ArrayList<Pair<Int, Int>>()
        for (x in 1 until Chunk.CHUNK_SIZE - 1) {
            for (z in 1 until Chunk.CHUNK_SIZE - 1) {
                if (!isCellCenterFree(chunk, x, z)) continue
                val openNeighbors = countWalkableNeighbors(chunk, x, z)
                if (openNeighbors == 1) {
                    deadEnds.add(Pair(x, z))
                } else if (openNeighbors >= 2 && chunk.cells[x][z].isDarkZone) {
                    darkCells.add(Pair(x, z))
                }
            }
        }
        return when {
            deadEnds.isNotEmpty() -> deadEnds[rng.nextInt(deadEnds.size)]
            darkCells.isNotEmpty() -> darkCells[rng.nextInt(darkCells.size)]
            else -> null
        }
    }

    private fun pickWalkableInteriorCell(chunk: Chunk, rng: Random): Pair<Int, Int>? {
        val pool = ArrayList<Pair<Int, Int>>()
        for (x in 2 until Chunk.CHUNK_SIZE - 2) {
            for (z in 2 until Chunk.CHUNK_SIZE - 2) {
                if (!isCellCenterFree(chunk, x, z)) continue
                if (countWalkableNeighbors(chunk, x, z) >= 2) {
                    pool.add(Pair(x, z))
                }
            }
        }
        return if (pool.isEmpty()) null else pool[rng.nextInt(pool.size)]
    }

    /**
     * Runs a walkable BFS outward from [anchorCell] using validated cell openings + wall collider
     * ray/segment tests, selects a realistic 15–35 m winding corridor back from the anchor,
     * and stamps worn chalk marks pointing strictly along the navigable path toward the anchor.
     */
    private fun buildTrailFromAnchor(
        chunk: Chunk,
        anchorCell: Pair<Int, Int>,
        template: TrailTemplate,
        rng: Random,
        minStepsBack: Int,
        maxStepsBack: Int,
        farAlpha: Float,
        nearAlpha: Float,
        addDoorwayDoubleArrow: Boolean = false
    ): TrailEventOutput? {
        val startX = anchorCell.first.coerceIn(0, Chunk.CHUNK_SIZE - 1)
        val startZ = anchorCell.second.coerceIn(0, Chunk.CHUNK_SIZE - 1)

        val dist = Array(Chunk.CHUNK_SIZE) { IntArray(Chunk.CHUNK_SIZE) { -1 } }
        val parentX = Array(Chunk.CHUNK_SIZE) { IntArray(Chunk.CHUNK_SIZE) { -1 } }
        val parentZ = Array(Chunk.CHUNK_SIZE) { IntArray(Chunk.CHUNK_SIZE) { -1 } }

        val queue = ArrayDeque<Pair<Int, Int>>()
        dist[startX][startZ] = 0
        queue.add(Pair(startX, startZ))

        val endCandidates = ArrayList<Pair<Int, Int>>()
        val dirs = Direction.entries.toTypedArray()

        while (queue.isNotEmpty()) {
            val (cx, cz) = queue.removeFirst()
            val d = dist[cx][cz]
            if (d in minStepsBack..maxStepsBack) {
                endCandidates.add(Pair(cx, cz))
            }
            if (d >= maxStepsBack) continue

            // Deterministic pseudo-shuffle of neighbor order for organic non-grid paths
            val offset = rng.nextInt(4)
            for (k in 0 until 4) {
                val dir = dirs[(offset + k) and 3]
                val nx = cx + dir.dx
                val nz = cz + dir.dz
                if (nx !in 0 until Chunk.CHUNK_SIZE || nz !in 0 until Chunk.CHUNK_SIZE) continue
                if (dist[nx][nz] != -1) continue
                if (!canTraverseEdge(chunk, cx, cz, dir)) continue

                dist[nx][nz] = d + 1
                parentX[nx][nz] = cx
                parentZ[nx][nz] = cz
                queue.add(Pair(nx, nz))
            }
        }

        // Fall back to farthest reachable cell >= 3 steps if tight geometry
        var chosenEnd: Pair<Int, Int>? = if (endCandidates.isNotEmpty()) {
            endCandidates[rng.nextInt(endCandidates.size)]
        } else {
            var bestD = 2
            var bestCell: Pair<Int, Int>? = null
            for (x in 0 until Chunk.CHUNK_SIZE) {
                for (z in 0 until Chunk.CHUNK_SIZE) {
                    if (dist[x][z] > bestD) {
                        bestD = dist[x][z]
                        bestCell = Pair(x, z)
                    }
                }
            }
            bestCell
        }
        val tail = chosenEnd ?: return null

        // Reconstruct path from FARTHEST point (index 0) -> ANCHOR (last index)
        val path = ArrayList<Pair<Int, Int>>()
        var curX = tail.first
        var curZ = tail.second
        var guard = 0
        while (curX != -1 && curZ != -1 && guard++ < 64) {
            path.add(Pair(curX, curZ))
            val px = parentX[curX][curZ]
            val pz = parentZ[curX][curZ]
            curX = px
            curZ = pz
        }
        if (path.size < 3) return null

        val steps = template.steps
        val marks = ArrayList<ChalkMark>(steps.size + 1)
        val maxIdx = path.size - 1
        var doorDoublePlaced = false

        for (sIdx in steps.indices) {
            val frac = if (steps.size <= 1) 1f else sIdx.toFloat() / (steps.size - 1).toFloat()
            // Slight irregular spacing along the walkable corridor so it feels handmade
            val rawPathIdx = (frac * maxIdx).toInt()
            val jitterIdx = if (sIdx in 1 until steps.lastIndex && path.size > steps.size + 1) {
                (rawPathIdx + rng.nextInt(-1, 2)).coerceIn(1, maxIdx - 1)
            } else {
                rawPathIdx.coerceIn(0, maxIdx)
            }

            val cell = path[jitterIdx]
            val nextTowardAnchor = path[(jitterIdx + 1).coerceAtMost(maxIdx)]
            val prevFromTail = path[(jitterIdx - 1).coerceAtLeast(0)]

            val (stickerKind, colorKind) = parseStepToken(steps[sIdx])
            val mxBase = cellCenterX(chunk, cell.first)
            val mzBase = cellCenterZ(chunk, cell.second)

            // Direction vector strictly along walkable corridor toward anchor
            val dirX = cellCenterX(chunk, nextTowardAnchor.first) - cellCenterX(chunk, prevFromTail.first)
            val dirZ = cellCenterZ(chunk, nextTowardAnchor.second) - cellCenterZ(chunk, prevFromTail.second)
            val len = hypot(dirX.toDouble(), dirZ.toDouble()).toFloat().coerceAtLeast(0.01f)
            val fwdX = dirX / len
            val fwdZ = dirZ / len

            // Floor arrow orientation: local +X = (cos(r), -sin(r)) -> r = atan2(-fwdZ, fwdX)
            val baseRotDeg = Math.toDegrees(atan2(-fwdZ.toDouble(), fwdX.toDouble())).toFloat()
            val organicJitterDeg = when {
                template.type == TrailEventType.NPC_CORPSE_TRAIL && sIdx >= 2 -> (rng.nextFloat() * 2f - 1f) * 22f // crooked panic arrows
                else -> (rng.nextFloat() * 2f - 1f) * 9.5f
            }
            val finalRot = ((baseRotDeg + organicJitterDeg) % 360f + 360f) % 360f

            // Progressive wear: farther marks are more faded, closer marks slightly clearer
            val wornAlpha = (farAlpha + (nearAlpha - farAlpha) * frac + (rng.nextFloat() * 0.08f - 0.04f))
                .coerceIn(0.24f, 0.90f)

            // Small organic lateral jitter verified free of walls
            val latOff = (rng.nextFloat() * 2f - 1f) * 0.24f
            val candX = mxBase - fwdZ * latOff
            val candZ = mzBase + fwdX * latOff
            val safeX = if (isWorldPointFreeOfWalls(chunk, candX, candZ, 0.30f)) candX else mxBase
            val safeZ = if (isWorldPointFreeOfWalls(chunk, candX, candZ, 0.30f)) candZ else mzBase

            marks.add(
                ChalkMark(
                    id = "trail_${template.id}_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_$sIdx",
                    x = safeX,
                    y = 0.015f,
                    z = safeZ,
                    yawRad = Math.toRadians(finalRot.toDouble()).toFloat(),
                    onWall = false,
                    floor = chunk.floor,
                    nx = 0f,
                    ny = 1f,
                    nz = 0f,
                    rotDeg = finalRot,
                    stickerId = stickerKind.id,
                    colorId = colorKind.id,
                    text = "",
                    alpha = wornAlpha,
                    isProcedural = true
                )
            )

            // Shelter trail double-arrow flourish right at a doorway crossing
            if (addDoorwayDoubleArrow && !doorDoublePlaced && sIdx == 1 && stickerKind == ChalkStickerKind.ARROW) {
                val tx = safeX + fwdX * 0.52f
                val tz = safeZ + fwdZ * 0.52f
                if (isWorldPointFreeOfWalls(chunk, tx, tz, 0.28f)) {
                    doorDoublePlaced = true
                    marks.add(
                        ChalkMark(
                            id = "trail_${template.id}_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}_dbl",
                            x = tx,
                            y = 0.015f,
                            z = tz,
                            yawRad = Math.toRadians(finalRot.toDouble()).toFloat(),
                            onWall = false,
                            floor = chunk.floor,
                            nx = 0f,
                            ny = 1f,
                            nz = 0f,
                            rotDeg = (finalRot + (rng.nextFloat() * 6f - 3f) + 360f) % 360f,
                            stickerId = ChalkStickerKind.ARROW.id,
                            colorId = ChalkColorKind.WHITE.id,
                            text = "",
                            alpha = (wornAlpha + 0.06f).coerceAtMost(0.86f),
                            isProcedural = true
                        )
                    )
                }
            }
        }

        // Optional lore note placed near the anchor (on a desk top if nearby, or clean floor spot)
        val loreNote = if (template.texts.isNotEmpty() && rng.nextDouble() < template.noteChance) {
            val anchor = path.last()
            val ax = cellCenterX(chunk, anchor.first)
            val az = cellCenterZ(chunk, anchor.second)
            val chosenText = template.texts[rng.nextInt(template.texts.size)]
            val desk = chunk.props.firstOrNull {
                (it.type == PropType.OFFICE_DESK || it.type == PropType.WOOD_CRATE) &&
                    hypot((it.aabb.centerX - ax).toDouble(), (it.aabb.centerZ - az).toDouble()) < 3.6
            }
            val nxPos: Float
            val nyPos: Float
            val nzPos: Float
            if (desk != null) {
                nxPos = desk.aabb.centerX + (rng.nextFloat() * 0.24f - 0.12f)
                nyPos = desk.aabb.maxY + 0.015f
                nzPos = desk.aabb.centerZ + (rng.nextFloat() * 0.20f - 0.10f)
            } else {
                val ox = ax + (rng.nextFloat() * 0.7f - 0.35f)
                val oz = az + (rng.nextFloat() * 0.7f - 0.35f)
                nxPos = if (isWorldPointFreeOfWalls(chunk, ox, oz, 0.25f)) ox else ax
                nyPos = 0.015f
                nzPos = if (isWorldPointFreeOfWalls(chunk, ox, oz, 0.25f)) oz else az
            }
            WorldNote(
                id = "lore_${template.id}_${chunk.level.id}_${chunk.floor}_${chunk.chunkX}_${chunk.chunkZ}",
                levelId = chunk.level.id,
                floor = chunk.floor,
                x = nxPos,
                y = nyPos,
                z = nzPos,
                nx = 0f,
                ny = 1f,
                nz = 0f,
                rotDeg = rng.nextFloat() * 360f,
                text = chosenText,
                authorTag = "",
                isLore = true,
                createdAt = 0L
            )
        } else null

        return TrailEventOutput(
            type = template.type,
            templateId = template.id,
            marks = marks,
            loreNote = loreNote
        )
    }

    private fun parseStepToken(token: String): Pair<ChalkStickerKind, ChalkColorKind> {
        val parts = token.split(':')
        val rawKind = parts.getOrNull(0)?.lowercase() ?: "arrow"
        val rawColor = parts.getOrNull(1)?.lowercase() ?: "white"
        val kind = when (rawKind) {
            "arrow" -> ChalkStickerKind.ARROW
            "x", "cross" -> ChalkStickerKind.CROSS
            "alert" -> ChalkStickerKind.ALERT
            "exit" -> ChalkStickerKind.EXIT
            "shelter", "refuge" -> ChalkStickerKind.REFUGE
            "dot" -> ChalkStickerKind.DOT
            else -> ChalkStickerKind.ARROW
        }
        val color = ChalkColorKind.fromId(rawColor)
        return kind to color
    }

    private fun countWalkableNeighbors(chunk: Chunk, lx: Int, lz: Int): Int {
        var count = 0
        for (dir in Direction.entries) {
            val nx = lx + dir.dx
            val nz = lz + dir.dz
            if (nx in 0 until Chunk.CHUNK_SIZE && nz in 0 until Chunk.CHUNK_SIZE && canTraverseEdge(chunk, lx, lz, dir)) {
                count++
            }
        }
        return count
    }

    private fun canTraverseEdge(chunk: Chunk, lx: Int, lz: Int, dir: Direction): Boolean {
        val cell = chunk.cells[lx][lz]
        val w = cell.getWall(dir)
        if (w != WallType.OPEN && w != WallType.DOORWAY) return false

        val nx = lx + dir.dx
        val nz = lz + dir.dz
        if (nx !in 0 until Chunk.CHUNK_SIZE || nz !in 0 until Chunk.CHUNK_SIZE) return false
        val opp = when (dir) {
            Direction.NORTH -> Direction.SOUTH
            Direction.SOUTH -> Direction.NORTH
            Direction.EAST -> Direction.WEST
            Direction.WEST -> Direction.EAST
        }
        val ow = chunk.cells[nx][nz].getWall(opp)
        if (ow != WallType.OPEN && ow != WallType.DOORWAY) return false

        val ax = cellCenterX(chunk, lx)
        val az = cellCenterZ(chunk, lz)
        val bx = cellCenterX(chunk, nx)
        val bz = cellCenterZ(chunk, nz)
        // Sample 3 points along the cell-to-cell transition to verify no solid wall blocks it
        for (step in 1..3) {
            val t = step / 4f
            val sx = ax + (bx - ax) * t
            val sz = az + (bz - az) * t
            if (!isWorldPointFreeOfWalls(chunk, sx, sz, 0.18f)) return false
        }
        return true
    }

    private fun isCellCenterFree(chunk: Chunk, lx: Int, lz: Int): Boolean {
        return isWorldPointFreeOfWalls(chunk, cellCenterX(chunk, lx), cellCenterZ(chunk, lz), 0.35f)
    }

    private fun isWorldPointFreeOfWalls(chunk: Chunk, wx: Float, wz: Float, pad: Float): Boolean {
        val minX = wx - pad
        val maxX = wx + pad
        val minZ = wz - pad
        val maxZ = wz + pad
        for (i in chunk.wallColliders.indices) {
            val b = chunk.wallColliders[i]
            if (b.maxY - b.minY < 0.8f) continue
            if (minX < b.maxX && maxX > b.minX && minZ < b.maxZ && maxZ > b.minZ) {
                return false
            }
        }
        return true
    }

    private fun worldToLocalCell(chunk: Chunk, wx: Float, wz: Float): Pair<Int, Int> {
        val lx = ((wx - chunk.worldOriginX) / Chunk.CELL_SIZE).toInt().coerceIn(0, Chunk.CHUNK_SIZE - 1)
        val lz = ((wz - chunk.worldOriginZ) / Chunk.CELL_SIZE).toInt().coerceIn(0, Chunk.CHUNK_SIZE - 1)
        return Pair(lx, lz)
    }

    private fun cellCenterX(chunk: Chunk, lx: Int): Float =
        chunk.worldOriginX + (lx + 0.5f) * Chunk.CELL_SIZE

    private fun cellCenterZ(chunk: Chunk, lz: Int): Float =
        chunk.worldOriginZ + (lz + 0.5f) * Chunk.CELL_SIZE
}
