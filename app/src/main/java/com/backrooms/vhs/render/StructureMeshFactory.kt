package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap
import kotlin.math.sin

/**
 * GPU VBO & micro-texture cache for all 9 redesigned buildable structures + the hinged
 * 6-panel DOOR_WALL leaf.
 *
 * Guarantees:
 *  - Reuses cached ItemMeshFactory VBOs/textures (OLD_CELL, WOOD_PLANK, SCRAP_METAL,
 *    DUCT_TAPE, CROWBAR, VHS_TAPE) with zero duplicate buffers.
 *  - Exposes exact silhouette ghost preview geometry for BuildPreviewRenderer.
 *  - Zero per-frame allocations (uses pre-allocated scratch matrices).
 *  - Excludes non-compatible world props (e.g., garage/warehouse columns & tall minirefrigerators).
 */
class StructureMeshFactory {

    companion object {
        val REDESIGNED_STRUCTURES: Set<PropType> = setOf(
            PropType.WALL_PANEL,
            PropType.DOOR_WALL,
            PropType.WOOD_BARRICADE,
            PropType.STORAGE_CRATE,
            PropType.COT_BED,
            PropType.STABLE_LAMP,
            PropType.CRT_DESK,
            PropType.CRAFTING_BENCH,
            PropType.MAP_BEACON
        )

        /**
         * Determines whether a world/player prop should be rendered with the redesigned
         * StructureMeshFactory mesh instead of legacy Chunk MeshBuilder boxes.
         */
        fun shouldUseRedesignedMesh(prop: WorldProp): Boolean {
            if (prop.type !in REDESIGNED_STRUCTURES) return false
            if (prop.isPlayerStructure) return true
            return when (prop.type) {
                // NEVER replace parking/warehouse structural columns sharing PropType.WOOD_BARRICADE
                PropType.WOOD_BARRICADE -> false
                // NEVER replace tall Level 0 minirefrigerators sharing PropType.STORAGE_CRATE
                PropType.STORAGE_CRATE -> prop.aabb.sizeY < 1.0f && !prop.label.contains("Minirefrigerador", ignoreCase = true)
                // Compatible world furniture/structures
                PropType.CRT_DESK,
                PropType.CRAFTING_BENCH,
                PropType.STABLE_LAMP,
                PropType.MAP_BEACON,
                PropType.COT_BED -> true
                // Player-built WALL_PANEL / DOOR_WALL only
                PropType.WALL_PANEL,
                PropType.DOOR_WALL -> false
                else -> false
            }
        }

        /** Only player-built DOOR_WALL doors use the redesigned 6-panel leaf with pointed strap hinges. */
        fun isPlayerBuiltDoor(door: DoorInstance): Boolean =
            !door.isMetal && door.id.startsWith("bdoor_")
    }

    data class CpuStructureStats(
        val type: PropType,
        val triangleCount: Int,
        val minY: Float,
        val maxY: Float,
        val partCount: Int,
        val attachedItemCount: Int
    )

    data class CpuDoorLeafStats(
        val triangleCount: Int,
        val minY: Float,
        val maxY: Float,
        val partCount: Int
    )

    fun interface GlowEmitter {
        fun emit(wx: Float, wy: Float, wz: Float, r: Float, g: Float, b: Float, size: Float, alpha: Float)
    }

    private class GpuPart(
        val vboId: Int,
        val vertexCount: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val isEmissive: Boolean,
        val texId: StructureTexId?,
        val doubleSided: Boolean
    )

    private class GpuStructureDef(
        val parts: List<GpuPart>,
        val attachedItems: List<StructureMeshBuilder.AttachedItemRef>,
        val glowHints: List<StructureMeshBuilder.GlowHint>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float,
        val totalTriangles: Int
    )

    private val structures = EnumMap<PropType, GpuStructureDef>(PropType::class.java)
    private var doorLeafDef: GpuStructureDef? = null
    private val textures = EnumMap<StructureTexId, Int>(StructureTexId::class.java)
    private var shadowQuadVbo = 0
    private var isUploaded = false

