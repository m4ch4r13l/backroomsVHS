package com.backrooms.vhs.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Stairs
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.render.HudSnapshot
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.LevelType

/**
 * Compact collapsible Creative Mode dev panel for Level 0 / Level 1 floor testing,
 * jumping to the nearest bidirectional stair, and cycling the blackout state.
 */
@Composable
fun CreativeDebugPanel(
    hud: HudSnapshot,
    debugRemotePlayer: Boolean,
    onSwitchLevelFloor: (LevelType, Int) -> Unit,
    onTeleportToNearestStair: () -> Unit,
    onCyclePowerState: () -> Unit,
    onDebugRemotePlayerChanged: (Boolean) -> Unit,
    onToggleDebugHowler: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    val floorBadge = if (hud.level == LevelType.LEVEL_1) {
        val f = if (hud.level1Floor > 0) "+${hud.level1Floor}" else "${hud.level1Floor}"
        "N1 P$f"
    } else {
        "N${hud.level.id}"
    }

    val powerColor = when (hud.level1PowerState) {
        Level1PowerState.LIGHT_ON -> BackroomsUiTheme.AccentMint
        Level1PowerState.FLICKER -> BackroomsUiTheme.AccentAmber
        Level1PowerState.BLACKOUT -> BackroomsUiTheme.AccentRed
    }

    Column(
        modifier = modifier.widthIn(max = 320.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Collapsible trigger chip (>= 48.dp touch target)
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.90f), BackroomsUiTheme.ChipShape)
                .border(1.dp, VhsColors.GlitchMint.copy(alpha = 0.75f), BackroomsUiTheme.ChipShape)
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("creative_debug_toggle_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = "Herramientas Creativo",
                tint = VhsColors.GlitchMint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "DEV · $floorBadge",
                style = MaterialTheme.typography.labelSmall,
                color = VhsColors.GlitchMint,
                maxLines = 1
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Ocultar panel Creativo" else "Mostrar panel Creativo",
                tint = VhsColors.GlitchMint,
                modifier = Modifier.size(18.dp)
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.PanelSolid.copy(alpha = 0.94f), RoundedCornerShape(6.dp))
                    .border(1.dp, VhsColors.GlitchMint.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Level & floor selector row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FloorSelectButton(
                        label = "N0",
                        selected = hud.level == LevelType.LEVEL_0,
                        onClick = { onSwitchLevelFloor(LevelType.LEVEL_0, 0) },
                        testTag = "creative_btn_n0",
                        modifier = Modifier.weight(1f)
                    )
                    FloorSelectButton(
                        label = "L1 -1",
                        selected = hud.level == LevelType.LEVEL_1 && hud.level1Floor == -1,
                        onClick = { onSwitchLevelFloor(LevelType.LEVEL_1, -1) },
                        testTag = "creative_btn_l1_m1",
                        modifier = Modifier.weight(1f)
                    )
                    FloorSelectButton(
                        label = "L1 0",
                        selected = hud.level == LevelType.LEVEL_1 && hud.level1Floor == 0,
                        onClick = { onSwitchLevelFloor(LevelType.LEVEL_1, 0) },
                        testTag = "creative_btn_l1_0",
                        modifier = Modifier.weight(1f)
                    )
                    FloorSelectButton(
                        label = "L1 +1",
                        selected = hud.level == LevelType.LEVEL_1 && hud.level1Floor == 1,
                        onClick = { onSwitchLevelFloor(LevelType.LEVEL_1, 1) },
                        testTag = "creative_btn_l1_p1",
                        modifier = Modifier.weight(1f)
                    )
                }

                // Utility actions row: nearest stair + blackout cycle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onTeleportToNearestStair,
                        enabled = hud.level == LevelType.LEVEL_0 || hud.level == LevelType.LEVEL_1,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = VhsColors.PanelBg,
                            contentColor = VhsColors.MustardYellow,
                            disabledContentColor = VhsColors.MutedText.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("creative_btn_stair")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stairs,
                            contentDescription = "Ir a escalera",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (hud.level == LevelType.LEVEL_0) "ESC → N1" else "ESCALERA",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onCyclePowerState,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = powerColor.copy(alpha = 0.16f),
                            contentColor = powerColor
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("creative_btn_power")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ElectricBolt,
                            contentDescription = "Cambiar estado de energía",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = hud.level1PowerState.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            maxLines = 1
                        )
                    }
                }

                // Jugador de prueba (3ª persona) toggle (moved out of general Settings)
                OutlinedButton(
                    onClick = { onDebugRemotePlayerChanged(!debugRemotePlayer) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (debugRemotePlayer) VhsColors.GlitchMint.copy(alpha = 0.20f) else VhsColors.PanelBg,
                        contentColor = if (debugRemotePlayer) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("creative_btn_debug_player")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = "Jugador de prueba 3ª persona",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (debugRemotePlayer) "JUGADOR DE PRUEBA (3ªP): ON" else "JUGADOR DE PRUEBA (3ªP): OFF",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        maxLines = 1
                    )
                }

                // Level 0 Howler (Bacteria) spawn/despawn & live FSM state inspection (Creative DEV only)
                if (hud.level == LevelType.LEVEL_0) {
                    val howlerColor = when {
                        !hud.howlerActive -> VhsColors.PhosphorWhite
                        hud.howlerState == com.backrooms.vhs.game.HowlerState.CHASE -> BackroomsUiTheme.AccentRed
                        hud.howlerState == com.backrooms.vhs.game.HowlerState.BLINDED -> BackroomsUiTheme.AccentAmber
                        hud.howlerState == com.backrooms.vhs.game.HowlerState.INVESTIGATE_NOISE -> VhsColors.MustardYellow
                        else -> VhsColors.GlitchMint
                    }
                    OutlinedButton(
                        onClick = onToggleDebugHowler,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (hud.howlerActive) howlerColor.copy(alpha = 0.20f) else VhsColors.PanelBg,
                            contentColor = howlerColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("creative_btn_toggle_howler")
                    ) {
                        val btnLabel = if (hud.howlerActive) {
                            "QUITAR HOWLER · ${hud.howlerState.name} (${hud.howlerDistance.toInt()}m)"
                        } else {
                            "SPAWNEAR HOWLER (NIVEL 0)"
                        }
                        Text(
                            text = btnLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            maxLines = 1
                        )
                    }
                }

                // Compact live telemetry readout
                val zonePart = if (hud.level == LevelType.LEVEL_1 && hud.level1ZoneName.isNotEmpty()) {
                    " · ${hud.level1ZoneName}"
                } else ""
                val entityPart = when {
                    hud.level == LevelType.LEVEL_0 && hud.howlerActive ->
                        " · Howler: ${hud.howlerState.name}"
                    hud.level == LevelType.LEVEL_1 && hud.level1EntityName.isNotEmpty() && !hud.creativeMode ->
                        " · ${hud.level1EntityName}"
                    else -> ""
                }
                Text(
                    text = "$floorBadge$zonePart · Act: ${hud.activeChunksCount} | Prev: ${hud.portalPreviewCount}$entityPart",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp),
                    color = VhsColors.MutedText,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun FloorSelectButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) VhsColors.GlitchMint.copy(alpha = 0.24f) else VhsColors.PanelBg
    val fg = if (selected) VhsColors.GlitchMint else VhsColors.PhosphorWhite
    val border = if (selected) VhsColors.GlitchMint else VhsColors.BorderMuted
    Box(
        modifier = modifier
            .height(48.dp)
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * Interactive dialog card for settlement merchant/guide NPCs inside rare SPLIT_3_ROOMS settlements.
 */
@Composable
fun NpcDialogOverlay(
    dialog: NpcDialogState,
    onClaimSupplies: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.52f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 420.dp)
                .padding(horizontal = 20.dp)
                .background(BackroomsUiTheme.PanelSolid, RoundedCornerShape(8.dp))
                .border(1.5.dp, VhsColors.MustardYellow.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                .clickable(enabled = false) {}
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = "NPC del refugio",
                        tint = VhsColors.MustardYellow,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = dialog.role.uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = VhsColors.MustardYellow
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("npc_close_icon_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cerrar diálogo",
                        tint = VhsColors.PhosphorWhite
                    )
                }
            }

            Text(
                text = dialog.dialogue,
                style = MaterialTheme.typography.bodyMedium,
                color = VhsColors.PhosphorWhite
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.PanelBg, RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.GlitchMint.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Stairs,
                    contentDescription = "Pista de escalera",
                    tint = VhsColors.GlitchMint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = dialog.stairHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.GlitchMint
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onClaimSupplies,
                    enabled = dialog.canClaimSupplies,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.HealthGreen,
                        contentColor = VhsColors.BgVoid,
                        disabledContainerColor = VhsColors.PanelBg,
                        disabledContentColor = VhsColors.MutedText
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("npc_claim_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocalHospital,
                        contentDescription = "Recibir curación y suministros",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (dialog.canClaimSupplies) "CURAR / SUMINISTROS" else dialog.cooldownText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("npc_close_btn")
                ) {
                    Text("CERRAR", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
