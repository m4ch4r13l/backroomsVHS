package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.game.HowlerState
import com.backrooms.vhs.world.CpuMeshBatch
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Joint angles (degrees) and root grounding offsets for the towering low-poly Howler (Bacteria).
 */
class HowlerPose {
    var rootOffsetX = 0f
    var rootOffsetZ = 0f
    var hipY = HowlerModel.STANDING_HIP_Y

    var torsoPitchDeg = 0f
    var torsoRollDeg = 0f
    var torsoYawDeg = 0f

    var headPitchDeg = 0f
    var headYawDeg = 0f
    var headRollDeg = 0f

    var lShoulderXDeg = 0f
    var lShoulderZDeg = 8f
    var lElbowXDeg = -14f

    var rShoulderXDeg = 0f
    var rShoulderZDeg = -10f
    var rElbowXDeg = -22f

    var lThighXDeg = 0f
    var lKneeXDeg = 6f

    var rThighXDeg = 0f
    var rKneeXDeg = 6f
}

/**
 * Lightweight procedural animator tailored strictly to the 4 HowlerState values.
 */
class HowlerAnimator {
    val pose = HowlerPose()

    private var walkPhase = 0f
    private var timeSec = 0f
    private var twitchTimer = 0f
    private var twitchYaw = 0f
    private var twitchRoll = 0f
    private var twitchPitch = 0f
    private var attackPulse = 0f

    fun triggerAttackSwipe() {
        attackPulse = 1.0f
    }

