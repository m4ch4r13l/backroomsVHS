package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.LevelType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Exact 4-state FSM for the Level 0 Howler (Bacteria).
 */
enum class HowlerState {
    PATROL,
    INVESTIGATE_NOISE,
    CHASE,
    BLINDED;

    companion object {
        fun fromWire(raw: String?): HowlerState =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PATROL
    }
}

/**
 * Central tuning table for the Level 0 Howler (Bacteria).
 * Mirrors the server-side HOWLER_CONFIG in backend/worker.ts.
 */
object HOWLER_CONFIG {
    // Movement speeds (m/s)
    const val PATROL_SPEED = 1.8f
    const val INVESTIGATE_SPEED = 3.0f
    const val CHASE_SPEED = 4.6f
    const val BLINDED_SPEED = 0.6f

    // Vision & detection (m)
    const val LOS_LIT_RANGE = 11.0f
    const val LOS_STEALTH_RANGE = 5.5f
    const val CLOSE_CONTACT_SENSE = 1.85f

    // Patrol & Investigate timing (s)
    const val CORNER_PAUSE_MIN_SEC = 1.0f
    const val CORNER_PAUSE_MAX_SEC = 2.0f
    const val SCAN_DURATION_SEC = 4.0f
    const val SECTOR_SPAN_CHUNKS = 4

    // Chase & Blinded timing (s / m)
    const val CHASE_HOLD_SEC = 5.0f
    const val CHASE_VHS_RADIUS = 12.0f
    const val CAN_DISTRACT_RADIUS = 29.0f
    const val BLIND_DURATION_SEC = 5.0f
    const val BLIND_RECOVERY_SEC = 1.5f
    const val EXTINGUISHER_RANGE = 5.0f
    const val EXTINGUISHER_FRONTAL_DOT = 0.45f

    // Combat & close-range sanity drain (allows surviving 1 strong hit and fleeing)
    const val ATTACK_RANGE = 1.55f
    const val ATTACK_DAMAGE = 55.0f
    const val ATTACK_COOLDOWN_SEC = 1.45f
    const val SANITY_DRAIN_RADIUS = 4.5f
    const val SANITY_DRAIN_PER_SEC = 6.5f

    // Audio cadence (s)
    const val PATROL_HOWL_MIN_SEC = 9.0f
    const val PATROL_HOWL_MAX_SEC = 16.5f
    const val INVESTIGATE_ECHO_MIN_SEC = 5.0f
    const val INVESTIGATE_ECHO_MAX_SEC = 10.5f

    // Spawn & Despawn rules (Level 0, floor 0 only)
    const val SAFE_RING_CHUNKS = 4
    const val SOLO_ACTIVE_CAP_RADIUS = 48.0f
    const val SPAWN_EVAL_INTERVAL_SEC = 50.0f
    const val SPAWN_PROBABILITY = 0.24f
    const val DESPAWN_COOLDOWN_SEC = 240.0f
    const val SPAWN_DIST_MIN = 24.0f
    const val SPAWN_DIST_MAX = 42.0f
    const val DESPAWN_DIST = 64.0f
    const val DESPAWN_TIMEOUT_SEC = 30.0f

    // Navigation
    const val ENTITY_RADIUS = 0.30f
    const val ENTITY_HEIGHT = 2.65f
}

/**
 * Authoritative Level 0 Howler (Bacteria) controller for Solo mode and smooth client-side
 * interpolation target for Online SectorRoom snapshots.
 */
class HowlerAI {
    var id: String = "howler_l0"
    var active: Boolean = false
    var isDebugSpawned: Boolean = false
    var state: HowlerState = HowlerState.PATROL

    var x: Float = 0f
    var z: Float = 0f
    var yawRad: Float = 0f
    var targetX: Float = 0f
    var targetZ: Float = 0f
    var blindedUntilMs: Long = 0L

    var currentSpeed: Float = 0f
    var headLookOffsetDeg: Float = 0f
    var attackSwingCount: Int = 0
        private set

    // Internal FSM timers & navigation
    private var stateTimerSec = 0f
    private var cornerPauseLeftSec = 0f
    private var scanTimerLeftSec = 0f
    private var chaseHoldLeftSec = 0f
    private var blindedTimerSec = 0f
    private var blindRecoveryLeftSec = 0f
    private var attackCooldownSec = 0f
    private var currentNoisePriority = 0
    private var hasDirectLosToPlayer = false
    private var sectorOriginCx = 0
    private var sectorOriginCz = 0

