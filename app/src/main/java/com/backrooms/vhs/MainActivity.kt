package com.backrooms.vhs

import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.backrooms.vhs.game.ExternalInputController
import com.backrooms.vhs.ui.ActiveGameHud
import com.backrooms.vhs.ui.BackroomsVhsTheme
import com.backrooms.vhs.ui.CraftingOverlay
import com.backrooms.vhs.ui.CrtTerminalOverlay
import com.backrooms.vhs.network.NetworkRole
import com.backrooms.vhs.ui.ExpandedMapOverlay
import com.backrooms.vhs.ui.MultiplayerOverlay
import com.backrooms.vhs.ui.GameOverOverlay
import com.backrooms.vhs.ui.GameScreenMode
import com.backrooms.vhs.ui.GameViewModel
import com.backrooms.vhs.ui.InventoryOverlay
import com.backrooms.vhs.ui.MainMenuOverlay
import com.backrooms.vhs.ui.PauseOverlay
import com.backrooms.vhs.ui.SaveSelectOverlay
import com.backrooms.vhs.ui.SettingsOverlay
import com.backrooms.vhs.ui.SettingsTab
import com.backrooms.vhs.ui.StorageOverlay

class MainActivity : ComponentActivity() {
    private val viewModel: GameViewModel by viewModels()
    private var glSurfaceView: GLSurfaceView? = null
    private var isGlResumed = false
    private lateinit var externalInput: ExternalInputController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        externalInput = ExternalInputController(
            viewModel = viewModel,
            onRequestPointerCapture = { requestPointerCaptureIfSupported() },
            onReleasePointerCapture = { releasePointerCaptureIfSupported() }
        )

        setContent {
            BackroomsVhsTheme {
                BackroomsAppRoot(
                    viewModel = viewModel,
                    externalInput = externalInput,
                    onMouseCaptureRequest = { requestPointerCaptureIfSupported() },
                    onGlViewReady = { view ->
                        glSurfaceView = view
                        attachPointerCaptureListener(view)
                        view.post {
                            if (glSurfaceView === view &&
                                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                                !isGlResumed
                            ) {
                                view.onResume()
                                isGlResumed = true
                            }
                        }
                    }
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::externalInput.isInitialized && externalInput.handleKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::externalInput.isInitialized && externalInput.handleGenericMotionEvent(event)) {
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            releasePointerCaptureIfSupported()
            if (::externalInput.isInitialized) {
                externalInput.resetAllInputs()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        glSurfaceView?.let {
            if (!isGlResumed) {
                it.onResume()
                isGlResumed = true
            }
        }
        viewModel.onHostResume()
    }

    override fun onPause() {
        releasePointerCaptureIfSupported()
        if (::externalInput.isInitialized) {
            externalInput.resetAllInputs()
        }
        viewModel.onHostPause()
        glSurfaceView?.let {
            if (isGlResumed) {
                it.onPause()
                isGlResumed = false
            }
        }
        super.onPause()
    }

    override fun onPointerCaptureChanged(hasCapture: Boolean) {
        super.onPointerCaptureChanged(hasCapture)
        if (::externalInput.isInitialized) {
            externalInput.isPointerCaptured = hasCapture
        }
    }

    private fun attachPointerCaptureListener(view: GLSurfaceView) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setOnCapturedPointerListener { _, event ->
                externalInput.handleCapturedPointerEvent(event)
            }
        }
        view.setOnTouchListener { v, event ->
            if (externalInput.tryCapturePointerOnMouseClick(event)) {
                v.requestFocus()
                true
            } else {
                false
            }
        }
    }

    private fun requestPointerCaptureIfSupported() {
        val view = glSurfaceView ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasWindowFocus()) {
            view.requestFocus()
            view.requestPointerCapture()
            externalInput.isPointerCaptured = view.hasPointerCapture()
        }
    }

