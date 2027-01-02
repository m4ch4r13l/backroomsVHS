package com.backrooms.vhs.ui

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.CraftingRecipe
import com.backrooms.vhs.game.EntityAI
import com.backrooms.vhs.game.ExitHint
import com.backrooms.vhs.game.GamePreferencesRepository
import com.backrooms.vhs.game.GraphicsSettings
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemStack
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.LootTable
import com.backrooms.vhs.game.PerfMetricsSnapshot
import com.backrooms.vhs.game.PlayerSaveSnapshot
import com.backrooms.vhs.game.PlayerState
import com.backrooms.vhs.game.ProceduralAudioEngine
import com.backrooms.vhs.game.STORAGE_CRATE_SLOTS
import com.backrooms.vhs.game.SaveRepository
import com.backrooms.vhs.game.SaveSlotData
import com.backrooms.vhs.game.SaveSlotMeta
import com.backrooms.vhs.game.SavedSettings
import com.backrooms.vhs.game.SlotOps
import com.backrooms.vhs.game.VhsLore
import com.backrooms.vhs.map.ExplorationMapManager
import com.backrooms.vhs.map.ExploredCellSnapshot
import com.backrooms.vhs.map.MapAnnotationColor
import com.backrooms.vhs.map.MapMarker
import com.backrooms.vhs.map.MapSticker
import com.backrooms.vhs.map.MapStroke
import com.backrooms.vhs.map.MarkerKind
import com.backrooms.vhs.map.PlacedStructureRecord
import com.backrooms.vhs.map.StickerIconType
import com.backrooms.vhs.map.WorldPoint
import com.backrooms.vhs.network.ConnectionMode
import com.backrooms.vhs.network.DiscoveredRoom
import com.backrooms.vhs.network.MultiplayerGameBridge
import com.backrooms.vhs.network.MultiplayerSessionManager
import com.backrooms.vhs.network.MultiplayerUiSnapshot
import com.backrooms.vhs.network.NetStructureRecord
import com.backrooms.vhs.network.NetworkRole
import com.backrooms.vhs.network.TcpMessage
import com.backrooms.vhs.render.BackroomsRenderer
import com.backrooms.vhs.render.GameRenderCallbacks
import com.backrooms.vhs.render.HudSnapshot
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import android.content.Context
import com.backrooms.vhs.auth.AccountSession
import com.backrooms.vhs.auth.AuthManager
import com.backrooms.vhs.audio.ActiveSpeakerInfo
import com.backrooms.vhs.network.AppUpdateState
import com.backrooms.vhs.network.CloudOnlineCallbacks
import com.backrooms.vhs.network.CloudOnlineSession
import com.backrooms.vhs.network.CloudRespawnBase
import com.backrooms.vhs.network.GitHubUpdateChecker
import com.backrooms.vhs.network.InventoryActionIntent
import com.backrooms.vhs.network.UpdateCheckStatus
import com.backrooms.vhs.network.WorldSyncClient
import com.backrooms.vhs.network.WorldSyncClientFactory
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class GameScreenMode {
    TITLE,
    SAVE_SELECT,
    PLAYING,
    PAUSED,
    CRT,
    INVENTORY,
    CRAFTING,
    MAP,
    STORAGE,
    SETTINGS,
    MULTIPLAYER,
    GAME_OVER
}

enum class SettingsReturnTarget {
    MAIN_MENU,
    PAUSE
}

sealed interface ActiveOverlay {
    data object None : ActiveOverlay
    data object Pause : ActiveOverlay
    data class Settings(val returnTo: SettingsReturnTarget) : ActiveOverlay
    data object Inventory : ActiveOverlay
    data object Crafting : ActiveOverlay
    data object Map : ActiveOverlay
    data object Crt : ActiveOverlay
    data object Storage : ActiveOverlay
}

val PLACEABLE_ITEMS: List<ItemType> = listOf(
    ItemType.WALL_MODULAR,
    ItemType.WALL_DOOR,
    ItemType.BARRICADE_HIGH,
    ItemType.BASE_CRATE,
    ItemType.REFUGE_COT,
    ItemType.STABLE_LAMP,
    ItemType.CRT_DESK,
    ItemType.CRAFTING_TABLE,
    ItemType.TAPE_BEACON
)

data class NpcDialogState(
    val npcId: String,
    val role: String,
    val dialogue: String,
    val stairHint: String,
    val canClaimSupplies: Boolean,
    val cooldownText: String = ""
)

data class GameUiState(
    val mode: GameScreenMode = GameScreenMode.TITLE,
    val previousMode: GameScreenMode = GameScreenMode.TITLE,
    val activeOverlay: ActiveOverlay = ActiveOverlay.None,
    val hud: HudSnapshot = HudSnapshot(),
    val inventory: InventoryState = InventoryState(),
    val settings: SavedSettings = SavedSettings(),
    val seedInput: String = "199807",
    val toastMessage: String? = null,
    val lastRunTimeSec: Int = 0,
    val lastRunLevel: LevelType = LevelType.LEVEL_0,
    val selectedPlaceable: ItemType = ItemType.STABLE_LAMP,
    val visitedCells: List<ExploredCellSnapshot> = emptyList(),
    val mapMarkers: List<MapMarker> = emptyList(),
    val mapStickers: List<MapSticker> = emptyList(),
    val mapStrokes: List<MapStroke> = emptyList(),
    val canUndoMapAnnotation: Boolean = false,
    val nearCraftingTable: Boolean = false,
    val activeStorageId: String? = null,
    val activeCorpseId: String? = null,
    val activeWorldContainerId: String? = null,
    val activeStorageTitle: String = "CAJA DE BASE",
    val activeCorpseExpiresAtMs: Long = 0L,
    val storageSlots: List<InventorySlot> = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS),
    val saveSlots: List<SaveSlotMeta> = emptyList(),
    val lastActiveSlotId: String? = null,
    val activeSlot: SaveSlotMeta? = null,
    val hasUnsavedChanges: Boolean = false,
    val saveStatusText: String? = null,
    val crtExitHint: ExitHint = ExitHint(false, "ESCANEANDO...", "---", 0, 0, 0, 0f),
    val debugRemotePlayer: Boolean = false,
    val multiplayer: MultiplayerUiSnapshot = MultiplayerUiSnapshot(),
    val account: AccountSession = AccountSession(),
    val isCloudOnlineMode: Boolean = false,
    val cloudBackendLabel: String = "Sesión local",
    val npcDialog: NpcDialogState? = null,
    val tradeUi: TradeUiState? = null,
    val debugPanel: DebugPanelState = DebugPanelState(),
    val noteComposerOpen: Boolean = false,
    val noteComposerDraft: String = "",
    val activeReadingNote: com.backrooms.vhs.game.WorldNote? = null,
    val updateState: AppUpdateState = AppUpdateState(),
    val activeSettingsTab: SettingsTab = SettingsTab.AUDIO,
    val perfMonitorEnabled: Boolean = false,
    val perfMetrics: PerfMetricsSnapshot = PerfMetricsSnapshot()
)

enum class SettingsTab(val label: String) {
    AUDIO("AUDIO"),
    VOICE("VOZ"),
    CONTROLS("CONTROLES"),
    GRAPHICS("GRÁFICOS"),
    ACCOUNT("CUENTA / APP")
}

val EXIT_DISTANCE_PRESETS: List<Int> = listOf(4, 30, 50, 80, 100)
const val GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE: Int = 100

class GameViewModel(application: Application) : AndroidViewModel(application), GameRenderCallbacks {

    private val prefsRepo = GamePreferencesRepository(application)
    private val saveRepo = SaveRepository(application)
    val mapManager = ExplorationMapManager(application)
    val chunkManager = ChunkManager(
        seed = 199807L,
        initialLevel = LevelType.LEVEL_0,
        loadRadius = 2,
        mapManager = mapManager
    )
    val playerState = PlayerState()
    val entityAI = EntityAI()
    val howlerAI = com.backrooms.vhs.game.HowlerAI()
    val audioEngine = ProceduralAudioEngine()
    val buildMode = BuildModeManager()
    val chalkMode = com.backrooms.vhs.game.ChalkStickerModeManager()
    val notePlacementMode = com.backrooms.vhs.game.NotePlacementModeManager()

    val renderer = BackroomsRenderer(
        chunkManager = chunkManager,
        mapManager = mapManager,
        player = playerState,
        entity = entityAI,
        howler = howlerAI,
        audioEngine = audioEngine,
        buildMode = buildMode,
        chalkMode = chalkMode,
        notePlacementMode = notePlacementMode,
        callbacks = this
    )

    private val _uiState = MutableStateFlow(GameUiState())
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    val worldSyncClient: WorldSyncClient = WorldSyncClientFactory.create()
    val authManager = AuthManager(application, worldSyncClient)
    private val updateChecker = GitHubUpdateChecker(application)

    @Volatile
    private var cloudInventoryVersion: Int = 1
    private val cloudBoxVersions = ConcurrentHashMap<String, Int>()
    private val cloudStructureCoords = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val cloudLoadedChunks = ConcurrentHashMap.newKeySet<String>()
    private val cloudActionMutex = Mutex()
    @Volatile
    private var cloudLastPosSyncMs: Long = 0L
    @Volatile
    private var cloudLastDeltaRefreshMs: Long = 0L
    @Volatile
    private var cloudLastChunkX: Int = Int.MIN_VALUE
    @Volatile
    private var cloudLastChunkZ: Int = Int.MIN_VALUE
    private val npcCooldowns = ConcurrentHashMap<String, Long>()

    val multiplayer: MultiplayerSessionManager = MultiplayerSessionManager(
        context = application,
        bridge = object : MultiplayerGameBridge {
            override fun getWorldSeed(): Long = chunkManager.currentSeed
            override fun getCurrentLevel(): LevelType = chunkManager.currentLevel
            override fun getRoomStructuresSnapshot(): List<NetStructureRecord> {
                val lvl = chunkManager.currentLevel
                return mapManager.getStructures(lvl).map {
                    NetStructureRecord(it.id, lvl.id, it.type, it.x, it.z, it.alongX, it.rotYDeg)
                }
            }
            override fun getDoorStatesSnapshot(): Map<String, Boolean> =
                mapManager.getDoorStatesSnapshot(chunkManager.currentLevel)
            override fun getLootedContainersSnapshot(): List<String> =
                mapManager.getLootedContainersSnapshot(chunkManager.currentLevel)
            override fun getOpenedContainersSnapshot(): List<String> =
                mapManager.getOpenedContainersSnapshot(chunkManager.currentLevel)

            override fun onWelcomeFromHost(snapshot: TcpMessage.WelcomeSnapshot) {
                viewModelScope.launch {
                    val lvl = LevelType.entries.firstOrNull { it.id == snapshot.levelId } ?: LevelType.LEVEL_0
                    mapManager.resetForNewGame(snapshot.seed)
                    for (s in snapshot.structures) {
                        val sLvl = LevelType.entries.firstOrNull { it.id == s.levelId } ?: lvl
                        mapManager.insertRemoteStructure(
                            PlacedStructureRecord(s.id, sLvl, s.propType, s.x, s.z, s.alongX, s.rotYDeg)
                        )
                    }
                    for ((doorId, isOpen) in snapshot.openDoors) {
                        mapManager.setDoorOpen(lvl, doorId, isOpen)
                    }
                    for (cid in snapshot.openedContainers) {
                        mapManager.markContainerOpened(lvl, cid)
                    }
                    for (cid in snapshot.lootedContainers) {
                        mapManager.markContainerLooted(lvl, cid)
                    }
                    chunkManager.reset(snapshot.seed, lvl)
                    val (sx, sz) = chunkManager.getSafeSpawnPoint()
                    playerState.reset(sx, sz, lvl)
                    renderer.isEntityAuthoritative = false
                    renderer.isCreativeMode = false
                    renderer.isTitleMode = false
                    renderer.isGameOver = false
                    renderer.isPaused = false
                    audioEngine.isPaused = false
                    val inv = InventoryState()
                    _uiState.update {
                        it.copy(
                            mode = GameScreenMode.PLAYING,
                            previousMode = GameScreenMode.PLAYING,
                            activeOverlay = ActiveOverlay.None,
                            inventory = inv,
                            hasUnsavedChanges = false
                        )
                    }
                    syncLocalHeldItem()
                    refreshMapSnapshot(lvl)
                    showToast("Conectado a ${snapshot.roomName}")
                }
            }

            override fun onRemoteDoorToggle(doorId: String, levelId: Int, isOpen: Boolean) {
                val lvl = LevelType.entries.firstOrNull { it.id == levelId } ?: return
                chunkManager.applyRemoteDoorState(lvl, doorId, isOpen)
            }

            override fun onRemoteStructurePlace(record: NetStructureRecord) {
                val lvl = LevelType.entries.firstOrNull { it.id == record.levelId } ?: return
                chunkManager.applyRemoteStructurePlaced(
                    PlacedStructureRecord(record.id, lvl, record.propType, record.x, record.z, record.alongX, record.rotYDeg)
                )
            }

            override fun onRemoteStructureRemove(structureId: String, levelId: Int) {
                val lvl = LevelType.entries.firstOrNull { it.id == levelId } ?: return
                chunkManager.applyRemoteStructureRemoved(lvl, structureId)
            }

            override fun onRemoteContainerLoot(containerId: String, levelId: Int) {
                val lvl = LevelType.entries.firstOrNull { it.id == levelId } ?: return
                chunkManager.applyRemoteContainerLooted(lvl, containerId)
            }

            override fun onRemoteContainerState(containerId: String, levelId: Int, state: Int) {
                val lvl = LevelType.entries.firstOrNull { it.id == levelId } ?: return
                chunkManager.applyRemoteContainerState(lvl, containerId, state)
            }

            override fun onRemotePlayerDamage(amount: Float, x: Float, z: Float) {
                playerState.health = (playerState.health - amount).coerceAtLeast(0f)
                playerState.damageFlash = 0.85f
                audioEngine.triggerDamageSound()
            }

            override fun onHostClosing(reason: String) {
                viewModelScope.launch {
                    renderer.isEntityAuthoritative = true
                    renderer.remotePlayers = emptyList()
                    renderer.isTitleMode = true
                    renderer.isPaused = false
                    audioEngine.isPaused = false
                    _uiState.update {
                        it.copy(
                            mode = GameScreenMode.TITLE,
                            previousMode = GameScreenMode.TITLE,
                            activeOverlay = ActiveOverlay.None,
                            toastMessage = reason
                        )
                    }
                    clearToastAfterDelay()
                }
            }

            override fun onVoiceNoiseAt(x: Float, z: Float, radius: Float) {
                if (renderer.isEntityAuthoritative) {
                    renderer.emitNoiseEvent(x, z, radius)
                }
            }

            override fun onRemoteWorldEvent(eventKind: String, levelId: Int, payloadJson: String) {
                val lvl = LevelType.entries.firstOrNull { it.id == levelId } ?: return
                applyRemoteWorldEventJson(lvl, eventKind, payloadJson)
            }

            override fun onToast(message: String) {
                showToast(message)
            }
        }
    )

    private val cloudOnlineSession: CloudOnlineSession = CloudOnlineSession(
        syncClient = worldSyncClient,
        voiceManager = multiplayer.voiceManager,
        callbacks = object : CloudOnlineCallbacks {
            override fun onRemoteStructurePlaced(record: PlacedStructureRecord, chunkX: Int, chunkZ: Int) {
                cloudStructureCoords[record.id] = chunkX to chunkZ
                chunkManager.applyRemoteStructurePlaced(record)
                if (chunkManager.currentLevel == record.level) {
                    chunkManager.exportChunkNavGrid(chunkX, chunkZ)?.let { cloudOnlineSession.sendNavGrid(it, force = true) }
                }
                refreshMapSnapshot(record.level)
            }

            override fun onRemoteStructureRemoved(level: LevelType, structureId: String) {
                val coords = cloudStructureCoords.remove(structureId)
                chunkManager.applyRemoteStructureRemoved(level, structureId)
                if (chunkManager.currentLevel == level && coords != null) {
                    chunkManager.exportChunkNavGrid(coords.first, coords.second)?.let { cloudOnlineSession.sendNavGrid(it, force = true) }
                }
                refreshMapSnapshot(level)
            }

            override fun onRemoteDoorToggled(level: LevelType, doorId: String, isOpen: Boolean) {
                chunkManager.applyRemoteDoorState(level, doorId, isOpen)
            }

            override fun onRemoteContainerLooted(level: LevelType, propId: String) {
                chunkManager.applyRemoteContainerLooted(level, propId)
            }

            override fun onRemoteContainerState(level: LevelType, propId: String, state: Int) {
                chunkManager.applyRemoteContainerState(level, propId, state)
            }

            override fun onRemoteVoiceFrame(
                senderId: String,
                levelId: Int,
                x: Float,
                z: Float,
                isRadio: Boolean,
                alsoOnRadio: Boolean,
                inAnomaly: Boolean,
                seq: Int,
                timestampMs: Long,
                pcmBytes: ByteArray
            ) {
                multiplayer.voiceManager.enqueueRemoteVoice(
                    senderId = senderId,
                    levelId = levelId,
                    x = x,
                    z = z,
                    isRadio = isRadio,
                    alsoOnRadio = alsoOnRadio,
                    senderInAnomaly = inAnomaly,
                    pcmBytes = pcmBytes,
                    seq = seq,
                    timestampMs = timestampMs
                )
            }

            override fun onVoiceNoiseAt(x: Float, z: Float, radius: Float) {
                if (renderer.isEntityAuthoritative) {
                    renderer.emitNoiseEvent(x, z, radius)
                }
            }

            override fun onRemoteFlareThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float, grounded: Boolean) {
                if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteFlare(x, y, z, vx, vy, vz, lifeLeft, grounded)
                }
            }

