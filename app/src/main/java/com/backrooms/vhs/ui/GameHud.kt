package com.backrooms.vhs.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flare
import com.backrooms.vhs.game.ChalkColorKind
import com.backrooms.vhs.game.ChalkStickerKind
import com.backrooms.vhs.game.EntityBehavior
import com.backrooms.vhs.game.HOTBAR_SLOT_COUNT
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.network.UpdateCheckStatus
import com.backrooms.vhs.world.ZoneType
import com.example.R
import java.util.Locale
import kotlin.math.hypot

@Composable
fun TitleOverlay(
    uiState: GameUiState,
    onStart: () -> Unit,
    onSeedChanged: (String) -> Unit,
    onRandomSeed: () -> Unit,
    onCreativeModeChanged: (Boolean) -> Unit,
    onOpenSettings: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(22.dp)
    ) {
        CamcorderBrackets()

        // Top VHS corner readouts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RecIndicator(blinking = true)
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("title_settings_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.title_settings),
                    tint = VhsColors.PhosphorWhite
                )
            }
        }

        // Center-left title & launch controls over live Level 0 camera pan
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .background(VhsColors.PanelBg, RoundedCornerShape(6.dp))
                .border(1.dp, VhsColors.BorderBright, RoundedCornerShape(6.dp))
                .padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "BACKROOMS VHS",
                style = MaterialTheme.typography.displayLarge,
                color = VhsColors.MustardYellow
            )
            Text(
                text = "NIVEL 0 · NIVEL 1 · NIVEL 2 (PROT.)",
                style = MaterialTheme.typography.labelSmall,
                color = VhsColors.MutedText
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isCreative = uiState.settings.creativeMode
                OutlinedButton(
                    onClick = { onCreativeModeChanged(false) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (!isCreative) VhsColors.MustardYellow.copy(alpha = 0.22f) else Color.Transparent,
                        contentColor = if (!isCreative) VhsColors.MustardYellow else VhsColors.MutedText
                    ),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("mode_survival_btn")
                ) {
                    Text("SUPERVIVENCIA", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onCreativeModeChanged(true) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isCreative) VhsColors.GlitchMint.copy(alpha = 0.22f) else Color.Transparent,
                        contentColor = if (isCreative) VhsColors.GlitchMint else VhsColors.MutedText
                    ),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("mode_creative_btn")
                ) {
                    Text("CREATIVO", style = MaterialTheme.typography.labelSmall)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.seedInput,
                    onValueChange = onSeedChanged,
                    label = { Text(stringResource(R.string.title_seed), style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VhsColors.MustardYellow,
                        unfocusedBorderColor = VhsColors.BorderMuted,
                        focusedTextColor = VhsColors.PhosphorWhite,
                        unfocusedTextColor = VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier
                        .width(165.dp)
                        .testTag("seed_input")
                )
                IconButton(
                    onClick = onRandomSeed,
                    modifier = Modifier
                        .background(VhsColors.PanelSolid, RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                        .testTag("random_seed_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Casino,
                        contentDescription = "Semilla aleatoria",
                        tint = VhsColors.MustardYellow
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.MustardYellow,
                        contentColor = VhsColors.BgVoid
                    ),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("start_game_btn")
                ) {
                    Text(
                        text = stringResource(R.string.title_start),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                if (uiState.settings.bestTimeSec > 0) {
                    Column {
                        Text(
                            text = "RÉCORD: ${formatTime(uiState.settings.bestTimeSec.toFloat())}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.GlitchMint
                        )
                        Text(
                            text = "MAX: LEVEL ${uiState.settings.bestLevelId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.MutedText
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActiveGameHud(
    uiState: GameUiState,
    onJoystick: (Float, Float) -> Unit,
    onLookDelta: (Float, Float) -> Unit,
    onDismantleHold: (Boolean) -> Unit,
    onSprintHold: (Boolean) -> Unit,
    onToggleCrouch: () -> Unit,
    onJump: () -> Unit,
    onHotbarSlotTap: (Int) -> Unit,
    onToggleFlashlight: () -> Unit,
    onRechargeFlashlight: () -> Unit = {},
    onEquippedItemAction: () -> Unit = {},
    onExtinguisherSprayChange: (Boolean) -> Unit = {},
    onSelectChalkSticker: (ChalkStickerKind) -> Unit = {},
    onSelectChalkColor: (ChalkColorKind) -> Unit = {},
    onSetChalkCustomText: (String) -> Unit = {},
    onRotateChalk: () -> Unit = {},
    onConfirmChalkPlace: () -> Unit = {},
    onCancelChalk: () -> Unit = {},
    onConfirmNoteText: (String) -> Unit = {},
    onDismissNoteComposer: () -> Unit = {},
    onEditNotePlacementText: () -> Unit = {},
    onRotateNotePlacement: () -> Unit = {},
    onConfirmNotePlacement: () -> Unit = {},
    onCancelNotePlacement: () -> Unit = {},
    onDismissNoteReader: () -> Unit = {},
    onRemovePlayerNote: (com.backrooms.vhs.game.WorldNote) -> Unit = {},
    onOpenInventory: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenPause: () -> Unit,
    onInteractTarget: () -> Unit,
    onBuildRotateLeft: () -> Unit,
    onBuildRotateRight: () -> Unit,
    onBuildToggleSnap: () -> Unit,
    onBuildConfirm: () -> Unit,
    onBuildDismantle: () -> Unit,
    onBuildCancel: () -> Unit,
    onMicPermissionResult: (Boolean) -> Unit = {},
    onToggleMic: () -> Unit = {},
    onRadioPttChange: (Boolean) -> Unit = {},
    onToggleRadioPower: () -> Unit = {},
    onTuneRadio: (com.backrooms.vhs.audio.RadioFrequency) -> Unit = {},
    onSaveRadioFavorite: (Int) -> Unit = {},
    onApplyRadioFavorite: (Int) -> Unit = {},
    onToggleMutePeer: (String) -> Unit = {},
    onSwitchLevelFloor: (com.backrooms.vhs.world.LevelType, Int) -> Unit = { _, _ -> },
    onTeleportToNearestStair: () -> Unit = {},
    onCyclePowerState: () -> Unit = {},
    onDebugRemotePlayerChanged: (Boolean) -> Unit = {},
    onToggleDebugHowler: () -> Unit = {},
    onToggleDebugPanel: () -> Unit = {},
    onSpawnDebugLevel1Entity: (com.backrooms.vhs.world.Level1EntityKind) -> Unit = {},
    onSpawnDebugOutpost: () -> Unit = {},
    onToggleDebugFreezeAi: () -> Unit = {},
    onToggleDebugGhostImmortal: () -> Unit = {},
    onBringDebugEntity: (String) -> Unit = {},
    onForceDebugEntityState: (String, String) -> Unit = { _, _ -> },
    onRemoveDebugEntity: (String) -> Unit = {},
    onClearDebugEntities: () -> Unit = {},
    onSelectDebugTeleportGroup: (com.backrooms.vhs.world.TeleportGroup) -> Unit = {},
    onSelectDebugTeleportCategory: (com.backrooms.vhs.world.TeleportCategory) -> Unit = {},
    onStepDebugTeleportResult: (Int) -> Unit = {},
    onTeleportToSelectedDebugTarget: () -> Unit = {},
    onTeleportToManualCoords: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onReturnPreviousDebugPosition: () -> Unit = {},
    onForceLevel1PowerState: (com.backrooms.vhs.world.Level1PowerState) -> Unit = {},
    onRestockAllTraders: () -> Unit = {},
    onTogglePerfMonitor: () -> Unit = {},
    onExecuteTrade: (com.backrooms.vhs.game.TradeOffer) -> Unit = {},
    onDismissTrade: () -> Unit = {},
    onClaimNpcSupplies: () -> Unit = {},
    onDismissNpcDialog: () -> Unit = {},
    onMouseCaptureRequest: () -> Unit = {}
) {
    val hud = uiState.hud
    val build = hud.build
    val chalk = hud.chalk
    val notePlacement = hud.notePlacement
    val mp = uiState.multiplayer
    val hasRadio = remember(uiState.inventory) { uiState.inventory.itemCount(ItemType.WALKIE_RADIO) > 0 }
    var tunerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(hasRadio, mp.role, mp.isCloudSectorActive) {
        if (!hasRadio || (mp.role == com.backrooms.vhs.network.NetworkRole.NONE && !mp.isCloudSectorActive)) {
            tunerOpen = false
        }
    }
    BackHandler(enabled = tunerOpen) { tunerOpen = false }
    val context = LocalContext.current
    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onMicPermissionResult(granted)
        if (granted && !mp.micEnabled) onToggleMic()
    }
    androidx.compose.runtime.LaunchedEffect(mp.role) {
        if (mp.role != com.backrooms.vhs.network.NetworkRole.NONE) {
            val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (ok != mp.hasMicPermission) onMicPermissionResult(ok)
        }
    }
    val density = LocalDensity.current
    val tapSlopPx = remember(density) { with(density) { 14.dp.toPx() } }

    val zoneColor = when {
        hud.isHidden -> BackroomsUiTheme.AccentMint
        hud.zone == ZoneType.SAFE -> BackroomsUiTheme.AccentMint
        hud.inDarkZone -> BackroomsUiTheme.AccentAmber
        hud.zone == ZoneType.LIMINAL -> BackroomsUiTheme.TextMuted
        else -> BackroomsUiTheme.AccentRed
    }
    val zoneLabel = when {
        hud.isHidden -> "OCULTO"
        hud.inDarkZone -> "DARK"
        hud.zone == ZoneType.SAFE -> "SAFE"
        hud.zone == ZoneType.LIMINAL -> "LIMINAL"
        else -> "ANOMALY"
    }

    val currentHasInteract by androidx.compose.runtime.rememberUpdatedState(hud.targetHasInteract)
    val currentBuildActive by androidx.compose.runtime.rememberUpdatedState(build.active)
    val currentChalkActive by androidx.compose.runtime.rememberUpdatedState(chalk.active)
    val currentNotePlacementActive by androidx.compose.runtime.rememberUpdatedState(notePlacement.active)

    // Ensure extinguisher hold-to-spray never stays latched when unequipping or entering a mode
    DisposableEffect(hud.equippedItem, build.active, chalk.active, notePlacement.active) {
        onDispose {
            onExtinguisherSprayChange(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Right-half touch surface: drag rotates camera; quick tap interacts ONLY when NOT in BUILD/CHALK/NOTE mode
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.55f)
                .align(Alignment.CenterEnd)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.type == androidx.compose.ui.input.pointer.PointerType.Mouse) {
                            onMouseCaptureRequest()
                        }
                        val downTime = down.uptimeMillis
                        var lastPos = down.position
                        var moved = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                val dt = change.uptimeMillis - downTime
                                if (!currentBuildActive && !currentChalkActive && !currentNotePlacementActive && dt < 220L && moved < tapSlopPx && currentHasInteract) {
                                    onInteractTarget()
                                }
                                break
                            }
                            val dx = change.position.x - lastPos.x
                            val dy = change.position.y - lastPos.y
                            moved += hypot(dx, dy)
                            lastPos = change.position
                            change.consume()
                            if (moved > 3f) onLookDelta(dx, dy)
                        }
                    }
                }
        )

        // Subtle extinguisher smoke overlay if standing right inside cloud
        if (hud.blindOverlayAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = hud.blindOverlayAlpha))
            )
        }

        // Smooth fade overlay during Level 1 bidirectional stair transitions
        if (hud.stairFadeAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = hud.stairFadeAlpha.coerceIn(0f, 1f)))
            )
        }

        // Safe-area HUD overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            CamcorderBrackets()

            // Top-left: Clean Level + Zone badge + Compact SAL/COR/BAT bars
            Column(
                modifier = Modifier.align(Alignment.TopStart),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecIndicator(blinking = (hud.elapsedTimeSec.toInt() % 2 == 0))
                    Text(
                        text = hud.level.displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = VhsColors.MustardYellow
                    )
                    Text(
                        text = zoneLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 13.sp),
                        color = zoneColor,
                        maxLines = 1,
                        modifier = Modifier
                            .background(VhsColors.PanelBg.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                            .border(1.dp, zoneColor.copy(alpha = 0.72f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("zone_badge")
                    )
                    if (hud.creativeMode) {
                        Text(
                            text = "CREATIVO",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = VhsColors.GlitchMint,
                            modifier = Modifier
                                .background(VhsColors.PanelBg.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                                .border(1.dp, VhsColors.GlitchMint.copy(alpha = 0.75f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .testTag("creative_badge")
                        )
                    }
                    if (!hud.creativeMode && hud.entityChasing) {
                        Text(
                            text = if (hud.entityBehavior == EntityBehavior.BREAK_DOOR) "!" else "!!",
                            style = MaterialTheme.typography.headlineMedium,
                            color = VhsColors.RecRed
                        )
                    } else if (!hud.creativeMode && (hud.entityBehavior == EntityBehavior.INVESTIGATE || hud.entityBehavior == EntityBehavior.SEARCH_LAST_SEEN)) {
                        Text(
                            text = "?",
                            style = MaterialTheme.typography.headlineMedium,
                            color = VhsColors.AmberWarn
                        )
                    } else if (!hud.creativeMode && hud.entityBehavior == EntityBehavior.STUNNED) {
                        Text(
                            text = "*",
                            style = MaterialTheme.typography.headlineMedium,
                            color = VhsColors.GlitchMint
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .width(152.dp)
                        .background(VhsColors.PanelBg.copy(alpha = 0.68f), RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderMuted.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    HudMiniBar("SAL", hud.health / 100f, VhsColors.HealthGreen)
                    HudMiniBar("COR", hud.sanity / 100f, if (hud.zone == ZoneType.SAFE) VhsColors.GlitchMint else VhsColors.SanityBlue)
                    if (hud.holdingFlashlight) {
                        HudMiniBar(
                            "BAT",
                            hud.battery / 100f,
                            if (hud.battery <= 15f) VhsColors.RecRed else VhsColors.AmberWarn
                        )
                    } else if (hud.equippedItem == ItemType.EXTINGUISHER) {
                        HudMiniBar(
                            "EXT",
                            hud.extinguisherChargePct / 100f,
                            when {
                                hud.extinguisherChargePct <= 15f -> VhsColors.RecRed
                                hud.isSprayingExtinguisher -> VhsColors.GlitchMint
                                else -> VhsColors.PhosphorWhite
                            }
                        )
                    }
                }

                // Compact Multiplayer / Online badge + Voice & Radio controls
                if (mp.role != com.backrooms.vhs.network.NetworkRole.NONE || mp.isCloudSectorActive) {
                    val isOnlineSyncing = mp.isCloudSectorActive && !mp.isCloudWsConnected
                    val badgeColor = if (isOnlineSyncing) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.AccentMint
                    val badgeText = when {
                        mp.isCloudSectorActive && !mp.isCloudWsConnected -> "SYNC..."
                        mp.isCloudSectorActive -> "ONLINE ${mp.peerCount}"
                        mp.role == com.backrooms.vhs.network.NetworkRole.HOST -> "HOST ${mp.peerCount}/${mp.maxPlayers}"
                        else -> "LAN ${mp.peerCount}/${mp.maxPlayers}"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.85f), BackroomsUiTheme.ChipShape)
                            .border(1.dp, badgeColor.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("hud_mp_badge")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(badgeColor, CircleShape)
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = badgeColor
                        )
                    }

                    // Lateral Voice & Radio Controls (always >= 48.dp touch target)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val micColor = when {
                            mp.localSpeaking && !mp.radioPttHeld -> BackroomsUiTheme.AccentMint
                            mp.micEnabled -> BackroomsUiTheme.AccentMustard
                            else -> BackroomsUiTheme.TextMuted
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.88f), BackroomsUiTheme.SlotShape)
                                .border(1.2.dp, micColor.copy(alpha = if (mp.micEnabled) 0.9f else 0.45f), BackroomsUiTheme.SlotShape)
                                .clickable {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (!granted) {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        onMicPermissionResult(true)
                                        onToggleMic()
                                    }
                                }
                                .testTag("hud_mic_toggle_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (mp.micEnabled) Icons.Filled.Mic else Icons.Filled.MicOff,
                                contentDescription = if (mp.micEnabled) "Silenciar micrófono" else "Activar micrófono",
                                tint = micColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (hasRadio) {
                            val receivingRadio = mp.radioEnabled && mp.activeSpeakers.any { it.isRadio }
                            val ledColor = when {
                                !mp.radioEnabled -> BackroomsUiTheme.TextMuted.copy(alpha = 0.35f)
                                mp.radioPttHeld -> BackroomsUiTheme.AccentMint
                                receivingRadio -> BackroomsUiTheme.AccentAmber
                                else -> BackroomsUiTheme.TextMuted.copy(alpha = 0.65f)
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.88f), BackroomsUiTheme.SlotShape)
                                    .border(
                                        1.2.dp,
                                        if (mp.radioEnabled) BackroomsUiTheme.AccentMint.copy(alpha = 0.8f)
                                        else BackroomsUiTheme.TextMuted.copy(alpha = 0.4f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .clickable(onClick = onToggleRadioPower)
                                    .testTag("hud_radio_power_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PowerSettingsNew,
                                    contentDescription = if (mp.radioEnabled) "Apagar radio" else "Encender radio",
                                    tint = if (mp.radioEnabled) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .background(
                                        if (mp.radioPttHeld && mp.radioEnabled) BackroomsUiTheme.AccentMint.copy(alpha = 0.25f)
                                        else BackroomsUiTheme.PanelBg.copy(alpha = if (mp.radioEnabled) 0.88f else 0.55f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .border(1.2.dp, ledColor, BackroomsUiTheme.SlotShape)
                                    .pointerInput(mp.hasMicPermission, mp.radioEnabled) {
                                        if (!mp.radioEnabled) return@pointerInput
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                            if (!granted) {
                                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            } else {
                                                onMicPermissionResult(true)
                                                onRadioPttChange(true)
                                            }
                                            try {
                                                while (true) {
                                                    val ev = awaitPointerEvent()
                                                    if (ev.changes.none { it.pressed }) break
                                                }
                                            } finally {
                                                onRadioPttChange(false)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 8.dp)
                                    .testTag("hud_radio_ptt_btn")
                            ) {
                                Box(modifier = Modifier.size(8.dp).background(ledColor, CircleShape))
                                Icon(Icons.Filled.SettingsInputAntenna, contentDescription = "Radio PTT", tint = ledColor, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (mp.radioEnabled) "PTT" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        !mp.radioEnabled -> BackroomsUiTheme.TextMuted
                                        mp.radioPttHeld -> BackroomsUiTheme.AccentMint
                                        else -> BackroomsUiTheme.TextPrimary
                                    }
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .background(
                                        if (tunerOpen) BackroomsUiTheme.AccentMustard.copy(alpha = 0.22f)
                                        else BackroomsUiTheme.PanelBg.copy(alpha = 0.88f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .border(
                                        1.dp,
                                        BackroomsUiTheme.AccentMustard.copy(alpha = if (tunerOpen || mp.radioEnabled) 0.85f else 0.4f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .clickable { tunerOpen = !tunerOpen }
                                    .padding(horizontal = 8.dp)
                                    .testTag("hud_radio_tuner_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mp.radioFrequency.compactBadge(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mp.radioEnabled) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Active speakers pill list
                    if (mp.activeSpeakers.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            mp.activeSpeakers.take(2).forEach { sp ->
                                val col = if (sp.isRadio) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.AccentMint
                                val tag = when {
                                    sp.isRadio -> "${sp.name} · RADIO"
                                    sp.alsoOnRadio -> "${sp.name} · PROX+R"
                                    else -> "${sp.name} · PROX"
                                }
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = col,
                                    modifier = Modifier
                                        .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.86f), BackroomsUiTheme.ChipShape)
                                        .border(1.dp, col.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // Collapsed Creative Debug chip docked cleanly under top-left status bars (hidden in global Online)
                if (hud.creativeMode && !uiState.isCloudOnlineMode && !uiState.debugPanel.isOpen) {
                    Spacer(Modifier.height(4.dp))
                    DebugSidePanel(
                        hud = hud,
                        state = uiState.debugPanel,
                        debugRemotePlayer = uiState.debugRemotePlayer,
                        onToggleOpen = onToggleDebugPanel,
                        onSpawnHowler = onToggleDebugHowler,
                        onSpawnLevel1Entity = onSpawnDebugLevel1Entity,
                        onSpawnDebugOutpost = onSpawnDebugOutpost,
                        onToggleFreezeAi = onToggleDebugFreezeAi,
                        onToggleGhostImmortal = onToggleDebugGhostImmortal,
                        onBringEntity = onBringDebugEntity,
                        onForceEntityState = onForceDebugEntityState,
                        onRemoveEntity = onRemoveDebugEntity,
                        onClearDebugEntities = onClearDebugEntities,
                        onSelectTeleportGroup = onSelectDebugTeleportGroup,
                        onSelectTeleportCategory = onSelectDebugTeleportCategory,
                        onStepTeleportResult = onStepDebugTeleportResult,
                        onTeleportToSelected = onTeleportToSelectedDebugTarget,
                        onTeleportToManualCoords = onTeleportToManualCoords,
                        onReturnPreviousPosition = onReturnPreviousDebugPosition,
                        onSwitchLevelFloor = onSwitchLevelFloor,
                        onForcePowerState = onForceLevel1PowerState,
                        onRestockTraders = onRestockAllTraders,
                        onDebugRemotePlayerChanged = onDebugRemotePlayerChanged,
                        perfMonitorEnabled = uiState.perfMonitorEnabled,
                        onTogglePerfMonitor = onTogglePerfMonitor
                    )
                }
            }

            // Top-right: Timer + Mochila + Pausa + MiniMapRadar
            Column(
                modifier = Modifier.align(Alignment.TopEnd),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = formatTime(hud.elapsedTimeSec),
                        style = MaterialTheme.typography.titleMedium,
                        color = VhsColors.PhosphorWhite,
                        modifier = Modifier
                            .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = onOpenInventory,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VhsColors.PanelBg.copy(alpha = 0.88f), contentColor = VhsColors.PhosphorWhite),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .border(1.dp, VhsColors.BorderBright.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .testTag("inventory_btn")
                    ) {
                        Icon(Icons.Filled.Inventory2, contentDescription = "Mochila", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("MOCHILA", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(
                        onClick = onOpenPause,
                        modifier = Modifier
                            .size(48.dp)
                            .background(VhsColors.PanelBg.copy(alpha = 0.88f), RoundedCornerShape(4.dp))
                            .border(1.dp, VhsColors.BorderBright.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .testTag("hud_pause_btn")
                    ) {
                        Icon(Icons.Filled.Pause, contentDescription = "Pausa", tint = VhsColors.PhosphorWhite)
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    if (uiState.perfMonitorEnabled && !uiState.isCloudOnlineMode) {
                        PerfMonitorChip(
                            metrics = uiState.perfMetrics,
                            fpsCap = uiState.settings.graphics.fpsCap.fps
                        )
                    }
                    MiniMapRadar(
                        visitedCells = uiState.visitedCells,
                        markers = uiState.mapMarkers,
                        stickers = uiState.mapStickers,
                        strokes = uiState.mapStrokes,
                        playerX = hud.playerX,
                        playerZ = hud.playerZ,
                        playerYawRad = hud.playerYawRad,
                        onExpand = onOpenMap
                    )
                }
            }

            // Center minimal crosshair + floating context prompt (tap-right-to-interact)
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(modifier = Modifier.size(16.dp)) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val color = when {
                        hud.targetHasInteract -> VhsColors.GlitchMint
                        hud.targetLabel != null -> VhsColors.MustardYellow
                        else -> VhsColors.PhosphorWhite.copy(alpha = 0.72f)
                    }
                    drawCircle(color, radius = if (hud.targetLabel != null) 3.5f else 2.2f, center = c)
                    drawLine(color, Offset(c.x - 10f, c.y), Offset(c.x - 4f, c.y), strokeWidth = 1.5f)
                    drawLine(color, Offset(c.x + 4f, c.y), Offset(c.x + 10f, c.y), strokeWidth = 1.5f)
                }

                if (!build.active && !chalk.active && !notePlacement.active && hud.targetLabel != null) {
                    Text(
                        text = hud.targetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hud.targetHasInteract) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentMustard,
                        modifier = Modifier
                            .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.90f), BackroomsUiTheme.ChipShape)
                            .border(1.dp, (if (hud.targetHasInteract) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentMustard).copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                if (hud.dismantleProgress > 0.01f) {
                    LinearProgressIndicator(
                        progress = { hud.dismantleProgress.coerceIn(0f, 1f) },
                        color = BackroomsUiTheme.AccentMustard,
                        trackColor = BackroomsUiTheme.PanelBg,
                        modifier = Modifier.width(120.dp).height(5.dp)
                    )
                }
            }

            // Collapsible Radio Tuner overlay (analog open band, 6-digit private band, favorites & peer mute)
            if (tunerOpen && hasRadio) {
                RadioTunerPanel(
                    radioEnabled = mp.radioEnabled,
                    currentFrequency = mp.radioFrequency,
                    favorites = mp.radioFavorites,
                    peers = mp.peers,
                    mutedPeerIds = mp.mutedPeerIds,
                    onTogglePower = onToggleRadioPower,
                    onTune = onTuneRadio,
                    onSaveFavorite = onSaveRadioFavorite,
                    onApplyFavorite = onApplyRadioFavorite,
                    onToggleMutePeer = onToggleMutePeer,
                    onClose = { tunerOpen = false },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 36.dp)
                )
            }

            // Top-center: BUILD_MODE status pill OR toast notification banner
            if (build.active) {
                val bItem = build.selectedItem
                val costStr = bItem?.buildCost?.entries?.joinToString(" · ") { "${it.value}× ${it.key.shortLabel.ifEmpty { it.key.displayName }}" }.orEmpty()
                val statusCol = if (build.isValid) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentRed
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.SlotShape)
                        .border(1.2.dp, statusCol.copy(alpha = 0.85f), BackroomsUiTheme.SlotShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                        .testTag("build_mode_pill"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "CONSTRUIR · ${bItem?.shortLabel ?: ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.AccentMustard
                    )
                    if (costStr.isNotEmpty()) {
                        Text(
                            text = costStr,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = BackroomsUiTheme.TextMuted
                        )
                    }
                    Text(
                        text = "${build.rotationDeg.toInt()}°",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = BackroomsUiTheme.TextPrimary
                    )
                    Text(
                        text = build.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusCol
                    )
                }
            } else if (uiState.toastMessage != null) {
                Text(
                    text = uiState.toastMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BackroomsUiTheme.TextPrimary,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                        .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.ChipShape)
                        .border(1.dp, BackroomsUiTheme.AccentMustard.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            // Open 3-tab Side Debug Drawer (Entidades / Teletransporte / Mundo) — strictly hidden in global Online
            if (hud.creativeMode && !uiState.isCloudOnlineMode && uiState.debugPanel.isOpen) {
                DebugSidePanel(
                    hud = hud,
                    state = uiState.debugPanel,
                    debugRemotePlayer = uiState.debugRemotePlayer,
                    onToggleOpen = onToggleDebugPanel,
                    onSpawnHowler = onToggleDebugHowler,
                    onSpawnLevel1Entity = onSpawnDebugLevel1Entity,
                    onSpawnDebugOutpost = onSpawnDebugOutpost,
                    onToggleFreezeAi = onToggleDebugFreezeAi,
                    onToggleGhostImmortal = onToggleDebugGhostImmortal,
                    onBringEntity = onBringDebugEntity,
                    onForceEntityState = onForceDebugEntityState,
                    onRemoveEntity = onRemoveDebugEntity,
                    onClearDebugEntities = onClearDebugEntities,
                    onSelectTeleportGroup = onSelectDebugTeleportGroup,
                    onSelectTeleportCategory = onSelectDebugTeleportCategory,
                    onStepTeleportResult = onStepDebugTeleportResult,
                    onTeleportToSelected = onTeleportToSelectedDebugTarget,
                    onTeleportToManualCoords = onTeleportToManualCoords,
                    onReturnPreviousPosition = onReturnPreviousDebugPosition,
                    onSwitchLevelFloor = onSwitchLevelFloor,
                    onForcePowerState = onForceLevel1PowerState,
                    onRestockTraders = onRestockAllTraders,
                    onDebugRemotePlayerChanged = onDebugRemotePlayerChanged,
                    perfMonitorEnabled = uiState.perfMonitorEnabled,
                    onTogglePerfMonitor = onTogglePerfMonitor,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(vertical = 6.dp)
                )
            }

            // Hide touch movement/hotbar/action controls while Debug panel is open so nothing overlaps
            if (!uiState.debugPanel.isOpen) {
            // Bottom-left: Joystick + compact CORRER button with integrated stamina bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 2.dp, start = 2.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VirtualJoystick(
                    onMove = onJoystick,
                    modifier = Modifier.testTag("virtual_joystick")
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { (hud.stamina / 100f).coerceIn(0f, 1f) },
                        color = if (hud.stamina < 20f) BackroomsUiTheme.AccentRed else BackroomsUiTheme.AccentMint,
                        trackColor = BackroomsUiTheme.BgVoid.copy(alpha = 0.7f),
                        modifier = Modifier.width(60.dp).height(4.dp)
                    )
                    HoldActionTile(
                        icon = Icons.Filled.DirectionsRun,
                        label = "CORRER",
                        active = hud.isSprinting || hud.stamina > 5f,
                        onHoldChange = onSprintHold,
                        testTag = "sprint_hold_btn",
                        widthDp = 64
                    )
                }
            }

            // Bottom-center: 5-slot Minecraft-style Hotbar (hidden while Chalk/Note placement bars occupy bottom strip)
            if (!chalk.active && !notePlacement.active) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    for (i in 0 until HOTBAR_SLOT_COUNT) {
                        val slot = uiState.inventory.slots.getOrNull(i) ?: continue
                        val isSelected = uiState.inventory.selectedHotbarIndex == i ||
                            (build.active && slot.item?.type == build.selectedItem)
                        InventorySlotBox(
                            slot = slot,
                            selected = isSelected,
                            size = 48.dp,
                            slotLabelPrefix = "${i + 1}",
                            showInfinity = hud.creativeMode,
                            testTag = "hotbar_slot_$i",
                            onClick = { onHotbarSlotTap(i) }
                        )
                    }
                }
            }

            // Bottom-right: CHALK_STICKER_MODE, NOTE_PLACEMENT_MODE, BUILD_MODE, OR clean NORMAL mode cluster
            if (chalk.active) {
                ChalkStickerOverlay(
                    chalk = chalk,
                    isCreativeMode = hud.creativeMode,
                    onSelectSticker = onSelectChalkSticker,
                    onSelectColor = onSelectChalkColor,
                    onSetCustomText = onSetChalkCustomText,
                    onRotate = onRotateChalk,
                    onConfirmPlace = onConfirmChalkPlace,
                    onCancel = onCancelChalk,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(start = 192.dp, bottom = 2.dp, end = 2.dp)
                )
            } else if (notePlacement.active) {
                NotePlacementOverlayBar(
                    state = notePlacement,
                    isCreativeMode = hud.creativeMode,
                    onEditText = onEditNotePlacementText,
                    onRotate = onRotateNotePlacement,
                    onConfirmPlace = onConfirmNotePlacement,
                    onCancel = onCancelNotePlacement,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(start = 192.dp, bottom = 2.dp, end = 2.dp)
                )
            } else if (build.active) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 2.dp, end = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionTile(
                            icon = Icons.Filled.RotateLeft,
                            label = "ROTAR IZQ",
                            tint = BackroomsUiTheme.TextPrimary,
                            onClick = onBuildRotateLeft,
                            testTag = "build_rotate_left_btn",
                            widthDp = 74
                        )
                        ActionTile(
                            icon = Icons.Filled.RotateRight,
                            label = "ROTAR DER",
                            tint = BackroomsUiTheme.TextPrimary,
                            onClick = onBuildRotateRight,
                            testTag = "build_rotate_right_btn",
                            widthDp = 74
                        )
                        ActionTile(
                            icon = Icons.Filled.GridOn,
                            label = if (build.snapEnabled) "SNAP ON" else "SNAP OFF",
                            tint = if (build.snapEnabled) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                            onClick = onBuildToggleSnap,
                            testTag = "build_snap_btn",
                            widthDp = 74
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (build.dismantleTargetLabel != null) {
                            ActionTile(
                                icon = Icons.Filled.Delete,
                                label = "DESM.",
                                tint = BackroomsUiTheme.AccentAmber,
                                onClick = onBuildDismantle,
                                testTag = "build_dismantle_btn",
                                widthDp = 74
                            )
                        }
                        ActionTile(
                            icon = Icons.Filled.Close,
                            label = "CANCELAR",
                            tint = BackroomsUiTheme.AccentRed,
                            onClick = onBuildCancel,
                            testTag = "build_cancel_btn",
                            widthDp = 74
                        )
                        ActionTile(
                            icon = Icons.Filled.Check,
                            label = "COLOCAR",
                            tint = if (build.isValid) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                            onClick = onBuildConfirm,
                            testTag = "build_confirm_btn",
                            widthDp = 82
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 2.dp, end = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    // Contextual world action row (only shown when aiming at something usable or dismantlable)
                    if (hud.targetHasInteract || hud.targetIsDismantlable) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (hud.targetIsDismantlable) {
                                HoldActionTile(
                                    icon = if (uiState.inventory.hasCrowbar) Icons.Filled.Build else Icons.Filled.Handyman,
                                    label = "DESM.",
                                    active = true,
                                    onHoldChange = onDismantleHold,
                                    testTag = "dismantle_hold_btn",
                                    widthDp = 72
                                )
                            }
                            if (hud.targetHasInteract) {
                                ActionTile(
                                    icon = Icons.Filled.MeetingRoom,
                                    label = "USAR",
                                    tint = BackroomsUiTheme.AccentMint,
                                    onClick = onInteractTarget,
                                    testTag = "interact_target_btn",
                                    widthDp = 72
                                )
                            }
                        }
                    }
                    // Contextual notice if holding an empty flashlight without any battery_cell
                    val batteryEmpty = hud.holdingFlashlight && !hud.creativeMode && hud.battery <= 0.5f
                    val hasBatteryCell = remember(uiState.inventory) {
                        uiState.inventory.itemCount(ItemType.BATTERY_CELL) > 0
                    }
                    if (batteryEmpty && !hasBatteryCell) {
                        Text(
                            text = "Necesitas Pila / Celda",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = BackroomsUiTheme.AccentRed,
                            modifier = Modifier
                                .background(BackroomsUiTheme.PanelSolid.copy(alpha = 0.90f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, BackroomsUiTheme.AccentRed.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("flashlight_need_cell_notice")
                        )
                    }
                    // Permanent compact row: SALTAR, SIGILO, + Dedicated Contextual Equipped-Item Action
                    val equipped = hud.equippedItem
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        ActionTile(
                            icon = Icons.Filled.ArrowUpward,
                            label = "SALTAR",
                            tint = BackroomsUiTheme.TextPrimary,
                            onClick = onJump,
                            testTag = "jump_btn",
                            widthDp = 68
                        )
                        ActionTile(
                            icon = Icons.Filled.VisibilityOff,
                            label = if (hud.isCrouching) "AGACH." else "SIGILO",
                            tint = if (hud.isCrouching) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                            onClick = onToggleCrouch,
                            testTag = "crouch_toggle_btn",
                            widthDp = 68
                        )
                        when {
                            hud.holdingFlashlight -> {
                                when {
                                    batteryEmpty && hasBatteryCell -> {
                                        ActionTile(
                                            icon = Icons.Filled.BatteryChargingFull,
                                            label = "CAMBIAR BATERÍA",
                                            tint = BackroomsUiTheme.AccentMint,
                                            onClick = onRechargeFlashlight,
                                            testTag = "flashlight_recharge_btn",
                                            widthDp = 114
                                        )
                                    }
                                    batteryEmpty -> {
                                        ActionTile(
                                            icon = Icons.Filled.FlashlightOff,
                                            label = "SIN BATERÍA",
                                            tint = BackroomsUiTheme.AccentRed,
                                            onClick = {},
                                            enabled = false,
                                            testTag = "flashlight_empty_btn",
                                            widthDp = 98
                                        )
                                    }
                                    else -> {
                                        ActionTile(
                                            icon = if (hud.flashlightOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                                            label = if (hud.flashlightOn) "APAGAR" else "ENCENDER",
                                            tint = if (hud.flashlightOn) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary,
                                            onClick = onToggleFlashlight,
                                            testTag = "flashlight_btn",
                                            widthDp = 88
                                        )
                                    }
                                }
                            }
                            equipped == ItemType.EMPTY_CAN || equipped == ItemType.FLARE -> {
                                ActionTile(
                                    icon = if (equipped == ItemType.FLARE) Icons.Filled.Flare else equipped.iconVector(),
                                    label = "LANZAR",
                                    tint = BackroomsUiTheme.AccentAmber,
                                    onClick = onEquippedItemAction,
                                    testTag = "hud_throw_item_btn",
                                    widthDp = 88,
                                    itemIcon = equipped
                                )
                            }
                            equipped == ItemType.EXTINGUISHER -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    LinearProgressIndicator(
                                        progress = { (hud.extinguisherChargePct / 100f).coerceIn(0f, 1f) },
                                        color = when {
                                            hud.extinguisherChargePct <= 15f -> BackroomsUiTheme.AccentRed
                                            hud.isSprayingExtinguisher -> BackroomsUiTheme.AccentMint
                                            else -> BackroomsUiTheme.TextPrimary
                                        },
                                        trackColor = BackroomsUiTheme.BgVoid.copy(alpha = 0.75f),
                                        modifier = Modifier.width(88.dp).height(4.dp)
                                    )
                                    HoldActionTile(
                                        icon = Icons.Filled.LocalFireDepartment,
                                        label = if (hud.isSprayingExtinguisher) "ROCIANDO" else "ACCIONAR",
                                        active = hud.isSprayingExtinguisher || hud.extinguisherChargePct > 0.5f || hud.creativeMode,
                                        onHoldChange = onExtinguisherSprayChange,
                                        testTag = "hud_extinguisher_btn",
                                        widthDp = 94
                                    )
                                }
                            }
                            equipped == ItemType.ALMOND_WATER || equipped == ItemType.BANDAGE || equipped == ItemType.BATTERY_CELL -> {
                                ActionTile(
                                    icon = equipped.iconVector(),
                                    label = "USAR",
                                    tint = BackroomsUiTheme.AccentMint,
                                    onClick = onEquippedItemAction,
                                    testTag = "hud_use_item_btn",
                                    widthDp = 86,
                                    itemIcon = equipped
                                )
                            }
                            equipped == ItemType.CHALK_TAPE -> {
                                ActionTile(
                                    icon = Icons.Filled.Edit,
                                    label = "STICKERS",
                                    tint = BackroomsUiTheme.AccentMustard,
                                    onClick = onEquippedItemAction,
                                    testTag = "hud_chalk_stickers_btn",
                                    widthDp = 94
                                )
                            }
                            equipped == ItemType.NOTE_ITEM -> {
                                ActionTile(
                                    icon = Icons.Filled.Edit,
                                    label = "ESCRIBIR",
                                    tint = BackroomsUiTheme.AccentAmber,
                                    onClick = onEquippedItemAction,
                                    testTag = "hud_write_note_btn",
                                    widthDp = 94
                                )
                            }
                        }
                    }
                }
            }
            } // end if (!uiState.debugPanel.isOpen)
        }

        // Level 1 Trader Outpost 2-panel barter overlay
        val activeTradeUi = uiState.tradeUi
        if (activeTradeUi != null) {
            TradeOverlay(
                state = activeTradeUi,
                onExecuteTrade = onExecuteTrade,
                onClose = onDismissTrade
            )
        }

        // Settlement merchant/guide NPC dialog card
        val activeNpcDialog = uiState.npcDialog
        if (activeNpcDialog != null) {
            NpcDialogOverlay(
                dialog = activeNpcDialog,
                onClaimSupplies = onClaimNpcSupplies,
                onClose = onDismissNpcDialog
            )
        }

        // Writable Note Composer (max 160 chars)
        if (uiState.noteComposerOpen) {
            NoteComposerOverlay(
                initialText = uiState.noteComposerDraft,
                onConfirmText = onConfirmNoteText,
                onDismiss = onDismissNoteComposer
            )
        }

        // Readable 3D Note Viewer (aged parchment lore vs clean player sheet with RETIRAR NOTA)
        val activeNote = uiState.activeReadingNote
        if (activeNote != null) {
            NoteReaderOverlay(
                note = activeNote,
                onRemovePlayerNote = { onRemovePlayerNote(activeNote) },
                onClose = onDismissNoteReader
            )
        }
    }
}

// SettingsOverlay has been modularized into SettingsOverlay.kt (2-panel / 4-tab landscape layout).

@Composable
fun GameOverOverlay(
    uiState: GameUiState,
    onRetrySameSeed: () -> Unit,
    onRetryNewSeed: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.80f))
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(380.dp)
                .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.RecRed, RoundedCornerShape(6.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.game_over_title),
                style = MaterialTheme.typography.displayLarge,
                color = VhsColors.RecRed
            )
            Text(
                text = "TIEMPO: ${formatTime(uiState.lastRunTimeSec.toFloat())}  ·  ${uiState.lastRunLevel.displayName}",
                style = MaterialTheme.typography.titleMedium,
                color = VhsColors.PhosphorWhite
            )
            Text(
                text = "RÉCORD: ${formatTime(maxOf(uiState.settings.bestTimeSec, uiState.lastRunTimeSec).toFloat())}",
                style = MaterialTheme.typography.bodyMedium,
                color = VhsColors.MustardYellow
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRetrySameSeed,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.MustardYellow,
                        contentColor = VhsColors.BgVoid
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retry_same_seed_btn")
                ) {
                    Icon(Icons.Filled.Replay, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.game_over_retry), style = MaterialTheme.typography.titleMedium)
                }
                OutlinedButton(
                    onClick = onRetryNewSeed,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retry_new_seed_btn")
                ) {
                    Text("NUEVA SEMILLA", style = MaterialTheme.typography.labelSmall, color = VhsColors.PhosphorWhite)
                }
            }
        }
    }
}

@Composable
private fun VirtualJoystick(
    onMove: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var knobX by remember { mutableStateOf(0f) }
    var knobY by remember { mutableStateOf(0f) }
    val baseSize = 112.dp

    Box(
        modifier = modifier
            .size(baseSize)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val maxRadius = size.width * 0.36f
                    val centerX = size.width * 0.5f
                    val centerY = size.height * 0.5f

                    fun update(pos: Offset) {
                        val dx = pos.x - centerX
                        val dy = pos.y - centerY
                        val dist = hypot(dx, dy)
                        val clamped = if (dist > maxRadius && dist > 0f) maxRadius / dist else 1f
                        knobX = dx * clamped
                        knobY = dy * clamped
                        onMove((knobX / maxRadius).coerceIn(-1f, 1f), (-knobY / maxRadius).coerceIn(-1f, 1f))
                    }

                    update(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        update(change.position)
                    }
                    knobX = 0f
                    knobY = 0f
                    onMove(0f, 0f)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val r = size.width * 0.44f
            drawCircle(VhsColors.PanelBg.copy(alpha = 0.55f), radius = r, center = center)
            drawCircle(VhsColors.BorderMuted, radius = r, center = center, style = Stroke(width = 2.5f))
            drawCircle(
                VhsColors.MustardYellow.copy(alpha = 0.85f),
                radius = size.width * 0.17f,
                center = Offset(center.x + knobX, center.y + knobY)
            )
        }
    }
}

