package com.backrooms.vhs.game

enum class CraftingCategory(
    val id: String,
    val label: String,
    val requiresBench: Boolean
) {
    BASIC("basic", "Básico", requiresBench = false),
    STRUCTURES("structures", "Estructuras", requiresBench = true),
    REFUGE("refuge", "Refugio", requiresBench = true),
    EQUIPMENT("equipment", "Equipo", requiresBench = true)
}

data class CraftingRecipe(
    val id: String,
    val title: String,
    val description: String,
    val category: CraftingCategory,
    val output: ItemType,
    val outputAmount: Int = 1,
    val cost: Map<ItemType, Int>,
    val isFlashlightRecharge: Boolean = false
) {
    val requiresBench: Boolean get() = category.requiresBench
}

/**
 * Exact 16 crafting recipes grouped in 4 categories (each always has >= 1 recipe).
 * Excluded from crafting: flashlight, almond_water, empty_can, extinguisher, vhs_tape.
 */
object CraftingRecipes {
    val allRecipes: List<CraftingRecipe> = listOf(
        // === Categoría: Básico (Bolsillo — NO requiere Mesa de Crafteo) ===
        CraftingRecipe(
            id = "recharge_flashlight",
            title = "Cambiar batería",
            description = "Recarga +70% la batería de tu Lámpara de mano (tope 100%, conserva la lámpara).",
            category = CraftingCategory.BASIC,
            output = ItemType.FLASHLIGHT,
            outputAmount = 1,
            cost = mapOf(ItemType.FLASHLIGHT to 1, ItemType.BATTERY_CELL to 1),
            isFlashlightRecharge = true
        ),
        CraftingRecipe(
            id = "bandage",
            title = "Vendaje",
            description = ItemType.BANDAGE.description,
            category = CraftingCategory.BASIC,
            output = ItemType.BANDAGE,
            outputAmount = 1,
            cost = mapOf(ItemType.RAG_CLEAN to 1, ItemType.DUCT_TAPE to 1)
        ),
        CraftingRecipe(
            id = "chalk_tape",
            title = "Tiza / Cinta",
            description = ItemType.CHALK_TAPE.description,
            category = CraftingCategory.BASIC,
            output = ItemType.CHALK_TAPE,
            outputAmount = 3,
            cost = mapOf(ItemType.DUCT_TAPE to 1)
        ),
        CraftingRecipe(
            id = "note_item",
            title = "Nota",
            description = ItemType.NOTE_ITEM.description,
            category = CraftingCategory.BASIC,
            output = ItemType.NOTE_ITEM,
            outputAmount = 1,
            cost = mapOf(ItemType.PAPER_SHEET to 1, ItemType.CHALK_TAPE to 1)
        ),
        CraftingRecipe(
            id = "flare",
            title = "Bengala",
            description = ItemType.FLARE.description,
            category = CraftingCategory.BASIC,
            output = ItemType.FLARE,
            outputAmount = 2,
            cost = mapOf(ItemType.CHEM_TUBE to 1, ItemType.SCRAP_METAL to 1)
        ),
        CraftingRecipe(
            id = "crafting_table",
            title = "Mesa de Crafteo",
            description = ItemType.CRAFTING_TABLE.description,
            category = CraftingCategory.BASIC,
            output = ItemType.CRAFTING_TABLE,
            outputAmount = 1,
            cost = ItemType.CRAFTING_TABLE.buildCost
        ),

        // === Categoría: Estructuras (Requiere Mesa de Crafteo) ===
        CraftingRecipe(
            id = "wall_modular",
            title = "Pared Modular",
            description = ItemType.WALL_MODULAR.description,
            category = CraftingCategory.STRUCTURES,
            output = ItemType.WALL_MODULAR,
            outputAmount = 1,
            cost = ItemType.WALL_MODULAR.buildCost
        ),
        CraftingRecipe(
            id = "wall_door",
            title = "Pared c/ Puerta",
            description = ItemType.WALL_DOOR.description,
            category = CraftingCategory.STRUCTURES,
            output = ItemType.WALL_DOOR,
            outputAmount = 1,
            cost = ItemType.WALL_DOOR.buildCost
        ),
        CraftingRecipe(
            id = "barricade_high",
            title = "Barricada Alta",
            description = ItemType.BARRICADE_HIGH.description,
            category = CraftingCategory.STRUCTURES,
            output = ItemType.BARRICADE_HIGH,
            outputAmount = 1,
            cost = ItemType.BARRICADE_HIGH.buildCost
        ),
        CraftingRecipe(
            id = "base_crate",
            title = "Caja de Base",
            description = ItemType.BASE_CRATE.description,
            category = CraftingCategory.STRUCTURES,
            output = ItemType.BASE_CRATE,
            outputAmount = 1,
            cost = ItemType.BASE_CRATE.buildCost
        ),
        CraftingRecipe(
            id = "tape_beacon",
            title = "Baliza de Cinta",
            description = ItemType.TAPE_BEACON.description,
            category = CraftingCategory.STRUCTURES,
            output = ItemType.TAPE_BEACON,
            outputAmount = 2,
            cost = ItemType.TAPE_BEACON.buildCost
        ),

        // === Categoría: Refugio (Requiere Mesa de Crafteo) ===
        CraftingRecipe(
            id = "refuge_cot",
            title = "Catre de Refugio",
            description = ItemType.REFUGE_COT.description,
            category = CraftingCategory.REFUGE,
            output = ItemType.REFUGE_COT,
            outputAmount = 1,
            cost = ItemType.REFUGE_COT.buildCost
        ),
        CraftingRecipe(
            id = "stable_lamp",
            title = "Lámpara Estable",
            description = ItemType.STABLE_LAMP.description,
            category = CraftingCategory.REFUGE,
            output = ItemType.STABLE_LAMP,
            outputAmount = 1,
            cost = ItemType.STABLE_LAMP.buildCost
        ),
        CraftingRecipe(
            id = "crt_desk",
            title = "Escritorio CRT",
            description = ItemType.CRT_DESK.description,
            category = CraftingCategory.REFUGE,
            output = ItemType.CRT_DESK,
            outputAmount = 1,
            cost = ItemType.CRT_DESK.buildCost
        ),

        // === Categoría: Equipo (Requiere Mesa de Crafteo) ===
        CraftingRecipe(
            id = "battery_cell",
            title = "Pila / Celda",
            description = ItemType.BATTERY_CELL.description,
            category = CraftingCategory.EQUIPMENT,
            output = ItemType.BATTERY_CELL,
            outputAmount = 1,
            cost = mapOf(ItemType.OLD_CELL to 1, ItemType.DUCT_TAPE to 1)
        ),
        CraftingRecipe(
            id = "crowbar",
            title = "Palanca",
            description = ItemType.CROWBAR.description,
            category = CraftingCategory.EQUIPMENT,
            output = ItemType.CROWBAR,
            outputAmount = 1,
            cost = mapOf(ItemType.SCRAP_METAL to 3, ItemType.DUCT_TAPE to 1)
        ),
        CraftingRecipe(
            id = "walkie_radio",
            title = "Radio Walkie",
            description = ItemType.WALKIE_RADIO.description,
            category = CraftingCategory.EQUIPMENT,
            output = ItemType.WALKIE_RADIO,
            outputAmount = 1,
            cost = mapOf(ItemType.WIRE_PART to 2, ItemType.SCRAP_METAL to 1, ItemType.OLD_CELL to 1)
        )
    )

    fun byCategory(category: CraftingCategory): List<CraftingRecipe> =
        allRecipes.filter { it.category == category }

    fun findById(id: String): CraftingRecipe? =
        allRecipes.firstOrNull { it.id == id }
}
