package com.backrooms.vhs.render

import com.backrooms.vhs.game.EntityBehavior
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Joint angles (degrees) and root grounding offsets for EntityModel.
 * All angles follow right-handed OpenGL conventions (+Z forward, +Y up, +X left):
 * - torsoPitchDeg > 0 leans torso forward (+Z)
 * - shoulderXDeg / thighXDeg < 0 swings hanging limb forward (+Z)
 * - elbowXDeg < 0 bends forearm forward (+Z)
 * - kneeXDeg > 0 bends shin backward (-Z)
 */
class EntityPose {
    var rootOffsetX = 0f
    var rootOffsetZ = 0f
    var hipY = EntityModel.STANDING_HIP_Y

    var torsoPitchDeg = 0f
    var torsoRollDeg = 0f
    var torsoYawDeg = 0f

    var headPitchDeg = 0f
    var headYawDeg = 0f
    var headRollDeg = 0f

    var lShoulderXDeg = 0f
    var lShoulderZDeg = 6f
    var lElbowXDeg = -8f

    var rShoulderXDeg = 0f
    var rShoulderZDeg = -6f
    var rElbowXDeg = -8f

    var lThighXDeg = 0f
    var lKneeXDeg = 4f

    var rThighXDeg = 0f
    var rKneeXDeg = 4f
}

/**
 * Procedural animator driving unsettling liminal motion from EntityAI state.
 * Smoothly blends target angles and dynamically computes hipY so the lowest foot
 * rests precisely on y = 0 without floating or sinking.
 */
class EntityAnimator {
    val pose = EntityPose()

    private var walkPhase = 0f
    private var idleTime = 0f
    private var twitchTimer = 0f
    private var twitchYaw = 0f
    private var twitchRoll = 0f
    private var twitchPitch = 0f
    private var attackPulse = 0f

    fun triggerAttackSwing() {
        attackPulse = 1.0f
    }

