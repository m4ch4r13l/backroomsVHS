package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.AABBRaycast
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.Direction
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WallType
import com.backrooms.vhs.world.WorldProp
import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class EntityBehavior {
    PATROL,
    INVESTIGATE,
    CHASE,
    SEARCH_LAST_SEEN,
    BREAK_DOOR,
    STUNNED
}

/**
 * Navigation-aware stalker Entity AI with:
 * - 6-state FSM: PATROL, INVESTIGATE, CHASE, SEARCH_LAST_SEEN, BREAK_DOOR, STUNNED
 * - Bounded A* pathfinding over the loaded 16x16 chunk grid respecting hWall/vWall,
 *   diagonal chamfer walls (diagWalls), closed doors, barricades, and safe rooms.
 * - Real Raycast Line-of-Sight blocked by walls AND closed doors.
 * - Memory of lastKnownPlayerPos when line of sight is broken.
 * - Fair door/barricade breaking cooldowns so players can react, flee, or hide.
 */
class EntityAI {
    var x: Float = 32f
    var z: Float = -18f
    var yawRad: Float = 0f
    var behavior: EntityBehavior = EntityBehavior.PATROL
    var blindedTimer: Float = 0f
    @Volatile
    var level1Kind: Level1EntityKind? = null

    // Telemetry exposed to EntityAnimator
    var currentSpeed: Float = 0f
        private set
    var headLookOffsetDeg: Float = 0f
        private set
    var doorBreakProgress: Float = 0f
        private set
    var attackAnimTriggerCount: Int = 0
        private set

    // Memory of last seen player position
    private var hasLastKnownPos = false
    private var lastKnownX = 0f
    private var lastKnownZ = 0f

    private var patrolTargetX = 26f
    private var patrolTargetZ = -10f
    private var investigateX = 26f
    private var investigateZ = -10f

    private var stateTimer = 0f
    private var attackCooldown = 0f
    private var doorHitCooldown = 0f
    private var breakResumeState = EntityBehavior.CHASE
    private var targetBreakDoor: DoorInstance? = null
    private var targetBreakBarricade: WorldProp? = null

    // A* Path cache
    private data class GridPt(val gx: Int, val gz: Int)
    private data class AStarNode(val gx: Int, val gz: Int, val g: Float, val f: Float) : Comparable<AStarNode> {
        override fun compareTo(other: AStarNode): Int = f.compareTo(other.f)
    }

    private val path = ArrayList<GridPt>(32)
    private var pathGoalGx = Int.MIN_VALUE
    private var pathGoalGz = Int.MIN_VALUE
    private var repathTimer = 0f
    private var stuckCheckTimer = 0f
    private var lastCheckX = 0f
    private var lastCheckZ = 0f

    private val radius = 0.34f
    private val rng = Random(1997)

    fun resetAround(playerX: Float, playerZ: Float) {
        val angle = rng.nextFloat() * 6.283f
        val dist = 24f + rng.nextFloat() * 12f
        x = playerX + cos(angle) * dist
        z = playerZ + sin(angle) * dist
        behavior = EntityBehavior.PATROL
        blindedTimer = 0f
        hasLastKnownPos = false
        clearPath()
        pickNewPatrolPoint(playerX, playerZ, null)
        stateTimer = 0f
        attackCooldown = 0f
        doorHitCooldown = 0f
        doorBreakProgress = 0f
        targetBreakDoor = null
        targetBreakBarricade = null
        currentSpeed = 0f
        lastCheckX = x
        lastCheckZ = z
    }

    fun distanceTo(px: Float, pz: Float): Float {
        val dx = px - x; val dz = pz - z
        return sqrt(dx * dx + dz * dz)
    }

    fun hearNoise(nx: Float, nz: Float, radius: Float) {
        if (behavior == EntityBehavior.STUNNED || blindedTimer > 0f) return
        if (behavior == EntityBehavior.CHASE) return
        if (distanceTo(nx, nz) <= radius) {
            investigateX = nx
            investigateZ = nz
            hasLastKnownPos = true
            lastKnownX = nx
            lastKnownZ = nz
            if (behavior != EntityBehavior.BREAK_DOOR) {
                behavior = EntityBehavior.INVESTIGATE
                stateTimer = 0f
            } else {
                breakResumeState = EntityBehavior.INVESTIGATE
            }
            repathTimer = 0f
        }
    }

