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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.BACKPACK_SLOT_COUNT
import com.backrooms.vhs.game.CreativeCategory
import com.backrooms.vhs.game.HOTBAR_SLOT_COUNT
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType

/**
 * Inventario rediseñado en estética VHS oscuro/ámbar:
 * - Modo Normal: botón desplegable MATERIALES (7 recursos base, cero MAT/ELC/SUM),
 *   mochila 3×5 + barra rápida 1–5, e inspector con chip de categoría, batería de lámpara,
 *   aviso de muerte, USAR/COLOCAR, DIVIDIR (bloqueado si qty <= 1) y SOLTAR (drop 3D físico).
 * - Modo Creativo: catálogo estilo Minecraft de 6 categorías con los 27 ítems + barra 1–5 editable.
 */
@Composable
fun InventoryOverlay(
    inventory: InventoryState,
    creativeMode: Boolean = false,
    onOpenCrafting: () -> Unit,
    onUseSlot: (Int) -> Unit,
    onMoveOrSwap: (Int, Int) -> Unit,
    onSplitSlot: (Int) -> Unit,
    onDropSlot: (Int) -> Unit,
    onAddCreativeItem: (ItemType, Int?) -> Unit,
    onClose: () -> Unit
) {
    var selectedSlotIdx by remember { mutableIntStateOf(-1) }
    var showMaterialsDrawer by remember { mutableStateOf(false) }
    var creativeTabMode by remember(creativeMode) { mutableStateOf(creativeMode) }
    var selectedCreativeCat by remember { mutableStateOf(CreativeCategory.RESOURCES) }
    var targetCreativeHotbarIdx by remember { mutableIntStateOf(-1) }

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
            // Top bar (48.dp)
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
                        imageVector = if (creativeTabMode) Icons.Filled.Category else Icons.Filled.Inventory2,
                        contentDescription = null,
                        tint = if (creativeTabMode) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentMustard,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (creativeTabMode) "CATÁLOGO CREATIVO" else "INVENTARIO",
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
                    if (creativeMode) {
                        OutlinedButton(
                            onClick = {
                                creativeTabMode = !creativeTabMode
                                selectedSlotIdx = -1
                            },
                            shape = BackroomsUiTheme.SlotShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("creative_toggle_view_btn")
                        ) {
                            Text(
                                text = if (creativeTabMode) "MOCHILA" else "CATÁLOGO (${ItemType.entries.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = BackroomsUiTheme.AccentMint,
                                maxLines = 1
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showMaterialsDrawer = !showMaterialsDrawer },
                            shape = BackroomsUiTheme.SlotShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("inventory_materials_toggle_btn")
                        ) {
                            Text(
                                text = "MATERIALES",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (showMaterialsDrawer) BackroomsUiTheme.AccentMint else BackroomsUiTheme.CatResource,
                                maxLines = 1
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = if (showMaterialsDrawer) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Mostrar u ocultar materiales base",
                                tint = if (showMaterialsDrawer) BackroomsUiTheme.AccentMint else BackroomsUiTheme.CatResource,
                                modifier = Modifier.size(16.dp)
                            )
                        }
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

            // Collapsible concrete base resources strip (Normal mode only — zero MAT/ELC/SUM)
            if (!creativeTabMode && showMaterialsDrawer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.CatResource.copy(alpha = 0.6f), BackroomsUiTheme.SlotShape)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ItemType.baseResources.forEach { res ->
                        val qty = inventory.itemCount(res)
                        val activeCol = if (qty > 0) BackroomsUiTheme.CatResource else BackroomsUiTheme.TextMuted
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.ChipShape)
                                .border(1.dp, activeCol.copy(alpha = if (qty > 0) 0.65f else 0.25f), BackroomsUiTheme.ChipShape)
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = res.iconVector(),
                                    contentDescription = res.displayName,
                                    tint = activeCol,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "$qty",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (qty > 0) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = res.displayName,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                                color = activeCol,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (creativeTabMode) {
                // === MINECRAFT-STYLE CREATIVE CATALOG (6 categories, all 27 items, zero cost) ===
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Left category column
                    Column(
                        modifier = Modifier
                            .weight(0.28f)
                            .fillMaxHeight()
                            .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                            .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CreativeCategory.entries.forEach { cat ->
                            val isSelected = selectedCreativeCat == cat
                            val catCount = ItemType.itemsForCreativeCategory(cat).size
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(BackroomsUiTheme.SlotShape)
                                    .background(
                                        if (isSelected) BackroomsUiTheme.AccentMint.copy(alpha = 0.20f)
                                        else BackroomsUiTheme.PanelBg
                                    )
                                    .border(
                                        if (isSelected) 1.5.dp else 1.dp,
                                        if (isSelected) BackroomsUiTheme.AccentMint else BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f),
                                        BackroomsUiTheme.SlotShape
                                    )
                                    .clickable { selectedCreativeCat = cat }
                                    .padding(horizontal = 8.dp)
                                    .testTag("creative_cat_${cat.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = cat.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (isSelected) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$catCount",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = BackroomsUiTheme.TextMuted
                                )
                            }
                        }
                    }

                    // Right catalog items + editable 1-5 hotbar
                    Column(
                        modifier = Modifier
                            .weight(0.72f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val catItems = remember(selectedCreativeCat) { ItemType.itemsForCreativeCategory(selectedCreativeCat) }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 148.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                                .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(catItems, key = { it.id }) { item ->
                                val accent = item.category.slotAccent()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 58.dp)
                                        .clip(BackroomsUiTheme.SlotShape)
                                        .background(BackroomsUiTheme.PanelBg)
                                        .border(1.dp, accent.copy(alpha = 0.65f), BackroomsUiTheme.SlotShape)
                                        .clickable {
                                            val dest = if (targetCreativeHotbarIdx in 0 until HOTBAR_SLOT_COUNT) {
                                                targetCreativeHotbarIdx
                                            } else null
                                            onAddCreativeItem(item, dest)
                                            targetCreativeHotbarIdx = -1
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                        .testTag("creative_item_${item.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = item.iconVector(),
                                        contentDescription = item.displayName,
                                        tint = accent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                                            color = BackroomsUiTheme.TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "+ AGREGAR (Máx ${item.maxStack})",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                            color = BackroomsUiTheme.AccentMint,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        // Editable 1-5 hotbar strip at bottom of creative catalog
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (targetCreativeHotbarIdx in 0 until HOTBAR_SLOT_COUNT) {
                                    "SLOT ${targetCreativeHotbarIdx + 1} ACTIVO · TOCA UN ÍTEM ARRIBA"
                                } else {
                                    "BARRA 1–5 · TOCA UN SLOT PARA ELEGIR DESTINO"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp),
                                color = if (targetCreativeHotbarIdx >= 0) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                for (i in 0 until HOTBAR_SLOT_COUNT) {
                                    val slot = inventory.slots.getOrNull(i) ?: continue
                                    InventorySlotBox(
                                        slot = slot,
                                        selected = targetCreativeHotbarIdx == i,
                                        size = 48.dp,
                                        slotLabelPrefix = "${i + 1}",
                                        showInfinity = true,
                                        testTag = "creative_hotbar_slot_$i",
                                        onClick = {
                                            targetCreativeHotbarIdx = if (targetCreativeHotbarIdx == i) -1 else i
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // === NORMAL INVENTORY: Left 20-slot grid + Right Inspector ===
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // LEFT PANEL: 3x5 backpack + 1x5 hotbar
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

                    // RIGHT PANEL: Item Inspector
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
                            val canUse = selectedStack.type.isPlaceable ||
                                selectedStack.type.isHotbarUsable ||
                                selectedStack.type == ItemType.BATTERY_CELL ||
                                selectedStack.type == ItemType.ALMOND_WATER ||
                                selectedStack.type == ItemType.BANDAGE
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
                                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 16.sp),
                                            color = BackroomsUiTheme.TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = selectedStack.type.category.label,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                                color = accent,
                                                modifier = Modifier
                                                    .background(accent.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                    .border(1.dp, accent.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                            val isInf = creativeMode && selectedStack.maxStack > 1
                                            Text(
                                                text = if (isInf) "INF" else "×${selectedStack.count} / ${selectedStack.maxStack}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = if (isInf) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                if (selectedStack.type == ItemType.FLASHLIGHT) {
                                    val bat = (selectedStack.batteryPct ?: 100f).coerceIn(0f, 100f)
                                    val batCol = when {
                                        bat <= 10f -> BackroomsUiTheme.AccentRed
                                        bat <= 35f -> BackroomsUiTheme.AccentAmber
                                        else -> BackroomsUiTheme.AccentMint
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "BATERÍA DE LÁMPARA",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                color = BackroomsUiTheme.TextMuted
                                            )
                                            Text(
                                                text = "${bat.toInt()}%",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = batCol
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { bat / 100f },
                                            color = batCol,
                                            trackColor = BackroomsUiTheme.BgVoid,
                                            modifier = Modifier.fillMaxWidth().height(6.dp)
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
                                    text = "Se guarda en tu mochila al morir",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = BackroomsUiTheme.AccentAmber,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(BackroomsUiTheme.AccentAmber.copy(alpha = 0.12f), BackroomsUiTheme.ChipShape)
                                        .border(1.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.45f), BackroomsUiTheme.ChipShape)
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (canUse) {
                                    Button(
                                        onClick = { onUseSlot(selectedSlotIdx) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BackroomsUiTheme.AccentMint,
                                            contentColor = BackroomsUiTheme.BgVoid
                                        ),
                                        shape = BackroomsUiTheme.SlotShape,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("slot_action_use_btn")
                                    ) {
                                        Text(
                                            text = if (selectedStack.type.isPlaceable) "COLOCAR" else "USAR",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            maxLines = 1
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        onSplitSlot(selectedSlotIdx)
                                        selectedSlotIdx = -1
                                    },
                                    enabled = selectedStack.count >= 2,
                                    shape = BackroomsUiTheme.SlotShape,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("slot_action_split_btn")
                                ) {
                                    Text(
                                        text = "DIVIDIR",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = if (selectedStack.count >= 2) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted.copy(alpha = 0.45f),
                                        maxLines = 1
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        onDropSlot(selectedSlotIdx)
                                        selectedSlotIdx = -1
                                    },
                                    shape = BackroomsUiTheme.SlotShape,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("slot_action_drop_btn")
                                ) {
                                    Text(
                                        text = "SOLTAR",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = BackroomsUiTheme.AccentRed,
                                        maxLines = 1
                                    )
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
                                    text = "1. Toca un objeto para inspeccionarlo.\n2. Toca otra celda para moverlo, apilarlo o cambiarlo.\n3. Pulsa SOLTAR para dejarlo físicamente en el suelo.",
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
                                        text = if (inventory.hasCrowbar) "Palanca lista (desmantela 2×)" else "Sin palanca (desmantela 1×)",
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

                            Text(
                                text = "Toca una celda para ver detalles, usar, dividir o soltar el objeto.",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 14.sp),
                                color = BackroomsUiTheme.TextMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                    .border(1.dp, BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f), BackroomsUiTheme.SlotShape)
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
