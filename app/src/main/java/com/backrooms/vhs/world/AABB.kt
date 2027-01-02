package com.backrooms.vhs.world

import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType

data class AABB(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val sizeX: Float get() = maxX - minX
    val sizeY: Float get() = maxY - minY
    val sizeZ: Float get() = maxZ - minZ

    fun intersects(other: AABB): Boolean {
        return minX < other.maxX && maxX > other.minX &&
            minY < other.maxY && maxY > other.minY &&
            minZ < other.maxZ && maxZ > other.minZ
    }

    fun intersectsXZ(other: AABB): Boolean {
        return minX < other.maxX && maxX > other.minX &&
            minZ < other.maxZ && maxZ > other.minZ
    }

    fun expandedXZ(margin: Float): AABB {
        return AABB(minX - margin, minY, minZ - margin, maxX + margin, maxY, maxZ + margin)
    }

    companion object {
        fun fromCenter(cx: Float, bottomY: Float, cz: Float, sx: Float, sy: Float, sz: Float): AABB {
            return AABB(
                minX = cx - sx * 0.5f,
                minY = bottomY,
                minZ = cz - sz * 0.5f,
                maxX = cx + sx * 0.5f,
                maxY = bottomY + sy,
                maxZ = cz + sz * 0.5f
            )
        }
    }
}

enum class PropType {
    WOOD_CRATE,
    SMALL_BOX,
    CARDBOARD_BOX,
    OFFICE_DESK,
    FILING_CABINET,
    METAL_LOCKER,
    METAL_SHELF,
    SUPPLY_SHELF,
    TOOLBOX,
    WOOD_BARRICADE,
    SUPPLY_CACHE,
    BLUE_CRATE,
    RACK,
    PALLET,
    PIPE_VALVE,
    GLITCH_WALL,
    ARMORED_DOOR,
    STABLE_LAMP,
    CRAFTING_BENCH,
    STORAGE_CRATE,
    MAP_BEACON,
    // Interactive gameplay props
    CRT_DESK,
    VHS_TAPE_PICKUP,
    EXTINGUISHER_PICKUP,
    CAN_PICKUP,
    FAKE_DOOR,
    NOCLIP_RELIC,
    CORPSE_BACKPACK,
    DROPPED_ITEM,
    COT_BED,
    WALL_PANEL,
    DOOR_WALL,
    SOFA_SEAT,
    ARMCHAIR_SEAT,
    CHAIR_SEAT,
    NPC_GUIDE
}

data class WorldProp(
    val id: Long,
    val chunkKey: Long,
    val aabb: AABB,
    val type: PropType,
    val label: String,
    val dismantleItem: ItemType? = null,
    val dismantleAmount: Int = 0,
    val secondaryDismantleItem: ItemType? = null,
    val secondaryDismantleAmount: Int = 0,
    val dismantleTime: Float = 1.15f,
    val isSolid: Boolean = true,
    val isDismantlable: Boolean = true,
    val isTransition: Boolean = false,
    val targetLevel: LevelType? = null,
    val alongX: Boolean = true,
    val isPlayerStructure: Boolean = false,
    val structureId: String? = null,
    val isContainer: Boolean = false,
    val containerId: String? = null,
    var isLooted: Boolean = false,
    var isOpened: Boolean = false,
    var isInspectedEmpty: Boolean = false,
    val containerFloor: Int = 0,
    val containerCx: Int = 0,
    val containerCz: Int = 0,
    val containerPropIndex: Int = 0,
    val isHideSpot: Boolean = false,
    val isFakeDoor: Boolean = false,
    val isNoClipRelic: Boolean = false,
    val isCrtDesk: Boolean = false,
    val pickupItem: ItemType? = null,
    val pickupCount: Int = 1,
    val pickupBatteryPct: Float? = null,
    val corpseId: String? = null,
    val isNpcExplorerCorpse: Boolean = false,
    val dropId: String? = null,
    val vhsTapeId: Int = -1,
    var hitPoints: Int = 3,
    var durabilityHp: Float = 100f,
    val maxDurabilityHp: Float = 100f,
    val isLevel2Hook: Boolean = false,
    val l1RoomTag: String = "",
    val persistentPropId: String? = null,
    val rotYDeg: Float = 0f,
    val isDecoHitbox: Boolean = false,
    val isAnomalousFurniture: Boolean = false,
    val seatPosture: FurniturePosture = FurniturePosture.NONE,
    val seatX: Float = aabb.centerX,
    val seatY: Float = 0f,
    val seatZ: Float = aabb.centerZ,
    val seatYawRad: Float = 0f,
    val isNpc: Boolean = false,
    val npcId: String? = null
) {
    /**
     * Unified 3-state visual container index:
     *  0 = CLOSED_FULL / FULL
     *  1 = OPEN_WITH_ITEMS / PARTIAL
     *  2 = OPEN_EMPTY / EMPTY
     */
    fun visualContainerState(): Int = when {
        isInspectedEmpty || isLooted -> 2
        isOpened -> 1
        else -> 0
    }
    val isDamagedBarricade: Boolean
        get() = type == PropType.WOOD_BARRICADE && isPlayerStructure && durabilityHp < maxDurabilityHp - 0.5f

    val displayPrompt: String
        get() = when {
            isTransition -> "TOCA · $label"
            isLevel2Hook -> "TOCA · $label"
            isNpc -> "TOCA · Hablar con Comerciante"
            isDamagedBarricade -> "TOCA · Reparar Barricada (${durabilityHp.toInt()}% · Madera+Cinta)"
            type == PropType.CORPSE_BACKPACK && isNpcExplorerCorpse -> "TOCA · Mochila de explorador"
            type == PropType.CORPSE_BACKPACK -> "TOCA · Saquear mochila"
            type == PropType.DROPPED_ITEM -> "TOCA · Recoger $label"
            isCrtDesk -> "TOCA · Escritorio CRT"
            type == PropType.CRAFTING_BENCH -> "TOCA · Mesa de Crafteo"
            type == PropType.STORAGE_CRATE -> "TOCA · Abrir Caja"
            pickupItem != null -> "TOCA · Recoger $label"
            isFakeDoor -> "TOCA · Forzar puerta"
            isNoClipRelic -> "TOCA · Examinar anomalía"
            seatPosture != FurniturePosture.NONE && isAnomalousFurniture -> "$label (anómalo)"
            seatPosture == FurniturePosture.SITTING -> "TOCA · Sentarse ($label)"
            seatPosture == FurniturePosture.LYING -> "TOCA · Acostarse ($label)"
            isContainer && isInspectedEmpty -> "Vacía"
            isHideSpot && isContainer && !isLooted -> "TOCA · Revisar / Esconderse"
            isContainer && !isLooted -> "TOCA · Abrir $label"
            isHideSpot -> "TOCA · Esconderse ($label)"
            isContainer && isLooted -> "Vacía"
            else -> label
        }
}
