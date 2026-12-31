package com.backrooms.vhs.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Undo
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.render.HudSnapshot
import com.backrooms.vhs.world.DebugTeleportTarget
import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.TeleportCategory
import com.backrooms.vhs.world.TeleportGroup

data class DebugEntityInspectionItem(
    val id: String,
    val label: String,
    val kindName: String,
    val stateName: String,
    val floor: Int,
    val distanceMeters: Float,
    val statusTimerSec: Float,
    val isDebug: Boolean
)

data class DebugPanelState(
    val isOpen: Boolean = false,
    val freezeAi: Boolean = false,
    val ghostImmortal: Boolean = false,
    val entities: List<DebugEntityInspectionItem> = emptyList(),
    val selectedTeleportGroup: TeleportGroup = TeleportGroup.EXITS_STAIRS,
    val selectedTeleportCategory: TeleportCategory = TeleportCategory.STAIR_NEAREST,
    val searchingTeleport: Boolean = false,
    val teleportResults: List<DebugTeleportTarget> = emptyList(),
    val selectedResultIndex: Int = 0,
    val canReturnToPrevious: Boolean = false,
    val statusNote: String = ""
)

enum class DebugDrawerTab(val label: String) {
    ENTITIES("ENTIDADES"),
    TELEPORT("TELETRANSP."),
    WORLD("MUNDO")
}

/**
 * 3-tab side Debug Panel (Entidades / Teletransporte / Mundo) for local/Creative inspection.
 * Docks compactly on the side so the 3D viewport stays visible while inspecting entities & structures.
 * Strictly hidden in global Online sessions.
 */
