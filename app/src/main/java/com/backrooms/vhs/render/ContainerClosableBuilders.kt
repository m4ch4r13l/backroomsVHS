package com.backrooms.vhs.render

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.render.ContainerMeshPrimitives.AttachedItemRef
import com.backrooms.vhs.render.ContainerMeshPrimitives.BATTERY_TOP
import com.backrooms.vhs.render.ContainerMeshPrimitives.BLUE_CRATE
import com.backrooms.vhs.render.ContainerMeshPrimitives.BLUE_CRATE_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.BLUE_CRATE_LIGHT
import com.backrooms.vhs.render.ContainerMeshPrimitives.CABINET_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.CABINET_OLIVE
import com.backrooms.vhs.render.ContainerMeshPrimitives.CAN_GOLD
import com.backrooms.vhs.render.ContainerMeshPrimitives.CAN_RED
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD_LIGHT
import com.backrooms.vhs.render.ContainerMeshPrimitives.CLOTH_HANG
import com.backrooms.vhs.render.ContainerMeshPrimitives.CpuContainerDef
import com.backrooms.vhs.render.ContainerMeshPrimitives.FOLDER_BEIGE
import com.backrooms.vhs.render.ContainerMeshPrimitives.IRON_CORNER
import com.backrooms.vhs.render.ContainerMeshPrimitives.IRON_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.LABEL_CREAM
import com.backrooms.vhs.render.ContainerMeshPrimitives.LOCKER_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.LOCKER_OLIVE
import com.backrooms.vhs.render.ContainerMeshPrimitives.OLIVE_CACHE
import com.backrooms.vhs.render.ContainerMeshPrimitives.OLIVE_CACHE_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.OLIVE_INNER
import com.backrooms.vhs.render.ContainerMeshPrimitives.PACK_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.PACK_KHAKI
import com.backrooms.vhs.render.ContainerMeshPrimitives.PACK_STRAP
import com.backrooms.vhs.render.ContainerMeshPrimitives.PAPER_CREAM
import com.backrooms.vhs.render.ContainerMeshPrimitives.PartMap
import com.backrooms.vhs.render.ContainerMeshPrimitives.RUST
import com.backrooms.vhs.render.ContainerMeshPrimitives.SCREW_YELLOW
import com.backrooms.vhs.render.ContainerMeshPrimitives.STEEL_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.STEEL_LIGHT
import com.backrooms.vhs.render.ContainerMeshPrimitives.STEEL_MID
import com.backrooms.vhs.render.ContainerMeshPrimitives.TAPE_BEIGE
import com.backrooms.vhs.render.ContainerMeshPrimitives.TOOLBOX_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.TOOLBOX_RED
import com.backrooms.vhs.render.ContainerMeshPrimitives.TOOLBOX_TRAY
import com.backrooms.vhs.render.ContainerMeshPrimitives.TOOL_RED_GRIP
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_BASE
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_INNER
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_MED
import com.backrooms.vhs.render.ContainerMeshPrimitives.ZIPPER_METAL
import com.backrooms.vhs.world.PropType

/**
 * Group A closable loot containers (9): closed state draws ZERO interior items;
 * open states pivot lids/flaps/drawers/doors/zippers outward and expose reused
 * ItemMeshFactory sub-meshes in State 1 (OPEN_WITH_ITEMS) or hollow empty interior
 * in State 2 (OPEN_EMPTY).
 */
object ContainerClosableBuilders {

