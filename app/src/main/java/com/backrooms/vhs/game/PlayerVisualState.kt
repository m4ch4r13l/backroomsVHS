package com.backrooms.vhs.game

enum class FurniturePosture {
    NONE,
    SITTING,
    LYING
}

/**
 * Replicable visual snapshot for both the local player (1st-person body + viewmodel)
 * and any future online/remote players (3rd-person full avatar).
 *
 * Intentionally decoupled from Android inputs, physics, and local inventory so it can
 * be serialized/synced directly over a network socket in a future multiplayer mode.
 */
data class PlayerVisualState(
    val id: String = "local",
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val isMoving: Boolean = false,
    val isRunning: Boolean = false,
    val isCrouching: Boolean = false,
    val isJumping: Boolean = false,
    val flashlightOn: Boolean = false,
    val equippedItem: ItemType? = null,
    val hurtFlash: Float = 0f,
    val posture: FurniturePosture = FurniturePosture.NONE,
    val seatY: Float = 0f,
    val isDismantling: Boolean = false
) {
    /**
     * Effective item shown in the right hand socket:
     * - Only shows held visuals when an actual item is equipped in the active hotbar slot.
     * - Flashlight emissive lens/flare activates only when FLASHLIGHT is equipped and turned on.
     */
    val showVirtualFlashlight: Boolean
        get() = equippedItem == ItemType.FLASHLIGHT && flashlightOn

    val hasAnyHeldVisual: Boolean
        get() = equippedItem != null
}
