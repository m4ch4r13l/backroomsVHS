package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.backrooms.vhs.game.ItemType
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
 * Reusable flat-shaded low-poly 3D item mesh factory & GPU cache.
 *
 * Pass 1 (11 items):
 *  - Resources: WOOD_PLANK, SCRAP_METAL, DUCT_TAPE, OLD_CELL, WIRE_PART, RAG_CLEAN, CHEM_TUBE, PAPER_SHEET
 *  - Consumables: ALMOND_WATER, BATTERY_CELL, BANDAGE
 *
 * Pass 2 (9 items):
 *  - Tactical: FLARE, EMPTY_CAN, CHALK_TAPE, NOTE_ITEM
 *  - Equipment/Unique: FLASHLIGHT, WALKIE_RADIO, EXTINGUISHER, CROWBAR, VHS_TAPE
 *
 * Guarantees:
 *  - Unshared per-triangle flat normals and verified CCW outward winding for GL_CULL_FACE.
 *  - Exact world grounding: every item's vertices are normalized so minY == 0.000f.
 *  - Single VBO definition per sub-part cached at startup and shared between world pickups and hand views.
 *  - Startup-only tiny procedural micro-textures (64-128 px, mipmapped linear) strictly for labeled items.
 *  - Zero per-frame allocations (uses pre-allocated scratch matrices).
 */
class ItemMeshFactory {

    companion object {
        val REDESIGNED_ITEMS: Set<ItemType> = setOf(
            // Pass 1 (11 items)
            ItemType.WOOD_PLANK,
            ItemType.SCRAP_METAL,
            ItemType.DUCT_TAPE,
            ItemType.OLD_CELL,
            ItemType.WIRE_PART,
            ItemType.RAG_CLEAN,
            ItemType.CHEM_TUBE,
            ItemType.PAPER_SHEET,
            ItemType.ALMOND_WATER,
            ItemType.BATTERY_CELL,
            ItemType.BANDAGE,
            // Pass 2 (9 items)
            ItemType.FLARE,
            ItemType.EMPTY_CAN,
            ItemType.CHALK_TAPE,
            ItemType.NOTE_ITEM,
            ItemType.FLASHLIGHT,
            ItemType.WALKIE_RADIO,
            ItemType.EXTINGUISHER,
            ItemType.CROWBAR,
            ItemType.VHS_TAPE
        )

        fun isRedesigned(item: ItemType?): Boolean = item != null && item in REDESIGNED_ITEMS

        private fun hex(rgb: Int): FloatArray = floatArrayOf(
            ((rgb shr 16) and 0xFF) / 255f,
            ((rgb shr 8) and 0xFF) / 255f,
            (rgb and 0xFF) / 255f
        )

        // Palette constants matching the 11 reference sheets exactly
        private val WOOD_BASE = hex(0x8C623D)
        private val WOOD_DARK = hex(0x734E2E)
        private val WOOD_LIGHT = hex(0xA1744B)

        private val STEEL_MID = hex(0x666B6E)
        private val STEEL_DARK = hex(0x525659)
        private val RUST = hex(0x8A4E32)

        private val TAPE_OUT = hex(0x7E8387)
        private val TAPE_DARK = hex(0x65696D)
        private val KRAFT_CORE = hex(0x8A6B4A)

        private val CELL_STEEL = hex(0x686E6F)
        private val CELL_STEEL_DARK = hex(0x505557)
        private val CELL_RUST = hex(0x824B30)

        private val WIRE_BLUE = hex(0x466B8A)
        private val WIRE_RED = hex(0x9E4A3E)
        private val WIRE_YELLOW = hex(0xB59B4C)
        private val WIRE_GREEN = hex(0x4F7850)
        private val CONN_DARK = hex(0x35383B)
        private val COPPER = hex(0xB5764C)

        private val RAG_LIGHT = hex(0xCFCAC0)
        private val RAG_DARK = hex(0xABA59A)
        private val RAG_STITCH = hex(0x8A8478)

        private val GLASS_TUBE = hex(0x90B2B8)
        private val CORK = hex(0x6E543E)
        private val LIQUID_AMBER = hex(0xC4702A)
        private val LIQUID_AMBER_TOP = hex(0xD98432)

        private val PAPER_IVORY = hex(0xD8D2C2)
        private val PAPER_BACK = hex(0xC7C0AE)

        private val GLASS_BOTTLE = hex(0x9EBAB7)
        private val CAP_METAL = hex(0x6E655A)
        private val LIQUID_ALMOND = hex(0xCBC69A)
        private val LIQUID_ALMOND_TOP = hex(0xDDD8B0)

        private val BAT_SILVER = hex(0x9EA2A5)
        private val BAT_BRONZE = hex(0x8C6440)

        private val GAUZE_LIGHT = hex(0xC9C2B2)
        private val GAUZE_DARK = hex(0xB0A99A)
        private val CLASP_METAL = hex(0x5D6062)

        // Pass 2 palette constants matching the 9 reference sheets
        private val FLARE_RED = hex(0xAD442E)
        private val FLARE_CAP = hex(0x2D2F31)
        private val FLARE_AMBER = hex(0xD9A736)
        private val FLARE_CREAM = hex(0xD8D2C2)
        private val FLARE_TIP_LIT = hex(0xFF8A28)

        private val CAN_METAL = hex(0x7A7E80)
        private val CAN_METAL_DARK = hex(0x54585A)
        private val CAN_RUST = hex(0x8A583D)
        private val CAN_INSIDE = hex(0x1D1F21)
        private val CAN_TAB = hex(0x9BA0A3)

        private val CHALK_CREAM = hex(0xDBD6C8)
        private val CHALK_KRAFT = hex(0x806244)
        private val CHALK_KRAFT_DARK = hex(0x634A32)

        private val NOTE_BACK = hex(0xC4BAA5)

        private val FLASH_OLIVE = hex(0x4A4E44)
        private val FLASH_DARK = hex(0x3B3E36)
        private val FLASH_AMBER = hex(0xC99A2E)
        private val FLASH_REFLECTOR = hex(0xB8C0C4)
        private val FLASH_LENS_ON = hex(0xFFF6D6)
        private val FLASH_LENS_OFF = hex(0x7C8890)
        private val FLASH_SWITCH = hex(0x232524)

        private val RADIO_BODY = hex(0x383B3D)
        private val RADIO_DARK = hex(0x2B2D2F)
        private val RADIO_ANTENNA = hex(0x222426)
        private val RADIO_LED_RED = hex(0xC83E32)
        private val RADIO_LED_GREEN = hex(0x45B85C)
        private val RADIO_LCD_BG = hex(0x7E9E76)

        private val EXT_RED = hex(0xB83A2A)
        private val EXT_RED_DARK = hex(0x9E2E20)
        private val EXT_BRASS = hex(0x9A8350)
        private val EXT_DARK = hex(0x2F3234)
        private val EXT_PIN = hex(0xB8BCBE)
        private val EXT_GAUGE = hex(0xD8D6CF)

        private val CROW_RED = hex(0x8F3426)
        private val CROW_STEEL_DARK = hex(0x4B4F52)
        private val CROW_STEEL_BRIGHT = hex(0x7C7D7A)

        private val VHS_SHELL = hex(0x282A2C)
        private val VHS_SHELL_DARK = hex(0x1D1F21)
        private val VHS_REEL_WHITE = hex(0xB8B5AA)
        private val VHS_TAPE_DARK = hex(0x222024)
        private val VHS_WINDOW_GLASS = hex(0x7E888C)

        private const val LCD_GLYPHS = "0123456789.PRIV "
        private const val LCD_COLS = 16
        private const val LCD_CHAR_W = 0.0110f
        private const val LCD_CHAR_H = 0.0190f
        private const val LCD_STEP_X = 0.0108f
        private const val LCD_POS_Y = 0.0725f
        private const val LCD_POS_Z = 0.0238f
    }

    data class CpuItemStats(
        val item: ItemType,
        val triangleCount: Int,
        val minY: Float,
        val maxY: Float,
        val partCount: Int
    )

    private enum class ItemTexId {
        OLD_CELL_LABEL,
        CHEM_TUBE_LABEL,
        PAPER_SHEET_TEX,
        ALMOND_WATER_LABEL,
        BATTERY_CELL_LABEL,
        // Pass 2 micro-textures
        EMPTY_CAN_LABEL,
        NOTE_ITEM_TEX,
        WALKIE_LCD_ATLAS,
        EXTINGUISHER_LABEL,
        VHS_FRONT_LABEL,
        VHS_SPINE_LABEL,
        CONTACT_SHADOW
    }

    private enum class DynamicRole {
        NONE,
        FLASHLIGHT_LENS,
        FLARE_TIP
    }

    private class CpuPart(
        val vertices: FloatArray,
        val solidMode: Int, // 0 = textured, 1 = solid flat, 2 = solid w/ subtle specular sheen
        val r: Float,
        val g: Float,
        val b: Float,
        val alpha: Float,
        val texId: ItemTexId? = null,
        val doubleSided: Boolean = false,
        val role: DynamicRole = DynamicRole.NONE
    )

    private class CpuItemDef(
        val parts: List<CpuPart>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float
    )

    private class GpuPart(
        val vboId: Int,
        val vertexCount: Int,
        val solidMode: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val alpha: Float,
        val texId: ItemTexId?,
        val doubleSided: Boolean,
        val role: DynamicRole
    )

    private class GpuItemDef(
        val opaqueParts: List<GpuPart>,
        val translucentParts: List<GpuPart>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float,
        val totalTriangles: Int
    )

    private val items = EnumMap<ItemType, GpuItemDef>(ItemType::class.java)
    private val textures = EnumMap<ItemTexId, Int>(ItemTexId::class.java)
    private val lcdGlyphVbos = IntArray(LCD_COLS)
    private var shadowQuadVbo = 0
    private var isUploaded = false

    // Scratch matrices for zero-allocation rendering
    private val worldMat = FloatArray(16)
    private val shadowMat = FloatArray(16)
    private val lcdCharMat = FloatArray(16)

    /** Triangle counts logged after GPU upload for quick telemetry verification. */
    val triangleCounts = EnumMap<ItemType, Int>(ItemType::class.java)

    /**
     * Builds the CPU-side geometry and stats for any redesigned item without needing a GL context.
     * Useful for verifying triangle counts and minY == 0.000f programmatically.
     */
    fun buildCpuStats(item: ItemType): CpuItemStats {
        val def = buildCpuDefinition(item)
        var tris = 0
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        val stride = MeshBuilder.FLOATS_PER_VERTEX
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
        return CpuItemStats(
            item = item,
            triangleCount = tris,
            minY = if (minY.isFinite()) minY else 0f,
            maxY = if (maxY.isFinite()) maxY else 0f,
            partCount = def.parts.size
        )
    }

    fun uploadToGpu() {
        release()

        // Pass 1 procedural micro-textures (64-128 px) + Pass 2 micro-textures + contact shadow decal
        textures[ItemTexId.OLD_CELL_LABEL] = uploadBitmap(createOldCellLabelBitmap(), mipmap = true)
        textures[ItemTexId.CHEM_TUBE_LABEL] = uploadBitmap(createChemTubeLabelBitmap(), mipmap = true)
        textures[ItemTexId.PAPER_SHEET_TEX] = uploadBitmap(createPaperSheetBitmap(), mipmap = true)
        textures[ItemTexId.ALMOND_WATER_LABEL] = uploadBitmap(createAlmondWaterLabelBitmap(), mipmap = true)
        textures[ItemTexId.BATTERY_CELL_LABEL] = uploadBitmap(createBatteryCellLabelBitmap(), mipmap = true)
        textures[ItemTexId.EMPTY_CAN_LABEL] = uploadBitmap(createEmptyCanLabelBitmap(), mipmap = true)
        textures[ItemTexId.NOTE_ITEM_TEX] = uploadBitmap(createNoteItemBitmap(), mipmap = true)
        textures[ItemTexId.WALKIE_LCD_ATLAS] = uploadBitmap(createWalkieLcdAtlasBitmap(), mipmap = false)
        textures[ItemTexId.EXTINGUISHER_LABEL] = uploadBitmap(createExtinguisherLabelBitmap(), mipmap = true)
        textures[ItemTexId.VHS_FRONT_LABEL] = uploadBitmap(createVhsFrontLabelBitmap(), mipmap = true)
        textures[ItemTexId.VHS_SPINE_LABEL] = uploadBitmap(createVhsSpineLabelBitmap(), mipmap = true)
        textures[ItemTexId.CONTACT_SHADOW] = uploadBitmap(createContactShadowBitmap(), mipmap = false)

        // Pre-cached 1-quad UV glyphs for the walkie-talkie green LCD (zero runtime allocs or uploads)
        for (idx in 0 until LCD_COLS) {
            val u0 = idx.toFloat() / LCD_COLS
            val u1 = (idx + 1).toFloat() / LCD_COLS
            val hw = LCD_CHAR_W * 0.5f
            val hh = LCD_CHAR_H * 0.5f
            val glyphVerts = floatArrayOf(
                -hw, -hh, 0f, 0f, 0f, 1f, u0, 1f, 1f,
                 hw, -hh, 0f, 0f, 0f, 1f, u1, 1f, 1f,
                 hw,  hh, 0f, 0f, 0f, 1f, u1, 0f, 1f,
                -hw, -hh, 0f, 0f, 0f, 1f, u0, 1f, 1f,
                 hw,  hh, 0f, 0f, 0f, 1f, u1, 0f, 1f,
                -hw,  hh, 0f, 0f, 0f, 1f, u0, 0f, 1f
            )
            lcdGlyphVbos[idx] = uploadVbo(glyphVerts)
        }

        // Reusable unit quad lying flat at y = 0.0025f for subtle grounded contact shadow
        val shadowVerts = floatArrayOf(
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f,  1f, 0f, 1f, 0f, 1f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f,  1f, 0f, 1f, 0f, 0f, 1f, 1f,
             1f, 0.0025f, -1f, 0f, 1f, 0f, 1f, 0f, 1f,
            -1f, 0.0025f, -1f, 0f, 1f, 0f, 0f, 0f, 1f
        )
        shadowQuadVbo = uploadVbo(shadowVerts)

        val stride = MeshBuilder.FLOATS_PER_VERTEX
        for (item in REDESIGNED_ITEMS) {
            val def = buildCpuDefinition(item)
            val opaque = ArrayList<GpuPart>(def.parts.size)
            val translucent = ArrayList<GpuPart>(2)
            var tris = 0
            for (cp in def.parts) {
                val vCount = cp.vertices.size / stride
                if (vCount <= 0) continue
                tris += vCount / 3
                val gp = GpuPart(
                    vboId = uploadVbo(cp.vertices),
                    vertexCount = vCount,
                    solidMode = cp.solidMode,
                    r = cp.r,
                    g = cp.g,
                    b = cp.b,
                    alpha = cp.alpha,
                    texId = cp.texId,
                    doubleSided = cp.doubleSided,
                    role = cp.role
                )
                if (cp.alpha < 0.99f) translucent.add(gp) else opaque.add(gp)
            }
            items[item] = GpuItemDef(opaque, translucent, def.shadowRadiusX, def.shadowRadiusZ, tris)
            triangleCounts[item] = tris
        }
        isUploaded = true
    }

    fun markContextLost() {
        items.clear()
        textures.clear()
        triangleCounts.clear()
        for (i in lcdGlyphVbos.indices) lcdGlyphVbos[i] = 0
        shadowQuadVbo = 0
        isUploaded = false
    }

