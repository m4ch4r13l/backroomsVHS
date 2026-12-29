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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.audio.RadioBand
import com.backrooms.vhs.audio.RadioFrequency
import com.backrooms.vhs.audio.RadioPreferences
import com.backrooms.vhs.network.NetPeerSummary
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Compact analog/private walkie-talkie tuner overlay with 280 ms debounce for open-band
 * tuning, 6-digit private code input, 3 quick-save favorites, and per-peer mute toggles.
 */
@Composable
fun RadioTunerPanel(
    radioEnabled: Boolean,
    currentFrequency: RadioFrequency,
    favorites: List<RadioFrequency?>,
    peers: List<NetPeerSummary>,
    mutedPeerIds: Set<String>,
    onTogglePower: () -> Unit,
    onTune: (RadioFrequency) -> Unit,
    onSaveFavorite: (Int) -> Unit,
    onApplyFavorite: (Int) -> Unit,
    onToggleMutePeer: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedBand by remember(currentFrequency.band) { mutableStateOf(currentFrequency.band) }
    var openMhzDraft by remember(currentFrequency.openMhz) {
        mutableFloatStateOf(RadioFrequency.normalizeOpenMhz(currentFrequency.openMhz))
    }
    var pendingOpenTune by remember { mutableStateOf(false) }
    var codeDraft by remember(currentFrequency.privateCode) {
        mutableStateOf(RadioFrequency.normalizePrivateCode(currentFrequency.privateCode))
    }

    // Debounce open-band slider and stepper edits (~280 ms) to avoid triggering server rate limits.
    LaunchedEffect(openMhzDraft, selectedBand, pendingOpenTune) {
        if (pendingOpenTune && selectedBand == RadioBand.OPEN) {
            delay(280L)
            val normalized = RadioFrequency.normalizeOpenMhz(openMhzDraft)
            val differs = currentFrequency.band != RadioBand.OPEN ||
                abs(currentFrequency.openMhz - normalized) > 0.05f
            if (differs) {
                onTune(RadioFrequency(RadioBand.OPEN, normalized, codeDraft))
            }
            pendingOpenTune = false
        }
    }

    val scrollState = rememberScrollState()
    val accent = if (radioEnabled) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted

    Column(
        modifier = modifier
            .widthIn(min = 324.dp, max = 364.dp)
            .heightIn(max = 274.dp)
            .background(BackroomsUiTheme.PanelSolid.copy(alpha = 0.96f), RoundedCornerShape(8.dp))
            .border(1.2.dp, accent.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .verticalScroll(scrollState)
            .testTag("radio_tuner_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Header: Status + Power + Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            if (radioEnabled) BackroomsUiTheme.AccentMint else BackroomsUiTheme.AccentRed,
                            CircleShape
                        )
                )
                Icon(
                    imageVector = Icons.Filled.SettingsInputAntenna,
                    contentDescription = "Sintonizador de radio",
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (radioEnabled) "RADIO · ${currentFrequency.shortLabel()}" else "RADIO · OFF",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    maxLines = 1
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onTogglePower,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("radio_panel_power_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PowerSettingsNew,
                        contentDescription = if (radioEnabled) "Apagar radio" else "Encender radio",
                        tint = if (radioEnabled) BackroomsUiTheme.AccentMint else BackroomsUiTheme.TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("radio_tuner_close_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cerrar sintonizador",
                        tint = BackroomsUiTheme.TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Band selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            BandChip(
                label = "ABIERTA",
                selected = selectedBand == RadioBand.OPEN,
                onClick = {
                    selectedBand = RadioBand.OPEN
                    if (currentFrequency.band != RadioBand.OPEN) {
                        val normalized = RadioFrequency.normalizeOpenMhz(openMhzDraft)
                        onTune(RadioFrequency(RadioBand.OPEN, normalized, codeDraft))
                    }
                },
                testTag = "radio_band_open_btn",
                modifier = Modifier.weight(1f)
            )
            BandChip(
                label = "PRIVADA",
                selected = selectedBand == RadioBand.PRIVATE,
                onClick = {
                    selectedBand = RadioBand.PRIVATE
                },
                testTag = "radio_band_private_btn",
                modifier = Modifier.weight(1f)
            )
        }

        // Band Controls
        if (selectedBand == RadioBand.OPEN) {
            val normalizedMhz = RadioFrequency.normalizeOpenMhz(openMhzDraft)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .border(1.dp, BackroomsUiTheme.BorderMuted.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            openMhzDraft = RadioFrequency.normalizeOpenMhz(
                                openMhzDraft - RadioFrequency.OPEN_STEP_MHZ
                            )
                            pendingOpenTune = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radio_freq_minus_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = "Bajar 0.5 MHz",
                            tint = BackroomsUiTheme.AccentMustard,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = "%.1f MHz".format(normalizedMhz),
                        style = MaterialTheme.typography.titleMedium,
                        color = BackroomsUiTheme.AccentMustard
                    )
                    IconButton(
                        onClick = {
                            openMhzDraft = RadioFrequency.normalizeOpenMhz(
                                openMhzDraft + RadioFrequency.OPEN_STEP_MHZ
                            )
                            pendingOpenTune = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radio_freq_plus_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Subir 0.5 MHz",
                            tint = BackroomsUiTheme.AccentMustard,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Slider(
                    value = openMhzDraft,
                    onValueChange = { raw ->
                        openMhzDraft = RadioFrequency.normalizeOpenMhz(raw)
                        pendingOpenTune = true
                    },
                    onValueChangeFinished = {
                        pendingOpenTune = true
                    },
                    valueRange = RadioFrequency.OPEN_MIN_MHZ..RadioFrequency.OPEN_MAX_MHZ,
                    steps = 39,
                    colors = SliderDefaults.colors(
                        thumbColor = BackroomsUiTheme.AccentMustard,
                        activeTrackColor = BackroomsUiTheme.AccentMustard,
                        inactiveTrackColor = BackroomsUiTheme.BorderMuted
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("radio_freq_slider")
                )
            }
        } else {
            val codeValid = RadioFrequency.isValidPrivateCode(codeDraft)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .border(1.dp, BackroomsUiTheme.BorderMuted.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = codeDraft,
                    onValueChange = { raw ->
                        codeDraft = RadioFrequency.normalizePrivateCode(raw)
                    },
                    label = {
                        Text(
                            text = "Código (6 dígitos)",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BackroomsUiTheme.AccentMint,
                        unfocusedBorderColor = BackroomsUiTheme.BorderMuted,
                        focusedTextColor = BackroomsUiTheme.TextPrimary,
                        unfocusedTextColor = BackroomsUiTheme.TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("radio_private_code_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = {
                            if (codeValid) {
                                onTune(
                                    RadioFrequency(
                                        band = RadioBand.PRIVATE,
                                        openMhz = RadioFrequency.normalizeOpenMhz(openMhzDraft),
                                        privateCode = codeDraft
                                    )
                                )
                            }
                        },
                        enabled = codeValid,
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BackroomsUiTheme.AccentMint,
                            contentColor = BackroomsUiTheme.BgVoid
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("radio_private_apply_btn")
                    ) {
                        Text("APLICAR", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = {
                            val generated = RadioPreferences.generateRandomPrivateCode()
                            codeDraft = generated
                            onTune(
                                RadioFrequency(
                                    band = RadioBand.PRIVATE,
                                    openMhz = RadioFrequency.normalizeOpenMhz(openMhzDraft),
                                    privateCode = generated
                                )
                            )
                        },
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = BackroomsUiTheme.AccentMustard
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("radio_private_random_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Casino,
                            contentDescription = "Generar código privado aleatorio",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("ALEATORIO", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }

        // 3 Favorite presets (tap label to tune, tap bookmark icon to save current)
        Text(
            text = "FAVORITOS",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = BackroomsUiTheme.TextMuted
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (slot in 0 until RadioPreferences.FAVORITE_SLOTS) {
                val fav = favorites.getOrNull(slot)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(BackroomsUiTheme.PanelBg, RoundedCornerShape(4.dp))
                        .border(1.dp, BackroomsUiTheme.BorderMuted.copy(alpha = 0.7f), RoundedCornerShape(4.dp)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clickable(enabled = fav != null) { onApplyFavorite(slot) }
                            .padding(horizontal = 3.dp)
                            .testTag("radio_fav_apply_$slot"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "F${slot + 1}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                color = BackroomsUiTheme.TextMuted
                            )
                            Text(
                                text = fav?.compactBadge() ?: "—",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                color = if (fav != null) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                    IconButton(
                        onClick = { onSaveFavorite(slot) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("radio_fav_save_$slot")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BookmarkAdd,
                            contentDescription = "Guardar en favorito ${slot + 1}",
                            tint = BackroomsUiTheme.AccentMint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Quick per-player mute list
        Text(
            text = "JUGADORES (SILENCIAR)",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = BackroomsUiTheme.TextMuted
        )
        if (peers.isEmpty()) {
            Text(
                text = "Sin otros exploradores en la sesión",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = BackroomsUiTheme.TextMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                peers.forEach { peer ->
                    val muted = peer.id in mutedPeerIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                            .border(
                                1.dp,
                                if (muted) BackroomsUiTheme.AccentRed.copy(alpha = 0.6f)
                                else BackroomsUiTheme.BorderMuted.copy(alpha = 0.45f),
                                RoundedCornerShape(4.dp)
                            )
                            .padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = peer.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (muted) BackroomsUiTheme.TextMuted else BackroomsUiTheme.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onToggleMutePeer(peer.id) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("radio_mute_peer_${peer.id}")
                        ) {
                            Icon(
                                imageVector = if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = if (muted) "Reactivar audio de ${peer.name}" else "Silenciar a ${peer.name}",
                                tint = if (muted) BackroomsUiTheme.AccentRed else BackroomsUiTheme.AccentMint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BandChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(4.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) BackroomsUiTheme.AccentMustard.copy(alpha = 0.22f) else Color.Transparent,
            contentColor = if (selected) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted
        ),
        modifier = modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
