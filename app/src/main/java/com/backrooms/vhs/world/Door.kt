package com.backrooms.vhs.world

/**
 * Interactive hinged door instance positioned inside a DOORWAY frame.
 * Frames stay in the static chunk VBO while the leaf rotates smoothly with a model matrix.
 */
class DoorInstance(
    val id: String,
    val chunkKey: Long,
    val gx: Int,
    val gz: Int,
    val hingeX: Float,
    val hingeZ: Float,
    val horizontal: Boolean,
    val isMetal: Boolean,
    val swingSign: Float,
    val width: Float = DOOR_WIDTH,
    val height: Float = DOOR_HEIGHT,
    var isOpen: Boolean,
    var openAngleRad: Float,
    var targetAngleRad: Float,
    var breakHitsLeft: Int = 2
) {
    /**
     * Returns the dynamic solid collision AABB for player and entity blocking.
     * When open (>= 0.55 rad), the leaf rotates out of the doorway opening.
     */
    fun getSolidAabb(): AABB {
        val halfT = 0.055f
        return if (openAngleRad < 0.55f) {
            if (horizontal) {
                AABB(hingeX, 0f, hingeZ - halfT, hingeX + width, height, hingeZ + halfT)
            } else {
                AABB(hingeX - halfT, 0f, hingeZ, hingeX + halfT, height, hingeZ + width)
            }
        } else {
            // Leaf swung perpendicular to the doorway, leaving the opening clear.
            if (horizontal) {
                if (swingSign >= 0f) {
                    AABB(hingeX - halfT, 0f, hingeZ - width, hingeX + halfT, height, hingeZ + halfT)
                } else {
                    AABB(hingeX - halfT, 0f, hingeZ - halfT, hingeX + halfT, height, hingeZ + width)
                }
            } else {
                if (swingSign >= 0f) {
                    AABB(hingeX - halfT, 0f, hingeZ - halfT, hingeX + width, height, hingeZ + halfT)
                } else {
                    AABB(hingeX - width, 0f, hingeZ - halfT, hingeX + halfT, height, hingeZ + halfT)
                }
            }
        }
    }

    /**
     * Slightly thicker bounding box for easy aiming/raycasting with the crosshair.
     */
    fun getRaycastAabb(): AABB {
        val pad = 0.14f
        return if (openAngleRad < 0.55f) {
            if (horizontal) {
                AABB(hingeX - 0.04f, 0f, hingeZ - pad, hingeX + width + 0.04f, height, hingeZ + pad)
            } else {
                AABB(hingeX - pad, 0f, hingeZ - 0.04f, hingeX + pad, height, hingeZ + width + 0.04f)
            }
        } else {
            if (horizontal) {
                if (swingSign >= 0f) {
                    AABB(hingeX - pad, 0f, hingeZ - width, hingeX + pad, height, hingeZ + pad)
                } else {
                    AABB(hingeX - pad, 0f, hingeZ - pad, hingeX + pad, height, hingeZ + width)
                }
            } else {
                if (swingSign >= 0f) {
                    AABB(hingeX - pad, 0f, hingeZ - pad, hingeX + width, height, hingeZ + pad)
                } else {
                    AABB(hingeX - width, 0f, hingeZ - pad, hingeX + pad, height, hingeZ + pad)
                }
            }
        }
    }

    fun toggle() {
        isOpen = !isOpen
        targetAngleRad = if (isOpen) OPEN_ANGLE_RAD else 0f
    }

    fun forceOpen() {
        isOpen = true
        breakHitsLeft = 2
        targetAngleRad = OPEN_ANGLE_RAD
    }

    fun applyOpenState(open: Boolean) {
        isOpen = open
        targetAngleRad = if (open) OPEN_ANGLE_RAD else 0f
    }

    fun stepAnimation(dt: Float) {
        val speed = 5.4f
        val diff = targetAngleRad - openAngleRad
        if (kotlin.math.abs(diff) < 0.005f) {
            openAngleRad = targetAngleRad
            return
        }
        openAngleRad += diff * (speed * dt).coerceAtMost(1.0f)
    }

    fun promptLabel(): String = if (isOpen) "USAR · Cerrar puerta" else "USAR · Abrir puerta"

    companion object {
        const val DOOR_WIDTH = 1.15f
        const val DOOR_HEIGHT = 2.16f
        const val OPEN_ANGLE_RAD = 1.48f // ~85 degrees
        const val AJAR_ANGLE_RAD = 0.68f // ~39 degrees
    }
}