    fun update(
        dt: Float,
        state: HowlerState,
        moveSpeed: Float,
        headLookOffsetDeg: Float
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        timeSec += safeDt

        val phaseRate = when (state) {
            HowlerState.CHASE -> 4.1f + moveSpeed * 1.4f
            HowlerState.INVESTIGATE_NOISE -> 1.9f + moveSpeed * 1.65f
            HowlerState.PATROL -> 1.3f + moveSpeed * 1.75f
            HowlerState.BLINDED -> 5.0f
        }
        if (moveSpeed > 0.06f || state == HowlerState.BLINDED) {
            walkPhase += safeDt * phaseRate
        }
        if (attackPulse > 0f) {
            attackPulse = (attackPulse - safeDt * 2.9f).coerceAtLeast(0f)
        }

        // Uncanny filament head spasms
        twitchTimer -= safeDt
        if (twitchTimer <= 0f) {
            when (state) {
                HowlerState.CHASE -> {
                    twitchTimer = 0.16f + abs(sin(timeSec * 19.1f)) * 0.38f
                    twitchYaw = sin(timeSec * 47.3f) * 24f
                    twitchRoll = cos(timeSec * 37.9f) * 28f
                    twitchPitch = sin(timeSec * 29.5f) * 14f
                }

                HowlerState.BLINDED -> {
                    twitchTimer = 0.12f
                    twitchYaw = sin(timeSec * 59.0f) * 32f
                    twitchRoll = cos(timeSec * 51.4f) * 30f
                    twitchPitch = -18f + sin(timeSec * 33.0f) * 14f
                }

                else -> {
                    twitchTimer = 1.1f + abs(cos(timeSec * 4.3f)) * 1.7f
                    twitchYaw = sin(timeSec * 23.0f) * 7f
                    twitchRoll = cos(timeSec * 17.0f) * 11f
                    twitchPitch = 0f
                }
            }
        } else {
            val decay = (safeDt * 7.0f).coerceAtMost(1f)
            twitchYaw *= (1f - decay)
            twitchRoll *= (1f - decay)
            twitchPitch *= (1f - decay)
        }

        val sway = sin(timeSec * 1.9f)
        val s = sin(walkPhase)
        val c = cos(walkPhase)

        var tOffsetX = 0f
        var tOffsetZ = 0f
        var tTorsoPitch = 6f
        var tTorsoRoll = 3f
        var tTorsoYaw = 0f
        var tHeadPitch = 0f
        var tHeadYaw = headLookOffsetDeg.coerceIn(-48f, 48f)
        var tHeadRoll = 9f

        var tLSx = -8f
        var tLSz = 9f
        var tLEx = -16f
        var tRSx = -12f
        var tRSz = -12f
        var tREx = -26f

        var tLTx = 0f
        var tLKx = 6f
        var tRTx = 0f
        var tRKx = 6f

        when (state) {
            HowlerState.PATROL -> {
                val stride = (moveSpeed / 1.8f).coerceIn(0f, 1.25f)
                tTorsoPitch = 7f + sway * 2.5f + stride * 4f
                tTorsoRoll = 4.5f + sin(walkPhase * 0.5f) * 4.2f
                tTorsoYaw = c * 6.5f * stride

                tHeadPitch = 4f + sway * 3f + twitchPitch * 0.4f
                tHeadYaw = sin(timeSec * 0.85f) * 20f + tHeadYaw * 0.35f + twitchYaw * 0.5f
                tHeadRoll = 12f + sin(timeSec * 0.62f) * 11f + twitchRoll * 0.5f

                // Asymmetric stalking gait
                tLTx = -s * 28f * stride
                tLKx = max(0f, c) * 36f * stride + 7f
                tRTx = s * 21f * stride + 3f
                tRKx = max(0f, -c) * 22f * stride + 5f

                // Extra-long left arm drags slightly behind; shorter crooked right arm twitches
                val lag = sin(walkPhase - 0.42f)
                tLSx = lag * 26f * stride - 6f
                tLSz = 10f + abs(s) * 4f
                tLEx = -14f - max(0f, -lag) * 16f * stride

                tRSx = -lag * 18f * stride - 14f
                tRSz = -12f - abs(s) * 3f
                tREx = -32f - max(0f, lag) * 12f * stride
            }

            HowlerState.INVESTIGATE_NOISE -> {
                val stride = (moveSpeed / 3.0f).coerceIn(0f, 1.25f)
                val scanning = moveSpeed < 0.25f
                tTorsoPitch = if (scanning) 15f + sway * 3.5f else 19f + sway * 2.5f
                tTorsoRoll = if (scanning) sin(timeSec * 1.1f) * 6f else s * 4.5f * stride - 3f
                tTorsoYaw = if (scanning) sin(timeSec * 1.35f) * 22f else -s * 7f * stride

                tHeadPitch = if (scanning) 2f + sin(timeSec * 2.2f) * 9f else -7f + sin(timeSec * 2.8f) * 4f
                tHeadYaw = if (scanning) sin(timeSec * 1.9f) * 46f + twitchYaw * 0.4f else tHeadYaw + twitchYaw * 0.4f
                tHeadRoll = 16f + cos(timeSec * 1.5f) * 12f + twitchRoll * 0.4f

                tLTx = if (scanning) -9f else -s * 30f * stride - 8f
                tLKx = if (scanning) 18f else max(0f, c) * 40f * stride + 16f
                tRTx = if (scanning) 6f else s * 26f * stride - 8f
                tRKx = if (scanning) 14f else max(0f, -c) * 34f * stride + 16f

                tLSx = if (scanning) -22f + sway * 8f else s * 22f * stride - 28f
                tLSz = 13f
                tLEx = -26f - max(0f, -s) * 14f
                tRSx = if (scanning) -26f - sway * 6f else -s * 20f * stride - 32f
                tRSz = -14f
                tREx = -38f - max(0f, s) * 14f
            }

            HowlerState.CHASE -> {
                // Hunched frantic wire-limb pursuit with twitching skull
                tTorsoPitch = 30f + sin(walkPhase * 2f) * 4.5f
                tTorsoRoll = s * 6.0f + 2f
                tTorsoYaw = -s * 12.0f

                tHeadPitch = -16f + twitchPitch
                tHeadYaw = headLookOffsetDeg.coerceIn(-36f, 36f) + twitchYaw
                tHeadRoll = twitchRoll + sin(timeSec * 13f) * 7f

                tLTx = -s * 48f - 10f
                tLKx = max(0f, c) * 60f + 16f
                tRTx = s * 44f - 10f
                tRKx = max(0f, -c) * 56f + 16f

                tLSx = -82f + s * 18f
                tLSz = 12f + cos(walkPhase) * 6f
                tLEx = -24f + sin(walkPhase + 0.4f) * 14f

                tRSx = -72f - s * 18f
                tRSz = -14f - cos(walkPhase) * 6f
                tREx = -34f - sin(walkPhase + 0.4f) * 14f

                tOffsetX = sin(timeSec * 27f) * 0.028f
                tOffsetZ = cos(timeSec * 21f) * 0.018f
            }

            HowlerState.BLINDED -> {
                // Erratic recoil, filaments flailing around irregular head
                tOffsetX = sin(timeSec * 23f) * 0.07f
                tOffsetZ = -0.06f + cos(timeSec * 18f) * 0.045f
                tTorsoPitch = -16f + sin(timeSec * 8.2f) * 6f
                tTorsoRoll = sin(timeSec * 10.5f) * 9f
                tTorsoYaw = sin(timeSec * 6.4f) * 18f

                tHeadPitch = -24f + twitchPitch
                tHeadYaw = twitchYaw
                tHeadRoll = twitchRoll

                tLTx = 8f + s * 8f
                tLKx = 22f
                tRTx = -8f - s * 8f
                tRKx = 24f

                tLSx = -118f + sin(timeSec * 17f) * 15f
                tLSz = -18f
                tLEx = -74f

                tRSx = -108f - cos(timeSec * 15f) * 15f
                tRSz = 18f
                tREx = -70f
            }
        }

        // Violent lunge swipe overlay on player strike
        if (attackPulse > 0.01f && state != HowlerState.BLINDED) {
            val swing = sin(attackPulse * PI.toFloat())
            tLSx -= swing * 52f
            tRSx -= swing * 44f
            tTorsoPitch += swing * 18f
        }

        val blend = (safeDt * when (state) {
            HowlerState.CHASE -> 14f
            HowlerState.BLINDED -> 16f
            else -> 9f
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

        val lDrop = legVerticalDrop(pose.lThighXDeg, pose.lKneeXDeg, HowlerModel.L_THIGH_LEN, HowlerModel.L_SHIN_LEN)
        val rDrop = legVerticalDrop(pose.rThighXDeg, pose.rKneeXDeg, HowlerModel.R_THIGH_LEN, HowlerModel.R_SHIN_LEN)
        pose.hipY = max(lDrop, rDrop).coerceIn(1.05f, HowlerModel.STANDING_HIP_Y)
    }

    private fun legVerticalDrop(thighDeg: Float, kneeDeg: Float, thighLen: Float, shinLen: Float): Float {
        val tRad = thighDeg * DEG_TO_RAD
        val kRad = (thighDeg + kneeDeg) * DEG_TO_RAD
        return thighLen * cos(tRad) + shinLen * cos(kRad)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        private const val DEG_TO_RAD = 0.017453292f
    }
}

/**
 * Towering (~2.92 m) low-poly Howler (Bacteria) built from thin black irregular filaments,
 * asymmetric limbs, dorsal tendrils, and a distorted knotted head in OpenGL ES 3.0.
 * Also provides a lightweight static shadow silhouette draw helper for local sanity hallucinations.
 */
class HowlerModel {
    private class BoneGpu(val vboId: Int, val vertexCount: Int)

    private var torsoBone: BoneGpu? = null
    private var headBone: BoneGpu? = null
    private var lUpperArmBone: BoneGpu? = null
    private var lForearmBone: BoneGpu? = null
    private var rUpperArmBone: BoneGpu? = null
    private var rForearmBone: BoneGpu? = null
    private var lThighBone: BoneGpu? = null
    private var lShinBone: BoneGpu? = null
    private var rThighBone: BoneGpu? = null
    private var rShinBone: BoneGpu? = null
    private var silhouetteBone: BoneGpu? = null
    private var isUploaded = false

    private val rootMat = FloatArray(16)
    private val torsoMat = FloatArray(16)
    private val headMat = FloatArray(16)
    private val lUpperArmMat = FloatArray(16)
    private val lForearmMat = FloatArray(16)
    private val rUpperArmMat = FloatArray(16)
    private val rForearmMat = FloatArray(16)
    private val lThighMat = FloatArray(16)
    private val lShinMat = FloatArray(16)
    private val rThighMat = FloatArray(16)
    private val rShinMat = FloatArray(16)
    private val shadowMat = FloatArray(16)

    fun uploadToGpu() {
        release()
        torsoBone = uploadBatch(buildTorsoMesh())
        headBone = uploadBatch(buildHeadMesh())
        lUpperArmBone = uploadBatch(buildLeftUpperArmMesh())
        lForearmBone = uploadBatch(buildLeftForearmMesh())
        rUpperArmBone = uploadBatch(buildRightUpperArmMesh())
        rForearmBone = uploadBatch(buildRightForearmMesh())
        lThighBone = uploadBatch(buildLeftThighMesh())
        lShinBone = uploadBatch(buildLeftShinMesh())
        rThighBone = uploadBatch(buildRightThighMesh())
        rShinBone = uploadBatch(buildRightShinMesh())
        silhouetteBone = uploadBatch(buildHallucinationSilhouetteMesh())
        isUploaded = true
    }

    fun markContextLost() {
        torsoBone = null; headBone = null
        lUpperArmBone = null; lForearmBone = null
        rUpperArmBone = null; rForearmBone = null
        lThighBone = null; lShinBone = null
        rThighBone = null; rShinBone = null
        silhouetteBone = null
        isUploaded = false
    }

    fun release() {
        if (!isUploaded) return
        val ids = intArrayOf(
            torsoBone?.vboId ?: 0,
            headBone?.vboId ?: 0,
            lUpperArmBone?.vboId ?: 0,
            lForearmBone?.vboId ?: 0,
            rUpperArmBone?.vboId ?: 0,
            rForearmBone?.vboId ?: 0,
            lThighBone?.vboId ?: 0,
            lShinBone?.vboId ?: 0,
            rThighBone?.vboId ?: 0,
            rShinBone?.vboId ?: 0,
            silhouetteBone?.vboId ?: 0
        )
        for (id in ids) {
            if (id != 0) GLES30.glDeleteBuffers(1, intArrayOf(id), 0)
        }
        markContextLost()
    }

    fun draw(
        worldX: Float,
        worldZ: Float,
        yawRad: Float,
        pose: HowlerPose,
        uModel: Int,
        strideBytes: Int,
        textureId: Int
    ) {
        if (!isUploaded) return
        val tBone = torsoBone ?: return
        val hBone = headBone ?: return
        val lUa = lUpperArmBone ?: return
        val lFa = lForearmBone ?: return
        val rUa = rUpperArmBone ?: return
        val rFa = rForearmBone ?: return
        val lTh = lThighBone ?: return
        val lSh = lShinBone ?: return
        val rTh = rThighBone ?: return
        val rSh = rShinBone ?: return

        Matrix.setIdentityM(rootMat, 0)
        Matrix.translateM(rootMat, 0, worldX + pose.rootOffsetX, 0f, worldZ + pose.rootOffsetZ)
        Matrix.rotateM(rootMat, 0, Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)

        // Torso
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, pose.hipY, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoRollDeg, 0f, 0f, 1f)

        // Irregular Head
        System.arraycopy(torsoMat, 0, headMat, 0, 16)
        Matrix.translateM(headMat, 0, 0.025f, TORSO_TO_NECK_Y, 0.02f)
        Matrix.rotateM(headMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(headMat, 0, pose.headPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(headMat, 0, pose.headRollDeg, 0f, 0f, 1f)

        // Asymmetric Left Arm (higher shoulder, extra-long filament limb)
        System.arraycopy(torsoMat, 0, lUpperArmMat, 0, 16)
        Matrix.translateM(lUpperArmMat, 0, L_SHOULDER_X, L_SHOULDER_Y, 0.01f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(lUpperArmMat, 0, lForearmMat, 0, 16)
        Matrix.translateM(lForearmMat, 0, 0f, -L_UPPER_ARM_LEN, 0f)
        Matrix.rotateM(lForearmMat, 0, pose.lElbowXDeg, 1f, 0f, 0f)

        // Asymmetric Right Arm (slightly lower shoulder, crooked bent wire limb)
        System.arraycopy(torsoMat, 0, rUpperArmMat, 0, 16)
        Matrix.translateM(rUpperArmMat, 0, -R_SHOULDER_X, R_SHOULDER_Y, -0.01f)
        Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(rUpperArmMat, 0, rForearmMat, 0, 16)
        Matrix.translateM(rForearmMat, 0, 0f, -R_UPPER_ARM_LEN, 0f)
        Matrix.rotateM(rForearmMat, 0, pose.rElbowXDeg, 1f, 0f, 0f)

        // Left Leg
        System.arraycopy(rootMat, 0, lThighMat, 0, 16)
        Matrix.translateM(lThighMat, 0, L_HIP_X, pose.hipY, 0f)
        Matrix.rotateM(lThighMat, 0, pose.lThighXDeg, 1f, 0f, 0f)

        System.arraycopy(lThighMat, 0, lShinMat, 0, 16)
        Matrix.translateM(lShinMat, 0, 0f, -L_THIGH_LEN, 0f)
        Matrix.rotateM(lShinMat, 0, pose.lKneeXDeg, 1f, 0f, 0f)

        // Right Leg
        System.arraycopy(rootMat, 0, rThighMat, 0, 16)
        Matrix.translateM(rThighMat, 0, -R_HIP_X, pose.hipY, 0.015f)
        Matrix.rotateM(rThighMat, 0, pose.rThighXDeg, 1f, 0f, 0f)

        System.arraycopy(rThighMat, 0, rShinMat, 0, 16)
        Matrix.translateM(rShinMat, 0, 0f, -R_THIGH_LEN, 0f)
        Matrix.rotateM(rShinMat, 0, pose.rKneeXDeg, 1f, 0f, 0f)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)

        drawBone(tBone, torsoMat, uModel, strideBytes)
        drawBone(hBone, headMat, uModel, strideBytes)
        drawBone(lUa, lUpperArmMat, uModel, strideBytes)
        drawBone(lFa, lForearmMat, uModel, strideBytes)
        drawBone(rUa, rUpperArmMat, uModel, strideBytes)
        drawBone(rFa, rForearmMat, uModel, strideBytes)
        drawBone(lTh, lThighMat, uModel, strideBytes)
        drawBone(lSh, lShinMat, uModel, strideBytes)
        drawBone(rTh, rThighMat, uModel, strideBytes)
        drawBone(rSh, rShinMat, uModel, strideBytes)
    }

    /**
     * Draws a static dark filament shadow silhouette for client-only sanity hallucinations.
     * `visibility` in (0..1] smoothly narrows/dissolves the silhouette as it fades away.
     */
    fun drawHallucinationSilhouette(
        worldX: Float,
        worldZ: Float,
        yawRad: Float,
        visibility: Float,
        uModel: Int,
        strideBytes: Int,
        textureId: Int
    ) {
        if (!isUploaded || visibility <= 0.05f) return
        val bone = silhouetteBone ?: return
        val sx = (0.35f + 0.65f * visibility).coerceIn(0.25f, 1.0f)
        val sy = (0.70f + 0.30f * visibility).coerceIn(0.60f, 1.0f)

        Matrix.setIdentityM(shadowMat, 0)
        Matrix.translateM(shadowMat, 0, worldX, 0f, worldZ)
        Matrix.rotateM(shadowMat, 0, Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.scaleM(shadowMat, 0, sx, sy, sx)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        drawBone(bone, shadowMat, uModel, strideBytes)
    }

    private fun drawBone(bone: BoneGpu, matrix: FloatArray, uModel: Int, strideBytes: Int) {
        GLES30.glUniformMatrix4fv(uModel, 1, false, matrix, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bone.vboId)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, bone.vertexCount)
    }

    private fun uploadBatch(batch: CpuMeshBatch): BoneGpu {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val fb = ByteBuffer.allocateDirect(batch.vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        fb.put(batch.vertices)
        fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, batch.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return BoneGpu(ids[0], batch.vertexCount)
    }

    private fun addLocalBox(
        buf: FloatArrayListBuilder,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        aoTop: Float = 0.85f,
        aoBottom: Float = 0.55f
    ) {
        val sx = (maxX - minX) * 2.0f
        val sy = (maxY - minY) * 2.0f
        val sz = (maxZ - minZ) * 2.0f
        buf.quad(minX, minY, maxZ, 0f, sy, aoBottom, maxX, minY, maxZ, sx, sy, aoBottom, maxX, maxY, maxZ, sx, 0f, aoTop, minX, maxY, maxZ, 0f, 0f, aoTop, 0f, 0f, 1f)
        buf.quad(maxX, minY, minZ, 0f, sy, aoBottom, minX, minY, minZ, sx, sy, aoBottom, minX, maxY, minZ, sx, 0f, aoTop, maxX, maxY, minZ, 0f, 0f, aoTop, 0f, 0f, -1f)
        buf.quad(maxX, minY, maxZ, 0f, sy, aoBottom, maxX, minY, minZ, sz, sy, aoBottom, maxX, maxY, minZ, sz, 0f, aoTop, maxX, maxY, maxZ, 0f, 0f, aoTop, 1f, 0f, 0f)
        buf.quad(minX, minY, minZ, 0f, sy, aoBottom, minX, minY, maxZ, sz, sy, aoBottom, minX, maxY, maxZ, sz, 0f, aoTop, minX, maxY, minZ, 0f, 0f, aoTop, -1f, 0f, 0f)
        buf.quad(minX, maxY, maxZ, 0f, sz, aoTop, maxX, maxY, maxZ, sx, sz, aoTop, maxX, maxY, minZ, sx, 0f, aoTop, minX, maxY, minZ, 0f, 0f, aoTop, 0f, 1f, 0f)
        buf.quad(minX, minY, minZ, 0f, sz, aoBottom, maxX, minY, minZ, sx, sz, aoBottom, maxX, minY, maxZ, sx, 0f, aoBottom, minX, minY, maxZ, 0f, 0f, aoBottom, 0f, -1f, 0f)
    }

    private fun buildTorsoMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(360)
        // Twisted black wire-like pelvis knot
        addLocalBox(b, -0.11f, -0.04f, -0.048f, 0.12f, 0.10f, 0.052f, 0.78f, 0.50f)
        // Three intertwined thin spinal filaments climbing asymmetrically
        addLocalBox(b, -0.032f, 0.08f, -0.028f, 0.024f, 0.90f, 0.028f, 0.85f, 0.55f)
        addLocalBox(b, 0.020f, 0.14f, -0.042f, 0.068f, 0.82f, 0.014f, 0.82f, 0.52f)
        addLocalBox(b, -0.072f, 0.22f, 0.008f, -0.024f, 0.76f, 0.056f, 0.80f, 0.50f)
        // Asymmetric jagged rib-cage wire bands
        addLocalBox(b, -0.14f, 0.44f, -0.055f, 0.15f, 0.485f, 0.058f, 0.88f, 0.56f)
        addLocalBox(b, -0.16f, 0.57f, -0.062f, 0.18f, 0.615f, 0.052f, 0.88f, 0.56f)
        addLocalBox(b, -0.13f, 0.70f, -0.050f, 0.16f, 0.745f, 0.060f, 0.90f, 0.58f)
        // Crooked asymmetric shoulder yoke (left shoulder noticeably higher than right)
        addLocalBox(b, -0.24f, 0.76f, -0.044f, 0.02f, 0.835f, 0.044f, 0.90f, 0.60f)
        addLocalBox(b, -0.02f, 0.81f, -0.042f, 0.28f, 0.895f, 0.048f, 0.92f, 0.62f)
        // Protruding dorsal filament tendrils (Bacteria signature silhouette)
        addLocalBox(b, 0.12f, 0.86f, -0.095f, 0.16f, 1.12f, -0.045f, 0.92f, 0.58f)
        addLocalBox(b, -0.15f, 0.78f, -0.115f, -0.11f, 1.03f, -0.065f, 0.88f, 0.55f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildHeadMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(240)
        // Thin crooked neck stalk
        addLocalBox(b, -0.026f, -0.04f, -0.026f, 0.032f, 0.17f, 0.028f, 0.80f, 0.52f)
        // Irregular knotted head mass (total height ~2.92 m)
        addLocalBox(b, -0.088f, 0.15f, -0.092f, 0.072f, 0.45f, 0.095f, 0.90f, 0.60f)
        // Asymmetric side cranium lobe & forward hollow ridge
        addLocalBox(b, 0.045f, 0.24f, -0.065f, 0.118f, 0.49f, 0.075f, 0.92f, 0.62f)
        addLocalBox(b, -0.070f, 0.28f, 0.078f, 0.062f, 0.37f, 0.135f, 0.86f, 0.55f)
        // Thin crown wire spikes
        addLocalBox(b, -0.062f, 0.44f, -0.035f, -0.030f, 0.56f, 0.005f, 0.92f, 0.60f)
        addLocalBox(b, 0.028f, 0.46f, -0.015f, 0.056f, 0.54f, 0.022f, 0.90f, 0.58f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildLeftUpperArmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        // Extra-long gaunt twin-filament left upper arm
        addLocalBox(b, -0.026f, -L_UPPER_ARM_LEN - 0.02f, -0.024f, 0.026f, 0.03f, 0.024f, 0.86f, 0.56f)
        addLocalBox(b, 0.014f, -L_UPPER_ARM_LEN * 0.85f, -0.032f, 0.038f, -0.08f, -0.006f, 0.82f, 0.52f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildLeftForearmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(210)
        // Ultra-long thin forearm with splayed crooked wire claws
        addLocalBox(b, -0.021f, -L_FOREARM_LEN, -0.021f, 0.021f, 0.02f, 0.021f, 0.84f, 0.54f)
        // 3 long splayed black filament fingers
        addLocalBox(b, -0.038f, -L_FOREARM_LEN - 0.22f, -0.012f, -0.016f, -L_FOREARM_LEN + 0.02f, 0.014f, 0.80f, 0.50f)
        addLocalBox(b, -0.008f, -L_FOREARM_LEN - 0.26f, 0.004f, 0.014f, -L_FOREARM_LEN + 0.02f, 0.028f, 0.80f, 0.50f)
        addLocalBox(b, 0.020f, -L_FOREARM_LEN - 0.19f, -0.016f, 0.042f, -L_FOREARM_LEN + 0.02f, 0.010f, 0.80f, 0.50f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildRightUpperArmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        // Shorter, crooked right upper arm with elbow knot
        addLocalBox(b, -0.028f, -R_UPPER_ARM_LEN - 0.02f, -0.026f, 0.028f, 0.03f, 0.026f, 0.86f, 0.56f)
        addLocalBox(b, -0.042f, -R_UPPER_ARM_LEN - 0.04f, -0.034f, 0.032f, -R_UPPER_ARM_LEN + 0.06f, 0.034f, 0.82f, 0.52f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildRightForearmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(180)
        addLocalBox(b, -0.022f, -R_FOREARM_LEN, -0.022f, 0.022f, 0.02f, 0.022f, 0.84f, 0.54f)
        addLocalBox(b, -0.032f, -R_FOREARM_LEN - 0.18f, -0.014f, -0.008f, -R_FOREARM_LEN + 0.02f, 0.018f, 0.78f, 0.48f)
        addLocalBox(b, 0.006f, -R_FOREARM_LEN - 0.21f, 0.002f, 0.030f, -R_FOREARM_LEN + 0.02f, 0.030f, 0.78f, 0.48f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildLeftThighMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        addLocalBox(b, -0.034f, -L_THIGH_LEN - 0.02f, -0.034f, 0.034f, 0.04f, 0.034f, 0.82f, 0.52f)
        addLocalBox(b, 0.018f, -L_THIGH_LEN * 0.78f, 0.010f, 0.044f, -0.10f, 0.036f, 0.78f, 0.48f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildLeftShinMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(150)
        addLocalBox(b, -0.028f, -L_SHIN_LEN, -0.028f, 0.028f, 0.02f, 0.028f, 0.80f, 0.50f)
        // Thin splayed tripod foot resting cleanly on y = -L_SHIN_LEN
        addLocalBox(b, -0.042f, -L_SHIN_LEN, -0.048f, 0.042f, -L_SHIN_LEN + 0.045f, 0.145f, 0.75f, 0.46f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildRightThighMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        addLocalBox(b, -0.040f, -R_THIGH_LEN - 0.02f, -0.036f, 0.036f, 0.04f, 0.038f, 0.82f, 0.52f)
        addLocalBox(b, -0.048f, -R_THIGH_LEN + 0.06f, -0.044f, 0.038f, -R_THIGH_LEN + 0.16f, 0.040f, 0.78f, 0.48f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildRightShinMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(150)
        addLocalBox(b, -0.031f, -R_SHIN_LEN, -0.030f, 0.031f, 0.02f, 0.030f, 0.80f, 0.50f)
        addLocalBox(b, -0.046f, -R_SHIN_LEN, -0.052f, 0.044f, -R_SHIN_LEN + 0.045f, 0.155f, 0.75f, 0.46f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildHallucinationSilhouetteMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(240)
        // Tall gaunt dark static corridor silhouette (~2.55 m)
        addLocalBox(b, -0.085f, 0.0f, -0.038f, -0.025f, 1.24f, 0.038f, 0.65f, 0.35f)
        addLocalBox(b, 0.025f, 0.0f, -0.038f, 0.085f, 1.24f, 0.038f, 0.65f, 0.35f)
        addLocalBox(b, -0.145f, 1.22f, -0.048f, 0.145f, 2.08f, 0.048f, 0.72f, 0.40f)
        addLocalBox(b, -0.22f, 1.10f, -0.032f, -0.15f, 2.04f, 0.032f, 0.68f, 0.36f)
        addLocalBox(b, 0.15f, 0.96f, -0.032f, 0.22f, 2.06f, 0.032f, 0.68f, 0.36f)
        addLocalBox(b, -0.075f, 2.08f, -0.075f, 0.075f, 2.52f, 0.075f, 0.76f, 0.44f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private class FloatArrayListBuilder(initialVerts: Int) {
        private var data = FloatArray(initialVerts * MeshBuilder.FLOATS_PER_VERTEX)
        private var count = 0

        private fun ensure(extraVerts: Int) {
            val needed = (count + extraVerts) * MeshBuilder.FLOATS_PER_VERTEX
            if (needed > data.size) {
                data = data.copyOf(maxOf(data.size * 2, needed))
            }
        }

        private fun vert(x: Float, y: Float, z: Float, u: Float, v: Float, ao: Float, nx: Float, ny: Float, nz: Float) {
            val i = count * MeshBuilder.FLOATS_PER_VERTEX
            data[i] = x; data[i + 1] = y; data[i + 2] = z
            data[i + 3] = nx; data[i + 4] = ny; data[i + 5] = nz
            data[i + 6] = u; data[i + 7] = v; data[i + 8] = ao
            count++
        }

        fun quad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            ensure(6)
            vert(x0, y0, z0, u0, v0, ao0, nx, ny, nz)
            vert(x1, y1, z1, u1, v1, ao1, nx, ny, nz)
            vert(x2, y2, z2, u2, v2, ao2, nx, ny, nz)
            vert(x0, y0, z0, u0, v0, ao0, nx, ny, nz)
            vert(x2, y2, z2, u2, v2, ao2, nx, ny, nz)
            vert(x3, y3, z3, u3, v3, ao3, nx, ny, nz)
        }

        fun toBatch(mat: MaterialId): CpuMeshBatch =
            CpuMeshBatch(mat, data.copyOf(count * MeshBuilder.FLOATS_PER_VERTEX), count)
    }

    companion object {
        const val L_THIGH_LEN = 0.74f
        const val L_SHIN_LEN = 0.76f
        const val R_THIGH_LEN = 0.72f
        const val R_SHIN_LEN = 0.78f
        const val STANDING_HIP_Y = 1.50f // 1.50 m legs
        const val L_HIP_X = 0.105f
        const val R_HIP_X = 0.095f

        const val TORSO_TO_NECK_Y = 0.88f
        const val L_SHOULDER_X = 0.27f
        const val L_SHOULDER_Y = 0.86f
        const val R_SHOULDER_X = 0.23f
        const val R_SHOULDER_Y = 0.79f

        const val L_UPPER_ARM_LEN = 0.76f
        const val L_FOREARM_LEN = 0.82f
        const val R_UPPER_ARM_LEN = 0.64f
        const val R_FOREARM_LEN = 0.70f

        // Total standing height: 1.50 (legs) + 0.88 (torso) + 0.54 (irregular head) = 2.92 m!
        const val TOTAL_HEIGHT = 2.92f
    }
}
