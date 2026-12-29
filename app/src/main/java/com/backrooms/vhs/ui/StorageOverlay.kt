package com.backrooms.vhs.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.HOTBAR_SLOT_COUNT
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.STORAGE_CRATE_SLOTS

/**
 * Dual-grid Minecraft-style Storage Crate overlay:
 * Two 5×3 slot grids side-by-side (CAJA vs MOCHILA).
 * - Tap a slot to select, then tap MOVER ↔ or tap a destination slot in the opposite grid.
 * - Double-tap (or press TODO) to quick-transfer the entire stack immediately.
 */
@Composable
fun StorageOverlay(
    crateSlots: List<InventorySlot>,
    playerSlots: List<InventorySlot>,
    onTransferPlayerToCrate: (fromPlayerIdx: Int, toCrateIdx: Int?) -> Unit,
    onTransferCrateToPlayer: (fromCrateIdx: Int, toPlayerIdx: Int?) -> Unit,
    onClose: () -> Unit
) {
    // Selection tracks which side is selected: "crate" | "player" | null
    var selSide by remember { mutableStateOf<String?>(null) }
    var selIdx by remember { mutableIntStateOf(-1) }

    val usedCrate = crateSlots.count { it.item != null }
    val selectedStack = when (selSide) {
        "crate" -> crateSlots.getOrNull(selIdx)?.item
        "player" -> playerSlots.getOrNull(selIdx)?.item
        else -> null
    }

    fun handleCrateTap(idx: Int) {
        if (selSide == "player" && selIdx >= 0) {
            onTransferPlayerToCrate(selIdx, idx)
            selSide = null; selIdx = -1
        } else if (selSide == "crate" && selIdx == idx) {
            selSide = null; selIdx = -1
        } else {
            selSide = "crate"; selIdx = idx
        }
    }

    fun handlePlayerTap(idx: Int) {
        if (selSide == "crate" && selIdx >= 0) {
            onTransferCrateToPlayer(selIdx, idx)
            selSide = null; selIdx = -1
        } else if (selSide == "player" && selIdx == idx) {
            selSide = null; selIdx = -1
        } else {
            selSide = "player"; selIdx = idx
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.84f))
            .clickable(onClick = onClose)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.AccentAmber, BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(BackroomsUiTheme.PanelPadding),
            verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Inventory2, contentDescription = null, tint = BackroomsUiTheme.AccentAmber)
                    Text(
                        text = "CAJA DE ALMACENAMIENTO",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.AccentAmber,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp).testTag("storage_close_btn")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar caja", tint = BackroomsUiTheme.TextPrimary)
                }
            }

            // Two 5×3 grids side-by-side + center transfer button
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
            ) {
                // CAJA (15 slots)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.55f), BackroomsUiTheme.PanelShape)
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)
                ) {
                    Text(
                        text = "CAJA ($usedCrate/$STORAGE_CRATE_SLOTS)",
                        style = MaterialTheme.typography.titleMedium,
                        color = BackroomsUiTheme.AccentAmber
                    )
                    for (r in 0 until 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                            for (c in 0 until 5) {
                                val idx = r * 5 + c
                                val slot = crateSlots.getOrNull(idx) ?: InventorySlot(idx, null)
                                InventorySlotBox(
                                    slot = slot,
                                    selected = selSide == "crate" && selIdx == idx,
                                    size = 50.dp,
                                    testTag = "crate_slot_$idx",
                                    onClick = { handleCrateTap(idx) },
                                    onDoubleClick = if (slot.item != null) ({
                                        onTransferCrateToPlayer(idx, null)
                                        selSide = null; selIdx = -1
                                    }) else null
                                )
                            }
                        }
                    }
                }

                // Center transfer controls (>= 48dp touch targets)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (selSide == "player" && selIdx >= 0) {
                                onTransferPlayerToCrate(selIdx, null)
                            } else if (selSide == "crate" && selIdx >= 0) {
                                onTransferCrateToPlayer(selIdx, null)
                            }
                            selSide = null; selIdx = -1
                        },
                        enabled = selectedStack != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BackroomsUiTheme.AccentMint,
                            contentColor = BackroomsUiTheme.BgVoid,
                            disabledContainerColor = BackroomsUiTheme.SurfaceDark,
                            disabledContentColor = BackroomsUiTheme.TextMuted
                        ),
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(BackroomsUiTheme.ButtonHeight).width(88.dp).testTag("storage_move_btn")
                    ) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = "Mover slot", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("MOVER", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                    }
                    OutlinedButton(
                        onClick = {
                            if (selSide == "player" && selIdx >= 0) {
                                onTransferPlayerToCrate(selIdx, null)
                            } else if (selSide == "crate" && selIdx >= 0) {
                                onTransferCrateToPlayer(selIdx, null)
                            }
                            selSide = null; selIdx = -1
                        },
                        enabled = selectedStack != null,
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(BackroomsUiTheme.ButtonHeight).width(88.dp).testTag("storage_all_btn")
                    ) {
                        Text("TODO", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = if (selectedStack != null) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted)
                    }
                }

                // MOCHILA (15 backpack slots: indices 5..19)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)
                ) {
                    Text(
                        text = "MOCHILA (15)",
                        style = MaterialTheme.typography.titleMedium,
                        color = BackroomsUiTheme.AccentMustard
                    )
                    for (r in 0 until 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                            for (c in 0 until 5) {
                                val pIdx = HOTBAR_SLOT_COUNT + r * 5 + c
                                val slot = playerSlots.getOrNull(pIdx) ?: InventorySlot(pIdx, null)
                                InventorySlotBox(
                                    slot = slot,
                                    selected = selSide == "player" && selIdx == pIdx,
                                    size = 50.dp,
                                    testTag = "storage_bp_slot_$pIdx",
                                    onClick = { handlePlayerTap(pIdx) },
                                    onDoubleClick = if (slot.item != null) ({
                                        onTransferPlayerToCrate(pIdx, null)
                                        selSide = null; selIdx = -1
                                    }) else null
                                )
                            }
                        }
                    }
                }
            }

            // Selection hint footer
            Text(
                text = if (selectedStack != null) {
                    "Seleccionado: ${selectedStack.type.displayName} (×${selectedStack.count}) — Toca destino o MOVER ↔"
                } else {
                    "Toca un slot para mover, o doble toque para transferir el stack completo."
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (selectedStack != null) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
