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
import androidx.compose.material.icons.filled.Backpack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import kotlinx.coroutines.delay

/**
 * Dual-grid Storage overlay supporting:
 * - Caja de Base (15 slots, 3×5)
 * - World Loot Containers: cajas, racks, escritorios, etc. (15 slots, 3×5, selective looting + TOMAR TODO)
 * - Mochila del Cadáver (20 slots, 4×5, live 5-min TTL MM:SS countdown, TOMAR TODO button)
 */
@Composable
fun StorageOverlay(
    crateSlots: List<InventorySlot>,
    playerSlots: List<InventorySlot>,
    containerTitle: String = "CAJA DE BASE",
    isWorldContainer: Boolean = false,
    isCorpseBackpack: Boolean = false,
    corpseExpiresAtMs: Long = 0L,
    onTransferPlayerToCrate: (fromPlayerIdx: Int, toCrateIdx: Int?) -> Unit,
    onTransferCrateToPlayer: (fromCrateIdx: Int, toPlayerIdx: Int?) -> Unit,
    onTakeAllFromContainer: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    var selSide by remember { mutableStateOf<String?>(null) }
    var selIdx by remember { mutableIntStateOf(-1) }
    var remainingSec by remember(corpseExpiresAtMs, isCorpseBackpack) {
        mutableLongStateOf(
            if (isCorpseBackpack && corpseExpiresAtMs > 0L) {
                ((corpseExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            } else 0L
        )
    }

    LaunchedEffect(isCorpseBackpack, corpseExpiresAtMs) {
        if (!isCorpseBackpack || corpseExpiresAtMs <= 0L) return@LaunchedEffect
        while (true) {
            val left = ((corpseExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            remainingSec = left
            if (left <= 0L) {
                onClose()
                break
            }
            delay(500L)
        }
    }

    val containerCapacity = if (isCorpseBackpack) crateSlots.size.coerceAtLeast(20) else STORAGE_CRATE_SLOTS
    val containerRows = (containerCapacity + 4) / 5
    val usedCrate = crateSlots.count { it.item != null }
    val selectedStack = when (selSide) {
        "crate" -> crateSlots.getOrNull(selIdx)?.item
        "player" -> playerSlots.getOrNull(selIdx)?.item
        else -> null
    }
    val accentHeader = if (isCorpseBackpack) BackroomsUiTheme.AccentRed else BackroomsUiTheme.AccentAmber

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
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, accentHeader, BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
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
                        imageVector = if (isCorpseBackpack) Icons.Filled.Backpack else Icons.Filled.Inventory2,
                        contentDescription = null,
                        tint = accentHeader
                    )
                    Text(
                        text = containerTitle.ifBlank { if (isCorpseBackpack) "MOCHILA DEL CADÁVER" else "CAJA DE BASE" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = accentHeader,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isCorpseBackpack && corpseExpiresAtMs > 0L) {
                        val mm = remainingSec / 60L
                        val ss = remainingSec % 60L
                        val timerCol = if (remainingSec <= 60L) BackroomsUiTheme.AccentRed else BackroomsUiTheme.AccentAmber
                        Text(
                            text = "DESAPARECE EN %02d:%02d".format(mm, ss),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = timerCol,
                            modifier = Modifier
                                .background(timerCol.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, timerCol.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("corpse_ttl_timer")
                        )
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("storage_close_btn")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar almacén", tint = BackroomsUiTheme.TextPrimary)
                }
            }

            // Dual grids + center transfer buttons
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // LEFT: Crate (15) or Corpse Backpack (20)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, accentHeader.copy(alpha = 0.55f), BackroomsUiTheme.PanelShape)
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)
                ) {
                    Text(
                        text = when {
                            isCorpseBackpack -> "MOCHILA CAÍDA ($usedCrate/$containerCapacity)"
                            isWorldContainer -> "CONTENEDOR ($usedCrate/$containerCapacity)"
                            else -> "CAJA ($usedCrate/$containerCapacity)"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
                        color = accentHeader
                    )
                    for (r in 0 until containerRows) {
                        Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                            for (c in 0 until 5) {
                                val idx = r * 5 + c
                                if (idx >= containerCapacity) continue
                                val slot = crateSlots.getOrNull(idx) ?: InventorySlot(idx, null)
                                InventorySlotBox(
                                    slot = slot,
                                    selected = selSide == "crate" && selIdx == idx,
                                    size = 48.dp,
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

                // CENTER CONTROLS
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
                        modifier = Modifier
                            .height(BackroomsUiTheme.ButtonHeight)
                            .width(102.dp)
                            .testTag("storage_move_btn")
                    ) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = "Mover slot", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("MOVER", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                    }

                    if ((isCorpseBackpack || isWorldContainer) && onTakeAllFromContainer != null) {
                        Button(
                            onClick = {
                                onTakeAllFromContainer()
                                selSide = null; selIdx = -1
                            },
                            enabled = usedCrate > 0,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BackroomsUiTheme.AccentAmber,
                                contentColor = BackroomsUiTheme.BgVoid,
                                disabledContainerColor = BackroomsUiTheme.SurfaceDark,
                                disabledContentColor = BackroomsUiTheme.TextMuted
                            ),
                            shape = BackroomsUiTheme.SlotShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(BackroomsUiTheme.ButtonHeight)
                                .width(102.dp)
                                .testTag("container_take_all_btn")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "Tomar todo", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("TOMAR TODO", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), maxLines = 1)
                        }
                    } else {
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
                            modifier = Modifier
                                .height(BackroomsUiTheme.ButtonHeight)
                                .width(102.dp)
                                .testTag("storage_all_btn")
                        ) {
                            Text(
                                text = "TODO",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (selectedStack != null) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted
                            )
                        }
                    }
                }

                // RIGHT: Player inventory (3x5 backpack + 1x5 hotbar so flashlight/tools can go straight to 1-5)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(8.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)
                ) {
                    Text(
                        text = "TU INVENTARIO (20)",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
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
                                    size = 48.dp,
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
                    HorizontalDivider(
                        color = BackroomsUiTheme.BorderMuted.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(0.85f).padding(vertical = 2.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                        for (h in 0 until HOTBAR_SLOT_COUNT) {
                            val slot = playerSlots.getOrNull(h) ?: InventorySlot(h, null)
                            InventorySlotBox(
                                slot = slot,
                                selected = selSide == "player" && selIdx == h,
                                size = 48.dp,
                                slotLabelPrefix = "${h + 1}",
                                testTag = "storage_hotbar_slot_$h",
                                onClick = { handlePlayerTap(h) },
                                onDoubleClick = if (slot.item != null) ({
                                    onTransferPlayerToCrate(h, null)
                                    selSide = null; selIdx = -1
                                }) else null
                            )
                        }
                    }
                }
            }

            // Selection hint footer
            Text(
                text = if (selectedStack != null) {
                    "Seleccionado: ${selectedStack.type.displayName} (×${selectedStack.count}) — Toca destino o MOVER ↔"
                } else if (isCorpseBackpack) {
                    "Escoge qué recuperar o pulsa TOMAR TODO. Al vaciarse o pasar 5 min desaparece el cadáver."
                } else if (isWorldContainer) {
                    "Escoge qué llevarte o deja ítems aquí. Doble toque mueve el stack completo."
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
