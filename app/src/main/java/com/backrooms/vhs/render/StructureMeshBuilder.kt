package com.backrooms.vhs.render

import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.PropType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-CPU flat-shaded low-poly mesh builder for all 9 buildable structures + the hinged
 * 6-panel DOOR_WALL leaf. All normals are unshared per triangle and verified outward CCW.
 * Every structure's vertices are normalized so minY == 0.000f.
 */
object StructureMeshBuilder {

    // Hex color palette matching all 9 reference sheets
    private fun hex(rgb: Int): FloatArray = floatArrayOf(
        ((rgb shr 16) and 0xFF) / 255f,
        ((rgb shr 8) and 0xFF) / 255f,
        (rgb and 0xFF) / 255f
    )

    val WOOD_BASE = hex(0x8C623D)
    val WOOD_MED = hex(0x7E5836)
    val WOOD_FRAME = hex(0x785233)
    val WOOD_DOOR = hex(0x734E2E)
    val WOOD_TOP = hex(0x6E4B2E)
    val WOOD_DARK = hex(0x5A3E27)
    val WOOD_CRATE_DARK = hex(0x6E4C2F)
    val WOOD_TIMBER = hex(0x5D3E25)

    val IRON_DARK = hex(0x343739)
    val STEEL_CHARCOAL = hex(0x3B3F42)
    val STEEL_BRACKET = hex(0x3F4245)
    val STEEL_CLAMP = hex(0x3D4043)
    val STEEL_MID = hex(0x666B6E)
    val STEEL_LIGHT = hex(0x787D80)
    val RUST = hex(0x8A4E32)
    val TAPE_GREY = hex(0x7E8387)
    val KRAFT_BLANK = hex(0xCBBFA2)

    val CANVAS_OLIVE = hex(0x7E7458)
    val PILLOW_CREAM = hex(0xD4CEC0)
    val BLANKET_KHAKI = hex(0xB5A88C)

    val PC_BEIGE = hex(0xC4BFA8)
    val PC_BEIGE_DARK = hex(0x9A9582)
    val KEY_DARK = hex(0x47453F)
    val LAMP_AMBER_PAINT = hex(0xCFA034)
    val LAMP_DIFFUSER = hex(0xF5C76B)
    val LED_GREEN = hex(0x34D399)
    val BEACON_RED = hex(0xAD442E)
    val BEACON_DOME = hex(0xF25C36)

    val WIRE_RED = hex(0x9E4A3E)
    val WIRE_YELLOW = hex(0xB59B4C)
    val WIRE_BLUE = hex(0x466B8A)
    val WIRE_GREEN = hex(0x4F7850)
    val TOOL_RED_GRIP = hex(0xA44432)
    val WHITE_REEL = hex(0xD8D4CA)

    data class AttachedItemRef(
        val item: ItemType,
        val tx: Float,
        val ty: Float,
        val tz: Float,
        val rotXDeg: Float = 0f,
        val rotYDeg: Float = 0f,
        val rotZDeg: Float = 0f,
        val scale: Float = 1f
    )

    data class GlowHint(
        val lx: Float,
        val ly: Float,
        val lz: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val size: Float,
        val alpha: Float,
        val pulseSpeed: Float = 0f
    )

    class CpuPart(
        val vertices: FloatArray,
        val color: FloatArray,
        val isEmissive: Boolean = false,
        val texId: StructureTexId? = null,
        val doubleSided: Boolean = false
    )

    class CpuStructureDef(
        val parts: List<CpuPart>,
        val attachedItems: List<AttachedItemRef>,
        val glowHints: List<GlowHint>,
        val shadowRadiusX: Float,
        val shadowRadiusZ: Float
    )

    fun buildStructure(type: PropType): CpuStructureDef {
        val raw = when (type) {
            PropType.WALL_PANEL -> buildWallPanel()
            PropType.DOOR_WALL -> buildDoorWall()
            PropType.WOOD_BARRICADE -> buildWoodBarricade()
            PropType.STORAGE_CRATE -> buildStorageCrate()
            PropType.COT_BED -> buildCotBed()
            PropType.STABLE_LAMP -> buildStableLamp()
            PropType.CRT_DESK -> buildCrtDesk()
            PropType.CRAFTING_BENCH -> buildCraftingBench()
            PropType.MAP_BEACON -> buildMapBeacon()
            else -> throw IllegalArgumentException("Unsupported structure: $type")
        }
        return normalizeMinY(raw)
    }

    /** Separate hinged 6-panel wood door leaf pivoted at left hinge edge (0, 0, 0). */
    fun buildPlayerDoorLeaf(): CpuStructureDef {
        val w = DoorInstance.DOOR_WIDTH // 1.15f
        val h = DoorInstance.DOOR_HEIGHT // 2.16f
        val ht = 0.042f
        val p = PartMap()

        // Main solid wood slab
        p.box(WOOD_DOOR, 0f, 0f, -ht, w, h, ht)

        // Slight darker perimeter stile/rail overlay borders on both faces
        val railW = 0.11f
        val stZ = ht + 0.008f
        p.box(WOOD_TOP, 0f, 0f, -stZ, railW, h, stZ)
        p.box(WOOD_TOP, w - railW, 0f, -stZ, w, h, stZ)
        p.box(WOOD_TOP, railW, 0f, -stZ, w - railW, 0.14f, stZ)
        p.box(WOOD_TOP, railW, h - 0.14f, -stZ, w - railW, h, stZ)

        // 6 raised panels (2 columns x 3 rows: short top, tall mid, short bottom)
        val colGap = 0.07f
        val colW = (w - railW * 2f - colGap - 0.06f) * 0.5f
        val col0 = railW + 0.03f
        val col1 = col0 + colW + colGap
        val rows = arrayOf(
            0.22f to 0.56f,   // short bottom
            0.66f to 1.48f,   // tall middle
            1.58f to 1.94f    // short top
        )
        for ((ry0, ry1) in rows) {
            for (cx in floatArrayOf(col0, col1)) {
                p.box(WOOD_MED, cx, ry0, -ht - 0.014f, cx + colW, ry1, ht + 0.014f)
            }
        }

        // 2 dark iron pointed strap hinges on the left edge (both faces)
        for (hy in floatArrayOf(0.40f, 1.72f)) {
            for (side in floatArrayOf(-1f, 1f)) {
                val z0 = if (side > 0) stZ else -stZ - 0.014f
                val z1 = if (side > 0) stZ + 0.014f else -stZ
                p.box(IRON_DARK, 0.00f, hy - 0.038f, z0, 0.24f, hy + 0.038f, z1)
                // Pointed tip triangle/wedge
                p.wedgeX(IRON_DARK, 0.24f, 0.34f, hy, 0.038f, z0, z1)
                p.box(STEEL_LIGHT, 0.05f, hy - 0.010f, if (side > 0) z1 else z0 - 0.006f, 0.07f, hy + 0.010f, if (side > 0) z1 + 0.006f else z0)
                p.box(STEEL_LIGHT, 0.16f, hy - 0.010f, if (side > 0) z1 else z0 - 0.006f, 0.18f, hy + 0.010f, if (side > 0) z1 + 0.006f else z0)
            }
            // Hinge barrel knuckle at x = 0
            p.box(IRON_DARK, -0.022f, hy - 0.055f, -0.022f, 0.022f, hy + 0.055f, 0.022f)
        }

        // Vertical lockplate + metallic lever handle on the right edge (both faces)
        val lx = w - 0.13f
        for (side in floatArrayOf(-1f, 1f)) {
            val zPlate0 = if (side > 0) stZ else -stZ - 0.012f
            val zPlate1 = if (side > 0) stZ + 0.012f else -stZ
            p.box(STEEL_BRACKET, lx - 0.028f, 0.88f, zPlate0, lx + 0.028f, 1.12f, zPlate1)
            val hz0 = if (side > 0) zPlate1 else zPlate0 - 0.048f
            val hz1 = if (side > 0) zPlate1 + 0.048f else zPlate0
            p.box(STEEL_LIGHT, lx - 0.014f, 1.00f, hz0, lx + 0.014f, 1.028f, hz1)
            val lz0 = if (side > 0) hz1 - 0.020f else hz0
            val lz1 = if (side > 0) hz1 else hz0 + 0.020f
            p.box(STEEL_LIGHT, lx - 0.125f, 1.00f, lz0, lx + 0.016f, 1.028f, lz1)
        }

        return normalizeMinY(CpuStructureDef(p.build(), emptyList(), emptyList(), 0f, 0f))
    }

