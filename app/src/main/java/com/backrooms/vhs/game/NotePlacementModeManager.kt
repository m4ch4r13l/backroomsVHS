package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import kotlin.math.abs

data class NotePlacementHudSnapshot(
    val active: Boolean = false,
    val draftText: String = "",
    val rotDeg: Float = 0f,
    val previewValid: Boolean = false,
    val surfaceLabel: String = "Apunta a piso, pared o escritorio",
    val noteCount: Int = 0
)

/**
 * Manages 3D ghost-preview placement for writable player notes (`note_item`).
 * Raycasts against:
 * 1) Floor plane (`y = floorY`)
 * 2) Horizontal top surfaces of desks / tables / furniture props
 * 3) Vertical faces of nearby wall colliders
 * Applies a +0.015m normal offset to prevent z-fighting.
 */
class NotePlacementModeManager {
    @Volatile
    var active: Boolean = false
        private set

    @Volatile
    var draftText: String = ""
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
    var previewSurfaceLabel: String = "Apunta a piso, pared o escritorio"
        private set

    fun beginPlacement(rawText: String) {
        val clean = NoteSanitizer.sanitize(rawText)
        if (clean.isBlank()) return
        draftText = clean
        rotDeg = 0f
        active = true
        previewValid = false
    }

    fun exit() {
        active = false
        previewValid = false
    }

    fun rotateBy(deltaDeg: Float = 45f) {
        var next = (rotDeg + deltaDeg) % 360f
        if (next < 0f) next += 360f
        rotDeg = next
    }

    fun updatePreview(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        dx: Float,
        dy: Float,
        dz: Float,
        wallColliders: List<AABB>,
        surfacePropBoxes: List<AABB>,
        floorY: Float = 0f
    ) {
        if (!active || draftText.isBlank()) {
            previewValid = false
            return
        }

        val minDist = 0.35f
        val maxDist = 4.2f
        var bestT = maxDist + 1f
        var hitX = 0f
        var hitY = floorY
        var hitZ = 0f
        var hitNx = 0f
        var hitNy = 1f
        var hitNz = 0f
        var surfaceKind = "SUELO"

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
                surfaceKind = "SUELO"
            }
        }

        // 2. Horizontal top surfaces of desks, crates, cabinets (between 0.35m and 1.45m above floor)
        if (dy < -0.03f) {
            val minTopY = floorY + 0.35f
            val maxTopY = floorY + 1.45f
            for (i in surfacePropBoxes.indices) {
                val box = surfacePropBoxes[i]
                val topY = box.maxY
                if (topY !in minTopY..maxTopY) continue
                // Need enough footprint to hold a paper sheet cleanly
                if ((box.maxX - box.minX) < 0.32f || (box.maxZ - box.minZ) < 0.32f) continue
                val tTop = (topY - eyeY) / dy
                if (tTop !in minDist..bestT) continue
                val hx = eyeX + dx * tTop
                val hz = eyeZ + dz * tTop
                val pad = 0.12f
                if (hx in (box.minX + pad)..(box.maxX - pad) &&
                    hz in (box.minZ + pad)..(box.maxZ - pad)
                ) {
                    bestT = tTop
                    hitX = hx
                    hitY = topY
                    hitZ = hz
                    hitNx = 0f
                    hitNy = 1f
                    hitNz = 0f
                    surfaceKind = "ESCRITORIO"
                }
            }
        }

        // 3. Vertical wall faces (slab intersection)
        val wallMinY = floorY + 0.40f
        val wallMaxY = floorY + 2.50f
        for (i in wallColliders.indices) {
            val box = wallColliders[i]
            if (box.maxY - box.minY < 1.35f) continue

            var tMin = 0f
            var tMax = bestT.coerceAtMost(maxDist)
            var faceNx = 0f
            var faceNy = 0f
            var faceNz = 0f

            // X slab
            if (abs(dx) < 1e-6f) {
                if (eyeX < box.minX || eyeX > box.maxX) continue
            } else {
                val inv = 1f / dx
                var t1 = (box.minX - eyeX) * inv
                var t2 = (box.maxX - eyeX) * inv
                var fn = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    fn = 1f
                }
                if (t1 > tMin) {
                    tMin = t1; faceNx = fn; faceNy = 0f; faceNz = 0f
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
                var fn = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    fn = 1f
                }
                if (t1 > tMin) {
                    tMin = t1; faceNx = 0f; faceNy = fn; faceNz = 0f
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
                var fn = -1f
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                    fn = 1f
                }
                if (t1 > tMin) {
                    tMin = t1; faceNx = 0f; faceNy = 0f; faceNz = fn
                }
                if (t2 < tMax) tMax = t2
                if (tMin > tMax) continue
            }

            if (tMin in minDist..bestT && abs(faceNy) < 0.5f && (faceNx != 0f || faceNz != 0f)) {
                val hy = eyeY + dy * tMin
                if (hy in wallMinY..wallMaxY) {
                    bestT = tMin
                    hitX = eyeX + dx * tMin
                    hitY = hy
                    hitZ = eyeZ + dz * tMin
                    hitNx = faceNx
                    hitNy = 0f
                    hitNz = faceNz
                    surfaceKind = "PARED"
                }
            }
        }

        if (bestT <= maxDist) {
            previewX = hitX + hitNx * SURFACE_OFFSET
            previewY = hitY + hitNy * SURFACE_OFFSET
            previewZ = hitZ + hitNz * SURFACE_OFFSET
            previewNx = hitNx
            previewNy = hitNy
            previewNz = hitNz
            previewValid = true
            previewSurfaceLabel = "$surfaceKind · listo"
        } else {
            previewValid = false
            previewSurfaceLabel = "Acércate a piso, pared o escritorio"
        }
    }

    fun snapshot(noteCount: Int): NotePlacementHudSnapshot {
        return NotePlacementHudSnapshot(
            active = active,
            draftText = draftText,
            rotDeg = rotDeg,
            previewValid = previewValid,
            surfaceLabel = previewSurfaceLabel,
            noteCount = noteCount
        )
    }

    companion object {
        const val SURFACE_OFFSET = 0.022f
    }
}
