package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.world.CpuMeshBatch
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Articulated low-poly boxy entity (~2.35 m tall) constructed entirely from
 * hierarchical rectangular prism VBOs rendered via parent-child transforms in OpenGL ES 3.0.
 *
 * Hierarchy:
 *   root (world pos + yawRad)
 *     └─ pelvis / torso
 *          ├─ head (neck + elongated narrow skull)
 *          ├─ leftUpperArm  -> leftForearm (long claw hand reaching past knees)
 *          └─ rightUpperArm -> rightForearm
 *     ├─ leftThigh  -> leftShin (with narrow foot sole at exact bottom)
 *     └─ rightThigh -> rightShin
 *
 * Local forward axis is +Z, up is +Y, left is +X, right is -X.
 * Every bone is built at its true metric size around its joint pivot (0,0,0),
 * so model matrices only apply translations and rotations (keeping normals exact).
 */
class EntityModel {

    private class BoneGpu(val vboId: Int, val vertexCount: Int)

    private var torsoBone: BoneGpu? = null
    private var headBone: BoneGpu? = null
    private var upperArmBone: BoneGpu? = null
    private var forearmBone: BoneGpu? = null
    private var thighBone: BoneGpu? = null
    private var shinBone: BoneGpu? = null
    private var isUploaded = false

    // Pre-allocated matrices to avoid per-frame GC allocations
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

    fun uploadToGpu() {
        release()
        torsoBone = uploadBatch(buildTorsoMesh())
        headBone = uploadBatch(buildHeadMesh())
        upperArmBone = uploadBatch(buildUpperArmMesh())
        forearmBone = uploadBatch(buildForearmMesh())
        thighBone = uploadBatch(buildThighMesh())
        shinBone = uploadBatch(buildShinMesh())
        isUploaded = true
    }

    fun markContextLost() {
        torsoBone = null
        headBone = null
        upperArmBone = null
        forearmBone = null
        thighBone = null
        shinBone = null
        isUploaded = false
    }

    fun release() {
        if (!isUploaded) return
        val ids = intArrayOf(
            torsoBone?.vboId ?: 0,
            headBone?.vboId ?: 0,
            upperArmBone?.vboId ?: 0,
            forearmBone?.vboId ?: 0,
            thighBone?.vboId ?: 0,
            shinBone?.vboId ?: 0
        )
        for (id in ids) {
            if (id != 0) GLES30.glDeleteBuffers(1, intArrayOf(id), 0)
        }
        torsoBone = null
        headBone = null
        upperArmBone = null
        forearmBone = null
        thighBone = null
        shinBone = null
        isUploaded = false
    }

    fun draw(
        worldX: Float,
        worldZ: Float,
        yawRad: Float,
        pose: EntityPose,
        uModel: Int,
        strideBytes: Int,
        textureId: Int
    ) {
        if (!isUploaded) return
        val tBone = torsoBone ?: return
        val hBone = headBone ?: return
        val uaBone = upperArmBone ?: return
        val faBone = forearmBone ?: return
        val thBone = thighBone ?: return
        val shBone = shinBone ?: return

        // 1. Build hierarchical parent-child matrices
        Matrix.setIdentityM(rootMat, 0)
        Matrix.translateM(rootMat, 0, worldX + pose.rootOffsetX, 0f, worldZ + pose.rootOffsetZ)
        Matrix.rotateM(rootMat, 0, Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)

        // Pelvis / Torso (pivot at exact hip height so lowest foot stays glued to y = 0)
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, pose.hipY, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoRollDeg, 0f, 0f, 1f)