@Composable
fun DebugSidePanel(
    hud: HudSnapshot,
    state: DebugPanelState,
    debugRemotePlayer: Boolean,
    onToggleOpen: () -> Unit,
    onSpawnHowler: () -> Unit,
    onSpawnLevel1Entity: (Level1EntityKind) -> Unit,
    onSpawnDebugOutpost: () -> Unit,
    onToggleFreezeAi: () -> Unit,
    onToggleGhostImmortal: () -> Unit,
    onBringEntity: (String) -> Unit,
    onForceEntityState: (String, String) -> Unit,
    onRemoveEntity: (String) -> Unit,
    onClearDebugEntities: () -> Unit,
    onSelectTeleportGroup: (TeleportGroup) -> Unit,
    onSelectTeleportCategory: (TeleportCategory) -> Unit,
    onStepTeleportResult: (Int) -> Unit,
    onTeleportToSelected: () -> Unit,
    onTeleportToManualCoords: (Int, Int, Int) -> Unit,
    onReturnPreviousPosition: () -> Unit,
    onSwitchLevelFloor: (LevelType, Int) -> Unit,
    onForcePowerState: (Level1PowerState) -> Unit,
    onRestockTraders: () -> Unit,
    onDebugRemotePlayerChanged: (Boolean) -> Unit,
    perfMonitorEnabled: Boolean = false,
    onTogglePerfMonitor: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(DebugDrawerTab.ENTITIES) }

    val floorBadge = if (hud.level == LevelType.LEVEL_1) {
        val f = if (hud.level1Floor > 0) "+${hud.level1Floor}" else "${hud.level1Floor}"
        "N1 P$f"
    } else {
        "N${hud.level.id}"
    }

    if (!state.isOpen) {
        Row(
            modifier = modifier
                .heightIn(min = 48.dp)
                .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.92f), BackroomsUiTheme.ChipShape)
                .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.80f), BackroomsUiTheme.ChipShape)
                .clickable(onClick = onToggleOpen)
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("creative_debug_toggle_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = "Abrir panel Debug",
                tint = BackroomsUiTheme.AccentMint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "DEBUG · $floorBadge",
                style = MaterialTheme.typography.labelSmall,
                color = BackroomsUiTheme.AccentMint,
                maxLines = 1
            )
        }
        return
    }

    BackHandler(onBack = onToggleOpen)

    Column(
        modifier = modifier
            .widthIn(min = 430.dp, max = 560.dp)
            .fillMaxHeight(0.92f)
            .background(BackroomsUiTheme.PanelSolid.copy(alpha = 0.95f), BackroomsUiTheme.PanelShape)
            .border(1.5.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.78f), BackroomsUiTheme.PanelShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Drawer header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "DEBUG · $floorBadge · ${hud.level1PowerState.label}",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                    color = BackroomsUiTheme.AccentMint
                )
                val zonePart = if (hud.level == LevelType.LEVEL_1 && hud.level1ZoneName.isNotEmpty()) {
                    hud.level1ZoneName
                } else "Nivel ${hud.level.id}"
                Text(
                    text = "$zonePart · Act ${hud.activeChunksCount} | Prev ${hud.portalPreviewCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = BackroomsUiTheme.TextMuted
                )
            }
            IconButton(
                onClick = onToggleOpen,
                modifier = Modifier.testTag("debug_close_drawer_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Cerrar panel Debug",
                    tint = BackroomsUiTheme.TextPrimary
                )
            }
        }

        // 3 Tabs: Entidades | Teletransporte | Mundo
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DebugDrawerTab.entries.forEach { tab ->
                val selected = activeTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(
                            if (selected) BackroomsUiTheme.AccentAmber.copy(alpha = 0.22f) else BackroomsUiTheme.PanelBg,
                            BackroomsUiTheme.ChipShape
                        )
                        .border(
                            1.dp,
                            if (selected) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.BorderMuted,
                            BackroomsUiTheme.ChipShape
                        )
                        .clickable { activeTab = tab }
                        .testTag("debug_tab_${tab.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (selected) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary,
                        maxLines = 1
                    )
                }
            }
        }

        if (state.statusNote.isNotBlank()) {
            Text(
                text = state.statusNote,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = BackroomsUiTheme.AccentMustard,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.AccentAmber.copy(alpha = 0.12f), BackroomsUiTheme.ChipShape)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Tab Content
        when (activeTab) {
            DebugDrawerTab.ENTITIES -> EntitiesDebugTab(
                hud = hud,
                state = state,
                onSpawnHowler = onSpawnHowler,
                onSpawnLevel1Entity = onSpawnLevel1Entity,
                onSpawnDebugOutpost = onSpawnDebugOutpost,
                onToggleFreezeAi = onToggleFreezeAi,
                onToggleGhostImmortal = onToggleGhostImmortal,
                onBringEntity = onBringEntity,
                onForceEntityState = onForceEntityState,
                onRemoveEntity = onRemoveEntity,
                onClearDebugEntities = onClearDebugEntities,
                modifier = Modifier.weight(1f)
            )

            DebugDrawerTab.TELEPORT -> TeleportDebugTab(
                hud = hud,
                state = state,
                onSelectGroup = onSelectTeleportGroup,
                onSelectCategory = onSelectTeleportCategory,
                onStepResult = onStepTeleportResult,
                onTeleportToSelected = onTeleportToSelected,
                onTeleportToManualCoords = onTeleportToManualCoords,
                onReturnPrevious = onReturnPreviousPosition,
                modifier = Modifier.weight(1f)
            )

            DebugDrawerTab.WORLD -> WorldDebugTab(
                hud = hud,
                debugRemotePlayer = debugRemotePlayer,
                perfMonitorEnabled = perfMonitorEnabled,
                onSwitchLevelFloor = onSwitchLevelFloor,
                onForcePowerState = onForcePowerState,
                onRestockTraders = onRestockTraders,
                onDebugRemotePlayerChanged = onDebugRemotePlayerChanged,
                onTogglePerfMonitor = onTogglePerfMonitor,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EntitiesDebugTab(
    hud: HudSnapshot,
    state: DebugPanelState,
    onSpawnHowler: () -> Unit,
    onSpawnLevel1Entity: (Level1EntityKind) -> Unit,
    onSpawnDebugOutpost: () -> Unit,
    onToggleFreezeAi: () -> Unit,
    onToggleGhostImmortal: () -> Unit,
    onBringEntity: (String) -> Unit,
    onForceEntityState: (String, String) -> Unit,
    onRemoveEntity: (String) -> Unit,
    onClearDebugEntities: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Left column: entity spawners, AI/Ghost toggles, and Clear Debug action
        LazyColumn(
            modifier = Modifier
                .weight(0.46f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                Text(
                    text = "INVOCAR (6–8 m)",
                    style = MaterialTheme.typography.labelSmall,
                    color = BackroomsUiTheme.AccentMustard
                )
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DebugMiniButton(
                        label = "Howler N0",
                        onClick = onSpawnHowler,
                        accent = BackroomsUiTheme.AccentRed,
                        testTag = "dbg_spawn_howler",
                        modifier = Modifier.weight(1f)
                    )
                    DebugMiniButton(
                        label = "Faceling",
                        onClick = { onSpawnLevel1Entity(Level1EntityKind.FACELING) },
                        accent = BackroomsUiTheme.TextPrimary,
                        testTag = "dbg_spawn_faceling",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DebugMiniButton(
                        label = "Skin-Stl.",
                        onClick = { onSpawnLevel1Entity(Level1EntityKind.SKIN_STEALER) },
                        accent = BackroomsUiTheme.AccentRed,
                        testTag = "dbg_spawn_skinstealer",
                        modifier = Modifier.weight(1f)
                    )
                    DebugMiniButton(
                        label = "Hound",
                        onClick = { onSpawnLevel1Entity(Level1EntityKind.HOUND) },
                        accent = BackroomsUiTheme.AccentAmber,
                        testTag = "dbg_spawn_hound",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DebugMiniButton(
                        label = "Smiler",
                        onClick = { onSpawnLevel1Entity(Level1EntityKind.SMILER) },
                        accent = BackroomsUiTheme.AccentBlue,
                        testTag = "dbg_spawn_smiler",
                        modifier = Modifier.weight(1f)
                    )
                    DebugMiniButton(
                        label = "Puesto NPC",
                        onClick = onSpawnDebugOutpost,
                        accent = BackroomsUiTheme.AccentMint,
                        testTag = "dbg_spawn_trader_outpost",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DebugToggleChip(
                        label = if (state.freezeAi) "IA: PAUSA" else "Congelar IA",
                        active = state.freezeAi,
                        onClick = onToggleFreezeAi,
                        testTag = "dbg_toggle_freeze_ai",
                        modifier = Modifier.weight(1f)
                    )
                    DebugToggleChip(
                        label = if (state.ghostImmortal) "FANTASMA" else "Ignorar jug.",
                        active = state.ghostImmortal,
                        onClick = onToggleGhostImmortal,
                        testTag = "dbg_toggle_ghost",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                OutlinedButton(
                    onClick = onClearDebugEntities,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    shape = BackroomsUiTheme.ChipShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("dbg_clear_entities")
                ) {
                    Text(
                        "LIMPIAR DBG",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = BackroomsUiTheme.AccentRed
                    )
                }
            }
        }

        // Right column: active entities inspector list
        Column(
            modifier = Modifier
                .weight(0.54f)
                .fillMaxHeight()
                .background(BackroomsUiTheme.SurfaceDark.copy(alpha = 0.55f), BackroomsUiTheme.SlotShape)
                .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                .padding(7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ACTIVAS (${state.entities.size})",
                style = MaterialTheme.typography.labelSmall,
                color = BackroomsUiTheme.AccentAmber
            )
            if (state.entities.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Sin entidades activas en este piso.",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                        color = BackroomsUiTheme.TextMuted
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.entities, key = { it.id }) { ent ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.PanelBg, BackroomsUiTheme.SlotShape)
                                .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${ent.label}${if (ent.isDebug) " [DBG]" else ""} · P${ent.floor}",
                                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 11.sp),
                                        color = BackroomsUiTheme.AccentMustard,
                                        maxLines = 1
                                    )
                                    val timerTxt = if (ent.statusTimerSec > 0.1f) " · Stun ${"%.1f".format(ent.statusTimerSec)}s" else ""
                                    Text(
                                        text = "${ent.stateName} · ${ent.distanceMeters.toInt()} m$timerTxt",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = BackroomsUiTheme.AccentMint,
                                        maxLines = 1
                                    )
                                }
                                IconButton(
                                    onClick = { onBringEntity(ent.id) },
                                    modifier = Modifier.testTag("dbg_bring_${ent.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MyLocation,
                                        contentDescription = "Traer entidad aquí",
                                        tint = BackroomsUiTheme.AccentAmber
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveEntity(ent.id) },
                                    modifier = Modifier.testTag("dbg_del_${ent.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = "Eliminar entidad",
                                        tint = BackroomsUiTheme.AccentRed
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                listOf("PATROL" to "Patrol", "INVESTIGATE" to "Invest.", "CHASE" to "Chase", "STUNNED" to "Stun").forEach { (cmd, lbl) ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.ChipShape)
                                            .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.ChipShape)
                                            .clickable { onForceEntityState(ent.id, cmd) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            lbl,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = BackroomsUiTheme.TextPrimary,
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
    }
}

@Composable
private fun TeleportDebugTab(
    hud: HudSnapshot,
    state: DebugPanelState,
    onSelectGroup: (TeleportGroup) -> Unit,
    onSelectCategory: (TeleportCategory) -> Unit,
    onStepResult: (Int) -> Unit,
    onTeleportToSelected: () -> Unit,
    onTeleportToManualCoords: (Int, Int, Int) -> Unit,
    onReturnPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    var manualFloor by remember(hud.level1Floor) { mutableIntStateOf(hud.level1Floor) }
    var manualCxText by remember { mutableStateOf("0") }
    var manualCzText by remember { mutableStateOf("0") }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Group selector pills
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TeleportGroup.entries.forEach { grp ->
                    val sel = state.selectedTeleportGroup == grp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .background(
                                if (sel) BackroomsUiTheme.AccentMint.copy(alpha = 0.22f) else BackroomsUiTheme.PanelBg,
                                BackroomsUiTheme.ChipShape
                            )
                            .border(
                                1.dp,
                                if (sel) BackroomsUiTheme.AccentMint else BackroomsUiTheme.BorderMuted,
                                BackroomsUiTheme.ChipShape
                            )
                            .clickable { onSelectGroup(grp) }
                            .testTag("dbg_tp_grp_${grp.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = grp.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = if (sel) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Category chips inside selected group
        item {
            val cats = TeleportCategory.entries.filter { it.group == state.selectedTeleportGroup }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                cats.forEach { cat ->
                    val sel = state.selectedTeleportCategory == cat
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .background(
                                if (sel) BackroomsUiTheme.AccentAmber.copy(alpha = 0.24f) else BackroomsUiTheme.SurfaceDark,
                                BackroomsUiTheme.ChipShape
                            )
                            .border(
                                1.dp,
                                if (sel) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.BorderMuted,
                                BackroomsUiTheme.ChipShape
                            )
                            .clickable { onSelectCategory(cat) }
                            .padding(horizontal = 10.dp)
                            .testTag("dbg_tp_cat_${cat.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (sel) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Search result card + Prev/Next/Go/Return
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                    .border(1.dp, BackroomsUiTheme.AccentAmber.copy(alpha = 0.55f), BackroomsUiTheme.SlotShape)
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when {
                    state.searchingTeleport -> {
                        Text(
                            text = "Buscando en la semilla…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BackroomsUiTheme.AccentAmber
                        )
                    }
                    state.teleportResults.isEmpty() -> {
                        val emptyMsg = if (state.selectedTeleportCategory.isBuiltCategory) {
                            "Sin construir en este nivel."
                        } else {
                            "No se encontró coincidencia cercana."
                        }
                        Text(
                            text = emptyMsg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = BackroomsUiTheme.TextMuted
                        )
                    }
                    else -> {
                        val idx = state.selectedResultIndex.coerceIn(0, state.teleportResults.lastIndex)
                        val cur = state.teleportResults[idx]
                        val fStr = if (cur.floor > 0) "+${cur.floor}" else "${cur.floor}"
                        Text(
                            text = "${cur.label} (${idx + 1}/${state.teleportResults.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 12.sp),
                            color = BackroomsUiTheme.AccentMustard
                        )
                        Text(
                            text = "N${cur.level.id} · P$fStr · Chunk (${cur.cx}, ${cur.cz}) · ${cur.distanceMeters.toInt()} m",
                            style = MaterialTheme.typography.labelSmall,
                            color = BackroomsUiTheme.AccentMint
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onStepResult(-1) },
                                enabled = state.teleportResults.size > 1,
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                shape = BackroomsUiTheme.ChipShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dbg_tp_prev")
                            ) {
                                Text("ANTERIOR", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
                            }
                            OutlinedButton(
                                onClick = { onStepResult(1) },
                                enabled = state.teleportResults.size > 1,
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                shape = BackroomsUiTheme.ChipShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("dbg_tp_next")
                            ) {
                                Text("SIGUIENTE", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp))
                            }
                        }
                        Button(
                            onClick = onTeleportToSelected,
                            shape = BackroomsUiTheme.ChipShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BackroomsUiTheme.AccentAmber,
                                contentColor = BackroomsUiTheme.BgVoid
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("dbg_tp_go_btn")
                        ) {
                            Text("TELETRANSPORTAR AQUÍ", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Return to previous position button
        item {
            OutlinedButton(
                onClick = onReturnPrevious,
                enabled = state.canReturnToPrevious,
                shape = BackroomsUiTheme.ChipShape,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = BackroomsUiTheme.AccentMint,
                    disabledContentColor = BackroomsUiTheme.TextMuted.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("dbg_tp_return_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Undo,
                    contentDescription = "Volver a posición anterior",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("VOLVER (POSICIÓN ANTERIOR)", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
            }
        }

        // Manual (floor, cx, cz) coordinate jump
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.SurfaceDark, BackroomsUiTheme.SlotShape)
                    .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "IR A COORDENADAS (PISO, CX, CZ)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = BackroomsUiTheme.TextMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(-1, 0, 1).forEach { f ->
                        val sel = manualFloor == f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .background(
                                    if (sel) BackroomsUiTheme.AccentMint.copy(alpha = 0.2f) else BackroomsUiTheme.PanelBg,
                                    BackroomsUiTheme.ChipShape
                                )
                                .border(1.dp, if (sel) BackroomsUiTheme.AccentMint else BackroomsUiTheme.BorderMuted, BackroomsUiTheme.ChipShape)
                                .clickable { manualFloor = f },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (f > 0) "P+$f" else "P$f", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tfColors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = BackroomsUiTheme.TextPrimary,
                        unfocusedTextColor = BackroomsUiTheme.TextPrimary,
                        focusedBorderColor = BackroomsUiTheme.AccentAmber,
                        unfocusedBorderColor = BackroomsUiTheme.BorderMuted
                    )
                    OutlinedTextField(
                        value = manualCxText,
                        onValueChange = { manualCxText = it.filter { ch -> ch == '-' || ch.isDigit() }.take(5) },
                        label = { Text("cx", fontSize = 10.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = tfColors,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = manualCzText,
                        onValueChange = { manualCzText = it.filter { ch -> ch == '-' || ch.isDigit() }.take(5) },
                        label = { Text("cz", fontSize = 10.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = tfColors,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val cx = manualCxText.toIntOrNull() ?: 0
                            val cz = manualCzText.toIntOrNull() ?: 0
                            onTeleportToManualCoords(manualFloor, cx, cz)
                        },
                        shape = BackroomsUiTheme.ChipShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BackroomsUiTheme.AccentMint,
                            contentColor = BackroomsUiTheme.BgVoid
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("dbg_tp_manual_go")
                    ) {
                        Text("IR", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorldDebugTab(
    hud: HudSnapshot,
    debugRemotePlayer: Boolean,
    perfMonitorEnabled: Boolean,
    onSwitchLevelFloor: (LevelType, Int) -> Unit,
    onForcePowerState: (Level1PowerState) -> Unit,
    onRestockTraders: () -> Unit,
    onDebugRemotePlayerChanged: (Boolean) -> Unit,
    onTogglePerfMonitor: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text("CAMBIAR NIVEL / PISO", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard)
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DebugToggleChip("N0", hud.level == LevelType.LEVEL_0, { onSwitchLevelFloor(LevelType.LEVEL_0, 0) }, "creative_btn_n0", Modifier.weight(1f))
                DebugToggleChip("L1 -1", hud.level == LevelType.LEVEL_1 && hud.level1Floor == -1, { onSwitchLevelFloor(LevelType.LEVEL_1, -1) }, "creative_btn_l1_m1", Modifier.weight(1f))
                DebugToggleChip("L1 0", hud.level == LevelType.LEVEL_1 && hud.level1Floor == 0, { onSwitchLevelFloor(LevelType.LEVEL_1, 0) }, "creative_btn_l1_0", Modifier.weight(1f))
                DebugToggleChip("L1 +1", hud.level == LevelType.LEVEL_1 && hud.level1Floor == 1, { onSwitchLevelFloor(LevelType.LEVEL_1, 1) }, "creative_btn_l1_p1", Modifier.weight(1f))
            }
        }

        item {
            Text("CICLO DE ENERGÍA (NIVEL 1)", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentAmber)
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Level1PowerState.entries.forEach { st ->
                    DebugToggleChip(
                        label = st.label,
                        active = hud.level1PowerState == st,
                        onClick = { onForcePowerState(st) },
                        testTag = "dbg_power_${st.name.lowercase()}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onRestockTraders,
                shape = BackroomsUiTheme.ChipShape,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = BackroomsUiTheme.AccentAmber),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("dbg_restock_traders")
            ) {
                Icon(
                    imageVector = Icons.Filled.ElectricBolt,
                    contentDescription = "Recargar stock del Comerciante",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("RECARGAR STOCK COMERCIANTES", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
            }
        }

        item {
            OutlinedButton(
                onClick = { onDebugRemotePlayerChanged(!debugRemotePlayer) },
                shape = BackroomsUiTheme.ChipShape,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (debugRemotePlayer) BackroomsUiTheme.AccentMint.copy(alpha = 0.20f) else BackroomsUiTheme.PanelBg,
                    contentColor = if (debugRemotePlayer) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("creative_btn_debug_player")
            ) {
                Icon(
                    imageVector = Icons.Filled.Person,
                    contentDescription = "Jugador de prueba 3ª persona",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (debugRemotePlayer) "JUGADOR DE PRUEBA (3ªP): ON" else "JUGADOR DE PRUEBA (3ªP): OFF",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                )
            }
        }

        item {
            OutlinedButton(
                onClick = onTogglePerfMonitor,
                shape = BackroomsUiTheme.ChipShape,
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (perfMonitorEnabled) BackroomsUiTheme.AccentAmber.copy(alpha = 0.22f) else BackroomsUiTheme.PanelBg,
                    contentColor = if (perfMonitorEnabled) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.TextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("debug_toggle_perf_monitor_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.ElectricBolt,
                    contentDescription = "Alternar monitor de rendimiento",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (perfMonitorEnabled) "MONITOR DE RENDIMIENTO: ON" else "MONITOR DE RENDIMIENTO: OFF",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                )
            }
        }
    }
}

@Composable
private fun DebugMiniButton(
    label: String,
    onClick: () -> Unit,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .background(accent.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
            .border(1.dp, accent.copy(alpha = 0.72f), BackroomsUiTheme.ChipShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = accent,
            maxLines = 1
        )
    }
}

@Composable
private fun DebugToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bg = if (active) BackroomsUiTheme.AccentMint.copy(alpha = 0.24f) else BackroomsUiTheme.PanelBg
    val fg = if (active) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary
    val border = if (active) BackroomsUiTheme.AccentMint else BackroomsUiTheme.BorderMuted
    Box(
        modifier = modifier
            .height(48.dp)
            .background(bg, BackroomsUiTheme.ChipShape)
            .border(1.dp, border, BackroomsUiTheme.ChipShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = fg,
            maxLines = 1
        )
    }
}