    fun blind(durationSec: Float) {
        blindedTimer = maxOf(blindedTimer, durationSec)
        behavior = EntityBehavior.STUNNED
        targetBreakDoor = null
        targetBreakBarricade = null
        doorBreakProgress = 0f
        clearPath()
        stateTimer = 0f
    }

    fun applyNetworkState(
        nx: Float,
        nz: Float,
        nyaw: Float,
        nBehavior: EntityBehavior,
        nBlinded: Boolean,
        nSpeed: Float,
        nHeadLookDeg: Float,
        nDoorBreakProgress: Float,
        nLevel1Kind: Level1EntityKind?
    ) {
        x = nx
        z = nz
        yawRad = nyaw
        behavior = nBehavior
        blindedTimer = if (nBlinded) maxOf(blindedTimer, 0.6f) else 0f
        currentSpeed = nSpeed
        headLookOffsetDeg = nHeadLookDeg
        doorBreakProgress = nDoorBreakProgress
        if (nLevel1Kind != null) level1Kind = nLevel1Kind
    }

    fun update(
        dt: Float,
        player: PlayerState,
        playerInDark: Boolean,
        chunkManager: ChunkManager,
        colliders: List<AABB>,
        losBlockers: List<AABB>,
        nearbyProps: List<WorldProp>,
        onBarricadeBreak: (WorldProp) -> Unit,
        onDoorBang: (Float, Float) -> Unit,
        onDoorForcedOpen: (DoorInstance) -> Unit,
        onPlayerCaught: () -> Unit
    ) {
        val prevX = x
        val prevZ = z

        if (attackCooldown > 0f) attackCooldown -= dt
        if (doorHitCooldown > 0f) doorHitCooldown -= dt
        if (repathTimer > 0f) repathTimer -= dt
        stateTimer += dt

        val dx = player.x - x
        val dz = player.z - z
        val dist = sqrt(dx * dx + dz * dz)

        // Keep entity within loaded chunk neighborhood
        if (dist > 54f) {
            resetAround(player.x, player.z)
            return
        }

        // Handle STUNNED state (extinguisher spray)
        if (blindedTimer > 0f) {
            blindedTimer = (blindedTimer - dt).coerceAtLeast(0f)
            behavior = EntityBehavior.STUNNED
            doorBreakProgress = 0f
            // Slight erratic stumble backward away from player
            if (dist > 0.2f && dist < 8f) {
                val stepX = -(dx / dist) * 0.42f * dt
                val stepZ = -(dz / dist) * 0.42f * dt
                if (tryMove(x + stepX, z, colliders)) x += stepX
                if (tryMove(x, z + stepZ, colliders)) z += stepZ
            }
            if (blindedTimer <= 0f) {
                behavior = EntityBehavior.SEARCH_LAST_SEEN
                stateTimer = 0f
            }
            currentSpeed = hypot(x - prevX, z - prevZ) / dt.coerceAtLeast(0.001f)
            return
        } else if (behavior == EntityBehavior.STUNNED) {
            behavior = EntityBehavior.SEARCH_LAST_SEEN
            stateTimer = 0f
        }

        // Real detection range accounting for flashlight, sprint, dark zones, crouching, hiding & Level 1 entity kind
        val l1Kind = level1Kind
        val visionMult = if (l1Kind != null) (l1Kind.visionRange / 16.5f) else 1.0f
        val baseDetect = when {
            player.isHidden && !player.flashlightOn -> 0.75f
            player.flashlightOn -> 20.0f
            player.isSprinting -> 16.0f
            playerInDark -> if (l1Kind == Level1EntityKind.SMILER) 12.5f else 3.0f
            player.isCrouching -> 4.6f
            else -> 9.5f
        }
        val detectRange = if (player.isHidden && !player.flashlightOn) baseDetect else baseDetect * visionMult

        // Directional awareness: wider FOV when actively searching/chasing or when player uses light/sprints
        val angleToPlayer = atan2(dx, dz)
        val angleDiff = abs(wrapAngleRad(angleToPlayer - yawRad))
        val inFov = behavior == EntityBehavior.CHASE ||
            behavior == EntityBehavior.BREAK_DOOR ||
            player.flashlightOn ||
            player.isSprinting ||
            dist < 3.6f ||
            angleDiff < 1.35f // ~155 deg cone

        val playerInSafe = chunkManager.isSafeZoneForEntity(player.x, player.z)
        val canSeePlayer = dist < detectRange &&
            inFov &&
            !(player.isHidden && !player.flashlightOn) &&
            !(playerInSafe && dist > 6.5f && behavior != EntityBehavior.CHASE) &&
            AABBRaycast.hasLineOfSight(x, 1.75f, z, player.x, player.getEyeY(), player.z, losBlockers)

        if (canSeePlayer) {
            hasLastKnownPos = true
            lastKnownX = player.x
            lastKnownZ = player.z
            headLookOffsetDeg = (Math.toDegrees(wrapAngleRad(angleToPlayer - yawRad).toDouble()).toFloat()).coerceIn(-45f, 45f)
        } else if (behavior == EntityBehavior.INVESTIGATE) {
            val invAng = atan2(investigateX - x, investigateZ - z)
            headLookOffsetDeg = (Math.toDegrees(wrapAngleRad(invAng - yawRad).toDouble()).toFloat()).coerceIn(-45f, 45f)
        } else {
            headLookOffsetDeg = 0f
        }

        // FSM Transitions
        when (behavior) {
            EntityBehavior.PATROL -> {
                if (canSeePlayer || (dist < 2.1f && !player.isHidden && !playerInSafe)) {
                    behavior = EntityBehavior.CHASE
                    stateTimer = 0f
                    repathTimer = 0f
                }
            }

            EntityBehavior.INVESTIGATE -> {
                if (canSeePlayer) {
                    behavior = EntityBehavior.CHASE
                    stateTimer = 0f
                    repathTimer = 0f
                } else if (distanceTo(investigateX, investigateZ) < 1.45f || stateTimer > 14f) {
                    behavior = EntityBehavior.SEARCH_LAST_SEEN
                    stateTimer = 0f
                    clearPath()
                }
            }

            EntityBehavior.CHASE -> {
                if (canSeePlayer) {
                    stateTimer = 0f
                } else if (playerInSafe && dist > 5.5f && stateTimer > 2.0f) {
                    // Respects reclaimed SAFE refuge when player retreats deep inside
                    behavior = EntityBehavior.SEARCH_LAST_SEEN
                    stateTimer = 0f
                    clearPath()
                } else if (hasLastKnownPos && distanceTo(lastKnownX, lastKnownZ) < 1.45f) {
                    behavior = EntityBehavior.SEARCH_LAST_SEEN
                    stateTimer = 0f
                    clearPath()
                } else if (stateTimer > 11f || (player.isHidden && !player.flashlightOn && stateTimer > 2.2f)) {
                    behavior = EntityBehavior.SEARCH_LAST_SEEN
                    stateTimer = 0f
                    clearPath()
                }
            }

            EntityBehavior.SEARCH_LAST_SEEN -> {
                if (canSeePlayer) {
                    behavior = EntityBehavior.CHASE
                    stateTimer = 0f
                    repathTimer = 0f
                } else if (stateTimer > 5.5f) {
                    behavior = EntityBehavior.PATROL
                    stateTimer = 0f
                    hasLastKnownPos = false
                    pickNewPatrolPoint(player.x, player.z, chunkManager)
                    repathTimer = 0f
                }
            }

            EntityBehavior.BREAK_DOOR -> {
                val door = targetBreakDoor
                val bar = targetBreakBarricade
                if (door == null && bar == null) {
                    behavior = breakResumeState
                    stateTimer = 0f
                    doorBreakProgress = 0f
                } else if (door != null && (door.isOpen || door.openAngleRad >= 0.55f)) {
                    targetBreakDoor = null
                    behavior = breakResumeState
                    stateTimer = 0f
                    doorBreakProgress = 0f
                } else if (bar != null && !nearbyProps.any { it.id == bar.id }) {
                    targetBreakBarricade = null
                    behavior = breakResumeState
                    stateTimer = 0f
                    doorBreakProgress = 0f
                }
            }

            EntityBehavior.STUNNED -> Unit
        }

        // Execute current behavior
        when (behavior) {
            EntityBehavior.BREAK_DOOR -> {
                executeBreakDoor(dt, onBarricadeBreak, onDoorBang, onDoorForcedOpen)
                currentSpeed = 0f
                return
            }

            EntityBehavior.SEARCH_LAST_SEEN -> {
                doorBreakProgress = 0f
                // Slow menacing sweep left/right scanning the room
                val sweepYaw = sin(stateTimer * 1.45f) * 0.55f * dt
                yawRad = wrapAngleRad(yawRad + sweepYaw)
                currentSpeed = 0f
                return
            }

            EntityBehavior.PATROL -> {
                doorBreakProgress = 0f
                if (distanceTo(patrolTargetX, patrolTargetZ) < 1.5f || stateTimer > 18f) {
                    stateTimer = 0f
                    pickNewPatrolPoint(player.x, player.z, chunkManager)
                    repathTimer = 0f
                }
                val speedMult = level1Kind?.speedMult ?: 1.0f
                followPathTo(
                    goalX = patrolTargetX,
                    goalZ = patrolTargetZ,
                    speed = 1.25f * speedMult,
                    dt = dt,
                    allowBreakDoors = false,
                    allowSafeRooms = false,
                    chunkManager = chunkManager,
                    colliders = colliders,
                    nearbyProps = nearbyProps,
                    playerX = player.x,
                    playerZ = player.z
                )
            }

            EntityBehavior.INVESTIGATE -> {
                doorBreakProgress = 0f
                val speedMult = level1Kind?.speedMult ?: 1.0f
                followPathTo(
                    goalX = investigateX,
                    goalZ = investigateZ,
                    speed = 1.95f * speedMult,
                    dt = dt,
                    allowBreakDoors = true,
                    allowSafeRooms = false,
                    chunkManager = chunkManager,
                    colliders = colliders,
                    nearbyProps = nearbyProps,
                    playerX = player.x,
                    playerZ = player.z
                )
            }

            EntityBehavior.CHASE -> {
                doorBreakProgress = 0f
                val speedMult = level1Kind?.speedMult ?: 1.0f
                val gx = if (canSeePlayer) player.x else if (hasLastKnownPos) lastKnownX else player.x
                val gz = if (canSeePlayer) player.z else if (hasLastKnownPos) lastKnownZ else player.z
                val allowSafe = playerInSafe && dist < 5.5f && canSeePlayer
                followPathTo(
                    goalX = gx,
                    goalZ = gz,
                    speed = (if (canSeePlayer) 2.75f else 2.35f) * speedMult,
                    dt = dt,
                    allowBreakDoors = true,
                    allowSafeRooms = allowSafe,
                    chunkManager = chunkManager,
                    colliders = colliders,
                    nearbyProps = nearbyProps,
                    playerX = player.x,
                    playerZ = player.z
                )
            }

            EntityBehavior.STUNNED -> Unit
        }

        // Track actual movement speed for animation cycle sync
        currentSpeed = hypot(x - prevX, z - prevZ) / dt.coerceAtLeast(0.001f)

        // Attack player if close & not hiding cleanly
        if (dist < 1.22f && attackCooldown <= 0f && behavior == EntityBehavior.CHASE && !(player.isHidden && !player.flashlightOn)) {
            attackCooldown = 3.0f
            attackAnimTriggerCount++
            stateTimer = 0f
            onPlayerCaught()
        }
    }

