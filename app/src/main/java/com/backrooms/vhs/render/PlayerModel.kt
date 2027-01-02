package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.Matrix
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.PlayerVisualState
import com.backrooms.vhs.world.CpuMeshBatch
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Faceted flat-shaded low-poly yellow hazmat explorer (~1.78 m tall) built purely in code
 * with unshared per-triangle normals, verified CCW winding, and zero extra VRAM textures.
 *
 * Palette (solid uniform colors per part, zero texture lookups):
 *   - Hazmat yellow suit: #E8C428
 *   - Charcoal gray trim/boots/gloves/valve/strap/frame: #2A2A2D (deep recess #222225)
 *   - Matte deep-black visor (with subtle facet sheen): #101012
 *   - Curved hose: #3F3F42
 *   - Oxygen tank: #D8D6CF
 *
 * Hierarchy:
 *   Root (world pos + modelYawDeg aligning local +Z forward with lookDir)
 *     ├─ Torso (+ zipper, left-chest badge, neck collar)
 *     │    ├─ Head (angular faceted hood, beveled visor frame, recessed visor, 8-sided respirator)
 *     │    ├─ Tank (8-sided oxygen cylinder, charcoal strap, T-valve, backplate, curved hose)
 *     │    ├─ UpperArmL -> ForearmL (yellow sleeve + mirrored chunky charcoal glove)
 *     │    └─ UpperArmR -> ForearmR (yellow sleeve + mirrored chunky charcoal glove + handSocket)
 *     ├─ ThighL -> ShinL / BootL (flat sole resting exactly at y = 0.0)
 *     └─ ThighR -> ShinR / BootR (flat sole resting exactly at y = 0.0)
 */
class PlayerModel {

    private class GpuPart(
        val material: MaterialId,
        val vboId: Int,
        val vertexCount: Int,
        val solidMode: Int, // 0 = textured, 1 = solid flat color, 2 = visor w/ subtle specular
        val r: Float,
        val g: Float,
        val b: Float
    )

    private var torsoParts: List<GpuPart> = emptyList()
    private var headParts: List<GpuPart> = emptyList()
    private var tankParts: List<GpuPart> = emptyList()
    private var upperArmLeftParts: List<GpuPart> = emptyList()
    private var upperArmRightParts: List<GpuPart> = emptyList()
    private var forearmLeftParts: List<GpuPart> = emptyList()
    private var forearmRightParts: List<GpuPart> = emptyList()
    private var thighLeftParts: List<GpuPart> = emptyList()
    private var thighRightParts: List<GpuPart> = emptyList()
    private var shinLeftParts: List<GpuPart> = emptyList()
    private var shinRightParts: List<GpuPart> = emptyList()
    private var wornRipTorsoParts: List<GpuPart> = emptyList()
    private var wornVisorCrackParts: List<GpuPart> = emptyList()

    // Cached GPU batches for held items (reusing MeshBuilder.buildHeldItemBatches)
    private val itemMeshCache = HashMap<ItemType, List<GpuPart>>()
    private var flashlightParts: List<GpuPart> = emptyList()
    private var isUploaded = false

    /** Exact base triangle count of the explorer character (excluding optional corpse rips & held items). */
    var totalTriangleCount: Int = 0
        private set

    /** Exact minimum Y of standing boots in world space (guaranteed 0.000f). */
    var standingBootMinY: Float = 0f
        private set

    // Pre-allocated scratch matrices to ensure zero per-frame allocations in onDrawFrame
    private val rootMat = FloatArray(16)
    private val torsoMat = FloatArray(16)
    private val headMat = FloatArray(16)
    private val tankMat = FloatArray(16)
    private val lUpperArmMat = FloatArray(16)
    private val lForearmMat = FloatArray(16)
    private val rUpperArmMat = FloatArray(16)
    private val rForearmMat = FloatArray(16)
    private val lThighMat = FloatArray(16)
    private val lShinMat = FloatArray(16)
    private val rThighMat = FloatArray(16)
    private val rShinMat = FloatArray(16)
    private val handSocketMat = FloatArray(16)
    private val itemMat = FloatArray(16)
    private val vmArmMat = FloatArray(16)
    private val tipVec = FloatArray(4)
    private val tipOut = FloatArray(4)

    // Last computed local-player nozzle / item tip world coordinates (used for extinguisher smoke & glow)
    val lastLocalTipWorld = FloatArray(3)
    @Volatile var hasLocalTip = false

    fun uploadToGpu() {
        release()
        val torsoBuilt = buildTorsoParts()
        val headBuilt = buildHeadParts()
        val tankBuilt = buildTankParts()
        val upperArmLBuilt = buildUpperArmParts(isLeft = true)
        val upperArmRBuilt = buildUpperArmParts(isLeft = false)
        val forearmLBuilt = buildForearmParts(isLeft = true)
        val forearmRBuilt = buildForearmParts(isLeft = false)
        val thighLBuilt = buildThighParts(isLeft = true)
        val thighRBuilt = buildThighParts(isLeft = false)
        val shinLBuilt = buildShinParts(isLeft = true)
        val shinRBuilt = buildShinParts(isLeft = false)

        torsoParts = uploadSolidPartList(torsoBuilt)
        headParts = uploadSolidPartList(headBuilt)
        tankParts = uploadSolidPartList(tankBuilt)
        upperArmLeftParts = uploadSolidPartList(upperArmLBuilt)
        upperArmRightParts = uploadSolidPartList(upperArmRBuilt)
        forearmLeftParts = uploadSolidPartList(forearmLBuilt)
        forearmRightParts = uploadSolidPartList(forearmRBuilt)
        thighLeftParts = uploadSolidPartList(thighLBuilt)
        thighRightParts = uploadSolidPartList(thighRBuilt)
        shinLeftParts = uploadSolidPartList(shinLBuilt)
        shinRightParts = uploadSolidPartList(shinRBuilt)

        wornRipTorsoParts = uploadTexturedPartList(buildWornRipTorsoParts())
        wornVisorCrackParts = uploadTexturedPartList(buildWornVisorCrackParts())
        flashlightParts = uploadTexturedPartList(MeshBuilder.buildHeldItemBatches(item = null, isFlashlight = true))

        var verts = 0
        val coreGroups = listOf(
            torsoParts, headParts, tankParts,
            upperArmLeftParts, upperArmRightParts,
            forearmLeftParts, forearmRightParts,
            thighLeftParts, thighRightParts,
            shinLeftParts, shinRightParts
        )
        for (g in coreGroups) {
            for (p in g) verts += p.vertexCount
        }
        totalTriangleCount = verts / 3

        val lMinY = STANDING_HIP_Y - THIGH_LEN + computeMinY(shinLBuilt)
        val rMinY = STANDING_HIP_Y - THIGH_LEN + computeMinY(shinRBuilt)
        standingBootMinY = minOf(lMinY, rMinY)
        isUploaded = true
    }

    fun markContextLost() {
        torsoParts = emptyList()
        headParts = emptyList()
        tankParts = emptyList()
        upperArmLeftParts = emptyList()
        upperArmRightParts = emptyList()
        forearmLeftParts = emptyList()
        forearmRightParts = emptyList()
        thighLeftParts = emptyList()
        thighRightParts = emptyList()
        shinLeftParts = emptyList()
        shinRightParts = emptyList()
        wornRipTorsoParts = emptyList()
        wornVisorCrackParts = emptyList()
        flashlightParts = emptyList()
        itemMeshCache.clear()
        totalTriangleCount = 0
        isUploaded = false
    }

    fun release() {
        if (!isUploaded) return
        val all = ArrayList<GpuPart>(96)
        all.addAll(torsoParts)
        all.addAll(headParts)
        all.addAll(tankParts)
        all.addAll(upperArmLeftParts)
        all.addAll(upperArmRightParts)
        all.addAll(forearmLeftParts)
        all.addAll(forearmRightParts)
        all.addAll(thighLeftParts)
        all.addAll(thighRightParts)
        all.addAll(shinLeftParts)
        all.addAll(shinRightParts)
        all.addAll(wornRipTorsoParts)
        all.addAll(wornVisorCrackParts)
        all.addAll(flashlightParts)
        itemMeshCache.values.forEach { all.addAll(it) }
        val buf = IntArray(1)
        for (p in all) {
            if (p.vboId != 0) {
                buf[0] = p.vboId
                GLES30.glDeleteBuffers(1, buf, 0)
            }
        }
        markContextLost()
    }

    private fun getHeldParts(item: ItemType?, isFlashlight: Boolean): List<GpuPart> {
        if (isFlashlight || item == ItemType.FLASHLIGHT) return flashlightParts
        val key = item ?: return emptyList()
        return itemMeshCache.getOrPut(key) {
            uploadTexturedPartList(MeshBuilder.buildHeldItemBatches(item = key, isFlashlight = false))
        }
    }

