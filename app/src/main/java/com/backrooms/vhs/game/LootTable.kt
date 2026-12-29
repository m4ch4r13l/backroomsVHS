package com.backrooms.vhs.game

import com.backrooms.vhs.world.LevelType
import kotlin.random.Random

data class LootEntry(
    val resource: ResourceType? = null,
    val item: ItemType? = null,
    val amount: Int
) {
    fun shortLabel(): String = when {
        resource != null -> "+$amount ${resource.shortCode}"
        item != null -> "+$amount ${item.displayName}"
        else -> ""
    }
}

object LootTable {
    /**
     * Rolls coherent random loot for interactive containers using the 3-family economy (MAT, ELC, SUM)
     * plus occasional tactical items (flare, can, chalk, almond water, battery).
     */
    fun roll(level: LevelType, seedKey: Long): List<LootEntry> {
        val rng = Random(seedKey)
        val rewards = ArrayList<LootEntry>(2)

        when (level) {
            LevelType.LEVEL_0 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 42 -> LootEntry(resource = ResourceType.MAT, amount = rng.nextInt(1, 3))
                        p < 70 -> LootEntry(resource = ResourceType.SUM, amount = rng.nextInt(1, 3))
                        else -> LootEntry(resource = ResourceType.ELC, amount = rng.nextInt(1, 2))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 16 -> rewards.add(LootEntry(item = ItemType.FLARE, amount = 1))
                    b < 30 -> rewards.add(LootEntry(item = ItemType.EMPTY_CAN, amount = 1))
                    b < 46 -> rewards.add(LootEntry(item = ItemType.CHALK, amount = 2))
                    b < 60 -> rewards.add(LootEntry(item = ItemType.ALMOND_WATER, amount = 1))
                    b < 72 -> rewards.add(LootEntry(item = ItemType.BATTERY, amount = 1))
                    b < 82 -> rewards.add(LootEntry(item = ItemType.BANDAGE, amount = 1))
                }
            }

            LevelType.LEVEL_1 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 36 -> LootEntry(resource = ResourceType.MAT, amount = rng.nextInt(2, 4))
                        p < 72 -> LootEntry(resource = ResourceType.ELC, amount = rng.nextInt(1, 3))
                        else -> LootEntry(resource = ResourceType.SUM, amount = rng.nextInt(1, 3))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 22 -> rewards.add(LootEntry(item = ItemType.FLARE, amount = 1))
                    b < 38 -> rewards.add(LootEntry(item = ItemType.BATTERY, amount = 1))
                    b < 54 -> rewards.add(LootEntry(item = ItemType.ALMOND_WATER, amount = 1))
                    b < 66 -> rewards.add(LootEntry(item = ItemType.EXTINGUISHER, amount = 1))
                }
            }

            LevelType.LEVEL_2 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 48 -> LootEntry(resource = ResourceType.ELC, amount = rng.nextInt(2, 4))
                        p < 78 -> LootEntry(resource = ResourceType.MAT, amount = rng.nextInt(1, 3))
                        else -> LootEntry(resource = ResourceType.SUM, amount = rng.nextInt(1, 3))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 28 -> rewards.add(LootEntry(item = ItemType.BATTERY, amount = 1))
                    b < 46 -> rewards.add(LootEntry(item = ItemType.FLARE, amount = 2))
                    b < 62 -> rewards.add(LootEntry(item = ItemType.ALMOND_WATER, amount = 1))
                }
            }
        }
        return rewards
    }
}