    // -------------------------------------------------------------------------
    // 1. WALL_PANEL — Modular wallpaper front + exposed timber frame back
    // -------------------------------------------------------------------------
    private fun buildWallPanel(): CpuStructureDef {
        val hw = Chunk.CELL_SIZE * 0.5f // 1.25m
        val h = BuildModeManager.Level0WallHeight // 2.86m
        val ht = Chunk.HALF_WALL // 0.10m
        val p = PartMap()

        // Front solid wallpaper face (+Z) with bottom damp UV
        p.texturedQuadZ(StructureTexId.WALLPAPER_MUSTARD, -hw, 0.14f, hw, h - 0.09f, ht, facePosZ = true)
        // Thin interior gypsum/backing board so back recesses don't see through
        p.box(WOOD_TIMBER, -hw + 0.02f, 0.06f, 0.03f, hw - 0.02f, h - 0.06f, ht - 0.002f)

        // Baseboard (+Z) & cap rail (full depth)
        p.box(WOOD_DARK, -hw, 0f, -0.02f, hw, 0.14f, ht + 0.012f)
        p.box(WOOD_TOP, -hw, h - 0.09f, -ht, hw, h, ht + 0.014f)

        // Back exposed timber framing (-Z..+0.03): 2 outer posts, 1 center stud, 1 mid horizontal rail
        val postW = 0.10f
        p.box(WOOD_FRAME, -hw, 0f, -ht, -hw + postW, h - 0.09f, 0.03f)
        p.box(WOOD_FRAME, hw - postW, 0f, -ht, hw, h - 0.09f, 0.03f)
        p.box(WOOD_FRAME, -0.045f, 0.14f, -ht + 0.005f, 0.045f, h - 0.09f, 0.03f)
        p.box(WOOD_FRAME, -hw + postW, 1.38f, -ht + 0.005f, hw - postW, 1.50f, 0.03f)

        // 4 short corner diagonal braces on back frame
        p.beam(WOOD_DOOR, -hw + 0.06f, 0.16f, -0.04f, -hw + 0.44f, 0.56f, -0.04f, 0.075f, 0.09f)
        p.beam(WOOD_DOOR, hw - 0.06f, 0.16f, -0.04f, hw - 0.44f, 0.56f, -0.04f, 0.075f, 0.09f)
        p.beam(WOOD_DOOR, -hw + 0.06f, h - 0.14f, -0.04f, -hw + 0.44f, h - 0.54f, -0.04f, 0.075f, 0.09f)
        p.beam(WOOD_DOOR, hw - 0.06f, h - 0.14f, -0.04f, hw - 0.44f, h - 0.54f, -0.04f, 0.075f, 0.09f)

        // Riveted charcoal L-brackets at 4 frame corners (back face)
        for (sx in floatArrayOf(-1f, 1f)) {
            val bx = if (sx < 0) -hw + 0.01f else hw - 0.19f
            val vx = if (sx < 0) -hw + 0.01f else hw - 0.07f
            // Bottom L
            p.box(STEEL_BRACKET, bx, 0.02f, -ht - 0.012f, bx + 0.18f, 0.09f, -ht + 0.004f)
            p.box(STEEL_BRACKET, vx, 0.02f, -ht - 0.012f, vx + 0.06f, 0.22f, -ht + 0.004f)
            // Top L
            p.box(STEEL_BRACKET, bx, h - 0.16f, -ht - 0.012f, bx + 0.18f, h - 0.09f, -ht + 0.004f)
            p.box(STEEL_BRACKET, vx, h - 0.30f, -ht - 0.012f, vx + 0.06f, h - 0.09f, -ht + 0.004f)
        }

        // Matte grey duct tape patches at central crosses & side edge
        p.box(TAPE_GREY, -0.09f, 1.35f, -ht - 0.010f, 0.09f, 1.53f, -ht + 0.004f)
        p.box(TAPE_GREY, hw - 0.005f, 1.24f, -0.07f, hw + 0.008f, 1.38f, 0.07f)

        // Compact low floor skids kept inside wall footprint depth so consecutive walls join seamlessly
        p.box(WOOD_DARK, -hw + 0.08f, 0f, -ht, -hw + 0.24f, 0.05f, ht)
        p.box(WOOD_DARK, hw - 0.24f, 0f, -ht, hw - 0.08f, 0.05f, ht)

        return CpuStructureDef(p.build(), emptyList(), emptyList(), hw * 1.02f, 0.26f)
    }

    // -------------------------------------------------------------------------
    // 2. DOOR_WALL — Matching wallpaper/baseboard/cap + timber cavity + frame
    // -------------------------------------------------------------------------
    private fun buildDoorWall(): CpuStructureDef {
        val hw = Chunk.CELL_SIZE * 0.5f // 1.25m
        val h = BuildModeManager.Level0WallHeight // 2.86m
        val ht = Chunk.HALF_WALL // 0.10m
        val halfDoor = DoorInstance.DOOR_WIDTH * 0.5f // 0.575f
        val doorH = DoorInstance.DOOR_HEIGHT // 2.16f
        val p = PartMap()

        // Left/right/lintel wallpaper faces on BOTH sides so interior/exterior both look finished
        for (posZ in booleanArrayOf(true, false)) {
            val zFace = if (posZ) ht else -ht
            p.texturedQuadZ(StructureTexId.WALLPAPER_MUSTARD, -hw, 0.14f, -halfDoor, h - 0.09f, zFace, facePosZ = posZ)
            p.texturedQuadZ(StructureTexId.WALLPAPER_MUSTARD, halfDoor, 0.14f, hw, h - 0.09f, zFace, facePosZ = posZ)
            p.texturedQuadZ(StructureTexId.WALLPAPER_MUSTARD, -halfDoor, doorH + 0.05f, halfDoor, h - 0.09f, zFace, facePosZ = posZ)
        }

        // Exposed timber edges on sides & top channel
        p.box(WOOD_FRAME, -hw, 0f, -ht, -hw + 0.06f, h - 0.09f, ht)
        p.box(WOOD_FRAME, hw - 0.06f, 0f, -ht, hw, h - 0.09f, ht)
        p.box(WOOD_FRAME, -hw, h - 0.09f, -ht, hw, h, ht + 0.012f)
        p.box(WOOD_TIMBER, -hw, 0.14f, -ht + 0.01f, -halfDoor, h - 0.09f, ht - 0.01f)
        p.box(WOOD_TIMBER, halfDoor, 0.14f, -ht + 0.01f, hw, h - 0.09f, ht - 0.01f)
        p.box(WOOD_TIMBER, -halfDoor, doorH, -ht + 0.01f, halfDoor, h - 0.09f, ht - 0.01f)

        // Baseboards flanking the doorway
        p.box(WOOD_DARK, -hw, 0f, -ht - 0.012f, -halfDoor, 0.14f, ht + 0.012f)
        p.box(WOOD_DARK, halfDoor, 0f, -ht - 0.012f, hw, 0.14f, ht + 0.012f)

        // Thick beveled dark wood door frame + 2 upper riveted charcoal L-brackets on both faces
        val fw = 0.08f
        val fo = ht + 0.025f
        p.box(WOOD_DARK, -halfDoor - fw, 0f, -fo, -halfDoor, doorH, fo)
        p.box(WOOD_DARK, halfDoor, 0f, -fo, halfDoor + fw, doorH, fo)
        p.box(WOOD_DARK, -halfDoor - fw - 0.01f, doorH, -fo, halfDoor + fw + 0.01f, doorH + 0.09f, fo)

        for (zSign in floatArrayOf(-1f, 1f)) {
            val z0 = if (zSign > 0) fo else -fo - 0.012f
            val z1 = if (zSign > 0) fo + 0.012f else -fo
            for (sx in floatArrayOf(-1f, 1f)) {
                val xIn = sx * (halfDoor + 0.005f)
                val xOut = sx * (halfDoor + fw + 0.02f)
                p.box(STEEL_BRACKET, minOf(xIn, xOut), doorH - 0.12f, z0, maxOf(xIn, xOut), doorH + 0.08f, z1)
                val xBarOut = sx * (halfDoor + fw + 0.08f)
                p.box(STEEL_BRACKET, minOf(xIn, xBarOut), doorH + 0.01f, z0, maxOf(xIn, xBarOut), doorH + 0.08f, z1)
            }
        }

        return CpuStructureDef(p.build(), emptyList(), emptyList(), hw * 1.02f, 0.26f)
    }

