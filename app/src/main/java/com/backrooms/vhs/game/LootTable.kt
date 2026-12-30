package com.backrooms.vhs.game

import com.backrooms.vhs.world.LevelType
import kotlin.random.Random

data class LootEntry(
    val item: ItemType,
    val amount: Int,
    val batteryPct: Float? = if (item == ItemType.FLASHLIGHT) 100f else null
) {
    fun shortLabel(): String = "+$amount ${item.displayName}"
}

object LootTable {
    /**
     * Rolls concrete loot for interactive containers (zero MAT/ELC/SUM).
     * Guarantees base materials plus thematic tactical, consumable, or rare unique drops (incl. flashlight).
     */
    fun roll(level: LevelType, seedKey: Long): List<LootEntry> {
        val rng = Random(seedKey)
        val rewards = ArrayList<LootEntry>(3)

        when (level) {
            LevelType.LEVEL_0 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 22 -> LootEntry(ItemType.WOOD_PLANK, rng.nextInt(1, 3))
                        p < 40 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(1, 3))
                        p < 58 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                        p < 73 -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                        p < 85 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 2))
                        p < 93 -> LootEntry(ItemType.OLD_CELL, 1)
                        else -> LootEntry(ItemType.CHEM_TUBE, 1)
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 14 -> rewards.add(LootEntry(ItemType.FLARE, 1))
                    b < 28 -> rewards.add(LootEntry(ItemType.EMPTY_CAN, 1))
                    b < 42 -> rewards.add(LootEntry(ItemType.CHALK_TAPE, 2))
                    b < 56 -> rewards.add(LootEntry(ItemType.ALMOND_WATER, 1))
                    b < 68 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
                    b < 78 -> rewards.add(LootEntry(ItemType.BANDAGE, 1))
                    b < 83 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(35, 95).toFloat()))
                    b < 87 -> rewards.add(LootEntry(ItemType.CROWBAR, 1))
                }
            }

            LevelType.LEVEL_1 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 22 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(2, 4))
                        p < 40 -> LootEntry(ItemType.WOOD_PLANK, rng.nextInt(1, 3))
                        p < 56 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                        p < 70 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3))
                        p < 82 -> LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 2))
                        p < 92 -> LootEntry(ItemType.CHEM_TUBE, rng.nextInt(1, 2))
                        else -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 18 -> rewards.add(LootEntry(ItemType.FLARE, 1))
                    b < 34 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
                    b < 48 -> rewards.add(LootEntry(ItemType.ALMOND_WATER, 1))
                    b < 58 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1))
                    b < 66 -> rewards.add(LootEntry(ItemType.EMPTY_CAN, 1))
                    b < 73 -> rewards.add(LootEntry(ItemType.BANDAGE, 1))
                    b < 79 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(30, 90).toFloat()))
                    b < 84 -> rewards.add(LootEntry(ItemType.WALKIE_RADIO, 1))
                }
            }

            LevelType.LEVEL_2 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 24 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(2, 4))
                        p < 46 -> LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 3))
                        p < 66 -> LootEntry(ItemType.CHEM_TUBE, rng.nextInt(1, 3))
                        p < 82 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(1, 3))
                        p < 92 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 2))
                        else -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 2))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 24 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
                    b < 42 -> rewards.add(LootEntry(ItemType.FLARE, 2))
                    b < 56 -> rewards.add(LootEntry(ItemType.ALMOND_WATER, 1))
                    b < 66 -> rewards.add(LootEntry(ItemType.BANDAGE, 1))
                    b < 74 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1))
                    b < 80 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(40, 100).toFloat()))
                    b < 85 -> rewards.add(LootEntry(ItemType.WALKIE_RADIO, 1))
                }
            }
        }
        return rewards
    }
}
