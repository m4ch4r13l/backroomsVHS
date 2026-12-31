package com.backrooms.vhs.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backrooms.vhs.game.NotePlacementHudSnapshot
import com.backrooms.vhs.game.NoteSanitizer
import com.backrooms.vhs.game.WorldNote

/**
 * Compact dark/amber retro VHS sheet composer for writing a player note (max 160 chars)
 * before entering 3D ghost placement mode.
 */
@Composable
fun NoteComposerOverlay(
    initialText: String,
    onConfirmText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(initialText) { mutableStateOf(initialText.take(NoteSanitizer.MAX_NOTE_CHARS)) }
    val sanitized = remember(draft) { NoteSanitizer.sanitize(draft) }
    val remaining = NoteSanitizer.MAX_NOTE_CHARS - draft.length

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8090907))
            .safeDrawingPadding()
            .clickable(onClick = onDismiss)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .clickable(enabled = false, onClick = {})
                .testTag("note_composer_dialog"),
            color = Color(0xF515130E),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.5.dp, Color(0xFFD9B24C))
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "REDACTAR NOTA · VHS",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color(0xFFF2C94C)
                    )
                    Text(
                        text = "${draft.length}/${NoteSanitizer.MAX_NOTE_CHARS}",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = if (remaining <= 15) Color(0xFFE5484D) else BackroomsUiTheme.TextMuted
                    )
                }

                Text(
                    text = "Escribe una pista o advertencia breve. Después apunta a un piso, pared o escritorio para fijarla.",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = BackroomsUiTheme.TextMuted
                )

                OutlinedTextField(
                    value = draft,
                    onValueChange = { raw ->
                        val cleaned = raw.replace("\r\n", "\n").replace('\r', '\n')
                            .take(NoteSanitizer.MAX_NOTE_CHARS)
                        draft = cleaned
                    },
                    minLines = 3,
                    maxLines = 5,
                    placeholder = {
                        Text(
                            text = "Ej: Refugio subiendo escalera. No sigas la tiza blanca...",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = Color(0xFF7D745F)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFFF2C94C),
                        unfocusedBorderColor = Color(0xFF5A5138),
                        focusedContainerColor = Color(0xFF1F1C14),
                        unfocusedContainerColor = Color(0xFF1A1811),
                        focusedTextColor = Color(0xFFF4EED9),
                        unfocusedTextColor = Color(0xFFF4EED9)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("note_composer_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("note_composer_cancel_btn"),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFF6B5F3C)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = BackroomsUiTheme.TextPrimary)
                    ) {
                        Text("CANCELAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = { if (sanitized.isNotBlank()) onConfirmText(sanitized) },
                        enabled = sanitized.isNotBlank(),
                        modifier = Modifier
                            .weight(1.3f)
                            .heightIn(min = 48.dp)
                            .testTag("note_composer_confirm_btn"),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFD9A93B),
                            contentColor = Color(0xFF14120B),
                            disabledContainerColor = Color(0xFF2B271D),
                            disabledContentColor = Color(0xFF7B735E)
                        )
                    ) {
                        Text("COLOCAR EN 3D", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/**
 * Bottom-right compact HUD toolbar active while positioning a 3D ghost note on floor, wall, or desk.
 */
@Composable
fun NotePlacementOverlayBar(
    state: NotePlacementHudSnapshot,
    isCreativeMode: Boolean,
    onRotate: () -> Unit,
    onEditText: () -> Unit,
    onConfirmPlace: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canPlace = state.previewValid && (isCreativeMode || state.noteCount > 0)
    val countBadge = if (isCreativeMode) "INF" else "×${state.noteCount}"

    Surface(
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .testTag("note_placement_bar"),
        color = Color(0xEC12110C),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, Color(0xFFD9B24C).copy(alpha = 0.78f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "COLOCAR NOTA $countBadge · ${state.surfaceLabel}",
                    color = if (state.previewValid) Color(0xFF66E2B3) else Color(0xFFF2C94C),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "\"${state.draftText.replace('\n', ' ').take(24)}\"",
                    color = BackroomsUiTheme.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onEditText,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("note_edit_text_btn"),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFF6B5F3C)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE7DCB7))
                ) {
                    Text("EDITAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }

                OutlinedButton(
                    onClick = onRotate,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("note_rotate_btn"),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFF6B5F3C)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE7DCB7))
                ) {
                    Text("↻ ${state.rotDeg.toInt()}°", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }

                Button(
                    onClick = onConfirmPlace,
                    enabled = canPlace,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("note_place_confirm_btn"),
                    shape = RoundedCornerShape(7.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFD9A93B),
                        contentColor = Color(0xFF14120B),
                        disabledContainerColor = Color(0xFF2B271D),
                        disabledContentColor = Color(0xFF7B735E)
                    )
                ) {
                    Text("✓ COLOCAR", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("note_place_cancel_btn"),
                    shape = RoundedCornerShape(7.dp),
                    border = BorderStroke(1.dp, Color(0xFFB64A4A)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFA6A6))
                ) {
                    Text("✕", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * Full-screen retro paper sheet viewer when interacting with any note (`LEER NOTA`).
 * Visually differentiates aged yellowed lore notes (`isLore = true`, immutable, no author)
 * from cleaner player-written notes (`isLore = false`, discreet authorTag + removable by any player).
 */
@Composable
fun NoteReaderOverlay(
    note: WorldNote,
    onRemovePlayerNote: ((WorldNote) -> Unit)? = null,
    onClose: () -> Unit
) {
    val isLore = note.isLore
    val paperBg = if (isLore) Color(0xFFE3D3A6) else Color(0xFFECE9DD)
    val borderCol = if (isLore) Color(0xFF846C3E) else Color(0xFF9C988A)
    val inkPrimary = if (isLore) Color(0xFF2A2114) else Color(0xFF1C1D1B)
    val inkSecondary = if (isLore) Color(0xFF6B5633) else Color(0xFF565952)
    val tapeCol = if (isLore) Color(0xCCC49A48) else Color(0xDDE4BC56)

    val levelLabel = when (note.levelId) {
        0 -> "NIVEL 0"
        1 -> "NIVEL 1 · PISO ${if (note.floor > 0) "+${note.floor}" else "${note.floor}"}"
        else -> "NIVEL ${note.levelId}"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC0080806))
            .safeDrawingPadding()
            .clickable(onClick = onClose)
            .padding(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .clickable(enabled = false, onClick = {}),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top masking tape strip sticking out over the paper edge
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(14.dp)
                    .background(tapeCol, RoundedCornerShape(2.dp))
                    .border(1.dp, borderCol.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(if (isLore) "note_reader_lore" else "note_reader_player"),
                color = paperBg,
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(2.dp, borderCol),
                shadowElevation = 10.dp
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isLore) "NOTA HALLADA" else "NOTA · ${note.authorTag.ifBlank { "EXPLORADOR" }}",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            color = inkSecondary
                        )
                        Text(
                            text = levelLabel,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = inkSecondary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(borderCol.copy(alpha = 0.45f))
                    )

                    // Note body text
                    Text(
                        text = note.text,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isLore) FontWeight.Medium else FontWeight.Normal,
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        color = inkPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .testTag("note_reader_body")
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(borderCol.copy(alpha = 0.35f))
                    )

                    // Footer actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isLore && onRemovePlayerNote != null) {
                            OutlinedButton(
                                onClick = { onRemovePlayerNote(note) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("note_reader_remove_btn"),
                                shape = RoundedCornerShape(5.dp),
                                border = BorderStroke(1.2.dp, Color(0xFFA83E3E)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8C2626))
                            ) {
                                Text(
                                    text = "RETIRAR NOTA",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Button(
                            onClick = onClose,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("note_reader_close_btn"),
                            shape = RoundedCornerShape(5.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF231F16),
                                contentColor = Color(0xFFF2C94C)
                            )
                        ) {
                            Text(
                                text = "CERRAR",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