    fun release() {
        if (!isUploaded && shadowQuadVbo == 0 && textures.isEmpty()) return
        val buf = IntArray(1)
        for (def in items.values) {
            for (p in def.opaqueParts) {
                if (p.vboId != 0) {
                    buf[0] = p.vboId
                    GLES30.glDeleteBuffers(1, buf, 0)
                }
            }
            for (p in def.translucentParts) {
                if (p.vboId != 0) {
                    buf[0] = p.vboId
                    GLES30.glDeleteBuffers(1, buf, 0)
                }
            }
        }
        for (i in lcdGlyphVbos.indices) {
            if (lcdGlyphVbos[i] != 0) {
                buf[0] = lcdGlyphVbos[i]
                GLES30.glDeleteBuffers(1, buf, 0)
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
     * Draws a grounded world pickup centered at (x, y, z) with subtle contact shadow underneath.
     * Returns number of draw calls issued (0 if item is not part of this factory).
     */
    fun drawWorldPickup(
        item: ItemType,
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float,
        uModel: Int,
        uIsEmissive: Int,
        uIsGlitch: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val def = items[item] ?: return 0

        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(worldMat, 0, yawDeg, 0f, 1f, 0f)

        var draws = 0
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uIsGlitch, 0)

        // 1. Soft dark contact shadow decal just above the floor
        if (shadowQuadVbo != 0) {
            val sTex = textures[ItemTexId.CONTACT_SHADOW] ?: 0
            if (sTex != 0) {
                System.arraycopy(worldMat, 0, shadowMat, 0, 16)
                Matrix.scaleM(shadowMat, 0, def.shadowRadiusX, 1f, def.shadowRadiusZ)
                GLES30.glUniformMatrix4fv(uModel, 1, false, shadowMat, 0)
                GLES30.glUniform1i(uUseSolidColor, 0)
                GLES30.glUniform1f(uAlpha, 0.56f)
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

        // 2. Opaque parts (solid + labels + inner liquids + cork/caps)
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        for (i in def.opaqueParts.indices) {
            draws += drawPart(
                def.opaqueParts[i],
                uIsEmissive,
                uUseSolidColor,
                uSolidColor,
                uAlpha,
                strideBytes,
                flashlightLit = false,
                flareLit = false
            )
        }

        // Dynamic default LCD label on dropped walkie-talkies ("92.5")
        if (item == ItemType.WALKIE_RADIO) {
            draws += drawWalkieLcdText(worldMat, "92.5", uModel, uIsEmissive, uUseSolidColor, uAlpha, strideBytes)
        }

        // 3. Translucent glass shells (alpha blended after opaque content)
        if (def.translucentParts.isNotEmpty()) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            for (i in def.translucentParts.indices) {
                draws += drawPart(
                    def.translucentParts[i],
                    uIsEmissive,
                    uUseSolidColor,
                    uSolidColor,
                    uAlpha,
                    strideBytes,
                    flashlightLit = false,
                    flareLit = false
                )
            }
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUniform1f(uAlpha, 1f)
        }

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        return draws
    }

    /**
     * Draws a held item using the exact same cached GPU VBOs inside the caller's handSocket matrix.
     * Supports dynamic flashlight lens state, lit flare tip, and live walkie-talkie MHz / PRIV LCD.
     */
    fun drawHeldItem(
        item: ItemType,
        matrix: FloatArray,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int,
        flashlightLit: Boolean = false,
        flareLit: Boolean = false,
        radioDisplayText: String = "92.5"
    ): Boolean {
        if (!isUploaded) return false
        val def = items[item] ?: return false

        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, matrix, 0)
        GLES30.glUniform1f(uAlpha, 1f)

        for (i in def.opaqueParts.indices) {
            drawPart(
                def.opaqueParts[i],
                uIsEmissive,
                uUseSolidColor,
                uSolidColor,
                uAlpha,
                strideBytes,
                flashlightLit = flashlightLit,
                flareLit = flareLit
            )
        }

        if (item == ItemType.WALKIE_RADIO) {
            drawWalkieLcdText(matrix, radioDisplayText, uModel, uIsEmissive, uUseSolidColor, uAlpha, strideBytes)
        }

        if (def.translucentParts.isNotEmpty()) {
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            for (i in def.translucentParts.indices) {
                drawPart(
                    def.translucentParts[i],
                    uIsEmissive,
                    uUseSolidColor,
                    uSolidColor,
                    uAlpha,
                    strideBytes,
                    flashlightLit = flashlightLit,
                    flareLit = flareLit
                )
            }
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUniform1f(uAlpha, 1f)
        }
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        return true
    }

    /** Draws a thrown live flare in world space oriented along its ground rest/flight matrix. */
    fun drawThrownFlare(
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float,
        uModel: Int,
        uIsEmissive: Int,
        uIsGlitch: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val def = items[ItemType.FLARE] ?: return 0
        Matrix.setIdentityM(worldMat, 0)
        Matrix.translateM(worldMat, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(worldMat, 0, yawDeg, 0f, 1f, 0f)
        GLES30.glUniform1i(uIsGlitch, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        var draws = 0
        for (i in def.opaqueParts.indices) {
            draws += drawPart(
                def.opaqueParts[i],
                uIsEmissive,
                uUseSolidColor,
                uSolidColor,
                uAlpha,
                strideBytes,
                flashlightLit = false,
                flareLit = true
            )
        }
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        return draws
    }

    /**
     * Draws an already-cached item directly in a structure's local space using a pre-allocated scratch matrix.
     * Zero extra VBO/texture allocation; leaves all 20 item definitions untouched.
     */
    fun drawEmbeddedItem(
        item: ItemType,
        parentMat: FloatArray,
        tx: Float,
        ty: Float,
        tz: Float,
        rotXDeg: Float,
        rotYDeg: Float,
        rotZDeg: Float,
        scale: Float,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        if (!isUploaded) return 0
        val def = items[item] ?: return 0
        System.arraycopy(parentMat, 0, worldMat, 0, 16)
        Matrix.translateM(worldMat, 0, tx, ty, tz)
        if (rotYDeg != 0f) Matrix.rotateM(worldMat, 0, rotYDeg, 0f, 1f, 0f)
        if (rotXDeg != 0f) Matrix.rotateM(worldMat, 0, rotXDeg, 1f, 0f, 0f)
        if (rotZDeg != 0f) Matrix.rotateM(worldMat, 0, rotZDeg, 0f, 0f, 1f)
        if (scale != 1f) Matrix.scaleM(worldMat, 0, scale, scale, scale)

        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMat, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        var draws = 0
        for (i in def.opaqueParts.indices) {
            draws += drawPart(
                def.opaqueParts[i],
                uIsEmissive,
                uUseSolidColor,
                uSolidColor,
                uAlpha,
                strideBytes,
                flashlightLit = false,
                flareLit = false
            )
        }
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, parentMat, 0)
        return draws
    }

    /** Returns a compact position+normal float array for ghost preview reuse (called once at init). */
    fun buildGhostVerticesForItem(
        item: ItemType,
        tx: Float,
        ty: Float,
        tz: Float,
        rotXDeg: Float,
        rotYDeg: Float,
        rotZDeg: Float,
        scale: Float
    ): FloatArray {
        val def = buildCpuDefinition(item)
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var totalFloats = 0
        for (p in def.parts) {
            if (p.alpha < 0.99f) continue
            totalFloats += (p.vertices.size / stride) * 6
        }
        val ry = rotYDeg * (PI / 180.0)
        val rx = rotXDeg * (PI / 180.0)
        val rz = rotZDeg * (PI / 180.0)
        val cy = cos(ry).toFloat(); val sy = sin(ry).toFloat()
        val cx = cos(rx).toFloat(); val sx = sin(rx).toFloat()
        val cz = cos(rz).toFloat(); val sz = sin(rz).toFloat()

        // Column-major equivalent of T * Ry * Rx * Rz * S
        val r00 = cy * cz + sy * sx * sz
        val r01 = cx * sz
        val r02 = -sy * cz + cy * sx * sz
        val r10 = -cy * sz + sy * sx * cz
        val r11 = cx * cz
        val r12 = sy * sz + cy * sx * cz
        val r20 = sy * cx
        val r21 = -sx
        val r22 = cy * cx

        val out = FloatArray(totalFloats)
        var dst = 0
        for (p in def.parts) {
            if (p.alpha < 0.99f) continue
            val src = p.vertices
            var i = 0
            while (i < src.size) {
                val x = src[i] * scale; val y = src[i + 1] * scale; val z = src[i + 2] * scale
                val nx = src[i + 3]; val ny = src[i + 4]; val nz = src[i + 5]
                out[dst++] = r00 * x + r10 * y + r20 * z + tx
                out[dst++] = r01 * x + r11 * y + r21 * z + ty
                out[dst++] = r02 * x + r12 * y + r22 * z + tz
                out[dst++] = r00 * nx + r10 * ny + r20 * nz
                out[dst++] = r01 * nx + r11 * ny + r21 * nz
                out[dst++] = r02 * nx + r12 * ny + r22 * nz
                i += stride
            }
        }
        return out
    }

    private fun drawWalkieLcdText(
        baseMat: FloatArray,
        rawText: String,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int
    ): Int {
        val atlas = textures[ItemTexId.WALKIE_LCD_ATLAS] ?: return 0
        if (atlas == 0) return 0
        val len = rawText.length.coerceAtMost(5)
        if (len <= 0) return 0
        GLES30.glUniform1i(uIsEmissive, 1)
        GLES30.glUniform1i(uUseSolidColor, 0)
        GLES30.glUniform1f(uAlpha, 1f)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, atlas)
        val totalW = (len - 1) * LCD_STEP_X
        // Facing +Z viewer sees left-to-right along +X (wait: in right-handed OpenGL looking from +Z toward 0, right is +X)
        val startX = -totalW * 0.5f
        var draws = 0
        for (i in 0 until len) {
            val ch = rawText[i].uppercaseChar()
            val gIdx = LCD_GLYPHS.indexOf(ch)
            if (gIdx < 0) continue
            val vbo = lcdGlyphVbos[gIdx]
            if (vbo == 0) continue
            System.arraycopy(baseMat, 0, lcdCharMat, 0, 16)
            Matrix.translateM(lcdCharMat, 0, startX + i * LCD_STEP_X, LCD_POS_Y, LCD_POS_Z)
            GLES30.glUniformMatrix4fv(uModel, 1, false, lcdCharMat, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            bindAttrs(strideBytes)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            draws++
        }
        GLES30.glUniformMatrix4fv(uModel, 1, false, baseMat, 0)
        GLES30.glUniform1i(uIsEmissive, 0)
        return draws
    }

    private fun drawPart(
        p: GpuPart,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        uAlpha: Int,
        strideBytes: Int,
        flashlightLit: Boolean,
        flareLit: Boolean
    ): Int {
        if (p.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE)
        var emissive = 0
        var r = p.r
        var g = p.g
        var b = p.b
        when (p.role) {
            DynamicRole.FLASHLIGHT_LENS -> {
                if (flashlightLit) {
                    emissive = 1
                    r = FLASH_LENS_ON[0]; g = FLASH_LENS_ON[1]; b = FLASH_LENS_ON[2]
                } else {
                    emissive = 0
                    r = FLASH_LENS_OFF[0]; g = FLASH_LENS_OFF[1]; b = FLASH_LENS_OFF[2]
                }
            }
            DynamicRole.FLARE_TIP -> {
                if (flareLit) {
                    emissive = 1
                    r = FLARE_TIP_LIT[0]; g = FLARE_TIP_LIT[1]; b = FLARE_TIP_LIT[2]
                } else {
                    emissive = 0
                    r = FLARE_CAP[0]; g = FLARE_CAP[1]; b = FLARE_CAP[2]
                }
            }
            DynamicRole.NONE -> Unit
        }
        GLES30.glUniform1i(uIsEmissive, emissive)
        if (p.solidMode > 0) {
            GLES30.glUniform1i(uUseSolidColor, p.solidMode)
            GLES30.glUniform3f(uSolidColor, r, g, b)
        } else {
            GLES30.glUniform1i(uUseSolidColor, 0)
            val tid = p.texId?.let { textures[it] } ?: 0
            if (tid != 0) GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tid)
        }
        GLES30.glUniform1f(uAlpha, p.alpha)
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
        val fb = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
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
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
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
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    // =========================================================================
    //  CPU Geometry Builders (Pass 1: 11 items)
    // =========================================================================

    private fun buildCpuDefinition(item: ItemType): CpuItemDef {
        val raw = when (item) {
            ItemType.WOOD_PLANK -> buildWoodPlank()
            ItemType.SCRAP_METAL -> buildScrapMetal()
            ItemType.DUCT_TAPE -> buildDuctTape()
            ItemType.OLD_CELL -> buildOldCell()
            ItemType.WIRE_PART -> buildWirePart()
            ItemType.RAG_CLEAN -> buildRagClean()
            ItemType.CHEM_TUBE -> buildChemTubeLying()
            ItemType.PAPER_SHEET -> buildPaperSheet()
            ItemType.ALMOND_WATER -> buildAlmondWater()
            ItemType.BATTERY_CELL -> buildBatteryCell()
            ItemType.BANDAGE -> buildBandage()
            // Pass 2 (9 items)
            ItemType.FLARE -> buildFlareLying()
            ItemType.EMPTY_CAN -> buildEmptyCan()
            ItemType.CHALK_TAPE -> buildChalkStickLying()
            ItemType.NOTE_ITEM -> buildNoteItem()
            ItemType.FLASHLIGHT -> buildFlashlight()
            ItemType.WALKIE_RADIO -> buildWalkieRadio()
            ItemType.EXTINGUISHER -> buildExtinguisher()
            ItemType.CROWBAR -> buildCrowbarLying()
            ItemType.VHS_TAPE -> buildVhsTape()
            else -> throw IllegalArgumentException("Item $item not in ItemMeshFactory")
        }
        // Guarantee exact world grounding minY == 0.000f across all parts of each item
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var minY = Float.POSITIVE_INFINITY
        for (p in raw.parts) {
            var i = 1
            while (i < p.vertices.size) {
                val y = p.vertices[i]
                if (y < minY) minY = y
                i += stride
            }
        }
        if (!minY.isFinite() || abs(minY) < 1e-6f) return raw
        val shifted = raw.parts.map { p ->
            val copy = p.vertices.copyOf()
            var i = 1
            while (i < copy.size) {
                copy[i] -= minY
                i += stride
            }
            CpuPart(copy, p.solidMode, p.r, p.g, p.b, p.alpha, p.texId, p.doubleSided, p.role)
        }
        return CpuItemDef(shifted, raw.shadowRadiusX, raw.shadowRadiusZ)
    }

    /** 1. WOOD_PLANK — beveled faceted plank with twin end splits/notches (~116 tris). */
    private fun buildWoodPlank(): CpuItemDef {
        val main = FlatBuilder(240)
        val dark = FlatBuilder(140)
        val light = FlatBuilder(140)

        // Build as 3 side-by-side longitudinal slats separated at both ends by crisp V-notches
        // Total length ~0.58m (-0.29..+0.29), width ~0.16m (-0.08..+0.08), thickness 0.038m
        fun addBeveledSlat(x0: Float, x1: Float, z0: Float, z1: Float, yH: Float, tipBevel: Float, midShift: Float) {
            val xm = (x0 + x1) * 0.5f + midShift
            val b = 0.005f
            light.beveledBlock(x0, 0f, z0 + tipBevel * 0.3f, xm, yH, z1 - tipBevel * 0.2f, b, 0.96f)
            main.beveledBlock(xm - 0.002f, 0f, z0 - tipBevel * 0.2f, x1, yH - 0.001f, z1 + tipBevel * 0.3f, b, 0.90f)
        }

        // Three tight planks forming one split weathered board with notches on both ends
        addBeveledSlat(-0.29f, 0.285f, -0.080f, -0.028f, 0.036f, 0.006f, -0.015f)
        addBeveledSlat(-0.275f, 0.295f, -0.024f, 0.026f, 0.038f, 0.004f, 0.020f)
        addBeveledSlat(-0.292f, 0.278f, 0.030f, 0.080f, 0.035f, 0.006f, -0.010f)

        // Subtle dark cross-grain shadow strips bridging the inner gap so the center reads as one plank
        dark.box(-0.18f, 0.004f, -0.030f, 0.18f, 0.031f, 0.032f, 0.72f, 0.78f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(main.toArray(), 1, WOOD_BASE[0], WOOD_BASE[1], WOOD_BASE[2], 1f),
                CpuPart(dark.toArray(), 1, WOOD_DARK[0], WOOD_DARK[1], WOOD_DARK[2], 1f),
                CpuPart(light.toArray(), 1, WOOD_LIGHT[0], WOOD_LIGHT[1], WOOD_LIGHT[2], 1f)
            ),
            shadowRadiusX = 0.34f,
            shadowRadiusZ = 0.13f
        )
    }

    /** 2. SCRAP_METAL — corrugated bent sheet + 2 crossed straps + 5 hex bolts (~180 tris). */
    private fun buildScrapMetal(): CpuItemDef {
        val steel = FlatBuilder(320)
        val steelDark = FlatBuilder(200)
        val rust = FlatBuilder(180)

        // Corrugated bent sheet lying flat (0.34 x 0.30m) using 4x3 rippled height grid
        val cols = 4
        val rows = 3
        val hx = 0.17f
        val hz = 0.15f
        val thick = 0.010f
        fun h(ix: Int, iz: Int): Float {
            val ridge = if (ix % 2 == 0) 0.022f else 0.0f
            val bend = if (iz == 1) 0.014f else if (iz == 2 && ix == 0) 0.012f else 0.004f
            return ridge + bend
        }
        fun px(ix: Int, iz: Int): Float = -hx + (ix.toFloat() / cols) * (hx * 2f) + (if (iz % 2 == 1) 0.010f else -0.006f)
        fun pz(ix: Int, iz: Int): Float = -hz + (iz.toFloat() / rows) * (hz * 2f) + (if (ix == 2) 0.008f else 0f)

        for (iz in 0 until rows) {
            for (ix in 0 until cols) {
                val x00 = px(ix, iz); val z00 = pz(ix, iz); val y00 = h(ix, iz)
                val x10 = px(ix + 1, iz); val z10 = pz(ix + 1, iz); val y10 = h(ix + 1, iz)
                val x11 = px(ix + 1, iz + 1); val z11 = pz(ix + 1, iz + 1); val y11 = h(ix + 1, iz + 1)
                val x01 = px(ix, iz + 1); val z01 = pz(ix, iz + 1); val y01 = h(ix, iz + 1)
                val target = if ((ix == 0 && iz == 0) || (ix == 3 && iz == 2) || (ix == 1 && iz == 2)) rust else steel
                val targetBot = if ((ix + iz) % 3 == 0) rust else steelDark

                // Top face (outward +Y)
                target.triOut(x00, y00 + thick, z00, x01, y01 + thick, z01, x11, y11 + thick, z11, 0f, 1f, 0f, 0.96f)
                target.triOut(x00, y00 + thick, z00, x11, y11 + thick, z11, x10, y10 + thick, z10, 0f, 1f, 0f, 0.92f)
                // Bottom face (outward -Y)
                targetBot.triOut(x00, y00, z00, x11, y11, z11, x01, y01, z01, 0f, -1f, 0f, 0.72f)
                targetBot.triOut(x00, y00, z00, x10, y10, z10, x11, y11, z11, 0f, -1f, 0f, 0.74f)
            }
        }

        // Slightly offset lower corner plate peeking out for layered scrap look
        steelDark.box(-0.19f, 0.002f, -0.11f, 0.06f, 0.011f, 0.14f, 0.78f, 0.84f)

        // Two crossed reinforcing straps hugging the corrugated top
        steelDark.box(-0.18f, 0.036f, -0.042f, 0.18f, 0.052f, -0.006f, 0.88f, 0.98f)
        rust.box(-0.18f, 0.051f, -0.038f, 0.18f, 0.056f, -0.010f, 0.92f, 0.98f)

        steelDark.box(-0.088f, 0.032f, -0.14f, -0.052f, 0.048f, 0.14f, 0.86f, 0.96f)

        // 5 raised hex bolts/rivets along the straps
        val bolts = listOf(
            -0.14f to -0.024f,
            -0.07f to -0.024f,
            0.12f to -0.024f,
            -0.07f to -0.095f,
            -0.07f to 0.085f
        )
        for ((bx, bz) in bolts) {
            steel.yPrism(bx, bz, 0.048f, 0.064f, 0.013f, 0.012f, 6, 0f, 0.92f, 1.0f, capBot = false, capTop = true)
        }

        return CpuItemDef(
            parts = listOf(
                CpuPart(steel.toArray(), 2, STEEL_MID[0], STEEL_MID[1], STEEL_MID[2], 1f),
                CpuPart(steelDark.toArray(), 1, STEEL_DARK[0], STEEL_DARK[1], STEEL_DARK[2], 1f),
                CpuPart(rust.toArray(), 1, RUST[0], RUST[1], RUST[2], 1f)
            ),
            shadowRadiusX = 0.24f,
            shadowRadiusZ = 0.22f
        )
    }

    /** 3. DUCT_TAPE — 12-sided hollow roll w/ stepped side rings, kraft core & peeled tab (~184 tris). */
    private fun buildDuctTape(): CpuItemDef {
        val tapeOut = FlatBuilder(320)
        val tapeDark = FlatBuilder(220)
        val core = FlatBuilder(180)

        val sides = 12
        val h = 0.074f
        val rCoreIn = 0.050f
        val rCoreOut = 0.057f
        val rMid = 0.078f
        val rOut = 0.098f

        // Kraft cardboard hollow inner core (inner wall only; outer edge hidden inside tape)
        core.hollowYRing(0f, 0f, 0.002f, h - 0.002f, rCoreIn, rCoreOut, sides, 0.80f, 0.94f, capTop = true, capBot = true, outerWall = false, innerWall = true)
        // Inner stepped tape layer (top & bottom concentric ring faces only)
        tapeDark.hollowYRing(0f, 0f, 0.001f, h - 0.001f, rCoreOut, rMid, sides, 0.84f, 0.96f, capTop = true, capBot = true, outerWall = false, innerWall = false)
        // Outer tape wrap (outer wall + top & bottom ring faces)
        tapeOut.hollowYRing(0f, 0f, 0f, h, rMid, rOut, sides, 0.88f, 1.0f, capTop = true, capBot = true, outerWall = true, innerWall = false)

        // Small peeled tape tab protruding sideways with crisp kink
        val tabBaseA = 0.35f
        val tx = cos(tabBaseA) * rOut
        val tz = sin(tabBaseA) * rOut
        tapeOut.quadOut(
            tx, 0.002f, tz,
            tx + 0.044f, 0.008f, tz - 0.016f,
            tx + 0.044f, h - 0.002f, tz - 0.016f,
            tx, h - 0.002f, tz,
            1f, 0.2f, 0.4f, 0.94f, 1.0f
        )
        tapeDark.quadOut(
            tx + 0.044f, 0.008f, tz - 0.016f,
            tx + 0.072f, 0.001f, tz - 0.002f,
            tx + 0.072f, h - 0.004f, tz - 0.002f,
            tx + 0.044f, h - 0.002f, tz - 0.016f,
            0.2f, 0.3f, 1f, 0.88f, 0.96f
        )

        return CpuItemDef(
            parts = listOf(
                CpuPart(tapeOut.toArray(), 1, TAPE_OUT[0], TAPE_OUT[1], TAPE_OUT[2], 1f, doubleSided = true),
                CpuPart(tapeDark.toArray(), 1, TAPE_DARK[0], TAPE_DARK[1], TAPE_DARK[2], 1f),
                CpuPart(core.toArray(), 1, KRAFT_CORE[0], KRAFT_CORE[1], KRAFT_CORE[2], 1f)
            ),
            shadowRadiusX = 0.145f,
            shadowRadiusZ = 0.135f
        )
    }

    /** 4. OLD_CELL — 8-sided industrial cylinder, rust edges, hex terminal & hazard label (~148 tris). */
    private fun buildOldCell(): CpuItemDef {
        val steel = FlatBuilder(240)
        val steelDark = FlatBuilder(160)
        val rust = FlatBuilder(140)
        val label = FlatBuilder(160)

        val sides = 8
        val rot = (PI / 8.0).toFloat()
        // Stepped bottom rim & rust collar
        steelDark.yPrism(0f, 0f, 0f, 0.016f, 0.064f, 0.066f, sides, rot, 0.78f, 0.86f, capBot = true, capTop = false)
        rust.yPrism(0f, 0f, 0.016f, 0.028f, 0.066f, 0.061f, sides, rot, 0.82f, 0.88f, capBot = false, capTop = false)
        // Main steel body
        steel.yPrism(0f, 0f, 0.028f, 0.158f, 0.061f, 0.061f, sides, rot, 0.88f, 0.96f, capBot = false, capTop = false)
        // Upper rust collar & stepped top lid
        rust.yPrism(0f, 0f, 0.158f, 0.172f, 0.061f, 0.066f, sides, rot, 0.90f, 0.95f, capBot = false, capTop = true)
        steel.yPrism(0f, 0f, 0.172f, 0.186f, 0.065f, 0.056f, sides, rot, 0.94f, 1.0f, capBot = false, capTop = true)
        steelDark.yPrism(0f, 0f, 0.184f, 0.194f, 0.042f, 0.038f, sides, rot, 0.90f, 0.94f, capBot = false, capTop = true)
        // Hex positive terminal
        steel.yPrism(0f, 0f, 0.194f, 0.214f, 0.021f, 0.019f, 6, 0f, 0.95f, 1.0f, capBot = false, capTop = true)

        // Hazard band label wrapping front + back slightly recessed from side profile corners
        label.cylinderUvArc(0f, 0f, 0.058f, 0.138f, 0.0628f, sides, rot, startFace = 0, faceCount = sides, ao = 0.98f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(steel.toArray(), 2, CELL_STEEL[0], CELL_STEEL[1], CELL_STEEL[2], 1f),
                CpuPart(steelDark.toArray(), 1, CELL_STEEL_DARK[0], CELL_STEEL_DARK[1], CELL_STEEL_DARK[2], 1f),
                CpuPart(rust.toArray(), 1, CELL_RUST[0], CELL_RUST[1], CELL_RUST[2], 1f),
                CpuPart(label.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.OLD_CELL_LABEL)
            ),
            shadowRadiusX = 0.095f,
            shadowRadiusZ = 0.095f
        )
    }

    /** 5. WIRE_PART — tangled 4-color coil + 2 charcoal connectors + copper tips (~228 tris). */
    private fun buildWirePart(): CpuItemDef {
        val blue = FlatBuilder(180)
        val red = FlatBuilder(180)
        val yellow = FlatBuilder(180)
        val green = FlatBuilder(180)
        val conn = FlatBuilder(160)
        val copper = FlatBuilder(120)

        fun loopPts(rx: Float, rz: Float, yBase: Float, phase: Float, twist: Float, openTail: Boolean): List<Vec3> {
            val pts = ArrayList<Vec3>(6)
            val count = if (openTail) 6 else 5
            for (i in 0 until count) {
                val t = i.toFloat() / (count - 1).toFloat()
                val a = phase + t * (if (openTail) 5.5f else (2f * PI.toFloat()))
                val wobbleR = 1f + sin(a * 2f + phase) * 0.09f
                val tailOut = if (openTail && i == count - 1) 0.038f else 0f
                pts.add(
                    Vec3(
                        cos(a) * (rx * wobbleR + tailOut),
                        yBase + sin(a * 2f + twist) * 0.008f + (if (openTail && i == count - 1) 0.005f else 0f),
                        sin(a) * (rz * wobbleR + tailOut)
                    )
                )
            }
            return pts
        }

        // 3-sided open tube loops (lean & crisp low-poly faceted wires)
        blue.tubeAlongCurve(loopPts(0.118f, 0.105f, 0.015f, 0.2f, 0.4f, openTail = true), radius = 0.011f, sides = 3, closed = false)
        red.tubeAlongCurve(loopPts(0.104f, 0.096f, 0.024f, 1.5f, 1.1f, openTail = true), radius = 0.0105f, sides = 3, closed = false)
        yellow.tubeAlongCurve(loopPts(0.090f, 0.088f, 0.032f, 3.1f, 2.0f, openTail = true), radius = 0.010f, sides = 3, closed = false)
        green.tubeAlongCurve(loopPts(0.078f, 0.074f, 0.022f, 0.8f, 2.6f, openTail = false), radius = 0.0095f, sides = 3, closed = true)

        // Charcoal plastic flat clamp connector (top-left of coil)
        conn.box(-0.118f, 0.012f, -0.048f, -0.076f, 0.044f, 0.010f, 0.84f, 0.96f)
        // Charcoal 4-screw terminal block (bottom-right of coil)
        conn.box(0.046f, 0.010f, 0.042f, 0.104f, 0.040f, 0.094f, 0.84f, 0.96f)
        // 4 subtle screw nubs on terminal block
        conn.box(0.056f, 0.040f, 0.052f, 0.068f, 0.047f, 0.064f, 0.90f, 1.0f)
        conn.box(0.082f, 0.040f, 0.052f, 0.094f, 0.047f, 0.064f, 0.90f, 1.0f)
        conn.box(0.056f, 0.040f, 0.072f, 0.068f, 0.047f, 0.084f, 0.90f, 1.0f)
        conn.box(0.082f, 0.040f, 0.072f, 0.094f, 0.047f, 0.084f, 0.90f, 1.0f)

        // Bare copper wire tips protruding cleanly
        copper.box(0.115f, 0.012f, -0.025f, 0.145f, 0.020f, -0.017f, 0.90f, 1.0f)
        copper.box(0.102f, 0.024f, 0.056f, 0.132f, 0.032f, 0.064f, 0.90f, 1.0f)
        copper.box(-0.108f, 0.020f, -0.072f, -0.098f, 0.028f, -0.046f, 0.90f, 1.0f)
        copper.box(-0.082f, 0.018f, 0.084f, -0.054f, 0.026f, 0.092f, 0.90f, 1.0f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(blue.toArray(), 1, WIRE_BLUE[0], WIRE_BLUE[1], WIRE_BLUE[2], 1f),
                CpuPart(red.toArray(), 1, WIRE_RED[0], WIRE_RED[1], WIRE_RED[2], 1f),
                CpuPart(yellow.toArray(), 1, WIRE_YELLOW[0], WIRE_YELLOW[1], WIRE_YELLOW[2], 1f),
                CpuPart(green.toArray(), 1, WIRE_GREEN[0], WIRE_GREEN[1], WIRE_GREEN[2], 1f),
                CpuPart(conn.toArray(), 1, CONN_DARK[0], CONN_DARK[1], CONN_DARK[2], 1f),
                CpuPart(copper.toArray(), 2, COPPER[0], COPPER[1], COPPER[2], 1f)
            ),
            shadowRadiusX = 0.175f,
            shadowRadiusZ = 0.165f
        )
    }

