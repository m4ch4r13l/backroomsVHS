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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Articulated low-poly hazmat explorer (~1.78 m tall) built purely in code with
 * hierarchical parent-child transforms in OpenGL ES 3.0.
 *
 * Palette: Pale desaturated hazmat yellow suit ([MaterialId.HAZMAT_SUIT]) with
 * matte black visor, gloves, boots, belt, harness straps & air tank ([MaterialId.HAZMAT_DARK]).
 *
 * Hierarchy:
 *   root (world pos + modelYawDeg aligning +Z forward with lookDir)
 *     ├─ torso (+ backpack, belt, harness straps)
 *     │    ├─ head (hood + dark visor — hidden for local 1st-person)
 *     │    ├─ leftUpperArm  -> leftForearm (black glove)
 *     │    └─ rightUpperArm -> rightForearm (black glove + handSocket)
 *     ├─ leftThigh  -> leftShin (black rubber boot resting on y = 0)
 *     └─ rightThigh -> rightShin
 */
class PlayerModel {

    private class GpuPart(val material: MaterialId, val vboId: Int, val vertexCount: Int)

    private var torsoParts: List<GpuPart> = emptyList()
    private var headParts: List<GpuPart> = emptyList()
    private var upperArmParts: List<GpuPart> = emptyList()
    private var forearmParts: List<GpuPart> = emptyList()
    private var thighParts: List<GpuPart> = emptyList()
    private var shinParts: List<GpuPart> = emptyList()
    private var wornRipTorsoParts: List<GpuPart> = emptyList()
    private var wornVisorCrackParts: List<GpuPart> = emptyList()

    // Cached GPU batches for held items (directly reusing MeshBuilder.buildHeldItemBatches)
    private val itemMeshCache = HashMap<ItemType, List<GpuPart>>()
    private var flashlightParts: List<GpuPart> = emptyList()
    private var isUploaded = false