    /**
     * Draws the articulated flat-shaded hazmat explorer in world space.
     *
     * @param hideHead true for local 1st-person body (avoids camera clipping)
     * @param hideRightArm true in local world pass because right arm + item render in the depth-cleared viewmodel pass
     * @param outTipWorld optional 3-float array receiving the world position of the equipped item's tip/nozzle
     * @return true if a held item/flashlight tip position was written to [outTipWorld]
     */
    fun drawBody(
        state: PlayerVisualState,
        pose: PlayerPose,
        hideHead: Boolean,
        hideRightArm: Boolean,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        outTipWorld: FloatArray? = null,
        itemMeshFactory: ItemMeshFactory? = null,
        uAlpha: Int = -1,
        radioDisplayText: String = "92.5"
    ): Boolean {
        if (!isUploaded) return false

        // Align local +Z (chest, visor, toes) with PlayerState forward (sin yaw, 0, -cos yaw)
        val modelYawDeg = 180f - Math.toDegrees(state.yaw.toDouble()).toFloat()

        // In 1st person (hideHead), offset body slightly relative to the eye so torso never blocks the view
        val forwardOffset = if (hideHead) {
            when {
                state.posture == FurniturePosture.LYING -> 0.62f
                state.posture == FurniturePosture.SITTING -> -0.26f
                state.isCrouching -> -0.34f
                state.isRunning -> -0.34f
                else -> -0.24f
            }
        } else 0f
        val rootX = state.x + sin(state.yaw) * forwardOffset
        val rootZ = state.z - cos(state.yaw) * forwardOffset

        Matrix.setIdentityM(rootMat, 0)
        Matrix.translateM(rootMat, 0, rootX, state.y, rootZ)
        Matrix.rotateM(rootMat, 0, modelYawDeg, 0f, 1f, 0f)

        // Torso pivoted at grounded hip height
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, pose.hipY, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoRollDeg, 0f, 0f, 1f)

        // Oxygen tank + strap + T-valve + curved hose (child of torso)
        System.arraycopy(torsoMat, 0, tankMat, 0, 16)

