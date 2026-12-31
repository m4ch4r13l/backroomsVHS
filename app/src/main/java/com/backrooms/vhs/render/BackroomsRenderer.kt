package com.backrooms.vhs.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.backrooms.vhs.game.BuildHudSnapshot
import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.ChalkHudSnapshot
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.ChalkStickerModeManager
import com.backrooms.vhs.game.EntityAI
import com.backrooms.vhs.game.EntityBehavior
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.HOWLER_CONFIG
import com.backrooms.vhs.game.HowlerAI
import com.backrooms.vhs.game.HowlerState
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.NoiseEvent
import com.backrooms.vhs.game.NoiseType
import com.backrooms.vhs.game.NotePlacementHudSnapshot
import com.backrooms.vhs.game.NotePlacementModeManager
import com.backrooms.vhs.game.PlayerState
import com.backrooms.vhs.game.PlayerVisualState
import com.backrooms.vhs.game.ProceduralAudioEngine
import com.backrooms.vhs.game.SanityHallucinationSystem
import com.backrooms.vhs.game.SmokeCloud
import com.backrooms.vhs.game.ThrownCan
import com.backrooms.vhs.game.ThrownFlare
import com.backrooms.vhs.game.WorldNote
import com.backrooms.vhs.map.ExplorationMapManager
import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.AABBRaycast
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.GpuMeshBatch
import com.backrooms.vhs.world.LampNode
import com.backrooms.vhs.world.Level0Zone
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.MaterialId
import com.backrooms.vhs.world.MeshBuilder
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import com.backrooms.vhs.world.ZoneType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

data class HudSnapshot(
    val level: LevelType = LevelType.LEVEL_0,
    val level0Zone: Level0Zone = Level0Zone.SAFE,
    val zone: ZoneType = ZoneType.SAFE,
    val health: Float = 100f,
    val sanity: Float = 100f,
    val battery: Float = 100f,
    val stamina: Float = 100f,
    val flashlightOn: Boolean = false,
    val holdingFlashlight: Boolean = false,
    val isCrouching: Boolean = false,
    val isSprinting: Boolean = false,
    val isHidden: Boolean = false,
    val isHiddenInLocker: Boolean = false,
    val isEntityBlinded: Boolean = false,
    val entityBehavior: EntityBehavior = EntityBehavior.PATROL,
    val elapsedTimeSec: Float = 0f,
    val entityDistance: Float = 30f,
    val entityChasing: Boolean = false,
    val targetLabel: String? = null,
    val targetType: PropType? = null,
    val targetStructureId: String? = null,
    val targetIsTransition: Boolean = false,
    val targetIsDismantlable: Boolean = false,
    val targetIsDoor: Boolean = false,
    val targetIsContainer: Boolean = false,
    val targetCanLoot: Boolean = false,
    val targetHasInteract: Boolean = false,
    val dismantleProgress: Float = 0f,
    val playerX: Float = 18.75f,
    val playerZ: Float = 20.5f,
    val playerYawRad: Float = 0f,
    val mapVersion: Int = 0,
    val inDarkZone: Boolean = false,
    val creativeMode: Boolean = false,
    val blindOverlayAlpha: Float = 0f,
    val level1Floor: Int = 0,
    val level1PowerState: com.backrooms.vhs.world.Level1PowerState = com.backrooms.vhs.world.Level1PowerState.LIGHT_ON,
    val level1ZoneName: String = "",
    val activeChunksCount: Int = 0,
    val portalPreviewCount: Int = 0,
    val stairFadeAlpha: Float = 0f,
    val level1EntityName: String = "",
    val equippedItem: ItemType? = null,
    val extinguisherChargePct: Float = 100f,
    val isSprayingExtinguisher: Boolean = false,
    val howlerActive: Boolean = false,
    val howlerState: HowlerState = HowlerState.PATROL,
    val howlerDistance: Float = 999f,
    val build: BuildHudSnapshot = BuildHudSnapshot(),
    val chalk: ChalkHudSnapshot = ChalkHudSnapshot(),
    val notePlacement: NotePlacementHudSnapshot = NotePlacementHudSnapshot()
)

interface GameRenderCallbacks {
    fun onHudSnapshot(snapshot: HudSnapshot)
    fun onResourcesCollected(primary: ItemType, amount: Int, secondary: ItemType?, secondaryAmount: Int, label: String)
    fun onContainerLooted(prop: WorldProp)
    fun onDoorToggled(isOpen: Boolean)
    fun onStructurePlaced(type: PropType): Boolean
    fun onPlayerDied(
        timeSec: Int,
        level: LevelType,
        deathX: Float,
        deathY: Float,
        deathZ: Float,
        deathYawRad: Float,
        floor: Int
    )
    fun onPlayerCaught(
        deathX: Float,
        deathY: Float,
        deathZ: Float,
        deathYawRad: Float,
        level: LevelType,
        floor: Int
    )
    fun onLevelChanged(level: LevelType)
    fun onOpenCraftingBench()
    fun onOpenStorageCrate(structureId: String)
    fun onOpenCorpseBackpack(corpseId: String, isNpcExplorer: Boolean = false)
    fun onOpenCrtDesk()
    fun onPickupItem(
        item: ItemType,
        count: Int,
        batteryPct: Float?,
        vhsTapeId: Int,
        label: String,
        dropId: String?
    )
    fun onFlashlightBatteryChanged(newBatteryPct: Float) {}
    fun onExtinguisherChargeChanged(newChargePct: Float) {}
    fun onExtinguisherDepleted() {}
    fun getChalkTapeCount(): Int = 0
    fun getNoteItemCount(): Int = 0
    fun getPlayerAuthorTag(): String = "EXPLORADOR"
    fun onReadWorldNote(note: WorldNote) {}
    fun onWorldNotePlacedSync(note: WorldNote) {}
    fun onCorpsesExpired(expiredIds: List<String>) {}
    fun onConsumeHotbarItem(item: ItemType): Boolean
    fun onNoClipRelicExamined()
    fun onToast(message: String)
    fun hasCrowbar(): Boolean
    fun canPlaceStructure(type: PropType): Boolean
    fun onBuiltStructureDismantled(type: PropType)
    fun onDoorToggledSync(doorId: String, level: LevelType, isOpen: Boolean) {}
    fun onStructurePlacedSync(record: com.backrooms.vhs.map.PlacedStructureRecord) {}
    fun onStructureRemovedSync(structureId: String, level: LevelType) {}
    fun onContainerLootedSync(containerId: String, level: LevelType) {}
    fun onFlareThrownSync(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float) {}
    fun onCanThrownSync(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float) {}
    fun onExtinguisherUsedSync(ox: Float, oy: Float, oz: Float, fx: Float, fz: Float, blindEntity: Boolean) {}
    fun onChalkPlacedSync(mark: ChalkMark) {}
    fun onEntityBlindedSync(durationSec: Float) {}
    fun onHowlerBlindSync(entityId: String, x: Float, z: Float, dirX: Float, dirZ: Float) {}
    fun onInteractNpc(npc: com.backrooms.vhs.world.Level1Npc) {}
}