    private fun executeBreakDoor(
        dt: Float,
        onBarricadeBreak: (WorldProp) -> Unit,
        onDoorBang: (Float, Float) -> Unit,
        onDoorForcedOpen: (DoorInstance) -> Unit
    ) {
        val door = targetBreakDoor
        val bar = targetBreakBarricade
        val tx = when {
            door != null -> if (door.horizontal) door.hingeX + door.width * 0.5f else door.hingeX
            bar != null -> bar.aabb.centerX
            else -> x
        }
        val tz = when {
            door != null -> if (door.horizontal) door.hingeZ else door.hingeZ + door.width * 0.5f
            bar != null -> bar.aabb.centerZ
            else -> z
        }
        // Turn smoothly toward the door/barricade
        val targetYaw = atan2(tx - x, tz - z)
        yawRad = rotateToward(yawRad, targetYaw, dt * 8f)

        // Advance strike cycle (cooldown ~1.35s)
        val hitInterval = 1.35f
        val progress = ((hitInterval - doorHitCooldown) / hitInterval).coerceIn(0f, 1f)
        doorBreakProgress = progress

        if (doorHitCooldown <= 0f) {
            doorHitCooldown = hitInterval
            doorBreakProgress = 0f
            attackAnimTriggerCount++
            onDoorBang(tx, tz)

            if (bar != null) {
                bar.hitPoints -= 1
                if (bar.hitPoints <= 0) {
                    targetBreakBarricade = null
                    onBarricadeBreak(bar)
                    behavior = breakResumeState
                    stateTimer = 0f
                    repathTimer = 0f
                }
            } else if (door != null) {
                door.breakHitsLeft -= 1
                if (door.breakHitsLeft <= 0) {
                    targetBreakDoor = null
                    onDoorForcedOpen(door)
                    behavior = breakResumeState
                    stateTimer = 0f
                    repathTimer = 0f
                }
            }
        }
    }

