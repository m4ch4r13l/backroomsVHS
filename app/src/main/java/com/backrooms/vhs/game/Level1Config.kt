package com.backrooms.vhs.game

import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.Level1PowerState
import kotlin.random.Random

/**
 * Centralized balance & tuning parameters for Level 1 (Habitable Zone).
 * Covers 3-floor profiles (-1, 0, +1), power/blackout cycle, puddle acoustics,
 * SAFE zones, barricade durability, Level 2 future exit hook, and global Online constants.
 */
object LEVEL1_CONFIG {

    data class FloorBalance(
        val floor: Int,
        val puddleProb: Float,
        val entityMult: Float,
        val traderOutpostProb: Double,
        val emptyChance: Double,
        val maxEntitiesPerSector: Int,
        val lightOnDurationMult: Float
    )

    val FLOOR_MEZZANINE = FloorBalance(
        floor = 1,
        puddleProb = 0.25f,
        entityMult = 0.72f,
        traderOutpostProb = 0.065,
        emptyChance = 0.45,
        maxEntitiesPerSector = 2,
        lightOnDurationMult = 1.0f
    )

    val FLOOR_MAIN = FloorBalance(
        floor = 0,
        puddleProb = 0.65f,
        entityMult = 1.00f,
        traderOutpostProb = 0.045,
        emptyChance = 0.40,
        maxEntitiesPerSector = 3,
        lightOnDurationMult = 1.0f
    )

    val FLOOR_BASEMENT = FloorBalance(
        floor = -1,
        puddleProb = 0.88f,
        entityMult = 1.45f,
        traderOutpostProb = 0.020,
        emptyChance = 0.30,
        maxEntitiesPerSector = 4,
        lightOnDurationMult = 0.80f // -20% LIGHT_ON duration on floor -1
    )

    fun forFloor(floor: Int): FloorBalance = when {
        floor <= -1 -> FLOOR_BASEMENT
        floor >= 1 -> FLOOR_MEZZANINE
        else -> FLOOR_MAIN
    }

    // Power cycle durations (seconds)
    const val LIGHT_ON_MIN_SEC = 300f   // 5 min
    const val LIGHT_ON_MAX_SEC = 480f   // 8 min
    const val FLICKER_MIN_SEC = 40f
    const val FLICKER_MAX_SEC = 60f
    const val BLACKOUT_MIN_SEC = 120f   // 2 min
    const val BLACKOUT_MAX_SEC = 210f   // 3.5 min

    fun rollPowerPhaseDuration(state: Level1PowerState, floor: Int, rng: Random = Random): Float {
        val fb = forFloor(floor)
        return when (state) {
            Level1PowerState.LIGHT_ON ->
                (LIGHT_ON_MIN_SEC + rng.nextFloat() * (LIGHT_ON_MAX_SEC - LIGHT_ON_MIN_SEC)) * fb.lightOnDurationMult
            Level1PowerState.FLICKER ->
                FLICKER_MIN_SEC + rng.nextFloat() * (FLICKER_MAX_SEC - FLICKER_MIN_SEC)
            Level1PowerState.BLACKOUT ->
                BLACKOUT_MIN_SEC + rng.nextFloat() * (BLACKOUT_MAX_SEC - BLACKOUT_MIN_SEC)
        }
    }

    // Puddle acoustics & movement impact
    const val PUDDLE_WALK_SPEED_MULT = 0.935f  // ~6.5% slow while walking in puddle
    const val STEALTH_DRY_RADIUS = 2.5f
    const val STEALTH_PUDDLE_RADIUS = 3.5f
    const val WALK_DRY_RADIUS = 8.0f
    const val WALK_PUDDLE_RADIUS = 13.0f
    const val SPRINT_DRY_RADIUS = 18.0f
    const val SPRINT_PUDDLE_RADIUS = 24.0f
    const val DISMANTLE_RADIUS = 22.0f
    const val EMPTY_CAN_RADIUS = 29.0f

    // Refuge & SAFE zones
    const val STABLE_LAMP_SAFE_RADIUS = 7.5f       // 6-8 m around lit stable_lamp
    const val TRADER_OUTPOST_SAFE_RADIUS = 9.5f    // 8-10 m passive SAFE around trader_outpost
    const val STAIR_EXCLUSION_RADIUS = 10.0f
    const val ARRIVAL_SAFE_RING_CHUNKS = 2         // dist < 2 chunks around (0,0) on floor 0 (passive Faceling only)

    // Structures & durability
    const val BARRICADE_MAX_HP = 100f
    const val BARRICADE_SKIN_STEALER_HIT_DMG = 28f
    const val SKIN_STEALER_DOOR_BREAK_SEC = 5.0f   // 4-6 s forced entry
    const val CRT_MAP_REVEAL_CHUNKS = 3            // 3-4 chunks around crt_desk

