package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Identifiers for the 6 redesigned flat-shaded low-poly furniture, seating, and camp station models.
 */
enum class FurnitureModelId {
    SOFA_SEAT,
    ARMCHAIR_SEAT,
    CHAIR_SEAT,
    GURNEY,
    CAMP_TABLE,
    CAMP_MAT
}

/**
 * Reusable startup-cached OpenGL ES 3.0 VBO & micro-texture factory for the 6 redesigned
 * furniture/seating/station models:
 *  - SOFA_SEAT     (3-seat dusty mustard-olive canvas sofa)
 *  - ARMCHAIR_SEAT (single worn terracotta-brown faux-leather armchair)
 *  - CHAIR_SEAT    (shared institutional tubular steel & olive-brown vinyl chair, also used in Level 1 offices)
 *  - GURNEY        (Level 1 wheeled clinical sage-green rolling stretcher with raised head & guardrails)
 *  - CAMP_TABLE    (Level 1 flat plank folding camp table with riveted frame, braces & canvas shelf)
 *  - CAMP_MAT      (Level 1 flat 7-rib quilted olive-khaki camp mat with pillow & nylon straps)
 *
 * Guarantees:
 *  - Strict flat shading: unshared per-triangle vertices with exact outward face normals and CCW winding.
 *  - Exact minY == 0.000f grounding on feet, rubber caps, caster wheels, and flat mat base.
 *  - Single cached VBO set per model uploaded once at GL initialization (CHAIR_SEAT shared across all levels/offices).
 *  - Zero per-frame heap allocations inside draw calls (pre-allocated scratch matrices).
 */
class FurnitureMeshFactory {

    data class CpuFurnitureStats(
        val id: FurnitureModelId,
        val triangleCount: Int,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val minZ: Float,
        val maxZ: Float,
        val partCount: Int,
        val invalidNormalCount: Int
    )

    internal enum class FurnitureTexId {
        WOOD_PLANK,
        CONTACT_SHADOW
    }

    internal class CpuPart(
        val vertices: FloatArray,
        val color: FloatArray,
        val useSpecular: Boolean = false,
        val texId: FurnitureTexId? = null,
        val doubleSided: Boolean = false
    )

    internal class CpuModelDef(
        val parts: List<CpuPart>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float
    )

    private class GpuPart(
        val vboId: Int,
        val vertexCount: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val useSpecular: Boolean,
        val texId: FurnitureTexId?,
        val doubleSided: Boolean
    )

    private class GpuModelDef(
        val parts: List<GpuPart>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float,
        val totalTriangles: Int
    )

    private val models = EnumMap<FurnitureModelId, GpuModelDef>(FurnitureModelId::class.java)
    private val textures = EnumMap<FurnitureTexId, Int>(FurnitureTexId::class.java)
    private var shadowQuadVbo = 0
    private var isUploaded = false

    val triangleCounts = EnumMap<FurnitureModelId, Int>(FurnitureModelId::class.java)

    // Pre-allocated scratch matrices for zero GC allocations in onDrawFrame
    private val worldMat = FloatArray(16)
    private val shadowMat = FloatArray(16)

    fun uploadToGpu() {
        release()
        textures[FurnitureTexId.WOOD_PLANK] = uploadBitmap(createWoodPlankBitmap(), mipmap = true)
        textures[FurnitureTexId.CONTACT_SHADOW] = uploadBitmap(createContactShadowBitmap(), mipmap = false)

        // Reusable unit quad at y = 0.0025f for soft grounded contact shadow decal
        val shadowVerts = floatArrayOf(
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f,  1f, 0f, 1f, 0f, 1f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f, -1f, 0f, 1f, 0f, 0f, 0f, 1f
        )
        shadowQuadVbo = uploadVbo(shadowVerts)

        for (id in FurnitureModelId.entries) {
            val gpu = uploadCpuDef(buildModelCpu(id))
            models[id] = gpu
            triangleCounts[id] = gpu.totalTriangles
        }
        isUploaded = true
    }

    fun markContextLost() {
        models.clear()
        textures.clear()
        triangleCounts.clear()
        shadowQuadVbo = 0
        isUploaded = false
    }

    fun release() {
        if (!isUploaded && shadowQuadVbo == 0 && textures.isEmpty()) return
        val buf = IntArray(1)
        for (def in models.values) {
            for (p in def.parts) {
                if (p.vboId != 0) {
                    buf[0] = p.vboId
                    GLES30.glDeleteBuffers(1, buf, 0)
                }
            }
        }
        if (shadowQuadVbo != 0) {
            buf[0] = shadowQuadVbo
            GLES30.glDeleteBuffers(1, buf, 0)
        }
        for (tid in textures.values) {
            if (tid != 0) {
                buf[0] = tid
                GLES30.glDeleteTextures(1, buf, 0)
            }
        }
        markContextLost()
    }

    /**
     * Draws any of the 6 redesigned furniture models with full Ry * Rx * Rz orientation
     * (matching Level0MeshBuilder.Transform for normal & anomalous tilted props, as well as Level 1 decos).
     */
    fun drawModel(
        id: FurnitureModelId,
        x: Float,
        y: Float,
        z: Float,
        rotYDeg: Float,
        tiltXDeg: Float = 0f,
        tiltZDeg: Float = 0f,
        drawShadow: Boolean = true,
        uModel: Int,
        uIsGlitch: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val def = models[id] ?: return 0

        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, x, y, z)
        if (rotYDeg != 0f) Matrix.rotateM(worldMat, 0, rotYDeg, 0f, 1f, 0f)
        if (tiltXDeg != 0f) Matrix.rotateM(worldMat, 0, tiltXDeg, 1f, 0f, 0f)
        if (tiltZDeg != 0f) Matrix.rotateM(worldMat, 0, tiltZDeg, 0f, 0f, 1f)

        var draws = 0
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glUniform1i(uIsEmissive, 0)

