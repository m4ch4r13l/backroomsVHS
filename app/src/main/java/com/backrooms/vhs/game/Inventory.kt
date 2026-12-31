package com.backrooms.vhs.game

import org.json.JSONArray
import org.json.JSONObject

enum class ItemCategory(val label: String) {
    RESOURCE("RECURSO"),
    EQUIPMENT("EQUIPO"),
    STRUCTURE("ESTRUCTURA"),
    TACTICAL("TÁCTICO"),
    CONSUMABLE("CONSUMIBLE"),
    UNIQUE("ÚNICO")
}

enum class CreativeCategory(val id: String, val label: String) {
    RESOURCES("resources", "Básico / Recursos"),
    STRUCTURES("structures", "Estructuras"),
    REFUGE("refuge", "Refugio"),
    TACTICAL("tactical", "Tácticos"),
    CONSUMABLES("consumables", "Consumibles"),
    EQUIPMENT_UNIQUE("equipment_unique", "Equipo / Únicos")
}

/**
 * Exact 27 concrete items catalog (zero abstract MAT/ELC/SUM resources).
 */
enum class ItemType(
    val id: String,
    val displayName: String,
    val description: String,
    val category: ItemCategory,
    val creativeCategory: CreativeCategory,
    val maxStack: Int,
    val isPlaceable: Boolean = false,
    val isHotbarUsable: Boolean = false,
    val shortLabel: String = "",
    val buildCost: Map<ItemType, Int> = emptyMap()
) {
    // A. Base resources (maxStack = 64)
    WOOD_PLANK(
        "wood_plank", "Tabla de madera",
        "Tarimas, barricadas viejas y muebles desmantelados.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "MADERA"
    ),
    SCRAP_METAL(
        "scrap_metal", "Chatarra metálica",
        "Racks, estacionamientos, casilleros y piezas de metal.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "METAL"
    ),
    DUCT_TAPE(
        "duct_tape", "Cinta aislante",
        "Cajas de mantenimiento, bodegas y refugios.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "CINTA"
    ),
    OLD_CELL(
        "old_cell", "Celda vieja",
        "Componente electrónico de escritorios CRT y tableros.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "CELDA"
    ),
    WIRE_PART(
        "wire_part", "Cables / Pieza electrónica",
        "Extraído de lámparas, monitores CRT y radios.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "CABLES"
    ),
    RAG_CLEAN(
        "rag_clean", "Trapo limpio",
        "Enfermerías, catres y cajas de suministros.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "TRAPO"
    ),
    CHEM_TUBE(
        "chem_tube", "Tubo químico",
        "Cajas industriales y cuartos de mantenimiento.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 64, shortLabel = "QUÍM."
    ),
    PAPER_SHEET(
        "paper_sheet", "Hoja de papel",
        "Hojas sueltas de escritorios, oficinas y carpetas. Material para redactar notas.",
        ItemCategory.RESOURCE, CreativeCategory.RESOURCES, 32, shortLabel = "PAPEL"
    ),

    // B. Lighting equipment (maxStack = 1, loot-only, carries own 0%-100% battery)
    FLASHLIGHT(
        "flashlight", "Lámpara de mano",
        "Iluminación portátil con batería propia (0%–100%). Recárgala con Pila / Celda.",
        ItemCategory.EQUIPMENT, CreativeCategory.EQUIPMENT_UNIQUE, 1,
        isHotbarUsable = true, shortLabel = "LÁMP."
    ),

    // C. Buildable structures (maxStack = 16) — 100% concrete ingredient refund on dismantle
    WALL_MODULAR(
        "wall_modular", "Pared Modular",
        "Cierra habitaciones con grosor real del nivel (sin tapar puertas de borde de chunk).",
        ItemCategory.STRUCTURE, CreativeCategory.STRUCTURES, 16,
        isPlaceable = true, shortLabel = "PARED",
        buildCost = mapOf(WOOD_PLANK to 2, SCRAP_METAL to 1)
    ),
    WALL_DOOR(
        "wall_door", "Pared c/ Puerta",
        "Marco con puerta abrible que bloquea línea de visión.",
        ItemCategory.STRUCTURE, CreativeCategory.STRUCTURES, 16,
        isPlaceable = true, shortLabel = "PUERTA",
        buildCost = mapOf(WOOD_PLANK to 2, SCRAP_METAL to 2)
    ),
    BARRICADE_HIGH(
        "barricade_high", "Barricada Alta",
        "Cobertura que frena entidades en pasillos y carriles.",
        ItemCategory.STRUCTURE, CreativeCategory.STRUCTURES, 16,
        isPlaceable = true, shortLabel = "BARRIC",
        buildCost = mapOf(WOOD_PLANK to 2, DUCT_TAPE to 1)
    ),
    BASE_CRATE(
        "base_crate", "Caja de Base",
        "Almacén con 15 slots independientes.",
        ItemCategory.STRUCTURE, CreativeCategory.STRUCTURES, 16,
        isPlaceable = true, shortLabel = "CAJA",
        buildCost = mapOf(WOOD_PLANK to 3, SCRAP_METAL to 1)
    ),
    REFUGE_COT(
        "refuge_cot", "Catre de Refugio",
        "Punto de respawn y calma en el refugio.",
        ItemCategory.STRUCTURE, CreativeCategory.REFUGE, 16,
        isPlaceable = true, shortLabel = "CATRE",
        buildCost = mapOf(WOOD_PLANK to 2, RAG_CLEAN to 2, DUCT_TAPE to 1)
    ),
    STABLE_LAMP(
        "stable_lamp", "Lámpara Estable",
        "Luz cálida fija que marca la sala como SAFE (inmune a FLICKER).",
        ItemCategory.STRUCTURE, CreativeCategory.REFUGE, 16,
        isPlaceable = true, shortLabel = "L.EST.",
        buildCost = mapOf(WIRE_PART to 2, OLD_CELL to 1, SCRAP_METAL to 1)
    ),
    CRT_DESK(
        "crt_desk", "Escritorio CRT",
        "Reproduce Cintas VHS, limpia niebla del auto-mapa y escanea escaleras.",
        ItemCategory.STRUCTURE, CreativeCategory.REFUGE, 16,
        isPlaceable = true, shortLabel = "CRT",
        buildCost = mapOf(WOOD_PLANK to 3, WIRE_PART to 2, OLD_CELL to 1)
    ),
    CRAFTING_TABLE(
        "crafting_table", "Mesa de Crafteo",
        "Estación fija para fabricar estructuras, refugio y equipo avanzado.",
        ItemCategory.STRUCTURE, CreativeCategory.REFUGE, 16,
        isPlaceable = true, shortLabel = "MESA",
        buildCost = mapOf(WOOD_PLANK to 3, SCRAP_METAL to 2, DUCT_TAPE to 1)
    ),
    TAPE_BEACON(
        "tape_beacon", "Baliza de Cinta",
        "Luz tenue y marcador visible en el Auto-Mapa (ideal para escaleras -1/0/+1).",
        ItemCategory.STRUCTURE, CreativeCategory.STRUCTURES, 16,
        isPlaceable = true, shortLabel = "BALIZA",
        buildCost = mapOf(DUCT_TAPE to 1, WIRE_PART to 1)
    ),

    // D. Tactical & Consumables
    FLARE(
        "flare", "Bengala",
        "Se lanza para iluminar salas oscuras (DARK / BLACKOUT).",
        ItemCategory.TACTICAL, CreativeCategory.TACTICAL, 16,
        isHotbarUsable = true, shortLabel = "BENG."
    ),
    EMPTY_CAN(
        "empty_can", "Lata Vacía",
        "Distracción sonora al lanzarla lejos (solo loot).",
        ItemCategory.TACTICAL, CreativeCategory.TACTICAL, 16,
        isHotbarUsable = true, shortLabel = "LATA"
    ),
    CHALK_TAPE(
        "chalk_tape", "Tiza / Cinta",
        "Pinta flechas 3D y marcas en el mapa.",
        ItemCategory.TACTICAL, CreativeCategory.TACTICAL, 16,
        isHotbarUsable = true, shortLabel = "TIZA"
    ),
    NOTE_ITEM(
        "note_item", "Nota",
        "Deja mensajes o pistas legibles en pisos, paredes o escritorios.",
        ItemCategory.TACTICAL, CreativeCategory.TACTICAL, 16,
        isHotbarUsable = true, shortLabel = "NOTA"
    ),
    ALMOND_WATER(
        "almond_water", "Agua de Almendras",
        "Restaura +45 Cordura y +15 Salud (solo loot / trueque NPC).",
        ItemCategory.CONSUMABLE, CreativeCategory.CONSUMABLES, 16,
        isHotbarUsable = true, shortLabel = "AGUA"
    ),
    BATTERY_CELL(
        "battery_cell", "Pila / Celda",
        "Recarga +70% la batería de la Lámpara de mano.",
        ItemCategory.CONSUMABLE, CreativeCategory.CONSUMABLES, 16,
        isHotbarUsable = true, shortLabel = "PILA"
    ),
    BANDAGE(
        "bandage", "Vendaje",
        "Restaura +45 Salud.",
        ItemCategory.CONSUMABLE, CreativeCategory.CONSUMABLES, 16,
        isHotbarUsable = true, shortLabel = "VENDA"
    ),
    WALKIE_RADIO(
        "walkie_radio", "Radio Walkie",
        "Comunicación global por canales 1–4 (sin gasto de pila).",
        ItemCategory.EQUIPMENT, CreativeCategory.EQUIPMENT_UNIQUE, 1,
        isHotbarUsable = true, shortLabel = "RADIO"
    ),

    // E. Unique tools & collectibles (maxStack = 1)
    EXTINGUISHER(
        "extinguisher", "Extintor",
        "Nube blanca que ciega y frena a la entidad (solo loot).",
        ItemCategory.UNIQUE, CreativeCategory.EQUIPMENT_UNIQUE, 1,
        isHotbarUsable = true, shortLabel = "EXT."
    ),
    CROWBAR(
        "crowbar", "Palanca",
        "Desmantela muebles 2× más rápido.",
        ItemCategory.UNIQUE, CreativeCategory.EQUIPMENT_UNIQUE, 1,
        shortLabel = "PAL."
    ),
    VHS_TAPE(
        "vhs_tape", "Cinta VHS",
        "Se reproduce en un Escritorio CRT (coleccionable, solo loot).",
        ItemCategory.UNIQUE, CreativeCategory.EQUIPMENT_UNIQUE, 1,
        shortLabel = "VHS"
    );

    companion object {
        val baseResources: List<ItemType> = listOf(
            WOOD_PLANK, SCRAP_METAL, DUCT_TAPE, OLD_CELL, WIRE_PART, RAG_CLEAN, CHEM_TUBE, PAPER_SHEET
        )

        fun itemsForCreativeCategory(cat: CreativeCategory): List<ItemType> =
            entries.filter { it.creativeCategory == cat }

        /**
         * Resolves both current snake_case IDs, enum names, and legacy pre-v1.5 IDs.
         * Obsolete abstract resources (RES_MAT / RES_ELC / RES_SUM) return null and are purged.
         */
        fun fromIdOrLegacy(raw: String?): ItemType? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val lower = trimmed.lowercase()
            val upper = trimmed.uppercase()
            entries.firstOrNull { it.id == lower || it.name == upper }?.let { return it }
            return when (upper) {
                "WALL_PANEL" -> WALL_MODULAR
                "DOOR_WALL" -> WALL_DOOR
                "BARRICADE" -> BARRICADE_HIGH
                "STORAGE_CRATE" -> BASE_CRATE
                "COT_BED" -> REFUGE_COT
                "CRAFTING_BENCH" -> CRAFTING_TABLE
                "MAP_BEACON" -> TAPE_BEACON
                "CHALK" -> CHALK_TAPE
                "BATTERY" -> BATTERY_CELL
                "RADIO" -> WALKIE_RADIO
                // Obsolete abstract resources cleanly dropped on migration
                "RES_MAT", "RES_ELC", "RES_SUM", "MAT", "ELC", "SUM" -> null
                else -> null
            }
        }
    }
}

