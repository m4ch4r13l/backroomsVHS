package com.backrooms.vhs.render

import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.LampNode
import com.backrooms.vhs.world.Level1FloorProfile
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.LevelType
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class ActiveFlare(
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f,
    var r: Float = 1f,
    var g: Float = 1f,
    var b: Float = 1f,
    var size: Float = 0.5f,
    var alpha: Float = 0.25f
)

/**
 * Zero-allocation per-frame LightManager.
 * - Selects up to [requestedMaxLights] (4, 6, or 8; hard shader cap MAX_SHADER_LIGHTS = 8)
 *   dynamic Point Lights using view-direction + distance priority so lights ahead in long
 *   corridors and PARKING bays are never pushed out by lights behind the camera.
 * - Applies selection hysteresis + smooth distance fade (smoothstep) + temporal fade-in so
 *   dynamic lights never visibly pop or flicker when walking across range/slot boundaries.
 * - Emits up to [MAX_FLARES] additive halos so distant ceiling lamps, stable lamps, and
 *   outpost beacons remain clearly readable from afar before transitioning into full point lights.
 */
class LightManager {
    companion object {
        const val MAX_SHADER_LIGHTS = 8
        const val MAX_FLARES = 24
        private const val FADE_SLOTS = 24
    }

    val maxLights: Int = MAX_SHADER_LIGHTS

    // Packed vec4 uniform arrays: (x, y, z, radius) and (r, g, b, currentIntensity)
    val lightPosRadius = FloatArray(MAX_SHADER_LIGHTS * 4)
    val lightColorIntensity = FloatArray(MAX_SHADER_LIGHTS * 4)

    var activeLightCount: Int = 0
        private set

    var lastBudgetMaxLights: Int = 6
        private set

    // Pre-allocated flare pool + active count (exposed as list view for callers)
    private val flarePool = Array(MAX_FLARES) { ActiveFlare() }
    val activeFlares: MutableList<ActiveFlare> = ArrayList(MAX_FLARES)

    // Pre-allocated top-K shader point light arrays (zero allocations per frame)
    private val topNodes = arrayOfNulls<LampNode>(MAX_SHADER_LIGHTS)
    private val topScoreSq = FloatArray(MAX_SHADER_LIGHTS)
    private val topActualDistSq = FloatArray(MAX_SHADER_LIGHTS)
    private val topEdgeFade = FloatArray(MAX_SHADER_LIGHTS)
    private val topYOffset = FloatArray(MAX_SHADER_LIGHTS)
    private val topIsLevel1 = BooleanArray(MAX_SHADER_LIGHTS)
    private val topOverrideIntensity = FloatArray(MAX_SHADER_LIGHTS)
    private val topOverrideX = FloatArray(MAX_SHADER_LIGHTS)
    private val topOverrideY = FloatArray(MAX_SHADER_LIGHTS)
    private val topOverrideZ = FloatArray(MAX_SHADER_LIGHTS)
    private var topCount = 0

    // Selection hysteresis: nodes that held a shader light slot on the previous frame
    private val prevSelectedNodes = arrayOfNulls<LampNode>(MAX_SHADER_LIGHTS)
    private var prevSelectedCount = 0

    // Temporal fade-in cache for lamps entering the active shader light set
    private val fadeNodes = arrayOfNulls<LampNode>(FADE_SLOTS)
    private val fadeAlphas = FloatArray(FADE_SLOTS)
    private val fadeStamp = IntArray(FADE_SLOTS)
    private var frameCounter = 0

    // Pre-allocated distant halo candidates (for lamps outside top-K shader lights)
    private val distFlareNodes = arrayOfNulls<LampNode>(MAX_FLARES)
    private val distFlareScore = FloatArray(MAX_FLARES)
    private val distFlareDist = FloatArray(MAX_FLARES)
    private val distFlareYOffset = FloatArray(MAX_FLARES)
    private val distFlareIsLevel1 = BooleanArray(MAX_FLARES)
    private var distFlareCount = 0