        // 1. Soft dark contact shadow decal when resting flat on the floor
        if (drawShadow && shadowQuadVbo != 0 && abs(tiltXDeg) < 4.5f && abs(tiltZDeg) < 4.5f) {
            val sTex = textures[FurnitureTexId.CONTACT_SHADOW] ?: 0
            if (sTex != 0) {
                System.arraycopy(worldMat, 0, shadowMat, 0, 16)
                Matrix.scaleM(shadowMat, 0, def.shadowRadiusX, 1f, def.shadowRadiusZ)
                GLES30.glUniformMatrix4fv(uModel, 1, false, shadowMat, 0)
                GLES30.glUniform1i(uUseSolidColor, 0)
                GLES30.glUniform1f(uAlpha, if (id == FurnitureModelId.CAMP_MAT) 0.42f else 0.48f)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sTex)
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDepthMask(false)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shadowQuadVbo)
                bindAttrs(strideBytes)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
                GLES30.glDepthMask(true)
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glUniform1f(uAlpha, 1f)
                draws++
            }
        }

        // 2. Main flat-shaded parts
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        for (i in def.parts.indices) {
            val p = def.parts[i]
            if (p.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE)
            if (p.texId != null) {
                GLES30.glUniform1i(uUseSolidColor, 0)
                val tid = textures[p.texId] ?: 0
                if (tid != 0) GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
            } else {
                GLES30.glUniform1i(uUseSolidColor, if (p.useSpecular) 2 else 1)
                GLES30.glUniform3f(uSolidColor, p.r, p.g, p.b)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
            bindAttrs(strideBytes)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
            if (p.doubleSided) GLES30.glEnable(GLES30.GL_CULL_FACE)
            draws++
        }

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        return draws
    }

    /**
     * Convenience entry point sharing the single cached CHAIR_SEAT GPU mesh across
     * Level 0 rooms, Level 1 settlements, and Level 1 modular offices without duplicate VBOs.
     */
    fun drawChair(
        x: Float,
        yOffset: Float,
        z: Float,
        rotYDeg: Float,
        uModel: Int,
        uIsGlitch: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int = drawModel(
        id = FurnitureModelId.CHAIR_SEAT,
        x = x,
        y = yOffset,
        z = z,
        rotYDeg = rotYDeg,
        tiltXDeg = 0f,
        tiltZDeg = 0f,
        drawShadow = true,
        uModel = uModel,
        uIsGlitch = uIsGlitch,
        uIsEmissive = uIsEmissive,
        uUseSolidColor = uUseSolidColor,
        uSolidColor = uSolidColor,
        uAlpha = uAlpha,
        strideBytes = strideBytes
    )

    private fun uploadCpuDef(def: CpuModelDef): GpuModelDef {
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        val parts = ArrayList<GpuPart>(def.parts.size)
        var tris = 0
        for (cp in def.parts) {
            val vCount = cp.vertices.size / stride
            if (vCount <= 0) continue
            tris += vCount / 3
            parts.add(
                GpuPart(
                    vboId = uploadVbo(cp.vertices),
                    vertexCount = vCount,
                    r = cp.color[0],
                    g = cp.color[1],
                    b = cp.color[2],
                    useSpecular = cp.useSpecular,
                    texId = cp.texId,
                    doubleSided = cp.doubleSided
                )
            )
        }
        return GpuModelDef(parts, def.shadowRadiusX, def.shadowRadiusZ, tris)
    }

    private fun bindAttrs(strideBytes: Int) {
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
    }

    private fun uploadVbo(data: FloatArray): Int {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data)
        fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    private fun uploadBitmap(bmp: Bitmap, mipmap: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(
            GLES30.GL_TEXTURE_2D,
            GLES30.GL_TEXTURE_MIN_FILTER,
            if (mipmap) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        if (mipmap) GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return texId
    }

    /** Lightweight 128x128 aged medium-brown wood plank micro-texture for CAMP_TABLE top boards. */
    private fun createWoodPlankBitmap(): Bitmap {
        val w = 128
        val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val plankColors = intArrayOf(
            Color.rgb(0x85, 0x5E, 0x3A),
            Color.rgb(0x79, 0x54, 0x33),
            Color.rgb(0x81, 0x5B, 0x38),
            Color.rgb(0x72, 0x4F, 0x30)
        )
        val plankH = h / 4f
        for (i in 0 until 4) {
            val y0 = i * plankH
            p.color = plankColors[i]
            c.drawRect(0f, y0, w.toFloat(), y0 + plankH, p)

            // Subtle longitudinal wood grain lines
            p.color = Color.argb(30, 0x3E, 0x26, 0x13)
            c.drawRect(0f, y0 + 5f, w.toFloat(), y0 + 7f, p)
            c.drawRect(0f, y0 + 15f, w.toFloat(), y0 + 16.5f, p)
            c.drawRect(0f, y0 + 23f, w.toFloat(), y0 + 24.5f, p)

            p.color = Color.argb(20, 0xB8, 0x8A, 0x5B)
            c.drawRect(0f, y0 + 10f, w.toFloat(), y0 + 12f, p)

            // Crisp dark bevel groove between adjacent planks
            p.color = Color.argb(145, 0x36, 0x22, 0x12)
            c.drawRect(0f, y0, w.toFloat(), y0 + 2.2f, p)
        }
        p.color = Color.argb(145, 0x36, 0x22, 0x12)
        c.drawRect(0f, h - 2f, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    /** Soft 64x64 radial floor contact shadow decal. */
    private fun createContactShadowBitmap(): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            s * 0.5f, s * 0.5f, s * 0.48f,
            intArrayOf(0xAA000000.toInt(), 0x54000000, 0x00000000),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
        return bmp
    }

    // =========================================================================
    // Pure-CPU Flat-Shaded Low-Poly Builders (unit-testable without GL context)
    // =========================================================================

    companion object {

        private fun hex(rgb: Int): FloatArray = floatArrayOf(
            ((rgb shr 16) and 0xFF) / 255f,
            ((rgb shr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f
        )

        // Exact reference palettes
        private val WOOD_PLINTH = hex(0x563B25)

        private val SOFA_CANVAS_LIGHT = hex(0xA09567)
        private val SOFA_CANVAS_MID = hex(0x8E8359)
        private val SOFA_CANVAS_DARK = hex(0x7C724B)

        private val ARMCHAIR_LEATHER_LIGHT = hex(0x8F583B)
        private val ARMCHAIR_LEATHER_MID = hex(0x7E4B32)
        private val ARMCHAIR_LEATHER_DARK = hex(0x6E412A)

        private val CHAIR_STEEL = hex(0x45494C)
        private val CHAIR_MOUNT_DARK = hex(0x2F3235)
        private val RUBBER_DARK = hex(0x242628)
        private val CHAIR_VINYL_LIGHT = hex(0x6F6A4F)

        private val GURNEY_STEEL = hex(0x585E59)
        private val GURNEY_STEEL_LT = hex(0x727874)
        private val GURNEY_RUST = hex(0x7D4D33)
        private val GURNEY_RUBBER = hex(0x282A2C)
        private val GURNEY_VINYL_LIGHT = hex(0x5C7C73)
        private val GURNEY_STRAP = hex(0x3B3C3A)

        private val TABLE_WOOD_MID = hex(0x855E3A)
        private val TABLE_STEEL = hex(0x4B4F52)
        private val TABLE_RUST = hex(0x745038)
        private val TABLE_CANVAS = hex(0x8E8465)
        private val TABLE_CANVAS_DARK = hex(0x776E52)

        private val MAT_CANVAS_LIGHT = hex(0x8E8464)
        private val MAT_CANVAS_DARK = hex(0x72694E)
        private val MAT_RUBBER = hex(0x383B3D)
        private val PILLOW_CREAM = hex(0xD4CEC0)
        private val STRAP_NYLON = hex(0x2E3133)
        private val BUCKLE_DARK = hex(0x202224)

        fun buildCpuStats(id: FurnitureModelId): CpuFurnitureStats {
            val def = buildModelCpu(id)
            val stride = MeshBuilder.FLOATS_PER_VERTEX
            var tris = 0
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var invalidNormals = 0

            for (p in def.parts) {
                val src = p.vertices
                val vCount = src.size / stride
                tris += vCount / 3
                var i = 0
                while (i < src.size) {
                    val x = src[i]; val y = src[i + 1]; val z = src[i + 2]
                    val nx = src[i + 3]; val ny = src[i + 4]; val nz = src[i + 5]
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                    if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
                    val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                    if (!nLen.isFinite() || abs(nLen - 1f) > 0.02f) invalidNormals++
                    i += stride
                }
            }
            return CpuFurnitureStats(
                id = id,
                triangleCount = tris,
                minX = if (minX.isFinite()) minX else 0f,
                maxX = if (maxX.isFinite()) maxX else 0f,
                minY = if (minY.isFinite()) minY else 0f,
                maxY = if (maxY.isFinite()) maxY else 0f,
                minZ = if (minZ.isFinite()) minZ else 0f,
                maxZ = if (maxZ.isFinite()) maxZ else 0f,
                partCount = def.parts.size,
                invalidNormalCount = invalidNormals
            )
        }

        internal fun buildModelCpu(id: FurnitureModelId): CpuModelDef {
            val raw = when (id) {
                FurnitureModelId.SOFA_SEAT -> buildSofaSeat()
                FurnitureModelId.ARMCHAIR_SEAT -> buildArmchairSeat()
                FurnitureModelId.CHAIR_SEAT -> buildChairSeat()
                FurnitureModelId.GURNEY -> buildGurney()
                FurnitureModelId.CAMP_TABLE -> buildCampTable()
                FurnitureModelId.CAMP_MAT -> buildCampMat()
            }
            return normalizeMinY(raw)
        }

        private fun normalizeMinY(def: CpuModelDef): CpuModelDef {
            val stride = MeshBuilder.FLOATS_PER_VERTEX
            var minY = Float.POSITIVE_INFINITY
            for (p in def.parts) {
                var i = 1
                while (i < p.vertices.size) {
                    if (p.vertices[i] < minY) minY = p.vertices[i]
                    i += stride
                }
            }
            if (!minY.isFinite() || abs(minY) < 1e-6f) return def
            for (p in def.parts) {
                var i = 1
                while (i < p.vertices.size) {
                    p.vertices[i] -= minY
                    i += stride
                }
            }
            return def
        }

        // ---------------------------------------------------------------------
        // 1. SOFA_SEAT — 3-seat dusty mustard-olive canvas sofa (back -Z, front +Z)
        // ---------------------------------------------------------------------
        private fun buildSofaSeat(): CpuModelDef {
            val p = PartMap()
            val halfW = 0.82f // 1.64m wide
            val halfD = 0.40f // 0.80m deep
            val legH = 0.11f
            val plinthTop = 0.155f
            val armW = 0.15f
            val armTop = 0.56f
            val deckTop = 0.28f

            // 4 short tapered splayed dark wood legs grounded at y = 0.0
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    val tx = sx * (halfW - 0.10f)
                    val tz = sz * (halfD - 0.085f)
                    val bx = tx + sx * 0.028f
                    val bz = tz + sz * 0.022f
                    p.splayedLeg(WOOD_PLINTH, bx, bz, tx, tz, 0f, legH, 0.028f, 0.044f)
                }
            }

            // Dark wood plinth frame
            p.box(WOOD_PLINTH, -halfW + 0.02f, legH, -halfD + 0.02f, halfW - 0.02f, plinthTop, halfD - 0.02f, 0.94f, 0.88f, 0.72f)

            // Upholstered lower base deck/apron between armrests
            val innerW = halfW - armW
            p.box(SOFA_CANVAS_MID, -innerW, plinthTop, -halfD + 0.04f, innerW, deckTop, halfD - 0.03f, 0.90f, 0.88f, 0.74f)

            // Rear outer reclined back shell (-Z, stays flush within 0.80m collider so wall-hugging sofas never clip)
            p.reclinedSlab(SOFA_CANVAS_DARK, -halfW + 0.04f, halfW - 0.04f, plinthTop, 0.73f, -0.295f, 0.065f, 9f)

            // 2 wide square beveled armrests
            p.beveledArmrest(SOFA_CANVAS_MID, -halfW, plinthTop, -halfD + 0.02f, -innerW, armTop, halfD - 0.01f, 0.026f, outerLeft = true)
            p.beveledArmrest(SOFA_CANVAS_MID, innerW, plinthTop, -halfD + 0.02f, halfW, armTop, halfD - 0.01f, 0.026f, outerLeft = false)

            // 3 square seat cushions with slight center sag & subtle tonal variation
            val gap = 0.012f
            val cushW = (innerW * 2f - gap * 4f) / 3f
            for (ci in 0 until 3) {
                val cx0 = -innerW + gap + ci * (cushW + gap)
                val cx1 = cx0 + cushW
                val col = if (ci == 1) SOFA_CANVAS_LIGHT else SOFA_CANVAS_MID
                p.facetedSeatCushion(
                    col = col,
                    x0 = cx0, y0 = deckTop, z0 = -0.22f,
                    x1 = cx1, y1 = 0.445f, z1 = halfD,
                    bevel = 0.032f,
                    sagY = 0.017f,
                    aoSeed = ci
                )
            }

            // 3 slightly reclined backrest cushions matching the 3 seats
            for (ci in 0 until 3) {
                val cx0 = -innerW + gap + ci * (cushW + gap)
                val cx1 = cx0 + cushW
                val col = if (ci == 1) SOFA_CANVAS_LIGHT else SOFA_CANVAS_MID
                p.facetedBackCushion(
                    col = col,
                    x0 = cx0, x1 = cx1,
                    yBottom = 0.425f, height = 0.455f,
                    zBackCenter = -0.21f, thickness = 0.160f,
                    reclineDeg = 13f,
                    bevel = 0.032f,
                    aoSeed = ci + 3
                )
            }

            return CpuModelDef(p.build(), shadowRadiusX = halfW * 1.12f, shadowRadiusZ = halfD * 1.24f)
        }

        // ---------------------------------------------------------------------
        // 2. ARMCHAIR_SEAT — Single worn terracotta-brown leather armchair (back -Z, front +Z)
        // ---------------------------------------------------------------------
        private fun buildArmchairSeat(): CpuModelDef {
            val p = PartMap()
            val halfW = 0.45f // 0.90m wide
            val halfD = 0.39f // 0.78m deep
            val legH = 0.11f
            val plinthTop = 0.155f
            val armW = 0.145f
            val armTop = 0.55f
            val deckTop = 0.27f

            // 4 short tapered splayed dark wood legs grounded at y = 0.0
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    val tx = sx * (halfW - 0.085f)
                    val tz = sz * (halfD - 0.085f)
                    val bx = tx + sx * 0.025f
                    val bz = tz + sz * 0.020f
                    p.splayedLeg(WOOD_PLINTH, bx, bz, tx, tz, 0f, legH, 0.028f, 0.044f)
                }
            }

            // Dark wood plinth frame
            p.box(WOOD_PLINTH, -halfW + 0.018f, legH, -halfD + 0.018f, halfW - 0.018f, plinthTop, halfD - 0.018f, 0.94f, 0.88f, 0.72f)

            // Upholstered lower base apron
            val innerW = halfW - armW
            p.box(ARMCHAIR_LEATHER_MID, -innerW, plinthTop, -halfD + 0.04f, innerW, deckTop, halfD - 0.03f, 0.92f, 0.88f, 0.74f, spec = true)

            // Rear outer reclined backrest frame (-Z, flush within 0.78m collider)
            p.reclinedSlab(ARMCHAIR_LEATHER_DARK, -halfW + 0.035f, halfW - 0.035f, plinthTop, 0.72f, -0.285f, 0.065f, 9f, spec = true)

            // 2 wide beveled armrests
            p.beveledArmrest(ARMCHAIR_LEATHER_MID, -halfW, plinthTop, -halfD + 0.02f, -innerW, armTop, halfD - 0.01f, 0.026f, outerLeft = true, spec = true)
            p.beveledArmrest(ARMCHAIR_LEATHER_MID, innerW, plinthTop, -halfD + 0.02f, halfW, armTop, halfD - 0.01f, 0.026f, outerLeft = false, spec = true)

            // 1 thick faceted seat cushion with subtle center sag & leather sheen
            p.facetedSeatCushion(
                col = ARMCHAIR_LEATHER_LIGHT,
                x0 = -innerW + 0.01f, y0 = deckTop, z0 = -0.21f,
                x1 = innerW - 0.01f, y1 = 0.445f, z1 = halfD,
                bevel = 0.036f,
                sagY = 0.018f,
                aoSeed = 1,
                spec = true
            )

            // 1 thick reclined backrest cushion
            p.facetedBackCushion(
                col = ARMCHAIR_LEATHER_LIGHT,
                x0 = -innerW + 0.012f, x1 = innerW - 0.012f,
                yBottom = 0.42f, height = 0.46f,
                zBackCenter = -0.20f, thickness = 0.165f,
                reclineDeg = 13f,
                bevel = 0.036f,
                aoSeed = 4,
                spec = true
            )

            return CpuModelDef(p.build(), shadowRadiusX = halfW * 1.18f, shadowRadiusZ = halfD * 1.24f)
        }

        // ---------------------------------------------------------------------
        // 3. CHAIR_SEAT / CHAIR — Institutional tubular steel & olive-brown vinyl chair
        //    Shared across Level 0, Level 1 settlements, and Level 1 modular offices.
        // ---------------------------------------------------------------------
        private fun buildChairSeat(): CpuModelDef {
            val p = PartMap()
            val tube = 0.028f
            val legX = 0.205f
            val frontFootZ = 0.195f
            val backFootZ = -0.225f
            val kneeY = 0.345f
            val railY = 0.392f

            // 4 flat dark rubber foot caps strictly on y = 0.0
            for (sx in floatArrayOf(-1f, 1f)) {
                val fx = sx * legX
                p.splayedLeg(RUBBER_DARK, fx, frontFootZ, fx, frontFootZ - 0.004f, 0f, 0.034f, 0.022f, 0.019f)
                p.splayedLeg(RUBBER_DARK, fx, backFootZ, fx, backFootZ + 0.010f, 0f, 0.034f, 0.022f, 0.019f)
            }

            // 4 tubular steel legs with clean bent under-seat shoulder curves
            for (sx in floatArrayOf(-1f, 1f)) {
                val fx = sx * legX
                // Front leg shaft (slight forward splay) + curved top bend into under-seat rail
                p.beam(CHAIR_STEEL, fx, 0.030f, frontFootZ, fx, kneeY, 0.172f, tube, tube, spec = true, capEnds = false)
                p.beam(CHAIR_STEEL, fx, kneeY, 0.172f, fx, railY, 0.125f, tube, tube, spec = true, capEnds = true)

                // Rear leg shaft (swept backward matching profile view) + curved top bend into under-seat rail
                p.beam(CHAIR_STEEL, fx, 0.030f, backFootZ, fx, kneeY, -0.142f, tube, tube, spec = true, capEnds = false)
                p.beam(CHAIR_STEEL, fx, kneeY, -0.142f, fx, railY, -0.095f, tube, tube, spec = true, capEnds = true)

                // Under-seat side horizontal tube rail
                p.beam(CHAIR_STEEL, fx, railY, -0.135f, fx, railY, 0.155f, tube, tube, spec = true, capEnds = false)

                // Welded double side stretchers (matches profile view of Silla.jpeg)
                p.beam(CHAIR_STEEL, fx, 0.170f, -0.192f, fx, 0.170f, 0.184f, 0.022f, 0.022f, spec = true, capEnds = false)
                p.beam(CHAIR_STEEL, fx, 0.225f, -0.178f, fx, 0.225f, 0.180f, 0.020f, 0.020f, spec = true, capEnds = false)
            }

            // Under-seat front & rear horizontal frame rails + central lower H-crossbar
            p.beam(CHAIR_STEEL, -legX, railY, 0.148f, legX, railY, 0.148f, 0.024f, 0.024f, spec = true, capEnds = false)
            p.beam(CHAIR_STEEL, -legX, railY, -0.140f, legX, railY, -0.140f, 0.024f, 0.024f, spec = true, capEnds = false)
            p.beam(CHAIR_STEEL, -legX, 0.170f, -0.020f, legX, 0.170f, -0.020f, 0.022f, 0.022f, spec = true, capEnds = false)

            // 2 rear curved backrest uprights + dark steel rear mounting plates flush behind backrest
            for (sx in floatArrayOf(-1f, 1f)) {
                val ux = sx * 0.158f
                p.beam(CHAIR_STEEL, ux, railY, -0.140f, ux, 0.455f, -0.208f, 0.026f, 0.024f, spec = true, capEnds = true)
                p.beam(CHAIR_STEEL, ux, 0.455f, -0.208f, ux, 0.820f, -0.273f, 0.024f, 0.024f, spec = true, capEnds = true)
                // Dark mounting plate flush on the back of the backrest cushion
                p.reclinedSlab(CHAIR_MOUNT_DARK, ux - 0.026f, ux + 0.026f, 0.625f, 0.785f, -0.240f, 0.018f, 10f, spec = true)
            }

            // Padded faceted olive-brown vinyl seat cushion (top at y = 0.476m)
            p.facetedSeatCushion(
                col = CHAIR_VINYL_LIGHT,
                x0 = -0.225f, y0 = 0.404f, z0 = -0.200f,
                x1 = 0.225f, y1 = 0.476f, z1 = 0.220f,
                bevel = 0.026f,
                sagY = -0.006f, // subtle plush crown
                aoSeed = 2,
                spec = true
            )

            // Rectangular slightly reclined olive-brown vinyl backrest cushion
            p.facetedBackCushion(
                col = CHAIR_VINYL_LIGHT,
                x0 = -0.212f, x1 = 0.212f,
                yBottom = 0.600f, height = 0.255f,
                zBackCenter = -0.198f, thickness = 0.068f,
                reclineDeg = 10f,
                bevel = 0.024f,
                aoSeed = 5,
                spec = true
            )

            return CpuModelDef(p.build(), shadowRadiusX = 0.30f, shadowRadiusZ = 0.31f)
        }

        // ---------------------------------------------------------------------
        // 4. GURNEY — Wheeled Level 1 clinical rolling stretcher (length along X, head -X)
        // ---------------------------------------------------------------------
        private fun buildGurney(): CpuModelDef {
            val p = PartMap()
            val legX = 0.65f
            val legZ = 0.31f
            val wheelR = 0.070f
            val forkTopY = 0.165f
            val lowRailY = 0.215f
            val deckY = 0.640f
            val deckTopY = 0.665f
            val tube = 0.032f

            // 4 faceted caster wheels (6-sided, grounded at exact minY = 0.0) + caster fork housings
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    val wx = sx * legX
                    val wz = sz * legZ
                    p.wheelRollX(GURNEY_RUBBER, wx, wheelR, wz, wheelR, 0.040f, sides = 6)
                    // Open-ended tubular caster fork bracket (top/bottom tucked cleanly into leg & axle)
                    p.beam(GURNEY_STEEL_LT, wx, wheelR - 0.01f, wz, wx, forkTopY, wz, 0.062f, 0.058f, spec = true, capEnds = false)
                }
            }

            // 4 vertical corner posts
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    p.beam(GURNEY_STEEL, sx * legX, forkTopY, sz * legZ, sx * legX, deckY, sz * legZ, tube, tube, spec = true, capEnds = false)
                }
            }

            // Lower perimeter chassis rails
            p.beam(GURNEY_STEEL, -legX, lowRailY, -legZ, legX, lowRailY, -legZ, 0.028f, 0.028f, spec = true, capEnds = false)
            p.beam(GURNEY_STEEL, -legX, lowRailY, legZ, legX, lowRailY, legZ, 0.028f, 0.028f, spec = true, capEnds = false)
            p.beam(GURNEY_STEEL, -legX, lowRailY, -legZ, -legX, lowRailY, legZ, 0.028f, 0.028f, spec = true, capEnds = false)
            p.beam(GURNEY_STEEL, legX, lowRailY, -legZ, legX, lowRailY, legZ, 0.028f, 0.028f, spec = true, capEnds = false)

            // Lower slatted tray (5 metal slats spanning Z inside lower frame)
            for (si in 0 until 5) {
                val sxPos = -0.48f + si * 0.24f
                p.slat(GURNEY_STEEL, sxPos - 0.042f, lowRailY - 0.010f, -legZ + 0.02f, sxPos + 0.042f, lowRailY + 0.008f, legZ - 0.02f, spec = true)
            }

            // Central X-scissor support frame on both long sides + center tie bar
            for (sz in floatArrayOf(-1f, 1f)) {
                val z = sz * legZ
                p.beam(GURNEY_STEEL, -legX + 0.03f, lowRailY + 0.01f, z, legX - 0.03f, deckY - 0.01f, z, 0.026f, 0.026f, spec = true, capEnds = false)
                p.beam(GURNEY_STEEL, -legX + 0.03f, deckY - 0.01f, z, legX - 0.03f, lowRailY + 0.01f, z, 0.026f, 0.026f, spec = true, capEnds = false)
            }
            p.beam(GURNEY_RUST, 0f, (lowRailY + deckY) * 0.5f, -legZ - 0.015f, 0f, (lowRailY + deckY) * 0.5f, legZ + 0.015f, 0.028f, 0.028f, capEnds = false)

            // Upper deck perimeter frame extending to rear push bar (-X) & front bumper (+X)
            val deckX0 = -0.90f
            val deckX1 = 0.88f
            val deckZ = 0.365f
            p.beam(GURNEY_STEEL, deckX0, deckY, -deckZ, deckX1, deckY, -deckZ, 0.034f, 0.034f, spec = true, capEnds = false)
            p.beam(GURNEY_STEEL, deckX0, deckY, deckZ, deckX1, deckY, deckZ, 0.034f, 0.034f, spec = true, capEnds = false)
            p.beam(GURNEY_STEEL, deckX0, deckY, -deckZ, deckX0, deckY, deckZ, 0.034f, 0.034f, spec = true, capEnds = false) // rear push handle bar
            p.beam(GURNEY_STEEL, deckX1, deckY, -deckZ, deckX1, deckY, deckZ, 0.034f, 0.034f, spec = true, capEnds = false) // front bumper bar

            // Subtle rust wear sleeves at 2 joints (matching weathered olive-steel look)
            p.box(GURNEY_RUST, -legX - 0.026f, deckY - 0.026f, -deckZ - 0.022f, -legX + 0.06f, deckY + 0.024f, -deckZ + 0.022f, 0.90f, 0.84f, 0.72f, includeBottom = false)
            p.box(GURNEY_RUST, legX - 0.06f, lowRailY - 0.022f, legZ - 0.022f, legX + 0.026f, lowRailY + 0.022f, legZ + 0.022f, 0.90f, 0.84f, 0.72f, includeBottom = false)

            // Raised lateral safety guardrails on both long sides (z = ±0.372)
            for (sz in floatArrayOf(-1f, 1f)) {
                val gz = sz * 0.372f
                p.beam(GURNEY_STEEL_LT, -0.34f, 0.895f, gz, 0.36f, 0.895f, gz, 0.022f, 0.022f, spec = true, capEnds = false)
                p.beam(GURNEY_STEEL_LT, -0.33f, deckTopY, gz, -0.33f, 0.895f, gz, 0.022f, 0.022f, spec = true, capEnds = false)
                p.beam(GURNEY_STEEL_LT, 0.35f, deckTopY, gz, 0.35f, 0.895f, gz, 0.022f, 0.022f, spec = true, capEnds = false)
                p.beam(GURNEY_STEEL, -0.33f, 0.780f, gz, 0.35f, 0.780f, gz, 0.016f, 0.016f, spec = true, capEnds = false)
            }

            // Main flat clinical sage-green vinyl mattress section (x in [-0.34..+0.83])
            p.facetedSeatCushion(
                col = GURNEY_VINYL_LIGHT,
                x0 = -0.34f, y0 = deckTopY, z0 = -0.335f,
                x1 = 0.83f, y1 = 0.765f, z1 = 0.335f,
                bevel = 0.026f,
                sagY = -0.004f,
                aoSeed = 0,
                spec = true,
                includeBottom = false
            )

            // Raised inclined headboard mattress section (~27° up toward -X) + 2 diagonal prop struts
            p.inclinedGurneyHead(
                col = GURNEY_VINYL_LIGHT,
                hingeX = -0.34f, hingeY = deckTopY,
                length = 0.56f, halfWidth = 0.330f, thickness = 0.095f,
                tiltDeg = 27f,
                spec = true
            )
            for (sz in floatArrayOf(-1f, 1f)) {
                p.beam(GURNEY_STEEL, -0.66f, deckTopY, sz * 0.22f, -0.78f, 0.888f, sz * 0.22f, 0.018f, 0.018f, spec = true, capEnds = false)
            }

            // 2 charcoal canvas restraint straps with simple brushed metal buckles across center
            for (sxPos in floatArrayOf(-0.08f, 0.34f)) {
                val hw = 0.042f
                p.topStrap(GURNEY_STRAP, sxPos - hw, sxPos + hw, deckTopY + 0.004f, 0.771f, 0.342f)
                p.box(GURNEY_STEEL_LT, sxPos - 0.046f, 0.771f, -0.048f, sxPos + 0.046f, 0.787f, 0.048f, 0.96f, 0.88f, 0.75f, spec = true, includeBottom = false)
            }

            return CpuModelDef(p.build(), shadowRadiusX = 0.98f, shadowRadiusZ = 0.48f)
        }

        // ---------------------------------------------------------------------
        // 5. CAMP_TABLE — Folding wooden plank camp table (Level 1)
        //    Completely flat uncluttered top at y = 0.82m for loot/notes without clipping.
        // ---------------------------------------------------------------------
        private fun buildCampTable(): CpuModelDef {
            val p = PartMap()
            val halfW = 0.88f // 1.76m wide
            val halfD = 0.42f // 0.84m deep
            val topY = 0.820f
            val rimBotY = 0.765f
            val rimW = 0.044f
            val legX = 0.785f
            val legZ = 0.345f
            val shelfY = 0.245f

            // Flat wood plank tabletop (2 folding halves divided by center hinge strip, textured with 128px wood planks)
            val deckBotY = 0.782f
            p.texturedTopSlab(FurnitureTexId.WOOD_PLANK, -halfW + rimW, deckBotY, -halfD + rimW, -0.016f, topY, halfD - rimW, 0.98f)
            p.texturedTopSlab(FurnitureTexId.WOOD_PLANK, 0.016f, deckBotY, -halfD + rimW, halfW - rimW, topY, halfD - rimW, 0.94f)

            // Riveted charcoal steel perimeter rim framing both halves (flush top at topY + 0.001f so surface stays clean)
            val rimTopY = topY + 0.001f
            p.box(TABLE_STEEL, -halfW, rimBotY, -halfD, halfW, rimTopY, -halfD + rimW, 0.94f, 0.88f, 0.74f, spec = true)
            p.box(TABLE_STEEL, -halfW, rimBotY, halfD - rimW, halfW, rimTopY, halfD, 0.94f, 0.88f, 0.74f, spec = true)
            p.box(TABLE_STEEL, -halfW, rimBotY, -halfD + rimW, -halfW + rimW, rimTopY, halfD - rimW, 0.94f, 0.88f, 0.74f, spec = true)
            p.box(TABLE_STEEL, halfW - rimW, rimBotY, -halfD + rimW, halfW, rimTopY, halfD - rimW, 0.94f, 0.88f, 0.74f, spec = true)

            // Center folding seam bar + front/back central hinge plates + folding carry handle latch
            p.box(TABLE_STEEL, -0.017f, rimBotY, -halfD + rimW, 0.017f, rimTopY, halfD - rimW, 0.92f, 0.84f, 0.72f, spec = true)
            for (sz in floatArrayOf(-1f, 1f)) {
                val z0 = if (sz > 0) halfD else -halfD - 0.014f
                val z1 = if (sz > 0) halfD + 0.014f else -halfD
                p.box(TABLE_STEEL, -0.095f, rimBotY - 0.014f, z0, 0.095f, rimTopY - 0.010f, z1, 0.92f, 0.86f, 0.74f, spec = true)
            }
            // Side carry latch/handle on front right (+Z, x ~ +0.42)
            p.box(TABLE_STEEL, 0.36f, rimBotY - 0.042f, halfD, 0.48f, rimBotY - 0.022f, halfD + 0.022f, 0.90f, 0.84f, 0.72f, spec = true)
            p.box(TABLE_STEEL, 0.36f, rimBotY - 0.022f, halfD, 0.382f, rimBotY + 0.024f, halfD + 0.020f, 0.90f, 0.84f, 0.72f, spec = true)
            p.box(TABLE_STEEL, 0.458f, rimBotY - 0.022f, halfD, 0.48f, rimBotY + 0.024f, halfD + 0.020f, 0.90f, 0.84f, 0.72f, spec = true)

            // Subtle rust wear patch along rim
            p.box(TABLE_RUST, -0.46f, rimBotY + 0.008f, halfD - 0.004f, -0.22f, rimTopY - 0.008f, halfD + 0.004f, 0.88f, 0.84f, 0.72f, includeBottom = false)

            // 4 tubular corner legs + 4 flat dark rubber foot caps grounded at exact y = 0.0
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    val fx = sx * legX
                    val fz = sz * legZ
                    p.splayedLeg(RUBBER_DARK, fx, fz, fx, fz, 0f, 0.046f, 0.027f, 0.023f)
                    p.beam(TABLE_STEEL, fx, 0.044f, fz, fx, rimBotY + 0.01f, fz, 0.036f, 0.036f, spec = true, capEnds = false)

                    // Diagonal folding locking braces along X and Z
                    p.beam(TABLE_STEEL, fx, 0.545f, fz, fx - sx * 0.22f, rimBotY, fz, 0.022f, 0.022f, spec = true, capEnds = false)
                    p.beam(TABLE_STEEL, fx, 0.565f, fz, fx, rimBotY, fz - sz * 0.16f, 0.022f, 0.022f, spec = true, capEnds = false)
                }
            }

            // Lower end crossbars connecting front & rear legs at shelfY
            p.beam(TABLE_STEEL, -legX, shelfY, -legZ, -legX, shelfY, legZ, 0.030f, 0.030f, spec = true, capEnds = false)
            p.beam(TABLE_STEEL, legX, shelfY, -legZ, legX, shelfY, legZ, 0.030f, 0.030f, spec = true, capEnds = false)

            // Taut olive-sand lower canvas shelf with gentle center dip & 4 corner wrap sleeves
            val shX = legX - 0.02f
            val shZ = legZ - 0.04f
            p.saggingCanvasShelf(TABLE_CANVAS, -shX, shX, -shZ, shZ, shelfY + 0.008f, sagY = 0.028f)
            for (sx in floatArrayOf(-1f, 1f)) {
                for (sz in floatArrayOf(-1f, 1f)) {
                    val wx = sx * legX
                    val wz = sz * (shZ - 0.035f)
                    p.box(TABLE_CANVAS_DARK, wx - 0.026f, shelfY - 0.022f, wz - 0.045f, wx + 0.026f, shelfY + 0.024f, wz + 0.045f, 0.90f, 0.85f, 0.72f)
                }
            }

            return CpuModelDef(p.build(), shadowRadiusX = halfW * 1.12f, shadowRadiusZ = halfD * 1.25f)
        }

        // ---------------------------------------------------------------------
        // 6. CAMP_MAT — Flat 7-rib quilted olive-khaki camp mat with pillow & straps
        //    Length 1.88m along X (head -X, foot +X), width 0.86m along Z, thickness 0.046m.
        // ---------------------------------------------------------------------
        private fun buildCampMat(): CpuModelDef {
            val p = PartMap()
            val halfL = 0.94f // 1.88m long
            val halfW = 0.43f // 0.86m wide
            val baseH = 0.012f
            val ribPeakY = 0.046f
            val ribValleyY = 0.016f

            // Flat dark charcoal rubber bottom border (all 4 corners flat on minY = 0.0)
            p.box(MAT_RUBBER, -halfL, 0f, -halfW, halfL, baseH, halfW, 0.86f, 0.80f, 0.70f)

            // 7 quilted transverse padded canvas ribs across length (head & foot outer edges taper flush to baseH)
            val innerL0 = -halfL + 0.022f
            val innerL1 = halfL - 0.022f
            val ribW = (innerL1 - innerL0) / 7f
            val innerHalfW = halfW - 0.022f
            for (ri in 0 until 7) {
                val rx0 = innerL0 + ri * ribW
                val rx1 = rx0 + ribW
                val col = if (ri % 2 == 0) MAT_CANVAS_LIGHT else MAT_CANVAS_DARK
                val yLeft = if (ri == 0) baseH else ribValleyY
                val yRight = if (ri == 6) baseH else ribValleyY
                p.quiltedMatRib(col, rx0, rx1, -innerHalfW, innerHalfW, baseH, yLeft, yRight, ribPeakY, ri)
            }

            // Angular low-poly cream pillow (#D4CEC0) at head (-X), matching COT_BED pillow aesthetic
            p.lowPolyPillow(
                col = PILLOW_CREAM,
                x0 = -0.84f, x1 = -0.48f,
                z0 = -0.26f, z1 = 0.26f,
                yBot = 0.034f, yTop = 0.146f
            )

            // 2 flat charcoal nylon straps + plastic buckles resting over foot (+X) end
            for (sz in floatArrayOf(-0.21f, 0.21f)) {
                val hw = 0.036f
                // Section resting on top of the 7th rib
                p.box(STRAP_NYLON, 0.67f, ribPeakY - 0.004f, sz - hw, 0.87f, ribPeakY + 0.006f, sz + hw, 0.90f, 0.82f, 0.72f, includeBottom = false)
                // Sloped drop down the foot bevel to floor level
                p.beam(STRAP_NYLON, 0.865f, ribPeakY + 0.001f, sz, 0.945f, 0.007f, sz, hw * 2f, 0.009f, capEnds = false)
                // Flat strap tail extending cleanly on the floor
                p.box(STRAP_NYLON, 0.940f, 0.002f, sz - hw, 1.045f, 0.011f, sz + hw, 0.88f, 0.82f, 0.70f, includeBottom = false)
                // Plastic buckle clasp on flat strap end
                p.box(BUCKLE_DARK, 0.955f, 0.002f, sz - hw - 0.009f, 1.022f, 0.018f, sz + hw + 0.009f, 0.92f, 0.84f, 0.72f, includeBottom = false)
            }

            return CpuModelDef(p.build(), shadowRadiusX = halfL * 1.08f, shadowRadiusZ = halfW * 1.12f)
        }

        // =====================================================================
        // Flat-Shaded Geometry Primitive Buffer (strict CCW outward face normals)
        // =====================================================================

        private class FlatBuf(initialFloats: Int = 512) {
            private var data = FloatArray(initialFloats)
            var size = 0

            private fun ensure(extra: Int) {
                if (size + extra > data.size) {
                    var cap = data.size * 2
                    while (cap < size + extra) cap *= 2
                    data = data.copyOf(cap)
                }
            }

            private fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
                ensure(MeshBuilder.FLOATS_PER_VERTEX)
                data[size++] = x; data[size++] = y; data[size++] = z
                data[size++] = nx; data[size++] = ny; data[size++] = nz
                data[size++] = u; data[size++] = v; data[size++] = ao
            }

            fun triOut(
                ax: Float, ay: Float, az: Float,
                bx: Float, by: Float, bz: Float,
                cx: Float, cy: Float, cz: Float,
                ox: Float, oy: Float, oz: Float,
                ao: Float = 0.94f,
                ua: Float = 0f, va: Float = 0f,
                ub: Float = 1f, vb: Float = 0f,
                uc: Float = 1f, vc: Float = 1f
            ) {
                val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
                val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
                var nx = e1y * e2z - e1z * e2y
                var ny = e1z * e2x - e1x * e2z
                var nz = e1x * e2y - e1y * e2x
                val flip = (nx * ox + ny * oy + nz * oz) < 0f
                if (flip) {
                    nx = -nx; ny = -ny; nz = -nz
                }
                val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= len; ny /= len; nz /= len
                val clampedAo = ao.coerceIn(0.60f, 1.0f)
                v(ax, ay, az, nx, ny, nz, ua, va, clampedAo)
                if (flip) {
                    v(cx, cy, cz, nx, ny, nz, uc, vc, clampedAo)
                    v(bx, by, bz, nx, ny, nz, ub, vb, clampedAo)
                } else {
                    v(bx, by, bz, nx, ny, nz, ub, vb, clampedAo)
                    v(cx, cy, cz, nx, ny, nz, uc, vc, clampedAo)
                }
            }

            fun quadOut(
                ax: Float, ay: Float, az: Float,
                bx: Float, by: Float, bz: Float,
                cx: Float, cy: Float, cz: Float,
                dx: Float, dy: Float, dz: Float,
                ox: Float, oy: Float, oz: Float,
                ao: Float = 0.94f,
                u0: Float = 0f, v0: Float = 0f,
                u1: Float = 1f, v1: Float = 1f
            ) {
                triOut(ax, ay, az, bx, by, bz, cx, cy, cz, ox, oy, oz, ao, u0, v1, u1, v1, u1, v0)
                triOut(ax, ay, az, cx, cy, cz, dx, dy, dz, ox, oy, oz, ao * 0.97f, u0, v1, u1, v0, u0, v0)
            }

            fun box(
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                aoTop: Float = 0.96f,
                aoSide: Float = 0.90f,
                aoBot: Float = 0.74f,
                includeBottom: Boolean = true
            ) {
                quadOut(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, aoSide)
                quadOut(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, aoSide * 0.95f)
                quadOut(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, aoSide * 0.97f)
                quadOut(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, aoSide * 0.93f)
                quadOut(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, aoTop)
                if (includeBottom) {
                    quadOut(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, aoBot)
                }
            }

            fun slat(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
                quadOut(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, 0.92f)
                quadOut(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, 0.84f)
                quadOut(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, 0.84f)
            }

            fun splayedLeg(bx: Float, bz: Float, tx: Float, tz: Float, y0: Float, y1: Float, rBot: Float, rTop: Float) {
                quadOut(bx - rBot, y0, bz + rBot, bx + rBot, y0, bz + rBot, tx + rTop, y1, tz + rTop, tx - rTop, y1, tz + rTop, 0f, 0.1f, 1f, 0.90f)
                quadOut(bx + rBot, y0, bz - rBot, bx - rBot, y0, bz - rBot, tx - rTop, y1, tz - rTop, tx + rTop, y1, tz - rTop, 0f, 0.1f, -1f, 0.84f)
                quadOut(bx + rBot, y0, bz + rBot, bx + rBot, y0, bz - rBot, tx + rTop, y1, tz - rTop, tx + rTop, y1, tz + rTop, 1f, 0.1f, 0f, 0.88f)
                quadOut(bx - rBot, y0, bz - rBot, bx - rBot, y0, bz + rBot, tx - rTop, y1, tz + rTop, tx - rTop, y1, tz - rTop, -1f, 0.1f, 0f, 0.84f)
                quadOut(bx - rBot, y0, bz - rBot, bx + rBot, y0, bz - rBot, bx + rBot, y0, bz + rBot, bx - rBot, y0, bz + rBot, 0f, -1f, 0f, 0.72f)
            }

            fun beam(
                ax: Float, ay: Float, az: Float,
                bx: Float, by: Float, bz: Float,
                thickA: Float, thickB: Float,
                capEnds: Boolean = true
            ) {
                val dx = bx - ax; val dy = by - ay; val dz = bz - az
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
                val tx = dx / len; val ty = dy / len; val tz = dz / len
                val ux = if (abs(ty) > 0.9f) 1f else 0f
                val uy = if (abs(ty) > 0.9f) 0f else 1f
                var sx = -tz * uy; var sy = tz * ux; var sz = tx * uy - ty * ux
                val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f)
                sx /= sl; sy /= sl; sz /= sl
                val rx = sy * tz - sz * ty; val ry = sz * tx - sx * tz; val rz = sx * ty - sy * tx
                val ha = thickA * 0.5f; val hb = thickB * 0.5f
                val sxa = sx * ha; val sya = sy * ha; val sza = sz * ha
                val rxb = rx * hb; val ryb = ry * hb; val rzb = rz * hb
                val p0x = ax - sxa - rxb; val p0y = ay - sya - ryb; val p0z = az - sza - rzb
                val p1x = ax + sxa - rxb; val p1y = ay + sya - ryb; val p1z = az + sza - rzb
                val p2x = ax + sxa + rxb; val p2y = ay + sya + ryb; val p2z = az + sza + rzb
                val p3x = ax - sxa + rxb; val p3y = ay - sya + ryb; val p3z = az - sza + rzb
                val q0x = bx - sxa - rxb; val q0y = by - sya - ryb; val q0z = bz - sza - rzb
                val q1x = bx + sxa - rxb; val q1y = by + sya - ryb; val q1z = bz + sza - rzb
                val q2x = bx + sxa + rxb; val q2y = by + sya + ryb; val q2z = bz + sza + rzb
                val q3x = bx - sxa + rxb; val q3y = by - sya + ryb; val q3z = bz - sza + rzb
                quadOut(p0x, p0y, p0z, p1x, p1y, p1z, q1x, q1y, q1z, q0x, q0y, q0z, -rx, -ry, -rz, 0.90f)
                quadOut(p1x, p1y, p1z, p2x, p2y, p2z, q2x, q2y, q2z, q1x, q1y, q1z, sx, sy, sz, 0.94f)
                quadOut(p2x, p2y, p2z, p3x, p3y, p3z, q3x, q3y, q3z, q2x, q2y, q2z, rx, ry, rz, 0.88f)
                quadOut(p3x, p3y, p3z, p0x, p0y, p0z, q0x, q0y, q0z, q3x, q3y, q3z, -sx, -sy, -sz, 0.86f)
                if (capEnds) {
                    val mx = (ax + bx) * 0.5f; val my = (ay + by) * 0.5f; val mz = (az + bz) * 0.5f
                    quadOut(p0x, p0y, p0z, p3x, p3y, p3z, p2x, p2y, p2z, p1x, p1y, p1z, ax - mx, ay - my, az - mz, 0.82f)
                    quadOut(q0x, q0y, q0z, q1x, q1y, q1z, q2x, q2y, q2z, q3x, q3y, q3z, bx - mx, by - my, bz - mz, 0.92f)
                }
            }

            fun reclinedSlab(
                x0: Float, x1: Float,
                yBot: Float, yTop: Float,
                zBaseCenter: Float, thickness: Float,
                reclineDeg: Float
            ) {
                val h = yTop - yBot
                val rad = Math.toRadians(reclineDeg.toDouble())
                val dzShift = (-sin(rad) * h).toFloat()
                val dyTop = (cos(rad) * h).toFloat()
                val ht = thickness * 0.5f
                val bz0 = zBaseCenter - ht; val bz1 = zBaseCenter + ht
                val tz0 = zBaseCenter + dzShift - ht; val tz1 = zBaseCenter + dzShift + ht
                val yt = yBot + dyTop
                quadOut(x0, yBot, bz1, x1, yBot, bz1, x1, yt, tz1, x0, yt, tz1, 0f, 0.2f, 1f, 0.92f)
                quadOut(x1, yBot, bz0, x0, yBot, bz0, x0, yt, tz0, x1, yt, tz0, 0f, -0.2f, -1f, 0.84f)
                quadOut(x1, yBot, bz1, x1, yBot, bz0, x1, yt, tz0, x1, yt, tz1, 1f, 0f, 0f, 0.88f)
                quadOut(x0, yBot, bz0, x0, yBot, bz1, x0, yt, tz1, x0, yt, tz0, -1f, 0f, 0f, 0.86f)
                quadOut(x0, yt, tz1, x1, yt, tz1, x1, yt, tz0, x0, yt, tz0, 0f, 1f, 0f, 0.95f)
                quadOut(x0, yBot, bz0, x1, yBot, bz0, x1, yBot, bz1, x0, yBot, bz1, 0f, -1f, 0f, 0.72f)
            }

            fun beveledArmrest(
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                bevel: Float,
                outerLeft: Boolean
            ) {
                val yShoulder = y1 - bevel
                val bx0 = x0 + bevel; val bx1 = x1 - bevel
                val bz0 = z0 + bevel; val bz1 = z1 - bevel
                // Top flat cap
                quadOut(bx0, y1, bz1, bx1, y1, bz1, bx1, y1, bz0, bx0, y1, bz0, 0f, 1f, 0f, 0.98f)
                // 4 top chamfer bevels
                quadOut(x0, yShoulder, z1, x1, yShoulder, z1, bx1, y1, bz1, bx0, y1, bz1, 0f, 0.7f, 0.7f, 0.95f)
                quadOut(x1, yShoulder, z0, x0, yShoulder, z0, bx0, y1, bz0, bx1, y1, bz0, 0f, 0.7f, -0.7f, 0.88f)
                quadOut(x1, yShoulder, z1, x1, yShoulder, z0, bx1, y1, bz0, bx1, y1, bz1, 0.7f, 0.7f, 0f, 0.93f)
                quadOut(x0, yShoulder, z0, x0, yShoulder, z1, bx0, y1, bz1, bx0, y1, bz0, -0.7f, 0.7f, 0f, 0.91f)
                // Front, rear, inner side walls
                quadOut(x0, y0, z1, x1, y0, z1, x1, yShoulder, z1, x0, yShoulder, z1, 0f, 0f, 1f, 0.92f)
                quadOut(x1, y0, z0, x0, y0, z0, x0, yShoulder, z0, x1, yShoulder, z0, 0f, 0f, -1f, 0.84f)
                // Faceted outer wall (4 triangles meeting at a subtly offset center vertex for low-poly canvas crease)
                val ox = if (outerLeft) x0 else x1
                val onx = if (outerLeft) -1f else 1f
                val mx = ox + onx * 0.008f
                val my = (y0 + yShoulder) * 0.52f
                val mz = (z0 + z1) * 0.48f
                triOut(ox, y0, z0, ox, y0, z1, mx, my, mz, onx, -0.1f, 0f, 0.86f)
                triOut(ox, y0, z1, ox, yShoulder, z1, mx, my, mz, onx, 0f, 0.1f, 0.93f)
                triOut(ox, yShoulder, z1, ox, yShoulder, z0, mx, my, mz, onx, 0.1f, 0f, 0.96f)
                triOut(ox, yShoulder, z0, ox, y0, z0, mx, my, mz, onx, 0f, -0.1f, 0.88f)
                // Inner wall (plain quad)
                val ix = if (outerLeft) x1 else x0
                val inx = -onx
                if (outerLeft) {
                    quadOut(ix, y0, z1, ix, y0, z0, ix, yShoulder, z0, ix, yShoulder, z1, inx, 0f, 0f, 0.86f)
                } else {
                    quadOut(ix, y0, z0, ix, y0, z1, ix, yShoulder, z1, ix, yShoulder, z0, inx, 0f, 0f, 0.86f)
                }
            }

            fun facetedSeatCushion(
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                bevel: Float,
                sagY: Float,
                aoSeed: Int,
                includeBottom: Boolean = true
            ) {
                val ym = y0 + (y1 - y0) * 0.52f
                val tx0 = x0 + bevel; val tx1 = x1 - bevel
                val tz0 = z0 + bevel; val tz1 = z1 - bevel
                val bx0 = x0 + bevel * 0.45f; val bx1 = x1 - bevel * 0.45f
                val bz0 = z0 + bevel * 0.45f; val bz1 = z1 - bevel * 0.45f
                val cx = (x0 + x1) * 0.5f + ((aoSeed % 3) - 1) * 0.015f
                val cz = (z0 + z1) * 0.5f + ((aoSeed % 2) - 0.5f) * 0.015f
                val cy = y1 - sagY

                // 4 faceted top triangles converging at slightly recessed center vertex
                triOut(tx0, y1, tz1, tx1, y1, tz1, cx, cy, cz, 0f, 1f, 0f, 0.99f)
                triOut(tx1, y1, tz1, tx1, y1, tz0, cx, cy, cz, 0f, 1f, 0f, 0.93f)
                triOut(tx1, y1, tz0, tx0, y1, tz0, cx, cy, cz, 0f, 1f, 0f, 0.96f)
                triOut(tx0, y1, tz0, tx0, y1, tz1, cx, cy, cz, 0f, 1f, 0f, 0.90f)

                // Upper bevel shoulders (4 quads)
                quadOut(x0, ym, z1, x1, ym, z1, tx1, y1, tz1, tx0, y1, tz1, 0f, 0.6f, 0.8f, 0.95f)
                quadOut(x1, ym, z0, x0, ym, z0, tx0, y1, tz0, tx1, y1, tz0, 0f, 0.6f, -0.8f, 0.88f)
                quadOut(x1, ym, z1, x1, ym, z0, tx1, y1, tz0, tx1, y1, tz1, 0.8f, 0.6f, 0f, 0.92f)
                quadOut(x0, ym, z0, x0, ym, z1, tx0, y1, tz1, tx0, y1, tz0, -0.8f, 0.6f, 0f, 0.90f)

                // Lower skirt faces (4 quads)
                quadOut(bx0, y0, bz1, bx1, y0, bz1, x1, ym, z1, x0, ym, z1, 0f, -0.3f, 0.95f, 0.86f)
                quadOut(bx1, y0, bz0, bx0, y0, bz0, x0, ym, z0, x1, ym, z0, 0f, -0.3f, -0.95f, 0.80f)
                quadOut(bx1, y0, bz1, bx1, y0, bz0, x1, ym, z0, x1, ym, z1, 0.95f, -0.3f, 0f, 0.84f)
                quadOut(bx0, y0, bz0, bx0, y0, bz1, x0, ym, z1, x0, ym, z0, -0.95f, -0.3f, 0f, 0.82f)

                if (includeBottom) {
                    quadOut(bx0, y0, bz0, bx1, y0, bz0, bx1, y0, bz1, bx0, y0, bz1, 0f, -1f, 0f, 0.72f)
                }
            }

            fun facetedBackCushion(
                x0: Float, x1: Float,
                yBottom: Float, height: Float,
                zBackCenter: Float, thickness: Float,
                reclineDeg: Float,
                bevel: Float,
                aoSeed: Int
            ) {
                val rad = Math.toRadians(reclineDeg.toDouble())
                val cosR = cos(rad).toFloat()
                val sinR = sin(rad).toFloat()
                val halfH = height * 0.5f
                val halfT = thickness * 0.5f
                val cxBase = (x0 + x1) * 0.5f
                val cyBase = yBottom + halfH * cosR
                val czBase = zBackCenter - halfH * sinR

                // Local cushion coords: lx in [-hw..+hw], ly in [-hh..+hh], lz in [-ht..+ht] (+lz is front face)
                fun wx(lx: Float) = cxBase + lx
                fun wy(ly: Float, lz: Float) = cyBase + ly * cosR + lz * sinR
                fun wz(ly: Float, lz: Float) = czBase - ly * sinR + lz * cosR

                val hw = (x1 - x0) * 0.5f
                val ihw = (hw - bevel).coerceAtLeast(0.02f)
                val ihh = (halfH - bevel).coerceAtLeast(0.02f)
                val fz = halfT
                val mz = 0f
                val bz = -halfT
                val cxOff = ((aoSeed % 3) - 1) * 0.015f
                val cyOff = ((aoSeed % 2) - 0.5f) * 0.018f
                val czPlump = fz + 0.014f // subtle plush puff in center

                // 4 faceted front pillow triangles
                triOut(wx(-ihw), wy(-ihh, fz), wz(-ihh, fz), wx(ihw), wy(-ihh, fz), wz(-ihh, fz), wx(cxOff), wy(cyOff, czPlump), wz(cyOff, czPlump), 0f, sinR, cosR, 0.98f)
                triOut(wx(ihw), wy(-ihh, fz), wz(-ihh, fz), wx(ihw), wy(ihh, fz), wz(ihh, fz), wx(cxOff), wy(cyOff, czPlump), wz(cyOff, czPlump), 0f, sinR, cosR, 0.92f)
                triOut(wx(ihw), wy(ihh, fz), wz(ihh, fz), wx(-ihw), wy(ihh, fz), wz(ihh, fz), wx(cxOff), wy(cyOff, czPlump), wz(cyOff, czPlump), 0f, sinR, cosR, 0.96f)
                triOut(wx(-ihw), wy(ihh, fz), wz(ihh, fz), wx(-ihw), wy(-ihh, fz), wz(-ihh, fz), wx(cxOff), wy(cyOff, czPlump), wz(cyOff, czPlump), 0f, sinR, cosR, 0.89f)

                // Front perimeter bevels (mid-belt -> front inset)
                quadOut(wx(-hw), wy(-halfH, mz), wz(-halfH, mz), wx(hw), wy(-halfH, mz), wz(-halfH, mz), wx(ihw), wy(-ihh, fz), wz(-ihh, fz), wx(-ihw), wy(-ihh, fz), wz(-ihh, fz), 0f, -0.7f, 0.7f, 0.88f)
                quadOut(wx(hw), wy(halfH, mz), wz(halfH, mz), wx(-hw), wy(halfH, mz), wz(halfH, mz), wx(-ihw), wy(ihh, fz), wz(ihh, fz), wx(ihw), wy(ihh, fz), wz(ihh, fz), 0f, 0.8f, 0.5f, 0.96f)
                quadOut(wx(hw), wy(-halfH, mz), wz(-halfH, mz), wx(hw), wy(halfH, mz), wz(halfH, mz), wx(ihw), wy(ihh, fz), wz(ihh, fz), wx(ihw), wy(-ihh, fz), wz(-ihh, fz), 0.8f, 0.1f, 0.5f, 0.91f)
                quadOut(wx(-hw), wy(halfH, mz), wz(halfH, mz), wx(-hw), wy(-halfH, mz), wz(-halfH, mz), wx(-ihw), wy(-ihh, fz), wz(-ihh, fz), wx(-ihw), wy(ihh, fz), wz(ihh, fz), -0.8f, 0.1f, 0.5f, 0.89f)

                // Rear taper walls (back inset -> mid-belt) + back quad
                val bhw = hw - bevel * 0.5f
                val bhh = halfH - bevel * 0.5f
                quadOut(wx(-bhw), wy(-bhh, bz), wz(-bhh, bz), wx(bhw), wy(-bhh, bz), wz(-bhh, bz), wx(hw), wy(-halfH, mz), wz(-halfH, mz), wx(-hw), wy(-halfH, mz), wz(-halfH, mz), 0f, -0.8f, -0.5f, 0.78f)
                quadOut(wx(bhw), wy(bhh, bz), wz(bhh, bz), wx(-bhw), wy(bhh, bz), wz(bhh, bz), wx(-hw), wy(halfH, mz), wz(halfH, mz), wx(hw), wy(halfH, mz), wz(halfH, mz), 0f, 0.8f, -0.5f, 0.88f)
                quadOut(wx(bhw), wy(-bhh, bz), wz(-bhh, bz), wx(bhw), wy(bhh, bz), wz(bhh, bz), wx(hw), wy(halfH, mz), wz(halfH, mz), wx(hw), wy(-halfH, mz), wz(-halfH, mz), 0.85f, 0f, -0.4f, 0.84f)
                quadOut(wx(-bhw), wy(bhh, bz), wz(bhh, bz), wx(-bhw), wy(-bhh, bz), wz(-bhh, bz), wx(-hw), wy(-halfH, mz), wz(-halfH, mz), wx(-hw), wy(halfH, mz), wz(halfH, mz), -0.85f, 0f, -0.4f, 0.82f)
                quadOut(wx(bhw), wy(-bhh, bz), wz(-bhh, bz), wx(-bhw), wy(-bhh, bz), wz(-bhh, bz), wx(-bhw), wy(bhh, bz), wz(bhh, bz), wx(bhw), wy(bhh, bz), wz(bhh, bz), 0f, -sinR, -cosR, 0.78f)
            }

            /** 6-sided faceted wheel rolling along X (axle along Z), exact bottom at cy - radius. */
            fun wheelRollX(cx: Float, cy: Float, cz: Float, radius: Float, width: Float, sides: Int = 6) {
                val hz = width * 0.5f
                val step = (2.0 * PI / sides).toFloat()
                // Precompute rim vertices so lowest vertex lands strictly at cy - radius
                val vx = FloatArray(sides)
                val vy = FloatArray(sides)
                for (i in 0 until sides) {
                    val ang = (-PI * 0.5 + i * step).toFloat() // i=0 -> sin=-1 (exact bottom!)
                    vx[i] = cx + cos(ang) * radius
                    vy[i] = cy + sin(ang) * radius
                }
                for (i in 0 until sides) {
                    val j = (i + 1) % sides
                    val mx = (vx[i] + vx[j]) * 0.5f - cx
                    val my = (vy[i] + vy[j]) * 0.5f - cy
                    quadOut(vx[i], vy[i], cz - hz, vx[j], vy[j], cz - hz, vx[j], vy[j], cz + hz, vx[i], vy[i], cz + hz, mx, my, 0f, 0.84f)
                }
                // Compact fan caps on +Z and -Z faces (sides - 2 triangles per cap = 4 tris each)
                for (i in 1 until sides - 1) {
                    triOut(vx[0], vy[0], cz + hz, vx[i], vy[i], cz + hz, vx[i + 1], vy[i + 1], cz + hz, 0f, 0f, 1f, 0.90f)
                    triOut(vx[0], vy[0], cz - hz, vx[i + 1], vy[i + 1], cz - hz, vx[i], vy[i], cz - hz, 0f, 0f, -1f, 0.86f)
                }
            }

            /** Inclined gurney backrest mattress hinged at (hingeX, hingeY), rising toward -X. */
            fun inclinedGurneyHead(
                hingeX: Float, hingeY: Float,
                length: Float, halfWidth: Float, thickness: Float,
                tiltDeg: Float
            ) {
                val rad = Math.toRadians(tiltDeg.toDouble())
                val c = cos(rad).toFloat()
                val s = sin(rad).toFloat()
                // Local u in [0..length] going toward -X, local v in [0..thickness] perpendicular up
                fun wx(u: Float, v: Float) = hingeX - u * c + v * s
                fun wy(u: Float, v: Float) = hingeY + u * s + v * c

                val b = 0.025f
                val uMid = length * 0.5f
                val nTopX = s; val nTopY = c
                // Top 4 faceted triangles meeting at slightly crowned center
                val cx = wx(uMid, thickness + 0.005f)
                val cy = wy(uMid, thickness + 0.005f)
                triOut(wx(b, thickness), wy(b, thickness), halfWidth - b, wx(length - b, thickness), wy(length - b, thickness), halfWidth - b, cx, cy, 0f, nTopX, nTopY, 0f, 0.98f)
                triOut(wx(length - b, thickness), wy(length - b, thickness), halfWidth - b, wx(length - b, thickness), wy(length - b, thickness), -halfWidth + b, cx, cy, 0f, nTopX, nTopY, 0f, 0.93f)
                triOut(wx(length - b, thickness), wy(length - b, thickness), -halfWidth + b, wx(b, thickness), wy(b, thickness), -halfWidth + b, cx, cy, 0f, nTopX, nTopY, 0f, 0.96f)
                triOut(wx(b, thickness), wy(b, thickness), -halfWidth + b, wx(b, thickness), wy(b, thickness), halfWidth - b, cx, cy, 0f, nTopX, nTopY, 0f, 0.91f)

                // Perimeter bevels & side walls
                val vm = thickness * 0.5f
                quadOut(wx(0f, vm), wy(0f, vm), halfWidth, wx(length, vm), wy(length, vm), halfWidth, wx(length - b, thickness), wy(length - b, thickness), halfWidth - b, wx(b, thickness), wy(b, thickness), halfWidth - b, nTopX, nTopY, 0.8f, 0.92f)
                quadOut(wx(length, vm), wy(length, vm), -halfWidth, wx(0f, vm), wy(0f, vm), -halfWidth, wx(b, thickness), wy(b, thickness), -halfWidth + b, wx(length - b, thickness), wy(length - b, thickness), -halfWidth + b, nTopX, nTopY, -0.8f, 0.89f)
                quadOut(wx(length, vm), wy(length, vm), halfWidth, wx(length, vm), wy(length, vm), -halfWidth, wx(length - b, thickness), wy(length - b, thickness), -halfWidth + b, wx(length - b, thickness), wy(length - b, thickness), halfWidth - b, -c, s, 0f, 0.90f)
                quadOut(wx(0f, 0f), wy(0f, 0f), halfWidth, wx(length, 0f), wy(length, 0f), halfWidth, wx(length, vm), wy(length, vm), halfWidth, wx(0f, vm), wy(0f, vm), halfWidth, 0f, 0f, 1f, 0.84f)
                quadOut(wx(length, 0f), wy(length, 0f), -halfWidth, wx(0f, 0f), wy(0f, 0f), -halfWidth, wx(0f, vm), wy(0f, vm), -halfWidth, wx(length, vm), wy(length, vm), -halfWidth, 0f, 0f, -1f, 0.82f)
                quadOut(wx(length, 0f), wy(length, 0f), halfWidth, wx(length, 0f), wy(length, 0f), -halfWidth, wx(length, vm), wy(length, vm), -halfWidth, wx(length, vm), wy(length, vm), halfWidth, -c, s, 0f, 0.82f)
                // Underside backing quad
                quadOut(wx(0f, 0f), wy(0f, 0f), -halfWidth, wx(length, 0f), wy(length, 0f), -halfWidth, wx(length, 0f), wy(length, 0f), halfWidth, wx(0f, 0f), wy(0f, 0f), halfWidth, -s, -c, 0f, 0.72f)
            }

            /** Crisp restraint strap arch across top & both sides of the gurney mattress (6 tris). */
            fun topStrap(x0: Float, x1: Float, yBot: Float, yTop: Float, halfZ: Float) {
                val t = 0.008f
                quadOut(x0, yTop, halfZ, x1, yTop, halfZ, x1, yTop, -halfZ, x0, yTop, -halfZ, 0f, 1f, 0f, 0.94f)
                quadOut(x0, yBot, halfZ + t, x1, yBot, halfZ + t, x1, yTop, halfZ, x0, yTop, halfZ, 0f, 0f, 1f, 0.86f)
                quadOut(x1, yBot, -halfZ - t, x0, yBot, -halfZ - t, x0, yTop, -halfZ, x1, yTop, -halfZ, 0f, 0f, -1f, 0.84f)
            }

            /** Flat textured wood plank half-slab for CAMP_TABLE (top + underside = 4 tris per half). */
            fun texturedTopSlab(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, aoTop: Float) {
                quadOut(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, aoTop, 0f, 0f, 1f, 1f)
                quadOut(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, 0.72f, 0f, 0f, 1f, 1f)
            }

            /** Taut lower canvas shelf with gentle sag along X (double-sided 6 tris). */
            fun saggingCanvasShelf(x0: Float, x1: Float, z0: Float, z1: Float, edgeY: Float, sagY: Float) {
                val xm = (x0 + x1) * 0.5f
                val zm = (z0 + z1) * 0.5f
                val cy = edgeY - sagY
                val midEdgeY = edgeY - sagY * 0.72f
                triOut(x0, edgeY, z1, xm, midEdgeY, z1, xm, cy, zm, 0f, 1f, 0f, 0.94f)
                triOut(x0, edgeY, z1, xm, cy, zm, x0, edgeY, z0, 0f, 1f, 0f, 0.90f)
                triOut(x0, edgeY, z0, xm, cy, zm, xm, midEdgeY, z0, 0f, 1f, 0f, 0.92f)
                triOut(xm, midEdgeY, z1, x1, edgeY, z1, xm, cy, zm, 0f, 1f, 0f, 0.95f)
                triOut(x1, edgeY, z1, x1, edgeY, z0, xm, cy, zm, 0f, 1f, 0f, 0.91f)
                triOut(x1, edgeY, z0, xm, midEdgeY, z0, xm, cy, zm, 0f, 1f, 0f, 0.93f)
            }

            /** Single quilted padded transverse rib of CAMP_MAT (16 tris per rib). */
            fun quiltedMatRib(
                x0: Float, x1: Float,
                z0: Float, z1: Float,
                baseY: Float, yLeft: Float, yRight: Float, peakY: Float,
                ribIdx: Int
            ) {
                val xm = (x0 + x1) * 0.5f
                val zm = (z0 + z1) * 0.5f + ((ribIdx % 3) - 1) * 0.025f
                val zb = 0.032f
                val iz0 = z0 + zb; val iz1 = z1 - zb
                val midCrestY = peakY - (if (ribIdx % 2 == 0) 0.003f else 0.001f)

                // -X slope (4 faceted triangles)
                triOut(x0, yLeft, iz1, xm, peakY, iz1, xm, midCrestY, zm, -0.25f, 1f, 0f, 0.96f)
                triOut(x0, yLeft, iz1, xm, midCrestY, zm, x0, yLeft, zm, -0.25f, 1f, 0f, 0.91f)
                triOut(x0, yLeft, zm, xm, midCrestY, zm, xm, peakY, iz0, -0.25f, 1f, 0f, 0.94f)
                triOut(x0, yLeft, zm, xm, peakY, iz0, x0, yLeft, iz0, -0.25f, 1f, 0f, 0.89f)

                // +X slope (4 faceted triangles)
                triOut(xm, peakY, iz1, x1, yRight, iz1, xm, midCrestY, zm, 0.25f, 1f, 0f, 0.98f)
                triOut(x1, yRight, iz1, x1, yRight, zm, xm, midCrestY, zm, 0.25f, 1f, 0f, 0.92f)
                triOut(xm, midCrestY, zm, x1, yRight, zm, xm, peakY, iz0, 0.25f, 1f, 0f, 0.95f)
                triOut(x1, yRight, zm, x1, yRight, iz0, xm, peakY, iz0, 0.25f, 1f, 0f, 0.90f)

                // Left & right beveled side end caps sloping down cleanly to rubber rim
                triOut(x0, baseY, z1, xm, baseY, z1, xm, peakY, iz1, 0f, 0.5f, 0.85f, 0.86f)
                triOut(x0, baseY, z1, xm, peakY, iz1, x0, yLeft, iz1, 0f, 0.5f, 0.85f, 0.84f)
                triOut(xm, baseY, z1, x1, baseY, z1, xm, peakY, iz1, 0f, 0.5f, 0.85f, 0.87f)
                triOut(x1, baseY, z1, x1, yRight, iz1, xm, peakY, iz1, 0f, 0.5f, 0.85f, 0.84f)

                triOut(xm, baseY, z0, x0, baseY, z0, xm, peakY, iz0, 0f, 0.5f, -0.85f, 0.85f)
                triOut(x0, baseY, z0, x0, yLeft, iz0, xm, peakY, iz0, 0f, 0.5f, -0.85f, 0.82f)
                triOut(x1, baseY, z0, xm, baseY, z0, xm, peakY, iz0, 0f, 0.5f, -0.85f, 0.86f)
                triOut(x1, yRight, iz0, x1, baseY, z0, xm, peakY, iz0, 0f, 0.5f, -0.85f, 0.82f)
            }

            /** Angular low-poly cream pillow with pinched seam belt & crowned ridge (14 tris). */
            fun lowPolyPillow(x0: Float, x1: Float, z0: Float, z1: Float, yBot: Float, yTop: Float) {
                val cx = (x0 + x1) * 0.5f
                val cz = (z0 + z1) * 0.5f
                val ym = yBot + (yTop - yBot) * 0.36f
                val bx0 = x0 + 0.04f; val bx1 = x1 - 0.04f
                val bz0 = z0 + 0.04f; val bz1 = z1 - 0.04f
                val rz0 = cz - (z1 - z0) * 0.24f
                val rz1 = cz + (z1 - z0) * 0.24f

                // Top faceted crown (6 triangles around 2 ridge vertices for authentic low-poly pillow look)
                triOut(x0, ym, z1, x1, ym, z1, cx, yTop, rz1, 0f, 0.8f, 0.5f, 0.99f)
                triOut(x1, ym, z0, x0, ym, z0, cx, yTop, rz0, 0f, 0.8f, -0.5f, 0.95f)
                triOut(x1, ym, z1, x1, ym, z0, cx, yTop, rz1, 0.6f, 0.8f, 0f, 0.94f)
                triOut(x1, ym, z0, cx, yTop, rz0, cx, yTop, rz1, 0.6f, 0.8f, 0f, 0.97f)
                triOut(x0, ym, z0, x0, ym, z1, cx, yTop, rz0, -0.6f, 0.8f, 0f, 0.92f)
                triOut(x0, ym, z1, cx, yTop, rz1, cx, yTop, rz0, -0.6f, 0.8f, 0f, 0.96f)

                // Lower pinched underside slopes down onto the mat rib (4 quads = 8 tris)
                quadOut(bx0, yBot, bz1, bx1, yBot, bz1, x1, ym, z1, x0, ym, z1, 0f, -0.5f, 0.85f, 0.86f)
                quadOut(bx1, yBot, bz0, bx0, yBot, bz0, x0, ym, z0, x1, ym, z0, 0f, -0.5f, -0.85f, 0.82f)
                quadOut(bx1, yBot, bz1, bx1, yBot, bz0, x1, ym, z0, x1, ym, z1, 0.85f, -0.5f, 0f, 0.84f)
                quadOut(bx0, yBot, bz0, bx0, yBot, bz1, x0, ym, z1, x0, ym, z0, -0.85f, -0.5f, 0f, 0.82f)
            }

            fun toArray(): FloatArray = data.copyOf(size)
        }

        private class PartMap {
            private class Bucket(
                val buf: FlatBuf,
                val col: FloatArray,
                val spec: Boolean,
                val tex: FurnitureTexId?,
                val doubleSided: Boolean
            )

            private val buckets = LinkedHashMap<String, Bucket>()

            private fun buf(
                col: FloatArray,
                spec: Boolean = false,
                tex: FurnitureTexId? = null,
                doubleSided: Boolean = false
            ): FlatBuf {
                val key = "${col[0]}_${col[1]}_${col[2]}_${spec}_${tex?.name}_$doubleSided"
                return buckets.getOrPut(key) { Bucket(FlatBuf(), col, spec, tex, doubleSided) }.buf
            }

            fun box(
                col: FloatArray,
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                aoTop: Float = 0.96f, aoSide: Float = 0.90f, aoBot: Float = 0.74f,
                spec: Boolean = false,
                includeBottom: Boolean = true
            ) = buf(col, spec).box(x0, y0, z0, x1, y1, z1, aoTop, aoSide, aoBot, includeBottom)

            fun slat(col: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, spec: Boolean = false) =
                buf(col, spec).slat(x0, y0, z0, x1, y1, z1)

            fun splayedLeg(col: FloatArray, bx: Float, bz: Float, tx: Float, tz: Float, y0: Float, y1: Float, rBot: Float, rTop: Float) =
                buf(col).splayedLeg(bx, bz, tx, tz, y0, y1, rBot, rTop)

            fun beam(
                col: FloatArray,
                ax: Float, ay: Float, az: Float,
                bx: Float, by: Float, bz: Float,
                thickA: Float, thickB: Float,
                spec: Boolean = false,
                capEnds: Boolean = true
            ) = buf(col, spec).beam(ax, ay, az, bx, by, bz, thickA, thickB, capEnds)

            fun reclinedSlab(
                col: FloatArray,
                x0: Float, x1: Float,
                yBot: Float, yTop: Float,
                zBaseCenter: Float, thickness: Float,
                reclineDeg: Float,
                spec: Boolean = false
            ) = buf(col, spec).reclinedSlab(x0, x1, yBot, yTop, zBaseCenter, thickness, reclineDeg)

            fun beveledArmrest(
                col: FloatArray,
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                bevel: Float,
                outerLeft: Boolean,
                spec: Boolean = false
            ) = buf(col, spec).beveledArmrest(x0, y0, z0, x1, y1, z1, bevel, outerLeft)

            fun facetedSeatCushion(
                col: FloatArray,
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                bevel: Float, sagY: Float, aoSeed: Int,
                spec: Boolean = false,
                includeBottom: Boolean = true
            ) = buf(col, spec).facetedSeatCushion(x0, y0, z0, x1, y1, z1, bevel, sagY, aoSeed, includeBottom)

            fun facetedBackCushion(
                col: FloatArray,
                x0: Float, x1: Float,
                yBottom: Float, height: Float,
                zBackCenter: Float, thickness: Float,
                reclineDeg: Float, bevel: Float, aoSeed: Int,
                spec: Boolean = false
            ) = buf(col, spec).facetedBackCushion(x0, x1, yBottom, height, zBackCenter, thickness, reclineDeg, bevel, aoSeed)

            fun wheelRollX(col: FloatArray, cx: Float, cy: Float, cz: Float, radius: Float, width: Float, sides: Int = 6) =
                buf(col).wheelRollX(cx, cy, cz, radius, width, sides)

            fun inclinedGurneyHead(
                col: FloatArray,
                hingeX: Float, hingeY: Float,
                length: Float, halfWidth: Float, thickness: Float,
                tiltDeg: Float,
                spec: Boolean = false
            ) = buf(col, spec).inclinedGurneyHead(hingeX, hingeY, length, halfWidth, thickness, tiltDeg)

            fun topStrap(col: FloatArray, x0: Float, x1: Float, yBot: Float, yTop: Float, halfZ: Float) =
                buf(col).topStrap(x0, x1, yBot, yTop, halfZ)

            fun texturedTopSlab(tex: FurnitureTexId, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, aoTop: Float) =
                buf(TABLE_WOOD_MID, tex = tex).texturedTopSlab(x0, y0, z0, x1, y1, z1, aoTop)

            fun saggingCanvasShelf(col: FloatArray, x0: Float, x1: Float, z0: Float, z1: Float, edgeY: Float, sagY: Float) =
                buf(col, doubleSided = true).saggingCanvasShelf(x0, x1, z0, z1, edgeY, sagY)

            fun quiltedMatRib(
                col: FloatArray,
                x0: Float, x1: Float,
                z0: Float, z1: Float,
                baseY: Float, yLeft: Float, yRight: Float, peakY: Float,
                ribIdx: Int
            ) = buf(col).quiltedMatRib(x0, x1, z0, z1, baseY, yLeft, yRight, peakY, ribIdx)

            fun lowPolyPillow(col: FloatArray, x0: Float, x1: Float, z0: Float, z1: Float, yBot: Float, yTop: Float) =
                buf(col).lowPolyPillow(x0, x1, z0, z1, yBot, yTop)

            fun build(): List<CpuPart> = buckets.values.map { b ->
                CpuPart(b.buf.toArray(), b.col, useSpecular = b.spec, texId = b.tex, doubleSided = b.doubleSided)
            }
        }
    }
}