    // Spawn/despawn lifecycle (solo mode)
    private var spawnEvalTimerSec = 18f
    private var respawnCooldownSec = 0f
    private var farFromPlayerSec = 0f

    // Audio cue timers
    private var patrolHowlTimerSec = 6f
    private var investigateEchoTimerSec = 4f
    private var erraticTurnTimerSec = 0f
    private var erraticYawBias = 0f

    // Pathing
    private val path = ArrayList<Pair<Int, Int>>(48)
    private var repathTimerSec = 0f
    private var stuckTimerSec = 0f
    private var lastStuckCheckX = 0f
    private var lastStuckCheckZ = 0f
    private var rng = Random(System.nanoTime())

    // Network interpolation targets (Online mode)
    private var netTargetX = 0f
    private var netTargetZ = 0f
    private var netTargetYaw = 0f
    private var netInitialized = false

    fun resetAll() {
        active = false
        isDebugSpawned = false
        state = HowlerState.PATROL
        currentSpeed = 0f
        headLookOffsetDeg = 0f
        blindedUntilMs = 0L
        blindedTimerSec = 0f
        blindRecoveryLeftSec = 0f
        attackCooldownSec = 0f
        cornerPauseLeftSec = 0f
        scanTimerLeftSec = 0f
        chaseHoldLeftSec = 0f
        currentNoisePriority = 0
        hasDirectLosToPlayer = false
        spawnEvalTimerSec = 22f
        respawnCooldownSec = 0f
        farFromPlayerSec = 0f
        patrolHowlTimerSec = 7f
        investigateEchoTimerSec = 4f
        path.clear()
        netInitialized = false
    }

    fun isInSafeRing(worldX: Float, worldZ: Float): Boolean {
        val cx = Chunk.worldToChunkCoord(worldX)
        val cz = Chunk.worldToChunkCoord(worldZ)
        return hypot(cx.toDouble(), cz.toDouble()) < HOWLER_CONFIG.SAFE_RING_CHUNKS
    }

    fun distanceTo(px: Float, pz: Float): Float =
        if (!active) 999f else hypot(px - x, pz - z)

    fun isBlindedNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        active && (state == HowlerState.BLINDED || blindedTimerSec > 0f || blindedUntilMs > nowMs)

    fun despawn(startCooldown: Boolean) {
        active = false
        isDebugSpawned = false
        state = HowlerState.PATROL
        currentSpeed = 0f
        blindedTimerSec = 0f
        blindedUntilMs = 0L
        farFromPlayerSec = 0f
        path.clear()
        netInitialized = false
        if (startCooldown) {
            respawnCooldownSec = HOWLER_CONFIG.DESPAWN_COOLDOWN_SEC
        }
    }

    /**
     * Creative Mode / Debug in-game spawn button: places the Howler around a nearby corner or
     * 10-16 m away (even inside the safe ring so developers can inspect all 4 states).
     */
    fun spawnForDebug(
        player: PlayerState,
        chunkManager: ChunkManager,
        losBlockers: List<AABB>
    ): Boolean {
        if (chunkManager.currentLevel != LevelType.LEVEL_0 || chunkManager.currentFloor != 0) {
            return false
        }
        val (sx, sz) = findSpawnLocation(
            playerX = player.x,
            playerZ = player.z,
            minDist = 11f,
            maxDist = 18f,
            respectSafeRing = false,
            requireNoLos = false,
            chunkManager = chunkManager,
            losBlockers = losBlockers
        ) ?: Pair(player.x + sin(player.yawRad) * 11f, player.z - cos(player.yawRad) * 11f)

        activateAt(sx, sz, debug = true)
        return true
    }

    private fun activateAt(sx: Float, sz: Float, debug: Boolean) {
        id = "howler_l0_${System.currentTimeMillis() and 0xFFFF}"
        active = true
        isDebugSpawned = debug
        state = HowlerState.PATROL
        x = sx
        z = sz
        targetX = sx
        targetZ = sz
        yawRad = rng.nextFloat() * (2f * PI.toFloat())
        currentSpeed = 0f
        headLookOffsetDeg = 0f
        blindedTimerSec = 0f
        blindedUntilMs = 0L
        blindRecoveryLeftSec = 0f
        attackCooldownSec = 0.8f
        cornerPauseLeftSec = 0.5f
        scanTimerLeftSec = 0f
        chaseHoldLeftSec = 0f
        currentNoisePriority = 0
        farFromPlayerSec = 0f
        patrolHowlTimerSec = 4.5f
        investigateEchoTimerSec = 4.0f
        sectorOriginCx = Math.floorDiv(Chunk.worldToChunkCoord(sx), HOWLER_CONFIG.SECTOR_SPAN_CHUNKS) * HOWLER_CONFIG.SECTOR_SPAN_CHUNKS
        sectorOriginCz = Math.floorDiv(Chunk.worldToChunkCoord(sz), HOWLER_CONFIG.SECTOR_SPAN_CHUNKS) * HOWLER_CONFIG.SECTOR_SPAN_CHUNKS
        path.clear()
        repathTimerSec = 0f
        stuckTimerSec = 0f
        lastStuckCheckX = sx
        lastStuckCheckZ = sz
    }

