package com.backrooms.vhs.world

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Multi-floor visual, fog, puddle, entity, and zone generation profile for Level 1.
 * Exact port of FLOOR_PROFILES from the Three.js reference tester (index.html).
 */
enum class Level1FloorProfile(
    val floor: Int,
    val displayName: String,
    val shortLabel: String,
    val fogR: Float,
    val fogG: Float,
    val fogB: Float,
    val fogDensity: Float,
    val ambientR: Float,
    val ambientG: Float,
    val ambientB: Float,
    val floorTintHex: Int,
    val wallTintHex: Int,
    val puddleProb: Float,
    val entityMult: Float,
    val parkingChance: Float,
    val corridorCutoff: Float,
    val warehouseCutoff: Float,
    val settlementProb: Float,
    val emptyChance: Double
) {
    BASEMENT(
        floor = -1,
        displayName = "Sótano (-1)",
        shortLabel = "P-1",
        fogR = 0.048f,
        fogG = 0.068f,
        fogB = 0.092f,
        fogDensity = 0.070f,
        ambientR = 0.068f,
        ambientG = 0.080f,
        ambientB = 0.098f,
        floorTintHex = 0x48525C,
        wallTintHex = 0x73808C,
        puddleProb = 0.88f,
        entityMult = 1.45f,
        parkingChance = 0.42f,
        corridorCutoff = 0.36f,
        warehouseCutoff = 0.62f,
        settlementProb = 0.020f,
        emptyChance = 0.30
    ),
    MAIN(
        floor = 0,
        displayName = "Principal (0)",
        shortLabel = "P0",
        fogR = 0.088f,
        fogG = 0.114f,
        fogB = 0.144f,
        fogDensity = 0.056f,
        ambientR = 0.092f,
        ambientG = 0.104f,
        ambientB = 0.120f,
        floorTintHex = 0x5C6670,
        wallTintHex = 0x8D9AA8,
        puddleProb = 0.65f,
        entityMult = 1.00f,
        parkingChance = 0.34f,
        corridorCutoff = 0.42f,
        warehouseCutoff = 0.62f,
        settlementProb = 0.045f,
        emptyChance = 0.40
    ),
    MEZZANINE(
        floor = 1,
        displayName = "Entrepiso (+1)",
        shortLabel = "P+1",
        fogR = 0.116f,
        fogG = 0.144f,
        fogB = 0.178f,
        fogDensity = 0.048f,
        ambientR = 0.112f,
        ambientG = 0.124f,
        ambientB = 0.142f,
        floorTintHex = 0x6B7682,
        wallTintHex = 0x9AA8B8,
        puddleProb = 0.25f,
        entityMult = 0.72f,
        parkingChance = 0.22f,
        corridorCutoff = 0.30f,
        warehouseCutoff = 0.58f,
        settlementProb = 0.065f,
        emptyChance = 0.45
    );

    companion object {
        const val FLOOR_STEP_Y = 4.8f
        const val WALL_H = 3.1f
        const val WALL_T = 0.18f
        const val DOOR_W = DoorInstance.DOOR_WIDTH // 1.15m exact match to hinged door leaf
        const val DOOR_H = DoorInstance.DOOR_HEIGHT // 2.16m exact match to hinged door leaf

        fun fromFloor(floor: Int): Level1FloorProfile = when {
            floor <= -1 -> BASEMENT
            floor >= 1 -> MEZZANINE
            else -> MAIN
        }
    }
}

enum class Level1Zone(val id: Int, val displayName: String) {
    PARKING(0, "Estacionamiento"),
    WAREHOUSE(1, "Almacén abierto"),
    CORRIDORS(2, "Pasillos de concreto"),
    SPLIT_3_ROOMS(3, "Chunk 3 habitaciones")
}

enum class Level1PowerState(val label: String) {
    LIGHT_ON("LIGHT_ON"),
    FLICKER("FLICKER"),
    BLACKOUT("BLACKOUT");

    fun next(): Level1PowerState = when (this) {
        LIGHT_ON -> FLICKER
        FLICKER -> BLACKOUT
        BLACKOUT -> LIGHT_ON
    }
}

