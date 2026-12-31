package com.backrooms.vhs.game

import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.LevelType
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

enum class HallucinationSilhouetteKind {
    CORRIDOR_STATIC,
    PERIPHERAL_SHADOW
}

data class ActiveHallucinationSilhouette(
    val kind: HallucinationSilhouetteKind,
    val x: Float,
    val z: Float,
    val yawRad: Float,
    var ttlSec: Float,
    var maxTtlSec: Float,
    var fadingOut: Boolean = false,
    var visibility: Float = 1.0f
)

/**
 * 100% client-local Sanity Hallucination controller (zero network messages, zero server state,
 * zero physical damage).
 *
 * Rules:
 * - Cap: at most 1 visual silhouette + 1 audio event active simultaneously.
 * - Safe ring: subtle audio allowed; visual silhouettes ONLY at dist >= 2 chunks from spawn.
 * - Thresholds (0-100):
 *   * 66-100: inactive.
 *   * 45-65 (mild, every 25-45 s): brief false footsteps behind nearby wall.
 *   * 20-44 (medium, every 15-28 s): distant whispers + dark static silhouettes 10-18 m down
 *     straight corridors; fade away at < 6 m or when lit by flashlight or flare.
 *   * 0-19 (severe, every 10-18 s): peripheral shadows that vanish when turning camera, brief
 *     VHS static pulse, distorted echoes near misdirection_trail / fake EXIT marks.
 * - Consuming almond_water (+45 sanity) immediately stops any active hallucination streak.
 */
class SanityHallucinationSystem {

    var activeSilhouette: ActiveHallucinationSilhouette? = null
        private set

    var vhsPulseStrength: Float = 0f
        private set

    private var activeAudioRemainingSec: Float = 0f
    private var nextEventTimerSec: Float = 14f
    private var rng = Random(System.nanoTime())

    fun reset() {
        activeSilhouette = null
        vhsPulseStrength = 0f
        activeAudioRemainingSec = 0f
        nextEventTimerSec = 16f
    }

    /**
     * Immediately halts any active visual/audio hallucination streak (invoked on almond_water use).
     */
    fun onAlmondWaterConsumed(audioEngine: ProceduralAudioEngine) {
        activeSilhouette = null
        vhsPulseStrength = 0f
        activeAudioRemainingSec = 0f
        nextEventTimerSec = 28f
        audioEngine.stopAllHallucinationAudio()
    }

