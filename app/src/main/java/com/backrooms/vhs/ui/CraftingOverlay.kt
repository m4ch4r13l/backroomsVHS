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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.backrooms.vhs.game.BACKPACK_SLOT_COUNT
import com.backrooms.vhs.game.CraftingRecipe
import com.backrooms.vhs.game.CraftingRecipes
import com.backrooms.vhs.game.HOTBAR_SLOT_COUNT
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.ResourceType

@Composable
fun CraftingOverlay(
    inventory: InventoryState,
    creativeMode: Boolean = false,
    onCraft: (CraftingRecipe) -> Unit,
    onUseSlot: (Int) -> Unit,
    onMoveOrSwap: (Int, Int) -> Unit,
    onSplitSlot: (Int) -> Unit,
    onClose: () -> Unit
) {
    var selectedSlotIdx by remember { mutableIntStateOf(-1) }
    var movingMode by remember { mutableStateOf(false) }

    val selectedStack = if (selectedSlotIdx in inventory.slots.indices) inventory.slots[selectedSlotIdx].item else null

    fun handleSlotTap(idx: Int) {
        if (movingMode && selectedSlotIdx >= 0 && selectedSlotIdx != idx) {
            onMoveOrSwap(selectedSlotIdx, idx)
            selectedSlotIdx = idx
            movingMode = false
        } else {
            selectedSlotIdx = if (selectedSlotIdx == idx) -1 else idx
            movingMode = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.84f))
            .clickable(onClick = onClose)
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .clickable(enabled = false) {}
                .padding(BackroomsUiTheme.PanelPadding),
            verticalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
        ) {
            // Header with compact resource totals & close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Inventory2, contentDescription = null, tint = BackroomsUiTheme.AccentMustard)
                    Text(
                        text = "MOCHILA Y CRAFTEO",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.TextPrimary,
                        maxLines = 1
                    )
                    if (inventory.hasCrowbar) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .background(BackroomsUiTheme.AccentMint.copy(alpha = 0.16f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Filled.Handyman, contentDescription = null, tint = BackroomsUiTheme.AccentMint, modifier = Modifier.size(12.dp))
                            Text("PALANCA 2×", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = BackroomsUiTheme.AccentMint)
                        }
                    }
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
                            modifier = Modifier
                                .background(col.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, col.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                    Button(
                        onClick = onClose,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BackroomsUiTheme.AccentMustard,
                            contentColor = BackroomsUiTheme.BgVoid
                        ),
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(BackroomsUiTheme.ButtonHeight).testTag("crafting_close_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar mochila", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("CERRAR", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Balanced 2-panel workspace
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.PanelGap)
            ) {
                // LEFT PANEL: 5x3 Backpack grid + divider + 5-slot Hotbar + selection strip
                Column(
                    modifier = Modifier
                        .weight(0.47f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (movingMode) "TOCA DESTINO PARA MOVER" else "MOCHILA (15)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (movingMode) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentMustard
                        )
                        Text(
                            text = "HOTBAR ABAJO",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = BackroomsUiTheme.TextMuted
                        )
                    }

                    // 5×3 Backpack slots (indices 5..19)
                    for (row in 0 until 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                            for (col in 0 until 5) {
                                val slotIdx = HOTBAR_SLOT_COUNT + row * 5 + col
                                val slot = inventory.slots.getOrNull(slotIdx) ?: continue
                                InventorySlotBox(
                                    slot = slot,
                                    selected = selectedSlotIdx == slotIdx,
                                    size = 50.dp,
                                    showInfinity = creativeMode,
                                    testTag = "bp_slot_$slotIdx",
                                    onClick = { handleSlotTap(slotIdx) },
                                    onDoubleClick = if (slot.item != null) ({ onUseSlot(slotIdx) }) else null
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 2.dp)
                    )

                    // 5 Hotbar slots (indices 0..4)
                    Row(horizontalArrangement = Arrangement.spacedBy(BackroomsUiTheme.SlotGap)) {
                        for (i in 0 until HOTBAR_SLOT_COUNT) {
                            val slot = inventory.slots.getOrNull(i) ?: continue
                            InventorySlotBox(
                                slot = slot,
                                selected = selectedSlotIdx == i,
                                size = 50.dp,
                                slotLabelPrefix = "${i + 1}",
                                showInfinity = creativeMode,
                                testTag = "bp_hotbar_slot_$i",
                                onClick = { handleSlotTap(i) },
                                onDoubleClick = if (slot.item != null) ({ onUseSlot(i) }) else null
                            )
                        }
                    }

                    // Compact selection strip
                    Spacer(Modifier.height(2.dp))
                    if (selectedStack != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.BorderBright.copy(alpha = 0.6f), BackroomsUiTheme.SlotShape)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${selectedStack.type.displayName} (×${selectedStack.count})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                                    color = BackroomsUiTheme.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                text = selectedStack.type.description,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = BackroomsUiTheme.TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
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
                                        shape = BackroomsUiTheme.ChipShape,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(48.dp).testTag("slot_action_use_btn")
                                    ) {
                                        Text(
                                            text = if (selectedStack.type.isPlaceable) "COLOCAR" else "USAR",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { movingMode = !movingMode },
                                    shape = BackroomsUiTheme.ChipShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("slot_action_move_btn")
                                ) {
                                    Text(
                                        text = if (movingMode) "CANCEL." else "MOVER",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (movingMode) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary
                                    )
                                }
                                if (selectedStack.count >= 2) {
                                    OutlinedButton(
                                        onClick = { onSplitSlot(selectedSlotIdx) },
                                        shape = BackroomsUiTheme.ChipShape,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.weight(1f).height(48.dp).testTag("slot_action_split_btn")
                                    ) {
                                        Text("DIVIDIR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard)
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Toca un slot para usar, colocar, mover o dividir.",
                            style = MaterialTheme.typography.labelSmall,
                            color = BackroomsUiTheme.TextMuted,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                // RIGHT PANEL: Crafting recipes list
                Column(
                    modifier = Modifier
                        .weight(0.53f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.Build, contentDescription = null, tint = BackroomsUiTheme.AccentAmber, modifier = Modifier.size(16.dp))
                        Text("RECETAS DE REFUGIO Y TÁCTICAS", style = MaterialTheme.typography.titleMedium, color = BackroomsUiTheme.AccentAmber, maxLines = 1)
                    }

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(CraftingRecipes.allRecipes, key = { it.id }) { recipe ->
                            val alreadyOwned = recipe.output == ItemType.CROWBAR && inventory.hasCrowbar
                            val affordable = (creativeMode || inventory.canAfford(recipe.cost)) && !alreadyOwned
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                    .border(
                                        1.dp,
                                        if (affordable) BackroomsUiTheme.AccentMustard.copy(alpha = 0.85f) else BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = recipe.output.iconVector(),
                                    contentDescription = recipe.output.displayName,
                                    tint = if (affordable) recipe.output.category.slotAccent() else BackroomsUiTheme.TextMuted,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (recipe.outputAmount > 1) "${recipe.output.displayName} ×${recipe.outputAmount}" else recipe.output.displayName,
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                                        color = if (alreadyOwned) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = recipe.output.description,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = BackroomsUiTheme.TextMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (alreadyOwned) {
                                        Text("YA EQUIPADA", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = BackroomsUiTheme.AccentMint)
                                    } else {
                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                            recipe.cost.entries.forEach { (res, need) ->
                                                val have = if (creativeMode) 99 else inventory.resourceCount(res)
                                                val ok = creativeMode || have >= need
                                                val badgeCol = if (ok) BackroomsUiTheme.AccentGreen else BackroomsUiTheme.AccentRed
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    modifier = Modifier
                                                        .background(badgeCol.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                        .border(1.dp, badgeCol.copy(alpha = 0.78f), BackroomsUiTheme.ChipShape)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                ) {
                                                    Text(res.shortCode, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = badgeCol)
                                                    Text(if (creativeMode) "∞/$need" else "$have/$need", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = if (ok) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.AccentRed)
                                                }
                                            }
                                        }
                                    }
                                }
                                Button(
                                    onClick = { onCraft(recipe) },
                                    enabled = affordable,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BackroomsUiTheme.AccentAmber,
                                        contentColor = BackroomsUiTheme.BgVoid,
                                        disabledContainerColor = BackroomsUiTheme.SurfaceDark,
                                        disabledContentColor = BackroomsUiTheme.TextMuted
                                    ),
                                    shape = BackroomsUiTheme.SlotShape,
                                    modifier = Modifier.height(BackroomsUiTheme.ButtonHeight).testTag("craft_${recipe.id}_btn")
                                ) {
                                    Text(if (alreadyOwned) "OK" else "CRAFTEAR", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