enum class Level1EntityKind(
    val displayName: String,
    val speedMult: Float,
    val visionRange: Float,
    val chaseAggression: Float,
    val damageMult: Float,
    val r: Float,
    val g: Float,
    val b: Float
) {
    FACELING(
        displayName = "Faceling",
        speedMult = 0.68f,
        visionRange = 11.5f,
        chaseAggression = 0.50f,
        damageMult = 0.65f,
        r = 0.88f, g = 0.91f, b = 0.94f
    ),
    SKIN_STEALER(
        displayName = "Skin-Stealer",
        speedMult = 1.00f,
        visionRange = 16.5f,
        chaseAggression = 0.95f,
        damageMult = 1.00f,
        r = 0.98f, g = 0.44f, b = 0.52f
    ),
    HOUND(
        displayName = "Hound",
        speedMult = 1.28f,
        visionRange = 14.0f,
        chaseAggression = 1.15f,
        damageMult = 0.90f,
        r = 0.98f, g = 0.45f, b = 0.09f
    ),
    SMILER(
        displayName = "Smiler",
        speedMult = 1.16f,
        visionRange = 19.5f,
        chaseAggression = 1.28f,
        damageMult = 1.35f,
        r = 1.00f, g = 1.00f, b = 1.00f
    );

    companion object {
        private val weightsLightOn = listOf(
            FACELING to 0.45,
            SKIN_STEALER to 0.30,
            HOUND to 0.15,
            SMILER to 0.10
        )
        private val weightsFlicker = listOf(
            SKIN_STEALER to 0.35,
            HOUND to 0.25,
            SMILER to 0.25,
            FACELING to 0.15
        )
        private val weightsBlackout = listOf(
            SMILER to 0.45,
            HOUND to 0.35,
            SKIN_STEALER to 0.15,
            FACELING to 0.05
        )

        fun pickByPower(roll: Double, powerState: Level1PowerState): Level1EntityKind {
            val pool = when (powerState) {
                Level1PowerState.LIGHT_ON -> weightsLightOn
                Level1PowerState.FLICKER -> weightsFlicker
                Level1PowerState.BLACKOUT -> weightsBlackout
            }
            var r = roll
            for ((kind, w) in pool) {
                r -= w
                if (r <= 0.0) return kind
            }
            return pool.first().first
        }
    }
}

/**
 * Axis-aligned stairwell cutout rectangle in world coordinates.
 * Because stair rotY is always a multiple of PI/2, the vertical shaft aligns perfectly between floors.
 */
data class StairHoleBounds(
    val minX: Float,
    val minZ: Float,
    val maxX: Float,
    val maxZ: Float
)

/**
 * Symmetric bidirectional stair structure embedded inside a chunk at deterministic (lx, lz, rotY).
 * Connects identical (chunkX, chunkZ) between adjacent floors (-1 <-> 0 or 0 <-> +1).
 * On the lower floor (isUp = true) rotY = baseRot; on the upper floor (isUp = false) rotY = baseRot + PI,
 * so both stairs share the exact same physical stairwell opening and sightline!
 */
