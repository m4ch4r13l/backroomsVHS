package com.backrooms.vhs.render

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.render.ContainerMeshPrimitives.AttachedItemRef
import com.backrooms.vhs.render.ContainerMeshPrimitives.BATTERY_HEAVY
import com.backrooms.vhs.render.ContainerMeshPrimitives.BATTERY_TOP
import com.backrooms.vhs.render.ContainerMeshPrimitives.BLUE_CRATE
import com.backrooms.vhs.render.ContainerMeshPrimitives.CAN_GOLD
import com.backrooms.vhs.render.ContainerMeshPrimitives.CAN_RED
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.CARDBOARD_LIGHT
import com.backrooms.vhs.render.ContainerMeshPrimitives.CpuContainerDef
import com.backrooms.vhs.render.ContainerMeshPrimitives.IRON_CORNER
import com.backrooms.vhs.render.ContainerMeshPrimitives.IRON_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.JUG_BLUE
import com.backrooms.vhs.render.ContainerMeshPrimitives.JUG_CAP
import com.backrooms.vhs.render.ContainerMeshPrimitives.JUG_CLEAR
import com.backrooms.vhs.render.ContainerMeshPrimitives.LABEL_WHITE
import com.backrooms.vhs.render.ContainerMeshPrimitives.OLIVE_CACHE
import com.backrooms.vhs.render.ContainerMeshPrimitives.PartMap
import com.backrooms.vhs.render.ContainerMeshPrimitives.RACK_BEAM
import com.backrooms.vhs.render.ContainerMeshPrimitives.RACK_POST
import com.backrooms.vhs.render.ContainerMeshPrimitives.RUST
import com.backrooms.vhs.render.ContainerMeshPrimitives.STEEL_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.STEEL_MID
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_BASE
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_DARK
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_MED
import com.backrooms.vhs.render.ContainerMeshPrimitives.WOOD_PALLET
import com.backrooms.vhs.render.ContainerMeshPrimitives.WRAP_PLASTIC
import com.backrooms.vhs.world.PropType

/**
 * Group B open-surface loot containers (4):
 *  - State 0 (FULL): full cargo load
 *  - State 1 (PARTIAL): few remaining boxes/items/debris
 *  - State 2 (EMPTY): bare clean frame/pallet
 */
object ContainerShelfBuilders {