    // 1. WOOD_CRATE — Planks, corner posts, skids, 8 iron corners, hinged lid (-68 deg)
    fun buildWoodCrate(): CpuContainerDef {
        val hx = 0.43f; val hz = 0.31f; val bodyH = 0.56f; val lidH = 0.06f; val w = 0.036f
        val base = PartMap()
        val closed = PartMap()
        val open = PartMap()

        // Short bottom skids
        base.box(WOOD_DARK, -hx + 0.03f, 0f, -hz + 0.01f, -hx + 0.14f, 0.045f, hz - 0.01f)
        base.box(WOOD_DARK, hx - 0.14f, 0f, -hz + 0.01f, hx - 0.03f, 0.045f, hz - 0.01f)
        // Hollow wood box
        base.hollowBox(WOOD_BASE, WOOD_INNER, hx, 0.045f, bodyH, hz, w, 0.04f)
        // Corner vertical wood stiles + 8 iron corner brackets w/ rivets
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val px = if (sx < 0) -hx else hx - 0.065f
                val pz = if (sz < 0) -hz else hz - 0.065f
                base.box(WOOD_MED, px, 0.045f, pz, px + 0.065f, bodyH, pz + 0.065f)
                val cx = if (sx < 0) -hx - 0.01f else hx - 0.075f
                val cz = if (sz < 0) -hz - 0.01f else hz - 0.075f
                base.box(IRON_CORNER, cx, 0.045f, cz, cx + 0.085f, 0.115f, cz + 0.085f)
                base.box(IRON_CORNER, cx, bodyH - 0.07f, cz, cx + 0.085f, bodyH + 0.005f, cz + 0.085f)
            }
        }
        // Horizontal plank shadow bands front & back
        for (py in floatArrayOf(0.20f, 0.36f)) {
            base.box(WOOD_DARK, -hx + 0.05f, py, hz - 0.004f, hx - 0.05f, py + 0.014f, hz + 0.006f)
            base.box(WOOD_DARK, -hx + 0.05f, py, -hz - 0.006f, hx - 0.05f, py + 0.014f, -hz + 0.004f)
        }
        // 2 front lower latch plates
        for (lx in floatArrayOf(-0.20f, 0.20f)) {
            base.box(IRON_CORNER, lx - 0.028f, bodyH - 0.11f, hz, lx + 0.028f, bodyH - 0.015f, hz + 0.016f)
            // Rear hinge barrels
            base.box(IRON_DARK, lx - 0.032f, bodyH - 0.022f, -hz - 0.018f, lx + 0.032f, bodyH + 0.02f, -hz + 0.008f)
        }

        // Lid geometry helper (closed angle = 0, open tilted back -68 deg around top-rear edge)
        fun addLid(pm: PartMap, angDeg: Float) {
            pm.boxRotX(WOOD_BASE, -hx - 0.008f, bodyH, -hz - 0.008f, hx + 0.008f, bodyH + lidH * 0.72f, hz + 0.008f, bodyH, -hz, angDeg)
            // 2 reinforced cross battens
            for (bx in floatArrayOf(-0.22f, 0.22f)) {
                pm.boxRotX(WOOD_MED, bx - 0.04f, bodyH + lidH * 0.72f, -hz - 0.008f, bx + 0.04f, bodyH + lidH + 0.012f, hz + 0.008f, bodyH, -hz, angDeg)
                pm.boxRotX(STEEL_LIGHT, bx - 0.022f, bodyH + lidH * 0.25f, hz + 0.004f, bx + 0.022f, bodyH + lidH + 0.016f, hz + 0.020f, bodyH, -hz, angDeg)
            }
        }
        addLid(closed, 0f)
        addLid(open, -68f)

        val items = listOf(
            AttachedItemRef(ItemType.WOOD_PLANK, -0.06f, 0.09f, -0.06f, rotYDeg = 14f, scale = 0.85f),
            AttachedItemRef(ItemType.WOOD_PLANK, -0.04f, 0.13f, 0.02f, rotYDeg = -18f, scale = 0.85f),
            AttachedItemRef(ItemType.SCRAP_METAL, -0.22f, 0.09f, 0.04f, rotYDeg = 32f, scale = 1.0f),
            AttachedItemRef(ItemType.DUCT_TAPE, 0.22f, 0.09f, -0.06f, scale = 1.0f),
            AttachedItemRef(ItemType.WIRE_PART, 0.16f, 0.09f, 0.10f, rotYDeg = -25f, scale = 0.95f)
        )
        return CpuContainerDef(
            PropType.WOOD_CRATE, hx * 2f, bodyH + lidH, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.18f, shadowRadiusZ = hz * 1.24f
        )
    }

    // 2. SMALL_BOX — Compact wooden chest, 8 iron corners, central clasp, lid (-80 deg)
    fun buildSmallBox(): CpuContainerDef {
        val hx = 0.28f; val hz = 0.21f; val bodyH = 0.29f; val lidH = 0.06f; val w = 0.026f
        val base = PartMap(); val closed = PartMap(); val open = PartMap()
        base.hollowBox(WOOD_MED, WOOD_INNER, hx, 0f, bodyH, hz, w, 0.028f)
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val cx = if (sx < 0) -hx - 0.008f else hx - 0.056f
                val cz = if (sz < 0) -hz - 0.008f else hz - 0.056f
                base.box(IRON_CORNER, cx, 0f, cz, cx + 0.064f, 0.06f, cz + 0.064f)
                base.box(IRON_CORNER, cx, bodyH - 0.058f, cz, cx + 0.064f, bodyH + 0.004f, cz + 0.064f)
            }
        }
        // Central front clasp plate & rear hinges
        base.box(IRON_CORNER, -0.042f, bodyH - 0.095f, hz, 0.042f, bodyH - 0.01f, hz + 0.016f)
        base.box(IRON_DARK, -0.14f, bodyH - 0.015f, -hz - 0.014f, -0.08f, bodyH + 0.015f, -hz + 0.006f)
        base.box(IRON_DARK, 0.08f, bodyH - 0.015f, -hz - 0.014f, 0.14f, bodyH + 0.015f, -hz + 0.006f)

        fun addLid(pm: PartMap, angDeg: Float) {
            pm.boxRotX(WOOD_MED, -hx - 0.006f, bodyH, -hz - 0.006f, hx + 0.006f, bodyH + lidH, hz + 0.006f, bodyH, -hz, angDeg)
            for (sx in floatArrayOf(-1f, 1f)) {
                val cx = if (sx < 0) -hx - 0.01f else hx - 0.054f
                pm.boxRotX(IRON_CORNER, cx, bodyH + 0.01f, hz - 0.05f, cx + 0.064f, bodyH + lidH + 0.006f, hz + 0.01f, bodyH, -hz, angDeg)
                pm.boxRotX(IRON_CORNER, cx, bodyH + 0.01f, -hz - 0.01f, cx + 0.064f, bodyH + lidH + 0.006f, -hz + 0.05f, bodyH, -hz, angDeg)
            }
            pm.boxRotX(STEEL_LIGHT, -0.025f, bodyH + 0.01f, hz + 0.004f, 0.025f, bodyH + lidH + 0.008f, hz + 0.02f, bodyH, -hz, angDeg)
        }
        addLid(closed, 0f)
        addLid(open, -80f)

        val items = listOf(
            AttachedItemRef(ItemType.BATTERY_CELL, -0.14f, 0.028f, -0.02f, scale = 0.85f),
            AttachedItemRef(ItemType.BANDAGE, 0.02f, 0.028f, 0.03f, rotYDeg = 22f, scale = 0.90f),
            AttachedItemRef(ItemType.PAPER_SHEET, 0.14f, 0.030f, -0.03f, rotYDeg = -28f, scale = 0.72f)
        )
        return CpuContainerDef(
            PropType.SMALL_BOX, hx * 2f, bodyH + lidH, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.2f, shadowRadiusZ = hz * 1.25f
        )
    }

    // 3. SUPPLY_CACHE — Ribbed olive tactical box, white "SUPPLIES" stencil, dividers, lid (-85 deg)
    fun buildSupplyCache(): CpuContainerDef {
        val hx = 0.39f; val hz = 0.25f; val bodyH = 0.34f; val lidH = 0.10f; val w = 0.03f
        val base = PartMap(); val closed = PartMap(); val open = PartMap()
        base.hollowBox(OLIVE_CACHE, OLIVE_INNER, hx, 0f, bodyH, hz, w, 0.032f)
        // Dark interior cross dividers
        base.box(OLIVE_INNER, -0.04f, 0.032f, -hz + w, -0.022f, bodyH - 0.03f, hz - w)
        base.box(OLIVE_INNER, -0.022f, 0.032f, -0.01f, hx - w, bodyH - 0.03f, 0.01f)
        // Structural outer ribs & corner bumpers
        for (rx in floatArrayOf(-0.24f, 0.24f)) {
            base.box(OLIVE_CACHE_DARK, rx - 0.026f, 0f, -hz - 0.012f, rx + 0.026f, bodyH, hz + 0.012f)
        }
        for (sx in floatArrayOf(-1f, 1f)) {
            val ax = if (sx < 0) -hx - 0.024f else hx + 0.002f
            base.box(IRON_CORNER, ax, 0.16f, -0.09f, ax + 0.022f, 0.23f, 0.09f)
        }
        // Clean military white "SUPPLIES" stencil quad on front
        base.texturedQuadZ(ContainerTexId.SUPPLIES_STENCIL, -0.17f, 0.09f, 0.17f, 0.24f, hz + 0.015f, facePosZ = true)
        // 2 metal latches
        for (lx in floatArrayOf(-0.22f, 0.22f)) {
            base.box(STEEL_DARK, lx - 0.03f, bodyH - 0.09f, hz + 0.008f, lx + 0.03f, bodyH + 0.005f, hz + 0.026f)
        }

        fun addLid(pm: PartMap, angDeg: Float) {
            pm.boxRotX(OLIVE_CACHE, -hx - 0.008f, bodyH, -hz - 0.008f, hx + 0.008f, bodyH + lidH, hz + 0.008f, bodyH, -hz, angDeg)
            pm.boxRotX(OLIVE_CACHE_DARK, -hx + 0.04f, bodyH + lidH, -hz + 0.04f, hx - 0.04f, bodyH + lidH + 0.016f, hz - 0.04f, bodyH, -hz, angDeg)
            for (rx in floatArrayOf(-0.24f, 0.24f)) {
                pm.boxRotX(OLIVE_CACHE_DARK, rx - 0.03f, bodyH + 0.02f, -hz - 0.014f, rx + 0.03f, bodyH + lidH + 0.022f, hz + 0.014f, bodyH, -hz, angDeg)
            }
        }
        addLid(closed, 0f)
        addLid(open, -85f)

        val items = listOf(
            AttachedItemRef(ItemType.ALMOND_WATER, -0.22f, 0.035f, -0.05f, scale = 0.88f),
            AttachedItemRef(ItemType.BANDAGE, -0.22f, 0.035f, 0.11f, rotYDeg = 12f, scale = 0.86f),
            AttachedItemRef(ItemType.FLARE, 0.09f, 0.045f, 0.10f, rotYDeg = 88f, scale = 0.82f),
            AttachedItemRef(ItemType.OLD_CELL, 0.08f, 0.035f, -0.08f, scale = 0.78f),
            AttachedItemRef(ItemType.BATTERY_CELL, 0.18f, 0.035f, -0.08f, scale = 0.78f),
            AttachedItemRef(ItemType.EMPTY_CAN, 0.25f, 0.035f, 0.10f, scale = 0.75f)
        )
        return CpuContainerDef(
            PropType.SUPPLY_CACHE, hx * 2f, bodyH + lidH, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.18f, shadowRadiusZ = hz * 1.24f
        )
    }

    // 4. CARDBOARD_BOX — Kraft box w/ tape & shipping icons, 4 folding flaps
    fun buildCardboardBox(): CpuContainerDef {
        val hx = 0.31f; val hz = 0.27f; val h = 0.44f; val w = 0.018f
        val base = PartMap(); val closed = PartMap(); val open = PartMap()
        base.hollowBox(CARDBOARD, CARDBOARD_DARK, hx, 0f, h, hz, w, 0.02f)
        // Front shipping pictograms (up arrows + umbrella) + beige packing tape edge
        base.texturedQuadZ(ContainerTexId.CARDBOARD_FRONT, -hx + 0.002f, 0.01f, hx - 0.002f, h - 0.004f, hz + 0.003f, facePosZ = true)
        base.box(TAPE_BEIGE, -0.04f, h - 0.14f, -hz - 0.005f, 0.04f, h, -hz + 0.003f)

        // Closed: flaps meet at center sealed with beige packing tape strip
        closed.box(CARDBOARD_LIGHT, -hx, h, -hz, hx, h + 0.026f, -0.006f)
        closed.box(CARDBOARD_LIGHT, -hx, h, 0.006f, hx, h + 0.026f, hz)
        closed.box(TAPE_BEIGE, -hx - 0.004f, h + 0.025f, -0.042f, hx + 0.004f, h + 0.032f, 0.042f)

        // Open: 4 flaps folded outward asymmetrically
        open.boxRotX(CARDBOARD_LIGHT, -hx, h, hz - 0.006f, hx, h + 0.014f, hz + 0.21f, h, hz, 34f)
        open.boxRotX(CARDBOARD_LIGHT, -hx, h, -hz - 0.21f, hx, h + 0.014f, -hz + 0.006f, h, -hz, -42f)
        open.boxRotZ(CARDBOARD, hx - 0.006f, h, -hz, hx + 0.19f, h + 0.014f, hz, hx, h, -28f)
        open.boxRotZ(CARDBOARD, -hx - 0.19f, h, -hz, -hx + 0.006f, h + 0.014f, hz, -hx, h, 38f)

        val items = listOf(
            AttachedItemRef(ItemType.PAPER_SHEET, -0.10f, 0.10f, 0.04f, rotYDeg = -22f, scale = 0.85f),
            AttachedItemRef(ItemType.DUCT_TAPE, 0.01f, 0.14f, -0.06f, scale = 0.92f),
            AttachedItemRef(ItemType.RAG_CLEAN, -0.04f, 0.10f, 0.10f, rotYDeg = 30f, scale = 0.92f),
            AttachedItemRef(ItemType.ALMOND_WATER, 0.16f, 0.09f, 0.02f, rotZDeg = -8f, scale = 0.92f)
        )
        return CpuContainerDef(
            PropType.CARDBOARD_BOX, hx * 2f, h + 0.03f, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.22f, shadowRadiusZ = hz * 1.22f
        )
    }

    // 5. BLUE_CRATE — Ribbed slate-blue industrial polymer crate, caution stripes, lid (-90 deg)
    fun buildBlueCrate(): CpuContainerDef {
        val hx = 0.41f; val hz = 0.27f; val bodyH = 0.37f; val lidH = 0.11f; val w = 0.032f
        val base = PartMap(); val closed = PartMap(); val open = PartMap()
        base.hollowBox(BLUE_CRATE, BLUE_CRATE_DARK, hx, 0f, bodyH, hz, w, 0.03f)
        // Thick vertical structural ribs
        for (rx in floatArrayOf(-0.28f, -0.10f, 0.10f, 0.28f)) {
            base.box(BLUE_CRATE_DARK, rx - 0.022f, 0f, hz - 0.004f, rx + 0.022f, bodyH - 0.05f, hz + 0.018f)
            base.box(BLUE_CRATE_DARK, rx - 0.022f, 0f, -hz - 0.018f, rx + 0.022f, bodyH - 0.05f, -hz + 0.004f)
        }
        // Caution yellow/black diagonal hazard band along upper front lip
        base.texturedQuadZ(ContainerTexId.CAUTION_STRIPES, -hx + 0.03f, bodyH - 0.055f, hx - 0.03f, bodyH - 0.008f, hz + 0.019f, facePosZ = true)
        // Recessed side handles & 2 grey metal latches
        for (sx in floatArrayOf(-1f, 1f)) {
            val ax = if (sx < 0) -hx - 0.016f else hx
            base.box(IRON_CORNER, ax, 0.17f, -0.09f, ax + 0.016f, 0.25f, 0.09f)
        }
        for (lx in floatArrayOf(-0.23f, 0.23f)) {
            base.box(STEEL_MID, lx - 0.028f, bodyH - 0.10f, hz + 0.014f, lx + 0.028f, bodyH + 0.004f, hz + 0.030f)
        }

        fun addLid(pm: PartMap, angDeg: Float) {
            pm.boxRotX(BLUE_CRATE_LIGHT, -hx - 0.01f, bodyH, -hz - 0.01f, hx + 0.01f, bodyH + lidH, hz + 0.01f, bodyH, -hz, angDeg)
            for (rx in floatArrayOf(-0.25f, 0.25f)) {
                pm.boxRotX(BLUE_CRATE_DARK, rx - 0.035f, bodyH + 0.02f, -hz - 0.014f, rx + 0.035f, bodyH + lidH + 0.014f, hz + 0.014f, bodyH, -hz, angDeg)
            }
        }
        addLid(closed, 0f)
        addLid(open, -90f)

        val items = listOf(
            AttachedItemRef(ItemType.CHEM_TUBE, -0.20f, 0.08f, 0.02f, rotXDeg = -18f, rotZDeg = 28f, scale = 1.15f),
            AttachedItemRef(ItemType.CHEM_TUBE, -0.10f, 0.08f, -0.05f, rotXDeg = 10f, rotZDeg = 14f, scale = 1.15f),
            AttachedItemRef(ItemType.WIRE_PART, 0.02f, 0.04f, 0.03f, rotYDeg = 16f, scale = 1.10f),
            AttachedItemRef(ItemType.OLD_CELL, 0.24f, 0.032f, -0.02f, rotYDeg = -22f, scale = 0.92f)
        )
        return CpuContainerDef(
            PropType.BLUE_CRATE, hx * 2f, bodyH + lidH, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.18f, shadowRadiusZ = hz * 1.24f
        )
    }

    // 6. TOOLBOX — Worn red metal chest, beveled lid w/ dark handle, tray & tools
    fun buildToolbox(): CpuContainerDef {
        val hx = 0.29f; val hz = 0.16f; val bodyH = 0.21f; val lidH = 0.10f; val w = 0.018f
        val base = PartMap(); val closed = PartMap(); val open = PartMap(); val s1Parts = PartMap()
        base.hollowBox(TOOLBOX_RED, TOOLBOX_DARK, hx, 0f, bodyH, hz, w, 0.02f)
        // Rust chips accent + inner divider tray
        base.box(RUST, -hx + 0.04f, 0.02f, hz - 0.002f, -hx + 0.10f, 0.07f, hz + 0.004f)
        base.box(RUST, hx - 0.11f, 0.11f, hz - 0.002f, hx - 0.05f, 0.16f, hz + 0.004f)
        base.box(TOOLBOX_TRAY, 0.07f, 0.02f, -hz + w, 0.085f, bodyH - 0.02f, hz - w)
        base.box(TOOLBOX_TRAY, -hx + w, 0.09f, -0.01f, 0.07f, 0.105f, hz - w)
        // 2 front metal latches & side fold handles
        for (lx in floatArrayOf(-0.16f, 0.16f)) {
            base.box(STEEL_MID, lx - 0.022f, bodyH - 0.065f, hz, lx + 0.022f, bodyH + 0.005f, hz + 0.016f)
        }
        for (sx in floatArrayOf(-1f, 1f)) {
            val ax = if (sx < 0) -hx - 0.014f else hx
            base.box(STEEL_DARK, ax, 0.09f, -0.06f, ax + 0.014f, 0.15f, 0.06f)
        }

        fun addLid(pm: PartMap, angDeg: Float) {
            pm.boxRotX(TOOLBOX_RED, -hx - 0.004f, bodyH, -hz - 0.004f, hx + 0.004f, bodyH + lidH * 0.65f, hz + 0.004f, bodyH, -hz, angDeg)
            pm.boxRotX(TOOLBOX_DARK, -hx + 0.02f, bodyH + lidH * 0.65f, -hz + 0.025f, hx - 0.02f, bodyH + lidH, hz - 0.025f, bodyH, -hz, angDeg)
            // Top carry handle
            pm.boxRotX(STEEL_DARK, -0.09f, bodyH + lidH, -0.016f, -0.07f, bodyH + lidH + 0.045f, 0.016f, bodyH, -hz, angDeg)
            pm.boxRotX(STEEL_DARK, 0.07f, bodyH + lidH, -0.016f, 0.09f, bodyH + lidH + 0.045f, 0.016f, bodyH, -hz, angDeg)
            pm.boxRotX(STEEL_LIGHT, -0.095f, bodyH + lidH + 0.036f, -0.018f, 0.095f, bodyH + lidH + 0.056f, 0.018f, bodyH, -hz, angDeg)
        }
        addLid(closed, 0f)
        addLid(open, -86f)

        // Small bespoke tools inside State 1 tray (wrench, screwdriver, red-handled pliers)
        s1Parts.box(STEEL_LIGHT, -0.22f, 0.11f, -0.04f, 0.02f, 0.128f, -0.012f)
        s1Parts.box(STEEL_LIGHT, -0.25f, 0.11f, -0.054f, -0.20f, 0.13f, 0.002f)
        s1Parts.box(SCREW_YELLOW, -0.20f, 0.11f, 0.045f, -0.11f, 0.138f, 0.075f)
        s1Parts.box(STEEL_LIGHT, -0.11f, 0.116f, 0.054f, 0.02f, 0.13f, 0.066f)
        s1Parts.box(TOOL_RED_GRIP, -0.06f, 0.11f, -0.09f, 0.04f, 0.13f, -0.065f)
        s1Parts.box(TOOL_RED_GRIP, -0.06f, 0.11f, -0.05f, 0.04f, 0.13f, -0.025f)

        val items = listOf(
            AttachedItemRef(ItemType.DUCT_TAPE, 0.17f, 0.095f, -0.04f, scale = 0.72f),
            AttachedItemRef(ItemType.WIRE_PART, 0.17f, 0.03f, 0.06f, scale = 0.65f)
        )
        return CpuContainerDef(
            PropType.TOOLBOX, hx * 2f, bodyH + lidH + 0.05f, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Parts = s1Parts.build(), state1Items = items,
            shadowRadiusX = hx * 1.22f, shadowRadiusZ = hz * 1.32f
        )
    }

    // 7. FILING_CABINET — Olive grey 4-drawer cabinet, staggered open drawers & files
    fun buildFilingCabinet(): CpuContainerDef {
        val hx = 0.27f; val hz = 0.29f; val h = 1.32f; val w = 0.026f
        val base = PartMap(); val closed = PartMap(); val open = PartMap(); val s1Parts = PartMap()
        // Outer shell with recessed front cavity
        base.box(CABINET_OLIVE, -hx, 0f, -hz, hx, 0.06f, hz)
        base.box(CABINET_OLIVE, -hx, h - 0.04f, -hz, hx, h, hz)
        base.box(CABINET_OLIVE, -hx, 0.06f, -hz, -hx + w, h - 0.04f, hz)
        base.box(CABINET_OLIVE, hx - w, 0.06f, -hz, hx, h - 0.04f, hz)
        base.box(CABINET_OLIVE, -hx + w, 0.06f, -hz, hx - w, h - 0.04f, -hz + w)
        base.box(CABINET_DARK, -hx + w, 0.06f, -hz + w, hx - w, h - 0.04f, hz - 0.04f)
        // Lock cylinder top-right
        base.box(STEEL_LIGHT, hx - 0.06f, h - 0.032f, hz, hx - 0.034f, h - 0.01f, hz + 0.008f)

        val dH = (h - 0.14f) / 4f // ~0.295m per drawer
        fun addDrawer(pm: PartMap, idx: Int, pullZ: Float, hollowInterior: Boolean) {
            val y0 = 0.07f + idx * dH
            val y1 = y0 + dH - 0.02f
            val fz = hz + pullZ
            if (pullZ > 0.01f) {
                // Side slide rails & hollow drawer tray
                pm.box(STEEL_LIGHT, -hx + w, y0 + 0.04f, hz - 0.06f, -hx + w + 0.016f, y0 + 0.08f, fz - 0.01f)
                pm.box(STEEL_LIGHT, hx - w - 0.016f, y0 + 0.04f, hz - 0.06f, hx - w, y0 + 0.08f, fz - 0.01f)
                pm.box(CABINET_DARK, -hx + w + 0.01f, y0 + 0.01f, hz - 0.02f, hx - w - 0.01f, y0 + 0.028f, fz)
                pm.box(CABINET_DARK, -hx + w + 0.01f, y0 + 0.01f, hz - 0.02f, -hx + w + 0.028f, y1 - 0.05f, fz)
                pm.box(CABINET_DARK, hx - w - 0.028f, y0 + 0.01f, hz - 0.02f, hx - w - 0.01f, y1 - 0.05f, fz)
                if (!hollowInterior) {
                    // Closed face stays slightly recessed behind front
                }
            }
            // Front drawer face + label holder + curved pull handle
            pm.box(CABINET_OLIVE, -hx + w + 0.004f, y0, fz - 0.02f, hx - w - 0.004f, y1, fz + 0.012f)
            pm.box(LABEL_CREAM, -0.055f, y1 - 0.085f, fz + 0.012f, 0.055f, y1 - 0.035f, fz + 0.018f)
            pm.box(STEEL_LIGHT, -0.068f, y0 + 0.10f, fz + 0.012f, 0.068f, y0 + 0.125f, fz + 0.042f)
        }

        // Bottom 2 drawers stay closed in all states (part of base)
        addDrawer(base, 0, 0f, true)
        addDrawer(base, 1, 0f, true)
        // State 0: drawers 2 & 3 closed
        addDrawer(closed, 2, 0f, true)
        addDrawer(closed, 3, 0f, true)
        // State 1 (OPEN_WITH_ITEMS): top drawer pulled 0.24m, drawer 2 pulled 0.30m + files/papers
        addDrawer(open, 2, 0.24f, false) // drawer 2 slides out in state 1/2? Wait: in state 2 top open hollow, lower closed
        // Better: put State 2 open drawer in openParts (top drawer open) and State 1 extra drawer + folders in s1Parts!
        val openClean = PartMap()
        addDrawer(openClean, 3, 0.26f, true)
        addDrawer(s1Parts, 2, 0.30f, false)
        // Drawers 2 & 3 beige folders standing inside open trays
        val y2 = 0.07f + 2 * dH + 0.03f
        val y3 = 0.07f + 3 * dH + 0.03f
        for (i in 0 until 4) {
            val zOff = hz + 0.04f + i * 0.055f
            s1Parts.box(FOLDER_BEIGE, -hx + 0.06f, y2, zOff, hx - 0.06f, y2 + 0.22f, zOff + 0.016f)
            s1Parts.box(if (i % 2 == 0) FOLDER_BEIGE else PAPER_CREAM, -hx + 0.06f, y3, zOff - 0.02f, hx - 0.06f, y3 + 0.23f, zOff - 0.004f)
        }
        val items = listOf(
            AttachedItemRef(ItemType.PAPER_SHEET, 0.06f, y3 + 0.14f, hz + 0.12f, rotXDeg = -68f, rotYDeg = 12f, scale = 0.72f)
        )
        return CpuContainerDef(
            PropType.FILING_CABINET, hx * 2f, h, hz * 2f,
            base.build(), closed.build(), openClean.build(),
            state1Parts = s1Parts.build(), state1Items = items,
            shadowRadiusX = hx * 1.2f, shadowRadiusZ = hz * 1.32f
        )
    }

    // 8. METAL_LOCKER — Tall olive grey locker on 4 short tapered feet, vent slats, right-hinged door
    fun buildMetalLocker(): CpuContainerDef {
        val hx = 0.31f; val hz = 0.26f; val h = 1.88f; val legH = 0.12f; val w = 0.026f
        val base = PartMap(); val closed = PartMap(); val open = PartMap(); val s1Parts = PartMap()
        // 4 short tapered legs
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val lx = if (sx < 0) -hx + 0.02f else hx - 0.07f
                val lz = if (sz < 0) -hz + 0.02f else hz - 0.07f
                base.box(LOCKER_OLIVE, lx, 0f, lz, lx + 0.05f, legH, lz + 0.05f)
            }
        }
        // Hollow locker cabinet (open +Z front completely unobstructed for player hiding!)
        base.box(LOCKER_OLIVE, -hx, legH, -hz, hx, legH + 0.03f, hz) // floor
        base.box(LOCKER_OLIVE, -hx, h - 0.03f, -hz, hx, h, hz) // roof
        base.box(LOCKER_OLIVE, -hx, legH, -hz, -hx + w, h, hz) // left wall
        base.box(LOCKER_OLIVE, hx - w, legH, -hz, hx, h, hz) // right wall
        base.box(LOCKER_OLIVE, -hx, legH, -hz, hx, h, -hz + w) // back wall
        // Darker interior lining + upper shelf + metal hook
        base.box(LOCKER_DARK, -hx + w, legH + 0.03f, -hz + w, hx - w, h - 0.03f, -hz + w + 0.008f)
        base.box(LOCKER_OLIVE, -hx + w, 1.48f, -hz + w, hx - w, 1.505f, hz - 0.04f)
        base.box(STEEL_DARK, 0.14f, 1.32f, -hz + w, 0.165f, 1.38f, -hz + w + 0.05f)
        base.box(STEEL_DARK, 0.14f, 1.32f, -hz + w + 0.04f, 0.165f, 1.34f, -hz + w + 0.06f)

        // Door hinged at right edge (pivX = hx - 0.01f, pivZ = hz)
        fun addDoor(pm: PartMap, angDeg: Float) {
            val x0 = -hx + 0.01f; val x1 = hx - 0.01f; val y0 = legH + 0.02f; val y1 = h - 0.02f
            val z0 = hz - 0.024f; val z1 = hz + 0.004f
            pm.boxRotY(LOCKER_OLIVE, x0, y0, z0, x1, y1, z1, hx - 0.01f, hz, angDeg)
            // 4 top + 4 bottom vent louvers
            for (vy in floatArrayOf(1.68f, 1.63f, 1.58f, 1.53f, 0.42f, 0.37f, 0.32f, 0.27f)) {
                pm.boxRotY(LOCKER_DARK, -0.18f, vy, z1, 0.18f, vy + 0.022f, z1 + 0.012f, hx - 0.01f, hz, angDeg)
            }
            // Recessed handle cup on left side
            pm.boxRotY(STEEL_DARK, x0 + 0.035f, 0.90f, z1, x0 + 0.105f, 1.04f, z1 + 0.018f, hx - 0.01f, hz, angDeg)
            pm.boxRotY(STEEL_LIGHT, x0 + 0.055f, 0.94f, z1 + 0.012f, x0 + 0.085f, 1.00f, z1 + 0.028f, hx - 0.01f, hz, angDeg)
        }
        addDoor(closed, 0f)
        addDoor(open, 96f)

        // Hanging cloth/jacket on upper interior hook (State 1 only; completely clear in State 2!)
        s1Parts.box(CLOTH_HANG, 0.08f, 0.94f, -hz + w + 0.02f, 0.23f, 1.35f, -hz + w + 0.09f)
        val items = listOf(
            AttachedItemRef(ItemType.FLASHLIGHT, -0.04f, 1.505f, -0.02f, rotYDeg = 18f, scale = 0.85f),
            AttachedItemRef(ItemType.CROWBAR, -0.16f, legH + 0.035f, -0.04f, rotXDeg = -84f, rotZDeg = 8f, scale = 0.90f),
            AttachedItemRef(ItemType.ALMOND_WATER, 0.08f, legH + 0.035f, 0.02f, scale = 0.95f)
        )
        return CpuContainerDef(
            PropType.METAL_LOCKER, hx * 2f, h, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Parts = s1Parts.build(), state1Items = items,
            shadowRadiusX = hx * 1.24f, shadowRadiusZ = hz * 1.30f
        )
    }

    // 9. CORPSE_BACKPACK — Khaki/olive canvas field pack, shoulder straps, fold-down front flap
    fun buildCorpseBackpack(): CpuContainerDef {
        val hx = 0.24f; val hz = 0.16f; val h = 0.48f
        val base = PartMap(); val closed = PartMap(); val open = PartMap()
        // Hollow main canvas body + rear pad + twin shoulder straps + top grab loop
        base.hollowBox(PACK_KHAKI, PACK_DARK, hx, 0f, h - 0.05f, hz, 0.028f, 0.03f)
        base.box(PACK_KHAKI, -hx + 0.03f, h - 0.05f, -hz, hx - 0.03f, h, hz - 0.05f)
        base.box(PACK_STRAP, -0.08f, h, -0.04f, 0.08f, h + 0.045f, -0.01f)
        for (sx in floatArrayOf(-1f, 1f)) {
            val stX = sx * 0.12f
            base.box(PACK_STRAP, stX - 0.028f, 0.08f, -hz - 0.045f, stX + 0.028f, h - 0.06f, -hz - 0.008f)
            // Side cargo pouches
            val px = if (sx < 0) -hx - 0.055f else hx
            base.box(PACK_KHAKI, px, 0.05f, -0.09f, px + 0.055f, 0.24f, 0.09f)
            base.box(PACK_DARK, px, 0.19f, -0.092f, px + 0.058f, 0.25f, 0.092f)
        }
        // Lower front zippered utility pocket + twin dark buckles
        base.box(PACK_KHAKI, -0.17f, 0.03f, hz, 0.17f, 0.21f, hz + 0.075f)
        base.box(ZIPPER_METAL, -0.15f, 0.18f, hz + 0.074f, 0.15f, 0.192f, hz + 0.082f)
        for (bx in floatArrayOf(-0.10f, 0.10f)) {
            base.box(IRON_DARK, bx - 0.018f, 0.08f, hz + 0.072f, bx + 0.018f, 0.14f, hz + 0.092f)
        }

        // Front zippered flap: closed upright vs dropped open forward (86 deg)
        fun addFlap(pm: PartMap, angDeg: Float) {
            pm.boxRotX(PACK_KHAKI, -0.19f, 0.22f, hz - 0.025f, 0.19f, h - 0.05f, hz + 0.016f, 0.22f, hz, angDeg)
            pm.boxRotX(ZIPPER_METAL, -0.19f, 0.22f, hz + 0.015f, 0.19f, 0.236f, hz + 0.022f, 0.22f, hz, angDeg)
            for (bx in floatArrayOf(-0.10f, 0.10f)) {
                pm.boxRotX(PACK_STRAP, bx - 0.016f, 0.22f, hz + 0.014f, bx + 0.016f, 0.36f, hz + 0.028f, 0.22f, hz, angDeg)
            }
        }
        addFlap(closed, 0f)
        addFlap(open, 78f)

        val items = listOf(
            AttachedItemRef(ItemType.ALMOND_WATER, -0.10f, 0.14f, -0.02f, scale = 0.85f),
            AttachedItemRef(ItemType.BANDAGE, 0.03f, 0.16f, 0.03f, rotXDeg = -10f, scale = 0.78f),
            AttachedItemRef(ItemType.FLARE, -0.02f, 0.24f, -0.05f, rotZDeg = 8f, scale = 0.72f),
            AttachedItemRef(ItemType.FLASHLIGHT, 0.10f, 0.18f, 0.02f, rotXDeg = 72f, scale = 0.68f),
            AttachedItemRef(ItemType.BATTERY_CELL, 0.16f, 0.15f, 0.04f, scale = 0.65f),
            AttachedItemRef(ItemType.NOTE_ITEM, -0.08f, 0.26f, 0.14f, rotXDeg = 55f, scale = 0.72f)
        )
        return CpuContainerDef(
            PropType.CORPSE_BACKPACK, hx * 2f, h + 0.04f, hz * 2f,
            base.build(), closed.build(), open.build(),
            state1Items = items,
            shadowRadiusX = hx * 1.38f, shadowRadiusZ = hz * 1.55f
        )
    }
}
