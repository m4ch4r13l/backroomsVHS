package com.backrooms.vhs.render

import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.PlayerVisualState
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Joint angles (degrees) and root grounding offsets for [PlayerModel].
 * Uses right-handed OpenGL conventions matching [EntityModel]:
 *  - local forward is +Z, up is +Y, left is +X, right is -X
 *  - torsoPitchDeg > 0 leans torso forward (+Z)
 *  - shoulderXDeg / thighXDeg < 0 swings hanging limb forward (+Z)
 *  - elbowXDeg < 0 bends forearm forward (+Z)
 *  - kneeXDeg > 0 bends shin backward (-Z)
 */
class PlayerPose {
    var hipY = PlayerModel.STANDING_HIP_Y
    var torsoPitchDeg = 0f
    var torsoRollDeg = 0f
    var torsoYawDeg = 0f

    var headPitchDeg = 0f
    var headYawDeg = 0f

    var lShoulderXDeg = 0f
    var lShoulderZDeg = 13f
    var lElbowXDeg = -8f

    var rShoulderXDeg = 0f
    var rShoulderZDeg = -13f
    var rElbowXDeg = -8f

    var lThighXDeg = 0f
    var lKneeXDeg = 0f

    var rThighXDeg = 0f
    var rKneeXDeg = 0f

    // Subtle 1st-person viewmodel bob offsets (in camera-local meters)
    var vmBobX = 0f
    var vmBobY = 0f
}

/**
 * Procedural animator driven purely by [PlayerVisualState], allowing both the local
 * player and arbitrary remote players to animate identically with zero allocations.
 */
class PlayerAnimator {
    val pose = PlayerPose()

    private var gaitPhase = 0f
    private var idleTime = 0f
    private var prevX = 0f
    private var prevZ = 0f
    private var hasPrevPos = false
    private var smoothedSpeed = 0f

    fun update(dt: Float, state: PlayerVisualState, isRemote: Boolean) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        idleTime += safeDt

        // Measure actual horizontal displacement speed so legs never slide while stationary
        val measuredSpeed = if (hasPrevPos) {
            val dx = state.x - prevX
            val dz = state.z - prevZ
            val dist = kotlin.math.hypot(dx.toDouble(), dz.toDouble()).toFloat()
            if (dist < 2.5f) dist / safeDt else 0f
        } else {
            0f
        }
        prevX = state.x
        prevZ = state.z
        hasPrevPos = true

        val isDebugDummy = state.id == "debug_remote"
        val targetSpeed = when {
            state.posture != FurniturePosture.NONE || state.isJumping -> 0f
            isDebugDummy && state.isRunning -> 4.2f
            isDebugDummy && state.isMoving -> 2.4f
            measuredSpeed > 0.05f -> measuredSpeed
            else -> 0f
        }
        smoothedSpeed = lerp(smoothedSpeed, targetSpeed, (safeDt * 12f).coerceAtMost(1f))
        val actuallyMoving = state.posture == FurniturePosture.NONE &&
            !state.isJumping &&
            (if (isDebugDummy) state.isMoving else smoothedSpeed > 0.10f)
        val moveScale = if (actuallyMoving) (smoothedSpeed / 2.8f).coerceIn(0.28f, 1.25f) else 0f

        if (actuallyMoving) {
            val rate = when {
                state.isCrouching -> (smoothedSpeed * 2.65f).coerceIn(2.6f, 7.2f)
                else -> (smoothedSpeed * 2.45f).coerceIn(2.8f, 12.6f)
            }
            gaitPhase += safeDt * rate
        }

        val breath = sin(idleTime * 2.0f)
        val s = sin(gaitPhase)
        val c = cos(gaitPhase)
        val pitchDeg = Math.toDegrees(state.pitch.toDouble()).toFloat().coerceIn(-70f, 70f)

        // Subtle idle breathing of torso and arms (legs straight so boot soles rest flat at y = 0.0)
        var tTorsoPitch = breath * 0.9f
        var tTorsoRoll = 0f
        var tTorsoYaw = 0f

        var tHeadPitch = if (isRemote) -pitchDeg else 0f
        var tHeadYaw = 0f

        var tLSx = -1.5f + breath * 1.1f
        var tLSz = 13f + breath * 0.7f
        var tLEx = -8f