class BackroomsRenderer(
    private val chunkManager: ChunkManager,
    private val mapManager: ExplorationMapManager,
    private val player: PlayerState,
    private val entity: EntityAI,
    private val howler: HowlerAI,
    private val audioEngine: ProceduralAudioEngine,
    private val buildMode: BuildModeManager,
    private val chalkMode: ChalkStickerModeManager,
    private val notePlacementMode: NotePlacementModeManager,
    private val callbacks: GameRenderCallbacks
) : GLSurfaceView.Renderer {

    private var fboWidth = 480
    private var fboHeight = 270

    private var fboId = 0
    private var fboColorTexId = 0
    private var fboDepthRboId = 0
    private var fboReady = false

    private var sceneProgram = 0
    private var flareProgram = 0
    private var lineProgram = 0
    private var vhsProgram = 0

    // Scene uniforms
    private var uViewProj = 0
    private var uModel = 0
    private var uTex = 0
    private var uCamPos = 0
    private var uFlashDir = 0
    private var uFlashOn = 0
    private var uFlashBattery = 0
    private var uFogColor = 0
    private var uFogDensity = 0
    private var uAmbientColor = 0
    private var uTime = 0
    private var uIsEmissive = 0
    private var uIsGlitch = 0
    private var uLightCount = 0
    private var uLightPosRadius = 0
    private var uLightColorIntensity = 0

    // Flare billboard uniforms
    private var uFlareViewProj = 0
    private var uFlareCamRight = 0
    private var uFlareCamUp = 0
    private var uFlarePos = 0
    private var uFlareSize = 0
    private var uFlareTex = 0
    private var uFlareColorAlpha = 0

    // Line uniforms
    private var uLineViewProj = 0
    private var uLineColor = 0

    // VHS uniforms
    private var uVhsTex = 0
    private var uVhsTime = 0
    private var uVhsDistortion = 0
    private var uVhsGrain = 0
    private var uVhsScanline = 0
    private var uVhsChroma = 0
    private var uVhsVignette = 0
    private var uVhsDamage = 0
    private var uVhsTransition = 0
    private var uVhsTexelSize = -1

    // Smoothed VHS post-process state (starts clean/calm)
    private var vhsSmoothedDistortion = 0.0f
    private var vhsSmoothedGrain = 0.02f
    private var vhsSmoothedScanline = 0.04f
    private var vhsSmoothedChroma = 0.0004f
    private var vhsSmoothedVignette = 0.14f

    private val textures = ProceduralTextures()
    private val lightManager = LightManager()
    private var quadVbo = 0
    private var flareVbo = 0
    private var highlightVbo = 0
    private val howlerModel = HowlerModel()
    private val howlerAnimator = HowlerAnimator()
    private val hallucinationSystem = SanityHallucinationSystem()
    private val level1EntityModels = Level1EntityModels()
    private val level1NpcModel = Level1NpcModel()
    private val entityAnimator = EntityAnimator()
    private val playerModel = PlayerModel()
    private val localPlayerAnimator = PlayerAnimator()
    private val remotePlayerAnimators = HashMap<String, PlayerAnimator>()
    private val buildPreviewRenderer = BuildPreviewRenderer()
    private var lastAttackAnimCount = 0
    private var lastHowlerAttackCount = 0
    private var onlineHowlTimerSec = 7.5f
    private var lastHowlerObservedState = HowlerState.PATROL
    private var woodDoorVbo = 0
    private var woodDoorVertexCount = 0
    private var metalDoorVbo = 0
    private var metalDoorVertexCount = 0

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16)
    private val doorModelMatrix = FloatArray(16)
    private val lookDir = FloatArray(3)
    private val camRight = FloatArray(3)
    private val camUp = FloatArray(3)
    private val highlightData = FloatArray(24 * 3)
    private val highlightBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(highlightData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private val nearbyColliders = ArrayList<AABB>(96)
    private val nearbyWalls = ArrayList<AABB>(96)
    private val nearbyLosBlockers = ArrayList<AABB>(128)
    private val nearbyProps = ArrayList<WorldProp>(32)
    private val nearbyDoors = ArrayList<DoorInstance>(16)

    // Dynamic tactical gameplay objects
    private val thrownFlares = ArrayList<ThrownFlare>(8)
    private val thrownCans = ArrayList<ThrownCan>(8)
    private val smokeClouds = ArrayList<SmokeCloud>(16)
    private val pendingRemoteFlares = ConcurrentLinkedQueue<ThrownFlare>()
    private val pendingRemoteCans = ConcurrentLinkedQueue<ThrownCan>()
    private val pendingRemoteSmokeClouds = ConcurrentLinkedQueue<SmokeCloud>()
    private val pendingServerDoorBangs = ConcurrentLinkedQueue<Pair<Float, Float>>()
    @Volatile private var pendingServerCaught: Boolean = false
    @Volatile private var pendingServerHowlerHitDamage: Float = 0f
    @Volatile private var pendingRemoteBlindSec: Float = 0f
    private val noiseEvents = ArrayList<NoiseEvent>(16)
    private val flareLamps = ArrayList<LampNode>(8)
    private class HandFlare(
        val x: Float, val y: Float, val z: Float,
        val r: Float, val g: Float, val b: Float,
        val size: Float, val alpha: Float
    )
    private val handFlares = ArrayList<HandFlare>(8)
    private val remoteTipScratch = FloatArray(3)
    private var localVisualState = PlayerVisualState(id = "local")
    private var eyeWorldX = 0f
    private var eyeWorldY = 0f
    private var eyeWorldZ = 0f
    private var debugDummyX = 0f
    private var debugDummyZ = 0f
    private var debugDummyYaw = 0f
    private var debugDummyAnchored = false
    private var debugDummyTime = 0f
    private var debugDummyVisualState = PlayerVisualState(id = "debug_remote")
    private val debugHeldCycle: List<ItemType?> = listOf(
        ItemType.FLASHLIGHT,
        ItemType.EXTINGUISHER,
        ItemType.FLARE,
        ItemType.STABLE_LAMP,
        ItemType.ALMOND_WATER,
        ItemType.EMPTY_CAN,
        ItemType.CROWBAR,
        ItemType.CHALK_TAPE
    )
    private val chalkDecalRenderer = ChalkDecalRenderer()
    private val throwArcData = FloatArray(36 * 3) // 18 parabolic segments
    private val throwArcBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(throwArcData.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var throwArcVbo = 0
    private var lockerReturnX = 0f
    private var lockerReturnZ = 0f
    private var stepNoiseTimer = 0f

    private var viewportWidth = 1280
    private var viewportHeight = 720
    private var lastFrameNs = System.nanoTime()
    private var simTimeSec = 0f
    private var lastHudPostSec = 0f
    private var lastMapCellX = Int.MIN_VALUE
    private var lastMapCellZ = Int.MIN_VALUE
    private var transitionNoise = 0f
    private var transitionTarget: LevelType? = null
    private var transitionSwapped = false

    @Volatile var moveInputX = 0f
    @Volatile var moveInputY = 0f
    @Volatile var pendingYawDelta = 0f
    @Volatile var pendingPitchDelta = 0f
    @Volatile var externalLookRateX = 0f
    @Volatile var externalLookRateY = 0f
    @Volatile var isHoldingDismantle = false
    @Volatile var isHoldingSprint = false
    @Volatile var isHoldingExtinguisher = false
    @Volatile var localExtinguisherChargePct = 100f
    @Volatile var isPaused = false
    @Volatile var isTitleMode = true
    @Volatile var isGameOver = false
    @Volatile var isCreativeMode = false
    @Volatile var localEquippedItem: ItemType? = null
    @Volatile var remotePlayers: List<PlayerVisualState> = emptyList()
    @Volatile var debugRemotePlayerEnabled: Boolean = false
    @Volatile var isEntityAuthoritative: Boolean = true
    @Volatile var radioTransmitting: Boolean = false
    @Volatile var radioReceiving: Boolean = false
    @Volatile var onMultiplayerTick: ((dt: Float, localState: PlayerVisualState, level: LevelType, inAnomaly: Boolean) -> List<PlayerVisualState>)? = null
    @Volatile var onLocalNoiseSync: ((type: NoiseType, x: Float, z: Float, radius: Float, priority: Int, ts: Long) -> Unit)? = null

    fun emitNoiseEvent(x: Float, z: Float, radius: Float, type: NoiseType = NoiseType.WALK) {
        val ev = NoiseEvent(
            x = x,
            z = z,
            radius = radius,
            ttl = 1.1f,
            type = type,
            priority = type.priority,
            ts = System.currentTimeMillis()
        )
        synchronized(noiseEvents) {
            if (noiseEvents.size < 24) {
                noiseEvents.add(ev)
            }
        }
    }

    private fun pushUnifiedNoise(type: NoiseType, x: Float, z: Float, ttl: Float = 1.1f, syncOnline: Boolean = true) {
        val ev = NoiseEvent.create(type = type, x = x, z = z, ttl = ttl)
        synchronized(noiseEvents) {
            if (noiseEvents.size < 24) {
                noiseEvents.add(ev)
            }
        }
        if (syncOnline) {
            onLocalNoiseSync?.invoke(ev.type, ev.x, ev.z, ev.radius, ev.priority, ev.ts)
        }
    }

    fun spawnRemoteFlare(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float, grounded: Boolean = false) {
        if (pendingRemoteFlares.size < 24) {
            pendingRemoteFlares.add(ThrownFlare(x = x, y = y, z = z, vx = vx, vy = vy, vz = vz, lifeLeft = lifeLeft.coerceIn(0.5f, 35f), grounded = grounded))
        }
    }

    fun spawnRemoteCan(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float = 8f, bounced: Boolean = false) {
        if (pendingRemoteCans.size < 24) {
            pendingRemoteCans.add(ThrownCan(x = x, y = y, z = z, vx = vx, vy = vy, vz = vz, bounced = bounced, lifeLeft = lifeLeft.coerceIn(0.5f, 20f)))
        }
    }

    fun spawnRemoteSmokeCloud(x: Float, y: Float, z: Float, radius: Float, maxRadius: Float, lifeLeft: Float, maxLife: Float) {
        if (pendingRemoteSmokeClouds.size < 36) {
            pendingRemoteSmokeClouds.add(
                SmokeCloud(
                    x = x,
                    y = y,
                    z = z,
                    radius = radius.coerceAtLeast(0.4f),
                    maxRadius = maxRadius.coerceAtLeast(1.0f),
                    lifeLeft = lifeLeft.coerceIn(0.3f, 10f),
                    maxLife = maxLife.coerceAtLeast(1f)
                )
            )
        }
    }

    fun spawnRemoteExtinguisher(ox: Float, oy: Float, oz: Float, fx: Float, fz: Float) {
        for (i in 0..3) {
            val d = i * 0.85f
            if (pendingRemoteSmokeClouds.size < 36) {
                pendingRemoteSmokeClouds.add(
                    SmokeCloud(
                        x = ox + fx * d,
                        y = (oy - 0.08f * i + (i % 2) * 0.16f).coerceAtLeast(0.45f),
                        z = oz + fz * d,
                        radius = 0.75f,
                        maxRadius = 3.1f,
                        lifeLeft = 6.5f,
                        maxLife = 6.5f
                    )
                )
            }
        }
    }

    fun triggerRemoteEntityBlind(durationSec: Float) {
        pendingRemoteBlindSec = maxOf(pendingRemoteBlindSec, durationSec.coerceIn(0.5f, 8f))
    }

    fun triggerServerDoorBang(x: Float, z: Float) {
        if (pendingServerDoorBangs.size < 8) {
            pendingServerDoorBangs.add(x to z)
        }
    }

    fun triggerServerPlayerCaught() {
        pendingServerCaught = true
    }

    fun triggerServerHowlerHit(damage: Float) {
        pendingServerHowlerHitDamage = maxOf(pendingServerHowlerHitDamage, damage.coerceIn(10f, 100f))
    }

    @Volatile var requestPlaceStructure: PropType? = null
    @Volatile var requestInteractProp = false
    @Volatile var requestResetSeed: Long? = null
    @Volatile var requestToggleFlashlight = false
    @Volatile var requestJump = false
    @Volatile var requestToggleCrouch = false
    @Volatile var requestUseHotbar: ItemType? = null
    @Volatile var requestConfirmBuild = false
    @Volatile var requestDismantleBuilt = false
    @Volatile var requestConfirmChalk = false
    @Volatile var requestConfirmNotePlacement = false
    @Volatile var requestRespawnAtBase = false
    @Volatile var pendingAlmondWaterHeal = false
    @Volatile var pendingBatteryRecharge = false
    @Volatile var pendingSetFlashlightBattery: Float? = null
    @Volatile var requestSwitchLevelFloor: Pair<LevelType, Int>? = null
    @Volatile var requestTeleportToNearestStair = false
    @Volatile var requestCyclePowerState = false
    @Volatile var requestToggleDebugHowler = false
    private var powerCycleTimerSec = 0f
    private var stairCooldownSec = 0f
    private var stairFadeAlpha = 0f
    private var pendingStairTarget: com.backrooms.vhs.world.StairPortal? = null
    private var stairFadePeakSwapped = false
    private var lastL1EntityRollSec = -99f
    private var corpsePruneTimerSec = 0f
    private var noteDiscoveryTimerSec = 0f
    private var lastReportedBatteryPct = 100f
    private var extinguisherSmokeTimer = 0f
    private var extinguisherSyncTimer = 0f
    private var extinguisherBlindToastCooldown = 0f
    private var lastReportedExtCharge = 100f
    private val chunkModelMatrix = FloatArray(16)
    private val nearbySurfaceBoxes = ArrayList<AABB>(32)
    @Volatile var pendingBandageHeal = false

    private var currentTargetProp: WorldProp? = null
    private var currentTargetDoor: DoorInstance? = null
    private var currentTargetNote: WorldNote? = null
    private var glAssetsReady = false
    private var warmupFramesLeft = 2
    private var initStep = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        // Defer shader compilation, texture generation, and FBO creation out of onSurfaceCreated
        // so GLSurfaceView presents its initial frame immediately and never stalls SurfaceSyncGroup.
        glAssetsReady = false
        warmupFramesLeft = 2
        initStep = 0
        fboId = 0
        fboColorTexId = 0
        fboDepthRboId = 0
        fboReady = false
        sceneProgram = 0
        flareProgram = 0
        lineProgram = 0
        vhsProgram = 0
        uVhsTexelSize = -1
        quadVbo = 0
        flareVbo = 0
        highlightVbo = 0
        throwArcVbo = 0
        howlerModel.markContextLost()
        playerModel.markContextLost()
        buildPreviewRenderer.markContextLost()
        chalkDecalRenderer.onContextLost()
        woodDoorVbo = 0
        woodDoorVertexCount = 0
        metalDoorVbo = 0
        metalDoorVertexCount = 0

        Matrix.setIdentityM(identityMatrix, 0)
        for (chunk in chunkManager.getLoadedChunks()) {
            chunk.gpuBatches = emptyList()
            chunk.dirtyMesh = true
        }
        val (sx, sz) = chunkManager.getSafeSpawnPoint()
        chunkManager.requestChunksAround(sx, sz)
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        Matrix.perspectiveM(projMatrix, 0, 72f, viewportWidth.toFloat() / viewportHeight.toFloat(), 0.08f, 52f)
        if (glAssetsReady) {
            recreateVhsFbo(viewportWidth, viewportHeight)
        }
    }

    private fun wrappedTimeSec(): Float {
        val t = simTimeSec % 3600f
        return if (t.isFinite() && t >= 0f) t else 0f
    }

    private fun safeUniformFloat(v: Float, min: Float, max: Float, fallback: Float): Float {
        return if (v.isFinite()) v.coerceIn(min, max) else fallback
    }

    private fun resetBaseGlState(w: Int, h: Int, clearR: Float, clearG: Float, clearB: Float) {
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glViewport(0, 0, w, h)
        GLES30.glClearColor(clearR, clearG, clearB, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
    }

    private fun restoreOpaqueDepthState() {
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glColorMask(true, true, true, true)
    }

    override fun onDrawFrame(gl: GL10?) {
        val level = chunkManager.currentLevel
        if (!glAssetsReady) {
            // Emit fast clear frames first so Android SurfaceSyncGroup completes in < 20ms.
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            resetBaseGlState(viewportWidth, viewportHeight, level.fogR, level.fogG, level.fogB)
            if (warmupFramesLeft > 0) {
                warmupFramesLeft--
                lastFrameNs = System.nanoTime()
                return
            }
            when (initStep) {
                0 -> {
                    textures.loadAll()
                    initStep = 1
                }

                1 -> {
                    flareProgram = Shaders.compileProgram(Shaders.FLARE_VERTEX, Shaders.FLARE_FRAGMENT)
                    lineProgram = Shaders.compileProgram(Shaders.LINE_VERTEX, Shaders.LINE_FRAGMENT)
                    vhsProgram = Shaders.compileProgram(Shaders.VHS_VERTEX, Shaders.VHS_FRAGMENT)
                    createFullscreenQuad()
                    createFlareQuad()
                    createHighlightBuffer()
                    createThrowArcBuffer()
                    createEntityMesh()
                    level1EntityModels.initGl()
                    level1NpcModel.initGl()
                    createDoorMeshes()
                    buildPreviewRenderer.initGl()
                    chalkDecalRenderer.init()
                    recreateVhsFbo(viewportWidth, viewportHeight)
                    initStep = 2
                }

                else -> {
                    sceneProgram = Shaders.compileProgram(Shaders.SCENE_VERTEX, Shaders.SCENE_FRAGMENT)
                    cacheUniforms()
                    glAssetsReady = true
                }
            }
            lastFrameNs = System.nanoTime()
            return
        }

        // Strict baseline reset on screen framebuffer at start of every frame
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        resetBaseGlState(viewportWidth, viewportHeight, level.fogR, level.fogG, level.fogB)

        val now = System.nanoTime()
        val dt = ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = now
        simTimeSec += dt

        handlePendingCommands()
        disposeQueuedVbos()

        if (!isTitleMode && !isPaused && !isGameOver) {
            updateGameplay(dt)
        } else if (isTitleMode) {
            audioEngine.isWalking = false
            audioEngine.isSprayingExtinguisher = false
            audioEngine.entityProximity = 0.04f
            audioEngine.staticIntensity = 0.12f
        } else {
            audioEngine.isWalking = false
            audioEngine.isSprayingExtinguisher = false
        }

        audioEngine.activeLevelId = chunkManager.currentLevel.id
        audioEngine.level1PowerOrdinal = chunkManager.powerState.ordinal

        chunkManager.requestChunksAround(player.x, player.z)
        for (chunk in chunkManager.getLoadedChunks()) {
            if (chunk.dirtyMesh && chunk.cpuBatches.isNotEmpty()) {
                uploadChunkBatches(chunk)
                break
            }
        }

        val activeLevel = chunkManager.currentLevel
        updateCameraMatrices()
        flareLamps.clear()
        for (i in thrownFlares.indices) {
            val fl = thrownFlares[i]
            val pulse = 0.85f + 0.15f * sin(simTimeSec * 14f + i * 2.1f)
            val fade = (fl.lifeLeft / 5f).coerceIn(0f, 1f)
            flareLamps.add(
                LampNode(
                    x = fl.x, y = fl.y + 0.16f, z = fl.z,
                    r = 1.0f, g = 0.34f, b = 0.14f,
                    radius = 14.5f, intensity = 1.85f * pulse * fade,
                    phase = i.toFloat(), speed = 0f,
                    isRedAnomaly = true, isStableRefuge = false,
                    flareScale = 0.72f
                )
            )
        }
        lightManager.update(
            player.x,
            player.z,
            simTimeSec,
            chunkManager.getLoadedChunks(),
            flareLamps,
            activeFloor = chunkManager.currentFloor,
            powerState = chunkManager.powerState
        )

        val isL1Frame = activeLevel == LevelType.LEVEL_1
        val fpFrame = if (isL1Frame) chunkManager.getLevel1FloorProfile() else null
        val blackoutFrame = isL1Frame && chunkManager.powerState == com.backrooms.vhs.world.Level1PowerState.BLACKOUT
        val clearFogR = when { blackoutFrame -> 0.008f; fpFrame != null -> fpFrame.fogR; else -> activeLevel.fogR }
        val clearFogG = when { blackoutFrame -> 0.012f; fpFrame != null -> fpFrame.fogG; else -> activeLevel.fogG }
        val clearFogB = when { blackoutFrame -> 0.018f; fpFrame != null -> fpFrame.fogB; else -> activeLevel.fogB }

        val wrappedTime = wrappedTimeSec()
        val useVhsFbo = fboReady && fboId != 0 && fboColorTexId != 0 && vhsProgram != 0
        if (useVhsFbo) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
            resetBaseGlState(fboWidth, fboHeight, clearFogR, clearFogG, clearFogB)
            renderScene(activeLevel)
            renderChalkMarks(activeLevel)
            renderThrowArcPreview()
            buildPreviewRenderer.render(viewProjMatrix, wrappedTime, buildMode, buildMode.targetDismantleProp)
            restoreOpaqueDepthState()
            renderAdditiveFlares()
            restoreOpaqueDepthState()
            renderFirstPersonViewmodel(activeLevel)
            restoreOpaqueDepthState()

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(false)
            GLES30.glColorMask(true, true, true, true)
            GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
            GLES30.glClearColor(clearFogR, clearFogG, clearFogB, 1.0f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            renderVhsPostProcess(dt, wrappedTime)
            restoreOpaqueDepthState()
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            resetBaseGlState(viewportWidth, viewportHeight, clearFogR, clearFogG, clearFogB)
            renderScene(activeLevel)
            renderChalkMarks(activeLevel)
            renderThrowArcPreview()
            buildPreviewRenderer.render(viewProjMatrix, wrappedTime, buildMode, buildMode.targetDismantleProp)
            restoreOpaqueDepthState()
            renderAdditiveFlares()
            restoreOpaqueDepthState()
            renderFirstPersonViewmodel(activeLevel)
            restoreOpaqueDepthState()
        }

        if (simTimeSec - lastHudPostSec > 0.06f) {
            lastHudPostSec = simTimeSec
            val targetProp = currentTargetProp
            val targetDoor = currentTargetDoor
            val targetNote = currentTargetNote
            val label = when {
                player.isHiddenInLocker -> "TOCA · Salir del locker"
                player.posture == FurniturePosture.SITTING -> "TOCA · Levantarse"
                player.posture == FurniturePosture.LYING -> "TOCA · Levantarse de la cama"
                targetNote != null -> "LEER NOTA"
                targetDoor != null -> targetDoor.promptLabel()
                targetProp != null -> targetProp.displayPrompt
                else -> null
            }
            val isContainer = targetNote == null && targetDoor == null && targetProp?.isContainer == true
            val isInspectedEmpty = isContainer && targetProp?.isInspectedEmpty == true
            val hasInteract = player.isHiddenInLocker || player.posture != FurniturePosture.NONE || targetNote != null || targetDoor != null || (targetProp != null && !isInspectedEmpty && (
                targetProp.isTransition ||
                    targetProp.type == PropType.CRAFTING_BENCH ||
                    targetProp.type == PropType.STORAGE_CRATE ||
                    targetProp.type == PropType.CORPSE_BACKPACK ||
                    targetProp.type == PropType.DROPPED_ITEM ||
                    targetProp.isCrtDesk ||
                    targetProp.pickupItem != null ||
                    targetProp.isFakeDoor ||
                    targetProp.isNoClipRelic ||
                    targetProp.isNpc ||
                    (targetProp.seatPosture != FurniturePosture.NONE && !targetProp.isAnomalousFurniture) ||
                    targetProp.isHideSpot ||
                    isContainer
                ))
            val holdingFlashlight = localEquippedItem == ItemType.FLASHLIGHT
            val isLvl0 = activeLevel == LevelType.LEVEL_0
            val activeEntityDist = if (isLvl0) {
                if (howler.active) howler.distanceTo(player.x, player.z) else 999f
            } else {
                if (isCreativeMode) 999f else entity.distanceTo(player.x, player.z)
            }
            val activeBlinded = if (isLvl0) howler.isBlindedNow() else (entity.behavior == EntityBehavior.STUNNED || entity.blindedTimer > 0f)
            val activeChasing = if (isLvl0) {
                howler.active && howler.state == HowlerState.CHASE
            } else {
                !isCreativeMode && (entity.behavior == EntityBehavior.CHASE || entity.behavior == EntityBehavior.BREAK_DOOR)
            }
            callbacks.onHudSnapshot(
                HudSnapshot(
                    level = activeLevel,
                    level0Zone = chunkManager.getChunkZoneAt(player.x, player.z),
                    zone = player.currentZone,
                    health = player.health,
                    sanity = player.sanity,
                    battery = player.battery,
                    stamina = player.stamina,
                    flashlightOn = holdingFlashlight && player.flashlightOn,
                    holdingFlashlight = holdingFlashlight,
                    isCrouching = player.isCrouching,
                    isSprinting = player.isSprinting,
                    isHidden = player.isHidden,
                    isHiddenInLocker = player.isHiddenInLocker,
                    isEntityBlinded = activeBlinded,
                    entityBehavior = if (isCreativeMode || isLvl0) EntityBehavior.PATROL else entity.behavior,
                    elapsedTimeSec = player.elapsedTimeSec,
                    entityDistance = activeEntityDist,
                    entityChasing = activeChasing,
                    targetLabel = label,
                    targetType = if (targetDoor != null) null else targetProp?.type,
                    targetStructureId = if (targetDoor != null) null else targetProp?.structureId,
                    targetIsTransition = targetDoor == null && targetProp?.isTransition == true,
                    targetIsDismantlable = targetDoor == null && targetProp?.isDismantlable == true,
                    targetIsDoor = targetDoor != null,
                    targetIsContainer = isContainer,
                    targetCanLoot = isContainer && !isInspectedEmpty && (targetProp?.isHideSpot != true || targetProp.isLooted == false),
                    targetHasInteract = hasInteract,
                    dismantleProgress = player.dismantleProgress,
                    playerX = player.x,
                    playerZ = player.z,
                    playerYawRad = player.yawRad,
                    mapVersion = mapManager.mapVersion,
                    inDarkZone = chunkManager.isInDarkZone(player.x, player.z),
                    creativeMode = isCreativeMode,
                    blindOverlayAlpha = if (smokeClouds.any { c ->
                            val dx = player.x - c.x; val dz = player.z - c.z
                            dx * dx + dz * dz < c.radius * c.radius * 0.45f
                        }) 0.35f else 0f,
                    level1Floor = chunkManager.currentFloor,
                    level1PowerState = chunkManager.powerState,
                    level1ZoneName = if (activeLevel == LevelType.LEVEL_1) {
                        chunkManager.getCurrentLevel1Zone(player.x, player.z)?.displayName.orEmpty()
                    } else "",
                    activeChunksCount = chunkManager.getActiveChunkCount(),
                    portalPreviewCount = chunkManager.getPortalPreviewCount(),
                    stairFadeAlpha = stairFadeAlpha,
                    level1EntityName = if (activeLevel == LevelType.LEVEL_1) entity.level1Kind?.displayName.orEmpty() else "",
                    equippedItem = localEquippedItem,
                    extinguisherChargePct = localExtinguisherChargePct,
                    isSprayingExtinguisher = audioEngine.isSprayingExtinguisher,
                    howlerActive = isLvl0 && howler.active,
                    howlerState = howler.state,
                    howlerDistance = if (isLvl0 && howler.active) howler.distanceTo(player.x, player.z) else 999f,
                    build = buildMode.toHudSnapshot(),
                    chalk = chalkMode.snapshot(callbacks.getChalkTapeCount()),
                    notePlacement = notePlacementMode.snapshot(callbacks.getNoteItemCount())
                )
            )
        }
    }

    private fun handlePendingCommands() {
        val newSeed = requestResetSeed
        if (newSeed != null) {
            requestResetSeed = null
            mapManager.loadForSeed(newSeed)
            chunkManager.reset(newSeed, LevelType.LEVEL_0)
            val (sx, sz) = chunkManager.getSafeSpawnPoint()
            player.reset(sx, sz, LevelType.LEVEL_0)
            entity.resetAround(sx, sz)
            howler.resetAll()
            hallucinationSystem.reset()
            audioEngine.baseHumFreq = LevelType.LEVEL_0.baseHumFreq
            lastMapCellX = Int.MIN_VALUE; lastMapCellZ = Int.MIN_VALUE
            transitionTarget = null; transitionNoise = 0f; isGameOver = false
            currentTargetProp = null; currentTargetDoor = null
            entity.level1Kind = null
            callbacks.onLevelChanged(LevelType.LEVEL_0)
        }

        val switchReq = requestSwitchLevelFloor
        if (switchReq != null) {
            requestSwitchLevelFloor = null
            val (nextLvl, nextFlr) = switchReq
            val oldFlr = chunkManager.currentFloor
            val curCx = Chunk.worldToChunkCoord(player.x)
            val curCz = Chunk.worldToChunkCoord(player.z)
            val entry = if (nextLvl == LevelType.LEVEL_1 && chunkManager.currentLevel == LevelType.LEVEL_1 && oldFlr != nextFlr) {
                com.backrooms.vhs.world.EntryPortalRef(oldFlr, curCx, curCz)
            } else null
            chunkManager.setLevelAndFloor(nextLvl, nextFlr, entry)
            val (sx, sz) = if (nextLvl == LevelType.LEVEL_1 && chunkManager.currentLevel == LevelType.LEVEL_1 && entry != null) {
                Pair((curCx * Chunk.CHUNK_SIZE + 8f) * Chunk.CELL_SIZE, (curCz * Chunk.CHUNK_SIZE + 8f) * Chunk.CELL_SIZE)
            } else {
                chunkManager.getSafeSpawnPoint()
            }
            player.moveToLevelSpawn(sx, sz, nextLvl)
            entity.level1Kind = if (nextLvl == LevelType.LEVEL_1) {
                com.backrooms.vhs.world.Level1EntityKind.pickByPower(kotlin.random.Random.nextDouble(), chunkManager.powerState)
            } else null
            entity.resetAround(sx, sz)
            howler.resetAll()
            hallucinationSystem.reset()
            audioEngine.baseHumFreq = nextLvl.baseHumFreq
            powerCycleTimerSec = 0f
            stairCooldownSec = 1.2f
            lastMapCellX = Int.MIN_VALUE; lastMapCellZ = Int.MIN_VALUE
            currentTargetProp = null; currentTargetDoor = null
            callbacks.onLevelChanged(nextLvl)
            val msg = if (nextLvl == LevelType.LEVEL_1) {
                "Nivel 1 · ${chunkManager.getLevel1FloorProfile().displayName}"
            } else {
                "Nivel ${nextLvl.id} · ${nextLvl.displayName}"
            }
            callbacks.onToast(msg)
        }

        if (requestTeleportToNearestStair) {
            requestTeleportToNearestStair = false
            if (chunkManager.currentLevel == LevelType.LEVEL_0) {
                val hint = com.backrooms.vhs.game.VhsLore.findNearestLevel0ExitStairs(
                    chunkManager.currentSeed,
                    chunkManager.minExitDist,
                    player.x,
                    player.z
                )
                if (hint.found) {
                    val tx = (hint.chunkX + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                    val tz = (hint.chunkZ + 0.5f) * Chunk.CHUNK_WORLD_SIZE + 5.0f
                    player.x = tx; player.z = tz; player.y = 0f; player.vy = 0f
                    player.yawRad = 0f // Face straight north toward the EXIT_STAIRS entrance
                    player.pitchRad = -0.08f
                    chunkManager.requestChunksAround(tx, tz)
                    callbacks.onToast("Escalera → Nivel 1 (${hint.chunkX}, ${hint.chunkZ})")
                } else {
                    callbacks.onToast("Sin escalera EXIT encontrada")
                }
            } else if (chunkManager.currentLevel == LevelType.LEVEL_1) {
                val stair = chunkManager.findNearestLevel1Stair(chunkManager.currentFloor, player.x, player.z)
                if (stair != null) {
                    val (ex, ez) = stair.entryWorldPoint(2.2f)
                    player.x = ex; player.z = ez; player.y = 0f; player.vy = 0f
                    // Look straight into the staircase opening from its entry landing
                    player.yawRad = -stair.rotY
                    player.pitchRad = if (stair.isUp) 0.10f else -0.18f
                    stairCooldownSec = 1.0f
                    chunkManager.requestChunksAround(ex, ez)
                    callbacks.onToast("Escalera → Piso ${if (stair.toFloor > 0) "+${stair.toFloor}" else "${stair.toFloor}"} (${stair.chunkX}, ${stair.chunkZ})")
                } else {
                    callbacks.onToast("Sin escalera cercana")
                }
            } else {
                callbacks.onToast("Disponible en Nivel 0 y Nivel 1")
            }
        }

        if (requestToggleDebugHowler) {
            requestToggleDebugHowler = false
            if (chunkManager.currentLevel == LevelType.LEVEL_0 && chunkManager.currentFloor == 0) {
                if (howler.active) {
                    howler.despawn(startCooldown = false)
                    callbacks.onToast("Howler retirado")
                } else {
                    chunkManager.getWallCollidersNear(player.x, player.z, 24f, nearbyWalls)
                    nearbyLosBlockers.clear()
                    nearbyLosBlockers.addAll(nearbyWalls)
                    chunkManager.getClosedDoorAabbsNear(player.x, player.z, 24f, nearbyLosBlockers)
                    if (howler.spawnForDebug(player, chunkManager, nearbyLosBlockers)) {
                        val pan = computeStereoPan(howler.x, howler.z)
                        audioEngine.triggerHowlerPatrolHowl(pan, 0.55f)
                        callbacks.onToast("Howler spawneado · ${howler.state.name}")
                    }
                }
            } else {
                callbacks.onToast("El Howler solo existe en el Nivel 0")
            }
        }

        if (requestCyclePowerState) {
            requestCyclePowerState = false
            val next = chunkManager.powerState.next()
            powerCycleTimerSec = 0f
            chunkManager.setPowerState(next, player.x, player.z)
            if (chunkManager.currentLevel == LevelType.LEVEL_1) {
                entity.level1Kind = com.backrooms.vhs.world.Level1EntityKind.pickByPower(kotlin.random.Random.nextDouble(), next)
            }
            callbacks.onToast("Energía Nivel 1: ${next.label}")
        }

        val forcedBat = pendingSetFlashlightBattery
        if (forcedBat != null) {
            pendingSetFlashlightBattery = null
            player.battery = forcedBat.coerceIn(0f, 100f)
            lastReportedBatteryPct = player.battery
            if (!isCreativeMode && player.battery <= 0.01f) {
                player.flashlightOn = false
            }
        }
        if (localEquippedItem != ItemType.FLASHLIGHT && player.flashlightOn) {
            player.flashlightOn = false
        }

        if (requestToggleFlashlight) {
            requestToggleFlashlight = false
            if (localEquippedItem == ItemType.FLASHLIGHT) {
                player.flashlightOn = if (isCreativeMode || player.battery > 0.5f) !player.flashlightOn else false
            } else {
                player.flashlightOn = false
            }
        }
        if (requestJump) {
            requestJump = false
            player.jump()
        }
        if (requestToggleCrouch) {
            requestToggleCrouch = false
            player.toggleCrouch()
        }
        if (requestRespawnAtBase) {
            requestRespawnAtBase = false
            val (rx, rz) = chunkManager.findNearestCotOrSpawn(player.x, player.z)
            player.x = rx; player.z = rz; player.y = 0f; player.vy = 0f
            player.isHiddenInLocker = false; player.isHidden = false
            player.posture = FurniturePosture.NONE; player.seatY = 0f; player.mountedPropId = -1L
            player.flashlightOn = false
            player.health = 85f
            player.sanity = (player.sanity - 15f).coerceAtLeast(35f)
            player.stamina = 100f
            player.vhsSpike = 0.65f
            entity.resetAround(rx, rz)
            howler.despawn(startCooldown = true)
            hallucinationSystem.reset()
            isGameOver = false
        }
        if (pendingAlmondWaterHeal) {
            pendingAlmondWaterHeal = false
            player.sanity = (player.sanity + 45f).coerceAtMost(100f)
            player.health = (player.health + 15f).coerceAtMost(100f)
            // Immediately stop any active sanity hallucination streak
            hallucinationSystem.onAlmondWaterConsumed(audioEngine)
        }
        if (pendingBatteryRecharge) {
            pendingBatteryRecharge = false
            player.battery = (player.battery + 70f).coerceAtMost(100f)
            lastReportedBatteryPct = player.battery
            audioEngine.triggerCraftSound()
        }
        if (pendingBandageHeal) {
            pendingBandageHeal = false
            player.health = (player.health + 45f).coerceAtMost(100f)
        }

        val hotbarItem = requestUseHotbar
        if (hotbarItem != null) {
            requestUseHotbar = null
            useHotbarItem(hotbarItem)
        }

        val placeType = requestPlaceStructure
        if (placeType != null) {
            requestPlaceStructure = null
            if (callbacks.canPlaceStructure(placeType)) {
                if (chunkManager.placeStructureInFront(player.x, player.z, player.yawRad, placeType)) {
                    callbacks.onStructurePlaced(placeType)
                    audioEngine.triggerCraftSound()
                }
            }
        }

        if (requestConfirmBuild) {
            requestConfirmBuild = false
            if (buildMode.active && buildMode.previewValid) {
                val pType = buildMode.currentPropType()
                if (pType != null && (isCreativeMode || callbacks.canPlaceStructure(pType))) {
                    val ok = chunkManager.placeStructureAt(
                        x = buildMode.previewX,
                        z = buildMode.previewZ,
                        alongX = buildMode.previewAlongX,
                        rotYDeg = buildMode.previewRotYDeg,
                        type = pType
                    )
                    if (ok) {
                        callbacks.onStructurePlaced(pType)
                        mapManager.getStructures(chunkManager.currentLevel).lastOrNull()?.let { rec ->
                            callbacks.onStructurePlacedSync(rec)
                        }
                        audioEngine.triggerCraftSound()
                        if (!isCreativeMode && !callbacks.canPlaceStructure(pType)) {
                            buildMode.exit()
                        }
                    }
                }
            } else if (buildMode.active) {
                callbacks.onToast("Posición bloqueada o sin materiales")
            }
        }

        if (requestDismantleBuilt) {
            requestDismantleBuilt = false
            val targetBuilt = buildMode.targetDismantleProp
            if (buildMode.active && targetBuilt != null && targetBuilt.isPlayerStructure) {
                if (chunkManager.removeProp(targetBuilt)) {
                    audioEngine.triggerDismantleSound()
                    callbacks.onBuiltStructureDismantled(targetBuilt.type)
                    targetBuilt.structureId?.let { sid ->
                        callbacks.onStructureRemovedSync(sid, chunkManager.currentLevel)
                    }
                    if (currentTargetProp?.id == targetBuilt.id) currentTargetProp = null
                }
            }
        }

        if (requestConfirmChalk) {
            requestConfirmChalk = false
            if (chalkMode.active && chalkMode.previewValid) {
                val hasSupply = isCreativeMode || callbacks.onConsumeHotbarItem(ItemType.CHALK_TAPE)
                if (hasSupply) {
                    val mark = chunkManager.placeChalkMark(
                        x = chalkMode.previewX,
                        y = chalkMode.previewY,
                        z = chalkMode.previewZ,
                        yawRad = player.yawRad,
                        onWall = chalkMode.previewOnWall,
                        floor = chunkManager.currentFloor,
                        nx = chalkMode.previewNx,
                        ny = chalkMode.previewNy,
                        nz = chalkMode.previewNz,
                        rotDeg = chalkMode.rotDeg,
                        stickerId = chalkMode.selectedSticker.id,
                        colorId = chalkMode.selectedColor.id,
                        text = chalkMode.customText
                    )
                    if (mark != null) {
                        callbacks.onChalkPlacedSync(mark)
                    }
                    audioEngine.triggerDismantleSound()
                    // Keep sticker mode active for continuous placement until user exits or runs out of chalk_tape
                    if (!isCreativeMode && callbacks.getChalkTapeCount() <= 0) {
                        chalkMode.exit()
                        callbacks.onToast("Marca colocada · Sin Tiza/Cinta restante")
                    }
                } else {
                    chalkMode.exit()
                    callbacks.onToast("Sin Tiza / Cinta")
                }
            } else if (chalkMode.active) {
                callbacks.onToast(chalkMode.previewSurfaceLabel)
            }
        }

        if (requestConfirmNotePlacement) {
            requestConfirmNotePlacement = false
            if (notePlacementMode.active && notePlacementMode.previewValid) {
                if (!isCreativeMode && callbacks.getNoteItemCount() <= 0) {
                    notePlacementMode.exit()
                    callbacks.onToast("Sin Nota en inventario")
                } else {
                    val placed = chunkManager.placePlayerNote(
                        x = notePlacementMode.previewX,
                        y = notePlacementMode.previewY,
                        z = notePlacementMode.previewZ,
                        nx = notePlacementMode.previewNx,
                        ny = notePlacementMode.previewNy,
                        nz = notePlacementMode.previewNz,
                        rotDeg = notePlacementMode.rotDeg,
                        text = notePlacementMode.draftText,
                        authorTag = callbacks.getPlayerAuthorTag(),
                        floor = chunkManager.currentFloor
                    )
                    if (placed != null) {
                        if (!isCreativeMode) {
                            callbacks.onConsumeHotbarItem(ItemType.NOTE_ITEM)
                        }
                        callbacks.onWorldNotePlacedSync(placed)
                        audioEngine.triggerDismantleSound()
                        notePlacementMode.exit()
                        callbacks.onToast("Nota colocada")
                    } else {
                        callbacks.onToast("Límite de 8 notas en este sector")
                    }
                }
            } else if (notePlacementMode.active) {
                callbacks.onToast(notePlacementMode.previewSurfaceLabel)
            }
        }
    }

    private fun computeThrowLaunch(item: ItemType, outOrigin: FloatArray, outVel: FloatArray) {
        player.lookDirection(lookDir)
        val dx = lookDir[0]
        val dy = lookDir[1]
        val dz = lookDir[2]
        outOrigin[0] = player.x + dx * 0.48f
        outOrigin[1] = player.getEyeY() - 0.14f + dy * 0.25f
        outOrigin[2] = player.z + dz * 0.48f
        val speed = if (item == ItemType.EMPTY_CAN) 8.6f else 6.8f
        outVel[0] = dx * speed
        outVel[1] = dy * speed + 2.1f
        outVel[2] = dz * speed
    }

    private fun useHotbarItem(item: ItemType) {
        if (!isCreativeMode && !callbacks.onConsumeHotbarItem(item)) return
        val origin = FloatArray(3)
        val vel = FloatArray(3)
        when (item) {
            ItemType.FLARE -> {
                computeThrowLaunch(ItemType.FLARE, origin, vel)
                thrownFlares.add(
                    ThrownFlare(
                        x = origin[0],
                        y = origin[1],
                        z = origin[2],
                        vx = vel[0],
                        vy = vel[1],
                        vz = vel[2],
                        lifeLeft = 28f
                    )
                )
                callbacks.onFlareThrownSync(origin[0], origin[1], origin[2], vel[0], vel[1], vel[2], 28f)
                audioEngine.triggerCraftSound()
                callbacks.onToast("Bengala lanzada")
            }

            ItemType.EMPTY_CAN -> {
                computeThrowLaunch(ItemType.EMPTY_CAN, origin, vel)
                thrownCans.add(
                    ThrownCan(
                        x = origin[0],
                        y = origin[1],
                        z = origin[2],
                        vx = vel[0],
                        vy = vel[1],
                        vz = vel[2]
                    )
                )
                callbacks.onCanThrownSync(origin[0], origin[1], origin[2], vel[0], vel[1], vel[2])
                callbacks.onToast("Lata lanzada")
            }

            else -> Unit
        }
    }

    private fun updateExtinguisherSpray(dt: Float) {
        if (extinguisherBlindToastCooldown > 0f) {
            extinguisherBlindToastCooldown = (extinguisherBlindToastCooldown - dt).coerceAtLeast(0f)
        }
        val canSpray = isHoldingExtinguisher &&
            localEquippedItem == ItemType.EXTINGUISHER &&
            !buildMode.active &&
            !chalkMode.active &&
            !notePlacementMode.active &&
            !player.isHiddenInLocker &&
            player.posture == FurniturePosture.NONE &&
            (isCreativeMode || localExtinguisherChargePct > 0.1f)

        audioEngine.isSprayingExtinguisher = canSpray
        if (!canSpray) {
            extinguisherSmokeTimer = 0f
            extinguisherSyncTimer = 0f
            return
        }

        if (!isCreativeMode) {
            localExtinguisherChargePct = (localExtinguisherChargePct - dt * 22f).coerceAtLeast(0f)
            if (kotlin.math.abs(localExtinguisherChargePct - lastReportedExtCharge) >= 2.0f || localExtinguisherChargePct <= 0.05f) {
                lastReportedExtCharge = localExtinguisherChargePct
                callbacks.onExtinguisherChargeChanged(localExtinguisherChargePct)
            }
            if (localExtinguisherChargePct <= 0.05f) {
                isHoldingExtinguisher = false
                audioEngine.isSprayingExtinguisher = false
                callbacks.onExtinguisherDepleted()
                return
            }
        }

        player.lookDirection(lookDir)
        val fx = lookDir[0]
        val fy = lookDir[1]
        val fz = lookDir[2]
        val originX = if (playerModel.hasLocalTip) playerModel.lastLocalTipWorld[0] else player.x + fx * 0.50f
        val originY = if (playerModel.hasLocalTip) playerModel.lastLocalTipWorld[1] else player.getEyeY() - 0.22f
        val originZ = if (playerModel.hasLocalTip) playerModel.lastLocalTipWorld[2] else player.z + fz * 0.50f

        extinguisherSmokeTimer -= dt
        if (extinguisherSmokeTimer <= 0f) {
            extinguisherSmokeTimer = 0.14f
            if (smokeClouds.size < 28) {
                val dist = 1.05f + (simTimeSec * 3.1f % 1.4f)
                smokeClouds.add(
                    SmokeCloud(
                        x = originX + fx * dist,
                        y = (originY + fy * dist).coerceAtLeast(0.42f),
                        z = originZ + fz * dist,
                        radius = 0.65f,
                        maxRadius = 2.65f,
                        lifeLeft = 4.6f,
                        maxLife = 4.6f
                    )
                )
            }
            // Check frontal cone for entity blinding & slowing
            val horizLen = kotlin.math.hypot(fx, fz).coerceAtLeast(0.001f)
            val dirX = fx / horizLen
            val dirZ = fz / horizLen
            if (chunkManager.currentLevel == LevelType.LEVEL_0) {
                if (howler.active) {
                    val edx = howler.x - player.x
                    val edz = howler.z - player.z
                    val eDist = kotlin.math.hypot(edx, edz)
                    val forwardDot = (edx * dirX + edz * dirZ) / eDist.coerceAtLeast(0.001f)
                    val inSprayCone = eDist < 1.85f || (eDist <= HOWLER_CONFIG.EXTINGUISHER_RANGE && forwardDot > HOWLER_CONFIG.EXTINGUISHER_FRONTAL_DOT)
                    if (inSprayCone) {
                        if (isEntityAuthoritative || howler.isDebugSpawned) {
                            val wasBlinded = howler.isBlindedNow()
                            howler.applyExtinguisherBlind(HOWLER_CONFIG.BLIND_DURATION_SEC)
                            if (!wasBlinded) {
                                audioEngine.triggerHowlerBlindedShriek(computeStereoPan(howler.x, howler.z), 0.78f)
                            }
                        } else {
                            callbacks.onHowlerBlindSync(howler.id, player.x, player.z, dirX, dirZ)
                        }
                        if (extinguisherBlindToastCooldown <= 0f) {
                            extinguisherBlindToastCooldown = 2.6f
                            callbacks.onToast("Howler cegado por el humo — ¡corre!")
                        }
                    }
                }
            } else {
                val edx = entity.x - player.x
                val edz = entity.z - player.z
                val eDist = kotlin.math.hypot(edx, edz)
                val forwardDot = (edx * dirX + edz * dirZ) / eDist.coerceAtLeast(0.001f)
                val inSprayCone = eDist < 2.2f || (eDist < 7.4f && forwardDot > 0.42f)
                if (inSprayCone) {
                    if (isEntityAuthoritative) {
                        entity.blind(3.8f)
                    } else {
                        callbacks.onEntityBlindedSync(3.8f)
                    }
                    if (extinguisherBlindToastCooldown <= 0f) {
                        extinguisherBlindToastCooldown = 2.6f
                        callbacks.onToast("Entidad cegada por el humo — ¡corre!")
                    }
                }
            }
        }

        extinguisherSyncTimer -= dt
        if (extinguisherSyncTimer <= 0f) {
            extinguisherSyncTimer = 0.45f
            val hLen = kotlin.math.hypot(fx, fz).coerceAtLeast(0.001f)
            val dirX = fx / hLen
            val dirZ = fz / hLen
            val blindFlag = if (chunkManager.currentLevel == LevelType.LEVEL_0) {
                howler.active && howler.distanceTo(player.x, player.z) <= HOWLER_CONFIG.EXTINGUISHER_RANGE + 0.5f
            } else {
                entity.distanceTo(player.x + dirX * 2.5f, player.z + dirZ * 2.5f) < 6.8f
            }
            callbacks.onExtinguisherUsedSync(originX, originY, originZ, dirX, dirZ, blindFlag)
        }
    }

    private fun updateGameplay(dt: Float) {
        val dyaw = pendingYawDelta + externalLookRateX * dt
        val dpitch = pendingPitchDelta + externalLookRateY * dt
        pendingYawDelta = 0f; pendingPitchDelta = 0f
        if (dyaw != 0f || dpitch != 0f) player.rotate(dyaw, dpitch)

        val transLevel = transitionTarget
        if (transLevel != null) {
            transitionNoise = (transitionNoise + dt * 1.9f).coerceAtMost(1.0f)
            if (transitionNoise >= 0.98f && !transitionSwapped) {
                transitionSwapped = true
                chunkManager.reset(chunkManager.currentSeed, transLevel)
                val (sx, sz) = chunkManager.getSafeSpawnPoint()
                player.moveToLevelSpawn(sx, sz, transLevel)
                entity.resetAround(sx, sz)
                howler.resetAll()
                hallucinationSystem.reset()
                audioEngine.baseHumFreq = transLevel.baseHumFreq
                lastMapCellX = Int.MIN_VALUE; lastMapCellZ = Int.MIN_VALUE
                callbacks.onLevelChanged(transLevel)
                transitionTarget = null
            }
            return
        } else if (transitionNoise > 0f) {
            transitionNoise = (transitionNoise - dt * 1.4f).coerceAtLeast(0f)
            if (transitionNoise == 0f) transitionSwapped = false
        }

        chunkManager.requestChunksAround(player.x, player.z)
        chunkManager.updateDoorAnimations(dt)
        chunkManager.getCollidersNear(player.x, player.z, 2.5f, nearbyColliders)
        player.updatePostureAndJump(dt)
        if (!player.isHiddenInLocker && player.posture == FurniturePosture.NONE &&
            chunkManager.isPositionBlocked(player.x, player.z, player.y, player.radius, player.height, nearbyColliders)
        ) {
            val (ux, uz) = chunkManager.findSafePositionNear(
                targetX = player.x,
                targetZ = player.z,
                playerRadius = player.radius,
                playerHeight = player.height,
                y = player.y,
                collidersHint = nearbyColliders
            )
            player.x = ux
            player.z = uz
            chunkManager.getCollidersNear(player.x, player.z, 2.5f, nearbyColliders)
        }
        val wasMounted = player.posture != FurniturePosture.NONE
        val stepNoise = player.moveWithSliding(moveInputX, moveInputY, isHoldingSprint, isCreativeMode, dt, nearbyColliders)
        if (wasMounted && player.posture == FurniturePosture.NONE && !player.isHiddenInLocker &&
            chunkManager.isPositionBlocked(player.x, player.z, player.y, player.radius, player.height, nearbyColliders)
        ) {
            val (ux, uz) = chunkManager.findSafePositionNear(
                targetX = player.x,
                targetZ = player.z,
                playerRadius = player.radius,
                playerHeight = player.height,
                y = player.y,
                collidersHint = nearbyColliders
            )
            player.x = ux
            player.z = uz
        }
        audioEngine.isWalking = player.isMoving && player.isGrounded

        // Level 1: Automatic blackout cycle + walkable bidirectional stair ramp & portal transition
        if (chunkManager.currentLevel == LevelType.LEVEL_1) {
            powerCycleTimerSec += dt
            val phaseDur = when (chunkManager.powerState) {
                com.backrooms.vhs.world.Level1PowerState.LIGHT_ON -> 120f
                com.backrooms.vhs.world.Level1PowerState.FLICKER -> 35f
                com.backrooms.vhs.world.Level1PowerState.BLACKOUT -> 45f
            }
            if (!isCreativeMode && powerCycleTimerSec >= phaseDur) {
                powerCycleTimerSec = 0f
                val next = chunkManager.powerState.next()
                chunkManager.setPowerState(next, player.x, player.z)
                entity.level1Kind = com.backrooms.vhs.world.Level1EntityKind.pickByPower(kotlin.random.Random.nextDouble(), next)
                callbacks.onToast("Energía Nivel 1: ${next.label}")
            }

            if (simTimeSec - lastL1EntityRollSec > 18f) {
                lastL1EntityRollSec = simTimeSec
                val activeChunk = chunkManager.getChunkAtWorld(player.x, player.z)
                val spawnKind = activeChunk?.level1EntitySpawn
                if (spawnKind != null && entity.distanceTo(player.x, player.z) > 18f) {
                    entity.level1Kind = spawnKind
                } else if (entity.level1Kind == null) {
                    entity.level1Kind = com.backrooms.vhs.world.Level1EntityKind.pickByPower(kotlin.random.Random.nextDouble(), chunkManager.powerState)
                }
            }

            if (stairCooldownSec > 0f) stairCooldownSec = (stairCooldownSec - dt).coerceAtLeast(0f)

            stairFadeAlpha = 0f
            pendingStairTarget = null
            stairFadePeakSwapped = false
            val stair = chunkManager.getStairPortalAt(player.x, player.z)
            if (stair != null) {
                val sample = stair.evaluateRamp(player.x, player.z)
                if (sample.onRamp) {
                    player.y = sample.footY
                    player.isGrounded = true
                    if (sample.atTriggerEnd && stairCooldownSec <= 0f) {
                        val fromFlr = stair.fromFloor
                        val toFlr = stair.toFloor
                        val deltaFloorY = (toFlr - fromFlr) * com.backrooms.vhs.world.Level1FloorProfile.FLOOR_STEP_Y
                        chunkManager.promoteFloorSeamlessly(toFlr, player.x, player.z)
                        // Preserve exact world-space vertical position relative to the destination floor slab
                        player.y = sample.footY - deltaFloorY
                        player.vy = 0f
                        player.isGrounded = true
                        if (entity.distanceTo(player.x, player.z) > 18f) {
                            entity.level1Kind = com.backrooms.vhs.world.Level1EntityKind.pickByPower(
                                kotlin.random.Random.nextDouble(),
                                chunkManager.powerState
                            )
                        }
                        callbacks.onLevelChanged(LevelType.LEVEL_1)
                        callbacks.onToast("Piso ${if (toFlr > 0) "+$toFlr" else "$toFlr"} · ${chunkManager.getLevel1FloorProfile().displayName}")
                        stairCooldownSec = 1.8f
                    }
                } else if (player.y != 0f && player.isGrounded) {
                    player.y = 0f
                }
            } else if (player.y != 0f && player.isGrounded) {
                player.y = 0f
            }
        } else {
            stairFadeAlpha = 0f
        }

        stepNoiseTimer -= dt
        if (stepNoise > 0.5f && stepNoiseTimer <= 0f) {
            val stepType = when {
                player.isSprinting -> NoiseType.SPRINT
                player.isCrouching -> NoiseType.STEALTH
                else -> NoiseType.WALK
            }
            stepNoiseTimer = when (stepType) {
                NoiseType.SPRINT -> 0.28f
                NoiseType.WALK -> 0.52f
                else -> 0.72f
            }
            pushUnifiedNoise(stepType, player.x, player.z, ttl = 0.85f, syncOnline = true)
        }

        // Update local & remote articulated player visual states and procedural animations
        updatePlayerAnimations(dt)

        // Update dynamic tactical entities
        updateTacticalEntities(dt)

        // Reveal Fog-of-War cells on ExplorationMapManager as the player moves
        val cellX = Chunk.worldToCellCoord(player.x)
        val cellZ = Chunk.worldToCellCoord(player.z)
        if (cellX != lastMapCellX || cellZ != lastMapCellZ) {
            val revealed = mapManager.revealAround(player.x, player.z, chunkManager.currentLevel, chunkManager::getCellGlobal, radiusCells = 3)
            if (revealed) {
                lastMapCellX = cellX
                lastMapCellZ = cellZ
            }
        }

        // Check nearby hiding spots (desk / cot when crouched with flashlight off, OR inside locker)
        chunkManager.getPropsNear(player.x, player.z, 4.5f, nearbyProps)
        val nearCover = player.isCrouching && nearbyProps.any { p ->
            p.isHideSpot && p.type != PropType.METAL_LOCKER &&
                kotlin.math.hypot(player.x - p.aabb.centerX, player.z - p.aabb.centerZ) < 1.65f
        }
        player.isHidden = player.isHiddenInLocker || (nearCover && !player.flashlightOn)

        val inDark = chunkManager.isInDarkZone(player.x, player.z)
        val isLevel0 = chunkManager.currentLevel == LevelType.LEVEL_0
        val nearStableLamp = mapManager.isNearSafeLamp(chunkManager.currentLevel, player.x, player.z, 14.0f)

        // Feed unified NoiseEvents to Level 0 Howler OR Level 1 EntityAI
        synchronized(noiseEvents) {
            var ni = noiseEvents.size - 1
            while (ni >= 0) {
                val ev = noiseEvents[ni]
                if (isLevel0) {
                    if (isEntityAuthoritative || howler.isDebugSpawned) {
                        howler.hearNoise(ev)
                    }
                } else if (!isCreativeMode && isEntityAuthoritative) {
                    entity.hearNoise(ev.x, ev.z, ev.radius)
                }
                ev.ttl -= dt
                if (ev.ttl <= 0f) noiseEvents.removeAt(ni)
                ni--
            }
        }

        if (isLevel0) {
            // Level 0: Howler (Bacteria) exclusively — legacy Level 0 entity is completely replaced
            val runLocalHowler = isEntityAuthoritative || howler.isDebugSpawned
            val nearMisdirectionForHowler = howler.active && isNearMisdirectionOrFakeExit(howler.x, howler.z)
            if (runLocalHowler) {
                if (howler.active) {
                    chunkManager.getCollidersNear(howler.x, howler.z, 2.5f, nearbyColliders)
                    chunkManager.getWallCollidersNear(howler.x, howler.z, 24f, nearbyWalls)
                } else {
                    chunkManager.getWallCollidersNear(player.x, player.z, 44f, nearbyWalls)
                }
                nearbyLosBlockers.clear()
                nearbyLosBlockers.addAll(nearbyWalls)
                chunkManager.getClosedDoorAabbsNear(
                    if (howler.active) howler.x else player.x,
                    if (howler.active) howler.z else player.z,
                    26f,
                    nearbyLosBlockers
                )
                howler.updateSolo(
                    dt = dt,
                    player = player,
                    playerCreative = isCreativeMode,
                    chunkManager = chunkManager,
                    colliders = nearbyColliders,
                    losBlockers = nearbyLosBlockers,
                    nearMisdirectionMark = nearMisdirectionForHowler,
                    onHitPlayer = { dmg ->
                        player.health = (player.health - dmg).coerceAtLeast(0f)
                        player.damageFlash = 1.0f
                        player.vhsSpike = maxOf(player.vhsSpike, 0.75f)
                        audioEngine.triggerDamageSound()
                        audioEngine.triggerHowlerChaseScreech(computeStereoPan(howler.x, howler.z), 0.90f)
                        if (player.health > 0f) {
                            callbacks.onToast("¡Impacto del Howler! Huye o usa el extintor")
                        }
                    },
                    onDrainSanity = { drain ->
                        player.sanity = (player.sanity - drain).coerceAtLeast(0f)
                    },
                    onPatrolHowl = { wx, wz ->
                        val dist = kotlin.math.hypot(wx - player.x, wz - player.z)
                        val gain = ((46f - dist) / 46f).coerceIn(0.14f, 0.72f)
                        audioEngine.triggerHowlerPatrolHowl(computeStereoPan(wx, wz), gain)
                    },
                    onInvestigateEcho = { wx, wz ->
                        val dist = kotlin.math.hypot(wx - player.x, wz - player.z)
                        val gain = ((32f - dist) / 32f).coerceIn(0.16f, 0.65f)
                        audioEngine.triggerHowlerInvestigateEcho(computeStereoPan(wx, wz), gain)
                    },
                    onChaseAlert = { wx, wz ->
                        val dist = kotlin.math.hypot(wx - player.x, wz - player.z)
                        val gain = ((26f - dist) / 26f).coerceIn(0.28f, 0.92f)
                        audioEngine.triggerHowlerChaseScreech(computeStereoPan(wx, wz), gain)
                    }
                )
            } else if (howler.active) {
                // Online mode: client-side positional vocalizations + close sanity drain from interpolated Howler
                val hDist = howler.distanceTo(player.x, player.z)
                if (!isCreativeMode && hDist <= HOWLER_CONFIG.SANITY_DRAIN_RADIUS && howler.state != HowlerState.BLINDED) {
                    val intensity = ((HOWLER_CONFIG.SANITY_DRAIN_RADIUS - hDist) / HOWLER_CONFIG.SANITY_DRAIN_RADIUS)
                        .coerceIn(0.25f, 1.0f)
                    player.sanity = (player.sanity - HOWLER_CONFIG.SANITY_DRAIN_PER_SEC * intensity * dt).coerceAtLeast(0f)
                }
                if (howler.state != lastHowlerObservedState) {
                    when (howler.state) {
                        HowlerState.CHASE -> if (hDist < 28f) {
                            audioEngine.triggerHowlerChaseScreech(computeStereoPan(howler.x, howler.z), ((28f - hDist) / 28f).coerceIn(0.25f, 0.90f))
                        }
                        HowlerState.BLINDED -> if (hDist < 18f) {
                            audioEngine.triggerHowlerBlindedShriek(computeStereoPan(howler.x, howler.z), 0.72f)
                        }
                        else -> Unit
                    }
                    lastHowlerObservedState = howler.state
                }
                if (howler.state == HowlerState.PATROL && hDist < 46f) {
                    onlineHowlTimerSec -= dt
                    if (onlineHowlTimerSec <= 0f) {
                        onlineHowlTimerSec = 10.5f + ((simTimeSec * 3.7f) % 6.0f)
                        audioEngine.triggerHowlerPatrolHowl(computeStereoPan(howler.x, howler.z), ((46f - hDist) / 46f).coerceIn(0.14f, 0.70f))
                    }
                }
            }

            if (howler.attackSwingCount != lastHowlerAttackCount) {
                lastHowlerAttackCount = howler.attackSwingCount
                howlerAnimator.triggerAttackSwipe()
            }
            if (howler.active) {
                howlerAnimator.update(
                    dt = dt,
                    state = howler.state,
                    moveSpeed = howler.currentSpeed,
                    headLookOffsetDeg = howler.headLookOffsetDeg
                )
            }

            // Local 100% client-only Sanity Hallucinations
            chunkManager.getWallCollidersNear(player.x, player.z, 22f, nearbyWalls)
            nearbyLosBlockers.clear()
            nearbyLosBlockers.addAll(nearbyWalls)
            chunkManager.getClosedDoorAabbsNear(player.x, player.z, 22f, nearbyLosBlockers)
            val nearMisdirectionForPlayer = isNearMisdirectionOrFakeExit(player.x, player.z)
            hallucinationSystem.update(
                dt = dt,
                player = player,
                creativeMode = isCreativeMode,
                chunkManager = chunkManager,
                losBlockers = nearbyLosBlockers,
                thrownFlares = thrownFlares,
                nearMisdirectionMark = nearMisdirectionForPlayer,
                audioEngine = audioEngine
            )

            // Restore player-centered nearbyProps for interaction raycast below
            chunkManager.getPropsNear(player.x, player.z, 4.5f, nearbyProps)

            val howlerDist = if (howler.active) howler.distanceTo(player.x, player.z) else 999f
            if (isCreativeMode) {
                player.elapsedTimeSec += dt
                player.health = 100f
                player.sanity = 100f
                player.battery = 100f
                player.stamina = 100f
                player.damageFlash = 0f
                player.currentZone = chunkManager.getZoneAt(player.x, player.z, 999f)
                val dbgProx = if (howler.active) ((14f - howlerDist) / 14f).coerceIn(0f, 1f) else 0f
                audioEngine.entityProximity = dbgProx
                audioEngine.entityPan = if (howler.active) computeStereoPan(howler.x, howler.z) else 0f
                audioEngine.entityChasing = howler.active && howler.state == HowlerState.CHASE
                audioEngine.staticIntensity = 0.03f + dbgProx * 0.25f
            } else {
                val zone = chunkManager.getZoneAt(player.x, player.z, howlerDist)
                if (localEquippedItem != ItemType.FLASHLIGHT) {
                    player.flashlightOn = false
                }
                val underStableFluorescent = nearStableLamp || (!inDark && zone == ZoneType.LIMINAL)
                player.updateSurvival(dt, zone, inDark, howlerDist, chunkManager.currentLevel, nearStableLight = underStableFluorescent)
                if (localEquippedItem == ItemType.FLASHLIGHT) {
                    val delta = kotlin.math.abs(player.battery - lastReportedBatteryPct)
                    if (delta >= 1.0f || (player.battery <= 0.01f && lastReportedBatteryPct > 0.01f)) {
                        lastReportedBatteryPct = player.battery
                        callbacks.onFlashlightBatteryChanged(player.battery)
                    }
                }
                val proxRange = if (howler.state == HowlerState.CHASE) 16f else 13f
                val prox = if (howler.active) ((proxRange - howlerDist) / proxRange).coerceIn(0f, 1f) else 0f
                audioEngine.entityProximity = prox
                audioEngine.entityPan = if (howler.active) computeStereoPan(howler.x, howler.z) else 0f
                audioEngine.entityChasing = howler.active && howler.state == HowlerState.CHASE
                audioEngine.staticIntensity = when (zone) {
                    ZoneType.SAFE -> 0.03f + hallucinationSystem.vhsPulseStrength * 0.25f
                    ZoneType.LIMINAL -> (if (inDark) 0.14f else 0.08f) + prox * 0.48f + hallucinationSystem.vhsPulseStrength * 0.35f
                    ZoneType.ANOMALY -> (0.38f + prox * 0.62f + hallucinationSystem.vhsPulseStrength * 0.30f).coerceIn(0f, 1f)
                }
            }
        } else if (isCreativeMode) {
            player.elapsedTimeSec += dt
            player.health = 100f
            player.sanity = 100f
            player.battery = 100f
            player.stamina = 100f
            player.damageFlash = 0f
            player.currentZone = chunkManager.getZoneAt(player.x, player.z, 999f)
            audioEngine.entityProximity = 0f
            audioEngine.entityPan = 0f
            audioEngine.entityChasing = false
            audioEngine.staticIntensity = 0.03f
        } else {
            // Level 1 intact: Faceling, Skin-Stealer, Hound, Smiler
            if (isEntityAuthoritative) {
                chunkManager.getCollidersNear(entity.x, entity.z, 2.5f, nearbyColliders)
                chunkManager.getWallCollidersNear(entity.x, entity.z, 22f, nearbyWalls)
                nearbyLosBlockers.clear()
                nearbyLosBlockers.addAll(nearbyWalls)
                chunkManager.getClosedDoorAabbsNear(entity.x, entity.z, 22f, nearbyLosBlockers)
                chunkManager.getPropsNear(entity.x, entity.z, 4.5f, nearbyProps)
                entity.update(
                    dt = dt,
                    player = player,
                    playerInDark = inDark,
                    chunkManager = chunkManager,
                    colliders = nearbyColliders,
                    losBlockers = nearbyLosBlockers,
                    nearbyProps = nearbyProps,
                    onBarricadeBreak = { bar ->
                        chunkManager.removeProp(bar)
                        audioEngine.triggerDamageSound()
                        player.vhsSpike = maxOf(player.vhsSpike, 0.45f)
                        callbacks.onToast("¡La entidad rompió una barricada!")
                    },
                    onDoorBang = { bx, bz ->
                        val bd = kotlin.math.hypot(player.x - bx, player.z - bz)
                        val bangProx = ((18f - bd) / 18f).coerceIn(0.15f, 1f)
                        player.vhsSpike = maxOf(player.vhsSpike, 0.36f * bangProx)
                        audioEngine.triggerDamageSound()
                    },
                    onDoorForcedOpen = { door ->
                        chunkManager.forceOpenDoor(door)
                        callbacks.onDoorToggledSync(door.id, chunkManager.currentLevel, true)
                        audioEngine.triggerDoorSound()
                        player.vhsSpike = maxOf(player.vhsSpike, 0.42f)
                        callbacks.onToast("¡La entidad forzó una puerta!")
                    },
                    onPlayerCaught = {
                        player.damageFlash = 1.0f
                        player.vhsSpike = 0.78f
                        audioEngine.triggerDamageSound()
                        val deathX = player.x
                        val deathY = player.y
                        val deathZ = player.z
                        val deathYaw = player.yawRad
                        val deathLevel = chunkManager.currentLevel
                        val deathFloor = chunkManager.currentFloor
                        player.flashlightOn = false
                        val (rx, rz) = chunkManager.findNearestCotOrSpawn(deathX, deathZ)
                        player.x = rx; player.z = rz; player.y = 0f; player.vy = 0f
                        player.isHiddenInLocker = false; player.isHidden = false
                        player.posture = FurniturePosture.NONE; player.seatY = 0f; player.mountedPropId = -1L
                        player.health = 80f
                        player.sanity = (player.sanity - 22f).coerceAtLeast(25f)
                        entity.resetAround(rx, rz)
                        callbacks.onPlayerCaught(deathX, deathY, deathZ, deathYaw, deathLevel, deathFloor)
                    }
                )
            }
            chunkManager.getPropsNear(player.x, player.z, 4.5f, nearbyProps)

            if (entity.attackAnimTriggerCount != lastAttackAnimCount) {
                lastAttackAnimCount = entity.attackAnimTriggerCount
                entityAnimator.triggerAttackSwing()
            }
            entityAnimator.update(
                dt = dt,
                behavior = entity.behavior,
                moveSpeed = entity.currentSpeed,
                lookTargetYawOffsetDeg = entity.headLookOffsetDeg,
                attackProgress = entity.doorBreakProgress
            )

            val entityDist = entity.distanceTo(player.x, player.z)
            val zone = chunkManager.getZoneAt(player.x, player.z, entityDist)
            if (localEquippedItem != ItemType.FLASHLIGHT) {
                player.flashlightOn = false
            }
            player.updateSurvival(dt, zone, inDark, entityDist, chunkManager.currentLevel, nearStableLight = nearStableLamp)
            if (localEquippedItem == ItemType.FLASHLIGHT) {
                val delta = kotlin.math.abs(player.battery - lastReportedBatteryPct)
                if (delta >= 1.0f || (player.battery <= 0.01f && lastReportedBatteryPct > 0.01f)) {
                    lastReportedBatteryPct = player.battery
                    callbacks.onFlashlightBatteryChanged(player.battery)
                }
            }

            val prox = ((15f - entityDist) / 15f).coerceIn(0f, 1f)
            audioEngine.entityProximity = prox
            audioEngine.entityPan = computeStereoPan(entity.x, entity.z)
            audioEngine.entityChasing = entity.behavior == EntityBehavior.CHASE || entity.behavior == EntityBehavior.BREAK_DOOR
            audioEngine.staticIntensity = when (zone) {
                ZoneType.SAFE -> 0.03f
                ZoneType.LIMINAL -> (if (inDark) 0.14f else 0.08f) + prox * 0.45f
                ZoneType.ANOMALY -> (0.38f + prox * 0.62f).coerceIn(0f, 1f)
            }
        }

        // Periodically prune expired 5-minute corpses + backpacks
        corpsePruneTimerSec += dt
        if (corpsePruneTimerSec >= 1.0f) {
            corpsePruneTimerSec = 0f
            val expired = chunkManager.pruneExpiredCorpses()
            if (expired.isNotEmpty()) {
                callbacks.onCorpsesExpired(expired)
            }
        }

        // Discovery-gated Auto-Map updates for nearby lore notes & procedural trail marks (no spoilers)
        noteDiscoveryTimerSec += dt
        if (noteDiscoveryTimerSec >= 0.45f) {
            noteDiscoveryTimerSec = 0f
            val lvlNow = chunkManager.currentLevel
            val visibleNotes = chunkManager.getAllVisibleWorldNotes()
            for (n in visibleNotes) {
                val dx = n.x - player.x
                val dz = n.z - player.z
                if (dx * dx + dz * dz <= 3.6f * 3.6f) {
                    mapManager.markNoteDiscovered(lvlNow, n)
                }
            }
            val visibleMarks = chunkManager.getAllVisibleChalkMarks()
            for (m in visibleMarks) {
                if (!m.isProcedural) continue
                val dx = m.x - player.x
                val dz = m.z - player.z
                if (dx * dx + dz * dz <= 3.4f * 3.4f) {
                    mapManager.markProceduralTrailDiscovered(lvlNow, m)
                }
            }
        }

        // Raycast nearest interactable note, door, or prop within reach
        chunkManager.getDoorsNear(player.x, player.z, 4.5f, nearbyDoors)
        player.lookDirection(lookDir)
        val noteHit = if (!buildMode.active && !chalkMode.active && !notePlacementMode.active) {
            chunkManager.findTargetedWorldNote(player.x, player.getEyeY(), player.z, lookDir[0], lookDir[1], lookDir[2], 3.2f)
        } else null
        val propHit = AABBRaycast.pickProp(player.x, player.getEyeY(), player.z, lookDir[0], lookDir[1], lookDir[2], nearbyProps, 3.5f)
        val doorHit = AABBRaycast.pickDoor(player.x, player.getEyeY(), player.z, lookDir[0], lookDir[1], lookDir[2], nearbyDoors, 3.2f)

        if (noteHit != null) {
            currentTargetNote = noteHit
            currentTargetDoor = null
            currentTargetProp = null
        } else if (doorHit != null && (propHit == null || doorHit.distance <= propHit.distance)) {
            currentTargetNote = null
            currentTargetDoor = doorHit.door
            currentTargetProp = null
        } else {
            currentTargetNote = null
            currentTargetDoor = null
            currentTargetProp = propHit?.prop
        }

        // Update BUILD_MODE ghost preview every frame while active
        if (buildMode.active) {
            val propType = buildMode.currentPropType()
            val hasItem = isCreativeMode || (propType != null && callbacks.canPlaceStructure(propType))
            chunkManager.getCollidersNear(player.x, player.z, 6.5f, nearbyColliders)
            chunkManager.getPropsNear(player.x, player.z, 5.5f, nearbyProps)
            buildMode.updatePreview(
                camX = player.x,
                camY = player.getEyeY(),
                camZ = player.z,
                dirX = lookDir[0],
                dirY = lookDir[1],
                dirZ = lookDir[2],
                playerX = player.x,
                playerZ = player.z,
                hasItemAvailable = hasItem,
                colliders = nearbyColliders,
                nearbyPlayerProps = nearbyProps,
                aimedProp = currentTargetProp
            )
            // Ignore right-side auto-tap interactions while in BUILD_MODE
            if (requestInteractProp) requestInteractProp = false
        }

        // Update hold-to-spray extinguisher stream
        updateExtinguisherSpray(dt)

        // Update CHALK_TAPE 3D sticker ghost preview every frame while active
        if (chalkMode.active) {
            if (localEquippedItem != ItemType.CHALK_TAPE || (!isCreativeMode && callbacks.getChalkTapeCount() <= 0)) {
                chalkMode.exit()
            } else {
                chunkManager.getWallCollidersNear(player.x, player.z, 6.0f, nearbyWalls)
                chalkMode.updatePreview(
                    eyeX = player.x,
                    eyeY = player.getEyeY(),
                    eyeZ = player.z,
                    dx = lookDir[0],
                    dy = lookDir[1],
                    dz = lookDir[2],
                    wallColliders = nearbyWalls,
                    floorY = 0f
                )
                if (requestInteractProp) requestInteractProp = false
            }
        }

        // Update NOTE_ITEM 3D ghost preview (floors, desks/furniture tops, and vertical walls)
        if (notePlacementMode.active) {
            if (localEquippedItem != ItemType.NOTE_ITEM || (!isCreativeMode && callbacks.getNoteItemCount() <= 0)) {
                notePlacementMode.exit()
            } else {
                chunkManager.getWallCollidersNear(player.x, player.z, 6.0f, nearbyWalls)
                chunkManager.getFurnitureSurfaceBoxesNear(player.x, player.z, 4.5f, nearbySurfaceBoxes)
                notePlacementMode.updatePreview(
                    eyeX = player.x,
                    eyeY = player.getEyeY(),
                    eyeZ = player.z,
                    dx = lookDir[0],
                    dy = lookDir[1],
                    dz = lookDir[2],
                    wallColliders = nearbyWalls,
                    surfacePropBoxes = nearbySurfaceBoxes,
                    floorY = 0f
                )
                if (requestInteractProp) requestInteractProp = false
            }
        }

        val targetNote = currentTargetNote
        val targetDoor = currentTargetDoor
        val target = currentTargetProp
        if (requestInteractProp) {
            requestInteractProp = false
            if (player.isHiddenInLocker) {
                player.isHiddenInLocker = false
                val returnX = if (lockerReturnX != 0f || lockerReturnZ != 0f) lockerReturnX else player.x
                val returnZ = if (lockerReturnX != 0f || lockerReturnZ != 0f) lockerReturnZ else player.z
                val (sx, sz) = chunkManager.findSafePositionNear(returnX, returnZ, player.radius, player.height)
                player.x = sx; player.z = sz
                audioEngine.triggerDoorSound()
                return
            }
            if (player.posture != FurniturePosture.NONE) {
                player.unmountFurniture()
                val (sx, sz) = chunkManager.findSafePositionNear(player.x, player.z, player.radius, player.height)
                player.x = sx; player.z = sz
                audioEngine.triggerDoorSound()
                callbacks.onToast("De pie")
                return
            }
            if (targetNote != null) {
                mapManager.markNoteDiscovered(chunkManager.currentLevel, targetNote)
                audioEngine.triggerDoorSound()
                callbacks.onReadWorldNote(targetNote)
                return
            }
            if (targetDoor != null) {
                chunkManager.toggleDoor(targetDoor)
                audioEngine.triggerDoorSound()
                emitNoiseEvent(targetDoor.hingeX, targetDoor.hingeZ, 10.5f)
                callbacks.onDoorToggled(targetDoor.isOpen)
                callbacks.onDoorToggledSync(targetDoor.id, chunkManager.currentLevel, targetDoor.isOpen)
                return
            } else if (target != null) {
                when {
                    target.isTransition && target.targetLevel != null -> {
                        startLevelTransition(target.targetLevel)
                        return
                    }

                    target.type == PropType.CORPSE_BACKPACK && target.corpseId != null -> {
                        callbacks.onOpenCorpseBackpack(target.corpseId, target.isNpcExplorerCorpse)
                        return
                    }

                    target.type == PropType.DROPPED_ITEM && target.pickupItem != null -> {
                        if (chunkManager.removeDroppedItem(target)) {
                            audioEngine.triggerDismantleSound()
                            callbacks.onPickupItem(
                                item = target.pickupItem,
                                count = target.pickupCount,
                                batteryPct = target.pickupBatteryPct,
                                vhsTapeId = target.vhsTapeId,
                                label = target.label,
                                dropId = target.dropId
                            )
                        }
                        return
                    }

                    target.isCrtDesk -> {
                        callbacks.onOpenCrtDesk()
                        return
                    }

                    target.type == PropType.CRAFTING_BENCH -> {
                        callbacks.onOpenCraftingBench()
                        return
                    }

                    target.isNpc -> {
                        val npc = chunkManager.getChunkAtWorld(target.aabb.centerX, target.aabb.centerZ)?.level1Npc
                        if (npc != null) {
                            audioEngine.triggerDoorSound()
                            callbacks.onInteractNpc(npc)
                        }
                        return
                    }

                    target.type == PropType.STORAGE_CRATE && target.structureId != null && !target.isContainer -> {
                        callbacks.onOpenStorageCrate(target.structureId)
                        return
                    }

                    target.pickupItem != null -> {
                        chunkManager.removeProp(target)
                        audioEngine.triggerDismantleSound()
                        callbacks.onPickupItem(
                            item = target.pickupItem,
                            count = target.pickupCount,
                            batteryPct = target.pickupBatteryPct,
                            vhsTapeId = target.vhsTapeId,
                            label = target.label,
                            dropId = null
                        )
                        return
                    }

                    target.isFakeDoor -> {
                        player.vhsSpike = 0.72f
                        audioEngine.triggerTransitionSound()
                        if (kotlin.random.Random.nextFloat() < 0.35f) {
                            val cx = kotlin.random.Random.nextInt(-3, 4)
                            val cz = kotlin.random.Random.nextInt(-3, 4)
                            player.x = (cx * 16 + 8) * Chunk.CELL_SIZE
                            player.z = (cz * 16 + 8) * Chunk.CELL_SIZE
                            callbacks.onToast("¡No-clip accidental a otro sector!")
                        } else {
                            callbacks.onToast("No se abre... estática VHS")
                        }
                        return
                    }

                    target.isNoClipRelic -> {
                        chunkManager.removeProp(target)
                        player.vhsSpike = 0.65f
                        audioEngine.triggerTransitionSound()
                        callbacks.onNoClipRelicExamined()
                        return
                    }

                    target.isContainer && target.isInspectedEmpty -> {
                        return
                    }

                    target.isContainer && (!target.isHideSpot || !target.isLooted) -> {
                        callbacks.onContainerLooted(target)
                        return
                    }

                    target.type == PropType.METAL_LOCKER && target.isHideSpot -> {
                        lockerReturnX = player.x; lockerReturnZ = player.z
                        player.x = target.aabb.centerX; player.z = target.aabb.centerZ
                        player.isHiddenInLocker = true
                        player.flashlightOn = false
                        audioEngine.triggerDoorSound()
                        callbacks.onToast("Oculto en locker (linterna apagada)")
                        return
                    }

                    target.seatPosture != FurniturePosture.NONE -> {
                        val zoneNow = chunkManager.getChunkZoneAt(target.aabb.centerX, target.aabb.centerZ)
                        if (target.isAnomalousFurniture || zoneNow == Level0Zone.ANOMALY || zoneNow == Level0Zone.NOCLIP) {
                            player.vhsSpike = 0.28f
                            callbacks.onToast("Mueble afectado por anomalía — no usable")
                        } else {
                            player.mountFurniture(target)
                            audioEngine.triggerDoorSound()
                            callbacks.onToast(
                                if (target.seatPosture == FurniturePosture.LYING) {
                                    "Acostado — Toca o muévete para levantarte"
                                } else {
                                    "Sentado — Toca o muévete para levantarte"
                                }
                            )
                        }
                        return
                    }

                    target.isHideSpot -> {
                        player.isCrouching = true
                        player.flashlightOn = false
                        callbacks.onToast("Agachado tras cobertura")
                        return
                    }
                }
            }
        }

        for (prop in nearbyProps) {
            if (prop.isTransition && prop.targetLevel != null) {
                val dx = player.x - prop.aabb.centerX; val dz = player.z - prop.aabb.centerZ
                if (dx * dx + dz * dz < 1.05f * 1.05f) {
                    startLevelTransition(prop.targetLevel)
                    return
                }
            }
        }

        if (isHoldingDismantle && target != null && target.isDismantlable) {
            if (player.targetPropId != target.id) {
                player.targetPropId = target.id
                player.dismantleProgress = 0f
            }
            val speedMult = when {
                isCreativeMode -> 4.0f
                callbacks.hasCrowbar() -> 2.0f
                else -> 1.0f
            }
            player.dismantleProgress += (dt * speedMult) / target.dismantleTime
            if (player.dismantleProgress >= 1.0f) {
                player.dismantleProgress = 0f; player.targetPropId = -1L
                val primaryItem = target.dismantleItem
                if (chunkManager.removeProp(target)) {
                    audioEngine.triggerDismantleSound()
                    if (chunkManager.currentLevel == LevelType.LEVEL_0 && !target.isPlayerStructure) {
                        // Level 0 dismantling is slow, noisy (22 m, priority 4), and rarely yields salvage
                        pushUnifiedNoise(NoiseType.DISMANTLE, player.x, player.z, ttl = 1.6f, syncOnline = true)
                        val rng = kotlin.random.Random(target.id xor chunkManager.currentSeed)
                        if (rng.nextFloat() < 0.18f && primaryItem != null) {
                            val salvage = if (primaryItem == ItemType.WOOD_PLANK) ItemType.WOOD_PLANK else ItemType.SCRAP_METAL
                            callbacks.onResourcesCollected(
                                primary = salvage,
                                amount = 1,
                                secondary = null,
                                secondaryAmount = 0,
                                label = target.label
                            )
                        } else {
                            callbacks.onToast("Mueble roto sin botín útil · ¡Mucho ruido!")
                        }
                    } else if (primaryItem != null) {
                        pushUnifiedNoise(NoiseType.DISMANTLE, player.x, player.z, ttl = 1.1f, syncOnline = true)
                        callbacks.onResourcesCollected(
                            primary = primaryItem,
                            amount = target.dismantleAmount,
                            secondary = target.secondaryDismantleItem,
                            secondaryAmount = target.secondaryDismantleAmount,
                            label = target.label
                        )
                    }
                }
                currentTargetProp = null
            }
        } else {
            player.dismantleProgress = (player.dismantleProgress - dt * 3.0f).coerceAtLeast(0f)
            if (target == null) player.targetPropId = -1L
        }

        if (!isCreativeMode && player.health <= 0f) {
            isGameOver = true
            audioEngine.isWalking = false
            audioEngine.triggerDamageSound()
            player.flashlightOn = false
            callbacks.onPlayerDied(
                timeSec = player.elapsedTimeSec.toInt(),
                level = chunkManager.currentLevel,
                deathX = player.x,
                deathY = player.y,
                deathZ = player.z,
                deathYawRad = player.yawRad,
                floor = chunkManager.currentFloor
            )
        }
    }

    private fun updatePlayerAnimations(dt: Float) {
        localVisualState = PlayerVisualState(
            id = "local",
            x = player.x,
            y = player.y,
            z = player.z,
            yaw = player.yawRad,
            pitch = player.pitchRad,
            isMoving = player.isMoving,
            isRunning = player.isSprinting,
            isCrouching = player.isCrouching,
            isJumping = !player.isGrounded,
            flashlightOn = player.flashlightOn,
            equippedItem = localEquippedItem,
            hurtFlash = player.damageFlash,
            posture = player.posture,
            seatY = player.seatY
        )
        localPlayerAnimator.update(dt, localVisualState, isRemote = false)

        if (debugRemotePlayerEnabled) {
            if (!debugDummyAnchored) {
                val fx = sin(player.yawRad)
                val fz = -cos(player.yawRad)
                debugDummyX = player.x + fx * 2.4f
                debugDummyZ = player.z + fz * 2.4f
                debugDummyYaw = player.yawRad + Math.PI.toFloat()
                debugDummyTime = 0f
                debugDummyAnchored = true
            }
            debugDummyTime += dt
            val itemIdx = ((debugDummyTime / 3.5f).toInt()) % debugHeldCycle.size
            val posePhase = ((debugDummyTime / 3.5f).toInt()) % 6
            val isWalk = posePhase == 1
            val isRun = posePhase == 2
            val isCrouch = posePhase == 3
            val dummyPosture = when (posePhase) {
                4 -> FurniturePosture.SITTING
                5 -> FurniturePosture.LYING
                else -> FurniturePosture.NONE
            }
            val dummySeatY = when (dummyPosture) {
                FurniturePosture.SITTING -> 0.45f
                FurniturePosture.LYING -> 0.36f
                FurniturePosture.NONE -> 0f
            }
            val chosenItem = if (dummyPosture == FurniturePosture.LYING) null else debugHeldCycle[itemIdx]
            debugDummyVisualState = PlayerVisualState(
                id = "debug_remote",
                x = debugDummyX,
                y = 0f,
                z = debugDummyZ,
                yaw = debugDummyYaw + if (dummyPosture == FurniturePosture.NONE) sin(debugDummyTime * 0.65f) * 0.35f else 0f,
                pitch = if (dummyPosture == FurniturePosture.LYING) 0f else sin(debugDummyTime * 0.9f) * 0.32f,
                isMoving = isWalk || isRun,
                isRunning = isRun,
                isCrouching = isCrouch,
                isJumping = false,
                flashlightOn = dummyPosture != FurniturePosture.LYING && chosenItem == ItemType.FLASHLIGHT,
                equippedItem = chosenItem,
                hurtFlash = 0f,
                posture = dummyPosture,
                seatY = dummySeatY
            )
            val anim = remotePlayerAnimators.getOrPut("debug_remote") { PlayerAnimator() }
            anim.update(dt, debugDummyVisualState, isRemote = true)
        } else if (debugDummyAnchored) {
            debugDummyAnchored = false
            remotePlayerAnimators.remove("debug_remote")
        }

        val mpHook = onMultiplayerTick
        if (mpHook != null && !isTitleMode) {
            val inAnom = chunkManager.getChunkZoneAt(player.x, player.z) == Level0Zone.ANOMALY
            val synced = mpHook.invoke(dt, localVisualState, chunkManager.currentLevel, inAnom)
            remotePlayers = synced
        }

        val remotes = remotePlayers
        for (i in remotes.indices) {
            val rs = remotes[i]
            val anim = remotePlayerAnimators.getOrPut(rs.id) { PlayerAnimator() }
            anim.update(dt, rs, isRemote = true)
        }
    }

    private fun updateTacticalEntities(dt: Float) {
        while (true) {
            val rf = pendingRemoteFlares.poll() ?: break
            thrownFlares.add(rf)
        }
        while (true) {
            val rc = pendingRemoteCans.poll() ?: break
            thrownCans.add(rc)
        }
        while (true) {
            val rs = pendingRemoteSmokeClouds.poll() ?: break
            smokeClouds.add(rs)
        }
        while (true) {
            val bang = pendingServerDoorBangs.poll() ?: break
            val bd = kotlin.math.hypot(player.x - bang.first, player.z - bang.second)
            val bangProx = ((18f - bd) / 18f).coerceIn(0.15f, 1f)
            player.vhsSpike = maxOf(player.vhsSpike, 0.36f * bangProx)
            audioEngine.triggerDamageSound()
            entityAnimator.triggerAttackSwing()
        }
        if (pendingServerCaught) {
            pendingServerCaught = false
            if (!isCreativeMode) {
                player.damageFlash = 1.0f
                player.vhsSpike = 0.78f
                audioEngine.triggerDamageSound()
                val deathX = player.x
                val deathY = player.y
                val deathZ = player.z
                val deathYaw = player.yawRad
                val deathLevel = chunkManager.currentLevel
                val deathFloor = chunkManager.currentFloor
                player.flashlightOn = false
                val (rx, rz) = chunkManager.findNearestCotOrSpawn(deathX, deathZ)
                player.x = rx; player.z = rz; player.y = 0f; player.vy = 0f
                player.isHiddenInLocker = false; player.isHidden = false
                player.posture = FurniturePosture.NONE; player.seatY = 0f; player.mountedPropId = -1L
                player.health = 80f
                player.sanity = (player.sanity - 22f).coerceAtLeast(25f)
                entityAnimator.triggerAttackSwing()
                callbacks.onPlayerCaught(deathX, deathY, deathZ, deathYaw, deathLevel, deathFloor)
            }
        }
        val srvHitDmg = pendingServerHowlerHitDamage
        if (srvHitDmg > 0f) {
            pendingServerHowlerHitDamage = 0f
            if (!isCreativeMode) {
                player.health = (player.health - srvHitDmg).coerceAtLeast(0f)
                player.damageFlash = 1.0f
                player.vhsSpike = maxOf(player.vhsSpike, 0.78f)
                audioEngine.triggerDamageSound()
                audioEngine.triggerHowlerChaseScreech(computeStereoPan(howler.x, howler.z), 0.92f)
                howlerAnimator.triggerAttackSwipe()
                if (player.health > 0f) {
                    callbacks.onToast("¡Impacto del Howler! Huye o usa el extintor")
                }
            }
        }
        val rb = pendingRemoteBlindSec
        if (rb > 0f) {
            pendingRemoteBlindSec = 0f
            if (chunkManager.currentLevel == LevelType.LEVEL_0) {
                if (isEntityAuthoritative || howler.isDebugSpawned) {
                    howler.applyExtinguisherBlind(rb)
                }
            } else if (isEntityAuthoritative) {
                entity.blind(rb)
            }
        }

        var fi = thrownFlares.size - 1
        while (fi >= 0) {
            val fl = thrownFlares[fi]
            fl.lifeLeft -= dt
            if (!fl.grounded) {
                fl.vy += -11.5f * dt
                val nx = fl.x + fl.vx * dt
                val nz = fl.z + fl.vz * dt
                val ny = fl.y + fl.vy * dt
                if (nearbyColliders.any { it.intersects(AABB.fromCenter(nx, ny, nz, 0.14f, 0.14f, 0.14f)) }) {
                    fl.vx *= -0.3f; fl.vz *= -0.3f
                } else {
                    fl.x = nx; fl.z = nz
                }
                if (ny <= 0.08f) {
                    fl.y = 0.08f; fl.vy = 0f; fl.vx = 0f; fl.vz = 0f; fl.grounded = true
                } else {
                    fl.y = ny
                }
            }
            if (fl.lifeLeft <= 0f) thrownFlares.removeAt(fi)
            fi--
        }

        var ci = thrownCans.size - 1
        while (ci >= 0) {
            val c = thrownCans[ci]
            c.lifeLeft -= dt
            if (!c.bounced) {
                c.vy += -12.0f * dt
                val nx = c.x + c.vx * dt
                val nz = c.z + c.vz * dt
                val ny = c.y + c.vy * dt
                val hitWall = nearbyColliders.any { it.intersects(AABB.fromCenter(nx, ny, nz, 0.14f, 0.14f, 0.14f)) }
                if (hitWall || ny <= 0.08f) {
                    c.bounced = true
                    c.y = ny.coerceAtLeast(0.08f)
                    c.vx = 0f; c.vy = 0f; c.vz = 0f
                    pushUnifiedNoise(NoiseType.EMPTY_CAN, c.x, c.z, ttl = 2.6f, syncOnline = true)
                    audioEngine.triggerCanClatter()
                } else {
                    c.x = nx; c.y = ny; c.z = nz
                }
            }
            if (c.lifeLeft <= 0f) thrownCans.removeAt(ci)
            ci--
        }

        var si = smokeClouds.size - 1
        while (si >= 0) {
            val s = smokeClouds[si]
            s.lifeLeft -= dt
            s.radius = (s.radius + dt * 1.4f).coerceAtMost(s.maxRadius)
            if (chunkManager.currentLevel == LevelType.LEVEL_0) {
                if ((isEntityAuthoritative || howler.isDebugSpawned) && howler.active && howler.distanceTo(s.x, s.z) < s.radius + 0.6f) {
                    howler.applyExtinguisherBlind(HOWLER_CONFIG.BLIND_DURATION_SEC)
                }
            } else if (isEntityAuthoritative && entity.distanceTo(s.x, s.z) < s.radius + 0.6f) {
                entity.blind(2.0f)
            }
            if (s.lifeLeft <= 0f) smokeClouds.removeAt(si)
            si--
        }
    }

    private fun computeStereoPan(wx: Float, wz: Float): Float {
        val dx = wx - player.x
        val dz = wz - player.z
        val dist = kotlin.math.hypot(dx, dz).coerceAtLeast(0.01f)
        val rx = cos(player.yawRad)
        val rz = sin(player.yawRad)
        return ((dx * rx + dz * rz) / dist).coerceIn(-1f, 1f)
    }

    private fun isNearMisdirectionOrFakeExit(wx: Float, wz: Float): Boolean {
        val marks = chunkManager.getAllVisibleChalkMarks()
        for (i in marks.indices) {
            val m = marks[i]
            if (!m.isProcedural) continue
            if (m.stickerId == "exit" || m.stickerId == "arrow" || m.text.contains("EXIT", ignoreCase = true)) {
                val dx = m.x - wx
                val dz = m.z - wz
                if (dx * dx + dz * dz <= 9.5f * 9.5f) return true
            }
        }
        return false
    }

    private fun startLevelTransition(next: LevelType) {
        if (transitionTarget != null) return
        transitionTarget = next
        transitionSwapped = false
        audioEngine.triggerTransitionSound()
    }

    private fun updateCameraMatrices() {
        val eyeX: Float; val eyeY: Float; val eyeZ: Float
        if (isTitleMode) {
            val (sx, sz) = chunkManager.getSafeSpawnPoint()
            eyeX = sx + sin(simTimeSec * 0.28f) * 1.45f
            eyeY = 1.65f + sin(simTimeSec * 0.5f) * 0.04f
            eyeZ = sz + 1.25f + cos(simTimeSec * 0.22f) * 0.7f
            val tx = sx + sin(simTimeSec * 0.24f) * 0.6f; val ty = 1.42f; val tz = sz - 5.5f
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, tx, ty, tz, 0f, 1f, 0f)
            lookDir[0] = tx - eyeX; lookDir[1] = ty - eyeY; lookDir[2] = tz - eyeZ
            player.x = eyeX; player.z = eyeZ
        } else {
            player.lookDirection(lookDir)
            eyeX = player.x
            eyeY = player.getEyeY()
            eyeZ = player.z
            Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, eyeX + lookDir[0], eyeY + lookDir[1], eyeZ + lookDir[2], 0f, 1f, 0f)
        }
        eyeWorldX = eyeX; eyeWorldY = eyeY; eyeWorldZ = eyeZ
        // Extract camera right & up basis vectors directly from viewMatrix for billboard flares
        camRight[0] = viewMatrix[0]; camRight[1] = viewMatrix[4]; camRight[2] = viewMatrix[8]
        camUp[0] = viewMatrix[1]; camUp[1] = viewMatrix[5]; camUp[2] = viewMatrix[9]
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
    }

    private fun bindSceneUniforms(level: LevelType) {
        val isL1 = level == LevelType.LEVEL_1
        val fp = if (isL1) chunkManager.getLevel1FloorProfile() else null
        val blackout = isL1 && chunkManager.powerState == com.backrooms.vhs.world.Level1PowerState.BLACKOUT
        val flicker = isL1 && chunkManager.powerState == com.backrooms.vhs.world.Level1PowerState.FLICKER
        val fogR = when { blackout -> 0.008f; flicker && fp != null -> fp.fogR * 0.72f; fp != null -> fp.fogR; else -> level.fogR }
        val fogG = when { blackout -> 0.012f; flicker && fp != null -> fp.fogG * 0.72f; fp != null -> fp.fogG; else -> level.fogG }
        val fogB = when { blackout -> 0.018f; flicker && fp != null -> fp.fogB * 0.74f; fp != null -> fp.fogB; else -> level.fogB }
        val fogD = when {
            blackout -> (fp?.fogDensity ?: level.fogDensity) + 0.028f
            flicker && fp != null -> fp.fogDensity + 0.008f
            fp != null -> fp.fogDensity
            else -> level.fogDensity
        }
        val ambR = when { blackout -> 0.010f; flicker && fp != null -> fp.ambientR * 0.55f; fp != null -> fp.ambientR; else -> level.ambientR }
        val ambG = when { blackout -> 0.012f; flicker && fp != null -> fp.ambientG * 0.55f; fp != null -> fp.ambientG; else -> level.ambientG }
        val ambB = when { blackout -> 0.018f; flicker && fp != null -> fp.ambientB * 0.58f; fp != null -> fp.ambientB; else -> level.ambientB }

        GLES30.glUseProgram(sceneProgram)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, identityMatrix, 0)
        GLES30.glUniform3f(uCamPos, eyeWorldX, eyeWorldY, eyeWorldZ)
        GLES30.glUniform3f(uFlashDir, lookDir[0], lookDir[1], lookDir[2])
        GLES30.glUniform1f(uFlashOn, if (player.flashlightOn || isTitleMode) 1f else 0f)
        GLES30.glUniform1f(uFlashBattery, if (isTitleMode) 100f else player.battery)
        GLES30.glUniform3f(uFogColor, fogR, fogG, fogB)
        GLES30.glUniform1f(uFogDensity, fogD)
        GLES30.glUniform3f(uAmbientColor, ambR, ambG, ambB)
        GLES30.glUniform1f(uTime, wrappedTimeSec())
        GLES30.glUniform1i(uLightCount, lightManager.activeLightCount)
        GLES30.glUniform4fv(uLightPosRadius, lightManager.maxLights, lightManager.lightPosRadius, 0)
        GLES30.glUniform4fv(uLightColorIntensity, lightManager.maxLights, lightManager.lightColorIntensity, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(uTex, 0)
    }

    private fun renderScene(level: LevelType) {
        handFlares.clear()
        bindSceneUniforms(level)

        val stride = MeshBuilder.FLOATS_PER_VERTEX * 4
        val activeFloor = chunkManager.currentFloor
        for (chunk in chunkManager.getLoadedChunks()) {
            val batches = chunk.gpuBatches
            if (batches.isEmpty()) continue
            val yOffset = if (chunk.level == LevelType.LEVEL_1 && chunk.isPortalPreview) {
                (chunk.floor - activeFloor) * com.backrooms.vhs.world.Level1FloorProfile.FLOOR_STEP_Y
            } else 0f
            if (yOffset != 0f) {
                Matrix.setIdentityM(chunkModelMatrix, 0)
                Matrix.translateM(chunkModelMatrix, 0, 0f, yOffset, 0f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, chunkModelMatrix, 0)
            } else {
                GLES30.glUniformMatrix4fv(uModel, 1, false, identityMatrix, 0)
            }
            for (batch in batches) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, batch.vboId)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(batch.material))

                val emissive = batch.material == MaterialId.LAMP_EMISSIVE ||
                    batch.material == MaterialId.LAMP_AMBER ||
                    batch.material == MaterialId.LAMP_RED ||
                    batch.material == MaterialId.LAMP_STABLE ||
                    batch.material == MaterialId.BEACON_GLOW ||
                    batch.material == MaterialId.STAIR_SIGN_UP ||
                    batch.material == MaterialId.STAIR_SIGN_DOWN
                val glitch = batch.material == MaterialId.GLITCH_PORTAL
                GLES30.glUniform1i(uIsEmissive, if (emissive) 1 else 0)
                GLES30.glUniform1i(uIsGlitch, if (glitch) 1 else 0)

                GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
                GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
                GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 24)
                GLES30.glEnableVertexAttribArray(3); GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 32)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, batch.vertexCount)
            }
        }
        GLES30.glUniformMatrix4fv(uModel, 1, false, identityMatrix, 0)

        // Animated hinged door leaves
        if (woodDoorVbo != 0 && metalDoorVbo != 0) {
            GLES30.glUniform1i(uIsEmissive, 0)
            GLES30.glUniform1i(uIsGlitch, 0)
            GLES30.glEnableVertexAttribArray(0); GLES30.glEnableVertexAttribArray(1)
            GLES30.glEnableVertexAttribArray(2); GLES30.glEnableVertexAttribArray(3)
            val maxDoorDistSq = 36f * 36f
            for (chunk in chunkManager.getLoadedChunks()) {
                val doorYOffset = if (chunk.level == LevelType.LEVEL_1 && chunk.isPortalPreview) {
                    (chunk.floor - activeFloor) * com.backrooms.vhs.world.Level1FloorProfile.FLOOR_STEP_Y
                } else 0f
                val doors = chunk.doors
                for (i in doors.indices) {
                    val door = doors[i]
                    val dx = door.hingeX - player.x
                    val dz = door.hingeZ - player.z
                    if (dx * dx + dz * dz > maxDoorDistSq) continue

                    val baseYawDeg = if (door.horizontal) 0f else -90f
                    val swingDeg = Math.toDegrees((door.openAngleRad * door.swingSign).toDouble()).toFloat()
                    Matrix.setIdentityM(doorModelMatrix, 0)
                    Matrix.translateM(doorModelMatrix, 0, door.hingeX, doorYOffset, door.hingeZ)
                    Matrix.rotateM(doorModelMatrix, 0, baseYawDeg + swingDeg, 0f, 1f, 0f)
                    GLES30.glUniformMatrix4fv(uModel, 1, false, doorModelMatrix, 0)

                    val vbo = if (door.isMetal) metalDoorVbo else woodDoorVbo
                    val vCount = if (door.isMetal) metalDoorVertexCount else woodDoorVertexCount
                    val mat = if (door.isMetal) MaterialId.METAL else MaterialId.WOOD_TRIM
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(mat))
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
                    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
                    GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 24)
                    GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 32)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vCount)
                }
            }
        }

        // Entity rendering: Level 0 renders ONLY the Howler (Bacteria) + local sanity silhouette;
        // Level 1 keeps its 4 distinct silhouettes (Faceling/Skin-Stealer/Hound/Smiler) intact.
        if (!isTitleMode) {
            if (level == LevelType.LEVEL_1) {
                if (!isCreativeMode) {
                    val l1Kind = entity.level1Kind ?: com.backrooms.vhs.world.Level1EntityKind.SKIN_STEALER
                    level1EntityModels.draw(
                        kind = l1Kind,
                        worldX = entity.x,
                        worldZ = entity.z,
                        yawRad = entity.yawRad,
                        timeSec = simTimeSec,
                        moveSpeed = entity.currentSpeed,
                        uModel = uModel,
                        uIsEmissive = uIsEmissive,
                        uIsGlitch = uIsGlitch,
                        strideBytes = stride,
                        textures = textures
                    )
                }
            } else {
                if (howler.active) {
                    GLES30.glUniform1i(uIsEmissive, 0)
                    GLES30.glUniform1i(uIsGlitch, 0)
                    howlerModel.draw(
                        worldX = howler.x,
                        worldZ = howler.z,
                        yawRad = howler.yawRad,
                        pose = howlerAnimator.pose,
                        uModel = uModel,
                        strideBytes = stride,
                        textureId = textures.getTextureId(MaterialId.ENTITY_BODY)
                    )
                }
                val hallSil = hallucinationSystem.activeSilhouette
                if (hallSil != null && !isCreativeMode) {
                    GLES30.glUniform1i(uIsEmissive, 0)
                    GLES30.glUniform1i(uIsGlitch, 0)
                    howlerModel.drawHallucinationSilhouette(
                        worldX = hallSil.x,
                        worldZ = hallSil.z,
                        yawRad = hallSil.yawRad,
                        visibility = hallSil.visibility,
                        uModel = uModel,
                        strideBytes = stride,
                        textureId = textures.getTextureId(MaterialId.ENTITY_BODY)
                    )
                }
            }
        }

        // Local player 1st-person body (torso, legs & boots visible when looking down; head & right arm hidden)
        if (!isTitleMode && !player.isHiddenInLocker) {
            playerModel.drawBody(
                state = localVisualState,
                pose = localPlayerAnimator.pose,
                hideHead = true,
                hideRightArm = true,
                uModel = uModel,
                uIsEmissive = uIsEmissive,
                strideBytes = stride,
                textures = textures
            )
        }

        // Dynamically animated Level 1 merchant NPCs (sitting/inspecting + walking patrol)
        if (level == LevelType.LEVEL_1) {
            val activeFlrNpc = chunkManager.currentFloor
            for (chunk in chunkManager.getLoadedChunks()) {
                val npc = chunk.level1Npc ?: continue
                if (chunk.level != LevelType.LEVEL_1) continue
                val yOff = if (chunk.isPortalPreview) {
                    (chunk.floor - activeFlrNpc) * com.backrooms.vhs.world.Level1FloorProfile.FLOOR_STEP_Y
                } else 0f
                val pose = level1NpcModel.computePose(npc, simTimeSec, player.x, player.z)
                level1NpcModel.draw(
                    npc = npc,
                    pose = pose,
                    yOffset = yOff,
                    uModel = uModel,
                    uIsEmissive = uIsEmissive,
                    uIsGlitch = uIsGlitch,
                    strideBytes = stride,
                    textures = textures
                )
                // Keep interaction highlight/raycast box aligned with the live animated NPC
                if (!chunk.isPortalPreview) {
                    synchronized(chunk) {
                        val props = chunk.props
                        for (pi in props.indices) {
                            val pr = props[pi]
                            if (pr.isNpc && pr.npcId == npc.id) {
                                props[pi] = pr.copy(
                                    aabb = AABB.fromCenter(npc.liveX, 0f, npc.liveZ, 1.05f, 1.85f, 1.05f)
                                )
                                break
                            }
                        }
                    }
                }
            }
        }

        // Remote players (multiplayer-ready pipeline) + optional debug explorer
        val remotes = remotePlayers
        for (i in remotes.indices) {
            val rs = remotes[i]
            val anim = remotePlayerAnimators[rs.id] ?: continue
            drawRemotePlayerWithFlares(rs, anim.pose, stride)
        }
        if (debugRemotePlayerEnabled && debugDummyAnchored && !isTitleMode) {
            val anim = remotePlayerAnimators["debug_remote"]
            if (anim != null) {
                drawRemotePlayerWithFlares(debugDummyVisualState, anim.pose, stride)
            }
        }

        // Fallen player corpses (paired with interactable 3D backpacks in chunks)
        val activeCorpses = mapManager.getCorpses(level, chunkManager.currentFloor)
        for (i in activeCorpses.indices) {
            val c = activeCorpses[i]
            playerModel.drawCorpse(
                x = c.x,
                y = c.y,
                z = c.z,
                yawRad = c.yawRad,
                uModel = uModel,
                uIsEmissive = uIsEmissive,
                strideBytes = stride,
                textures = textures,
                isWornNpc = false
            )
        }
        // Procedural fallen NPC explorer corpses (worn & torn yellow hazmat suit beside explorer backpack)
        val npcCorpses = chunkManager.getAllVisibleNpcCorpses()
        for (i in npcCorpses.indices) {
            val c = npcCorpses[i]
            playerModel.drawCorpse(
                x = c.x,
                y = c.y,
                z = c.z,
                yawRad = c.yawRad,
                uModel = uModel,
                uIsEmissive = uIsEmissive,
                strideBytes = stride,
                textures = textures,
                isWornNpc = true
            )
        }

        GLES30.glDisableVertexAttribArray(3); GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // Selection highlight outline (door or prop)
        val targetDoor = currentTargetDoor
        val target = currentTargetProp
        val highlightBox = targetDoor?.getRaycastAabb() ?: target?.aabb
        if (!isTitleMode && player.posture == FurniturePosture.NONE && highlightBox != null) {
            MeshBuilder.writeHighlightLines(highlightBox, highlightData, 0.03f)
            highlightBuffer.position(0); highlightBuffer.put(highlightData); highlightBuffer.position(0)
            GLES30.glUseProgram(lineProgram)
            GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, viewProjMatrix, 0)
            when {
                targetDoor != null -> GLES30.glUniform4f(uLineColor, 0.28f, 0.96f, 0.78f, 1.0f)
                target?.isAnomalousFurniture == true -> GLES30.glUniform4f(uLineColor, 0.96f, 0.34f, 0.28f, 1.0f)
                target?.seatPosture != FurniturePosture.NONE -> GLES30.glUniform4f(uLineColor, 0.30f, 0.98f, 0.78f, 1.0f)
                target?.isTransition == true || target?.type == PropType.STABLE_LAMP -> GLES30.glUniform4f(uLineColor, 0.25f, 1.0f, 0.80f, 1.0f)
                target?.isContainer == true && target.isLooted == false -> GLES30.glUniform4f(uLineColor, 0.30f, 0.98f, 0.78f, 1.0f)
                target?.type == PropType.CORPSE_BACKPACK || target?.type == PropType.DROPPED_ITEM -> GLES30.glUniform4f(uLineColor, 1.0f, 0.78f, 0.24f, 1.0f)
                target?.type == PropType.CRAFTING_BENCH || target?.type == PropType.STORAGE_CRATE -> GLES30.glUniform4f(uLineColor, 0.96f, 0.72f, 0.28f, 1.0f)
                else -> GLES30.glUniform4f(uLineColor, 1.0f, 0.88f, 0.38f, 1.0f)
            }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, highlightVbo)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, highlightData.size * 4, highlightBuffer)
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
            GLES30.glLineWidth(3.0f)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, 24)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
    }

    /** Draw persistent + procedural 3D chalk stickers, readable/writable 3D notes, and active ghost previews. */
    private fun renderChalkMarks(level: LevelType) {
        val marks = chunkManager.getAllVisibleChalkMarks()
        if (marks.isNotEmpty()) {
            chalkDecalRenderer.renderMarks(viewProjMatrix, marks, chunkManager.currentFloor, player.x, player.z)
        }
        val notes = chunkManager.getAllVisibleWorldNotes()
        if (notes.isNotEmpty()) {
            chalkDecalRenderer.renderNotes(viewProjMatrix, notes, chunkManager.currentFloor, player.x, player.z)
        }
        if (!isTitleMode && chalkMode.active && chalkMode.previewValid) {
            chalkDecalRenderer.renderPreview(viewProjMatrix, chalkMode, wrappedTimeSec())
        }
        if (!isTitleMode && notePlacementMode.active && notePlacementMode.previewValid) {
            chalkDecalRenderer.renderNotePreview(viewProjMatrix, notePlacementMode, wrappedTimeSec())
        }
    }

    /** Lightweight 3D parabolic aim-arc preview when holding throwable empty_can or flare. */
    private fun renderThrowArcPreview() {
        val item = localEquippedItem
        if (isTitleMode || isPaused || isGameOver || buildMode.active || chalkMode.active || notePlacementMode.active || throwArcVbo == 0) return
        if (item != ItemType.EMPTY_CAN && item != ItemType.FLARE) return
        if (player.isHiddenInLocker || player.posture != FurniturePosture.NONE) return

        val origin = FloatArray(3)
        val vel = FloatArray(3)
        computeThrowLaunch(item, origin, vel)
        val gravity = if (item == ItemType.EMPTY_CAN) -12.0f else -11.5f

        var px = origin[0]
        var py = origin[1]
        var pz = origin[2]
        var vx = vel[0]
        var vy = vel[1]
        var vz = vel[2]
        val stepDt = 0.065f
        var floatIdx = 0
        var lineVerts = 0

        for (step in 0 until 18) {
            vy += gravity * stepDt
            val nx = px + vx * stepDt
            val ny = py + vy * stepDt
            val nz = pz + vz * stepDt
            val hitFloor = ny <= 0.08f
            val hitWall = nearbyColliders.any { it.intersects(AABB.fromCenter(nx, ny.coerceAtLeast(0.08f), nz, 0.14f, 0.14f, 0.14f)) }
            val endY = ny.coerceAtLeast(0.08f)

            // Draw dashed segments (leave slight gaps for crisp retro trajectory aesthetic)
            if (step % 2 == 0 || hitFloor || hitWall) {
                throwArcData[floatIdx++] = px
                throwArcData[floatIdx++] = py
                throwArcData[floatIdx++] = pz
                throwArcData[floatIdx++] = nx
                throwArcData[floatIdx++] = endY
                throwArcData[floatIdx++] = nz
                lineVerts += 2
            }
            px = nx; py = endY; pz = nz
            if (hitFloor || hitWall) break
        }
        if (lineVerts < 2) return

        throwArcBuffer.position(0)
        throwArcBuffer.put(throwArcData, 0, floatIdx)
        throwArcBuffer.position(0)

        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, viewProjMatrix, 0)
        if (item == ItemType.FLARE) {
            GLES30.glUniform4f(uLineColor, 1.0f, 0.44f, 0.18f, 0.92f)
        } else {
            GLES30.glUniform4f(uLineColor, 0.98f, 0.80f, 0.30f, 0.88f)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, throwArcVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, floatIdx * 4, throwArcBuffer)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glLineWidth(3.0f)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, lineVerts)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawRemotePlayerWithFlares(state: PlayerVisualState, pose: PlayerPose, stride: Int) {
        val wroteTip = playerModel.drawBody(
            state = state,
            pose = pose,
            hideHead = false,
            hideRightArm = false,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
            strideBytes = stride,
            textures = textures,
            outTipWorld = remoteTipScratch
        )
        if (!wroteTip) return
        when {
            state.showVirtualFlashlight -> handFlares.add(
                HandFlare(remoteTipScratch[0], remoteTipScratch[1], remoteTipScratch[2], 1.0f, 0.96f, 0.85f, 0.24f, 0.55f)
            )
            state.equippedItem == ItemType.FLARE -> handFlares.add(
                HandFlare(remoteTipScratch[0], remoteTipScratch[1], remoteTipScratch[2], 1.0f, 0.42f, 0.18f, 0.34f, 0.70f)
            )
            state.equippedItem == ItemType.STABLE_LAMP -> handFlares.add(
                HandFlare(remoteTipScratch[0], remoteTipScratch[1], remoteTipScratch[2], 1.0f, 0.90f, 0.65f, 0.38f, 0.62f)
            )
        }
    }

    /**
     * Renders the local player's right forearm + handSocket item after clearing depth
     * so it receives real Point/Spot lighting without clipping into walls.
     */
    private fun renderFirstPersonViewmodel(level: LevelType) {
        if (isTitleMode || player.isHiddenInLocker || player.posture == FurniturePosture.LYING || !localVisualState.hasAnyHeldVisual) {
            playerModel.hasLocalTip = false
            return
        }
        val stride = MeshBuilder.FLOATS_PER_VERTEX * 4
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)

        bindSceneUniforms(level)
        playerModel.drawFirstPersonRightArm(
            eyeX = eyeWorldX,
            eyeY = eyeWorldY,
            eyeZ = eyeWorldZ,
            yawRad = player.yawRad,
            pitchRad = player.pitchRad,
            pose = localPlayerAnimator.pose,
            state = localVisualState,
            uModel = uModel,
            uIsEmissive = uIsEmissive,
            strideBytes = stride,
            textures = textures
        )
        GLES30.glDisableVertexAttribArray(3); GLES30.glDisableVertexAttribArray(2)
        GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // Subtle warm glow flare on held FLARE, STABLE_LAMP nozzle, or RADIO LED indicator
        val equipped = localVisualState.equippedItem
        if (playerModel.hasLocalTip && (equipped == ItemType.FLARE || equipped == ItemType.STABLE_LAMP || equipped == ItemType.WALKIE_RADIO)) {
            val isFlare = equipped == ItemType.FLARE
            val isRadio = equipped == ItemType.WALKIE_RADIO
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
            GLES30.glDepthMask(false)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)

            GLES30.glUseProgram(flareProgram)
            GLES30.glUniformMatrix4fv(uFlareViewProj, 1, false, viewProjMatrix, 0)
            GLES30.glUniform3f(uFlareCamRight, camRight[0], camRight[1], camRight[2])
            GLES30.glUniform3f(uFlareCamUp, camUp[0], camUp[1], camUp[2])
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(MaterialId.FLARE_SOFT))
            GLES30.glUniform1i(uFlareTex, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flareVbo)
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
            GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
            GLES30.glUniform3f(uFlarePos, playerModel.lastLocalTipWorld[0], playerModel.lastLocalTipWorld[1], playerModel.lastLocalTipWorld[2])
            when {
                isRadio -> {
                    val active = radioTransmitting || radioReceiving
                    GLES30.glUniform1f(uFlareSize, if (active) 0.14f else 0.08f)
                    if (radioTransmitting) {
                        GLES30.glUniform4f(uFlareColorAlpha, 0.25f, 1.0f, 0.65f, 0.90f) // bright mint TX
                    } else if (radioReceiving) {
                        GLES30.glUniform4f(uFlareColorAlpha, 1.0f, 0.78f, 0.22f, 0.85f) // amber RX
                    } else {
                        GLES30.glUniform4f(uFlareColorAlpha, 0.22f, 0.85f, 0.55f, 0.35f) // dim standby
                    }
                }
                isFlare -> {
                    GLES30.glUniform1f(uFlareSize, 0.22f)
                    GLES30.glUniform4f(uFlareColorAlpha, 1.0f, 0.42f, 0.18f, 0.62f)
                }
                else -> {
                    GLES30.glUniform1f(uFlareSize, 0.28f)
                    GLES30.glUniform4f(uFlareColorAlpha, 1.0f, 0.90f, 0.65f, 0.52f)
                }
            }
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

            GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }
        restoreOpaqueDepthState()
    }

    /**
     * Additive volumetric halos / VHS lens flares around active lamps, beacons, flares & smoke clouds.
     */
    private fun renderAdditiveFlares() {
        val flares = lightManager.activeFlares
        if (flares.isEmpty() && handFlares.isEmpty() && smokeClouds.isEmpty() && thrownCans.isEmpty()) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(flareProgram)
        GLES30.glUniformMatrix4fv(uFlareViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(uFlareCamRight, camRight[0], camRight[1], camRight[2])
        GLES30.glUniform3f(uFlareCamUp, camUp[0], camUp[1], camUp[2])
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures.getTextureId(MaterialId.FLARE_SOFT))
        GLES30.glUniform1i(uFlareTex, 0)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flareVbo)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)

        for (i in flares.indices) {
            val f = flares[i]
            GLES30.glUniform3f(uFlarePos, f.x, f.y, f.z)
            GLES30.glUniform1f(uFlareSize, f.size)
            GLES30.glUniform4f(uFlareColorAlpha, f.r, f.g, f.b, f.alpha)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        // Subtle hand-held flashlight/flare/lamp glows on remote players
        for (i in handFlares.indices) {
            val hf = handFlares[i]
            GLES30.glUniform3f(uFlarePos, hf.x, hf.y, hf.z)
            GLES30.glUniform1f(uFlareSize, hf.size)
            GLES30.glUniform4f(uFlareColorAlpha, hf.r, hf.g, hf.b, hf.alpha)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        // Decoy can subtle glint
        for (i in thrownCans.indices) {
            val c = thrownCans[i]
            GLES30.glUniform3f(uFlarePos, c.x, c.y + 0.08f, c.z)
            GLES30.glUniform1f(uFlareSize, 0.28f)
            GLES30.glUniform4f(uFlareColorAlpha, 0.95f, 0.85f, 0.45f, 0.55f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
        // Extinguisher white dense smoke clouds (standard alpha blend)
        if (smokeClouds.isNotEmpty()) {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            for (i in smokeClouds.indices) {
                val s = smokeClouds[i]
                val alpha = (s.lifeLeft / s.maxLife).coerceIn(0f, 1f) * 0.72f
                GLES30.glUniform3f(uFlarePos, s.x, s.y, s.z)
                GLES30.glUniform1f(uFlareSize, s.radius * 1.45f)
                GLES30.glUniform4f(uFlareColorAlpha, 0.92f, 0.94f, 0.96f, alpha)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
        }

        GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderVhsPostProcess(dt: Float, wrappedTime: Float) {
        val level0Zone = chunkManager.getChunkZoneAt(player.x, player.z)
        val nearStableLamp = mapManager.isNearSafeLamp(chunkManager.currentLevel, player.x, player.z, 16.0f)
        val isLevel0Now = chunkManager.currentLevel == LevelType.LEVEL_0
        val entityDist = when {
            isTitleMode -> 999f
            isLevel0Now -> if (howler.active) howler.distanceTo(player.x, player.z) else 999f
            isCreativeMode -> 999f
            else -> entity.distanceTo(player.x, player.z)
        }
        val isChasing = !isTitleMode && if (isLevel0Now) {
            howler.active && howler.state == HowlerState.CHASE
        } else {
            !isCreativeMode && (entity.behavior == EntityBehavior.CHASE || entity.behavior == EntityBehavior.BREAK_DOOR)
        }
        val proxRange = if (isLevel0Now && isChasing) HOWLER_CONFIG.CHASE_VHS_RADIUS else 15f
        val prox = if (isTitleMode) 0f else ((proxRange - entityDist) / proxRange).coerceIn(0f, 1f)
        val chaseBoost = if (isChasing && entityDist < HOWLER_CONFIG.CHASE_VHS_RADIUS) 0.38f else if (isChasing) 0.16f else 0f
        val sanityDread = if (isTitleMode || isCreativeMode) 0f else ((100f - player.sanity) / 100f).coerceIn(0f, 1f)
        val hallPulse = if (isTitleMode || isCreativeMode) 0f else hallucinationSystem.vhsPulseStrength
        val dangerLevel = (prox * 0.65f + chaseBoost + player.vhsSpike + hallPulse).coerceIn(0f, 1f)

        val isCalmRefuge = isTitleMode || isCreativeMode ||
            nearStableLamp ||
            player.currentZone == ZoneType.SAFE ||
            level0Zone == Level0Zone.SAFE ||
            level0Zone == Level0Zone.ABANDONED

        val isAnomalyZone = !isTitleMode && !isCreativeMode &&
            (level0Zone == Level0Zone.ANOMALY || level0Zone == Level0Zone.NOCLIP)

        var targetGrain: Float
        var targetScanline: Float
        var targetChroma: Float
        var targetDistortion: Float
        var targetVignette: Float

        when {
            isCalmRefuge && dangerLevel < 0.08f -> {
                targetGrain = 0.02f
                targetScanline = 0.04f
                targetChroma = 0.0004f
                targetDistortion = 0.0f
                targetVignette = 0.14f
            }
            isAnomalyZone -> {
                val anom = (0.35f + sanityDread * 0.30f).coerceIn(0f, 0.85f)
                targetGrain = (0.085f + anom * 0.09f).coerceAtMost(0.18f)
                targetScanline = (0.09f + anom * 0.06f).coerceAtMost(0.16f)
                targetChroma = (0.0022f + anom * 0.0024f).coerceAtMost(0.0046f)
                targetDistortion = (0.28f + anom * 0.40f).coerceAtMost(0.72f)
                targetVignette = 0.32f
            }
            else -> {
                // LIMINAL, PILLARS, DARK without entity close: atmospheric & easy on the eyes
                targetGrain = 0.05f
                targetScanline = 0.07f
                targetChroma = 0.0012f
                targetDistortion = 0.0f
                targetVignette = 0.24f
            }
        }

        // Smooth ramp when entity approaches / chases or VHS spike fires
        if (dangerLevel > 0.01f) {
            targetGrain = (targetGrain + (0.17f - targetGrain) * dangerLevel).coerceAtMost(0.18f)
            targetScanline = (targetScanline + (0.15f - targetScanline) * dangerLevel).coerceAtMost(0.16f)
            targetChroma = (targetChroma + (0.0046f - targetChroma) * dangerLevel).coerceAtMost(0.0046f)
            targetDistortion = max(targetDistortion, dangerLevel * 0.78f).coerceAtMost(0.78f)
            targetVignette = (targetVignette + (0.46f - targetVignette) * dangerLevel).coerceAtMost(0.46f)
        }

        // Asymmetric exponential lerp: brisk when danger rises, silky smooth when entering a refuge
        val rate = if (targetDistortion > vhsSmoothedDistortion + 0.04f) 4.2f else 2.5f
        val alpha = (1f - exp(-dt * rate)).coerceIn(0f, 1f)
        vhsSmoothedGrain += (targetGrain - vhsSmoothedGrain) * alpha
        vhsSmoothedScanline += (targetScanline - vhsSmoothedScanline) * alpha
        vhsSmoothedChroma += (targetChroma - vhsSmoothedChroma) * alpha
        vhsSmoothedDistortion += (targetDistortion - vhsSmoothedDistortion) * alpha
        vhsSmoothedVignette += (targetVignette - vhsSmoothedVignette) * alpha

        if (vhsSmoothedDistortion < 0.004f && targetDistortion == 0f) {
            vhsSmoothedDistortion = 0f
        }

        val finalNoise = if (isGameOver) 0.72f else transitionNoise

        GLES30.glUseProgram(vhsProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTexId)
        GLES30.glUniform1i(uVhsTex, 0)
        GLES30.glUniform1f(uVhsTime, wrappedTime)
        GLES30.glUniform1f(uVhsDistortion, safeUniformFloat(vhsSmoothedDistortion, 0f, 1f, 0f))
        GLES30.glUniform1f(uVhsGrain, safeUniformFloat(vhsSmoothedGrain, 0f, 0.24f, 0.02f))
        GLES30.glUniform1f(uVhsScanline, safeUniformFloat(vhsSmoothedScanline, 0f, 0.25f, 0.04f))
        GLES30.glUniform1f(uVhsChroma, safeUniformFloat(vhsSmoothedChroma, 0f, 0.0046f, 0.0004f))
        GLES30.glUniform1f(uVhsVignette, safeUniformFloat(vhsSmoothedVignette, 0f, 0.60f, 0.14f))
        GLES30.glUniform1f(uVhsDamage, safeUniformFloat(player.damageFlash, 0f, 1f, 0f))
        GLES30.glUniform1f(uVhsTransition, safeUniformFloat(finalNoise, 0f, 1f, 0f))
        if (uVhsTexelSize >= 0) {
            val scale = max(1.0f, minOf(fboWidth / 240.0f, fboHeight / 135.0f))
            GLES30.glUniform2f(uVhsTexelSize, scale / fboWidth.coerceAtLeast(1), scale / fboHeight.coerceAtLeast(1))
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(1); GLES30.glDisableVertexAttribArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun uploadChunkBatches(chunk: Chunk) {
        for (old in chunk.gpuBatches) GLES30.glDeleteBuffers(1, intArrayOf(old.vboId), 0)
        val cpu = chunk.cpuBatches
        val out = ArrayList<GpuMeshBatch>(cpu.size)
        for (batch in cpu) {
            val ids = IntArray(1)
            GLES30.glGenBuffers(1, ids, 0)
            val fb = ByteBuffer.allocateDirect(batch.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            fb.put(batch.vertices); fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, batch.vertices.size * 4, fb, GLES30.GL_STATIC_DRAW)
            out.add(GpuMeshBatch(batch.material, ids[0], batch.vertexCount))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        chunk.gpuBatches = out
        chunk.dirtyMesh = false
    }

    private fun disposeQueuedVbos() {
        val list = chunkManager.pendingGpuDisposal
        if (list.isEmpty()) return
        synchronized(list) {
            if (list.isNotEmpty()) {
                val arr = list.toIntArray()
                GLES30.glDeleteBuffers(arr.size, arr, 0)
                list.clear()
            }
        }
    }

    private fun destroyVhsFbo() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (fboDepthRboId != 0) {
            GLES30.glDeleteRenderbuffers(1, intArrayOf(fboDepthRboId), 0)
            fboDepthRboId = 0
        }
        if (fboColorTexId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(fboColorTexId), 0)
            fboColorTexId = 0
        }
        if (fboId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            fboId = 0
        }
        fboReady = false
    }

    private fun recreateVhsFbo(width: Int, height: Int) {
        destroyVhsFbo()
        fboReady = createVhsFbo(width, height)
    }

    private fun createVhsFbo(targetW: Int, targetH: Int): Boolean {
        if (vhsProgram == 0) {
            android.util.Log.w("BackroomsRenderer", "VHS shader unavailable; rendering directly to screen 0")
            return false
        }
        val maxTex = IntArray(1)
        val maxRbo = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTex, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_RENDERBUFFER_SIZE, maxRbo, 0)
        val limit = minOf(maxTex[0].coerceAtLeast(1), maxRbo[0].coerceAtLeast(1))
        val w = targetW.coerceIn(1, limit)
        val h = targetH.coerceIn(1, limit)
        fboWidth = w
        fboHeight = h

        val fbos = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        fboId = fbos[0]
        if (fboId == 0) {
            destroyVhsFbo()
            return false
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)

        val texs = IntArray(1)
        GLES30.glGenTextures(1, texs, 0)
        fboColorTexId = texs[0]
        if (fboColorTexId == 0) {
            destroyVhsFbo()
            return false
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTexId)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboColorTexId, 0)

        val rbos = IntArray(1)
        GLES30.glGenRenderbuffers(1, rbos, 0)
        fboDepthRboId = rbos[0]
        if (fboDepthRboId == 0) {
            destroyVhsFbo()
            return false
        }
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, fboDepthRboId)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, w, h)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, fboDepthRboId)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            android.util.Log.e("BackroomsRenderer", "VHS FBO incomplete (status=0x${Integer.toHexString(status)}) for ${w}x${h}; falling back to screen 0")
            destroyVhsFbo()
            return false
        }
        return true
    }

    private fun createFullscreenQuad() {
        val quad = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f)
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); quadVbo = ids[0]
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(quad); fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun createFlareQuad() {
        val quad = floatArrayOf(-0.5f, -0.5f, 0f, 1f, 0.5f, -0.5f, 1f, 1f, -0.5f, 0.5f, 0f, 0f, 0.5f, 0.5f, 1f, 0f)
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); flareVbo = ids[0]
        val fb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        fb.put(quad); fb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, flareVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, fb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun createHighlightBuffer() {
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); highlightVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, highlightVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, highlightData.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun createThrowArcBuffer() {
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); throwArcVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, throwArcVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, throwArcData.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun createEntityMesh() {
        howlerModel.uploadToGpu()
        playerModel.uploadToGpu()
    }

    private fun createDoorMeshes() {
        val woodBatch = MeshBuilder.buildDoorLeafMesh(isMetal = false)
        woodDoorVertexCount = woodBatch.vertexCount
        val wIds = IntArray(1); GLES30.glGenBuffers(1, wIds, 0); woodDoorVbo = wIds[0]
        val wfb = ByteBuffer.allocateDirect(woodBatch.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        wfb.put(woodBatch.vertices); wfb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, woodDoorVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, woodBatch.vertices.size * 4, wfb, GLES30.GL_STATIC_DRAW)

        val metalBatch = MeshBuilder.buildDoorLeafMesh(isMetal = true)
        metalDoorVertexCount = metalBatch.vertexCount
        val mIds = IntArray(1); GLES30.glGenBuffers(1, mIds, 0); metalDoorVbo = mIds[0]
        val mfb = ByteBuffer.allocateDirect(metalBatch.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        mfb.put(metalBatch.vertices); mfb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, metalDoorVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, metalBatch.vertices.size * 4, mfb, GLES30.GL_STATIC_DRAW)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun cacheUniforms() {
        uViewProj = GLES30.glGetUniformLocation(sceneProgram, "uViewProj")
        uModel = GLES30.glGetUniformLocation(sceneProgram, "uModel")
        uTex = GLES30.glGetUniformLocation(sceneProgram, "uTex")
        uCamPos = GLES30.glGetUniformLocation(sceneProgram, "uCamPos")
        uFlashDir = GLES30.glGetUniformLocation(sceneProgram, "uFlashDir")
        uFlashOn = GLES30.glGetUniformLocation(sceneProgram, "uFlashOn")
        uFlashBattery = GLES30.glGetUniformLocation(sceneProgram, "uFlashBattery")
        uFogColor = GLES30.glGetUniformLocation(sceneProgram, "uFogColor")
        uFogDensity = GLES30.glGetUniformLocation(sceneProgram, "uFogDensity")
        uAmbientColor = GLES30.glGetUniformLocation(sceneProgram, "uAmbientColor")
        uTime = GLES30.glGetUniformLocation(sceneProgram, "uTime")
        uIsEmissive = GLES30.glGetUniformLocation(sceneProgram, "uIsEmissive")
        uIsGlitch = GLES30.glGetUniformLocation(sceneProgram, "uIsGlitch")
        uLightCount = GLES30.glGetUniformLocation(sceneProgram, "uLightCount")
        uLightPosRadius = GLES30.glGetUniformLocation(sceneProgram, "uLightPosRadius")
        uLightColorIntensity = GLES30.glGetUniformLocation(sceneProgram, "uLightColorIntensity")

        uFlareViewProj = GLES30.glGetUniformLocation(flareProgram, "uViewProj")
        uFlareCamRight = GLES30.glGetUniformLocation(flareProgram, "uCamRight")
        uFlareCamUp = GLES30.glGetUniformLocation(flareProgram, "uCamUp")
        uFlarePos = GLES30.glGetUniformLocation(flareProgram, "uFlarePos")
        uFlareSize = GLES30.glGetUniformLocation(flareProgram, "uFlareSize")
        uFlareTex = GLES30.glGetUniformLocation(flareProgram, "uFlareTex")
        uFlareColorAlpha = GLES30.glGetUniformLocation(flareProgram, "uFlareColorAlpha")

        uLineViewProj = GLES30.glGetUniformLocation(lineProgram, "uViewProj")
        uLineColor = GLES30.glGetUniformLocation(lineProgram, "uColor")

        uVhsTex = GLES30.glGetUniformLocation(vhsProgram, "uSceneTex")
        uVhsTime = GLES30.glGetUniformLocation(vhsProgram, "uTime")
        uVhsDistortion = GLES30.glGetUniformLocation(vhsProgram, "uDistortion")
        uVhsGrain = GLES30.glGetUniformLocation(vhsProgram, "uGrain")
        uVhsScanline = GLES30.glGetUniformLocation(vhsProgram, "uScanline")
        uVhsChroma = GLES30.glGetUniformLocation(vhsProgram, "uChroma")
        uVhsVignette = GLES30.glGetUniformLocation(vhsProgram, "uVignette")
        uVhsDamage = GLES30.glGetUniformLocation(vhsProgram, "uDamageFlash")
        uVhsTransition = GLES30.glGetUniformLocation(vhsProgram, "uTransitionNoise")
        uVhsTexelSize = GLES30.glGetUniformLocation(vhsProgram, "uTexelSize")
    }
}