    /**
     * Unified noise reception following exact Howler priority and empty_can rules.
     */
    fun hearNoise(event: NoiseEvent) {
        if (!active || state == HowlerState.BLINDED || blindedTimerSec > 0f) return
        val dist = hypot(event.x - x, event.z - z)
        if (dist > event.radius) return

        // Respect safe ring for natural Howlers
        if (!isDebugSpawned && isInSafeRing(event.x, event.z) && state != HowlerState.CHASE) {
            return
        }

        if (state == HowlerState.CHASE) {
            // In CHASE, an empty_can impact within 29 m when no direct LoS distracts the Howler
            if (event.type == NoiseType.EMPTY_CAN &&
                dist <= HOWLER_CONFIG.CAN_DISTRACT_RADIUS &&
                !hasDirectLosToPlayer
            ) {
                transitionToInvestigate(event.x, event.z, event.priority)
            }
            return
        }

        // PATROL or INVESTIGATE_NOISE
        if (state == HowlerState.PATROL || event.priority >= currentNoisePriority) {
            transitionToInvestigate(event.x, event.z, event.priority)
        }
    }

    fun applyExtinguisherBlind(durationSec: Float = HOWLER_CONFIG.BLIND_DURATION_SEC) {
        if (!active) return
        val dur = durationSec.coerceIn(4.5f, 6.0f)
        blindedTimerSec = maxOf(blindedTimerSec, dur)
        blindedUntilMs = System.currentTimeMillis() + (blindedTimerSec * 1000L).toLong()
        state = HowlerState.BLINDED
        stateTimerSec = 0f
        chaseHoldLeftSec = 0f
        scanTimerLeftSec = 0f
        currentNoisePriority = 0
        path.clear()
        erraticTurnTimerSec = 0f
    }

    /**
     * Smoothly applies authoritative SectorRoom snapshot in Online mode.
     */
    fun applyNetworkSnapshot(
        id: String?,
        activeOnServer: Boolean,
        wireState: String?,
        nx: Float,
        nz: Float,
        nyaw: Float,
        tX: Float,
        tZ: Float,
        blindedUntil: Long,
        dt: Float
    ) {
        if (!activeOnServer) {
            if (active && !isDebugSpawned) {
                despawn(startCooldown = false)
            }
            return
        }
        if (!id.isNullOrBlank()) this.id = id
        val prevX = x
        val prevZ = z
        if (!active || !netInitialized) {
            active = true
            isDebugSpawned = false
            x = nx
            z = nz
            yawRad = nyaw
            netInitialized = true
        }
        netTargetX = nx
        netTargetZ = nz
        netTargetYaw = nyaw
        targetX = tX
        targetZ = tZ
        blindedUntilMs = blindedUntil
        val nowMs = System.currentTimeMillis()
        blindedTimerSec = ((blindedUntil - nowMs) / 1000f).coerceAtLeast(0f)
        state = if (blindedTimerSec > 0f) HowlerState.BLINDED else HowlerState.fromWire(wireState)

        val jumpDist = hypot(netTargetX - x, netTargetZ - z)
        val alpha = if (jumpDist > 12f) 1f else (dt * 12f).coerceIn(0f, 1f)
        x += (netTargetX - x) * alpha
        z += (netTargetZ - z) * alpha
        yawRad = lerpAngle(yawRad, netTargetYaw, alpha)
        val moved = hypot(x - prevX, z - prevZ)
        currentSpeed = if (dt > 1e-4f) (moved / dt).coerceAtMost(6.5f) else 0f
        headLookOffsetDeg = when (state) {
            HowlerState.INVESTIGATE_NOISE -> sin(nowMs * 0.0022f) * 32f
            HowlerState.CHASE -> 0f
            else -> sin(nowMs * 0.0012f) * 14f
        }
    }

