package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin

data class BuildHudSnapshot(
    val active: Boolean = false,
    val selectedItem: ItemType? = null,
    val propType: PropType? = null,
    val snapEnabled: Boolean = true,
    val rotationDeg: Float = 0f,
    val isValid: Boolean = false,
    val statusText: String = "",
    val dismantleTargetLabel: String? = null
)

/**
 * Manages Fallout 4 / Project Zomboid-style BUILD_MODE placement, raycasting (1.2–5.0m),
 * grid/edge snapping (90° cell edges for walls/doors/barricades, 0.25m for furniture),
 * manual rotation (90° / 45°), AABB collision validation, and amber dismantle targeting.
 */
class BuildModeManager {

    @Volatile var active: Boolean = false
        private set
    @Volatile var selectedItem: ItemType? = null
        private set
    @Volatile var selectedSlotIndex: Int = -1
        private set
    @Volatile var snapEnabled: Boolean = true
    @Volatile var rotationDeg: Float = 0f

    // Live computed preview transform (updated on GL thread every frame)
    @Volatile var previewX: Float = 0f
        private set
    @Volatile var previewZ: Float = 0f
        private set
    @Volatile var previewRotYDeg: Float = 0f
        private set
    @Volatile var previewAlongX: Boolean = true
        private set
    @Volatile var previewValid: Boolean = false
        private set
    @Volatile var previewStatus: String = "LISTO"
        private set
    @Volatile var targetDismantleProp: WorldProp? = null
        private set

    fun enter(item: ItemType, slotIndex: Int) {
        if (!item.isPlaceable) return
        val prop = itemToPropType(item) ?: return
        active = true
        selectedItem = item
        selectedSlotIndex = slotIndex
        // Keep clean starting rotation aligned to build type
        rotationDeg = if (isWallAligned(prop)) 0f else 0f
        previewValid = false
        targetDismantleProp = null
    }

    fun exit() {
        active = false
        selectedItem = null
        selectedSlotIndex = -1
        targetDismantleProp = null
        previewValid = false
    }

    fun toggleSnap() {
        snapEnabled = !snapEnabled
    }

    fun rotateLeft() {
        val step = stepDegForCurrent()
        rotationDeg = normalizeDeg(rotationDeg + step)
    }

    fun rotateRight() {
        val step = stepDegForCurrent()
        rotationDeg = normalizeDeg(rotationDeg - step)
    }

    private fun stepDegForCurrent(): Float {
        val p = selectedItem?.let(::itemToPropType) ?: return 45f
        return if (isWallAligned(p)) 90f else 45f
    }

    fun currentPropType(): PropType? = selectedItem?.let(::itemToPropType)

    fun toHudSnapshot(): BuildHudSnapshot {
        return BuildHudSnapshot(
            active = active,
            selectedItem = selectedItem,
            propType = currentPropType(),
            snapEnabled = snapEnabled,
            rotationDeg = previewRotYDeg,
            isValid = previewValid,
            statusText = previewStatus,
            dismantleTargetLabel = targetDismantleProp?.label
        )
    }

