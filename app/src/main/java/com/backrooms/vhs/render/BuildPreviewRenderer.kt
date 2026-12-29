package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap

/**
 * Translucent OpenGL ES 3.0 ghost preview renderer for BUILD_MODE.
 * Uses a dedicated lightweight alpha-blended shader (depthWrite = false) to render:
 *   - Cyan/green ghost when placement is valid (LISTO)
 *   - Red ghost when placement collides or lacks items (BLOQUEADO)
 *   - Amber/orange highlight around existing player-built structures targeted for DESMANTELAR
 */
class BuildPreviewRenderer {

    private class GhostMesh(val vboId: Int, val vertexCount: Int)

    private var program = 0
    private var uViewProj = 0
    private var uModel = 0
    private var uGhostColor = 0
    private var uTime = 0

    private val meshes = EnumMap<PropType, GhostMesh>(PropType::class.java)
    private var unitBoxMesh: GhostMesh? = null
    private val modelMat = FloatArray(16)
    private var ready = false

    fun markContextLost() {
        program = 0
        meshes.clear()
        unitBoxMesh = null
        ready = false
    }

    fun initGl() {
        program = Shaders.compileProgram(GHOST_VERTEX, GHOST_FRAGMENT)
        uViewProj = GLES30.glGetUniformLocation(program, "uViewProj")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uGhostColor = GLES30.glGetUniformLocation(program, "uGhostColor")
        uTime = GLES30.glGetUniformLocation(program, "uTime")

        meshes.clear()
        meshes[PropType.WALL_PANEL] = uploadMesh(buildWallPanelMesh())
        meshes[PropType.DOOR_WALL] = uploadMesh(buildDoorWallMesh())
        meshes[PropType.WOOD_BARRICADE] = uploadMesh(buildBarricadeMesh())
        meshes[PropType.STORAGE_CRATE] = uploadMesh(buildBoxMesh(0.72f, 0.66f, 0.68f))
        meshes[PropType.COT_BED] = uploadMesh(buildCotMesh())
        meshes[PropType.STABLE_LAMP] = uploadMesh(buildLampMesh())
        meshes[PropType.CRT_DESK] = uploadMesh(buildCrtDeskMesh())
        meshes[PropType.CRAFTING_BENCH] = uploadMesh(buildDeskMesh(1.25f, 0.85f, 0.68f))
        meshes[PropType.MAP_BEACON] = uploadMesh(buildBoxMesh(0.22f, 0.44f, 0.22f))
        unitBoxMesh = uploadMesh(buildBoxMesh(1.0f, 1.0f, 1.0f))
        ready = true
    }