        var tRSx = -1.5f - breath * 1.1f
        var tRSz = -13f - breath * 0.7f
        var tREx = -8f

        var tLTx = 0f
        var tLKx = 0f
        var tRTx = 0f
        var tRKx = 0f

        var targetVmBobX = sin(idleTime * 1.5f) * 0.006f
        var targetVmBobY = breath * 0.008f

        when {
            state.posture == FurniturePosture.SITTING -> {
                // Relaxed seated pose on sofa/armchair/chair
                tTorsoPitch = -4f + breath * 1.1f
                tTorsoRoll = 0f
                tTorsoYaw = 0f
                tLTx = -90f; tLKx = 88f
                tRTx = -90f; tRKx = 88f
                tLSx = -18f; tLSz = 8f; tLEx = -62f
                tRSx = -18f; tRSz = -8f; tREx = -62f
                targetVmBobY = breath * 0.005f
            }

            state.posture == FurniturePosture.LYING -> {
                // Lying flat on back on cot/bed, head on pillow, visor facing ceiling
                tTorsoPitch = -90f + breath * 0.9f
                tTorsoRoll = 0f
                tTorsoYaw = 0f
                tHeadPitch = if (isRemote) -8f else 0f
                tLTx = -90f; tLKx = 6f
                tRTx = -90f; tRKx = 6f
                tLSx = -10f; tLSz = 16f; tLEx = -18f
                tRSx = -10f; tRSz = -16f; tREx = -18f
                targetVmBobX = 0f
                targetVmBobY = breath * 0.004f
            }

            state.isJumping -> {
                // Tucked mid-air posture
                tTorsoPitch = 8f
                tLTx = -28f; tLKx = 46f
                tRTx = -14f; tRKx = 34f
                tLSx = -22f; tLSz = 16f; tLEx = -36f
                tRSx = -20f; tRSz = -14f; tREx = -32f
                targetVmBobY = -0.025f
            }

            state.isCrouching -> {
                // Stealth crouch: slight forward torso lean & bent knees
                val moveAmp = moveScale.coerceAtMost(0.95f)
                tTorsoPitch = 11f + breath * 0.9f
                tTorsoYaw = c * 3.0f * moveAmp
                tTorsoRoll = s * 1.4f * moveAmp
                tLTx = -48f - s * 16f * moveAmp
                tLKx = 84f + max(0f, c) * 18f * moveAmp
                tRTx = -48f + s * 16f * moveAmp
                tRKx = 84f + max(0f, -c) * 18f * moveAmp
                tLSx = -16f + s * 12f * moveAmp
                tLSz = 14f
                tLEx = -26f
                tRSx = -16f - s * 12f * moveAmp
                tRSz = -14f
                tREx = -26f
                targetVmBobX = s * 0.010f * moveAmp
                targetVmBobY = cos(gaitPhase * 2f) * 0.009f * moveAmp
            }

            actuallyMoving -> {
                // WALK / RUN swing driven proportionally by real ground speed
                val amp = if (state.isRunning) moveScale.coerceIn(0.65f, 1.15f) else moveScale.coerceIn(0.28f, 0.78f)
                tTorsoPitch = (if (state.isRunning) 12f else 3.5f) + sin(gaitPhase * 2f) * (1.6f * amp)
                tTorsoYaw = c * (7.0f * amp)
                tTorsoRoll = s * (2.4f * amp)

                tLTx = -s * (36f * amp)
                tLKx = max(0f, c) * (50f * amp) + 3f * amp
                tRTx = s * (36f * amp)
                tRKx = max(0f, -c) * (50f * amp) + 3f * amp

                tLSx = s * (32f * amp)
                tLSz = 13f + (if (state.isRunning) 3f else 0f)
                tLEx = -12f - max(0f, -s) * (26f * amp)

                tRSx = -s * (32f * amp)
                tRSz = -13f
                tREx = -12f - max(0f, s) * (26f * amp)

                targetVmBobX = s * (if (state.isRunning) 0.020f else 0.012f)
                targetVmBobY = cos(gaitPhase * 2f) * (if (state.isRunning) 0.018f else 0.010f)
            }
        }