data class ItemStack(
    val type: ItemType,
    val count: Int,
    val maxStack: Int = type.maxStack,
    val batteryPct: Float? = if (type == ItemType.FLASHLIGHT || type == ItemType.EXTINGUISHER) 100f else null
) {
    val isFull: Boolean get() = count >= maxStack
    val effectiveBatteryPct: Float get() = (batteryPct ?: 100f).coerceIn(0f, 100f)
}

data class InventorySlot(
    val index: Int,
    val item: ItemStack? = null
)

const val HOTBAR_SLOT_COUNT = 5
const val BACKPACK_SLOT_COUNT = 15
const val TOTAL_PLAYER_SLOTS = HOTBAR_SLOT_COUNT + BACKPACK_SLOT_COUNT // 20
const val STORAGE_CRATE_SLOTS = 15
const val CORPSE_BACKPACK_SLOTS = TOTAL_PLAYER_SLOTS // 20

data class InventoryState(
    val slots: List<InventorySlot> = defaultStarterSlots(),
    val selectedHotbarIndex: Int = 0,
    val hasInitializedRun: Boolean = true,
    val vhsTapesFound: Set<Int> = emptySet(),
    val vhsTapesPlayed: Set<Int> = emptySet()
) {
    val hotbarSlots: List<InventorySlot>
        get() = slots.subList(0, HOTBAR_SLOT_COUNT.coerceAtMost(slots.size))

    val backpackSlots: List<InventorySlot>
        get() = if (slots.size > HOTBAR_SLOT_COUNT) slots.subList(HOTBAR_SLOT_COUNT, slots.size) else emptyList()

    val hasCrowbar: Boolean
        get() = itemCount(ItemType.CROWBAR) > 0

    val activeHandItem: ItemStack?
        get() = slots.getOrNull(selectedHotbarIndex)?.item

    fun slotAt(index: Int): InventorySlot? = slots.getOrNull(index)

    fun itemCount(type: ItemType): Int {
        var total = 0
        for (s in slots) {
            val st = s.item
            if (st != null && st.type == type) total += st.count
        }
        return total
    }

    fun canAfford(cost: Map<ItemType, Int>): Boolean {
        return cost.all { (item, amount) -> itemCount(item) >= amount }
    }

    fun hasFlashlightNeedingCharge(): Boolean = findFlashlightSlotToCharge() >= 0

    fun findFlashlightSlotToCharge(): Int {
        val active = slots.getOrNull(selectedHotbarIndex)?.item
        if (active != null && active.type == ItemType.FLASHLIGHT && active.effectiveBatteryPct < 99.9f) {
            return selectedHotbarIndex
        }
        return slots.indexOfFirst { s ->
            val st = s.item
            st != null && st.type == ItemType.FLASHLIGHT && st.effectiveBatteryPct < 99.9f
        }
    }

    fun addItem(
        type: ItemType,
        amount: Int = 1,
        batteryPct: Float? = null,
        preferBackpack: Boolean = false
    ): InventoryState {
        if (amount <= 0) return this
        val next = SlotOps.insertStackFirst(
            slots = slots,
            type = type,
            amount = amount,
            batteryPct = batteryPct,
            preferBackpack = preferBackpack
        )
        return copy(slots = next)
    }

    fun consumeItem(type: ItemType, amount: Int = 1): InventoryState {
        if (amount <= 0) return this
        val next = SlotOps.removeAmount(slots, type, amount)
        return copy(slots = next)
    }

    fun consumeFromSlot(slotIndex: Int, amount: Int = 1): InventoryState {
        val cur = slots.getOrNull(slotIndex)?.item ?: return this
        val next = slots.toMutableList()
        val remain = cur.count - amount
        next[slotIndex] = InventorySlot(slotIndex, if (remain > 0) cur.copy(count = remain) else null)
        return copy(slots = next)
    }

    fun consumeItems(cost: Map<ItemType, Int>): InventoryState {
        var cur = slots
        for ((item, amount) in cost) {
            if (amount > 0) cur = SlotOps.removeAmount(cur, item, amount)
        }
        return copy(slots = cur)
    }

    fun refundItems(cost: Map<ItemType, Int>): InventoryState {
        var cur = slots
        for ((item, amount) in cost) {
            if (amount > 0) cur = SlotOps.insertStackFirst(cur, item, amount, preferBackpack = false)
        }
        return copy(slots = cur)
    }

    fun updateSlotBattery(slotIndex: Int, newBatteryPct: Float): InventoryState {
        val cur = slots.getOrNull(slotIndex)?.item ?: return this
        if (cur.type != ItemType.FLASHLIGHT && cur.type != ItemType.EXTINGUISHER) return this
        val clamped = newBatteryPct.coerceIn(0f, 100f)
        val next = slots.toMutableList()
        next[slotIndex] = InventorySlot(slotIndex, cur.copy(batteryPct = clamped))
        return copy(slots = next)
    }

    /**
     * Recharges the target flashlight slot (or active / first <100% flashlight) by +70% (capped at 100%),
     * consuming 1x BATTERY_CELL (optionally from [batterySlotIndex]).
     * Returns Pair(updatedInventory, newBatteryPct) or null if impossible.
     */
    fun rechargeFlashlight(
        targetFlashlightSlot: Int? = null,
        batterySlotIndex: Int? = null
    ): Pair<InventoryState, Float>? {
        val flashIdx = targetFlashlightSlot?.takeIf {
            val st = slots.getOrNull(it)?.item
            st != null && st.type == ItemType.FLASHLIGHT && st.effectiveBatteryPct < 99.9f
        } ?: findFlashlightSlotToCharge()
        if (flashIdx < 0) return null

        val hasBat = if (batterySlotIndex != null) {
            slots.getOrNull(batterySlotIndex)?.item?.type == ItemType.BATTERY_CELL
        } else {
            itemCount(ItemType.BATTERY_CELL) > 0
        }
        if (!hasBat) return null

        val currentBat = slots[flashIdx].item?.effectiveBatteryPct ?: return null
        val newBat = (currentBat + 70f).coerceAtMost(100f)
        val afterConsume = if (batterySlotIndex != null) {
            consumeFromSlot(batterySlotIndex, 1)
        } else {
            consumeItem(ItemType.BATTERY_CELL, 1)
        }
        return afterConsume.updateSlotBattery(flashIdx, newBat) to newBat
    }

    fun moveOrSwap(fromIdx: Int, toIdx: Int): InventoryState {
        return copy(slots = SlotOps.moveOrSwap(slots, fromIdx, toIdx))
    }

    fun splitStack(slotIdx: Int): InventoryState {
        return copy(slots = SlotOps.splitStack(slots, slotIdx))
    }

    fun clearAllSlots(): InventoryState {
        return copy(slots = emptySlotList(TOTAL_PLAYER_SLOTS), hasInitializedRun = true)
    }

    fun addVhsTape(tapeId: Int): InventoryState {
        val updatedSet = vhsTapesFound + tapeId
        val nextSlots = if (!vhsTapesFound.contains(tapeId)) {
            SlotOps.insertStackFirst(slots, ItemType.VHS_TAPE, 1, preferBackpack = false)
        } else slots
        return copy(slots = nextSlots, vhsTapesFound = updatedSet)
    }

    fun markVhsPlayed(tapeId: Int): InventoryState {
        return copy(vhsTapesPlayed = vhsTapesPlayed + tapeId)
    }

    fun firstIndexOf(type: ItemType): Int {
        return slots.indexOfFirst { it.item?.type == type }
    }

    fun normalizeSlots(): InventoryState {
        val out = ArrayList<InventorySlot>(TOTAL_PLAYER_SLOTS)
        for (i in 0 until TOTAL_PLAYER_SLOTS) {
            out.add(slots.getOrNull(i)?.copy(index = i) ?: InventorySlot(i, null))
        }
        return copy(slots = out, selectedHotbarIndex = selectedHotbarIndex.coerceIn(0, HOTBAR_SLOT_COUNT - 1))
    }

    companion object {
        fun emptySlotList(size: Int): List<InventorySlot> = List(size) { InventorySlot(it, null) }

        /**
         * Brand-new run starter kit: strictly 1x FLASHLIGHT at 100% battery in slot 0, zero extra items.
         */
        fun defaultStarterSlots(): List<InventorySlot> {
            val list = emptySlotList(TOTAL_PLAYER_SLOTS).toMutableList()
            list[0] = InventorySlot(0, ItemStack(ItemType.FLASHLIGHT, 1, 1, batteryPct = 100f))
            return list
        }

        fun emptyForRespawn(
            vhsTapesFound: Set<Int> = emptySet(),
            vhsTapesPlayed: Set<Int> = emptySet()
        ): InventoryState = InventoryState(
            slots = emptySlotList(TOTAL_PLAYER_SLOTS),
            selectedHotbarIndex = 0,
            hasInitializedRun = true,
            vhsTapesFound = vhsTapesFound,
            vhsTapesPlayed = vhsTapesPlayed
        )

        /**
         * Creative mode starts with a flashlight + clean editable inventory (full 27-item catalog
         * is browsable and pickable directly in the Creative Inventory overlay).
         */
        fun creative(): InventoryState {
            val list = emptySlotList(TOTAL_PLAYER_SLOTS).toMutableList()
            list[0] = InventorySlot(0, ItemStack(ItemType.FLASHLIGHT, 1, 1, batteryPct = 100f))
            list[1] = InventorySlot(1, ItemStack(ItemType.WALL_MODULAR, 16, 16))
            list[2] = InventorySlot(2, ItemStack(ItemType.WALL_DOOR, 16, 16))
            list[3] = InventorySlot(3, ItemStack(ItemType.STABLE_LAMP, 16, 16))
            list[4] = InventorySlot(4, ItemStack(ItemType.CRAFTING_TABLE, 16, 16))
            return InventoryState(
                slots = list,
                selectedHotbarIndex = 0,
                hasInitializedRun = true,
                vhsTapesFound = setOf(0, 1, 2, 3, 4)
            )
        }
    }
}