    // -------------------------------------------------------------------------
    // 3. WOOD_BARRICADE — High barricade w/ skids, A-braces, 4 notched planks
    // -------------------------------------------------------------------------
    private fun buildWoodBarricade(): CpuStructureDef {
        val p = PartMap()
        // Long low floor skids + 2 main vertical posts
        for (px in floatArrayOf(-0.50f, 0.50f)) {
            p.box(WOOD_DOOR, px - 0.055f, 0f, -0.34f, px + 0.055f, 0.055f, 0.34f)
            p.box(WOOD_FRAME, px - 0.05f, 0.055f, -0.055f, px + 0.05f, 1.32f, 0.055f)
            // Front & back triangular A-braces
            p.beam(WOOD_DOOR, px, 0.05f, 0.29f, px, 0.42f, 0.03f, 0.055f, 0.065f)
            p.beam(WOOD_DOOR, px, 0.05f, -0.29f, px, 0.42f, -0.03f, 0.055f, 0.065f)
            // Bolts at base of A-braces
            p.box(STEEL_LIGHT, px - 0.015f, 0.055f, 0.26f, px + 0.015f, 0.075f, 0.29f)
            p.box(STEEL_LIGHT, px - 0.015f, 0.055f, -0.29f, px + 0.015f, 0.075f, -0.26f)
        }

        // 4 rustic horizontal planks with slight uneven lengths & end notch variations
        val plankYs = floatArrayOf(0.14f, 0.44f, 0.74f, 1.04f)
        val xMins = floatArrayOf(-0.68f, -0.64f, -0.69f, -0.66f)
        val xMaxs = floatArrayOf(0.65f, 0.69f, 0.66f, 0.68f)
        for (i in 0 until 4) {
            val col = if (i % 2 == 0) WOOD_BASE else WOOD_DOOR
            p.box(col, xMins[i], plankYs[i], 0.055f, xMaxs[i], plankYs[i] + 0.18f, 0.095f)
            // Bolts through posts
            for (px in floatArrayOf(-0.50f, 0.50f)) {
                p.box(STEEL_BRACKET, px - 0.018f, plankYs[i] + 0.072f, 0.095f, px + 0.018f, plankYs[i] + 0.108f, 0.112f)
            }
        }

        // Rear diagonal cross plank
        p.beam(WOOD_TIMBER, -0.50f, 0.16f, -0.075f, 0.50f, 1.18f, -0.075f, 0.045f, 0.13f)

        // Slightly tilted rusted scrap steel plate bolted over 2nd plank from top (y ~ 0.83)
        p.beam(STEEL_MID, -0.40f, 0.80f, 0.106f, 0.40f, 0.86f, 0.106f, 0.024f, 0.14f)
        p.box(RUST, -0.32f, 0.79f, 0.116f, -0.14f, 0.86f, 0.122f)
        p.box(RUST, 0.10f, 0.81f, 0.116f, 0.28f, 0.88f, 0.122f)

        // Duct tape wrap on left post between upper two planks
        p.box(TAPE_GREY, -0.558f, 0.90f, -0.062f, -0.442f, 1.01f, 0.105f)

        return CpuStructureDef(p.build(), emptyList(), emptyList(), 0.78f, 0.36f)
    }