    // 10. METAL_SHELF — 4 grey steel shelves, perforated angle posts, subtle rust
    fun buildMetalShelf(): CpuContainerDef {
        val hx = 0.72f; val hz = 0.27f; val h = 1.90f; val p = 0.052f
        val base = PartMap(); val s0 = PartMap(); val s1 = PartMap()

        // 4 perforated corner angle posts
        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val x0 = if (sx < 0) -hx else hx - p
                val z0 = if (sz < 0) -hz else hz - p
                base.box(STEEL_MID, x0, 0f, z0, x0 + p, h, z0 + p, ContainerTexId.PERFORATED_POST)
                // Small corner foot pad
                base.box(IRON_DARK, x0 - 0.008f, 0f, z0 - 0.008f, x0 + p + 0.008f, 0.025f, z0 + p + 0.008f)
            }
        }
        // 4 steel decks w/ slight rust spots
        val deckYs = floatArrayOf(0.16f, 0.72f, 1.28f, 1.84f)
        for (sy in deckYs) {
            base.box(STEEL_MID, -hx, sy, -hz, hx, sy + 0.036f, hz)
            base.box(RUST, -hx + 0.14f, sy + 0.035f, -0.06f, -hx + 0.34f, sy + 0.040f, 0.10f)
        }

        // State 0 (FULL): cardboard boxes, wooden mini crates, blue bins, cans, bottles
        s0.box(CARDBOARD, -0.56f, 1.316f, -0.18f, -0.14f, 1.62f, 0.18f)
        s0.box(WOOD_BASE, 0.18f, 1.316f, -0.18f, 0.58f, 1.60f, 0.18f)
        s0.box(BLUE_CRATE, -0.06f, 1.316f, -0.14f, 0.14f, 1.46f, 0.14f)

        s0.box(WOOD_MED, -0.58f, 0.756f, -0.18f, -0.16f, 1.06f, 0.18f)
        s0.box(CARDBOARD_LIGHT, 0.10f, 0.756f, -0.18f, 0.48f, 1.04f, 0.18f)
        s0.box(BLUE_CRATE, -0.14f, 0.756f, -0.12f, 0.06f, 0.89f, 0.14f)

        s0.box(BLUE_CRATE, 0.24f, 0.196f, -0.16f, 0.58f, 0.44f, 0.16f)
        s0.box(CARDBOARD, -0.54f, 0.196f, -0.18f, -0.16f, 0.48f, 0.18f)
        s0.cylinder(CAN_RED, -0.02f, 0.756f, 0.06f, 0.045f, 0.045f, 0.13f, 8)
        s0.cylinder(CAN_GOLD, 0.52f, 0.756f, 0.08f, 0.045f, 0.045f, 0.12f, 8)

        val s0Items = listOf(
            AttachedItemRef(ItemType.ALMOND_WATER, -0.04f, 1.316f, 0.10f, scale = 0.86f),
            AttachedItemRef(ItemType.ALMOND_WATER, 0.56f, 0.756f, -0.08f, scale = 0.86f),
            AttachedItemRef(ItemType.SCRAP_METAL, -0.04f, 0.196f, 0.02f, rotYDeg = 18f, scale = 0.90f),
            AttachedItemRef(ItemType.WIRE_PART, 0.06f, 0.196f, -0.06f, scale = 0.82f)
        )

        // State 1 (PARTIAL): 1 open cardboard box + old_cell + empty can
        s1.hollowBox(CARDBOARD, CARDBOARD_DARK, 0.18f, 1.316f, 1.54f, 0.16f, 0.014f, 0.016f)
        s1.boxRotX(CARDBOARD_LIGHT, 0.10f - 0.28f, 1.54f, 0.16f, 0.10f + 0.08f, 1.552f, 0.28f, 1.54f, 0.16f, 35f)
        val s1Items = listOf(
            AttachedItemRef(ItemType.OLD_CELL, -0.34f, 0.756f, 0.02f, rotZDeg = 85f, scale = 0.86f),
            AttachedItemRef(ItemType.EMPTY_CAN, 0.24f, 0.756f, 0.04f, rotXDeg = 82f, rotYDeg = 28f, scale = 0.85f)
        )

        return CpuContainerDef(
            PropType.METAL_SHELF, hx * 2f, h, hz * 2f,
            base.build(), emptyList(), emptyList(),
            state0Parts = s0.build(), state0Items = s0Items,
            state1Parts = s1.build(), state1Items = s1Items,
            shadowRadiusX = hx * 1.12f, shadowRadiusZ = hz * 1.24f,
            isOpenSurface = true
        )
    }

    // 11. SUPPLY_SHELF — Dark steel frame w/ X-braces & 4 worn wooden decks
    fun buildSupplyShelf(): CpuContainerDef {
        val hx = 0.74f; val hz = 0.27f; val h = 1.92f; val p = 0.055f
        val base = PartMap(); val s0 = PartMap(); val s1 = PartMap()

        for (sx in floatArrayOf(-1f, 1f)) {
            for (sz in floatArrayOf(-1f, 1f)) {
                val x0 = if (sx < 0) -hx else hx - p
                val z0 = if (sz < 0) -hz else hz - p
                base.box(STEEL_DARK, x0, 0f, z0, x0 + p, h, z0 + p)
            }
            // Side diagonal X-bracing
            val bx = sx * (hx - 0.028f)
            base.beam(STEEL_DARK, bx, 0.16f, -hz + 0.04f, bx, 1.84f, hz - 0.04f, 0.024f, 0.024f)
            base.beam(STEEL_DARK, bx, 0.16f, hz - 0.04f, bx, 1.84f, -hz + 0.04f, 0.024f, 0.024f)
        }
        val deckYs = floatArrayOf(0.16f, 0.68f, 1.20f, 1.72f)
        for (sy in deckYs) {
            base.box(WOOD_MED, -hx + 0.01f, sy, -hz + 0.01f, hx - 0.01f, sy + 0.044f, hz - 0.01f)
            base.box(STEEL_DARK, -hx, sy - 0.01f, -hz, hx, sy + 0.02f, -hz + 0.028f)
            base.box(STEEL_DARK, -hx, sy - 0.01f, hz - 0.028f, hx, sy + 0.02f, hz)
        }

        // State 0 (FULL): trays of water, bandage boxes, small olive cache, flares, cans, batteries
        for (ty in floatArrayOf(1.244f, 0.724f)) {
            s0.hollowBox(CARDBOARD, CARDBOARD_DARK, 0.24f, ty, ty + 0.11f, 0.19f, 0.014f, 0.014f)
        }
        s0.box(OLIVE_CACHE, 0.18f, 1.244f, -0.14f, 0.56f, 1.44f, 0.12f)
        s0.box(OLIVE_CACHE, -0.52f, 0.724f, -0.14f, -0.14f, 0.92f, 0.12f)
        s0.box(LABEL_WHITE, -0.22f, 1.244f, -0.12f, 0.08f, 1.38f, 0.10f)
        s0.box(CARDBOARD, -0.58f, 0.204f, -0.16f, -0.20f, 0.44f, 0.16f)
        s0.cylinder(CAN_RED, -0.60f, 0.724f, 0.06f, 0.052f, 0.052f, 0.15f, 8)
        s0.cylinder(CAN_GOLD, 0.22f, 0.724f, 0.06f, 0.052f, 0.052f, 0.15f, 8)
        val s0Items = listOf(
            AttachedItemRef(ItemType.ALMOND_WATER, -0.44f, 1.244f, 0.02f, scale = 0.85f),
            AttachedItemRef(ItemType.ALMOND_WATER, -0.32f, 1.244f, -0.02f, scale = 0.85f),
            AttachedItemRef(ItemType.FLARE, 0.48f, 1.26f, 0.05f, rotYDeg = 90f, scale = 0.78f),
            AttachedItemRef(ItemType.ALMOND_WATER, 0.46f, 0.724f, 0.02f, scale = 0.85f),
            AttachedItemRef(ItemType.BATTERY_CELL, 0.36f, 0.204f, 0.04f, scale = 0.86f),
            AttachedItemRef(ItemType.BATTERY_CELL, 0.48f, 0.204f, 0.04f, scale = 0.86f),
            AttachedItemRef(ItemType.BANDAGE, 0.06f, 0.204f, 0.02f, scale = 0.90f)
        )

        // State 1 (PARTIAL): half-empty tray + loose battery & bandage
        s1.box(CARDBOARD, -0.58f, 0.724f, -0.15f, -0.22f, 0.82f, 0.15f)
        val s1Items = listOf(
            AttachedItemRef(ItemType.ALMOND_WATER, -0.48f, 0.824f, 0.02f, scale = 0.84f),
            AttachedItemRef(ItemType.ALMOND_WATER, -0.36f, 0.824f, -0.04f, scale = 0.84f),
            AttachedItemRef(ItemType.BATTERY_CELL, 0.24f, 0.724f, 0.02f, scale = 0.82f),
            AttachedItemRef(ItemType.BANDAGE, 0.42f, 0.724f, -0.02f, rotYDeg = 20f, scale = 0.82f),
            AttachedItemRef(ItemType.OLD_CELL, -0.18f, 0.204f, 0.02f, rotZDeg = 85f, scale = 0.80f)
        )

        return CpuContainerDef(
            PropType.SUPPLY_SHELF, hx * 2f, h, hz * 2f,
            base.build(), emptyList(), emptyList(),
            state0Parts = s0.build(), state0Items = s0Items,
            state1Parts = s1.build(), state1Items = s1Items,
            shadowRadiusX = hx * 1.12f, shadowRadiusZ = hz * 1.24f,
            isOpenSurface = true
        )
    }

    // 12. RACK — Heavy warehouse rack: grey perforated frames + RUST-ORANGE open beams (NO solid decks!)
    fun buildRack(): CpuContainerDef {
        val hx = 1.10f; val hz = 0.39f; val h = 2.20f; val p = 0.075f
        val base = PartMap(); val s0 = PartMap(); val s1 = PartMap()

        // Left & right perforated upright frames w/ Z-pattern diagonal struts
        for (sx in floatArrayOf(-1f, 1f)) {
            val x0 = if (sx < 0) -hx else hx - p
            base.box(RACK_POST, x0, 0f, -hz, x0 + p, h, -hz + p, ContainerTexId.PERFORATED_POST)
            base.box(RACK_POST, x0, 0f, hz - p, x0 + p, h, hz, ContainerTexId.PERFORATED_POST)
            base.box(IRON_CORNER, x0 - 0.02f, 0f, -hz - 0.02f, x0 + p + 0.02f, 0.03f, -hz + p + 0.02f)
            base.box(IRON_CORNER, x0 - 0.02f, 0f, hz - p - 0.02f, x0 + p + 0.02f, 0.03f, hz + 0.02f)
            val cx = x0 + p * 0.5f
            base.beam(RACK_POST, cx, 0.16f, -hz + p, cx, 0.86f, hz - p, 0.032f, 0.032f)
            base.beam(RACK_POST, cx, 0.86f, hz - p, cx, 1.56f, -hz + p, 0.032f, 0.032f)
            base.beam(RACK_POST, cx, 1.56f, -hz + p, cx, 2.08f, hz - p, 0.032f, 0.032f)
        }
        // Horizontal rust-orange heavy load beams (open frames — NO solid deck sheets!)
        val beamYs = floatArrayOf(0.14f, 0.84f, 1.54f, 2.12f)
        for (by in beamYs) {
            base.box(RACK_BEAM, -hx + p, by, hz - 0.048f, hx - p, by + 0.072f, hz)
            base.box(RACK_BEAM, -hx + p, by, -hz, hx - p, by + 0.072f, -hz + 0.048f)
        }

        // State 0 (FULL): mini pallets, wooden crates, cardboard stacks, plastic-wrapped bundle, jugs, batteries
        // Level 1 (ground y=0.0)
        s0.box(WOOD_BASE, -0.92f, 0f, -0.30f, -0.36f, 0.56f, 0.30f)
        s0.box(BATTERY_HEAVY, -0.24f, 0f, -0.20f, -0.02f, 0.24f, 0.14f)
        s0.box(BATTERY_TOP, -0.22f, 0.24f, -0.18f, -0.04f, 0.28f, 0.12f)
        s0.cylinder(JUG_CLEAR, 0.14f, 0f, -0.02f, 0.11f, 0.11f, 0.30f, 8)
        s0.cylinder(JUG_CAP, 0.14f, 0.30f, -0.02f, 0.04f, 0.04f, 0.05f, 8)
        s0.box(CARDBOARD, 0.38f, 0f, -0.26f, 0.92f, 0.48f, 0.26f)
        // Level 2 (resting on beam y=0.91)
        s0.box(WOOD_PALLET, -0.94f, 0.91f, -0.34f, -0.08f, 0.98f, 0.34f)
        s0.box(CARDBOARD_LIGHT, -0.88f, 0.98f, -0.24f, -0.44f, 1.34f, 0.24f)
        s0.cylinder(JUG_BLUE, -0.24f, 0.98f, 0.02f, 0.10f, 0.10f, 0.28f, 8)
        s0.box(WOOD_PALLET, 0.08f, 0.91f, -0.34f, 0.94f, 0.98f, 0.34f)
        s0.box(WRAP_PLASTIC, 0.18f, 0.98f, -0.28f, 0.86f, 1.40f, 0.28f)
        // Level 3 (resting on beam y=1.61)
        s0.box(WOOD_PALLET, -0.94f, 1.61f, -0.34f, 0.94f, 1.68f, 0.34f)
        s0.box(WOOD_MED, -0.86f, 1.68f, -0.26f, -0.26f, 2.08f, 0.26f)
        s0.box(CARDBOARD, 0.06f, 1.68f, -0.24f, 0.56f, 2.02f, 0.24f)
        s0.box(CARDBOARD_LIGHT, 0.58f, 1.68f, -0.22f, 0.88f, 1.94f, 0.22f)

        // State 1 (PARTIAL): open box, can, heavy battery, loose plank, torn cardboard scraps
        s1.box(CARDBOARD_DARK, -0.62f, 0f, -0.06f, -0.30f, 0.025f, 0.20f)
        s1.box(CARDBOARD, 0.22f, 0f, 0.04f, 0.44f, 0.025f, 0.22f)
        s1.hollowBox(CARDBOARD, CARDBOARD_DARK, 0.22f, 0.91f, 1.18f, 0.20f, 0.018f, 0.02f)
        s1.box(BATTERY_HEAVY, 0.54f, 0.91f, -0.10f, 0.74f, 1.13f, 0.12f)
        s1.box(BATTERY_TOP, 0.56f, 1.13f, -0.08f, 0.72f, 1.16f, 0.10f)
        val s1Items = listOf(
            AttachedItemRef(ItemType.EMPTY_CAN, 0.34f, 0.91f, 0.16f, rotXDeg = 82f, scale = 0.92f),
            AttachedItemRef(ItemType.WOOD_PLANK, 0.22f, 1.61f, 0.02f, rotYDeg = -18f, scale = 0.92f)
        )

        return CpuContainerDef(
            PropType.RACK, hx * 2f, h, hz * 2f,
            base.build(), emptyList(), emptyList(),
            state0Parts = s0.build(),
            state1Parts = s1.build(), state1Items = s1Items,
            shadowRadiusX = hx * 1.10f, shadowRadiusZ = hz * 1.32f,
            isOpenSurface = true
        )
    }

    // 13. PALLET — Slatted wooden shipping pallet (Level 1)
    fun buildPallet(): CpuContainerDef {
        val hx = 0.74f; val hz = 0.60f; val deckY = 0.16f
        val base = PartMap(); val s0 = PartMap(); val s1 = PartMap()

        // 3 bottom runner skids + 9 spacer blocks
        for (sz in floatArrayOf(-hz + 0.06f, 0f, hz - 0.06f)) {
            base.box(WOOD_DARK, -hx, 0f, sz - 0.055f, hx, 0.032f, sz + 0.055f)
            for (sx in floatArrayOf(-hx + 0.07f, 0f, hx - 0.07f)) {
                base.box(WOOD_MED, sx - 0.06f, 0.032f, sz - 0.055f, sx + 0.06f, 0.125f, sz + 0.055f)
            }
        }
        // 6 spaced top deck planks
        val plankCount = 6
        val step = (hz * 2f - 0.14f) / (plankCount - 1)
        for (i in 0 until plankCount) {
            val pz = -hz + 0.07f + i * step
            base.box(if (i % 2 == 0) WOOD_PALLET else WOOD_BASE, -hx, 0.125f, pz - 0.06f, hx, deckY, pz + 0.06f)
        }

        // State 0 (FULL): wooden crates, cardboard boxes, water jugs, heavy battery, bundled scrap pipes
        s0.box(WOOD_BASE, -0.64f, deckY, -0.46f, -0.06f, deckY + 0.50f, 0.14f)
        s0.box(WOOD_MED, -0.58f, deckY + 0.50f, -0.40f, -0.14f, deckY + 0.84f, 0.04f)
        s0.box(CARDBOARD, 0.06f, deckY, -0.42f, 0.62f, deckY + 0.42f, 0.06f)
        s0.box(CARDBOARD_LIGHT, 0.12f, deckY + 0.42f, -0.34f, 0.54f, deckY + 0.72f, 0.02f)
        s0.cylinder(JUG_CLEAR, 0.18f, deckY, 0.28f, 0.12f, 0.12f, 0.34f, 8)
        s0.cylinder(JUG_CAP, 0.18f, deckY + 0.34f, 0.28f, 0.045f, 0.045f, 0.05f, 8)
        s0.cylinder(JUG_BLUE, 0.46f, deckY, 0.24f, 0.12f, 0.12f, 0.34f, 8)
        s0.cylinder(JUG_CAP, 0.46f, deckY + 0.34f, 0.24f, 0.045f, 0.045f, 0.05f, 8)
        s0.box(BATTERY_HEAVY, -0.54f, deckY, 0.22f, -0.26f, deckY + 0.26f, 0.48f)
        s0.box(BATTERY_TOP, -0.52f, deckY + 0.26f, 0.24f, -0.28f, deckY + 0.30f, 0.46f)
        // Bundle of steel pipes / scrap metal front-center
        val s0Items = listOf(
            AttachedItemRef(ItemType.SCRAP_METAL, -0.06f, deckY, 0.34f, rotYDeg = 12f, scale = 1.15f),
            AttachedItemRef(ItemType.SCRAP_METAL, -0.02f, deckY + 0.05f, 0.36f, rotYDeg = -8f, scale = 1.05f)
        )

        // State 1 (PARTIAL): 1 open cardboard box, wire coil, crumpled rag
        s1.hollowBox(CARDBOARD, CARDBOARD_DARK, 0.22f, deckY, deckY + 0.26f, 0.20f, 0.016f, 0.018f)
        val s1Items = listOf(
            AttachedItemRef(ItemType.WIRE_PART, 0.34f, deckY, 0.18f, scale = 1.05f),
            AttachedItemRef(ItemType.RAG_CLEAN, -0.34f, deckY, 0.26f, rotYDeg = 26f, scale = 0.96f)
        )

        return CpuContainerDef(
            PropType.PALLET, hx * 2f, deckY + 0.84f, hz * 2f,
            base.build(), emptyList(), emptyList(),
            state0Parts = s0.build(), state0Items = s0Items,
            state1Parts = s1.build(), state1Items = s1Items,
            shadowRadiusX = hx * 1.12f, shadowRadiusZ = hz * 1.12f,
            isOpenSurface = true
        )
    }
}