/**
 * Pure slot manipulation operations shared by player inventory (20 slots),
 * storage crates (15 slots), and corpse backpacks (20 slots).
 * Insertion stacks into existing partial stacks first, then fills empty quickbar slots (0..4)
 * before spilling into main backpack slots (5..19).
 */
object SlotOps {
    private fun insertionOrder(size: Int, preferBackpack: Boolean): List<Int> {
        if (!preferBackpack || size != TOTAL_PLAYER_SLOTS) return (0 until size).toList()
        return (HOTBAR_SLOT_COUNT until size).toList() + (0 until HOTBAR_SLOT_COUNT).toList()
    }

    fun insertStackFirst(
        slots: List<InventorySlot>,
        type: ItemType,
        amount: Int,
        batteryPct: Float? = null,
        preferBackpack: Boolean = false
    ): List<InventorySlot> {
        if (amount <= 0) return slots
        val out = slots.toMutableList()
        var remain = amount
        val maxS = type.maxStack
        val order = insertionOrder(out.size, preferBackpack)

        // Pass 1: stack into existing partial slots of the same type (never merges stack-1 unique items like flashlight)
        if (maxS > 1) {
            for (i in order) {
                if (remain <= 0) break
                val st = out[i].item ?: continue
                if (st.type == type && st.count < maxS) {
                    val add = minOf(remain, maxS - st.count)
                    out[i] = out[i].copy(item = st.copy(count = st.count + add))
                    remain -= add
                }
            }
        }
        // Pass 2: place remainder into empty slots (quickbar 1–5 first by default, then backpack 6–20)
        val effBattery = if (type == ItemType.FLASHLIGHT || type == ItemType.EXTINGUISHER) {
            (batteryPct ?: 100f).coerceIn(0f, 100f)
        } else null
        for (i in order) {
            if (remain <= 0) break
            if (out[i].item == null) {
                val add = minOf(remain, maxS)
                out[i] = out[i].copy(item = ItemStack(type, add, maxS, batteryPct = effBattery))
                remain -= add
            }
        }
        return out
    }