    /** 6. RAG_CLEAN — layered folded beige cloth, lifted corner & dashed stitch accents (~142 tris). */
    private fun buildRagClean(): CpuItemDef {
        val light = FlatBuilder(240)
        val dark = FlatBuilder(160)
        val stitch = FlatBuilder(80)

        // Bottom fold layer
        light.box(-0.125f, 0.0f, -0.110f, 0.125f, 0.018f, 0.110f, 0.80f, 0.90f)
        // Recessed shadow crease between bottom and middle layers
        dark.box(-0.118f, 0.018f, -0.104f, 0.116f, 0.030f, 0.102f, 0.72f, 0.80f)
        // Middle fold layer slightly offset
        light.box(-0.120f, 0.030f, -0.108f, 0.126f, 0.048f, 0.108f, 0.86f, 0.94f)
        // Recessed inner fold gap
        dark.box(-0.112f, 0.048f, -0.100f, 0.114f, 0.058f, 0.098f, 0.74f, 0.82f)

        // Top wrinkled faceted cloth surface (3x3 wavy grid) with turned-up front-right corner!
        val n = 2
        val yBase = 0.058f
        val xVals = floatArrayOf(-0.122f, 0.0f, 0.118f)
        val zVals = floatArrayOf(-0.108f, 0.0f, 0.105f)
        val hMap = arrayOf(
            floatArrayOf(0.016f, 0.010f, 0.018f),
            floatArrayOf(0.008f, 0.004f, 0.012f),
            floatArrayOf(0.014f, 0.010f, 0.036f) // lifted corner at (+X, +Z)
        )
        for (iz in 0 until n) {
            for (ix in 0 until n) {
                val x00 = xVals[ix]; val z00 = zVals[iz]; val y00 = yBase + hMap[iz][ix]
                val x10 = xVals[ix + 1]; val z10 = zVals[iz]; val y10 = yBase + hMap[iz][ix + 1]
                val x11 = xVals[ix + 1]; val z11 = zVals[iz + 1]; val y11 = yBase + hMap[iz + 1][ix + 1]
                val x01 = xVals[ix]; val z01 = zVals[iz + 1]; val y01 = yBase + hMap[iz + 1][ix]
                light.triOut(x00, y00, z00, x01, y01, z01, x11, y11, z11, 0f, 1f, 0f, 0.96f)
                light.triOut(x00, y00, z00, x11, y11, z11, x10, y10, z10, 0f, 1f, 0f, 0.92f)
            }
        }
        // Solid edge skirt under the wavy top
        light.box(-0.120f, 0.056f, -0.106f, 0.116f, 0.068f, 0.102f, 0.88f, 0.94f)
        // Turned-up folded corner underside flap
        dark.triOut(0.055f, yBase + 0.014f, 0.102f, 0.118f, yBase + 0.036f, 0.105f, 0.116f, yBase + 0.012f, 0.042f, 0.3f, -0.8f, 0.4f, 0.82f)

        // Subtle dashed stitch marks near front and right borders
        for (i in 0..3) {
            val sx = -0.095f + i * 0.042f
            stitch.quadOut(sx, yBase + 0.016f, 0.078f, sx + 0.022f, yBase + 0.016f, 0.078f, sx + 0.022f, yBase + 0.016f, 0.086f, sx, yBase + 0.016f, 0.086f, 0f, 1f, 0f, 0.90f, 0.90f)
        }
        for (i in 0..2) {
            val sz = -0.075f + i * 0.046f
            stitch.quadOut(0.086f, yBase + 0.017f, sz, 0.094f, yBase + 0.017f, sz, 0.094f, yBase + 0.017f, sz + 0.024f, 0.086f, yBase + 0.017f, sz + 0.024f, 0f, 1f, 0f, 0.90f, 0.90f)
        }

        return CpuItemDef(
            parts = listOf(
                CpuPart(light.toArray(), 1, RAG_LIGHT[0], RAG_LIGHT[1], RAG_LIGHT[2], 1f, doubleSided = true),
                CpuPart(dark.toArray(), 1, RAG_DARK[0], RAG_DARK[1], RAG_DARK[2], 1f, doubleSided = true),
                CpuPart(stitch.toArray(), 1, RAG_STITCH[0], RAG_STITCH[1], RAG_STITCH[2], 1f, doubleSided = true)
            ),
            shadowRadiusX = 0.165f,
            shadowRadiusZ = 0.15f
        )
    }

