package com.backrooms.vhs.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.ExitHint
import com.backrooms.vhs.game.SaveSlotMeta
import com.backrooms.vhs.game.VhsLore
import com.backrooms.vhs.map.ExploredCellSnapshot
import com.backrooms.vhs.map.MapMarker
import com.backrooms.vhs.network.UpdateCheckStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

private fun formatContinueSubtitle(slot: SaveSlotMeta): String {
    val trimmed = slot.label.trim()
    val defaultSeedName = "Partida #${slot.seed}"
    val matchesSeed = trimmed.isBlank() ||
        trimmed.equals(defaultSeedName, ignoreCase = true) ||
        trimmed == "#${slot.seed}" ||
        trimmed == slot.seed.toString()
    return if (matchesSeed) {
        "Nivel ${slot.levelId} · Semilla #${slot.seed}"
    } else {
        "$trimmed · Nivel ${slot.levelId} · #${slot.seed}"
    }
}

@Composable
fun MainMenuOverlay(
    uiState: GameUiState,
    onContinue: () -> Unit,
    onNewGameCreate: (label: String, seed: Long, creative: Boolean, exitChunkDistance: Int) -> Unit,
    onOpenSaveSelect: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccountSettings: () -> Unit = onOpenSettings,
    onOpenMultiplayer: () -> Unit = {},
    onOpenAppUpdate: () -> Unit = {},
    onSeedChanged: (String) -> Unit,
    onRandomSeed: () -> Unit
) {
    var showNewModal by remember { mutableStateOf(false) }
    val hasSaves = uiState.saveSlots.isNotEmpty()
    val latestSlot = uiState.saveSlots.firstOrNull { it.id == uiState.lastActiveSlotId }
        ?: uiState.saveSlots.firstOrNull()
    val acct = uiState.account
    val profileChipLabel = if (acct.isLinked) {
        "CLOUD · ${acct.displayName}"
    } else {
        "INVITADO"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Top VHS corner readouts + only floating controls (profile chip & single Settings gear)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Box(modifier = Modifier.size(9.dp).background(VhsColors.RecRed, CircleShape))
                Text("REC · SP", style = MaterialTheme.typography.headlineMedium, color = VhsColors.PhosphorWhite)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (uiState.updateState.status == UpdateCheckStatus.AVAILABLE) {
                    Button(
                        onClick = onOpenAppUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VhsColors.AmberWarn,
                            contentColor = VhsColors.BgVoid
                        ),
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("title_update_btn")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "ACTUALIZAR v${uiState.updateState.latestVersion ?: ""}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }

                // Compact profile/cloud chip -> opens Settings directly on CUENTA / APP
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(VhsColors.PanelBg.copy(alpha = 0.84f))
                        .border(
                            1.dp,
                            if (acct.isLinked) VhsColors.GlitchMint.copy(alpha = 0.75f) else VhsColors.BorderBright,
                            RoundedCornerShape(4.dp)
                        )
                        .clickable(onClick = onOpenAccountSettings)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("title_account_chip")
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                if (acct.isLinked) VhsColors.GlitchMint else VhsColors.AmberWarn,
                                CircleShape
                            )
                    )
                    Text(
                        text = profileChipLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (acct.isLinked) VhsColors.GlitchMint else VhsColors.PhosphorWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp)
                    )
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .background(VhsColors.PanelBg.copy(alpha = 0.84f), RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderBright, RoundedCornerShape(4.dp))
                        .testTag("title_settings_btn")
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = "Ajustes", tint = VhsColors.PhosphorWhite)
                }
            }
        }

        uiState.toastMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelSmall,
                color = VhsColors.AmberWarn,
                maxLines = 2,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp, start = 48.dp, end = 48.dp)
                    .background(VhsColors.BgVoid.copy(alpha = 0.90f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.AmberWarn.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // Compact single-view left menu panel (zero scroll in landscape; right side showcases 3D world)
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(336.dp)
                .background(VhsColors.PanelBg.copy(alpha = 0.88f), RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.BorderBright, RoundedCornerShape(6.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "BACKROOMS VHS",
                    style = MaterialTheme.typography.displayLarge,
                    color = VhsColors.MustardYellow,
                    maxLines = 1
                )
                Text(
                    text = "CINTA PROCEDURAL · NIVEL 0-2 · v${uiState.updateState.currentVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText,
                    maxLines = 1
                )
            }

            // Dominant primary action: CONTINUAR (or NUEVA PARTIDA if no saves exist yet)
            if (hasSaves && latestSlot != null) {
                Button(
                    onClick = onContinue,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.MustardYellow,
                        contentColor = VhsColors.BgVoid
                    ),
                    shape = RoundedCornerShape(4.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("continue_game_btn")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text("CONTINUAR", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            text = formatContinueSubtitle(latestSlot),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = VhsColors.BgVoid.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Side-by-side row: + NUEVA and CARGAR (N)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasSaves) {
                    OutlinedButton(
                        onClick = { showNewModal = true },
                        shape = RoundedCornerShape(4.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, VhsColors.MustardYellow.copy(alpha = 0.78f)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("start_game_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = VhsColors.MustardYellow, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("NUEVA", style = MaterialTheme.typography.labelSmall, color = VhsColors.MustardYellow, maxLines = 1)
                    }
                } else {
                    Button(
                        onClick = { showNewModal = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VhsColors.MustardYellow,
                            contentColor = VhsColors.BgVoid
                        ),
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("start_game_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("NUEVA", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = onOpenSaveSelect,
                    shape = RoundedCornerShape(4.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_saves_btn")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = VhsColors.PhosphorWhite, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "CARGAR (${uiState.saveSlots.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                }
            }

            // Full-width Multiplayer button (teal accent; houses Modo Online inside its modal)
            OutlinedButton(
                onClick = onOpenMultiplayer,
                shape = RoundedCornerShape(4.dp),
                border = androidx.compose.foundation.BorderStroke(1.2.dp, VhsColors.GlitchMint.copy(alpha = 0.80f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = VhsColors.GlitchMint.copy(alpha = 0.10f),
                    contentColor = VhsColors.GlitchMint
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("menu_multiplayer_btn")
            ) {
                Icon(Icons.Filled.Lan, contentDescription = null, tint = VhsColors.GlitchMint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("MULTIJUGADOR", style = MaterialTheme.typography.titleMedium, color = VhsColors.GlitchMint, maxLines = 1)
            }
        }

        if (showNewModal) {
            NewSaveDialog(
                seedInput = uiState.seedInput,
                defaultCreative = false,
                defaultExitDistance = GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE,
                onSeedChanged = onSeedChanged,
                onRandomSeed = onRandomSeed,
                onCreate = { label, seed, creative, exitDist ->
                    showNewModal = false
                    onNewGameCreate(label, seed, creative, exitDist)
                },
                onDismiss = { showNewModal = false }
            )
        }
    }
}

@Composable
fun NewSaveDialog(
    seedInput: String,
    defaultCreative: Boolean,
    defaultExitDistance: Int = GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE,
    onSeedChanged: (String) -> Unit,
    onRandomSeed: () -> Unit,
    onCreate: (label: String, seed: Long, creative: Boolean, exitChunkDistance: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf("") }
    var creative by remember { mutableStateOf(defaultCreative) }
    var exitDistance by remember {
        mutableIntStateOf(
            if (defaultExitDistance in EXIT_DISTANCE_PRESETS) defaultExitDistance else GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.82f))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.MustardYellow, RoundedCornerShape(6.dp))
                .clickable(enabled = false) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NUEVA CINTA / PARTIDA",
                    style = MaterialTheme.typography.headlineMedium,
                    color = VhsColors.MustardYellow
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("new_save_close_btn")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar", tint = VhsColors.MutedText)
                }
            }

            // Compact 1-row inputs: Name + Seed + Random dice
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(24) },
                    label = { Text("Nombre (opcional)", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VhsColors.MustardYellow,
                        unfocusedBorderColor = VhsColors.BorderMuted,
                        focusedTextColor = VhsColors.PhosphorWhite,
                        unfocusedTextColor = VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier.weight(1.1f).testTag("new_save_name_input")
                )
                OutlinedTextField(
                    value = seedInput,
                    onValueChange = onSeedChanged,
                    label = { Text("Semilla", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VhsColors.MustardYellow,
                        unfocusedBorderColor = VhsColors.BorderMuted,
                        focusedTextColor = VhsColors.PhosphorWhite,
                        unfocusedTextColor = VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier.weight(0.85f).testTag("seed_input")
                )
                IconButton(
                    onClick = onRandomSeed,
                    modifier = Modifier
                        .size(48.dp)
                        .background(VhsColors.PanelBg, RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                        .testTag("random_seed_btn")
                ) {
                    Icon(Icons.Filled.Casino, contentDescription = "Semilla aleatoria", tint = VhsColors.MustardYellow)
                }
            }

            // Mode toggle with crisp non-truncating subtitle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (!creative) VhsColors.MustardYellow.copy(alpha = 0.20f) else VhsColors.BgVoid.copy(alpha = 0.55f))
                        .border(
                            width = if (!creative) 1.5.dp else 1.dp,
                            color = if (!creative) VhsColors.MustardYellow else VhsColors.BorderMuted,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .clickable { creative = false }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("mode_survival_btn"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "SUPERVIVENCIA",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (!creative) VhsColors.MustardYellow else VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                    Text(
                        text = "Salud, cordura y botín real",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = VhsColors.MutedText,
                        maxLines = 2
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (creative) VhsColors.GlitchMint.copy(alpha = 0.20f) else VhsColors.BgVoid.copy(alpha = 0.55f))
                        .border(
                            width = if (creative) 1.5.dp else 1.dp,
                            color = if (creative) VhsColors.GlitchMint else VhsColors.BorderMuted,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .clickable { creative = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("mode_creative_btn"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "CREATIVO",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (creative) VhsColors.GlitchMint else VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                    Text(
                        text = "Ítems infinitos y panel Debug",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = VhsColors.MutedText,
                        maxLines = 2
                    )
                }
            }

            // Per-world map setting: Distancia de salidas (exact presets 4 | 30 | 50 | 80 | 100)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.BgVoid.copy(alpha = 0.52f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DISTANCIA DE SALIDAS",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite
                    )
                    Text(
                        text = "$exitDistance chunks",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MustardYellow,
                        modifier = Modifier
                            .background(VhsColors.MustardYellow.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                            .border(1.dp, VhsColors.MustardYellow.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EXIT_DISTANCE_PRESETS.forEach { preset ->
                        val selected = exitDistance == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (selected) VhsColors.MustardYellow.copy(alpha = 0.24f)
                                    else VhsColors.PanelBg.copy(alpha = 0.7f)
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) VhsColors.MustardYellow else VhsColors.BorderMuted,
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .clickable { exitDistance = preset }
                                .testTag("exit_dist_preset_$preset"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$preset",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) VhsColors.MustardYellow else VhsColors.PhosphorWhite,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("CANCELAR", style = MaterialTheme.typography.labelSmall, color = VhsColors.MutedText)
                }
                Button(
                    onClick = {
                        val seed = seedInput.toLongOrNull() ?: 199807L
                        onCreate(label.trim(), seed, creative, exitDistance)
                    },
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VhsColors.MustardYellow,
                        contentColor = VhsColors.BgVoid
                    ),
                    modifier = Modifier.weight(1.3f).height(48.dp).testTag("confirm_new_save_btn")
                ) {
                    Text("INICIAR PARTIDA", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
fun SaveSelectOverlay(
    slots: List<SaveSlotMeta>,
    seedInput: String,
    defaultCreative: Boolean,
    onSeedChanged: (String) -> Unit,
    onRandomSeed: () -> Unit,
    onLoadSlot: (String) -> Unit,
    onDeleteSlot: (String) -> Unit,
    onCreateSlot: (label: String, seed: Long, creative: Boolean, exitChunkDistance: Int) -> Unit,
    onBack: () -> Unit
) {
    var showNewModal by remember { mutableStateOf(false) }
    var pendingDeleteSlot by remember { mutableStateOf<SaveSlotMeta?>(null) }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yy · HH:mm", Locale.getDefault()) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.BorderBright, RoundedCornerShape(6.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PARTIDAS GUARDADAS", style = MaterialTheme.typography.headlineMedium, color = VhsColors.MustardYellow)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { showNewModal = true },
                        colors = ButtonDefaults.buttonColors(containerColor = VhsColors.GlitchMint, contentColor = VhsColors.BgVoid),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.height(48.dp).testTag("saves_new_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("NUEVA", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("saves_close_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Volver", tint = VhsColors.PhosphorWhite)
                    }
                }
            }

            if (slots.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No hay cintas guardadas todavía.\nPulsa NUEVA para empezar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VhsColors.MutedText
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(slots, key = { it.id }) { slot ->
                        val dateText = remember(slot.updatedAtMs) { dateFmt.format(Date(slot.updatedAtMs)) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(VhsColors.PanelBg, RoundedCornerShape(4.dp))
                                .border(
                                    1.dp,
                                    if (slot.creativeMode) VhsColors.GlitchMint.copy(alpha = 0.6f) else VhsColors.BorderMuted,
                                    RoundedCornerShape(4.dp)
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = slot.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = VhsColors.PhosphorWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (slot.creativeMode) "CREATIVO" else "SUPERVIVENCIA",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = if (slot.creativeMode) VhsColors.GlitchMint else VhsColors.MustardYellow,
                                        modifier = Modifier
                                            .border(
                                                1.dp,
                                                if (slot.creativeMode) VhsColors.GlitchMint else VhsColors.MustardYellow,
                                                RoundedCornerShape(3.dp)
                                            )
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Text(
                                    text = "Nivel ${slot.levelId} · $dateText · Salidas: ${slot.exitChunkDistance} chunks · #${slot.seed}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VhsColors.MutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(Modifier.width(10.dp))

                            // Clear visual separation between CARGAR and Delete to prevent accidental taps
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = { onLoadSlot(slot.id) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = VhsColors.MustardYellow,
                                        contentColor = VhsColors.BgVoid
                                    ),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.height(48.dp).testTag("load_slot_${slot.id}")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("CARGAR", style = MaterialTheme.typography.labelSmall)
                                }

                                Spacer(Modifier.width(16.dp))
                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(28.dp)
                                        .background(VhsColors.BorderMuted)
                                )
                                Spacer(Modifier.width(12.dp))

                                IconButton(
                                    onClick = { pendingDeleteSlot = slot },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(VhsColors.RecRed.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
                                        .border(1.dp, VhsColors.RecRed.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                        .testTag("delete_slot_${slot.id}")
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Eliminar partida", tint = VhsColors.RecRed)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showNewModal) {
            NewSaveDialog(
                seedInput = seedInput,
                defaultCreative = defaultCreative,
                defaultExitDistance = GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE,
                onSeedChanged = onSeedChanged,
                onRandomSeed = onRandomSeed,
                onCreate = { label, seed, creative, exitDist ->
                    showNewModal = false
                    onCreateSlot(label, seed, creative, exitDist)
                },
                onDismiss = { showNewModal = false }
            )
        }

        // Dedicated confirmation dialog before deleting any saved game
        pendingDeleteSlot?.let { target ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(VhsColors.BgVoid.copy(alpha = 0.78f))
                    .clickable { pendingDeleteSlot = null },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                        .border(1.5.dp, VhsColors.RecRed, RoundedCornerShape(6.dp))
                        .clickable(enabled = false) {}
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "ELIMINAR PARTIDA",
                        style = MaterialTheme.typography.headlineMedium,
                        color = VhsColors.RecRed
                    )
                    Text(
                        text = "¿Seguro que quieres borrar \"${target.label}\" (Nivel ${target.levelId})? Esta acción no se puede deshacer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = VhsColors.PhosphorWhite
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { pendingDeleteSlot = null },
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("confirm_delete_cancel_btn")
                        ) {
                            Text("CANCELAR", style = MaterialTheme.typography.labelSmall, color = VhsColors.PhosphorWhite)
                        }
                        Button(
                            onClick = {
                                val id = target.id
                                pendingDeleteSlot = null
                                onDeleteSlot(id)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VhsColors.RecRed,
                                contentColor = VhsColors.PhosphorWhite
                            ),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("confirm_delete_ok_btn")
                        ) {
                            Text("ELIMINAR", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PauseOverlay(
    slotLabel: String,
    seed: Long = 199807L,
    levelLabel: String = "N0",
    floorLabel: String? = null,
    creativeMode: Boolean = false,
    isCloudOnlineMode: Boolean = false,
    exitChunkDistance: Int = 100,
    hasUnsavedChanges: Boolean,
    saveStatusText: String?,
    debugOpen: Boolean = false,
    onToggleDebug: (() -> Unit)? = null,
    onResume: () -> Unit,
    onSave: () -> Unit,
    onSaveAndExit: () -> Unit,
    onOpenSettings: () -> Unit,
    onExitToMenuWithoutSave: () -> Unit,
    multiplayerBadge: String? = null,
    onLeaveMultiplayer: (() -> Unit)? = null
) {
    var showUnsavedConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.78f))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .clickable(onClick = onResume),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Column: Session metadata, save state, multiplayer & Creative Debug shortcut
            Column(
                modifier = Modifier.weight(0.95f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "PAUSA",
                        style = MaterialTheme.typography.headlineLarge,
                        color = BackroomsUiTheme.AccentMustard
                    )
                    val modeTag = when {
                        isCloudOnlineMode -> "ONLINE"
                        creativeMode -> "CREATIVO"
                        else -> "SUPERVIV."
                    }
                    val modeColor = when {
                        isCloudOnlineMode -> BackroomsUiTheme.AccentAmber
                        creativeMode -> BackroomsUiTheme.AccentMint
                        else -> BackroomsUiTheme.AccentMustard
                    }
                    Text(
                        text = modeTag,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = modeColor,
                        modifier = Modifier
                            .background(modeColor.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                            .border(1.dp, modeColor.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Text(
                    text = slotLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = BackroomsUiTheme.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BackroomsUiTheme.SurfaceDark.copy(alpha = 0.85f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val zoneLine = if (floorLabel != null) "$levelLabel · $floorLabel" else levelLabel
                    Text(
                        text = "UBICACIÓN: $zoneLine",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "SEMILLA #$seed · SALIDAS $exitChunkDistance ch",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BackroomsUiTheme.TextMuted,
                        maxLines = 1
                    )
                    val stateLabel = saveStatusText ?: if (hasUnsavedChanges) "Cambios sin guardar" else "Progreso guardado"
                    val stateColor = when {
                        saveStatusText != null -> BackroomsUiTheme.AccentMint
                        hasUnsavedChanges -> BackroomsUiTheme.AccentAmber
                        else -> BackroomsUiTheme.AccentMint
                    }
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = stateColor,
                        maxLines = 1
                    )
                }

                if (multiplayerBadge != null) {
                    Text(
                        text = multiplayerBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BackroomsUiTheme.AccentMint,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackroomsUiTheme.AccentMint.copy(alpha = 0.12f), BackroomsUiTheme.ChipShape)
                            .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.55f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }

                if (onLeaveMultiplayer != null) {
                    OutlinedButton(
                        onClick = onLeaveMultiplayer,
                        shape = BackroomsUiTheme.SlotShape,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pause_leave_mp_btn")
                    ) {
                        Text("SALIR DE SALA", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentRed)
                    }
                } else if (creativeMode && onToggleDebug != null) {
                    OutlinedButton(
                        onClick = onToggleDebug,
                        shape = BackroomsUiTheme.SlotShape,
                        border = androidx.compose.foundation.BorderStroke(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.72f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pause_debug_btn")
                    ) {
                        Text(
                            text = if (debugOpen) "PANEL DEBUG (ACTIVO)" else "ABRIR PANEL DEBUG",
                            style = MaterialTheme.typography.labelSmall,
                            color = BackroomsUiTheme.AccentMint,
                            maxLines = 1
                        )
                    }
                }
            }

            // Vertical divider
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(232.dp)
                    .background(BackroomsUiTheme.BorderMuted.copy(alpha = 0.6f))
            )

            // Right Column: Primary & secondary actions (all 48.dp touch targets, zero scroll)
            Column(
                modifier = Modifier.weight(1.05f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Button(
                    onClick = onResume,
                    shape = BackroomsUiTheme.SlotShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BackroomsUiTheme.AccentMustard,
                        contentColor = BackroomsUiTheme.BgVoid
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pause_resume_btn")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("REANUDAR", style = MaterialTheme.typography.titleMedium)
                }

                Button(
                    onClick = onSave,
                    shape = BackroomsUiTheme.SlotShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BackroomsUiTheme.AccentMint,
                        contentColor = BackroomsUiTheme.BgVoid
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pause_save_btn")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("GUARDAR PARTIDA", style = MaterialTheme.typography.titleMedium)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("pause_settings_btn")
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, tint = BackroomsUiTheme.AccentAmber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("AJUSTES", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = onSaveAndExit,
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.weight(1.25f).height(48.dp).testTag("pause_save_exit_btn")
                    ) {
                        Icon(Icons.Filled.Home, contentDescription = null, tint = BackroomsUiTheme.TextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("GUARDAR Y SALIR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary, maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = { if (hasUnsavedChanges) showUnsavedConfirm = true else onExitToMenuWithoutSave() },
                    shape = BackroomsUiTheme.SlotShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, BackroomsUiTheme.AccentRed.copy(alpha = 0.58f)),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pause_menu_btn")
                ) {
                    Text(
                        text = "SALIR SIN GUARDAR",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.AccentRed
                    )
                }
            }
        }

        if (showUnsavedConfirm) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(VhsColors.BgVoid.copy(alpha = 0.72f))
                    .clickable { showUnsavedConfirm = false },
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(340.dp)
                        .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                        .border(1.5.dp, VhsColors.RecRed, RoundedCornerShape(6.dp))
                        .clickable(enabled = false) {}
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Cambios sin guardar", style = MaterialTheme.typography.titleMedium, color = VhsColors.RecRed)
                    Text("¿Salir al menú principal sin guardar el progreso actual?", style = MaterialTheme.typography.bodyMedium, color = VhsColors.PhosphorWhite)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showUnsavedConfirm = false }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Text("CANCELAR", style = MaterialTheme.typography.labelSmall, color = VhsColors.PhosphorWhite)
                        }
                        Button(
                            onClick = { showUnsavedConfirm = false; onExitToMenuWithoutSave() },
                            colors = ButtonDefaults.buttonColors(containerColor = VhsColors.RecRed, contentColor = VhsColors.PhosphorWhite),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("SALIR", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CrtTerminalOverlay(
    foundTapeIds: Set<Int>,
    playedTapeIds: Set<Int>,
    exitHint: ExitHint,
    entityDistance: Float,
    entityBlinded: Boolean,
    visitedCells: List<ExploredCellSnapshot>,
    markers: List<MapMarker>,
    playerX: Float,
    playerZ: Float,
    playerYawRad: Float,
    onPlayTape: (Int) -> Unit,
    onClose: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0=VHS, 1=Mapa limpio, 2=Escáner
    var selectedTapeId by remember { mutableIntStateOf(foundTapeIds.firstOrNull() ?: 0) }
    var mapPanX by remember { mutableFloatStateOf(0f) }
    var mapPanZ by remember { mutableFloatStateOf(0f) }
    var mapZoom by remember { mutableFloatStateOf(1.0f) }
    val tape = VhsLore.tapeForId(selectedTapeId)
    val ownsSelected = foundTapeIds.contains(selectedTapeId)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelCrt, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.82f), BackroomsUiTheme.PanelShape)
                .padding(BackroomsUiTheme.PanelPadding),
            verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Tv, contentDescription = null, tint = BackroomsUiTheme.AccentMint)
                    Text(
                        text = "TERMINAL CRT · CENTRO DE REFUGIO",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.AccentMint,
                        maxLines = 1
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag("crt_close_btn")) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar CRT", tint = BackroomsUiTheme.TextPrimary)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CrtTabButton(Icons.Filled.Videocam, "CINTAS VHS (${foundTapeIds.size}/5)", activeTab == 0) { activeTab = 0 }
                CrtTabButton(Icons.Filled.Map, "MAPA LIMPIO", activeTab == 1) { activeTab = 1 }
                CrtTabButton(Icons.Filled.Radar, "ESCÁNER ESTÁTICA", activeTab == 2) { activeTab = 2 }
            }

            when (activeTab) {
                0 -> {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LazyColumn(modifier = Modifier.weight(0.38f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(VhsLore.tapes) { rec ->
                                val owned = foundTapeIds.contains(rec.id)
                                val played = playedTapeIds.contains(rec.id)
                                val sel = selectedTapeId == rec.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (sel) BackroomsUiTheme.AccentMint.copy(alpha = 0.2f) else BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                        .border(1.dp, if (sel) BackroomsUiTheme.AccentMint else BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                                        .clickable {
                                            selectedTapeId = rec.id
                                            if (owned) onPlayTape(rec.id)
                                        }
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (owned) rec.title else "BLOQUEADA · ${rec.code}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (owned) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted
                                        )
                                        Text(
                                            text = when {
                                                played -> "REPRODUCIDA"
                                                owned -> "LISTA PARA VER"
                                                else -> "Busca en ABANDONED/ANOMALY"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = if (owned) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted
                                        )
                                    }
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.62f)
                                .fillMaxHeight()
                                .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.45f), BackroomsUiTheme.SlotShape)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (ownsSelected) "${tape.code} · ${tape.title}" else "SIN SEÑAL DE CINTA",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (ownsSelected) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentRed
                                )
                                Text(
                                    text = if (ownsSelected) tape.logText else "Inserta una Cinta VHS encontrada en zonas ABANDONED o ANOMALY para decodificar su registro.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BackroomsUiTheme.TextPrimary
                                )
                            }

                            // Direction hint toward nearest EXIT_STAIRS / NOCLIP
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                    .border(1.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.6f), BackroomsUiTheme.SlotShape)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Canvas(modifier = Modifier.size(46.dp)) {
                                    val c = Offset(size.width / 2f, size.height / 2f)
                                    val r = size.width * 0.42f
                                    drawCircle(BackroomsUiTheme.AccentAmber.copy(alpha = 0.45f), radius = r, center = c, style = Stroke(2f))
                                    if (exitHint.found) {
                                        val ang = exitHint.angleRad
                                        val fx = sin(ang); val fz = -cos(ang)
                                        val rx = cos(ang); val rz = sin(ang)
                                        val p = Path().apply {
                                            moveTo(c.x + fx * r * 0.8f, c.y + fz * r * 0.8f)
                                            lineTo(c.x - fx * r * 0.45f + rx * r * 0.35f, c.y - fz * r * 0.45f + rz * r * 0.35f)
                                            lineTo(c.x - fx * r * 0.45f - rx * r * 0.35f, c.y - fz * r * 0.45f - rz * r * 0.35f)
                                            close()
                                        }
                                        drawPath(p, color = BackroomsUiTheme.AccentAmber)
                                    }
                                }
                                Column {
                                    Text(
                                        text = "PISTA DE SALIDA · ${exitHint.zoneLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BackroomsUiTheme.AccentAmber
                                    )
                                    Text(
                                        text = if (exitHint.found) "Rumbo ${exitHint.directionLabel} · ~${exitHint.distanceMeters} m (Chunk ${exitHint.chunkX},${exitHint.chunkZ})" else "Aún sin señal dentro del rango de escaneo.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BackroomsUiTheme.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Single clean embedded map canvas (no double border, no second close X!)
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
                    ) {
                        ExplorationMapCanvas(
                            visitedCells = visitedCells,
                            markers = markers,
                            playerX = playerX,
                            playerZ = playerZ,
                            playerYawRad = playerYawRad,
                            panX = mapPanX,
                            panZ = mapPanZ,
                            zoom = mapZoom,
                            cleanMap = true,
                            onTransform = { dx, dz, gz ->
                                mapZoom = (mapZoom * gz).coerceIn(0.45f, 3.2f)
                                mapPanX += dx
                                mapPanZ += dz
                            },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                        Column(
                            modifier = Modifier
                                .width(172.dp)
                                .fillMaxHeight()
                                .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.35f), BackroomsUiTheme.SlotShape)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("SIN ESTÁTICA", style = MaterialTheme.typography.titleMedium, color = BackroomsUiTheme.AccentMint)
                                Text(
                                    text = "${visitedCells.size} celdas registradas",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BackroomsUiTheme.TextPrimary
                                )
                                Text(
                                    text = "Arrastra o pellizca para zoom",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BackroomsUiTheme.TextMuted
                                )
                            }
                            OutlinedButton(
                                onClick = { mapPanX = 0f; mapPanZ = 0f; mapZoom = 1f },
                                shape = BackroomsUiTheme.SlotShape,
                                modifier = Modifier.fillMaxWidth().height(BackroomsUiTheme.ButtonHeight).testTag("crt_map_center_btn")
                            ) {
                                Text("CENTRAR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMint)
                            }
                        }
                    }
                }

                2 -> {
                    val danger = ((28f - entityDistance) / 28f).coerceIn(0f, 1f)
                    val statusColor = when {
                        entityBlinded -> BackroomsUiTheme.AccentMint
                        entityDistance < 12f -> BackroomsUiTheme.AccentRed
                        entityDistance < 24f -> BackroomsUiTheme.AccentAmber
                        else -> BackroomsUiTheme.AccentMint
                    }
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            Canvas(modifier = Modifier.size(170.dp)) {
                                val c = Offset(size.width / 2f, size.height / 2f)
                                val maxR = size.width * 0.45f
                                for (f in floatArrayOf(0.33f, 0.66f, 1f)) {
                                    drawCircle(BackroomsUiTheme.AccentMint.copy(alpha = 0.35f), radius = maxR * f, center = c, style = Stroke(2f))
                                }
                                drawCircle(statusColor.copy(alpha = 0.25f + danger * 0.45f), radius = maxR * (0.2f + danger * 0.75f), center = c)
                                drawCircle(BackroomsUiTheme.TextPrimary, radius = 5f, center = c)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("ESCÁNER DE ESTÁTICA", style = MaterialTheme.typography.headlineMedium, color = statusColor)
                                Text(
                                    text = when {
                                        entityBlinded -> "INTERFERENCIA BAJA — Entidad desorientada"
                                        entityDistance > 50f -> "SECTOR DESPEJADO (> 50 m)"
                                        entityDistance < 12f -> "ALERTA CRÍTICA — Actividad muy cercana (~${entityDistance.toInt()} m)"
                                        else -> "SEÑAL INTERMITENTE — Ronda a ~${entityDistance.toInt()} m"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BackroomsUiTheme.TextPrimary
                                )
                                Text(
                                    text = "Nivel de estática: ${(danger * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BackroomsUiTheme.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CrtTabButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) VhsColors.GlitchMint else VhsColors.PanelBg,
            contentColor = if (selected) VhsColors.BgVoid else VhsColors.GlitchMint
        ),
        shape = RoundedCornerShape(4.dp),
        modifier = Modifier
            .height(48.dp)
            .border(1.dp, VhsColors.GlitchMint.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}