    val triangleCounts = EnumMap<PropType, Int>(PropType::class.java)
    var doorLeafTriangles: Int = 0
        private set

    // Pre-allocated scratch matrices & vectors for zero per-frame GC
    private val worldMat = FloatArray(16)
    private val shadowMat = FloatArray(16)
    private val localVec = FloatArray(4)
    private val worldVec = FloatArray(4)

    fun buildCpuStats(type: PropType): CpuStructureStats {
        val def = StructureMeshBuilder.buildStructure(type)
        val (tris, minY, maxY) = measureCpuDef(def)
        return CpuStructureStats(type, tris, minY, maxY, def.parts.size, def.attachedItems.size)
    }

    fun buildDoorLeafCpuStats(): CpuDoorLeafStats {
        val def = StructureMeshBuilder.buildPlayerDoorLeaf()
        val (tris, minY, maxY) = measureCpuDef(def)
        return CpuDoorLeafStats(tris, minY, maxY, def.parts.size)
    }

    private fun measureCpuDef(def: StructureMeshBuilder.CpuStructureDef): Triple<Int, Float, Float> {
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var tris = 0
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in def.parts) {
            tris += (p.vertices.size / stride) / 3
            var i = 1
            while (i < p.vertices.size) {
                val y = p.vertices[i]
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                i += stride
            }
        }
        return Triple(tris, if (minY.isFinite()) minY else 0f, if (maxY.isFinite()) maxY else 0f)
    }

    /**
     * Produces compact position+normal float array for BuildPreviewRenderer translucent placement ghost.
     * Called once at GL initialization so the ghost matches all 9 final structures + attached items.
     */
    fun buildGhostVertices(type: PropType, itemMeshFactory: ItemMeshFactory): FloatArray {
        val def = StructureMeshBuilder.buildStructure(type)
        val chunks = ArrayList<FloatArray>(def.parts.size + def.attachedItems.size + 1)
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var total = 0

        for (pt in def.parts) {
            val src = pt.vertices
            val vCount = src.size / stride
            val dst = FloatArray(vCount * 6)
            var s = 0
            var d = 0
            while (s < src.size) {
                dst[d++] = src[s]; dst[d++] = src[s + 1]; dst[d++] = src[s + 2]
                dst[d++] = src[s + 3]; dst[d++] = src[s + 4]; dst[d++] = src[s + 5]
                s += stride
            }
            chunks.add(dst)
            total += dst.size
        }
        // Include closed door leaf preview inside DOOR_WALL placement ghost
        if (type == PropType.DOOR_WALL) {
            val leaf = StructureMeshBuilder.buildPlayerDoorLeaf()
            val tx = -DoorInstance.DOOR_WIDTH * 0.5f
            for (pt in leaf.parts) {
                val src = pt.vertices
                val vCount = src.size / stride
                val dst = FloatArray(vCount * 6)
                var s = 0
                var d = 0
                while (s < src.size) {
                    dst[d++] = src[s] + tx; dst[d++] = src[s + 1]; dst[d++] = src[s + 2]
                    dst[d++] = src[s + 3]; dst[d++] = src[s + 4]; dst[d++] = src[s + 5]
                    s += stride
                }
                chunks.add(dst)
                total += dst.size
            }
        }
        for (ref in def.attachedItems) {
            val arr = itemMeshFactory.buildGhostVerticesForItem(
                ref.item, ref.tx, ref.ty, ref.tz, ref.rotXDeg, ref.rotYDeg, ref.rotZDeg, ref.scale
            )
            chunks.add(arr)
            total += arr.size
        }
        val merged = FloatArray(total)
        var off = 0
        for (c in chunks) {
            System.arraycopy(c, 0, merged, off, c.size)
            off += c.size
        }
        return merged
    }

    fun uploadToGpu() {
        release()
        for (id in StructureTexId.entries) {
            val mip = id != StructureTexId.CONTACT_SHADOW && id != StructureTexId.BEACON_VHS_LABEL
            textures[id] = uploadBitmap(StructureTextures.createBitmap(id), mipmap = mip)
        }

        // Reusable unit quad at y = 0.0025f for soft contact shadow decal
        val shadowVerts = floatArrayOf(
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f,  1f, 0f, 1f, 0f, 1f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f, -1f, 0f, 1f, 0f, 0f, 0f, 1f
        )
        shadowQuadVbo = uploadVbo(shadowVerts)

        for (type in REDESIGNED_STRUCTURES) {
            val gpu = uploadCpuDef(StructureMeshBuilder.buildStructure(type))
            structures[type] = gpu
            triangleCounts[type] = gpu.totalTriangles
        }
        val leafGpu = uploadCpuDef(StructureMeshBuilder.buildPlayerDoorLeaf())
        doorLeafDef = leafGpu
        doorLeafTriangles = leafGpu.totalTriangles
        isUploaded = true
    }

    private fun uploadCpuDef(def: StructureMeshBuilder.CpuStructureDef): GpuStructureDef {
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
                    isEmissive = cp.isEmissive,
                    texId = cp.texId,
                    doubleSided = cp.doubleSided
                )
            )
        }
        return GpuStructureDef(parts, def.attachedItems, def.glowHints, def.shadowRadiusX, def.shadowRadiusZ, tris)
    }

    fun markContextLost() {
        structures.clear()
        doorLeafDef = null
        textures.clear()
        triangleCounts.clear()
        doorLeafTriangles = 0
        shadowQuadVbo = 0
        isUploaded = false
    }

    fun release() {
        if (!isUploaded && shadowQuadVbo == 0 && textures.isEmpty()) return
        val buf = IntArray(1)
        for (def in structures.values) {
            deleteDef(def, buf)
        }
        doorLeafDef?.let { deleteDef(it, buf) }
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

    private fun deleteDef(def: GpuStructureDef, buf: IntArray) {
        for (p in def.parts) {
            if (p.vboId != 0) {
                buf[0] = p.vboId
                GLES30.glDeleteBuffers(1, buf, 0)
            }
        }
    }

    /**
     * Draws one redesigned structure centered at (x, y, z) rotated by rotYDeg.
     * Supports optional gentle X/Z fit scaling for compatible world furniture (e.g. Level 1 infirmary cots).
     * Emits lightweight additive glow coordinates into [glowEmitter] without allocating.
     */
    fun drawStructure(
        prop: WorldProp,
        yOffset: Float,
        simTimeSec: Float,
        itemMeshFactory: ItemMeshFactory,
        uModel: Int,
        uIsEmissive: Int,
        uIsGlitch: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int,
        glowEmitter: GlowEmitter?
    ): Int {
        if (!isUploaded) return 0
        val def = structures[prop.type] ?: return 0

        val cx = prop.aabb.centerX
        val cy = prop.aabb.minY + yOffset
        val cz = prop.aabb.centerZ
        val yawDeg = if (prop.isPlayerStructure) {
            prop.rotYDeg
        } else {
            if (prop.alongX) 0f else 90f
        }

        // Gentle fit scale solely for non-player world cots of slightly different length
        val scaleX = if (prop.type == PropType.COT_BED && !prop.isPlayerStructure) {
            val targetLen = if (prop.alongX) prop.aabb.sizeX else prop.aabb.sizeZ
            (targetLen / 1.84f).coerceIn(0.76f, 1.08f)
        } else 1f
        val scaleZ = if (prop.type == PropType.COT_BED && !prop.isPlayerStructure) {
            val targetW = if (prop.alongX) prop.aabb.sizeZ else prop.aabb.sizeX
            (targetW / 0.86f).coerceIn(0.80f, 1.08f)
        } else 1f

        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, cx, cy, cz)
        if (yawDeg != 0f) Matrix.rotateM(worldMat, 0, yawDeg, 0f, 1f, 0f)
        if (scaleX != 1f || scaleZ != 1f) Matrix.scaleM(worldMat, 0, scaleX, 1f, scaleZ)

        var draws = 0
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glUniform1i(uIsEmissive, 0)

        // 1. Soft dark grounded contact shadow decal
        if (shadowQuadVbo != 0) {
            val sTex = textures[StructureTexId.CONTACT_SHADOW] ?: 0
            if (sTex != 0) {
                System.arraycopy(worldMat, 0, shadowMat, 0, 16)
                Matrix.scaleM(shadowMat, 0, def.shadowRadiusX, 1f, def.shadowRadiusZ)
                GLES30.glUniformMatrix4fv(uModel, 1, false, shadowMat, 0)
                GLES30.glUniform1i(uUseSolidColor, 0)
                GLES30.glUniform1f(uAlpha, 0.50f)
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
            draws += drawPart(def.parts[i], prop.type, simTimeSec, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
        }

        // 3. Reused ItemMeshFactory sub-items (zero duplicate buffers)
        for (i in def.attachedItems.indices) {
            val ref = def.attachedItems[i]
            draws += itemMeshFactory.drawEmbeddedItem(
                item = ref.item,
                parentMat = worldMat,
                tx = ref.tx,
                ty = ref.ty,
                tz = ref.tz,
                rotXDeg = ref.rotXDeg,
                rotYDeg = ref.rotYDeg,
                rotZDeg = ref.rotZDeg,
                scale = ref.scale,
                uModel = uModel,
                uIsEmissive = uIsEmissive,
                uUseSolidColor = uUseSolidColor,
                uSolidColor = uSolidColor,
                uAlpha = uAlpha,
                strideBytes = strideBytes
            )
        }

        // 4. Queue soft radial additive halo billboard coords (zero heap allocations)
        if (glowEmitter != null && def.glowHints.isNotEmpty()) {
            for (i in def.glowHints.indices) {
                val gh = def.glowHints[i]
                localVec[0] = gh.lx; localVec[1] = gh.ly; localVec[2] = gh.lz; localVec[3] = 1f
                Matrix.multiplyMV(worldVec, 0, worldMat, 0, localVec, 0)
                val pulse = if (gh.pulseSpeed > 0f) {
                    0.62f + 0.38f * (0.5f + 0.5f * sin(simTimeSec * gh.pulseSpeed))
                } else 1f
                glowEmitter.emit(worldVec[0], worldVec[1], worldVec[2], gh.r, gh.g, gh.b, gh.size * (0.94f + 0.08f * pulse), gh.alpha * pulse)
            }
        }

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        return draws
    }

    /** Draws the separate 6-panel hinged door leaf pivoted at (0,0,0) using caller's pre-set doorModelMatrix. */
    fun drawPlayerDoorLeaf(
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val leaf = doorLeafDef ?: return 0
        GLES30.glUniform1f(uAlpha, 1f)
        var draws = 0
        for (i in leaf.parts.indices) {
            draws += drawPart(leaf.parts[i], PropType.DOOR_WALL, 0f, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
        }
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        return draws
    }

    private fun drawPart(
        p: GpuPart,
        propType: PropType,
        simTimeSec: Float,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int
    ): Int {
        if (p.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE)
        var r = p.r; var g = p.g; var b = p.b
        if (p.isEmissive && propType == PropType.MAP_BEACON) {
            val pulse = 0.68f + 0.32f * (0.5f + 0.5f * sin(simTimeSec * 4.2f))
            r *= pulse; g *= pulse; b *= pulse
        }
        GLES30.glUniform1i(uIsEmissive, if (p.isEmissive) 1 else 0)
        if (p.texId != null) {
            GLES30.glUniform1i(uUseSolidColor, 0)
            val tid = textures[p.texId] ?: 0
            if (tid != 0) GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
        } else {
            GLES30.glUniform1i(uUseSolidColor, 1)
            GLES30.glUniform3f(uSolidColor, r, g, b)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
        bindAttrs(strideBytes)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
        if (p.doubleSided) GLES30.glEnable(GLES30.GL_CULL_FACE)
        return 1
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
}