        // Head (child of torso)
        System.arraycopy(torsoMat, 0, headMat, 0, 16)
        Matrix.translateM(headMat, 0, 0f, TORSO_TO_NECK_Y, 0.01f)
        Matrix.rotateM(headMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(headMat, 0, pose.headPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(headMat, 0, pose.headRollDeg, 0f, 0f, 1f)

        // Left Arm (child of torso)
        System.arraycopy(torsoMat, 0, lUpperArmMat, 0, 16)
        Matrix.translateM(lUpperArmMat, 0, SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(lUpperArmMat, 0, lForearmMat, 0, 16)
        Matrix.translateM(lForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(lForearmMat, 0, pose.lElbowXDeg, 1f, 0f, 0f)

        // Right Arm (child of torso)
        System.arraycopy(torsoMat, 0, rUpperArmMat, 0, 16)
        Matrix.translateM(rUpperArmMat, 0, -SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(rUpperArmMat, 0, rForearmMat, 0, 16)
        Matrix.translateM(rForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(rForearmMat, 0, pose.rElbowXDeg, 1f, 0f, 0f)

        // Left Leg (child of root at hip height)
        System.arraycopy(rootMat, 0, lThighMat, 0, 16)
        Matrix.translateM(lThighMat, 0, HIP_OFFSET_X, pose.hipY, 0f)
        Matrix.rotateM(lThighMat, 0, pose.lThighXDeg, 1f, 0f, 0f)

        System.arraycopy(lThighMat, 0, lShinMat, 0, 16)
        Matrix.translateM(lShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(lShinMat, 0, pose.lKneeXDeg, 1f, 0f, 0f)

        // Right Leg (child of root at hip height)
        System.arraycopy(rootMat, 0, rThighMat, 0, 16)
        Matrix.translateM(rThighMat, 0, -HIP_OFFSET_X, pose.hipY, 0f)
        Matrix.rotateM(rThighMat, 0, pose.rThighXDeg, 1f, 0f, 0f)

        System.arraycopy(rThighMat, 0, rShinMat, 0, 16)
        Matrix.translateM(rShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(rShinMat, 0, pose.rKneeXDeg, 1f, 0f, 0f)

        // 2. Bind shared dark matte charcoal texture and draw all segments
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)

        drawBone(tBone, torsoMat, uModel, strideBytes)
        drawBone(hBone, headMat, uModel, strideBytes)
        drawBone(uaBone, lUpperArmMat, uModel, strideBytes)
        drawBone(faBone, lForearmMat, uModel, strideBytes)
        drawBone(uaBone, rUpperArmMat, uModel, strideBytes)
        drawBone(faBone, rForearmMat, uModel, strideBytes)
        drawBone(thBone, lThighMat, uModel, strideBytes)
        drawBone(shBone, lShinMat, uModel, strideBytes)
        drawBone(thBone, rThighMat, uModel, strideBytes)
        drawBone(shBone, rShinMat, uModel, strideBytes)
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
        aoTop: Float = 1.0f,
        aoBottom: Float = 0.72f
    ) {
        val sx = (maxX - minX) * 2.0f
        val sy = (maxY - minY) * 2.0f
        val sz = (maxZ - minZ) * 2.0f
        // +Z front
        buf.quad(
            minX, minY, maxZ, 0f, sy, aoBottom,
            maxX, minY, maxZ, sx, sy, aoBottom,
            maxX, maxY, maxZ, sx, 0f, aoTop,
            minX, maxY, maxZ, 0f, 0f, aoTop,
            0f, 0f, 1f
        )
        // -Z back
        buf.quad(
            maxX, minY, minZ, 0f, sy, aoBottom,
            minX, minY, minZ, sx, sy, aoBottom,
            minX, maxY, minZ, sx, 0f, aoTop,
            maxX, maxY, minZ, 0f, 0f, aoTop,
            0f, 0f, -1f
        )
        // +X left
        buf.quad(
            maxX, minY, maxZ, 0f, sy, aoBottom,
            maxX, minY, minZ, sz, sy, aoBottom,
            maxX, maxY, minZ, sz, 0f, aoTop,
            maxX, maxY, maxZ, 0f, 0f, aoTop,
            1f, 0f, 0f
        )
        // -X right
        buf.quad(
            minX, minY, minZ, 0f, sy, aoBottom,
            minX, minY, maxZ, sz, sy, aoBottom,
            minX, maxY, maxZ, sz, 0f, aoTop,
            minX, maxY, minZ, 0f, 0f, aoTop,
            -1f, 0f, 0f
        )
        // +Y top
        buf.quad(
            minX, maxY, maxZ, 0f, sz, aoTop,
            maxX, maxY, maxZ, sx, sz, aoTop,
            maxX, maxY, minZ, sx, 0f, aoTop,
            minX, maxY, minZ, 0f, 0f, aoTop,
            0f, 1f, 0f
        )
        // -Y bottom
        buf.quad(
            minX, minY, minZ, 0f, sz, aoBottom,
            maxX, minY, minZ, sx, sz, aoBottom,
            maxX, minY, maxZ, sx, 0f, aoBottom,
            minX, minY, maxZ, 0f, 0f, aoBottom,
            0f, -1f, 0f
        )
    }

    private fun buildTorsoMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(180)
        // Narrow pelvis block around pivot (0,0,0)
        addLocalBox(b, -0.145f, -0.05f, -0.075f, 0.145f, 0.12f, 0.075f, 0.85f, 0.65f)
        // Ultra-gaunt waist / spine stalk
        addLocalBox(b, -0.092f, 0.11f, -0.058f, 0.092f, 0.43f, 0.058f, 0.88f, 0.62f)
        // Ribcage / skinny chest
        addLocalBox(b, -0.155f, 0.42f, -0.082f, 0.155f, 0.68f, 0.082f, 0.96f, 0.72f)
        // Sharp angular hunched collarbone / shoulder bar
        addLocalBox(b, -0.255f, 0.61f, -0.068f, 0.255f, 0.72f, 0.068f, 1.0f, 0.75f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildHeadMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        // Thin long neck
        addLocalBox(b, -0.042f, -0.03f, -0.042f, 0.042f, 0.13f, 0.042f, 0.82f, 0.62f)
        // Narrow elongated boxy skull (+0.11..+0.41 => total standing height 2.35 m)
        addLocalBox(b, -0.092f, 0.11f, -0.105f, 0.092f, 0.41f, 0.115f, 1.0f, 0.76f)
        // Subtle recessed brow ridge jutting slightly forward (+Z)
        addLocalBox(b, -0.085f, 0.29f, 0.10f, 0.085f, 0.34f, 0.135f, 0.95f, 0.70f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildUpperArmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(60)
        // Shoulder joint cap + disproportionately long skinny upper arm
        addLocalBox(b, -0.038f, -UPPER_ARM_LEN - 0.02f, -0.038f, 0.038f, 0.04f, 0.038f, 0.92f, 0.68f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildForearmMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        // Long thin forearm
        addLocalBox(b, -0.030f, -FOREARM_LEN, -0.030f, 0.030f, 0.02f, 0.030f, 0.90f, 0.65f)
        // Elongated blocky claw-like hand reaching down past the knees
        addLocalBox(b, -0.034f, -FOREARM_LEN - 0.13f, -0.022f, 0.034f, -FOREARM_LEN + 0.01f, 0.038f, 0.86f, 0.58f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildThighMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(60)
        // Thin stalk thigh
        addLocalBox(b, -0.050f, -THIGH_LEN - 0.02f, -0.050f, 0.050f, 0.04f, 0.050f, 0.88f, 0.62f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    private fun buildShinMesh(): CpuMeshBatch {
        val b = FloatArrayListBuilder(120)
        // Long skinny shin ending precisely at -SHIN_LEN
        addLocalBox(b, -0.040f, -SHIN_LEN, -0.042f, 0.040f, 0.02f, 0.042f, 0.85f, 0.58f)
        // Narrow low-poly foot resting flat on y = -SHIN_LEN (0.0m in world when grounded)
        addLocalBox(b, -0.044f, -SHIN_LEN, -0.045f, 0.044f, -SHIN_LEN + 0.055f, 0.135f, 0.80f, 0.55f)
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
            data[i] = x
            data[i + 1] = y
            data[i + 2] = z
            data[i + 3] = nx
            data[i + 4] = ny
            data[i + 5] = nz
            data[i + 6] = u
            data[i + 7] = v
            data[i + 8] = ao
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

        fun toBatch(mat: MaterialId): CpuMeshBatch {
            return CpuMeshBatch(mat, data.copyOf(count * MeshBuilder.FLOATS_PER_VERTEX), count)
        }
    }

    companion object {
        const val THIGH_LEN = 0.60f
        const val SHIN_LEN = 0.62f
        const val STANDING_HIP_Y = THIGH_LEN + SHIN_LEN // 1.22 m
        const val HIP_OFFSET_X = 0.105f

        const val TORSO_TO_NECK_Y = 0.72f
        const val SHOULDER_OFFSET_X = 0.248f
        const val SHOULDER_OFFSET_Y = 0.66f

        const val UPPER_ARM_LEN = 0.58f
        const val FOREARM_LEN = 0.62f
        // Standing height: 1.22 (legs) + 0.72 (torso) + 0.41 (head) = 2.35 m exact!
        const val TOTAL_HEIGHT = 2.35f
    }
}
