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
    onClaimNpcSupplies: () -> Unit = {},
    onDismissNpcDialog: () -> Unit = {},
    onMouseCaptureRequest: () -> Unit = {}
) {
    val hud = uiState.hud
    val build = hud.build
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

    Box(modifier = Modifier.fillMaxSize()) {
        // Right-half touch surface: drag rotates camera; quick tap interacts ONLY when NOT in BUILD_MODE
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
                                if (!currentBuildActive && dt < 220L && moved < tapSlopPx && currentHasInteract) {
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
                        color = VhsColors.PhosphorWhite
                    )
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

                if (!build.active && hud.targetLabel != null) {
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

            // Collapsible Creative Mode dev panel (Level 0 / Level 1 floors, nearest stair, blackout cycle)
            if (hud.creativeMode) {
                CreativeDebugPanel(
                    hud = hud,
                    onSwitchLevelFloor = onSwitchLevelFloor,
                    onTeleportToNearestStair = onTeleportToNearestStair,
                    onCyclePowerState = onCyclePowerState,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (build.active || uiState.toastMessage != null) 44.dp else 4.dp)
                )
            }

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

            // Bottom-center: 5-slot Minecraft-style Hotbar (InventorySlotBox, 48.dp)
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

            // Bottom-right: Either BUILD_MODE cluster OR clean NORMAL mode cluster
            if (build.active) {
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
                    // Contextual action row (only shown when aiming at something usable or dismantlable)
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
                    // Permanent compact row: SALTAR, SIGILO, + Contextual Flashlight control (only when holding flashlight)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        if (hud.holdingFlashlight) {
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
                    }
                }
            }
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
    }
}

