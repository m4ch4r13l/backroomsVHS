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
    var lShoulderZDeg = 6f
    var lElbowXDeg = -10f

    var rShoulderXDeg = 0f
    var rShoulderZDeg = -6f
    var rElbowXDeg = -10f

    var lThighXDeg = 0f
    var lKneeXDeg = 4f

    var rThighXDeg = 0f
    var rKneeXDeg = 4f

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

    fun update(dt: Float, state: PlayerVisualState, isRemote: Boolean) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        idleTime += safeDt

        val speedFactor = when {
            state.isRunning -> 1.35f
            state.isCrouching -> 0.58f
            state.isMoving -> 1.0f
            else -> 0f
        }
        if (state.isMoving && !state.isJumping) {
            val rate = when {
                state.isRunning -> 11.4f
                state.isCrouching -> 5.6f
                else -> 7.8f
            }
            gaitPhase += safeDt * rate
        }

        val breath = sin(idleTime * 2.1f)
        val s = sin(gaitPhase)
        val c = cos(gaitPhase)
        val pitchDeg = Math.toDegrees(state.pitch.toDouble()).toFloat().coerceIn(-70f, 70f)

        var tTorsoPitch = breath * 1.1f
        var tTorsoRoll = 0f
        var tTorsoYaw = 0f

        var tHeadPitch = if (isRemote) -pitchDeg else 0f
        var tHeadYaw = 0f

        var tLSx = -2f + breath * 1.2f
        var tLSz = 7f
        var tLEx = -12f

        var tRSx = -2f - breath * 1.2f
        var tRSz = -7f
        var tREx = -12f

        var tLTx = 0f
        var tLKx = 3f
        var tRTx = 0f
        var tRKx = 3f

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
                // Deeper bent knees, lower hip, gentler forward lean (keeps chest out of 1st-person view)
                val moveAmp = if (state.isMoving) 1f else 0f
                tTorsoPitch = 10f + breath * 1.0f
                tTorsoYaw = c * 3.0f * moveAmp
                tTorsoRoll = s * 1.4f * moveAmp
                tLTx = -56f - s * 16f * moveAmp
                tLKx = 96f + max(0f, c) * 18f * moveAmp
                tRTx = -56f + s * 16f * moveAmp
                tRKx = 96f + max(0f, -c) * 18f * moveAmp
                tLSx = -18f + s * 12f * moveAmp
                tLEx = -30f
                tRSx = -18f - s * 12f * moveAmp
                tREx = -30f
                targetVmBobX = s * 0.010f * moveAmp
                targetVmBobY = cos(gaitPhase * 2f) * 0.009f * moveAmp
            }

            state.isMoving -> {
                // WALK / RUN swing
                val amp = if (state.isRunning) 1.0f else 0.62f
                tTorsoPitch = (if (state.isRunning) 14f else 4f) + sin(gaitPhase * 2f) * (1.8f * amp)
                tTorsoYaw = c * (7.5f * amp)
                tTorsoRoll = s * (2.6f * amp)

                tLTx = -s * (38f * amp)
                tLKx = max(0f, c) * (54f * amp) + 6f
                tRTx = s * (38f * amp)
                tRKx = max(0f, -c) * (54f * amp) + 6f

                tLSx = s * (34f * amp)
                tLSz = 8f + (if (state.isRunning) 3f else 0f)
                tLEx = -16f - max(0f, -s) * (28f * amp)

                tRSx = -s * (34f * amp)
                tRSz = -8f
                tREx = -16f - max(0f, s) * (28f * amp)

                targetVmBobX = s * (if (state.isRunning) 0.020f else 0.012f)
                targetVmBobY = cos(gaitPhase * 2f) * (if (state.isRunning) 0.018f else 0.010f)
            }
        }

        // Right arm tracks pitch partially whenever holding flashlight or any equipped item (unless lying flat)
        if (state.hasAnyHeldVisual && state.posture != FurniturePosture.LYING) {
            val aimSway = if (state.isMoving) s * (if (state.isRunning) 6f else 3.5f) else breath * 1.4f
            tRSx = -82f - pitchDeg * 0.68f + aimSway
            tRSz = -7f
            tREx = -10f - (if (state.isRunning) 8f else 0f)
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
                if (speedFactor == 0f && !state.isCrouching && !state.isJumping) PlayerModel.STANDING_HIP_Y else groundedHip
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