    // -------------------------------------------------------------------------
    // 4. STORAGE_CRATE — Fixed sealed lid, iron corners, latches, handles, kraft label
    // -------------------------------------------------------------------------
    private fun buildStorageCrate(): CpuStructureDef {
        val hx = 0.36f
        val hz = 0.34f
        val h = 0.66f
        val p = PartMap()

        // Inner wood plank body + outer vertical corner stiles
        p.box(WOOD_BASE, -hx + 0.02f, 0.01f, -hz + 0.02f, hx - 0.02f, h - 0.09f, hz - 0.02f)
        p.box(WOOD_CRATE_DARK, -hx, 0f, -hz, hx, 0.07f, hz)
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val x0 = if (sx < 0) -hx else hx - 0.07f
                val z0 = if (sz < 0) -hz else hz - 0.07f
                p.box(WOOD_DOOR, x0, 0f, z0, x0 + 0.07f, h - 0.09f, z0 + 0.07f)
            }
        }
        // Short corner diagonal wood trims on front & back
        for (zOff in floatArrayOf(hz - 0.02f, -hz + 0.02f)) {
            p.beam(WOOD_FRAME, -hx + 0.08f, 0.08f, zOff, -hx + 0.24f, 0.26f, zOff, 0.025f, 0.045f)
            p.beam(WOOD_FRAME, hx - 0.08f, 0.08f, zOff, hx - 0.24f, 0.26f, zOff, 0.025f, 0.045f)
        }

        // Fixed sealed lid slightly overhanging body
        p.box(WOOD_TOP, -hx - 0.012f, h - 0.09f, -hz - 0.012f, hx + 0.012f, h, hz + 0.012f)
        p.box(WOOD_BASE, -hx + 0.05f, h - 0.01f, -hz + 0.05f, hx - 0.05f, h + 0.004f, hz - 0.05f)

        // 8 riveted dark iron corner brackets
        val cs = 0.095f
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val x0 = if (sx < 0) -hx - 0.018f else hx + 0.018f - cs
                val z0 = if (sz < 0) -hz - 0.018f else hz + 0.018f - cs
                // Bottom corner
                p.box(STEEL_CLAMP, x0, 0f, z0, x0 + cs, 0.085f, z0 + cs)
                // Top corner
                p.box(STEEL_CLAMP, x0, h - 0.088f, z0, x0 + cs, h + 0.006f, z0 + cs)
            }
        }

        // 2 side iron handles
        for (sx in floatArrayOf(-1f, 1f)) {
            val xBase = sx * (hx + 0.004f)
            val xOut = sx * (hx + 0.036f)
            p.box(STEEL_BRACKET, minOf(xBase, xOut), 0.36f, -0.09f, maxOf(xBase, xOut), 0.44f, 0.09f)
            p.box(IRON_DARK, minOf(xOut, sx * (hx + 0.052f)), 0.30f, -0.075f, maxOf(xOut, sx * (hx + 0.052f)), 0.39f, 0.075f)
        }

        // 2 rear hinges (-Z)
        for (hxPos in floatArrayOf(-0.18f, 0.18f)) {
            p.box(IRON_DARK, hxPos - 0.035f, h - 0.14f, -hz - 0.022f, hxPos + 0.035f, h - 0.03f, -hz + 0.004f)
        }

        // 2 front vertical latch clasps (+Z)
        for (lx in floatArrayOf(-0.18f, 0.18f)) {
            p.box(STEEL_BRACKET, lx - 0.032f, h - 0.18f, hz - 0.004f, lx + 0.032f, h - 0.02f, hz + 0.024f)
            p.box(STEEL_LIGHT, lx - 0.016f, h - 0.15f, hz + 0.024f, lx + 0.016f, h - 0.07f, hz + 0.036f)
        }

        // Blank rectangular kraft label plate on front (+Z, zero text)
        p.box(KRAFT_BLANK, -0.14f, 0.30f, hz - 0.010f, 0.14f, 0.41f, hz + 0.004f)

        return CpuStructureDef(p.build(), emptyList(), emptyList(), hx * 1.18f, hz * 1.18f)
    }

    // -------------------------------------------------------------------------
    // 5. COT_BED — X-folding steel legs, taut olive canvas, pillow & khaki blanket
    // -------------------------------------------------------------------------
    private fun buildCotBed(): CpuStructureDef {
        val hl = 0.92f // total length 1.84m along X
        val hw = 0.43f // total width 0.86m along Z
        val topY = 0.42f
        val p = PartMap()

        // Side & end charcoal steel rails
        p.box(STEEL_CHARCOAL, -hl, topY - 0.035f, -hw, hl, topY + 0.01f, -hw + 0.042f)
        p.box(STEEL_CHARCOAL, -hl, topY - 0.035f, hw - 0.042f, hl, topY + 0.01f, hw)
        p.box(STEEL_CHARCOAL, -hl, topY - 0.035f, -hw, -hl + 0.04f, topY + 0.01f, hw)
        p.box(STEEL_CHARCOAL, hl - 0.04f, topY - 0.035f, -hw, hl, topY + 0.01f, hw)

        // 3 pairs of X-folding steel legs (head, center, foot) + rubber feet + pivot rivet
        for (lx in floatArrayOf(-hl + 0.16f, 0f, hl - 0.16f)) {
            p.beam(STEEL_CHARCOAL, lx, 0.02f, -hw + 0.03f, lx, topY - 0.02f, hw - 0.03f, 0.038f, 0.034f)
            p.beam(STEEL_CHARCOAL, lx, 0.02f, hw - 0.03f, lx, topY - 0.02f, -hw + 0.03f, 0.038f, 0.034f)
            // Pivot rivet box
            p.box(STEEL_LIGHT, lx - 0.024f, 0.195f, -0.025f, lx + 0.024f, 0.235f, 0.025f)
            // Flat dark rubber foot caps
            p.box(IRON_DARK, lx - 0.032f, 0f, -hw, lx + 0.032f, 0.038f, -hw + 0.075f)
            p.box(IRON_DARK, lx - 0.032f, 0f, hw - 0.075f, lx + 0.032f, 0.038f, hw)
        }

        // Taut olive-sand canvas mattress sheet
        p.box(CANVAS_OLIVE, -hl + 0.02f, topY, -hw + 0.02f, hl - 0.02f, topY + 0.045f, hw - 0.02f)
        // Slight subtle crown ridge across center for low-poly facet look
        p.box(CANVAS_OLIVE, -hl + 0.08f, topY + 0.045f, -hw + 0.09f, hl - 0.08f, topY + 0.06f, hw - 0.09f)

        // Low-poly angular cream pillow at head (-X)
        p.taperedBox(PILLOW_CREAM, -hl + 0.10f, topY + 0.058f, -0.26f, -hl + 0.44f, topY + 0.17f, 0.26f, 0.80f)

        // Folded beige-khaki blanket draped partially over both sides on the +X lower third
        val bx0 = 0.20f
        val bx1 = 0.72f
        p.box(BLANKET_KHAKI, bx0, topY + 0.052f, -hw - 0.01f, bx1, topY + 0.098f, hw + 0.01f)
        p.box(BLANKET_KHAKI, bx0 + 0.01f, topY - 0.19f, -hw - 0.032f, bx1 - 0.01f, topY + 0.09f, -hw - 0.002f)
        p.box(BLANKET_KHAKI, bx0 + 0.01f, topY - 0.19f, hw + 0.002f, bx1 - 0.01f, topY + 0.09f, hw + 0.032f)

        return CpuStructureDef(p.build(), emptyList(), emptyList(), hl * 1.06f, hw * 1.15f)
    }

    // -------------------------------------------------------------------------
    // 6. STABLE_LAMP — Wood tripod, reused OLD_CELL, cables, caged amber bulb
    // -------------------------------------------------------------------------
    private fun buildStableLamp(): CpuStructureDef {
        val p = PartMap()
        val apexY = 0.70f
        val footR = 0.27f

        // 3 deployed timber tripod legs + dark rubber shoes + steel mid braces
        for (i in 0 until 3) {
            val ang = (i * 120.0 + 30.0) * PI / 180.0
            val fx = cos(ang).toFloat() * footR
            val fz = sin(ang).toFloat() * footR
            val ax = cos(ang).toFloat() * 0.045f
            val az = sin(ang).toFloat() * 0.045f
            p.beam(WOOD_DOOR, fx, 0.04f, fz, ax, apexY, az, 0.048f, 0.048f)
            p.box(IRON_DARK, fx - 0.042f, 0f, fz - 0.042f, fx + 0.042f, 0.055f, fz + 0.042f)
            // Lower horizontal cross-brace toward next leg
            val angNext = ((i + 1) * 120.0 + 30.0) * PI / 180.0
            val bx0 = cos(ang).toFloat() * (footR * 0.72f)
            val bz0 = sin(ang).toFloat() * (footR * 0.72f)
            val bx1 = cos(angNext).toFloat() * (footR * 0.72f)
            val bz1 = sin(angNext).toFloat() * (footR * 0.72f)
            p.beam(STEEL_CLAMP, bx0, 0.19f, bz0, bx1, 0.19f, bz1, 0.022f, 0.022f)
        }

        // Steel tripod collar & square wooden mast wrapped with matte grey duct tape
        p.box(STEEL_CLAMP, -0.07f, apexY - 0.04f, -0.07f, 0.07f, apexY + 0.05f, 0.07f)
        p.box(WOOD_DOOR, -0.036f, apexY + 0.04f, -0.036f, 0.036f, 1.24f, 0.036f)
        p.box(TAPE_GREY, -0.041f, 0.85f, -0.041f, 0.041f, 0.96f, 0.041f)
        p.box(TAPE_GREY, -0.041f, 1.07f, -0.041f, 0.041f, 1.15f, 0.041f)

        // Small battery tray + dark retaining strap + green emissive LED above reused OLD_CELL
        p.box(STEEL_CLAMP, -0.09f, 0.17f, -0.08f, 0.09f, 0.195f, 0.08f)
        p.box(IRON_DARK, -0.085f, 0.28f, -0.068f, 0.085f, 0.305f, 0.068f)
        p.boxEmissive(LED_GREEN, 0.038f, 0.365f, 0.066f, 0.056f, 0.383f, 0.080f)

        // Red & yellow coiled wires rising from battery up to lamp head
        p.beam(WIRE_RED, -0.055f, 0.38f, 0.02f, -0.085f, 0.72f, 0.04f, 0.015f, 0.015f)
        p.beam(WIRE_RED, -0.085f, 0.72f, 0.04f, -0.055f, 1.22f, -0.02f, 0.015f, 0.015f)
        p.beam(WIRE_YELLOW, 0.055f, 0.38f, -0.01f, -0.065f, 0.80f, -0.05f, 0.015f, 0.015f)
        p.beam(WIRE_YELLOW, -0.065f, 0.80f, -0.05f, 0.055f, 1.22f, -0.04f, 0.015f, 0.015f)

        // U-fork yoke + emissive amber diffuser cube + wire cage + dark octagonal hood
        p.box(STEEL_CLAMP, -0.15f, 1.20f, -0.032f, 0.15f, 1.245f, 0.032f)
        p.box(STEEL_CLAMP, -0.15f, 1.245f, -0.028f, -0.115f, 1.44f, 0.028f)
        p.box(STEEL_CLAMP, 0.115f, 1.245f, -0.028f, 0.15f, 1.44f, 0.028f)
        p.boxEmissive(LAMP_DIFFUSER, -0.095f, 1.275f, -0.095f, 0.095f, 1.475f, 0.095f)
        // Cage ribs
        for (angDeg in floatArrayOf(0f, 90f, 180f, 270f)) {
            val r = angDeg * PI.toFloat() / 180f
            val cx = cos(r) * 0.108f
            val cz = sin(r) * 0.108f
            p.box(IRON_DARK, cx - 0.008f, 1.265f, cz - 0.008f, cx + 0.008f, 1.49f, cz + 0.008f)
        }
        p.box(IRON_DARK, -0.112f, 1.365f, -0.112f, 0.112f, 1.38f, 0.112f)
        // Dark octagonal reflector hood
        p.cylinderFrustum(STEEL_CHARCOAL, 0f, 1.47f, 0f, 0.225f, 0.125f, 0.085f, 8)
        p.box(STEEL_CLAMP, -0.055f, 1.555f, -0.055f, 0.055f, 1.60f, 0.055f)

        val attached = listOf(
            // Reuse OLD_CELL standing inside the tripod battery tray
            AttachedItemRef(ItemType.OLD_CELL, 0f, 0.195f, 0f, scale = 0.92f)
        )
        val glows = listOf(
            GlowHint(0f, 1.38f, 0f, 0.98f, 0.80f, 0.42f, 1.35f, 0.42f, pulseSpeed = 0f)
        )
        return CpuStructureDef(p.build(), attached, glows, 0.34f, 0.34f)
    }

    // -------------------------------------------------------------------------
    // 7. CRT_DESK — Plank desk, tucked chair, beige PC, live CRT, keyboard/mouse, lamp
    // -------------------------------------------------------------------------
    private fun buildCrtDesk(): CpuStructureDef {
        val hx = 0.66f // 1.32m wide
        val hz = 0.36f // 0.72m deep
        val topY = 0.78f
        val p = PartMap()

        // Plank tabletop + aprons + 4 sturdy square legs
        p.box(WOOD_MED, -hx, topY - 0.06f, -hz, hx, topY, hz)
        p.box(WOOD_DOOR, -hx + 0.08f, topY - 0.13f, -hz + 0.07f, hx - 0.08f, topY - 0.06f, -hz + 0.11f)
        p.box(WOOD_DOOR, -hx + 0.08f, topY - 0.13f, hz - 0.11f, hx - 0.08f, topY - 0.06f, hz - 0.07f)
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val lx = if (sx < 0) -hx + 0.06f else hx - 0.135f
                val lz = if (sz < 0) -hz + 0.06f else hz - 0.135f
                p.box(WOOD_DOOR, lx, 0f, lz, lx + 0.075f, topY - 0.06f, lz + 0.075f)
            }
        }

        // Simple tucked wooden chair at front (+Z, kept compact within desk front apron so player won't get stuck)
        val chW = 0.21f
        val chZ0 = 0.04f
        val chZ1 = 0.34f
        val chSeatY = 0.44f
        p.box(WOOD_TIMBER, -chW, chSeatY - 0.035f, chZ0, chW, chSeatY, chZ1)
        p.box(WOOD_TIMBER, -chW + 0.01f, 0f, chZ0 + 0.01f, -chW + 0.05f, chSeatY - 0.035f, chZ0 + 0.05f)
        p.box(WOOD_TIMBER, chW - 0.05f, 0f, chZ0 + 0.01f, chW - 0.01f, chSeatY - 0.035f, chZ0 + 0.05f)
        p.box(WOOD_TIMBER, -chW + 0.01f, 0f, chZ1 - 0.05f, -chW + 0.05f, 0.80f, chZ1 - 0.01f)
        p.box(WOOD_TIMBER, chW - 0.05f, 0f, chZ1 - 0.05f, chW - 0.01f, 0.80f, chZ1 - 0.01f)
        p.box(WOOD_DOOR, -chW + 0.01f, 0.56f, chZ1 - 0.05f, chW - 0.01f, 0.72f, chZ1 - 0.015f)

        // Beige horizontal desktop PC tower + floppy slot + vents
        val mx = -0.06f
        val mz = -0.08f
        p.box(PC_BEIGE, mx - 0.24f, topY, mz - 0.20f, mx + 0.24f, topY + 0.11f, mz + 0.20f)
        p.box(KEY_DARK, mx + 0.05f, topY + 0.048f, mz + 0.198f, mx + 0.20f, topY + 0.064f, mz + 0.208f)
        p.boxEmissive(LED_GREEN, mx + 0.18f, topY + 0.025f, mz + 0.198f, mx + 0.20f, topY + 0.038f, mz + 0.208f)

        // Deep beige CRT monitor with tapered rear housing + vents + green LED + rear cable
        p.box(PC_BEIGE, mx - 0.22f, topY + 0.11f, mz - 0.05f, mx + 0.22f, topY + 0.44f, mz + 0.16f)
        p.box(PC_BEIGE_DARK, mx - 0.17f, topY + 0.14f, mz - 0.22f, mx + 0.17f, topY + 0.39f, mz - 0.05f)
        // Rear power cord curving down
        p.beam(IRON_DARK, mx, topY + 0.20f, mz - 0.225f, mx - 0.04f, topY + 0.04f, mz - 0.26f, 0.014f, 0.014f)
        p.boxEmissive(LED_GREEN, mx + 0.16f, topY + 0.13f, mz + 0.158f, mx + 0.182f, topY + 0.146f, mz + 0.168f)

        // Live procedural CRT screen quad (+Z emissive!)
        p.texturedQuadZ(
            StructureTexId.CRT_SCREEN,
            mx - 0.185f, topY + 0.165f,
            mx + 0.185f, topY + 0.405f,
            mz + 0.163f,
            facePosZ = true,
            isEmissive = true
        )

        // Separate keyboard + mouse on front edge (+Z)
        p.box(PC_BEIGE, mx - 0.22f, topY, 0.16f, mx + 0.22f, topY + 0.032f, 0.31f)
        p.box(KEY_DARK, mx - 0.20f, topY + 0.032f, 0.18f, mx + 0.20f, topY + 0.040f, 0.285f)
        p.box(PC_BEIGE, 0.26f, topY, 0.18f, 0.33f, topY + 0.028f, 0.27f)

        // Articulated yellow/amber desk lamp on right rear corner
        val lx = 0.47f
        val lz = -0.10f
        p.cylinderFrustum(LAMP_AMBER_PAINT, lx, topY, lz, 0.085f, 0.068f, 0.028f, 8)
        p.beam(STEEL_CLAMP, lx, topY + 0.025f, lz, lx + 0.05f, topY + 0.22f, lz - 0.04f, 0.016f, 0.016f)
        p.beam(STEEL_CLAMP, lx + 0.05f, topY + 0.22f, lz - 0.04f, lx - 0.04f, topY + 0.34f, lz + 0.02f, 0.016f, 0.016f)
        p.cylinderFrustum(LAMP_AMBER_PAINT, lx - 0.05f, topY + 0.23f, lz + 0.03f, 0.088f, 0.038f, 0.105f, 8)
        p.boxEmissive(LAMP_DIFFUSER, lx - 0.08f, topY + 0.21f, lz, lx - 0.02f, topY + 0.24f, lz + 0.06f)

        val glows = listOf(
            GlowHint(mx, topY + 0.285f, mz + 0.19f, 0.32f, 0.92f, 0.68f, 0.62f, 0.22f),
            GlowHint(lx - 0.05f, topY + 0.22f, lz + 0.03f, 0.98f, 0.80f, 0.36f, 0.56f, 0.34f)
        )
        return CpuStructureDef(p.build(), emptyList(), glows, hx * 1.08f, hz * 1.15f)
    }

    // -------------------------------------------------------------------------
    // 8. CRAFTING_BENCH — Heavy bench, shelf, vise, pegboard, tools, clamp lamp
    // -------------------------------------------------------------------------
    private fun buildCraftingBench(): CpuStructureDef {
        val hx = 0.625f // 1.25m wide
        val hz = 0.34f  // 0.68m deep
        val topY = 0.85f
        val p = PartMap()

        // Thick plank tabletop + 4 riveted metal corner caps + 4 sturdy legs + lower shelf
        p.box(WOOD_BASE, -hx, topY - 0.07f, -hz, hx, topY, hz)
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val x0 = if (sx < 0) -hx else hx - 0.09f
                val z0 = if (sz < 0) -hz else hz - 0.09f
                p.box(STEEL_CLAMP, x0, 0f, z0, x0 + 0.09f, 0.03f, z0 + 0.09f)
                p.box(WOOD_DOOR, x0 + 0.005f, 0f, z0 + 0.005f, x0 + 0.085f, topY - 0.07f, z0 + 0.085f)
                // Tabletop corner bracket
                val bx0 = if (sx < 0) -hx - 0.008f else hx - 0.085f
                val bz0 = if (sz < 0) -hz - 0.008f else hz - 0.085f
                p.box(STEEL_BRACKET, bx0, topY - 0.074f, bz0, bx0 + 0.093f, topY + 0.006f, bz0 + 0.093f)
            }
        }
        // Lower wooden storage shelf (y = 0.22..0.26)
        p.box(WOOD_DOOR, -hx + 0.06f, 0.22f, -hz + 0.06f, hx - 0.06f, 0.26f, hz - 0.06f)

        // Iron bench vise clamped to front-left corner
        val vx = -0.44f
        val vz = hz - 0.06f
        p.box(STEEL_BRACKET, vx - 0.065f, topY, vz - 0.09f, vx + 0.065f, topY + 0.08f, vz + 0.08f)
        p.box(STEEL_MID, vx - 0.055f, topY + 0.08f, vz - 0.06f, vx + 0.055f, topY + 0.14f, vz - 0.01f)
        p.box(STEEL_MID, vx - 0.055f, topY + 0.08f, vz + 0.02f, vx + 0.055f, topY + 0.14f, vz + 0.07f)
        p.box(IRON_DARK, vx - 0.015f, topY - 0.14f, vz + 0.07f, vx + 0.015f, topY + 0.09f, vz + 0.10f)

        // Flat wrench lying center-front on tabletop
        p.box(STEEL_LIGHT, -0.06f, topY, 0.06f, 0.12f, topY + 0.016f, 0.088f)
        p.box(STEEL_LIGHT, -0.09f, topY, 0.048f, -0.05f, topY + 0.018f, 0.10f)
        p.box(STEEL_LIGHT, 0.11f, topY, 0.05f, 0.14f, topY + 0.018f, 0.098f)

        // Rear perforated pegboard panel + steel border frame + 2 triangular brackets
        val pbZ = -hz + 0.04f
        val pbTop = 1.48f
        p.box(STEEL_CHARCOAL, -hx + 0.02f, topY, pbZ - 0.025f, hx - 0.02f, pbTop, pbZ + 0.01f)
        p.texturedQuadZ(StructureTexId.PEGBOARD, -hx + 0.06f, topY + 0.04f, hx - 0.06f, pbTop - 0.04f, pbZ + 0.012f, facePosZ = true)
        for (sx in floatArrayOf(-1f, 1f)) {
            val bx = sx * (hx - 0.04f)
            p.beam(STEEL_CLAMP, bx, topY + 0.01f, hz - 0.24f, bx, topY + 0.34f, pbZ, 0.030f, 0.030f)
        }

        // Hanging low-poly tools on pegboard (+Z face)
        val tz = pbZ + 0.024f
        // Hammer (left)
        p.box(WOOD_BASE, -0.40f, 1.04f, tz, -0.37f, 1.30f, tz + 0.02f)
        p.box(STEEL_MID, -0.45f, 1.28f, tz - 0.005f, -0.32f, 1.34f, tz + 0.025f)
        // Hand saw (left-center)
        p.box(WOOD_BASE, -0.22f, 1.22f, tz, -0.14f, 1.34f, tz + 0.022f)
        p.box(STEEL_LIGHT, -0.21f, 1.02f, tz + 0.004f, -0.15f, 1.22f, tz + 0.012f)
        // Pair of red-handled pliers (right)
        for (px in floatArrayOf(0.18f, 0.34f)) {
            p.box(TOOL_RED_GRIP, px - 0.032f, 1.05f, tz, px - 0.012f, 1.18f, tz + 0.018f)
            p.box(TOOL_RED_GRIP, px + 0.012f, 1.05f, tz, px + 0.032f, 1.18f, tz + 0.018f)
            p.box(STEEL_MID, px - 0.022f, 1.18f, tz, px + 0.022f, 1.27f, tz + 0.018f)
        }

        // Amber clamp lamp mounted top-right of pegboard
        p.box(STEEL_CLAMP, 0.38f, pbTop - 0.04f, pbZ - 0.02f, 0.45f, pbTop + 0.03f, pbZ + 0.05f)
        p.beam(STEEL_CLAMP, 0.415f, pbTop + 0.02f, pbZ + 0.03f, 0.36f, pbTop + 0.14f, pbZ + 0.16f, 0.018f, 0.018f)
        p.cylinderFrustum(LAMP_AMBER_PAINT, 0.34f, pbTop + 0.02f, pbZ + 0.19f, 0.095f, 0.042f, 0.11f, 8)
        p.boxEmissive(LAMP_DIFFUSER, 0.31f, pbTop, pbZ + 0.16f, 0.37f, pbTop + 0.03f, pbZ + 0.22f)

        val attached = listOf(
            // Reused ItemMeshFactory items on lower shelf & tabletop
            AttachedItemRef(ItemType.WOOD_PLANK, -0.30f, 0.26f, 0.00f, rotYDeg = 8f, scale = 0.90f),
            AttachedItemRef(ItemType.WOOD_PLANK, -0.29f, 0.295f, 0.02f, rotYDeg = -6f, scale = 0.90f),
            AttachedItemRef(ItemType.SCRAP_METAL, 0.30f, 0.26f, 0.01f, rotYDeg = 18f, scale = 1.05f),
            AttachedItemRef(ItemType.DUCT_TAPE, -0.20f, topY, -0.02f, scale = 0.92f),
            AttachedItemRef(ItemType.CROWBAR, 0.31f, topY, 0.06f, rotYDeg = 16f, scale = 0.88f)
        )
        val glows = listOf(
            GlowHint(0.34f, pbTop + 0.01f, pbZ + 0.19f, 0.98f, 0.82f, 0.38f, 0.72f, 0.36f)
        )
        return CpuStructureDef(p.build(), attached, glows, hx * 1.12f, hz * 1.15f)
    }

    // -------------------------------------------------------------------------
    // 9. MAP_BEACON — Compact tripod, L-shelf w/ VHS + blank retro label, pulsing dome
    // -------------------------------------------------------------------------
    private fun buildMapBeacon(): CpuStructureDef {
        val p = PartMap()
        val collarY = 0.24f
        val footR = 0.155f

        // Compact steel tripod w/ diagonal struts & bolted flat feet
        for (i in 0 until 3) {
            val ang = (i * 120.0 + 30.0) * PI / 180.0
            val fx = cos(ang).toFloat() * footR
            val fz = sin(ang).toFloat() * footR
            p.beam(STEEL_CHARCOAL, fx, 0.018f, fz, 0f, collarY, 0f, 0.022f, 0.022f)
            p.beam(STEEL_CLAMP, fx * 0.55f, 0.12f, fz * 0.55f, 0f, 0.10f, 0f, 0.015f, 0.015f)
            p.box(IRON_DARK, fx - 0.026f, 0f, fz - 0.026f, fx + 0.026f, 0.022f, fz + 0.026f)
        }
        p.box(STEEL_CHARCOAL, -0.026f, 0.09f, -0.026f, 0.026f, 0.44f, 0.026f)

        // L-shaped metal shelf holding VHS cassette upright (+Z face)
        p.box(STEEL_MID, -0.115f, 0.245f, -0.02f, 0.115f, 0.262f, 0.068f)
        p.box(STEEL_MID, -0.115f, 0.245f, -0.032f, 0.115f, 0.365f, -0.016f)

        // Two matte grey duct-tape straps holding cassette onto L-shelf
        p.box(TAPE_GREY, -0.055f, 0.258f, -0.036f, -0.025f, 0.378f, 0.046f)
        p.box(TAPE_GREY, 0.025f, 0.258f, -0.036f, 0.055f, 0.378f, 0.046f)

        // Clean blank retro blue/red striped label overlay centered on front of upright VHS
        p.texturedQuadZ(
            StructureTexId.BEACON_VHS_LABEL,
            -0.046f, 0.285f,
            0.046f, 0.345f,
            0.042f,
            facePosZ = true
        )
        // Small white cassette reel peeks flanking the blank label
        p.box(WHITE_REEL, -0.082f, 0.295f, 0.036f, -0.052f, 0.335f, 0.042f)
        p.box(WHITE_REEL, 0.052f, 0.295f, 0.036f, 0.082f, 0.335f, 0.042f)

        // Small dark transmitter box rear-right + vertical thin antenna + 4 colored wires
        p.box(IRON_DARK, 0.025f, 0.27f, -0.072f, 0.095f, 0.365f, -0.028f)
        p.box(STEEL_CHARCOAL, 0.068f, 0.365f, -0.058f, 0.078f, 0.56f, -0.048f)
        p.beam(WIRE_RED, 0.04f, 0.365f, -0.04f, -0.025f, 0.43f, -0.01f, 0.010f, 0.010f)
        p.beam(WIRE_YELLOW, 0.05f, 0.365f, -0.05f, 0.015f, 0.435f, -0.02f, 0.010f, 0.010f)
        p.beam(WIRE_BLUE, 0.03f, 0.365f, -0.06f, -0.015f, 0.43f, 0.02f, 0.010f, 0.010f)
        p.beam(WIRE_GREEN, 0.06f, 0.365f, -0.035f, 0.02f, 0.43f, 0.015f, 0.010f, 0.010f)

        // Safety red collar + emissive red-amber faceted beacon dome + dark wire cage
        p.cylinderFrustum(BEACON_RED, 0f, 0.43f, 0f, 0.072f, 0.068f, 0.036f, 8)
        p.cylinderFrustumEmissive(BEACON_DOME, 0f, 0.466f, 0f, 0.052f, 0.032f, 0.092f, 8)
        for (angDeg in floatArrayOf(0f, 90f, 180f, 270f)) {
            val r = angDeg * PI.toFloat() / 180f
            val cx = cos(r) * 0.060f
            val cz = sin(r) * 0.060f
            p.box(IRON_DARK, cx - 0.005f, 0.46f, cz - 0.005f, cx + 0.005f, 0.56f, cz + 0.005f)
        }
        p.cylinderFrustum(IRON_DARK, 0f, 0.555f, 0f, 0.062f, 0.022f, 0.018f, 8)

        val attached = listOf(
            // Reuse VHS_TAPE standing upright on the L-shelf (rotated 90° X so flat label faces +Z)
            AttachedItemRef(ItemType.VHS_TAPE, 0f, 0.315f, 0.010f, rotXDeg = 90f, scale = 1.0f)
        )
        val glows = listOf(
            GlowHint(0f, 0.515f, 0f, 0.98f, 0.36f, 0.18f, 0.88f, 0.58f, pulseSpeed = 4.2f)
        )
        return CpuStructureDef(p.build(), attached, glows, 0.22f, 0.22f)
    }

    private fun normalizeMinY(def: CpuStructureDef): CpuStructureDef {
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        var minY = Float.POSITIVE_INFINITY
        for (pt in def.parts) {
            var i = 1
            while (i < pt.vertices.size) {
                val y = pt.vertices[i]
                if (y < minY) minY = y
                i += stride
            }
        }
        if (!minY.isFinite() || abs(minY) < 1e-6f) return def
        val shifted = def.parts.map { pt ->
            val copy = pt.vertices.copyOf()
            var i = 1
            while (i < copy.size) {
                copy[i] -= minY
                i += stride
            }
            CpuPart(copy, pt.color, pt.isEmissive, pt.texId, pt.doubleSided)
        }
        val shiftedAttached = def.attachedItems.map { it.copy(ty = it.ty - minY) }
        val shiftedGlows = def.glowHints.map { it.copy(ly = it.ly - minY) }
        return CpuStructureDef(shifted, shiftedAttached, shiftedGlows, def.shadowRadiusX, def.shadowRadiusZ)
    }

    // =========================================================================
    // Compact flat-shaded geometry accumulator grouped by color/texture
    // =========================================================================
    private class FlatBuf {
        private var data = FloatArray(1024)
        private var size = 0

        private fun ensure(extra: Int) {
            if (size + extra > data.size) {
                var n = data.size * 2
                while (n < size + extra) n *= 2
                data = data.copyOf(n)
            }
        }

        private fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, vv: Float) {
            ensure(9)
            data[size++] = x; data[size++] = y; data[size++] = z
            data[size++] = nx; data[size++] = ny; data[size++] = nz
            data[size++] = u; data[size++] = vv; data[size++] = 1f
        }

        fun triOut(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            ox: Float, oy: Float, oz: Float,
            ua: Float = 0f, va: Float = 0f, ub: Float = 1f, vb: Float = 0f, uc: Float = 1f, vc: Float = 1f
        ) {
            val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
            val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
            var nx = e1y * e2z - e1z * e2y
            var ny = e1z * e2x - e1x * e2z
            var nz = e1x * e2y - e1y * e2x
            val dot = nx * ox + ny * oy + nz * oz
            val flip = dot < 0f
            if (flip) {
                nx = -nx; ny = -ny; nz = -nz
            }
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            nx /= len; ny /= len; nz /= len
            v(ax, ay, az, nx, ny, nz, ua, va)
            if (flip) {
                v(cx, cy, cz, nx, ny, nz, uc, vc)
                v(bx, by, bz, nx, ny, nz, ub, vb)
            } else {
                v(bx, by, bz, nx, ny, nz, ub, vb)
                v(cx, cy, cz, nx, ny, nz, uc, vc)
            }
        }

        fun quadOut(
            ax: Float, ay: Float, az: Float,
            bx: Float, by: Float, bz: Float,
            cx: Float, cy: Float, cz: Float,
            dx: Float, dy: Float, dz: Float,
            ox: Float, oy: Float, oz: Float,
            u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f
        ) {
            triOut(ax, ay, az, bx, by, bz, cx, cy, cz, ox, oy, oz, u0, v1, u1, v1, u1, v0)
            triOut(ax, ay, az, cx, cy, cz, dx, dy, dz, ox, oy, oz, u0, v1, u1, v0, u0, v0)
        }

        fun box(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
            quadOut(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f)
            quadOut(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f)
            quadOut(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f)
            quadOut(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f)
            quadOut(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f)
            quadOut(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f)
        }

        fun taperedBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, topScale: Float) {
            val cx = (x0 + x1) * 0.5f; val cz = (z0 + z1) * 0.5f
            val tx = (x1 - x0) * 0.5f * topScale; val tz = (z1 - z0) * 0.5f * topScale
            quadOut(x0, y0, z1, x1, y0, z1, cx + tx, y1, cz + tz, cx - tx, y1, cz + tz, 0f, 0.2f, 1f)
            quadOut(x1, y0, z0, x0, y0, z0, cx - tx, y1, cz - tz, cx + tx, y1, cz - tz, 0f, 0.2f, -1f)
            quadOut(x1, y0, z1, x1, y0, z0, cx + tx, y1, cz - tz, cx + tx, y1, cz + tz, 1f, 0.2f, 0f)
            quadOut(x0, y0, z0, x0, y0, z1, cx - tx, y1, cz + tz, cx - tx, y1, cz - tz, -1f, 0.2f, 0f)
            quadOut(cx - tx, y1, cz + tz, cx + tx, y1, cz + tz, cx + tx, y1, cz - tz, cx - tx, y1, cz - tz, 0f, 1f, 0f)
            quadOut(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f)
        }

        fun wedgeX(x0: Float, x1: Float, cy: Float, hh: Float, z0: Float, z1: Float) {
            triOut(x0, cy - hh, z1, x1, cy, z1, x0, cy + hh, z1, 0f, 0f, 1f)
            triOut(x0, cy + hh, z0, x1, cy, z0, x0, cy - hh, z0, 0f, 0f, -1f)
            quadOut(x0, cy + hh, z1, x1, cy, z1, x1, cy, z0, x0, cy + hh, z0, 0f, 1f, 0f)
            quadOut(x0, cy - hh, z0, x1, cy, z0, x1, cy, z1, x0, cy - hh, z1, 0f, -1f, 0f)
        }

        fun beam(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, thickA: Float, thickB: Float) {
            val dx = bx - ax; val dy = by - ay; val dz = bz - az
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
            val tx = dx / len; val ty = dy / len; val tz = dz / len
            val ux = if (abs(ty) > 0.9f) 1f else 0f
            val uy = if (abs(ty) > 0.9f) 0f else 1f
            var sx = ty * 0f - tz * uy; var sy = tz * ux - tx * 0f; var sz = tx * uy - ty * ux
            val sl = sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f)
            sx /= sl; sy /= sl; sz /= sl
            val rx = sy * tz - sz * ty; val ry = sz * tx - sx * tz; val rz = sx * ty - sy * tx
            val ha = thickA * 0.5f; val hb = thickB * 0.5f
            val sxa = sx * ha; val sya = sy * ha; val sza = sz * ha
            val rxb = rx * hb; val ryb = ry * hb; val rzb = rz * hb
            val mx = (ax + bx) * 0.5f; val my = (ay + by) * 0.5f; val mz = (az + bz) * 0.5f
            val p0x = ax - sxa - rxb; val p0y = ay - sya - ryb; val p0z = az - sza - rzb
            val p1x = ax + sxa - rxb; val p1y = ay + sya - ryb; val p1z = az + sza - rzb
            val p2x = ax + sxa + rxb; val p2y = ay + sya + ryb; val p2z = az + sza + rzb
            val p3x = ax - sxa + rxb; val p3y = ay - sya + ryb; val p3z = az - sza + rzb
            val q0x = bx - sxa - rxb; val q0y = by - sya - ryb; val q0z = bz - sza - rzb
            val q1x = bx + sxa - rxb; val q1y = by + sya - ryb; val q1z = bz + sza - rzb
            val q2x = bx + sxa + rxb; val q2y = by + sya + ryb; val q2z = bz + sza + rzb
            val q3x = bx - sxa + rxb; val q3y = by - sya + ryb; val q3z = bz - sza + rzb
            quadOut(p0x, p0y, p0z, p1x, p1y, p1z, q1x, q1y, q1z, q0x, q0y, q0z, -rx, -ry, -rz)
            quadOut(p1x, p1y, p1z, p2x, p2y, p2z, q2x, q2y, q2z, q1x, q1y, q1z, sx, sy, sz)
            quadOut(p2x, p2y, p2z, p3x, p3y, p3z, q3x, q3y, q3z, q2x, q2y, q2z, rx, ry, rz)
            quadOut(p3x, p3y, p3z, p0x, p0y, p0z, q0x, q0y, q0z, q3x, q3y, q3z, -sx, -sy, -sz)
            quadOut(p0x, p0y, p0z, p3x, p3y, p3z, p2x, p2y, p2z, p1x, p1y, p1z, ax - mx, ay - my, az - mz)
            quadOut(q0x, q0y, q0z, q1x, q1y, q1z, q2x, q2y, q2z, q3x, q3y, q3z, bx - mx, by - my, bz - mz)
        }

        fun cylinderFrustum(cx: Float, y0: Float, cz: Float, rBot: Float, rTop: Float, height: Float, sides: Int) {
            val y1 = y0 + height
            val step = (2.0 * PI / sides).toFloat()
            for (s in 0 until sides) {
                val a0 = s * step; val a1 = (s + 1) * step
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)
                val mx = (c0 + c1) * 0.5f; val mz = (s0 + s1) * 0.5f
                quadOut(
                    cx + c0 * rBot, y0, cz + s0 * rBot,
                    cx + c1 * rBot, y0, cz + s1 * rBot,
                    cx + c1 * rTop, y1, cz + s1 * rTop,
                    cx + c0 * rTop, y1, cz + s0 * rTop,
                    mx, (rBot - rTop) / height.coerceAtLeast(0.01f), mz
                )
                triOut(cx, y1, cz, cx + c1 * rTop, y1, cz + s1 * rTop, cx + c0 * rTop, y1, cz + s0 * rTop, 0f, 1f, 0f)
                triOut(cx, y0, cz, cx + c0 * rBot, y0, cz + s0 * rBot, cx + c1 * rBot, y0, cz + s1 * rBot, 0f, -1f, 0f)
            }
        }

        fun texturedQuadZ(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, facePosZ: Boolean) {
            if (facePosZ) {
                quadOut(x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z, 0f, 0f, 1f, 0f, 0f, 1f, 1f)
            } else {
                quadOut(x1, y0, z, x0, y0, z, x0, y1, z, x1, y1, z, 0f, 0f, -1f, 0f, 0f, 1f, 1f)
            }
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private class PartMap {
        private val buckets = LinkedHashMap<String, Triple<FlatBuf, FloatArray, Pair<Boolean, StructureTexId?>>>()

        private fun key(col: FloatArray, emissive: Boolean, tex: StructureTexId?): String =
            "${col[0]}_${col[1]}_${col[2]}_${emissive}_${tex?.name}"

        private fun buf(col: FloatArray, emissive: Boolean = false, tex: StructureTexId? = null): FlatBuf {
            val k = key(col, emissive, tex)
            return buckets.getOrPut(k) { Triple(FlatBuf(), col, emissive to tex) }.first
        }

        fun box(col: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) =
            buf(col).box(x0, y0, z0, x1, y1, z1)

        fun boxEmissive(col: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) =
            buf(col, emissive = true).box(x0, y0, z0, x1, y1, z1)

        fun taperedBox(col: FloatArray, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, topScale: Float) =
            buf(col).taperedBox(x0, y0, z0, x1, y1, z1, topScale)

        fun wedgeX(col: FloatArray, x0: Float, x1: Float, cy: Float, hh: Float, z0: Float, z1: Float) =
            buf(col).wedgeX(x0, x1, cy, hh, z0, z1)

        fun beam(col: FloatArray, ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, thickA: Float, thickB: Float) =
            buf(col).beam(ax, ay, az, bx, by, bz, thickA, thickB)

        fun cylinderFrustum(col: FloatArray, cx: Float, y0: Float, cz: Float, rBot: Float, rTop: Float, h: Float, sides: Int) =
            buf(col).cylinderFrustum(cx, y0, cz, rBot, rTop, h, sides)

        fun cylinderFrustumEmissive(col: FloatArray, cx: Float, y0: Float, cz: Float, rBot: Float, rTop: Float, h: Float, sides: Int) =
            buf(col, emissive = true).cylinderFrustum(cx, y0, cz, rBot, rTop, h, sides)

        fun texturedQuadZ(tex: StructureTexId, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, facePosZ: Boolean, isEmissive: Boolean = false) =
            buf(WHITE_REEL, emissive = isEmissive, tex = tex).texturedQuadZ(x0, y0, x1, y1, z, facePosZ)

        fun build(): List<CpuPart> = buckets.values.map { (fb, col, flags) ->
            CpuPart(fb.toArray(), col, isEmissive = flags.first, texId = flags.second)
        }
    }
}
