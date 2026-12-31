package com.backrooms.vhs.game

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class TradeIngredient(
    val item: ItemType,
    val count: Int
)

data class TradeOffer(
    val id: String,
    val title: String,
    val inputs: List<TradeIngredient>,
    val outputs: List<TradeIngredient>,
    val stockPerCycle: Int
) {
    val costs: List<Pair<ItemType, Int>>
        get() = inputs.map { it.item to it.count }

    val maxStockPerCycle: Int
        get() = stockPerCycle

    fun costLabel(): String = inputs.joinToString(" + ") { "${it.count}× ${it.item.displayName}" }

    fun rewardLabel(): String = outputs.joinToString(" + ") { "${it.count}× ${it.item.displayName}" }
}

data class TradeExecutionResult(
    val ok: Boolean,
    val message: String,
    val offerId: String,
    val remainingStock: Int,
    val updatedInventory: InventoryState? = null
)

/**
 * Deterministic barter system for Level 1 Trader Outposts (`trader_outpost`).
 *
 * Confirmed design: each outpost holds a limited stock per offer that automatically
 * replenishes whenever a full blackout cycle completes (`BLACKOUT -> LIGHT_ON`, advancing [currentPowerCycleId]).
 * In Online mode, trades are validated authoritatively by SectorRoom and synced back via [applyServerStock].
 */
object TradeSystem {

    val OFFERS: List<TradeOffer> = listOf(
        TradeOffer(
            id = "trade_almond_water",
            title = "Agua de Almendras",
            inputs = listOf(TradeIngredient(ItemType.SCRAP_METAL, 3)),
            outputs = listOf(TradeIngredient(ItemType.ALMOND_WATER, 1)),
            stockPerCycle = 3
        ),
        TradeOffer(
            id = "trade_bandage",
            title = "Vendaje Médico",
            inputs = listOf(
                TradeIngredient(ItemType.EMPTY_CAN, 2),
                TradeIngredient(ItemType.DUCT_TAPE, 1)
            ),
            outputs = listOf(TradeIngredient(ItemType.BANDAGE, 1)),
            stockPerCycle = 3
        ),
        TradeOffer(
            id = "trade_battery",
            title = "Pila / Celda",
            inputs = listOf(TradeIngredient(ItemType.WIRE_PART, 2)),
            outputs = listOf(TradeIngredient(ItemType.BATTERY_CELL, 1)),
            stockPerCycle = 4
        ),
        TradeOffer(
            id = "trade_flare",
            title = "Bengalas (×2)",
            inputs = listOf(
                TradeIngredient(ItemType.WOOD_PLANK, 2),
                TradeIngredient(ItemType.SCRAP_METAL, 1)
            ),
            outputs = listOf(TradeIngredient(ItemType.FLARE, 2)),
            stockPerCycle = 3
        ),
        TradeOffer(
            id = "trade_vhs_bundle",
            title = "Pack VHS (Agua + Pila)",
            inputs = listOf(TradeIngredient(ItemType.VHS_TAPE, 1)),
            outputs = listOf(
                TradeIngredient(ItemType.ALMOND_WATER, 1),
                TradeIngredient(ItemType.BATTERY_CELL, 1)
            ),
            stockPerCycle = 2
        )
    )

    val offers: List<TradeOffer> get() = OFFERS

    val acceptedInputItems: Set<ItemType> = OFFERS
        .flatMap { it.inputs }
        .map { it.item }
        .toSet()

    fun acceptedCostItems(): List<ItemType> = acceptedInputItems.toList()

    private data class OutpostStockBucket(
        var cycleId: Int,
        val remainingByOffer: ConcurrentHashMap<String, Int> = ConcurrentHashMap()
    )

    private val stockByOutpost = ConcurrentHashMap<String, OutpostStockBucket>()

    @Volatile
    var currentPowerCycleId: Int = 1
        private set

    fun onPowerCycleAdvanced(newCycleId: Int) {
        if (newCycleId != currentPowerCycleId) {
            currentPowerCycleId = newCycleId
            stockByOutpost.clear()
        }
    }

    fun forceRestockAll() {
        currentPowerCycleId += 1
        stockByOutpost.clear()
    }

    fun resetAll() {
        currentPowerCycleId = 1
        stockByOutpost.clear()
    }