@Composable
private fun ActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    testTag: String,
    widthDp: Int = 92,
    enabled: Boolean = true,
    itemIcon: ItemType? = null
) {
    val effectiveTint = if (enabled) tint else BackroomsUiTheme.TextMuted.copy(alpha = 0.5f)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(6.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = VhsColors.PanelBg.copy(alpha = 0.82f),
            contentColor = effectiveTint,
            disabledContainerColor = VhsColors.PanelBg.copy(alpha = 0.45f),
            disabledContentColor = effectiveTint
        ),
        modifier = Modifier
            .width(widthDp.dp)
            .height(50.dp)
            .border(1.dp, effectiveTint.copy(alpha = if (enabled) 0.55f else 0.30f), RoundedCornerShape(6.dp))
            .testTag(testTag)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (itemIcon != null) {
                ItemIcon(
                    item = itemIcon,
                    contentDescription = label,
                    size = 20.dp,
                    tintFallback = effectiveTint,
                    highlighted = enabled
                )
            } else {
                Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(18.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = if (label.length > 10) 9.sp else 11.sp),
                color = effectiveTint,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HoldActionTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onHoldChange: (Boolean) -> Unit,
    testTag: String,
    widthDp: Int = 92
) {
    var pressed by remember { mutableStateOf(false) }
    val tint = when {
        pressed -> VhsColors.BgVoid
        active -> VhsColors.MustardYellow
        else -> VhsColors.MutedText
    }
    val bg = when {
        pressed -> VhsColors.MustardYellow
        active -> VhsColors.PanelSolid.copy(alpha = 0.90f)
        else -> VhsColors.PanelBg.copy(alpha = 0.70f)
    }

    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height(50.dp)
            .background(bg, RoundedCornerShape(6.dp))
            .border(1.2.dp, if (active) VhsColors.MustardYellow else VhsColors.BorderMuted, RoundedCornerShape(6.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onHoldChange(true)
                    do {
                        val event = awaitPointerEvent()
                        val anyPressed = event.changes.any { it.pressed }
                    } while (anyPressed)
                    pressed = false
                    onHoldChange(false)
                }
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
        }
    }
}