    private fun followPathTo(
        goalX: Float,
        goalZ: Float,
        speed: Float,
        dt: Float,
        allowBreakDoors: Boolean,
        allowSafeRooms: Boolean,
        chunkManager: ChunkManager,
        colliders: List<AABB>,
        nearbyProps: List<WorldProp>,
        playerX: Float,
        playerZ: Float
    ) {
        val goalGx = Chunk.worldToCellCoord(goalX)
        val goalGz = Chunk.worldToCellCoord(goalZ)
        val startGx = Chunk.worldToCellCoord(x)
        val startGz = Chunk.worldToCellCoord(z)

        val needRepath = path.isEmpty() ||
            goalGx != pathGoalGx ||
            goalGz != pathGoalGz ||
            repathTimer <= 0f

        if (needRepath) {
            repathTimer = when (behavior) {
                EntityBehavior.CHASE -> 0.55f
                EntityBehavior.INVESTIGATE -> 0.95f
                else -> 1.45f
            }
            pathGoalGx = goalGx
            pathGoalGz = goalGz
            computeAStarPath(
                startGx = startGx,
                startGz = startGz,
                goalGx = goalGx,
                goalGz = goalGz,
                allowDoors = allowBreakDoors,
                allowSafeRooms = allowSafeRooms,
                chunkManager = chunkManager
            )
        }

        // Advance along waypoints smoothly
        while (path.isNotEmpty()) {
            val wp = path[0]
            val wx = (wp.gx + 0.5f) * Chunk.CELL_SIZE
            val wz = (wp.gz + 0.5f) * Chunk.CELL_SIZE
            if (distanceTo(wx, wz) < 0.85f) {
                path.removeAt(0)
            } else {
                break
            }
        }

        // Immediate target: next A* waypoint if available, else direct goal
        val targetX: Float
        val targetZ: Float
        if (path.isNotEmpty()) {
            targetX = (path[0].gx + 0.5f) * Chunk.CELL_SIZE
            targetZ = (path[0].gz + 0.5f) * Chunk.CELL_SIZE
        } else {
            targetX = goalX
            targetZ = goalZ
        }

        val vx = targetX - x
        val vz = targetZ - z
        val vLen = sqrt(vx * vx + vz * vz)
        if (vLen > 0.05f) {
            val dirX = vx / vLen
            val dirZ = vz / vLen
            val desiredYaw = atan2(dirX, dirZ)
            yawRad = rotateToward(yawRad, desiredYaw, dt * (if (behavior == EntityBehavior.CHASE) 9.5f else 5.2f))

            val stepX = dirX * speed * dt
            val stepZ = dirZ * speed * dt
            val movedX = tryMove(x + stepX, z, colliders)
            val movedZ = tryMove(x, z + stepZ, colliders)
            if (movedX) x += stepX
            if (movedZ) z += stepZ

            // Handle closed doors or player barricades blocking the path
            if (allowBreakDoors && (!movedX || !movedZ || distanceTo(targetX, targetZ) < 1.85f)) {
                val bar = nearbyProps.firstOrNull {
                    it.type == PropType.WOOD_BARRICADE &&
                        distanceTo(it.aabb.centerX, it.aabb.centerZ) < 1.95f &&
                        isRoughlyAhead(it.aabb.centerX, it.aabb.centerZ, dirX, dirZ)
                }
                if (bar != null) {
                    enterBreakDoor(barricade = bar, door = null)
                    return
                }
                val door = chunkManager.getClosedDoorNear(x + dirX * 0.65f, z + dirZ * 0.65f, 1.55f)
                if (door != null) {
                    val dmx = if (door.horizontal) door.hingeX + door.width * 0.5f else door.hingeX
                    val dmz = if (door.horizontal) door.hingeZ else door.hingeZ + door.width * 0.5f
                    if (isRoughlyAhead(dmx, dmz, dirX, dirZ)) {
                        enterBreakDoor(barricade = null, door = door)
                        return
                    }
                }
            }

            // Detect stalling on corners or closed doors while patrolling
            stuckCheckTimer += dt
            if (stuckCheckTimer > 0.65f) {
                val movedDist = hypot(x - lastCheckX, z - lastCheckZ)
                lastCheckX = x
                lastCheckZ = z
                stuckCheckTimer = 0f
                if (movedDist < 0.25f) {
                    if (behavior == EntityBehavior.PATROL) {
                        pickNewPatrolPoint(playerX, playerZ, chunkManager)
                    }
                    repathTimer = 0f
                }
            }
        }
    }