    /**
     * Updates ghost preview transform and validity from the camera ray (1.2m – 5.0m range).
     */
    fun updatePreview(
        camX: Float, camY: Float, camZ: Float,
        dirX: Float, dirY: Float, dirZ: Float,
        playerX: Float, playerZ: Float,
        hasItemAvailable: Boolean,
        colliders: List<AABB>,
        nearbyPlayerProps: List<WorldProp>,
        aimedProp: WorldProp?
    ) {
        if (!active) return
        val item = selectedItem ?: return
        val propType = itemToPropType(item) ?: return

        // Detect if player is aiming directly at an existing player-built structure to dismantle
        val dismTarget = aimedProp?.takeIf {
            it.isPlayerStructure && it.type != PropType.CORPSE_BACKPACK && it.type != PropType.DROPPED_ITEM
        } ?: nearbyPlayerProps.firstOrNull { p ->
            p.isPlayerStructure && p.type != PropType.CORPSE_BACKPACK && p.type != PropType.DROPPED_ITEM &&
                dist2D(camX, camZ, p.aabb.centerX, p.aabb.centerZ) < 4.5f &&
                isAimingNear(camX, camZ, dirX, dirZ, p.aabb.centerX, p.aabb.centerZ, 0.55f)
        }
        targetDismantleProp = dismTarget

        // Project camera ray to floor plane y = 0, clamped between 1.2m and 5.0m
        val horizLen = kotlin.math.sqrt(dirX * dirX + dirZ * dirZ).coerceAtLeast(0.001f)
        val hfx = dirX / horizLen
        val hfz = dirZ / horizLen
        val hitDist = if (dirY < -0.08f) {
            (-camY / dirY).coerceIn(1.2f, 5.0f)
        } else {
            3.2f
        }
        val rawX = camX + hfx * hitDist
        val rawZ = camZ + hfz * hitDist

        val wallAligned = isWallAligned(propType)
        val cs = Chunk.CELL_SIZE

        if (snapEnabled) {
            if (wallAligned) {
                // Snap cleanly to the nearest cell grid edge (0° along X or 90° along Z)
                val gxF = rawX / cs
                val gzF = rawZ / cs
                val fracX = abs(gxF - round(gxF))
                val fracZ = abs(gzF - round(gzF))
                if (fracZ < fracX) {
                    // Horizontal wall (along X, sitting on Z = integer * cs)
                    previewAlongX = true
                    previewRotYDeg = if (rotationDeg == 180f || rotationDeg == 90f) 180f else 0f
                    previewX = (floor(gxF) + 0.5f) * cs
                    previewZ = round(gzF) * cs
                } else {
                    // Vertical wall (along Z, sitting on X = integer * cs)
                    previewAlongX = false
                    previewRotYDeg = if (rotationDeg == 270f || rotationDeg == 180f) 270f else 90f
                    previewX = round(gxF) * cs
                    previewZ = (floor(gzF) + 0.5f) * cs
                }
            } else {
                // Snap furniture / containers to 0.25m increments
                previewX = round(rawX * 4f) / 4f
                previewZ = round(rawZ * 4f) / 4f
                previewRotYDeg = rotationDeg
                previewAlongX = (abs(sin(Math.toRadians(previewRotYDeg.toDouble()))) < 0.707)
            }
        } else {
            previewX = rawX
            previewZ = rawZ
            previewRotYDeg = rotationDeg
            previewAlongX = (abs(sin(Math.toRadians(previewRotYDeg.toDouble()))) < 0.707)
        }

        // Validate collision & materials
        if (!hasItemAvailable) {
            previewValid = false
            previewStatus = "SIN ITEM"
            return
        }

        val checkBox = computeFootprintAabb(propType, previewX, previewZ, previewAlongX, shrinkTolerance = if (wallAligned) 0.14f else 0.04f)
        val playerBox = AABB.fromCenter(playerX, 0f, playerZ, 0.54f, 1.72f, 0.54f)
        val hitsPlayer = propType != PropType.MAP_BEACON && checkBox.intersectsXZ(playerBox)

        // Allow modular walls / door walls to sit flush with neighboring walls on ends
        val hitsWorld = if (propType == PropType.WALL_PANEL || propType == PropType.DOOR_WALL) {
            val innerBox = if (previewAlongX) {
                AABB.fromCenter(previewX, 0.1f, previewZ, 1.85f, 2.0f, 0.08f)
            } else {
                AABB.fromCenter(previewX, 0.1f, previewZ, 0.08f, 2.0f, 1.85f)
            }
            colliders.any { it.intersects(innerBox) }
        } else {
            colliders.any { it.intersectsXZ(checkBox) && it.maxY > 0.15f }
        }

        if (hitsPlayer || hitsWorld) {
            previewValid = false
            previewStatus = "BLOQUEADO"
        } else {
            previewValid = true
            previewStatus = "LISTO"
        }
    }

    private fun isAimingNear(cx: Float, cz: Float, dx: Float, dz: Float, tx: Float, tz: Float, minCos: Float): Boolean {
        val vx = tx - cx; val vz = tz - cz
        val vLen = kotlin.math.sqrt(vx * vx + vz * vz).coerceAtLeast(0.001f)
        val dLen = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        val dot = (vx / vLen) * (dx / dLen) + (vz / vLen) * (dz / dLen)
        return dot >= minCos
    }

    private fun dist2D(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = bx - ax; val dz = bz - az
        return kotlin.math.sqrt(dx * dx + dz * dz)
    }