@Composable
private fun HudMiniBar(label: String, fraction: Float, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = VhsColors.MutedText, modifier = Modifier.width(26.dp))
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            color = color,
            trackColor = VhsColors.BgVoid.copy(alpha = 0.7f),
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
        )
    }
}

@Composable
private fun RecIndicator(blinking: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .background(VhsColors.PanelBg.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(if (blinking) VhsColors.RecRed else VhsColors.RecRed.copy(alpha = 0.25f), CircleShape)
        )
        Text(
            text = stringResource(R.string.hud_rec),
            style = MaterialTheme.typography.headlineMedium,
            color = VhsColors.PhosphorWhite
        )
    }
}

@Composable
private fun CamcorderBrackets() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val len = 26f
        val stroke = 2.5f
        val c = VhsColors.PhosphorWhite.copy(alpha = 0.35f)
        // Top-left
        drawLine(c, Offset(0f, 0f), Offset(len, 0f), stroke)
        drawLine(c, Offset(0f, 0f), Offset(0f, len), stroke)
        // Top-right
        drawLine(c, Offset(size.width, 0f), Offset(size.width - len, 0f), stroke)
        drawLine(c, Offset(size.width, 0f), Offset(size.width, len), stroke)
        // Bottom-left
        drawLine(c, Offset(0f, size.height), Offset(len, size.height), stroke)
        drawLine(c, Offset(0f, size.height), Offset(0f, size.height - len), stroke)
        // Bottom-right
        drawLine(c, Offset(size.width, size.height), Offset(size.width - len, size.height), stroke)
        drawLine(c, Offset(size.width, size.height), Offset(size.width, size.height - len), stroke)
    }
}

