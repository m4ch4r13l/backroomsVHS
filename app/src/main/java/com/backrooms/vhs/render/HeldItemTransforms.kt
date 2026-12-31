package com.backrooms.vhs.render

import com.backrooms.vhs.game.ItemType

/**
 * Local attachment transform applied inside the right forearm's [handSocket] frame.
 *
 * Socket coordinate convention (when the arm points straight forward along camera/world forward):
 *  - +Z = forward (aim direction for flashlight / extinguisher)
 *  - +Y = up
 *  - +X = left, -X = right
 */
data class ItemHoldTransform(
    val scale: Float = 0.40f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val offsetZ: Float = 0f,
    val rotX: Float = 0f,
    val rotY: Float = 0f,
    val rotZ: Float = 0f,
    val tipLocalX: Float = 0f,
    val tipLocalY: Float = 0f,
    val tipLocalZ: Float = 0.22f
)

object HeldItemTransforms {

    val FLASHLIGHT = ItemHoldTransform(
        scale = 0.34f,
        offsetX = 0.015f,
        offsetY = 0.01f,
        offsetZ = 0.165f,
        rotX = -5f,
        rotY = 8f,
        rotZ = 0f,
        tipLocalX = 0f,
        tipLocalY = 0f,
        tipLocalZ = 0.23f
    )

    private val GENERIC_FALLBACK = ItemHoldTransform(
        scale = 0.40f,
        offsetX = 0f,
        offsetY = -0.04f,
        offsetZ = 0.08f,
        rotX = 0f,
        rotY = 0f,
        rotZ = 0f,
        tipLocalX = 0f,
        tipLocalY = 0.12f,
        tipLocalZ = 0.12f
    )

