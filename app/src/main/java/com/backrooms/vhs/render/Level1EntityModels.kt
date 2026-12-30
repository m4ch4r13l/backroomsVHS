package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap
import kotlin.math.sin

/**
 * Low-poly 3D silhouettes for the 4 Level 1 entities (Faceling, Skin-Stealer, Hound, Smiler).
 * Rendered via the existing sceneProgram with zero shader modifications; SMILER uses an
 * emissive draw so its eyes and crescent grin pierce through BLACKOUT darkness.
 */
class Level1EntityModels {
    private class MeshBuf(val vboId: Int, val vertexCount: Int, val emissive: Boolean)

    private val bodyMeshes = EnumMap<Level1EntityKind, MeshBuf>(Level1EntityKind::class.java)
    private val smilerFaceMesh = mutableListOf<MeshBuf>()
    private val modelMat = FloatArray(16)

    fun initGl() {
        release()
        bodyMeshes[Level1EntityKind.FACELING] = upload(buildFaceling(), emissive = false)
        bodyMeshes[Level1EntityKind.SKIN_STEALER] = upload(buildSkinStealer(), emissive = false)
        bodyMeshes[Level1EntityKind.HOUND] = upload(buildHound(), emissive = false)
        bodyMeshes[Level1EntityKind.SMILER] = upload(buildSmilerBody(), emissive = false)
        smilerFaceMesh.add(upload(buildSmilerFace(), emissive = true))
    }

    fun release() {
        for (m in bodyMeshes.values) {
            if (m.vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(m.vboId), 0)
        }
        bodyMeshes.clear()
        for (m in smilerFaceMesh) {
            if (m.vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(m.vboId), 0)
        }
        smilerFaceMesh.clear()
    }

    fun draw(
        kind: Level1EntityKind,
        worldX: Float,
        worldZ: Float,
        yawRad: Float,
        timeSec: Float,
        moveSpeed: Float,
        uModel: Int,
        uIsEmissive: Int,
        uIsGlitch: Int,
        strideBytes: Int,
        textures: ProceduralTextures
    ) {
        val body = bodyMeshes[kind] ?: return
        val bob = if (kind == Level1EntityKind.SMILER) {
            0.22f + sin(timeSec * 3.2f) * 0.12f
        } else if (moveSpeed > 0.2f) {
            kotlin.math.abs(sin(timeSec * (if (kind == Level1EntityKind.HOUND) 12f else 7.5f))) * 0.08f
        } else 0f

        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, worldX, bob, worldZ)
        Matrix.rotateM(modelMat, 0, Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMat, 0)
        GLES30.glUniform1i(uIsGlitch, 0)

        val texMat = when (kind) {
            Level1EntityKind.FACELING -> MaterialId.CONCRETE_UPPER
            Level1EntityKind.SKIN_STEALER -> MaterialId.TOOLBOX_RED
            Level1EntityKind.HOUND -> MaterialId.LAMP_AMBER
            Level1EntityKind.SMILER -> MaterialId.HAZMAT_DARK
        }

