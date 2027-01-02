package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap

/**
 * GPU VBO & micro-texture cache for all 13 redesigned loot containers with 3 dynamic
 * visual states:
 *   - State 0 (CLOSED_FULL / FULL): base + closed lid/flaps/door/drawers (+ full cargo for shelves/pallet)
 *   - State 1 (OPEN_WITH_ITEMS / PARTIAL): base + open moving parts + interior/partial items
 *   - State 2 (OPEN_EMPTY / EMPTY): base + open moving parts (zero item geometry)
 *
 * Zero per-frame allocations (uses pre-allocated scratch matrices).
 * Reuses ItemMeshFactory cached VBOs/textures in read-only mode via drawEmbeddedItem().
 */
class ContainerMeshFactory {

    companion object {
        val REDESIGNED_CONTAINERS: Set<PropType> = setOf(
            PropType.WOOD_CRATE,
            PropType.SMALL_BOX,
            PropType.SUPPLY_CACHE,
            PropType.CARDBOARD_BOX,
            PropType.BLUE_CRATE,
            PropType.TOOLBOX,
            PropType.FILING_CABINET,
            PropType.METAL_LOCKER,
            PropType.METAL_SHELF,
            PropType.SUPPLY_SHELF,
            PropType.RACK,
            PropType.PALLET,
            PropType.CORPSE_BACKPACK
        )

        fun shouldUseRedesignedMesh(prop: WorldProp): Boolean = prop.type in REDESIGNED_CONTAINERS
    }

    data class CpuContainerStats(
        val type: PropType,
        val state0Tris: Int,
        val state1Tris: Int,
        val state2Tris: Int,
        val minY: Float,
        val maxY: Float,
        val state0ReusedItems: Int,
        val state1ReusedItems: Int,
        val isOpenSurface: Boolean
    )

    private class GpuPart(
        val vboId: Int,
        val vertexCount: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val texId: ContainerTexId?,
        val isEmissive: Boolean,
        val doubleSided: Boolean
    )

    private class GpuContainerDef(
        val canonicalW: Float,
        val canonicalH: Float,
        val canonicalD: Float,
        val baseParts: List<GpuPart>,
        val closedParts: List<GpuPart>,
        val openParts: List<GpuPart>,
        val state0Parts: List<GpuPart>,
        val state0Items: List<ContainerMeshPrimitives.AttachedItemRef>,
        val state1Parts: List<GpuPart>,
        val state1Items: List<ContainerMeshPrimitives.AttachedItemRef>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float,
        val isOpenSurface: Boolean
    )

    private val containers = EnumMap<PropType, GpuContainerDef>(PropType::class.java)
    private val textures = EnumMap<ContainerTexId, Int>(ContainerTexId::class.java)
    private var shadowQuadVbo = 0
    private var playerTagVbo = 0
    private var isUploaded = false

    // Pre-allocated scratch matrices (zero GC inside onDrawFrame)
    private val worldMat = FloatArray(16)
    private val shadowMat = FloatArray(16)

    fun buildCpuStats(type: PropType): CpuContainerStats {
        val def = ContainerMeshPrimitives.buildContainer(type)
        val baseT = sumTris(def.baseParts)
        val closedT = sumTris(def.closedParts)
        val openT = sumTris(def.openParts)
        val s0T = sumTris(def.state0Parts)
        val s1T = sumTris(def.state1Parts)
        val (minY, maxY) = measureYBounds(def)
        return CpuContainerStats(
            type = type,
            state0Tris = baseT + closedT + s0T,
            state1Tris = baseT + openT + s1T,
            state2Tris = baseT + openT,
            minY = minY,
            maxY = maxY,
            state0ReusedItems = def.state0Items.size,
            state1ReusedItems = def.state1Items.size,
            isOpenSurface = def.isOpenSurface
        )
    }

    private fun sumTris(parts: List<ContainerMeshPrimitives.CpuPart>): Int {
        var verts = 0
        for (p in parts) verts += p.vertices.size / MeshBuilder.FLOATS_PER_VERTEX
        return verts / 3
    }