    /**
     * Authoritative local step (Solo mode, or Creative Debug inspection in Level 0).
     */
    fun updateSolo(
        dt: Float,
        player: PlayerState,
        playerCreative: Boolean,
        chunkManager: ChunkManager,
        colliders: List<AABB>,
        losBlockers: List<AABB>,
        nearMisdirectionMark: Boolean,
        onHitPlayer: (damage: Float) -> Unit,
        onDrainSanity: (amount: Float) -> Unit,
        onPatrolHowl: (wx: Float, wz: Float) -> Unit,
        onInvestigateEcho: (wx: Float, wz: Float) -> Unit,
        onChaseAlert: (wx: Float, wz: Float) -> Unit
    ) {
        // Strictly Level 0, floor 0
        if (chunkManager.currentLevel != LevelType.LEVEL_0 || chunkManager.currentFloor != 0) {
            if (active) despawn(startCooldown = false)
            return
        }

        val safeDt = dt.coerceIn(0.001f, 0.05f)
        if (respawnCooldownSec > 0f) {
            respawnCooldownSec = (respawnCooldownSec - safeDt).coerceAtLeast(0f)
        }

        // 1. Spawn cadence when inactive (never auto-spawn in Creative mode)
        if (!active) {
            if (playerCreative || respawnCooldownSec > 0f) return
            if (isInSafeRing(player.x, player.z)) return

            spawnEvalTimerSec -= safeDt
            if (spawnEvalTimerSec <= 0f) {
                spawnEvalTimerSec = HOWLER_CONFIG.SPAWN_EVAL_INTERVAL_SEC
                if (rng.nextFloat() < HOWLER_CONFIG.SPAWN_PROBABILITY) {
                    val spot = findSpawnLocation(
                        playerX = player.x,
                        playerZ = player.z,
                        minDist = HOWLER_CONFIG.SPAWN_DIST_MIN,
                        maxDist = HOWLER_CONFIG.SPAWN_DIST_MAX,
                        respectSafeRing = true,
                        requireNoLos = true,
                        chunkManager = chunkManager,
                        losBlockers = losBlockers
                    )
                    if (spot != null && hypot(spot.first - player.x, spot.second - player.z) <= HOWLER_CONFIG.SOLO_ACTIVE_CAP_RADIUS) {
                        activateAt(spot.first, spot.second, debug = false)
                        pickPatrolWaypoint(chunkManager)
                    }
                }
            }
            return
        }

        // 2. Despawn if player stays >= 64 m away for 30 s consecutively
        val distToPlayer = hypot(player.x - x, player.z - z)
        if (!isDebugSpawned) {
            if (distToPlayer >= HOWLER_CONFIG.DESPAWN_DIST) {
                farFromPlayerSec += safeDt
                if (farFromPlayerSec >= HOWLER_CONFIG.DESPAWN_TIMEOUT_SEC) {
                    despawn(startCooldown = true)
                    return
                }
            } else {
                farFromPlayerSec = 0f
            }
        }

        val prevX = x
        val prevZ = z
        stateTimerSec += safeDt
        if (attackCooldownSec > 0f) attackCooldownSec = (attackCooldownSec - safeDt).coerceAtLeast(0f)
        if (repathTimerSec > 0f) repathTimerSec = (repathTimerSec - safeDt).coerceAtLeast(0f)

        // 3. BLINDED state (vision & hearing disabled, stumbles erratically, zero damage)
        if (state == HowlerState.BLINDED || blindedTimerSec > 0f) {
            blindedTimerSec = (blindedTimerSec - safeDt).coerceAtLeast(0f)
            state = HowlerState.BLINDED
            hasDirectLosToPlayer = false
            erraticTurnTimerSec -= safeDt
            if (erraticTurnTimerSec <= 0f) {
                erraticTurnTimerSec = 0.55f + rng.nextFloat() * 0.55f
                val awayYaw = atan2(x - player.x, z - player.z)
                erraticYawBias = awayYaw + (rng.nextFloat() - 0.5f) * 1.4f
            }
            yawRad = lerpAngle(yawRad, erraticYawBias, (safeDt * 4.5f).coerceAtMost(1f))
            moveWithSliding(
                vx = sin(yawRad) * HOWLER_CONFIG.BLINDED_SPEED,
                vz = cos(yawRad) * HOWLER_CONFIG.BLINDED_SPEED,
                dt = safeDt,
                colliders = colliders
            )
            headLookOffsetDeg = sin(stateTimerSec * 14f) * 32f
            if (blindedTimerSec <= 0f) {
                blindedUntilMs = 0L
                blindRecoveryLeftSec = HOWLER_CONFIG.BLIND_RECOVERY_SEC
                if (hypot(targetX - x, targetZ - z) > 1.5f) {
                    state = HowlerState.INVESTIGATE_NOISE
                    scanTimerLeftSec = HOWLER_CONFIG.SCAN_DURATION_SEC
                } else {
                    state = HowlerState.PATROL
                    pickPatrolWaypoint(chunkManager)
                }
                stateTimerSec = 0f
            }
            currentSpeed = hypot(x - prevX, z - prevZ) / safeDt
            return
        }

        // Brief post-blind recovery pause before resuming pursuit
        if (blindRecoveryLeftSec > 0f) {
            blindRecoveryLeftSec = (blindRecoveryLeftSec - safeDt).coerceAtLeast(0f)
            currentSpeed = 0f
            headLookOffsetDeg = sin(stateTimerSec * 6f) * 28f
            return
        }

        // 4. Evaluate direct Line of Sight (short range: 11 m lit / 5.5 m stealth without flashlight)
        val playerTargetable = !player.isHidden && !player.isHiddenInLocker &&
            (isDebugSpawned || !isInSafeRing(player.x, player.z) || state == HowlerState.CHASE)
        val playerLit = player.flashlightOn || !player.isCrouching
        val maxLosRange = if (playerLit) HOWLER_CONFIG.LOS_LIT_RANGE else HOWLER_CONFIG.LOS_STEALTH_RANGE
        val canSeePlayer = if (playerTargetable && distToPlayer <= maxLosRange) {
            val angleToPlayer = atan2(player.x - x, player.z - z)
            val diff = abs(wrapAngle(angleToPlayer - yawRad))
            val inFov = state == HowlerState.CHASE || distToPlayer < 2.8f || diff < 1.38f
            inFov && hasLineOfSight(x, z, player.x, player.z, losBlockers)
        } else {
            false
        }
        hasDirectLosToPlayer = canSeePlayer

        // 5. Continuous sanity drain inside close threat radius (unless Creative)
        if (!playerCreative && distToPlayer <= HOWLER_CONFIG.SANITY_DRAIN_RADIUS) {
            val intensity = ((HOWLER_CONFIG.SANITY_DRAIN_RADIUS - distToPlayer) / HOWLER_CONFIG.SANITY_DRAIN_RADIUS)
                .coerceIn(0.25f, 1.0f)
            onDrainSanity(HOWLER_CONFIG.SANITY_DRAIN_PER_SEC * intensity * safeDt)
        }

        // 6. State-specific behavior & transitions
        when (state) {
            HowlerState.PATROL -> {
                if (canSeePlayer || (playerTargetable && distToPlayer <= HOWLER_CONFIG.CLOSE_CONTACT_SENSE && hasLineOfSight(x, z, player.x, player.z, losBlockers))) {
                    transitionToChase(player.x, player.z)
                    onChaseAlert(x, z)
                } else {
                    // Sporadic distant distorted howls revealing direction in PATROL
                    patrolHowlTimerSec -= safeDt
                    if (patrolHowlTimerSec <= 0f) {
                        patrolHowlTimerSec = HOWLER_CONFIG.PATROL_HOWL_MIN_SEC +
                            rng.nextFloat() * (HOWLER_CONFIG.PATROL_HOWL_MAX_SEC - HOWLER_CONFIG.PATROL_HOWL_MIN_SEC)
                        if (distToPlayer < 46f) {
                            onPatrolHowl(x, z)
                        }
                    }

                    if (cornerPauseLeftSec > 0f) {
                        cornerPauseLeftSec = (cornerPauseLeftSec - safeDt).coerceAtLeast(0f)
                        headLookOffsetDeg = sin(stateTimerSec * 2.1f) * 28f
                    } else {
                        val arrived = stepNavigation(targetX, targetZ, HOWLER_CONFIG.PATROL_SPEED, safeDt, chunkManager, colliders)
                        headLookOffsetDeg = sin(stateTimerSec * 1.1f) * 14f
                        if (arrived || stateTimerSec > 18f) {
                            cornerPauseLeftSec = HOWLER_CONFIG.CORNER_PAUSE_MIN_SEC +
                                rng.nextFloat() * (HOWLER_CONFIG.CORNER_PAUSE_MAX_SEC - HOWLER_CONFIG.CORNER_PAUSE_MIN_SEC)
                            stateTimerSec = 0f
                            pickPatrolWaypoint(chunkManager)
                        }
                    }
                }
            }

            HowlerState.INVESTIGATE_NOISE -> {
                if (canSeePlayer) {
                    transitionToChase(player.x, player.z)
                    onChaseAlert(x, z)
                } else {
                    // Occasional distorted echoes/mimicry near misdirection_trail or fake EXIT marks
                    investigateEchoTimerSec -= safeDt
                    if (investigateEchoTimerSec <= 0f) {
                        investigateEchoTimerSec = HOWLER_CONFIG.INVESTIGATE_ECHO_MIN_SEC +
                            rng.nextFloat() * (HOWLER_CONFIG.INVESTIGATE_ECHO_MAX_SEC - HOWLER_CONFIG.INVESTIGATE_ECHO_MIN_SEC)
                        if (nearMisdirectionMark && distToPlayer < 32f) {
                            onInvestigateEcho(x, z)
                        }
                    }

                    val distTarget = hypot(targetX - x, targetZ - z)
                    if (distTarget > 1.35f) {
                        stepNavigation(targetX, targetZ, HOWLER_CONFIG.INVESTIGATE_SPEED, safeDt, chunkManager, colliders)
                        val ang = atan2(targetX - x, targetZ - z)
                        headLookOffsetDeg = Math.toDegrees(wrapAngle(ang - yawRad).toDouble()).toFloat().coerceIn(-45f, 45f)
                    } else {
                        // Scan adjacent corridors for 4 s
                        if (scanTimerLeftSec <= 0f) {
                            scanTimerLeftSec = HOWLER_CONFIG.SCAN_DURATION_SEC
                        }
                        scanTimerLeftSec -= safeDt
                        val scanYaw = yawRad + sin(stateTimerSec * 1.6f) * safeDt * 1.15f
                        yawRad = wrapAngle(scanYaw)
                        headLookOffsetDeg = sin(stateTimerSec * 2.4f) * 42f
                        if (scanTimerLeftSec <= 0f) {
                            currentNoisePriority = 0
                            state = HowlerState.PATROL
                            stateTimerSec = 0f
                            pickPatrolWaypoint(chunkManager)
                        }
                    }
                }
            }

            HowlerState.CHASE -> {
                if (canSeePlayer) {
                    targetX = player.x
                    targetZ = player.z
                    chaseHoldLeftSec = HOWLER_CONFIG.CHASE_HOLD_SEC
                    val ang = atan2(player.x - x, player.z - z)
                    headLookOffsetDeg = Math.toDegrees(wrapAngle(ang - yawRad).toDouble()).toFloat().coerceIn(-38f, 38f)
                } else {
                    chaseHoldLeftSec = (chaseHoldLeftSec - safeDt).coerceAtLeast(0f)
                    headLookOffsetDeg = sin(stateTimerSec * 4.5f) * 20f
                }

                stepNavigation(targetX, targetZ, HOWLER_CONFIG.CHASE_SPEED, safeDt, chunkManager, colliders)

                // Strong strike that allows surviving 1 hit and fleeing
                if (!playerCreative && playerTargetable && distToPlayer <= HOWLER_CONFIG.ATTACK_RANGE && attackCooldownSec <= 0f) {
                    attackCooldownSec = HOWLER_CONFIG.ATTACK_COOLDOWN_SEC
                    attackSwingCount++
                    onHitPlayer(HOWLER_CONFIG.ATTACK_DAMAGE)
                }

                if (chaseHoldLeftSec <= 0f) {
                    transitionToInvestigate(targetX, targetZ, priority = 2)
                }
            }

            HowlerState.BLINDED -> Unit
        }

        // Anti-stuck safeguard
        stuckTimerSec += safeDt
        if (stuckTimerSec >= 1.6f) {
            stuckTimerSec = 0f
            val movedSince = hypot(x - lastStuckCheckX, z - lastStuckCheckZ)
            lastStuckCheckX = x
            lastStuckCheckZ = z
            if (movedSince < 0.16f && cornerPauseLeftSec <= 0f && scanTimerLeftSec <= 0f) {
                repathTimerSec = 0f
                path.clear()
                if (state == HowlerState.PATROL) {
                    pickPatrolWaypoint(chunkManager)
                }
            }
        }

        currentSpeed = hypot(x - prevX, z - prevZ) / safeDt
    }

