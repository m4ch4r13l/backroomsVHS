package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import kotlin.math.abs

data class ChalkHudSnapshot(
    val active: Boolean = false,
    val selectedSticker: ChalkStickerKind = ChalkStickerKind.ARROW,
    val selectedColor: ChalkColorKind = ChalkColorKind.YELLOW,
    val customText: String = "",
    val rotDeg: Float = 0f,
    val previewValid: Boolean = false,
    val onWall: Boolean = false,
    val surfaceLabel: String = "Apunta a suelo o pared",
    val chalkCount: Int = 0
)

/**
 * Manages interactive placement mode for `chalk_tape` (Tiza / Cinta):
 * - 6 preset stickers + custom short text phrase (up to 22 chars)
 * - 3 quick colors (white, yellow, red)
 * - Raycasts against both floor plane and vertical wall colliders, computing exact surface normal
 *   and applying a +0.015m normal offset to prevent z-fighting.
 * - Stays active after placing a mark so the player can chain route marks until Cancel or 0 count.
 */
class ChalkStickerModeManager {
    @Volatile
    var active: Boolean = false
        private set

    @Volatile
    var selectedSticker: ChalkStickerKind = ChalkStickerKind.ARROW
        private set

    @Volatile
    var selectedColor: ChalkColorKind = ChalkColorKind.YELLOW
        private set

    @Volatile
    var customText: String = ""
        private set

    @Volatile
    var rotDeg: Float = 0f
        private set

    @Volatile
    var previewValid: Boolean = false
        private set

    @Volatile
    var previewX: Float = 0f
        private set

    @Volatile
    var previewY: Float = 0.015f
        private set

    @Volatile
    var previewZ: Float = 0f
        private set

    @Volatile
    var previewNx: Float = 0f
        private set

    @Volatile
    var previewNy: Float = 1f
        private set

    @Volatile
    var previewNz: Float = 0f
        private set

    @Volatile
    var previewOnWall: Boolean = false
        private set

    @Volatile
    var previewSurfaceLabel: String = "Apunta a suelo o pared"
        private set

    fun enter() {
        active = true
    }

    fun exit() {
        active = false
        previewValid = false
    }

    fun toggle() {
        if (active) exit() else enter()
    }

    fun selectSticker(kind: ChalkStickerKind) {
        selectedSticker = kind
    }

    fun selectColor(color: ChalkColorKind) {
        selectedColor = color
    }

    fun setCustomText(raw: String) {
        val clean = raw.replace('\n', ' ').replace('\r', ' ').trim().take(22)
        customText = clean
        if (clean.isNotEmpty()) {
            selectedSticker = ChalkStickerKind.TEXT
        }
    }

    fun rotateBy(deltaDeg: Float = 45f) {
        var next = (rotDeg + deltaDeg) % 360f
        if (next < 0f) next += 360f
        rotDeg = next
    }