    private val table: Map<ItemType, ItemHoldTransform> = mapOf(
        ItemType.FLASHLIGHT to FLASHLIGHT,
        ItemType.EXTINGUISHER to ItemHoldTransform(
            scale = 0.55f,
            offsetX = 0f,
            offsetY = -0.24f,
            offsetZ = 0.14f,
            rotX = 14f,
            rotY = 0f,
            rotZ = 0f,
            tipLocalX = 0f,
            tipLocalY = 0.64f,
            tipLocalZ = 0.12f
        ),
        ItemType.ALMOND_WATER to ItemHoldTransform(
            scale = 0.35f,
            offsetX = 0f,
            offsetY = -0.04f,
            offsetZ = 0.08f,
            tipLocalY = 0.36f,
            tipLocalZ = 0f
        ),
        ItemType.FLARE to ItemHoldTransform(
            scale = 0.40f,
            offsetX = 0f,
            offsetY = -0.05f,
            offsetZ = 0.09f,
            rotX = 12f,
            tipLocalY = 0.46f,
            tipLocalZ = 0f
        ),
        ItemType.EMPTY_CAN to ItemHoldTransform(
            scale = 0.30f,
            offsetX = 0.02f,
            offsetY = 0.01f,
            offsetZ = 0.08f,
            rotZ = 75f,
            tipLocalY = 0.18f,
            tipLocalZ = 0f
        ),
        ItemType.STABLE_LAMP to ItemHoldTransform(
            scale = 0.40f,
            offsetX = 0f,
            offsetY = -0.02f,
            offsetZ = 0.14f,
            rotX = 6f,
            tipLocalY = 1.38f,
            tipLocalZ = 0f
        ),
        ItemType.CROWBAR to ItemHoldTransform(
            scale = 0.58f,
            offsetX = 0f,
            offsetY = -0.04f,
            offsetZ = 0.10f,
            rotX = 22f,
            tipLocalY = 0.68f,
            tipLocalZ = 0.08f
        ),
        ItemType.CHALK_TAPE to ItemHoldTransform(
            scale = 0.55f,
            offsetX = 0f,
            offsetY = -0.02f,
            offsetZ = 0.08f,
            rotX = 28f,
            tipLocalY = 0.24f,
            tipLocalZ = 0f
        ),
        ItemType.PAPER_SHEET to ItemHoldTransform(
            scale = 0.56f,
            offsetX = 0f,
            offsetY = -0.01f,
            offsetZ = 0.09f,
            rotX = 48f,
            rotY = -8f
        ),
        ItemType.NOTE_ITEM to ItemHoldTransform(
            scale = 0.58f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.10f,
            rotX = 52f,
            rotY = -10f
        ),
        ItemType.BATTERY_CELL to ItemHoldTransform(
            scale = 0.50f,
            offsetX = 0f,
            offsetY = -0.02f,
            offsetZ = 0.08f,
            rotX = 12f
        ),
        ItemType.BANDAGE to ItemHoldTransform(
            scale = 0.55f,
            offsetX = 0f,
            offsetY = -0.01f,
            offsetZ = 0.08f,
            rotX = 10f
        ),
        ItemType.VHS_TAPE to ItemHoldTransform(
            scale = 0.55f,
            offsetX = 0f,
            offsetY = 0.02f,
            offsetZ = 0.09f,
            rotX = 32f
        ),
        ItemType.TAPE_BEACON to ItemHoldTransform(
            scale = 0.42f,
            offsetX = 0f,
            offsetY = -0.02f,
            offsetZ = 0.10f,
            rotX = 8f,
            tipLocalY = 0.36f,
            tipLocalZ = 0f
        ),
        ItemType.BASE_CRATE to ItemHoldTransform(
            scale = 0.26f,
            offsetX = 0f,
            offsetY = -0.06f,
            offsetZ = 0.14f,
            rotX = 10f,
            rotY = 20f
        ),
        ItemType.BARRICADE_HIGH to ItemHoldTransform(
            scale = 0.20f,
            offsetX = 0f,
            offsetY = -0.08f,
            offsetZ = 0.14f,
            rotY = 12f
        ),
        ItemType.CRT_DESK to ItemHoldTransform(
            scale = 0.18f,
            offsetX = 0f,
            offsetY = -0.06f,
            offsetZ = 0.15f,
            rotY = 165f
        ),
        ItemType.CRAFTING_TABLE to ItemHoldTransform(
            scale = 0.19f,
            offsetX = 0f,
            offsetY = -0.06f,
            offsetZ = 0.14f,
            rotY = 18f
        ),
        ItemType.REFUGE_COT to ItemHoldTransform(
            scale = 0.16f,
            offsetX = 0f,
            offsetY = -0.04f,
            offsetZ = 0.16f,
            rotY = 85f
        ),
        ItemType.WALL_MODULAR to ItemHoldTransform(
            scale = 0.18f,
            offsetX = 0f,
            offsetY = -0.10f,
            offsetZ = 0.14f,
            rotY = 18f
        ),
        ItemType.WALL_DOOR to ItemHoldTransform(
            scale = 0.18f,
            offsetX = 0f,
            offsetY = -0.10f,
            offsetZ = 0.14f,
            rotY = 18f
        ),
        ItemType.WALKIE_RADIO to ItemHoldTransform(
            scale = 0.52f,
            offsetX = 0f,
            offsetY = -0.02f,
            offsetZ = 0.10f,
            rotX = 12f,
            rotY = 12f,
            tipLocalX = 0.037f,
            tipLocalY = 0.258f,
            tipLocalZ = 0f
        ),
        ItemType.WOOD_PLANK to ItemHoldTransform(
            scale = 0.52f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.11f,
            rotX = 24f,
            rotY = 16f
        ),
        ItemType.SCRAP_METAL to ItemHoldTransform(
            scale = 0.60f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.10f,
            rotX = 26f,
            rotY = 14f
        ),
        ItemType.DUCT_TAPE to ItemHoldTransform(
            scale = 0.65f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.09f,
            rotX = 34f
        ),
        ItemType.OLD_CELL to ItemHoldTransform(
            scale = 0.65f,
            offsetX = 0f,
            offsetY = -0.01f,
            offsetZ = 0.09f,
            rotX = 14f,
            rotY = 18f
        ),
        ItemType.WIRE_PART to ItemHoldTransform(
            scale = 0.62f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.10f,
            rotX = 28f,
            rotY = 10f
        ),
        ItemType.RAG_CLEAN to ItemHoldTransform(
            scale = 0.62f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.10f,
            rotX = 22f,
            rotY = 12f
        ),
        ItemType.CHEM_TUBE to ItemHoldTransform(
            scale = 0.72f,
            offsetX = 0f,
            offsetY = 0.01f,
            offsetZ = 0.09f,
            rotX = 18f,
            rotY = 25f
        )
    )

    fun get(item: ItemType?, isFlashlight: Boolean): ItemHoldTransform {
        if (isFlashlight || item == ItemType.FLASHLIGHT) return FLASHLIGHT
        if (item == null) return GENERIC_FALLBACK
        return table[item] ?: GENERIC_FALLBACK
    }
}