    private fun transitionToInvestigate(nx: Float, nz: Float, priority: Int) {
        state = HowlerState.INVESTIGATE_NOISE
        targetX = nx
        targetZ = nz
        currentNoisePriority = priority
        scanTimerLeftSec = 0f
        cornerPauseLeftSec = 0f
        stateTimerSec = 0f
        repathTimerSec = 0f
        path.clear()
    }

    private fun transitionToChase(px: Float, pz: Float) {
        state = HowlerState.CHASE
        targetX = px
        targetZ = pz
        chaseHoldLeftSec = HOWLER_CONFIG.CHASE_HOLD_SEC
        cornerPauseLeftSec = 0f
        scanTimerLeftSec = 0f
        stateTimerSec = 0f
        repathTimerSec = 0f
    }

    private fun pickPatrolWaypoint(chunkManager: ChunkManager) {
        val sectorWorldMinX = sectorOriginCx * Chunk.CHUNK_WORLD_SIZE
        val sectorWorldMinZ = sectorOriginCz * Chunk.CHUNK_WORLD_SIZE
        val sectorSpanM = HOWLER_CONFIG.SECTOR_SPAN_CHUNKS * Chunk.CHUNK_WORLD_SIZE

        for (attempt in 0 until 14) {
            val candX: Float
            val candZ: Float
            if (attempt < 10) {
                candX = sectorWorldMinX + rng.nextFloat() * sectorSpanM
                candZ = sectorWorldMinZ + rng.nextFloat() * sectorSpanM
            } else {
                val ang = rng.nextFloat() * (2f * PI.toFloat())
                val dist = 8f + rng.nextFloat() * 14f
                candX = x + cos(ang) * dist
                candZ = z + sin(ang) * dist
            }
            if (!isDebugSpawned && isInSafeRing(candX, candZ)) continue
            val cell = chunkManager.getCellGlobal(Chunk.worldToCellCoord(candX), Chunk.worldToCellCoord(candZ))
            if (cell != null && cell.roomType != com.backrooms.vhs.world.RoomType.SOLID_VOID) {
                targetX = (Chunk.worldToCellCoord(candX) + 0.5f) * Chunk.CELL_SIZE
                targetZ = (Chunk.worldToCellCoord(candZ) + 0.5f) * Chunk.CELL_SIZE
                repathTimerSec = 0f
                return
            }
        }
        val ang = rng.nextFloat() * (2f * PI.toFloat())
        targetX = x + cos(ang) * 10f
        targetZ = z + sin(ang) * 10f
        repathTimerSec = 0f
    }