    fun update(
        dt: Float,
        behavior: EntityBehavior,
        moveSpeed: Float,
        lookTargetYawOffsetDeg: Float,
        attackProgress: Float
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        idleTime += safeDt

        // Frequency scales realistically with physical movement speed
        val phaseRate = when (behavior) {
            EntityBehavior.CHASE -> (3.6f + moveSpeed * 1.45f)
            EntityBehavior.INVESTIGATE -> (1.6f + moveSpeed * 1.85f)
            EntityBehavior.PATROL -> (1.2f + moveSpeed * 1.95f)
            EntityBehavior.SEARCH_LAST_SEEN -> 0.9f
            EntityBehavior.BREAK_DOOR -> 1.8f
            EntityBehavior.STUNNED -> 4.2f
        }
        if (moveSpeed > 0.08f || behavior == EntityBehavior.STUNNED) {
            walkPhase += safeDt * phaseRate
        }

        if (attackPulse > 0f) {
            attackPulse = (attackPulse - safeDt * 2.8f).coerceAtLeast(0f)
        }

        // Occasional eerie head spasms during CHASE or STUNNED
        twitchTimer -= safeDt
        if (twitchTimer <= 0f) {
            when (behavior) {
                EntityBehavior.CHASE -> {
                    twitchTimer = 0.22f + abs(sin(idleTime * 17.3f)) * 0.55f
                    twitchYaw = sin(idleTime * 41.7f) * 18f
                    twitchRoll = cos(idleTime * 33.1f) * 20f
                    twitchPitch = sin(idleTime * 27.9f) * 10f
                }

                EntityBehavior.STUNNED -> {
                    twitchTimer = 0.14f
                    twitchYaw = sin(idleTime * 53.1f) * 26f
                    twitchRoll = cos(idleTime * 47.7f) * 24f
                    twitchPitch = -14f + sin(idleTime * 29.0f) * 10f
                }

                else -> {
                    twitchTimer = 1.4f + abs(cos(idleTime * 3.7f)) * 1.9f
                    twitchYaw = 0f
                    twitchRoll = sin(idleTime * 11.3f) * 6f
                    twitchPitch = 0f
                }
            }
        } else {
            val decay = (safeDt * 6.5f).coerceAtMost(1f)
            twitchYaw *= (1f - decay)
            twitchRoll *= (1f - decay)
            twitchPitch *= (1f - decay)
        }

        val breath = sin(idleTime * 1.85f)
        val s = sin(walkPhase)
        val c = cos(walkPhase)

        // Target pose values
        var tOffsetX = 0f
        var tOffsetZ = 0f
        var tTorsoPitch = 3f
        var tTorsoRoll = 0f
        var tTorsoYaw = 0f
        var tHeadPitch = 0f
        var tHeadYaw = lookTargetYawOffsetDeg.coerceIn(-45f, 45f)
        var tHeadRoll = 0f

        var tLSx = -4f
        var tLSz = 6f
        var tLEx = -12f
        var tRSx = -4f
        var tRSz = -6f
        var tREx = -12f

        var tLTx = 0f
        var tLKx = 4f
        var tRTx = 0f
        var tRKx = 4f

        when (behavior) {
            EntityBehavior.PATROL -> {
                // Slow asymmetric liminal walk (right leg slightly stiffer than left)
                val walking = (moveSpeed / 1.25f).coerceIn(0f, 1.2f)
                tTorsoPitch = 5f + breath * 1.8f + walking * 3.5f
                tTorsoRoll = sin(walkPhase * 0.5f) * 3.2f + 1.8f
                tTorsoYaw = c * 5.5f * walking

                // Subtle uneasy head tilt scanning corridors
                tHeadPitch = 3f + breath * 2.2f
                tHeadYaw = sin(idleTime * 0.92f) * 18f + tHeadYaw * 0.35f + twitchYaw * 0.3f
                tHeadRoll = 7f + sin(idleTime * 0.65f) * 10f + twitchRoll * 0.4f

                // Asymmetric gait
                tLTx = -s * 26f * walking
                tLKx = max(0f, c) * 34f * walking + 6f
                tRTx = s * 19f * walking + 2f // stiffer right thigh
                tRKx = max(0f, -c) * 19f * walking + 4f // stiffer right knee

                // Long arms swinging out of phase with slight drag
                val armLag = sin(walkPhase - 0.35f)
                tLSx = armLag * 24f * walking - 4f
                tLSz = 6f + abs(s) * 2.5f
                tLEx = -12f - max(0f, -armLag) * 14f * walking

                tRSx = -armLag * 19f * walking + 2f
                tRSz = -6f - abs(s) * 2.0f
                tREx = -16f - max(0f, armLag) * 10f * walking
            }

            EntityBehavior.INVESTIGATE -> {
                // Heavy crouched creeping steps, head locked onto noise direction
                val walking = (moveSpeed / 1.85f).coerceIn(0f, 1.2f)
                tTorsoPitch = 16f + breath * 2.5f
                tTorsoRoll = s * 3.8f * walking - 2.0f
                tTorsoYaw = -s * 6.5f * walking

                tHeadPitch = -6f + sin(idleTime * 2.3f) * 3.5f
                tHeadYaw = lookTargetYawOffsetDeg.coerceIn(-48f, 48f) + sin(idleTime * 1.4f) * 9f
                tHeadRoll = 12f + cos(idleTime * 1.1f) * 8f

                tLTx = -s * 24f * walking - 10f
                tLKx = max(0f, c) * 36f * walking + 18f
                tRTx = s * 22f * walking - 10f
                tRKx = max(0f, -c) * 30f * walking + 18f

                tLSx = s * 20f * walking - 24f
                tLSz = 8f
                tLEx = -28f - max(0f, -s) * 16f

                tRSx = -s * 20f * walking - 24f
                tRSz = -8f
                tREx = -28f - max(0f, s) * 16f
            }

            EntityBehavior.SEARCH_LAST_SEEN -> {
                // Still breathing torso + eerie wide head tilts left and right scanning
                tTorsoPitch = 11f + breath * 3.5f
                tTorsoRoll = sin(idleTime * 0.8f) * 3.5f
                tTorsoYaw = sin(idleTime * 0.85f) * 18f

                tHeadPitch = 4f + sin(idleTime * 1.6f) * 8f
                tHeadYaw = sin(idleTime * 1.35f) * 42f
                tHeadRoll = cos(idleTime * 1.05f) * 19f

                // Slight defensive crouch stance
                tLTx = -8f
                tLKx = 16f
                tRTx = 4f
                tRKx = 12f

                // Arms hanging uneasily slightly forward
                tLSx = -18f + breath * 6f
                tLSz = 11f
                tLEx = -22f + sin(idleTime * 2.1f) * 6f
                tRSx = -14f - breath * 5f
                tRSz = -11f
                tREx = -26f + cos(idleTime * 1.9f) * 6f
            }

            EntityBehavior.CHASE -> {
                // Terrifying hunched sprint: wide strides, arms reaching forward, head spasms
                tTorsoPitch = 28f + sin(walkPhase * 2f) * 3.5f
                tTorsoRoll = s * 4.8f
                tTorsoYaw = -s * 10.5f

                tHeadPitch = -14f + twitchPitch
                tHeadYaw = lookTargetYawOffsetDeg.coerceIn(-35f, 35f) + twitchYaw
                tHeadRoll = twitchRoll + sin(idleTime * 11f) * 4.5f

                tLTx = -s * 46f - 10f
                tLKx = max(0f, c) * 58f + 16f
                tRTx = s * 46f - 10f
                tRKx = max(0f, -c) * 58f + 16f

                // Both elongated arms lunging straight ahead towards the player
                tLSx = -76f + s * 16f
                tLSz = 9f + cos(walkPhase) * 4f
                tLEx = -26f + sin(walkPhase + 0.5f) * 12f

                tRSx = -74f - s * 16f
                tRSz = -9f - cos(walkPhase) * 4f
                tREx = -24f - sin(walkPhase + 0.5f) * 12f

                tOffsetX = sin(idleTime * 24f) * 0.022f
                tOffsetZ = cos(idleTime * 19f) * 0.015f
            }

            EntityBehavior.BREAK_DOOR -> {
                // Rapid violent arm strike forward against a door or barricade
                val strike = sin(attackProgress.coerceIn(0f, 1f) * PI.toFloat())
                val windUp = if (attackProgress < 0.45f) (attackProgress / 0.45f) else 0f
                val smash = if (attackProgress >= 0.45f) ((attackProgress - 0.45f) / 0.55f) else 0f

                tTorsoPitch = 14f - windUp * 12f + smash * 26f
                tTorsoYaw = -12f * windUp + 18f * smash
                tTorsoRoll = -4f * smash

                tHeadPitch = -4f + smash * 14f + twitchPitch * 0.5f
                tHeadYaw = 6f * smash + twitchYaw * 0.6f
                tHeadRoll = 12f + twitchRoll * 0.6f

                // Wide braced legs
                tLTx = -14f
                tLKx = 26f
                tRTx = 12f
                tRKx = 14f

                // Right arm slams forward violently, left braces slightly
                tRSx = if (attackProgress < 0.45f) -135f * windUp - 25f else -155f + smash * 102f
                tRSz = -12f
                tREx = -45f + smash * 30f

                tLSx = -38f - strike * 26f
                tLSz = 12f
                tLEx = -32f
                tOffsetZ = smash * 0.14f
            }

            EntityBehavior.STUNNED -> {
                // Recoiling back from extinguisher spray, arms shielding face spasmodically
                tOffsetX = sin(idleTime * 21f) * 0.065f
                tOffsetZ = -0.05f + cos(idleTime * 17f) * 0.04f
                tTorsoPitch = -14f + sin(idleTime * 7.5f) * 5f
                tTorsoRoll = sin(idleTime * 9.2f) * 7f
                tTorsoYaw = sin(idleTime * 5.8f) * 14f

                tHeadPitch = -22f + twitchPitch
                tHeadYaw = twitchYaw
                tHeadRoll = twitchRoll

                tLTx = 6f
                tLKx = 18f
                tRTx = -6f
                tRKx = 22f

                // Arms thrown up across face
                tLSx = -112f + sin(idleTime * 15f) * 12f
                tLSz = -18f
                tLEx = -72f

                tRSx = -104f - cos(idleTime * 13f) * 12f
                tRSz = 18f
                tREx = -68f
            }
        }

        // Overlay quick player-attack swipe pulse when catching player or hitting
        if (attackPulse > 0.01f && behavior != EntityBehavior.BREAK_DOOR && behavior != EntityBehavior.STUNNED) {
            val swing = sin(attackPulse * PI.toFloat())
            tRSx -= swing * 48f
            tLSx -= swing * 40f
            tTorsoPitch += swing * 16f
        }

        // Smooth blend so state transitions never snap abruptly (except snappy door strikes)
        val blend = (safeDt * when (behavior) {
            EntityBehavior.BREAK_DOOR -> 18f
            EntityBehavior.CHASE -> 13f
            EntityBehavior.STUNNED -> 15f
            else -> 8.5f
        }).coerceAtMost(1f)

        pose.rootOffsetX = lerp(pose.rootOffsetX, tOffsetX, blend)
        pose.rootOffsetZ = lerp(pose.rootOffsetZ, tOffsetZ, blend)
        pose.torsoPitchDeg = lerp(pose.torsoPitchDeg, tTorsoPitch, blend)
        pose.torsoRollDeg = lerp(pose.torsoRollDeg, tTorsoRoll, blend)
        pose.torsoYawDeg = lerp(pose.torsoYawDeg, tTorsoYaw, blend)
        pose.headPitchDeg = lerp(pose.headPitchDeg, tHeadPitch, blend)
        pose.headYawDeg = lerp(pose.headYawDeg, tHeadYaw, blend)
        pose.headRollDeg = lerp(pose.headRollDeg, tHeadRoll, blend)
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

        // Exact dynamic foot grounding: hipY equals the vertical reach of the lower leg so feet never float or sink
        val lDrop = legVerticalDrop(pose.lThighXDeg, pose.lKneeXDeg)
        val rDrop = legVerticalDrop(pose.rThighXDeg, pose.rKneeXDeg)
        pose.hipY = max(lDrop, rDrop).coerceIn(0.86f, EntityModel.STANDING_HIP_Y)
    }

    private fun legVerticalDrop(thighXDeg: Float, kneeXDeg: Float): Float {
        val tRad = thighXDeg * DEG_TO_RAD
        val kRad = (thighXDeg + kneeXDeg) * DEG_TO_RAD
        return EntityModel.THIGH_LEN * cos(tRad) + EntityModel.SHIN_LEN * cos(kRad)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        private const val DEG_TO_RAD = 0.017453292f
    }
}