    private fun measureYBounds(def: ContainerMeshPrimitives.CpuContainerDef): Pair<Float, Float> {
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        fun scan(list: List<ContainerMeshPrimitives.CpuPart>) {
            for (pt in list) {
                var i = 1
                while (i < pt.vertices.size) {
                    val y = pt.vertices[i]
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    i += stride
                }
            }
        }
        scan(def.baseParts)
        scan(def.closedParts)
        scan(def.openParts)
        scan(def.state0Parts)
        scan(def.state1Parts)
        return minY to maxY
    }

    fun markContextLost() {
        isUploaded = false
        containers.clear()
        textures.clear()
        shadowQuadVbo = 0
        playerTagVbo = 0
    }

    fun uploadToGpu() {
        if (isUploaded) return
        for (tid in ContainerTexId.entries) {
            val bmp = ContainerTextures.generate(tid)
            textures[tid] = uploadBitmap(bmp)
            bmp.recycle()
        }
        shadowQuadVbo = uploadVbo(
            floatArrayOf(
                -1f, 0.008f, -1f, 0f, 1f, 0f, 0f, 0f, 1f,
                -1f, 0.008f, 1f, 0f, 1f, 0f, 0f, 1f, 1f,
                1f, 0.008f, 1f, 0f, 1f, 0f, 1f, 1f, 1f,
                -1f, 0.008f, -1f, 0f, 1f, 0f, 0f, 0f, 1f,
                1f, 0.008f, 1f, 0f, 1f, 0f, 1f, 1f, 1f,
                1f, 0.008f, -1f, 0f, 1f, 0f, 1f, 0f, 1f
            )
        )
        // Small locator beacon tag for player death backpacks (never NPC explorer packs)
        val tagPm = ContainerMeshPrimitives.PartMap()
        tagPm.box(ContainerMeshPrimitives.BEACON_TAG, -0.045f, 0.49f, -0.045f, 0.045f, 0.54f, 0.045f)
        playerTagVbo = uploadVbo(tagPm.build().first().vertices)

        for (pt in REDESIGNED_CONTAINERS) {
            val cpu = ContainerMeshPrimitives.buildContainer(pt)
            containers[pt] = GpuContainerDef(
                canonicalW = cpu.canonicalW,
                canonicalH = cpu.canonicalH,
                canonicalD = cpu.canonicalD,
                baseParts = uploadParts(cpu.baseParts),
                closedParts = uploadParts(cpu.closedParts),
                openParts = uploadParts(cpu.openParts),
                state0Parts = uploadParts(cpu.state0Parts),
                state0Items = cpu.state0Items,
                state1Parts = uploadParts(cpu.state1Parts),
                state1Items = cpu.state1Items,
                shadowRadiusX = cpu.shadowRadiusX,
                shadowRadiusZ = cpu.shadowRadiusZ,
                isOpenSurface = cpu.isOpenSurface
            )
        }
        isUploaded = true
    }

    private fun uploadParts(parts: List<ContainerMeshPrimitives.CpuPart>): List<GpuPart> =
        parts.map { p ->
            GpuPart(
                vboId = uploadVbo(p.vertices),
                vertexCount = p.vertices.size / MeshBuilder.FLOATS_PER_VERTEX,
                r = p.color[0],
                g = p.color[1],
                b = p.color[2],
                texId = p.texId,
                isEmissive = p.isEmissive,
                doubleSided = p.doubleSided
            )
        }

    private fun uploadVbo(data: FloatArray): Int {
        val bufs = IntArray(1)
        GLES30.glGenBuffers(1, bufs, 0)
        val id = bufs[0]
        val fb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return id
    }

