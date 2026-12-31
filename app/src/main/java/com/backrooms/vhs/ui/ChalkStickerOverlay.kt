package com.backrooms.vhs.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.ChalkColorKind
import com.backrooms.vhs.game.ChalkHudSnapshot
import com.backrooms.vhs.game.ChalkStickerKind

/**
 * Compact Build-Mode-style dark/amber VHS bottom toolbar for `chalk_tape` (Tiza / Cinta).
 * Lets the player pick from 6 tactical stickers or write a short custom phrase (up to 22 chars),
 * switch chalk/tape color (white, yellow, red), rotate on the surface plane, and place multiple
 * marks consecutively without leaving sticker mode.
 */
@Composable
fun ChalkStickerOverlay(
    chalk: ChalkHudSnapshot,
    isCreativeMode: Boolean,
    onSelectSticker: (ChalkStickerKind) -> Unit,
    onSelectColor: (ChalkColorKind) -> Unit,
    onSetCustomText: (String) -> Unit,
    onRotate: () -> Unit,
    onConfirmPlace: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showTextDialog by remember { mutableStateOf(false) }
    var draftText by remember(chalk.customText) { mutableStateOf(chalk.customText) }

    val canPlace = chalk.previewValid && (isCreativeMode || chalk.chalkCount > 0)
    val countBadge = if (isCreativeMode) "INF" else "×${chalk.chalkCount}"

    Surface(
        modifier = modifier
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .testTag("chalk_sticker_bar"),
        color = Color(0xEC12110C),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, Color(0xFFD9B24C).copy(alpha = 0.72f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header row: status + surface + remaining count + 3 color dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "TIZA/CINTA $countBadge",
                        color = Color(0xFFF2C94C),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "· ${chalk.surfaceLabel}",
                        color = if (chalk.previewValid) Color(0xFF66E2B3) else BackroomsUiTheme.TextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 3 quick color dots (Blanca / Amarilla / Roja)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChalkColorKind.entries.forEach { col ->
                        val selected = chalk.selectedColor == col
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(col.argb))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color.White else Color(0xFF3F3A2B),
                                    shape = CircleShape
                                )
                                .clickable { onSelectColor(col) }
                                .testTag("chalk_color_${col.id}")
                                .semantics { contentDescription = "Color ${col.label}" }
                        )
                    }
                }
            }

            // Sticker chips row (6 icons + TEXTO)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChalkStickerKind.entries.forEach { kind ->
                    val isSelected = chalk.selectedSticker == kind
                    val chipText = if (kind == ChalkStickerKind.TEXT && chalk.customText.isNotBlank()) {
                        "\"${chalk.customText.take(8)}\""
                    } else {
                        "${kind.shortBadge} ${kind.label}"
                    }
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable {
                                if (kind == ChalkStickerKind.TEXT) {
                                    draftText = chalk.customText
                                    showTextDialog = true
                                } else {
                                    onSelectSticker(kind)
                                }
                            }
                            .testTag("chalk_sticker_${kind.id}"),
                        color = if (isSelected) Color(0xFF3A3118) else Color(0xFF1A1811),
                        shape = RoundedCornerShape(7.dp),
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Color(0xFFF2C94C) else Color(0xFF443D28)
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chipText,
                                color = if (isSelected) Color(0xFFFCE28B) else BackroomsUiTheme.TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Action row: ROTAR · COLOCAR · CANCELAR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onRotate,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("chalk_rotate_button"),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFF6B5F3C)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE7DCB7))
                ) {
                    Text(
                        text = "↻ ROTAR ${chalk.rotDeg.toInt()}°",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }

                Button(
                    onClick = onConfirmPlace,
                    enabled = canPlace,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("chalk_place_button"),
                    shape = RoundedCornerShape(7.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFD9A93B),
                        contentColor = Color(0xFF14120B),
                        disabledContainerColor = Color(0xFF2B271D),
                        disabledContentColor = Color(0xFF7B735E)
                    )
                ) {
                    Text(
                        text = "✓ COLOCAR",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }

                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("chalk_cancel_button"),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFFB64A4A)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFA6A6))
                ) {
                    Text(
                        text = "✕ SALIR",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }

    if (showTextDialog) {
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            containerColor = Color(0xFF15130E),
            titleContentColor = Color(0xFFF2C94C),
            textContentColor = BackroomsUiTheme.TextPrimary,
            title = {
                Text(
                    text = "ESCRIBIR CON TIZA / CINTA",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Escribe una frase corta (máx. 22 caracteres) para marcar suelos o paredes.",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = BackroomsUiTheme.TextMuted
                    )
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it.replace('\n', ' ').take(22) },
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = "Ej: SALIDA -> / NO ENTRAR",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        },
                        supportingText = {
                            Text(
                                text = "${draftText.length}/22",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFF2C94C),
                            unfocusedBorderColor = Color(0xFF5A5138),
                            focusedTextColor = Color(0xFFF6F1DF),
                            unfocusedTextColor = Color(0xFFF6F1DF),
                            cursorColor = Color(0xFFF2C94C)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chalk_phrase_input")
                    )
                    // Quick preset phrases for rapid gamepad/touch entry
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("SALIDA ->", "NO ENTRAR", "YA REVISADO", "PELIGRO").forEach { preset ->
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { draftText = preset }
                                    .testTag("chalk_preset_$preset"),
                                color = Color(0xFF211E15),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, Color(0xFF524931))
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preset,
                                        color = Color(0xFFE7DCB7),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = draftText.trim().take(22)
                        if (cleaned.isNotEmpty()) {
                            onSetCustomText(cleaned)
                        }
                        showTextDialog = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("chalk_phrase_confirm"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFD9A93B),
                        contentColor = Color(0xFF14120B)
                    )
                ) {
                    Text(
                        text = "USAR FRASE",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showTextDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("chalk_phrase_cancel"),
                    border = BorderStroke(1.dp, Color(0xFF6B5F3C))
                ) {
                    Text(
                        text = "CANCELAR",
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFE7DCB7),
                        fontSize = 11.sp
                    )
                }
            }
        )
    }
}