        // Head / hood (child of torso)
        System.arraycopy(torsoMat, 0, headMat, 0, 16)
        Matrix.translateM(headMat, 0, 0f, TORSO_TO_NECK_Y, 0f)
        Matrix.rotateM(headMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(headMat, 0, pose.headPitchDeg, 1f, 0f, 0f)

        // Left arm (+X)
        System.arraycopy(torsoMat, 0, lUpperArmMat, 0, 16)
        Matrix.translateM(lUpperArmMat, 0, SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(lUpperArmMat, 0, lForearmMat, 0, 16)
        Matrix.translateM(lForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(lForearmMat, 0, pose.lElbowXDeg, 1f, 0f, 0f)

        // Left leg (+X)
        System.arraycopy(rootMat, 0, lThighMat, 0, 16)
        Matrix.translateM(lThighMat, 0, HIP_OFFSET_X, pose.hipY, 0f)
        Matrix.rotateM(lThighMat, 0, pose.lThighXDeg, 1f, 0f, 0f)

        System.arraycopy(lThighMat, 0, lShinMat, 0, 16)
        Matrix.translateM(lShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(lShinMat, 0, pose.lKneeXDeg, 1f, 0f, 0f)

        // Right leg (-X)
        System.arraycopy(rootMat, 0, rThighMat, 0, 16)
        Matrix.translateM(rThighMat, 0, -HIP_OFFSET_X, pose.hipY, 0f)
        Matrix.rotateM(rThighMat, 0, pose.rThighXDeg, 1f, 0f, 0f)

        System.arraycopy(rThighMat, 0, rShinMat, 0, 16)
        Matrix.translateM(rShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(rShinMat, 0, pose.rKneeXDeg, 1f, 0f, 0f)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glUniform1i(uIsEmissive, 0)

        drawParts(torsoParts, torsoMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(tankParts, tankMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        if (!hideHead) drawParts(headParts, headMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(upperArmLeftParts, lUpperArmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(forearmLeftParts, lForearmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(thighLeftParts, lThighMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(shinLeftParts, lShinMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(thighRightParts, rThighMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        drawParts(shinRightParts, rShinMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)

        var wroteTip = false
        if (!hideRightArm) {
            System.arraycopy(torsoMat, 0, rUpperArmMat, 0, 16)
            Matrix.translateM(rUpperArmMat, 0, -SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
            Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderXDeg, 1f, 0f, 0f)
            Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderZDeg, 0f, 0f, 1f)

            System.arraycopy(rUpperArmMat, 0, rForearmMat, 0, 16)
            Matrix.translateM(rForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
            Matrix.rotateM(rForearmMat, 0, pose.rElbowXDeg, 1f, 0f, 0f)

            drawParts(upperArmRightParts, rUpperArmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
            drawParts(forearmRightParts, rForearmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)

            if (state.hasAnyHeldVisual) {
                wroteTip = drawHeldItemInSocket(
                    forearmMat = rForearmMat,
                    item = state.equippedItem,
                    isFlashlight = state.showVirtualFlashlight,
                    flashlightLit = state.flashlightOn,
                    uModel = uModel,
                    uIsEmissive = uIsEmissive,
                    uUseSolidColor = uUseSolidColor,
                    uSolidColor = uSolidColor,
                    strideBytes = strideBytes,
                    textures = textures,
                    outTipWorld = outTipWorld,
                    itemMeshFactory = itemMeshFactory,
                    uAlpha = uAlpha,
                    radioDisplayText = radioDisplayText
                )
            }
        }
        return wroteTip
    }

    /**
     * Draws an inert fallen explorer corpse lying flat on the floor using the exact same
     * cached hazmat explorer VBOs (zero extra GPU memory).
     */
    fun drawCorpse(
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        isWornNpc: Boolean = false
    ) {
        if (!isUploaded) return
        val modelYawDeg = 180f - Math.toDegrees(yawRad.toDouble()).toFloat()

        Matrix.setIdentityM(rootMat, 0)
        // Rest the oxygen tank back face (~ -0.245m in torso space) cleanly on the floor
        Matrix.translateM(rootMat, 0, x, y + 0.245f, z)
        Matrix.rotateM(rootMat, 0, modelYawDeg, 0f, 1f, 0f)
        // Tilt backward -90 deg around X so standing +Y becomes horizontal along -Z (visor facing up)
        Matrix.rotateM(rootMat, 0, -90f, 1f, 0f, 0f)
        Matrix.translateM(rootMat, 0, 0f, -0.78f, 0f)

        // Torso
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, STANDING_HIP_Y, 0f)
        Matrix.rotateM(torsoMat, 0, if (isWornNpc) 11f else 6f, 0f, 0f, 1f)

        // Tank child of torso
        System.arraycopy(torsoMat, 0, tankMat, 0, 16)

        // Head slumped slightly to one side
        System.arraycopy(torsoMat, 0, headMat, 0, 16)
        Matrix.translateM(headMat, 0, 0f, TORSO_TO_NECK_Y, 0f)
        Matrix.rotateM(headMat, 0, if (isWornNpc) -28f else 22f, 0f, 1f, 0f)
        Matrix.rotateM(headMat, 0, if (isWornNpc) 16f else 10f, 1f, 0f, 0f)

        // Left arm splayed outward on floor
        System.arraycopy(torsoMat, 0, lUpperArmMat, 0, 16)
        Matrix.translateM(lUpperArmMat, 0, SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(lUpperArmMat, 0, 14f, 1f, 0f, 0f)
        Matrix.rotateM(lUpperArmMat, 0, if (isWornNpc) 52f else 38f, 0f, 0f, 1f)

        System.arraycopy(lUpperArmMat, 0, lForearmMat, 0, 16)
        Matrix.translateM(lForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(lForearmMat, 0, if (isWornNpc) -32f else -18f, 1f, 0f, 0f)

        // Right arm splayed differently
        System.arraycopy(torsoMat, 0, rUpperArmMat, 0, 16)
        Matrix.translateM(rUpperArmMat, 0, -SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(rUpperArmMat, 0, 8f, 1f, 0f, 0f)
        Matrix.rotateM(rUpperArmMat, 0, if (isWornNpc) -44f else -28f, 0f, 0f, 1f)

        System.arraycopy(rUpperArmMat, 0, rForearmMat, 0, 16)
        Matrix.translateM(rForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(rForearmMat, 0, -26f, 1f, 0f, 0f)

        // Left leg slightly bent
        System.arraycopy(rootMat, 0, lThighMat, 0, 16)
        Matrix.translateM(lThighMat, 0, HIP_OFFSET_X, STANDING_HIP_Y, 0f)
        Matrix.rotateM(lThighMat, 0, if (isWornNpc) -16f else -8f, 1f, 0f, 0f)
        Matrix.rotateM(lThighMat, 0, if (isWornNpc) 15f else 9f, 0f, 0f, 1f)

        System.arraycopy(lThighMat, 0, lShinMat, 0, 16)
        Matrix.translateM(lShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(lShinMat, 0, if (isWornNpc) 26f else 14f, 1f, 0f, 0f)

        // Right leg relaxed
        System.arraycopy(rootMat, 0, rThighMat, 0, 16)
        Matrix.translateM(rThighMat, 0, -HIP_OFFSET_X, STANDING_HIP_Y, 0f)
        Matrix.rotateM(rThighMat, 0, -4f, 1f, 0f, 0f)
        Matrix.rotateM(rThighMat, 0, -6f, 0f, 0f, 1f)

        System.arraycopy(rThighMat, 0, rShinMat, 0, 16)
        Matrix.translateM(rShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(rShinMat, 0, 6f, 1f, 0f, 0f)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glUniform1i(uIsEmissive, 0)

        val suitOverride = if (isWornNpc) MaterialId.HAZMAT_WORN else null
        drawParts(torsoParts, torsoMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(tankParts, tankMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(headParts, headMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        if (isWornNpc) {
            drawParts(wornRipTorsoParts, torsoMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
            drawParts(wornVisorCrackParts, headMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)
        }
        drawParts(upperArmLeftParts, lUpperArmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(forearmLeftParts, lForearmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(upperArmRightParts, rUpperArmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(forearmRightParts, rForearmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(thighLeftParts, lThighMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(shinLeftParts, lShinMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(thighRightParts, rThighMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
        drawParts(shinRightParts, rShinMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures, suitOverride)
    }

    /**
     * Draws the local player's 1st-person right forearm + handSocket item in camera-aligned
     * world space after a depth clear so it never clips into walls or doors.
     */
    fun drawFirstPersonRightArm(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        yawRad: Float,
        pitchRad: Float,
        pose: PlayerPose,
        state: PlayerVisualState,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        itemMeshFactory: ItemMeshFactory? = null,
        uAlpha: Int = -1,
        radioDisplayText: String = "92.5"
    ) {
        if (!isUploaded || !state.hasAnyHeldVisual) {
            hasLocalTip = false
            return
        }

        Matrix.setIdentityM(vmArmMat, 0)
        Matrix.translateM(vmArmMat, 0, eyeX, eyeY, eyeZ)
        Matrix.rotateM(vmArmMat, 0, -Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(vmArmMat, 0, Math.toDegrees(pitchRad.toDouble()).toFloat(), 1f, 0f, 0f)

        val bobX = pose.vmBobX
        val bobY = pose.vmBobY
        Matrix.translateM(vmArmMat, 0, 0.28f + bobX, -0.24f + bobY, -0.26f)
        Matrix.rotateM(vmArmMat, 0, 180f, 0f, 1f, 0f)
        Matrix.rotateM(vmArmMat, 0, -86f, 1f, 0f, 0f)
        Matrix.rotateM(vmArmMat, 0, 10f, 0f, 0f, 1f)
        if (state.isDismantling) {
            val isCrowbar = state.equippedItem == ItemType.CROWBAR
            val swingDeg = (pose.vmBobY * (if (isCrowbar) 780f else 420f)).coerceIn(-34f, 34f)
            Matrix.rotateM(vmArmMat, 0, swingDeg, 1f, 0f, 0f)
        }

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glUniform1i(uIsEmissive, 0)

        drawParts(forearmRightParts, vmArmMat, uModel, uIsEmissive, uUseSolidColor, uSolidColor, strideBytes, textures)

        hasLocalTip = drawHeldItemInSocket(
            forearmMat = vmArmMat,
            item = state.equippedItem,
            isFlashlight = state.showVirtualFlashlight,
            flashlightLit = state.flashlightOn,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
            uUseSolidColor = uUseSolidColor,
            uSolidColor = uSolidColor,
            strideBytes = strideBytes,
            textures = textures,
            outTipWorld = lastLocalTipWorld,
            itemMeshFactory = itemMeshFactory,
            uAlpha = uAlpha,
            radioDisplayText = radioDisplayText
        )
    }

    private fun drawHeldItemInSocket(
        forearmMat: FloatArray,
        item: ItemType?,
        isFlashlight: Boolean,
        flashlightLit: Boolean,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        outTipWorld: FloatArray?,
        itemMeshFactory: ItemMeshFactory? = null,
        uAlpha: Int = -1,
        radioDisplayText: String = "92.5"
    ): Boolean {
        val factoryItem = if (isFlashlight) ItemType.FLASHLIGHT else item
        val useNewFactory = factoryItem != null && itemMeshFactory != null && uAlpha >= 0 && ItemMeshFactory.isRedesigned(factoryItem)
        val parts = if (useNewFactory) emptyList() else getHeldParts(item, isFlashlight)
        if (!useNewFactory && parts.isEmpty()) return false

        val tr = HeldItemTransforms.get(item, isFlashlight)

        System.arraycopy(forearmMat, 0, handSocketMat, 0, 16)
        Matrix.translateM(handSocketMat, 0, 0f, -FOREARM_LEN - 0.04f, 0.01f)
        Matrix.rotateM(handSocketMat, 0, 90f, 1f, 0f, 0f)

        System.arraycopy(handSocketMat, 0, itemMat, 0, 16)
        Matrix.translateM(itemMat, 0, tr.offsetX, tr.offsetY, tr.offsetZ)
        if (tr.rotY != 0f) Matrix.rotateM(itemMat, 0, tr.rotY, 0f, 1f, 0f)
        if (tr.rotX != 0f) Matrix.rotateM(itemMat, 0, tr.rotX, 1f, 0f, 0f)
        if (tr.rotZ != 0f) Matrix.rotateM(itemMat, 0, tr.rotZ, 0f, 0f, 1f)
        Matrix.scaleM(itemMat, 0, tr.scale, tr.scale, tr.scale)

        if (outTipWorld != null) {
            tipVec[0] = tr.tipLocalX
            tipVec[1] = tr.tipLocalY
            tipVec[2] = tr.tipLocalZ
            tipVec[3] = 1f
            Matrix.multiplyMV(tipOut, 0, itemMat, 0, tipVec, 0)
            outTipWorld[0] = tipOut[0]
            outTipWorld[1] = tipOut[1]
            outTipWorld[2] = tipOut[2]
        }

        if (useNewFactory && factoryItem != null && itemMeshFactory != null) {
            itemMeshFactory.drawHeldItem(
                item = factoryItem,
                matrix = itemMat,
                uModel = uModel,
                uIsEmissive = uIsEmissive,
                uUseSolidColor = uUseSolidColor,
                uSolidColor = uSolidColor,
                uAlpha = uAlpha,
                strideBytes = strideBytes,
                flashlightLit = (isFlashlight || factoryItem == ItemType.FLASHLIGHT) && flashlightLit,
                flareLit = factoryItem == ItemType.FLARE,
                radioDisplayText = radioDisplayText
            )
            return outTipWorld != null
        }

        val suppressFlashLens = (isFlashlight || item == ItemType.FLASHLIGHT) && !flashlightLit
        drawParts(
            parts = parts,
            matrix = itemMat,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
            uUseSolidColor = uUseSolidColor,
            uSolidColor = uSolidColor,
            strideBytes = strideBytes,
            textures = textures,
            suppressLensEmissive = suppressFlashLens
        )
        return outTipWorld != null
    }

    private fun drawParts(
        parts: List<GpuPart>,
        matrix: FloatArray,
        uModel: Int,
        uIsEmissive: Int,
        uUseSolidColor: Int,
        uSolidColor: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        suitOverride: MaterialId? = null,
        suppressLensEmissive: Boolean = false
    ) {
        GLES30.glUniformMatrix4fv(uModel, 1, false, matrix, 0)
        for (i in parts.indices) {
            val p = parts[i]
            val useWornSuit = suitOverride != null && p.material == MaterialId.HAZMAT_SUIT
            val baseMat = if (useWornSuit) suitOverride!! else p.material
            val resolvedMat = if (suppressLensEmissive && baseMat == MaterialId.LAMP_EMISSIVE) {
                MaterialId.METAL
            } else {
                baseMat
            }
            val emissive = resolvedMat == MaterialId.LAMP_EMISSIVE ||
                resolvedMat == MaterialId.LAMP_AMBER ||
                resolvedMat == MaterialId.LAMP_RED ||
                resolvedMat == MaterialId.LAMP_STABLE ||
                resolvedMat == MaterialId.BEACON_GLOW
            GLES30.glUniform1i(uIsEmissive, if (emissive) 1 else 0)
            if (p.solidMode > 0 && !useWornSuit) {
                GLES30.glUniform1i(uUseSolidColor, p.solidMode)
                GLES30.glUniform3f(uSolidColor, p.r, p.g, p.b)
            } else {
                GLES30.glUniform1i(uUseSolidColor, 0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(resolvedMat))
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
        }
        GLES30.glUniform1i(uIsEmissive, 0)
        GLES30.glUniform1i(uUseSolidColor, 0)
    }

    private class SolidBatch(
        val batch: CpuMeshBatch,
        val solidMode: Int,
        val r: Float,
        val g: Float,
        val b: Float
    )

    private fun uploadSolidPartList(batches: List<SolidBatch>): List<GpuPart> {
        val out = ArrayList<GpuPart>(batches.size)
        val ids = IntArray(1)
        for (sb in batches) {
            val b = sb.batch
            if (b.vertexCount <= 0) continue
            GLES30.glGenBuffers(1, ids, 0)
            val fb = ByteBuffer.allocateDirect(b.vertices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            fb.put(b.vertices)
            fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, b.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
            out.add(GpuPart(b.material, ids[0], b.vertexCount, sb.solidMode, sb.r, sb.g, sb.b))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return out
    }

    private fun uploadTexturedPartList(batches: List<CpuMeshBatch>): List<GpuPart> {
        val out = ArrayList<GpuPart>(batches.size)
        val ids = IntArray(1)
        for (b in batches) {
            if (b.vertexCount <= 0) continue
            GLES30.glGenBuffers(1, ids, 0)
            val fb = ByteBuffer.allocateDirect(b.vertices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            fb.put(b.vertices)
            fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, b.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
            out.add(GpuPart(b.material, ids[0], b.vertexCount, 0, 1f, 1f, 1f))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return out
    }

    private fun computeMinY(parts: List<SolidBatch>): Float {
        var minY = Float.POSITIVE_INFINITY
        val stride = MeshBuilder.FLOATS_PER_VERTEX
        for (sb in parts) {
            val v = sb.batch.vertices
            var i = 1
            while (i < v.size) {
                val y = v[i]
                if (y < minY) minY = y
                i += stride
            }
        }
        return if (minY.isFinite()) minY else 0f
    }

    // =====================================================================
    //  Faceted low-poly geometry builders (matching reference sheet)
    // =====================================================================

    private fun buildTorsoParts(): List<SolidBatch> {
        val suit = FlatMeshBuilder(320)
        val dark = FlatMeshBuilder(160)
        val deep = FlatMeshBuilder(96)

        // Angular tapered hazmat torso block with chamfered corners (8-sided rings)
        // Pelvis base (-0.04m) -> hip (0.04m) -> waist taper (0.18m) -> broad chest (0.48m) -> shoulder shelf (0.54m)
        val rPelvis = chamferRectRing(y = -0.04f, hx = 0.148f, hzF = 0.088f, hzB = 0.088f, cx = 0.036f, cz = 0.028f)
        val rHip    = chamferRectRing(y =  0.05f, hx = 0.156f, hzF = 0.098f, hzB = 0.096f, cx = 0.036f, cz = 0.030f)
        val rWaist  = chamferRectRing(y =  0.19f, hx = 0.146f, hzF = 0.096f, hzB = 0.094f, cx = 0.034f, cz = 0.028f)
        val rChest  = chamferRectRing(y =  0.47f, hx = 0.168f, hzF = 0.106f, hzB = 0.102f, cx = 0.036f, cz = 0.028f)
        val rTop    = chamferRectRing(y =  0.545f, hx = 0.174f, hzF = 0.098f, hzB = 0.096f, cx = 0.042f, cz = 0.032f)
        suit.loftRings(
            rings = listOf(rPelvis, rHip, rWaist, rChest, rTop),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 0.72f
                    1 -> 0.80f
                    2 -> 0.86f
                    3 -> 0.96f
                    else -> 1.0f
                }
            }
        )

        // Small angular front/back groin wedge so thighs join smoothly
        suit.taperedBox(
            botX0 = -0.046f, botX1 = 0.046f, botZ0 = -0.072f, botZ1 = 0.072f, botY = -0.085f,
            topX0 = -0.068f, topX1 = 0.068f, topZ0 = -0.086f, topZ1 = 0.086f, topY = 0.015f,
            aoBot = 0.68f, aoTop = 0.78f
        )

        // Center vertical front zipper / seam strip (+Z) following chest taper
        val zipTopZ = 0.112f
        val zipBotZ = 0.099f
        dark.quad(
            -0.010f, -0.035f, zipBotZ,
             0.010f, -0.035f, zipBotZ,
             0.010f,  0.535f, zipTopZ,
            -0.010f,  0.535f, zipTopZ,
            aoBot = 0.84f, aoTop = 0.96f, outX = 0f, outY = 0f, outZ = 1f
        )
        // Slight raised thickness sides for zipper
        dark.box(-0.010f, -0.035f, 0.092f, 0.010f, 0.535f, 0.106f, aoBot = 0.84f, aoTop = 0.96f)
        // Upper front chest ridge extending slightly more proud
        dark.box(-0.010f, 0.24f, 0.098f, 0.010f, 0.535f, 0.114f, aoBot = 0.88f, aoTop = 0.98f)

        // Small dark rectangular badge on character's LEFT chest (+X, front +Z)
        dark.box(0.052f, 0.372f, 0.100f, 0.128f, 0.408f, 0.119f, aoBot = 0.92f, aoTop = 0.98f)

        // Recessed dark neck collar ring sitting atop the torso
        deep.octPrism(0f, 0f, 0.535f, 0.585f, 0.092f, 0.084f, sides = 8, rotOffset = Math.PI.toFloat() / 8f, aoBot = 0.72f, aoTop = 0.80f, capBot = false, capTop = true)

        return listOf(
            SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B),
            SolidBatch(dark.toBatch(MaterialId.HAZMAT_DARK), 1, DARK_R, DARK_G, DARK_B),
            SolidBatch(deep.toBatch(MaterialId.HAZMAT_DARK), 1, DEEP_R, DEEP_G, DEEP_B)
        )
    }

    private fun buildTankParts(): List<SolidBatch> {
        val tank = FlatMeshBuilder(220)
        val dark = FlatMeshBuilder(160)
        val hose = FlatMeshBuilder(240)

        val tankZ = -0.180f
        val rot8 = Math.PI.toFloat() / 8f

        // 8-sided vertical smoke-white oxygen tank (#D8D6CF) with chamfered top & bottom domes
        tank.octPrism(0f, tankZ, 0.140f, 0.182f, 0.044f, 0.074f, sides = 8, rotOffset = rot8, aoBot = 0.76f, aoTop = 0.86f, capBot = true, capTop = false)
        tank.octPrism(0f, tankZ, 0.182f, 0.478f, 0.074f, 0.074f, sides = 8, rotOffset = rot8, aoBot = 0.86f, aoTop = 0.98f, capBot = false, capTop = false)
        tank.octPrism(0f, tankZ, 0.478f, 0.520f, 0.074f, 0.042f, sides = 8, rotOffset = rot8, aoBot = 0.98f, aoTop = 1.0f, capBot = false, capTop = true)

        // Charcoal horizontal strap wrapping upper-middle of tank + backplate connecting cleanly to torso
        dark.octPrism(0f, tankZ, 0.372f, 0.422f, 0.082f, 0.082f, sides = 8, rotOffset = rot8, aoBot = 0.86f, aoTop = 0.92f, capBot = true, capTop = true)
        dark.box(-0.078f, 0.374f, -0.180f, 0.078f, 0.420f, -0.098f, aoBot = 0.82f, aoTop = 0.88f)
        // Lower tank mount bracket keeping tank visually strapped to back
        dark.box(-0.056f, 0.195f, -0.148f, 0.056f, 0.365f, -0.098f, aoBot = 0.78f, aoTop = 0.84f)

        // Top T-valve assembly (stem + collar + cap knob + horizontal nozzle toward -X matching back/side views)
        dark.octPrism(0f, tankZ, 0.516f, 0.556f, 0.022f, 0.022f, sides = 8, rotOffset = rot8, aoBot = 0.90f, aoTop = 0.96f, capBot = false, capTop = true)
        dark.octPrism(0f, tankZ, 0.556f, 0.578f, 0.028f, 0.026f, sides = 8, rotOffset = rot8, aoBot = 0.94f, aoTop = 1.0f, capBot = true, capTop = true)
        // Side horizontal nozzle pointing toward character's RIGHT (-X, right side in back view)
        dark.box(-0.072f, 0.546f, tankZ - 0.015f, 0.020f, 0.572f, tankZ + 0.015f, aoBot = 0.92f, aoTop = 0.98f)
        dark.box(-0.084f, 0.541f, tankZ - 0.020f, -0.068f, 0.577f, tankZ + 0.020f, aoBot = 0.92f, aoTop = 0.98f)

        // Curved dark gray segmented oxygen hose (#3F3F42):
        // Exits lower-right of tank (-X, -Z), sweeps down-outward along right flank, curves up into front-right chest (-X, +Z)
        val hosePts = listOf(
            Vec3(-0.052f, 0.180f, -0.172f),
            Vec3(-0.125f, 0.128f, -0.145f),
            Vec3(-0.178f, 0.098f, -0.078f),
            Vec3(-0.194f, 0.088f,  0.008f),
            Vec3(-0.182f, 0.098f,  0.082f),
            Vec3(-0.152f, 0.132f,  0.118f),
            Vec3(-0.122f, 0.195f,  0.122f),
            Vec3(-0.102f, 0.278f,  0.110f)
        )
        hose.tubeAlongCurve(hosePts, radius = 0.016f, sides = 6, aoBot = 0.80f, aoTop = 0.96f)
        // Small hose inlet coupling on chest front-right
        dark.box(-0.124f, 0.258f, 0.098f, -0.080f, 0.296f, 0.124f, aoBot = 0.88f, aoTop = 0.94f)

        return listOf(
            SolidBatch(tank.toBatch(MaterialId.PAPER_MATTE), 1, TANK_R, TANK_G, TANK_B),
            SolidBatch(dark.toBatch(MaterialId.HAZMAT_DARK), 1, DARK_R, DARK_G, DARK_B),
            SolidBatch(hose.toBatch(MaterialId.HAZMAT_DARK), 1, HOSE_R, HOSE_G, HOSE_B)
        )
    }

    private fun buildHeadParts(): List<SolidBatch> {
        val suit = FlatMeshBuilder(260)
        val dark = FlatMeshBuilder(240)
        val deep = FlatMeshBuilder(120)
        val visor = FlatMeshBuilder(64)

        val rot8 = Math.PI.toFloat() / 8f

        // Recessed dark neck collar beneath hood
        deep.octPrism(0f, 0f, -0.025f, 0.068f, 0.088f, 0.080f, sides = 8, rotOffset = rot8, aoBot = 0.68f, aoTop = 0.78f, capBot = true, capTop = false)

        // Angular faceted yellow hazmat hood (0.04..0.36m => exact 1.78m standing top)
        // Slightly wider at temples, beveled flat crown, chamfered chin and angular back
        val h0 = hoodRing(y = 0.042f, hx = 0.092f, zFront = 0.086f, zBack = -0.096f, bevelX = 0.032f, bevelZ = 0.034f)
        val h1 = hoodRing(y = 0.115f, hx = 0.132f, zFront = 0.116f, zBack = -0.132f, bevelX = 0.044f, bevelZ = 0.044f)
        val h2 = hoodRing(y = 0.245f, hx = 0.138f, zFront = 0.116f, zBack = -0.136f, bevelX = 0.048f, bevelZ = 0.044f)
        val h3 = hoodRing(y = 0.322f, hx = 0.116f, zFront = 0.098f, zBack = -0.112f, bevelX = 0.044f, bevelZ = 0.038f)
        val h4 = hoodRing(y = 0.360f, hx = 0.068f, zFront = 0.056f, zBack = -0.062f, bevelX = 0.028f, bevelZ = 0.024f)
        suit.loftRings(
            rings = listOf(h0, h1, h2, h3, h4),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 0.76f
                    1 -> 0.88f
                    2 -> 0.96f
                    3 -> 1.0f
                    else -> 1.0f
                }
            }
        )

        // Beveled dark charcoal visor frame (angular wide-top, tapered-chin octagonal bezel on +Z)
        val frameOuter = listOf(
            Vec3(-0.072f, 0.286f, 0.118f),
            Vec3( 0.072f, 0.286f, 0.118f),
            Vec3( 0.106f, 0.248f, 0.114f),
            Vec3( 0.108f, 0.156f, 0.114f),
            Vec3( 0.074f, 0.110f, 0.116f),
            Vec3(-0.074f, 0.110f, 0.116f),
            Vec3(-0.108f, 0.156f, 0.114f),
            Vec3(-0.106f, 0.248f, 0.114f)
        )
        val frameFront = listOf(
            Vec3(-0.068f, 0.282f, 0.136f),
            Vec3( 0.068f, 0.282f, 0.136f),
            Vec3( 0.098f, 0.246f, 0.134f),
            Vec3( 0.099f, 0.158f, 0.134f),
            Vec3( 0.068f, 0.116f, 0.136f),
            Vec3(-0.068f, 0.116f, 0.136f),
            Vec3(-0.099f, 0.158f, 0.134f),
            Vec3(-0.098f, 0.246f, 0.134f)
        )
        val frameInner = listOf(
            Vec3(-0.056f, 0.266f, 0.132f),
            Vec3( 0.056f, 0.266f, 0.132f),
            Vec3( 0.084f, 0.236f, 0.130f),
            Vec3( 0.084f, 0.166f, 0.130f),
            Vec3( 0.056f, 0.130f, 0.132f),
            Vec3(-0.056f, 0.130f, 0.132f),
            Vec3(-0.084f, 0.166f, 0.130f),
            Vec3(-0.084f, 0.236f, 0.130f)
        )
        val frameRecess = listOf(
            Vec3(-0.054f, 0.264f, 0.118f),
            Vec3( 0.054f, 0.264f, 0.118f),
            Vec3( 0.082f, 0.234f, 0.116f),
            Vec3( 0.082f, 0.168f, 0.116f),
            Vec3( 0.054f, 0.132f, 0.118f),
            Vec3(-0.054f, 0.132f, 0.118f),
            Vec3(-0.082f, 0.168f, 0.116f),
            Vec3(-0.082f, 0.234f, 0.116f)
        )
        // Outer side bevel, front lip, and inner recessed bevel pointing inward
        dark.connectLoopsOutward(frameOuter, frameFront, 0.88f, 0.96f, outwardSign = 1f)
        dark.connectLoopsFront(frameFront, frameInner, 0.96f, 0.90f)
        dark.connectLoopsOutward(frameInner, frameRecess, 0.88f, 0.72f, outwardSign = -1f)

        // Large recessed matte deep-black visor (#101012) with subtle low-poly convex center
        val visorCenter = Vec3(0f, 0.200f, 0.128f)
        for (i in frameRecess.indices) {
            val a = frameRecess[i]
            val b = frameRecess[(i + 1) % frameRecess.size]
            visor.tri(
                a.x, a.y, a.z + 0.002f,
                b.x, b.y, b.z + 0.002f,
                visorCenter.x, visorCenter.y, visorCenter.z,
                ao0 = 0.90f, ao1 = 0.90f, ao2 = 1.0f,
                outX = 0f, outY = 0f, outZ = 1f
            )
        }

        // 8-sided charcoal chin respirator protruding forward beneath the visor
        dark.zOctPrism(0f, 0.092f, 0.105f, 0.156f, 0.044f, 0.040f, sides = 8, rotOffset = rot8, aoBack = 0.84f, aoFront = 0.96f, capBack = true, capFront = false)
        // Front beveled filter collar
        dark.zOctPrism(0f, 0.092f, 0.156f, 0.172f, 0.040f, 0.032f, sides = 8, rotOffset = rot8, aoBack = 0.94f, aoFront = 0.98f, capBack = false, capFront = false)
        // Recessed darker inner filter cap
        deep.zOctPrism(0f, 0.092f, 0.168f, 0.173f, 0.029f, 0.029f, sides = 8, rotOffset = rot8, aoBack = 0.82f, aoFront = 0.82f, capBack = false, capFront = true)

        return listOf(
            SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B),
            SolidBatch(dark.toBatch(MaterialId.HAZMAT_DARK), 1, DARK_R, DARK_G, DARK_B),
            SolidBatch(deep.toBatch(MaterialId.HAZMAT_DARK), 1, DEEP_R, DEEP_G, DEEP_B),
            SolidBatch(visor.toBatch(MaterialId.HAZMAT_DARK), 2, VISOR_R, VISOR_G, VISOR_B)
        )
    }

    private fun buildUpperArmParts(isLeft: Boolean): List<SolidBatch> {
        val suit = FlatMeshBuilder(160)
        // Slight outward anatomical offset so shoulder corner blends neatly into torso
        val sx = if (isLeft) -0.012f else 0.012f
        val rTop = chamferRectRing(y = 0.048f, hx = 0.056f, hzF = 0.062f, hzB = 0.062f, cx = 0.018f, cz = 0.018f, offsetX = sx)
        val rMid = chamferRectRing(y = -0.030f, hx = 0.060f, hzF = 0.064f, hzB = 0.064f, cx = 0.018f, cz = 0.018f, offsetX = 0f)
        val rElb = chamferRectRing(y = -UPPER_ARM_LEN - 0.014f, hx = 0.052f, hzF = 0.054f, hzB = 0.054f, cx = 0.015f, cz = 0.015f, offsetX = 0f)
        suit.loftRings(
            rings = listOf(rTop, rMid, rElb),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 1.0f
                    1 -> 0.96f
                    else -> 0.86f
                }
            }
        )
        return listOf(SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B))
    }

    private fun buildForearmParts(isLeft: Boolean): List<SolidBatch> {
        val suit = FlatMeshBuilder(140)
        val dark = FlatMeshBuilder(220)

        // Yellow faceted forearm sleeve down to glove cuff
        val rTop = chamferRectRing(y = 0.022f, hx = 0.051f, hzF = 0.053f, hzB = 0.053f, cx = 0.015f, cz = 0.015f)
        val rMid = chamferRectRing(y = -0.105f, hx = 0.047f, hzF = 0.049f, hzB = 0.049f, cx = 0.014f, cz = 0.014f)
        val rWr  = chamferRectRing(y = -FOREARM_LEN + 0.068f, hx = 0.043f, hzF = 0.045f, hzB = 0.045f, cx = 0.013f, cz = 0.013f)
        suit.loftRings(
            rings = listOf(rTop, rMid, rWr),
            capBottom = true,
            capTop = true,
            aoForRing = { idx -> if (idx == 0) 0.92f else if (idx == 1) 0.88f else 0.82f }
        )

        // Chunky charcoal hazmat glove: flared wrist cuff + faceted palm + curled fingers + mirrored thumb
        val cTop = chamferRectRing(y = -FOREARM_LEN + 0.088f, hx = 0.048f, hzF = 0.050f, hzB = 0.050f, cx = 0.014f, cz = 0.014f)
        val cMid = chamferRectRing(y = -FOREARM_LEN + 0.032f, hx = 0.046f, hzF = 0.050f, hzB = 0.048f, cx = 0.013f, cz = 0.013f)
        val palm = chamferRectRing(y = -FOREARM_LEN - 0.036f, hx = 0.044f, hzF = 0.056f, hzB = 0.044f, cx = 0.012f, cz = 0.012f)
        val tip  = chamferRectRing(y = -FOREARM_LEN - 0.088f, hx = 0.030f, hzF = 0.040f, hzB = 0.028f, cx = 0.010f, cz = 0.010f, offsetX = if (isLeft) -0.010f else 0.010f, offsetZ = 0.004f)
        dark.loftRings(
            rings = listOf(cTop, cMid, palm, tip),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 0.92f
                    1 -> 0.88f
                    2 -> 0.82f
                    else -> 0.76f
                }
            }
        )

        // Angled thumb facing forward (+Z) and slightly inward toward the body
        val innerDir = if (isLeft) -1f else 1f
        val tx0 = innerDir * 0.026f
        val tx1 = innerDir * 0.048f
        dark.taperedBox(
            botX0 = minOf(tx0, tx1), botX1 = maxOf(tx0, tx1),
            botZ0 = 0.028f, botZ1 = 0.072f, botY = -FOREARM_LEN - 0.052f,
            topX0 = minOf(tx0 * 0.85f, tx1 * 0.9f), topX1 = maxOf(tx0 * 0.85f, tx1 * 0.9f),
            topZ0 = 0.010f, topZ1 = 0.056f, topY = -FOREARM_LEN + 0.012f,
            aoBot = 0.78f, aoTop = 0.88f
        )

        return listOf(
            SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B),
            SolidBatch(dark.toBatch(MaterialId.HAZMAT_DARK), 1, DARK_R, DARK_G, DARK_B)
        )
    }

    private fun buildThighParts(isLeft: Boolean): List<SolidBatch> {
        val suit = FlatMeshBuilder(180)
        // Subtle natural A-stance outward drift (hips -> knees) matching reference sheet
        val outS = if (isLeft) 1f else -1f
        val rHip  = chamferRectRing(y = 0.045f, hx = 0.078f, hzF = 0.082f, hzB = 0.080f, cx = 0.022f, cz = 0.022f, offsetX = 0f, offsetZ = 0f)
        val rMid  = chamferRectRing(y = -0.180f, hx = 0.073f, hzF = 0.078f, hzB = 0.074f, cx = 0.020f, cz = 0.020f, offsetX = outS * 0.012f, offsetZ = 0.016f)
        val rKnee = chamferRectRing(y = -THIGH_LEN - 0.015f, hx = 0.066f, hzF = 0.072f, hzB = 0.068f, cx = 0.018f, cz = 0.018f, offsetX = outS * 0.020f, offsetZ = 0.028f)
        suit.loftRings(
            rings = listOf(rHip, rMid, rKnee),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 0.88f
                    1 -> 0.84f
                    else -> 0.82f
                }
            }
        )
        return listOf(SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B))
    }

    private fun buildShinParts(isLeft: Boolean): List<SolidBatch> {
        val suit = FlatMeshBuilder(160)
        val dark = FlatMeshBuilder(260)
        val outS = if (isLeft) 1f else -1f
        val kneeX = outS * 0.020f
        val ankleX = outS * 0.024f

        // Yellow faceted lower pant leg tucked into flared charcoal rubber boot shaft
        val pTop = chamferRectRing(y = 0.025f, hx = 0.065f, hzF = 0.072f, hzB = 0.066f, cx = 0.018f, cz = 0.018f, offsetX = kneeX, offsetZ = 0.028f)
        val pMid = chamferRectRing(y = -0.110f, hx = 0.062f, hzF = 0.066f, hzB = 0.064f, cx = 0.018f, cz = 0.018f, offsetX = outS * 0.022f, offsetZ = 0.008f)
        val pBot = chamferRectRing(y = -SHIN_LEN + 0.215f, hx = 0.060f, hzF = 0.062f, hzB = 0.062f, cx = 0.016f, cz = 0.016f, offsetX = ankleX, offsetZ = -0.006f)
        suit.loftRings(
            rings = listOf(pTop, pMid, pBot),
            capBottom = true,
            capTop = true,
            aoForRing = { idx ->
                when (idx) {
                    0 -> 0.84f
                    1 -> 0.80f
                    else -> 0.76f
                }
            }
        )

        // Charcoal rubber boot shaft with slight top flare (0.04..0.245m above sole)
        val bTop = chamferRectRing(y = -SHIN_LEN + 0.245f, hx = 0.066f, hzF = 0.070f, hzB = 0.070f, cx = 0.018f, cz = 0.018f, offsetX = ankleX, offsetZ = -0.006f)
        val bMid = chamferRectRing(y = -SHIN_LEN + 0.115f, hx = 0.058f, hzF = 0.064f, hzB = 0.064f, cx = 0.015f, cz = 0.015f, offsetX = ankleX, offsetZ = -0.006f)
        val bAnk = chamferRectRing(y = -SHIN_LEN + 0.036f, hx = 0.062f, hzF = 0.072f, hzB = 0.068f, cx = 0.016f, cz = 0.016f, offsetX = ankleX, offsetZ = -0.004f)
        dark.loftRings(
            rings = listOf(bTop, bMid, bAnk),
            capBottom = false,
            capTop = true,
            aoForRing = { idx -> if (idx == 0) 0.84f else if (idx == 1) 0.78f else 0.72f }
        )

        // Sturdy boot foot & toe box tapering gently forward (+Z)
        dark.taperedBox(
            botX0 = ankleX - 0.062f, botX1 = ankleX + 0.062f,
            botZ0 = -0.078f, botZ1 = 0.168f, botY = -SHIN_LEN + 0.030f,
            topX0 = ankleX - 0.054f, topX1 = ankleX + 0.054f,
            topZ0 = -0.070f, topZ1 = 0.150f, topY = -SHIN_LEN + 0.095f,
            aoBot = 0.72f, aoTop = 0.80f
        )

        // Flat rubber sole resting EXACTLY at y = -SHIN_LEN (world y = 0.000m!)
        dark.box(
            minX = ankleX - 0.064f, minY = -SHIN_LEN, minZ = -0.080f,
            maxX = ankleX + 0.064f, maxY = -SHIN_LEN + 0.032f, maxZ = 0.172f,
            aoBot = 0.64f, aoTop = 0.72f
        )

        return listOf(
            SolidBatch(suit.toBatch(MaterialId.HAZMAT_SUIT), 1, SUIT_R, SUIT_G, SUIT_B),
            SolidBatch(dark.toBatch(MaterialId.HAZMAT_DARK), 1, DARK_R, DARK_G, DARK_B)
        )
    }

    /** Torn dark under-suit gashes & grime patches layered on fallen NPC explorer torsos. */
    private fun buildWornRipTorsoParts(): List<CpuMeshBatch> {
        val dark = FlatMeshBuilder(72)
        val rust = FlatMeshBuilder(48)
        dark.box(-0.11f, 0.24f, 0.100f, 0.04f, 0.31f, 0.116f, aoBot = 0.56f, aoTop = 0.72f)
        dark.box(-0.02f, 0.19f, 0.098f, 0.12f, 0.25f, 0.114f, aoBot = 0.56f, aoTop = 0.72f)
        dark.box(-0.174f, 0.40f, -0.05f, -0.156f, 0.51f, 0.06f, aoBot = 0.52f, aoTop = 0.68f)
        dark.box(0.06f, 0.01f, 0.092f, 0.156f, 0.09f, 0.108f, aoBot = 0.54f, aoTop = 0.68f)
        rust.box(-0.14f, 0.44f, 0.102f, -0.04f, 0.49f, 0.118f, aoBot = 0.62f, aoTop = 0.78f)
        return listOf(dark.toBatch(MaterialId.HAZMAT_DARK), rust.toBatch(MaterialId.BASEBOARD))
    }

    /** Cracked visor scar for fallen NPC explorer helmets. */
    private fun buildWornVisorCrackParts(): List<CpuMeshBatch> {
        val crack = FlatMeshBuilder(36)
        crack.box(-0.062f, 0.196f, 0.126f, 0.036f, 0.214f, 0.135f, aoBot = 0.85f, aoTop = 0.92f)
        crack.box(0.008f, 0.208f, 0.126f, 0.026f, 0.264f, 0.135f, aoBot = 0.85f, aoTop = 0.92f)
        return listOf(crack.toBatch(MaterialId.METAL))
    }

    // =====================================================================
    //  Low-level flat-shaded geometry helpers (unshared normals, CCW check)
    // =====================================================================

    private data class Vec3(val x: Float, val y: Float, val z: Float)

    private fun chamferRectRing(
        y: Float,
        hx: Float,
        hzF: Float,
        hzB: Float,
        cx: Float,
        cz: Float,
        offsetX: Float = 0f,
        offsetZ: Float = 0f
    ): List<Vec3> = listOf(
        Vec3(offsetX - hx + cx, y, offsetZ + hzF),
        Vec3(offsetX + hx - cx, y, offsetZ + hzF),
        Vec3(offsetX + hx,      y, offsetZ + hzF - cz),
        Vec3(offsetX + hx,      y, offsetZ - hzB + cz),
        Vec3(offsetX + hx - cx, y, offsetZ - hzB),
        Vec3(offsetX - hx + cx, y, offsetZ - hzB),
        Vec3(offsetX - hx,      y, offsetZ - hzB + cz),
        Vec3(offsetX - hx,      y, offsetZ + hzF - cz)
    )

    private fun hoodRing(
        y: Float,
        hx: Float,
        zFront: Float,
        zBack: Float,
        bevelX: Float,
        bevelZ: Float
    ): List<Vec3> = listOf(
        Vec3(-hx + bevelX, y, zFront),
        Vec3( hx - bevelX, y, zFront),
        Vec3( hx,          y, zFront - bevelZ),
        Vec3( hx,          y, zBack + bevelZ),
        Vec3( hx - bevelX, y, zBack),
        Vec3(-hx + bevelX, y, zBack),
        Vec3(-hx,          y, zBack + bevelZ),
        Vec3(-hx,          y, zFront - bevelZ)
    )

    private class FlatMeshBuilder(initialVerts: Int) {
        private var data = FloatArray(initialVerts * MeshBuilder.FLOATS_PER_VERTEX)
        private var count = 0

        private fun ensure(extra: Int) {
            val need = (count + extra) * MeshBuilder.FLOATS_PER_VERTEX
            if (need > data.size) data = data.copyOf(maxOf(data.size * 2, need))
        }

        private fun emit(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
            val i = count * MeshBuilder.FLOATS_PER_VERTEX
            data[i] = x; data[i + 1] = y; data[i + 2] = z
            data[i + 3] = nx; data[i + 4] = ny; data[i + 5] = nz
            data[i + 6] = u; data[i + 7] = v; data[i + 8] = ao
            count++
        }

        /**
         * Emits one flat-shaded triangle whose unshared normal equals normalize((p1-p0) x (p2-p0)),
         * automatically flipping winding if it faces opposite to (outX, outY, outZ).
         */
        fun tri(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            ao0: Float, ao1: Float, ao2: Float,
            outX: Float, outY: Float, outZ: Float
        ) {
            var ax1 = x1; var ay1 = y1; var az1 = z1; var aao1 = ao1
            var ax2 = x2; var ay2 = y2; var az2 = z2; var aao2 = ao2

            val ux = ax1 - x0; val uy = ay1 - y0; val uz = az1 - z0
            val vx = ax2 - x0; val vy = ay2 - y0; val vz = az2 - z0
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len <= 1e-6f) return
            nx /= len; ny /= len; nz /= len

            if (nx * outX + ny * outY + nz * outZ < 0f) {
                val tx = ax1; val ty = ay1; val tz = az1; val tao = aao1
                ax1 = ax2; ay1 = ay2; az1 = az2; aao1 = aao2
                ax2 = tx; ay2 = ty; az2 = tz; aao2 = tao
                nx = -nx; ny = -ny; nz = -nz
            }

            // World-scale planar UVs per triangle so HAZMAT_WORN maps crisply without stretching
            val anx = abs(nx); val any = abs(ny); val anz = abs(nz)
            ensure(3)
            when {
                any >= anx && any >= anz -> {
                    emit(x0, y0, z0, nx, ny, nz, x0 * 2f + 0.5f, z0 * 2f + 0.5f, ao0)
                    emit(ax1, ay1, az1, nx, ny, nz, ax1 * 2f + 0.5f, az1 * 2f + 0.5f, aao1)
                    emit(ax2, ay2, az2, nx, ny, nz, ax2 * 2f + 0.5f, az2 * 2f + 0.5f, aao2)
                }
                anx >= anz -> {
                    emit(x0, y0, z0, nx, ny, nz, z0 * 2f + 0.5f, y0 * 2f, ao0)
                    emit(ax1, ay1, az1, nx, ny, nz, az1 * 2f + 0.5f, ay1 * 2f, aao1)
                    emit(ax2, ay2, az2, nx, ny, nz, az2 * 2f + 0.5f, ay2 * 2f, aao2)
                }
                else -> {
                    emit(x0, y0, z0, nx, ny, nz, x0 * 2f + 0.5f, y0 * 2f, ao0)
                    emit(ax1, ay1, az1, nx, ny, nz, ax1 * 2f + 0.5f, ay1 * 2f, aao1)
                    emit(ax2, ay2, az2, nx, ny, nz, ax2 * 2f + 0.5f, ay2 * 2f, aao2)
                }
            }
        }

        fun quad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            aoBot: Float, aoTop: Float,
            outX: Float, outY: Float, outZ: Float
        ) {
            tri(x0, y0, z0, x1, y1, z1, x2, y2, z2, aoBot, aoBot, aoTop, outX, outY, outZ)
            tri(x0, y0, z0, x2, y2, z2, x3, y3, z3, aoBot, aoTop, aoTop, outX, outY, outZ)
        }

        fun box(
            minX: Float, minY: Float, minZ: Float,
            maxX: Float, maxY: Float, maxZ: Float,
            aoBot: Float, aoTop: Float
        ) {
            quad(minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, aoBot, aoTop, 0f, 0f, 1f)
            quad(maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, aoBot, aoTop, 0f, 0f, -1f)
            quad(maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, aoBot, aoTop, 1f, 0f, 0f)
            quad(minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, aoBot, aoTop, -1f, 0f, 0f)
            quad(minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, aoTop, aoTop, 0f, 1f, 0f)
            quad(minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, aoBot, aoBot, 0f, -1f, 0f)
        }

        fun taperedBox(
            botX0: Float, botX1: Float, botZ0: Float, botZ1: Float, botY: Float,
            topX0: Float, topX1: Float, topZ0: Float, topZ1: Float, topY: Float,
            aoBot: Float, aoTop: Float
        ) {
            val r0 = listOf(
                Vec3(botX0, botY, botZ1),
                Vec3(botX1, botY, botZ1),
                Vec3(botX1, botY, botZ0),
                Vec3(botX0, botY, botZ0)
            )
            val r1 = listOf(
                Vec3(topX0, topY, topZ1),
                Vec3(topX1, topY, topZ1),
                Vec3(topX1, topY, topZ0),
                Vec3(topX0, topY, topZ0)
            )
            loftRings(listOf(r0, r1), capBottom = true, capTop = true) { idx -> if (idx == 0) aoBot else aoTop }
        }

        fun loftRings(
            rings: List<List<Vec3>>,
            capBottom: Boolean,
            capTop: Boolean,
            aoForRing: (Int) -> Float
        ) {
            if (rings.size < 2) return
            val n = rings[0].size
            for (ri in 0 until rings.size - 1) {
                val a = rings[ri]
                val b = rings[ri + 1]
                val aoA = aoForRing(ri)
                val aoB = aoForRing(ri + 1)
                val cax = a.sumOf { it.x.toDouble() }.toFloat() / n
                val cay = a.sumOf { it.y.toDouble() }.toFloat() / n
                val caz = a.sumOf { it.z.toDouble() }.toFloat() / n
                val cbx = b.sumOf { it.x.toDouble() }.toFloat() / n
                val cby = b.sumOf { it.y.toDouble() }.toFloat() / n
                val cbz = b.sumOf { it.z.toDouble() }.toFloat() / n
                val mx = (cax + cbx) * 0.5f
                val my = (cay + cby) * 0.5f
                val mz = (caz + cbz) * 0.5f

                for (i in 0 until n) {
                    val j = (i + 1) % n
                    val p0 = a[i]; val p1 = a[j]; val p2 = b[j]; val p3 = b[i]
                    val outX = (p0.x + p1.x + p2.x + p3.x) * 0.25f - mx
                    val outY = (p0.y + p1.y + p2.y + p3.y) * 0.25f - my
                    val outZ = (p0.z + p1.z + p2.z + p3.z) * 0.25f - mz
                    quad(
                        p0.x, p0.y, p0.z,
                        p1.x, p1.y, p1.z,
                        p2.x, p2.y, p2.z,
                        p3.x, p3.y, p3.z,
                        aoA, aoB, outX, outY, outZ
                    )
                }
            }
            if (capBottom) {
                val b = rings.first()
                val nEnd = rings.last()
                val cx = b.sumOf { it.x.toDouble() }.toFloat() / n
                val cy = b.sumOf { it.y.toDouble() }.toFloat() / n
                val cz = b.sumOf { it.z.toDouble() }.toFloat() / n
                val ex = nEnd.sumOf { it.x.toDouble() }.toFloat() / n
                val ey = nEnd.sumOf { it.y.toDouble() }.toFloat() / n
                val ez = nEnd.sumOf { it.z.toDouble() }.toFloat() / n
                val ao = aoForRing(0)
                val ox = cx - ex; val oy = cy - ey; val oz = cz - ez
                for (i in 0 until n) {
                    val p0 = b[i]; val p1 = b[(i + 1) % n]
                    tri(cx, cy, cz, p1.x, p1.y, p1.z, p0.x, p0.y, p0.z, ao, ao, ao, ox, oy, oz)
                }
            }
            if (capTop) {
                val t = rings.last()
                val nStart = rings.first()
                val cx = t.sumOf { it.x.toDouble() }.toFloat() / n
                val cy = t.sumOf { it.y.toDouble() }.toFloat() / n
                val cz = t.sumOf { it.z.toDouble() }.toFloat() / n
                val sx = nStart.sumOf { it.x.toDouble() }.toFloat() / n
                val sy = nStart.sumOf { it.y.toDouble() }.toFloat() / n
                val sz = nStart.sumOf { it.z.toDouble() }.toFloat() / n
                val ao = aoForRing(rings.size - 1)
                val ox = cx - sx; val oy = cy - sy; val oz = cz - sz
                for (i in 0 until n) {
                    val p0 = t[i]; val p1 = t[(i + 1) % n]
                    tri(cx, cy, cz, p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, ao, ao, ao, ox, oy, oz)
                }
            }
        }

        fun connectLoopsOutward(a: List<Vec3>, b: List<Vec3>, aoA: Float, aoB: Float, outwardSign: Float) {
            val n = a.size
            val mx = (a.sumOf { it.x.toDouble() } + b.sumOf { it.x.toDouble() }).toFloat() / (2f * n)
            val my = (a.sumOf { it.y.toDouble() } + b.sumOf { it.y.toDouble() }).toFloat() / (2f * n)
            val mz = (a.sumOf { it.z.toDouble() } + b.sumOf { it.z.toDouble() }).toFloat() / (2f * n)
            for (i in 0 until n) {
                val j = (i + 1) % n
                val p0 = a[i]; val p1 = a[j]; val p2 = b[j]; val p3 = b[i]
                val ox = ((p0.x + p1.x + p2.x + p3.x) * 0.25f - mx) * outwardSign
                val oy = ((p0.y + p1.y + p2.y + p3.y) * 0.25f - my) * outwardSign
                val oz = ((p0.z + p1.z + p2.z + p3.z) * 0.25f - mz) * outwardSign
                quad(p0.x, p0.y, p0.z, p1.x, p1.y, p1.z, p2.x, p2.y, p2.z, p3.x, p3.y, p3.z, aoA, aoB, ox, oy, oz)
            }
        }

        fun connectLoopsFront(outer: List<Vec3>, inner: List<Vec3>, aoOuter: Float, aoInner: Float) {
            val n = outer.size
            for (i in 0 until n) {
                val j = (i + 1) % n
                val o0 = outer[i]; val o1 = outer[j]; val i1 = inner[j]; val i0 = inner[i]
                quad(o0.x, o0.y, o0.z, o1.x, o1.y, o1.z, i1.x, i1.y, i1.z, i0.x, i0.y, i0.z, aoOuter, aoInner, 0f, 0f, 1f)
            }
        }

        fun octPrism(
            cx: Float, cz: Float, y0: Float, y1: Float, r0: Float, r1: Float,
            sides: Int, rotOffset: Float, aoBot: Float, aoTop: Float, capBot: Boolean, capTop: Boolean
        ) {
            val step = (Math.PI * 2.0 / sides).toFloat()
            val bot = ArrayList<Vec3>(sides)
            val top = ArrayList<Vec3>(sides)
            for (i in 0 until sides) {
                val ang = rotOffset + i * step
                val ca = cos(ang); val sa = sin(ang)
                bot.add(Vec3(cx + ca * r0, y0, cz + sa * r0))
                top.add(Vec3(cx + ca * r1, y1, cz + sa * r1))
            }
            loftRings(listOf(bot, top), capBottom = capBot, capTop = capTop) { idx -> if (idx == 0) aoBot else aoTop }
        }

        fun zOctPrism(
            cx: Float, cy: Float, z0: Float, z1: Float, r0: Float, r1: Float,
            sides: Int, rotOffset: Float, aoBack: Float, aoFront: Float, capBack: Boolean, capFront: Boolean
        ) {
            val step = (Math.PI * 2.0 / sides).toFloat()
            val back = ArrayList<Vec3>(sides)
            val front = ArrayList<Vec3>(sides)
            for (i in 0 until sides) {
                val ang = rotOffset + i * step
                val ca = cos(ang); val sa = sin(ang)
                back.add(Vec3(cx + ca * r0, cy + sa * r0, z0))
                front.add(Vec3(cx + ca * r1, cy + sa * r1, z1))
            }
            loftRings(listOf(back, front), capBottom = capBack, capTop = capFront) { idx -> if (idx == 0) aoBack else aoFront }
        }

        fun tubeAlongCurve(points: List<Vec3>, radius: Float, sides: Int, aoBot: Float, aoTop: Float) {
            if (points.size < 2) return
            val rings = ArrayList<List<Vec3>>(points.size)
            var refX = 0f; var refY = 1f; var refZ = 0f
            val step = (Math.PI * 2.0 / sides).toFloat()
            for (pi in points.indices) {
                val p = points[pi]
                val pPrev = points[maxOf(0, pi - 1)]
                val pNext = points[minOf(points.size - 1, pi + 1)]
                var tx = pNext.x - pPrev.x; var ty = pNext.y - pPrev.y; var tz = pNext.z - pPrev.z
                val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                tx /= tLen; ty /= tLen; tz /= tLen

                // Parallel-transport perpendicular basis (zero twist/pinching)
                val dot = tx * refX + ty * refY + tz * refZ
                var bx = refX - tx * dot; var by = refY - ty * dot; var bz = refZ - tz * dot
                var bLen = sqrt(bx * bx + by * by + bz * bz)
                if (bLen < 1e-4f) {
                    val ax = if (abs(tx) < 0.8f) 1f else 0f
                    val ay = if (abs(tx) < 0.8f) 0f else 1f
                    bx = ty * 0f - tz * ay; by = tz * ax - tx * 0f; bz = tx * ay - ty * ax
                    bLen = sqrt(bx * bx + by * by + bz * bz).coerceAtLeast(1e-5f)
                }
                bx /= bLen; by /= bLen; bz /= bLen
                refX = bx; refY = by; refZ = bz

                val nx = ty * bz - tz * by
                val ny = tz * bx - tx * bz
                val nz = tx * by - ty * bx

                val ring = ArrayList<Vec3>(sides)
                for (si in 0 until sides) {
                    val ang = si * step
                    val ca = cos(ang) * radius
                    val sa = sin(ang) * radius
                    ring.add(Vec3(p.x + bx * ca + nx * sa, p.y + by * ca + ny * sa, p.z + bz * ca + nz * sa))
                }
                rings.add(ring)
            }
            loftRings(rings, capBottom = true, capTop = true) { idx ->
                val t = idx.toFloat() / maxOf(1, rings.size - 1)
                aoBot + (aoTop - aoBot) * t
            }
        }

        fun toBatch(mat: MaterialId) = CpuMeshBatch(mat, data.copyOf(count * MeshBuilder.FLOATS_PER_VERTEX), count)
    }

    companion object {
        // Exact palette matching reference sheet
        const val SUIT_R = 0.910f; const val SUIT_G = 0.769f; const val SUIT_B = 0.157f // #E8C428
        const val DARK_R = 0.165f; const val DARK_G = 0.165f; const val DARK_B = 0.176f // #2A2A2D
        const val DEEP_R = 0.133f; const val DEEP_G = 0.133f; const val DEEP_B = 0.145f // #222225
        const val VISOR_R = 0.063f; const val VISOR_G = 0.063f; const val VISOR_B = 0.071f // #101012
        const val HOSE_R = 0.247f; const val HOSE_G = 0.247f; const val HOSE_B = 0.259f // #3F3F42
        const val TANK_R = 0.847f; const val TANK_G = 0.839f; const val TANK_B = 0.812f // #D8D6CF

        const val THIGH_LEN = 0.42f
        const val SHIN_LEN = 0.44f
        const val STANDING_HIP_Y = THIGH_LEN + SHIN_LEN // 0.86 m
        const val HIP_OFFSET_X = 0.095f

        const val TORSO_TO_NECK_Y = 0.56f
        const val SHOULDER_OFFSET_X = 0.205f
        const val SHOULDER_OFFSET_Y = 0.495f

        const val UPPER_ARM_LEN = 0.30f
        const val FOREARM_LEN = 0.28f
        // Standing total height: 0.86 + 0.56 + 0.36 = 1.78 m
        const val TOTAL_HEIGHT = 1.78f
    }
}
