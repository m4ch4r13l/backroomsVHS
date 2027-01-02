package com.backrooms.vhs.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbIncandescent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.ItemCategory
import com.backrooms.vhs.game.ItemType

fun ItemCategory.slotAccent(): Color = when (this) {
    ItemCategory.RESOURCE -> BackroomsUiTheme.CatResource
    ItemCategory.EQUIPMENT -> BackroomsUiTheme.AccentAmber
    ItemCategory.STRUCTURE -> BackroomsUiTheme.CatStructure
    ItemCategory.TACTICAL -> BackroomsUiTheme.CatTactical
    ItemCategory.CONSUMABLE -> BackroomsUiTheme.CatConsumable
    ItemCategory.UNIQUE -> BackroomsUiTheme.CatTool
}

fun ItemType.iconVector(): ImageVector = when (this) {
    // A. Base resources
    ItemType.WOOD_PLANK -> Icons.Filled.ViewAgenda
    ItemType.SCRAP_METAL -> Icons.Filled.Construction
    ItemType.DUCT_TAPE -> Icons.Filled.Album
    ItemType.OLD_CELL -> Icons.Filled.BatteryAlert
    ItemType.WIRE_PART -> Icons.Filled.Memory
    ItemType.RAG_CLEAN -> Icons.Filled.Layers
    ItemType.CHEM_TUBE -> Icons.Filled.Science
    ItemType.PAPER_SHEET -> Icons.Filled.Description
    // B. Lighting equipment
    ItemType.FLASHLIGHT -> Icons.Filled.FlashlightOn
    // C. Buildable structures
    ItemType.WALL_MODULAR -> Icons.Filled.GridView
    ItemType.WALL_DOOR -> Icons.Filled.DoorFront
    ItemType.BARRICADE_HIGH -> Icons.Filled.Shield
    ItemType.BASE_CRATE -> Icons.Filled.Inventory2
    ItemType.REFUGE_COT -> Icons.Filled.Bed
    ItemType.STABLE_LAMP -> Icons.Filled.WbIncandescent
    ItemType.CRT_DESK -> Icons.Filled.Tv
    ItemType.CRAFTING_TABLE -> Icons.Filled.BuildCircle
    ItemType.TAPE_BEACON -> Icons.Filled.Place
    // D. Tactical & consumables
    ItemType.FLARE -> Icons.Filled.Flare
    ItemType.EMPTY_CAN -> Icons.Filled.LocalDrink
    ItemType.CHALK_TAPE -> Icons.Filled.Edit
    ItemType.NOTE_ITEM -> Icons.Filled.StickyNote2
    ItemType.ALMOND_WATER -> Icons.Filled.WaterDrop
    ItemType.BATTERY_CELL -> Icons.Filled.BatteryChargingFull
    ItemType.BANDAGE -> Icons.Filled.MedicalServices
    ItemType.WALKIE_RADIO -> Icons.Filled.SettingsInputAntenna
    // E. Unique tools & collectibles
    ItemType.EXTINGUISHER -> Icons.Filled.LocalFireDepartment
    ItemType.CROWBAR -> Icons.Filled.Handyman
    ItemType.VHS_TAPE -> Icons.Filled.Videocam
}

/**
 * Reusable retro-liminal inventory slot box used in Hotbar (48.dp), Backpack (48-64.dp),
 * Storage Crate, and Corpse Backpack. Displays live battery bar on FLASHLIGHT slots.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InventorySlotBox(
    slot: InventorySlot,
    selected: Boolean,
    size: Dp = 54.dp,
    slotLabelPrefix: String? = null,
    showInfinity: Boolean = false,
    testTag: String = "slot_${slot.index}",
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null
) {
    val stack = slot.item
    val accent = stack?.type?.category?.slotAccent() ?: BackroomsUiTheme.BorderMuted
    val borderColor = when {
        selected -> BackroomsUiTheme.AccentMint
        stack != null -> accent.copy(alpha = 0.78f)
        else -> BackroomsUiTheme.BorderMuted.copy(alpha = 0.38f)
    }
    val bgColor = when {
        selected -> BackroomsUiTheme.AccentMint.copy(alpha = 0.16f)
        stack != null -> BackroomsUiTheme.SurfaceDark.copy(alpha = 0.90f)
        else -> BackroomsUiTheme.SurfaceDark.copy(alpha = 0.52f)
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(BackroomsUiTheme.SlotShape)
            .background(bgColor)
            .border(if (selected) 2.dp else 1.dp, borderColor, BackroomsUiTheme.SlotShape)
            .combinedClickable(
                onClick = onClick,
                onDoubleClick = onDoubleClick
            )
            .testTag(testTag)
    ) {
        if (slotLabelPrefix != null) {
            Text(
                text = slotLabelPrefix,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                color = BackroomsUiTheme.TextMuted.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 3.dp, top = 2.dp)
            )
        }

        if (stack != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (stack.type == ItemType.FLASHLIGHT) 7.dp else if (size >= 52.dp) 6.dp else 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ItemIcon(
                    item = stack.type,
                    contentDescription = stack.type.displayName,
                    tintFallback = if (selected) BackroomsUiTheme.TextPrimary else accent,
                    size = if (size >= 52.dp) 26.dp else 22.dp,
                    highlighted = selected
                )
                if (size >= 52.dp) {
                    Text(
                        text = stack.type.shortLabel.ifEmpty { stack.type.displayName.take(6) },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                        color = BackroomsUiTheme.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }

            if (stack.type == ItemType.FLASHLIGHT || stack.type == ItemType.EXTINGUISHER) {
                val bat = (stack.batteryPct ?: 100f).coerceIn(0f, 100f)
                val batColor = when {
                    bat <= 10f -> BackroomsUiTheme.AccentRed
                    bat <= 35f -> BackroomsUiTheme.AccentAmber
                    stack.type == ItemType.EXTINGUISHER -> BackroomsUiTheme.TextPrimary
                    else -> BackroomsUiTheme.AccentMint
                }
                Text(
                    text = "${bat.toInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 9.sp
                    ),
                    color = batColor,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp, top = 2.dp)
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.78f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 2.dp, vertical = 0.5.dp)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                        .height(3.dp)
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.85f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth((bat / 100f).coerceIn(0f, 1f))
                            .background(batColor)
                    )
                }
            } else {
                val isInf = showInfinity && stack.type.maxStack > 1
                val badgeText = when {
                    isInf -> "INF"
                    stack.maxStack > 1 || stack.count > 1 -> stack.count.toString()
                    else -> ""
                }
                if (badgeText.isNotEmpty()) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (isInf) 8.sp else if (size >= 52.dp) 10.sp else 9.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 9.sp
                        ),
                        color = if (isInf) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 2.dp, bottom = 2.dp)
                            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.84f), BackroomsUiTheme.ChipShape)
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}