        // Right arm raises cleanly in front when holding flashlight, flare, extinguisher, or any item (clears torso/hose)
        if (state.hasAnyHeldVisual && state.posture != FurniturePosture.LYING) {
            val aimSway = if (actuallyMoving) s * (if (state.isRunning) 5.5f else 3.2f) else breath * 1.2f
            val isExt = state.equippedItem == com.backrooms.vhs.game.ItemType.EXTINGUISHER
            tRSx = (if (isExt) -74f else -84f) - pitchDeg * 0.65f + aimSway
            tRSz = if (isExt) -16f else -12f
            tREx = (if (isExt) -18f else -12f) - (if (state.isRunning && actuallyMoving) 6f else 0f)
        }
        // Rhythmic swinging/prying arc when dismantling furniture or built structures
        if (state.isDismantling && state.posture != FurniturePosture.LYING) {
            val isCrowbar = state.equippedItem == com.backrooms.vhs.game.ItemType.CROWBAR
            val swing = sin(idleTime * (if (isCrowbar) 11.5f else 8.5f))
            val amp = if (isCrowbar) 26f else 14f
            tRSx += swing * amp - (if (isCrowbar) 10f else 4f)
            tRSz += swing * (if (isCrowbar) -8f else -3f)
            tREx -= max(0f, swing) * (if (isCrowbar) 22f else 10f)
            targetVmBobY += swing * (if (isCrowbar) 0.036f else 0.018f)
            targetVmBobX += swing * (if (isCrowbar) -0.016f else -0.008f)
        }

        val blend = (safeDt * (if (state.isJumping) 12f else 8.5f)).coerceAtMost(1f)
        pose.torsoPitchDeg = lerp(pose.torsoPitchDeg, tTorsoPitch, blend)
        pose.torsoRollDeg = lerp(pose.torsoRollDeg, tTorsoRoll, blend)
        pose.torsoYawDeg = lerp(pose.torsoYawDeg, tTorsoYaw, blend)
        pose.headPitchDeg = lerp(pose.headPitchDeg, tHeadPitch, blend)
        pose.headYawDeg = lerp(pose.headYawDeg, tHeadYaw, blend)

        pose.lShoulderXDeg = lerp(pose.lShoulderXDeg, tLSx, blend)
        pose.lShoulderZDeg = lerp(pose.lShoulderZDeg, tLSz, blend)
        pose.lElbowXDeg = lerp(pose.lElbowXDeg, tLEx, blend)
        pose.rShoulderXDeg = lerp(pose.rShoulderXDeg, tRSx, blend)
        pose.rShoulderZDeg = lerp(pose.rShoulderZDeg, tRSz, blend)
        pose.rElbowXDeg = lerp(pose.rElbowXDeg, tREx, blend)

        pose.lThighXDeg = lerp(pose.lThighXDeg, tLTx, blend)
        pose.lKneeXDeg = lerp(pose.lKneeXDeg, tLKx, blend)
        pose.rThighXDeg = lerp(pose.rThighXDeg, tRTx, blend)
        pose.rKneeXDeg = lerp(pose.rKneeXDeg, tRKx, blend)

        pose.vmBobX = lerp(pose.vmBobX, targetVmBobX, blend)
        pose.vmBobY = lerp(pose.vmBobY, targetVmBobY, blend)

        // Exact dynamic grounding or furniture cushion height
        val targetHipY = when (state.posture) {
            FurniturePosture.SITTING -> state.seatY + 0.08f
            FurniturePosture.LYING -> state.seatY + 0.13f
            FurniturePosture.NONE -> {
                val lDrop = legVerticalDrop(pose.lThighXDeg, pose.lKneeXDeg)
                val rDrop = legVerticalDrop(pose.rThighXDeg, pose.rKneeXDeg)
                val groundedHip = max(lDrop, rDrop).coerceIn(0.42f, PlayerModel.STANDING_HIP_Y)
                if (!actuallyMoving && !state.isCrouching && !state.isJumping) PlayerModel.STANDING_HIP_Y else groundedHip
            }
        }
        pose.hipY = lerp(pose.hipY, targetHipY, blend)
    }

    private fun legVerticalDrop(thighXDeg: Float, kneeXDeg: Float): Float {
        val tRad = thighXDeg * DEG_TO_RAD
        val kRad = (thighXDeg + kneeXDeg) * DEG_TO_RAD
        return PlayerModel.THIGH_LEN * cos(tRad) + PlayerModel.SHIN_LEN * cos(kRad)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        private const val DEG_TO_RAD = 0.017453292f
    }
}