    private fun stepNavigation(
        goalX: Float,
        goalZ: Float,
        speed: Float,
        dt: Float,
        chunkManager: ChunkManager,
        colliders: List<AABB>
    ): Boolean {
        val distToGoal = hypot(goalX - x, goalZ - z)
        if (distToGoal < 0.95f) {
            path.clear()
            return true
        }

        val startGx = Chunk.worldToCellCoord(x)
        val startGz = Chunk.worldToCellCoord(z)
        val goalGx = Chunk.worldToCellCoord(goalX)
        val goalGz = Chunk.worldToCellCoord(goalZ)

        if (repathTimerSec <= 0f || path.isEmpty()) {
            computeAStarPath(startGx, startGz, goalGx, goalGz, chunkManager)
            repathTimerSec = if (state == HowlerState.CHASE) 0.45f else 1.0f
        }

        var steerX = goalX
        var steerZ = goalZ
        while (path.isNotEmpty()) {
            val (wx, wz) = path.first()
            val cx = (wx + 0.5f) * Chunk.CELL_SIZE
            val cz = (wz + 0.5f) * Chunk.CELL_SIZE
            if (hypot(cx - x, cz - z) < 0.72f) {
                path.removeAt(0)
            } else {
                steerX = cx
                steerZ = cz
                break
            }
        }

        val dx = steerX - x
        val dz = steerZ - z
        val len = hypot(dx, dz)
        if (len > 0.01f) {
            val desiredYaw = atan2(dx, dz)
            yawRad = lerpAngle(yawRad, desiredYaw, (dt * 8.5f).coerceAtMost(1f))
            moveWithSliding((dx / len) * speed, (dz / len) * speed, dt, colliders)
        }
        return hypot(goalX - x, goalZ - z) < 0.95f
    }