    // Pre-allocated matrices to avoid per-frame GC churn
    private val rootMat = FloatArray(16)
    private val torsoMat = FloatArray(16)
    private val headMat = FloatArray(16)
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
        torsoParts = uploadPartList(buildTorsoParts())
        headParts = uploadPartList(buildHeadParts())
        upperArmParts = uploadPartList(buildUpperArmParts())
        forearmParts = uploadPartList(buildForearmParts())
        thighParts = uploadPartList(buildThighParts())
        shinParts = uploadPartList(buildShinParts())
        wornRipTorsoParts = uploadPartList(buildWornRipTorsoParts())
        wornVisorCrackParts = uploadPartList(buildWornVisorCrackParts())
        flashlightParts = uploadPartList(MeshBuilder.buildHeldItemBatches(item = null, isFlashlight = true))
        isUploaded = true
    }

    fun markContextLost() {
        torsoParts = emptyList()
        headParts = emptyList()
        upperArmParts = emptyList()
        forearmParts = emptyList()
        thighParts = emptyList()
        shinParts = emptyList()
        wornRipTorsoParts = emptyList()
        wornVisorCrackParts = emptyList()
        flashlightParts = emptyList()
        itemMeshCache.clear()
        isUploaded = false
    }

    fun release() {
        if (!isUploaded) return
        val all = ArrayList<GpuPart>(64)
        all.addAll(torsoParts)
        all.addAll(headParts)
        all.addAll(upperArmParts)
        all.addAll(forearmParts)
        all.addAll(thighParts)
        all.addAll(shinParts)
        all.addAll(wornRipTorsoParts)
        all.addAll(wornVisorCrackParts)
        all.addAll(flashlightParts)
        itemMeshCache.values.forEach { all.addAll(it) }
        for (p in all) {
            if (p.vboId != 0) GLES30.glDeleteBuffers(1, intArrayOf(p.vboId), 0)
        }
        markContextLost()
    }

    private fun getHeldParts(item: ItemType?, isFlashlight: Boolean): List<GpuPart> {
        if (isFlashlight || item == ItemType.FLASHLIGHT) return flashlightParts
        val key = item ?: return emptyList()
        return itemMeshCache.getOrPut(key) {
            uploadPartList(MeshBuilder.buildHeldItemBatches(item = key, isFlashlight = false))
        }
    }

    /**
     * Draws the articulated player in world space.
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
        strideBytes: Int,
        textures: ProceduralTextures,
        outTipWorld: FloatArray? = null
    ): Boolean {
        if (!isUploaded) return false

        // Align local +Z (chest, visor, toes) with PlayerState forward (sin yaw, 0, -cos yaw)
        val modelYawDeg = 180f - Math.toDegrees(state.yaw.toDouble()).toFloat()

        // In 1st person (hideHead), offset the body cleanly relative to the camera so torso,
        // collar, and harness straps never obstruct the view while legs/boots remain visible.
        // - Standing/Crouching/Sitting: shift backward behind the eye.
        // - Lying on bed: shift slightly toward the foot of the bed so neck stays behind the
        //   pillow camera and chest/legs stretch naturally down the mattress.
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

        // Torso pivoted at exact grounded hip height
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, pose.hipY, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(torsoMat, 0, pose.torsoRollDeg, 0f, 0f, 1f)

        // Head (child of torso)
        System.arraycopy(torsoMat, 0, headMat, 0, 16)
        Matrix.translateM(headMat, 0, 0f, TORSO_TO_NECK_Y, 0f)
        Matrix.rotateM(headMat, 0, pose.headYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(headMat, 0, pose.headPitchDeg, 1f, 0f, 0f)

        // Left arm
        System.arraycopy(torsoMat, 0, lUpperArmMat, 0, 16)
        Matrix.translateM(lUpperArmMat, 0, SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderXDeg, 1f, 0f, 0f)
        Matrix.rotateM(lUpperArmMat, 0, pose.lShoulderZDeg, 0f, 0f, 1f)

        System.arraycopy(lUpperArmMat, 0, lForearmMat, 0, 16)
        Matrix.translateM(lForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
        Matrix.rotateM(lForearmMat, 0, pose.lElbowXDeg, 1f, 0f, 0f)

        // Left leg
        System.arraycopy(rootMat, 0, lThighMat, 0, 16)
        Matrix.translateM(lThighMat, 0, HIP_OFFSET_X, pose.hipY, 0f)
        Matrix.rotateM(lThighMat, 0, pose.lThighXDeg, 1f, 0f, 0f)

        System.arraycopy(lThighMat, 0, lShinMat, 0, 16)
        Matrix.translateM(lShinMat, 0, 0f, -THIGH_LEN, 0f)
        Matrix.rotateM(lShinMat, 0, pose.lKneeXDeg, 1f, 0f, 0f)

        // Right leg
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

        drawParts(torsoParts, torsoMat, uModel, uIsEmissive, strideBytes, textures)
        if (!hideHead) drawParts(headParts, headMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(upperArmParts, lUpperArmMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(forearmParts, lForearmMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(thighParts, lThighMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(shinParts, lShinMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(thighParts, rThighMat, uModel, uIsEmissive, strideBytes, textures)
        drawParts(shinParts, rShinMat, uModel, uIsEmissive, strideBytes, textures)

        var wroteTip = false
        if (!hideRightArm) {
            System.arraycopy(torsoMat, 0, rUpperArmMat, 0, 16)
            Matrix.translateM(rUpperArmMat, 0, -SHOULDER_OFFSET_X, SHOULDER_OFFSET_Y, 0f)
            Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderXDeg, 1f, 0f, 0f)
            Matrix.rotateM(rUpperArmMat, 0, pose.rShoulderZDeg, 0f, 0f, 1f)

            System.arraycopy(rUpperArmMat, 0, rForearmMat, 0, 16)
            Matrix.translateM(rForearmMat, 0, 0f, -UPPER_ARM_LEN, 0f)
            Matrix.rotateM(rForearmMat, 0, pose.rElbowXDeg, 1f, 0f, 0f)

            drawParts(upperArmParts, rUpperArmMat, uModel, uIsEmissive, strideBytes, textures)
            drawParts(forearmParts, rForearmMat, uModel, uIsEmissive, strideBytes, textures)

            if (state.hasAnyHeldVisual) {
                wroteTip = drawHeldItemInSocket(
                    forearmMat = rForearmMat,
                    item = state.equippedItem,
                    isFlashlight = state.showVirtualFlashlight,
                    flashlightLit = state.flashlightOn,
                    uModel = uModel,
                    uIsEmissive = uIsEmissive,
                    strideBytes = strideBytes,
                    textures = textures,
                    outTipWorld = outTipWorld
                )
            }
        }
        return wroteTip
    }

    /**
     * Draws an inert fallen player corpse lying flat on the floor using the exact same
     * hazmat explorer VBOs (zero extra GPU memory).
     */
    fun drawCorpse(
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        uModel: Int,
        uIsEmissive: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        isWornNpc: Boolean = false
    ) {
        if (!isUploaded) return
        val modelYawDeg = 180f - Math.toDegrees(yawRad.toDouble()).toFloat()

        Matrix.setIdentityM(rootMat, 0)
        // Lay the suit flat on the floor (y + 0.14m keeps back/shoulders cleanly above carpet)
        Matrix.translateM(rootMat, 0, x, y + 0.14f, z)
        Matrix.rotateM(rootMat, 0, modelYawDeg, 0f, 1f, 0f)
        // Tilt backward -90 deg around X so standing +Y becomes horizontal along -Z
        Matrix.rotateM(rootMat, 0, -90f, 1f, 0f, 0f)
        // Shift pelvis slightly so body centers around death point
        Matrix.translateM(rootMat, 0, 0f, -0.78f, 0f)

        // Torso
        System.arraycopy(rootMat, 0, torsoMat, 0, 16)
        Matrix.translateM(torsoMat, 0, 0f, STANDING_HIP_Y, 0f)
        Matrix.rotateM(torsoMat, 0, if (isWornNpc) 11f else 6f, 0f, 0f, 1f)

        // Head slightly slumped to one side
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

        // Right arm splayed slightly differently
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
        drawParts(torsoParts, torsoMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(headParts, headMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        if (isWornNpc) {
            drawParts(wornRipTorsoParts, torsoMat, uModel, uIsEmissive, strideBytes, textures)
            drawParts(wornVisorCrackParts, headMat, uModel, uIsEmissive, strideBytes, textures)
        }
        drawParts(upperArmParts, lUpperArmMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(forearmParts, lForearmMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(upperArmParts, rUpperArmMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(forearmParts, rForearmMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(thighParts, lThighMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(shinParts, lShinMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(thighParts, rThighMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
        drawParts(shinParts, rShinMat, uModel, uIsEmissive, strideBytes, textures, suitOverride)
    }

    /**
     * Draws the local player's 1st-person right forearm + handSocket item in camera-aligned
     * world space (so it receives real Point Lights + flashlight Spot Light) after a depth clear
     * so it never clips into walls or doors.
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
        strideBytes: Int,
        textures: ProceduralTextures
    ) {
        if (!isUploaded || !state.hasAnyHeldVisual) {
            hasLocalTip = false
            return
        }

        // Build camera-aligned world transform (+X right, +Y up, -Z forward)
        Matrix.setIdentityM(vmArmMat, 0)
        Matrix.translateM(vmArmMat, 0, eyeX, eyeY, eyeZ)
        Matrix.rotateM(vmArmMat, 0, -Math.toDegrees(yawRad.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(vmArmMat, 0, Math.toDegrees(pitchRad.toDouble()).toFloat(), 1f, 0f, 0f)

        // Position forearm comfortably in the lower-right corner without blocking center reticle
        val bobX = pose.vmBobX
        val bobY = pose.vmBobY
        Matrix.translateM(vmArmMat, 0, 0.28f + bobX, -0.24f + bobY, -0.26f)
        // Flip model +Z to match camera forward -Z (and local -X becomes camera +X right)
        Matrix.rotateM(vmArmMat, 0, 180f, 0f, 1f, 0f)
        // Raise forearm forward (-90 deg around X maps hanging -Y along +Z forward) with slight inward cant
        Matrix.rotateM(vmArmMat, 0, -86f, 1f, 0f, 0f)
        Matrix.rotateM(vmArmMat, 0, 10f, 0f, 0f, 1f)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glUniform1i(uIsEmissive, 0)

        drawParts(forearmParts, vmArmMat, uModel, uIsEmissive, strideBytes, textures)

        hasLocalTip = drawHeldItemInSocket(
            forearmMat = vmArmMat,
            item = state.equippedItem,
            isFlashlight = state.showVirtualFlashlight,
            flashlightLit = state.flashlightOn,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
            strideBytes = strideBytes,
            textures = textures,
            outTipWorld = lastLocalTipWorld
        )
    }

    private fun drawHeldItemInSocket(
        forearmMat: FloatArray,
        item: ItemType?,
        isFlashlight: Boolean,
        flashlightLit: Boolean,
        uModel: Int,
        uIsEmissive: Int,
        strideBytes: Int,
        textures: ProceduralTextures,
        outTipWorld: FloatArray?
    ): Boolean {
        val parts = getHeldParts(item, isFlashlight)
        if (parts.isEmpty()) return false

        val tr = HeldItemTransforms.get(item, isFlashlight)

        // handSocket frame sits at the glove tip; +90° around X restores upright (+Y up, +Z aim forward)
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

        val suppressFlashLens = (isFlashlight || item == ItemType.FLASHLIGHT) && !flashlightLit
        drawParts(
            parts = parts,
            matrix = itemMat,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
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
        strideBytes: Int,
        textures: ProceduralTextures,
        suitOverride: MaterialId? = null,
        suppressLensEmissive: Boolean = false
    ) {
        GLES30.glUniformMatrix4fv(uModel, 1, false, matrix, 0)
        for (i in parts.indices) {
            val p = parts[i]
            val baseMat = if (suitOverride != null && p.material == MaterialId.HAZMAT_SUIT) suitOverride else p.material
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
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(resolvedMat))
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, p.vboId)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, strideBytes, 32)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, p.vertexCount)
        }
        GLES30.glUniform1i(uIsEmissive, 0)
    }

    private fun uploadPartList(batches: List<CpuMeshBatch>): List<GpuPart> {
        val out = ArrayList<GpuPart>(batches.size)
        for (b in batches) {
            if (b.vertexCount <= 0) continue
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            val fb = ByteBuffer.allocateDirect(b.vertices.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            fb.put(b.vertices)
            fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, b.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
            out.add(GpuPart(b.material, ids[0], b.vertexCount))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return out
    }

    private fun buildTorsoParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(180)
        val dark = BoxBuf(180)
        // Pelvis & chest hazmat suit blocks
        suit.box(-0.155f, -0.05f, -0.095f, 0.155f, 0.12f, 0.095f, 0.88f, 0.72f)
        suit.box(-0.168f, 0.12f, -0.105f, 0.168f, 0.56f, 0.105f, 1.0f, 0.78f)
        // Black belt
        dark.box(-0.172f, 0.07f, -0.112f, 0.172f, 0.14f, 0.112f, 0.90f, 0.70f)
        // Harness straps over shoulders/chest
        dark.box(-0.12f, 0.14f, 0.104f, -0.075f, 0.56f, 0.118f, 0.92f, 0.74f)
        dark.box(0.075f, 0.14f, 0.104f, 0.12f, 0.56f, 0.118f, 0.92f, 0.74f)
        dark.box(-0.12f, 0.38f, 0.106f, 0.12f, 0.43f, 0.122f, 0.95f, 0.76f)
        // Compact matte black air-filter backpack (-Z)
        dark.box(-0.125f, 0.18f, -0.22f, 0.125f, 0.50f, -0.105f, 0.95f, 0.70f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    private fun buildHeadParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(120)
        val dark = BoxBuf(120)
        // Collar / neck
        dark.box(-0.075f, -0.02f, -0.075f, 0.075f, 0.07f, 0.075f, 0.85f, 0.68f)
        // Rounded-boxy pale yellow hazmat hood/helmet (0.06..0.36m => 1.78m total)
        suit.box(-0.125f, 0.06f, -0.135f, 0.125f, 0.36f, 0.13f, 1.0f, 0.78f)
        // Matte black visor recessed on front (+Z)
        dark.box(-0.102f, 0.17f, 0.118f, 0.102f, 0.295f, 0.142f, 1.0f, 0.78f)
        // Chin respirator seal
        dark.box(-0.055f, 0.085f, 0.122f, 0.055f, 0.15f, 0.165f, 0.92f, 0.72f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    private fun buildUpperArmParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(60)
        val dark = BoxBuf(60)
        suit.box(-0.055f, -UPPER_ARM_LEN - 0.02f, -0.055f, 0.055f, 0.045f, 0.055f, 0.96f, 0.74f)
        // Black shoulder seam ring
        dark.box(-0.060f, -0.045f, -0.060f, 0.060f, 0.015f, 0.060f, 0.90f, 0.72f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    private fun buildForearmParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(60)
        val dark = BoxBuf(90)
        // Lower pale yellow sleeve
        suit.box(-0.048f, -FOREARM_LEN + 0.06f, -0.048f, 0.048f, 0.025f, 0.048f, 0.94f, 0.72f)
        // Black rubber cuff band
        dark.box(-0.054f, -FOREARM_LEN + 0.03f, -0.054f, 0.054f, -FOREARM_LEN + 0.085f, 0.054f, 0.92f, 0.72f)
        // Matte black hazmat glove ending near handSocket
        dark.box(-0.050f, -FOREARM_LEN - 0.08f, -0.045f, 0.050f, -FOREARM_LEN + 0.035f, 0.052f, 0.92f, 0.70f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    private fun buildThighParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(60)
        val dark = BoxBuf(60)
        suit.box(-0.072f, -THIGH_LEN - 0.01f, -0.074f, 0.072f, 0.04f, 0.074f, 0.92f, 0.70f)
        // Subtle matte black knee pad guard (+Z)
        dark.box(-0.060f, -THIGH_LEN - 0.02f, 0.056f, 0.060f, -THIGH_LEN + 0.08f, 0.086f, 0.92f, 0.74f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    private fun buildShinParts(): List<CpuMeshBatch> {
        val suit = BoxBuf(60)
        val dark = BoxBuf(90)
        // Lower yellow pant leg
        suit.box(-0.062f, -SHIN_LEN + 0.14f, -0.064f, 0.062f, 0.02f, 0.064f, 0.88f, 0.68f)
        // Matte black boot shaft
        dark.box(-0.068f, -SHIN_LEN, -0.072f, 0.068f, -SHIN_LEN + 0.16f, 0.072f, 0.88f, 0.66f)
        // Flat boot toe ending precisely at y = -SHIN_LEN (0.0m in world when grounded!)
        dark.box(-0.068f, -SHIN_LEN, 0.04f, 0.068f, -SHIN_LEN + 0.095f, 0.165f, 0.86f, 0.62f)
        return listOf(suit.toBatch(MaterialId.HAZMAT_SUIT), dark.toBatch(MaterialId.HAZMAT_DARK))
    }

    /** Torn dark under-suit gashes & grime patches layered on fallen NPC explorer torsos. */
    private fun buildWornRipTorsoParts(): List<CpuMeshBatch> {
        val dark = BoxBuf(96)
        val rust = BoxBuf(60)
        // Diagonal chest tear exposing dark lining
        dark.box(-0.11f, 0.24f, 0.103f, 0.04f, 0.31f, 0.119f, 0.72f, 0.56f)
        dark.box(-0.02f, 0.19f, 0.103f, 0.12f, 0.25f, 0.118f, 0.72f, 0.56f)
        // Left shoulder rip & torn hip patch
        dark.box(-0.174f, 0.40f, -0.05f, -0.156f, 0.51f, 0.06f, 0.68f, 0.52f)
        dark.box(0.06f, 0.01f, 0.092f, 0.156f, 0.09f, 0.108f, 0.68f, 0.54f)
        // Dried stain & tape repair strip across chest
        rust.box(-0.14f, 0.44f, 0.104f, -0.04f, 0.49f, 0.120f, 0.78f, 0.62f)
        return listOf(dark.toBatch(MaterialId.HAZMAT_DARK), rust.toBatch(MaterialId.BASEBOARD))
    }

    /** Cracked visor scar & weathered hood scuff for fallen NPC explorer helmets. */
    private fun buildWornVisorCrackParts(): List<CpuMeshBatch> {
        val crack = BoxBuf(48)
        crack.box(-0.065f, 0.21f, 0.141f, 0.035f, 0.228f, 0.148f, 0.92f, 0.85f)
        crack.box(0.01f, 0.225f, 0.141f, 0.028f, 0.285f, 0.148f, 0.92f, 0.85f)
        return listOf(crack.toBatch(MaterialId.METAL))
    }

    private class BoxBuf(initialVerts: Int) {
        private var data = FloatArray(initialVerts * MeshBuilder.FLOATS_PER_VERTEX)
        private var count = 0

        private fun ensure(extra: Int) {
            val need = (count + extra) * MeshBuilder.FLOATS_PER_VERTEX
            if (need > data.size) data = data.copyOf(maxOf(data.size * 2, need))
        }

        private fun v(x: Float, y: Float, z: Float, u: Float, vv: Float, ao: Float, nx: Float, ny: Float, nz: Float) {
            val i = count * MeshBuilder.FLOATS_PER_VERTEX
            data[i] = x; data[i + 1] = y; data[i + 2] = z
            data[i + 3] = nx; data[i + 4] = ny; data[i + 5] = nz
            data[i + 6] = u; data[i + 7] = vv; data[i + 8] = ao
            count++
        }

        private fun quad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            ensure(6)
            v(x0, y0, z0, u0, v0, ao0, nx, ny, nz)
            v(x1, y1, z1, u1, v1, ao1, nx, ny, nz)
            v(x2, y2, z2, u2, v2, ao2, nx, ny, nz)
            v(x0, y0, z0, u0, v0, ao0, nx, ny, nz)
            v(x2, y2, z2, u2, v2, ao2, nx, ny, nz)
            v(x3, y3, z3, u3, v3, ao3, nx, ny, nz)
        }

        fun box(minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float, aoTop: Float, aoBot: Float) {
            val sx = (maxX - minX) * 2.0f
            val sy = (maxY - minY) * 2.0f
            val sz = (maxZ - minZ) * 2.0f
            quad(minX, minY, maxZ, 0f, sy, aoBot, maxX, minY, maxZ, sx, sy, aoBot, maxX, maxY, maxZ, sx, 0f, aoTop, minX, maxY, maxZ, 0f, 0f, aoTop, 0f, 0f, 1f)
            quad(maxX, minY, minZ, 0f, sy, aoBot, minX, minY, minZ, sx, sy, aoBot, minX, maxY, minZ, sx, 0f, aoTop, maxX, maxY, minZ, 0f, 0f, aoTop, 0f, 0f, -1f)
            quad(maxX, minY, maxZ, 0f, sy, aoBot, maxX, minY, minZ, sz, sy, aoBot, maxX, maxY, minZ, sz, 0f, aoTop, maxX, maxY, maxZ, 0f, 0f, aoTop, 1f, 0f, 0f)
            quad(minX, minY, minZ, 0f, sy, aoBot, minX, minY, maxZ, sz, sy, aoBot, minX, maxY, maxZ, sz, 0f, aoTop, minX, maxY, minZ, 0f, 0f, aoTop, -1f, 0f, 0f)
            quad(minX, maxY, maxZ, 0f, sz, aoTop, maxX, maxY, maxZ, sx, sz, aoTop, maxX, maxY, minZ, sx, 0f, aoTop, minX, maxY, minZ, 0f, 0f, aoTop, 0f, 1f, 0f)
            quad(minX, minY, minZ, 0f, sz, aoBot, maxX, minY, minZ, sx, sz, aoBot, maxX, minY, maxZ, sx, 0f, aoBot, minX, minY, maxZ, 0f, 0f, aoBot, 0f, -1f, 0f)
        }

        fun toBatch(mat: MaterialId) = CpuMeshBatch(mat, data.copyOf(count * MeshBuilder.FLOATS_PER_VERTEX), count)
    }

    companion object {
        const val THIGH_LEN = 0.42f
        const val SHIN_LEN = 0.44f
        const val STANDING_HIP_Y = THIGH_LEN + SHIN_LEN // 0.86 m
        const val HIP_OFFSET_X = 0.095f

        const val TORSO_TO_NECK_Y = 0.56f
        const val SHOULDER_OFFSET_X = 0.225f
        const val SHOULDER_OFFSET_Y = 0.50f

        const val UPPER_ARM_LEN = 0.32f
        const val FOREARM_LEN = 0.30f
        // Standing total height: 0.86 + 0.56 + 0.36 = 1.78 m
        const val TOTAL_HEIGHT = 1.78f
    }
}