    /**
     * Raycasts from camera eye along normalized [dx, dy, dz] against the floor plane and
     * vertical faces of nearby wall colliders.
     */
    fun updatePreview(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        dx: Float,
        dy: Float,
        dz: Float,
        wallColliders: List<AABB>,
        floorY: Float = 0f
    ) {
        if (!active) {
            previewValid = false
            return
        }

        val minDist = 0.45f
        val maxDist = 4.6f
        var bestT = maxDist + 1f
        var hitX = 0f
        var hitY = floorY
        var hitZ = 0f
        var hitNx = 0f
        var hitNy = 1f
        var hitNz = 0f
        var hitOnWall = false

        // 1. Floor plane intersection (y = floorY)
        if (dy < -0.05f) {
            val tFloor = (floorY - eyeY) / dy
            if (tFloor in minDist..maxDist) {
                bestT = tFloor
                hitX = eyeX + dx * tFloor
                hitY = floorY
                hitZ = eyeZ + dz * tFloor
                hitNx = 0f
                hitNy = 1f
                hitNz = 0f
                hitOnWall = false
            }
        }

        // 2. Vertical wall collider intersections (slab method with hit face normal)
        val wallMinY = floorY + 0.30f
        val wallMaxY = floorY + 2.65f
        for (i in wallColliders.indices) {
            val box = wallColliders[i]
            // Ignore short props/curbs: require wall-like height
            if (box.maxY - box.minY < 1.35f) continue

            var tMin = 0f
            var tMax = bestT.coerceAtMost(maxDist)
            var hitFaceNx = 0f
            var hitFaceNy = 0f
            var hitFaceNz = 0f

            // X slab
            if (abs(dx) < 1e-6f) {
                if (eyeX < box.minX || eyeX > box.maxX) continue
            } else {
                val inv = 1f / dx
                var t1 = (box.minX - eyeX) * inv
                var t2 = (box.maxX - eyeX) * inv
                var faceN = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    faceN = 1f
                }
                if (t1 > tMin) {
                    tMin = t1
                    hitFaceNx = faceN; hitFaceNy = 0f; hitFaceNz = 0f
                }
                if (t2 < tMax) tMax = t2
                if (tMin > tMax) continue
            }

            // Y slab
            if (abs(dy) < 1e-6f) {
                if (eyeY < box.minY || eyeY > box.maxY) continue
            } else {
                val inv = 1f / dy
                var t1 = (box.minY - eyeY) * inv
                var t2 = (box.maxY - eyeY) * inv
                var faceN = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    faceN = 1f
                }
                if (t1 > tMin) {
                    tMin = t1
                    hitFaceNx = 0f; hitFaceNy = faceN; hitFaceNz = 0f
                }
                if (t2 < tMax) tMax = t2
                if (tMin > tMax) continue
            }

            // Z slab
            if (abs(dz) < 1e-6f) {
                if (eyeZ < box.minZ || eyeZ > box.maxZ) continue
            } else {
                val inv = 1f / dz
                var t1 = (box.minZ - eyeZ) * inv
                var t2 = (box.maxZ - eyeZ) * inv
                var faceN = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    faceN = 1f
                }
                if (t1 > tMin) {
                    tMin = t1
                    hitFaceNx = 0f; hitFaceNy = 0f; hitFaceNz = faceN
                }
                if (t2 < tMax) tMax = t2
                if (tMin > tMax) continue
            }

            // Accept only vertical wall faces within reachable distance & eye-level band
            if (tMin in minDist..bestT && abs(hitFaceNy) < 0.5f && (hitFaceNx != 0f || hitFaceNz != 0f)) {
                val hy = eyeY + dy * tMin
                if (hy in wallMinY..wallMaxY) {
                    bestT = tMin
                    hitX = eyeX + dx * tMin
                    hitY = hy
                    hitZ = eyeZ + dz * tMin
                    hitNx = hitFaceNx
                    hitNy = 0f
                    hitNz = hitFaceNz
                    hitOnWall = true
                }
            }
        }

        if (bestT <= maxDist) {
            val offset = SURFACE_OFFSET
            previewX = hitX + hitNx * offset
            previewY = hitY + hitNy * offset
            previewZ = hitZ + hitNz * offset
            previewNx = hitNx
            previewNy = hitNy
            previewNz = hitNz
            previewOnWall = hitOnWall
            previewValid = if (selectedSticker == ChalkStickerKind.TEXT && customText.isBlank()) {
                previewSurfaceLabel = "Escribe una frase en TEXTO"
                false
            } else {
                previewSurfaceLabel = if (hitOnWall) "PARED · listo" else "SUELO · listo"
                true
            }
        } else {
            previewValid = false
            previewSurfaceLabel = "Acércate a una pared o al suelo"
        }
    }

    fun snapshot(chalkCount: Int): ChalkHudSnapshot {
        return ChalkHudSnapshot(
            active = active,
            selectedSticker = selectedSticker,
            selectedColor = selectedColor,
            customText = customText,
            rotDeg = rotDeg,
            previewValid = previewValid,
            onWall = previewOnWall,
            surfaceLabel = previewSurfaceLabel,
            chalkCount = chalkCount
        )
    }

    companion object {
        const val SURFACE_OFFSET = 0.022f
    }
}