    private fun enterBreakDoor(barricade: WorldProp?, door: DoorInstance?) {
        if (behavior == EntityBehavior.BREAK_DOOR) return
        breakResumeState = behavior
        behavior = EntityBehavior.BREAK_DOOR
        targetBreakBarricade = barricade
        targetBreakDoor = door
        doorHitCooldown = 0.35f // quick initial wind-up so player sees the warning strike
        doorBreakProgress = 0f
        stateTimer = 0f
    }

    private fun isRoughlyAhead(tx: Float, tz: Float, dirX: Float, dirZ: Float): Boolean {
        val dx = tx - x; val dz = tz - z
        val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        return ((dx / len) * dirX + (dz / len) * dirZ) > 0.25f
    }

    /**
     * Bounded A* search over global grid coordinates using ArchitectureCell walls,
     * diagonal chamfer segments (warpedWalls.isDiagonal), doors, barricades, and safe zones.
     */
    private fun computeAStarPath(
        startGx: Int,
        startGz: Int,
        goalGx: Int,
        goalGz: Int,
        allowDoors: Boolean,
        allowSafeRooms: Boolean,
        chunkManager: ChunkManager
    ) {
        path.clear()
        if (startGx == goalGx && startGz == goalGz) return

        val open = PriorityQueue<AStarNode>(64)
        val gScore = HashMap<Long, Float>(128)
        val cameFrom = HashMap<Long, GridPt>(128)
        val closed = HashSet<Long>(128)

        fun key(gx: Int, gz: Int): Long = (gx.toLong() shl 32) or (gz.toLong() and 0xFFFFFFFFL)
        fun heuristic(gx: Int, gz: Int): Float = (abs(goalGx - gx) + abs(goalGz - gz)).toFloat()

        val startKey = key(startGx, startGz)
        gScore[startKey] = 0f
        open.add(AStarNode(startGx, startGz, 0f, heuristic(startGx, startGz)))

        var bestNode = GridPt(startGx, startGz)
        var bestH = heuristic(startGx, startGz)
        var expansions = 0
        val maxExpansions = 260
        val maxRadius = 15

        val dirs = arrayOf(
            Direction.NORTH to Direction.SOUTH,
            Direction.SOUTH to Direction.NORTH,
            Direction.EAST to Direction.WEST,
            Direction.WEST to Direction.EAST
        )

        while (open.isNotEmpty() && expansions < maxExpansions) {
            val cur = open.poll() ?: break
            val ck = key(cur.gx, cur.gz)
            if (!closed.add(ck)) continue
            expansions++

            val hCur = heuristic(cur.gx, cur.gz)
            if (hCur < bestH) {
                bestH = hCur
                bestNode = GridPt(cur.gx, cur.gz)
            }
            if (cur.gx == goalGx && cur.gz == goalGz) {
                bestNode = GridPt(cur.gx, cur.gz)
                break
            }

            val curCell = chunkManager.getCellGlobal(cur.gx, cur.gz) ?: continue
            val ax = (cur.gx + 0.5f) * Chunk.CELL_SIZE
            val az = (cur.gz + 0.5f) * Chunk.CELL_SIZE

            for ((dir, opp) in dirs) {
                val ngx = cur.gx + dir.dx
                val ngz = cur.gz + dir.dz
                if (abs(ngx - startGx) > maxRadius || abs(ngz - startGz) > maxRadius) continue
                val nk = key(ngx, ngz)
                if (closed.contains(nk)) continue

                val nextCell = chunkManager.getCellGlobal(ngx, ngz) ?: continue

                // Both sides of the shared edge (hWall/vWall) must be OPEN or DOORWAY
                val wA = curCell.getWall(dir)
                val wB = nextCell.getWall(opp)
                if (!isWallPassable(wA) || !isWallPassable(wB)) continue

                val bx = (ngx + 0.5f) * Chunk.CELL_SIZE
                val bz = (ngz + 0.5f) * Chunk.CELL_SIZE

                // Respect diagonal chamfer walls (diagWalls)
                if (chunkManager.isEdgeBlockedByDiagWall(ax, az, bx, bz)) continue

                var stepCost = 1.0f

                // Respect safe zones / Stable Lamps
                if (chunkManager.isSafeZoneForEntity(bx, bz)) {
                    if (!allowSafeRooms) {
                        stepCost += 48.0f
                    } else {
                        stepCost += 10.0f
                    }
                }

                // Cost closed doors & barricades higher so entity routes around when possible
                if (wA == WallType.DOORWAY || wB == WallType.DOORWAY) {
                    if (chunkManager.hasClosedDoorOnEdge(cur.gx, cur.gz, ngx, ngz)) {
                        stepCost += if (allowDoors) 3.8f else 18.0f
                    }
                }
                if (chunkManager.hasBarricadeOnEdge(cur.gx, cur.gz, ngx, ngz)) {
                    stepCost += if (allowDoors) 6.0f else 28.0f
                }

                val tentativeG = cur.g + stepCost
                val prevG = gScore[nk]
                if (prevG == null || tentativeG < prevG) {
                    gScore[nk] = tentativeG
                    cameFrom[nk] = GridPt(cur.gx, cur.gz)
                    open.add(AStarNode(ngx, ngz, tentativeG, tentativeG + heuristic(ngx, ngz)))
                }
            }
        }

        // Reconstruct path from bestNode back to start (excluding start cell)
        var trace = bestNode
        val rev = ArrayList<GridPt>(32)
        var guard = 0
        while ((trace.gx != startGx || trace.gz != startGz) && guard < 120) {
            rev.add(trace)
            trace = cameFrom[key(trace.gx, trace.gz)] ?: break
            guard++
        }
        for (i in rev.size - 1 downTo 0) {
            path.add(rev[i])
        }
    }

