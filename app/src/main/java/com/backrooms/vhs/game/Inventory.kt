package com.backrooms.vhs.game

enum class ResourceType(val displayName: String, val shortCode: String) {
    MAT("Mat. / Chatarra", "MAT"),
    ELC("Electrónica", "ELC"),
    SUM("Suministros", "SUM")
}

enum class ItemCategory {
    RESOURCE,
    STRUCTURE,
    CONSUMABLE,
    TACTICAL,
    TOOL
}

enum class ItemType(
    val displayName: String,
    val description: String,
    val category: ItemCategory,
    val maxStack: Int,
    val isPlaceable: Boolean = false,
    val isHotbarUsable: Boolean = false,
    val shortLabel: String = "",
    val buildCost: Map<ResourceType, Int> = emptyMap()
) {
    // Base resources stored as stackable slots (maxStack = 64)
    RES_MAT("Mat. / Chatarra", "Madera y chatarra para construir y reforzar.", ItemCategory.RESOURCE, 64, shortLabel = "MAT"),
    RES_ELC("Electrónica", "Celdas, cables y piezas para lámparas o CRT.", ItemCategory.RESOURCE, 64, shortLabel = "ELC"),
    RES_SUM("Suministros", "Provisiones para agua, vendajes y bengalas.", ItemCategory.RESOURCE, 64, shortLabel = "SUM"),

    // Buildable refuge structures (maxStack = 16) — exact 100% refund from buildCost
    WALL_PANEL(
        "Pared Modular",
        "Cierra habitaciones con grosor real del nivel.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "PARED",
        buildCost = mapOf(ResourceType.MAT to 2)
    ),
    DOOR_WALL(
        "Pared c/ Puerta",
        "Marco con puerta abrible que bloquea visión.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "PUERTA",
        buildCost = mapOf(ResourceType.MAT to 3)
    ),
    BARRICADE(
        "Barricada Alta",
        "Cobertura que frena a la entidad en pasillos.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "BARRIC",
        buildCost = mapOf(ResourceType.MAT to 2)
    ),
    STORAGE_CRATE(
        "Caja de Base",
        "Almacén con 15 slots independientes.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "CAJA",
        buildCost = mapOf(ResourceType.MAT to 2)
    ),
    COT_BED(
        "Catre de Refugio",
        "Punto de respawn y calma en el refugio.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "CATRE",
        buildCost = mapOf(ResourceType.MAT to 2, ResourceType.SUM to 1)
    ),
    STABLE_LAMP(
        "Lámpara Estable",
        "Luz cálida fija que marca la sala como SAFE.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "LÁMP.",
        buildCost = mapOf(ResourceType.ELC to 2)
    ),
    CRT_DESK(
        "Escritorio CRT",
        "Terminal de cintas VHS, mapa limpio y escáner.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "CRT",
        buildCost = mapOf(ResourceType.MAT to 3, ResourceType.ELC to 1)
    ),
    CRAFTING_BENCH(
        "Mesa de Crafteo",
        "Estación fija para fabricar equipo en base.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "MESA",
        buildCost = mapOf(ResourceType.MAT to 3, ResourceType.ELC to 1)
    ),
    MAP_BEACON(
        "Baliza de Cinta",
        "Luz tenue y marcador visible en el Auto-Mapa.",
        ItemCategory.STRUCTURE, 16, isPlaceable = true, shortLabel = "BALIZA",
        buildCost = mapOf(ResourceType.MAT to 1, ResourceType.ELC to 1)
    ),

    // Tactical world items (maxStack = 16 except unique tools = 1)
    EXTINGUISHER("Extintor", "Nube blanca que ciega y frena a la entidad.", ItemCategory.TOOL, 1, isHotbarUsable = true, shortLabel = "EXT."),
    FLARE("Bengala", "Se lanza para iluminar salas oscuras (DARK).", ItemCategory.TACTICAL, 16, isHotbarUsable = true, shortLabel = "BENG."),
    EMPTY_CAN("Lata Vacía", "Distracción sonora al lanzarla lejos.", ItemCategory.TACTICAL, 16, isHotbarUsable = true, shortLabel = "LATA"),
    CHALK("Tiza / Cinta", "Pinta flechas 3D y marcas en el mapa.", ItemCategory.TACTICAL, 16, isHotbarUsable = true, shortLabel = "TIZA"),

    // Consumables (maxStack = 16)
    ALMOND_WATER("Agua Almendras", "Restaura +45 Cordura y +15 Salud.", ItemCategory.CONSUMABLE, 16, isHotbarUsable = true, shortLabel = "AGUA"),
    BATTERY("Pila / Celda", "Recarga +70% la batería de la linterna.", ItemCategory.CONSUMABLE, 16, isHotbarUsable = true, shortLabel = "PILA"),
    BANDAGE("Vendaje", "Restaura +45 Salud.", ItemCategory.CONSUMABLE, 16, isHotbarUsable = true, shortLabel = "VENDA"),

    // Unique tools & collectibles (maxStack = 1)
    CROWBAR("Palanca", "Desmantela muebles 2× más rápido.", ItemCategory.TOOL, 1, shortLabel = "PAL."),
    VHS_TAPE("Cinta VHS", "Reprodúcela en un Escritorio CRT.", ItemCategory.TOOL, 1, shortLabel = "VHS"),
    RADIO("Radio Walkie", "Comunicación global por canales 1–4 (sin gasto de pila).", ItemCategory.TACTICAL, 1, isHotbarUsable = true, shortLabel = "RADIO");

    fun toResourceTypeOrNull(): ResourceType? = when (this) {
        RES_MAT -> ResourceType.MAT
        RES_ELC -> ResourceType.ELC
        RES_SUM -> ResourceType.SUM
        else -> null
    }

    companion object {
        fun fromResource(res: ResourceType): ItemType = when (res) {
            ResourceType.MAT -> RES_MAT
            ResourceType.ELC -> RES_ELC
            ResourceType.SUM -> RES_SUM
        }
    }
}

