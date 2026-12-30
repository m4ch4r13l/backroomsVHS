package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.world.Level1Npc
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dynamically animated articulated merchant/guide NPC for Level 1 improvised refuges.
 * Alternates smoothly between:
 *  - SITTING_INSPECTING: seated on the camp chair checking clipboard/radio on the table
 *  - STANDING_IDLE: standing up with breathing and ambient head turns
 *  - WALKING_PATROL: walking a safe loop inside the refuge room
 * Turns smoothly toward the player when the player approaches closely (< 3.8 m).
 */
class Level1NpcModel {
    private var cubeVbo = 0
    private var cubeVertCount = 0

    private val rootMat = FloatArray(16)
    private val partMat = FloatArray(16)
    private val tmpMat = FloatArray(16)

    data class NpcPose(
        val x: Float,
        val z: Float,
        val yawRad: Float,
        val isSitting: Boolean,
        val hipDropY: Float,
        val torsoPitchDeg: Float,
        val headYawDeg: Float,
        val headPitchDeg: Float,
        val leftLegPitchDeg: Float,
        val rightLegPitchDeg: Float,
        val leftArmPitchDeg: Float,
        val rightArmPitchDeg: Float,
        val rightArmSwingDeg: Float,
        val bobY: Float,
        val holdingClipboard: Boolean
    )

    fun initGl() {
        release()
        val data = buildUnitCube()
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        cubeVbo = ids[0]
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cubeVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        cubeVertCount = data.size / MeshBuilder.FLOATS_PER_VERTEX
    }

