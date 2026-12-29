package com.backrooms.vhs.game

data class CraftingRecipe(
    val id: String,
    val output: ItemType,
    val outputAmount: Int = 1,
    val cost: Map<ResourceType, Int>
)

object CraftingRecipes {
    val allRecipes: List<CraftingRecipe> = listOf(
        // Refuge building structures (aligned with 100% dismantle refund)
        CraftingRecipe("wall_panel", ItemType.WALL_PANEL, 1, ItemType.WALL_PANEL.buildCost),
        CraftingRecipe("door_wall", ItemType.DOOR_WALL, 1, ItemType.DOOR_WALL.buildCost),
        CraftingRecipe("barricade", ItemType.BARRICADE, 1, ItemType.BARRICADE.buildCost),
        CraftingRecipe("storage_crate", ItemType.STORAGE_CRATE, 1, ItemType.STORAGE_CRATE.buildCost),
        CraftingRecipe("cot_bed", ItemType.COT_BED, 1, ItemType.COT_BED.buildCost),
        CraftingRecipe("stable_lamp", ItemType.STABLE_LAMP, 1, ItemType.STABLE_LAMP.buildCost),
        CraftingRecipe("crt_desk", ItemType.CRT_DESK, 1, ItemType.CRT_DESK.buildCost),
        CraftingRecipe("crafting_bench", ItemType.CRAFTING_BENCH, 1, ItemType.CRAFTING_BENCH.buildCost),
        CraftingRecipe("map_beacon", ItemType.MAP_BEACON, 2, ItemType.MAP_BEACON.buildCost),

        // Tactical & survival items
        CraftingRecipe("flare", ItemType.FLARE, 2, mapOf(ResourceType.SUM to 1, ResourceType.ELC to 1)),
        CraftingRecipe("chalk", ItemType.CHALK, 3, mapOf(ResourceType.MAT to 1)),
        CraftingRecipe("battery", ItemType.BATTERY, 1, mapOf(ResourceType.ELC to 2)),
        CraftingRecipe("almond_water", ItemType.ALMOND_WATER, 1, mapOf(ResourceType.SUM to 2)),
        CraftingRecipe("bandage", ItemType.BANDAGE, 1, mapOf(ResourceType.SUM to 1, ResourceType.MAT to 1)),
        CraftingRecipe("crowbar", ItemType.CROWBAR, 1, mapOf(ResourceType.MAT to 4, ResourceType.ELC to 1)),
        CraftingRecipe("radio", ItemType.RADIO, 1, mapOf(ResourceType.ELC to 2, ResourceType.MAT to 1))
    )
}
