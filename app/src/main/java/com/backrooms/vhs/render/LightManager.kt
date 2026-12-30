package com.backrooms.vhs.render

import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.LampNode
import com.backrooms.vhs.world.Level1FloorProfile
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.LevelType
import kotlin.math.abs
import kotlin.math.sin

data class ActiveFlare(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val size: Float,
    val alpha: Float
)

/**
 * Selects up to MAX_LIGHTS (16) nearest active dynamic Point Lights across loaded chunks,
 * modulates flickering fluorescent/anomaly bulbs in real time, and produces additive
 * glow flare descriptors for the billboard pass.
 */
class LightManager {
    val maxLights = 16

    // Packed vec4 uniform arrays: (x, y, z, radius) and (r, g, b, currentIntensity)
    val lightPosRadius = FloatArray(maxLights * 4)
    val lightColorIntensity = FloatArray(maxLights * 4)
    var activeLightCount: Int = 0
        private set

    val activeFlares: MutableList<ActiveFlare> = ArrayList(maxLights)

    private class ScoredLight(val node: LampNode, val distSq: Float, val yOffset: Float, val isLevel1: Boolean)

    private val candidates = ArrayList<ScoredLight>(128)

    fun update(
        playerX: Float,
        playerZ: Float,
        timeSec: Float,
        chunks: Collection<Chunk>,
        extraLamps: List<LampNode> = emptyList(),
        activeFloor: Int = 0,
        powerState: Level1PowerState = Level1PowerState.LIGHT_ON
    ): Float {
        candidates.clear()
        activeFlares.clear()

        for (i in extraLamps.indices) {
            val node = extraLamps[i]
            val dx = node.x - playerX
            val dz = node.z - playerZ
            val dSq = dx * dx + dz * dz
            if (dSq < 42f * 42f) {
                candidates.add(ScoredLight(node, dSq * 0.25f, 0f, false)) // Prioritize player flares in light pool
            }
        }

        for (chunk in chunks) {
            val isL1 = chunk.level == LevelType.LEVEL_1
            val yOff = if (isL1 && chunk.isPortalPreview) {
                (chunk.floor - activeFloor) * Level1FloorProfile.FLOOR_STEP_Y
            } else 0f
            val lamps = chunk.lamps
            val isPreview = isL1 && chunk.isPortalPreview
            for (i in lamps.indices) {
                val node = lamps[i]
                if (isPreview && node.isBeacon && !node.isRedAnomaly) continue
                val dx = node.x - playerX
                val dz = node.z - playerZ
                val dSq = dx * dx + dz * dz
                if (dSq < 42f * 42f) {
                    val sortKey = if (isPreview) dSq + 24f else dSq
                    candidates.add(ScoredLight(node, sortKey, yOff, isL1))
                }
            }
        }

        candidates.sortBy { it.distSq }
        val count = candidates.size.coerceAtMost(maxLights)
        activeLightCount = count

        var nearestFlicker = 1.0f
        for (i in 0 until count) {
            val scored = candidates[i]
            val node = scored.node
            var flicker = if (scored.isLevel1 && !node.isBeacon && !node.isStableRefuge) {
                when (powerState) {
                    Level1PowerState.BLACKOUT -> 0f
                    Level1PowerState.FLICKER -> computeFlicker(node, timeSec) * (if (sin(timeSec * 16f + node.phase) > -0.25f) 0.92f else 0.08f)
                    Level1PowerState.LIGHT_ON -> 1.0f // Strictly steady outside FLICKER event
                }
            } else {
                computeFlicker(node, timeSec)
            }
            if (i == 0) nearestFlicker = flicker

            val effectiveIntensity = node.intensity * flicker
            val base = i * 4
            lightPosRadius[base] = node.x
            lightPosRadius[base + 1] = node.y + scored.yOffset
            lightPosRadius[base + 2] = node.z
            lightPosRadius[base + 3] = node.radius

            lightColorIntensity[base] = node.r
            lightColorIntensity[base + 1] = node.g
            lightColorIntensity[base + 2] = node.b
            lightColorIntensity[base + 3] = effectiveIntensity

            if (effectiveIntensity > 0.08f) {
                val dist = kotlin.math.sqrt(scored.distSq)
                val distBoost = (1.0f + (dist / 18f) * 0.35f).coerceAtMost(1.55f)
                val baseSize = if (node.isBeacon) 0.45f else 0.92f * node.flareScale
                activeFlares.add(
                    ActiveFlare(
                        x = node.x,
                        y = node.y,
                        z = node.z,
                        r = node.r,
                        g = node.g,
                        b = node.b,
                        size = baseSize * distBoost * (0.82f + 0.18f * flicker),
                        alpha = (0.28f * flicker + if (node.isRedAnomaly) 0.10f else if (node.isStableRefuge) 0.06f else 0.0f).coerceIn(0f, 0.50f)
                    )
                )
            }
        }
        return nearestFlicker
    }

    private fun computeFlicker(node: LampNode, timeSec: Float): Float {
        if (node.isStableRefuge || node.speed <= 0.05f) return 1.0f
        val s1 = sin(timeSec * node.speed + node.phase)
        val s2 = sin(timeSec * (node.speed * 2.31f) + node.phase * 1.7f)
        if (node.isBeacon) {
            return 0.65f + 0.35f * s1
        }
        if (node.isRedAnomaly) {
            return if (s1 > 0.2f) 1.0f else 0.22f + abs(s2) * 0.25f
        }
        // Defective fluorescent tube: drops dark briefly!
        return if (s1 > 0.68f && s2 > 0.15f) 0.06f else if (s1 > 0.55f) 0.48f else 1.0f
    }
}