    private fun isWallPassable(w: WallType): Boolean = w == WallType.OPEN || w == WallType.DOORWAY

    private fun clearPath() {
        path.clear()
        pathGoalGx = Int.MIN_VALUE
        pathGoalGz = Int.MIN_VALUE
        repathTimer = 0f
    }

    private fun tryMove(nx: Float, nz: Float, colliders: List<AABB>): Boolean {
        val box = AABB(nx - radius, 0.08f, nz - radius, nx + radius, 2.28f, nz + radius)
        return colliders.none { it.intersects(box) }
    }

    private fun pickNewPatrolPoint(px: Float, pz: Float, chunkManager: ChunkManager?) {
        repeat(8) {
            val angle = rng.nextFloat() * 6.283f
            val dist = 10f + rng.nextFloat() * 18f
            val cx = px + cos(angle) * dist
            val cz = pz + sin(angle) * dist
            if (chunkManager == null || !chunkManager.isSafeZoneForEntity(cx, cz)) {
                patrolTargetX = cx
                patrolTargetZ = cz
                return
            }
        }
        val angle = rng.nextFloat() * 6.283f
        val dist = 12f + rng.nextFloat() * 16f
        patrolTargetX = px + cos(angle) * dist
        patrolTargetZ = pz + sin(angle) * dist
    }

    private fun wrapAngleRad(a: Float): Float {
        var r = a
        val twoPi = (PI * 2.0).toFloat()
        while (r > PI.toFloat()) r -= twoPi
        while (r < -PI.toFloat()) r += twoPi
        return r
    }

    private fun rotateToward(current: Float, target: Float, maxDelta: Float): Float {
        val diff = wrapAngleRad(target - current)
        return if (abs(diff) <= maxDelta) target else current + if (diff > 0f) maxDelta else -maxDelta
    }
}