    fun render(
        viewProjMatrix: FloatArray,
        simTimeSec: Float,
        buildMode: BuildModeManager,
        dismantleProp: WorldProp?
    ) {
        if (!ready || !buildMode.active || program == 0) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProjMatrix, 0)
        val wrappedTime = (simTimeSec % 3600f).let { if (it.isFinite() && it >= 0f) it else 0f }
        GLES30.glUniform1f(uTime, wrappedTime)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)

        // 1. Highlight aimed player-built structure in translucent amber/orange
        if (dismantleProp != null) {
            drawAabbHighlight(dismantleProp.aabb, 1.0f, 0.62f, 0.14f, 0.46f)
        }

        // 2. Render translucent placement ghost for current selected item
        val propType = buildMode.currentPropType()
        val mesh = propType?.let { meshes[it] }
        if (mesh != null) {
            Matrix.setIdentityM(modelMat, 0)
            Matrix.translateM(modelMat, 0, buildMode.previewX, 0f, buildMode.previewZ)
            Matrix.rotateM(modelMat, 0, buildMode.previewRotYDeg, 0f, 1f, 0f)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelMat, 0)

            if (buildMode.previewValid) {
                GLES30.glUniform4f(uGhostColor, 0.18f, 0.95f, 0.68f, 0.46f)
            } else {
                GLES30.glUniform4f(uGhostColor, 0.96f, 0.22f, 0.20f, 0.48f)
            }

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount)
        }

        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawAabbHighlight(a: AABB, r: Float, g: Float, b: Float, alpha: Float) {
        val box = unitBoxMesh ?: return
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, a.centerX, a.minY - 0.02f, a.centerZ)
        Matrix.scaleM(modelMat, 0, a.sizeX + 0.08f, a.sizeY + 0.06f, a.sizeZ + 0.08f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMat, 0)
        GLES30.glUniform4f(uGhostColor, r, g, b, alpha)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, box.vboId)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 24, 12)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, box.vertexCount)
    }

    private fun buildWallPanelMesh(): FloatArray {
        val list = FloatBuf()
        list.box(-Chunk.CELL_SIZE * 0.5f, 0f, -Chunk.HALF_WALL, Chunk.CELL_SIZE * 0.5f, BuildModeManager.Level0WallHeight, Chunk.HALF_WALL)
        return list.toArray()
    }

    private fun buildDoorWallMesh(): FloatArray {
        val list = FloatBuf()
        val halfSpan = Chunk.CELL_SIZE * 0.5f
        val halfDoor = DoorInstance.DOOR_WIDTH * 0.5f
        val ht = Chunk.HALF_WALL
        // Left & right side wall fillers
        list.box(-halfSpan, 0f, -ht, -halfDoor, BuildModeManager.Level0WallHeight, ht)
        list.box(halfDoor, 0f, -ht, halfSpan, BuildModeManager.Level0WallHeight, ht)
        // Header lintel above doorway
        list.box(-halfDoor, DoorInstance.DOOR_HEIGHT, -ht, halfDoor, BuildModeManager.Level0WallHeight, ht)
        // Thin recessed preview of closed door leaf
        list.box(-halfDoor + 0.02f, 0f, -0.04f, halfDoor - 0.02f, DoorInstance.DOOR_HEIGHT - 0.02f, 0.04f)
        return list.toArray()
    }

    private fun buildBarricadeMesh(): FloatArray {
        val list = FloatBuf()
        list.box(-0.62f, 0f, -0.06f, -0.52f, 1.32f, 0.06f)
        list.box(0.52f, 0f, -0.06f, 0.62f, 1.32f, 0.06f)
        for (i in 0 until 4) {
            val y = 0.08f + i * 0.30f
            list.box(-0.68f, y, -0.09f, 0.68f, y + 0.20f, 0.09f)
        }
        return list.toArray()
    }

    private fun buildCotMesh(): FloatArray {
        val list = FloatBuf()
        list.box(-0.92f, 0.40f, -0.44f, 0.92f, 0.54f, 0.44f)
        list.box(-0.88f, 0f, -0.40f, -0.80f, 0.40f, -0.32f)
        list.box(0.80f, 0f, -0.40f, 0.88f, 0.40f, -0.32f)
        list.box(-0.88f, 0f, 0.32f, -0.80f, 0.40f, 0.40f)
        list.box(0.80f, 0f, 0.32f, 0.88f, 0.40f, 0.40f)
        list.box(-0.82f, 0.54f, -0.34f, -0.46f, 0.64f, 0.34f)
        return list.toArray()
    }

    private fun buildLampMesh(): FloatArray {
        val list = FloatBuf()
        list.box(-0.22f, 0f, -0.22f, 0.22f, 0.08f, 0.22f)
        list.box(-0.04f, 0.08f, -0.04f, 0.04f, 1.22f, 0.04f)
        list.box(-0.15f, 1.18f, -0.15f, 0.15f, 1.56f, 0.15f)
        list.box(-0.19f, 1.54f, -0.19f, 0.19f, 1.60f, 0.19f)
        return list.toArray()
    }

    private fun buildCrtDeskMesh(): FloatArray {
        val list = FloatBuf()
        list.box(-0.66f, 0.71f, -0.36f, 0.66f, 0.78f, 0.36f)
        list.box(-0.60f, 0f, -0.30f, -0.52f, 0.71f, -0.22f)
        list.box(0.52f, 0f, -0.30f, 0.60f, 0.71f, -0.22f)
        list.box(-0.60f, 0f, 0.22f, -0.52f, 0.71f, 0.30f)
        list.box(0.52f, 0f, 0.22f, 0.60f, 0.71f, 0.30f)
        list.box(-0.24f, 0.78f, -0.22f, 0.24f, 1.20f, 0.16f)
        return list.toArray()
    }

    private fun buildDeskMesh(sx: Float, sy: Float, sz: Float): FloatArray {
        val list = FloatBuf()
        val hx = sx * 0.5f; val hz = sz * 0.5f
        list.box(-hx, sy - 0.08f, -hz, hx, sy, hz)
        list.box(-hx + 0.05f, 0f, -hz + 0.05f, -hx + 0.13f, sy - 0.08f, -hz + 0.13f)
        list.box(hx - 0.13f, 0f, -hz + 0.05f, hx - 0.05f, sy - 0.08f, -hz + 0.13f)
        list.box(-hx + 0.05f, 0f, hz - 0.13f, -hx + 0.13f, sy - 0.08f, hz - 0.05f)
        list.box(hx - 0.13f, 0f, hz - 0.13f, hx - 0.05f, sy - 0.08f, hz - 0.05f)
        return list.toArray()
    }

    private fun buildBoxMesh(sx: Float, sy: Float, sz: Float): FloatArray {
        val list = FloatBuf()
        list.box(-sx * 0.5f, 0f, -sz * 0.5f, sx * 0.5f, sy, sz * 0.5f)
        return list.toArray()
    }

    private fun uploadMesh(data: FloatArray): GhostMesh {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data); fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return GhostMesh(ids[0], data.size / 6)
    }

    private class FloatBuf {
        private val out = ArrayList<Float>(256)
        private fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) {
            out.add(x); out.add(y); out.add(z); out.add(nx); out.add(ny); out.add(nz)
        }
        private fun q(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            v(x0, y0, z0, nx, ny, nz); v(x1, y1, z1, nx, ny, nz); v(x2, y2, z2, nx, ny, nz)
            v(x0, y0, z0, nx, ny, nz); v(x2, y2, z2, nx, ny, nz); v(x3, y3, z3, nx, ny, nz)
        }
        fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
            q(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f)
            q(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f)
            q(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f)
            q(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f)
            q(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f)
            q(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f)
        }
        fun toArray(): FloatArray = out.toFloatArray()
    }

    companion object {
        private const val GHOST_VERTEX = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
uniform mat4 uViewProj;
uniform mat4 uModel;
out vec3 vNormal;
out float vHeight;
void main() {
    vNormal = mat3(uModel) * aNormal;
    vHeight = aPos.y;
    gl_Position = uViewProj * (uModel * vec4(aPos, 1.0));
}
"""
        private const val GHOST_FRAGMENT = """#version 300 es
precision highp float;
in vec3 vNormal;
in float vHeight;
uniform vec4 uGhostColor;
uniform highp float uTime;
out vec4 fragColor;
void main() {
    float scan = 0.84 + 0.16 * sin(vHeight * 22.0 - uTime * 5.0);
    float nLen = max(sqrt(max(dot(vNormal, vNormal), 0.0001)), 0.0001);
    vec3 safeN = vNormal / nLen;
    float faceShade = 0.72 + 0.28 * abs(safeN.y);
    vec3 rgb = clamp(uGhostColor.rgb * faceShade * scan, 0.0, 1.0);
    float a = clamp(uGhostColor.a * scan, 0.0, 1.0);
    fragColor = vec4(rgb, a);
}
"""
    }
}