data class ItemStack(
    val type: ItemType,
    val count: Int,
    val maxStack: Int = type.maxStack
) {
    val isFull: Boolean get() = count >= maxStack
}

data class InventorySlot(
    val index: Int,
    val item: ItemStack? = null
)

const val HOTBAR_SLOT_COUNT = 5
const val BACKPACK_SLOT_COUNT = 15
const val TOTAL_PLAYER_SLOTS = HOTBAR_SLOT_COUNT + BACKPACK_SLOT_COUNT // 20
const val STORAGE_CRATE_SLOTS = 15

val HOTBAR_ITEMS: List<ItemType> = listOf(
    ItemType.FLARE,
    ItemType.CHALK,
    ItemType.EMPTY_CAN,
    ItemType.EXTINGUISHER,
    ItemType.STABLE_LAMP
)

data class InventoryState(
    val slots: List<InventorySlot> = defaultStarterSlots(),
    val selectedHotbarIndex: Int = 0,
    val hasCrowbar: Boolean = false,
    val vhsTapesFound: Set<Int> = emptySet(),
    val vhsTapesPlayed: Set<Int> = emptySet()
) {
    val hotbarSlots: List<InventorySlot> get() = slots.subList(0, HOTBAR_SLOT_COUNT.coerceAtMost(slots.size))
    val backpackSlots: List<InventorySlot> get() = if (slots.size > HOTBAR_SLOT_COUNT) slots.subList(HOTBAR_SLOT_COUNT, slots.size) else emptyList()

    fun slotAt(index: Int): InventorySlot? = slots.getOrNull(index)

    fun resourceCount(type: ResourceType): Int = itemCount(ItemType.fromResource(type))

    fun itemCount(type: ItemType): Int {
        var total = 0
        for (s in slots) {
            val st = s.item
            if (st != null && st.type == type) total += st.count
        }
        return total
    }

    fun canAfford(cost: Map<ResourceType, Int>): Boolean {
        return cost.all { (res, amount) -> resourceCount(res) >= amount }
    }

    fun addResource(type: ResourceType, amount: Int): InventoryState {
        return addItem(ItemType.fromResource(type), amount)
    }

    fun removeResource(type: ResourceType, amount: Int): InventoryState {
        return consumeItem(ItemType.fromResource(type), amount)
    }

    fun addItem(type: ItemType, amount: Int = 1): InventoryState {
        if (type == ItemType.CROWBAR) return copy(hasCrowbar = true)
        if (amount <= 0) return this
        val next = SlotOps.insertStackFirst(slots, type, amount)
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

    fun consumeResources(cost: Map<ResourceType, Int>): InventoryState {
        var cur = slots
        for ((res, amount) in cost) {
            cur = SlotOps.removeAmount(cur, ItemType.fromResource(res), amount)
        }
        return copy(slots = cur)
    }

    fun refundResources(cost: Map<ResourceType, Int>): InventoryState {
        var cur = slots
        for ((res, amount) in cost) {
            if (amount > 0) cur = SlotOps.insertStackFirst(cur, ItemType.fromResource(res), amount)
        }
        return copy(slots = cur)
    }

    fun moveOrSwap(fromIdx: Int, toIdx: Int): InventoryState {
        return copy(slots = SlotOps.moveOrSwap(slots, fromIdx, toIdx))
    }

    fun splitStack(slotIdx: Int): InventoryState {
        return copy(slots = SlotOps.splitStack(slots, slotIdx))
    }

    fun addVhsTape(tapeId: Int): InventoryState {
        val updatedSet = vhsTapesFound + tapeId
        val nextSlots = if (!vhsTapesFound.contains(tapeId)) {
            SlotOps.insertStackFirst(slots, ItemType.VHS_TAPE, 1)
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

        fun defaultStarterSlots(): List<InventorySlot> {
            val list = emptySlotList(TOTAL_PLAYER_SLOTS).toMutableList()
            // Hotbar (0..4): ready-to-use tactical & starter buildable items
            list[0] = InventorySlot(0, ItemStack(ItemType.FLARE, 2))
            list[1] = InventorySlot(1, ItemStack(ItemType.CHALK, 3))
            list[2] = InventorySlot(2, ItemStack(ItemType.EMPTY_CAN, 1))
            list[3] = InventorySlot(3, ItemStack(ItemType.STABLE_LAMP, 1))
            list[4] = InventorySlot(4, ItemStack(ItemType.WALL_PANEL, 2))
            // Backpack (5..19): starter resources & almond water
            list[5] = InventorySlot(5, ItemStack(ItemType.RES_MAT, 6))
            list[6] = InventorySlot(6, ItemStack(ItemType.RES_ELC, 3))
            list[7] = InventorySlot(7, ItemStack(ItemType.RES_SUM, 4))
            list[8] = InventorySlot(8, ItemStack(ItemType.ALMOND_WATER, 1))
            list[9] = InventorySlot(9, ItemStack(ItemType.DOOR_WALL, 1))
            list[10] = InventorySlot(10, ItemStack(ItemType.RADIO, 1))
            return list
        }

        fun creative(): InventoryState {
            val list = emptySlotList(TOTAL_PLAYER_SLOTS).toMutableList()
            val items = listOf(
                ItemType.WALL_PANEL to 16,
                ItemType.DOOR_WALL to 16,
                ItemType.BARRICADE to 16,
                ItemType.STABLE_LAMP to 16,
                ItemType.COT_BED to 16,
                ItemType.STORAGE_CRATE to 16,
                ItemType.CRT_DESK to 16,
                ItemType.CRAFTING_BENCH to 16,
                ItemType.MAP_BEACON to 16,
                ItemType.FLARE to 16,
                ItemType.CHALK to 16,
                ItemType.EMPTY_CAN to 16,
                ItemType.EXTINGUISHER to 1,
                ItemType.ALMOND_WATER to 16,
                ItemType.BATTERY to 16,
                ItemType.BANDAGE to 16,
                ItemType.RADIO to 1,
                ItemType.RES_MAT to 64,
                ItemType.RES_ELC to 64,
                ItemType.RES_SUM to 64
            )
            items.forEachIndexed { i, (type, count) ->
                if (i < TOTAL_PLAYER_SLOTS) {
                    list[i] = InventorySlot(i, ItemStack(type, count.coerceAtMost(type.maxStack)))
                }
            }
            return InventoryState(
                slots = list,
                selectedHotbarIndex = 0,
                hasCrowbar = true,
                vhsTapesFound = setOf(0, 1, 2, 3, 4)
            )
        }
    }
}

/**
 * Pure slot manipulation operations shared by player inventory (20 slots)
 * and storage crates (15 slots).
 */
object SlotOps {
    fun insertStackFirst(slots: List<InventorySlot>, type: ItemType, amount: Int): List<InventorySlot> {
        if (amount <= 0) return slots
        val out = slots.toMutableList()
        var remain = amount
        val maxS = type.maxStack

        // Pass 1: stack into existing partial slots of same type
        for (i in out.indices) {
            if (remain <= 0) break
            val st = out[i].item ?: continue
            if (st.type == type && st.count < maxS) {
                val add = minOf(remain, maxS - st.count)
                out[i] = out[i].copy(item = st.copy(count = st.count + add))
                remain -= add
            }
        }
        // Pass 2: place remainder into empty slots
        for (i in out.indices) {
            if (remain <= 0) break
            if (out[i].item == null) {
                val add = minOf(remain, maxS)
                out[i] = out[i].copy(item = ItemStack(type, add, maxS))
                remain -= add
            }
        }
        return out
    }

    fun removeAmount(slots: List<InventorySlot>, type: ItemType, amount: Int): List<InventorySlot> {
        if (amount <= 0) return slots
        val out = slots.toMutableList()
        var remain = amount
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
        } else if (dst.type == src.type && dst.count < dst.maxStack) {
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
        val emptyIdx = slots.indexOfFirst { it.item == null }
        if (emptyIdx < 0) return slots
        val half = src.count / 2
        val out = slots.toMutableList()
        out[slotIdx] = InventorySlot(slotIdx, src.copy(count = src.count - half))
        out[emptyIdx] = InventorySlot(emptyIdx, src.copy(count = half))
        return out
    }

    /**
     * Transfers one slot stack from [from] into [to] (stacking first, then placing in [preferredToIdx] or first empty).
     */
    fun transferSlot(
        from: List<InventorySlot>,
        to: List<InventorySlot>,
        fromIdx: Int,
        preferredToIdx: Int? = null
    ): Pair<List<InventorySlot>, List<InventorySlot>> {
        if (fromIdx !in from.indices) return from to to
        val src = from[fromIdx].item ?: return from to to
        val outFrom = from.toMutableList()
        val outTo = to.toMutableList()

        // If player tapped a specific destination slot in the opposite grid
        if (preferredToIdx != null && preferredToIdx in outTo.indices) {
            val dst = outTo[preferredToIdx].item
            if (dst == null) {
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, src)
                outFrom[fromIdx] = InventorySlot(fromIdx, null)
                return outFrom to outTo
            } else if (dst.type == src.type && dst.count < dst.maxStack) {
                val move = minOf(src.count, dst.maxStack - dst.count)
                val left = src.count - move
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, dst.copy(count = dst.count + move))
                outFrom[fromIdx] = InventorySlot(fromIdx, if (left > 0) src.copy(count = left) else null)
                return outFrom to outTo
            } else {
                // Swap across containers!
                outTo[preferredToIdx] = InventorySlot(preferredToIdx, src)
                outFrom[fromIdx] = InventorySlot(fromIdx, dst)
                return outFrom to outTo
            }
        }

        // Otherwise quick-transfer stack-first across the entire target container
        var remain = src.count
        for (i in outTo.indices) {
            if (remain <= 0) break
            val dst = outTo[i].item ?: continue
            if (dst.type == src.type && dst.count < dst.maxStack) {
                val move = minOf(remain, dst.maxStack - dst.count)
                outTo[i] = outTo[i].copy(item = dst.copy(count = dst.count + move))
                remain -= move
            }
        }
        for (i in outTo.indices) {
            if (remain <= 0) break
            if (outTo[i].item == null) {
                val move = minOf(remain, src.maxStack)
                outTo[i] = outTo[i].copy(item = ItemStack(src.type, move, src.maxStack))
                remain -= move
            }
        }
        outFrom[fromIdx] = InventorySlot(fromIdx, if (remain > 0) src.copy(count = remain) else null)
        return outFrom to outTo
    }

    fun slotsToJsonArray(slots: List<InventorySlot>): org.json.JSONArray {
        val arr = org.json.JSONArray()
        for (slot in slots) {
            val obj = org.json.JSONObject()
            obj.put("index", slot.index)
            val st = slot.item
            if (st != null) {
                val itemObj = org.json.JSONObject()
                itemObj.put("type", st.type.name)
                itemObj.put("count", st.count)
                itemObj.put("maxStack", st.maxStack)
                obj.put("item", itemObj)
            } else {
                obj.put("item", org.json.JSONObject.NULL)
            }
            arr.put(obj)
        }
        return arr
    }

    fun slotsFromJsonArray(arr: org.json.JSONArray?, expectedSize: Int): List<InventorySlot> {
        val out = InventoryState.emptySlotList(expectedSize).toMutableList()
        if (arr == null) return out
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val idx = obj.optInt("index", i)
            if (idx !in 0 until expectedSize) continue
            val itemObj = obj.optJSONObject("item")
            val stack = if (itemObj != null) {
                val typeName = itemObj.optString("type", "")
                val type = ItemType.entries.firstOrNull { it.name == typeName }
                if (type != null) {
                    val count = itemObj.optInt("count", 0).coerceIn(1, type.maxStack)
                    ItemStack(type, count, type.maxStack)
                } else null
            } else null
            out[idx] = InventorySlot(idx, stack)
        }
        return out
    }
}