    // Reusable sentinel LampNode for dynamic thrown flares (0 allocations per frame)
    private val flareTemplateNode = LampNode(
        x = 0f, y = 0f, z = 0f,
        r = 1.0f, g = 0.34f, b = 0.14f,
        radius = 15.5f, intensity = 1.90f,
        phase = 0f, speed = 0f,
        isRedAnomaly = true, isStableRefuge = false,
        flareScale = 0.76f
    )

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun wasSelectedLastFrame(node: LampNode): Boolean {
        for (i in 0 until prevSelectedCount) {
            if (prevSelectedNodes[i] === node) return true
        }
        return false
    }

    private fun isInCurrentTop(node: LampNode): Boolean {
        for (i in 0 until topCount) {
            if (topNodes[i] === node) return true
        }
        return false
    }

    private fun updateAndGetTemporalAlpha(node: LampNode, dt: Float, instant: Boolean): Float {
        if (instant) return 1f
        var foundIdx = -1
        var oldestIdx = 0
        var oldestStamp = Int.MAX_VALUE
        for (i in 0 until FADE_SLOTS) {
            val existing = fadeNodes[i]
            if (existing === node) {
                foundIdx = i
                break
            }
            if (existing == null) {
                oldestIdx = i
                oldestStamp = Int.MIN_VALUE
            } else if (fadeStamp[i] < oldestStamp) {
                oldestStamp = fadeStamp[i]
                oldestIdx = i
            }
        }
        val ramp = (dt.coerceIn(0.004f, 0.10f) * 3.8f)
        return if (foundIdx >= 0) {
            val next = (fadeAlphas[foundIdx] + ramp).coerceAtMost(1f)
            fadeAlphas[foundIdx] = next
            fadeStamp[foundIdx] = frameCounter
            next
        } else {
            val initial = (0.14f + ramp).coerceAtMost(1f)
            fadeNodes[oldestIdx] = node
            fadeAlphas[oldestIdx] = initial
            fadeStamp[oldestIdx] = frameCounter
            initial
        }
    }

    private fun computeViewPriorityScore(
        node: LampNode,
        dx: Float,
        dz: Float,
        dSq: Float,
        dist: Float,
        camFwdX: Float,
        camFwdZ: Float,
        isPreview: Boolean
    ): Float {
        var score = dSq
        if (dist > 1.2f) {
            val dot = (dx * camFwdX + dz * camFwdZ) / dist
            val dirMult = when {
                dot >= 0.65f -> 0.54f
                dot >= 0.20f -> 0.76f - (dot - 0.20f) * 0.48f
                dot >= -0.15f -> 1.00f
                dist <= 5.2f -> 1.12f // Keep lights right overhead/immediately behind player
                else -> 1.75f + (-dot - 0.15f) * 0.75f
            }
            score *= dirMult
        }
        if (node.isStableRefuge || node.isBeacon || node.isRedAnomaly) {
            score *= 0.68f
        }
        if (isPreview) {
            score += 22f
        }
        if (wasSelectedLastFrame(node)) {
            // Hysteresis prevents lights near the top-K boundary from swapping back and forth
            score *= 0.78f
        }
        return score
    }

    private fun tryInsertCandidate(
        node: LampNode,
        scoreSq: Float,
        actualDistSq: Float,
        edgeFade: Float,
        yOffset: Float,
        isLevel1: Boolean,
        limit: Int,
        overrideIntensity: Float = -1f,
        ox: Float = node.x,
        oy: Float = node.y,
        oz: Float = node.z
    ) {
        if (topCount >= limit && scoreSq >= topScoreSq[limit - 1]) return
        var pos = if (topCount < limit) topCount++ else limit - 1
        while (pos > 0 && scoreSq < topScoreSq[pos - 1]) {
            topNodes[pos] = topNodes[pos - 1]
            topScoreSq[pos] = topScoreSq[pos - 1]
            topActualDistSq[pos] = topActualDistSq[pos - 1]
            topEdgeFade[pos] = topEdgeFade[pos - 1]
            topYOffset[pos] = topYOffset[pos - 1]
            topIsLevel1[pos] = topIsLevel1[pos - 1]
            topOverrideIntensity[pos] = topOverrideIntensity[pos - 1]
            topOverrideX[pos] = topOverrideX[pos - 1]
            topOverrideY[pos] = topOverrideY[pos - 1]
            topOverrideZ[pos] = topOverrideZ[pos - 1]
            pos--
        }
        topNodes[pos] = node
        topScoreSq[pos] = scoreSq
        topActualDistSq[pos] = actualDistSq
        topEdgeFade[pos] = edgeFade
        topYOffset[pos] = yOffset
        topIsLevel1[pos] = isLevel1
        topOverrideIntensity[pos] = overrideIntensity
        topOverrideX[pos] = ox
        topOverrideY[pos] = oy
        topOverrideZ[pos] = oz
    }

