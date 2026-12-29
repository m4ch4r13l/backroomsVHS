package com.backrooms.vhs.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Workspaces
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
import com.backrooms.vhs.game.ResourceType

fun ResourceType.badgeColor(): Color = when (this) {
    ResourceType.MAT -> Color(0xFFD2A679)
    ResourceType.ELC -> Color(0xFF7EC8E3)
    ResourceType.SUM -> Color(0xFF88D49E)
}

fun ItemCategory.slotAccent(): Color = when (this) {
    ItemCategory.RESOURCE -> BackroomsUiTheme.CatResource
    ItemCategory.STRUCTURE -> BackroomsUiTheme.CatStructure
    ItemCategory.CONSUMABLE -> BackroomsUiTheme.CatConsumable
    ItemCategory.TACTICAL -> BackroomsUiTheme.CatTactical
    ItemCategory.TOOL -> BackroomsUiTheme.CatTool
}

fun ItemType.iconVector(): ImageVector = when (this) {
    ItemType.RES_MAT -> Icons.Filled.Construction
    ItemType.RES_ELC -> Icons.Filled.Memory
    ItemType.RES_SUM -> Icons.Filled.Inventory2
    ItemType.WALL_PANEL -> Icons.Filled.ViewAgenda
    ItemType.DOOR_WALL -> Icons.Filled.DoorFront
    ItemType.BARRICADE -> Icons.Filled.Shield
    ItemType.STORAGE_CRATE -> Icons.Filled.Inventory2
    ItemType.COT_BED -> Icons.Filled.Bed
    ItemType.STABLE_LAMP -> Icons.Filled.Lightbulb
    ItemType.CRT_DESK -> Icons.Filled.Tv
    ItemType.CRAFTING_BENCH -> Icons.Filled.Workspaces
    ItemType.MAP_BEACON -> Icons.Filled.Place
    ItemType.EXTINGUISHER -> Icons.Filled.LocalFireDepartment
    ItemType.FLARE -> Icons.Filled.Flare
    ItemType.EMPTY_CAN -> Icons.Filled.Inventory2
    ItemType.CHALK -> Icons.Filled.Edit
    ItemType.ALMOND_WATER -> Icons.Filled.WaterDrop
    ItemType.BATTERY -> Icons.Filled.BatteryChargingFull
    ItemType.BANDAGE -> Icons.Filled.MedicalServices
    ItemType.CROWBAR -> Icons.Filled.Handyman
    ItemType.VHS_TAPE -> Icons.Filled.Videocam
    ItemType.RADIO -> Icons.Filled.SettingsInputAntenna
}

/**
 * Reusable Minecraft-style inventory slot box used in Hotbar (48.dp), Backpack (52–56.dp),
 * and Storage Crate (52–56.dp).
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
                    .padding(bottom = if (size >= 52.dp) 6.dp else 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Icon(
                    imageVector = stack.type.iconVector(),
                    contentDescription = stack.type.displayName,
                    tint = if (selected) BackroomsUiTheme.TextPrimary else accent,
                    modifier = Modifier.size(if (size >= 52.dp) 22.dp else 18.dp)
                )
                if (size >= 52.dp) {
                    Text(
                        text = stack.type.shortLabel.ifEmpty { stack.type.displayName.take(5) },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.sp),
                        color = BackroomsUiTheme.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }

            // Stack count badge (bottom-right)
            val badgeText = when {
                showInfinity && stack.type.maxStack > 1 -> "∞"
                stack.maxStack > 1 || stack.count > 1 -> stack.count.toString()
                else -> ""
            }
            if (badgeText.isNotEmpty()) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = if (size >= 52.dp) 10.sp else 9.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 10.sp
                    ),
                    color = BackroomsUiTheme.TextPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 3.dp, bottom = 2.dp)
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.78f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 3.dp, vertical = 1.dp)
                )
            }
        }
    }
}
