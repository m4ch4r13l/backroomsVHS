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
     * Evaluates anchored counter pose for the immortal Level 1 Trader NPC.
     * Stays firmly behind the trade counter (never flees), alternating calm breathing,
     * ledger/counter inspection, and attentive negotiation gestures when the player approaches.
     */
    fun computePose(
        npc: Level1Npc,
        timeSec: Float,
        playerX: Float,
        playerZ: Float
    ): NpcPose {
        val phaseOffset = (abs(npc.id.hashCode()) % 100) * 0.27f
        val dxP = playerX - npc.seatX
        val dzP = playerZ - npc.seatZ
        val distSq = dxP * dxP + dzP * dzP
        val playerNear = distSq < (4.8f * 4.8f)

        val breath = sin(timeSec * 1.95f + phaseOffset)
        val lookYaw = if (playerNear) {
            val targetYaw = atan2(playerX - npc.seatX, playerZ - npc.seatZ)
            clampAngleDiffDeg(targetYaw, npc.seatYawRad, 52f)
        } else {
            sin(timeSec * 0.85f + phaseOffset) * 16f
        }

        // Subtle barter gesture when player stands in front of counter
        val gestureWave = if (playerNear) sin(timeSec * 2.8f + phaseOffset) else 0f
        val inspectHand = sin(timeSec * 2.2f + phaseOffset) * 7f

        val pose = NpcPose(
            x = npc.seatX,
            z = npc.seatZ,
            yawRad = npc.seatYawRad,
            isSitting = false,
            hipDropY = 0f,
            torsoPitchDeg = if (playerNear) 5f + breath * 1.2f else 9f + breath * 1.4f,
            headYawDeg = lookYaw,
            headPitchDeg = if (playerNear) -2f + sin(timeSec * 1.4f) * 3f else 14f + sin(timeSec * 0.7f) * 4f,
            leftLegPitchDeg = 0f,
            rightLegPitchDeg = 0f,
            leftArmPitchDeg = if (playerNear) -32f + gestureWave * 8f else -42f,
            rightArmPitchDeg = if (playerNear) -48f + gestureWave * 14f else -50f + inspectHand * 0.5f,
            rightArmSwingDeg = if (playerNear) gestureWave * 10f else inspectHand * 0.6f,
            bobY = breath * 0.009f,
            holdingClipboard = !playerNear
        )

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

        val jacketTex = textures.getTextureId(MaterialId.NPC_SUIT)      // worn olive/khaki canvas
        val darkTex = textures.getTextureId(MaterialId.HAZMAT_DARK)     // dark gear, boots, respirator body
        val vestTex = textures.getTextureId(MaterialId.BARRICADE_WOOD)  // canvas utility vest & backpack
        val redBandTex = textures.getTextureId(MaterialId.TOOLBOX_RED)  // red strip of left ID armband
        val yellowBandTex = textures.getTextureId(MaterialId.PARK_STRIPE) // yellow strip of left ID armband
        val metalTex = textures.getTextureId(MaterialId.METAL)          // canisters, goggles rim, belt buckle
        val goggleGlassTex = textures.getTextureId(MaterialId.CONCRETE_UPPER) // foggy protective lenses
        val clipTex = textures.getTextureId(MaterialId.CARDBOARD)
        val lampTex = textures.getTextureId(MaterialId.BEACON_GLOW)

        // 1. Patched cargo trousers + knee patches + muddy taped work boots
        for (side in listOf(-0.115f, 0.115f)) {
            val legPitch = if (side < 0f) pose.leftLegPitchDeg else pose.rightLegPitchDeg
            drawLimb(uModel, jacketTex, side, 0.72f, 0f, legPitch, 0f, 0.16f, 0.58f, 0.17f, -0.29f)
            drawLimb(uModel, darkTex, side, 0.72f, 0f, legPitch, 0f, 0.17f, 0.12f, 0.18f, -0.34f, 0.01f) // knee patch
            drawLimb(uModel, darkTex, side, 0.72f, 0f, legPitch, 0f, 0.17f, 0.16f, 0.25f, -0.62f, 0.04f) // work boot
            drawLimb(uModel, metalTex, side, 0.72f, 0f, legPitch, 0f, 0.18f, 0.04f, 0.19f, -0.53f, 0.01f) // duct-tape wrap
        }

        // 2. Upper body pivot at waist (y = 0.74)
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, 0f, 0.74f, 0f)
        Matrix.rotateM(partMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.multiplyMM(tmpMat, 0, rootMat, 0, partMat, 0)

        // Worn olive/khaki canvas jacket + multi-pocket tool vest + shoulder straps
        drawBoxFromPivot(tmpMat, uModel, jacketTex, 0f, 0.29f, 0f, 0.46f, 0.58f, 0.27f)
        drawBoxFromPivot(tmpMat, uModel, vestTex, 0f, 0.27f, 0f, 0.49f, 0.42f, 0.30f)
        drawBoxFromPivot(tmpMat, uModel, darkTex, -0.13f, 0.22f, 0.16f, 0.12f, 0.14f, 0.05f) // chest pouch L
        drawBoxFromPivot(tmpMat, uModel, darkTex, 0.13f, 0.22f, 0.16f, 0.12f, 0.14f, 0.05f)  // chest pouch R
        // Tool belt + walkie-talkie clipped on right hip
        drawBoxFromPivot(tmpMat, uModel, darkTex, 0f, 0.04f, 0f, 0.50f, 0.09f, 0.30f)
        drawBoxFromPivot(tmpMat, uModel, darkTex, 0.27f, 0.06f, 0.04f, 0.07f, 0.14f, 0.06f) // walkie body
        drawBoxFromPivot(tmpMat, uModel, metalTex, 0.28f, 0.18f, 0.04f, 0.015f, 0.14f, 0.015f) // walkie antenna
        // Bulky strapped expedition canvas backpack on back
        drawBoxFromPivot(tmpMat, uModel, vestTex, 0f, 0.31f, -0.24f, 0.38f, 0.48f, 0.20f)
        drawBoxFromPivot(tmpMat, uModel, darkTex, 0f, 0.57f, -0.23f, 0.36f, 0.11f, 0.16f) // bedroll
        drawBoxFromPivot(tmpMat, uModel, redBandTex, -0.20f, 0.24f, -0.24f, 0.06f, 0.18f, 0.12f) // med pouch

        // 3. Arms — LEFT arm carries the unmistakable RED + YELLOW identification armband!
        drawArmFromPivot(tmpMat, uModel, jacketTex, -0.30f, 0.50f, 0f, pose.leftArmPitchDeg, 0f, 0.14f, 0.50f, 0.15f)
        // Red & yellow high-visibility armband on left upper sleeve (instant visual distinction vs Skin-Stealer)
        drawArmFromPivot(tmpMat, uModel, redBandTex, -0.30f, 0.50f, 0f, pose.leftArmPitchDeg, 0f, 0.165f, 0.075f, 0.175f, centerOffY = -0.11f)
        drawArmFromPivot(tmpMat, uModel, yellowBandTex, -0.30f, 0.50f, 0f, pose.leftArmPitchDeg, 0f, 0.165f, 0.065f, 0.175f, centerOffY = -0.18f)
        drawArmFromPivot(tmpMat, uModel, darkTex, -0.30f, 0.50f, 0f, pose.leftArmPitchDeg, 0f, 0.12f, 0.11f, 0.13f, centerOffY = -0.46f) // gloved hand L

        // Right arm + gloved hand
        drawArmFromPivot(tmpMat, uModel, jacketTex, 0.30f, 0.50f, 0f, pose.rightArmPitchDeg, pose.rightArmSwingDeg, 0.14f, 0.50f, 0.15f)
        drawArmFromPivot(tmpMat, uModel, darkTex, 0.30f, 0.50f, 0f, pose.rightArmPitchDeg, pose.rightArmSwingDeg, 0.12f, 0.11f, 0.13f, centerOffY = -0.46f)

        if (pose.holdingClipboard) {
            drawArmFromPivot(tmpMat, uModel, clipTex, 0.18f, 0.46f, 0.34f, -70f, pose.rightArmSwingDeg * 0.5f, 0.22f, 0.03f, 0.28f, centerOffY = -0.10f)
        }

        // 4. Head: wrapped scarf/neck, dual-filter industrial gas mask, foggy goggles, worn cap & headlamp
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, 0f, 0.60f, 0f)
        Matrix.rotateM(partMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(partMat, 0, pose.headPitchDeg, 1f, 0f, 0f)
        val headMat = FloatArray(16)
        Matrix.multiplyMM(headMat, 0, tmpMat, 0, partMat, 0)

        // Hood/neck gaiter + masked head shell
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.03f, 0f, 0.16f, 0.11f, 0.16f)
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.18f, 0f, 0.25f, 0.26f, 0.26f)
        // Industrial gas mask snout + twin side filter canisters
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.12f, 0.15f, 0.13f, 0.12f, 0.11f) // nose/mouth respirator
        drawBoxFromPivot(headMat, uModel, metalTex, -0.11f, 0.11f, 0.16f, 0.09f, 0.09f, 0.09f) // left filter canister
        drawBoxFromPivot(headMat, uModel, metalTex, 0.11f, 0.11f, 0.16f, 0.09f, 0.09f, 0.09f)  // right filter canister
        // Foggy protective goggles across eyes
        drawBoxFromPivot(headMat, uModel, metalTex, 0f, 0.22f, 0.135f, 0.24f, 0.095f, 0.05f)
        drawBoxFromPivot(headMat, uModel, goggleGlassTex, -0.055f, 0.22f, 0.155f, 0.085f, 0.065f, 0.025f)
        drawBoxFromPivot(headMat, uModel, goggleGlassTex, 0.055f, 0.22f, 0.155f, 0.085f, 0.065f, 0.025f)
        // Worn field cap + brim + subtle warm headlamp dot
        drawBoxFromPivot(headMat, uModel, vestTex, 0f, 0.33f, -0.01f, 0.28f, 0.10f, 0.29f)
        drawBoxFromPivot(headMat, uModel, darkTex, 0f, 0.29f, 0.15f, 0.24f, 0.03f, 0.14f)
        GLES30.glUniform1i(uIsEmissive, 1)
        drawBoxFromPivot(headMat, uModel, lampTex, 0f, 0.34f, 0.15f, 0.07f, 0.045f, 0.04f)
        GLES30.glUniform1i(uIsEmissive, 0)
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