    private fun releasePointerCaptureIfSupported() {
        val view = glSurfaceView ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && view.hasPointerCapture()) {
            view.releasePointerCapture()
        }
        if (::externalInput.isInitialized) {
            externalInput.isPointerCaptured = false
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
private fun BackroomsAppRoot(
    viewModel: GameViewModel,
    externalInput: ExternalInputController,
    onMouseCaptureRequest: () -> Unit,
    onGlViewReady: (GLSurfaceView) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val localContext = androidx.compose.ui.platform.LocalContext.current

    val hasInGameModal = uiState.npcDialog != null || uiState.noteComposerOpen || uiState.activeReadingNote != null
    LaunchedEffect(uiState.mode, hasInGameModal) {
        externalInput.syncMode(uiState.mode, hasInGameModal)
    }

    BackHandler(
        enabled = uiState.mode != GameScreenMode.TITLE && uiState.mode != GameScreenMode.GAME_OVER
    ) {
        when (uiState.mode) {
            GameScreenMode.PLAYING -> {
                if (uiState.activeReadingNote != null) {
                    viewModel.closeNoteReader()
                } else if (uiState.noteComposerOpen) {
                    viewModel.closeNoteComposer()
                } else if (uiState.npcDialog != null) {
                    viewModel.dismissNpcDialog()
                } else if (uiState.hud.notePlacement.active) {
                    viewModel.cancelNotePlacement()
                } else if (uiState.hud.chalk.active) {
                    viewModel.cancelChalkMode()
                } else if (uiState.hud.build.active) {
                    viewModel.cancelBuildMode()
                } else {
                    viewModel.openPause()
                }
            }
            GameScreenMode.SAVE_SELECT -> viewModel.exitToMenuWithoutSave()
            GameScreenMode.MULTIPLAYER -> viewModel.closeMultiplayer()
            GameScreenMode.PAUSED,
            GameScreenMode.CRT,
            GameScreenMode.INVENTORY,
            GameScreenMode.CRAFTING,
            GameScreenMode.MAP,
            GameScreenMode.STORAGE,
            GameScreenMode.SETTINGS -> viewModel.closeOverlay()
            else -> Unit
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    preserveEGLContextOnPause = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    setRenderer(viewModel.renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    onGlViewReady(this)
                }
            }
        )

        when (uiState.mode) {
            GameScreenMode.TITLE -> MainMenuOverlay(
                uiState = uiState,
                onContinue = viewModel::continueLastGame,
                onNewGameCreate = viewModel::createAndStartSlot,
                onOpenSaveSelect = viewModel::openSaveSelect,
                onOpenSettings = { viewModel.openSettings(SettingsTab.AUDIO) },
                onOpenAccountSettings = { viewModel.openSettings(SettingsTab.ACCOUNT) },
                onOpenMultiplayer = viewModel::openMultiplayer,
                onOpenAppUpdate = { viewModel.openAppUpdateDownload(localContext) },
                onSeedChanged = viewModel::onSeedInputChanged,
                onRandomSeed = viewModel::randomizeSeedText
            )

            GameScreenMode.SAVE_SELECT -> SaveSelectOverlay(
                slots = uiState.saveSlots,
                seedInput = uiState.seedInput,
                defaultCreative = false,
                onSeedChanged = viewModel::onSeedInputChanged,
                onRandomSeed = viewModel::randomizeSeedText,
                onLoadSlot = viewModel::loadSlotAndPlay,
                onDeleteSlot = viewModel::deleteSlot,
                onCreateSlot = viewModel::createAndStartSlot,
                onBack = viewModel::exitToMenuWithoutSave
            )

            GameScreenMode.PLAYING -> ActiveGameHud(
                uiState = uiState,
                onJoystick = viewModel::setJoystickInput,
                onLookDelta = viewModel::addLookDelta,
                onDismantleHold = viewModel::setDismantling,
                onSprintHold = viewModel::setSprinting,
                onToggleCrouch = viewModel::toggleCrouch,
                onJump = viewModel::requestJump,
                onHotbarSlotTap = viewModel::onHotbarSlotTap,
                onToggleFlashlight = viewModel::toggleFlashlight,
                onRechargeFlashlight = viewModel::rechargeFlashlightFromHand,
                onEquippedItemAction = viewModel::triggerEquippedItemAction,
                onExtinguisherSprayChange = viewModel::setExtinguisherSpraying,
                onSelectChalkSticker = viewModel::selectChalkSticker,
                onSelectChalkColor = viewModel::selectChalkColor,
                onSetChalkCustomText = viewModel::setChalkCustomText,
                onRotateChalk = { viewModel.rotateChalkSticker(45f) },
                onConfirmChalkPlace = viewModel::confirmChalkPlacement,
                onCancelChalk = viewModel::cancelChalkMode,
                onConfirmNoteText = viewModel::confirmNoteComposerText,
                onDismissNoteComposer = viewModel::closeNoteComposer,
                onEditNotePlacementText = viewModel::editNotePlacementText,
                onRotateNotePlacement = { viewModel.rotateNotePlacement(45f) },
                onConfirmNotePlacement = viewModel::confirmNotePlacement,
                onCancelNotePlacement = viewModel::cancelNotePlacement,
                onDismissNoteReader = viewModel::closeNoteReader,
                onRemovePlayerNote = viewModel::removePlayerNote,
                onOpenInventory = viewModel::openInventory,
                onOpenMap = viewModel::openMap,
                onOpenPause = viewModel::openPause,
                onInteractTarget = viewModel::interactWithTarget,
                onBuildRotateLeft = viewModel::rotateBuildLeft,
                onBuildRotateRight = viewModel::rotateBuildRight,
                onBuildToggleSnap = viewModel::toggleBuildSnap,
                onBuildConfirm = viewModel::confirmBuildPlacement,
                onBuildDismantle = viewModel::dismantleTargetedStructure,
                onBuildCancel = viewModel::cancelBuildMode,
                onMicPermissionResult = viewModel::onMicPermissionResult,
                onToggleMic = viewModel::toggleMic,
                onRadioPttChange = viewModel::setRadioPtt,
                onToggleRadioPower = viewModel::toggleRadioPower,
                onTuneRadio = viewModel::tuneRadio,
                onSaveRadioFavorite = viewModel::saveRadioFavorite,
                onApplyRadioFavorite = viewModel::applyRadioFavorite,
                onToggleMutePeer = viewModel::toggleMutePeer,
                onSwitchLevelFloor = viewModel::switchLevelFloor,
                onTeleportToNearestStair = viewModel::teleportToNearestStair,
                onCyclePowerState = viewModel::cycleLevel1PowerState,
                onDebugRemotePlayerChanged = viewModel::updateDebugRemotePlayer,
                onToggleDebugHowler = viewModel::toggleDebugHowler,
                onClaimNpcSupplies = viewModel::claimNpcSupplies,
                onDismissNpcDialog = viewModel::dismissNpcDialog,
                onMouseCaptureRequest = onMouseCaptureRequest
            )

            GameScreenMode.PAUSED -> PauseOverlay(
                slotLabel = uiState.activeSlot?.label ?: "Partida actual",
                hasUnsavedChanges = uiState.hasUnsavedChanges,
                saveStatusText = uiState.saveStatusText,
                onResume = viewModel::closeOverlay,
                onSave = { viewModel.saveCurrentGame() },
                onSaveAndExit = viewModel::saveAndExitToMenu,
                onOpenSettings = { viewModel.openSettings(SettingsTab.AUDIO) },
                onExitToMenuWithoutSave = viewModel::exitToMenuWithoutSave,
                multiplayerBadge = if (uiState.multiplayer.role != NetworkRole.NONE) {
                    val mp = uiState.multiplayer
                    if (mp.role == NetworkRole.HOST) {
                        "HOST · ${mp.roomName} · ${mp.hostIp}:${mp.tcpPort} · CÓD: ${mp.roomCode}"
                    } else {
                        "CONECTADO · ${mp.roomName} (${mp.peerCount}/${mp.maxPlayers})"
                    }
                } else null,
                onLeaveMultiplayer = if (uiState.multiplayer.role != NetworkRole.NONE) {
                    { viewModel.leaveMultiplayerRoom() }
                } else null
            )

            GameScreenMode.CRT -> CrtTerminalOverlay(
                foundTapeIds = uiState.inventory.vhsTapesFound,
                playedTapeIds = uiState.inventory.vhsTapesPlayed,
                exitHint = uiState.crtExitHint,
                entityDistance = uiState.hud.entityDistance,
                entityBlinded = uiState.hud.isEntityBlinded,
                visitedCells = uiState.visitedCells,
                markers = uiState.mapMarkers,
                playerX = uiState.hud.playerX,
                playerZ = uiState.hud.playerZ,
                playerYawRad = uiState.hud.playerYawRad,
                onPlayTape = viewModel::playVhsTape,
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.INVENTORY -> InventoryOverlay(
                inventory = uiState.inventory,
                creativeMode = uiState.settings.creativeMode,
                onOpenCrafting = viewModel::openCrafting,
                onUseSlot = viewModel::useInventorySlot,
                onMoveOrSwap = viewModel::moveInventorySlot,
                onSplitSlot = viewModel::splitInventorySlot,
                onDropSlot = viewModel::dropInventorySlot,
                onAddCreativeItem = viewModel::addCreativeItem,
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.CRAFTING -> CraftingOverlay(
                inventory = uiState.inventory,
                nearCraftingTable = uiState.nearCraftingTable,
                creativeMode = uiState.settings.creativeMode,
                onCraft = viewModel::craft,
                onOpenInventory = viewModel::openInventory,
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.MAP -> ExpandedMapOverlay(
                levelName = uiState.hud.level.displayName,
                visitedCells = uiState.visitedCells,
                markers = uiState.mapMarkers,
                stickers = uiState.mapStickers,
                strokes = uiState.mapStrokes,
                canUndoAnnotation = uiState.canUndoMapAnnotation,
                playerX = uiState.hud.playerX,
                playerZ = uiState.hud.playerZ,
                playerYawRad = uiState.hud.playerYawRad,
                cleanMap = false,
                onAddMarkerHere = viewModel::addMarkerAtPlayer,
                onDeleteMarker = viewModel::deleteMarker,
                onAddSticker = viewModel::addMapSticker,
                onRemoveSticker = viewModel::removeMapSticker,
                onAddStroke = viewModel::addMapStroke,
                onRemoveStroke = viewModel::removeMapStroke,
                onUndoAnnotation = viewModel::undoLastMapAnnotation,
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.STORAGE -> StorageOverlay(
                crateSlots = uiState.storageSlots,
                playerSlots = uiState.inventory.slots,
                containerTitle = uiState.activeStorageTitle,
                isWorldContainer = uiState.activeWorldContainerId != null,
                isCorpseBackpack = uiState.activeCorpseId != null,
                corpseExpiresAtMs = uiState.activeCorpseExpiresAtMs,
                onTransferPlayerToCrate = viewModel::transferPlayerToCrate,
                onTransferCrateToPlayer = viewModel::transferCrateToPlayer,
                onTakeAllFromContainer = if (uiState.activeCorpseId != null || uiState.activeWorldContainerId != null) viewModel::takeAllFromContainer else null,
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.SETTINGS -> SettingsOverlay(
                uiState = uiState,
                onSelectTab = viewModel::selectSettingsTab,
                onAudioChanged = viewModel::updateAudioSettings,
                onSensitivityChanged = viewModel::updateSensitivity,
                onMicSettingsChanged = viewModel::updateMicSettings,
                onMicPermissionResult = viewModel::onMicPermissionResult,
                onStartMicTest = viewModel::startMicTest,
                onStopMicTest = viewModel::stopMicTest,
                onGetMicLevel = viewModel::getMicInputLevel,
                onLinkGoogle = { viewModel.linkAccountWithGoogle(localContext) },
                onSignOutGoogle = { viewModel.signOutGoogle(localContext) },
                onCheckAppUpdate = { viewModel.checkForAppUpdate() },
                onOpenAppUpdate = { viewModel.openAppUpdateDownload(localContext) },
                onClose = viewModel::closeOverlay
            )

            GameScreenMode.MULTIPLAYER -> MultiplayerOverlay(
                mpState = uiState.multiplayer,
                account = uiState.account,
                settings = uiState.settings,
                saveSlots = uiState.saveSlots,
                defaultSeedInput = uiState.seedInput,
                onEnterCloudOnline = viewModel::enterCloudOnlineMode,
                onStartHost = viewModel::hostMultiplayerRoom,
                onStartLanScan = viewModel::scanLanRooms,
                onStopLanScan = viewModel::stopLanScan,
                onJoinLanRoom = viewModel::joinLanRoom,
                onJoinByCode = viewModel::joinRoomByCode,
                onClose = viewModel::closeMultiplayer
            )

            GameScreenMode.GAME_OVER -> GameOverOverlay(
                uiState = uiState,
                onRetrySameSeed = { viewModel.startNewGame(uiState.settings.seed) },
                onRetryNewSeed = { viewModel.startRandomSeedGame() }
            )
        }
    }
}