    // Future Level 2 exit hook
    const val GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE = 100
    const val LEVEL2_HOOK_MIN_CHUNKS_LOCAL = 8
}

/**
 * Centralized AI parameters for the 4 Level 1 entities (Faceling, Skin-Stealer, Hound, Smiler).
 */
object ENTITY_CONFIG_L1 {
    // Spawn cadence & spatial bounds
    const val SPAWN_EVAL_LIGHT_MIN_SEC = 30f
    const val SPAWN_EVAL_LIGHT_MAX_SEC = 40f
    const val SPAWN_EVAL_BLACKOUT_MIN_SEC = 18f
    const val SPAWN_EVAL_BLACKOUT_MAX_SEC = 25f
    const val SOLO_MAX_ACTIVE_NEAR = 3
    const val SOLO_ACTIVE_RADIUS = 52f
    const val SPAWN_DIST_MIN = 22f
    const val SPAWN_DIST_MAX = 38f
    const val DESPAWN_DIST = 68f
    const val DESPAWN_TIMEOUT_SEC = 30f

    // Faceling (Neutral / Ambient)
    const val FACELING_WANDER_SPEED = 1.6f
    const val FACELING_FLEE_SPEED = 3.8f
    const val FACELING_STARE_RANGE = 8.0f
    const val FACELING_STARE_MIN_SEC = 3.0f
    const val FACELING_STARE_MAX_SEC = 6.0f
    const val FACELING_FLEE_DURATION_SEC = 7.0f
    const val FACELING_SPRINT_SCARE_DIST = 2.1f

    // Skin-Stealer (Ambush / Mimic)
    const val SKIN_PATROL_SPEED = 2.0f
    const val SKIN_STALK_SPEED = 2.6f
    const val SKIN_CHASE_SPEED = 4.35f
    const val SKIN_BLINDED_SPEED = 1.0f
    const val SKIN_STALK_DETECT_MIN = 8.0f
    const val SKIN_STALK_DETECT_MAX = 16.0f
    const val SKIN_AMBUSH_TRIGGER_DIST = 7.2f
    const val SKIN_STALK_GIVEUP_SEC = 10.0f
    const val SKIN_CHASE_NO_LOS_SEC = 6.0f
    const val SKIN_EXTINGUISHER_BLIND_SEC = 5.0f
    const val SKIN_ATTACK_RANGE = 1.55f
    const val SKIN_ATTACK_DAMAGE = 58f
    const val SKIN_ATTACK_COOLDOWN_SEC = 1.55f

    // Hound (Fast Auditory Hunter)
    const val HOUND_HEARING_MULT = 1.25f            // +25% hearing radius
    const val HOUND_PROWL_SPEED = 2.5f
    const val HOUND_INVESTIGATE_SPEED = 3.6f
    const val HOUND_CHASE_SPEED = 5.1f
    const val HOUND_STUNNED_SPEED = 0.5f
    const val HOUND_LOS_LIT = 10.0f
    const val HOUND_LOS_DARK = 6.0f
    const val HOUND_SNIFF_SEC = 3.5f
    const val HOUND_CHASE_NO_LOS_SEC = 4.5f
    const val HOUND_FLASHLIGHT_STUN_HOLD_SEC = 1.5f
    const val HOUND_FLASHLIGHT_STUN_DUR_SEC = 4.0f
    const val HOUND_EXTINGUISHER_STUN_DUR_SEC = 5.0f
    const val HOUND_FLARE_STUN_DIST = 5.0f
    const val HOUND_ATTACK_RANGE = 1.45f
    const val HOUND_ATTACK_DAMAGE = 42f
    const val HOUND_ATTACK_COOLDOWN_SEC = 1.20f

    // Smiler (Darkness / BLACKOUT Predator)
    const val SMILER_TRACK_SPEED = 1.6f
    const val SMILER_CHASE_SPEED = 4.95f
    const val SMILER_REPELLED_SPEED = 2.2f
    const val SMILER_LIGHT_TRACK_RANGE = 15.0f
    const val SMILER_DARK_RUSH_RANGE = 5.0f
    const val SMILER_TRACK_RUSH_SEC = 2.5f
    const val SMILER_CHASE_NO_LOS_SEC = 5.0f
    const val SMILER_WARM_LIGHT_REPEL_DIST = 4.5f
    const val SMILER_EXTINGUISHER_SLOW_SEC = 3.0f
    const val SMILER_ATTACK_RANGE = 1.50f
    const val SMILER_ATTACK_DAMAGE = 62f
    const val SMILER_ATTACK_COOLDOWN_SEC = 1.40f

    fun pickByPower(roll: Double, powerState: Level1PowerState): Level1EntityKind =
        Level1EntityKind.pickByPower(roll, powerState)
}