    fun update(
        dt: Float,
        player: PlayerState,
        creativeMode: Boolean,
        chunkManager: ChunkManager,
        losBlockers: List<AABB>,
        thrownFlares: List<ThrownFlare>,
        nearMisdirectionMark: Boolean,
        audioEngine: ProceduralAudioEngine
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        if (vhsPulseStrength > 0f) {
            vhsPulseStrength = (vhsPulseStrength - safeDt * 1.45f).coerceAtLeast(0f)
        }
        if (activeAudioRemainingSec > 0f) {
            activeAudioRemainingSec = (activeAudioRemainingSec - safeDt).coerceAtLeast(0f)
        }

        // Disabled in Creative Mode or outside Level 0 or when sanity >= 66
        if (creativeMode || chunkManager.currentLevel != LevelType.LEVEL_0 || player.sanity >= 66f) {
            if (activeSilhouette != null) {
                activeSilhouette = null
            }
            return
        }

        // Update currently active visual silhouette (max 1)
        val sil = activeSilhouette
        if (sil != null) {
            sil.ttlSec -= safeDt
            val dx = sil.x - player.x
            val dz = sil.z - player.z
            val dist = hypot(dx, dz)

            // Player horizontal forward vector (+X = sin(yaw), -Z = cos(yaw))
            val fx = sin(player.yawRad)
            val fz = -cos(player.yawRad)
            val dirDot = if (dist > 0.01f) (dx * fx + dz * fz) / dist else 1f

            when (sil.kind) {
                HallucinationSilhouetteKind.CORRIDOR_STATIC -> {
                    val litByFlashlight = player.flashlightOn && dist < 17f && dirDot > 0.86f
                    val litByFlare = thrownFlares.any { fl ->
                        hypot(fl.x - sil.x, fl.z - sil.z) < 8.5f
                    }
                    if (dist < 6.0f || litByFlashlight || litByFlare || sil.ttlSec <= 0f) {
                        sil.fadingOut = true
                    }
                }

                HallucinationSilhouetteKind.PERIPHERAL_SHADOW -> {
                    // Vanishes rapidly the instant the player turns the camera toward it
                    if (dirDot > 0.78f || dist < 4.5f || sil.ttlSec <= 0f) {
                        sil.fadingOut = true
                    }
                }
            }

            if (sil.fadingOut) {
                val fadeRate = if (sil.kind == HallucinationSilhouetteKind.PERIPHERAL_SHADOW) 5.5f else 2.2f
                sil.visibility = (sil.visibility - safeDt * fadeRate).coerceAtLeast(0f)
                if (sil.visibility <= 0.02f) {
                    activeSilhouette = null
                }
            } else {
                sil.visibility = (sil.visibility + safeDt * 2.5f).coerceAtMost(1f)
            }
        }

        // Distance from world spawn in chunks (silhouettes require dist >= 2 chunks)
        val cx = Chunk.worldToChunkCoord(player.x)
        val cz = Chunk.worldToChunkCoord(player.z)
        val canSpawnVisual = hypot(cx.toDouble(), cz.toDouble()) >= 2.0

        nextEventTimerSec -= safeDt
        if (nextEventTimerSec > 0f) return

        val sanity = player.sanity
        when {
            // Mild (45-65): every 25-45 s — brief false footsteps behind nearby walls
            sanity >= 45f -> {
                nextEventTimerSec = 25f + rng.nextFloat() * 20f
                if (activeAudioRemainingSec <= 0f) {
                    val side = if (rng.nextBoolean()) 1f else -1f
                    val pan = (side * (0.45f + rng.nextFloat() * 0.45f)).coerceIn(-1f, 1f)
                    val gain = 0.28f + rng.nextFloat() * 0.16f
                    audioEngine.triggerHallucinationFootsteps(pan, gain)
                    activeAudioRemainingSec = 2.6f
                }
            }

            // Medium (20-44): every 15-28 s — distant whispers + static silhouettes 10-18 m down straight corridors
            sanity >= 20f -> {
                nextEventTimerSec = 15f + rng.nextFloat() * 13f
                val tryVisual = canSpawnVisual && activeSilhouette == null && rng.nextFloat() < 0.62f
                if (tryVisual) {
                    val spawned = trySpawnCorridorSilhouette(player, chunkManager, losBlockers)
                    if (spawned) {
                        if (activeAudioRemainingSec <= 0f && rng.nextFloat() < 0.45f) {
                            val pan = computePan(player, activeSilhouette!!.x, activeSilhouette!!.z)
                            audioEngine.triggerHallucinationWhisper(pan, 0.34f)
                            activeAudioRemainingSec = 3.2f
                        }
                        return
                    }
                }
                if (activeAudioRemainingSec <= 0f) {
                    val pan = (rng.nextFloat() * 2f - 1f) * 0.85f
                    if (rng.nextFloat() < 0.65f) {
                        audioEngine.triggerHallucinationWhisper(pan, 0.32f + rng.nextFloat() * 0.16f)
                        activeAudioRemainingSec = 3.2f
                    } else {
                        audioEngine.triggerHallucinationFootsteps(pan, 0.30f)
                        activeAudioRemainingSec = 2.5f
                    }
                }
            }

            // Severe (0-19): every 10-18 s — peripheral shadows, brief VHS pulse, distorted echoes near misdirection/EXIT
            else -> {
                nextEventTimerSec = 10f + rng.nextFloat() * 8f
                val roll = rng.nextFloat()
                if (canSpawnVisual && activeSilhouette == null && roll < 0.55f) {
                    val spawned = trySpawnPeripheralShadow(player, chunkManager) ||
                        trySpawnCorridorSilhouette(player, chunkManager, losBlockers)
                    if (spawned) {
                        vhsPulseStrength = maxOf(vhsPulseStrength, 0.42f)
                    }
                } else {
                    vhsPulseStrength = maxOf(vhsPulseStrength, 0.52f)
                }

                if (activeAudioRemainingSec <= 0f) {
                    val pan = (rng.nextFloat() * 2f - 1f) * 0.9f
                    if (nearMisdirectionMark || roll >= 0.55f) {
                        audioEngine.triggerHallucinationEcho(pan, 0.44f)
                        activeAudioRemainingSec = 2.8f
                    } else {
                        audioEngine.triggerHallucinationWhisper(pan, 0.42f)
                        activeAudioRemainingSec = 3.1f
                    }
                }
            }
        }
    }