    private fun moveWithSliding(vx: Float, vz: Float, dt: Float, colliders: List<AABB>) {
        val r = HOWLER_CONFIG.ENTITY_RADIUS
        val h = HOWLER_CONFIG.ENTITY_HEIGHT
        val nextX = x + vx * dt
        val boxX = AABB(nextX - r, 0.05f, z - r, nextX + r, h, z + r)
        if (colliders.none { it.intersects(boxX) }) {
            x = nextX
        }
        val nextZ = z + vz * dt
        val boxZ = AABB(x - r, 0.05f, nextZ - r, x + r, h, nextZ + r)
        if (colliders.none { it.intersects(boxZ) }) {
            z = nextZ
        }
    }

    private fun computeAStarPath(
        startGx: Int,
        startGz: Int,
        goalGx: Int,
        goalGz: Int,
        chunkManager: ChunkManager
    ) {
        path.clear()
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
        val maxExpansions = 180
        val maxRadius = 15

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
                if (nextCell.roomType == com.backrooms.vhs.world.RoomType.SOLID_VOID) continue
                if (curCell != null && isEdgeBlockedByWall(curCell, nextCell, dir[0], dir[1])) continue
                val ax = (cur.first + 0.5f) * Chunk.CELL_SIZE
                val az = (cur.second + 0.5f) * Chunk.CELL_SIZE
                val wx = (nx + 0.5f) * Chunk.CELL_SIZE
                val wz = (nz + 0.5f) * Chunk.CELL_SIZE
                if (chunkManager.isEdgeBlockedByDiagWall(ax, az, wx, wz)) continue
                val safePenalty = if (!isDebugSpawned && isInSafeRing(wx, wz)) {
                    if (state == HowlerState.CHASE) 8f else 60f
                } else 0f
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
        while (trace != start && guard < 120) {
            rev.add(trace)
            trace = cameFrom[trace] ?: break
            guard++
        }
        for (i in rev.lastIndex downTo 0) {
            path.add(rev[i])
        }
    }