    companion object {
        fun isWallAligned(propType: PropType): Boolean = when (propType) {
            PropType.WALL_PANEL, PropType.DOOR_WALL, PropType.WOOD_BARRICADE -> true
            else -> false
        }

        fun normalizeDeg(deg: Float): Float {
            var d = deg % 360f
            if (d < 0f) d += 360f
            return d
        }

        fun itemToPropType(item: ItemType): PropType? = when (item) {
            ItemType.WALL_MODULAR -> PropType.WALL_PANEL
            ItemType.WALL_DOOR -> PropType.DOOR_WALL
            ItemType.BARRICADE_HIGH -> PropType.WOOD_BARRICADE
            ItemType.BASE_CRATE -> PropType.STORAGE_CRATE
            ItemType.REFUGE_COT -> PropType.COT_BED
            ItemType.STABLE_LAMP -> PropType.STABLE_LAMP
            ItemType.CRT_DESK -> PropType.CRT_DESK
            ItemType.CRAFTING_TABLE -> PropType.CRAFTING_BENCH
            ItemType.TAPE_BEACON -> PropType.MAP_BEACON
            else -> null
        }

        fun propToItemType(type: PropType): ItemType? = when (type) {
            PropType.WALL_PANEL -> ItemType.WALL_MODULAR
            PropType.DOOR_WALL -> ItemType.WALL_DOOR
            PropType.WOOD_BARRICADE -> ItemType.BARRICADE_HIGH
            PropType.STORAGE_CRATE -> ItemType.BASE_CRATE
            PropType.COT_BED -> ItemType.REFUGE_COT
            PropType.STABLE_LAMP -> ItemType.STABLE_LAMP
            PropType.CRT_DESK -> ItemType.CRT_DESK
            PropType.CRAFTING_BENCH -> ItemType.CRAFTING_TABLE
            PropType.MAP_BEACON -> ItemType.TAPE_BEACON
            else -> null
        }

        fun computeFootprintAabb(
            type: PropType,
            x: Float,
            z: Float,
            alongX: Boolean,
            shrinkTolerance: Float = 0f
        ): AABB {
            val s = shrinkTolerance.coerceAtLeast(0f)
            return when (type) {
                PropType.WALL_PANEL, PropType.DOOR_WALL -> AABB.fromCenter(
                    x, 0f, z,
                    if (alongX) (Chunk.CELL_SIZE - s).coerceAtLeast(0.4f) else Chunk.WALL_THICKNESS,
                    Level0WallHeight,
                    if (alongX) Chunk.WALL_THICKNESS else (Chunk.CELL_SIZE - s).coerceAtLeast(0.4f)
                )
                PropType.WOOD_BARRICADE -> AABB.fromCenter(
                    x, 0f, z,
                    if (alongX) (1.36f - s).coerceAtLeast(0.4f) else 0.24f,
                    1.32f,
                    if (alongX) 0.24f else (1.36f - s).coerceAtLeast(0.4f)
                )
                PropType.STORAGE_CRATE -> AABB.fromCenter(x, 0f, z, 0.72f - s, 0.66f, 0.68f - s)
                PropType.COT_BED -> AABB.fromCenter(
                    x, 0f, z,
                    if (alongX) 1.85f - s else 0.88f - s,
                    0.62f,
                    if (alongX) 0.88f - s else 1.85f - s
                )
                PropType.STABLE_LAMP -> AABB.fromCenter(x, 0f, z, 0.44f - s, 1.60f, 0.44f - s)
                PropType.CRT_DESK -> AABB.fromCenter(
                    x, 0f, z,
                    if (alongX) 1.32f - s else 0.72f - s,
                    1.22f,
                    if (alongX) 0.72f - s else 1.32f - s
                )
                PropType.CRAFTING_BENCH -> AABB.fromCenter(
                    x, 0f, z,
                    if (alongX) 1.25f - s else 0.68f - s,
                    0.85f,
                    if (alongX) 0.68f - s else 1.25f - s
                )
                PropType.MAP_BEACON -> AABB.fromCenter(x, 0f, z, 0.24f, 0.44f, 0.24f)
                else -> AABB.fromCenter(x, 0f, z, 0.6f, 0.6f, 0.6f)
            }
        }

        const val Level0WallHeight = 2.86f
    }
}
