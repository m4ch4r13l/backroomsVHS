package com.backrooms.vhs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.backrooms.vhs.game.SaveSlotMeta
import com.backrooms.vhs.network.ConnectionMode
import com.backrooms.vhs.network.DiscoveredRoom
import com.backrooms.vhs.network.MultiplayerConnectionState
import com.backrooms.vhs.network.MultiplayerUiSnapshot
import com.backrooms.vhs.network.NetworkRole

private enum class MpTab(val label: String) {
    HOST("CREAR SALA"),
    LAN_SCAN("BUSCAR LAN"),
    DIRECT("IP / CÓDIGO")
}

/**
 * Retro VHS Multiplayer lobby overlay offering:
 *   1. Host Room (LAN mDNS or Online/Direct IP, 2–4 players, save/seed selector)
 *   2. Automatic LAN Discovery via NsdManager (zero IP typing)
 *   3. Direct IP:Port or Room Code join
 */
@Composable
fun MultiplayerOverlay(
    mpState: MultiplayerUiSnapshot,
    saveSlots: List<SaveSlotMeta>,
    defaultSeedInput: String,
    defaultCreative: Boolean,
    onStartHost: (roomName: String, playerName: String, seed: Long, creative: Boolean, mode: ConnectionMode, maxPlayers: Int) -> Unit,
    onStartLanScan: () -> Unit,
    onStopLanScan: () -> Unit,
    onJoinLanRoom: (room: DiscoveredRoom, playerName: String) -> Unit,
    onJoinByCode: (addressOrCode: String, playerName: String) -> Unit,
    onClose: () -> Unit
) {
    var activeTab by remember { mutableStateOf(MpTab.HOST) }
    var playerName by remember { mutableStateOf(mpState.playerName.ifBlank { "Explorador" }) }
    var roomName by remember { mutableStateOf(mpState.roomName.ifBlank { "Refugio VHS" }) }
    var seedText by remember { mutableStateOf(saveSlots.firstOrNull()?.seed?.toString() ?: defaultSeedInput) }
    var selectedMode by remember { mutableStateOf(ConnectionMode.LAN) }
    var maxPlayers by remember { mutableIntStateOf(4) }
    var useCreative by remember { mutableStateOf(defaultCreative) }
    var joinInput by remember { mutableStateOf("") }

    LaunchedEffect(activeTab) {
        if (activeTab == MpTab.LAN_SCAN) {
            onStartLanScan()
        } else {
            onStopLanScan()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.90f))
            .safeDrawingPadding()
            .padding(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.Center)
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .padding(horizontal = 16.dp, vertical = 10.dp),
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
                    Icon(Icons.Filled.Lan, contentDescription = null, tint = BackroomsUiTheme.AccentMint)
                    Text(
                        text = "MULTIJUGADOR · VHS LINK",
                        style = MaterialTheme.typography.headlineMedium,
                        color = BackroomsUiTheme.AccentMustard
                    )
                }
                IconButton(
                    onClick = {
                        onStopLanScan()
                        onClose()
                    },
                    modifier = Modifier.size(48.dp).testTag("mp_close_btn")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar multijugador", tint = BackroomsUiTheme.TextPrimary)
                }
            }

            // Tab Strip (3 clear options)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MpTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val accent = when (tab) {
                        MpTab.HOST -> BackroomsUiTheme.AccentMustard
                        MpTab.LAN_SCAN -> BackroomsUiTheme.AccentMint
                        MpTab.DIRECT -> BackroomsUiTheme.AccentAmber
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(BackroomsUiTheme.SlotShape)
                            .background(if (selected) accent.copy(alpha = 0.22f) else BackroomsUiTheme.BgVoid.copy(alpha = 0.72f))
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) accent else BackroomsUiTheme.BorderMuted,
                                shape = BackroomsUiTheme.SlotShape
                            )
                            .clickable { activeTab = tab }
                            .padding(horizontal = 8.dp)
                            .testTag("mp_tab_${tab.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        val icon = when (tab) {
                            MpTab.HOST -> Icons.Filled.Dns
                            MpTab.LAN_SCAN -> Icons.Filled.Wifi
                            MpTab.DIRECT -> Icons.Filled.Public
                        }
                        Icon(icon, contentDescription = null, tint = if (selected) accent else BackroomsUiTheme.TextMuted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) accent else BackroomsUiTheme.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Error / Status banner
            if (mpState.statusError != null) {
                Text(
                    text = mpState.statusError,
                    style = MaterialTheme.typography.labelSmall,
                    color = BackroomsUiTheme.AccentRed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BackroomsUiTheme.AccentRed.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                        .border(1.dp, BackroomsUiTheme.AccentRed.copy(alpha = 0.6f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // Active Tab Body
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Left shared identity column
                Column(
                    modifier = Modifier
                        .width(210.dp)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.62f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("TU IDENTIDAD", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard)
                    RetroTextField(
                        value = playerName,
                        onValueChange = { if (it.length <= 16) playerName = it },
                        label = "Nombre de explorador",
                        tag = "mp_player_name_input"
                    )
                    Text(
                        text = "Voz: Toggle Mic + filtro de ruido.\nRadio: Global C1–C4 (sin pila).",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.TextMuted
                    )
                    if (mpState.role == NetworkRole.HOST && mpState.roomCode.isNotBlank()) {
                        Spacer(Modifier.weight(1f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BackroomsUiTheme.AccentMint.copy(alpha = 0.12f), BackroomsUiTheme.ChipShape)
                                .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.65f), BackroomsUiTheme.ChipShape)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("SALA ACTIVA", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMint)
                            Text("IP: ${mpState.hostIp}:${mpState.tcpPort}", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary)
                            Text("CÓD: ${mpState.roomCode}", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard)
                        }
                    }
                }

                // Right dynamic panel per tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.55f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(12.dp)
                ) {
                    when (activeTab) {
                        MpTab.HOST -> {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    RetroTextField(
                                        value = roomName,
                                        onValueChange = { if (it.length <= 20) roomName = it },
                                        label = "Nombre de sala",
                                        tag = "mp_room_name_input",
                                        modifier = Modifier.weight(1f)
                                    )
                                    RetroTextField(
                                        value = seedText,
                                        onValueChange = { if (it.length <= 12 && it.all { c -> c.isDigit() || c == '-' }) seedText = it },
                                        label = "Semilla",
                                        tag = "mp_seed_input",
                                        modifier = Modifier.width(136.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ConnectionMode.entries.forEach { mode ->
                                        val selected = selectedMode == mode
                                        OutlinedButton(
                                            onClick = { selectedMode = mode },
                                            shape = BackroomsUiTheme.ChipShape,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (selected) BackroomsUiTheme.AccentMint.copy(alpha = 0.2f) else Color.Transparent,
                                                contentColor = if (selected) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary
                                            ),
                                            modifier = Modifier.weight(1f).height(48.dp).testTag("mp_mode_${mode.name.lowercase()}")
                                        ) {
                                            Text(mode.label, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    // Max players 2–4
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOf(2, 3, 4).forEach { count ->
                                            val sel = maxPlayers == count
                                            Box(
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(BackroomsUiTheme.ChipShape)
                                                    .background(if (sel) BackroomsUiTheme.AccentMustard.copy(alpha = 0.26f) else Color.Transparent)
                                                    .border(
                                                        if (sel) 1.5.dp else 1.dp,
                                                        if (sel) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.BorderMuted,
                                                        BackroomsUiTheme.ChipShape
                                                    )
                                                    .clickable { maxPlayers = count },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("${count}P", style = MaterialTheme.typography.labelSmall, color = if (sel) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextPrimary)
                                            }
                                        }
                                    }
                                }

                                // Quick mode toggle: Supervivencia vs Creativo
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { useCreative = !useCreative },
                                        shape = BackroomsUiTheme.ChipShape,
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (useCreative) BackroomsUiTheme.AccentMint.copy(alpha = 0.16f) else Color.Transparent
                                        ),
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text(
                                            text = if (useCreative) "MODO: CREATIVO" else "MODO: SUPERVIVENCIA",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (useCreative) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary
                                        )
                                    }
                                    if (saveSlots.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { seedText = saveSlots.first().seed.toString() },
                                            shape = BackroomsUiTheme.ChipShape,
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("USAR ÚLTIMA SEMILLA", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextMuted)
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        val seed = seedText.toLongOrNull() ?: 199807L
                                        onStartHost(roomName, playerName, seed, useCreative, selectedMode, maxPlayers)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BackroomsUiTheme.AccentMustard,
                                        contentColor = BackroomsUiTheme.BgVoid
                                    ),
                                    shape = BackroomsUiTheme.SlotShape,
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("mp_host_start_btn")
                                ) {
                                    Text("INICIAR SALA (${selectedMode.label.uppercase()})", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }

                        MpTab.LAN_SCAN -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (mpState.connectionState == MultiplayerConnectionState.SCANNING) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = BackroomsUiTheme.AccentMint
                                            )
                                        }
                                        Text(
                                            text = "SALAS EN TU WI-FI (${mpState.discoveredRooms.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BackroomsUiTheme.AccentMint
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onStartLanScan,
                                        shape = BackroomsUiTheme.ChipShape,
                                        modifier = Modifier.height(48.dp).testTag("mp_lan_refresh_btn")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = BackroomsUiTheme.AccentMint)
                                        Spacer(Modifier.width(4.dp))
                                        Text("BUSCAR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary)
                                    }
                                }

                                if (mpState.discoveredRooms.isEmpty()) {
                                    Box(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Buscando salas Backrooms VHS en la red Wi-Fi local…\nAsegúrate de que el anfitrión haya pulsado CREAR SALA.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = BackroomsUiTheme.TextMuted
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        items(mpState.discoveredRooms, key = { it.id }) { room ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.ChipShape)
                                                    .border(1.dp, BackroomsUiTheme.AccentMint.copy(alpha = 0.55f), BackroomsUiTheme.ChipShape)
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(room.roomName, style = MaterialTheme.typography.titleMedium, color = BackroomsUiTheme.TextPrimary)
                                                    Text(
                                                        text = "Nivel ${room.levelId} · ${room.hostAddress}:${room.tcpPort} · máx ${room.maxPlayers}P",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = BackroomsUiTheme.TextMuted
                                                    )
                                                }
                                                Button(
                                                    onClick = { onJoinLanRoom(room, playerName) },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = BackroomsUiTheme.AccentMint,
                                                        contentColor = BackroomsUiTheme.BgVoid
                                                    ),
                                                    shape = BackroomsUiTheme.ChipShape,
                                                    modifier = Modifier.height(48.dp)
                                                ) {
                                                    Text("UNIRSE", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        MpTab.DIRECT -> {
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Conecta por dirección IP:Puerto o código de sala mostrado en la pantalla del anfitrión. La capa de señalización está lista para relay Online.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BackroomsUiTheme.TextMuted
                                )
                                RetroTextField(
                                    value = joinInput,
                                    onValueChange = { if (it.length <= 40) joinInput = it },
                                    label = "Ej: 192.168.1.45:49321 o C0A8-012D-C0A9",
                                    tag = "mp_direct_input"
                                )
                                Button(
                                    onClick = { onJoinByCode(joinInput, playerName) },
                                    enabled = joinInput.isNotBlank() && mpState.connectionState != MultiplayerConnectionState.CONNECTING,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BackroomsUiTheme.AccentAmber,
                                        contentColor = BackroomsUiTheme.BgVoid
                                    ),
                                    shape = BackroomsUiTheme.SlotShape,
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("mp_direct_connect_btn")
                                ) {
                                    if (mpState.connectionState == MultiplayerConnectionState.CONNECTING) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = BackroomsUiTheme.BgVoid)
                                        Spacer(Modifier.width(8.dp))
                                        Text("CONECTANDO...", style = MaterialTheme.typography.titleMedium)
                                    } else {
                                        Text("CONECTAR A SALA", style = MaterialTheme.typography.titleMedium)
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
private fun RetroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BackroomsUiTheme.AccentMustard,
            unfocusedBorderColor = BackroomsUiTheme.BorderMuted,
            focusedTextColor = BackroomsUiTheme.TextPrimary,
            unfocusedTextColor = BackroomsUiTheme.TextPrimary,
            cursorColor = BackroomsUiTheme.AccentMustard,
            focusedLabelColor = BackroomsUiTheme.AccentMustard,
            unfocusedLabelColor = BackroomsUiTheme.TextMuted
        ),
        modifier = modifier.testTag(tag)
    )
}
