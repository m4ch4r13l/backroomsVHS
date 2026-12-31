package com.backrooms.vhs.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import com.backrooms.vhs.game.FpsCapMode
import com.backrooms.vhs.game.GraphicsPreset
import com.backrooms.vhs.game.GraphicsSettings
import com.backrooms.vhs.game.VhsQualityMode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.backrooms.vhs.network.UpdateCheckStatus
import kotlinx.coroutines.delay
import java.util.Locale

private enum class VadPreset(val label: String, val threshold: Float) {
    LOW("Baja", 0.026f),
    MEDIUM("Media", 0.014f),
    HIGH("Alta", 0.006f);

    companion object {
        fun fromThreshold(value: Float): VadPreset = when {
            value >= 0.020f -> LOW
            value <= 0.0095f -> HIGH
            else -> MEDIUM
        }
    }
}

/**
 * Compact 2-panel / 5-tab Settings modal designed for landscape phones with zero long vertical scrolling.
 * Tabs: AUDIO | VOZ | CONTROLES | GRÁFICOS | CUENTA / APP
 */
@Composable
fun SettingsOverlay(
    uiState: GameUiState,
    onSelectTab: (SettingsTab) -> Unit,
    onAudioChanged: (Boolean, Float) -> Unit,
    onSensitivityChanged: (Float) -> Unit,
    onMicSettingsChanged: (Int, Float, Float, Float, Boolean, Boolean) -> Unit,
    onGraphicsChanged: (GraphicsSettings) -> Unit,
    onMicPermissionResult: (Boolean) -> Unit,
    onStartMicTest: (Boolean) -> Unit,
    onStopMicTest: () -> Unit,
    onGetMicLevel: () -> Float,
    onLinkGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    onOpenAppUpdate: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activeTab = uiState.activeSettingsTab
    val s = uiState.settings
    var micTesting by remember { mutableStateOf(false) }
    var micLoopback by remember { mutableStateOf(false) }
    var micLevel by remember { mutableFloatStateOf(0f) }

    val micTestPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onMicPermissionResult(granted)
        if (granted) {
            micTesting = true
            onStartMicTest(micLoopback)
        }
    }

    LaunchedEffect(micTesting, micLoopback, activeTab) {
        if (activeTab != SettingsTab.VOICE && micTesting) {
            micTesting = false
            onStopMicTest()
            micLevel = 0f
            return@LaunchedEffect
        }
        if (micTesting) {
            onStartMicTest(micLoopback)
            while (true) {
                micLevel = onGetMicLevel().coerceIn(0f, 1f)
                delay(60L)
            }
        } else {
            micLevel = 0f
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopMicTest() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VhsColors.BgVoid.copy(alpha = 0.84f))
            .safeDrawingPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp)
                .background(VhsColors.PanelSolid, RoundedCornerShape(6.dp))
                .border(1.5.dp, VhsColors.BorderBright, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Compact Header with auto-save hint, LISTO primary button, and X close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "AJUSTES",
                        style = MaterialTheme.typography.headlineMedium,
                        color = VhsColors.MustardYellow,
                        maxLines = 1
                    )
                    Text(
                        text = "Cambios automáticos",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = VhsColors.MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onClose,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VhsColors.MustardYellow,
                            contentColor = VhsColors.BgVoid
                        ),
                        shape = RoundedCornerShape(4.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .widthIn(min = 104.dp)
                            .testTag("settings_close_btn")
                    ) {
                        Text("LISTO", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp).testTag("settings_close_x_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar ajustes", tint = VhsColors.PhosphorWhite)
                    }
                }
            }

            // 2-panel body: left 5-tab rail + right content pane
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left sidebar with 5 tabs (all 5 fit simultaneously at 48.dp height on landscape phones)
                Column(
                    modifier = Modifier
                        .width(156.dp)
                        .fillMaxHeight()
                        .background(VhsColors.BgVoid.copy(alpha = 0.60f), RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SettingsTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val icon: ImageVector = when (tab) {
                            SettingsTab.AUDIO -> Icons.Filled.VolumeUp
                            SettingsTab.VOICE -> Icons.Filled.Mic
                            SettingsTab.CONTROLS -> Icons.Filled.Gamepad
                            SettingsTab.GRAPHICS -> Icons.Filled.Tune
                            SettingsTab.ACCOUNT -> Icons.Filled.AccountCircle
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (selected) VhsColors.MustardYellow.copy(alpha = 0.22f)
                                    else Color.Transparent
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) VhsColors.MustardYellow else VhsColors.BorderMuted.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(4.dp)
                                )
                                .clickable { onSelectTab(tab) }
                                .padding(horizontal = 8.dp)
                                .testTag("settings_tab_${tab.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) VhsColors.MustardYellow else VhsColors.MutedText,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) VhsColors.MustardYellow else VhsColors.PhosphorWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Right content panel
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(VhsColors.BgVoid.copy(alpha = 0.52f), RoundedCornerShape(4.dp))
                        .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    when (activeTab) {
                        SettingsTab.AUDIO -> AudioSettingsPane(
                            audioEnabled = s.audioEnabled,
                            audioVolume = s.audioVolume,
                            voicePlaybackGain = s.voicePlaybackGain,
                            onAudioChanged = onAudioChanged,
                            onVoicePlaybackGainChanged = { newGain ->
                                onMicSettingsChanged(
                                    s.micSourceMode,
                                    s.micGain,
                                    newGain,
                                    s.micVadThreshold,
                                    s.micAlwaysTransmit,
                                    s.micEchoCancel
                                )
                            }
                        )

                        SettingsTab.VOICE -> VoiceSettingsPane(
                            micEchoCancel = s.micEchoCancel,
                            micGain = s.micGain,
                            micVadThreshold = s.micVadThreshold,
                            micAlwaysTransmit = s.micAlwaysTransmit,
                            micTesting = micTesting,
                            micLoopback = micLoopback,
                            micLevel = micLevel,
                            onEchoCancelChanged = { enabled ->
                                onMicSettingsChanged(
                                    s.micSourceMode,
                                    s.micGain,
                                    s.voicePlaybackGain,
                                    s.micVadThreshold,
                                    s.micAlwaysTransmit,
                                    enabled
                                )
                            },
                            onMicGainChanged = { gain ->
                                onMicSettingsChanged(
                                    s.micSourceMode,
                                    gain,
                                    s.voicePlaybackGain,
                                    s.micVadThreshold,
                                    s.micAlwaysTransmit,
                                    s.micEchoCancel
                                )
                            },
                            onVadPresetSelected = { preset ->
                                onMicSettingsChanged(
                                    s.micSourceMode,
                                    s.micGain,
                                    s.voicePlaybackGain,
                                    preset.threshold,
                                    s.micAlwaysTransmit,
                                    s.micEchoCancel
                                )
                            },
                            onAlwaysTransmitChanged = { always ->
                                onMicSettingsChanged(
                                    s.micSourceMode,
                                    s.micGain,
                                    s.voicePlaybackGain,
                                    s.micVadThreshold,
                                    always,
                                    s.micEchoCancel
                                )
                            },
                            onToggleMicTest = {
                                if (micTesting) {
                                    micTesting = false
                                    onStopMicTest()
                                } else {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        micTesting = true
                                    } else {
                                        micTestPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            onToggleLoopback = {
                                micLoopback = !micLoopback
                                if (micTesting) {
                                    onStartMicTest(micLoopback)
                                }
                            }
                        )

                        SettingsTab.CONTROLS -> ControlsSettingsPane(
                            lookSensitivity = s.lookSensitivity,
                            onSensitivityChanged = onSensitivityChanged
                        )

                        SettingsTab.GRAPHICS -> GraphicsSettingsPane(
                            graphics = s.graphics,
                            onGraphicsChanged = onGraphicsChanged
                        )

                        SettingsTab.ACCOUNT -> AccountAppSettingsPane(
                            uiState = uiState,
                            onLinkGoogle = onLinkGoogle,
                            onSignOutGoogle = onSignOutGoogle,
                            onCheckAppUpdate = onCheckAppUpdate,
                            onOpenAppUpdate = onOpenAppUpdate
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioSettingsPane(
    audioEnabled: Boolean,
    audioVolume: Float,
    voicePlaybackGain: Float,
    onAudioChanged: (Boolean, Float) -> Unit,
    onVoicePlaybackGainChanged: (Float) -> Unit
) {
    val sliderColors = SliderDefaults.colors(
        thumbColor = VhsColors.MustardYellow,
        activeTrackColor = VhsColors.MustardYellow,
        inactiveTrackColor = VhsColors.BorderMuted
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    imageVector = if (audioEnabled) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                    contentDescription = null,
                    tint = if (audioEnabled) VhsColors.MustardYellow else VhsColors.MutedText
                )
                Column {
                    Text("Audio Procedural", style = MaterialTheme.typography.bodyMedium, color = VhsColors.PhosphorWhite)
                    Text(
                        text = "Zumbido fluorescente, pasos y estática VHS",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = VhsColors.MutedText
                    )
                }
            }
            Switch(
                checked = audioEnabled,
                onCheckedChange = { onAudioChanged(it, audioVolume) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = VhsColors.BgVoid,
                    checkedTrackColor = VhsColors.MustardYellow
                ),
                modifier = Modifier.testTag("settings_audio_switch")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Volumen general", style = MaterialTheme.typography.bodyMedium, color = VhsColors.PhosphorWhite)
                Text("${(audioVolume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = VhsColors.MustardYellow)
            }
            Slider(
                value = audioVolume,
                onValueChange = { onAudioChanged(audioEnabled, it) },
                valueRange = 0f..1f,
                colors = sliderColors,
                modifier = Modifier.testTag("settings_volume_slider")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val voicePct = ((voicePlaybackGain / 6.0f) * 100f).toInt().coerceIn(15, 100)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Volumen voz (otros)", style = MaterialTheme.typography.bodyMedium, color = VhsColors.PhosphorWhite)
                Text("$voicePct%", style = MaterialTheme.typography.labelMedium, color = VhsColors.GlitchMint)
            }
            Slider(
                value = voicePlaybackGain,
                onValueChange = onVoicePlaybackGainChanged,
                valueRange = 1.0f..6.0f,
                colors = SliderDefaults.colors(
                    thumbColor = VhsColors.GlitchMint,
                    activeTrackColor = VhsColors.GlitchMint,
                    inactiveTrackColor = VhsColors.BorderMuted
                ),
                modifier = Modifier.testTag("settings_voice_volume_slider")
            )
        }
    }
}

@Composable
private fun VoiceSettingsPane(
    micEchoCancel: Boolean,
    micGain: Float,
    micVadThreshold: Float,
    micAlwaysTransmit: Boolean,
    micTesting: Boolean,
    micLoopback: Boolean,
    micLevel: Float,
    onEchoCancelChanged: (Boolean) -> Unit,
    onMicGainChanged: (Float) -> Unit,
    onVadPresetSelected: (VadPreset) -> Unit,
    onAlwaysTransmitChanged: (Boolean) -> Unit,
    onToggleMicTest: () -> Unit,
    onToggleLoopback: () -> Unit
) {
    val activeVad = VadPreset.fromThreshold(micVadThreshold)

    Row(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Left column: Echo cancel + Gain slider + Live mic meter
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = "Cancelar eco y ruido",
                        style = MaterialTheme.typography.labelMedium,
                        color = VhsColors.PhosphorWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (micEchoCancel) "AEC + filtro activo" else "Filtro desactivado",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = if (micEchoCancel) VhsColors.GlitchMint else VhsColors.MutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = micEchoCancel,
                    onCheckedChange = onEchoCancelChanged,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = VhsColors.BgVoid,
                        checkedTrackColor = VhsColors.GlitchMint
                    ),
                    modifier = Modifier.testTag("settings_mic_aec_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "Ganancia de micrófono",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                    Text(
                        text = String.format(Locale.US, "%.1fx", micGain),
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.MustardYellow
                    )
                }
                Slider(
                    value = micGain,
                    onValueChange = onMicGainChanged,
                    valueRange = 1.0f..8.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = VhsColors.MustardYellow,
                        activeTrackColor = VhsColors.MustardYellow,
                        inactiveTrackColor = VhsColors.BorderMuted
                    ),
                    modifier = Modifier.height(32.dp).testTag("settings_mic_gain_slider")
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VhsColors.PanelBg.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Nivel de micrófono", style = MaterialTheme.typography.labelSmall, color = VhsColors.MutedText)
                    Text("${(micLevel * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = VhsColors.GlitchMint)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(VhsColors.BgVoid)
                        .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(3.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(micLevel.coerceIn(0f, 1f))
                            .background(if (micLevel > 0.78f) VhsColors.AmberWarn else VhsColors.GlitchMint)
                    )
                }
            }
        }

        // Right column: VAD sensitivity + Input mode + Mic test / Loopback buttons
        Column(
            modifier = Modifier.weight(1.05f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Sensibilidad (VAD)",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VadPreset.entries.forEach { preset ->
                        val sel = activeVad == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (sel) VhsColors.GlitchMint.copy(alpha = 0.22f) else VhsColors.PanelBg)
                                .border(
                                    if (sel) 1.5.dp else 1.dp,
                                    if (sel) VhsColors.GlitchMint else VhsColors.BorderMuted,
                                    RoundedCornerShape(4.dp)
                                )
                                .clickable { onVadPresetSelected(preset) }
                                .testTag("settings_vad_${preset.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sel) VhsColors.GlitchMint else VhsColors.PhosphorWhite,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Modo de entrada",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val vadSelected = !micAlwaysTransmit
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (vadSelected) VhsColors.MustardYellow.copy(alpha = 0.22f) else VhsColors.PanelBg)
                            .border(
                                if (vadSelected) 1.5.dp else 1.dp,
                                if (vadSelected) VhsColors.MustardYellow else VhsColors.BorderMuted,
                                RoundedCornerShape(4.dp)
                            )
                            .clickable { onAlwaysTransmitChanged(false) }
                            .padding(horizontal = 4.dp)
                            .testTag("settings_voice_mode_vad"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Detección (VAD)",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (vadSelected) VhsColors.MustardYellow else VhsColors.PhosphorWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (!vadSelected) VhsColors.MustardYellow.copy(alpha = 0.22f) else VhsColors.PanelBg)
                            .border(
                                if (!vadSelected) 1.5.dp else 1.dp,
                                if (!vadSelected) VhsColors.MustardYellow else VhsColors.BorderMuted,
                                RoundedCornerShape(4.dp)
                            )
                            .clickable { onAlwaysTransmitChanged(true) }
                            .padding(horizontal = 4.dp)
                            .testTag("settings_voice_mode_always"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Enviar siempre",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (!vadSelected) VhsColors.MustardYellow else VhsColors.PhosphorWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onToggleMicTest,
                    shape = RoundedCornerShape(4.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (micTesting) VhsColors.GlitchMint.copy(alpha = 0.22f) else Color.Transparent,
                        contentColor = if (micTesting) VhsColors.GlitchMint else VhsColors.PhosphorWhite
                    ),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("settings_mic_test_btn")
                ) {
                    Text(if (micTesting) "DETENER" else "PROBAR MIC", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onToggleLoopback,
                    shape = RoundedCornerShape(4.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (micLoopback) VhsColors.MustardYellow.copy(alpha = 0.22f) else Color.Transparent,
                        contentColor = if (micLoopback) VhsColors.MustardYellow else VhsColors.MutedText
                    ),
                    modifier = Modifier.weight(0.85f).height(48.dp).testTag("settings_mic_loopback_btn")
                ) {
                    Text("OÍRME", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ControlsSettingsPane(
    lookSensitivity: Float,
    onSensitivityChanged: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Camera sensitivity
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Sensibilidad de cámara", style = MaterialTheme.typography.labelMedium, color = VhsColors.PhosphorWhite)
                Text(
                    text = String.format(Locale.US, "%.2fx", lookSensitivity),
                    style = MaterialTheme.typography.labelMedium,
                    color = VhsColors.MustardYellow
                )
            }
            Slider(
                value = lookSensitivity,
                onValueChange = onSensitivityChanged,
                valueRange = 0.4f..2.2f,
                colors = SliderDefaults.colors(
                    thumbColor = VhsColors.MustardYellow,
                    activeTrackColor = VhsColors.MustardYellow,
                    inactiveTrackColor = VhsColors.BorderMuted
                ),
                modifier = Modifier.height(28.dp).testTag("settings_sensitivity_slider")
            )
        }

        HorizontalDivider(color = VhsColors.BorderMuted)

        Text(
            text = "CONTROLES EXTERNOS (AUTO-DETECTADOS)",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = VhsColors.MustardYellow,
            maxLines = 1
        )

        // 3 clear non-overlapping columns: TECLADO | MOUSE | GAMEPAD
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ControlsBindingColumn(
                title = "TECLADO",
                accent = VhsColors.MustardYellow,
                bindings = listOf(
                    "WASD" to "Mover",
                    "Shift/Esp" to "Correr / Saltar",
                    "C / Ctrl" to "Sigilo",
                    "E / Q" to "Usar / Desm.",
                    "F / 1–5" to "Linterna / Eq.",
                    "R / ZXG" to "Rotar / Constr.",
                    "I / K / M" to "Moch / Fab / Map",
                    "V / T / Esc" to "Mic / PTT / Pau"
                ),
                modifier = Modifier.weight(1.12f)
            )

            ControlsBindingColumn(
                title = "MOUSE",
                accent = VhsColors.GlitchMint,
                bindings = listOf(
                    "Mover" to "Cámara",
                    "Clic/Esc" to "Capt. / Liberar",
                    "Rueda" to "Equipo / Rotar",
                    "Izq" to "Usar / Desm.",
                    "Der" to "Lint. / Cancel.",
                    "Medio" to "Snap"
                ),
                modifier = Modifier.weight(0.94f)
            )

            ControlsBindingColumn(
                title = "GAMEPAD",
                accent = VhsColors.AmberWarn,
                bindings = listOf(
                    "L / R" to "Mover / Cámara",
                    "A / B" to "Saltar / Sigilo",
                    "X / Y" to "Usar / Linterna",
                    "L1 / R1" to "Equipo / Rotar",
                    "L2 / R2" to "Desm. / PTT",
                    "L3 / R3" to "Correr / Mic",
                    "D-Pad" to "Inv / Mapa / Eq",
                    "Sel / St" to "Mapa / Pausa"
                ),
                modifier = Modifier.weight(1.02f)
            )
        }
    }
}

@Composable
private fun ControlsBindingColumn(
    title: String,
    accent: Color,
    bindings: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(VhsColors.PanelBg.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = accent,
            maxLines = 1
        )
        bindings.forEach { (key, action) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = key,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1,
                    modifier = Modifier
                        .background(VhsColors.BgVoid.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                        .border(0.75.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
                Text(
                    text = action,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = VhsColors.MutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AccountAppSettingsPane(
    uiState: GameUiState,
    onLinkGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onCheckAppUpdate: () -> Unit,
    onOpenAppUpdate: () -> Unit
) {
    val acct = uiState.account
    val upd = uiState.updateState

    val accountLine = if (acct.isLinked) {
        "VINCULADO: ${acct.displayName} · Nube sincronizada"
    } else {
        "INVITADO · Sesión local"
    }

    val updStatusText = when (upd.status) {
        UpdateCheckStatus.IDLE -> "Listo para comprobar"
        UpdateCheckStatus.CHECKING -> "Buscando nueva versión..."
        UpdateCheckStatus.UP_TO_DATE -> "Al día (v${upd.latestVersion ?: upd.currentVersion})"
        UpdateCheckStatus.AVAILABLE -> "¡Nueva versión v${upd.latestVersion} disponible!"
        UpdateCheckStatus.UNAVAILABLE,
        UpdateCheckStatus.UNCONFIGURED -> "Actualizaciones no disponibles en compilación privada"
        UpdateCheckStatus.ERROR -> upd.errorMessage ?: "No se pudo comprobar en este momento"
    }

    val updStatusColor = when (upd.status) {
        UpdateCheckStatus.AVAILABLE -> VhsColors.AmberWarn
        UpdateCheckStatus.UP_TO_DATE -> VhsColors.MustardYellow
        UpdateCheckStatus.CHECKING -> VhsColors.PhosphorWhite
        UpdateCheckStatus.UNAVAILABLE,
        UpdateCheckStatus.UNCONFIGURED -> VhsColors.MutedText
        UpdateCheckStatus.ERROR -> VhsColors.AmberWarn
        UpdateCheckStatus.IDLE -> VhsColors.MutedText
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Account card (never mentions Cloudflare D1)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                .border(
                    1.dp,
                    if (acct.isLinked) VhsColors.GlitchMint.copy(alpha = 0.7f) else VhsColors.BorderMuted,
                    RoundedCornerShape(4.dp)
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(if (acct.isLinked) VhsColors.GlitchMint else VhsColors.AmberWarn, CircleShape)
                )
                Text(
                    text = accountLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (acct.isLinked) VhsColors.GlitchMint else VhsColors.PhosphorWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            acct.statusNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.AmberWarn,
                    maxLines = 2
                )
            }

            if (!acct.isLinked) {
                OutlinedButton(
                    onClick = onLinkGoogle,
                    enabled = !acct.isBusy,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_link_google_btn")
                ) {
                    Text(
                        text = if (acct.isBusy) "CONECTANDO..." else "VINCULAR CON GOOGLE",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite
                    )
                }
            } else {
                OutlinedButton(
                    onClick = onSignOutGoogle,
                    enabled = !acct.isBusy,
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, VhsColors.RecRed.copy(alpha = 0.8f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_sign_out_google_btn")
                ) {
                    Text(
                        text = "CERRAR SESIÓN",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.RecRed
                    )
                }
            }
        }

        // App Updates block (private repo path completely hidden from UI)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                .border(
                    1.dp,
                    if (upd.status == UpdateCheckStatus.AVAILABLE) VhsColors.AmberWarn else VhsColors.BorderMuted,
                    RoundedCornerShape(4.dp)
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ACTUALIZACIONES",
                    style = MaterialTheme.typography.labelMedium,
                    color = VhsColors.MustardYellow
                )
                Text(
                    text = "v${upd.currentVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MutedText
                )
            }

            Text(
                text = updStatusText,
                style = MaterialTheme.typography.labelSmall,
                color = updStatusColor,
                maxLines = 2
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCheckAppUpdate,
                    enabled = upd.status != UpdateCheckStatus.CHECKING,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("update_check_btn")
                ) {
                    Icon(
                        Icons.Filled.Replay,
                        contentDescription = null,
                        tint = VhsColors.MustardYellow,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (upd.status == UpdateCheckStatus.CHECKING) "BUSCANDO..." else "BUSCAR ACTUALIZACIÓN",
                        style = MaterialTheme.typography.labelSmall,
                        color = VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                }

                if (upd.status == UpdateCheckStatus.AVAILABLE) {
                    Button(
                        onClick = onOpenAppUpdate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VhsColors.AmberWarn,
                            contentColor = VhsColors.BgVoid
                        ),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("update_download_btn")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("DESCARGAR APK", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphicsSettingsPane(
    graphics: GraphicsSettings,
    onGraphicsChanged: (GraphicsSettings) -> Unit
) {
    val activePreset = graphics.preset
    val scaleOptions = listOf(0.70f to "0.70×", 0.85f to "0.85×", 1.00f to "1.00×")
    val lightOptions = listOf(4 to "4", 6 to "6", 8 to "8")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Row 1: Quick Quality Preset (BAJA / MEDIA / ALTA + PERSONALIZADO badge)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PERFIL GRÁFICO",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.MustardYellow
                )
                if (activePreset == GraphicsPreset.CUSTOM) {
                    Text(
                        text = "PERSONALIZADO",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = VhsColors.AmberWarn,
                        modifier = Modifier
                            .background(VhsColors.AmberWarn.copy(alpha = 0.16f), RoundedCornerShape(3.dp))
                            .border(1.dp, VhsColors.AmberWarn.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    GraphicsPreset.LOW to "BAJA · BATERÍA",
                    GraphicsPreset.MEDIUM to "MEDIA · EQUIL.",
                    GraphicsPreset.HIGH to "ALTA"
                ).forEach { (preset, label) ->
                    GraphicsSegmentButton(
                        label = label,
                        selected = activePreset == preset,
                        accent = if (preset == GraphicsPreset.LOW) VhsColors.GlitchMint else VhsColors.MustardYellow,
                        testTag = "gfx_preset_${preset.name.lowercase()}",
                        onClick = {
                            onGraphicsChanged(
                                GraphicsSettings.forPreset(
                                    preset = preset,
                                    menuPowerSave = graphics.menuPowerSave
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Row 2: FPS Cap + Internal Render Scale side-by-side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LÍMITE DE FPS",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = VhsColors.PhosphorWhite,
                        maxLines = 1
                    )
                    if (graphics.fpsCap == FpsCapMode.MAX) {
                        Text(
                            text = "⚠ +Calor",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = VhsColors.AmberWarn,
                            maxLines = 1
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FpsCapMode.entries.forEach { mode ->
                        GraphicsSegmentButton(
                            label = mode.label,
                            selected = graphics.fpsCap == mode,
                            accent = if (mode == FpsCapMode.MAX) VhsColors.AmberWarn else VhsColors.MustardYellow,
                            testTag = "gfx_fps_${mode.name.lowercase()}",
                            onClick = { onGraphicsChanged(graphics.copy(fpsCap = mode)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "RESOLUCIÓN INTERNA",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    scaleOptions.forEach { (scaleVal, label) ->
                        val isSel = kotlin.math.abs(graphics.renderScale - scaleVal) < 0.02f
                        GraphicsSegmentButton(
                            label = label,
                            selected = isSel,
                            accent = VhsColors.MustardYellow,
                            testTag = "gfx_scale_${(scaleVal * 100).toInt()}",
                            onClick = { onGraphicsChanged(graphics.copy(renderScale = scaleVal)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Row 3: Dynamic Lights + VHS Post-Process side-by-side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "LUCES DINÁMICAS MÁX.",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    lightOptions.forEach { (count, label) ->
                        GraphicsSegmentButton(
                            label = label,
                            selected = graphics.maxLights == count,
                            accent = VhsColors.MustardYellow,
                            testTag = "gfx_lights_$count",
                            onClick = { onGraphicsChanged(graphics.copy(maxLights = count)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "EFECTOS VHS",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VhsQualityMode.entries.forEach { vhsMode ->
                        GraphicsSegmentButton(
                            label = vhsMode.label.uppercase(),
                            selected = graphics.vhsQuality == vhsMode,
                            accent = if (vhsMode == VhsQualityMode.LITE) VhsColors.GlitchMint else VhsColors.MustardYellow,
                            testTag = "gfx_vhs_${vhsMode.name.lowercase()}",
                            onClick = { onGraphicsChanged(graphics.copy(vhsQuality = vhsMode)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Row 4: Main Menu Power Save Toggle (compact so all 4 rows fit without scroll)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(VhsColors.PanelBg.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                .border(1.dp, VhsColors.BorderMuted, RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    text = "Ahorro en menú principal",
                    style = MaterialTheme.typography.labelSmall,
                    color = VhsColors.PhosphorWhite,
                    maxLines = 1
                )
                Text(
                    text = "Fondo 3D del menú a 30 FPS y 0.70×",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = VhsColors.MutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = graphics.menuPowerSave,
                onCheckedChange = { enabled ->
                    onGraphicsChanged(graphics.copy(menuPowerSave = enabled))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = VhsColors.BgVoid,
                    checkedTrackColor = VhsColors.GlitchMint,
                    uncheckedThumbColor = VhsColors.MutedText,
                    uncheckedTrackColor = VhsColors.PanelSolid
                ),
                modifier = Modifier.testTag("gfx_menu_power_save_switch")
            )
        }
    }
}

@Composable
private fun GraphicsSegmentButton(
    label: String,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(
                if (selected) accent.copy(alpha = 0.22f)
                else VhsColors.PanelBg.copy(alpha = 0.65f)
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else VhsColors.BorderMuted,
                shape = RoundedCornerShape(4.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (selected) accent else VhsColors.PhosphorWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