    private fun tryInsertDistantFlare(
        node: LampNode,
        scoreSq: Float,
        dist: Float,
        yOffset: Float,
        isLevel1: Boolean
    ) {
        if (distFlareCount >= MAX_FLARES && scoreSq >= distFlareScore[MAX_FLARES - 1]) return
        var pos = if (distFlareCount < MAX_FLARES) distFlareCount++ else MAX_FLARES - 1
        while (pos > 0 && scoreSq < distFlareScore[pos - 1]) {
            distFlareNodes[pos] = distFlareNodes[pos - 1]
            distFlareScore[pos] = distFlareScore[pos - 1]
            distFlareDist[pos] = distFlareDist[pos - 1]
            distFlareYOffset[pos] = distFlareYOffset[pos - 1]
            distFlareIsLevel1[pos] = distFlareIsLevel1[pos - 1]
            pos--
        }
        distFlareNodes[pos] = node
        distFlareScore[pos] = scoreSq
        distFlareDist[pos] = dist
        distFlareYOffset[pos] = yOffset
        distFlareIsLevel1[pos] = isLevel1
    }

    fun update(
        playerX: Float,
        playerZ: Float,
        timeSec: Float,
        chunks: Collection<Chunk>,
        extraLamps: List<LampNode> = emptyList(),
        thrownFlares: List<com.backrooms.vhs.game.ThrownFlare> = emptyList(),
        activeFloor: Int = 0,
        powerState: Level1PowerState = Level1PowerState.LIGHT_ON,
        requestedMaxLights: Int = 6,
        maxVisibleRange: Float = 48f,
        includePortalPreview: Boolean = true,
        camFwdX: Float = 0f,
        camFwdZ: Float = -1f,
        dt: Float = 0.016f
    ): Float {
        frameCounter++
        val limit = requestedMaxLights.coerceIn(1, MAX_SHADER_LIGHTS)
        lastBudgetMaxLights = limit
        topCount = 0
        distFlareCount = 0
        activeFlares.clear()

        // Normalize horizontal camera forward direction
        val fwdLen = sqrt(camFwdX * camFwdX + camFwdZ * camFwdZ)
        val nFwdX = if (fwdLen > 0.001f) camFwdX / fwdLen else 0f
        val nFwdZ = if (fwdLen > 0.001f) camFwdZ / fwdLen else -1f

        val maxRange = maxVisibleRange.coerceIn(20f, 74f)
        val haloMaxRange = maxRange * 1.32f

        for (i in thrownFlares.indices) {
            val fl = thrownFlares[i]
            val dx = fl.x - playerX
            val dz = fl.z - playerZ
            val dSq = dx * dx + dz * dz
            val cutoff = maxRange + 18f
            if (dSq < cutoff * cutoff) {
                val dist = sqrt(dSq.coerceAtLeast(0f))
                val edgeFade = 1f - smoothstep(cutoff * 0.72f, cutoff, dist)
                val pulse = 0.86f + 0.14f * sin(timeSec * 14f + i * 2.1f)
                val fade = (fl.lifeLeft / 5f).coerceIn(0f, 1f)
                tryInsertCandidate(
                    node = flareTemplateNode,
                    scoreSq = dSq * 0.22f,
                    actualDistSq = dSq,
                    edgeFade = edgeFade,
                    yOffset = 0f,
                    isLevel1 = false,
                    limit = limit,
                    overrideIntensity = 1.90f * pulse * fade,
                    ox = fl.x,
                    oy = fl.y + 0.16f,
                    oz = fl.z
                )
            }
        }

        for (i in extraLamps.indices) {
            val node = extraLamps[i]
            val dx = node.x - playerX
            val dz = node.z - playerZ
            val dSq = dx * dx + dz * dz
            val cutoff = maxRange + node.radius * 1.35f + 12f
            if (dSq < cutoff * cutoff) {
                val dist = sqrt(dSq.coerceAtLeast(0f))
                val edgeFade = 1f - smoothstep(cutoff * 0.68f, cutoff, dist)
                val score = computeViewPriorityScore(node, dx, dz, dSq, dist, nFwdX, nFwdZ, false) * 0.35f
                tryInsertCandidate(node, score, dSq, edgeFade, 0f, false, limit)
            }
        }

        val isBlackout = powerState == Level1PowerState.BLACKOUT
        for (chunk in chunks) {
            val isL1 = chunk.level == LevelType.LEVEL_1
            val isPreview = isL1 && chunk.isPortalPreview
            if (isPreview && !includePortalPreview) continue
            val yOff = if (isPreview) {
                (chunk.floor - activeFloor) * Level1FloorProfile.FLOOR_STEP_Y
            } else 0f
            val lamps = chunk.lamps
            for (i in lamps.indices) {
                val node = lamps[i]
                if (isPreview && node.isBeacon && !node.isRedAnomaly) continue
                // In Level 1 BLACKOUT, skip standard ceiling fluorescents entirely on CPU
                if (isL1 && isBlackout && !node.isBeacon && !node.isStableRefuge) continue
                val dx = node.x - playerX
                val dz = node.z - playerZ
                val dSq = dx * dx + dz * dz
                val landmarkBonus = if (node.isBeacon || node.isStableRefuge || node.isRedAnomaly) 16f else 0f
                val cutoff = maxRange + node.radius * 1.35f + landmarkBonus
                val haloCutoff = haloMaxRange + landmarkBonus
                if (dSq < haloCutoff * haloCutoff) {
                    val dist = sqrt(dSq.coerceAtLeast(0f))
                    val score = computeViewPriorityScore(node, dx, dz, dSq, dist, nFwdX, nFwdZ, isPreview)
                    if (dSq < cutoff * cutoff) {
                        val fadeStart = cutoff * 0.64f
                        val edgeFade = 1f - smoothstep(fadeStart, cutoff, dist)
                        tryInsertCandidate(node, score, dSq, edgeFade, yOff, isL1, limit)
                    }
                    // Keep visible distant lamps in the halo candidate list (prefer lamps in front)
                    val dot = if (dist > 0.8f) (dx * nFwdX + dz * nFwdZ) / dist else 1f
                    if (dot > -0.25f || dist < 6f) {
                        tryInsertDistantFlare(node, score, dist, yOff, isL1)
                    }
                }
            }
        }

        // Decay stale fade slots gently if they dropped out of the active set
        val decayStep = dt.coerceIn(0.004f, 0.10f) * 3.2f
        for (i in 0 until FADE_SLOTS) {
            val n = fadeNodes[i] ?: continue
            if (fadeStamp[i] < frameCounter - 1 && !isInCurrentTop(n)) {
                val next = fadeAlphas[i] - decayStep
                if (next <= 0.02f) {
                    fadeNodes[i] = null
                    fadeAlphas[i] = 0f
                } else {
                    fadeAlphas[i] = next
                }
            }
        }

        activeLightCount = topCount
        prevSelectedCount = topCount
        for (i in 0 until topCount) {
            prevSelectedNodes[i] = topNodes[i]
        }

        var nearestFlicker = 1.0f
        var flareIdx = 0
        for (i in 0 until topCount) {
            val node = topNodes[i] ?: continue
            val yOffset = topYOffset[i]
            val isLevel1 = topIsLevel1[i]
            val flicker = computeEffectiveFlicker(node, isLevel1, powerState, timeSec)
            if (i == 0) nearestFlicker = flicker

            val overrideInt = topOverrideIntensity[i]
            val edgeFade = topEdgeFade[i].coerceIn(0f, 1f)
            val temporalAlpha = updateAndGetTemporalAlpha(
                node = node,
                dt = dt,
                instant = (overrideInt >= 0f) || topActualDistSq[i] < 22f
            )
            val baseIntensity = if (overrideInt >= 0f) overrideInt else node.intensity * flicker
            val effectiveIntensity = baseIntensity * edgeFade * temporalAlpha
            val lx = topOverrideX[i]
            val ly = topOverrideY[i] + yOffset
            val lz = topOverrideZ[i]
            val base = i * 4
            lightPosRadius[base] = lx
            lightPosRadius[base + 1] = ly
            lightPosRadius[base + 2] = lz
            lightPosRadius[base + 3] = node.radius

            lightColorIntensity[base] = node.r
            lightColorIntensity[base + 1] = node.g
            lightColorIntensity[base + 2] = node.b
            lightColorIntensity[base + 3] = effectiveIntensity

            if (effectiveIntensity > 0.05f && flareIdx < MAX_FLARES) {
                val dist = sqrt(topActualDistSq[i].coerceAtLeast(0f))
                val distBoost = (1.0f + (dist / 22f) * 0.42f).coerceAtMost(1.75f)
                val baseSize = if (node.isBeacon) 0.50f else 0.94f * node.flareScale
                val f = flarePool[flareIdx++]
                f.x = lx
                f.y = ly
                f.z = lz
                f.r = node.r
                f.g = node.g
                f.b = node.b
                f.size = baseSize * distBoost * (0.84f + 0.16f * flicker)
                f.alpha = ((0.29f * flicker + if (node.isRedAnomaly) 0.12f else if (node.isStableRefuge) 0.08f else 0.0f) *
                    edgeFade * (0.55f + 0.45f * temporalAlpha))
                    .coerceIn(0f, 0.52f)
                activeFlares.add(f)
            }
        }

        // Fill remaining flare slots with distant visible lamps so corridors & PARKING stay lit visually at range
        for (i in 0 until distFlareCount) {
            if (flareIdx >= MAX_FLARES) break
            val node = distFlareNodes[i] ?: continue
            if (isInCurrentTop(node)) continue
            val isLevel1 = distFlareIsLevel1[i]
            val flicker = computeEffectiveFlicker(node, isLevel1, powerState, timeSec)
            if (flicker <= 0.06f) continue
            val dist = distFlareDist[i]
            val landmarkBonus = if (node.isBeacon || node.isStableRefuge || node.isRedAnomaly) 16f else 0f
            val haloFade = 1f - smoothstep((haloMaxRange + landmarkBonus) * 0.55f, haloMaxRange + landmarkBonus, dist)
            if (haloFade <= 0.03f) continue

            val distBoost = (1.0f + (dist / 24f) * 0.46f).coerceAtMost(1.85f)
            val baseSize = if (node.isBeacon) 0.54f else 0.90f * node.flareScale
            val f = flarePool[flareIdx++]
            f.x = node.x
            f.y = node.y + distFlareYOffset[i]
            f.z = node.z
            f.r = node.r
            f.g = node.g
            f.b = node.b
            f.size = baseSize * distBoost * (0.84f + 0.16f * flicker)
            f.alpha = ((0.24f * flicker + if (node.isBeacon || node.isStableRefuge) 0.10f else 0.0f) * haloFade)
                .coerceIn(0f, 0.42f)
            activeFlares.add(f)
        }
        return nearestFlicker
    }

    private fun computeEffectiveFlicker(
        node: LampNode,
        isLevel1: Boolean,
        powerState: Level1PowerState,
        timeSec: Float
    ): Float {
        return if (isLevel1 && !node.isBeacon && !node.isStableRefuge) {
            when (powerState) {
                Level1PowerState.BLACKOUT -> 0f
                Level1PowerState.FLICKER -> computeFlicker(node, timeSec) *
                    (if (sin(timeSec * 16f + node.phase) > -0.25f) 0.92f else 0.08f)
                Level1PowerState.LIGHT_ON -> 1.0f
            }
        } else {
            computeFlicker(node, timeSec)
        }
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