    private fun trySpawnCorridorSilhouette(
        player: PlayerState,
        chunkManager: ChunkManager,
        losBlockers: List<AABB>
    ): Boolean {
        val fx = sin(player.yawRad)
        val fz = -cos(player.yawRad)
        for (attempt in 0 until 6) {
            val angleOffset = (rng.nextFloat() - 0.5f) * 0.28f
            val ca = cos(angleOffset)
            val sa = sin(angleOffset)
            val dx = fx * ca - fz * sa
            val dz = fx * sa + fz * ca
            val dist = 10.5f + rng.nextFloat() * 7.5f // 10-18 m down straight corridor
            val sx = player.x + dx * dist
            val sz = player.z + dz * dist
            val cell = chunkManager.getCellGlobal(Chunk.worldToCellCoord(sx), Chunk.worldToCellCoord(sz))
            if (cell == null || cell.roomType == com.backrooms.vhs.world.RoomType.SOLID_VOID) continue
            if (!hasClearCorridorSight(player.x, player.z, sx, sz, losBlockers)) continue
            val facingPlayerYaw = atan2(player.x - sx, player.z - sz)
            activeSilhouette = ActiveHallucinationSilhouette(
                kind = HallucinationSilhouetteKind.CORRIDOR_STATIC,
                x = sx,
                z = sz,
                yawRad = facingPlayerYaw,
                ttlSec = 8.5f,
                maxTtlSec = 8.5f,
                fadingOut = false,
                visibility = 0.2f
            )
            return true
        }
        return false
    }

    private fun trySpawnPeripheralShadow(
        player: PlayerState,
        chunkManager: ChunkManager
    ): Boolean {
        val side = if (rng.nextBoolean()) 1f else -1f
        val offsetRad = side * (0.76f + rng.nextFloat() * 0.30f) // ~44-61 deg peripheral vision
        val fx = sin(player.yawRad + offsetRad)
        val fz = -cos(player.yawRad + offsetRad)
        for (attempt in 0 until 4) {
            val dist = 7.0f + rng.nextFloat() * 5.5f
            val sx = player.x + fx * dist
            val sz = player.z + fz * dist
            val cell = chunkManager.getCellGlobal(Chunk.worldToCellCoord(sx), Chunk.worldToCellCoord(sz))
            if (cell == null || cell.roomType == com.backrooms.vhs.world.RoomType.SOLID_VOID) continue
            val facingYaw = atan2(player.x - sx, player.z - sz)
            activeSilhouette = ActiveHallucinationSilhouette(
                kind = HallucinationSilhouetteKind.PERIPHERAL_SHADOW,
                x = sx,
                z = sz,
                yawRad = facingYaw,
                ttlSec = 4.2f,
                maxTtlSec = 4.2f,
                fadingOut = false,
                visibility = 0.85f
            )
            return true
        }
        return false
    }

    private fun hasClearCorridorSight(
        ax: Float,
        az: Float,
        bx: Float,
        bz: Float,
        blockers: List<AABB>
    ): Boolean {
        val dx = bx - ax
        val dz = bz - az
        val dist = hypot(dx, dz)
        val steps = (dist / 0.6f).toInt().coerceAtLeast(1)
        for (i in 1 until steps) {
            val t = i.toFloat() / steps.toFloat()
            val sx = ax + dx * t
            val sz = az + dz * t
            for (j in blockers.indices) {
                val w = blockers[j]
                if (w.maxY >= 1.4f && sx >= w.minX && sx <= w.maxX && sz >= w.minZ && sz <= w.maxZ) {
                    return false
                }
            }
        }
        return true
    }

    private fun computePan(player: PlayerState, wx: Float, wz: Float): Float {
        val dx = wx - player.x
        val dz = wz - player.z
        val dist = hypot(dx, dz).coerceAtLeast(0.01f)
        val rx = cos(player.yawRad)
        val rz = sin(player.yawRad)
        return ((dx * rx + dz * rz) / dist).coerceIn(-1f, 1f)
    }
}