            override fun onRemoteCanThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float, bounced: Boolean) {
                if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteCan(x, y, z, vx, vy, vz, lifeLeft, bounced)
                }
            }

            override fun onRemoteExtinguisherUsed(level: LevelType, ox: Float, oy: Float, oz: Float, fx: Float, fz: Float, blindEntity: Boolean) {
                if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteExtinguisher(ox, oy, oz, fx, fz)
                    if (blindEntity && renderer.isEntityAuthoritative) {
                        renderer.triggerRemoteEntityBlind(5.5f)
                    }
                }
            }

            override fun onRemoteSmokeCloud(level: LevelType, x: Float, y: Float, z: Float, radius: Float, maxRadius: Float, lifeLeft: Float, maxLife: Float) {
                if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteSmokeCloud(x, y, z, radius, maxRadius, lifeLeft, maxLife)
                }
            }

            override fun onRemoteChalkPlaced(level: LevelType, mark: com.backrooms.vhs.game.ChalkMark) {
                chunkManager.applyRemoteChalkMark(
                    level = level,
                    id = mark.id,
                    x = mark.x,
                    y = mark.y,
                    z = mark.z,
                    yawRad = mark.yawRad,
                    onWall = mark.onWall,
                    floor = mark.floor,
                    nx = mark.nx,
                    ny = mark.ny,
                    nz = mark.nz,
                    rotDeg = mark.rotDeg,
                    stickerId = mark.stickerId,
                    colorId = mark.colorId,
                    text = mark.text
                )
                refreshMapSnapshot(level)
            }

            override fun onRemoteNotePlaced(level: LevelType, note: com.backrooms.vhs.game.WorldNote) {
                chunkManager.applyRemoteWorldNote(level, note)
                refreshMapSnapshot(level)
            }

            override fun onRemoteNoteRemoved(level: LevelType, noteId: String) {
                chunkManager.removePlayerNote(level, noteId)
                if (_uiState.value.activeReadingNote?.id == noteId) {
                    _uiState.update { it.copy(activeReadingNote = null) }
                }
                refreshMapSnapshot(level)
            }

            override fun onRemoteEntityBlind(level: LevelType, durationSec: Float) {
                if (chunkManager.currentLevel == level && renderer.isEntityAuthoritative) {
                    renderer.triggerRemoteEntityBlind(durationSec)
                }
            }

            override fun onServerDoorBang(level: LevelType, x: Float, z: Float) {
                if (chunkManager.currentLevel == level) {
                    renderer.triggerServerDoorBang(x, z)
                }
            }

            override fun onServerPlayerCaught(level: LevelType, targetUserId: String, x: Float, z: Float) {
                if (chunkManager.currentLevel == level && targetUserId == cloudOnlineSession.localUserId) {
                    renderer.triggerServerPlayerCaught()
                }
            }

            override fun onServerHowlerHit(level: LevelType, targetUserId: String, damage: Float, x: Float, z: Float) {
                if (chunkManager.currentLevel == level && targetUserId == cloudOnlineSession.localUserId) {
                    renderer.triggerServerHowlerHit(damage)
                }
            }

            override fun onServerEntityBlinded(level: LevelType, durationSec: Float) {
                if (chunkManager.currentLevel == level) {
                    showToast("Howler cegado — ¡corre!")
                }
            }

            override fun onServerPowerCycle(
                state: com.backrooms.vhs.world.Level1PowerState,
                cycleId: Int,
                remainingSec: Float
            ) {
                renderer.applyServerPowerCycle(state, cycleId, remainingSec)
            }

            override fun onServerLevel1Entities(
                entities: List<com.backrooms.vhs.game.Level1EntityManager.ServerL1EntitySnap>
            ) {
                renderer.applyServerLevel1Entities(entities)
            }

            override fun onServerLevel1Hit(
                targetUserId: String,
                kind: com.backrooms.vhs.world.Level1EntityKind,
                damage: Float,
                sanityDrain: Float,
                x: Float,
                z: Float
            ) {
                if (chunkManager.currentLevel == LevelType.LEVEL_1 && targetUserId == cloudOnlineSession.localUserId) {
                    renderer.triggerServerLevel1Hit(kind, damage, sanityDrain, x, z)
                }
            }

            override fun onServerTradeResult(
                outpostKey: String,
                offerId: String,
                ok: Boolean,
                message: String,
                remainingStock: Int,
                cycleId: Int,
                stockJson: org.json.JSONObject?
            ) {
                com.backrooms.vhs.game.TradeSystem.applyServerStock(outpostKey, cycleId, stockJson)
                if (ok) {
                    val res = com.backrooms.vhs.game.TradeSystem.applyAuthoritativeServerTradeSuccess(
                        outpostId = outpostKey,
                        offerId = offerId,
                        remainingStock = remainingStock,
                        inventory = _uiState.value.inventory
                    )
                    if (res.ok && res.updatedInventory != null) {
                        val nextInv = res.updatedInventory
                        _uiState.update { st ->
                            st.copy(
                                inventory = nextInv,
                                hasUnsavedChanges = true,
                                tradeUi = st.tradeUi?.takeIf { it.outpostKey == outpostKey }?.copy(
                                    stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(outpostKey),
                                    playerItemCounts = com.backrooms.vhs.game.TradeSystem.playerCountsMap(nextInv),
                                    statusMessage = res.message
                                )
                            )
                        }
                        syncLocalHeldItem()
                        audioEngine.triggerTradeSound()
                        showToast(res.message)
                    } else {
                        showToast(res.message)
                    }
                } else {
                    _uiState.update { st ->
                        st.copy(
                            tradeUi = st.tradeUi?.takeIf { it.outpostKey == outpostKey }?.copy(
                                stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(outpostKey),
                                statusMessage = message.ifBlank { "Trueque rechazado" }
                            )
                        )
                    }
                    showToast(message.ifBlank { "Trueque rechazado" })
                }
            }

            override fun onServerTradeStockSync(
                outpostKey: String,
                cycleId: Int,
                stockJson: org.json.JSONObject?
            ) {
                com.backrooms.vhs.game.TradeSystem.applyServerStock(outpostKey, cycleId, stockJson)
                _uiState.update { st ->
                    st.copy(
                        tradeUi = st.tradeUi?.takeIf { it.outpostKey == outpostKey }?.copy(
                            stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(outpostKey)
                        )
                    )
                }
            }

            override fun onServerBarricadeState(
                structureId: String,
                hp: Float,
                maxHp: Float,
                destroyed: Boolean
            ) {
                chunkManager.applyRemoteBarricadeState(structureId, hp, maxHp, destroyed)
            }

            override fun onNavGridUploadNeeded(level: LevelType) {
                if (chunkManager.currentLevel == level) {
                    uploadCloudNavGridsAround(playerState.x, playerState.z, force = false)
                }
            }

            override fun onEntityAuthorityChanged(isAuthoritative: Boolean) {
                if (_uiState.value.isCloudOnlineMode) {
                    renderer.isEntityAuthoritative = isAuthoritative
                }
            }

            override fun onPeerUiUpdate(
                peerCount: Int,
                peers: List<com.backrooms.vhs.network.NetPeerSummary>,
                activeSpeakers: List<ActiveSpeakerInfo>,
                wsConnected: Boolean
            ) {
                multiplayer.updateCloudVoiceUi(peerCount, activeSpeakers, wsConnected, peers)
            }

            override fun onToast(message: String) {
                showToast(message)
            }
        }
    )

    @Volatile
    private var lastObservedMapVersion = -1
    @Volatile
    private var lastObservedLevel: LevelType = LevelType.LEVEL_0

    init {
        val (sx, sz) = chunkManager.getSafeSpawnPoint()
        playerState.reset(sx, sz, LevelType.LEVEL_0)
        entityAI.resetAround(sx, sz)
        renderer.isTitleMode = true
        chunkManager.requestChunksAround(sx, sz)
        audioEngine.isPaused = false

        renderer.onLocalNoiseSync = { type, nx, nz, nr, priority, ts ->
            if (_uiState.value.isCloudOnlineMode && cloudOnlineSession.isServerAuthoritative && !renderer.isCreativeMode) {
                cloudOnlineSession.sendNoiseEvent(type, nx, nz, nr, priority, ts)
            }
        }
        renderer.onMultiplayerTick = { dt, localState, level, inAnomaly ->
            val lanRemotes = multiplayer.tickFrame(dt, localState, level, inAnomaly, entityAI)
            if (_uiState.value.isCloudOnlineMode && !renderer.isTitleMode && !renderer.isPaused) {
                val cx = kotlin.math.floor(localState.x / Chunk.CHUNK_WORLD_SIZE).toInt()
                val cz = kotlin.math.floor(localState.z / Chunk.CHUNK_WORLD_SIZE).toInt()
                if (cx != cloudLastChunkX || cz != cloudLastChunkZ) {
                    cloudLastChunkX = cx
                    cloudLastChunkZ = cz
                    syncCloudChunksAround(level, cx, cz, forceRefresh = false)
                    reconnectCloudSectorIfNeeded(level, cx, cz)
                    uploadCloudNavGridsAround(localState.x, localState.z, force = false)
                }
                val nowMs = System.currentTimeMillis()
                if (nowMs - cloudLastPosSyncMs >= 5000L) {
                    cloudLastPosSyncMs = nowMs
                    saveCloudPlayerState(showToastOnDone = false)
                }
                if (nowMs - cloudLastDeltaRefreshMs >= 10_000L) {
                    cloudLastDeltaRefreshMs = nowMs
                    syncCloudChunksAround(level, cx, cz, forceRefresh = true)
                    reconnectCloudSectorIfNeeded(level, cx, cz)
                }
                val mpSnap = multiplayer.uiState.value
                cloudOnlineSession.tickFrame(
                    dt = dt,
                    localState = localState,
                    localLevel = level,
                    inAnomaly = inAnomaly,
                    isSpeaking = mpSnap.localSpeaking,
                    isRadioTx = mpSnap.radioPttHeld && mpSnap.localSpeaking,
                    entityAI = entityAI,
                    howlerAI = howlerAI,
                    floor = chunkManager.currentFloor,
                    isHidden = playerState.isHidden,
                    inDark = chunkManager.isInDarkZone(localState.x, localState.z),
                    isCreative = renderer.isCreativeMode
                )
            } else {
                lanRemotes
            }
        }
        viewModelScope.launch {
            multiplayer.uiState.collect { mp ->
                renderer.radioTransmitting = mp.radioPttHeld && mp.localSpeaking
                renderer.radioReceiving = mp.activeSpeakers.any { it.isRadio }
                audioEngine.voiceDucking = mp.radioPttHeld || mp.activeSpeakers.any { it.isRadio }
                _uiState.update { it.copy(multiplayer = mp) }
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(cloudBackendLabel = worldSyncClient.backendLabel) }
            authManager.session.collect { acct ->
                _uiState.update { it.copy(account = acct) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            authManager.ensureGuestSession()
        }

        // Load multi-slot save index off the main thread
        viewModelScope.launch(Dispatchers.IO) {
            val slots = saveRepo.listSlots()
            val lastId = saveRepo.getLastActiveSlotId() ?: slots.firstOrNull()?.id
            _uiState.update { it.copy(saveSlots = slots, lastActiveSlotId = lastId) }
        }

        val initialRepo = updateChecker.getConfiguredRepo()
        val repoFixed = updateChecker.isRepoFixedByBuildConfig()
        _uiState.update {
            it.copy(
                updateState = it.updateState.copy(
                    repo = initialRepo,
                    isRepoFixed = repoFixed,
                    status = if (initialRepo.isNotEmpty()) UpdateCheckStatus.IDLE else UpdateCheckStatus.UNCONFIGURED
                )
            )
        }
        if (initialRepo.isNotEmpty()) {
            checkForAppUpdate(repoOverride = initialRepo, silent = true)
        }

        viewModelScope.launch {
            prefsRepo.settingsFlow.collect { saved ->
                audioEngine.enabled = saved.audioEnabled
                audioEngine.masterVolume = saved.audioVolume
                multiplayer.applyMicSettings(saved)
                renderer.applyGraphicsSettings(saved.graphics, notifyScaleChange = false)
                _uiState.update { state ->
                    val seedText = if (state.mode == GameScreenMode.TITLE) saved.seed.toString() else state.seedInput
                    state.copy(settings = saved, seedInput = seedText)
                }
            }
        }
    }

    // --- Multi-slot save & menu actions ---

    fun openSaveSelect() {
        refreshSaveSlots()
        _uiState.update {
            it.copy(
                mode = GameScreenMode.SAVE_SELECT,
                previousMode = GameScreenMode.TITLE,
                activeOverlay = ActiveOverlay.None
            )
        }
    }

    fun continueLastGame() {
        val slots = saveRepo.listSlots()
        val lastId = saveRepo.getLastActiveSlotId()?.takeIf { id -> slots.any { it.id == id } }
            ?: _uiState.value.lastActiveSlotId?.takeIf { id -> slots.any { it.id == id } }
            ?: slots.firstOrNull()?.id
        if (lastId != null) {
            loadSlotAndPlay(lastId)
        } else {
            createAndStartSlot("", _uiState.value.seedInput.toLongOrNull() ?: 199807L, _uiState.value.settings.creativeMode)
        }
    }

    fun createAndStartSlot(
        label: String,
        seed: Long,
        creative: Boolean,
        exitChunkDistance: Int = 100
    ) {
        buildMode.exit()
        val clampedDist = exitChunkDistance.coerceIn(1, 200)
        val meta = saveRepo.createSlot(label, seed, creative, clampedDist)
        mapManager.resetForNewGame(seed)
        chunkManager.setMinExitDist(clampedDist, 0f, 0f)
        renderer.isCreativeMode = creative
        renderer.requestResetSeed = seed
        renderer.isTitleMode = false
        renderer.isPaused = false
        renderer.isGameOver = false
        audioEngine.isPaused = false
        lastObservedMapVersion = -1
        lastObservedLevel = LevelType.LEVEL_0

        val startInv = if (creative) InventoryState.creative() else InventoryState()
        _uiState.update {
            it.copy(
                mode = GameScreenMode.PLAYING,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.None,
                inventory = startInv,
                seedInput = seed.toString(),
                activeSlot = meta,
                lastActiveSlotId = meta.id,
                saveSlots = saveRepo.listSlots(),
                hasUnsavedChanges = true,
                saveStatusText = null,
                activeStorageId = null,
                activeCorpseId = null,
                activeWorldContainerId = null,
                activeStorageTitle = "CAJA DE BASE",
                storageSlots = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS),
                isCloudOnlineMode = false,
                settings = it.settings.copy(creativeMode = creative, seed = seed, minExitDist = clampedDist),
                toastMessage = if (creative) "CREATIVO — Pruebas libres" else "NIVEL 0 — Explora y busca cintas VHS"
            )
        }
        disconnectCloudOnlineSession()
        syncLocalHeldItem()
        viewModelScope.launch {
            prefsRepo.updateSeed(seed)
            prefsRepo.updateCreativeMode(creative)
            prefsRepo.updateMinExitDist(clampedDist)
        }
        clearToastAfterDelay()
    }

    fun loadSlotAndPlay(slotId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = saveRepo.loadSlot(slotId) ?: return@launch
            val meta = saveRepo.markSlotAccessed(loaded.meta.id) ?: loaded.meta
            val level = LevelType.entries.firstOrNull { it.id == meta.levelId } ?: LevelType.LEVEL_0
            val slotExitDist = meta.exitChunkDistance.coerceIn(1, 200)

            if (loaded.worldStateJson != null) {
                mapManager.importFromJson(meta.seed, loaded.worldStateJson)
            } else {
                mapManager.resetForNewGame(meta.seed)
            }

            chunkManager.setMinExitDist(slotExitDist, 0f, 0f)
            chunkManager.reset(meta.seed, level)
            val snap = loaded.player
            if (snap != null) {
                playerState.applySnapshot(snap, level)
                playerState.elapsedTimeSec = meta.playTimeSec.toFloat()
            } else {
                val (sx, sz) = chunkManager.getSafeSpawnPoint()
                playerState.reset(sx, sz, level)
            }
            entityAI.resetAround(playerState.x, playerState.z)
            audioEngine.baseHumFreq = level.baseHumFreq
            lastObservedMapVersion = -1
            lastObservedLevel = level

            renderer.isCreativeMode = meta.creativeMode
            renderer.isTitleMode = false
            renderer.isPaused = false
            renderer.isGameOver = false
            audioEngine.isPaused = false

            buildMode.exit()
            val inv = (snap?.inventory ?: if (meta.creativeMode) InventoryState.creative() else InventoryState()).normalizeSlots()
            _uiState.update {
                it.copy(
                    mode = GameScreenMode.PLAYING,
                    previousMode = GameScreenMode.PLAYING,
                    activeOverlay = ActiveOverlay.None,
                    inventory = inv,
                    activeSlot = meta,
                    lastActiveSlotId = meta.id,
                    seedInput = meta.seed.toString(),
                    saveSlots = saveRepo.listSlots(),
                    hasUnsavedChanges = false,
                    saveStatusText = null,
                    activeStorageId = null,
                    activeCorpseId = null,
                    activeWorldContainerId = null,
                    activeStorageTitle = "CAJA DE BASE",
                    storageSlots = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS),
                    visitedCells = mapManager.getVisitedSnapshot(level),
                    mapMarkers = mapManager.getMarkers(level),
                    settings = it.settings.copy(creativeMode = meta.creativeMode, seed = meta.seed),
                    isCloudOnlineMode = false,
                    toastMessage = "Cargada: ${meta.label}"
                )
            }
            disconnectCloudOnlineSession()
            syncLocalHeldItem()
            clearToastAfterDelay()
        }
    }

    fun deleteSlot(slotId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.deleteSlot(slotId)
            val updated = saveRepo.listSlots()
            val nextLastId = saveRepo.getLastActiveSlotId() ?: updated.firstOrNull()?.id
            _uiState.update { state ->
                state.copy(
                    saveSlots = updated,
                    lastActiveSlotId = nextLastId,
                    activeSlot = if (state.activeSlot?.id == slotId) null else state.activeSlot
                )
            }
        }
    }

    fun saveCurrentGame(onComplete: (() -> Unit)? = null) {
        val state = _uiState.value
        if (state.isCloudOnlineMode) {
            saveCloudPlayerState(showToastOnDone = true, onComplete = onComplete)
            return
        }
        val active = state.activeSlot ?: saveRepo.createSlot("Partida", chunkManager.currentSeed, renderer.isCreativeMode)
        val level = chunkManager.currentLevel
        val updatedMeta = active.copy(
            seed = chunkManager.currentSeed,
            levelId = level.id,
            updatedAtMs = System.currentTimeMillis(),
            playTimeSec = playerState.elapsedTimeSec.toInt(),
            exploredCount = mapManager.getTotalExploredCount(),
            creativeMode = renderer.isCreativeMode
        )
        val (saveX, saveZ) = if (playerState.isHiddenInLocker || playerState.posture != com.backrooms.vhs.game.FurniturePosture.NONE) {
            chunkManager.findSafePositionNear(playerState.x, playerState.z, playerState.radius, playerState.height)
        } else {
            playerState.x to playerState.z
        }
        val playerSnap = PlayerSaveSnapshot(
            x = saveX,
            z = saveZ,
            yawRad = playerState.yawRad,
            pitchRad = playerState.pitchRad,
            health = playerState.health,
            sanity = playerState.sanity,
            battery = playerState.battery,
            stamina = playerState.stamina,
            flashlightOn = playerState.flashlightOn,
            isCrouching = playerState.isCrouching,
            inventory = state.inventory,
            selectedHotbarIndex = state.inventory.selectedHotbarIndex,
            respawnX = playerState.respawnX,
            respawnZ = playerState.respawnZ
        )
        viewModelScope.launch(Dispatchers.IO) {
            saveRepo.saveSlot(SaveSlotData(updatedMeta, playerSnap, mapManager.exportToJson()))
            val slots = saveRepo.listSlots()
            _uiState.update {
                it.copy(
                    activeSlot = updatedMeta,
                    lastActiveSlotId = updatedMeta.id,
                    saveSlots = slots,
                    hasUnsavedChanges = false,
                    saveStatusText = "PARTIDA GUARDADA"
                )
            }
            onComplete?.invoke()
            delay(2200L)
            _uiState.update { if (it.saveStatusText == "PARTIDA GUARDADA") it.copy(saveStatusText = null) else it }
        }
    }

    fun saveAndExitToMenu() {
        saveCurrentGame {
            exitToMenuWithoutSave()
        }
    }

    fun exitToMenuWithoutSave() {
        if (_uiState.value.isCloudOnlineMode) {
            saveCloudPlayerState(showToastOnDone = false)
            disconnectCloudOnlineSession()
        }
        buildMode.exit()
        pauseSimulation()
        renderer.isTitleMode = true
        renderer.isPaused = false
        renderer.isGameOver = false
        audioEngine.isPaused = false
        refreshSaveSlots()
        _uiState.update {
            it.copy(
                mode = GameScreenMode.TITLE,
                previousMode = GameScreenMode.TITLE,
                activeOverlay = ActiveOverlay.None,
                debugPanel = it.debugPanel.copy(isOpen = false),
                isCloudOnlineMode = false,
                hasUnsavedChanges = false,
                saveStatusText = null
            )
        }
    }

    private fun refreshSaveSlots() {
        viewModelScope.launch(Dispatchers.IO) {
            val slots = saveRepo.listSlots()
            val lastId = saveRepo.getLastActiveSlotId() ?: slots.firstOrNull()?.id
            _uiState.update { it.copy(saveSlots = slots, lastActiveSlotId = lastId) }
        }
    }

    // Legacy quick retry helpers for Game Over
    fun startNewGame(customSeed: Long? = null) {
        val seed = customSeed ?: _uiState.value.seedInput.toLongOrNull() ?: _uiState.value.settings.seed
        createAndStartSlot("Partida #$seed", seed, _uiState.value.settings.creativeMode)
    }

    fun startRandomSeedGame() {
        val seed = Random.nextLong(100_000L, 999_999L)
        startNewGame(seed)
    }

    fun onSeedInputChanged(value: String) {
        val clean = value.filter { it.isDigit() || it == '-' }.take(12)
        _uiState.update { it.copy(seedInput = clean) }
    }

    fun randomizeSeedText() {
        val seed = Random.nextLong(100_000L, 999_999L)
        _uiState.update { it.copy(seedInput = seed.toString()) }
    }

    // --- Overlays & Navigation ---

    fun openPause() {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        _uiState.update {
            it.copy(
                mode = GameScreenMode.PAUSED,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Pause,
                saveStatusText = null
            )
        }
    }

    fun openInventory() {
        val cur = _uiState.value.mode
        if (cur != GameScreenMode.PLAYING && cur != GameScreenMode.CRAFTING) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        _uiState.update {
            it.copy(
                mode = GameScreenMode.INVENTORY,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Inventory
            )
        }
    }

    fun openCrafting() {
        val cur = _uiState.value.mode
        if (cur != GameScreenMode.PLAYING && cur != GameScreenMode.INVENTORY) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        val nearBench = chunkManager.isNearCraftingTable(playerState.x, playerState.z, 3.8f)
        _uiState.update {
            it.copy(
                mode = GameScreenMode.CRAFTING,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Crafting,
                nearCraftingTable = nearBench
            )
        }
    }

    fun openMap() {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        buildMode.exit()
        pauseSimulation()
        val level = chunkManager.currentLevel
        _uiState.update {
            it.copy(
                mode = GameScreenMode.MAP,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Map,
                visitedCells = mapManager.getVisitedSnapshot(level),
                mapMarkers = mapManager.getMarkers(level),
                mapStickers = mapManager.getStickers(level),
                mapStrokes = mapManager.getStrokes(level),
                canUndoMapAnnotation = mapManager.canUndoAnnotation(level)
            )
        }
    }

    fun openCrtTerminal() {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        val level = chunkManager.currentLevel
        _uiState.update {
            it.copy(
                mode = GameScreenMode.CRT,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Crt,
                visitedCells = mapManager.getVisitedSnapshot(level),
                mapMarkers = mapManager.getMarkers(level),
                mapStickers = mapManager.getStickers(level),
                mapStrokes = mapManager.getStrokes(level),
                canUndoMapAnnotation = mapManager.canUndoAnnotation(level)
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val hint = VhsLore.findNearestExit(chunkManager.currentSeed, chunkManager.minExitDist, playerState.x, playerState.z)
            _uiState.update { it.copy(crtExitHint = hint) }
        }
    }

    fun playVhsTape(tapeId: Int) {
        _uiState.update { state ->
            state.copy(
                inventory = state.inventory.markVhsPlayed(tapeId),
                hasUnsavedChanges = true
            )
        }
        audioEngine.triggerCraftSound()
        if (chunkManager.currentLevel == LevelType.LEVEL_1) {
            val discoveredStairs = chunkManager.revealCrtMapArea(playerState.x, playerState.z, 3)
            refreshMapSnapshot(LevelType.LEVEL_1)
            val stairMsg = if (discoveredStairs.isNotEmpty()) {
                "${discoveredStairs.size} escalera(s) reveladas"
            } else {
                "3–4 chunks revelados"
            }
            showToast("Cinta CRT analizada · $stairMsg")
        }
    }

    fun openSettings(initialTab: SettingsTab = SettingsTab.AUDIO) {
        val state = _uiState.value
        if (state.activeOverlay is ActiveOverlay.Settings || state.mode == GameScreenMode.SETTINGS) {
            _uiState.update { it.copy(activeSettingsTab = initialTab) }
            return
        }
        val returnTo = when (state.mode) {
            GameScreenMode.PAUSED,
            GameScreenMode.PLAYING,
            GameScreenMode.INVENTORY,
            GameScreenMode.CRAFTING,
            GameScreenMode.MAP,
            GameScreenMode.CRT,
            GameScreenMode.STORAGE -> SettingsReturnTarget.PAUSE
            else -> SettingsReturnTarget.MAIN_MENU
        }
        buildMode.exit()
        if (returnTo == SettingsReturnTarget.PAUSE) {
            pauseSimulation()
            audioEngine.isPaused = true
        } else {
            renderer.isTitleMode = true
            renderer.isPaused = false
            audioEngine.isPaused = false
        }
        _uiState.update {
            it.copy(
                mode = GameScreenMode.SETTINGS,
                previousMode = if (returnTo == SettingsReturnTarget.PAUSE) GameScreenMode.PAUSED else GameScreenMode.TITLE,
                activeOverlay = ActiveOverlay.Settings(returnTo),
                activeSettingsTab = initialTab
            )
        }
    }

    fun selectSettingsTab(tab: SettingsTab) {
        _uiState.update { it.copy(activeSettingsTab = tab) }
    }

    fun closeSettings() {
        val returnTo = (_uiState.value.activeOverlay as? ActiveOverlay.Settings)?.returnTo
            ?: if (renderer.isTitleMode) SettingsReturnTarget.MAIN_MENU else SettingsReturnTarget.PAUSE
        if (returnTo == SettingsReturnTarget.PAUSE) {
            pauseSimulation()
            audioEngine.isPaused = true
            _uiState.update {
                it.copy(
                    mode = GameScreenMode.PAUSED,
                    previousMode = GameScreenMode.PLAYING,
                    activeOverlay = ActiveOverlay.Pause
                )
            }
        } else {
            renderer.isTitleMode = true
            renderer.isPaused = false
            audioEngine.isPaused = false
            _uiState.update {
                it.copy(
                    mode = GameScreenMode.TITLE,
                    previousMode = GameScreenMode.TITLE,
                    activeOverlay = ActiveOverlay.None
                )
            }
        }
    }

    fun resumeGameplay() {
        renderer.isTitleMode = false
        renderer.isPaused = false
        audioEngine.isPaused = false
        _uiState.update {
            it.copy(
                mode = GameScreenMode.PLAYING,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.None,
                saveStatusText = null,
                activeStorageId = null,
                activeCorpseId = null,
                activeWorldContainerId = null,
                activeCorpseExpiresAtMs = 0L
            )
        }
    }

    fun closeOverlay() {
        val state = _uiState.value
        when (state.activeOverlay) {
            is ActiveOverlay.Settings -> closeSettings()
            ActiveOverlay.Pause,
            ActiveOverlay.Inventory,
            ActiveOverlay.Crafting,
            ActiveOverlay.Map,
            ActiveOverlay.Crt,
            ActiveOverlay.Storage -> resumeGameplay()
            ActiveOverlay.None -> {
                when (state.mode) {
                    GameScreenMode.SETTINGS -> closeSettings()
                    GameScreenMode.PAUSED,
                    GameScreenMode.INVENTORY,
                    GameScreenMode.CRAFTING,
                    GameScreenMode.MAP,
                    GameScreenMode.CRT,
                    GameScreenMode.STORAGE -> resumeGameplay()
                    GameScreenMode.SAVE_SELECT -> exitToMenuWithoutSave()
                    GameScreenMode.MULTIPLAYER -> closeMultiplayer()
                    else -> Unit
                }
            }
        }
    }

    // --- Map & Markers ---

    fun addMarkerAtPlayer(kind: MarkerKind) {
        val level = chunkManager.currentLevel
        val gx = Chunk.worldToCellCoord(playerState.x)
        val gz = Chunk.worldToCellCoord(playerState.z)
        mapManager.addManualMarker(level, gx, gz, kind, kind.label)
        refreshMapSnapshot(level)
        saveOnlineMapNow()
        _uiState.update { it.copy(hasUnsavedChanges = true) }
        audioEngine.triggerCraftSound()
        showToast("Marca añadida: ${kind.label}")
    }

    fun deleteMarker(id: String) {
        val level = chunkManager.currentLevel
        mapManager.removeMarker(level, id)
        refreshMapSnapshot(level)
        saveOnlineMapNow()
        _uiState.update { it.copy(hasUnsavedChanges = true) }
    }

    fun addMapSticker(
        worldX: Float,
        worldZ: Float,
        iconType: StickerIconType,
        color: MapAnnotationColor,
        label: String?
    ) {
        val level = chunkManager.currentLevel
        mapManager.addSticker(level, worldX, worldZ, iconType, color, label)
        refreshMapSnapshot(level)
        saveOnlineMapNow()
        _uiState.update { it.copy(hasUnsavedChanges = true) }
        audioEngine.triggerCraftSound()
    }

    fun removeMapSticker(id: String) {
        val level = chunkManager.currentLevel
        if (mapManager.removeSticker(level, id)) {
            refreshMapSnapshot(level)
            saveOnlineMapNow()
            _uiState.update { it.copy(hasUnsavedChanges = true) }
        }
    }

    fun addMapStroke(
        color: MapAnnotationColor,
        strokeWidth: Float,
        points: List<WorldPoint>
    ) {
        val level = chunkManager.currentLevel
        if (mapManager.addStroke(level, color, strokeWidth, points) != null) {
            refreshMapSnapshot(level)
            saveOnlineMapNow()
            _uiState.update { it.copy(hasUnsavedChanges = true) }
        }
    }

    fun removeMapStroke(id: String) {
        val level = chunkManager.currentLevel
        if (mapManager.removeStroke(level, id)) {
            refreshMapSnapshot(level)
            saveOnlineMapNow()
            _uiState.update { it.copy(hasUnsavedChanges = true) }
        }
    }

    fun undoLastMapAnnotation() {
        val level = chunkManager.currentLevel
        if (mapManager.undoLastAnnotation(level)) {
            refreshMapSnapshot(level)
            saveOnlineMapNow()
            _uiState.update { it.copy(hasUnsavedChanges = true) }
        }
    }

    private fun saveOnlineMapNow() {
        if (!_uiState.value.isCloudOnlineMode) return
        val uid = _uiState.value.account.userId
        if (uid.isNotBlank()) {
            mapManager.saveOnlineExploredMap(uid)
        }
    }

    // --- Hotbar, Build Mode & Tactical Controls ---

    fun onHotbarSlotTap(index: Int) {
        val state = _uiState.value
        val inv = state.inventory
        val safeIdx = index.coerceIn(0, 4)
        val stack = inv.slotAt(safeIdx)?.item
        renderer.isHoldingExtinguisher = false
        _uiState.update { it.copy(inventory = it.inventory.copy(selectedHotbarIndex = safeIdx)) }
        syncLocalHeldItem()

        if (stack == null) {
            if (buildMode.active) buildMode.exit()
            if (chalkMode.active) chalkMode.exit()
            if (notePlacementMode.active) notePlacementMode.exit()
            return
        }

        if (stack.type.isPlaceable) {
            if (chalkMode.active) chalkMode.exit()
            if (notePlacementMode.active) notePlacementMode.exit()
            if (buildMode.active && buildMode.selectedSlotIndex == safeIdx && buildMode.selectedItem == stack.type) {
                buildMode.exit()
            } else {
                buildMode.enter(stack.type, safeIdx)
                _uiState.update { it.copy(selectedPlaceable = stack.type) }
            }
            return
        }

        if (buildMode.active) buildMode.exit()
        if (stack.type != ItemType.CHALK_TAPE && chalkMode.active) chalkMode.exit()
        if (stack.type != ItemType.NOTE_ITEM && notePlacementMode.active) notePlacementMode.exit()
        // Strict equip-only rule on slots 1–5: never auto-throw, consume, or draw on selection.
    }

    /**
     * Dedicated contextual action for the currently equipped hotbar item (LANZAR / USAR / STICKERS / ESCRIBIR).
     * Distinct from world interaction (E), dismantle (Q), and flashlight (F).
     */
    fun triggerEquippedItemAction() {
        val state = _uiState.value
        if (state.mode != GameScreenMode.PLAYING) return
        val activeIdx = state.inventory.selectedHotbarIndex.coerceIn(0, 4)
        val stack = state.inventory.slotAt(activeIdx)?.item ?: return
        when (stack.type) {
            ItemType.FLARE, ItemType.EMPTY_CAN -> {
                renderer.requestUseHotbar = stack.type
            }
            ItemType.ALMOND_WATER, ItemType.BATTERY_CELL, ItemType.BANDAGE -> {
                useInventorySlot(activeIdx)
            }
            ItemType.CHALK_TAPE -> {
                if (buildMode.active) buildMode.exit()
                if (notePlacementMode.active) notePlacementMode.exit()
                chalkMode.toggle()
            }
            ItemType.NOTE_ITEM -> {
                if (buildMode.active) buildMode.exit()
                if (chalkMode.active) chalkMode.exit()
                if (notePlacementMode.active) {
                    confirmNotePlacement()
                } else {
                    openNoteComposer()
                }
            }
            ItemType.FLASHLIGHT -> {
                if (stack.effectiveBatteryPct <= 0.1f && !renderer.isCreativeMode) {
                    rechargeFlashlightFromHand()
                } else {
                    toggleFlashlight()
                }
            }
            else -> Unit
        }
    }

    fun setExtinguisherSpraying(active: Boolean) {
        val isExt = renderer.localEquippedItem == ItemType.EXTINGUISHER
        renderer.isHoldingExtinguisher = active && isExt && _uiState.value.mode == GameScreenMode.PLAYING
    }

    // --- Chalk / Tape 3D Sticker Mode Controls ---
    fun selectChalkSticker(kind: com.backrooms.vhs.game.ChalkStickerKind) { chalkMode.selectSticker(kind) }
    fun selectChalkColor(color: com.backrooms.vhs.game.ChalkColorKind) { chalkMode.selectColor(color) }
    fun setChalkCustomText(text: String) { chalkMode.setCustomText(text) }
    fun rotateChalkSticker(deltaDeg: Float = 45f) { chalkMode.rotateBy(deltaDeg) }
    fun confirmChalkPlacement() { renderer.requestConfirmChalk = true }
    fun cancelChalkMode() { chalkMode.exit() }

    // --- 3D Writable / Readable Notes Controls ---
    fun openNoteComposer(prefill: String = "") {
        val draft = prefill.ifBlank { notePlacementMode.draftText }
        _uiState.update {
            it.copy(
                noteComposerOpen = true,
                noteComposerDraft = draft,
                activeReadingNote = null
            )
        }
    }

    fun closeNoteComposer() {
        _uiState.update { it.copy(noteComposerOpen = false) }
    }

    fun confirmNoteComposerText(rawText: String) {
        val clean = com.backrooms.vhs.game.NoteSanitizer.sanitize(rawText)
        if (clean.isBlank()) {
            showToast("Escribe un mensaje antes de colocar")
            return
        }
        if (buildMode.active) buildMode.exit()
        if (chalkMode.active) chalkMode.exit()
        notePlacementMode.beginPlacement(clean)
        _uiState.update { it.copy(noteComposerOpen = false, noteComposerDraft = clean) }
    }

    fun editNotePlacementText() {
        val currentDraft = notePlacementMode.draftText
        notePlacementMode.exit()
        openNoteComposer(currentDraft)
    }

    fun rotateNotePlacement(deltaDeg: Float = 45f) { notePlacementMode.rotateBy(deltaDeg) }
    fun confirmNotePlacement() { renderer.requestConfirmNotePlacement = true }
    fun cancelNotePlacement() { notePlacementMode.exit() }

    fun closeNoteReader() {
        _uiState.update { it.copy(activeReadingNote = null) }
    }

    fun removePlayerNote(note: com.backrooms.vhs.game.WorldNote) {
        if (note.isLore) return
        val lvl = LevelType.entries.firstOrNull { it.id == note.levelId } ?: chunkManager.currentLevel
        chunkManager.removePlayerNote(lvl, note.id)
        _uiState.update { it.copy(activeReadingNote = null, hasUnsavedChanges = true) }
        audioEngine.triggerDismantleSound()
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastNoteRemoved(lvl, note.id)
        }
        val payload = org.json.JSONObject().put("id", note.id)
        multiplayer.notifyWorldEvent("note_removed", lvl, payload.toString())
        refreshMapSnapshot(lvl)
        saveOnlineMapNow()
        showToast("Nota retirada")
    }

    fun rotateBuildLeft() { buildMode.rotateLeft() }
    fun rotateBuildRight() { buildMode.rotateRight() }
    fun toggleBuildSnap() {
        buildMode.toggleSnap()
        showToast(if (buildMode.snapEnabled) "SNAP: ACTIVADO" else "SNAP: LIBRE")
    }
    fun confirmBuildPlacement() { renderer.requestConfirmBuild = true }
    fun dismantleTargetedStructure() { renderer.requestDismantleBuilt = true }
    fun cancelBuildMode() { buildMode.exit() }

    fun interactWithTarget() {
        renderer.requestInteractProp = true
    }

    fun toggleFlashlight() { renderer.requestToggleFlashlight = true }

    fun rechargeFlashlightFromHand() {
        val state = _uiState.value
        val inv = state.inventory
        val isCreative = renderer.isCreativeMode
        val activeIdx = inv.selectedHotbarIndex
        val activeItem = inv.slotAt(activeIdx)?.item
        if (activeItem?.type != ItemType.FLASHLIGHT) {
            showToast("Equipa la Lámpara de mano en tu mano")
            return
        }
        if (isCreative) {
            val nextInv = inv.updateSlotBattery(activeIdx, 100f)
            _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
            renderer.pendingSetFlashlightBattery = 100f
            audioEngine.triggerCraftSound()
            showToast("Batería al 100%")
            return
        }
        val res = inv.rechargeFlashlight(targetFlashlightSlot = activeIdx)
        if (res == null) {
            showToast("Necesitas una Pila / Celda")
            return
        }
        val (nextInv, newBat) = res
        _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
        renderer.pendingSetFlashlightBattery = newBat
        audioEngine.triggerCraftSound()
        showToast("Batería cambiada (${newBat.toInt()}%)")
    }

    fun requestJump() { renderer.requestJump = true }
    fun toggleCrouch() { renderer.requestToggleCrouch = true }
    fun setSprinting(active: Boolean) { renderer.isHoldingSprint = active }
    fun setJoystickInput(x: Float, y: Float) {
        renderer.moveInputX = x
        renderer.moveInputY = y
    }
    fun addLookDelta(dxPx: Float, dyPx: Float) {
        val sens = _uiState.value.settings.lookSensitivity * 0.0042f
        renderer.pendingYawDelta += dxPx * sens
        renderer.pendingPitchDelta -= dyPx * sens
    }
    fun setDismantling(active: Boolean) { renderer.isHoldingDismantle = active }

    // --- Crafting, Slot Inventory & Storage ---

    fun craft(recipe: CraftingRecipe) {
        val state = _uiState.value
        val inv = state.inventory
        val isCreative = renderer.isCreativeMode

        if (!isCreative && recipe.requiresBench && !state.nearCraftingTable) {
            showToast("Requiere una Mesa de Crafteo cerca")
            return
        }

        if (recipe.isFlashlightRecharge) {
            val flashSlot = inv.findFlashlightSlotToCharge()
            if (flashSlot < 0) {
                showToast("No tienes una Lámpara de mano por recargar")
                return
            }
            if (isCreative) {
                val nextInv = inv.updateSlotBattery(flashSlot, 100f)
                _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
                if (flashSlot == nextInv.selectedHotbarIndex) {
                    renderer.pendingSetFlashlightBattery = 100f
                }
                audioEngine.triggerCraftSound()
                showToast("Lámpara recargada al 100%")
                return
            }
            val res = inv.rechargeFlashlight(targetFlashlightSlot = flashSlot)
            if (res == null) {
                showToast("Necesitas 1× Pila / Celda")
                return
            }
            val (nextInv, newBat) = res
            _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
            if (flashSlot == nextInv.selectedHotbarIndex) {
                renderer.pendingSetFlashlightBattery = newBat
            }
            audioEngine.triggerCraftSound()
            showToast("Batería cambiada (${newBat.toInt()}%)")
            return
        }

        if (state.isCloudOnlineMode && !isCreative) {
            viewModelScope.launch {
                cloudActionMutex.withLock {
                    val sess = authManager.ensureGuestSession().getOrNull() ?: return@withLock
                    val res = worldSyncClient.executeInventoryAction(
                        token = sess.token,
                        intent = InventoryActionIntent.Craft(
                            level = chunkManager.currentLevel.id.toString(),
                            expectedVersion = cloudInventoryVersion,
                            recipeId = recipe.id
                        )
                    )
                    applyCloudActionResult(
                        res = res,
                        onOkToast = "Fabricado: ${recipe.output.displayName}"
                    )
                }
            }
            return
        }

        if (!isCreative && !inv.canAfford(recipe.cost)) {
            showToast("Faltan ingredientes")
            return
        }
        val updated = if (isCreative) {
            inv.addItem(recipe.output, recipe.outputAmount, preferBackpack = false)
        } else {
            inv.consumeItems(recipe.cost).addItem(recipe.output, recipe.outputAmount, preferBackpack = false)
        }
        _uiState.update { it.copy(inventory = updated, hasUnsavedChanges = true) }
        syncLocalHeldItem()
        audioEngine.triggerCraftSound()
        showToast("Fabricado: ${recipe.title}" + if (recipe.outputAmount > 1) " ×${recipe.outputAmount}" else "")
    }

    fun useInventorySlot(slotIdx: Int) {
        val state = _uiState.value
        val inv = state.inventory
        val stack = inv.slotAt(slotIdx)?.item ?: return
        val isCreative = renderer.isCreativeMode

        when {
            stack.type.isPlaceable -> {
                val selHotbar = if (slotIdx in 0..4) slotIdx else inv.selectedHotbarIndex
                _uiState.update {
                    it.copy(
                        inventory = it.inventory.copy(selectedHotbarIndex = selHotbar),
                        selectedPlaceable = stack.type
                    )
                }
                syncLocalHeldItem()
                if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                buildMode.enter(stack.type, slotIdx)
            }

            stack.type == ItemType.FLASHLIGHT -> {
                if (slotIdx in 0..4) {
                    _uiState.update { it.copy(inventory = it.inventory.copy(selectedHotbarIndex = slotIdx)) }
                    syncLocalHeldItem()
                    if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                    renderer.requestToggleFlashlight = true
                } else {
                    val destHotbar = inv.selectedHotbarIndex.coerceIn(0, 4)
                    val swapped = inv.moveOrSwap(slotIdx, destHotbar)
                    _uiState.update { it.copy(inventory = swapped, hasUnsavedChanges = true) }
                    syncLocalHeldItem()
                    if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                    showToast("Lámpara equipada en mano (slot ${destHotbar + 1})")
                }
            }

            stack.type == ItemType.ALMOND_WATER -> {
                renderer.pendingAlmondWaterHeal = true
                if (!isCreative) {
                    _uiState.update { it.copy(inventory = inv.consumeFromSlot(slotIdx, 1), hasUnsavedChanges = true) }
                    syncLocalHeldItem()
                }
                audioEngine.triggerCraftSound()
                showToast("Cordura +45 · Salud +15")
            }

            stack.type == ItemType.BATTERY_CELL -> {
                val flashIdx = inv.findFlashlightSlotToCharge()
                if (flashIdx < 0) {
                    showToast("No tienes una Lámpara de mano que necesite carga")
                    return
                }
                if (isCreative) {
                    val nextInv = inv.updateSlotBattery(flashIdx, 100f)
                    _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
                    if (flashIdx == nextInv.selectedHotbarIndex) {
                        renderer.pendingSetFlashlightBattery = 100f
                    }
                    audioEngine.triggerCraftSound()
                    showToast("Lámpara recargada al 100%")
                } else {
                    val res = inv.rechargeFlashlight(targetFlashlightSlot = flashIdx, batterySlotIndex = slotIdx)
                    if (res != null) {
                        val (nextInv, newBat) = res
                        _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
                        if (flashIdx == nextInv.selectedHotbarIndex) {
                            renderer.pendingSetFlashlightBattery = newBat
                        }
                        syncLocalHeldItem()
                        audioEngine.triggerCraftSound()
                        showToast("Lámpara recargada (${newBat.toInt()}%)")
                    }
                }
            }

            stack.type == ItemType.BANDAGE -> {
                renderer.pendingBandageHeal = true
                if (!isCreative) {
                    _uiState.update { it.copy(inventory = inv.consumeFromSlot(slotIdx, 1), hasUnsavedChanges = true) }
                    syncLocalHeldItem()
                }
                audioEngine.triggerCraftSound()
                showToast("Salud +45")
            }

            stack.type == ItemType.CHALK_TAPE -> {
                val destSlot = if (slotIdx in 0..4) slotIdx else {
                    val destHotbar = inv.selectedHotbarIndex.coerceIn(0, 4)
                    val swapped = inv.moveOrSwap(slotIdx, destHotbar)
                    _uiState.update { it.copy(inventory = swapped, hasUnsavedChanges = true) }
                    destHotbar
                }
                _uiState.update { it.copy(inventory = it.inventory.copy(selectedHotbarIndex = destSlot)) }
                syncLocalHeldItem()
                if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                if (buildMode.active) buildMode.exit()
                if (notePlacementMode.active) notePlacementMode.exit()
                chalkMode.enter()
            }

            stack.type == ItemType.NOTE_ITEM -> {
                val destSlot = if (slotIdx in 0..4) slotIdx else {
                    val destHotbar = inv.selectedHotbarIndex.coerceIn(0, 4)
                    val swapped = inv.moveOrSwap(slotIdx, destHotbar)
                    _uiState.update { it.copy(inventory = swapped, hasUnsavedChanges = true) }
                    destHotbar
                }
                _uiState.update { it.copy(inventory = it.inventory.copy(selectedHotbarIndex = destSlot)) }
                syncLocalHeldItem()
                if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                if (buildMode.active) buildMode.exit()
                if (chalkMode.active) chalkMode.exit()
                openNoteComposer()
            }

            stack.type == ItemType.EXTINGUISHER ||
                stack.type == ItemType.FLARE ||
                stack.type == ItemType.EMPTY_CAN -> {
                val destSlot = if (slotIdx in 0..4) slotIdx else {
                    val destHotbar = inv.selectedHotbarIndex.coerceIn(0, 4)
                    val swapped = inv.moveOrSwap(slotIdx, destHotbar)
                    _uiState.update { it.copy(inventory = swapped, hasUnsavedChanges = true) }
                    destHotbar
                }
                _uiState.update { it.copy(inventory = it.inventory.copy(selectedHotbarIndex = destSlot)) }
                syncLocalHeldItem()
                if (state.mode != GameScreenMode.PLAYING) closeOverlay()
                val hint = if (stack.type == ItemType.EXTINGUISHER) {
                    "Extintor equipado · Mantén ACCIONAR para rociar"
                } else {
                    "${stack.type.displayName} equipada · Pulsa LANZAR"
                }
                showToast(hint)
            }

            else -> Unit
        }
    }

    fun moveInventorySlot(fromIdx: Int, toIdx: Int) {
        _uiState.update { state ->
            state.copy(
                inventory = state.inventory.moveOrSwap(fromIdx, toIdx),
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
    }

    fun splitInventorySlot(slotIdx: Int) {
        _uiState.update { state ->
            state.copy(
                inventory = state.inventory.splitStack(slotIdx),
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
    }

    fun dropInventorySlot(slotIdx: Int) {
        val state = _uiState.value
        val stack = state.inventory.slotAt(slotIdx)?.item ?: return
        val nextSlots = state.inventory.slots.toMutableList()
        nextSlots[slotIdx] = InventorySlot(slotIdx, null)
        val dropStack = if (stack.type == ItemType.FLASHLIGHT && slotIdx == state.inventory.selectedHotbarIndex) {
            stack.copy(batteryPct = playerState.battery.coerceIn(0f, 100f))
        } else {
            stack
        }
        chunkManager.spawnDroppedItem(
            playerX = playerState.x,
            playerZ = playerState.z,
            yawRad = playerState.yawRad,
            itemType = dropStack.type,
            count = dropStack.count,
            batteryPct = dropStack.batteryPct
        )
        _uiState.update {
            it.copy(
                inventory = it.inventory.copy(slots = nextSlots),
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
        audioEngine.triggerDismantleSound()
        showToast("Soltaste: ${dropStack.type.displayName}" + if (dropStack.count > 1) " ×${dropStack.count}" else "")
    }

    fun addCreativeItem(itemType: ItemType, targetHotbarIdx: Int? = null) {
        if (!renderer.isCreativeMode) return
        val qty = if (itemType.maxStack > 1) itemType.maxStack else 1
        val bat = if (itemType == ItemType.FLASHLIGHT) 100f else null
        _uiState.update { state ->
            val nextInv = if (targetHotbarIdx != null && targetHotbarIdx in 0..4) {
                val slots = state.inventory.slots.toMutableList()
                slots[targetHotbarIdx] = InventorySlot(targetHotbarIdx, ItemStack(itemType, qty, itemType.maxStack, bat))
                state.inventory.copy(slots = slots, selectedHotbarIndex = targetHotbarIdx)
            } else {
                state.inventory.addItem(itemType, qty, batteryPct = bat, preferBackpack = false)
            }
            state.copy(inventory = nextInv, hasUnsavedChanges = true)
        }
        syncLocalHeldItem()
        audioEngine.triggerCraftSound()
        showToast("+ ${itemType.displayName}")
    }

    fun transferPlayerToCrate(fromPlayerIdx: Int, toCrateIdx: Int?) {
        val state = _uiState.value
        val corpseId = state.activeCorpseId
        val worldContainerId = state.activeWorldContainerId
        val storageId = state.activeStorageId
        if (corpseId == null && worldContainerId == null && storageId == null) return

        if (corpseId == null && worldContainerId == null && storageId != null && state.isCloudOnlineMode && !renderer.isCreativeMode) {
            viewModelScope.launch {
                val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
                val res = worldSyncClient.executeInventoryAction(
                    token = sess.token,
                    intent = InventoryActionIntent.BoxTransfer(
                        level = chunkManager.currentLevel.id.toString(),
                        expectedVersion = cloudInventoryVersion,
                        boxId = storageId,
                        direction = "TO_BOX",
                        fromIdx = fromPlayerIdx,
                        toIdx = toCrateIdx,
                        expectedBoxVersion = cloudBoxVersions[storageId] ?: 1
                    )
                )
                applyCloudActionResult(res, storageId = storageId)
            }
            return
        }
        val (nextPlayer, nextCrate) = SlotOps.transferSlot(
            from = state.inventory.slots,
            to = state.storageSlots,
            fromIdx = fromPlayerIdx,
            preferredToIdx = toCrateIdx
        )
        when {
            corpseId != null -> {
                val lvl = chunkManager.currentLevel
                mapManager.updateCorpseSlots(lvl, corpseId, nextCrate)
                val vState = if (nextCrate.none { it.item != null }) 2 else 1
                chunkManager.setContainerVisualStateById(lvl, corpseId, vState)
                syncContainerVisualState(lvl, corpseId, vState)
            }
            worldContainerId != null -> {
                val level = chunkManager.currentLevel
                val isNowEmpty = nextCrate.none { it.item != null }
                val vState = if (isNowEmpty) 2 else 1
                mapManager.setWorldContainerSlots(level, worldContainerId, nextCrate)
                chunkManager.setContainerVisualStateById(level, worldContainerId, vState)
                syncContainerVisualState(level, worldContainerId, vState)
            }
            storageId != null -> {
                mapManager.updateStorageSlots(chunkManager.currentLevel, storageId, nextCrate)
            }
        }
        _uiState.update {
            it.copy(
                inventory = it.inventory.copy(slots = nextPlayer),
                storageSlots = nextCrate,
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
        audioEngine.triggerCraftSound()
    }

    fun transferCrateToPlayer(fromCrateIdx: Int, toPlayerIdx: Int?) {
        val state = _uiState.value
        val corpseId = state.activeCorpseId
        val worldContainerId = state.activeWorldContainerId
        val storageId = state.activeStorageId
        if (corpseId == null && worldContainerId == null && storageId == null) return

        if (corpseId == null && worldContainerId == null && storageId != null && state.isCloudOnlineMode && !renderer.isCreativeMode) {
            viewModelScope.launch {
                val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
                val res = worldSyncClient.executeInventoryAction(
                    token = sess.token,
                    intent = InventoryActionIntent.BoxTransfer(
                        level = chunkManager.currentLevel.id.toString(),
                        expectedVersion = cloudInventoryVersion,
                        boxId = storageId,
                        direction = "TO_PLAYER",
                        fromIdx = fromCrateIdx,
                        toIdx = toPlayerIdx,
                        expectedBoxVersion = cloudBoxVersions[storageId] ?: 1
                    )
                )
                applyCloudActionResult(res, storageId = storageId)
            }
            return
        }
        val (nextCrate, nextPlayer) = SlotOps.transferSlot(
            from = state.storageSlots,
            to = state.inventory.slots,
            fromIdx = fromCrateIdx,
            preferredToIdx = toPlayerIdx
        )
        if (corpseId != null) {
            val stillExists = mapManager.updateCorpseSlots(chunkManager.currentLevel, corpseId, nextCrate)
            _uiState.update {
                it.copy(
                    inventory = it.inventory.copy(slots = nextPlayer),
                    storageSlots = nextCrate,
                    hasUnsavedChanges = true
                )
            }
            syncLocalHeldItem()
            audioEngine.triggerCraftSound()
            if (!stillExists) {
                chunkManager.removeCorpse(chunkManager.currentLevel, corpseId)
                refreshMapSnapshot(chunkManager.currentLevel)
                closeOverlay()
                showToast("Mochila recuperada por completo")
            }
            return
        }
        if (worldContainerId != null) {
            val level = chunkManager.currentLevel
            val isNowEmpty = nextCrate.none { it.item != null }
            val vState = if (isNowEmpty) 2 else 1
            mapManager.setWorldContainerSlots(level, worldContainerId, nextCrate)
            chunkManager.setContainerVisualStateById(level, worldContainerId, vState)
            syncContainerVisualState(level, worldContainerId, vState)
        } else if (storageId != null) {
            mapManager.updateStorageSlots(chunkManager.currentLevel, storageId, nextCrate)
        }
        _uiState.update {
            it.copy(
                inventory = it.inventory.copy(slots = nextPlayer),
                storageSlots = nextCrate,
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
        audioEngine.triggerCraftSound()
    }

    fun takeAllFromContainer() {
        val state = _uiState.value
        val corpseId = state.activeCorpseId
        val worldContainerId = state.activeWorldContainerId
        if (corpseId == null && worldContainerId == null) return

        var curContainer = state.storageSlots
        var curPlayer = state.inventory.slots
        var movedAny = false
        for (idx in curContainer.indices) {
            if (curContainer[idx].item == null) continue
            val (nextC, nextP) = SlotOps.transferSlot(
                from = curContainer,
                to = curPlayer,
                fromIdx = idx,
                preferredToIdx = null
            )
            if (nextC != curContainer) movedAny = true
            curContainer = nextC
            curPlayer = nextP
        }
        if (!movedAny) {
            showToast("Tu inventario está lleno")
            return
        }

        if (corpseId != null) {
            val stillExists = mapManager.updateCorpseSlots(chunkManager.currentLevel, corpseId, curContainer)
            _uiState.update {
                it.copy(
                    inventory = it.inventory.copy(slots = curPlayer),
                    storageSlots = curContainer,
                    hasUnsavedChanges = true
                )
            }
            syncLocalHeldItem()
            audioEngine.triggerCraftSound()
            if (!stillExists) {
                chunkManager.removeCorpse(chunkManager.currentLevel, corpseId)
                refreshMapSnapshot(chunkManager.currentLevel)
                closeOverlay()
                showToast("Todo tu equipo ha sido recuperado")
            } else {
                showToast("Recuperado lo que cupo en tu inventario")
            }
            return
        }

        if (worldContainerId != null) {
            val level = chunkManager.currentLevel
            val isNowEmpty = curContainer.none { it.item != null }
            val vState = if (isNowEmpty) 2 else 1
            mapManager.setWorldContainerSlots(level, worldContainerId, curContainer)
            chunkManager.setContainerVisualStateById(level, worldContainerId, vState)
            syncContainerVisualState(level, worldContainerId, vState)
            _uiState.update {
                it.copy(
                    inventory = it.inventory.copy(slots = curPlayer),
                    storageSlots = curContainer,
                    hasUnsavedChanges = true
                )
            }
            syncLocalHeldItem()
            audioEngine.triggerCraftSound()
            if (isNowEmpty) {
                closeOverlay()
                showToast("${state.activeStorageTitle}: todo recogido")
            } else {
                showToast("Recogido lo que cupo en tu inventario")
            }
        }
    }

    // --- Settings ---

    fun updateAudioSettings(enabled: Boolean, volume: Float) {
        audioEngine.enabled = enabled
        audioEngine.masterVolume = volume
        viewModelScope.launch { prefsRepo.updateAudio(enabled, volume) }
    }

    fun updateGraphicsSettings(graphics: GraphicsSettings) {
        renderer.applyGraphicsSettings(graphics, notifyScaleChange = true)
        _uiState.update { it.copy(settings = it.settings.copy(graphics = graphics)) }
        viewModelScope.launch { prefsRepo.updateGraphics(graphics) }
    }

    fun updateSensitivity(value: Float) {
        viewModelScope.launch { prefsRepo.updateSensitivity(value) }
    }

    fun updateMinExitDist(dist: Int) {
        val clamped = dist.coerceIn(1, 200)
        if (chunkManager.minExitDist != clamped) {
            chunkManager.setMinExitDist(clamped, playerState.x, playerState.z)
        }
        _uiState.update { it.copy(settings = it.settings.copy(minExitDist = clamped)) }
        viewModelScope.launch { prefsRepo.updateMinExitDist(clamped) }
    }

    fun updateCreativeMode(enabled: Boolean) {
        renderer.isCreativeMode = enabled
        if (enabled) {
            playerState.health = 100f
            playerState.sanity = 100f
            playerState.battery = 100f
            playerState.stamina = 100f
            playerState.damageFlash = 0f
        }
        _uiState.update { state ->
            state.copy(
                settings = state.settings.copy(creativeMode = enabled),
                inventory = if (enabled && state.mode != GameScreenMode.TITLE) InventoryState.creative() else state.inventory
            )
        }
        syncLocalHeldItem()
        if (_uiState.value.mode != GameScreenMode.TITLE) {
            showToast(if (enabled) "Modo Creativo ACTIVADO" else "Modo Supervivencia ACTIVADO")
        }
        viewModelScope.launch { prefsRepo.updateCreativeMode(enabled) }
    }

    fun updateDebugRemotePlayer(enabled: Boolean) {
        renderer.debugRemotePlayerEnabled = enabled
        _uiState.update { it.copy(debugRemotePlayer = enabled) }
        if (_uiState.value.mode != GameScreenMode.TITLE) {
            showToast(if (enabled) "Jugador de prueba ACTIVADO" else "Jugador de prueba OCULTO")
        }
    }

    fun toggleDebugHowler() {
        renderer.requestToggleDebugHowler = true
    }

    fun updateMicSettings(
        sourceMode: Int,
        micGain: Float,
        voicePlaybackGain: Float,
        vadThreshold: Float,
        alwaysTransmit: Boolean,
        echoCancel: Boolean
    ) {
        val next = _uiState.value.settings.copy(
            micSourceMode = sourceMode.coerceIn(0, 2),
            micGain = micGain.coerceIn(1.0f, 8.0f),
            voicePlaybackGain = voicePlaybackGain.coerceIn(1.0f, 6.0f),
            micVadThreshold = vadThreshold.coerceIn(0.002f, 0.04f),
            micAlwaysTransmit = alwaysTransmit,
            micEchoCancel = echoCancel
        )
        _uiState.update { it.copy(settings = next) }
        multiplayer.applyMicSettings(next)
        viewModelScope.launch {
            prefsRepo.updateMicSettings(
                sourceMode = next.micSourceMode,
                micGain = next.micGain,
                voicePlaybackGain = next.voicePlaybackGain,
                vadThreshold = next.micVadThreshold,
                alwaysTransmit = next.micAlwaysTransmit,
                echoCancel = next.micEchoCancel
            )
        }
    }

    fun startMicTest(enableLoopback: Boolean) {
        multiplayer.startMicTest(enableLoopback)
    }

    fun stopMicTest() {
        multiplayer.stopMicTest()
    }

    fun getMicInputLevel(): Float = multiplayer.getMicInputLevel()

    private fun syncLocalHeldItem() {
        val inv = _uiState.value.inventory
        val heldStack = inv.slotAt(inv.selectedHotbarIndex)?.item
        renderer.localEquippedItem = heldStack?.type
        if (heldStack?.type == ItemType.FLASHLIGHT) {
            renderer.pendingSetFlashlightBattery = heldStack.effectiveBatteryPct
        }
        if (heldStack?.type == ItemType.EXTINGUISHER) {
            renderer.localExtinguisherChargePct = heldStack.effectiveBatteryPct
        } else {
            renderer.isHoldingExtinguisher = false
        }
        if (heldStack?.type != ItemType.CHALK_TAPE && chalkMode.active) {
            chalkMode.exit()
        }
        if (heldStack?.type != ItemType.NOTE_ITEM && notePlacementMode.active) {
            notePlacementMode.exit()
        }
        multiplayer.setHasRadioItem(inv.itemCount(ItemType.WALKIE_RADIO) > 0)
        renderer.localRadioDisplayText = multiplayer.uiState.value.radioFrequency.compactBadge()
    }

    // --- Multiplayer & Voice Actions ---

    fun openMultiplayer() {
        _uiState.update {
            it.copy(mode = GameScreenMode.MULTIPLAYER, previousMode = it.mode)
        }
    }

    fun closeMultiplayer() {
        multiplayer.stopLanScan()
        val prev = _uiState.value.previousMode
        _uiState.update {
            it.copy(mode = if (prev == GameScreenMode.MULTIPLAYER) GameScreenMode.TITLE else prev)
        }
    }

    fun hostMultiplayerRoom(
        roomName: String,
        playerName: String,
        seed: Long,
        creative: Boolean,
        mode: ConnectionMode,
        maxPlayers: Int
    ) {
        createAndStartSlot(roomName.ifBlank { "Sala LAN" }, seed, creative)
        renderer.isEntityAuthoritative = true
        val ok = multiplayer.startHostRoom(roomName, playerName, mode, maxPlayers)
        if (ok) {
            val snap = multiplayer.uiState.value
            showToast("Sala creada · Cód: ${snap.roomCode}")
        }
    }

    fun scanLanRooms() = multiplayer.startLanScan()
    fun stopLanScan() = multiplayer.stopLanScan()

    fun joinLanRoom(room: DiscoveredRoom, playerName: String) {
        multiplayer.joinRoom(room.hostAddress, room.tcpPort, playerName)
    }

    fun joinRoomByCode(raw: String, playerName: String) {
        multiplayer.joinByCodeOrAddress(raw, playerName)
    }

    fun leaveMultiplayerRoom() {
        multiplayer.leaveSession("El anfitrión cerró la sala")
        disconnectCloudOnlineSession()
        renderer.isEntityAuthoritative = true
        renderer.remotePlayers = emptyList()
        _uiState.update { it.copy(isCloudOnlineMode = false) }
        showToast("Saliste de la sala multijugador")
    }

    // --- Cuenta (Invitado / Google) y modo Nube Cloudflare ---

    fun linkAccountWithGoogle(activityContext: Context) {
        viewModelScope.launch {
            val res = authManager.linkWithGoogle(activityContext)
            res.fold(
                onSuccess = { auth ->
                    if (_uiState.value.isCloudOnlineMode || auth.recovered) {
                        cloudInventoryVersion = auth.state.inventoryVersion
                        _uiState.update { it.copy(inventory = auth.state.inventory) }
                        syncLocalHeldItem()
                    }
                    val msg = if (auth.recovered) {
                        "Vinculado: ${auth.displayName} (progreso recuperado)"
                    } else {
                        "Cuenta vinculada: ${auth.displayName}"
                    }
                    showToast(msg)
                },
                onFailure = { err ->
                    showToast(err.message ?: "No se pudo vincular con Google")
                }
            )
        }
    }

    fun signOutGoogle(activityContext: Context) {
        val wasCloudOnline = _uiState.value.isCloudOnlineMode
        if (wasCloudOnline) {
            saveCloudPlayerState(showToastOnDone = false)
            disconnectCloudOnlineSession()
        }
        viewModelScope.launch {
            authManager.signOutGoogle(activityContext)
            if (wasCloudOnline) {
                buildMode.exit()
                pauseSimulation()
                renderer.isTitleMode = true
                renderer.isPaused = false
                renderer.isGameOver = false
                audioEngine.isPaused = false
                _uiState.update {
                    it.copy(
                        mode = GameScreenMode.TITLE,
                        previousMode = GameScreenMode.TITLE,
                        activeOverlay = ActiveOverlay.None,
                        isCloudOnlineMode = false,
                        hasUnsavedChanges = false,
                        saveStatusText = null
                    )
                }
            }
            showToast("Sesión de Google cerrada")
        }
    }

    fun enterCloudOnlineMode() {
        if (_uiState.value.account.isBusy) return
        viewModelScope.launch {
            authManager.setBusy(true, "Conectando con el servidor...")
            val sess = authManager.ensureGuestSession().getOrElse {
                val msg = it.message ?: "Error al iniciar sesión Online"
                authManager.setBusy(false, msg)
                showToast(msg)
                return@launch
            }
            val cloudState = authManager.fetchCloudState().getOrElse {
                val msg = it.message ?: "No se pudo descargar estado de la nube"
                authManager.setBusy(false, msg)
                showToast(msg)
                return@launch
            }
            authManager.setBusy(false, null)
            val lvl = LevelType.entries.firstOrNull { it.id.toString() == cloudState.currentLevel }
                ?: LevelType.LEVEL_0
            buildMode.exit()
            cloudLoadedChunks.clear()
            cloudStructureCoords.clear()
            cloudBoxVersions.clear()
            mapManager.resetForNewGame(199807L)
            mapManager.loadOnlineExploredMap(sess.userId)
            // Global online server always enforces EXIT_CHUNK_DISTANCE = 100 regardless of local map presets
            chunkManager.setMinExitDist(GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE, 0f, 0f)
            chunkManager.reset(199807L, lvl)

            val isFreshAccount = (cloudState.posX == 20f && cloudState.posZ == 20f && cloudState.respawnBase == null)
            val (sx, sz) = if (isFreshAccount) {
                chunkManager.getSafeSpawnPoint()
            } else {
                cloudState.posX to cloudState.posZ
            }
            playerState.reset(sx, sz, lvl)
            cloudState.respawnBase?.let { rb ->
                if (rb.level == lvl.id.toString()) {
                    playerState.respawnX = rb.x
                    playerState.respawnZ = rb.z
                }
            }
            entityAI.resetAround(sx, sz)
            chunkManager.requestChunksAround(sx, sz)

            renderer.isCreativeMode = false
            renderer.perfMonitorEnabled = false
            renderer.isTitleMode = false
            renderer.isPaused = false
            renderer.isGameOver = false
            _uiState.update { it.copy(perfMonitorEnabled = false) }
            audioEngine.isPaused = false
            cloudInventoryVersion = cloudState.inventoryVersion
            val cx = kotlin.math.floor(playerState.x / Chunk.CHUNK_WORLD_SIZE).toInt()
            val cz = kotlin.math.floor(playerState.z / Chunk.CHUNK_WORLD_SIZE).toInt()
            cloudLastChunkX = cx
            cloudLastChunkZ = cz
            cloudLastPosSyncMs = System.currentTimeMillis()
            cloudLastDeltaRefreshMs = System.currentTimeMillis()

            _uiState.update {
                it.copy(
                    mode = GameScreenMode.PLAYING,
                    previousMode = GameScreenMode.PLAYING,
                    activeOverlay = ActiveOverlay.None,
                    activeSlot = null, // Separado de los slots locales Offline
                    isCloudOnlineMode = true,
                    inventory = cloudState.inventory,
                    hasUnsavedChanges = false,
                    toastMessage = "Modo Online activo · Salidas: $GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE chunks"
                )
            }
            syncLocalHeldItem()
            refreshMapSnapshot(lvl)
            syncCloudChunksAround(lvl, cx, cz, forceRefresh = false)
            multiplayer.startExternalVoiceSession(
                sender = { pcm, isRadioTx, seq, ts ->
                    cloudOnlineSession.broadcastVoiceFrame(pcm, isRadioTx, seq, ts)
                },
                onRadioTune = { enabled, freq ->
                    renderer.localRadioDisplayText = freq.compactBadge()
                    cloudOnlineSession.sendRadioTune(enabled, freq)
                },
                onRadioActivity = { speaking ->
                    cloudOnlineSession.sendRadioActivity(speaking)
                }
            )
            cloudOnlineSession.connect(
                token = sess.token,
                userId = sess.userId,
                displayName = sess.displayName,
                level = lvl,
                chunkX = cx,
                chunkZ = cz
            )
            clearToastAfterDelay()
        }
    }

    private fun disconnectCloudOnlineSession() {
        cloudOnlineSession.disconnect()
        multiplayer.stopExternalVoiceSession()
        renderer.isEntityAuthoritative = true
        renderer.remotePlayers = emptyList()
    }

    private fun reconnectCloudSectorIfNeeded(level: LevelType, cx: Int, cz: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
            cloudOnlineSession.maybeReconnect(sess.token, level, cx, cz)
        }
    }

    private fun saveCloudPlayerState(showToastOnDone: Boolean, onComplete: (() -> Unit)? = null) {
        val lvl = chunkManager.currentLevel
        val (px, pz) = if (playerState.isHiddenInLocker || playerState.posture != com.backrooms.vhs.game.FurniturePosture.NONE) {
            chunkManager.findSafePositionNear(playerState.x, playerState.z, playerState.radius, playerState.height)
        } else {
            playerState.x to playerState.z
        }
        val rb = if (playerState.respawnX != null && playerState.respawnZ != null) {
            CloudRespawnBase(lvl.id.toString(), playerState.respawnX!!, playerState.respawnZ!!)
        } else null
        viewModelScope.launch(Dispatchers.IO) {
            val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
            mapManager.saveOnlineExploredMap(sess.userId)
            val res = worldSyncClient.saveMyState(
                token = sess.token,
                level = lvl.id.toString(),
                posX = px,
                posY = 0f,
                posZ = pz,
                respawnBase = rb
            )
            if (showToastOnDone) {
                val msg = if (res.isSuccess) "PROGRESO GUARDADO EN LA NUBE" else "Sin conexión con la nube"
                _uiState.update { it.copy(hasUnsavedChanges = false, saveStatusText = msg) }
                onComplete?.invoke()
                delay(2200L)
                _uiState.update { if (it.saveStatusText == msg) it.copy(saveStatusText = null) else it }
            } else {
                onComplete?.invoke()
            }
        }
    }

    private fun syncCloudChunksAround(level: LevelType, centerCx: Int, centerCz: Int, forceRefresh: Boolean = false) {
        val lvlStr = level.id.toString()
        val radius = if (forceRefresh) 1 else 2
        val toFetch = ArrayList<Pair<Int, Int>>()
        for (dx in -radius..radius) {
            for (dz in -radius..radius) {
                val cx = centerCx + dx
                val cz = centerCz + dz
                val key = "$lvlStr:$cx:$cz"
                if (forceRefresh || cloudLoadedChunks.add(key)) {
                    cloudLoadedChunks.add(key)
                    toFetch.add(cx to cz)
                }
            }
        }
        if (toFetch.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
            for ((cx, cz) in toFetch) {
                val deltaRes = worldSyncClient.fetchChunkDelta(sess.token, lvlStr, cx, cz)
                val delta = deltaRes.getOrNull() ?: continue
                for (s in delta.structures) {
                    val item = ItemType.fromIdOrLegacy(s.type)
                    val propType = when {
                        s.type == "BARRICADE" || s.type == "WOOD_BARRICADE" -> PropType.WOOD_BARRICADE
                        item != null -> BuildModeManager.itemToPropType(item)
                        else -> PropType.entries.firstOrNull { it.name == s.type }
                    } ?: continue
                    val record = PlacedStructureRecord(
                        id = s.id,
                        level = level,
                        type = propType,
                        x = s.x,
                        z = s.z,
                        alongX = s.alongX,
                        rotYDeg = s.rotY
                    )
                    cloudStructureCoords[s.id] = cx to cz
                    chunkManager.applyRemoteStructurePlaced(record)
                }
                for ((doorId, isOpen) in delta.openDoors) {
                    chunkManager.applyRemoteDoorState(level, doorId, isOpen)
                }
                for (propId in delta.lootedProps) {
                    chunkManager.applyRemoteContainerLooted(level, propId)
                }
                for (box in delta.storageBoxes) {
                    cloudBoxVersions[box.boxId] = box.version
                    mapManager.updateStorageSlots(level, box.boxId, box.slots)
                }
            }
            refreshMapSnapshot(level)
        }
    }

    private fun applyCloudActionResult(
        res: com.backrooms.vhs.network.InventoryActionResult,
        onOkToast: String? = null,
        storageId: String? = null
    ) {
        if (res.inventory != null && res.inventoryVersion != null) {
            cloudInventoryVersion = res.inventoryVersion
            _uiState.update { it.copy(inventory = res.inventory) }
            syncLocalHeldItem()
        }
        if (storageId != null && res.boxSlots != null && res.boxVersion != null) {
            cloudBoxVersions[storageId] = res.boxVersion
            mapManager.updateStorageSlots(chunkManager.currentLevel, storageId, res.boxSlots)
            _uiState.update { it.copy(storageSlots = res.boxSlots) }
        }
        if (res.ok) {
            audioEngine.triggerCraftSound()
            if (!onOkToast.isNullOrBlank()) showToast(onOkToast)
        } else {
            showToast(res.message.ifBlank { "Sincronizado con el servidor" })
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        multiplayer.setMicPermissionGranted(granted)
        if (!granted) {
            showToast("Sin permiso de micrófono — puedes seguir escuchando")
        }
    }

    fun toggleMic() {
        multiplayer.toggleMic()
    }

    fun setRadioPtt(held: Boolean) {
        multiplayer.setRadioPtt(held)
    }

    fun toggleRadioPower() {
        multiplayer.toggleRadioPower()
        val on = multiplayer.uiState.value.radioEnabled
        showToast(if (on) "Radio encendido" else "Radio apagado")
    }

    fun tuneRadio(freq: com.backrooms.vhs.audio.RadioFrequency) {
        multiplayer.tuneRadio(freq)
        renderer.localRadioDisplayText = multiplayer.uiState.value.radioFrequency.compactBadge()
    }

    fun saveRadioFavorite(slot: Int) {
        multiplayer.saveRadioFavorite(slot)
    }

    fun applyRadioFavorite(slot: Int) {
        multiplayer.applyRadioFavorite(slot)
        renderer.localRadioDisplayText = multiplayer.uiState.value.radioFrequency.compactBadge()
    }

    fun toggleMutePeer(peerId: String) {
        multiplayer.toggleMutePeer(peerId)
    }

    // --- Lifecycle ---

    fun onHostResume() {
        audioEngine.start()
        val state = _uiState.value
        audioEngine.isPaused = when (val ov = state.activeOverlay) {
            ActiveOverlay.Pause,
            ActiveOverlay.Inventory,
            ActiveOverlay.Crafting,
            ActiveOverlay.Storage,
            ActiveOverlay.Crt -> true
            is ActiveOverlay.Settings -> ov.returnTo == SettingsReturnTarget.PAUSE
            ActiveOverlay.None, ActiveOverlay.Map -> false
        }
        multiplayer.onAppForegrounded()
    }

    fun onHostPause() {
        audioEngine.isPaused = true
        renderer.moveInputX = 0f
        renderer.moveInputY = 0f
        renderer.isHoldingDismantle = false
        renderer.isHoldingSprint = false
        multiplayer.onAppBackgrounded()
    }

    fun onHostStop() {
        audioEngine.isPaused = true
        renderer.moveInputX = 0f
        renderer.moveInputY = 0f
        renderer.isHoldingDismantle = false
        renderer.isHoldingSprint = false
        multiplayer.onAppBackgrounded()
    }

    override fun onCleared() {
        super.onCleared()
        multiplayer.leaveSession("Juego cerrado")
        disconnectCloudOnlineSession()
        audioEngine.stop()
        chunkManager.shutdown()
    }

    // --- Performance Monitor & Battery Telemetry ---

    fun togglePerfMonitor() {
        if (!isLocalDebugAllowed()) {
            renderer.perfMonitorEnabled = false
            _uiState.update { it.copy(perfMonitorEnabled = false) }
            return
        }
        val next = !_uiState.value.perfMonitorEnabled
        renderer.perfMonitorEnabled = next
        _uiState.update {
            it.copy(
                perfMonitorEnabled = next,
                perfMetrics = if (next) it.perfMetrics else PerfMetricsSnapshot()
            )
        }
        showToast(if (next) "Monitor de rendimiento ACTIVADO" else "Monitor de rendimiento OCULTO")
    }

    private fun readBatteryTemperatureC(): Float {
        return try {
            val intent = getApplication<Application>().registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?: return -1f
            if (tenths == Int.MIN_VALUE || tenths <= 0) -1f else tenths / 10f
        } catch (_: Throwable) {
            -1f
        }
    }

    override fun onPerfMetrics(metrics: PerfMetricsSnapshot) {
        val state = _uiState.value
        if (!state.perfMonitorEnabled || state.isCloudOnlineMode) return
        val tempC = readBatteryTemperatureC()
        _uiState.update { cur ->
            if (!cur.perfMonitorEnabled || cur.isCloudOnlineMode) cur
            else cur.copy(perfMetrics = metrics.copy(batteryTempC = tempC))
        }
    }

    override fun onFboScaleApplied(scale: Float) {
        showToast("Resolución interna: ${String.format(java.util.Locale.US, "%.2f", scale)}×")
    }

    // --- GameRenderCallbacks (invoked from GL thread) ---

    override fun onHudSnapshot(snapshot: HudSnapshot) {
        val needMapRefresh = snapshot.mapVersion != lastObservedMapVersion || snapshot.level != lastObservedLevel
        val visited = if (needMapRefresh) {
            lastObservedMapVersion = snapshot.mapVersion
            lastObservedLevel = snapshot.level
            mapManager.getVisitedSnapshot(snapshot.level)
        } else null
        val markers = if (needMapRefresh) mapManager.getMarkers(snapshot.level) else null
        val stickers = if (needMapRefresh) mapManager.getStickers(snapshot.level) else null
        val strokes = if (needMapRefresh) mapManager.getStrokes(snapshot.level) else null
        val canUndo = if (needMapRefresh) mapManager.canUndoAnnotation(snapshot.level) else null

        _uiState.update { state ->
            if (state.mode == GameScreenMode.PLAYING || state.mode == GameScreenMode.TITLE) {
                val updatedDebug = if (state.debugPanel.isOpen && !state.isCloudOnlineMode && snapshot.creativeMode) {
                    state.debugPanel.copy(
                        entities = renderer.getDebugEntitiesSnapshot(),
                        canReturnToPrevious = renderer.canReturnToPreviousPosition()
                    )
                } else if (state.isCloudOnlineMode && state.debugPanel.isOpen) {
                    state.debugPanel.copy(isOpen = false)
                } else {
                    state.debugPanel
                }
                state.copy(
                    hud = snapshot,
                    visitedCells = visited ?: state.visitedCells,
                    mapMarkers = markers ?: state.mapMarkers,
                    mapStickers = stickers ?: state.mapStickers,
                    mapStrokes = strokes ?: state.mapStrokes,
                    canUndoMapAnnotation = canUndo ?: state.canUndoMapAnnotation,
                    debugPanel = updatedDebug
                )
            } else {
                state
            }
        }
    }

    override fun onResourcesCollected(
        primary: ItemType,
        amount: Int,
        secondary: ItemType?,
        secondaryAmount: Int,
        label: String
    ) {
        _uiState.update { state ->
            var inv = state.inventory.addItem(primary, amount, preferBackpack = false)
            val msg = StringBuilder("+$amount ${primary.displayName}")
            if (secondary != null && secondaryAmount > 0) {
                inv = inv.addItem(secondary, secondaryAmount, preferBackpack = false)
                msg.append(" · +$secondaryAmount ${secondary.displayName}")
            }
            state.copy(inventory = inv, hasUnsavedChanges = true, toastMessage = "$label: $msg")
        }
        syncLocalHeldItem()
        clearToastAfterDelay()
    }

    override fun onContainerLooted(prop: WorldProp) {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        val level = chunkManager.currentLevel
        val cid = prop.containerId ?: "prop_${prop.id}"
        if (prop.isInspectedEmpty || mapManager.isContainerInspectedEmpty(level, cid)) {
            return
        }
        val existing = mapManager.getWorldContainerSlots(level, cid)
        val containerSlots = if (existing != null) {
            existing
        } else if (prop.isLooted || mapManager.isContainerLooted(level, cid)) {
            InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).also {
                mapManager.setWorldContainerSlots(level, cid, it)
            }
        } else {
            val chunk = chunkManager.getChunkAtWorld(prop.aabb.centerX, prop.aabb.centerZ)
            val rollResult = LootTable.rollContainer(
                worldSeed = chunkManager.currentSeed,
                level = level,
                floor = prop.containerFloor,
                cx = prop.containerCx,
                cz = prop.containerCz,
                propIndex = prop.containerPropIndex,
                isDeskOrOffice = (prop.type == PropType.OFFICE_DESK || prop.type == PropType.FILING_CABINET),
                level1Zone = chunk?.level1Zone,
                roomTag = prop.l1RoomTag
            )
            if ((level == LevelType.LEVEL_0 || level == LevelType.LEVEL_1) && rollResult.entries.isEmpty()) {
                // Fast diegetic empty-container feedback: NO blank modal!
                audioEngine.triggerEmptyContainerSound()
                chunkManager.markContainerInspectedEmptyById(level, cid)
                syncContainerVisualState(level, cid, 2)
                val feedback = rollResult.loreNote
                    ?: if (prop.id % 2L == 0L) "Vacía" else "Sin nada útil"
                showToast(feedback)
                return
            }
            var generated = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS)
            for (entry in rollResult.entries) {
                generated = SlotOps.insertStackFirst(
                    slots = generated,
                    type = entry.item,
                    amount = entry.amount,
                    batteryPct = entry.batteryPct,
                    preferBackpack = false
                )
            }
            val vState = if (generated.none { it.item != null }) 2 else 1
            mapManager.setWorldContainerSlots(level, cid, generated)
            chunkManager.setContainerVisualStateById(level, cid, vState)
            syncContainerVisualState(level, cid, vState)
            generated
        }
        val openedState = if (containerSlots.none { it.item != null }) 2 else 1
        chunkManager.setContainerVisualStateById(level, cid, openedState)
        syncContainerVisualState(level, cid, openedState)

        audioEngine.triggerDoorSound()
        buildMode.exit()
        chalkMode.exit()
        notePlacementMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        _uiState.update {
            it.copy(
                mode = GameScreenMode.STORAGE,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Storage,
                activeStorageId = null,
                activeCorpseId = null,
                activeWorldContainerId = cid,
                activeStorageTitle = prop.label.uppercase(),
                activeCorpseExpiresAtMs = 0L,
                storageSlots = containerSlots
            )
        }
    }

    override fun onDoorToggled(isOpen: Boolean) = Unit

    override fun onStructurePlaced(type: PropType): Boolean {
        val item = BuildModeManager.propToItemType(type) ?: return false
        val state = _uiState.value
        val isCreative = renderer.isCreativeMode
        if (!isCreative && state.inventory.itemCount(item) <= 0) return false
        val msg = when (type) {
            PropType.WALL_PANEL -> "Pared Modular instalada"
            PropType.DOOR_WALL -> "Pared c/ Puerta instalada"
            PropType.WOOD_BARRICADE -> "Barricada Alta instalada"
            PropType.COT_BED -> "Catre de Refugio colocado — Respawn actualizado"
            PropType.STABLE_LAMP -> "Lámpara Estable colocada — Zona SAFE activa"
            PropType.CRT_DESK -> "Escritorio CRT instalado"
            PropType.MAP_BEACON -> "Baliza de Cinta colocada y marcada"
            PropType.CRAFTING_BENCH -> "Mesa de Crafteo instalada"
            PropType.STORAGE_CRATE -> "Caja de Base (15 slots) instalada"
            else -> "${item.displayName} colocada"
        }
        val activeSlotIdx = buildMode.selectedSlotIndex
        val nextInv = if (isCreative) {
            state.inventory
        } else if (activeSlotIdx in state.inventory.slots.indices && state.inventory.slots[activeSlotIdx].item?.type == item) {
            state.inventory.consumeFromSlot(activeSlotIdx, 1)
        } else {
            state.inventory.consumeItem(item, 1)
        }
        if (!isCreative && nextInv.itemCount(item) <= 0 && buildMode.selectedItem == item) {
            buildMode.exit()
        }
        _uiState.update {
            it.copy(
                inventory = nextInv,
                hasUnsavedChanges = true,
                toastMessage = msg
            )
        }
        syncLocalHeldItem()
        refreshMapSnapshot(chunkManager.currentLevel)
        clearToastAfterDelay()
        return true
    }

    override fun onBuiltStructureDismantled(type: PropType) {
        val item = BuildModeManager.propToItemType(type) ?: return
        val cost = item.buildCost
        val isCreative = renderer.isCreativeMode
        _uiState.update { state ->
            val nextInv = if (!isCreative && cost.isNotEmpty()) {
                state.inventory.refundItems(cost)
            } else {
                state.inventory
            }
            val refundText = if (!isCreative && cost.isNotEmpty()) {
                " (" + cost.entries.joinToString(" · ") { "+${it.value} ${it.key.displayName}" } + ")"
            } else {
                ""
            }
            state.copy(
                inventory = nextInv,
                hasUnsavedChanges = true,
                toastMessage = "Desmantelado: ${item.displayName}$refundText"
            )
        }
        syncLocalHeldItem()
        refreshMapSnapshot(chunkManager.currentLevel)
        clearToastAfterDelay()
    }

    override fun onOpenCraftingBench() {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        _uiState.update {
            it.copy(
                mode = GameScreenMode.CRAFTING,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Crafting,
                nearCraftingTable = true
            )
        }
    }

    override fun onOpenStorageCrate(structureId: String) {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        buildMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        val record = mapManager.getStorageRecord(chunkManager.currentLevel, structureId)
        val snapshot = record?.storedSlots?.toList() ?: InventoryState.emptySlotList(STORAGE_CRATE_SLOTS)
        _uiState.update {
            it.copy(
                mode = GameScreenMode.STORAGE,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Storage,
                activeStorageId = structureId,
                activeCorpseId = null,
                activeWorldContainerId = null,
                activeStorageTitle = "CAJA DE BASE",
                activeCorpseExpiresAtMs = 0L,
                storageSlots = snapshot
            )
        }
    }

    override fun onOpenCorpseBackpack(corpseId: String, isNpcExplorer: Boolean) {
        if (_uiState.value.mode != GameScreenMode.PLAYING) return
        if (isNpcExplorer) {
            val lvl = chunkManager.currentLevel
            val slots = mapManager.getWorldContainerSlots(lvl, corpseId)
                ?: InventoryState.emptySlotList(STORAGE_CRATE_SLOTS)
            val vState = if (slots.none { it.item != null }) 2 else 1
            chunkManager.setContainerVisualStateById(lvl, corpseId, vState)
            syncContainerVisualState(lvl, corpseId, vState)
            audioEngine.triggerDoorSound()
            buildMode.exit()
            chalkMode.exit()
            notePlacementMode.exit()
            pauseSimulation()
            audioEngine.isPaused = true
            _uiState.update {
                it.copy(
                    mode = GameScreenMode.STORAGE,
                    previousMode = GameScreenMode.PLAYING,
                    activeOverlay = ActiveOverlay.Storage,
                    activeStorageId = null,
                    activeCorpseId = null,
                    activeWorldContainerId = corpseId,
                    activeStorageTitle = "MOCHILA DE EXPLORADOR",
                    activeCorpseExpiresAtMs = 0L,
                    storageSlots = slots
                )
            }
            return
        }
        val record = mapManager.getCorpse(chunkManager.currentLevel, corpseId)
        if (record == null || record.expiresAtMs <= System.currentTimeMillis()) {
            chunkManager.removeCorpse(chunkManager.currentLevel, corpseId)
            showToast("La mochila ya desapareció")
            return
        }
        val cState = if (record.slots.none { it.item != null }) 2 else 1
        chunkManager.setContainerVisualStateById(chunkManager.currentLevel, corpseId, cState)
        syncContainerVisualState(chunkManager.currentLevel, corpseId, cState)
        buildMode.exit()
        chalkMode.exit()
        notePlacementMode.exit()
        pauseSimulation()
        audioEngine.isPaused = true
        _uiState.update {
            it.copy(
                mode = GameScreenMode.STORAGE,
                previousMode = GameScreenMode.PLAYING,
                activeOverlay = ActiveOverlay.Storage,
                activeStorageId = null,
                activeCorpseId = corpseId,
                activeWorldContainerId = null,
                activeStorageTitle = "MOCHILA DEL CADÁVER",
                activeCorpseExpiresAtMs = record.expiresAtMs,
                storageSlots = record.slots.toList()
            )
        }
    }

    override fun onOpenCrtDesk() {
        viewModelScope.launch(Dispatchers.Main) { openCrtTerminal() }
    }

    override fun onPickupItem(
        item: ItemType,
        count: Int,
        batteryPct: Float?,
        vhsTapeId: Int,
        label: String,
        dropId: String?
    ) {
        _uiState.update { state ->
            val nextInv = if (item == ItemType.VHS_TAPE && vhsTapeId >= 0) {
                state.inventory.addVhsTape(vhsTapeId)
            } else {
                state.inventory.addItem(
                    type = item,
                    amount = count.coerceAtLeast(1),
                    batteryPct = batteryPct,
                    preferBackpack = false
                )
            }
            val qtyPrefix = if (count > 1) "+$count " else "+1 "
            state.copy(
                inventory = nextInv,
                hasUnsavedChanges = true,
                toastMessage = if (item == ItemType.VHS_TAPE) {
                    "Cinta VHS recogida — Reprodúcela en el CRT"
                } else {
                    "$qtyPrefix${item.displayName}"
                }
            )
        }
        syncLocalHeldItem()
        clearToastAfterDelay()
    }

    override fun onFlashlightBatteryChanged(newBatteryPct: Float) {
        _uiState.update { state ->
            val activeIdx = state.inventory.selectedHotbarIndex
            val active = state.inventory.slotAt(activeIdx)?.item
            if (active != null && active.type == ItemType.FLASHLIGHT) {
                state.copy(inventory = state.inventory.updateSlotBattery(activeIdx, newBatteryPct))
            } else {
                state
            }
        }
    }

    override fun onExtinguisherChargeChanged(newChargePct: Float) {
        _uiState.update { state ->
            val activeIdx = state.inventory.selectedHotbarIndex
            val active = state.inventory.slotAt(activeIdx)?.item
            if (active != null && active.type == ItemType.EXTINGUISHER) {
                state.copy(
                    inventory = state.inventory.updateSlotBattery(activeIdx, newChargePct),
                    hasUnsavedChanges = true
                )
            } else {
                state
            }
        }
    }

    override fun onExtinguisherDepleted() {
        _uiState.update { state ->
            val activeIdx = state.inventory.selectedHotbarIndex
            val active = state.inventory.slotAt(activeIdx)?.item
            if (active != null && active.type == ItemType.EXTINGUISHER) {
                state.copy(
                    inventory = state.inventory.consumeFromSlot(activeIdx, 1),
                    hasUnsavedChanges = true,
                    toastMessage = "Extintor agotado"
                )
            } else {
                state
            }
        }
        syncLocalHeldItem()
        clearToastAfterDelay()
    }

    override fun getChalkTapeCount(): Int = _uiState.value.inventory.itemCount(ItemType.CHALK_TAPE)
    override fun getNoteItemCount(): Int = _uiState.value.inventory.itemCount(ItemType.NOTE_ITEM)
    override fun getPlayerAuthorTag(): String {
        val acctName = _uiState.value.account.displayName.trim()
        return if (acctName.isNotBlank()) acctName.take(20) else "EXPLORADOR"
    }

    override fun onReadWorldNote(note: com.backrooms.vhs.game.WorldNote) {
        val lvl = LevelType.entries.firstOrNull { it.id == note.levelId } ?: chunkManager.currentLevel
        mapManager.markNoteDiscovered(lvl, note)
        refreshMapSnapshot(lvl)
        _uiState.update {
            it.copy(
                activeReadingNote = note,
                noteComposerOpen = false
            )
        }
    }

    override fun onWorldNotePlacedSync(note: com.backrooms.vhs.game.WorldNote) {
        val lvl = LevelType.entries.firstOrNull { it.id == note.levelId } ?: chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastNotePlaced(lvl, note)
        }
        val p = org.json.JSONObject()
            .put("id", note.id)
            .put("levelId", note.levelId)
            .put("floor", note.floor)
            .put("x", note.x.toDouble()).put("y", note.y.toDouble()).put("z", note.z.toDouble())
            .put("nx", note.nx.toDouble()).put("ny", note.ny.toDouble()).put("nz", note.nz.toDouble())
            .put("rotDeg", note.rotDeg.toDouble())
            .put("text", note.text)
            .put("authorTag", note.authorTag)
            .put("isLore", note.isLore)
            .put("createdAt", note.createdAt)
        multiplayer.notifyWorldEvent("note_placed", lvl, p.toString())
        _uiState.update { it.copy(hasUnsavedChanges = true) }
        refreshMapSnapshot(lvl)
        saveOnlineMapNow()
    }

    override fun onCorpsesExpired(expiredIds: List<String>) {
        if (expiredIds.isEmpty()) return
        val activeCorpse = _uiState.value.activeCorpseId
        if (activeCorpse != null && expiredIds.contains(activeCorpse)) {
            viewModelScope.launch(Dispatchers.Main) {
                closeOverlay()
                showToast("El cadáver y su mochila desaparecieron (5 min)")
            }
        }
        refreshMapSnapshot(chunkManager.currentLevel)
    }

    override fun onConsumeHotbarItem(item: ItemType): Boolean {
        val state = _uiState.value
        if (state.inventory.itemCount(item) <= 0) return false
        _uiState.update {
            it.copy(
                inventory = it.inventory.consumeItem(item, 1),
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
        return true
    }

    override fun onNoClipRelicExamined() {
        _uiState.update { state ->
            state.copy(
                inventory = state.inventory.addItem(ItemType.OLD_CELL, 2, preferBackpack = false),
                hasUnsavedChanges = true,
                toastMessage = "Anomalía examinada: +2 Celda vieja (estática VHS)"
            )
        }
        syncLocalHeldItem()
        clearToastAfterDelay()
    }

    override fun onInteractNpc(npc: com.backrooms.vhs.world.Level1Npc) {
        val now = System.currentTimeMillis()
        val readyAt = npcCooldowns[npc.id] ?: 0L
        val remainingSec = ((readyAt - now) / 1000L).toInt().coerceAtLeast(0)
        val canClaim = remainingSec == 0

        val nearestStair = chunkManager.findNearestLevel1Stair(npc.floor, npc.x, npc.z)
        val stairHint = if (nearestStair != null) {
            val npcCx = Chunk.worldToChunkCoord(npc.x)
            val npcCz = Chunk.worldToChunkCoord(npc.z)
            val dx = nearestStair.chunkX - npcCx
            val dz = nearestStair.chunkZ - npcCz
            val chunkDist = kotlin.math.hypot(dx.toDouble(), dz.toDouble()).toInt()
            val dir = when {
                chunkDist == 0 -> "en este mismo sector"
                else -> {
                    val ns = when {
                        dz < -0.5 -> "Norte"
                        dz > 0.5 -> "Sur"
                        else -> ""
                    }
                    val ew = when {
                        dx > 0.5 -> "Este"
                        dx < -0.5 -> "Oeste"
                        else -> ""
                    }
                    val combined = if (ns.isNotEmpty() && ew.isNotEmpty()) "$ns-$ew" else ns + ew
                    "al $combined (~$chunkDist chunks)"
                }
            }
            val targetFloorLabel = if (nearestStair.toFloor > 0) "+${nearestStair.toFloor}" else "${nearestStair.toFloor}"
            val verb = if (nearestStair.isUp) "sube" else "baja"
            "Escalera $verb al Piso $targetFloorLabel $dir."
        } else {
            "No detecto escaleras activas cerca de este piso."
        }

        val isTrader = npc.role.contains("Comerciante", ignoreCase = true) ||
            npc.id.contains("trader", ignoreCase = true)
        if (isTrader) {
            val outpostKey = npc.id
            val dialogue = "Puesto seguro. Aquí no entra el apagón. Cambia chatarra, cables o cintas por suministros."
            val isOnline = _uiState.value.isCloudOnlineMode
            _uiState.update { st ->
                st.copy(
                    npcDialog = null,
                    tradeUi = TradeUiState(
                        outpostKey = outpostKey,
                        traderName = npc.role,
                        dialogue = dialogue,
                        stairHint = stairHint,
                        stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(outpostKey),
                        playerItemCounts = com.backrooms.vhs.game.TradeSystem.playerCountsMap(st.inventory),
                        statusMessage = "",
                        isOnline = isOnline
                    )
                )
            }
            if (isOnline) {
                cloudOnlineSession.sendTradeStockQuery(outpostKey)
            }
            return
        }

        val dialogue = "Este refugio es estable por ahora. Te marco la salida vertical más cercana si necesitas moverte."

        _uiState.update {
            it.copy(
                tradeUi = null,
                npcDialog = NpcDialogState(
                    npcId = npc.id,
                    role = npc.role,
                    dialogue = dialogue,
                    stairHint = stairHint,
                    canClaimSupplies = canClaim,
                    cooldownText = if (canClaim) "" else "ESPERA ${remainingSec}s"
                )
            )
        }
    }

    fun executeTrade(offer: com.backrooms.vhs.game.TradeOffer) {
        val state = _uiState.value
        val activeTrade = state.tradeUi ?: return
        if (state.isCloudOnlineMode) {
            if (!com.backrooms.vhs.game.TradeSystem.canAfford(state.inventory, offer)) {
                _uiState.update { st ->
                    st.copy(tradeUi = st.tradeUi?.copy(statusMessage = "Materiales insuficientes"))
                }
                return
            }
            _uiState.update { st ->
                st.copy(tradeUi = st.tradeUi?.copy(statusMessage = "Validando trueque en servidor..."))
            }
            cloudOnlineSession.sendTradeRequest(activeTrade.outpostKey, offer.id)
            return
        }
        val result = com.backrooms.vhs.game.TradeSystem.executeLocalTrade(
            outpostId = activeTrade.outpostKey,
            offerId = offer.id,
            inventory = state.inventory
        )
        if (result.ok && result.updatedInventory != null) {
            val nextInv = result.updatedInventory
            _uiState.update { st ->
                st.copy(
                    inventory = nextInv,
                    hasUnsavedChanges = true,
                    tradeUi = st.tradeUi?.copy(
                        stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(activeTrade.outpostKey),
                        playerItemCounts = com.backrooms.vhs.game.TradeSystem.playerCountsMap(nextInv),
                        statusMessage = result.message
                    )
                )
            }
            syncLocalHeldItem()
            audioEngine.triggerTradeSound()
            showToast(result.message)
        } else {
            _uiState.update { st ->
                st.copy(tradeUi = st.tradeUi?.copy(statusMessage = result.message))
            }
        }
    }

    fun dismissTradeOverlay() {
        _uiState.update { it.copy(tradeUi = null) }
    }

    override fun onBarricadeRepairRequested(prop: WorldProp): Boolean {
        if (renderer.isCreativeMode) return true
        val inv = _uiState.value.inventory
        if (inv.itemCount(ItemType.WOOD_PLANK) < 1 || inv.itemCount(ItemType.DUCT_TAPE) < 1) {
            showToast("Necesitas 1× Tabla de madera + 1× Cinta americana")
            return false
        }
        val nextInv = inv
            .consumeItem(ItemType.WOOD_PLANK, 1)
            .consumeItem(ItemType.DUCT_TAPE, 1)
        _uiState.update { it.copy(inventory = nextInv, hasUnsavedChanges = true) }
        syncLocalHeldItem()
        return true
    }

    override fun onBarricadeStateSync(structureId: String, hp: Float, maxHp: Float, destroyed: Boolean) {
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.sendBarricadeState(structureId, hp, maxHp, destroyed)
        }
    }

    fun claimNpcSupplies() {
        val dialog = _uiState.value.npcDialog ?: return
        if (!dialog.canClaimSupplies) return
        val now = System.currentTimeMillis()
        npcCooldowns[dialog.npcId] = now + 90_000L
        renderer.pendingAlmondWaterHeal = true
        renderer.pendingBandageHeal = true
        _uiState.update { state ->
            val inv = state.inventory
                .addItem(ItemType.ALMOND_WATER, 1)
                .addItem(ItemType.BANDAGE, 1)
            state.copy(
                inventory = inv,
                hasUnsavedChanges = true,
                npcDialog = dialog.copy(canClaimSupplies = false, cooldownText = "ESPERA 90s")
            )
        }
        syncLocalHeldItem()
        audioEngine.triggerCraftSound()
        showToast("Curado + 1 Agua de Almendras + 1 Venda")
    }

    fun dismissNpcDialog() {
        _uiState.update { it.copy(npcDialog = null) }
    }

    fun switchLevelFloor(level: LevelType, floor: Int) {
        if (_uiState.value.isCloudOnlineMode) return
        _uiState.update { it.copy(npcDialog = null, tradeUi = null) }
        renderer.requestSwitchLevelFloor = Pair(level, floor)
    }

    fun teleportToNearestStair() {
        if (_uiState.value.isCloudOnlineMode) return
        _uiState.update { it.copy(npcDialog = null, tradeUi = null) }
        renderer.requestTeleportToNearestStair = true
    }

    fun cycleLevel1PowerState() {
        if (_uiState.value.isCloudOnlineMode) return
        renderer.requestCyclePowerState = true
    }

    // --- In-Game Debug Side Panel (strictly disabled in global Online) ---

    private fun isLocalDebugAllowed(): Boolean = !_uiState.value.isCloudOnlineMode && renderer.isCreativeMode

    fun toggleDebugPanel() {
        if (!isLocalDebugAllowed()) {
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(isOpen = false)) }
            return
        }
        _uiState.update { st ->
            val nextOpen = !st.debugPanel.isOpen
            st.copy(
                debugPanel = st.debugPanel.copy(
                    isOpen = nextOpen,
                    entities = if (nextOpen) renderer.getDebugEntitiesSnapshot() else st.debugPanel.entities,
                    canReturnToPrevious = renderer.canReturnToPreviousPosition()
                )
            )
        }
    }

    fun spawnDebugLevel1Entity(kind: com.backrooms.vhs.world.Level1EntityKind) {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            if (chunkManager.currentLevel != LevelType.LEVEL_1) {
                chunkManager.setLevelAndFloor(LevelType.LEVEL_1, 0, null)
                audioEngine.baseHumFreq = LevelType.LEVEL_1.baseHumFreq
                onLevelChanged(LevelType.LEVEL_1)
            }
            val fwdX = kotlin.math.sin(playerState.yawRad)
            val fwdZ = -kotlin.math.cos(playerState.yawRad)
            val tx = playerState.x + fwdX * 7.0f
            val tz = playerState.z + fwdZ * 7.0f
            val (sx, sz) = chunkManager.findSafePositionNear(tx, tz, 0.55f, 1.9f)
            val facePlayerYaw = kotlin.math.atan2(playerState.x - sx, -(playerState.z - sz))
            renderer.level1Entities.spawnDebugEntity(
                kind = kind,
                floor = chunkManager.currentFloor,
                x = sx,
                z = sz,
                facingYawRad = facePlayerYaw
            )
            val snap = renderer.getDebugEntitiesSnapshot()
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(entities = snap, statusNote = "${kind.displayName} invocado")) }
            showToast("Debug: ${kind.displayName} invocado")
        }
    }

    fun spawnDebugOutpost() {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            if (chunkManager.currentLevel != LevelType.LEVEL_1) {
                chunkManager.setLevelAndFloor(LevelType.LEVEL_1, 0, null)
                audioEngine.baseHumFreq = LevelType.LEVEL_1.baseHumFreq
                onLevelChanged(LevelType.LEVEL_1)
            }
            val npc = chunkManager.spawnDebugTraderOutpostNear(playerState.x, playerState.z, playerState.yawRad)
            val msg = if (npc != null) "Puesto Comerciante invocado frente a ti" else "No se pudo colocar puesto aquí"
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(statusNote = msg)) }
            showToast(msg)
        }
    }

    fun toggleDebugFreezeAi() {
        if (!isLocalDebugAllowed()) return
        val next = !_uiState.value.debugPanel.freezeAi
        renderer.level1Entities.freezeAi = next
        _uiState.update { it.copy(debugPanel = it.debugPanel.copy(freezeAi = next, statusNote = if (next) "IA congelada" else "IA activa")) }
    }

    fun toggleDebugGhostImmortal() {
        if (!isLocalDebugAllowed()) return
        val next = !_uiState.value.debugPanel.ghostImmortal
        renderer.level1Entities.ghostImmortal = next
        _uiState.update { it.copy(debugPanel = it.debugPanel.copy(ghostImmortal = next, statusNote = if (next) "Modo Fantasma ON" else "Modo Fantasma OFF")) }
    }

    fun bringDebugEntity(entityId: String) {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            val fwdX = kotlin.math.sin(playerState.yawRad)
            val fwdZ = -kotlin.math.cos(playerState.yawRad)
            val (sx, sz) = chunkManager.findSafePositionNear(playerState.x + fwdX * 6.0f, playerState.z + fwdZ * 6.0f, 0.55f, 1.9f)
            val yaw = kotlin.math.atan2(playerState.x - sx, -(playerState.z - sz))
            if (howlerAI.active && howlerAI.id == entityId) {
                howlerAI.x = sx; howlerAI.z = sz; howlerAI.yawRad = yaw
            } else {
                renderer.level1Entities.bringEntityHere(entityId, sx, sz, chunkManager.currentFloor, yaw)
            }
            val snap = renderer.getDebugEntitiesSnapshot()
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(entities = snap, statusNote = "Entidad traída frente a ti")) }
        }
    }

    fun forceDebugEntityState(entityId: String, stateCmd: String) {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            if (howlerAI.active && howlerAI.id == entityId) {
                when (stateCmd.uppercase()) {
                    "PATROL", "IDLE" -> howlerAI.state = com.backrooms.vhs.game.HowlerState.PATROL
                    "INVESTIGATE" -> howlerAI.state = com.backrooms.vhs.game.HowlerState.INVESTIGATE_NOISE
                    "CHASE" -> howlerAI.state = com.backrooms.vhs.game.HowlerState.CHASE
                    "BLINDED" -> howlerAI.applyExtinguisherBlind(com.backrooms.vhs.game.HOWLER_CONFIG.BLIND_DURATION_SEC)
                }
            } else {
                renderer.level1Entities.forceEntityState(entityId, stateCmd)
            }
            val snap = renderer.getDebugEntitiesSnapshot()
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(entities = snap, statusNote = "Estado → $stateCmd")) }
        }
    }

    fun removeDebugEntity(entityId: String) {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            if (howlerAI.active && howlerAI.id == entityId) {
                howlerAI.resetAll()
            } else {
                renderer.level1Entities.removeEntity(entityId)
            }
            val snap = renderer.getDebugEntitiesSnapshot()
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(entities = snap, statusNote = "Entidad eliminada")) }
        }
    }

    fun clearDebugEntities() {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            if (howlerAI.isDebugSpawned) howlerAI.resetAll()
            val removed = renderer.level1Entities.clearDebugEntities()
            val snap = renderer.getDebugEntitiesSnapshot()
            _uiState.update { it.copy(debugPanel = it.debugPanel.copy(entities = snap, statusNote = "$removed entidad(es) debug limpiadas")) }
        }
    }

    fun selectDebugTeleportGroup(group: com.backrooms.vhs.world.TeleportGroup) {
        if (!isLocalDebugAllowed()) return
        val firstCat = com.backrooms.vhs.world.TeleportCategory.entries.first { it.group == group }
        _uiState.update {
            it.copy(
                debugPanel = it.debugPanel.copy(
                    selectedTeleportGroup = group,
                    selectedTeleportCategory = firstCat
                )
            )
        }
        selectDebugTeleportCategory(firstCat)
    }

    fun selectDebugTeleportCategory(category: com.backrooms.vhs.world.TeleportCategory) {
        if (!isLocalDebugAllowed()) return
        _uiState.update {
            it.copy(
                debugPanel = it.debugPanel.copy(
                    selectedTeleportGroup = category.group,
                    selectedTeleportCategory = category,
                    searchingTeleport = true,
                    teleportResults = emptyList(),
                    selectedResultIndex = 0,
                    statusNote = "Buscando ${category.label}..."
                )
            )
        }
        viewModelScope.launch {
            val found = com.backrooms.vhs.world.DebugTeleportFinder.findTargets(
                category = category,
                currentLevel = chunkManager.currentLevel,
                currentFloor = chunkManager.currentFloor,
                playerX = playerState.x,
                playerZ = playerState.z,
                chunkManager = chunkManager,
                mapManager = mapManager
            )
            _uiState.update { st ->
                if (st.debugPanel.selectedTeleportCategory != category) {
                    st
                } else {
                    st.copy(
                        debugPanel = st.debugPanel.copy(
                            searchingTeleport = false,
                            teleportResults = found,
                            selectedResultIndex = 0,
                            statusNote = if (found.isEmpty()) "Sin resultados cercanos para ${category.label}" else "${found.size} destino(s) encontrado(s)"
                        )
                    )
                }
            }
        }
    }

    fun stepDebugTeleportResult(delta: Int) {
        if (!isLocalDebugAllowed()) return
        _uiState.update { st ->
            val list = st.debugPanel.teleportResults
            if (list.isEmpty()) return@update st
            val nextIdx = (st.debugPanel.selectedResultIndex + delta).mod(list.size)
            st.copy(debugPanel = st.debugPanel.copy(selectedResultIndex = nextIdx))
        }
    }

    fun teleportToSelectedDebugTarget() {
        if (!isLocalDebugAllowed()) return
        val panel = _uiState.value.debugPanel
        val target = panel.teleportResults.getOrNull(panel.selectedResultIndex) ?: return
        _uiState.update { it.copy(npcDialog = null, tradeUi = null) }
        renderer.teleportToDebugTarget(target) { msg ->
            _uiState.update {
                it.copy(
                    debugPanel = it.debugPanel.copy(
                        canReturnToPrevious = renderer.canReturnToPreviousPosition(),
                        statusNote = msg
                    )
                )
            }
        }
    }

    fun teleportToManualChunk(floor: Int, cx: Int, cz: Int) {
        if (!isLocalDebugAllowed()) return
        _uiState.update { it.copy(npcDialog = null, tradeUi = null) }
        renderer.teleportToManualChunk(floor, cx, cz)
        _uiState.update { it.copy(debugPanel = it.debugPanel.copy(canReturnToPrevious = true)) }
    }

    fun returnToPreviousDebugPosition() {
        if (!isLocalDebugAllowed()) return
        renderer.returnToPreviousDebugPosition()
        _uiState.update { it.copy(debugPanel = it.debugPanel.copy(canReturnToPrevious = renderer.canReturnToPreviousPosition())) }
    }

    fun forceLevel1PowerState(state: com.backrooms.vhs.world.Level1PowerState) {
        if (!isLocalDebugAllowed()) return
        renderer.enqueueGlAction {
            val prev = chunkManager.powerState
            chunkManager.setPowerState(state, playerState.x, playerState.z)
            audioEngine.triggerPowerTransition(state.ordinal)
            if (prev == com.backrooms.vhs.world.Level1PowerState.BLACKOUT && state == com.backrooms.vhs.world.Level1PowerState.LIGHT_ON) {
                com.backrooms.vhs.game.TradeSystem.forceRestockAll()
            }
            showToast("Energía Nivel 1 → ${state.label}")
        }
    }

    fun restockAllTraders() {
        if (!isLocalDebugAllowed()) return
        com.backrooms.vhs.game.TradeSystem.forceRestockAll()
        _uiState.update { st ->
            st.copy(
                tradeUi = st.tradeUi?.let { t ->
                    t.copy(stockByOfferId = com.backrooms.vhs.game.TradeSystem.getStockSnapshot(t.outpostKey))
                },
                debugPanel = st.debugPanel.copy(statusNote = "Comerciantes reabastecidos")
            )
        }
        showToast("Stock de todos los comerciantes reabastecido")
    }

    override fun onToast(message: String) {
        showToast(message)
    }

    private fun dropPlayerCorpseAndClearInventory(
        deathX: Float,
        deathY: Float,
        deathZ: Float,
        deathYawRad: Float,
        level: LevelType,
        floor: Int
    ): Boolean {
        val state = _uiState.value
        val activeIdx = state.inventory.selectedHotbarIndex
        val syncedInv = if (state.inventory.slotAt(activeIdx)?.item?.type == ItemType.FLASHLIGHT) {
            state.inventory.updateSlotBattery(activeIdx, playerState.battery)
        } else {
            state.inventory
        }
        val allSlots = syncedInv.slots
        val hasAnyItem = allSlots.any { it.item != null }
        if (hasAnyItem) {
            chunkManager.spawnCorpseAndBackpack(
                x = deathX,
                y = deathY,
                z = deathZ,
                yawRad = deathYawRad,
                slots = allSlots
            )
        }
        // Respawn bug fix: clear all 20 slots cleanly without re-granting starter flashlight
        _uiState.update {
            it.copy(
                inventory = syncedInv.clearAllSlots(),
                hasUnsavedChanges = true
            )
        }
        syncLocalHeldItem()
        return hasAnyItem
    }

    override fun onPlayerCaught(
        deathX: Float,
        deathY: Float,
        deathZ: Float,
        deathYawRad: Float,
        level: LevelType,
        floor: Int
    ) {
        buildMode.exit()
        val dropped = dropPlayerCorpseAndClearInventory(deathX, deathY, deathZ, deathYawRad, level, floor)
        _uiState.update {
            it.copy(
                hasUnsavedChanges = true,
                toastMessage = if (dropped) {
                    "Te atrapó — Tu cadáver y mochila quedan 5 min en el lugar."
                } else {
                    "Te atrapó — Reapareciste en base."
                }
            )
        }
        refreshMapSnapshot(level)
        clearToastAfterDelay()
    }

    override fun onPlayerDied(
        timeSec: Int,
        level: LevelType,
        deathX: Float,
        deathY: Float,
        deathZ: Float,
        deathYawRad: Float,
        floor: Int
    ) {
        if (renderer.isCreativeMode) return
        buildMode.exit()
        dropPlayerCorpseAndClearInventory(deathX, deathY, deathZ, deathYawRad, level, floor)
        viewModelScope.launch { prefsRepo.recordRun(timeSec, level.id) }
        _uiState.update {
            it.copy(
                mode = GameScreenMode.GAME_OVER,
                lastRunTimeSec = timeSec,
                lastRunLevel = level,
                toastMessage = null
            )
        }
    }

    override fun onLevelChanged(level: LevelType) {
        buildMode.exit()
        _uiState.update { it.copy(npcDialog = null) }
        lastObservedMapVersion = -1
        lastObservedLevel = level
        refreshMapSnapshot(level)
        multiplayer.notifyLevelChanged(level)
        if (_uiState.value.isCloudOnlineMode) {
            val cx = kotlin.math.floor(playerState.x / Chunk.CHUNK_WORLD_SIZE).toInt()
            val cz = kotlin.math.floor(playerState.z / Chunk.CHUNK_WORLD_SIZE).toInt()
            syncCloudChunksAround(level, cx, cz, forceRefresh = false)
            reconnectCloudSectorIfNeeded(level, cx, cz)
        }
        if (!renderer.isCreativeMode) {
            viewModelScope.launch { prefsRepo.recordRun(playerState.elapsedTimeSec.toInt(), level.id) }
        }
        showToast("${level.displayName}: ${level.subtitle}")
    }

    override fun hasCrowbar(): Boolean = renderer.isCreativeMode || _uiState.value.inventory.hasCrowbar

    override fun canPlaceStructure(type: PropType): Boolean {
        if (renderer.isCreativeMode) return true
        val item = BuildModeManager.propToItemType(type) ?: return false
        return _uiState.value.inventory.itemCount(item) > 0
    }

    override fun onDoorToggledSync(doorId: String, level: LevelType, isOpen: Boolean) {
        multiplayer.notifyDoorToggled(doorId, level, isOpen)
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastDoorState(level, doorId, isOpen)
            val cx = kotlin.math.floor(playerState.x / Chunk.CHUNK_WORLD_SIZE).toInt()
            val cz = kotlin.math.floor(playerState.z / Chunk.CHUNK_WORLD_SIZE).toInt()
            viewModelScope.launch(Dispatchers.IO) {
                val sess = authManager.ensureGuestSession().getOrNull() ?: return@launch
                worldSyncClient.saveDoorState(sess.token, level.id.toString(), cx, cz, doorId, isOpen)
            }
        }
    }

    override fun onFlareThrownSync(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float) {
        val lvl = chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastFlareThrown(lvl, x, y, z, vx, vy, vz, lifeLeft)
        }
        val p = org.json.JSONObject()
            .put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())
            .put("vx", vx.toDouble()).put("vy", vy.toDouble()).put("vz", vz.toDouble())
            .put("life", lifeLeft.toDouble())
        multiplayer.notifyWorldEvent("flare", lvl, p.toString())
    }

    override fun onCanThrownSync(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float) {
        val lvl = chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastCanThrown(lvl, x, y, z, vx, vy, vz)
        }
        val p = org.json.JSONObject()
            .put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())
            .put("vx", vx.toDouble()).put("vy", vy.toDouble()).put("vz", vz.toDouble())
        multiplayer.notifyWorldEvent("can", lvl, p.toString())
    }

    override fun onExtinguisherUsedSync(ox: Float, oy: Float, oz: Float, fx: Float, fz: Float, blindEntity: Boolean) {
        val lvl = chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastExtinguisherUsed(lvl, ox, oy, oz, fx, fz, blindEntity)
        }
        val p = org.json.JSONObject()
            .put("ox", ox.toDouble()).put("oy", oy.toDouble()).put("oz", oz.toDouble())
            .put("fx", fx.toDouble()).put("fz", fz.toDouble())
            .put("blind", blindEntity)
        multiplayer.notifyWorldEvent("smoke", lvl, p.toString())
    }

    override fun onChalkPlacedSync(mark: com.backrooms.vhs.game.ChalkMark) {
        val lvl = chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastChalkPlaced(lvl, mark)
        }
        val p = org.json.JSONObject()
            .put("id", mark.id)
            .put("x", mark.x.toDouble()).put("y", mark.y.toDouble()).put("z", mark.z.toDouble())
            .put("yaw", mark.yawRad.toDouble())
            .put("onWall", mark.onWall)
            .put("floor", mark.floor)
            .put("nx", mark.nx.toDouble()).put("ny", mark.ny.toDouble()).put("nz", mark.nz.toDouble())
            .put("rotDeg", mark.rotDeg.toDouble())
            .put("stickerId", mark.stickerId)
            .put("colorId", mark.colorId)
            .put("text", mark.text.take(22))
        multiplayer.notifyWorldEvent("chalk", lvl, p.toString())
        refreshMapSnapshot(lvl)
        saveOnlineMapNow()
    }

    override fun onEntityBlindedSync(durationSec: Float) {
        val lvl = chunkManager.currentLevel
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastEntityBlind(lvl, durationSec)
        }
        val p = org.json.JSONObject().put("dur", durationSec.toDouble())
        multiplayer.notifyWorldEvent("blind", lvl, p.toString())
    }

    override fun onHowlerBlindSync(entityId: String, x: Float, z: Float, dirX: Float, dirZ: Float) {
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.sendEntityBlind(entityId, x, z, dirX, dirZ)
        }
    }

    private fun applyRemoteWorldEventJson(level: LevelType, kind: String, payloadJson: String) {
        try {
            val obj = org.json.JSONObject(payloadJson)
            when (kind) {
                "flare" -> if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteFlare(
                        obj.optDouble("x", 0.0).toFloat(),
                        obj.optDouble("y", 1.0).toFloat(),
                        obj.optDouble("z", 0.0).toFloat(),
                        obj.optDouble("vx", 0.0).toFloat(),
                        obj.optDouble("vy", 0.0).toFloat(),
                        obj.optDouble("vz", 0.0).toFloat(),
                        obj.optDouble("life", 28.0).toFloat()
                    )
                }
                "can" -> if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteCan(
                        obj.optDouble("x", 0.0).toFloat(),
                        obj.optDouble("y", 1.0).toFloat(),
                        obj.optDouble("z", 0.0).toFloat(),
                        obj.optDouble("vx", 0.0).toFloat(),
                        obj.optDouble("vy", 0.0).toFloat(),
                        obj.optDouble("vz", 0.0).toFloat()
                    )
                }
                "smoke" -> if (chunkManager.currentLevel == level) {
                    renderer.spawnRemoteExtinguisher(
                        obj.optDouble("ox", 0.0).toFloat(),
                        obj.optDouble("oy", 1.0).toFloat(),
                        obj.optDouble("oz", 0.0).toFloat(),
                        obj.optDouble("fx", 0.0).toFloat(),
                        obj.optDouble("fz", -1.0).toFloat()
                    )
                    if (obj.optBoolean("blind", false) && renderer.isEntityAuthoritative) {
                        renderer.triggerRemoteEntityBlind(5.5f)
                    }
                }
                "chalk" -> {
                    val id = obj.optString("id")
                    if (id.isNotBlank()) {
                        val onWall = obj.optBoolean("onWall", false)
                        val yaw = obj.optDouble("yaw", 0.0).toFloat()
                        val nx = if (obj.has("nx")) obj.optDouble("nx", 0.0).toFloat() else if (onWall) kotlin.math.sin(yaw) else 0f
                        val ny = if (obj.has("ny")) obj.optDouble("ny", if (onWall) 0.0 else 1.0).toFloat() else if (onWall) 0f else 1f
                        val nz = if (obj.has("nz")) obj.optDouble("nz", 0.0).toFloat() else if (onWall) kotlin.math.cos(yaw) else 0f
                        chunkManager.applyRemoteChalkMark(
                            level = level,
                            id = id,
                            x = obj.optDouble("x", 0.0).toFloat(),
                            y = obj.optDouble("y", 0.04).toFloat(),
                            z = obj.optDouble("z", 0.0).toFloat(),
                            yawRad = yaw,
                            onWall = onWall,
                            floor = obj.optInt("floor", 0),
                            nx = nx,
                            ny = ny,
                            nz = nz,
                            rotDeg = obj.optDouble("rotDeg", Math.toDegrees(yaw.toDouble())).toFloat(),
                            stickerId = obj.optString("stickerId", com.backrooms.vhs.game.ChalkStickerKind.ARROW.id),
                            colorId = obj.optString("colorId", com.backrooms.vhs.game.ChalkColorKind.YELLOW.id),
                            text = obj.optString("text", "").take(22)
                        )
                        refreshMapSnapshot(level)
                    }
                }
                "note_placed" -> {
                    val id = obj.optString("id")
                    val text = com.backrooms.vhs.game.NoteSanitizer.sanitize(obj.optString("text", ""))
                    if (id.isNotBlank() && text.isNotBlank()) {
                        chunkManager.applyRemoteWorldNote(
                            level = level,
                            note = com.backrooms.vhs.game.WorldNote(
                                id = id,
                                levelId = level.id,
                                floor = obj.optInt("floor", 0),
                                x = obj.optDouble("x", 0.0).toFloat(),
                                y = obj.optDouble("y", 0.02).toFloat(),
                                z = obj.optDouble("z", 0.0).toFloat(),
                                nx = obj.optDouble("nx", 0.0).toFloat(),
                                ny = obj.optDouble("ny", 1.0).toFloat(),
                                nz = obj.optDouble("nz", 0.0).toFloat(),
                                rotDeg = obj.optDouble("rotDeg", 0.0).toFloat(),
                                text = text,
                                authorTag = obj.optString("authorTag", "").take(20),
                                isLore = obj.optBoolean("isLore", false),
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                            )
                        )
                        refreshMapSnapshot(level)
                    }
                }
                "note_removed" -> {
                    val id = obj.optString("id")
                    if (id.isNotBlank()) {
                        chunkManager.removePlayerNote(level, id)
                        if (_uiState.value.activeReadingNote?.id == id) {
                            _uiState.update { it.copy(activeReadingNote = null) }
                        }
                        refreshMapSnapshot(level)
                    }
                }
                "blind" -> if (chunkManager.currentLevel == level && renderer.isEntityAuthoritative) {
                    renderer.triggerRemoteEntityBlind(obj.optDouble("dur", 5.5).toFloat())
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onStructurePlacedSync(record: PlacedStructureRecord) {
        multiplayer.notifyStructurePlaced(
            NetStructureRecord(record.id, record.level.id, record.type, record.x, record.z, record.alongX, record.rotYDeg)
        )
        if (_uiState.value.isCloudOnlineMode && !renderer.isCreativeMode) {
            val item = BuildModeManager.propToItemType(record.type) ?: return
            val cx = kotlin.math.floor(record.x / Chunk.CHUNK_WORLD_SIZE).toInt()
            val cz = kotlin.math.floor(record.z / Chunk.CHUNK_WORLD_SIZE).toInt()
            cloudStructureCoords[record.id] = cx to cz
            if (record.type == PropType.COT_BED) {
                val (safeRx, safeRz) = chunkManager.findSafePositionNear(record.x, record.z, playerState.radius, playerState.height)
                playerState.respawnX = safeRx
                playerState.respawnZ = safeRz
                saveCloudPlayerState(showToastOnDone = false)
            }
            viewModelScope.launch {
                cloudActionMutex.withLock {
                    val sess = authManager.ensureGuestSession().getOrNull() ?: return@withLock
                    val res = worldSyncClient.executeInventoryAction(
                        token = sess.token,
                        intent = InventoryActionIntent.BuildStructure(
                            level = record.level.id.toString(),
                            expectedVersion = cloudInventoryVersion,
                            chunkX = cx,
                            chunkZ = cz,
                            structureId = record.id,
                            structureType = item.name,
                            x = record.x,
                            y = 0f,
                            z = record.z,
                            rot = record.rotYDeg,
                            consumeMode = "ITEM"
                        )
                    )
                    if (res.ok) {
                        if (item == ItemType.BASE_CRATE) {
                            cloudBoxVersions[record.id] = 1
                        }
                        cloudOnlineSession.broadcastStructurePlaced(record, cx, cz)
                        chunkManager.exportChunkNavGrid(cx, cz)?.let { cloudOnlineSession.sendNavGrid(it, force = true) }
                    }
                    applyCloudActionResult(res)
                }
            }
        }
    }

    override fun onStructureRemovedSync(structureId: String, level: LevelType) {
        multiplayer.notifyStructureRemoved(structureId, level)
        if (_uiState.value.isCloudOnlineMode && !renderer.isCreativeMode) {
            val coords = cloudStructureCoords.remove(structureId)
                ?: mapManager.getStructures(level).firstOrNull { it.id == structureId }?.let {
                    kotlin.math.floor(it.x / Chunk.CHUNK_WORLD_SIZE).toInt() to
                        kotlin.math.floor(it.z / Chunk.CHUNK_WORLD_SIZE).toInt()
                }
                ?: (kotlin.math.floor(playerState.x / Chunk.CHUNK_WORLD_SIZE).toInt() to
                    kotlin.math.floor(playerState.z / Chunk.CHUNK_WORLD_SIZE).toInt())
            viewModelScope.launch {
                cloudActionMutex.withLock {
                    val sess = authManager.ensureGuestSession().getOrNull() ?: return@withLock
                    val res = worldSyncClient.executeInventoryAction(
                        token = sess.token,
                        intent = InventoryActionIntent.DismantleStructure(
                            level = level.id.toString(),
                            expectedVersion = cloudInventoryVersion,
                            chunkX = coords.first,
                            chunkZ = coords.second,
                            structureId = structureId
                        )
                    )
                    if (res.ok) {
                        cloudOnlineSession.broadcastStructureRemoved(level, structureId)
                        chunkManager.exportChunkNavGrid(coords.first, coords.second)?.let { cloudOnlineSession.sendNavGrid(it, force = true) }
                    }
                    applyCloudActionResult(res)
                }
            }
        }
    }

    private fun uploadCloudNavGridsAround(worldX: Float, worldZ: Float, force: Boolean) {
        if (!_uiState.value.isCloudOnlineMode || !cloudOnlineSession.isServerAuthoritative) return
        val baseCx = Chunk.worldToChunkCoord(worldX)
        val baseCz = Chunk.worldToChunkCoord(worldZ)
        for (dx in -1..1) {
            for (dz in -1..1) {
                chunkManager.exportChunkNavGrid(baseCx + dx, baseCz + dz)?.let {
                    cloudOnlineSession.sendNavGrid(it, force = force)
                }
            }
        }
    }

    override fun onContainerLootedSync(containerId: String, level: LevelType) {
        multiplayer.notifyContainerLooted(containerId, level)
    }

    private fun syncContainerVisualState(level: LevelType, containerId: String, state: Int) {
        multiplayer.notifyContainerState(containerId, level, state)
        if (state == 2) {
            multiplayer.notifyContainerLooted(containerId, level)
        }
        if (_uiState.value.isCloudOnlineMode) {
            cloudOnlineSession.broadcastContainerState(level, containerId, state)
        }
    }

    private fun pauseSimulation() {
        renderer.isPaused = true
        renderer.isHoldingDismantle = false
        renderer.isHoldingSprint = false
        renderer.isHoldingExtinguisher = false
        renderer.moveInputX = 0f
        renderer.moveInputY = 0f
    }

    private fun refreshMapSnapshot(level: LevelType) {
        lastObservedMapVersion = mapManager.mapVersion
        lastObservedLevel = level
        val visited = mapManager.getVisitedSnapshot(level)
        val markers = mapManager.getMarkers(level)
        val stickers = mapManager.getStickers(level)
        val strokes = mapManager.getStrokes(level)
        val canUndo = mapManager.canUndoAnnotation(level)
        _uiState.update {
            it.copy(
                visitedCells = visited,
                mapMarkers = markers,
                mapStickers = stickers,
                mapStrokes = strokes,
                canUndoMapAnnotation = canUndo
            )
        }
    }

    private fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
        clearToastAfterDelay()
    }

    // --- GitHub Releases update checker (zero extra permissions; browser download) ---

    fun saveUpdateRepoAndCheck(rawRepo: String) {
        if (updateChecker.isRepoFixedByBuildConfig()) {
            checkForAppUpdate(silent = false)
            return
        }
        val trimmed = rawRepo.trim()
        if (trimmed.isEmpty()) {
            updateChecker.saveRepo("")
            _uiState.update {
                it.copy(
                    updateState = AppUpdateState(
                        status = UpdateCheckStatus.UNCONFIGURED,
                        repo = "",
                        isRepoFixed = false,
                        errorMessage = "Configura usuario/repositorio de GitHub"
                    )
                )
            }
            return
        }
        val normalized = updateChecker.saveRepo(trimmed)
        if (normalized.isEmpty()) {
            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        status = UpdateCheckStatus.ERROR,
                        errorMessage = "Formato inválido. Usa usuario/repo o URL de GitHub"
                    )
                )
            }
            return
        }
        checkForAppUpdate(repoOverride = normalized, silent = false)
    }

    fun checkForAppUpdate(repoOverride: String? = null, silent: Boolean = false) {
        val repoFixed = updateChecker.isRepoFixedByBuildConfig()
        val targetRepo = if (repoFixed) {
            updateChecker.getBuildConfigRepo()
        } else {
            GitHubUpdateChecker.normalizeRepo(repoOverride ?: updateChecker.getConfiguredRepo()).orEmpty()
        }
        if (targetRepo.isEmpty()) {
            _uiState.update {
                it.copy(
                    updateState = AppUpdateState(
                        status = UpdateCheckStatus.UNCONFIGURED,
                        repo = "",
                        isRepoFixed = false,
                        errorMessage = "Configura usuario/repositorio de GitHub"
                    )
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                updateState = it.updateState.copy(
                    status = UpdateCheckStatus.CHECKING,
                    repo = targetRepo,
                    isRepoFixed = repoFixed,
                    errorMessage = null
                )
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = updateChecker.checkForUpdate(targetRepo)
            _uiState.update { it.copy(updateState = result) }
            if (result.status == UpdateCheckStatus.AVAILABLE && result.latestVersion != null) {
                showToast("Nueva versión disponible: v${result.latestVersion}")
            } else if (!silent && result.status == UpdateCheckStatus.UP_TO_DATE) {
                showToast("Ya tienes la última versión (v${result.currentVersion})")
            } else if (!silent && result.status == UpdateCheckStatus.ERROR && !result.errorMessage.isNullOrBlank()) {
                showToast(result.errorMessage)
            }
        }
    }

    fun openAppUpdateDownload(context: Context) {
        val url = _uiState.value.updateState.downloadUrl
        if (url.isNullOrBlank()) {
            showToast("No hay enlace de descarga disponible")
            return
        }
        val opened = GitHubUpdateChecker.openDownloadInBrowser(context, url)
        if (!opened) {
            showToast("No se pudo abrir el navegador para descargar")
        }
    }

    private fun clearToastAfterDelay() {
        viewModelScope.launch {
            val captured = _uiState.value.toastMessage
            delay(2600L)
            _uiState.update { state ->
                if (state.toastMessage == captured) state.copy(toastMessage = null) else state
            }
        }
    }
}