    fun removeAmount(slots: List<InventorySlot>, type: ItemType, amount: Int): List<InventorySlot> {
        if (amount <= 0) return slots
        val out = slots.toMutableList()
        var remain = amount
        // Consume from backpack (19..5) before hotbar (4..0)
        for (i in out.indices.reversed()) {
            if (remain <= 0) break
            val st = out[i].item ?: continue
            if (st.type == type) {
                val take = minOf(remain, st.count)
                val left = st.count - take
                out[i] = out[i].copy(item = if (left > 0) st.copy(count = left) else null)
                remain -= take
            }
        }
        return out
    }

    fun moveOrSwap(slots: List<InventorySlot>, fromIdx: Int, toIdx: Int): List<InventorySlot> {
        if (fromIdx == toIdx) return slots
        if (fromIdx !in slots.indices || toIdx !in slots.indices) return slots
        val src = slots[fromIdx].item ?: return slots
        val dst = slots[toIdx].item
        val out = slots.toMutableList()
        if (dst == null) {
            out[toIdx] = InventorySlot(toIdx, src)
            out[fromIdx] = InventorySlot(fromIdx, null)
        } else if (dst.type == src.type && dst.maxStack > 1 && dst.count < dst.maxStack) {
            val move = minOf(src.count, dst.maxStack - dst.count)
            val srcLeft = src.count - move
            out[toIdx] = InventorySlot(toIdx, dst.copy(count = dst.count + move))
            out[fromIdx] = InventorySlot(fromIdx, if (srcLeft > 0) src.copy(count = srcLeft) else null)
        } else {
            out[toIdx] = InventorySlot(toIdx, src)
            out[fromIdx] = InventorySlot(fromIdx, dst)
        }
        return out
    }

