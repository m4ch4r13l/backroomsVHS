package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.ArchitectureCell
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.RoomType
import com.backrooms.vhs.world.WallType
import com.backrooms.vhs.world.WorldProp
import com.backrooms.vhs.world.ZoneType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Unified state enum covering all 4 Level 1 entity FSMs:
 * - Faceling: WANDER, STARE, FLEE
 * - Skin-Stealer: DISGUISED_PATROL, STALK, AMBUSH_CHASE, RETREAT_BLINDED
 * - Hound: PROWL, INVESTIGATE_NOISE, LUNGE_CHASE, STUNNED_LIGHT
 * - Smiler: DORMANT_DARK, TRACK_LIGHT, RUSH_CHASE, REPELLED
 */
enum class L1EntityState(val label: String) {
    // Faceling
    WANDER("WANDER"),
    STARE("STARE"),
    FLEE("FLEE"),
    // Skin-Stealer
    DISGUISED_PATROL("DISGUISED_PATROL"),
    STALK("STALK"),
    AMBUSH_CHASE("AMBUSH_CHASE"),
    RETREAT_BLINDED("RETREAT_BLINDED"),
    // Hound
    PROWL("PROWL"),
    INVESTIGATE_NOISE("INVESTIGATE_NOISE"),
    LUNGE_CHASE("LUNGE_CHASE"),
    STUNNED_LIGHT("STUNNED_LIGHT"),
    // Smiler
    DORMANT_DARK("DORMANT_DARK"),
    TRACK_LIGHT("TRACK_LIGHT"),
    RUSH_CHASE("RUSH_CHASE"),
    REPELLED("REPELLED");

    val isHostileChase: Boolean
        get() = this == AMBUSH_CHASE || this == LUNGE_CHASE || this == RUSH_CHASE

    val isIncapacitated: Boolean
        get() = this == RETREAT_BLINDED || this == STUNNED_LIGHT || this == REPELLED

    companion object {
        fun defaultFor(kind: Level1EntityKind): L1EntityState = when (kind) {
            Level1EntityKind.FACELING -> WANDER
            Level1EntityKind.SKIN_STEALER -> DISGUISED_PATROL
            Level1EntityKind.HOUND -> PROWL
            Level1EntityKind.SMILER -> DORMANT_DARK
        }

        fun fromWire(raw: String?, kind: Level1EntityKind): L1EntityState {
            if (raw.isNullOrBlank()) return defaultFor(kind)
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: defaultFor(kind)
        }
    }
}