    private fun getOrInitBucket(outpostId: String): OutpostStockBucket {
        val cycle = currentPowerCycleId
        val existing = stockByOutpost[outpostId]
        if (existing != null && existing.cycleId == cycle) {
            return existing
        }
        val fresh = OutpostStockBucket(cycleId = cycle)
        for (o in OFFERS) {
            fresh.remainingByOffer[o.id] = o.stockPerCycle
        }
        stockByOutpost[outpostId] = fresh
        return fresh
    }

    fun getStockSnapshot(outpostId: String): Map<String, Int> {
        val bucket = getOrInitBucket(outpostId)
        val out = LinkedHashMap<String, Int>(OFFERS.size)
        for (o in OFFERS) {
            out[o.id] = bucket.remainingByOffer[o.id] ?: o.stockPerCycle
        }
        return out
    }

    fun getRemainingStock(outpostId: String, offerId: String): Int {
        val bucket = getOrInitBucket(outpostId)
        val offer = OFFERS.firstOrNull { it.id == offerId } ?: return 0
        return (bucket.remainingByOffer[offerId] ?: offer.stockPerCycle).coerceAtLeast(0)
    }

    fun applyServerStock(outpostId: String, cycleId: Int, stockJson: JSONObject?) {
        if (cycleId > 0 && cycleId != currentPowerCycleId) {
            currentPowerCycleId = cycleId
            stockByOutpost.clear()
        }
        val bucket = getOrInitBucket(outpostId)
        if (stockJson != null) {
            for (o in OFFERS) {
                if (stockJson.has(o.id)) {
                    bucket.remainingByOffer[o.id] = stockJson.optInt(o.id, o.stockPerCycle).coerceIn(0, o.stockPerCycle)
                }
            }
        }
    }

    fun canAfford(inventory: InventoryState, offer: TradeOffer): Boolean =
        offer.inputs.all { inventory.itemCount(it.item) >= it.count }

    fun playerCountsMap(inventory: InventoryState): Map<ItemType, Int> {
        val map = LinkedHashMap<ItemType, Int>(acceptedInputItems.size)
        for (item in acceptedInputItems) {
            map[item] = inventory.itemCount(item)
        }
        return map
    }

    fun executeLocalTrade(
        outpostId: String,
        offerId: String,
        inventory: InventoryState
    ): TradeExecutionResult {
        val offer = OFFERS.firstOrNull { it.id == offerId }
            ?: return TradeExecutionResult(false, "Oferta no válida", offerId, 0)
        val bucket = getOrInitBucket(outpostId)
        val rem = bucket.remainingByOffer[offer.id] ?: offer.stockPerCycle
        if (rem <= 0) {
            return TradeExecutionResult(
                false,
                "Sin stock hasta el próximo ciclo de apagón",
                offer.id,
                0
            )
        }
        if (!canAfford(inventory, offer)) {
            return TradeExecutionResult(false, "Materiales insuficientes", offer.id, rem)
        }
        var nextInv = inventory
        for (ing in offer.inputs) {
            nextInv = nextInv.consumeItem(ing.item, ing.count)
        }
        for (out in offer.outputs) {
            nextInv = nextInv.addItem(out.item, out.count, preferBackpack = false)
        }
        val nextRem = (rem - 1).coerceAtLeast(0)
        bucket.remainingByOffer[offer.id] = nextRem
        val summary = offer.rewardLabel()
        return TradeExecutionResult(
            ok = true,
            message = "Trueque completado: +$summary",
            offerId = offer.id,
            remainingStock = nextRem,
            updatedInventory = nextInv
        )
    }

    fun applyAuthoritativeServerTradeSuccess(
        outpostId: String,
        offerId: String,
        remainingStock: Int,
        inventory: InventoryState
    ): TradeExecutionResult {
        val offer = OFFERS.firstOrNull { it.id == offerId }
            ?: return TradeExecutionResult(false, "Oferta desconocida", offerId, 0)
        if (!canAfford(inventory, offer)) {
            return TradeExecutionResult(false, "Inventario desincronizado", offerId, remainingStock)
        }
        var nextInv = inventory
        for (ing in offer.inputs) {
            nextInv = nextInv.consumeItem(ing.item, ing.count)
        }
        for (out in offer.outputs) {
            nextInv = nextInv.addItem(out.item, out.count, preferBackpack = false)
        }
        val bucket = getOrInitBucket(outpostId)
        bucket.remainingByOffer[offer.id] = remainingStock.coerceIn(0, offer.stockPerCycle)
        val summary = offer.rewardLabel()
        return TradeExecutionResult(
            ok = true,
            message = "Trueque validado: +$summary",
            offerId = offer.id,
            remainingStock = remainingStock,
            updatedInventory = nextInv
        )
    }
}