    fun splitStack(slots: List<InventorySlot>, slotIdx: Int): List<InventorySlot> {
        if (slotIdx !in slots.indices) return slots
        val src = slots[slotIdx].item ?: return slots
        if (src.count < 2) return slots
        val searchOrder = insertionOrder(slots.size, preferBackpack = true)
        val emptyIdx = searchOrder.firstOrNull { slots[it].item == null } ?: return slots
        val half = src.count / 2
        val out = slots.toMutableList()
        out[slotIdx] = InventorySlot(slotIdx, src.copy(count = src.count - half))
        out[emptyIdx] = InventorySlot(emptyIdx, src.copy(count = half))
        return out
    }

    /**
     * Transfers one slot stack from [from] into [to].
     * Preserves batteryPct for FLASHLIGHT/EXTINGUISHER, stacks into existing stacks first,
     * and fills empty quickbar slots (1–5) before spilling into backpack slots (6–20).
     */
    fun transferSlot(
        from: List<InventorySlot>,
        to: List<InventorySlot>,
        fromIdx: Int,
        preferredToIdx: Int? = null,
        preferToBackpack: Boolean = false
    ): Pair<List<InventorySlot>, List<InventorySlot>> {
        if (fromIdx !in from.indices) return from to to
        val src = from[fromIdx].item ?: return from to to
        val outFrom = from.toMutableList()
        val outTo = to.toMutableList()

        if (preferredToIdx != null && preferredToIdx in outTo.indices) {
            val dst = outTo[preferredToIdx].item
            if (dst == null) {
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, src)
                outFrom[fromIdx] = InventorySlot(fromIdx, null)
                return outFrom to outTo
            } else if (dst.type == src.type && dst.maxStack > 1 && dst.count < dst.maxStack) {
                val move = minOf(src.count, dst.maxStack - dst.count)
                val left = src.count - move
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, dst.copy(count = dst.count + move))
                outFrom[fromIdx] = InventorySlot(fromIdx, if (left > 0) src.copy(count = left) else null)
                return outFrom to outTo
            } else {
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, src)
                outFrom[fromIdx] = InventorySlot(fromIdx, dst)
                return outFrom to outTo
            }
        }

        val order = insertionOrder(outTo.size, preferToBackpack)
        var remain = src.count
        if (src.maxStack > 1) {
            for (i in order) {
                if (remain <= 0) break
                val dst = outTo[i].item ?: continue
                if (dst.type == src.type && dst.count < dst.maxStack) {
                    val move = minOf(remain, dst.maxStack - dst.count)
                    outTo[i] = outTo[i].copy(item = dst.copy(count = dst.count + move))
                    remain -= move
                }
            }
        }
        for (i in order) {
            if (remain <= 0) break
            if (outTo[i].item == null) {
                val move = minOf(remain, src.maxStack)
                outTo[i] = outTo[i].copy(
                    item = ItemStack(
                        type = src.type,
                        count = move,
                        maxStack = src.maxStack,
                        batteryPct = src.batteryPct
                    )
                )
                remain -= move
            }
        }
        outFrom[fromIdx] = InventorySlot(fromIdx, if (remain > 0) src.copy(count = remain) else null)
        return outFrom to outTo
    }

    fun slotsToJsonArray(slots: List<InventorySlot>): JSONArray {
        val arr = JSONArray()
        for (slot in slots) {
            val obj = JSONObject()
            obj.put("index", slot.index)
            val st = slot.item
            if (st != null) {
                val itemObj = JSONObject()
                itemObj.put("type", st.type.id)
                itemObj.put("count", st.count)
                itemObj.put("maxStack", st.maxStack)
                if (st.batteryPct != null) {
                    itemObj.put("batteryPct", st.batteryPct.toDouble())
                }
                obj.put("item", itemObj)
            } else {
                obj.put("item", JSONObject.NULL)
            }
            arr.put(obj)
        }
        return arr
    }

    fun slotsFromJsonArray(arr: JSONArray?, expectedSize: Int): List<InventorySlot> {
        val out = InventoryState.emptySlotList(expectedSize).toMutableList()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val idx = obj.optInt("index", i)
            if (idx !in 0 until expectedSize) continue
            val itemObj = obj.optJSONObject("item")
            val stack = if (itemObj != null) {
                val typeRaw = itemObj.optString("type", "")
                val type = ItemType.fromIdOrLegacy(typeRaw)
                if (type != null) {
                    val count = itemObj.optInt("count", 0).coerceIn(1, type.maxStack)
                    val bat = when {
                        itemObj.has("batteryPct") && !itemObj.isNull("batteryPct") ->
                            itemObj.optDouble("batteryPct", 100.0).toFloat().coerceIn(0f, 100f)
                        type == ItemType.FLASHLIGHT || type == ItemType.EXTINGUISHER -> 100f
                        else -> null
                    }
                    ItemStack(type, count, type.maxStack, batteryPct = bat)
                } else null
            } else null
            out[idx] = InventorySlot(idx, stack)
        }
        return out
    }
}