fun InventoryState.toCloudJson(): org.json.JSONObject {
    val obj = org.json.JSONObject()
    obj.put("slots", SlotOps.slotsToJsonArray(slots))
    obj.put("selectedHotbarIndex", selectedHotbarIndex)
    obj.put("hasCrowbar", hasCrowbar)
    val foundArr = org.json.JSONArray()
    vhsTapesFound.forEach { foundArr.put(it) }
    obj.put("vhsTapesFound", foundArr)
    val playedArr = org.json.JSONArray()
    vhsTapesPlayed.forEach { playedArr.put(it) }
    obj.put("vhsTapesPlayed", playedArr)
    return obj
}

fun InventoryState.Companion.fromCloudJson(obj: org.json.JSONObject?): InventoryState {
    if (obj == null) return InventoryState()
    val slots = SlotOps.slotsFromJsonArray(obj.optJSONArray("slots"), TOTAL_PLAYER_SLOTS)
    val sel = obj.optInt("selectedHotbarIndex", 0).coerceIn(0, HOTBAR_SLOT_COUNT - 1)
    val hasCrowbar = obj.optBoolean("hasCrowbar", false)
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
        hasCrowbar = hasCrowbar,
        vhsTapesFound = found,
        vhsTapesPlayed = played
    )
}