    private fun uploadBitmap(bmp: Bitmap): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId
    }

    fun drawContainer(
        prop: WorldProp,
        itemMeshFactory: ItemMeshFactory,
        uModel: Int,
        uIsGlitch: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int,
        yOffset: Float = 0f
    ): Int {
        if (!isUploaded) return 0
        val def = containers[prop.type] ?: return 0
        val visualState = prop.visualContainerState() // 0, 1, or 2

        val cx = prop.aabb.centerX
        val cz = prop.aabb.centerZ
        val baseY = prop.aabb.minY + yOffset
        val yawDeg = when {
            prop.rotYDeg != 0f -> prop.rotYDeg
            prop.alongX -> 0f
            else -> 90f
        }

        val localTargetX = if (prop.alongX) prop.aabb.sizeX else prop.aabb.sizeZ
        val localTargetZ = if (prop.alongX) prop.aabb.sizeZ else prop.aabb.sizeX
        val sx = (localTargetX / def.canonicalW).coerceIn(0.65f, 1.45f)
        val sz = (localTargetZ / def.canonicalD).coerceIn(0.65f, 1.45f)
        val sy = if (prop.type == PropType.PALLET) {
            1.0f
        } else {
            (prop.aabb.sizeY / def.canonicalH).coerceIn(0.75f, 1.35f)
        }
        val fitScale = if (prop.type == PropType.CORPSE_BACKPACK) 1.0f else minOf(sx, sz)
        val isWideShelf = prop.type == PropType.PALLET || prop.type == PropType.RACK ||
            prop.type == PropType.METAL_SHELF || prop.type == PropType.SUPPLY_SHELF
        val scaleX = if (isWideShelf) sx else fitScale
        val scaleZ = if (isWideShelf) sz else fitScale

        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, cx, baseY, cz)
        if (yawDeg != 0f) Matrix.rotateM(worldMat, 0, yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(worldMat, 0, scaleX, sy, scaleZ)

        var draws = 0
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glUniform1i(uIsEmissive, 0)

        // 1. Contact shadow decal on floor
        val shTex = textures[ContainerTexId.CONTACT_SHADOW] ?: 0
        if (shTex != 0 && shadowQuadVbo != 0 && prop.aabb.minY <= 0.08f) {
            System.arraycopy(worldMat, 0, shadowMat, 0, 16)
            Matrix.scaleM(shadowMat, 0, def.shadowRadiusX, 1f, def.shadowRadiusZ)
            GLES30.glUniformMatrix4fv(uModel, 1, false, shadowMat, 0)
            GLES30.glUniform1i(uUseSolidColor, 0)
            GLES30.glUniform1f(uAlpha, 0.56f)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shTex)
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

        // 2. Base frame always drawn
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        draws += drawPartList(def.baseParts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)

        // 3. Exact 3-state switching
        when (visualState) {
            0 -> {
                draws += drawPartList(def.closedParts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
                draws += drawPartList(def.state0Parts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
                draws += drawEmbeddedList(def.state0Items, itemMeshFactory, uModel, uIsEmissive, uUseSolidColor, uSolidColor, uAlpha, strideBytes)
            }
            1 -> {
                draws += drawPartList(def.openParts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
                draws += drawPartList(def.state1Parts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
                draws += drawEmbeddedList(def.state1Items, itemMeshFactory, uModel, uIsEmissive, uUseSolidColor, uSolidColor, uAlpha, strideBytes)
            }
            else -> {
                draws += drawPartList(def.openParts, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes)
            }
        }

        // 4. Amber locator beacon tag solely on player death backpacks
        if (prop.type == PropType.CORPSE_BACKPACK && !prop.isNpcExplorerCorpse && playerTagVbo != 0) {
            GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
            GLES30.glUniform1i(uIsEmissive, 1)
            GLES30.glUniform1i(uUseSolidColor, 1)
            GLES30.glUniform3f(uSolidColor, 0.96f, 0.68f, 0.20f)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, playerTagVbo)
            bindAttrs(strideBytes)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 36)
            draws++
        }

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        return draws
    }

    private fun drawPartList(
        parts: List<GpuPart>,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int
    ): Int {
        var draws = 0
        for (i in parts.indices) {
            val p = parts[i]
            if (p.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glUniform1i(uIsEmissive, if (p.isEmissive) 1 else 0)
            if (p.texId != null) {
                GLES30.glUniform1i(uUseSolidColor, 0)
                val tid = textures[p.texId] ?: 0
                if (tid != 0) GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
            } else {
                GLES30.glUniform1i(uUseSolidColor, 1)
                GLES30.glUniform3f(uSolidColor, p.r, p.g, p.b)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
            bindAttrs(strideBytes)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
            if (p.doubleSided) GLES30.glEnable(GLES30.GL_CULL_FACE)
            draws++
        }
        return draws
    }

    private fun drawEmbeddedList(
        items: List<ContainerMeshPrimitives.AttachedItemRef>,
        itemMeshFactory: ItemMeshFactory,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        var draws = 0
        for (i in items.indices) {
            val ref = items[i]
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
        return draws
    }

    private fun bindAttrs(strideBytes: Int) {
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
    }
}