@Composable
fun SettingsOverlay(
    uiState: GameUiState,
    onAudioChanged: (Boolean, Float) -> Unit,
    onSensitivityChanged: (Float) -> Unit,
    onMinExitDistChanged: (Int) -> Unit,
    onCreativeModeChanged: (Boolean) -> Unit,
    onDebugRemotePlayerChanged: (Boolean) -> Unit,
    onMicSettingsChanged: (Int, Float, Float, Float, Boolean, Boolean) -> Unit = { _, _, _, _, _, _ -> },
    onMicPermissionResult: (Boolean) -> Unit = {},
    onStartMicTest: (Boolean) -> Unit = {},
    onStopMicTest: () -> Unit = {},
    onGetMicLevel: () -> Float = { 0f },
    onLinkGoogle: () -> Unit = {},
    onSignOutGoogle: () -> Unit = {},
    onSaveUpdateRepo: (String) -> Unit = {},
    onCheckAppUpdate: () -> Unit = {},
    onOpenAppUpdate: () -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var micTesting by remember { mutableStateOf(false) }
    var micLoopback by remember { mutableStateOf(false) }
    var micLevel by remember { mutableFloatStateOf(0f) }

    val micTestPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onMicPermissionResult(granted)
        if (granted) {
            micTesting = true
            onStartMicTest(micLoopback)
        }
    }

    LaunchedEffect(micTesting, micLoopback) {
        if (micTesting) {
            onStartMicTest(micLoopback)
            while (true) {
                micLevel = onGetMicLevel().coerceIn(0f, 1f)
                delay(60L)
            }
        } else {
            micLevel = 0f
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onStopMicTest()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.78f))
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.BorderBright, RoundedCornerShape(6.dp))
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.title_settings),
                style = MaterialTheme.typography.headlineMedium,
                color = VhsColors.MustardYellow
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (uiState.settings.audioEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                        contentDescription = null,
                        tint = VhsColors.PhosphorWhite
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Audio Procedural", style = MaterialTheme.typography.bodyMedium, color = VhsColors.PhosphorWhite)
                }
                Switch(
                    checked = uiState.settings.audioEnabled,
                    onCheckedChange = { onAudioChanged(it, uiState.settings.audioVolume) },
                    modifier = Modifier.testTag("audio_toggle")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Modo Creativo (Pruebas)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.settings.creativeMode) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                    )
                    Text(
                        text = "Sin entidad, salud/cordura/batería infinitas y objetos ilimitados",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                }
                Switch(
                    checked = uiState.settings.creativeMode,
                    onCheckedChange = onCreativeModeChanged,
                    modifier = Modifier.testTag("creative_mode_toggle")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Jugador de prueba (3ª persona)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.debugRemotePlayer) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                    )
                    Text(
                        text = "Muestra un explorador animado para probar postura e items",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                }
                Switch(
                    checked = uiState.debugRemotePlayer,
                    onCheckedChange = onDebugRemotePlayerChanged,
                    modifier = Modifier.testTag("debug_remote_player_toggle")
                )
            }

            Column {
                Text(
                    text = "Volumen: ${(uiState.settings.audioVolume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
                Slider(
                    value = uiState.settings.audioVolume,
                    onValueChange = { onAudioChanged(uiState.settings.audioEnabled, it) },
                    colors = SliderDefaults.colors(
                        thumbColor = VhsColors.MustardYellow,
                        activeTrackColor = VhsColors.MustardYellow
                    )
                )
            }

            Column {
                Text(
                    text = "Sensibilidad de cámara: ${"%.1f".format(uiState.settings.lookSensitivity)}×",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
                Slider(
                    value = uiState.settings.lookSensitivity,
                    valueRange = 0.4f..2.2f,
                    onValueChange = onSensitivityChanged,
                    colors = SliderDefaults.colors(
                        thumbColor = VhsColors.AmberWarn,
                        activeTrackColor = VhsColors.AmberWarn
                    )
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Distancia salidas (pruebas): ${uiState.settings.minExitDist} chunks",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
                Slider(
                    value = uiState.settings.minExitDist.coerceIn(1, 150).toFloat(),
                    valueRange = 1f..150f,
                    onValueChange = { onMinExitDistChanged(it.toInt()) },
                    colors = SliderDefaults.colors(
                        thumbColor = VhsColors.GlitchMint,
                        activeTrackColor = VhsColors.GlitchMint
                    ),
                    modifier = Modifier.testTag("min_exit_dist_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 2, 4, 100).forEach { preset ->
                        val selected = uiState.settings.minExitDist == preset
                        OutlinedButton(
                            onClick = { onMinExitDistChanged(preset) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) VhsColors.GlitchMint.copy(alpha = 0.22f) else Color.Transparent,
                                contentColor = if (selected) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("exit_dist_preset_$preset")
                        ) {
                            Text(
                                text = "$preset",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // Configuración de Micrófono / Chat de Voz
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = VhsColors.MustardYellow,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "CHAT DE VOZ / MICRÓFONO",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.MustardYellow
                        )
                    }
                    Text(
                        text = "${(micLevel * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (micLevel >= uiState.settings.micVadThreshold) VhsColors.GlitchMint else VhsColors.MutedText
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cancelar eco y ruido del juego",
                            style = MaterialTheme.typography.bodyMedium,
                            color = VhsColors.PhosphorWhite
                        )
                        Text(
                            text = if (uiState.settings.micEchoCancel) {
                                "AEC por hardware + filtro de voz activo"
                            } else {
                                "Desactivado (usar solo con audífonos)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (uiState.settings.micEchoCancel) VhsColors.GlitchMint else VhsColors.AmberWarn
                        )
                    }
                    Switch(
                        checked = uiState.settings.micEchoCancel,
                        onCheckedChange = {
                            onMicSettingsChanged(
                                uiState.settings.micSourceMode,
                                uiState.settings.micGain,
                                uiState.settings.voicePlaybackGain,
                                uiState.settings.micVadThreshold,
                                uiState.settings.micAlwaysTransmit,
                                it
                            )
                        },
                        modifier = Modifier.testTag("mic_echo_cancel_toggle")
                    )
                }

                Text(
                    text = if (uiState.settings.micEchoCancel) {
                        "Modo de entrada (forzado a VOZ con cancelación activa):"
                    } else {
                        "Modo de entrada:"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val modes = listOf(0 to "MIC", 1 to "RECON.", 2 to "VOZ")
                    modes.forEach { (modeId, label) ->
                        val selected = if (uiState.settings.micEchoCancel) {
                            modeId == 2
                        } else {
                            uiState.settings.micSourceMode == modeId
                        }
                        OutlinedButton(
                            onClick = {
                                onMicSettingsChanged(
                                    modeId,
                                    uiState.settings.micGain,
                                    uiState.settings.voicePlaybackGain,
                                    uiState.settings.micVadThreshold,
                                    uiState.settings.micAlwaysTransmit,
                                    uiState.settings.micEchoCancel
                                )
                            },
                            enabled = !uiState.settings.micEchoCancel,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) VhsColors.GlitchMint.copy(alpha = 0.22f) else Color.Transparent,
                                contentColor = if (selected) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("mic_source_mode_$modeId")
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }

                Column {
                    Text(
                        text = "Ganancia de micrófono: ${"%.1f".format(uiState.settings.micGain)}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                    Slider(
                        value = uiState.settings.micGain,
                        valueRange = 1.0f..8.0f,
                        onValueChange = {
                            onMicSettingsChanged(
                                uiState.settings.micSourceMode,
                                it,
                                uiState.settings.voicePlaybackGain,
                                uiState.settings.micVadThreshold,
                                uiState.settings.micAlwaysTransmit,
                                uiState.settings.micEchoCancel
                            )
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = VhsColors.GlitchMint,
                            activeTrackColor = VhsColors.GlitchMint
                        ),
                        modifier = Modifier.testTag("mic_gain_slider")
                    )
                }

                Column {
                    Text(
                        text = "Volumen de voz (otros): ${"%.1f".format(uiState.settings.voicePlaybackGain)}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                    Slider(
                        value = uiState.settings.voicePlaybackGain,
                        valueRange = 1.0f..6.0f,
                        onValueChange = {
                            onMicSettingsChanged(
                                uiState.settings.micSourceMode,
                                uiState.settings.micGain,
                                it,
                                uiState.settings.micVadThreshold,
                                uiState.settings.micAlwaysTransmit,
                                uiState.settings.micEchoCancel
                            )
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = VhsColors.MustardYellow,
                            activeTrackColor = VhsColors.MustardYellow
                        ),
                        modifier = Modifier.testTag("voice_playback_gain_slider")
                    )
                }

                Column {
                    val vadLabel = when {
                        uiState.settings.micVadThreshold <= 0.01f -> "Alta"
                        uiState.settings.micVadThreshold <= 0.022f -> "Media"
                        else -> "Baja"
                    }
                    Text(
                        text = "Sensibilidad (VAD): $vadLabel (${"%.3f".format(uiState.settings.micVadThreshold)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                    Slider(
                        value = uiState.settings.micVadThreshold,
                        valueRange = 0.002f..0.04f,
                        onValueChange = {
                            onMicSettingsChanged(
                                uiState.settings.micSourceMode,
                                uiState.settings.micGain,
                                uiState.settings.voicePlaybackGain,
                                it,
                                uiState.settings.micAlwaysTransmit,
                                uiState.settings.micEchoCancel
                            )
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = VhsColors.AmberWarn,
                            activeTrackColor = VhsColors.AmberWarn
                        ),
                        modifier = Modifier.testTag("mic_vad_slider")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Enviar siempre (sin filtro)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VhsColors.PhosphorWhite
                    )
                    Switch(
                        checked = uiState.settings.micAlwaysTransmit,
                        onCheckedChange = {
                            onMicSettingsChanged(
                                uiState.settings.micSourceMode,
                                uiState.settings.micGain,
                                uiState.settings.voicePlaybackGain,
                                uiState.settings.micVadThreshold,
                                it,
                                uiState.settings.micEchoCancel
                            )
                        },
                        modifier = Modifier.testTag("mic_always_tx_toggle")
                    )
                }

                LinearProgressIndicator(
                    progress = { micLevel },
                    color = if (micLevel > 0.85f) VhsColors.RecRed else VhsColors.GlitchMint,
                    trackColor = VhsColors.BorderMuted.copy(alpha = 0.4f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .testTag("mic_level_meter")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (micTesting) {
                                micTesting = false
                                onStopMicTest()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onMicPermissionResult(true)
                                    micTesting = true
                                } else {
                                    micTestPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (micTesting) VhsColors.GlitchMint.copy(alpha = 0.22f) else Color.Transparent,
                            contentColor = if (micTesting) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("mic_test_btn")
                    ) {
                        Text(
                            text = if (micTesting) "DETENER PRUEBA" else "PROBAR MIC",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = { micLoopback = !micLoopback },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (micLoopback) VhsColors.AmberWarn.copy(alpha = 0.22f) else Color.Transparent,
                            contentColor = if (micLoopback) VhsColors.AmberWarn else VhsColors.MutedText
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("mic_loopback_btn")
                    ) {
                        Text(
                            text = if (micLoopback) "OÍRME: SÍ" else "OÍRME: NO",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }

            // Cuenta Cloud (Invitado / Vinculado con Google)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .border(
                        1.dp,
                        if (uiState.account.isLinked) VhsColors.GlitchMint.copy(alpha = 0.7f) else VhsColors.BorderMuted,
                        RoundedCornerShape(4.dp)
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = uiState.account.badgeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (uiState.account.isLinked) VhsColors.GlitchMint else VhsColors.AmberWarn
                    )
                    Text(
                        text = uiState.cloudBackendLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                }
                uiState.account.statusNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.AmberWarn,
                        maxLines = 3
                    )
                }
                if (!uiState.account.isLinked) {
                    OutlinedButton(
                        onClick = onLinkGoogle,
                        enabled = !uiState.account.isBusy,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_link_google_btn")
                    ) {
                        Text(
                            text = if (uiState.account.isBusy) "CONECTANDO..." else "VINCULAR CON GOOGLE",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.PhosphorWhite
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onSignOutGoogle,
                        enabled = !uiState.account.isBusy,
                        shape = RoundedCornerShape(4.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, VhsColors.RecRed.copy(alpha = 0.8f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_sign_out_google_btn")
                    ) {
                        Text(
                            text = "CERRAR SESIÓN DE GOOGLE",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.RecRed
                        )
                    }
                }
            }

            // Actualizaciones desde GitHub Releases (descarga segura en navegador, sin permisos extra)
            val upd = uiState.updateState
            var repoInput by remember(upd.repo) { mutableStateOf(upd.repo) }
            val updStatusText = when (upd.status) {
                UpdateCheckStatus.IDLE -> "Listo para comprobar"
                UpdateCheckStatus.UNCONFIGURED -> "Sin repositorio configurado"
                UpdateCheckStatus.CHECKING -> "Buscando nueva versión..."
                UpdateCheckStatus.UP_TO_DATE -> "Al día (v${upd.latestVersion ?: upd.currentVersion})"
                UpdateCheckStatus.AVAILABLE -> "¡Nueva versión v${upd.latestVersion} disponible!"
                UpdateCheckStatus.ERROR -> upd.errorMessage ?: "Error al comprobar"
            }
            val updStatusColor = when (upd.status) {
                UpdateCheckStatus.AVAILABLE -> VhsColors.AmberWarn
                UpdateCheckStatus.UP_TO_DATE -> VhsColors.MustardYellow
                UpdateCheckStatus.ERROR -> VhsColors.RecRed
                UpdateCheckStatus.CHECKING -> VhsColors.PhosphorWhite
                else -> VhsColors.MutedText
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .border(
                        width = 1.dp,
                        color = if (upd.status == UpdateCheckStatus.AVAILABLE) VhsColors.AmberWarn else VhsColors.BorderMuted,
                        shape = RoundedCornerShape(4.dp)
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ACTUALIZACIONES (GITHUB)",
                        style = MaterialTheme.typography.labelMedium,
                        color = VhsColors.MustardYellow
                    )
                    Text(
                        text = "v${upd.currentVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MutedText
                    )
                }
                Text(
                    text = updStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = updStatusColor
                )
                if (upd.isRepoFixed) {
                    Text(
                        text = "Repositorio: ${upd.repo}",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite
                    )
                    OutlinedButton(
                        onClick = onCheckAppUpdate,
                        enabled = upd.status != UpdateCheckStatus.CHECKING,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("update_check_btn")
                    ) {
                        Icon(
                            Icons.Filled.Replay,
                            contentDescription = null,
                            tint = VhsColors.MustardYellow,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (upd.status == UpdateCheckStatus.CHECKING) "BUSCANDO..." else "BUSCAR ACTUALIZACIÓN",
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.PhosphorWhite,
                            maxLines = 1
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = "usuario/repo",
                                style = MaterialTheme.typography.labelSmall,
                                color = VhsColors.MutedText
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = VhsColors.MustardYellow,
                            unfocusedBorderColor = VhsColors.BorderMuted,
                            focusedTextColor = VhsColors.PhosphorWhite,
                            unfocusedTextColor = VhsColors.PhosphorWhite,
                            cursorColor = VhsColors.MustardYellow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_repo_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSaveUpdateRepo(repoInput) },
                            enabled = upd.status != UpdateCheckStatus.CHECKING,
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("update_check_btn")
                        ) {
                            Text(
                                text = if (upd.status == UpdateCheckStatus.CHECKING) "BUSCANDO..." else "GUARDAR Y BUSCAR",
                                style = MaterialTheme.typography.labelSmall,
                                color = VhsColors.PhosphorWhite,
                                maxLines = 1
                            )
                        }
                        if (upd.repo.isNotEmpty() && upd.status != UpdateCheckStatus.CHECKING) {
                            OutlinedButton(
                                onClick = onCheckAppUpdate,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("update_refresh_btn")
                            ) {
                                Icon(
                                    Icons.Filled.Replay,
                                    contentDescription = "Volver a comprobar",
                                    tint = VhsColors.MustardYellow,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                if (upd.status == UpdateCheckStatus.AVAILABLE) {
                    if (!upd.releaseNotes.isNullOrBlank()) {
                        Text(
                            text = upd.releaseNotes,
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.PhosphorWhite,
                            maxLines = 3
                        )
                    }
                    val assetSummary = buildString {
                        if (!upd.apkAssetName.isNullOrBlank()) append(upd.apkAssetName)
                        if (upd.apkSizeMb != null) {
                            if (isNotEmpty()) append(" · ")
                            append(String.format(Locale.US, "%.1f MB", upd.apkSizeMb))
                        }
                    }
                    if (assetSummary.isNotEmpty()) {
                        Text(
                            text = assetSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = VhsColors.MutedText,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = onOpenAppUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VhsColors.AmberWarn,
                            contentColor = VhsColors.BgVoid
                        ),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("update_download_btn")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "DESCARGAR APK (NAVEGADOR)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                Text(
                    text = "Se abre la descarga oficial de GitHub Releases en tu navegador.",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
            }

            // Guía de controles externos (auto-detectados)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "CONTROLES EXTERNOS (AUTO-DETECTADOS)",
                    style = MaterialTheme.typography.labelMedium,
                    color = VhsColors.MustardYellow
                )
                Text(
                    text = "TECLADO: WASD/Flechas mover · Shift correr · Espacio saltar · C/Ctrl sigilo · E interactuar · Q desmontar · F linterna · 1–5 equipo · R radio/rotar · Z/X/G construir · I/Tab mochila · K fabricar · M mapa · V mic · T PTT · Esc pausa",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.PhosphorWhite
                )
                Text(
                    text = "MOUSE: Mover cámara (clic captura puntero, Esc libera) · Rueda cambiar equipo/rotar · Izq interactuar/desmontar · Der linterna/cancelar · Medio snap",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
                Text(
                    text = "GAMEPAD: L-Stick mover · R-Stick cámara · A saltar/colocar · B sigilo/cancelar · X interactuar · Y linterna · L1/R1 equipo/rotar · L2 desmontar · R2 PTT/colocar · L3 correr · R3 mic/snap · D-Pad inv/mapa/equipo · Select mapa · Start pausa",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.MustardYellow,
                        contentColor = VhsColors.BgVoid
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("settings_close_btn")
                ) {
                    Text(stringResource(R.string.pause_resume), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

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
    enabled: Boolean = true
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
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(18.dp))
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

private fun formatTime(seconds: Float): String {
    val total = seconds.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
