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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.auth.AccountSession
import com.backrooms.vhs.game.SaveSlotMeta
import com.backrooms.vhs.game.SavedSettings
import com.backrooms.vhs.network.ConnectionMode
import com.backrooms.vhs.network.DiscoveredRoom
import com.backrooms.vhs.network.MultiplayerConnectionState
import com.backrooms.vhs.network.MultiplayerUiSnapshot
import com.backrooms.vhs.network.NetworkRole

private enum class MpTab(val label: String) {
    ONLINE("MODO ONLINE"),
    HOST("CREAR SALA"),
    DIRECT("IP / CÓDIGO")
}

/**
 * Retro VHS Multiplayer lobby overlay:
 *  - Left column: TU IDENTIDAD (live profile + synced voice mode from Settings)
 *  - Right column: [ MODO ONLINE ] [ CREAR SALA ] [ IP / CÓDIGO ]
 */
@Composable
fun MultiplayerOverlay(
    mpState: MultiplayerUiSnapshot,
    account: AccountSession,
    settings: SavedSettings,
    saveSlots: List<SaveSlotMeta>,
    defaultSeedInput: String,
    onEnterCloudOnline: () -> Unit,
    onStartHost: (roomName: String, playerName: String, seed: Long, creative: Boolean, mode: ConnectionMode, maxPlayers: Int) -> Unit,
    onStartLanScan: () -> Unit,
    onStopLanScan: () -> Unit,
    onJoinLanRoom: (room: DiscoveredRoom, playerName: String) -> Unit,
    onJoinByCode: (addressOrCode: String, playerName: String) -> Unit,
    onClose: () -> Unit
) {
    var activeTab by remember { mutableStateOf(MpTab.ONLINE) }
    val initialName = remember(account.displayName, mpState.playerName) {
        when {
            account.isLinked && account.displayName.isNotBlank() -> account.displayName.take(16)
            mpState.playerName.isNotBlank() -> mpState.playerName.take(16)
            else -> "Explorador"
        }
    }
    var playerName by remember { mutableStateOf(initialName) }
    var roomName by remember { mutableStateOf(mpState.roomName.ifBlank { "Refugio VHS" }) }
    var seedText by remember { mutableStateOf(saveSlots.firstOrNull()?.seed?.toString() ?: defaultSeedInput) }
    var selectedMode by remember { mutableStateOf(ConnectionMode.LAN) }
    var maxPlayers by remember { mutableIntStateOf(4) }
    var useCreative by remember { mutableStateOf(false) }
    var joinInput by remember { mutableStateOf("") }

    // Unified voice status string synchronized with Settings
    val voiceSummary = remember(settings.micAlwaysTransmit, settings.micEchoCancel) {
        val inputMode = if (settings.micAlwaysTransmit) "Enviar siempre" else "Detección (VAD)"
        val filterPart = if (settings.micEchoCancel) " + filtro" else ""
        "Voz: $inputMode$filterPart"
    }

    LaunchedEffect(activeTab) {
        if (activeTab == MpTab.DIRECT) {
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
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 780.dp)
                .align(Alignment.Center)
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        color = BackroomsUiTheme.AccentMustard,
                        maxLines = 1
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

            // Error / Status banner
            if (mpState.statusError != null) {
                Text(
                    text = mpState.statusError,
                    style = MaterialTheme.typography.labelSmall,
                    color = BackroomsUiTheme.AccentRed,
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BackroomsUiTheme.AccentRed.copy(alpha = 0.14f), BackroomsUiTheme.ChipShape)
                        .border(1.dp, BackroomsUiTheme.AccentRed.copy(alpha = 0.6f), BackroomsUiTheme.ChipShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            // Main 2-column layout
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left identity panel
                Column(
                    modifier = Modifier
                        .width(214.dp)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.64f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "TU IDENTIDAD",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.AccentMustard
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackroomsUiTheme.PanelBg.copy(alpha = 0.72f), BackroomsUiTheme.ChipShape)
                            .border(
                                1.dp,
                                if (account.isLinked) BackroomsUiTheme.AccentMint.copy(alpha = 0.65f) else BackroomsUiTheme.BorderMuted,
                                BackroomsUiTheme.ChipShape
                            )
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(
                                    if (account.isLinked) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentAmber,
                                    CircleShape
                                )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = account.displayName.ifBlank { "Invitado" },
                                style = MaterialTheme.typography.labelMedium,
                                color = BackroomsUiTheme.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (account.isLinked) "Nube sincronizada" else "Invitado local",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (account.isLinked) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                                maxLines = 1
                            )
                        }
                    }

                    if (activeTab != MpTab.ONLINE) {
                        RetroTextField(
                            value = playerName,
                            onValueChange = { if (it.length <= 16) playerName = it },
                            label = "Alias en sala",
                            tag = "mp_player_name_input"
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = voiceSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = BackroomsUiTheme.TextPrimary,
                            maxLines = 2
                        )
                        Text(
                            text = "Radio: Global C1–C4 (sin pila)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = BackroomsUiTheme.TextMuted,
                            maxLines = 1
                        )
                    }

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
                            Text("IP: ${mpState.hostIp}:${mpState.tcpPort}", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary, maxLines = 1)
                            Text("CÓD: ${mpState.roomCode}", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.AccentMustard, maxLines = 1)
                        }
                    }
                }

                // Right column: tabs strip + active tab body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.56f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 3 Tabs: [ MODO ONLINE ]  [ CREAR SALA ]  [ IP / CÓDIGO ]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MpTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val accent = when (tab) {
                                MpTab.ONLINE -> BackroomsUiTheme.AccentMint
                                MpTab.HOST -> BackroomsUiTheme.AccentMustard
                                MpTab.DIRECT -> BackroomsUiTheme.AccentAmber
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(BackroomsUiTheme.ChipShape)
                                    .background(if (selected) accent.copy(alpha = 0.22f) else BackroomsUiTheme.PanelBg.copy(alpha = 0.72f))
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) accent else BackroomsUiTheme.BorderMuted,
                                        shape = BackroomsUiTheme.ChipShape
                                    )
                                    .clickable { activeTab = tab }
                                    .padding(horizontal = 6.dp)
                                    .testTag("mp_tab_${tab.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                val icon = when (tab) {
                                    MpTab.ONLINE -> Icons.Filled.Cloud
                                    MpTab.HOST -> Icons.Filled.Dns
                                    MpTab.DIRECT -> Icons.Filled.Public
                                }
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (selected) accent else BackroomsUiTheme.TextMuted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (selected) accent else BackroomsUiTheme.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = BackroomsUiTheme.BorderMuted)

                    // Tab content (zero-scroll on primary forms)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (activeTab) {
                            MpTab.ONLINE -> {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "SERVIDOR GLOBAL",
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = BackroomsUiTheme.AccentMint
                                        )
                                        Text(
                                            text = "Mundo compartido persistente · Salidas: $GLOBAL_ONLINE_EXIT_CHUNK_DISTANCE chunks",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = BackroomsUiTheme.TextPrimary
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .background(
                                                        if (account.isBusy) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.AccentMint,
                                                        CircleShape
                                                    )
                                            )
                                            Text(
                                                text = if (account.isBusy) "Estado: Conectando con servidor..." else "Estado: Disponible · Voz activa",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (account.isBusy) BackroomsUiTheme.AccentAmber else BackroomsUiTheme.AccentMint
                                            )
                                        }
                                        account.statusNote?.let { note ->
                                            Text(
                                                text = note,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = BackroomsUiTheme.AccentAmber,
                                                maxLines = 2
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = onEnterCloudOnline,
                                        enabled = !account.isBusy,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = BackroomsUiTheme.AccentMint,
                                            contentColor = BackroomsUiTheme.BgVoid
                                        ),
                                        shape = BackroomsUiTheme.SlotShape,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(50.dp)
                                            .testTag("mp_enter_online_btn")
                                    ) {
                                        if (account.isBusy) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = BackroomsUiTheme.BgVoid
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("CONECTANDO...", style = MaterialTheme.typography.titleMedium)
                                        } else {
                                            Text("ENTRAR AL MODO ONLINE", style = MaterialTheme.typography.titleMedium)
                                        }
                                    }
                                }
                            }

                            MpTab.HOST -> {
                                // Compact non-scrolling form so CREAR SALA button stays visible
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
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
                                                modifier = Modifier.width(128.dp)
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
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        containerColor = if (selected) BackroomsUiTheme.AccentMint.copy(alpha = 0.2f) else Color.Transparent,
                                                        contentColor = if (selected) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(48.dp)
                                                        .testTag("mp_mode_${mode.name.lowercase()}")
                                                ) {
                                                    Text(mode.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                                }
                                            }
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
                                                        Text(
                                                            "${count}P",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (sel) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextPrimary
                                                        )
                                                    }
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = { useCreative = !useCreative },
                                                shape = BackroomsUiTheme.ChipShape,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    containerColor = if (useCreative) BackroomsUiTheme.AccentMint.copy(alpha = 0.16f) else Color.Transparent
                                                ),
                                                modifier = Modifier.height(48.dp).testTag("mp_host_mode_toggle")
                                            ) {
                                                Text(
                                                    text = if (useCreative) "CREATIVO" else "SUPERV.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (useCreative) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextPrimary,
                                                    maxLines = 1
                                                )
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("mp_host_start_btn")
                                    ) {
                                        Text("CREAR SALA (${selectedMode.label.uppercase()})", style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }

                            MpTab.DIRECT -> {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RetroTextField(
                                            value = joinInput,
                                            onValueChange = { if (it.length <= 40) joinInput = it },
                                            label = "IP:Puerto o código de sala",
                                            tag = "mp_direct_input",
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = { onJoinByCode(joinInput, playerName) },
                                            enabled = joinInput.isNotBlank() && mpState.connectionState != MultiplayerConnectionState.CONNECTING,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = BackroomsUiTheme.AccentAmber,
                                                contentColor = BackroomsUiTheme.BgVoid
                                            ),
                                            shape = BackroomsUiTheme.SlotShape,
                                            modifier = Modifier.height(52.dp).testTag("mp_direct_connect_btn")
                                        ) {
                                            if (mpState.connectionState == MultiplayerConnectionState.CONNECTING) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = BackroomsUiTheme.BgVoid
                                                )
                                            } else {
                                                Text("CONECTAR", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }

                                    // Discovered LAN rooms right underneath
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (mpState.connectionState == MultiplayerConnectionState.SCANNING) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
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
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.height(48.dp).testTag("mp_lan_refresh_btn")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp), tint = BackroomsUiTheme.AccentMint)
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
                                                text = "Sin salas LAN detectadas en tu Wi-Fi. Ingresa IP:Puerto o código arriba.",
                                                style = MaterialTheme.typography.labelSmall,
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
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(room.roomName, style = MaterialTheme.typography.labelMedium, color = BackroomsUiTheme.TextPrimary, maxLines = 1)
                                                        Text(
                                                            text = "Nivel ${room.levelId} · ${room.hostAddress}:${room.tcpPort} · máx ${room.maxPlayers}P",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            color = BackroomsUiTheme.TextMuted,
                                                            maxLines = 1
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