        GLES30.glUniform1i(uIsEmissive, if (body.emissive) 1 else 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, body.vboId)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(texMat))
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, body.vertexCount)

        if (kind == Level1EntityKind.SMILER && smilerFaceMesh.isNotEmpty()) {
            val face = smilerFaceMesh[0]
            GLES30.glUniform1i(uIsEmissive, 1)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, face.vboId)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(MaterialId.LAMP_EMISSIVE))
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, face.vertexCount)
        }
        GLES30.glUniform1i(uIsEmissive, 0)
    }

    private fun upload(data: FloatArray, emissive: Boolean): MeshBuf {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val vbo = ids[0]
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return MeshBuf(vbo, data.size / MeshBuilder.FLOATS_PER_VERTEX, emissive)
    }

    private class Builder {
        val list = ArrayList<Float>(512)
        fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, ao: Float = 0.94f) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, vv: Float) {
                list.add(x); list.add(y); list.add(z)
                list.add(nx); list.add(ny); list.add(nz)
                list.add(u); list.add(vv); list.add(ao)
            }
            fun q(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, x3: Float, y3: Float, z3: Float, nx: Float, ny: Float, nz: Float) {
                v(x0, y0, z0, nx, ny, nz, 0f, 0f); v(x1, y1, z1, nx, ny, nz, 1f, 0f); v(x2, y2, z2, nx, ny, nz, 1f, 1f)
                v(x0, y0, z0, nx, ny, nz, 0f, 0f); v(x2, y2, z2, nx, ny, nz, 1f, 1f); v(x3, y3, z3, nx, ny, nz, 0f, 1f)
            }
            q(cx-hx, cy-hy, cz+hz, cx+hx, cy-hy, cz+hz, cx+hx, cy+hy, cz+hz, cx-hx, cy+hy, cz+hz, 0f, 0f, 1f)
            q(cx+hx, cy-hy, cz-hz, cx-hx, cy-hy, cz-hz, cx-hx, cy+hy, cz-hz, cx+hx, cy+hy, cz-hz, 0f, 0f, -1f)
            q(cx+hx, cy-hy, cz+hz, cx+hx, cy-hy, cz-hz, cx+hx, cy+hy, cz-hz, cx+hx, cy+hy, cz+hz, 1f, 0f, 0f)
            q(cx-hx, cy-hy, cz-hz, cx-hx, cy-hy, cz+hz, cx-hx, cy+hy, cz+hz, cx-hx, cy+hy, cz-hz, -1f, 0f, 0f)
            q(cx-hx, cy+hy, cz+hz, cx+hx, cy+hy, cz+hz, cx+hx, cy+hy, cz-hz, cx-hx, cy+hy, cz-hz, 0f, 1f, 0f)
            q(cx-hx, cy-hy, cz-hz, cx+hx, cy-hy, cz-hz, cx+hx, cy-hy, cz+hz, cx-hx, cy-hy, cz+hz, 0f, -1f, 0f)
        }
        fun toArray() = list.toFloatArray()
    }

    /** Pale blank humanoid (~1.95m) */
    private fun buildFaceling(): FloatArray = Builder().apply {
        box(-0.14f, 0.45f, 0f, 0.16f, 0.90f, 0.18f)
        box(0.14f, 0.45f, 0f, 0.16f, 0.90f, 0.18f)
        box(0f, 1.18f, 0f, 0.44f, 0.62f, 0.26f)
        box(-0.31f, 1.05f, 0f, 0.14f, 0.72f, 0.14f)
        box(0.31f, 1.05f, 0f, 0.14f, 0.72f, 0.14f)
        box(0f, 1.68f, 0f, 0.30f, 0.36f, 0.30f) // featureless head
    }.toArray()

    /** Tall broad reddish stalker (~2.25m) */
    private fun buildSkinStealer(): FloatArray = Builder().apply {
        box(-0.17f, 0.52f, 0f, 0.18f, 1.04f, 0.20f)
        box(0.17f, 0.52f, 0f, 0.18f, 1.04f, 0.20f)
        box(0f, 1.38f, 0.04f, 0.58f, 0.74f, 0.32f)
        box(-0.40f, 1.15f, 0.08f, 0.16f, 0.98f, 0.16f)
        box(0.40f, 1.15f, 0.08f, 0.16f, 0.98f, 0.16f)
        box(0f, 1.98f, 0.08f, 0.36f, 0.42f, 0.34f)
    }.toArray()

    /** Low quadrupedal lunging hound */
    private fun buildHound(): FloatArray = Builder().apply {
        box(0f, 0.52f, 0f, 0.42f, 0.34f, 0.98f) // torso
        box(-0.17f, 0.26f, 0.34f, 0.12f, 0.52f, 0.12f)
        box(0.17f, 0.26f, 0.34f, 0.12f, 0.52f, 0.12f)
        box(-0.17f, 0.26f, -0.34f, 0.12f, 0.52f, 0.12f)
        box(0.17f, 0.26f, -0.34f, 0.12f, 0.52f, 0.12f)
        box(0f, 0.68f, 0.58f, 0.34f, 0.28f, 0.36f) // snout/head
    }.toArray()

    /** Dark shadow core for Smiler */
    private fun buildSmilerBody(): FloatArray = Builder().apply {
        box(0f, 1.25f, 0f, 0.72f, 1.35f, 0.32f, ao = 0.20f)
    }.toArray()

    /** Emissive glowing eyes + jagged crescent grin */
    private fun buildSmilerFace(): FloatArray = Builder().apply {
        // Glowing white eyes
        box(-0.18f, 1.56f, 0.20f, 0.12f, 0.12f, 0.06f, 1.0f)
        box(0.18f, 1.56f, 0.20f, 0.12f, 0.12f, 0.06f, 1.0f)
        // Crescent smile segments
        box(-0.26f, 1.30f, 0.20f, 0.10f, 0.09f, 0.06f, 1.0f)
        box(-0.14f, 1.22f, 0.20f, 0.14f, 0.08f, 0.06f, 1.0f)
        box(0.00f, 1.20f, 0.20f, 0.16f, 0.08f, 0.06f, 1.0f)
        box(0.14f, 1.22f, 0.20f, 0.14f, 0.08f, 0.06f, 1.0f)
        box(0.26f, 1.30f, 0.20f, 0.10f, 0.09f, 0.06f, 1.0f)
    }.toArray()
}