    fun release() {
        if (cubeVbo != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(cubeVbo), 0)
            cubeVbo = 0
        }
        cubeVertCount = 0
    }

    /**
     * Evaluates deterministic routine animation state for [npc] at [timeSec],
     * updates [npc.liveX]/[npc.liveZ], and returns the computed articulated pose.
     */
    fun computePose(
        npc: Level1Npc,
        timeSec: Float,
        playerX: Float,
        playerZ: Float
    ): NpcPose {
        val phaseOffset = (abs(npc.id.hashCode()) % 100) * 0.27f
        val cycleLen = 28f
        val t = (timeSec + phaseOffset) % cycleLen

        val dxP = playerX - npc.liveX
        val dzP = playerZ - npc.liveZ
        val playerNear = (dxP * dxP + dzP * dzP) < (3.8f * 3.8f)

        val breath = sin(timeSec * 2.1f + phaseOffset)

        // Default patrol rectangle tucked cleanly south/west of the table & crates inside Room 1
        val cx = npc.campCenterX
        val cz = npc.campCenterZ
        val p0x = npc.seatX
        val p0z = npc.seatZ + 0.52f
        val p1x = cx - 1.55f
        val p1z = cz + 2.05f
        val p2x = cx + 1.20f
        val p2z = cz + 2.15f
        val p3x = cx + 0.95f
        val p3z = cz + 1.25f

        val pose = when {
            // 1. Seated at folding chair inspecting clipboard / supplies on table (0..13s)
            t < 13f -> {
                val scan = sin(timeSec * 1.15f + phaseOffset) * 14f
                val inspectHand = sin(timeSec * 3.4f + phaseOffset) * 9f
                val lookYaw = if (playerNear) {
                    val targetYaw = atan2(playerX - npc.seatX, playerZ - npc.seatZ)
                    clampAngleDiffDeg(targetYaw, npc.seatYawRad, 48f)
                } else scan
                NpcPose(
                    x = npc.seatX,
                    z = npc.seatZ,
                    yawRad = npc.seatYawRad,
                    isSitting = true,
                    hipDropY = -0.34f,
                    torsoPitchDeg = 12f + breath * 1.5f,
                    headYawDeg = lookYaw,
                    headPitchDeg = if (playerNear) -4f else 24f + sin(timeSec * 0.9f) * 5f,
                    leftLegPitchDeg = -84f,
                    rightLegPitchDeg = -84f,
                    leftArmPitchDeg = -58f,
                    rightArmPitchDeg = -64f + inspectHand * 0.7f,
                    rightArmSwingDeg = inspectHand,
                    bobY = breath * 0.008f,
                    holdingClipboard = true
                )
            }
            // 2. Standing up briefly beside chair stretching/looking around (13..15.5s)
            t < 15.5f -> {
                val frac = ((t - 13f) / 0.8f).coerceIn(0f, 1f)
                val targetYaw = if (playerNear) atan2(playerX - p0x, playerZ - p0z) else npc.seatYawRad
                NpcPose(
                    x = lerp(npc.seatX, p0x, frac),
                    z = lerp(npc.seatZ, p0z, frac),
                    yawRad = targetYaw,
                    isSitting = false,
                    hipDropY = lerp(-0.34f, 0f, frac),
                    torsoPitchDeg = lerp(12f, 2f, frac),
                    headYawDeg = if (playerNear) 0f else sin(timeSec * 1.4f + phaseOffset) * 26f,
                    headPitchDeg = if (playerNear) 0f else -2f,
                    leftLegPitchDeg = lerp(-84f, 0f, frac),
                    rightLegPitchDeg = lerp(-84f, 0f, frac),
                    leftArmPitchDeg = lerp(-40f, -6f, frac),
                    rightArmPitchDeg = lerp(-42f, -14f, frac),
                    rightArmSwingDeg = 0f,
                    bobY = breath * 0.01f,
                    holdingClipboard = false
                )
            }
            // 3. Walking patrol loop inside the room checking crates & shelter perimeter (15.5..26s)
            t < 26f && !playerNear -> {
                val u = (t - 15.5f) / 10.5f // 0..1 across 4 segments
                val seg = (u * 4f).toInt().coerceIn(0, 3)
                val st = (u * 4f) - seg
                val (ax, az, bx, bz) = when (seg) {
                    0 -> floatArrayOf(p0x, p0z, p1x, p1z)
                    1 -> floatArrayOf(p1x, p1z, p2x, p2z)
                    2 -> floatArrayOf(p2x, p2z, p3x, p3z)
                    else -> floatArrayOf(p3x, p3z, p0x, p0z)
                }
                val wx = lerp(ax, bx, st)
                val wz = lerp(az, bz, st)
                val walkYaw = atan2(bx - ax, bz - az)
                val stridePhase = timeSec * 6.0f + phaseOffset
                val legSwing = sin(stridePhase) * 28f
                NpcPose(
                    x = wx,
                    z = wz,
                    yawRad = walkYaw,
                    isSitting = false,
                    hipDropY = 0f,
                    torsoPitchDeg = 4f,
                    headYawDeg = sin(timeSec * 1.3f + phaseOffset) * 14f,
                    headPitchDeg = 2f,
                    leftLegPitchDeg = legSwing,
                    rightLegPitchDeg = -legSwing,
                    leftArmPitchDeg = -legSwing * 0.72f,
                    rightArmPitchDeg = legSwing * 0.72f,
                    rightArmSwingDeg = 0f,
                    bobY = abs(sin(stridePhase)) * 0.045f,
                    holdingClipboard = false
                )
            }
            // 4. Returning or paused facing player when close during walk window (26..28s or playerNear)
            else -> {
                val pauseX = if (playerNear) npc.liveX else lerp(p0x, npc.seatX, ((t - 26f) / 2f).coerceIn(0f, 1f))
                val pauseZ = if (playerNear) npc.liveZ else lerp(p0z, npc.seatZ, ((t - 26f) / 2f).coerceIn(0f, 1f))
                val faceYaw = if (playerNear) atan2(playerX - pauseX, playerZ - pauseZ) else npc.seatYawRad
                NpcPose(
                    x = pauseX,
                    z = pauseZ,
                    yawRad = faceYaw,
                    isSitting = false,
                    hipDropY = 0f,
                    torsoPitchDeg = 2f,
                    headYawDeg = 0f,
                    headPitchDeg = 0f,
                    leftLegPitchDeg = 0f,
                    rightLegPitchDeg = 0f,
                    leftArmPitchDeg = -8f,
                    rightArmPitchDeg = -18f + breath * 4f,
                    rightArmSwingDeg = 0f,
                    bobY = breath * 0.012f,
                    holdingClipboard = false
                )
            }
        }

        npc.liveX = pose.x
        npc.liveZ = pose.z
        npc.liveYawRad = pose.yawRad
        return pose
    }

    fun draw(
        npc: Level1Npc,
        pose: NpcPose,
        yOffset: Float,
        uModel: Int,
        uIsEmissive: Int,
        uIsGlitch: Int,
        strideBytes: Int,
        textures: ProceduralTextures
    ) {
        if (cubeVbo == 0) return

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cubeVbo)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)

        val yawDeg = Math.toDegrees(pose.yawRad.toDouble()).toFloat()
        Matrix.setIdentityM(rootMat, 0)
        Matrix.translateM(rootMat, 0, pose.x, yOffset + pose.bobY + pose.hipDropY, pose.z)
        Matrix.rotateM(rootMat, 0, yawDeg, 0f, 1f, 0f)

        val suitTex = textures.getTextureId(MaterialId.NPC_SUIT)
        val darkTex = textures.getTextureId(MaterialId.HAZMAT_DARK)
        val skinTex = textures.getTextureId(MaterialId.NPC_SKIN)
        val vestTex = textures.getTextureId(MaterialId.BARRICADE_WOOD)
        val clipTex = textures.getTextureId(MaterialId.CARDBOARD)

        // Hip-pivoted legs + boots (hip height at y=0.72 in standing frame)
        drawLimb(uModel, suitTex, -0.11f, 0.72f, 0f, pose.leftLegPitchDeg, 0f, 0.15f, 0.58f, 0.16f, -0.29f)
        drawLimb(uModel, darkTex, -0.11f, 0.72f, 0f, pose.leftLegPitchDeg, 0f, 0.16f, 0.14f, 0.24f, -0.62f, 0.04f)
        drawLimb(uModel, suitTex, 0.11f, 0.72f, 0f, pose.rightLegPitchDeg, 0f, 0.15f, 0.58f, 0.16f, -0.29f)
        drawLimb(uModel, darkTex, 0.11f, 0.72f, 0f, pose.rightLegPitchDeg, 0f, 0.16f, 0.14f, 0.24f, -0.62f, 0.04f)

        // Upper body pivot at waist (y=0.74)
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, 0f, 0.74f, 0f)
        Matrix.rotateM(partMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.multiplyMM(tmpMat, 0, rootMat, 0, partMat, 0)

        // Torso, utility vest, field backpack & pouch belt
        drawBoxFromPivot(tmpMat, uModel, suitTex, 0f, 0.28f, 0f, 0.44f, 0.56f, 0.26f)
        drawBoxFromPivot(tmpMat, uModel, vestTex, 0f, 0.26f, 0f, 0.47f, 0.40f, 0.29f)
        drawBoxFromPivot(tmpMat, uModel, darkTex, 0f, 0.04f, 0f, 0.46f, 0.08f, 0.28f)
        drawBoxFromPivot(tmpMat, uModel, vestTex, 0f, 0.30f, -0.22f, 0.34f, 0.44f, 0.17f)

        // Left & right arms pivoted at shoulders (y=0.50 above waist)
        drawArmFromPivot(tmpMat, uModel, suitTex, -0.29f, 0.50f, 0f, pose.leftArmPitchDeg, 0f, 0.13f, 0.50f, 0.14f)
        drawArmFromPivot(tmpMat, uModel, suitTex, 0.29f, 0.50f, 0f, pose.rightArmPitchDeg, pose.rightArmSwingDeg, 0.13f, 0.50f, 0.14f)

        // Small field clipboard/notepad held when sitting & inspecting
        if (pose.holdingClipboard) {
            drawArmFromPivot(tmpMat, uModel, clipTex, 0.18f, 0.46f, 0.34f, -72f, pose.rightArmSwingDeg * 0.5f, 0.22f, 0.03f, 0.28f, centerOffY = -0.10f)
        }

        // Neck, head & cap pivoted above shoulders (y=0.60 above waist)
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, 0f, 0.60f, 0f)
        Matrix.rotateM(partMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(partMat, 0, pose.headPitchDeg, 1f, 0f, 0f)
        val headMat = FloatArray(16)
        Matrix.multiplyMM(headMat, 0, tmpMat, 0, partMat, 0)

        drawBoxFromPivot(headMat, uModel, skinTex, 0f, 0.03f, 0f, 0.14f, 0.10f, 0.14f)
        drawBoxFromPivot(headMat, uModel, skinTex, 0f, 0.18f, 0f, 0.26f, 0.26f, 0.26f)
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.32f, -0.01f, 0.29f, 0.10f, 0.30f)
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.28f, 0.14f, 0.24f, 0.03f, 0.14f)
    }

    private fun drawLimb(
        uModel: Int,
        texId: Int,
        px: Float, py: Float, pz: Float,
        pitchDeg: Float, yawDeg: Float,
        sx: Float, sy: Float, sz: Float,
        offY: Float, offZ: Float = 0f
    ) {
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, px, py, pz)
        if (yawDeg != 0f) Matrix.rotateM(partMat, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(partMat, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.translateM(partMat, 0, 0f, offY, offZ)
        Matrix.scaleM(partMat, 0, sx, sy, sz)
        Matrix.multiplyMM(tmpMat, 0, rootMat, 0, partMat, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, tmpMat, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, cubeVertCount)
    }

    private fun drawArmFromPivot(
        parentMat: FloatArray,
        uModel: Int,
        texId: Int,
        px: Float, py: Float, pz: Float,
        pitchDeg: Float, rollDeg: Float,
        sx: Float, sy: Float, sz: Float,
        centerOffY: Float = -0.22f
    ) {
        val m = FloatArray(16)
        val local = FloatArray(16)
        Matrix.setIdentityM(local, 0)
        Matrix.translateM(local, 0, px, py, pz)
        if (pitchDeg != 0f) Matrix.rotateM(local, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(local, 0, rollDeg, 0f, 0f, 1f)
        Matrix.translateM(local, 0, 0f, centerOffY, 0f)
        Matrix.scaleM(local, 0, sx, sy, sz)
        Matrix.multiplyMM(m, 0, parentMat, 0, local, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, m, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, cubeVertCount)
    }

    private fun drawBoxFromPivot(
        parentMat: FloatArray,
        uModel: Int,
        texId: Int,
        cx: Float, cy: Float, cz: Float,
        sx: Float, sy: Float, sz: Float
    ) {
        val m = FloatArray(16)
        val local = FloatArray(16)
        Matrix.setIdentityM(local, 0)
        Matrix.translateM(local, 0, cx, cy, cz)
        Matrix.scaleM(local, 0, sx, sy, sz)
        Matrix.multiplyMM(m, 0, parentMat, 0, local, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, m, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, cubeVertCount)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun clampAngleDiffDeg(targetRad: Float, baseRad: Float, maxDeg: Float): Float {
        var diff = targetRad - baseRad
        while (diff > PI) diff -= (2.0 * PI).toFloat()
        while (diff < -PI) diff += (2.0 * PI).toFloat()
        return Math.toDegrees(diff.toDouble()).toFloat().coerceIn(-maxDeg, maxDeg)
    }

    private fun buildUnitCube(): FloatArray {
        val out = ArrayList<Float>(36 * 9)
        fun face(nx: Float, ny: Float, nz: Float, ao: Float, vararg verts: Float) {
            // 4 verts (xyz) -> 2 tris
            fun emit(idx: Int) {
                val u = if (idx == 1 || idx == 2) 1f else 0f
                val v = if (idx >= 2) 1f else 0f
                out.add(verts[idx * 3]); out.add(verts[idx * 3 + 1]); out.add(verts[idx * 3 + 2])
                out.add(nx); out.add(ny); out.add(nz)
                out.add(u); out.add(v); out.add(ao)
            }
            emit(0); emit(1); emit(2); emit(0); emit(2); emit(3)
        }
        val h = 0.5f
        face(0f, 0f, 1f, 0.96f, -h, -h, h, h, -h, h, h, h, h, -h, h, h)
        face(0f, 0f, -1f, 0.88f, h, -h, -h, -h, -h, -h, -h, h, -h, h, h, -h)
        face(1f, 0f, 0f, 0.92f, h, -h, h, h, -h, -h, h, h, -h, h, h, h)
        face(-1f, 0f, 0f, 0.90f, -h, -h, -h, -h, -h, h, -h, h, h, -h, h, -h)
        face(0f, 1f, 0f, 1.0f, -h, h, h, h, h, h, h, h, -h, -h, h, -h)
        face(0f, -1f, 0f, 0.78f, -h, -h, -h, h, -h, -h, h, -h, h, -h, -h, h)
        return out.toFloatArray()
    }
}
