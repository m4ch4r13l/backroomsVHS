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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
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
import com.backrooms.vhs.game.CraftingRecipe
import com.backrooms.vhs.game.CraftingRecipes
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.ResourceType

/**
 * Menú independiente de Crafteo (cuadrícula 4×4 completa sin scroll ni solapamientos).
 * Toca una receta para ver su detalle y costo en la barra inferior y pulsa FABRICAR.
 */
@Composable
fun CraftingOverlay(
    inventory: InventoryState,
    creativeMode: Boolean = false,
    onCraft: (CraftingRecipe) -> Unit,
    onOpenInventory: () -> Unit,
    onClose: () -> Unit
) {
    val recipes = CraftingRecipes.allRecipes
    var selectedRecipeId by remember {
        val firstCraftable = recipes.firstOrNull { r ->
            val owned = r.output == ItemType.CROWBAR && inventory.hasCrowbar
            !owned && (creativeMode || inventory.canAfford(r.cost))
        }
        mutableStateOf((firstCraftable ?: recipes.firstOrNull())?.id.orEmpty())
    }
    val selectedRecipe = recipes.firstOrNull { it.id == selectedRecipeId } ?: recipes.firstOrNull()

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

            // 4x4 Recipe Grid — all 16 recipes fit on one landscape screen with ZERO scrolling
            val cols = 4
            val rows = (recipes.size + cols - 1) / cols
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.PanelShape)
                    .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.PanelShape)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (r in 0 until rows) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (c in 0 until cols) {
                            val idx = r * cols + c
                            val recipe = recipes.getOrNull(idx)
                            if (recipe == null) {
                                Spacer(modifier = Modifier.weight(1f).fillMaxHeight())
                            } else {
                                val isSelected = selectedRecipe?.id == recipe.id
                                val alreadyOwned = recipe.output == ItemType.CROWBAR && inventory.hasCrowbar
                                val affordable = (creativeMode || inventory.canAfford(recipe.cost)) && !alreadyOwned
                                val borderCol = when {
                                    isSelected -> BackroomsUiTheme.AccentMustard
                                    alreadyOwned -> BackroomsUiTheme.AccentMint.copy(alpha = 0.7f)
                                    affordable -> BackroomsUiTheme.AccentMint.copy(alpha = 0.45f)
                                    else -> BackroomsUiTheme.BorderMuted.copy(alpha = 0.4f)
                                }
                                val bgCol = when {
                                    isSelected -> BackroomsUiTheme.AccentMustard.copy(alpha = 0.16f)
                                    affordable -> BackroomsUiTheme.PanelBg
                                    else -> BackroomsUiTheme.BgVoid.copy(alpha = 0.45f)
                                }

                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(BackroomsUiTheme.SlotShape)
                                        .background(bgCol)
                                        .border(if (isSelected) 2.dp else 1.dp, borderCol, BackroomsUiTheme.SlotShape)
                                        .clickable { selectedRecipeId = recipe.id }
                                        .padding(horizontal = 7.dp, vertical = 4.dp)
                                        .testTag("recipe_tile_${recipe.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = recipe.output.iconVector(),
                                        contentDescription = recipe.output.displayName,
                                        tint = if (affordable || alreadyOwned) recipe.output.category.slotAccent() else BackroomsUiTheme.TextMuted.copy(alpha = 0.55f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        val shortName = recipe.output.shortLabel.ifEmpty { recipe.output.displayName }
                                        Text(
                                            text = if (recipe.outputAmount > 1) "$shortName ×${recipe.outputAmount}" else shortName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 11.sp),
                                            color = when {
                                                alreadyOwned -> BackroomsUiTheme.AccentMint
                                                affordable -> BackroomsUiTheme.TextPrimary
                                                else -> BackroomsUiTheme.TextMuted
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val compactCost = if (alreadyOwned) {
                                            "EQUIPADA"
                                        } else {
                                            recipe.cost.entries.joinToString(" ") { (res, need) -> "${res.shortCode.first()}:$need" }
                                        }
                                        Text(
                                            text = compactCost,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                                            color = when {
                                                alreadyOwned -> BackroomsUiTheme.AccentMint
                                                affordable -> BackroomsUiTheme.AccentGreen
                                                else -> BackroomsUiTheme.AccentRed.copy(alpha = 0.85f)
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Clip
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Fixed bottom detail & craft action bar (56.dp height, zero overlap)
            if (selectedRecipe != null) {
                val alreadyOwned = selectedRecipe.output == ItemType.CROWBAR && inventory.hasCrowbar
                val affordable = (creativeMode || inventory.canAfford(selectedRecipe.cost)) && !alreadyOwned
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderBright.copy(alpha = 0.65f), BackroomsUiTheme.SlotShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = selectedRecipe.output.iconVector(),
                        contentDescription = selectedRecipe.output.displayName,
                        tint = selectedRecipe.output.category.slotAccent(),
                        modifier = Modifier.size(26.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (selectedRecipe.outputAmount > 1) {
                                    "${selectedRecipe.output.displayName} ×${selectedRecipe.outputAmount}"
                                } else {
                                    selectedRecipe.output.displayName
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.sp),
                                color = BackroomsUiTheme.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (alreadyOwned) {
                                Text(
                                    text = "YA EQUIPADA",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = BackroomsUiTheme.AccentMint
                                )
                            } else {
                                selectedRecipe.cost.entries.forEach { (res, need) ->
                                    val have = if (creativeMode) 99 else inventory.resourceCount(res)
                                    val ok = creativeMode || have >= need
                                    val col = if (ok) BackroomsUiTheme.AccentGreen else BackroomsUiTheme.AccentRed
                                    Text(
                                        text = if (creativeMode) "${res.shortCode} ∞/$need" else "${res.shortCode} $have/$need",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = col,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .background(col.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                                            .border(1.dp, col.copy(alpha = 0.7f), BackroomsUiTheme.ChipShape)
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = selectedRecipe.output.description,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = BackroomsUiTheme.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { onCraft(selectedRecipe) },
                        enabled = affordable,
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
                            text = if (alreadyOwned) "LISTO" else "FABRICAR",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
