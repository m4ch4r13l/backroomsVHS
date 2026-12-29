package com.backrooms.vhs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.BACKPACK_SLOT_COUNT
import com.backrooms.vhs.game.HOTBAR_SLOT_COUNT
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ResourceType

/**
 * Menú independiente de Inventario estilo Minecraft, sin scroll y sin elementos encimados:
 * - 1 toque sobre un ítem lo selecciona.
 * - 2º toque sobre cualquier otra celda (vacía u ocupada) lo mueve, apila o intercambia.
 * - Botón directo para cambiar al menú separado de Crafteo.
 */
@Composable
fun InventoryOverlay(
    inventory: InventoryState,
    creativeMode: Boolean = false,
    onOpenCrafting: () -> Unit,
    onUseSlot: (Int) -> Unit,
    onMoveOrSwap: (Int, Int) -> Unit,
    onSplitSlot: (Int) -> Unit,
    onClose: () -> Unit
) {
    var selectedSlotIdx by remember { mutableIntStateOf(-1) }
    val selectedStack = if (selectedSlotIdx in inventory.slots.indices) inventory.slots[selectedSlotIdx].item else null
    val usedSlots = remember(inventory.slots) { inventory.slots.count { it.item != null } }

    fun handleSlotTap(idx: Int) {
        val current = selectedSlotIdx
        val tappedHasItem = inventory.slots.getOrNull(idx)?.item != null
        when {
            current == -1 -> {
                if (tappedHasItem) selectedSlotIdx = idx
            }
            current == idx -> {
                selectedSlotIdx = -1
            }
            else -> {
                onMoveOrSwap(current, idx)
                selectedSlotIdx = -1
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.86f))
            .clickable(onClick = onClose)
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top bar (48.dp height, zero clipping)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Inventory2,
                        contentDescription = null,
                        tint = BackroomsUiTheme.AccentMustard,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "INVENTARIO",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = "$usedSlots/${HOTBAR_SLOT_COUNT + BACKPACK_SLOT_COUNT}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BackroomsUiTheme.TextMuted,
                        modifier = Modifier
                            .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.ChipShape)
                            .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ResourceType.entries.forEach { res ->
                        val col = res.badgeColor()
                        Text(
                            text = "${res.shortCode} ${if (creativeMode) "∞" else inventory.resourceCount(res)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = col,
                            maxLines = 1,
                            modifier = Modifier
                                .background(col.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, col.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenCrafting,
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("inventory_open_crafting_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Build,
                            contentDescription = "Abrir crafteo",
                            tint = BackroomsUiTheme.AccentAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("CRAFTEO", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentAmber)
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .background(BackroomsUiTheme.AccentMustard, BackroomsUiTheme.SlotShape)
                            .testTag("inventory_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cerrar inventario",
                            tint = BackroomsUiTheme.BgVoid,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Main content: Left = full 20-slot grid (no scroll), Right = item inspector
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // LEFT PANEL: 3x5 backpack + 1x5 hotbar sized dynamically to avoid scroll on any screen
                Column(
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(
                            1.dp,
                            if (selectedStack != null) BackroomsUiTheme.AccentMint.copy(alpha = 0.75f) else BackroomsUiTheme.BorderMuted,
                            BackroomsUiTheme.PanelShape
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (selectedStack != null) "TOCA OTRA CELDA PARA MOVER O CAMBIAR" else "MOCHILA (15)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = if (selectedStack != null) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentMustard,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "BARRA 1–5 ABAJO",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = BackroomsUiTheme.TextMuted,
                            maxLines = 1
                        )
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        val gap = 5.dp
                        val dividerSpace = 9.dp
                        val maxByHeight = (maxHeight - gap * 3 - dividerSpace) / 4f
                        val maxByWidth = (maxWidth - gap * 4) / 5f
                        val slotSize = min(maxByHeight, maxByWidth).coerceIn(48.dp, 64.dp)

                        Column(
                            verticalArrangement = Arrangement.spacedBy(gap),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Backpack 3x5 (indices 5..19)
                            for (row in 0 until 3) {
                                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                    for (col in 0 until 5) {
                                        val slotIdx = HOTBAR_SLOT_COUNT + row * 5 + col
                                        val slot = inventory.slots.getOrNull(slotIdx) ?: continue
                                        InventorySlotBox(
                                            slot = slot,
                                            selected = selectedSlotIdx == slotIdx,
                                            size = slotSize,
                                            showInfinity = creativeMode,
                                            testTag = "inv_slot_$slotIdx",
                                            onClick = { handleSlotTap(slotIdx) }
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = BackroomsUiTheme.BorderMuted.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .width(slotSize * 5 + gap * 4)
                                    .padding(vertical = 2.dp)
                            )

                            // Hotbar 1x5 (indices 0..4)
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                for (i in 0 until HOTBAR_SLOT_COUNT) {
                                    val slot = inventory.slots.getOrNull(i) ?: continue
                                    InventorySlotBox(
                                        slot = slot,
                                        selected = selectedSlotIdx == i,
                                        size = slotSize,
                                        slotLabelPrefix = "${i + 1}",
                                        showInfinity = creativeMode,
                                        testTag = "inv_hotbar_slot_$i",
                                        onClick = { handleSlotTap(i) }
                                    )
                                }
                            }
                        }
                    }
                }

                // RIGHT PANEL: Compact item inspector + quick actions (no scroll)
                Column(
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    if (selectedStack != null) {
                        val accent = selectedStack.type.category.slotAccent()
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                        .border(1.5.dp, accent, BackroomsUiTheme.SlotShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = selectedStack.type.iconVector(),
                                        contentDescription = selectedStack.type.displayName,
                                        tint = accent,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = selectedStack.type.displayName,
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                        color = BackroomsUiTheme.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (creativeMode && selectedStack.maxStack > 1) "Cantidad: ∞" else "Cantidad: ×${selectedStack.count} / ${selectedStack.maxStack}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = accent,
                                        maxLines = 1
                                    )
                                }
                            }

                            Text(
                                text = selectedStack.type.description,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                                color = BackroomsUiTheme.TextMuted,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = "Toca cualquier otra celda para moverlo o intercambiarlo.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = BackroomsUiTheme.AccentMint,
                                maxLines = 2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.AccentMint.copy(alpha = 0.12f), BackroomsUiTheme.ChipShape)
                                    .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.5f), BackroomsUiTheme.ChipShape)
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (selectedStack.type.isPlaceable || selectedStack.type.isHotbarUsable) {
                                Button(
                                    onClick = { onUseSlot(selectedSlotIdx) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BackroomsUiTheme.AccentMint,
                                        contentColor = BackroomsUiTheme.BgVoid
                                    ),
                                    shape = BackroomsUiTheme.SlotShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("slot_action_use_btn")
                                ) {
                                    Text(
                                        text = if (selectedStack.type.isPlaceable) "COLOCAR" else "USAR",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (selectedStack.count >= 2) {
                                OutlinedButton(
                                    onClick = {
                                        onSplitSlot(selectedSlotIdx)
                                        selectedSlotIdx = -1
                                    },
                                    shape = BackroomsUiTheme.SlotShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("slot_action_split_btn")
                                ) {
                                    Text("DIVIDIR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard, maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = { selectedSlotIdx = -1 },
                                shape = BackroomsUiTheme.SlotShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("slot_action_deselect_btn")
                            ) {
                                Text("SOLTAR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextMuted, maxLines = 1)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "MODO RÁPIDO",
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
                                color = BackroomsUiTheme.AccentMustard
                            )
                            Text(
                                text = "1. Toca un objeto para seleccionarlo.\n2. Toca otra celda vacía u ocupada para moverlo, apilarlo o cambiarlo de lugar.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 15.sp),
                                color = BackroomsUiTheme.TextMuted
                            )

                            HorizontalDivider(color = BackroomsUiTheme.BorderMuted.copy(alpha = 0.45f))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Handyman,
                                    contentDescription = "Estado de palanca",
                                    tint = if (inventory.hasCrowbar) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (inventory.hasCrowbar) "Palanca equipada (2× velocidad)" else "Sin palanca (desmantela a 1×)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (inventory.hasCrowbar) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = "Cintas VHS",
                                    tint = BackroomsUiTheme.AccentAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Cintas VHS encontradas: ${inventory.vhsTapesFound.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = BackroomsUiTheme.TextPrimary,
                                    maxLines = 1
                                )
                            }
                        }

                        Button(
                            onClick = onOpenCrafting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BackroomsUiTheme.AccentAmber,
                                contentColor = BackroomsUiTheme.BgVoid
                            ),
                            shape = BackroomsUiTheme.SlotShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("inventory_bottom_craft_btn")
                        ) {
                            Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("IR A CRAFTEO", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