@Composable
private fun PerfMonitorChip(
    metrics: com.backrooms.vhs.game.PerfMetricsSnapshot,
    fpsCap: Int,
    modifier: Modifier = Modifier
) {
    val tempC = metrics.batteryTempC
    val hasTemp = tempC >= 0f
    val isCriticalTemp = hasTemp && tempC >= 44.0f
    val isWarnTemp = hasTemp && tempC >= 41.0f && !isCriticalTemp

    val borderCol = when {
        isCriticalTemp -> BackroomsUiTheme.AccentRed
        isWarnTemp -> BackroomsUiTheme.AccentAmber
        else -> BackroomsUiTheme.BorderBright.copy(alpha = 0.65f)
    }
    val tempCol = when {
        isCriticalTemp -> BackroomsUiTheme.AccentRed
        isWarnTemp -> BackroomsUiTheme.AccentAmber
        hasTemp -> BackroomsUiTheme.AccentMint
        else -> BackroomsUiTheme.TextMuted
    }
    val tempLabel = when {
        !hasTemp -> "BAT N/D"
        isCriticalTemp || isWarnTemp -> "⚠ %.1f°C".format(Locale.US, tempC)
        else -> "%.1f°C".format(Locale.US, tempC)
    }
    val fpsCapTag = if (fpsCap > 0) "/$fpsCap" else ""

    Column(
        modifier = modifier
            .background(BackroomsUiTheme.PanelSolid.copy(alpha = 0.80f), BackroomsUiTheme.SlotShape)
            .border(if (isCriticalTemp || isWarnTemp) 1.5.dp else 1.dp, borderCol, BackroomsUiTheme.SlotShape)
            .padding(horizontal = 7.dp, vertical = 4.dp)
            .testTag("hud_perf_monitor_chip"),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = "FPS ${metrics.fps}$fpsCapTag · ${"%.1f".format(Locale.US, metrics.frameMs)}ms",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = BackroomsUiTheme.AccentMustard,
            maxLines = 1
        )
        Text(
            text = "ESC ${"%.2f".format(Locale.US, metrics.renderScale)}× · LUZ ${metrics.activeLights}/${metrics.maxLights}",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = BackroomsUiTheme.TextPrimary,
            maxLines = 1
        )
        Text(
            text = "CHK ${metrics.loadedChunks} · PTL ${if (metrics.portalPreviewActive) "ON" else "OFF"}",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
            color = if (metrics.portalPreviewActive) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
            maxLines = 1
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DC ${metrics.drawCalls}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                color = BackroomsUiTheme.TextMuted,
                maxLines = 1
            )
            Text(
                text = tempLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                color = tempCol,
                maxLines = 1
            )
        }
    }
}

private fun formatTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