    /** 7. CHEM_TUBE — octagonal glass test tube, cork, ~75% amber liquid, kraft warning label (~156 tris). Lying on its side! */
    private fun buildChemTubeLying(): CpuItemDef {
        val cork = FlatBuilder(140)
        val liqBody = FlatBuilder(140)
        val liqTop = FlatBuilder(64)
        val label = FlatBuilder(64)
        val glass = FlatBuilder(220)

        val sides = 8
        val rot = 0f
        // Built upright first (0..0.245m), then rotated onto its side along X so it rests realistically on minY = 0.0
        // Tapered conical bottom + body + thick top rim (glass translucent shell)
        glass.yPrism(0f, 0f, 0.0f, 0.024f, 0.004f, 0.023f, sides, rot, 0.88f, 0.96f, capBot = true, capTop = false)
        glass.yPrism(0f, 0f, 0.024f, 0.194f, 0.023f, 0.023f, sides, rot, 0.92f, 1.0f, capBot = false, capTop = false)
        glass.yPrism(0f, 0f, 0.194f, 0.212f, 0.0285f, 0.0285f, sides, rot, 0.94f, 1.0f, capBot = true, capTop = true)

        // Inner ~75% amber-orange liquid
        liqBody.yPrism(0f, 0f, 0.010f, 0.028f, 0.004f, 0.0195f, sides, rot, 0.86f, 0.94f, capBot = true, capTop = false)
        liqBody.yPrism(0f, 0f, 0.028f, 0.156f, 0.0195f, 0.0195f, sides, rot, 0.92f, 0.98f, capBot = false, capTop = false)
        // Brighter top meniscus disc
        liqTop.yPrism(0f, 0f, 0.155f, 0.157f, 0.0195f, 0.0195f, sides, rot, 1.0f, 1.0f, capBot = false, capTop = true)

        // Cork stopper slightly tapered into rim
        cork.yPrism(0f, 0f, 0.188f, 0.214f, 0.019f, 0.021f, sides, rot, 0.80f, 0.90f, capBot = true, capTop = false)
        cork.yPrism(0f, 0f, 0.214f, 0.244f, 0.021f, 0.0245f, sides, rot, 0.90f, 1.0f, capBot = false, capTop = true)

        // Small kraft warning label curving symmetrically across the 2 front faces (45..135 deg, centered on +Z)
        label.cylinderUvArc(0f, 0f, 0.088f, 0.142f, 0.0245f, sides, rot, startFace = 1, faceCount = 2, ao = 1.0f)

        // Rotate all parts -90 deg around Z (+Y upright -> +X right) so the tube lies naturally on its side on the ground!
        fun rotSide(arr: FloatArray): FloatArray = rotateVertsZ(arr, -90f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(rotSide(cork.toArray()), 1, CORK[0], CORK[1], CORK[2], 1f),
                CpuPart(rotSide(liqBody.toArray()), 1, LIQUID_AMBER[0], LIQUID_AMBER[1], LIQUID_AMBER[2], 1f),
                CpuPart(rotSide(liqTop.toArray()), 1, LIQUID_AMBER_TOP[0], LIQUID_AMBER_TOP[1], LIQUID_AMBER_TOP[2], 1f),
                CpuPart(rotSide(label.toArray()), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.CHEM_TUBE_LABEL, doubleSided = true),
                CpuPart(rotSide(glass.toArray()), 2, GLASS_TUBE[0], GLASS_TUBE[1], GLASS_TUBE[2], 0.42f)
            ),
            shadowRadiusX = 0.155f,
            shadowRadiusZ = 0.055f
        )
    }

    /** 8. PAPER_SHEET — wavy crumpled triangulated ivory sheet w/ 2 folded corners (~76 tris). */
    private fun buildPaperSheet(): CpuItemDef {
        val front = FlatBuilder(140)
        val back = FlatBuilder(120)

        // 3x4 grid = 12 quads = 24 triangles top + 24 back + 4 corner fold triangles = ~52 tris
        val cols = 3
        val rows = 4
        val hx = 0.105f
        val hz = 0.135f
        val hGrid = arrayOf(
            floatArrayOf(0.012f, 0.004f, 0.016f, 0.006f),
            floatArrayOf(0.004f, 0.018f, 0.006f, 0.012f),
            floatArrayOf(0.014f, 0.003f, 0.015f, 0.004f),
            floatArrayOf(0.006f, 0.012f, 0.002f, 0.010f),
            floatArrayOf(0.010f, 0.004f, 0.014f, 0.022f)
        )
        fun py(ix: Int, iz: Int) = hGrid[iz][ix]
        fun px(ix: Int) = -hx + (ix.toFloat() / cols) * hx * 2f
        fun pz(iz: Int) = -hz + (iz.toFloat() / rows) * hz * 2f
        val thick = 0.003f

        for (iz in 0 until rows) {
            for (ix in 0 until cols) {
                // Skip tiny corner cut at top-right and bottom-right to fold them back crisply
                val x0 = px(ix); val x1 = px(ix + 1)
                val z0 = pz(iz); val z1 = pz(iz + 1)
                val u0 = ix.toFloat() / cols; val u1 = (ix + 1).toFloat() / cols
                val v0 = iz.toFloat() / rows; val v1 = (iz + 1).toFloat() / rows
                val y00 = py(ix, iz); val y10 = py(ix + 1, iz)
                val y11 = py(ix + 1, iz + 1); val y01 = py(ix, iz + 1)

                front.triUv(
                    x0, y00 + thick, z0, u0, v0,
                    x0, y01 + thick, z1, u0, v1,
                    x1, y11 + thick, z1, u1, v1,
                    0f, 1f, 0f, 0.98f
                )
                front.triUv(
                    x0, y00 + thick, z0, u0, v0,
                    x1, y11 + thick, z1, u1, v1,
                    x1, y10 + thick, z0, u1, v0,
                    0f, 1f, 0f, 0.93f
                )
                back.triOut(x0, y00, z0, x1, y11, z1, x0, y01, z1, 0f, -1f, 0f, 0.80f)
                back.triOut(x0, y00, z0, x1, y10, z0, x1, y11, z1, 0f, -1f, 0f, 0.82f)
            }
        }
        // Two crisp folded corner dog-ears (top-right and bottom-right)
        back.triOut(hx - 0.045f, 0.011f, -hz, hx, 0.024f, -hz + 0.045f, hx - 0.036f, 0.022f, -hz + 0.036f, 0.3f, 0.9f, -0.3f, 0.94f)
        back.triOut(hx - 0.042f, 0.014f, hz, hx - 0.036f, 0.028f, hz - 0.038f, hx, 0.026f, hz - 0.042f, 0.3f, 0.9f, 0.3f, 0.94f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(front.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.PAPER_SHEET_TEX, doubleSided = true),
                CpuPart(back.toArray(), 1, PAPER_BACK[0], PAPER_BACK[1], PAPER_BACK[2], 1f, doubleSided = true)
            ),
            shadowRadiusX = 0.145f,
            shadowRadiusZ = 0.17f
        )
    }

    /** 9. ALMOND_WATER — octagonal translucent glass bottle, cream liquid, ridged cap, front-ONLY label (~164 tris). */
    private fun buildAlmondWater(): CpuItemDef {
        val cap = FlatBuilder(140)
        val liq = FlatBuilder(120)
        val liqTop = FlatBuilder(48)
        val label = FlatBuilder(64)
        val glass = FlatBuilder(240)

        val sides = 8
        val rot = (PI / 8.0).toFloat()

        // Inner ~80% cloudy cream-yellow liquid
        liq.yPrism(0f, 0f, 0.014f, 0.156f, 0.047f, 0.047f, sides, rot, 0.90f, 0.98f, capBot = true, capTop = false)
        liqTop.yPrism(0f, 0f, 0.155f, 0.157f, 0.047f, 0.047f, sides, rot, 1.0f, 1.0f, capBot = false, capTop = true)

        // Weathered ridged metal cap at top (lean 2-tier ridged silhouette)
        cap.yPrism(0f, 0f, 0.228f, 0.244f, 0.032f, 0.032f, sides, rot, 0.86f, 0.96f, capBot = true, capTop = false)
        cap.yPrism(0f, 0f, 0.244f, 0.260f, 0.030f, 0.028f, sides, rot, 0.95f, 1.0f, capBot = false, capTop = true)

        // Complete beige rectangular label STRICTLY on the 3 front-facing facets (22.5..157.5 deg, centered on +Z)
        // Zero wrapping onto profile/side faces!
        label.cylinderUvArc(0f, 0f, 0.064f, 0.132f, 0.0565f, sides, rot, startFace = 0, faceCount = 3, ao = 1.0f)

        // Translucent octagonal glass bottle shell (base rim -> body -> beveled shoulder -> narrow neck -> lip)
        glass.yPrism(0f, 0f, 0.0f, 0.012f, 0.051f, 0.055f, sides, rot, 0.84f, 0.92f, capBot = true, capTop = false)
        glass.yPrism(0f, 0f, 0.012f, 0.160f, 0.055f, 0.055f, sides, rot, 0.92f, 1.0f, capBot = false, capTop = false)
        glass.yPrism(0f, 0f, 0.160f, 0.194f, 0.055f, 0.027f, sides, rot, 0.96f, 1.0f, capBot = false, capTop = false)
        glass.yPrism(0f, 0f, 0.194f, 0.220f, 0.027f, 0.027f, sides, rot, 0.92f, 0.98f, capBot = false, capTop = false)
        glass.yPrism(0f, 0f, 0.220f, 0.230f, 0.031f, 0.031f, sides, rot, 0.95f, 1.0f, capBot = true, capTop = true)

        return CpuItemDef(
            parts = listOf(
                CpuPart(cap.toArray(), 2, CAP_METAL[0], CAP_METAL[1], CAP_METAL[2], 1f),
                CpuPart(liq.toArray(), 1, LIQUID_ALMOND[0], LIQUID_ALMOND[1], LIQUID_ALMOND[2], 1f),
                CpuPart(liqTop.toArray(), 1, LIQUID_ALMOND_TOP[0], LIQUID_ALMOND_TOP[1], LIQUID_ALMOND_TOP[2], 1f),
                CpuPart(label.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.ALMOND_WATER_LABEL, doubleSided = true),
                CpuPart(glass.toArray(), 2, GLASS_BOTTLE[0], GLASS_BOTTLE[1], GLASS_BOTTLE[2], 0.40f)
            ),
            shadowRadiusX = 0.088f,
            shadowRadiusZ = 0.088f
        )
    }

    /** 10. BATTERY_CELL — clean 10-sided modern cylinder, silver base, bronze top, hex terminal (~138 tris). */
    private fun buildBatteryCell(): CpuItemDef {
        val silver = FlatBuilder(140)
        val bronze = FlatBuilder(140)
        val body = FlatBuilder(180)

        val sides = 10
        val rot = 0f
        // Silver-gray bottom base ring
        silver.yPrism(0f, 0f, 0.0f, 0.016f, 0.047f, 0.050f, sides, rot, 0.84f, 0.96f, capBot = true, capTop = true)
        // Textured modern navy + industrial yellow body (u=0.5 centered strictly on the flat +Z front face)
        body.cylinderUvArc(0f, 0f, 0.016f, 0.180f, 0.049f, sides, (-PI / 2.0 - PI / 10.0).toFloat(), startFace = 0, faceCount = sides, ao = 1.0f)
        // Copper-bronze top collar ring
        bronze.yPrism(0f, 0f, 0.180f, 0.194f, 0.051f, 0.049f, sides, rot, 0.92f, 1.0f, capBot = true, capTop = true)
        // Silver top disc + raised positive hex terminal
        silver.yPrism(0f, 0f, 0.194f, 0.199f, 0.036f, 0.034f, sides, rot, 0.94f, 0.98f, capBot = false, capTop = true)
        silver.yPrism(0f, 0f, 0.199f, 0.214f, 0.018f, 0.016f, 6, 0f, 0.96f, 1.0f, capBot = false, capTop = true)

        return CpuItemDef(
            parts = listOf(
                CpuPart(silver.toArray(), 2, BAT_SILVER[0], BAT_SILVER[1], BAT_SILVER[2], 1f),
                CpuPart(bronze.toArray(), 2, BAT_BRONZE[0], BAT_BRONZE[1], BAT_BRONZE[2], 1f),
                CpuPart(body.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.BATTERY_CELL_LABEL)
            ),
            shadowRadiusX = 0.080f,
            shadowRadiusZ = 0.080f
        )
    }

    /** 11. BANDAGE — thick horizontal gauze roll w/ hollow center, spiral side rings & metal clasp (~184 tris). */
    private fun buildBandage(): CpuItemDef {
        val gauze = FlatBuilder(320)
        val gauzeDark = FlatBuilder(220)
        val clasp = FlatBuilder(96)

        val sides = 10
        val hx = 0.080f
        val rHole = 0.018f
        val rMid = 0.036f
        val rOut = 0.056f
        val yc = rOut // so bottom touches exact y = 0.0

        // Hollow inner core wall + inner spiral end-caps (zero hidden interior cylinder walls)
        gauzeDark.hollowXRing(-hx, hx, yc, 0f, rHole, rMid - 0.002f, sides, 0.80f, 0.92f, capEnds = true, outerWall = false, innerWall = true)
        // Concentric stepped spiral side rings on both end caps (x = -hx and x = +hx)
        gauze.hollowXRing(-hx + 0.003f, hx - 0.003f, yc, 0f, rMid - 0.002f, rMid + 0.006f, sides, 0.90f, 0.98f, capEnds = true, outerWall = false, innerWall = false)
        gauzeDark.hollowXRing(-hx + 0.006f, hx - 0.006f, yc, 0f, rMid + 0.006f, rOut - 0.008f, sides, 0.82f, 0.92f, capEnds = true, outerWall = false, innerWall = false)
        gauze.hollowXRing(-hx, hx, yc, 0f, rOut - 0.008f, rOut, sides, 0.90f, 1.0f, capEnds = true, outerWall = true, innerWall = false)

        // Slightly proud outer flap hugging the front face (+Z)
        gauze.box(-0.038f, yc - 0.022f, rOut - 0.004f, 0.038f, yc + 0.030f, rOut + 0.008f, 0.92f, 1.0f)
        // Tiny peeled corner edge on the flap
        gauzeDark.box(-0.036f, yc + 0.024f, rOut + 0.006f, 0.036f, yc + 0.031f, rOut + 0.011f, 0.85f, 0.95f)

        // Dark gray metal clasp with twin gripper bars holding the loose flap on the front
        clasp.box(-0.014f, yc - 0.012f, rOut + 0.007f, 0.014f, yc + 0.016f, rOut + 0.013f, 0.90f, 1.0f)
        clasp.box(-0.016f, yc + 0.012f, rOut + 0.006f, 0.016f, yc + 0.018f, rOut + 0.015f, 0.92f, 1.0f)
        clasp.box(-0.016f, yc - 0.014f, rOut + 0.006f, 0.016f, yc - 0.008f, rOut + 0.015f, 0.92f, 1.0f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(gauze.toArray(), 1, GAUZE_LIGHT[0], GAUZE_LIGHT[1], GAUZE_LIGHT[2], 1f),
                CpuPart(gauzeDark.toArray(), 1, GAUZE_DARK[0], GAUZE_DARK[1], GAUZE_DARK[2], 1f),
                CpuPart(clasp.toArray(), 2, CLASP_METAL[0], CLASP_METAL[1], CLASP_METAL[2], 1f)
            ),
            shadowRadiusX = 0.12f,
            shadowRadiusZ = 0.095f
        )
    }

    // =========================================================================
    //  Startup Procedural Micro-Textures (ONLY the 5 labeled items + shadow)
    // =========================================================================

    private fun createOldCellLabelBitmap(): Bitmap {
        val w = 128; val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFA89444.toInt())

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Subtle aged vertical scuffs
        p.color = 0x55824B30.toInt()
        c.drawRect(8f, 0f, 22f, h.toFloat(), p)
        c.drawRect(78f, 0f, 94f, h.toFloat(), p)
        p.color = 0x44686E6F.toInt()
        c.drawRect(36f, 22f, 52f, 38f, p)
        c.drawRect(102f, 24f, 118f, 40f, p)

        // Diagonal black hazard stripes along top & bottom bands
        p.color = 0xFF262628.toInt()
        p.strokeWidth = 7f
        var x = -20f
        while (x < w + 24) {
            c.drawLine(x, 16f, x + 16f, -2f, p)
            c.drawLine(x, h + 2f, x + 16f, h - 16f, p)
            x += 18f
        }
        return bmp
    }

    private fun createChemTubeLabelBitmap(): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFB5945A.toInt())

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Soft weathered border
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF6E543E.toInt()
        c.drawRect(2f, 2f, s - 2f, s - 2f, p)

        // Warning triangle
        val tri = Path().apply {
            moveTo(s * 0.5f, 10f)
            lineTo(s - 12f, 44f)
            lineTo(12f, 44f)
            close()
        }
        p.strokeWidth = 3.2f
        p.color = 0xFF23201E.toInt()
        c.drawPath(tri, p)

        // Minimal radiation trefoil inside triangle (clean geometric icon, zero illegible text)
        p.style = Paint.Style.FILL
        val cx = s * 0.5f; val cy = 32f
        c.drawCircle(cx, cy, 3.2f, p)
        val oval = RectF(cx - 10f, cy - 10f, cx + 10f, cy + 10f)
        c.drawArc(oval, -120f, 60f, true, p)
        c.drawArc(oval, 0f, 60f, true, p)
        c.drawArc(oval, 120f, 60f, true, p)

        // Two short dark bars under triangle
        p.strokeWidth = 2.5f
        c.drawLine(16f, 51f, s - 16f, 51f, p)
        c.drawLine(22f, 56f, s - 22f, 56f, p)
        return bmp
    }

    private fun createPaperSheetBitmap(): Bitmap {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFD8D2C2.toInt())

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xAA8A8578.toInt()
        p.strokeWidth = 1.6f
        p.style = Paint.Style.STROKE

        // Faint left vertical margin line
        c.drawLine(20f, 14f, 19f, s - 14f, p)

        // Wavy handwritten-style horizontal lines
        val rows = floatArrayOf(24f, 36f, 46f, 58f, 70f, 82f, 94f, 106f)
        val lengths = floatArrayOf(58f, 92f, 80f, 88f, 52f, 84f, 42f, 46f)
        for (i in rows.indices) {
            val y = rows[i]
            val path = Path()
            path.moveTo(28f, y)
            var x = 28f
            val endX = (28f + lengths[i]).coerceAtMost(s - 14f)
            while (x < endX) {
                val dy = if (((x.toInt() / 8 + i) % 2) == 0) -1.5f else 1.5f
                path.lineTo((x + 6f).coerceAtMost(endX), y + dy)
                x += 8f
            }
            c.drawPath(path, p)
        }

        // Small sketch grid in bottom-right corner
        p.color = 0x998A8578.toInt()
        p.strokeWidth = 1.3f
        val gx0 = 80f; val gy0 = 84f; val gs = 34f
        for (i in 0..3) {
            val o = i * (gs / 3f)
            c.drawLine(gx0 + o, gy0 - 4f, gx0 + o, gy0 + gs + 4f, p)
            c.drawLine(gx0 - 4f, gy0 + o, gx0 + gs + 4f, gy0 + o, p)
        }
        return bmp
    }

    private fun createAlmondWaterLabelBitmap(): Bitmap {
        val w = 128; val h = 96
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFCBBFA2.toInt())

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Subtle aged vignette edges
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF9F8E6F.toInt()
        c.drawRect(2f, 2f, w - 2f, h - 2f, p)

        // Complete crisp Spanish title centered cleanly (NEVER clipped at edges)
        p.style = Paint.Style.FILL
        p.color = 0xFF2B241D.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = 18.5f
        c.drawText("AGUA DE", w * 0.5f, 30f, p)
        p.textSize = 16.5f
        c.drawText("ALMENDRAS", w * 0.5f, 50f, p)

        // Flanking dashes around the almond icon
        p.color = 0x886C5840.toInt()
        p.strokeWidth = 2f
        c.drawLine(18f, 70f, 38f, 70f, p)
        c.drawLine(w - 38f, 70f, w - 18f, 70f, p)

        // Small illustrated almond icon
        c.save()
        c.translate(w * 0.5f, 71f)
        c.rotate(-25f)
        val almond = Path().apply {
            moveTo(-12f, 0f)
            quadTo(-1f, -9f, 12f, 0f)
            quadTo(-1f, 9f, -12f, 0f)
            close()
        }
        p.color = 0xFF8C5B2E.toInt()
        c.drawPath(almond, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f
        p.color = 0xFF472C14.toInt()
        c.drawPath(almond, p)
        c.restore()
        return bmp
    }

    private fun createBatteryCellLabelBitmap(): Bitmap {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // Navy lower body (#2B3E57)
        c.drawColor(0xFF2B3E57.toInt())

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Upper industrial yellow band (#D9B036)
        p.color = 0xFFD9B036.toInt()
        c.drawRect(0f, 0f, s.toFloat(), 40f, p)
        // Thin accent stripes
        c.drawRect(0f, 44f, s.toFloat(), 48f, p)
        c.drawRect(0f, s - 8f, s.toFloat(), s.toFloat(), p)

        // Front-centered diagonal yellow gauge bars (middle-lower stripe)
        val cx = s * 0.5f
        p.color = 0xFFD9B036.toInt()
        c.drawRect(cx - 16f, 48f, cx + 16f, s - 6f, p)
        // Diagonal navy cutouts creating yellow gauge bars
        p.color = 0xFF2B3E57.toInt()
        p.strokeWidth = 6f
        for (i in 0..3) {
            val y = 62f + i * 14f
            c.drawLine(cx - 20f, y - 5f, cx + 20f, y + 7f, p)
        }

        // Dark navy hexagonal lightning-bolt icon centered on upper yellow band
        val hy = 21f
        val hr = 14f
        val hex = Path()
        for (i in 0..5) {
            val a = (i * PI / 3.0 - PI / 2.0).toFloat()
            val px = cx + cos(a) * hr
            val py = hy + sin(a) * hr
            if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
        }
        hex.close()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF2B3E57.toInt()
        c.drawPath(hex, p)

        val bolt = Path().apply {
            moveTo(cx + 2f, hy - 10f)
            lineTo(cx - 5f, hy + 1f)
            lineTo(cx + 0.5f, hy + 1f)
            lineTo(cx - 2f, hy + 10f)
            lineTo(cx + 5.5f, hy - 1f)
            lineTo(cx - 0.5f, hy - 1f)
            close()
        }
        p.style = Paint.Style.FILL
        c.drawPath(bolt, p)
        return bmp
    }

    private fun createContactShadowBitmap(): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(s * s)
        val half = s * 0.5f
        for (y in 0 until s) {
            for (x in 0 until s) {
                val dx = (x + 0.5f - half) / half
                val dy = (y + 0.5f - half) / half
                val r = sqrt(dx * dx + dy * dy).coerceAtMost(1f)
                val a = ((1f - r) * (1f - r) * 200f).toInt().coerceIn(0, 255)
                pixels[y * s + x] = (a shl 24) or 0x050506
            }
        }
        bmp.setPixels(pixels, 0, s, 0, 0, s, s)
        return bmp
    }

    // =========================================================================
    //  CPU Geometry Builders (Pass 2: 9 remaining items)
    // =========================================================================

    /** 12. FLARE — octagonal safety-red tube with grip ridges, charcoal caps, amber/cream stripes (lying flat on ground). */
    private fun buildFlareLying(): CpuItemDef {
        val red = FlatBuilder(450)
        val cap = FlatBuilder(240)
        val amber = FlatBuilder(160)
        val cream = FlatBuilder(160)
        val tip = FlatBuilder(90)

        // Build upright along Y centered on (0, 0), then rotate 90 deg around Z so it lies flat on ground
        // Total height 0.34m (-0.17..+0.17), tube radius 0.024m
        red.yPrism(0f, 0f, -0.135f, 0.135f, 0.024f, 0.024f, 8, 0.39f, 0.88f, 0.96f, capBot = false, capTop = false)
        // 4 subtle grip ridge rings on upper third
        for (i in 0 until 4) {
            val ry = 0.025f + i * 0.017f
            red.hollowYRing(0f, 0f, ry, ry + 0.008f, 0.023f, 0.027f, 8, 0.92f, 0.98f, capTop = true, capBot = true, outerWall = true, innerWall = false)
        }
        // Charcoal hexagonal end caps on both ends
        cap.yPrism(0f, 0f, -0.170f, -0.134f, 0.0285f, 0.0295f, 6, 0f, 0.78f, 0.88f, capBot = true, capTop = true)
        cap.yPrism(0f, 0f, 0.134f, 0.168f, 0.0295f, 0.0285f, 6, 0f, 0.86f, 0.96f, capBot = true, capTop = true)
        // Thin amber stripes top & bottom
        amber.hollowYRing(0f, 0f, 0.112f, 0.123f, 0.0235f, 0.0252f, 8, 0.95f, 1.0f, capTop = false, capBot = false, outerWall = true, innerWall = false)
        amber.hollowYRing(0f, 0f, -0.122f, -0.111f, 0.0235f, 0.0252f, 8, 0.92f, 0.98f, capTop = false, capBot = false, outerWall = true, innerWall = false)
        // Cream indicator bars on front band
        cream.box(-0.014f, 0.098f, 0.022f, 0.014f, 0.105f, 0.0255f, 0.95f, 1.0f)
        cream.box(-0.013f, -0.098f, 0.022f, 0.013f, -0.093f, 0.0255f, 0.94f, 0.98f)
        cream.box(-0.010f, -0.106f, 0.022f, 0.010f, -0.102f, 0.0255f, 0.94f, 0.98f)
        // Top ignition disk (dynamic emissive tip when lit)
        tip.yPrism(0f, 0f, 0.167f, 0.178f, 0.018f, 0.012f, 6, 0f, 0.95f, 1.0f, capBot = false, capTop = true)

        return CpuItemDef(
            parts = listOf(
                CpuPart(rotateVertsZ(red.toArray(), 90f), 1, FLARE_RED[0], FLARE_RED[1], FLARE_RED[2], 1f),
                CpuPart(rotateVertsZ(cap.toArray(), 90f), 1, FLARE_CAP[0], FLARE_CAP[1], FLARE_CAP[2], 1f),
                CpuPart(rotateVertsZ(amber.toArray(), 90f), 1, FLARE_AMBER[0], FLARE_AMBER[1], FLARE_AMBER[2], 1f),
                CpuPart(rotateVertsZ(cream.toArray(), 90f), 1, FLARE_CREAM[0], FLARE_CREAM[1], FLARE_CREAM[2], 1f),
                CpuPart(rotateVertsZ(tip.toArray(), 90f), 1, FLARE_TIP_LIT[0], FLARE_TIP_LIT[1], FLARE_TIP_LIT[2], 1f, role = DynamicRole.FLARE_TIP)
            ),
            shadowRadiusX = 0.21f,
            shadowRadiusZ = 0.06f
        )
    }

    /** 13. EMPTY_CAN — dented decagonal tin, dark hollow interior, angled open lid with pull-tab & peeled label. */
    private fun buildEmptyCan(): CpuItemDef {
        val metal = FlatBuilder(620)
        val rust = FlatBuilder(180)
        val inside = FlatBuilder(240)
        val tab = FlatBuilder(160)
        val label = FlatBuilder(120)

        val sides = 10
        val step = (2.0 * PI / sides).toFloat()
        val ys = floatArrayOf(0f, 0.042f, 0.088f, 0.132f, 0.172f)
        val rs = floatArrayOf(0.060f, 0.061f, 0.056f, 0.061f, 0.060f)

        // Outer body rings with faceted dent on front-right faces (indices 2..4 on middle ring)
        for (ring in 0 until ys.size - 1) {
            for (i in 0 until sides) {
                val a0 = i * step; val a1 = (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val ox = (c0 + c1) * 0.5f; val oz = (s0 + s1) * 0.5f
                val r0a = rs[ring] - if (ring == 2 && (i == 2 || i == 3)) 0.009f else 0f
                val r0b = rs[ring] - if (ring == 2 && (i == 1 || i == 2)) 0.009f else 0f
                val r1a = rs[ring + 1] - if (ring == 1 && (i == 2 || i == 3)) 0.009f else 0f
                val r1b = rs[ring + 1] - if (ring == 1 && (i == 1 || i == 2)) 0.009f else 0f
                val target = if ((i == 2 && ring == 2) || (i == 7 && ring == 0) || (i == 5 && ring == 3)) rust else metal
                val x0 = c0 * r0a; val z0 = s0 * r0a
                val x1 = c1 * r0b; val z1 = s1 * r0b
                val x2 = c1 * r1b; val z2 = s1 * r1b
                val x3 = c0 * r1a; val z3 = s0 * r1a
                val ao = 0.80f + 0.045f * ring
                // Split along opposite diagonal inside dent for crisp triangular facets
                target.triOut(x0, ys[ring], z0, x1, ys[ring], z1, x2, ys[ring + 1], z2, ox, 0f, oz, ao)
                target.triOut(x0, ys[ring], z0, x2, ys[ring + 1], z2, x3, ys[ring + 1], z3, ox, 0f, oz, ao * 0.94f)
            }
        }
        // Bottom cap + top & bottom rolled rims
        metal.yPrism(0f, 0f, 0f, 0.008f, 0.0625f, 0.0625f, sides, 0f, 0.78f, 0.86f, capBot = true, capTop = false)
        metal.hollowYRing(0f, 0f, 0.168f, 0.178f, 0.055f, 0.063f, sides, 0.90f, 0.98f, capTop = true, capBot = true, outerWall = true, innerWall = false)
        // Dark hollow interior wall + recessed floor
        inside.hollowYRing(0f, 0f, 0.015f, 0.175f, 0.0545f, 0.055f, sides, 0.35f, 0.50f, capTop = false, capBot = false, outerWall = false, innerWall = true)
        inside.yPrism(0f, 0f, 0.012f, 0.016f, 0.055f, 0.055f, sides, 0f, 0.30f, 0.35f, capBot = false, capTop = true)

        // Open angled lid hinged near (-0.01, 0.174, -0.052) tilted up toward +Y/+Z
        val lidPts = arrayOf(
            floatArrayOf(-0.044f, 0.176f, -0.046f),
            floatArrayOf( 0.044f, 0.176f, -0.046f),
            floatArrayOf( 0.050f, 0.214f,  0.012f),
            floatArrayOf(-0.050f, 0.214f,  0.012f)
        )
        metal.quadOut(lidPts[0][0], lidPts[0][1], lidPts[0][2], lidPts[1][0], lidPts[1][1], lidPts[1][2], lidPts[2][0], lidPts[2][1], lidPts[2][2], lidPts[3][0], lidPts[3][1], lidPts[3][2], 0f, 0.85f, -0.52f, 0.92f, 0.98f)
        metal.quadOut(lidPts[3][0], lidPts[3][1], lidPts[3][2], lidPts[2][0], lidPts[2][1], lidPts[2][2], lidPts[1][0], lidPts[1][1], lidPts[1][2], lidPts[0][0], lidPts[0][1], lidPts[0][2], 0f, -0.85f, 0.52f, 0.72f, 0.78f)
        // Small pull-tab ring lifted above the lid
        tab.hollowYRing(0f, -0.008f, 0.216f, 0.222f, 0.011f, 0.020f, 6, 0.90f, 1.0f, capTop = true, capBot = true)

        // Partially peeled paper label on front-left (+Z/-X) side (purely geometric bars + barcode)
        val rotOff = (-PI / 2.0 - step / 2.0).toFloat()
        label.cylinderUvArc(0f, 0f, 0.028f, 0.145f, 0.0635f, sides, rotOff, startFace = 4, faceCount = 4, ao = 0.96f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(metal.toArray(), 1, CAN_METAL[0], CAN_METAL[1], CAN_METAL[2], 1f),
                CpuPart(rust.toArray(), 1, CAN_RUST[0], CAN_RUST[1], CAN_RUST[2], 1f),
                CpuPart(inside.toArray(), 1, CAN_INSIDE[0], CAN_INSIDE[1], CAN_INSIDE[2], 1f),
                CpuPart(tab.toArray(), 1, CAN_TAB[0], CAN_TAB[1], CAN_TAB[2], 1f, doubleSided = true),
                CpuPart(label.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.EMPTY_CAN_LABEL, doubleSided = true)
            ),
            shadowRadiusX = 0.088f,
            shadowRadiusZ = 0.088f
        )
    }

    /** 14. CHALK_TAPE — thick octagonal cream chalk stick with blunt worn tip & kraft paper sleeve (lying flat). */
    private fun buildChalkStickLying(): CpuItemDef {
        val chalk = FlatBuilder(280)
        val kraft = FlatBuilder(220)
        val flap = FlatBuilder(80)

        // Build upright along Y (-0.078..+0.078), then rotate flat along X
        chalk.yPrism(0f, 0f, -0.078f, 0.042f, 0.021f, 0.020f, 8, 0.39f, 0.88f, 0.96f, capBot = true, capTop = false)
        // Blunt faceted worn tip cone
        chalk.yPrism(0f, 0f, 0.042f, 0.068f, 0.020f, 0.011f, 8, 0.39f, 0.94f, 0.98f, capBot = false, capTop = true)
        // Crumpled kraft brown paper sleeve wrapped around middle third
        kraft.hollowYRing(0f, 0f, -0.032f, 0.026f, 0.0205f, 0.0238f, 8, 0.86f, 0.95f, capTop = true, capBot = true, outerWall = true, innerWall = false)
        // Slight overlapping folded edge flap along the sleeve
        flap.box(0.014f, -0.030f, 0.013f, 0.0255f, 0.022f, 0.021f, 0.92f, 0.98f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(rotateVertsZ(chalk.toArray(), 90f), 1, CHALK_CREAM[0], CHALK_CREAM[1], CHALK_CREAM[2], 1f),
                CpuPart(rotateVertsZ(kraft.toArray(), 90f), 1, CHALK_KRAFT[0], CHALK_KRAFT[1], CHALK_KRAFT[2], 1f),
                CpuPart(rotateVertsZ(flap.toArray(), 90f), 1, CHALK_KRAFT_DARK[0], CHALK_KRAFT_DARK[1], CHALK_KRAFT_DARK[2], 1f)
            ),
            shadowRadiusX = 0.11f,
            shadowRadiusZ = 0.048f
        )
    }

    /** 15. NOTE_ITEM — quarter-folded & unfolded ivory double sheet with crossed crease facets & bent corners. */
    private fun buildNoteItem(): CpuItemDef {
        val top = FlatBuilder(240)
        val back = FlatBuilder(140)

        val nx = 4
        val nz = 4
        val halfX = 0.115f
        val halfZ = 0.145f
        fun sheetY(ix: Int, iz: Int): Float {
            val u = ix.toFloat() / nx
            val v = iz.toFloat() / nz
            val cx = abs(u - 0.5f) * 2f
            val cz = abs(v - 0.5f) * 2f
            // Subtle quarter-fold valley along center cross (ix==2 or iz==2)
            var h = 0.008f + (cx * 0.009f + cz * 0.011f)
            if (ix == 2) h -= 0.006f
            if (iz == 2) h -= 0.006f
            // Slightly lifted/curled corners (top-right and bottom-right)
            if (ix == nx && iz == 0) h += 0.018f
            if (ix == nx && iz == nz) h += 0.015f
            if (ix == 0 && iz == 0) h += 0.007f
            return h.coerceAtLeast(0.003f)
        }

        val yGrid = Array(nx + 1) { ix -> FloatArray(nz + 1) { iz -> sheetY(ix, iz) } }
        for (ix in 0 until nx) {
            for (iz in 0 until nz) {
                val x0 = -halfX + (ix.toFloat() / nx) * (halfX * 2f)
                val x1 = -halfX + ((ix + 1).toFloat() / nx) * (halfX * 2f)
                val z0 = -halfZ + (iz.toFloat() / nz) * (halfZ * 2f)
                val z1 = -halfZ + ((iz + 1).toFloat() / nz) * (halfZ * 2f)
                val u0 = ix.toFloat() / nx; val u1 = (ix + 1).toFloat() / nx
                val v0 = iz.toFloat() / nz; val v1 = (iz + 1).toFloat() / nz
                val y00 = yGrid[ix][iz]; val y10 = yGrid[ix + 1][iz]
                val y11 = yGrid[ix + 1][iz + 1]; val y01 = yGrid[ix][iz + 1]
                val ao = 0.90f + ((ix + iz) % 2) * 0.05f
                top.triUv(x0, y00, z0, u0, v0, x0, y01, z1, u0, v1, x1, y11, z1, u1, v1, 0f, 1f, 0f, ao)
                top.triUv(x0, y00, z0, u0, v0, x1, y11, z1, u1, v1, x1, y10, z0, u1, v0, 0f, 1f, 0f, ao * 0.96f)
            }
        }
        // Subtle second folded layer underneath slightly offset for authentic double-sheet feel
        back.box(-halfX + 0.008f, 0f, -halfZ - 0.004f, halfX - 0.004f, 0.004f, halfZ + 0.005f, 0.78f, 0.86f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(top.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.NOTE_ITEM_TEX, doubleSided = true),
                CpuPart(back.toArray(), 1, NOTE_BACK[0], NOTE_BACK[1], NOTE_BACK[2], 1f)
            ),
            shadowRadiusX = 0.16f,
            shadowRadiusZ = 0.19f
        )
    }

    /** 16. FLASHLIGHT — flared olive/gunmetal head, amber rings, yellow-framed slide switch, parabolic reflector & live lens. */
    private fun buildFlashlight(): CpuItemDef {
        val body = FlatBuilder(420)
        val dark = FlatBuilder(320)
        val amber = FlatBuilder(220)
        val reflector = FlatBuilder(180)
        val lens = FlatBuilder(90)
        val sw = FlatBuilder(120)

        // Oriented forward along +Z (tail at z=-0.18, head lens at z=+0.19) so handSocket aim matches naturally
        fun zPrism(target: FlatBuilder, z0: Float, z1: Float, r0: Float, r1: Float, sides: Int, ao0: Float, ao1: Float, capBack: Boolean, capFront: Boolean) {
            val step = (2.0 * PI / sides).toFloat()
            for (i in 0 until sides) {
                val a0 = i * step + (step * 0.5f); val a1 = (i + 1) * step + (step * 0.5f)
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val ox = (c0 + c1) * 0.5f; val oy = (s0 + s1) * 0.5f
                target.quadOut(c0 * r0, s0 * r0, z0, c1 * r0, s1 * r0, z0, c1 * r1, s1 * r1, z1, c0 * r1, s0 * r1, z1, ox, oy, 0f, ao0, ao1)
                if (capFront && r1 > 1e-4f) target.triOut(0f, 0f, z1, c0 * r1, s0 * r1, z1, c1 * r1, s1 * r1, z1, 0f, 0f, 1f, ao1)
                if (capBack && r0 > 1e-4f) target.triOut(0f, 0f, z0, c1 * r0, s1 * r0, z0, c0 * r0, s0 * r0, z0, 0f, 0f, -1f, ao0)
            }
        }

        // Tail cap + lanyard loop at -Z
        dark.box(-0.014f, -0.008f, -0.205f, 0.014f, 0.008f, -0.178f, 0.78f, 0.88f)
        zPrism(body, -0.180f, -0.140f, 0.036f, 0.038f, 8, 0.82f, 0.90f, capBack = true, capFront = false)
        // Rear amber ring
        zPrism(amber, -0.140f, -0.122f, 0.039f, 0.039f, 8, 0.94f, 0.98f, capBack = false, capFront = false)
        // Ribbed grip barrel
        zPrism(dark, -0.122f, 0.008f, 0.034f, 0.034f, 8, 0.82f, 0.90f, capBack = false, capFront = false)
        // 4 chunky longitudinal grip ribs on barrel
        body.box(-0.007f, 0.028f, -0.114f, 0.007f, 0.038f, -0.002f, 0.90f, 0.95f)
        body.box(-0.007f, -0.038f, -0.114f, 0.007f, -0.028f, -0.002f, 0.74f, 0.80f)
        body.box(0.028f, -0.007f, -0.114f, 0.038f, 0.007f, -0.002f, 0.86f, 0.90f)
        body.box(-0.038f, -0.007f, -0.114f, -0.028f, 0.007f, -0.002f, 0.86f, 0.90f)
        // Switch neck + yellow-framed slide switch on top (+Y)
        zPrism(body, 0.008f, 0.080f, 0.036f, 0.038f, 8, 0.88f, 0.94f, capBack = false, capFront = false)
        amber.box(-0.016f, 0.032f, 0.022f, 0.016f, 0.044f, 0.068f, 0.95f, 1.0f)
        sw.box(-0.010f, 0.042f, 0.030f, 0.010f, 0.052f, 0.054f, 0.82f, 0.92f)
        // Flared octagonal head + front amber ring + outer bezel
        zPrism(body, 0.080f, 0.128f, 0.038f, 0.058f, 8, 0.88f, 0.96f, capBack = false, capFront = false)
        zPrism(amber, 0.128f, 0.140f, 0.060f, 0.060f, 8, 0.95f, 1.0f, capBack = false, capFront = false)
        zPrism(body, 0.140f, 0.188f, 0.061f, 0.062f, 8, 0.90f, 0.98f, capBack = false, capFront = false)
        // Inner reflector ring + recessed lens (emissive when ON, cool glass/metal when OFF)
        zPrism(reflector, 0.146f, 0.186f, 0.028f, 0.052f, 8, 0.90f, 0.98f, capBack = true, capFront = false)
        zPrism(lens, 0.178f, 0.184f, 0.046f, 0.046f, 8, 0.96f, 1.0f, capBack = false, capFront = true)

        return CpuItemDef(
            parts = listOf(
                CpuPart(body.toArray(), 1, FLASH_OLIVE[0], FLASH_OLIVE[1], FLASH_OLIVE[2], 1f),
                CpuPart(dark.toArray(), 1, FLASH_DARK[0], FLASH_DARK[1], FLASH_DARK[2], 1f),
                CpuPart(amber.toArray(), 1, FLASH_AMBER[0], FLASH_AMBER[1], FLASH_AMBER[2], 1f),
                CpuPart(reflector.toArray(), 2, FLASH_REFLECTOR[0], FLASH_REFLECTOR[1], FLASH_REFLECTOR[2], 1f),
                CpuPart(sw.toArray(), 1, FLASH_SWITCH[0], FLASH_SWITCH[1], FLASH_SWITCH[2], 1f),
                CpuPart(lens.toArray(), 1, FLASH_LENS_ON[0], FLASH_LENS_ON[1], FLASH_LENS_ON[2], 1f, role = DynamicRole.FLASHLIGHT_LENS)
            ),
            shadowRadiusX = 0.09f,
            shadowRadiusZ = 0.23f
        )
    }

    /** 17. WALKIE_RADIO — rugged charcoal transceiver with antenna, knobs, speaker slots, belt clip, LEDs & live LCD. */
    private fun buildWalkieRadio(): CpuItemDef {
        val body = FlatBuilder(240)
        val dark = FlatBuilder(320)
        val antenna = FlatBuilder(140)
        val lcdBg = FlatBuilder(60)
        val ledR = FlatBuilder(60)
        val ledG = FlatBuilder(60)

        // Rugged chamfered body upright (standing on base y = 0.0), front facing +Z
        body.beveledBlock(-0.048f, 0f, -0.021f, 0.048f, 0.165f, 0.021f, 0.006f, 0.94f)
        // Tapered rubber antenna on top-left (-X when viewing +Z front face)
        antenna.yPrism(-0.031f, 0f, 0.162f, 0.184f, 0.011f, 0.009f, 6, 0f, 0.84f, 0.92f, capBot = false, capTop = false)
        antenna.yPrism(-0.031f, 0f, 0.184f, 0.278f, 0.008f, 0.0045f, 6, 0f, 0.88f, 0.96f, capBot = false, capTop = true)
        // Two top rotary knobs
        dark.yPrism(0.004f, 0f, 0.162f, 0.194f, 0.013f, 0.011f, 8, 0f, 0.86f, 0.96f, capBot = false, capTop = true)
        dark.yPrism(0.032f, 0f, 0.162f, 0.186f, 0.010f, 0.009f, 8, 0f, 0.86f, 0.96f, capBot = false, capTop = true)
        // Recessed LCD bezel & sage-green backlit background plate
        dark.box(-0.034f, 0.056f, 0.019f, 0.034f, 0.088f, 0.0225f, 0.82f, 0.88f)
        lcdBg.box(-0.030f, 0.060f, 0.0215f, 0.030f, 0.084f, 0.0230f, 0.98f, 1.0f)
        // 5 horizontal speaker grill slots on upper front face (clean angular look matching ref)
        for (i in 0 until 5) {
            val gy = 0.100f + i * 0.010f
            dark.box(-0.030f, gy, 0.0195f, 0.030f, gy + 0.0045f, 0.0232f, 0.72f, 0.82f)
        }
        // Ribbed side PTT button on right edge (+X)
        dark.box(0.046f, 0.086f, -0.012f, 0.054f, 0.132f, 0.012f, 0.84f, 0.94f)
        // Rear belt clip on -Z
        dark.box(-0.022f, 0.048f, -0.031f, 0.022f, 0.150f, -0.022f, 0.78f, 0.88f)
        // Red & green tiny status LEDs below LCD
        ledR.box(0.010f, 0.042f, 0.020f, 0.019f, 0.048f, 0.0238f, 0.98f, 1.0f)
        ledG.box(0.023f, 0.042f, 0.020f, 0.032f, 0.048f, 0.0238f, 0.98f, 1.0f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(body.toArray(), 1, RADIO_BODY[0], RADIO_BODY[1], RADIO_BODY[2], 1f),
                CpuPart(dark.toArray(), 1, RADIO_DARK[0], RADIO_DARK[1], RADIO_DARK[2], 1f),
                CpuPart(antenna.toArray(), 1, RADIO_ANTENNA[0], RADIO_ANTENNA[1], RADIO_ANTENNA[2], 1f),
                CpuPart(lcdBg.toArray(), 1, RADIO_LCD_BG[0], RADIO_LCD_BG[1], RADIO_LCD_BG[2], 1f),
                CpuPart(ledR.toArray(), 1, RADIO_LED_RED[0], RADIO_LED_RED[1], RADIO_LED_RED[2], 1f),
                CpuPart(ledG.toArray(), 1, RADIO_LED_GREEN[0], RADIO_LED_GREEN[1], RADIO_LED_GREEN[2], 1f)
            ),
            shadowRadiusX = 0.08f,
            shadowRadiusZ = 0.06f
        )
    }

    /** 18. EXTINGUISHER — decagonal red cylinder, brass valve, gauge, lever+pin, hose & nozzle, clean label. */
    private fun buildExtinguisher(): CpuItemDef {
        val red = FlatBuilder(320)
        val redDark = FlatBuilder(140)
        val brass = FlatBuilder(160)
        val dark = FlatBuilder(380)
        val pin = FlatBuilder(80)
        val gauge = FlatBuilder(80)
        val label = FlatBuilder(120)

        val sides = 10
        val step = (2.0 * PI / sides).toFloat()
        // Base ring + main red cylinder + beveled shoulder cone
        redDark.yPrism(0f, 0f, 0f, 0.052f, 0.100f, 0.102f, sides, 0f, 0.80f, 0.90f, capBot = true, capTop = false)
        red.yPrism(0f, 0f, 0.052f, 0.398f, 0.102f, 0.102f, sides, 0f, 0.88f, 0.98f, capBot = false, capTop = false)
        red.yPrism(0f, 0f, 0.398f, 0.456f, 0.102f, 0.036f, sides, 0f, 0.94f, 1.0f, capBot = false, capTop = true)
        // Brass valve assembly + collar
        brass.yPrism(0f, 0f, 0.454f, 0.512f, 0.028f, 0.026f, 6, 0f, 0.90f, 1.0f, capBot = false, capTop = true)
        // Small circular pressure gauge facing +Z
        gauge.box(-0.026f, 0.468f, 0.028f, 0.026f, 0.516f, 0.044f, 0.94f, 1.0f)
        // Dark lever & lower fixed handle + safety pin ring
        dark.box(-0.015f, 0.512f, -0.095f, 0.015f, 0.530f, 0.018f, 0.84f, 0.94f)
        dark.box(-0.015f, 0.478f, -0.088f, 0.015f, 0.494f, -0.014f, 0.80f, 0.90f)
        pin.hollowXRing(-0.022f, -0.012f, 0.514f, -0.010f, 0.012f, 0.018f, 6, 0.92f, 1.0f)
        // Horizontal dark clamp band holding curved black hose on +X side
        dark.hollowYRing(0f, 0f, 0.195f, 0.218f, 0.099f, 0.109f, sides, 0.82f, 0.92f, capTop = true, capBot = true, outerWall = true, innerWall = false)
        // Curved black hose from valve (+X) down to clamp & conical nozzle
        val hosePts = listOf(
            Vec3(0.024f, 0.492f, 0f),
            Vec3(0.095f, 0.472f, 0.01f),
            Vec3(0.132f, 0.390f, 0.015f),
            Vec3(0.128f, 0.230f, 0.015f),
            Vec3(0.126f, 0.135f, 0.015f)
        )
        dark.tubeAlongCurve(hosePts, 0.015f, 5, closed = false)
        dark.yPrism(0.126f, 0.015f, 0.068f, 0.140f, 0.028f, 0.015f, 6, 0f, 0.82f, 0.92f, capBot = true, capTop = true)
        // Clean cream front label ("EXTINTOR" + geometric pictograms)
        val rotOff = (-PI / 2.0 - step / 2.0).toFloat()
        label.cylinderUvArc(0f, 0f, 0.228f, 0.382f, 0.1045f, sides, rotOff, startFace = 4, faceCount = 3, ao = 0.98f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(red.toArray(), 1, EXT_RED[0], EXT_RED[1], EXT_RED[2], 1f),
                CpuPart(redDark.toArray(), 1, EXT_RED_DARK[0], EXT_RED_DARK[1], EXT_RED_DARK[2], 1f),
                CpuPart(brass.toArray(), 2, EXT_BRASS[0], EXT_BRASS[1], EXT_BRASS[2], 1f),
                CpuPart(dark.toArray(), 1, EXT_DARK[0], EXT_DARK[1], EXT_DARK[2], 1f),
                CpuPart(pin.toArray(), 2, EXT_PIN[0], EXT_PIN[1], EXT_PIN[2], 1f),
                CpuPart(gauge.toArray(), 1, EXT_GAUGE[0], EXT_GAUGE[1], EXT_GAUGE[2], 1f),
                CpuPart(label.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.EXTINGUISHER_LABEL)
            ),
            shadowRadiusX = 0.15f,
            shadowRadiusZ = 0.14f
        )
    }

    /** 19. CROWBAR — octagonal steel bar with worn red shaft, curved gooseneck claw & chisel wedge (lying flat). */
    private fun buildCrowbarLying(): CpuItemDef {
        val red = FlatBuilder(200)
        val steelDark = FlatBuilder(240)
        val steelBright = FlatBuilder(140)

        // Build along X lying flat on ground (y = 0..0.036m), curved gooseneck in XZ plane
        // Main center red shaft
        val mainPts = listOf(
            Vec3(-0.18f, 0.018f, 0f),
            Vec3( 0.17f, 0.018f, 0f)
        )
        red.tubeAlongCurve(mainPts, 0.016f, 6, closed = false)
        // Dark steel transitions & curved gooseneck arch
        val neckPts = listOf(
            Vec3(0.16f, 0.018f, 0f),
            Vec3(0.24f, 0.018f, 0.012f),
            Vec3(0.29f, 0.018f, 0.056f),
            Vec3(0.26f, 0.018f, 0.105f),
            Vec3(0.20f, 0.018f, 0.118f)
        )
        steelDark.tubeAlongCurve(neckPts, 0.016f, 6, closed = false)
        // Bifurcated nail-puller claw tips (two separated steel prongs with notch between)
        steelBright.box(0.150f, 0.004f, 0.098f, 0.210f, 0.014f, 0.128f, 0.90f, 0.98f)
        steelBright.box(0.150f, 0.022f, 0.098f, 0.210f, 0.032f, 0.128f, 0.90f, 0.98f)
        // Lower dark steel shank + flattened chisel wedge
        val tailPts = listOf(
            Vec3(-0.17f, 0.018f, 0f),
            Vec3(-0.26f, 0.018f, -0.008f)
        )
        steelDark.tubeAlongCurve(tailPts, 0.016f, 6, closed = false)
        steelBright.box(-0.335f, 0.010f, -0.028f, -0.255f, 0.026f, 0.010f, 0.88f, 0.98f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(red.toArray(), 1, CROW_RED[0], CROW_RED[1], CROW_RED[2], 1f),
                CpuPart(steelDark.toArray(), 2, CROW_STEEL_DARK[0], CROW_STEEL_DARK[1], CROW_STEEL_DARK[2], 1f),
                CpuPart(steelBright.toArray(), 2, CROW_STEEL_BRIGHT[0], CROW_STEEL_BRIGHT[1], CROW_STEEL_BRIGHT[2], 1f)
            ),
            shadowRadiusX = 0.34f,
            shadowRadiusZ = 0.11f
        )
    }

    /** 20. VHS_TAPE — matte black shell, flip-top flap seam, twin white reels behind windows, front & spine labels. */
    private fun buildVhsTape(): CpuItemDef {
        val shell = FlatBuilder(220)
        val dark = FlatBuilder(160)
        val reels = FlatBuilder(200)
        val tape = FlatBuilder(120)
        val frontLabel = FlatBuilder(60)
        val spineLabel = FlatBuilder(60)
        val glass = FlatBuilder(80)

        // Lying flat on ground (0.24 x 0.036 x 0.14 m), spine on +Z
        shell.beveledBlock(-0.120f, 0f, -0.070f, 0.120f, 0.036f, 0.070f, 0.004f, 0.92f)
        // Flip-top lid seam along -Z edge
        dark.box(-0.120f, 0.033f, -0.070f, 0.120f, 0.0385f, -0.044f, 0.84f, 0.92f)
        // Recessed window wells + white toothed spools + dark magnetic tape
        dark.box(-0.098f, 0.031f, -0.024f, -0.038f, 0.0365f, 0.036f, 0.55f, 0.65f)
        dark.box(0.038f, 0.031f, -0.024f, 0.098f, 0.0365f, 0.036f, 0.55f, 0.65f)
        reels.yPrism(-0.068f, 0.006f, 0.032f, 0.0372f, 0.020f, 0.020f, 8, 0f, 0.94f, 1.0f, capBot = false, capTop = true)
        reels.yPrism(0.068f, 0.006f, 0.032f, 0.0372f, 0.020f, 0.020f, 8, 0f, 0.94f, 1.0f, capBot = false, capTop = true)
        tape.yPrism(-0.068f, 0.006f, 0.032f, 0.0368f, 0.026f, 0.026f, 8, 0f, 0.72f, 0.80f, capBot = false, capTop = true)
        tape.yPrism(0.068f, 0.006f, 0.032f, 0.0368f, 0.026f, 0.026f, 8, 0f, 0.72f, 0.80f, capBot = false, capTop = true)

        // Cream front label ("CINTA VHS / RECORD") on top center
        frontLabel.triUv(-0.035f, 0.0374f, -0.026f, 0f, 0f, -0.035f, 0.0374f, 0.038f, 0f, 1f, 0.035f, 0.0374f, 0.038f, 1f, 1f, 0f, 1f, 0f, 0.98f)
        frontLabel.triUv(-0.035f, 0.0374f, -0.026f, 0f, 0f, 0.035f, 0.0374f, 0.038f, 1f, 1f, 0.035f, 0.0374f, -0.026f, 1f, 0f, 0f, 1f, 0f, 0.98f)
        // Cream spine label ("CINTA VHS") on +Z edge
        spineLabel.triUv(-0.098f, 0.006f, 0.0708f, 0f, 1f, 0.098f, 0.006f, 0.0708f, 1f, 1f, 0.098f, 0.030f, 0.0708f, 1f, 0f, 0f, 0f, 1f, 0.98f)
        spineLabel.triUv(-0.098f, 0.006f, 0.0708f, 0f, 1f, 0.098f, 0.030f, 0.0708f, 1f, 0f, -0.098f, 0.030f, 0.0708f, 0f, 0f, 0f, 0f, 1f, 0.98f)
        // Translucent acrylic windows over both reels
        glass.triOut(-0.096f, 0.0376f, -0.022f, -0.096f, 0.0376f, 0.034f, -0.040f, 0.0376f, 0.034f, 0f, 1f, 0f, 1f)
        glass.triOut(-0.096f, 0.0376f, -0.022f, -0.040f, 0.0376f, 0.034f, -0.040f, 0.0376f, -0.022f, 0f, 1f, 0f, 1f)
        glass.triOut(0.040f, 0.0376f, -0.022f, 0.040f, 0.0376f, 0.034f, 0.096f, 0.0376f, 0.034f, 0f, 1f, 0f, 1f)
        glass.triOut(0.040f, 0.0376f, -0.022f, 0.096f, 0.0376f, 0.034f, 0.096f, 0.0376f, -0.022f, 0f, 1f, 0f, 1f)

        return CpuItemDef(
            parts = listOf(
                CpuPart(shell.toArray(), 1, VHS_SHELL[0], VHS_SHELL[1], VHS_SHELL[2], 1f),
                CpuPart(dark.toArray(), 1, VHS_SHELL_DARK[0], VHS_SHELL_DARK[1], VHS_SHELL_DARK[2], 1f),
                CpuPart(tape.toArray(), 1, VHS_TAPE_DARK[0], VHS_TAPE_DARK[1], VHS_TAPE_DARK[2], 1f),
                CpuPart(reels.toArray(), 1, VHS_REEL_WHITE[0], VHS_REEL_WHITE[1], VHS_REEL_WHITE[2], 1f),
                CpuPart(frontLabel.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.VHS_FRONT_LABEL),
                CpuPart(spineLabel.toArray(), 0, 1f, 1f, 1f, 1f, texId = ItemTexId.VHS_SPINE_LABEL),
                CpuPart(glass.toArray(), 2, VHS_WINDOW_GLASS[0], VHS_WINDOW_GLASS[1], VHS_WINDOW_GLASS[2], 0.28f)
            ),
            shadowRadiusX = 0.14f,
            shadowRadiusZ = 0.095f
        )
    }

    // =========================================================================
    //  Startup-Only Procedural Micro-Textures (Pass 2: 64-128 px)
    // =========================================================================

    private fun createEmptyCanLabelBitmap(): Bitmap {
        val w = 96; val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFCBBBA0.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Retro red/rust band across top (pure geometric stripes, zero broken text)
        p.color = 0xFF8C4132.toInt()
        c.drawRect(0f, 6f, w.toFloat(), 20f, p)
        p.color = 0xFF6B533E.toInt()
        c.drawRect(0f, 22f, w.toFloat(), 25f, p)
        // Subtle aged placeholder horizontal stripes
        p.color = 0xFF5A5246.toInt()
        c.drawRect(10f, 32f, 52f, 35f, p)
        c.drawRect(10f, 39f, 46f, 42f, p)
        c.drawRect(10f, 46f, 38f, 49f, p)
        // Clean geometric barcode on lower right
        p.color = 0xFF2B2823.toInt()
        var bx = 58f
        val widths = floatArrayOf(2f, 1f, 3f, 1f, 2f, 2f, 1f, 3f, 2f)
        for (i in widths.indices) {
            c.drawRect(bx, 34f, bx + widths[i], 54f, p)
            bx += widths[i] + 1.8f
        }
        return bmp
    }

    private fun createNoteItemBitmap(): Bitmap {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFD8D0BE.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Worn tan-brown border vignette
        p.style = Paint.Style.STROKE
        p.strokeWidth = 7f
        p.color = 0xFFC4BAA5.toInt()
        c.drawRect(2f, 2f, s - 2f, s - 2f, p)
        // Quarter-fold crossed crease shading lines
        p.strokeWidth = 2f
        p.color = 0xFFAFA48D.toInt()
        c.drawLine(s * 0.5f, 0f, s * 0.5f, s.toFloat(), p)
        c.drawLine(0f, s * 0.5f, s.toFloat(), s * 0.5f, p)
        // Handwritten wavy ink lines
        p.strokeWidth = 2.4f
        p.color = 0xFF4F4A42.toInt()
        val ys = floatArrayOf(22f, 36f, 48f, 60f, 76f, 88f, 100f)
        for (idx in ys.indices) {
            val y = ys[idx]
            val startX = if (idx == 0) 16f else 18f
            val endX = if (idx == 0) 58f else if (idx == 3 || idx == 6) 86f else 108f
            val path = Path()
            path.moveTo(startX, y)
            var x = startX + 8f
            var up = true
            while (x < endX) {
                path.lineTo(x, y + (if (up) -2.2f else 2.0f))
                up = !up
                x += 8f
            }
            c.drawPath(path, p)
        }
        // Small signature scribble bottom-right
        val sig = Path()
        sig.moveTo(76f, 114f)
        sig.lineTo(84f, 108f)
        sig.lineTo(90f, 115f)
        sig.lineTo(100f, 112f)
        sig.lineTo(112f, 113f)
        c.drawPath(sig, p)
        return bmp
    }

    private fun createWalkieLcdAtlasBitmap(): Bitmap {
        val cw = 8; val ch = 32
        val w = LCD_COLS * cw // 128 px
        val bmp = Bitmap.createBitmap(w, ch, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF7E9E76.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1F2B1D.toInt()
            textSize = 18f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        for (i in LCD_GLYPHS.indices) {
            val g = LCD_GLYPHS[i].toString()
            if (g != " ") {
                c.drawText(g, i * cw + cw * 0.5f, 22f, p)
            }
        }
        return bmp
    }

    private fun createExtinguisherLabelBitmap(): Bitmap {
        val w = 96; val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFDDD6C4.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Outer crisp thin frame
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF3A3530.toInt()
        c.drawRect(3f, 3f, w - 3f, h - 3f, p)
        // Crisp amber header reading "EXTINTOR"
        p.style = Paint.Style.FILL
        p.color = 0xFFD2A434.toInt()
        c.drawRect(6f, 6f, w - 6f, 26f, p)
        p.color = 0xFF1E1C1A.toInt()
        p.textSize = 14f
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        c.drawText("EXTINTOR", w * 0.5f, 21f, p)
        // Three simple geometric instruction bars
        p.color = 0xFF5A544B.toInt()
        c.drawRect(12f, 38f, 62f, 43f, p)
        c.drawRect(12f, 49f, 54f, 54f, p)
        c.drawRect(12f, 60f, 66f, 65f, p)
        // Simple geometric pictogram row (flame crossed, tank, spray)
        p.color = 0xFF282624.toInt()
        for (i in 0 until 3) {
            val rx = 10f + i * 26f
            c.drawRect(rx, 84f, rx + 22f, 114f, p)
            p.color = 0xFFDDD6C4.toInt()
            if (i == 0) {
                c.drawCircle(rx + 11f, 99f, 6f, p)
            } else if (i == 1) {
                c.drawRect(rx + 7f, 90f, rx + 15f, 108f, p)
            } else {
                c.drawRect(rx + 4f, 95f, rx + 18f, 101f, p)
            }
            p.color = 0xFF282624.toInt()
        }
        return bmp
    }

    private fun createVhsFrontLabelBitmap(): Bitmap {
        val w = 128; val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFDCD5C4.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Thin retro red & blue stripes at bottom
        p.color = 0xFFB83A2A.toInt()
        c.drawRect(0f, 46f, w.toFloat(), 52f, p)
        p.color = 0xFF3A5C88.toInt()
        c.drawRect(0f, 53f, w.toFloat(), 59f, p)
        // Crisp retro label text
        p.color = 0xFF232220.toInt()
        p.textSize = 18f
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        c.drawText("CINTA VHS", w * 0.5f, 24f, p)
        p.textSize = 13f
        p.color = 0xFF423E3A.toInt()
        c.drawText("RECORD", w * 0.5f, 40f, p)
        return bmp
    }

    private fun createVhsSpineLabelBitmap(): Bitmap {
        val w = 128; val h = 32
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFDCD5C4.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Retro red & blue end bands
        p.color = 0xFFB83A2A.toInt()
        c.drawRect(4f, 0f, 10f, h.toFloat(), p)
        c.drawRect(w - 10f, 0f, w - 4f, h.toFloat(), p)
        p.color = 0xFF3A5C88.toInt()
        c.drawRect(12f, 0f, 17f, h.toFloat(), p)
        c.drawRect(w - 17f, 0f, w - 12f, h.toFloat(), p)
        // Crisp spine label
        p.color = 0xFF232220.toInt()
        p.textSize = 15f
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        c.drawText("CINTA VHS", w * 0.5f, 22f, p)
        return bmp
    }

    // =========================================================================
    //  Flat-Shaded CCW Geometry Builder Helpers
    // =========================================================================

    private data class Vec3(val x: Float, val y: Float, val z: Float)

    private fun rotateVertsZ(src: FloatArray, deg: Float): FloatArray {
        val rad = Math.toRadians(deg.toDouble()).toFloat()
        val c = cos(rad)
        val s = sin(rad)
        val dst = src.copyOf()
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var i = 0
        while (i < dst.size) {
            val x = dst[i]; val y = dst[i + 1]
            dst[i] = x * c - y * s
            dst[i + 1] = x * s + y * c
            val nx = dst[i + 3]; val ny = dst[i + 4]
            dst[i + 3] = nx * c - ny * s
            dst[i + 4] = nx * s + ny * c
            i += stride
        }
        return dst
    }

    private class FlatBuilder(initialFloats: Int) {
        private var data = FloatArray(initialFloats.coerceAtLeast(108))
        private var size = 0

        private fun ensure(extra: Int) {
            if (size + extra > data.size) {
                data = data.copyOf(maxOf(data.size * 2, size + extra))
            }
        }

        private fun emit(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
            ensure(9)
            data[size++] = x; data[size++] = y; data[size++] = z
            data[size++] = nx; data[size++] = ny; data[size++] = nz
            data[size++] = u; data[size++] = v; data[size++] = ao
        }

        /** Emits one flat-shaded triangle whose CCW winding is auto-checked against (outX, outY, outZ). */
        fun triOut(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            outX: Float, outY: Float, outZ: Float,
            ao: Float
        ) {
            val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
            val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-6f) return
            nx /= len; ny /= len; nz /= len
            val flip = (nx * outX + ny * outY + nz * outZ) < 0f
            if (flip) {
                emit(x0, y0, z0, -nx, -ny, -nz, 0f, 0f, ao)
                emit(x2, y2, z2, -nx, -ny, -nz, 1f, 1f, ao)
                emit(x1, y1, z1, -nx, -ny, -nz, 1f, 0f, ao)
            } else {
                emit(x0, y0, z0, nx, ny, nz, 0f, 0f, ao)
                emit(x1, y1, z1, nx, ny, nz, 1f, 0f, ao)
                emit(x2, y2, z2, nx, ny, nz, 1f, 1f, ao)
            }
        }

        fun triUv(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
            outX: Float, outY: Float, outZ: Float,
            ao: Float
        ) {
            val ux = x1 - x0; val uy = y1 - y0; val uz = z1 - z0
            val vx = x2 - x0; val vy = y2 - y0; val vz = z2 - z0
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-6f) return
            nx /= len; ny /= len; nz /= len
            val flip = (nx * outX + ny * outY + nz * outZ) < 0f
            if (flip) {
                emit(x0, y0, z0, -nx, -ny, -nz, u0, v0, ao)
                emit(x2, y2, z2, -nx, -ny, -nz, u2, v2, ao)
                emit(x1, y1, z1, -nx, -ny, -nz, u1, v1, ao)
            } else {
                emit(x0, y0, z0, nx, ny, nz, u0, v0, ao)
                emit(x1, y1, z1, nx, ny, nz, u1, v1, ao)
                emit(x2, y2, z2, nx, ny, nz, u2, v2, ao)
            }
        }

        fun quadOut(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            outX: Float, outY: Float, outZ: Float,
            ao0: Float, ao1: Float
        ) {
            val ao = (ao0 + ao1) * 0.5f
            triOut(x0, y0, z0, x1, y1, z1, x2, y2, z2, outX, outY, outZ, ao)
            triOut(x0, y0, z0, x2, y2, z2, x3, y3, z3, outX, outY, outZ, ao)
        }

        fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, aoBot: Float, aoTop: Float) {
            quadOut(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, aoBot, aoTop)
            quadOut(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, aoBot, aoTop)
            quadOut(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, aoBot, aoTop)
            quadOut(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, aoBot, aoTop)
            quadOut(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f, aoTop, aoTop)
            quadOut(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f, aoBot, aoBot)
        }

        fun beveledBlock(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, b: Float, ao: Float) {
            val ix0 = x0 + b; val ix1 = x1 - b
            val iz0 = z0 + b; val iz1 = z1 - b
            val iy0 = y0 + b; val iy1 = y1 - b
            // Top & bottom inset faces
            quadOut(ix0, y1, iz1, ix1, y1, iz1, ix1, y1, iz0, ix0, y1, iz0, 0f, 1f, 0f, ao, ao)
            quadOut(ix0, y0, iz0, ix1, y0, iz0, ix1, y0, iz1, ix0, y0, iz1, 0f, -1f, 0f, ao * 0.78f, ao * 0.78f)
            // Main 4 vertical sides
            quadOut(x0, iy0, z1, x1, iy0, z1, x1, iy1, z1, x0, iy1, z1, 0f, 0f, 1f, ao * 0.86f, ao * 0.94f)
            quadOut(x1, iy0, z0, x0, iy0, z0, x0, iy1, z0, x1, iy1, z0, 0f, 0f, -1f, ao * 0.86f, ao * 0.94f)
            quadOut(x1, iy0, z1, x1, iy0, z0, x1, iy1, z0, x1, iy1, z1, 1f, 0f, 0f, ao * 0.86f, ao * 0.94f)
            quadOut(x0, iy0, z0, x0, iy0, z1, x0, iy1, z1, x0, iy1, z0, -1f, 0f, 0f, ao * 0.86f, ao * 0.94f)
            // Top 4 bevel chamfers
            quadOut(x0, iy1, z1, x1, iy1, z1, ix1, y1, iz1, ix0, y1, iz1, 0f, 0.7f, 0.7f, ao * 0.92f, ao)
            quadOut(x1, iy1, z0, x0, iy1, z0, ix0, y1, iz0, ix1, y1, iz0, 0f, 0.7f, -0.7f, ao * 0.92f, ao)
            quadOut(x1, iy1, z1, x1, iy1, z0, ix1, y1, iz0, ix1, y1, iz1, 0.7f, 0.7f, 0f, ao * 0.92f, ao)
            quadOut(x0, iy1, z0, x0, iy1, z1, ix0, y1, iz1, ix0, y1, iz0, -0.7f, 0.7f, 0f, ao * 0.92f, ao)
            // Bottom 4 bevel chamfers
            quadOut(ix0, y0, iz1, ix1, y0, iz1, x1, iy0, z1, x0, iy0, z1, 0f, -0.7f, 0.7f, ao * 0.78f, ao * 0.86f)
            quadOut(ix1, y0, iz0, ix0, y0, iz0, x0, iy0, z0, x1, iy0, z0, 0f, -0.7f, -0.7f, ao * 0.78f, ao * 0.86f)
            quadOut(ix1, y0, iz1, ix1, y0, iz0, x1, iy0, z0, x1, iy0, z1, 0.7f, -0.7f, 0f, ao * 0.78f, ao * 0.86f)
            quadOut(ix0, y0, iz0, ix0, y0, iz1, x0, iy0, z1, x0, iy0, z0, -0.7f, -0.7f, 0f, ao * 0.78f, ao * 0.86f)
        }

        fun yPrism(
            cx: Float, cz: Float,
            y0: Float, y1: Float,
            r0: Float, r1: Float,
            sides: Int,
            rotOffset: Float,
            aoBot: Float, aoTop: Float,
            capBot: Boolean, capTop: Boolean
        ) {
            val step = (2.0 * PI / sides).toFloat()
            for (i in 0 until sides) {
                val a0 = rotOffset + i * step
                val a1 = rotOffset + (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val ox = (c0 + c1) * 0.5f; val oz = (s0 + s1) * 0.5f
                quadOut(
                    cx + c0 * r0, y0, cz + s0 * r0,
                    cx + c1 * r0, y0, cz + s1 * r0,
                    cx + c1 * r1, y1, cz + s1 * r1,
                    cx + c0 * r1, y1, cz + s0 * r1,
                    ox, 0f, oz, aoBot, aoTop
                )
                if (capTop && r1 > 1e-4f) {
                    triOut(cx, y1, cz, cx + c1 * r1, y1, cz + s1 * r1, cx + c0 * r1, y1, cz + s0 * r1, 0f, 1f, 0f, aoTop)
                }
                if (capBot && r0 > 1e-4f) {
                    triOut(cx, y0, cz, cx + c0 * r0, y0, cz + s0 * r0, cx + c1 * r0, y0, cz + s1 * r0, 0f, -1f, 0f, aoBot)
                }
            }
        }

        fun hollowYRing(
            cx: Float, cz: Float,
            y0: Float, y1: Float,
            rIn: Float, rOut: Float,
            sides: Int,
            aoBot: Float, aoTop: Float,
            capTop: Boolean = true, capBot: Boolean = true,
            outerWall: Boolean = true, innerWall: Boolean = true
        ) {
            val step = (2.0 * PI / sides).toFloat()
            for (i in 0 until sides) {
                val a0 = i * step; val a1 = (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val ox = (c0 + c1) * 0.5f; val oz = (s0 + s1) * 0.5f
                if (outerWall) {
                    quadOut(cx + c0 * rOut, y0, cz + s0 * rOut, cx + c1 * rOut, y0, cz + s1 * rOut, cx + c1 * rOut, y1, cz + s1 * rOut, cx + c0 * rOut, y1, cz + s0 * rOut, ox, 0f, oz, aoBot, aoTop)
                }
                if (innerWall) {
                    quadOut(cx + c1 * rIn, y0, cz + s1 * rIn, cx + c0 * rIn, y0, cz + s0 * rIn, cx + c0 * rIn, y1, cz + s0 * rIn, cx + c1 * rIn, y1, cz + s1 * rIn, -ox, 0f, -oz, aoBot * 0.8f, aoTop * 0.9f)
                }
                if (capTop) {
                    quadOut(cx + c0 * rIn, y1, cz + s0 * rIn, cx + c0 * rOut, y1, cz + s0 * rOut, cx + c1 * rOut, y1, cz + s1 * rOut, cx + c1 * rIn, y1, cz + s1 * rIn, 0f, 1f, 0f, aoTop, aoTop)
                }
                if (capBot) {
                    quadOut(cx + c1 * rIn, y0, cz + s1 * rIn, cx + c1 * rOut, y0, cz + s1 * rOut, cx + c0 * rOut, y0, cz + s0 * rOut, cx + c0 * rIn, y0, cz + s0 * rIn, 0f, -1f, 0f, aoBot, aoBot)
                }
            }
        }

        fun hollowXRing(
            x0: Float, x1: Float,
            cy: Float, cz: Float,
            rIn: Float, rOut: Float,
            sides: Int,
            aoLow: Float, aoHigh: Float,
            capEnds: Boolean = true,
            outerWall: Boolean = true, innerWall: Boolean = true
        ) {
            val step = (2.0 * PI / sides).toFloat()
            for (i in 0 until sides) {
                val a0 = i * step; val a1 = (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val oy = (c0 + c1) * 0.5f; val oz = (s0 + s1) * 0.5f
                if (outerWall) {
                    quadOut(x0, cy + c0 * rOut, cz + s0 * rOut, x1, cy + c0 * rOut, cz + s0 * rOut, x1, cy + c1 * rOut, cz + s1 * rOut, x0, cy + c1 * rOut, cz + s1 * rOut, 0f, oy, oz, aoLow, aoHigh)
                }
                if (innerWall) {
                    quadOut(x1, cy + c0 * rIn, cz + s0 * rIn, x0, cy + c0 * rIn, cz + s0 * rIn, x0, cy + c1 * rIn, cz + s1 * rIn, x1, cy + c1 * rIn, cz + s1 * rIn, 0f, -oy, -oz, aoLow * 0.8f, aoHigh * 0.88f)
                }
                if (capEnds) {
                    quadOut(x0, cy + c0 * rIn, cz + s0 * rIn, x0, cy + c0 * rOut, cz + s0 * rOut, x0, cy + c1 * rOut, cz + s1 * rOut, x0, cy + c1 * rIn, cz + s1 * rIn, -1f, 0f, 0f, aoHigh, aoHigh)
                    quadOut(x1, cy + c1 * rIn, cz + s1 * rIn, x1, cy + c1 * rOut, cz + s1 * rOut, x1, cy + c0 * rOut, cz + s0 * rOut, x1, cy + c0 * rIn, cz + s0 * rIn, 1f, 0f, 0f, aoHigh, aoHigh)
                }
            }
        }

        /** Cylindrical UV label sleeve over [faceCount] faces starting at [startFace] (UV u=0..1 left-to-right facing +Z). */
        fun cylinderUvArc(
            cx: Float, cz: Float,
            y0: Float, y1: Float,
            r: Float,
            sides: Int,
            rotOffset: Float,
            startFace: Int,
            faceCount: Int,
            ao: Float
        ) {
            val step = (2.0 * PI / sides).toFloat()
            for (fi in 0 until faceCount) {
                val i = (startFace + fi) % sides
                val a0 = rotOffset + i * step
                val a1 = rotOffset + (i + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val ox = (c0 + c1) * 0.5f; val oz = (s0 + s1) * 0.5f
                val u0 = fi.toFloat() / faceCount
                val u1 = (fi + 1).toFloat() / faceCount
                val px0 = cx + c0 * r; val pz0 = cz + s0 * r
                val px1 = cx + c1 * r; val pz1 = cz + s1 * r
                // Note: flip u horizontally when viewed from outside +Z so text reads left-to-right
                val ua = 1f - u0
                val ub = 1f - u1
                triUv(px0, y0, pz0, ua, 1f, px1, y0, pz1, ub, 1f, px1, y1, pz1, ub, 0f, ox, 0f, oz, ao)
                triUv(px0, y0, pz0, ua, 1f, px1, y1, pz1, ub, 0f, px0, y1, pz0, ua, 0f, ox, 0f, oz, ao)
            }
        }

        fun tubeAlongCurve(pts: List<Vec3>, radius: Float, sides: Int, closed: Boolean) {
            val segCount = if (closed) pts.size else pts.size - 1
            if (segCount < 1) return
            val rings = ArrayList<List<Vec3>>(pts.size)
            val step = (2.0 * PI / sides).toFloat()
            for (i in pts.indices) {
                val prev = pts[(i - 1 + pts.size) % pts.size]
                val curr = pts[i]
                val next = pts[(i + 1) % pts.size]
                val tRawX = if (!closed && i == 0) next.x - curr.x else if (!closed && i == pts.size - 1) curr.x - prev.x else next.x - prev.x
                val tRawY = if (!closed && i == 0) next.y - curr.y else if (!closed && i == pts.size - 1) curr.y - prev.y else next.y - prev.y
                val tRawZ = if (!closed && i == 0) next.z - curr.z else if (!closed && i == pts.size - 1) curr.z - prev.z else next.z - prev.z
                val tLen = sqrt(tRawX * tRawX + tRawY * tRawY + tRawZ * tRawZ).coerceAtLeast(1e-5f)
                val tx = tRawX / tLen; val ty = tRawY / tLen; val tz = tRawZ / tLen
                // Up reference (avoid parallel)
                val ux = if (abs(ty) > 0.9f) 1f else 0f
                val uy = if (abs(ty) > 0.9f) 0f else 1f
                val uz = 0f
                var bx = ty * uz - tz * uy; var by = tz * ux - tx * uz; var bz = tx * uy - ty * ux
                val bLen = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-5f)
                bx /= bLen; by /= bLen; bz /= bLen
                val nx = by * tz - bz * ty; val ny = bz * tx - bx * tz; val nz = bx * ty - by * tx
                val ring = ArrayList<Vec3>(sides)
                for (s in 0 until sides) {
                    val a = s * step
                    val ca = cos(a) * radius
                    val sa = sin(a) * radius
                    ring.add(Vec3(curr.x + bx * ca + nx * sa, curr.y + by * ca + ny * sa, curr.z + bz * ca + nz * sa))
                }
                rings.add(ring)
            }
            for (i in 0 until segCount) {
                val r0 = rings[i]
                val r1 = rings[(i + 1) % rings.size]
                val p0 = pts[i]; val p1 = pts[(i + 1) % pts.size]
                val cx = (p0.x + p1.x) * 0.5f; val cy = (p0.y + p1.y) * 0.5f; val cz = (p0.z + p1.z) * 0.5f
                for (s in 0 until sides) {
                    val sn = (s + 1) % sides
                    val a = r0[s]; val b = r0[sn]; val c = r1[sn]; val d = r1[s]
                    val ox = (a.x + b.x + c.x + d.x) * 0.25f - cx
                    val oy = (a.y + b.y + c.y + d.y) * 0.25f - cy
                    val oz = (a.z + b.z + c.z + d.z) * 0.25f - cz
                    quadOut(a.x, a.y, a.z, b.x, b.y, b.z, c.x, c.y, c.z, d.x, d.y, d.z, ox, oy, oz, 0.86f, 0.96f)
                }
            }
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }
}
