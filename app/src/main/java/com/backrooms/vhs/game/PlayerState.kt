package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.WorldProp
import com.backrooms.vhs.world.ZoneType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class PlayerState {
    var x: Float = 20.0f
    var y: Float = 0.0f // feet Y above floor (for jump/gravity)
    var z: Float = 20.0f
    var vy: Float = 0f
    var isGrounded: Boolean = true
    var yawRad: Float = 0f
    var pitchRad: Float = 0f

    var health: Float = 100f
    var sanity: Float = 100f
    var battery: Float = 100f
    var stamina: Float = 100f
    var flashlightOn: Boolean = true

    var isCrouching: Boolean = false
    var isSprinting: Boolean = false
    var isHiddenInLocker: Boolean = false
    var isHidden: Boolean = false
    var posture: FurniturePosture = FurniturePosture.NONE
    var seatY: Float = 0f
    var mountedPropId: Long = -1L
    private var mountReturnX: Float = 0f
    private var mountReturnZ: Float = 0f
    private var currentEyeHeight: Float = STAND_EYE_HEIGHT
    private var landingDip: Float = 0f

    var currentLevel: LevelType = LevelType.LEVEL_0
    var currentZone: ZoneType = ZoneType.SAFE
    var elapsedTimeSec: Float = 0f
    var headBobPhase: Float = 0f
    var isMoving: Boolean = false
    var damageFlash: Float = 0f
    var vhsSpike: Float = 0f

    var dismantleProgress: Float = 0f
    var targetPropId: Long = -1L

    var respawnX: Float? = null
    var respawnZ: Float? = null

    var moveSpeed: Float = WALK_SPEED
    val radius: Float = 0.28f
    val height: Float get() = if (isCrouching) 1.15f else 1.72f

    fun reset(spawnX: Float, spawnZ: Float, level: LevelType = LevelType.LEVEL_0) {
        x = spawnX; y = 0f; z = spawnZ; vy = 0f; isGrounded = true
        yawRad = 0f; pitchRad = 0f
        health = 100f; sanity = 100f; battery = 100f; stamina = 100f
        flashlightOn = true
        isCrouching = false; isSprinting = false
        isHiddenInLocker = false; isHidden = false
        posture = FurniturePosture.NONE; seatY = 0f; mountedPropId = -1L
        currentEyeHeight = STAND_EYE_HEIGHT
        landingDip = 0f
        currentLevel = level
        currentZone = ZoneType.SAFE
        elapsedTimeSec = 0f
        headBobPhase = 0f
        isMoving = false
        damageFlash = 0f
        vhsSpike = 0f
        dismantleProgress = 0f
        targetPropId = -1L
        respawnX = spawnX
        respawnZ = spawnZ
    }

    fun applySnapshot(snap: PlayerSaveSnapshot, level: LevelType) {
        x = snap.x; z = snap.z; y = 0f; vy = 0f; isGrounded = true
        yawRad = snap.yawRad; pitchRad = snap.pitchRad
        health = snap.health.coerceIn(1f, 100f)
        sanity = snap.sanity.coerceIn(0f, 100f)
        battery = snap.battery.coerceIn(0f, 100f)
        stamina = snap.stamina.coerceIn(0f, 100f)
        flashlightOn = snap.flashlightOn
        isCrouching = snap.isCrouching
        isSprinting = false
        isHiddenInLocker = false
        isHidden = false
        posture = FurniturePosture.NONE
        seatY = 0f
        mountedPropId = -1L
        currentEyeHeight = if (isCrouching) CROUCH_EYE_HEIGHT else STAND_EYE_HEIGHT
        currentLevel = level
        respawnX = snap.respawnX
        respawnZ = snap.respawnZ
    }

    fun moveToLevelSpawn(spawnX: Float, spawnZ: Float, level: LevelType) {
        x = spawnX; z = spawnZ; y = 0f; vy = 0f; isGrounded = true
        yawRad = 0f; pitchRad = 0f
        currentLevel = level
        currentZone = ZoneType.SAFE
        isHiddenInLocker = false
        isHidden = false
        posture = FurniturePosture.NONE
        seatY = 0f
        mountedPropId = -1L
        dismantleProgress = 0f
        targetPropId = -1L
        sanity = (sanity + 15f).coerceAtMost(100f)
        respawnX = spawnX
        respawnZ = spawnZ
    }

    fun mountFurniture(prop: WorldProp) {
        if (posture == FurniturePosture.NONE) {
            mountReturnX = x
            mountReturnZ = z
        }
        isCrouching = false
        isSprinting = false
        isMoving = false
        isGrounded = true
        vy = 0f
        y = 0f
        posture = prop.seatPosture
        seatY = prop.seatY
        mountedPropId = prop.id
        x = prop.seatX
        z = prop.seatZ
        yawRad = prop.seatYawRad
        if (prop.seatPosture == FurniturePosture.LYING) {
            pitchRad = 0.55f // gentle upward gaze toward ceiling on bed
            respawnX = mountReturnX
            respawnZ = mountReturnZ
        } else {
            pitchRad = -0.05f
        }
    }

    fun unmountFurniture() {
        if (posture == FurniturePosture.NONE) return
        posture = FurniturePosture.NONE
        seatY = 0f
        mountedPropId = -1L
        x = mountReturnX
        z = mountReturnZ
        pitchRad = 0f
    }

    fun rotate(deltaYaw: Float, deltaPitch: Float) {
        yawRad += deltaYaw
        pitchRad = (pitchRad + deltaPitch).coerceIn(-1.22f, 1.22f)
    }

    fun lookDirection(out: FloatArray) {
        val cp = cos(pitchRad)
        out[0] = sin(yawRad) * cp
        out[1] = sin(pitchRad)
        out[2] = -cos(yawRad) * cp
    }

    fun jump() {
        if (posture != FurniturePosture.NONE) {
            unmountFurniture()
            return
        }
        if (!isGrounded || isHiddenInLocker) return
        if (isCrouching) {
            isCrouching = false
        }
        vy = JUMP_VELOCITY
        isGrounded = false
    }

    fun toggleCrouch() {
        if (posture != FurniturePosture.NONE) {
            unmountFurniture()
            return
        }
        if (isHiddenInLocker) return
        isCrouching = !isCrouching
        if (isCrouching) isSprinting = false
    }

    fun updatePostureAndJump(dt: Float) {
        // Smooth camera height transition for stand / crouch / sit / lie
        val targetEye = when {
            posture == FurniturePosture.LYING -> seatY + 0.30f
            posture == FurniturePosture.SITTING -> seatY + 0.68f
            isCrouching || isHiddenInLocker -> CROUCH_EYE_HEIGHT
            else -> STAND_EYE_HEIGHT
        }
        currentEyeHeight += (targetEye - currentEyeHeight) * (dt * 9.5f).coerceAtMost(1f)

        if (posture != FurniturePosture.NONE) {
            y = 0f; vy = 0f; isGrounded = true
            if (vhsSpike > 0f) vhsSpike = (vhsSpike - dt * 1.1f).coerceAtLeast(0f)
            return
        }

        // Vertical jump physics & soft landing dip
        if (!isGrounded || y > 0f || vy != 0f) {
            vy += GRAVITY * dt
            y += vy * dt
            if (y <= 0f) {
                if (vy < -2.2f) landingDip = (abs(vy) * 0.022f).coerceAtMost(0.14f)
                y = 0f
                vy = 0f
                isGrounded = true
            }
        }
        if (landingDip > 0f) landingDip = (landingDip - dt * 0.65f).coerceAtLeast(0f)
        if (vhsSpike > 0f) vhsSpike = (vhsSpike - dt * 1.1f).coerceAtLeast(0f)
    }

    fun moveWithSliding(
        inputX: Float,
        inputY: Float,
        wantSprint: Boolean,
        creativeMode: Boolean,
        dt: Float,
        colliders: List<AABB>,
        inPuddle: Boolean = false
    ): Float {
        if (isHiddenInLocker) {
            isMoving = false
            isSprinting = false
            stamina = (stamina + dt * 22f).coerceAtMost(100f)
            return 0f
        }

        val rawMag = kotlin.math.sqrt(inputX * inputX + inputY * inputY).coerceAtMost(1f)
        if (posture != FurniturePosture.NONE) {
            if (rawMag > 0.25f || wantSprint) {
                unmountFurniture()
            } else {
                isMoving = false
                isSprinting = false
                val regen = if (posture == FurniturePosture.LYING) 40f else 30f
                stamina = (stamina + dt * regen).coerceAtMost(100f)
                return 0f
            }
        }

        val fx = sin(yawRad); val fz = -cos(yawRad)
        val rx = cos(yawRad); val rz = sin(yawRad)

        val autoForward = wantSprint && rawMag < 0.04f
        if (autoForward && isCrouching) {
            isCrouching = false
        }
        val effInputX = if (autoForward) 0f else inputX
        val effInputY = if (autoForward) 1f else inputY
        val mag = if (autoForward) 1f else rawMag
        if (mag < 0.04f) {
            isMoving = false
            isSprinting = false
            stamina = (stamina + dt * 22f).coerceAtMost(100f)
            return 0f
        }

        val canSprint = wantSprint && !isCrouching && (creativeMode || stamina > 4f) && effInputY > 0.1f
        isSprinting = canSprint
        if (creativeMode) {
            stamina = 100f
        } else if (isSprinting) {
            stamina = (stamina - dt * 24f).coerceAtLeast(0f)
            if (stamina <= 0.1f) isSprinting = false
        } else {
            stamina = (stamina + dt * 16f).coerceAtMost(100f)
        }

        val baseSpeed = when {
            creativeMode && isSprinting -> 7.2f
            creativeMode -> 4.9f
            isCrouching -> CROUCH_SPEED
            isSprinting -> SPRINT_SPEED
            else -> WALK_SPEED
        }
        val puddleSlow = if (inPuddle && !creativeMode && !isCrouching) LEVEL1_CONFIG.PUDDLE_WALK_SPEED_MULT else 1.0f
        val activeSpeed = baseSpeed * puddleSlow
        moveSpeed = activeSpeed
        isMoving = true

        val dirX = (fx * effInputY + rx * effInputX)
        val dirZ = (fz * effInputY + rz * effInputX)
        val len = kotlin.math.sqrt(dirX * dirX + dirZ * dirZ)
        val step = activeSpeed * mag * dt
        val vx = if (len > 1e-4f) (dirX / len) * step else 0f
        val vz = if (len > 1e-4f) (dirZ / len) * step else 0f

        val feetMinY = y + 0.05f
        val headMaxY = y + height

        val nextX = x + vx
        if (colliders.none { it.intersects(AABB(nextX - radius, feetMinY, z - radius, nextX + radius, headMaxY, z + radius)) }) {
            x = nextX
        }
        val nextZ = z + vz
        if (colliders.none { it.intersects(AABB(x - radius, feetMinY, nextZ - radius, x + radius, headMaxY, nextZ + radius)) }) {
            z = nextZ
        }
        headBobPhase += dt * when {
            isSprinting -> 11.5f + mag * 2.5f
            isCrouching -> 4.4f + mag * 1.4f
            else -> 6.8f + mag * 2.5f
        }

        // Unified footstep noise radius (dry: 2.5/8/18 m; puddle: 3.5/13/24 m)
        return when {
            isCrouching -> if (inPuddle) LEVEL1_CONFIG.STEALTH_PUDDLE_RADIUS else LEVEL1_CONFIG.STEALTH_DRY_RADIUS
            isSprinting -> if (inPuddle) LEVEL1_CONFIG.SPRINT_PUDDLE_RADIUS else LEVEL1_CONFIG.SPRINT_DRY_RADIUS
            else -> if (inPuddle) LEVEL1_CONFIG.WALK_PUDDLE_RADIUS else LEVEL1_CONFIG.WALK_DRY_RADIUS
        }
    }

    /**
     * Zone-driven sanity (NOT clock-driven):
     * - SAFE / ABANDONED / near Stable Lamp: recovers gently to 100%
     * - LIMINAL / PILLARS: neutral
     * - DARK: drops very slowly ONLY when flashlight is OFF
     * - ANOMALY / entity close: drops quickly
     */
    fun updateSurvival(
        dt: Float,
        zone: ZoneType,
        isDarkZone: Boolean,
        entityDistance: Float,
        level: com.backrooms.vhs.world.LevelType = com.backrooms.vhs.world.LevelType.LEVEL_0,
        nearStableLight: Boolean = false
    ) {
        elapsedTimeSec += dt
        currentZone = zone
        if (damageFlash > 0f) damageFlash = (damageFlash - dt * 2.4f).coerceAtLeast(0f)

        if (flashlightOn && battery > 0f) {
            battery = (battery - dt * 0.45f).coerceAtLeast(0f)
            if (battery <= 0.01f) flashlightOn = false
        }

        // Stable fluorescent lights noticeably slow sanity loss
        val stableLightDrainFactor = if (nearStableLight) 0.45f else 1.0f

        when (zone) {
            ZoneType.SAFE -> {
                sanity = (sanity + dt * 3.8f).coerceAtMost(100f)
            }

            ZoneType.LIMINAL -> {
                if (isDarkZone && !flashlightOn) {
                    val darkRate = if (level == com.backrooms.vhs.world.LevelType.LEVEL_0) 0.55f else 0.65f
                    sanity = (sanity - dt * darkRate * stableLightDrainFactor).coerceAtLeast(0f)
                } else if (level == com.backrooms.vhs.world.LevelType.LEVEL_0 && posture == FurniturePosture.NONE) {
                    // Subtle atmospheric wear under humming Level 0 fluorescents — slowed by stable lights
                    if (sanity > 15f) {
                        sanity = (sanity - dt * 0.14f * stableLightDrainFactor).coerceAtLeast(15f)
                    }
                }
            }

            ZoneType.ANOMALY -> {
                val dread = if (entityDistance < 12f) ((12f - entityDistance) / 12f) * 5.2f else 2.2f
                sanity = (sanity - dread * stableLightDrainFactor * dt).coerceAtLeast(0f)
            }
        }

        if (sanity <= 0.1f && zone == ZoneType.ANOMALY) {
            health = (health - dt * 2.0f).coerceAtLeast(0f)
        } else if (posture != FurniturePosture.NONE && zone != ZoneType.ANOMALY && entityDistance > 10f) {
            val sanityRegen = if (posture == FurniturePosture.LYING) 3.2f else 1.6f
            sanity = (sanity + dt * sanityRegen).coerceAtMost(100f)
        }
    }

    fun getEyeY(): Float {
        val bobAmp = when {
            posture != FurniturePosture.NONE -> 0.005f
            !isGrounded || isHiddenInLocker -> 0f
            isSprinting -> 0.068f
            isCrouching -> 0.020f
            isMoving -> 0.040f
            else -> 0.009f
        }
        val bob = if (isMoving) sin(headBobPhase) * bobAmp else sin(elapsedTimeSec * 1.3f) * bobAmp
        return y + currentEyeHeight + bob - landingDip
    }

    companion object {
        const val WALK_SPEED = 3.25f
        const val SPRINT_SPEED = 5.15f
        const val CROUCH_SPEED = 1.85f
        const val STAND_EYE_HEIGHT = 1.62f
        const val CROUCH_EYE_HEIGHT = 1.04f
        const val JUMP_VELOCITY = 4.6f
        const val GRAVITY = -12.8f
    }
}
