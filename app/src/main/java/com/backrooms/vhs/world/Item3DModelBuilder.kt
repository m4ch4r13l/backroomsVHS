package com.backrooms.vhs.world

import com.backrooms.vhs.game.ItemType
import java.util.EnumMap

/**
 * Unified procedural 3D item geometry library covering all 29 concrete [ItemType] entries.
 *
 * Every dropped ground model rests flat and realistically on y = 0 with strictly matte /
 * non-emissive materials (zero artificial glow strips, zero arcade floating).
 */
internal object Item3DModelBuilder {

    /**
     * Appends the realistic grounded 3D mesh for [item] centered at ([cx], 0f, [cz])
     * into [bufs] using [MeshBuilder.addBox].
     */
    fun buildDroppedItemMesh(
        bufs: EnumMap<MaterialId, MeshBuilder.VertexBuffer>,
        item: ItemType,
        cx: Float,
        cz: Float
    ) {
        fun buf(m: MaterialId) = bufs.getOrPut(m) { MeshBuilder.VertexBuffer(256) }
        fun box(
            m: MaterialId,
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            uvScale: Float = 1.2f,
            ao: Float = 0.94f
        ) {
            MeshBuilder.addBox(buf(m), cx + x0, y0, cz + z0, cx + x1, y1, cz + z1, uvScale, ao)
        }

        when (item) {
            // --- A. Base resources (8) ---
            ItemType.WOOD_PLANK -> {
                // Two realistic weathered wooden planks stacked slightly offset on the floor
                box(MaterialId.BARRICADE_WOOD, -0.24f, 0f, -0.07f, 0.24f, 0.036f, 0.05f, 1.4f, 0.92f)
                box(MaterialId.WOOD_TRIM, -0.21f, 0.036f, -0.03f, 0.26f, 0.070f, 0.09f, 1.4f, 0.95f)
                // Small dark nail heads / cross cleat
                box(MaterialId.METAL, -0.18f, 0.070f, 0.01f, -0.15f, 0.078f, 0.04f, 1.0f, 0.88f)
                box(MaterialId.METAL, 0.16f, 0.070f, 0.01f, 0.19f, 0.078f, 0.04f, 1.0f, 0.88f)
            }

            ItemType.SCRAP_METAL -> {
                // Overlapping salvaged metal plates + rusted angle bar
                box(MaterialId.METAL, -0.16f, 0f, -0.12f, 0.14f, 0.024f, 0.10f, 1.4f, 0.94f)
                box(MaterialId.PIPE_RUST, -0.10f, 0.024f, -0.08f, 0.18f, 0.052f, 0.12f, 1.4f, 0.90f)
                box(MaterialId.METAL, -0.18f, 0.024f, 0.05f, 0.12f, 0.072f, 0.11f, 1.2f, 0.96f)
            }

            ItemType.DUCT_TAPE -> {
                // Thick matte gray duct-tape roll resting flat with hollow cardboard core
                box(MaterialId.METAL, -0.095f, 0f, -0.095f, 0.095f, 0.072f, -0.048f, 1.4f, 0.94f)
                box(MaterialId.METAL, -0.095f, 0f, 0.048f, 0.095f, 0.072f, 0.095f, 1.4f, 0.94f)
                box(MaterialId.METAL, -0.095f, 0f, -0.048f, -0.048f, 0.072f, 0.048f, 1.4f, 0.94f)
                box(MaterialId.METAL, 0.048f, 0f, -0.048f, 0.095f, 0.072f, 0.048f, 1.4f, 0.94f)
                // Inner brown cardboard core rim
                box(MaterialId.CARDBOARD, -0.048f, 0.004f, -0.048f, 0.048f, 0.070f, -0.032f, 1.2f, 0.88f)
                box(MaterialId.CARDBOARD, -0.048f, 0.004f, 0.032f, 0.048f, 0.070f, 0.048f, 1.2f, 0.88f)
                box(MaterialId.CARDBOARD, -0.048f, 0.004f, -0.032f, -0.032f, 0.070f, 0.032f, 1.2f, 0.88f)
                box(MaterialId.CARDBOARD, 0.032f, 0.004f, -0.032f, 0.048f, 0.070f, 0.032f, 1.2f, 0.88f)
                // Short loose tape tail on floor
                box(MaterialId.METAL, 0.095f, 0f, 0.03f, 0.165f, 0.012f, 0.088f, 1.2f, 0.92f)
            }

            ItemType.OLD_CELL -> {
                // Aged rectangular industrial electronic cell / capacitor block
                box(MaterialId.HAZMAT_DARK, -0.075f, 0f, -0.055f, 0.075f, 0.115f, 0.055f, 1.2f, 0.90f)
                box(MaterialId.PIPE_RUST, -0.078f, 0.085f, -0.058f, 0.078f, 0.118f, 0.058f, 1.2f, 0.92f)
                // Two top metal contact terminals
                box(MaterialId.METAL, -0.048f, 0.118f, -0.016f, -0.018f, 0.146f, 0.016f, 1.0f, 0.96f)
                box(MaterialId.METAL, 0.018f, 0.118f, -0.016f, 0.048f, 0.146f, 0.016f, 1.0f, 0.96f)
            }

            ItemType.WIRE_PART -> {
                // Coiled copper wire bundle with dark rubber insulation and metal plug
                box(MaterialId.PIPE_RUST, -0.11f, 0f, -0.09f, 0.11f, 0.042f, -0.045f, 1.6f, 0.92f)
                box(MaterialId.PIPE_RUST, -0.11f, 0f, 0.045f, 0.11f, 0.042f, 0.09f, 1.6f, 0.92f)
                box(MaterialId.HAZMAT_DARK, -0.11f, 0f, -0.045f, -0.065f, 0.048f, 0.045f, 1.4f, 0.90f)
                box(MaterialId.HAZMAT_DARK, 0.065f, 0f, -0.045f, 0.11f, 0.048f, 0.045f, 1.4f, 0.90f)
                // Loose insulated lead + metal connector jack
                box(MaterialId.HAZMAT_DARK, 0.11f, 0f, -0.015f, 0.19f, 0.024f, 0.015f, 1.2f, 0.90f)
                box(MaterialId.METAL, 0.19f, 0.004f, -0.012f, 0.23f, 0.022f, 0.012f, 1.0f, 0.96f)
            }

            ItemType.RAG_CLEAN -> {
                // Folded matte cotton cloth layers resting softly on the floor
                box(MaterialId.CLOTH_MATTE, -0.14f, 0f, -0.10f, 0.14f, 0.032f, 0.10f, 1.5f, 0.94f)
                box(MaterialId.CLOTH_MATTE, -0.11f, 0.032f, -0.08f, 0.12f, 0.060f, 0.09f, 1.5f, 0.96f)
                box(MaterialId.CLOTH_MATTE, -0.08f, 0.060f, -0.06f, 0.09f, 0.080f, 0.06f, 1.5f, 0.98f)
            }

            ItemType.CHEM_TUBE -> {
                // Matte teal-green chemical vial lying horizontally on the floor with metal collar & stopper
                box(MaterialId.CHEM_GREEN, -0.11f, 0f, -0.036f, 0.08f, 0.072f, 0.036f, 1.4f, 0.95f)
                box(MaterialId.METAL, 0.08f, 0.006f, -0.032f, 0.115f, 0.066f, 0.032f, 1.2f, 0.96f)
                box(MaterialId.HAZMAT_DARK, 0.115f, 0.010f, -0.026f, 0.148f, 0.062f, 0.026f, 1.0f, 0.90f)
                box(MaterialId.PAPER_MATTE, -0.055f, 0.004f, -0.038f, 0.025f, 0.068f, 0.038f, 1.0f, 0.94f)
            }

            ItemType.PAPER_SHEET -> {
                // Loose stacked off-white paper sheets lying flat on the floor
                box(MaterialId.PAPER_MATTE, -0.12f, 0f, -0.15f, 0.12f, 0.010f, 0.15f, 1.0f, 0.95f)
                box(MaterialId.PAPER_MATTE, -0.105f, 0.010f, -0.135f, 0.135f, 0.018f, 0.165f, 1.0f, 0.97f)
            }

            // --- B. Lighting equipment (1) ---
            ItemType.FLASHLIGHT -> {
                // Matte black flashlight resting horizontally — unlit glass face (zero extra glow)
                box(MaterialId.HAZMAT_DARK, -0.14f, 0f, -0.044f, 0.06f, 0.088f, 0.044f, 1.2f, 0.94f)
                box(MaterialId.METAL, 0.06f, 0f, -0.060f, 0.145f, 0.108f, 0.060f, 1.2f, 0.96f)
                box(MaterialId.CONCRETE_UPPER, 0.145f, 0.012f, -0.048f, 0.158f, 0.096f, 0.048f, 1.0f, 0.92f)
                // Side power switch nub
                box(MaterialId.TOOLBOX_RED, -0.02f, 0.088f, -0.014f, 0.02f, 0.102f, 0.014f, 1.0f, 0.92f)
            }

            // --- C. Buildable structures (9 — realistic compact grounded kits/miniatures) ---
            ItemType.WALL_MODULAR -> {
                // Compact modular wood wall panel resting flat with trim rails
                box(MaterialId.BARRICADE_WOOD, -0.22f, 0f, -0.14f, 0.22f, 0.055f, 0.14f, 1.2f, 0.94f)
                box(MaterialId.WOOD_TRIM, -0.23f, 0f, -0.15f, 0.23f, 0.066f, -0.11f, 1.2f, 0.90f)
                box(MaterialId.WOOD_TRIM, -0.23f, 0f, 0.11f, 0.23f, 0.066f, 0.15f, 1.2f, 0.90f)
            }

            ItemType.WALL_DOOR -> {
                // Compact wooden door panel & frame kit resting flat with metal handle
                box(MaterialId.WOOD_TRIM, -0.20f, 0f, -0.15f, 0.20f, 0.065f, 0.15f, 1.2f, 0.90f)
                box(MaterialId.BARRICADE_WOOD, -0.15f, 0.015f, -0.11f, 0.15f, 0.072f, 0.11f, 1.2f, 0.95f)
                box(MaterialId.METAL, 0.09f, 0.072f, -0.022f, 0.13f, 0.092f, 0.022f, 1.0f, 0.96f)
            }

            ItemType.BARRICADE_HIGH -> {
                // Bundled wooden barricade slats bound with metal strap
                box(MaterialId.BARRICADE_WOOD, -0.23f, 0f, -0.11f, 0.23f, 0.042f, -0.03f, 1.3f, 0.94f)
                box(MaterialId.BARRICADE_WOOD, -0.23f, 0f, 0.03f, 0.23f, 0.042f, 0.11f, 1.3f, 0.94f)
                box(MaterialId.WOOD_TRIM, -0.17f, 0.042f, -0.12f, -0.11f, 0.080f, 0.12f, 1.2f, 0.92f)
                box(MaterialId.WOOD_TRIM, 0.11f, 0.042f, -0.12f, 0.17f, 0.080f, 0.12f, 1.2f, 0.92f)
                box(MaterialId.METAL, -0.03f, 0.038f, -0.125f, 0.03f, 0.084f, 0.125f, 1.0f, 0.95f)
            }

            ItemType.BASE_CRATE -> {
                // Compact wooden storage crate with corner trim and metal clasp
                box(MaterialId.CRATE_WOOD, -0.16f, 0f, -0.14f, 0.16f, 0.22f, 0.14f, 1.2f, 0.94f)
                box(MaterialId.WOOD_TRIM, -0.17f, 0.17f, -0.15f, 0.17f, 0.23f, 0.15f, 1.2f, 0.90f)
                box(MaterialId.METAL, -0.04f, 0.13f, 0.14f, 0.04f, 0.20f, 0.16f, 1.0f, 0.96f)
            }

            ItemType.REFUGE_COT -> {
                // Folded metal camp cot frame with rolled mattress & pillow
                box(MaterialId.METAL, -0.22f, 0f, -0.12f, 0.22f, 0.045f, -0.09f, 1.2f, 0.92f)
                box(MaterialId.METAL, -0.22f, 0f, 0.09f, 0.22f, 0.045f, 0.12f, 1.2f, 0.92f)
                box(MaterialId.CARDBOARD, -0.20f, 0.045f, -0.11f, 0.20f, 0.115f, 0.11f, 1.2f, 0.94f)
                box(MaterialId.CLOTH_MATTE, -0.18f, 0.115f, -0.085f, -0.04f, 0.165f, 0.085f, 1.2f, 0.96f)
            }

            ItemType.STABLE_LAMP -> {
                // Unlit industrial work lamp resting compactly on floor (zero emissive glow)
                box(MaterialId.METAL, -0.11f, 0f, -0.11f, 0.11f, 0.038f, 0.11f, 1.2f, 0.92f)
                box(MaterialId.METAL, -0.025f, 0.038f, -0.025f, 0.025f, 0.22f, 0.025f, 1.0f, 0.94f)
                box(MaterialId.HAZMAT_DARK, -0.075f, 0.22f, -0.075f, 0.075f, 0.34f, 0.075f, 1.2f, 0.90f)
                box(MaterialId.PAPER_MATTE, -0.055f, 0.235f, -0.055f, 0.055f, 0.325f, 0.055f, 1.0f, 0.94f)
            }

            ItemType.CRT_DESK -> {
                // Compact retro CRT terminal box resting on the floor
                box(MaterialId.CARDBOARD, -0.16f, 0f, -0.15f, 0.16f, 0.25f, 0.15f, 1.2f, 0.92f)
                box(MaterialId.HAZMAT_DARK, -0.125f, 0.055f, 0.145f, 0.125f, 0.215f, 0.162f, 1.0f, 0.88f)
                box(MaterialId.METAL, 0.07f, 0.018f, 0.148f, 0.125f, 0.042f, 0.162f, 1.0f, 0.95f)
            }

            ItemType.CRAFTING_TABLE -> {
                // Compact mini wooden workbench kit with red toolbox resting on top
                box(MaterialId.WOOD_TRIM, -0.18f, 0f, -0.12f, -0.13f, 0.16f, -0.07f, 1.0f, 0.90f)
                box(MaterialId.WOOD_TRIM, 0.13f, 0f, -0.12f, 0.18f, 0.16f, -0.07f, 1.0f, 0.90f)
                box(MaterialId.WOOD_TRIM, -0.18f, 0f, 0.07f, -0.13f, 0.16f, 0.12f, 1.0f, 0.90f)
                box(MaterialId.WOOD_TRIM, 0.13f, 0f, 0.07f, 0.18f, 0.16f, 0.12f, 1.0f, 0.90f)
                box(MaterialId.CRATE_WOOD, -0.20f, 0.16f, -0.14f, 0.20f, 0.20f, 0.14f, 1.2f, 0.95f)
                box(MaterialId.TOOLBOX_RED, -0.11f, 0.20f, -0.06f, 0.07f, 0.27f, 0.06f, 1.0f, 0.95f)
            }

            ItemType.TAPE_BEACON -> {
                // Unlit portable tape beacon canister resting on floor (zero emissive glow)
                box(MaterialId.HAZMAT_DARK, -0.095f, 0f, -0.095f, 0.095f, 0.055f, 0.095f, 1.2f, 0.90f)
                box(MaterialId.METAL, -0.065f, 0.055f, -0.065f, 0.065f, 0.16f, 0.065f, 1.2f, 0.94f)
                box(MaterialId.HAZMAT_SUIT, -0.055f, 0.16f, -0.055f, 0.055f, 0.23f, 0.055f, 1.0f, 0.94f)
                box(MaterialId.HAZMAT_DARK, -0.062f, 0.23f, -0.062f, 0.062f, 0.255f, 0.062f, 1.0f, 0.90f)
            }

            // --- D. Tactical & Consumables (8) ---
            ItemType.FLARE -> {
                // Matte red signal flare stick lying horizontally (unlit, zero extra glow)
                box(MaterialId.TOOLBOX_RED, -0.14f, 0f, -0.032f, 0.10f, 0.064f, 0.032f, 1.4f, 0.95f)
                box(MaterialId.HAZMAT_DARK, 0.10f, 0.004f, -0.036f, 0.155f, 0.068f, 0.036f, 1.2f, 0.90f)
                box(MaterialId.PAPER_MATTE, -0.06f, 0.002f, -0.034f, 0.03f, 0.066f, 0.034f, 1.0f, 0.94f)
            }

            ItemType.EMPTY_CAN -> {
                // Dented tin can standing upright with faded matte label
                box(MaterialId.METAL, -0.058f, 0f, -0.058f, 0.058f, 0.165f, 0.058f, 1.4f, 0.95f)
                box(MaterialId.PIPE_RUST, -0.061f, 0.006f, -0.061f, 0.061f, 0.022f, 0.061f, 1.0f, 0.90f)
                box(MaterialId.PIPE_RUST, -0.061f, 0.148f, -0.061f, 0.061f, 0.168f, 0.061f, 1.0f, 0.90f)
                box(MaterialId.CARDBOARD, -0.061f, 0.045f, -0.061f, 0.061f, 0.115f, 0.061f, 1.2f, 0.92f)
            }

            ItemType.CHALK_TAPE -> {
                // Yellow masking tape ring + white chalk stick resting beside it
                box(MaterialId.HAZMAT_SUIT, -0.09f, 0f, -0.08f, 0.03f, 0.048f, -0.045f, 1.2f, 0.94f)
                box(MaterialId.HAZMAT_SUIT, -0.09f, 0f, 0.045f, 0.03f, 0.048f, 0.08f, 1.2f, 0.94f)
                box(MaterialId.HAZMAT_SUIT, -0.09f, 0f, -0.045f, -0.055f, 0.048f, 0.045f, 1.2f, 0.94f)
                box(MaterialId.HAZMAT_SUIT, -0.005f, 0f, -0.045f, 0.03f, 0.048f, 0.045f, 1.2f, 0.94f)
                box(MaterialId.CARDBOARD, -0.055f, 0.004f, -0.045f, -0.005f, 0.046f, -0.032f, 1.0f, 0.88f)
                // White chalk stick beside the roll
                box(MaterialId.PAPER_MATTE, 0.055f, 0f, -0.075f, 0.105f, 0.038f, 0.085f, 1.2f, 0.98f)
            }

            ItemType.NOTE_ITEM -> {
                // Written paper note lying flat on floor with masking tape strip & dark ink lines
                box(MaterialId.PAPER_MATTE, -0.115f, 0f, -0.145f, 0.115f, 0.012f, 0.145f, 1.0f, 0.96f)
                box(MaterialId.CARDBOARD, -0.055f, 0.012f, -0.155f, 0.055f, 0.018f, -0.122f, 1.0f, 0.94f)
                box(MaterialId.HAZMAT_DARK, -0.08f, 0.012f, -0.065f, 0.08f, 0.016f, -0.050f, 1.0f, 0.90f)
                box(MaterialId.HAZMAT_DARK, -0.08f, 0.012f, -0.010f, 0.06f, 0.016f, 0.005f, 1.0f, 0.90f)
                box(MaterialId.HAZMAT_DARK, -0.08f, 0.012f, 0.045f, 0.07f, 0.016f, 0.060f, 1.0f, 0.90f)
            }

            ItemType.ALMOND_WATER -> {
                // Metallic almond water bottle standing upright with matte cream label & dark cap
                box(MaterialId.METAL, -0.055f, 0f, -0.055f, 0.055f, 0.21f, 0.055f, 1.2f, 0.95f)
                box(MaterialId.CLOTH_MATTE, -0.058f, 0.065f, -0.058f, 0.058f, 0.155f, 0.058f, 1.0f, 0.96f)
                box(MaterialId.HAZMAT_DARK, -0.032f, 0.21f, -0.032f, 0.032f, 0.255f, 0.032f, 1.0f, 0.90f)
            }

            ItemType.BATTERY_CELL -> {
                // Cylindrical/boxy dark-and-copper battery cell standing on floor (non-emissive)
                box(MaterialId.HAZMAT_DARK, -0.048f, 0f, -0.048f, 0.048f, 0.125f, 0.048f, 1.2f, 0.92f)
                box(MaterialId.CARDBOARD, -0.050f, 0.085f, -0.050f, 0.050f, 0.128f, 0.050f, 1.0f, 0.95f)
                box(MaterialId.METAL, -0.020f, 0.128f, -0.020f, 0.020f, 0.146f, 0.020f, 1.0f, 0.96f)
            }

            ItemType.BANDAGE -> {
                // Rolled medical bandage wrap with red cross emblem on top
                box(MaterialId.CLOTH_MATTE, -0.095f, 0f, -0.065f, 0.095f, 0.085f, 0.065f, 1.4f, 0.96f)
                box(MaterialId.TOOLBOX_RED, -0.036f, 0.085f, -0.012f, 0.036f, 0.092f, 0.012f, 1.0f, 0.95f)
                box(MaterialId.TOOLBOX_RED, -0.012f, 0.085f, -0.036f, 0.012f, 0.092f, 0.036f, 1.0f, 0.95f)
            }

            ItemType.WALKIE_RADIO -> {
                // Matte black handheld walkie-talkie lying flat on floor with long antenna
                box(MaterialId.HAZMAT_DARK, -0.065f, 0f, -0.105f, 0.065f, 0.052f, 0.105f, 1.2f, 0.92f)
                box(MaterialId.METAL, -0.045f, 0.052f, 0.015f, 0.045f, 0.058f, 0.085f, 1.0f, 0.95f)
                box(MaterialId.CLOTH_MATTE, -0.042f, 0.052f, -0.075f, 0.042f, 0.058f, -0.018f, 1.0f, 0.92f)
                // Antenna protruding along -Z
                box(MaterialId.HAZMAT_DARK, -0.048f, 0.016f, -0.275f, -0.026f, 0.038f, -0.105f, 1.0f, 0.90f)
                // Channel knob
                box(MaterialId.METAL, 0.024f, 0.012f, -0.132f, 0.050f, 0.040f, -0.105f, 1.0f, 0.94f)
            }

            // --- E. Unique tools & collectibles (3) ---
            ItemType.EXTINGUISHER -> {
                // Red fire extinguisher cylinder standing upright with valve & black horn nozzle
                box(MaterialId.TOOLBOX_RED, -0.085f, 0f, -0.085f, 0.085f, 0.39f, 0.085f, 1.2f, 0.95f)
                box(MaterialId.METAL, -0.038f, 0.39f, -0.038f, 0.038f, 0.47f, 0.038f, 1.0f, 0.95f)
                box(MaterialId.HAZMAT_DARK, -0.022f, 0.44f, 0.038f, 0.022f, 0.485f, 0.13f, 1.0f, 0.90f)
                box(MaterialId.HAZMAT_DARK, 0.075f, 0.18f, -0.025f, 0.115f, 0.41f, 0.025f, 1.0f, 0.90f)
                box(MaterialId.PAPER_MATTE, -0.088f, 0.14f, -0.055f, -0.084f, 0.27f, 0.055f, 1.0f, 0.94f)
            }

            ItemType.CROWBAR -> {
                // Red steel pry bar with hooked metal claw lying flat on floor
                box(MaterialId.TOOLBOX_RED, -0.26f, 0f, -0.022f, 0.22f, 0.036f, 0.022f, 1.2f, 0.94f)
                // Curved claw head
                box(MaterialId.METAL, 0.22f, 0f, -0.024f, 0.30f, 0.038f, 0.095f, 1.0f, 0.96f)
                // Flat chisel tail
                box(MaterialId.METAL, -0.32f, 0f, -0.026f, -0.26f, 0.028f, 0.042f, 1.0f, 0.96f)
            }

            ItemType.VHS_TAPE -> {
                // Matte black VHS cassette lying flat with white paper label & metallic reels
                box(MaterialId.HAZMAT_DARK, -0.115f, 0f, -0.068f, 0.115f, 0.034f, 0.068f, 1.2f, 0.92f)
                box(MaterialId.PAPER_MATTE, -0.085f, 0.034f, -0.045f, 0.085f, 0.038f, 0.045f, 1.0f, 0.96f)
                box(MaterialId.METAL, -0.062f, 0.038f, -0.018f, -0.026f, 0.041f, 0.018f, 1.0f, 0.94f)
                box(MaterialId.METAL, 0.026f, 0.038f, -0.018f, 0.062f, 0.041f, 0.018f, 1.0f, 0.94f)
            }
        }
    }

    /**
     * Builds distinct held-item geometry for base resource items (replacing generic small boxes
     * so held resources match their realistic grounded 3D silhouettes).
     */
    fun buildHeldResourceMesh(
        bufs: EnumMap<MaterialId, MeshBuilder.VertexBuffer>,
        item: ItemType
    ): Boolean {
        return when (item) {
            ItemType.WOOD_PLANK,
            ItemType.SCRAP_METAL,
            ItemType.DUCT_TAPE,
            ItemType.OLD_CELL,
            ItemType.WIRE_PART,
            ItemType.RAG_CLEAN,
            ItemType.CHEM_TUBE -> {
                buildDroppedItemMesh(bufs, item, 0f, 0f)
                true
            }
            else -> false
        }
    }
}
