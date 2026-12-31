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

data class ContainerRollResult(
    val entries: List<LootEntry>,
    val loreNote: String? = null
) {
    val isEmpty: Boolean get() = entries.isEmpty() && loreNote.isNullOrBlank()
}

object LootTable {
    const val LEVEL_0_EMPTY_CHANCE = 0.87

    private val level0LoreNotes = arrayOf(
        "Nota rasgada: «Marca las esquinas. Todos los pasillos se ven iguales.»",
        "Nota húmeda: «Conserva la batería; los fluorescentes ya iluminan casi todo.»",
        "Etiqueta vieja: «Sector de archivo — Busca las escaleras de descenso al Nivel 1.»",
        "Papel arrugado: «Las cajas casi siempre están vacías. No hagas ruido rompiendo muebles.»",
        "Garabato en cinta: «Sigue las flechas amarillas. Si escuchas pasos, apaga la luz.»"
    )

    private fun mix64(zIn: Long): Long {
        var z = zIn + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun containerSeedKey(
        worldSeed: Long,
        level: LevelType,
        floor: Int,
        cx: Int,
        cz: Int,
        propIndex: Int
    ): Long {
        var h = mix64(worldSeed)
        h = mix64(h xor (level.id.toLong() * 0x9E3779B97F4A7C15UL.toLong()))
        h = mix64(h xor (floor.toLong() * 0xBF58476D1CE4E5B9UL.toLong()))
        h = mix64(h xor (cx.toLong() shl 32) xor (cz.toLong() and 0xFFFFFFFFL))
        h = mix64(h xor (propIndex.toLong() * 0x94D049BB133111EBUL.toLong()))
        return h
    }

    /**
     * Deterministic container roll keyed by (worldSeed, levelId, floor, cx, cz, propIndex).
     * - Level 0 uses ~87% empty containers and orientation/survival-focused scarcity loot.
     * - Level 1 uses per-floor emptyChance (+1: 45%, 0: 40%, -1: 30%) and zone/room-specific loot tables
     *   (PARKING, WAREHOUSE, CORRIDORS, SPLIT_3_ROOMS Office/Infirmary/Storage) with -1 high-tier bias.
     */
    fun rollContainer(
        worldSeed: Long,
        level: LevelType,
        floor: Int,
        cx: Int,
        cz: Int,
        propIndex: Int,
        isDeskOrOffice: Boolean = false,
        level1Zone: com.backrooms.vhs.world.Level1Zone? = null,
        roomTag: String = ""
    ): ContainerRollResult {
        val seedKey = containerSeedKey(worldSeed, level, floor, cx, cz, propIndex)
        if (level == LevelType.LEVEL_1) {
            return rollLevel1Container(seedKey, floor, level1Zone, roomTag, isDeskOrOffice)
        }
        if (level != LevelType.LEVEL_0) {
            val base = roll(level, seedKey).toMutableList()
            if (isDeskOrOffice) {
                val deskRng = Random(seedKey xor 0x51A7E29FL)
                if (deskRng.nextInt(100) < 58 && base.none { it.item == ItemType.PAPER_SHEET }) {
                    base.add(LootEntry(ItemType.PAPER_SHEET, deskRng.nextInt(1, 3)))
                }
            }
            return ContainerRollResult(entries = base)
        }

        val rng = Random(seedKey)
        if (rng.nextDouble() < LEVEL_0_EMPTY_CHANCE) {
            return ContainerRollResult(entries = emptyList(), loreNote = null)
        }

        // ~13% non-empty Level 0 containers: orientation + scarce survival essentials + paper_sheet on desks
        val tier = rng.nextInt(100)
        return when {
            // Common (~68%): duct_tape (1-2), chalk_tape (1-2), paper_sheet (1-2), rag_clean (1), empty_can (1)
            tier < 68 -> {
                if (isDeskOrOffice && rng.nextInt(100) < 42) {
                    ContainerRollResult(entries = listOf(LootEntry(ItemType.PAPER_SHEET, rng.nextInt(1, 3))))
                } else {
                    val pick = rng.nextInt(5)
                    val entry = when (pick) {
                        0 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                        1 -> LootEntry(ItemType.CHALK_TAPE, rng.nextInt(1, 3))
                        2 -> LootEntry(ItemType.PAPER_SHEET, rng.nextInt(1, 3))
                        3 -> LootEntry(ItemType.RAG_CLEAN, 1)
                        else -> LootEntry(ItemType.EMPTY_CAN, 1)
                    }
                    ContainerRollResult(entries = listOf(entry))
                }
            }
            // Rare (~25%): battery_cell (1), almond_water (1), bandage (1), old_cell (1)
            tier < 93 -> {
                val pick = rng.nextInt(4)
                val entry = when (pick) {
                    0 -> LootEntry(ItemType.BATTERY_CELL, 1)
                    1 -> LootEntry(ItemType.ALMOND_WATER, 1)
                    2 -> LootEntry(ItemType.BANDAGE, 1)
                    else -> LootEntry(ItemType.OLD_CELL, 1)
                }
                ContainerRollResult(entries = listOf(entry))
            }
            // Very rare (~7%): vhs_tape (1) or short environmental lore note
            else -> {
                if (rng.nextInt(100) < 55) {
                    ContainerRollResult(entries = listOf(LootEntry(ItemType.VHS_TAPE, 1)))
                } else {
                    val note = level0LoreNotes[rng.nextInt(level0LoreNotes.size)]
                    ContainerRollResult(entries = emptyList(), loreNote = note)
                }
            }
        }
    }

    private val level1LoreNotes = arrayOf(
        "Bitácora P0: «Cuando parpadeen los tubos, vuelve a tu lámpara estable. El apagón dura unos minutos.»",
        "Nota de almacén: «Un tipo con brazalete amarillo y rojo hace trueques en una habitación cerrada.»",
        "Aviso técnico: «El sótano -1 tiene pilas y químicos, pero los charcos delatan cada paso.»",
        "Papel con cinta: «Al Hound lo ciega la linterna o una bengala. Al Smiler solo lo frena luz cálida.»",
        "Garabato: «No dejes la puerta sin barricada si te sigue un Skin-Stealer; las fuerza en segundos.»"
    )

    private fun rollLevel1Container(
        seedKey: Long,
        floor: Int,
        zone: com.backrooms.vhs.world.Level1Zone?,
        roomTag: String,
        isDeskOrOffice: Boolean
    ): ContainerRollResult {
        val rng = Random(seedKey)
        val emptyChance = LEVEL1_CONFIG.forFloor(floor).emptyChance
        if (rng.nextDouble() < emptyChance) {
            return ContainerRollResult(entries = emptyList(), loreNote = null)
        }

        val rewards = ArrayList<LootEntry>(3)
        val tag = roomTag.lowercase()
        val isBasement = floor <= -1
        val isMezzanine = floor >= 1

        // Primary zone / room-specific concrete item roll
        val p = rng.nextInt(100)
        val primary = when {
            tag == "infirmary" -> when {
                p < 34 -> LootEntry(ItemType.BANDAGE, rng.nextInt(1, 3))
                p < 62 -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                p < 82 -> LootEntry(ItemType.CHEM_TUBE, rng.nextInt(1, 3))
                else -> LootEntry(ItemType.ALMOND_WATER, 1)
            }
            tag == "office" || isDeskOrOffice -> when {
                p < 34 -> LootEntry(ItemType.PAPER_SHEET, rng.nextInt(1, 4))
                p < 56 -> LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 3))
                p < 74 -> LootEntry(ItemType.BATTERY_CELL, 1)
                p < 88 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                else -> LootEntry(ItemType.VHS_TAPE, 1)
            }
            zone == com.backrooms.vhs.world.Level1Zone.PARKING -> when {
                p < 26 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(2, 4))
                p < 48 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                p < 66 -> LootEntry(ItemType.EMPTY_CAN, rng.nextInt(1, 3))
                p < 80 -> LootEntry(ItemType.FLARE, 1)
                p < 92 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3))
                else -> LootEntry(ItemType.CROWBAR, 1)
            }
            zone == com.backrooms.vhs.world.Level1Zone.WAREHOUSE || tag == "storage" -> when {
                p < (if (isMezzanine) 34 else 24) -> LootEntry(ItemType.WOOD_PLANK, rng.nextInt(2, 4))
                p < 54 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(2, 4))
                p < 72 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                p < 85 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3))
                p < 94 -> LootEntry(ItemType.ALMOND_WATER, 1)
                else -> LootEntry(ItemType.CHALK_TAPE, rng.nextInt(1, 3))
            }
            zone == com.backrooms.vhs.world.Level1Zone.CORRIDORS -> when {
                p < 28 -> LootEntry(ItemType.CHALK_TAPE, rng.nextInt(1, 3))
                p < 50 -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                p < 68 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3))
                p < 82 -> LootEntry(ItemType.EMPTY_CAN, 1)
                p < 93 -> LootEntry(ItemType.BATTERY_CELL, 1)
                else -> LootEntry(ItemType.FLARE, 1)
            }
            else -> when {
                p < 24 -> LootEntry(ItemType.WOOD_PLANK, rng.nextInt(1, 3))
                p < 46 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(1, 3))
                p < 66 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                p < 82 -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                else -> LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 2))
            }
        }
        rewards.add(primary)

        // Secondary / floor-scaled rare roll (Basement -1 strongly favors high-tier electronics, tools & VHS)
        val b = rng.nextInt(100)
        if (isBasement) {
            when {
                b < 18 -> rewards.add(LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 3)))
                b < 34 -> rewards.add(LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3)))
                b < 48 -> rewards.add(LootEntry(ItemType.CHEM_TUBE, rng.nextInt(1, 3)))
                b < 58 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(40, 95).toFloat()))
                b < 67 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1, batteryPct = 100f))
                b < 75 -> rewards.add(LootEntry(ItemType.VHS_TAPE, 1))
                b < 83 -> rewards.add(LootEntry(ItemType.FLARE, 1))
                b < 89 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
            }
        } else {
            val bonusCutoff = if (isMezzanine) 54 else 64
            if (b < bonusCutoff) {
                when (rng.nextInt(8)) {
                    0 -> rewards.add(LootEntry(ItemType.ALMOND_WATER, 1))
                    1 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
                    2 -> rewards.add(LootEntry(ItemType.FLARE, 1))
                    3 -> rewards.add(LootEntry(ItemType.BANDAGE, 1))
                    4 -> rewards.add(LootEntry(ItemType.EMPTY_CAN, 1))
                    5 -> rewards.add(LootEntry(ItemType.WOOD_PLANK, rng.nextInt(1, 3)))
                    6 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1, batteryPct = 100f))
                    else -> rewards.add(LootEntry(ItemType.WALKIE_RADIO, 1))
                }
            }
        }

        val lore = if (rng.nextInt(100) < 6) level1LoreNotes[rng.nextInt(level1LoreNotes.size)] else null
        return ContainerRollResult(entries = rewards, loreNote = lore)
    }

    /**
     * Rolls concrete loot for Level 1 & Level 2 interactive containers (zero MAT/ELC/SUM).
     */
    fun roll(level: LevelType, seedKey: Long): List<LootEntry> {
        val rng = Random(seedKey)
        val rewards = ArrayList<LootEntry>(3)

        when (level) {
            LevelType.LEVEL_0 -> {
                // Fallback direct roll mirrors Level 0 scarcity if ever called without empty check
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 25 -> LootEntry(ItemType.CHALK_TAPE, rng.nextInt(1, 3))
                        p < 50 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                        p < 68 -> LootEntry(ItemType.RAG_CLEAN, 1)
                        p < 82 -> LootEntry(ItemType.EMPTY_CAN, 1)
                        p < 88 -> LootEntry(ItemType.BATTERY_CELL, 1)
                        p < 93 -> LootEntry(ItemType.ALMOND_WATER, 1)
                        p < 97 -> LootEntry(ItemType.BANDAGE, 1)
                        else -> LootEntry(ItemType.OLD_CELL, 1)
                    }
                )
            }

            LevelType.LEVEL_1 -> {
                val p = rng.nextInt(100)
                rewards.add(
                    when {
                        p < 20 -> LootEntry(ItemType.SCRAP_METAL, rng.nextInt(2, 4))
                        p < 36 -> LootEntry(ItemType.WOOD_PLANK, rng.nextInt(1, 3))
                        p < 50 -> LootEntry(ItemType.DUCT_TAPE, rng.nextInt(1, 3))
                        p < 63 -> LootEntry(ItemType.WIRE_PART, rng.nextInt(1, 3))
                        p < 74 -> LootEntry(ItemType.OLD_CELL, rng.nextInt(1, 2))
                        p < 84 -> LootEntry(ItemType.CHEM_TUBE, rng.nextInt(1, 2))
                        p < 92 -> LootEntry(ItemType.RAG_CLEAN, rng.nextInt(1, 3))
                        else -> LootEntry(ItemType.PAPER_SHEET, rng.nextInt(1, 3))
                    }
                )
                val b = rng.nextInt(100)
                when {
                    b < 18 -> rewards.add(LootEntry(ItemType.FLARE, 1))
                    b < 34 -> rewards.add(LootEntry(ItemType.BATTERY_CELL, 1))
                    b < 48 -> rewards.add(LootEntry(ItemType.ALMOND_WATER, 1))
                    b < 58 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1, batteryPct = 100f))
                    b < 66 -> rewards.add(LootEntry(ItemType.EMPTY_CAN, 1))
                    b < 73 -> rewards.add(LootEntry(ItemType.BANDAGE, 1))
                    b < 79 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(30, 90).toFloat()))
                    b < 84 -> rewards.add(LootEntry(ItemType.WALKIE_RADIO, 1))
                    b < 90 -> rewards.add(LootEntry(ItemType.PAPER_SHEET, rng.nextInt(1, 3)))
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
                    b < 74 -> rewards.add(LootEntry(ItemType.EXTINGUISHER, 1, batteryPct = 100f))
                    b < 80 -> rewards.add(LootEntry(ItemType.FLASHLIGHT, 1, batteryPct = rng.nextInt(40, 100).toFloat()))
                    b < 85 -> rewards.add(LootEntry(ItemType.WALKIE_RADIO, 1))
                }
            }
        }
        return rewards
    }
}