data class Level1EntityInstance(
    val id: String,
    val kind: Level1EntityKind,
    var floor: Int,
    var x: Float,
    var z: Float,
    var yawRad: Float = 0f,
    var state: L1EntityState = L1EntityState.defaultFor(kind),
    var speed: Float = 0f,
    var isDebug: Boolean = false,
    var frozen: Boolean = false,
    var targetX: Float = x,
    var targetZ: Float = z,
    var lastKnownX: Float = x,
    var lastKnownZ: Float = z,
    var hasLastKnown: Boolean = false,
    var stateTimerSec: Float = 0f,
    var noLosTimerSec: Float = 0f,
    var farTimerSec: Float = 0f,
    var attackCooldownSec: Float = 1.0f,
    var blindedUntilMs: Long = 0L,
    var stunnedUntilMs: Long = 0L,
    var flashlightExposureSec: Float = 0f,
    var investigatePriority: Int = 0,
    var sniffing: Boolean = false,
    var sniffTimerSec: Float = 0f,
    var doorBreakProgress: Float = 0f,
    var doorHitCooldownSec: Float = 0f,
    var targetDoorId: String? = null,
    var barricadeHitCooldownSec: Float = 0f,
    var repathTimerSec: Float = 0f,
    var erraticTimerSec: Float = 0f,
    var erraticYawOffset: Float = 0f,
    val path: MutableList<Pair<Int, Int>> = ArrayList(),
    // Network interpolation targets (Online mode)
    var netTargetX: Float = x,
    var netTargetZ: Float = z,
    var netTargetYaw: Float = yawRad
) {
    fun isBlindedOrStunned(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs < blindedUntilMs || nowMs < stunnedUntilMs || state.isIncapacitated

    fun remainingStatusSec(nowMs: Long = System.currentTimeMillis()): Float {
        val until = maxOf(blindedUntilMs, stunnedUntilMs)
        return ((until - nowMs).coerceAtLeast(0L) / 1000f)
    }

    fun distanceTo(px: Float, pz: Float): Float = hypot(x - px, z - pz)
}

data class Level1EntityCallbacks(
    val onPlayerDamaged: (kind: Level1EntityKind, damage: Float, sanityDrain: Float, x: Float, z: Float) -> Unit = { _, _, _, _, _ -> },
    val onDoorBang: (door: DoorInstance, brokenOpen: Boolean) -> Unit = { _, _ -> },
    val onBarricadeHit: (barricade: WorldProp, damage: Float) -> Unit = { _, _ -> },
    val onEntitySound: (kind: Level1EntityKind, state: L1EntityState, x: Float, z: Float) -> Unit = { _, _, _, _ -> }
)

/**
 * Multi-entity AI manager for Level 1 (Habitable Zone).
 * Runs all 4 species with their distinct state machines, floor-scaled spawn caps,
 * SAFE zone / trader_outpost / stair exclusions, puddle/can hearing, flashlight/flare stuns,
 * and live Debug inspection/spawning hooks.
 */
class Level1EntityManager(private val rng: Random = Random.Default) {

    private val entities = ArrayList<Level1EntityInstance>(8)
    private var seq = 1
    private var spawnEvalTimerSec = 10f

    @Volatile var freezeAi: Boolean = false
    @Volatile var ghostImmortal: Boolean = false

    fun getEntitiesSnapshot(): List<Level1EntityInstance> = synchronized(entities) {
        entities.toList()
    }

    fun getEntitiesOnFloor(floor: Int): List<Level1EntityInstance> = synchronized(entities) {
        entities.filter { it.floor == floor }
    }

    fun nearestTo(x: Float, z: Float, floor: Int): Level1EntityInstance? = synchronized(entities) {
        var best: Level1EntityInstance? = null
        var bestD = Float.MAX_VALUE
        for (e in entities) {
            if (e.floor != floor) continue
            val d = e.distanceTo(x, z)
            if (d < bestD) {
                bestD = d
                best = e
            }
        }
        best
    }

    fun resetAll() = synchronized(entities) {
        entities.clear()
        spawnEvalTimerSec = 12f
    }

    fun spawnDebugEntity(
        kind: Level1EntityKind,
        floor: Int,
        x: Float,
        z: Float,
        facingYawRad: Float
    ): Level1EntityInstance = synchronized(entities) {
        val inst = Level1EntityInstance(
            id = "dbg_${kind.name.lowercase()}_${seq++}",
            kind = kind,
            floor = floor,
            x = x,
            z = z,
            yawRad = facingYawRad,
            state = L1EntityState.defaultFor(kind),
            isDebug = true,
            frozen = freezeAi,
            targetX = x,
            targetZ = z
        )
        entities.add(inst)
        inst
    }

    fun removeEntity(id: String): Boolean = synchronized(entities) {
        entities.removeAll { it.id == id }
    }

    fun clearDebugEntities(): Int = synchronized(entities) {
        val before = entities.size
        entities.removeAll { it.isDebug }
        before - entities.size
    }

    fun bringEntityHere(id: String, x: Float, z: Float, floor: Int, yawRad: Float): Boolean = synchronized(entities) {
        val e = entities.firstOrNull { it.id == id } ?: return false
        e.floor = floor
        e.x = x
        e.z = z
        e.netTargetX = x
        e.netTargetZ = z
        e.yawRad = yawRad
        e.targetX = x
        e.targetZ = z
        e.path.clear()
        true
    }

    fun forceEntityState(id: String, requested: String): Boolean = synchronized(entities) {
        val e = entities.firstOrNull { it.id == id } ?: return false
        val nowMs = System.currentTimeMillis()
        val mapped = when (requested.uppercase()) {
            "IDLE", "PATROL" -> L1EntityState.defaultFor(e.kind)
            "INVESTIGATE" -> when (e.kind) {
                Level1EntityKind.HOUND -> L1EntityState.INVESTIGATE_NOISE
                Level1EntityKind.SKIN_STEALER -> L1EntityState.STALK
                Level1EntityKind.SMILER -> L1EntityState.TRACK_LIGHT
                Level1EntityKind.FACELING -> L1EntityState.STARE
            }
            "CHASE" -> when (e.kind) {
                Level1EntityKind.SKIN_STEALER -> L1EntityState.AMBUSH_CHASE
                Level1EntityKind.HOUND -> L1EntityState.LUNGE_CHASE
                Level1EntityKind.SMILER -> L1EntityState.RUSH_CHASE
                Level1EntityKind.FACELING -> L1EntityState.STARE
            }
            "BLINDED", "STUNNED" -> when (e.kind) {
                Level1EntityKind.SKIN_STEALER -> {
                    e.blindedUntilMs = nowMs + 5000L
                    L1EntityState.RETREAT_BLINDED
                }
                Level1EntityKind.HOUND -> {
                    e.stunnedUntilMs = nowMs + 4500L
                    L1EntityState.STUNNED_LIGHT
                }
                Level1EntityKind.SMILER -> {
                    e.blindedUntilMs = nowMs + 3000L
                    L1EntityState.REPELLED
                }
                Level1EntityKind.FACELING -> L1EntityState.FLEE
            }
            "REPELLED" -> if (e.kind == Level1EntityKind.SMILER) L1EntityState.REPELLED else L1EntityState.FLEE
            "STARE" -> if (e.kind == Level1EntityKind.FACELING) L1EntityState.STARE else L1EntityState.fromWire(requested, e.kind)
            "FLEE" -> if (e.kind == Level1EntityKind.FACELING) L1EntityState.FLEE else L1EntityState.REPELLED
            else -> L1EntityState.fromWire(requested, e.kind)
        }
        e.state = mapped
        e.stateTimerSec = 0f
        e.noLosTimerSec = 0f
        e.path.clear()
        true
    }

    /**
     * Feeds a unified [NoiseEvent] to all Level 1 entities on [floor].
     * Hound hears +25% further; Faceling flees extreme nearby noise (empty_can);
     * Skin-Stealer escalates STALK -> AMBUSH_CHASE on loud noise.
     */
    fun hearNoise(noise: NoiseEvent, floor: Int, nowMs: Long = System.currentTimeMillis()) = synchronized(entities) {
        for (e in entities) {
            if (e.floor != floor || e.frozen || freezeAi) continue
            if (e.isBlindedOrStunned(nowMs)) continue
            val dist = e.distanceTo(noise.x, noise.z)
            when (e.kind) {
                Level1EntityKind.FACELING -> {
                    if (noise.type == NoiseType.EMPTY_CAN && dist <= 12f) {
                        e.state = L1EntityState.FLEE
                        e.stateTimerSec = 0f
                        e.lastKnownX = noise.x
                        e.lastKnownZ = noise.z
                        e.path.clear()
                    }
                }
                Level1EntityKind.HOUND -> {
                    val effectiveRadius = noise.radius * ENTITY_CONFIG_L1.HOUND_HEARING_MULT
                    if (dist <= effectiveRadius) {
                        if (e.state == L1EntityState.PROWL ||
                            (e.state == L1EntityState.INVESTIGATE_NOISE && (noise.priority >= e.investigatePriority || e.sniffing))
                        ) {
                            e.state = L1EntityState.INVESTIGATE_NOISE
                            e.targetX = noise.x
                            e.targetZ = noise.z
                            e.investigatePriority = noise.priority
                            e.sniffing = false
                            e.sniffTimerSec = 0f
                            e.repathTimerSec = 0f
                        } else if (e.state == L1EntityState.LUNGE_CHASE && noise.type == NoiseType.EMPTY_CAN && e.noLosTimerSec > 0.6f) {
                            e.state = L1EntityState.INVESTIGATE_NOISE
                            e.targetX = noise.x
                            e.targetZ = noise.z
                            e.investigatePriority = noise.priority
                            e.sniffing = false
                            e.repathTimerSec = 0f
                        }
                    }
                }
                Level1EntityKind.SKIN_STEALER -> {
                    if (dist <= noise.radius) {
                        if (e.state == L1EntityState.STALK && noise.priority >= 3) {
                            e.state = L1EntityState.AMBUSH_CHASE
                            e.lastKnownX = noise.x
                            e.lastKnownZ = noise.z
                            e.hasLastKnown = true
                            e.noLosTimerSec = 0f
                            e.repathTimerSec = 0f
                        } else if (e.state == L1EntityState.DISGUISED_PATROL && noise.priority >= 4) {
                            e.targetX = noise.x
                            e.targetZ = noise.z
                            e.repathTimerSec = 0f
                        }
                    }
                }
                Level1EntityKind.SMILER -> {
                    if (e.state == L1EntityState.DORMANT_DARK && noise.priority >= 3 && dist <= 9.5f) {
                        e.state = L1EntityState.RUSH_CHASE
                        e.lastKnownX = noise.x
                        e.lastKnownZ = noise.z
                        e.hasLastKnown = true
                        e.noLosTimerSec = 0f
                    }
                }
            }
        }
    }

    /**
     * Applies frontal extinguisher cloud impact to Level 1 entities on [floor].
     * Returns number of affected entities.
     */
    fun applyExtinguisherCloud(
        originX: Float,
        originZ: Float,
        dirX: Float,
        dirZ: Float,
        floor: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int = synchronized(entities) {
        val fLen = hypot(dirX, dirZ).coerceAtLeast(0.001f)
        val fx = dirX / fLen
        val fz = dirZ / fLen
        var hits = 0
        for (e in entities) {
            if (e.floor != floor) continue
            val dx = e.x - originX
            val dz = e.z - originZ
            val dist = hypot(dx, dz)
            if (dist > 5.8f) continue
            val dot = if (dist > 0.01f) (dx / dist) * fx + (dz / dist) * fz else 1f
            if (dist > 1.85f && dot < 0.42f) continue

            hits++
            when (e.kind) {
                Level1EntityKind.FACELING -> {
                    e.state = L1EntityState.FLEE
                    e.stateTimerSec = 0f
                    e.lastKnownX = originX
                    e.lastKnownZ = originZ
                }
                Level1EntityKind.SKIN_STEALER -> {
                    e.state = L1EntityState.RETREAT_BLINDED
                    e.blindedUntilMs = nowMs + (ENTITY_CONFIG_L1.SKIN_EXTINGUISHER_BLIND_SEC * 1000f).toLong()
                    e.stateTimerSec = 0f
                    e.targetDoorId = null
                    e.doorBreakProgress = 0f
                }
                Level1EntityKind.HOUND -> {
                    e.state = L1EntityState.STUNNED_LIGHT
                    e.stunnedUntilMs = nowMs + (ENTITY_CONFIG_L1.HOUND_EXTINGUISHER_STUN_DUR_SEC * 1000f).toLong()
                    e.stateTimerSec = 0f
                }
                Level1EntityKind.SMILER -> {
                    // Extinguisher only briefly slows/pushes Smiler (~3 s)
                    e.blindedUntilMs = nowMs + (ENTITY_CONFIG_L1.SMILER_EXTINGUISHER_SLOW_SEC * 1000f).toLong()
                    e.state = L1EntityState.REPELLED
                    e.stateTimerSec = 0f
                }
            }
            e.path.clear()
        }
        hits
    }

    /**
     * Online non-authoritative sync: merges server-authoritative Level 1 entities (preserving local debug ones).
     */
    fun applyServerEntities(
        serverList: List<ServerL1EntitySnap>,
        dt: Float
    ) = synchronized(entities) {
        val seenIds = HashSet<String>(serverList.size)
        for (s in serverList) {
            seenIds.add(s.id)
            val existing = entities.firstOrNull { it.id == s.id }
            if (existing == null) {
                entities.add(
                    Level1EntityInstance(
                        id = s.id,
                        kind = s.kind,
                        floor = s.floor,
                        x = s.x,
                        z = s.z,
                        yawRad = s.yawRad,
                        state = L1EntityState.fromWire(s.stateName, s.kind),
                        speed = s.speed,
                        isDebug = false,
                        targetX = s.targetX,
                        targetZ = s.targetZ,
                        blindedUntilMs = s.blindedUntilMs,
                        stunnedUntilMs = s.stunnedUntilMs,
                        netTargetX = s.x,
                        netTargetZ = s.z,
                        netTargetYaw = s.yawRad
                    )
                )
            } else if (!existing.isDebug) {
                existing.floor = s.floor
                existing.state = L1EntityState.fromWire(s.stateName, s.kind)
                existing.netTargetX = s.x
                existing.netTargetZ = s.z
                existing.netTargetYaw = s.yawRad
                existing.targetX = s.targetX
                existing.targetZ = s.targetZ
                existing.blindedUntilMs = s.blindedUntilMs
                existing.stunnedUntilMs = s.stunnedUntilMs
                val alpha = (dt * 10f).coerceIn(0.08f, 1f)
                val prevX = existing.x
                val prevZ = existing.z
                existing.x += (existing.netTargetX - existing.x) * alpha
                existing.z += (existing.netTargetZ - existing.z) * alpha
                existing.yawRad = lerpAngle(existing.yawRad, existing.netTargetYaw, alpha)
                existing.speed = if (dt > 0.001f) hypot(existing.x - prevX, existing.z - prevZ) / dt else s.speed
            }
        }
        entities.removeAll { !it.isDebug && it.id !in seenIds }
    }

    data class ServerL1EntitySnap(
        val id: String,
        val kind: Level1EntityKind,
        val floor: Int,
        val stateName: String,
        val x: Float,
        val z: Float,
        val yawRad: Float,
        val targetX: Float,
        val targetZ: Float,
        val speed: Float,
        val blindedUntilMs: Long,
        val stunnedUntilMs: Long
    )

    /**
     * Full solo / authoritative tick for all Level 1 entities.
     */
    fun updateSolo(
        dt: Float,
        player: PlayerState,
        chunkManager: ChunkManager,
        powerState: Level1PowerState,
        activeFlares: List<Pair<Float, Float>>,
        wallBlockers: List<AABB>,
        isCreativeMode: Boolean,
        callbacks: Level1EntityCallbacks
    ) = synchronized(entities) {
        if (chunkManager.currentLevel != LevelType.LEVEL_1) return
        val floor = chunkManager.currentFloor
        val nowMs = System.currentTimeMillis()
        val ignorePlayer = ghostImmortal || isCreativeMode

        // 1. Spawn cadence (disabled in Creative or when AI globally frozen)
        if (!isCreativeMode && !freezeAi) {
            val evalTarget = if (powerState == Level1PowerState.BLACKOUT) {
                ENTITY_CONFIG_L1.SPAWN_EVAL_BLACKOUT_MIN_SEC +
                    rng.nextFloat() * (ENTITY_CONFIG_L1.SPAWN_EVAL_BLACKOUT_MAX_SEC - ENTITY_CONFIG_L1.SPAWN_EVAL_BLACKOUT_MIN_SEC)
            } else {
                ENTITY_CONFIG_L1.SPAWN_EVAL_LIGHT_MIN_SEC +
                    rng.nextFloat() * (ENTITY_CONFIG_L1.SPAWN_EVAL_LIGHT_MAX_SEC - ENTITY_CONFIG_L1.SPAWN_EVAL_LIGHT_MIN_SEC)
            }
            spawnEvalTimerSec -= dt
            if (spawnEvalTimerSec <= 0f) {
                spawnEvalTimerSec = evalTarget
                trySpawnAmbientEntity(player, chunkManager, powerState, wallBlockers)
            }
        }

        // Gather SAFE light anchors (stable_lamp + trader_outpost warm lamps) & barricades/doors
        val safeLights = ArrayList<Triple<Float, Float, Float>>() // x, z, radius
        val allDoors = ArrayList<DoorInstance>()
        val allBarricades = ArrayList<WorldProp>()
        for (ch in chunkManager.getLoadedChunks()) {
            if (ch.level != LevelType.LEVEL_1 || ch.floor != floor || ch.isPortalPreview) continue
            for (lamp in ch.lamps) {
                if (lamp.isStableRefuge) {
                    val rad = if (lamp.isBeacon) LEVEL1_CONFIG.TRADER_OUTPOST_SAFE_RADIUS else LEVEL1_CONFIG.STABLE_LAMP_SAFE_RADIUS
                    safeLights.add(Triple(lamp.x, lamp.z, rad))
                }
            }
            allDoors.addAll(ch.doors)
            for (st in ch.props) {
                if (st.type == PropType.WOOD_BARRICADE && st.isPlayerStructure && st.isSolid) allBarricades.add(st)
            }
        }

        val playerChunkX = Chunk.worldToChunkCoord(player.x)
        val playerChunkZ = Chunk.worldToChunkCoord(player.z)
        val playerInArrivalRing = floor == 0 && hypot(playerChunkX.toDouble(), playerChunkZ.toDouble()) < LEVEL1_CONFIG.ARRIVAL_SAFE_RING_CHUNKS
        val playerForwardX = sin(player.yawRad)
        val playerForwardZ = -cos(player.yawRad)
        val playerCell = chunkManager.getCellGlobal(Chunk.worldToCellCoord(player.x), Chunk.worldToCellCoord(player.z))
        val playerInDark = powerState == Level1PowerState.BLACKOUT || (playerCell?.isDarkZone == true && !player.flashlightOn)
        val playerInSafeLight = safeLights.any { hypot(player.x - it.first, player.z - it.second) <= it.third }

        // 2. Step each active entity
        val iter = entities.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.floor != floor) {
                if (!e.isDebug) {
                    e.farTimerSec += dt
                    if (e.farTimerSec >= ENTITY_CONFIG_L1.DESPAWN_TIMEOUT_SEC) iter.remove()
                }
                continue
            }

            if (e.attackCooldownSec > 0f) e.attackCooldownSec = (e.attackCooldownSec - dt).coerceAtLeast(0f)
            if (e.repathTimerSec > 0f) e.repathTimerSec = (e.repathTimerSec - dt).coerceAtLeast(0f)
            if (e.doorHitCooldownSec > 0f) e.doorHitCooldownSec = (e.doorHitCooldownSec - dt).coerceAtLeast(0f)
            if (e.barricadeHitCooldownSec > 0f) e.barricadeHitCooldownSec = (e.barricadeHitCooldownSec - dt).coerceAtLeast(0f)
            e.stateTimerSec += dt

            val distToPlayer = e.distanceTo(player.x, player.z)

            // Despawn distant non-debug entities (> 68 m for 30 s)
            if (!e.isDebug) {
                if (distToPlayer > ENTITY_CONFIG_L1.DESPAWN_DIST) {
                    e.farTimerSec += dt
                    if (e.farTimerSec >= ENTITY_CONFIG_L1.DESPAWN_TIMEOUT_SEC) {
                        iter.remove()
                        continue
                    }
                } else {
                    e.farTimerSec = 0f
                }
                // Smiler gradually retreats when LIGHT_ON returns outside closed dark rooms
                if (e.kind == Level1EntityKind.SMILER && powerState == Level1PowerState.LIGHT_ON && e.state == L1EntityState.DORMANT_DARK) {
                    val cell = chunkManager.getCellGlobal(Chunk.worldToCellCoord(e.x), Chunk.worldToCellCoord(e.z))
                    if (cell != null && !cell.isDarkZone && distToPlayer > 20f && e.stateTimerSec > 12f) {
                        iter.remove()
                        continue
                    }
                }
            }

            // Frozen inspection mode: keep entity anchored in place without moving or attacking
            if (freezeAi || e.frozen) {
                e.speed = 0f
                continue
            }

            // Check direct flashlight beam hitting entity
            val flashlightHitting = if (player.flashlightOn && distToPlayer < 16f && !ignorePlayer) {
                val dx = (e.x - player.x) / distToPlayer.coerceAtLeast(0.01f)
                val dz = (e.z - player.z) / distToPlayer.coerceAtLeast(0.01f)
                val dot = dx * playerForwardX + dz * playerForwardZ
                dot > 0.86f && hasLineOfSight(player.x, player.z, e.x, e.z, wallBlockers)
            } else false

            if (flashlightHitting) {
                e.flashlightExposureSec += dt
            } else {
                e.flashlightExposureSec = (e.flashlightExposureSec - dt * 1.5f).coerceAtLeast(0f)
            }

            val nearFlare = activeFlares.firstOrNull {
                hypot(it.first - e.x, it.second - e.z) <= ENTITY_CONFIG_L1.HOUND_FLARE_STUN_DIST
            }
            val nearSafeLight = safeLights.firstOrNull {
                hypot(it.first - e.x, it.second - e.z) <= it.third
            }

            val hasDirectLos = !ignorePlayer && !playerInArrivalRing && distToPlayer <= 20f &&
                hasLineOfSight(e.x, e.z, player.x, player.z, wallBlockers)

            val prevX = e.x
            val prevZ = e.z

            when (e.kind) {
                Level1EntityKind.FACELING -> stepFaceling(
                    e, dt, player, distToPlayer, hasDirectLos, ignorePlayer, chunkManager, wallBlockers
                )
                Level1EntityKind.SKIN_STEALER -> stepSkinStealer(
                    e, dt, nowMs, player, distToPlayer, hasDirectLos, flashlightHitting, ignorePlayer,
                    chunkManager, wallBlockers, allDoors, allBarricades, callbacks
                )
                Level1EntityKind.HOUND -> stepHound(
                    e, dt, nowMs, player, distToPlayer, hasDirectLos, playerInDark, nearFlare != null,
                    ignorePlayer, chunkManager, wallBlockers, allDoors, allBarricades, callbacks
                )
                Level1EntityKind.SMILER -> stepSmiler(
                    e, dt, nowMs, player, distToPlayer, hasDirectLos, playerInDark, playerInSafeLight,
                    flashlightHitting, nearFlare, nearSafeLight, ignorePlayer, chunkManager, wallBlockers, callbacks
                )
            }

            e.speed = if (dt > 0.001f) hypot(e.x - prevX, e.z - prevZ) / dt else 0f
        }
    }

    private fun stepFaceling(
        e: Level1EntityInstance,
        dt: Float,
        player: PlayerState,
        distToPlayer: Float,
        hasDirectLos: Boolean,
        ignorePlayer: Boolean,
        chunkManager: ChunkManager,
        wallBlockers: List<AABB>
    ) {
        when (e.state) {
            L1EntityState.WANDER -> {
                if (!ignorePlayer && hasDirectLos && distToPlayer < ENTITY_CONFIG_L1.FACELING_STARE_RANGE) {
                    val ang = atan2(player.x - e.x, player.z - e.z)
                    if (abs(wrapAngle(ang - e.yawRad)) < 1.25f) {
                        e.state = L1EntityState.STARE
                        e.stateTimerSec = 0f
                        e.path.clear()
                        return
                    }
                }
                if (hypot(e.targetX - e.x, e.targetZ - e.z) < 1.3f || e.stateTimerSec > 14f) {
                    pickPatrolPoint(e, chunkManager)
                    e.stateTimerSec = 0f
                }
                stepPathMove(e, e.targetX, e.targetZ, ENTITY_CONFIG_L1.FACELING_WANDER_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
            }
            L1EntityState.STARE -> {
                val targetYaw = atan2(player.x - e.x, player.z - e.z)
                e.yawRad = lerpAngle(e.yawRad, targetYaw, (dt * 4.5f).coerceAtMost(1f))
                if (!ignorePlayer && player.isSprinting && distToPlayer < ENTITY_CONFIG_L1.FACELING_SPRINT_SCARE_DIST) {
                    e.state = L1EntityState.FLEE
                    e.stateTimerSec = 0f
                    e.lastKnownX = player.x
                    e.lastKnownZ = player.z
                } else if (!hasDirectLos || distToPlayer > ENTITY_CONFIG_L1.FACELING_STARE_RANGE + 2.5f ||
                    e.stateTimerSec >= ENTITY_CONFIG_L1.FACELING_STARE_MAX_SEC
                ) {
                    e.state = L1EntityState.WANDER
                    e.stateTimerSec = 0f
                    pickPatrolPoint(e, chunkManager)
                }
            }
            L1EntityState.FLEE -> {
                val awayYaw = atan2(e.x - e.lastKnownX, e.z - e.lastKnownZ)
                val gx = e.x + sin(awayYaw) * 14f
                val gz = e.z + cos(awayYaw) * 14f
                stepPathMove(e, gx, gz, ENTITY_CONFIG_L1.FACELING_FLEE_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
                if (e.stateTimerSec >= ENTITY_CONFIG_L1.FACELING_FLEE_DURATION_SEC && distToPlayer > 14f) {
                    e.state = L1EntityState.WANDER
                    e.stateTimerSec = 0f
                    pickPatrolPoint(e, chunkManager)
                }
            }
            else -> {
                e.state = L1EntityState.WANDER
            }
        }
    }

    private fun stepSkinStealer(
        e: Level1EntityInstance,
        dt: Float,
        nowMs: Long,
        player: PlayerState,
        distToPlayer: Float,
        hasDirectLos: Boolean,
        flashlightHitting: Boolean,
        ignorePlayer: Boolean,
        chunkManager: ChunkManager,
        wallBlockers: List<AABB>,
        doors: List<DoorInstance>,
        barricades: List<WorldProp>,
        callbacks: Level1EntityCallbacks
    ) {
        if (e.state == L1EntityState.RETREAT_BLINDED) {
            if (nowMs < e.blindedUntilMs) {
                stepErraticRetreat(e, dt, player.x, player.z, ENTITY_CONFIG_L1.SKIN_BLINDED_SPEED, wallBlockers)
                return
            }
            e.state = L1EntityState.DISGUISED_PATROL
            e.stateTimerSec = 0f
            pickPatrolPoint(e, chunkManager)
            return
        }

        if (hasDirectLos) {
            e.lastKnownX = player.x
            e.lastKnownZ = player.z
            e.hasLastKnown = true
            e.noLosTimerSec = 0f
        } else {
            e.noLosTimerSec += dt
        }

        when (e.state) {
            L1EntityState.DISGUISED_PATROL -> {
                if (!ignorePlayer && hasDirectLos && distToPlayer <= ENTITY_CONFIG_L1.SKIN_STALK_DETECT_MAX) {
                    e.state = if (distToPlayer <= ENTITY_CONFIG_L1.SKIN_AMBUSH_TRIGGER_DIST) {
                        L1EntityState.AMBUSH_CHASE
                    } else {
                        L1EntityState.STALK
                    }
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                    return
                }
                if (hypot(e.targetX - e.x, e.targetZ - e.z) < 1.4f || e.stateTimerSec > 16f) {
                    pickPatrolPoint(e, chunkManager)
                    e.stateTimerSec = 0f
                }
                stepPathMove(e, e.targetX, e.targetZ, ENTITY_CONFIG_L1.SKIN_PATROL_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
            }
            L1EntityState.STALK -> {
                if (!ignorePlayer && hasDirectLos && (distToPlayer <= ENTITY_CONFIG_L1.SKIN_AMBUSH_TRIGGER_DIST || player.isSprinting)) {
                    e.state = L1EntityState.AMBUSH_CHASE
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                    return
                }
                if (e.noLosTimerSec >= ENTITY_CONFIG_L1.SKIN_STALK_GIVEUP_SEC) {
                    e.state = L1EntityState.DISGUISED_PATROL
                    e.stateTimerSec = 0f
                    pickPatrolPoint(e, chunkManager)
                    return
                }
                // Direct flashlight momentarily slows Skin-Stealer during STALK
                val spd = if (flashlightHitting) ENTITY_CONFIG_L1.SKIN_STALK_SPEED * 0.58f else ENTITY_CONFIG_L1.SKIN_STALK_SPEED
                val gx = if (hasDirectLos) player.x else e.lastKnownX
                val gz = if (hasDirectLos) player.z else e.lastKnownZ
                stepPathMove(e, gx, gz, spd, dt, chunkManager, wallBlockers, allowClosedDoors = false)
            }
            L1EntityState.AMBUSH_CHASE -> {
                if (e.noLosTimerSec >= ENTITY_CONFIG_L1.SKIN_CHASE_NO_LOS_SEC && !hasDirectLos) {
                    e.state = L1EntityState.DISGUISED_PATROL
                    e.targetX = e.lastKnownX
                    e.targetZ = e.lastKnownZ
                    e.stateTimerSec = 0f
                    e.doorBreakProgress = 0f
                    e.targetDoorId = null
                    return
                }
                val gx = if (hasDirectLos) player.x else e.lastKnownX
                val gz = if (hasDirectLos) player.z else e.lastKnownZ

                // Check closed wall_door in front — Skin-Stealer forces closed doors in 4-6 s!
                val blockingDoor = doors.firstOrNull { d ->
                    !d.isOpen && hypot(doorMidX(d) - e.x, doorMidZ(d) - e.z) < 1.65f
                }
                if (blockingDoor != null) {
                    e.targetDoorId = blockingDoor.id
                    e.yawRad = lerpAngle(e.yawRad, atan2(doorMidX(blockingDoor) - e.x, doorMidZ(blockingDoor) - e.z), (dt * 8f).coerceAtMost(1f))
                    e.doorBreakProgress += dt / LEVEL1_CONFIG.SKIN_STEALER_DOOR_BREAK_SEC
                    if (e.doorHitCooldownSec <= 0f) {
                        e.doorHitCooldownSec = 1.25f
                        val broken = e.doorBreakProgress >= 1f
                        if (broken) {
                            blockingDoor.isOpen = true
                            blockingDoor.targetAngleRad = DoorInstance.OPEN_ANGLE_RAD
                            e.doorBreakProgress = 0f
                            e.targetDoorId = null
                        }
                        callbacks.onDoorBang(blockingDoor, broken)
                    }
                    return
                } else {
                    e.doorBreakProgress = 0f
                    e.targetDoorId = null
                }

                // Check barricade_high obstacle — Skin-Stealer strikes barricades!
                val blockingBarricade = barricades.firstOrNull { b ->
                    hypot(b.aabb.centerX - e.x, b.aabb.centerZ - e.z) < 1.75f
                }
                if (blockingBarricade != null && e.barricadeHitCooldownSec <= 0f) {
                    e.barricadeHitCooldownSec = 1.35f
                    callbacks.onBarricadeHit(blockingBarricade, LEVEL1_CONFIG.BARRICADE_SKIN_STEALER_HIT_DMG)
                }

                stepPathMove(e, gx, gz, ENTITY_CONFIG_L1.SKIN_CHASE_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = true)

                if (!ignorePlayer && distToPlayer <= ENTITY_CONFIG_L1.SKIN_ATTACK_RANGE && e.attackCooldownSec <= 0f) {
                    e.attackCooldownSec = ENTITY_CONFIG_L1.SKIN_ATTACK_COOLDOWN_SEC
                    callbacks.onPlayerDamaged(e.kind, ENTITY_CONFIG_L1.SKIN_ATTACK_DAMAGE, 14f, e.x, e.z)
                }
            }
            else -> e.state = L1EntityState.DISGUISED_PATROL
        }
    }

    private fun stepHound(
        e: Level1EntityInstance,
        dt: Float,
        nowMs: Long,
        player: PlayerState,
        distToPlayer: Float,
        hasDirectLos: Boolean,
        playerInDark: Boolean,
        nearFlare: Boolean,
        ignorePlayer: Boolean,
        chunkManager: ChunkManager,
        wallBlockers: List<AABB>,
        doors: List<DoorInstance>,
        barricades: List<WorldProp>,
        callbacks: Level1EntityCallbacks
    ) {
        // Hound stunned by direct flashlight (~1.5s) or flare (< 5m)
        if (e.state != L1EntityState.STUNNED_LIGHT &&
            (nearFlare || e.flashlightExposureSec >= ENTITY_CONFIG_L1.HOUND_FLASHLIGHT_STUN_HOLD_SEC)
        ) {
            e.state = L1EntityState.STUNNED_LIGHT
            e.stunnedUntilMs = nowMs + (ENTITY_CONFIG_L1.HOUND_FLASHLIGHT_STUN_DUR_SEC * 1000f).toLong()
            e.flashlightExposureSec = 0f
            e.stateTimerSec = 0f
            callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
        }

        if (e.state == L1EntityState.STUNNED_LIGHT) {
            if (nowMs < e.stunnedUntilMs) {
                stepErraticRetreat(e, dt, player.x, player.z, ENTITY_CONFIG_L1.HOUND_STUNNED_SPEED, wallBlockers)
                return
            }
            if (!ignorePlayer && hasDirectLos && distToPlayer < 4.0f && !player.flashlightOn) {
                e.state = L1EntityState.LUNGE_CHASE
            } else {
                e.state = L1EntityState.PROWL
                pickPatrolPoint(e, chunkManager)
            }
            e.stateTimerSec = 0f
            return
        }

        val losRange = if (playerInDark) ENTITY_CONFIG_L1.HOUND_LOS_DARK else ENTITY_CONFIG_L1.HOUND_LOS_LIT
        val canSee = hasDirectLos && distToPlayer <= losRange
        if (canSee) {
            e.lastKnownX = player.x
            e.lastKnownZ = player.z
            e.hasLastKnown = true
            e.noLosTimerSec = 0f
        } else {
            e.noLosTimerSec += dt
        }

        when (e.state) {
            L1EntityState.PROWL -> {
                if (canSee) {
                    e.state = L1EntityState.LUNGE_CHASE
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                    return
                }
                if (hypot(e.targetX - e.x, e.targetZ - e.z) < 1.3f || e.stateTimerSec > 13f) {
                    pickPatrolPoint(e, chunkManager)
                    e.stateTimerSec = 0f
                }
                stepPathMove(e, e.targetX, e.targetZ, ENTITY_CONFIG_L1.HOUND_PROWL_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
            }
            L1EntityState.INVESTIGATE_NOISE -> {
                if (canSee) {
                    e.state = L1EntityState.LUNGE_CHASE
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                    return
                }
                if (!e.sniffing) {
                    if (hypot(e.targetX - e.x, e.targetZ - e.z) < 1.4f) {
                        e.sniffing = true
                        e.sniffTimerSec = ENTITY_CONFIG_L1.HOUND_SNIFF_SEC
                    } else {
                        stepPathMove(e, e.targetX, e.targetZ, ENTITY_CONFIG_L1.HOUND_INVESTIGATE_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
                    }
                } else {
                    e.sniffTimerSec -= dt
                    e.yawRad = wrapAngle(e.yawRad + sin(e.sniffTimerSec * 3.1f) * 1.4f * dt)
                    if (e.sniffTimerSec <= 0f) {
                        e.sniffing = false
                        e.investigatePriority = 0
                        e.state = L1EntityState.PROWL
                        pickPatrolPoint(e, chunkManager)
                    }
                }
            }
            L1EntityState.LUNGE_CHASE -> {
                if (!canSee && e.noLosTimerSec >= ENTITY_CONFIG_L1.HOUND_CHASE_NO_LOS_SEC) {
                    e.state = L1EntityState.INVESTIGATE_NOISE
                    e.targetX = e.lastKnownX
                    e.targetZ = e.lastKnownZ
                    e.sniffing = false
                    e.stateTimerSec = 0f
                    return
                }
                // Hound cannot open closed doors and is strongly blocked by barricades
                val blockedByClosedDoor = doors.any { !it.isOpen && hypot(doorMidX(it) - e.x, doorMidZ(it) - e.z) < 1.45f }
                val blockedByBarricade = barricades.any { hypot(it.aabb.centerX - e.x, it.aabb.centerZ - e.z) < 1.65f }
                val spd = when {
                    blockedByClosedDoor -> 0f
                    blockedByBarricade -> ENTITY_CONFIG_L1.HOUND_CHASE_SPEED * 0.25f
                    else -> ENTITY_CONFIG_L1.HOUND_CHASE_SPEED
                }
                val gx = if (canSee) player.x else e.lastKnownX
                val gz = if (canSee) player.z else e.lastKnownZ
                if (spd > 0.1f) {
                    stepPathMove(e, gx, gz, spd, dt, chunkManager, wallBlockers, allowClosedDoors = false)
                }
                if (!ignorePlayer && distToPlayer <= ENTITY_CONFIG_L1.HOUND_ATTACK_RANGE && e.attackCooldownSec <= 0f && !blockedByClosedDoor) {
                    e.attackCooldownSec = ENTITY_CONFIG_L1.HOUND_ATTACK_COOLDOWN_SEC
                    callbacks.onPlayerDamaged(e.kind, ENTITY_CONFIG_L1.HOUND_ATTACK_DAMAGE, 10f, e.x, e.z)
                }
            }
            else -> e.state = L1EntityState.PROWL
        }
    }

    private fun stepSmiler(
        e: Level1EntityInstance,
        dt: Float,
        nowMs: Long,
        player: PlayerState,
        distToPlayer: Float,
        hasDirectLos: Boolean,
        playerInDark: Boolean,
        playerInSafeLight: Boolean,
        flashlightHitting: Boolean,
        nearFlare: Pair<Float, Float>?,
        nearSafeLight: Triple<Float, Float, Float>?,
        ignorePlayer: Boolean,
        chunkManager: ChunkManager,
        wallBlockers: List<AABB>,
        callbacks: Level1EntityCallbacks
    ) {
        // Warm light / SAFE lamp / active flare strictly repels Smiler (< 4.5 m or inside SAFE radius)
        val repelSource: Pair<Float, Float>? = when {
            nearSafeLight != null -> nearSafeLight.first to nearSafeLight.second
            nearFlare != null && hypot(nearFlare.first - e.x, nearFlare.second - e.z) < ENTITY_CONFIG_L1.SMILER_WARM_LIGHT_REPEL_DIST ->
                nearFlare.first to nearFlare.second
            else -> null
        }

        if (repelSource != null && e.state != L1EntityState.REPELLED) {
            e.state = L1EntityState.REPELLED
            e.lastKnownX = repelSource.first
            e.lastKnownZ = repelSource.second
            e.stateTimerSec = 0f
            callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
        }

        if (e.state == L1EntityState.REPELLED) {
            val awayYaw = atan2(e.x - e.lastKnownX, e.z - e.lastKnownZ)
            e.yawRad = lerpAngle(e.yawRad, awayYaw, (dt * 6f).coerceAtMost(1f))
            val spd = if (nowMs < e.blindedUntilMs) ENTITY_CONFIG_L1.SMILER_REPELLED_SPEED * 0.65f else ENTITY_CONFIG_L1.SMILER_REPELLED_SPEED
            moveWithSliding(e, sin(awayYaw) * spd, cos(awayYaw) * spd, dt, wallBlockers)
            if (e.stateTimerSec >= 3.2f && repelSource == null && nowMs >= e.blindedUntilMs) {
                e.state = L1EntityState.DORMANT_DARK
                e.stateTimerSec = 0f
            }
            return
        }

        if (hasDirectLos) {
            e.lastKnownX = player.x
            e.lastKnownZ = player.z
            e.hasLastKnown = true
            e.noLosTimerSec = 0f
        } else {
            e.noLosTimerSec += dt
        }

        when (e.state) {
            L1EntityState.DORMANT_DARK -> {
                if (ignorePlayer || playerInSafeLight) return
                if (hasDirectLos && player.flashlightOn && distToPlayer <= ENTITY_CONFIG_L1.SMILER_LIGHT_TRACK_RANGE) {
                    e.state = L1EntityState.TRACK_LIGHT
                    e.stateTimerSec = 0f
                } else if (hasDirectLos && (distToPlayer <= ENTITY_CONFIG_L1.SMILER_DARK_RUSH_RANGE || (playerInDark && player.isSprinting && distToPlayer < 10f))) {
                    e.state = L1EntityState.RUSH_CHASE
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                }
            }
            L1EntityState.TRACK_LIGHT -> {
                if (ignorePlayer || playerInSafeLight || (!player.flashlightOn && distToPlayer > 7f)) {
                    e.state = L1EntityState.DORMANT_DARK
                    e.stateTimerSec = 0f
                    return
                }
                val gx = player.x
                val gz = player.z
                stepPathMove(e, gx, gz, ENTITY_CONFIG_L1.SMILER_TRACK_SPEED, dt, chunkManager, wallBlockers, allowClosedDoors = false)
                if ((flashlightHitting && e.stateTimerSec >= ENTITY_CONFIG_L1.SMILER_TRACK_RUSH_SEC) ||
                    distToPlayer <= ENTITY_CONFIG_L1.SMILER_DARK_RUSH_RANGE
                ) {
                    e.state = L1EntityState.RUSH_CHASE
                    e.stateTimerSec = 0f
                    callbacks.onEntitySound(e.kind, e.state, e.x, e.z)
                }
            }
            L1EntityState.RUSH_CHASE -> {
                if (playerInSafeLight) {
                    e.state = L1EntityState.REPELLED
                    e.lastKnownX = player.x
                    e.lastKnownZ = player.z
                    e.stateTimerSec = 0f
                    return
                }
                if (!hasDirectLos && e.noLosTimerSec >= ENTITY_CONFIG_L1.SMILER_CHASE_NO_LOS_SEC) {
                    e.state = L1EntityState.DORMANT_DARK
                    e.stateTimerSec = 0f
                    return
                }
                val slowMult = if (nowMs < e.blindedUntilMs) 0.42f else 1.0f
                val gx = if (hasDirectLos) player.x else e.lastKnownX
                val gz = if (hasDirectLos) player.z else e.lastKnownZ
                stepPathMove(e, gx, gz, ENTITY_CONFIG_L1.SMILER_CHASE_SPEED * slowMult, dt, chunkManager, wallBlockers, allowClosedDoors = false)
                if (!ignorePlayer && distToPlayer <= ENTITY_CONFIG_L1.SMILER_ATTACK_RANGE && e.attackCooldownSec <= 0f) {
                    e.attackCooldownSec = ENTITY_CONFIG_L1.SMILER_ATTACK_COOLDOWN_SEC
                    callbacks.onPlayerDamaged(e.kind, ENTITY_CONFIG_L1.SMILER_ATTACK_DAMAGE, 20f, e.x, e.z)
                }
            }
            else -> e.state = L1EntityState.DORMANT_DARK
        }
    }

    private fun trySpawnAmbientEntity(
        player: PlayerState,
        chunkManager: ChunkManager,
        powerState: Level1PowerState,
        wallBlockers: List<AABB>
    ) {
        val floor = chunkManager.currentFloor
        val fb = LEVEL1_CONFIG.forFloor(floor)
        val maxCap = minOf(fb.maxEntitiesPerSector, ENTITY_CONFIG_L1.SOLO_MAX_ACTIVE_NEAR)
        val nearActive = entities.count {
            !it.isDebug && it.floor == floor && it.distanceTo(player.x, player.z) <= ENTITY_CONFIG_L1.SOLO_ACTIVE_RADIUS
        }
        if (nearActive >= maxCap) return

        // Chance scaled by entityMult and power phase
        val baseChance = if (powerState == Level1PowerState.BLACKOUT) 0.58f else 0.36f
        if (rng.nextFloat() > (baseChance * fb.entityMult).coerceAtMost(0.92f)) return

        val playerChunkX = Chunk.worldToChunkCoord(player.x)
        val playerChunkZ = Chunk.worldToChunkCoord(player.z)
        val inArrivalRing = floor == 0 && hypot(playerChunkX.toDouble(), playerChunkZ.toDouble()) < LEVEL1_CONFIG.ARRIVAL_SAFE_RING_CHUNKS
        val kind = if (inArrivalRing) {
            Level1EntityKind.FACELING
        } else {
            ENTITY_CONFIG_L1.pickByPower(rng.nextDouble(), powerState)
        }

        // Gather exclusions (trader_outpost, SAFE lamps, stair landings)
        val exclusions = ArrayList<Triple<Float, Float, Float>>()
        for (ch in chunkManager.getLoadedChunks()) {
            if (ch.level != LevelType.LEVEL_1 || ch.floor != floor || ch.isPortalPreview) continue
            ch.level1Npc?.let { exclusions.add(Triple(it.campCenterX, it.campCenterZ, LEVEL1_CONFIG.TRADER_OUTPOST_SAFE_RADIUS + 1.5f)) }
            ch.stairPortal?.let { exclusions.add(Triple(it.worldX, it.worldZ, LEVEL1_CONFIG.STAIR_EXCLUSION_RADIUS)) }
            for (lamp in ch.lamps) {
                if (lamp.isStableRefuge) exclusions.add(Triple(lamp.x, lamp.z, LEVEL1_CONFIG.STABLE_LAMP_SAFE_RADIUS + 1.5f))
            }
        }

        for (attempt in 0 until 24) {
            val ang = rng.nextFloat() * (2f * PI.toFloat())
            val dist = ENTITY_CONFIG_L1.SPAWN_DIST_MIN + rng.nextFloat() * (ENTITY_CONFIG_L1.SPAWN_DIST_MAX - ENTITY_CONFIG_L1.SPAWN_DIST_MIN)
            val cx = player.x + cos(ang) * dist
            val cz = player.z + sin(ang) * dist
            val gx = Chunk.worldToCellCoord(cx)
            val gz = Chunk.worldToCellCoord(cz)
            val cell = chunkManager.getCellGlobal(gx, gz) ?: continue
            if (cell.roomType == RoomType.SOLID_VOID || cell.zoneType == ZoneType.SAFE) continue
            val wx = (gx + 0.5f) * Chunk.CELL_SIZE
            val wz = (gz + 0.5f) * Chunk.CELL_SIZE
            if (exclusions.any { hypot(wx - it.first, wz - it.second) < it.third }) continue
            if (hasLineOfSight(wx, wz, player.x, player.z, wallBlockers)) continue

            val inst = Level1EntityInstance(
                id = "l1_${kind.name.lowercase()}_${seq++}",
                kind = kind,
                floor = floor,
                x = wx,
                z = wz,
                yawRad = atan2(player.x - wx, player.z - wz),
                state = L1EntityState.defaultFor(kind),
                isDebug = false,
                targetX = wx,
                targetZ = wz
            )
            pickPatrolPoint(inst, chunkManager)
            entities.add(inst)
            return
        }
    }

    private fun pickPatrolPoint(e: Level1EntityInstance, chunkManager: ChunkManager) {
        for (i in 0 until 12) {
            val ang = rng.nextFloat() * (2f * PI.toFloat())
            val dist = 8f + rng.nextFloat() * 14f
            val cx = e.x + cos(ang) * dist
            val cz = e.z + sin(ang) * dist
            val gx = Chunk.worldToCellCoord(cx)
            val gz = Chunk.worldToCellCoord(cz)
            val cell = chunkManager.getCellGlobal(gx, gz)
            if (cell != null && cell.roomType != RoomType.SOLID_VOID && cell.zoneType != ZoneType.SAFE) {
                e.targetX = (gx + 0.5f) * Chunk.CELL_SIZE
                e.targetZ = (gz + 0.5f) * Chunk.CELL_SIZE
                e.repathTimerSec = 0f
                return
            }
        }
        e.targetX = e.x
        e.targetZ = e.z
    }

    private fun stepErraticRetreat(
        e: Level1EntityInstance,
        dt: Float,
        fromX: Float,
        fromZ: Float,
        speed: Float,
        wallBlockers: List<AABB>
    ) {
        e.erraticTimerSec -= dt
        if (e.erraticTimerSec <= 0f) {
            e.erraticTimerSec = 0.45f + rng.nextFloat() * 0.4f
            e.erraticYawOffset = (rng.nextFloat() - 0.5f) * 2.0f
        }
        val awayYaw = atan2(e.x - fromX, e.z - fromZ) + e.erraticYawOffset
        e.yawRad = lerpAngle(e.yawRad, awayYaw, (dt * 4.5f).coerceAtMost(1f))
        moveWithSliding(e, sin(e.yawRad) * speed, cos(e.yawRad) * speed, dt, wallBlockers)
    }

    private fun stepPathMove(
        e: Level1EntityInstance,
        goalX: Float,
        goalZ: Float,
        speed: Float,
        dt: Float,
        chunkManager: ChunkManager,
        wallBlockers: List<AABB>,
        allowClosedDoors: Boolean
    ) {
        val distToGoal = hypot(goalX - e.x, goalZ - e.z)
        if (distToGoal < 0.7f) {
            e.path.clear()
            return
        }
        val startGx = Chunk.worldToCellCoord(e.x)
        val startGz = Chunk.worldToCellCoord(e.z)
        val goalGx = Chunk.worldToCellCoord(goalX)
        val goalGz = Chunk.worldToCellCoord(goalZ)

        if (e.repathTimerSec <= 0f || e.path.isEmpty()) {
            computeAStarPath(e, startGx, startGz, goalGx, goalGz, chunkManager, allowClosedDoors)
            e.repathTimerSec = if (e.state.isHostileChase) 0.50f else 1.15f
        }

        var steerX = goalX
        var steerZ = goalZ
        while (e.path.isNotEmpty()) {
            val wp = e.path.first()
            val wx = (wp.first + 0.5f) * Chunk.CELL_SIZE
            val wz = (wp.second + 0.5f) * Chunk.CELL_SIZE
            if (hypot(wx - e.x, wz - e.z) < 0.78f) {
                e.path.removeAt(0)
            } else {
                steerX = wx
                steerZ = wz
                break
            }
        }

        val dx = steerX - e.x
        val dz = steerZ - e.z
        val len = hypot(dx, dz)
        if (len > 0.01f) {
            e.yawRad = lerpAngle(e.yawRad, atan2(dx, dz), (dt * 7.5f).coerceAtMost(1f))
            moveWithSliding(e, (dx / len) * speed, (dz / len) * speed, dt, wallBlockers)
        }
    }

    private fun moveWithSliding(e: Level1EntityInstance, vx: Float, vz: Float, dt: Float, colliders: List<AABB>) {
        val r = 0.34f
        val h = 1.90f
        val nextX = e.x + vx * dt
        val boxX = AABB(nextX - r, 0.05f, e.z - r, nextX + r, h, e.z + r)
        if (colliders.none { it.intersects(boxX) }) e.x = nextX
        val nextZ = e.z + vz * dt
        val boxZ = AABB(e.x - r, 0.05f, nextZ - r, e.x + r, h, nextZ + r)
        if (colliders.none { it.intersects(boxZ) }) e.z = nextZ
    }

    private fun computeAStarPath(
        e: Level1EntityInstance,
        startGx: Int,
        startGz: Int,
        goalGx: Int,
        goalGz: Int,
        chunkManager: ChunkManager,
        allowClosedDoors: Boolean
    ) {
        e.path.clear()
        if (startGx == goalGx && startGz == goalGz) return
        val start = startGx to startGz
        val goal = goalGx to goalGz
        val open = ArrayList<Pair<Pair<Int, Int>, Float>>(64)
        val gScore = HashMap<Pair<Int, Int>, Float>(96)
        val cameFrom = HashMap<Pair<Int, Int>, Pair<Int, Int>>(96)
        val closed = HashSet<Pair<Int, Int>>(96)

        fun h(p: Pair<Int, Int>): Float = (abs(goalGx - p.first) + abs(goalGz - p.second)).toFloat()

        gScore[start] = 0f
        open.add(start to h(start))
        var bestNode = start
        var bestH = h(start)
        var expansions = 0
        val maxExpansions = 150
        val maxRadius = 14

        while (open.isNotEmpty() && expansions < maxExpansions) {
            var bestIdx = 0
            for (i in 1 until open.size) {
                if (open[i].second < open[bestIdx].second) bestIdx = i
            }
            val cur = open.removeAt(bestIdx).first
            if (!closed.add(cur)) continue
            expansions++
            val curH = h(cur)
            if (curH < bestH) {
                bestH = curH
                bestNode = cur
            }
            if (cur == goal) {
                bestNode = cur
                break
            }
            val curCell = chunkManager.getCellGlobal(cur.first, cur.second)
            val baseG = gScore[cur] ?: 0f

            for (dir in DIRS) {
                val nx = cur.first + dir[0]
                val nz = cur.second + dir[1]
                if (abs(nx - startGx) > maxRadius || abs(nz - startGz) > maxRadius) continue
                val next = nx to nz
                if (next in closed) continue
                val nextCell = chunkManager.getCellGlobal(nx, nz) ?: continue
                if (nextCell.roomType == RoomType.SOLID_VOID) continue
                if (curCell != null && isEdgeBlocked(curCell, nextCell, dir[0], dir[1], allowClosedDoors)) continue
                val ax = (cur.first + 0.5f) * Chunk.CELL_SIZE
                val az = (cur.second + 0.5f) * Chunk.CELL_SIZE
                val wx = (nx + 0.5f) * Chunk.CELL_SIZE
                val wz = (nz + 0.5f) * Chunk.CELL_SIZE
                if (chunkManager.isEdgeBlockedByDiagWall(ax, az, wx, wz)) continue
                val safePenalty = if (nextCell.zoneType == ZoneType.SAFE && e.kind == Level1EntityKind.SMILER) 80f else 0f
                val tentativeG = baseG + 1f + safePenalty
                if (tentativeG < (gScore[next] ?: Float.POSITIVE_INFINITY)) {
                    cameFrom[next] = cur
                    gScore[next] = tentativeG
                    open.add(next to (tentativeG + h(next)))
                }
            }
        }

        val rev = ArrayList<Pair<Int, Int>>(32)
        var trace = bestNode
        var guard = 0
        while (trace != start && guard < 100) {
            rev.add(trace)
            trace = cameFrom[trace] ?: break
            guard++
        }
        for (i in rev.lastIndex downTo 0) e.path.add(rev[i])
    }

    private fun isPassable(w: WallType, allowDoors: Boolean): Boolean =
        w == WallType.OPEN || (allowDoors && w == WallType.DOORWAY) || w == WallType.DOORWAY

    private fun isEdgeBlocked(a: ArchitectureCell, b: ArchitectureCell, dx: Int, dz: Int, allowDoors: Boolean): Boolean = when {
        dz == -1 -> !isPassable(a.north, allowDoors) || !isPassable(b.south, allowDoors)
        dz == 1 -> !isPassable(a.south, allowDoors) || !isPassable(b.north, allowDoors)
        dx == 1 -> !isPassable(a.east, allowDoors) || !isPassable(b.west, allowDoors)
        dx == -1 -> !isPassable(a.west, allowDoors) || !isPassable(b.east, allowDoors)
        else -> false
    }

    private fun hasLineOfSight(ax: Float, az: Float, bx: Float, bz: Float, blockers: List<AABB>): Boolean {
        val dx = bx - ax
        val dz = bz - az
        val dist = hypot(dx, dz)
        if (dist < 0.35f) return true
        val steps = (dist / 0.55f).toInt().coerceAtLeast(1)
        for (i in 1 until steps) {
            val t = i.toFloat() / steps
            val sx = ax + dx * t
            val sz = az + dz * t
            for (b in blockers) {
                if (sx in b.minX..b.maxX && sz in b.minZ..b.maxZ && b.maxY > 1.0f) return false
            }
        }
        return true
    }

    private fun wrapAngle(a: Float): Float {
        var r = a
        val twoPi = (2.0 * PI).toFloat()
        while (r > PI) r -= twoPi
        while (r < -PI) r += twoPi
        return r
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float =
        wrapAngle(a + wrapAngle(b - a) * t.coerceIn(0f, 1f))

    private fun doorMidX(d: DoorInstance): Float = if (d.horizontal) d.hingeX + d.width * 0.5f else d.hingeX

    private fun doorMidZ(d: DoorInstance): Float = if (d.horizontal) d.hingeZ else d.hingeZ + d.width * 0.5f

    companion object {
        private val DIRS = arrayOf(
            intArrayOf(0, -1),
            intArrayOf(0, 1),
            intArrayOf(1, 0),
            intArrayOf(-1, 0)
        )
    }
}