data class StairPortal(
    val fromFloor: Int,
    val toFloor: Int,
    val chunkX: Int,
    val chunkZ: Int,
    val localX: Float,
    val localZ: Float,
    val worldX: Float,
    val worldZ: Float,
    val rotY: Float,
    val rampHalfWidth: Float = 1.60f,
    val rampLength: Float = 7.20f
) {
    val isUp: Boolean get() = toFloor > fromFloor

    /**
     * Exact world-space cutout bounds matching the stairwell shaft opening (width=3.5m, len=7.8m).
     */
    fun holeBounds(extraWidthPad: Float = 0.15f, extraLenPad: Float = 0.30f): StairHoleBounds {
        val hw = rampHalfWidth + extraWidthPad
        val hl = rampLength * 0.5f + extraLenPad
        val c = abs(cos(rotY))
        val s = abs(sin(rotY))
        val extX = hw * c + hl * s
        val extZ = hw * s + hl * c
        return StairHoleBounds(worldX - extX, worldZ - extZ, worldX + extX, worldZ + extZ)
    }

    /**
     * Converts world (px, pz) into stair-local coordinates (lx, lz) where:
     * - local Z runs from +rampLength/2 (entry landing) toward -rampLength/2 (transition end).
     * - local X is lateral across the ramp width.
     */
    fun toLocal(px: Float, pz: Float): Pair<Float, Float> {
        val dx = px - worldX
        val dz = pz - worldZ
        val c = cos(-rotY)
        val s = sin(-rotY)
        val lx = dx * c + dz * s
        val lz = -dx * s + dz * c
        return Pair(lx, lz)
    }

    /**
     * Returns world coordinate slightly outside the stair landing so Creative "Ir a escalera"
     * and post-transition arrivals place the player cleanly on the floor slab.
     */
    fun entryWorldPoint(extraBackOffset: Float = 2.0f): Pair<Float, Float> {
        val localZ = rampLength * 0.5f + extraBackOffset
        val c = cos(rotY)
        val s = sin(rotY)
        return Pair(worldX + localZ * s, worldZ + localZ * c)
    }

    /**
     * Evaluates whether the player is walking along the stair ramp and computes exact vertical foot Y.
     * t01 = 0 at entry (+Z), t01 = 1 at destination landing (-Z).
     */
    fun evaluateRamp(px: Float, pz: Float): RampSample {
        val (lx, lz) = toLocal(px, pz)
        val halfLen = rampLength * 0.5f
        val insideWidth = abs(lx) <= rampHalfWidth
        val insideLen = lz in (-halfLen - 0.35f)..(halfLen + 0.35f)
        if (!insideWidth || !insideLen) return RampSample(false, 0f, 0f, false)

        val t01 = ((halfLen - lz) / rampLength).coerceIn(0f, 1f)
        val rampY = if (isUp) {
            t01 * Level1FloorProfile.FLOOR_STEP_Y
        } else {
            -t01 * Level1FloorProfile.FLOOR_STEP_Y
        }
        val atTriggerEnd = t01 >= 0.94f
        return RampSample(true, t01, rampY, atTriggerEnd)
    }
}

data class RampSample(
    val onRamp: Boolean,
    val t01: Float,
    val footY: Float,
    val atTriggerEnd: Boolean
)

data class EntryPortalRef(
    val floor: Int,
    val chunkX: Int,
    val chunkZ: Int
)

data class Level1Npc(
    val id: String,
    val chunkKey: Long,
    val role: String,
    val x: Float,
    val z: Float,
    val floor: Int,
    val rotY: Float,
    val campCenterX: Float = x,
    val campCenterZ: Float = z,
    val seatX: Float = x,
    val seatZ: Float = z,
    val seatYawRad: Float = rotY
) {
    @Volatile var liveX: Float = x
    @Volatile var liveZ: Float = z
    @Volatile var liveYawRad: Float = rotY
}

enum class Level1DecoKind {
    PUDDLE,
    LITTER,
    CAMP_TABLE,
    CAMP_MAT,
    PARK_STRIPE,
    DRIVE_ARROW,
    CURB,
    PILLAR_STRIPED,
    PILLAR_PLAIN,
    RACK,
    PALLET,
    BLUE_CRATE,
    DESK,
    GURNEY,
    CHAIR,
    COT,
    BEACON,
    NPC,
    STAIRCASE,
    CEILING_BEAM,
    CEILING_PIPE,
    BOLLARD,
    TRADER_TARP,
    TRADER_SIGN,
    TRADER_BACKPACK,
    TRADER_BARRICADE,
    LEVEL2_HATCH
}

data class Level1DecoItem(
    val kind: Level1DecoKind,
    val x: Float,
    val y: Float,
    val z: Float,
    val rotY: Float = 0f,
    val sx: Float = 1f,
    val sy: Float = 1f,
    val sz: Float = 1f,
    val isUpStair: Boolean = true
)

data class PuddleRipple(
    val x: Float,
    val z: Float,
    var ageSec: Float = 0f,
    val maxAgeSec: Float = 0.78f,
    val maxRadius: Float = 0.82f
)

/**
 * 4D chunk identifier avoiding any hash collision across levels and Level 1 floors.
 */
data class ChunkKey(
    val levelId: Int,
    val floor: Int,
    val cx: Int,
    val cz: Int
)