fun InventoryState.toCloudJson(): JSONObject {
    val obj = JSONObject()
    obj.put("slots", SlotOps.slotsToJsonArray(slots))
    obj.put("selectedHotbarIndex", selectedHotbarIndex)
    obj.put("hasInitializedRun", hasInitializedRun)
    obj.put("hasCrowbar", hasCrowbar)
    val foundArr = JSONArray()
    vhsTapesFound.forEach { foundArr.put(it) }
    obj.put("vhsTapesFound", foundArr)
    val playedArr = JSONArray()
    vhsTapesPlayed.forEach { playedArr.put(it) }
    obj.put("vhsTapesPlayed", playedArr)
    return obj
}

fun InventoryState.Companion.fromCloudJson(obj: JSONObject?): InventoryState {
    if (obj == null) return InventoryState()
    var slots = SlotOps.slotsFromJsonArray(obj.optJSONArray("slots"), TOTAL_PLAYER_SLOTS)
    val sel = obj.optInt("selectedHotbarIndex", 0).coerceIn(0, HOTBAR_SLOT_COUNT - 1)
    val hasInit = obj.optBoolean("hasInitializedRun", true)
    // Legacy migration: if old save had hasCrowbar=true flag without CROWBAR stack in slots, restore it once
    val legacyCrowbar = obj.optBoolean("hasCrowbar", false)
    if (legacyCrowbar && slots.none { it.item?.type == ItemType.CROWBAR }) {
        slots = SlotOps.insertStackFirst(slots, ItemType.CROWBAR, 1, preferBackpack = false)
    }
    val found = mutableSetOf<Int>()
    val foundArr = obj.optJSONArray("vhsTapesFound")
    if (foundArr != null) {
        for (i in 0 until foundArr.length()) found.add(foundArr.optInt(i))
    }
    val played = mutableSetOf<Int>()
    val playedArr = obj.optJSONArray("vhsTapesPlayed")
    if (playedArr != null) {
        for (i in 0 until playedArr.length()) played.add(playedArr.optInt(i))
    }
    return InventoryState(
        slots = slots,
        selectedHotbarIndex = sel,
        hasInitializedRun = hasInit,
        vhsTapesFound = found,
        vhsTapesPlayed = played
    )
}
