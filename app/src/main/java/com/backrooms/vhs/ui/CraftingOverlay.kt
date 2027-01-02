package com.backrooms.vhs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Workspaces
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.CraftingCategory
import com.backrooms.vhs.game.CraftingRecipe
import com.backrooms.vhs.game.CraftingRecipes
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType

/**
 * Pantalla de Crafteo de 2 paneles (16 recetas concretas, cero MAT/ELC/SUM):
 * - Panel izquierdo: 4 categorías (Básico, Estructuras, Refugio, Equipo), cada una >= 1 receta.
 * - Panel derecho: grilla de recetas + inspector con nombres completos y cantidades de ingredientes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CraftingOverlay(
    inventory: InventoryState,
    nearCraftingTable: Boolean,
    creativeMode: Boolean = false,
    onCraft: (CraftingRecipe) -> Unit,
    onOpenInventory: () -> Unit,
    onClose: () -> Unit
) {
    var activeCategory by remember { mutableStateOf(CraftingCategory.BASIC) }
    val categoryRecipes = remember(activeCategory) { CraftingRecipes.byCategory(activeCategory) }
    var selectedRecipeId by remember(activeCategory) {
        mutableStateOf(categoryRecipes.firstOrNull()?.id.orEmpty())
    }
    val selectedRecipe = categoryRecipes.firstOrNull { it.id == selectedRecipeId }
        ?: categoryRecipes.firstOrNull()

    fun hasBenchAccess(recipe: CraftingRecipe): Boolean =
        !recipe.requiresBench || nearCraftingTable || creativeMode

    fun canCraftRecipe(recipe: CraftingRecipe): Boolean {
        if (!hasBenchAccess(recipe)) return false
        if (recipe.isFlashlightRecharge) {
            val needsCharge = inventory.hasFlashlightNeedingCharge()
            val hasCell = creativeMode || inventory.itemCount(ItemType.BATTERY_CELL) >= 1
            return needsCharge && hasCell
        }
        return creativeMode || inventory.canAfford(recipe.cost)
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
                        imageVector = Icons.Filled.Build,
                        contentDescription = null,
                        tint = BackroomsUiTheme.AccentAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "CRAFTEO",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.TextPrimary,
                        maxLines = 1
                    )
                    val benchColor = if (nearCraftingTable || creativeMode) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentAmber
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .background(benchColor.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                            .border(1.dp, benchColor.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("crafting_bench_status_chip")
                    ) {
                        Icon(
                            imageVector = if (nearCraftingTable || creativeMode) Icons.Filled.Workspaces else Icons.Filled.Lock,
                            contentDescription = null,
                            tint = benchColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = when {
                                creativeMode -> "CREATIVO · TODO DESBLOQUEADO"
                                nearCraftingTable -> "MESA DE CRAFTEO ACTIVA"
                                else -> "BOLSILLO · REQUIERE MESA PARA AVANZADO"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = benchColor,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenInventory,
                        shape = BackroomsUiTheme.SlotShape,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("crafting_open_inventory_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Inventory2,
                            contentDescription = "Abrir inventario",
                            tint = BackroomsUiTheme.AccentMustard,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("INVENTARIO", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard)
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .background(BackroomsUiTheme.AccentMustard, BackroomsUiTheme.SlotShape)
                            .testTag("crafting_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Cerrar crafteo",
                            tint = BackroomsUiTheme.BgVoid,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 2-Panel Layout: Left = 4 Categories, Right = Recipes + Full-name Ingredient Inspector
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // LEFT PANEL: Categories
                Column(
                    modifier = Modifier
                        .weight(0.25f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CraftingCategory.entries.forEach { cat ->
                        val isSelected = activeCategory == cat
                        val locked = cat.requiresBench && !nearCraftingTable && !creativeMode
                        val count = CraftingRecipes.byCategory(cat).size
                        val borderCol = when {
                            isSelected -> BackroomsUiTheme.AccentAmber
                            locked -> BackroomsUiTheme.BorderMuted.copy(alpha = 0.4f)
                            else -> BackroomsUiTheme.BorderMuted.copy(alpha = 0.7f)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clip(BackroomsUiTheme.SlotShape)
                                .background(
                                    if (isSelected) BackroomsUiTheme.AccentAmber.copy(alpha = 0.18f)
                                    else BackroomsUiTheme.PanelBg
                                )
                                .border(if (isSelected) 1.5.dp else 1.dp, borderCol, BackroomsUiTheme.SlotShape)
                                .clickable { activeCategory = cat }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("craft_cat_${cat.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cat.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = if (isSelected) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (cat.requiresBench) "Mesa ($count)" else "Bolsillo ($count)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = if (locked) BackroomsUiTheme.AccentRed.copy(alpha = 0.85f) else BackroomsUiTheme.TextMuted,
                                    maxLines = 1
                                )
                            }
                            if (locked) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Requiere Mesa de Crafteo",
                                    tint = BackroomsUiTheme.AccentRed.copy(alpha = 0.8f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                // RIGHT PANEL: Recipe Grid + Bottom Inspector
                Column(
                    modifier = Modifier
                        .weight(0.75f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                            .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(categoryRecipes, key = { it.id }) { recipe ->
                            val isSelected = selectedRecipe?.id == recipe.id
                            val benchOk = hasBenchAccess(recipe)
                            val craftable = canCraftRecipe(recipe)
                            val borderCol = when {
                                isSelected -> BackroomsUiTheme.AccentMustard
                                craftable -> BackroomsUiTheme.AccentMint.copy(alpha = 0.6f)
                                else -> BackroomsUiTheme.BorderMuted.copy(alpha = 0.45f)
                            }
                            val bgCol = when {
                                isSelected -> BackroomsUiTheme.AccentMustard.copy(alpha = 0.16f)
                                craftable -> BackroomsUiTheme.PanelBg
                                else -> BackroomsUiTheme.BgVoid.copy(alpha = 0.45f)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .clip(BackroomsUiTheme.SlotShape)
                                    .background(bgCol)
                                    .border(if (isSelected) 2.dp else 1.dp, borderCol, BackroomsUiTheme.SlotShape)
                                    .clickable { selectedRecipeId = recipe.id }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("recipe_tile_${recipe.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ItemIcon(
                                    item = recipe.output,
                                    contentDescription = recipe.title,
                                    tintFallback = if (craftable) recipe.output.category.slotAccent() else BackroomsUiTheme.TextMuted.copy(alpha = 0.6f),
                                    size = 26.dp,
                                    highlighted = isSelected
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (recipe.outputAmount > 1) "${recipe.title} ×${recipe.outputAmount}" else recipe.title,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
                                        color = if (craftable) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val statusText = when {
                                        !benchOk -> "Requiere Mesa de Crafteo"
                                        craftable -> "Listo para fabricar"
                                        recipe.isFlashlightRecharge -> "Falta lámpara (<100%) o pila"
                                        else -> "Faltan ingredientes"
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = when {
                                            !benchOk -> BackroomsUiTheme.AccentAmber
                                            craftable -> BackroomsUiTheme.AccentMint
                                            else -> BackroomsUiTheme.AccentRed.copy(alpha = 0.85f)
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Bottom Recipe Inspector with full ingredient names & counts
                    if (selectedRecipe != null) {
                        val benchOk = hasBenchAccess(selectedRecipe)
                        val craftable = canCraftRecipe(selectedRecipe)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.BorderBright.copy(alpha = 0.65f), BackroomsUiTheme.SlotShape)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ItemIcon(
                                item = selectedRecipe.output,
                                contentDescription = selectedRecipe.title,
                                tintFallback = selectedRecipe.output.category.slotAccent(),
                                size = 32.dp,
                                highlighted = true
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (selectedRecipe.outputAmount > 1) {
                                        "${selectedRecipe.title} ×${selectedRecipe.outputAmount}"
                                    } else {
                                        selectedRecipe.title
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, lineHeight = 16.sp),
                                    color = BackroomsUiTheme.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = selectedRecipe.description,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
                                    color = BackroomsUiTheme.TextMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (selectedRecipe.isFlashlightRecharge) {
                                        val hasRechargeable = inventory.hasFlashlightNeedingCharge()
                                        val lampCol = if (hasRechargeable) BackroomsUiTheme.AccentGreen else BackroomsUiTheme.AccentRed
                                        Text(
                                            text = if (hasRechargeable) "Lámpara de mano (<100%) 1/1" else "Lámpara de mano (<100%) 0/1",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = lampCol,
                                            modifier = Modifier
                                                .background(lampCol.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                .border(1.dp, lampCol.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                        val cellHave = if (creativeMode) 99 else inventory.itemCount(ItemType.BATTERY_CELL)
                                        val cellOk = creativeMode || cellHave >= 1
                                        val cellCol = if (cellOk) BackroomsUiTheme.AccentGreen else BackroomsUiTheme.AccentRed
                                        Text(
                                            text = if (creativeMode) "Pila / Celda INF/1" else "Pila / Celda $cellHave/1",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = cellCol,
                                            modifier = Modifier
                                                .background(cellCol.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                .border(1.dp, cellCol.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    } else {
                                        selectedRecipe.cost.entries.forEach { (item, need) ->
                                            val have = if (creativeMode) 99 else inventory.itemCount(item)
                                            val ok = creativeMode || have >= need
                                            val col = if (ok) BackroomsUiTheme.AccentGreen else BackroomsUiTheme.AccentRed
                                            Text(
                                                text = if (creativeMode) "${item.displayName} INF/$need" else "${item.displayName} $have/$need",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                color = col,
                                                modifier = Modifier
                                                    .background(col.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                    .border(1.dp, col.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (!benchOk) {
                                        Text(
                                            text = "Acércate a una Mesa de Crafteo",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = BackroomsUiTheme.AccentAmber,
                                            modifier = Modifier
                                                .background(BackroomsUiTheme.AccentAmber.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                                .border(1.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = { onCraft(selectedRecipe) },
                                enabled = craftable,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BackroomsUiTheme.AccentAmber,
                                    contentColor = BackroomsUiTheme.BgVoid,
                                    disabledContainerColor = BackroomsUiTheme.SurfaceDark,
                                    disabledContentColor = BackroomsUiTheme.TextMuted
                                ),
                                shape = BackroomsUiTheme.SlotShape,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("craft_confirm_btn")
                            ) {
                                Text(
                                    text = if (selectedRecipe.isFlashlightRecharge) "RECARGAR" else "FABRICAR",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