    private fun isWallPassable(wall: com.backrooms.vhs.world.WallType): Boolean =
        wall == com.backrooms.vhs.world.WallType.OPEN || wall == com.backrooms.vhs.world.WallType.DOORWAY

    private fun isEdgeBlockedByWall(
        a: com.backrooms.vhs.world.ArchitectureCell,
        b: com.backrooms.vhs.world.ArchitectureCell,
        dx: Int,
        dz: Int
    ): Boolean = when {
        dz == -1 -> !isWallPassable(a.north) || !isWallPassable(b.south)
        dz == 1 -> !isWallPassable(a.south) || !isWallPassable(b.north)
        dx == 1 -> !isWallPassable(a.east) || !isWallPassable(b.west)
        dx == -1 -> !isWallPassable(a.west) || !isWallPassable(b.east)
        else -> false
    }

    private fun findSpawnLocation(
        playerX: Float,
        playerZ: Float,
        minDist: Float,
        maxDist: Float,
        respectSafeRing: Boolean,
        requireNoLos: Boolean,
        chunkManager: ChunkManager,
        losBlockers: List<AABB>
    ): Pair<Float, Float>? {
        for (attempt in 0 until 28) {
            val ang = rng.nextFloat() * (2f * PI.toFloat())
            val dist = minDist + rng.nextFloat() * (maxDist - minDist)
            val cx = playerX + cos(ang) * dist
            val cz = playerZ + sin(ang) * dist
            if (respectSafeRing && isInSafeRing(cx, cz)) continue
            val gx = Chunk.worldToCellCoord(cx)
            val gz = Chunk.worldToCellCoord(cz)
            val cell = chunkManager.getCellGlobal(gx, gz) ?: continue
            if (cell.roomType == com.backrooms.vhs.world.RoomType.SOLID_VOID) continue
            val wx = (gx + 0.5f) * Chunk.CELL_SIZE
            val wz = (gz + 0.5f) * Chunk.CELL_SIZE
            if (requireNoLos && hasLineOfSight(wx, wz, playerX, playerZ, losBlockers)) continue
            return wx to wz
        }
        return null
    }

    private fun hasLineOfSight(
        ax: Float,
        az: Float,
        bx: Float,
        bz: Float,
        blockers: List<AABB>
    ): Boolean {
        val dx = bx - ax
        val dz = bz - az
        val dist = hypot(dx, dz)
        if (dist < 0.35f) return true
        val steps = (dist / 0.55f).toInt().coerceAtLeast(1)
        for (i in 1 until steps) {
            val t = i.toFloat() / steps.toFloat()
            val sx = ax + dx * t
            val sz = az + dz * t
            for (j in blockers.indices) {
                val w = blockers[j]
                if (w.maxY >= 1.4f && sx >= w.minX && sx <= w.maxX && sz >= w.minZ && sz <= w.maxZ) {
                    return false
                }
            }
        }
        return true
    }

    private fun wrapAngle(rad: Float): Float {
        var r = rad
        val twoPi = (2.0 * PI).toFloat()
        while (r > PI) r -= twoPi
        while (r < -PI) r += twoPi
        return r
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        return a + wrapAngle(b - a) * t
    }

    companion object {
        private val DIRS = arrayOf(
            intArrayOf(0, -1),
            intArrayOf(0, 1),
            intArrayOf(1, 0),
            intArrayOf(-1, 0)
        )
    }
}
