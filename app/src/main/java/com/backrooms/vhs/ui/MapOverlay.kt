package com.backrooms.vhs.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.backrooms.vhs.map.ExploredCellSnapshot
import com.backrooms.vhs.map.MapAnnotationColor
import com.backrooms.vhs.map.MapMarker
import com.backrooms.vhs.map.MapSticker
import com.backrooms.vhs.map.MapStroke
import com.backrooms.vhs.map.MapToolMode
import com.backrooms.vhs.map.MarkerKind
import com.backrooms.vhs.map.StickerIconType
import com.backrooms.vhs.map.WorldPoint
import com.backrooms.vhs.map.pointToSegmentDistance
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.WallType
import com.backrooms.vhs.world.ZoneType
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class PendingStickerPlacement(val worldX: Float, val worldZ: Float)

/**
 * Compact monochrome VHS radar mini-map pinned to top-right; tap to expand.
 * Shows only BASE, DANGER, and EXIT stickers plus subtle dots for nearby route strokes.
 */
@Composable
fun MiniMapRadar(
    visitedCells: List<ExploredCellSnapshot>,
    markers: List<MapMarker>,
    playerX: Float,
    playerZ: Float,
    playerYawRad: Float,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    stickers: List<MapSticker> = emptyList(),
    strokes: List<MapStroke> = emptyList()
) {
    Column(
        modifier = modifier
            .clickable(onClick = onExpand)
            .testTag("minimap_radar_btn"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 114.dp, height = 84.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(VhsColors.BgVoid.copy(alpha = 0.78f))
                .border(1.dp, VhsColors.BorderBright.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cellPx = 8.5f
                val originX = size.width * 0.5f - (playerX / Chunk.CELL_SIZE) * cellPx
                val originZ = size.height * 0.5f - (playerZ / Chunk.CELL_SIZE) * cellPx
                drawExplorationMap(
                    cells = visitedCells,
                    markers = markers,
                    stickers = stickers,
                    strokes = strokes,
                    originX = originX,
                    originZ = originZ,
                    cellPx = cellPx,
                    zoom = 1f,
                    playerX = playerX,
                    playerZ = playerZ,
                    playerYawRad = playerYawRad,
                    showLabels = false,
                    isMiniMap = true,
                    textMeasurer = null
                )
            }
        }
        Text(
            text = "MAPA",
            style = MaterialTheme.typography.labelSmall,
            color = VhsColors.MustardYellow,
            modifier = Modifier
                .background(VhsColors.BgVoid.copy(alpha = 0.80f), RoundedCornerShape(3.dp))
                .border(1.dp, VhsColors.BorderMuted.copy(alpha = 0.65f), RoundedCornerShape(3.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Reusable interactive pan & zoom exploration map canvas supporting Project Zomboid-style
 * sticker placement, freehand route drawing, and swipe/tap erasing.
 */
@Composable
fun ExplorationMapCanvas(
    visitedCells: List<ExploredCellSnapshot>,
    markers: List<MapMarker>,
    playerX: Float,
    playerZ: Float,
    playerYawRad: Float,
    panX: Float,
    panZ: Float,
    zoom: Float,
    cleanMap: Boolean,
    onTransform: (panDeltaX: Float, panDeltaZ: Float, gestureZoom: Float) -> Unit,
    modifier: Modifier = Modifier,
    stickers: List<MapSticker> = emptyList(),
    strokes: List<MapStroke> = emptyList(),
    toolMode: MapToolMode = MapToolMode.MOVE,
    activeColor: MapAnnotationColor = MapAnnotationColor.GREEN,
    onPlaceSticker: ((worldX: Float, worldZ: Float) -> Unit)? = null,
    onAddStroke: ((color: MapAnnotationColor, strokeWidth: Float, points: List<WorldPoint>) -> Unit)? = null,
    onEraseSticker: ((id: String) -> Unit)? = null,
    onEraseStroke: ((id: String) -> Unit)? = null
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val activeStrokePoints = remember { mutableStateListOf<WorldPoint>() }

    // Keep latest state inside rememberUpdatedState so drags never cancel mid-gesture.
    val latestPanX by rememberUpdatedState(panX)
    val latestPanZ by rememberUpdatedState(panZ)
    val latestZoom by rememberUpdatedState(zoom)
    val latestPlayerX by rememberUpdatedState(playerX)
    val latestPlayerZ by rememberUpdatedState(playerZ)
    val latestStickers by rememberUpdatedState(stickers)
    val latestStrokes by rememberUpdatedState(strokes)
    val latestColor by rememberUpdatedState(activeColor)
    val latestOnTransform by rememberUpdatedState(onTransform)
    val latestOnPlaceSticker by rememberUpdatedState(onPlaceSticker)
    val latestOnAddStroke by rememberUpdatedState(onAddStroke)
    val latestOnEraseSticker by rememberUpdatedState(onEraseSticker)
    val latestOnEraseStroke by rememberUpdatedState(onEraseStroke)

    fun screenToWorld(pos: Offset): WorldPoint {
        val cellPx = 18f * latestZoom
        val originX = canvasSize.width * 0.5f + latestPanX - (latestPlayerX / Chunk.CELL_SIZE) * cellPx
        val originZ = canvasSize.height * 0.5f + latestPanZ - (latestPlayerZ / Chunk.CELL_SIZE) * cellPx
        return WorldPoint(
            x = ((pos.x - originX) / cellPx) * Chunk.CELL_SIZE,
            z = ((pos.y - originZ) / cellPx) * Chunk.CELL_SIZE
        )
    }

    fun eraseAt(screenPos: Offset, erasedStickers: MutableSet<String>, erasedStrokes: MutableSet<String>) {
        val cellPx = 18f * latestZoom
        val originX = canvasSize.width * 0.5f + latestPanX - (latestPlayerX / Chunk.CELL_SIZE) * cellPx
        val originZ = canvasSize.height * 0.5f + latestPanZ - (latestPlayerZ / Chunk.CELL_SIZE) * cellPx
        val stickerHitPx = with(density) { 24.dp.toPx() }
        val strokeHitPx = with(density) { 16.dp.toPx() }

        for (st in latestStickers.asReversed()) {
            if (st.id in erasedStickers) continue
            val sx = originX + (st.worldX / Chunk.CELL_SIZE) * cellPx
            val sy = originZ + (st.worldZ / Chunk.CELL_SIZE) * cellPx
            if (hypot(screenPos.x - sx, screenPos.y - sy) <= stickerHitPx) {
                erasedStickers.add(st.id)
                latestOnEraseSticker?.invoke(st.id)
                return
            }
        }

        for (sk in latestStrokes.asReversed()) {
            if (sk.id in erasedStrokes) continue
            val pts = sk.points
            if (pts.size < 2) continue
            var hit = false
            for (i in 0 until pts.size - 1) {
                val x1 = originX + (pts[i].x / Chunk.CELL_SIZE) * cellPx
                val y1 = originZ + (pts[i].z / Chunk.CELL_SIZE) * cellPx
                val x2 = originX + (pts[i + 1].x / Chunk.CELL_SIZE) * cellPx
                val y2 = originZ + (pts[i + 1].z / Chunk.CELL_SIZE) * cellPx
                if (pointToSegmentDistance(screenPos.x, screenPos.y, x1, y1, x2, y2) <= strokeHitPx) {
                    hit = true
                    break
                }
            }
            if (hit) {
                erasedStrokes.add(sk.id)
                latestOnEraseStroke?.invoke(sk.id)
                return
            }
        }
    }

    val borderColor = when {
        cleanMap -> BackroomsUiTheme.AccentMint.copy(alpha = 0.45f)
        toolMode == MapToolMode.STICKER -> BackroomsUiTheme.AccentMustard.copy(alpha = 0.80f)
        toolMode == MapToolMode.DRAW -> Color(activeColor.colorHex).copy(alpha = 0.85f)
        toolMode == MapToolMode.ERASE -> BackroomsUiTheme.AccentRed.copy(alpha = 0.85f)
        else -> BackroomsUiTheme.BorderMuted
    }

    val gestureModifier = when (toolMode) {
        MapToolMode.MOVE -> Modifier.pointerInput(MapToolMode.MOVE) {
            detectTransformGestures { _, pan, gestureZoom, _ ->
                latestOnTransform(pan.x, pan.y, gestureZoom)
            }
        }

        MapToolMode.STICKER -> Modifier.pointerInput(MapToolMode.STICKER) {
            detectTapGestures { pos ->
                if (canvasSize.width > 0 && canvasSize.height > 0) {
                    val wp = screenToWorld(pos)
                    latestOnPlaceSticker?.invoke(wp.x, wp.z)
                }
            }
        }

        MapToolMode.DRAW -> Modifier.pointerInput(MapToolMode.DRAW) {
            var currentPos = Offset.Zero
            detectDragGestures(
                onDragStart = { start ->
                    currentPos = start
                    activeStrokePoints.clear()
                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                        activeStrokePoints.add(screenToWorld(start))
                    }
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    currentPos += dragAmount
                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                        val wp = screenToWorld(currentPos)
                        val last = activeStrokePoints.lastOrNull()
                        if (last == null || hypot(wp.x - last.x, wp.z - last.z) >= 0.14f) {
                            activeStrokePoints.add(wp)
                        }
                    }
                },
                onDragEnd = {
                    val committed = activeStrokePoints.toList()
                    activeStrokePoints.clear()
                    if (committed.size >= 2) {
                        latestOnAddStroke?.invoke(latestColor, 2.8f, committed)
                    }
                },
                onDragCancel = {
                    activeStrokePoints.clear()
                }
            )
        }

        MapToolMode.ERASE -> Modifier
            .pointerInput(MapToolMode.ERASE, "tap") {
                detectTapGestures { pos ->
                    if (canvasSize.width > 0 && canvasSize.height > 0) {
                        eraseAt(pos, mutableSetOf(), mutableSetOf())
                    }
                }
            }
            .pointerInput(MapToolMode.ERASE, "drag") {
                var currentPos = Offset.Zero
                val hitStickers = mutableSetOf<String>()
                val hitStrokes = mutableSetOf<String>()
                detectDragGestures(
                    onDragStart = { start ->
                        currentPos = start
                        hitStickers.clear()
                        hitStrokes.clear()
                        if (canvasSize.width > 0 && canvasSize.height > 0) {
                            eraseAt(start, hitStickers, hitStrokes)
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentPos += dragAmount
                        if (canvasSize.width > 0 && canvasSize.height > 0) {
                            eraseAt(currentPos, hitStickers, hitStrokes)
                        }
                    }
                )
            }
    }

    Box(
        modifier = modifier
            .clip(BackroomsUiTheme.SlotShape)
            .background(BackroomsUiTheme.BgVoid)
            .border(if (!cleanMap && toolMode != MapToolMode.MOVE) 1.5.dp else 1.dp, borderColor, BackroomsUiTheme.SlotShape)
            .onSizeChanged { canvasSize = it }
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cellPx = 18f * zoom
            val originX = size.width * 0.5f + panX - (playerX / Chunk.CELL_SIZE) * cellPx
            val originZ = size.height * 0.5f + panZ - (playerZ / Chunk.CELL_SIZE) * cellPx

            drawExplorationMap(
                cells = visitedCells,
                markers = markers,
                stickers = stickers,
                strokes = strokes,
                liveStrokePoints = if (toolMode == MapToolMode.DRAW) activeStrokePoints else emptyList(),
                liveStrokeColor = Color(activeColor.colorHex).copy(alpha = 0.92f),
                originX = originX,
                originZ = originZ,
                cellPx = cellPx,
                zoom = zoom,
                playerX = playerX,
                playerZ = playerZ,
                playerYawRad = playerYawRad,
                showLabels = !cleanMap,
                applyAnalogDistortion = !cleanMap,
                isMiniMap = false,
                textMeasurer = textMeasurer
            )
        }
    }
}

/**
 * Full-screen interactive Fog-of-War map with pan/zoom, Project Zomboid-style annotation toolbar
 * (MOVER, STICKER, DIBUJAR, BORRADOR, DESHACER), notes dialog, and compact legend.
 */
@Composable
fun ExpandedMapOverlay(
    levelName: String,
    visitedCells: List<ExploredCellSnapshot>,
    markers: List<MapMarker>,
    playerX: Float,
    playerZ: Float,
    playerYawRad: Float,
    cleanMap: Boolean = false,
    onAddMarkerHere: (MarkerKind) -> Unit,
    onDeleteMarker: (String) -> Unit,
    onClose: () -> Unit,
    stickers: List<MapSticker> = emptyList(),
    strokes: List<MapStroke> = emptyList(),
    canUndoAnnotation: Boolean = false,
    onAddSticker: (worldX: Float, worldZ: Float, iconType: StickerIconType, color: MapAnnotationColor, label: String?) -> Unit = { _, _, _, _, _ -> },
    onRemoveSticker: (String) -> Unit = {},
    onAddStroke: (color: MapAnnotationColor, strokeWidth: Float, points: List<WorldPoint>) -> Unit = { _, _, _ -> },
    onRemoveStroke: (String) -> Unit = {},
    onUndoAnnotation: () -> Unit = {}
) {
    var panX by remember { mutableFloatStateOf(0f) }
    var panZ by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1.0f) }
    var selectedKind by remember { mutableStateOf(MarkerKind.NOTE) }

    var toolMode by remember { mutableStateOf(MapToolMode.MOVE) }
    var activeIcon by remember { mutableStateOf(StickerIconType.BASE) }
    var activeColor by remember { mutableStateOf(MapAnnotationColor.GREEN) }
    var pendingPlacement by remember { mutableStateOf<PendingStickerPlacement?>(null) }
    var noteInput by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .padding(10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                .border(1.5.dp, BackroomsUiTheme.BorderBright, BackroomsUiTheme.PanelShape)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Compact Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AUTO-MAPA · $levelName (${visitedCells.size} CELDAS)",
                    style = MaterialTheme.typography.titleMedium,
                    color = BackroomsUiTheme.AccentMustard,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(
                        onClick = { panX = 0f; panZ = 0f; zoom = 1f },
                        modifier = Modifier.size(48.dp).testTag("map_center_btn")
                    ) {
                        Icon(Icons.Filled.MyLocation, contentDescription = "Centrar mapa", tint = BackroomsUiTheme.AccentMint)
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp).testTag("map_close_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar mapa", tint = BackroomsUiTheme.TextPrimary)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Main area: Left (Map + Bottom Toolbar), Right (Compact Legend)
            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExplorationMapCanvas(
                        visitedCells = visitedCells,
                        markers = markers,
                        stickers = stickers,
                        strokes = strokes,
                        playerX = playerX,
                        playerZ = playerZ,
                        playerYawRad = playerYawRad,
                        panX = panX,
                        panZ = panZ,
                        zoom = zoom,
                        cleanMap = cleanMap,
                        toolMode = toolMode,
                        activeColor = activeColor,
                        onTransform = { dx, dz, gz ->
                            zoom = (zoom * gz).coerceIn(0.45f, 3.2f)
                            panX += dx
                            panZ += dz
                        },
                        onPlaceSticker = { wx, wz ->
                            noteInput = ""
                            pendingPlacement = PendingStickerPlacement(wx, wz)
                        },
                        onAddStroke = onAddStroke,
                        onEraseSticker = onRemoveSticker,
                        onEraseStroke = onRemoveStroke,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )

                    // Contextual picker row docked cleanly below the map (never covering it!)
                    when (toolMode) {
                        MapToolMode.STICKER -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.78f), BackroomsUiTheme.SlotShape)
                                    .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StickerIconType.entries.forEach { icon ->
                                    val selected = activeIcon == icon
                                    val tint = Color(activeColor.colorHex)
                                    Row(
                                        modifier = Modifier
                                            .height(48.dp)
                                            .widthIn(min = 48.dp)
                                            .clip(BackroomsUiTheme.ChipShape)
                                            .background(if (selected) tint.copy(alpha = 0.24f) else Color.Transparent)
                                            .border(
                                                width = if (selected) 1.5.dp else 1.dp,
                                                color = if (selected) tint else BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f),
                                                shape = BackroomsUiTheme.ChipShape
                                            )
                                            .clickable { activeIcon = icon }
                                            .padding(horizontal = 8.dp)
                                            .testTag("map_sticker_${icon.name.lowercase()}"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Canvas(modifier = Modifier.size(18.dp)) {
                                            drawStickerGlyph(icon, Offset(size.width / 2f, size.height / 2f), size.minDimension * 0.48f, if (selected) tint else VhsColors.PhosphorWhite)
                                        }
                                        Text(
                                            text = icon.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) tint else VhsColors.PhosphorWhite
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .height(28.dp)
                                        .background(BackroomsUiTheme.BorderMuted)
                                )

                                MapAnnotationColor.entries.forEach { col ->
                                    ColorSwatchButton(
                                        color = col,
                                        selected = activeColor == col,
                                        onClick = { activeColor = col }
                                    )
                                }
                            }
                        }

                        MapToolMode.DRAW -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.78f), BackroomsUiTheme.SlotShape)
                                    .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MapAnnotationColor.entries.forEach { col ->
                                    ColorSwatchButton(
                                        color = col,
                                        selected = activeColor == col,
                                        showLabel = true,
                                        onClick = { activeColor = col }
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "Arrastra para trazar",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BackroomsUiTheme.TextMuted
                                )
                            }
                        }

                        MapToolMode.ERASE -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(BackroomsUiTheme.AccentRed.copy(alpha = 0.14f), BackroomsUiTheme.SlotShape)
                                    .border(1.dp, BackroomsUiTheme.AccentRed.copy(alpha = 0.55f), BackroomsUiTheme.SlotShape)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Toca un sticker o desliza sobre un trazo para borrarlo",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BackroomsUiTheme.TextPrimary
                                )
                            }
                        }

                        MapToolMode.MOVE -> Unit
                    }

                    // Primary Annotation Toolbar (MOVER, STICKER, DIBUJAR, BORRADOR, DESHACER)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MapToolButton(
                            label = "MOVER",
                            selected = toolMode == MapToolMode.MOVE,
                            accent = BackroomsUiTheme.AccentMint,
                            onClick = { toolMode = MapToolMode.MOVE },
                            tag = "map_tool_move",
                            icon = { Icon(Icons.Filled.OpenWith, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        MapToolButton(
                            label = "STICKER",
                            selected = toolMode == MapToolMode.STICKER,
                            accent = BackroomsUiTheme.AccentMustard,
                            onClick = { toolMode = MapToolMode.STICKER },
                            tag = "map_tool_sticker",
                            icon = { Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        MapToolButton(
                            label = "DIBUJAR",
                            selected = toolMode == MapToolMode.DRAW,
                            accent = Color(activeColor.colorHex),
                            onClick = { toolMode = MapToolMode.DRAW },
                            tag = "map_tool_draw",
                            icon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        MapToolButton(
                            label = "BORRADOR",
                            selected = toolMode == MapToolMode.ERASE,
                            accent = BackroomsUiTheme.AccentRed,
                            onClick = { toolMode = MapToolMode.ERASE },
                            tag = "map_tool_erase",
                            icon = { Icon(Icons.Filled.AutoFixNormal, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        // Undo last sticker or stroke
                        Row(
                            modifier = Modifier
                                .height(48.dp)
                                .widthIn(min = 48.dp)
                                .clip(BackroomsUiTheme.SlotShape)
                                .background(
                                    if (canUndoAnnotation) BackroomsUiTheme.BgVoid.copy(alpha = 0.85f)
                                    else BackroomsUiTheme.BgVoid.copy(alpha = 0.35f)
                                )
                                .border(
                                    1.dp,
                                    if (canUndoAnnotation) BackroomsUiTheme.BorderBright else BackroomsUiTheme.BorderMuted.copy(alpha = 0.4f),
                                    BackroomsUiTheme.SlotShape
                                )
                                .clickable(enabled = canUndoAnnotation, onClick = onUndoAnnotation)
                                .padding(horizontal = 10.dp)
                                .testTag("map_tool_undo"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                contentDescription = "Deshacer",
                                tint = if (canUndoAnnotation) BackroomsUiTheme.AccentMustard else BackroomsUiTheme.TextMuted.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "DESHACER",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (canUndoAnnotation) BackroomsUiTheme.TextPrimary else BackroomsUiTheme.TextMuted.copy(alpha = 0.5f)
                            )
                        }
                    }
                }

                // Compact Right Side Legend + Quick Cell Marker
                Column(
                    modifier = Modifier
                        .width(166.dp)
                        .verticalScroll(rememberScrollState())
                        .background(BackroomsUiTheme.BgVoid.copy(alpha = 0.65f), BackroomsUiTheme.SlotShape)
                        .border(1.dp, BackroomsUiTheme.BorderMuted, BackroomsUiTheme.SlotShape)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text("LEYENDA", style = MaterialTheme.typography.titleSmall, color = BackroomsUiTheme.AccentMustard)
                    LegendDot(BackroomsUiTheme.AccentMint, "Refugio / Segura")
                    LegendDot(Color(0xFF4F544E), "Liminal / Oscura")
                    LegendDot(BackroomsUiTheme.AccentRed, "Anomalía / Peligro")
                    LegendDot(Color(0xFFC48E54), "Puerta")
                    LegendDot(Color(0xFFF5D061), "Suministros")
                    LegendDot(BackroomsUiTheme.AccentAmber, "Baliza / Salida")

                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Notas: ${stickers.size} · Trazos: ${strokes.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = BackroomsUiTheme.TextMuted
                    )

                    Spacer(Modifier.height(4.dp))
                    Text("MARCA RÁPIDA AQUÍ", style = MaterialTheme.typography.labelSmall, color = VhsColors.PhosphorWhite)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        listOf(MarkerKind.NOTE, MarkerKind.WARNING, MarkerKind.BASE).forEach { kind ->
                            val selected = selectedKind == kind
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .background(Color(kind.colorHex).copy(alpha = if (selected) 0.35f else 0.12f), RoundedCornerShape(4.dp))
                                    .border(if (selected) 1.5.dp else 1.dp, Color(kind.colorHex), RoundedCornerShape(4.dp))
                                    .clickable { selectedKind = kind },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(kind.label.take(3), style = MaterialTheme.typography.labelSmall, color = Color(kind.colorHex))
                            }
                        }
                    }

                    Button(
                        onClick = { onAddMarkerHere(selectedKind) },
                        colors = ButtonDefaults.buttonColors(containerColor = VhsColors.MustardYellow, contentColor = VhsColors.BgVoid),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("map_add_marker_btn")
                    ) {
                        Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("MARCAR", style = MaterialTheme.typography.labelSmall)
                    }

                    if (markers.any { !it.isPhysicalBeacon }) {
                        Text("BALIZAS (${markers.count { !it.isPhysicalBeacon }})", style = MaterialTheme.typography.labelSmall, color = VhsColors.MutedText)
                        val manual = markers.filter { !it.isPhysicalBeacon }.takeLast(3)
                        manual.forEach { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${m.label} (${m.gx},${m.gz})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(m.kind.colorHex),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onDeleteMarker(m.id) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Borrar marca", tint = VhsColors.MutedText, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact Retro Dialog to add an optional short note when placing a sticker
        val pending = pendingPlacement
        if (pending != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA000000))
                    .clickable(enabled = true) {},
                contentAlignment = Alignment.Center
            ) {
                val tint = Color(activeColor.colorHex)
                Column(
                    modifier = Modifier
                        .widthIn(min = 290.dp, max = 380.dp)
                        .background(BackroomsUiTheme.PanelSolid, BackroomsUiTheme.PanelShape)
                        .border(1.5.dp, tint, BackroomsUiTheme.PanelShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Canvas(modifier = Modifier.size(26.dp)) {
                            val r = size.minDimension * 0.48f
                            drawCircle(Color(0xDF0B0E0D), radius = r, center = center)
                            drawCircle(tint, radius = r, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                            drawStickerGlyph(activeIcon, center, r * 0.62f, tint)
                        }
                        Text(
                            text = "STICKER: ${activeIcon.label.uppercase()}",
                            style = MaterialTheme.typography.titleMedium,
                            color = tint
                        )
                    }

                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { if (it.length <= 28) noteInput = it },
                        label = { Text("Nota corta (opcional)", style = MaterialTheme.typography.labelSmall) },
                        placeholder = { Text("Ej: Base 2 - Agua", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tint,
                            unfocusedBorderColor = BackroomsUiTheme.BorderMuted,
                            focusedTextColor = BackroomsUiTheme.TextPrimary,
                            unfocusedTextColor = BackroomsUiTheme.TextPrimary,
                            cursorColor = tint,
                            focusedLabelColor = tint,
                            unfocusedLabelColor = BackroomsUiTheme.TextMuted
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("map_sticker_note_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { pendingPlacement = null; noteInput = "" },
                            modifier = Modifier.height(48.dp).testTag("map_sticker_cancel_btn")
                        ) {
                            Text("CANCELAR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextMuted)
                        }
                        Spacer(Modifier.width(4.dp))
                        TextButton(
                            onClick = {
                                onAddSticker(pending.worldX, pending.worldZ, activeIcon, activeColor, null)
                                pendingPlacement = null
                                noteInput = ""
                            },
                            modifier = Modifier.height(48.dp).testTag("map_sticker_skip_btn")
                        ) {
                            Text("OMITIR", style = MaterialTheme.typography.labelSmall, color = BackroomsUiTheme.TextPrimary)
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                onAddSticker(pending.worldX, pending.worldZ, activeIcon, activeColor, noteInput.trim().ifEmpty { null })
                                pendingPlacement = null
                                noteInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tint, contentColor = BackroomsUiTheme.BgVoid),
                            shape = BackroomsUiTheme.ChipShape,
                            modifier = Modifier.height(48.dp).testTag("map_sticker_save_btn")
                        ) {
                            Text("GUARDAR", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapToolButton(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    tag: String,
    icon: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .clip(BackroomsUiTheme.SlotShape)
            .background(if (selected) accent.copy(alpha = 0.24f) else BackroomsUiTheme.BgVoid.copy(alpha = 0.78f))
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else BackroomsUiTheme.BorderMuted,
                shape = BackroomsUiTheme.SlotShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides (if (selected) accent else BackroomsUiTheme.TextPrimary)
        ) {
            icon()
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) accent else BackroomsUiTheme.TextPrimary
        )
    }
}

@Composable
private fun ColorSwatchButton(
    color: MapAnnotationColor,
    selected: Boolean,
    showLabel: Boolean = false,
    onClick: () -> Unit
) {
    val swatchColor = Color(color.colorHex)
    Row(
        modifier = Modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .clip(BackroomsUiTheme.ChipShape)
            .background(if (selected) swatchColor.copy(alpha = 0.22f) else Color.Transparent)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) swatchColor else BackroomsUiTheme.BorderMuted.copy(alpha = 0.5f),
                shape = BackroomsUiTheme.ChipShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (showLabel) 10.dp else 0.dp)
            .testTag("map_color_${color.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(swatchColor, CircleShape)
                .border(1.5.dp, if (selected) Color.White else Color(0xAA000000), CircleShape)
        )
        if (showLabel) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = color.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) swatchColor else BackroomsUiTheme.TextPrimary
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Text(label, style = MaterialTheme.typography.labelSmall, color = VhsColors.PhosphorWhite)
    }
}

private fun DrawScope.drawExplorationMap(
    cells: List<ExploredCellSnapshot>,
    markers: List<MapMarker>,
    stickers: List<MapSticker>,
    strokes: List<MapStroke>,
    originX: Float,
    originZ: Float,
    cellPx: Float,
    zoom: Float,
    playerX: Float,
    playerZ: Float,
    playerYawRad: Float,
    showLabels: Boolean,
    applyAnalogDistortion: Boolean = false,
    isMiniMap: Boolean = false,
    liveStrokePoints: List<WorldPoint> = emptyList(),
    liveStrokeColor: Color = Color.Cyan,
    textMeasurer: TextMeasurer? = null
) {
    val wallColor = Color(0xFFD8DBC8)
    val doorColor = Color(0x66D8DBC8)

    for (cell in cells) {
        val x = originX + cell.gx * cellPx
        val y = originZ + cell.gz * cellPx
        if (x + cellPx < -4f || x > size.width + 4f || y + cellPx < -4f || y > size.height + 4f) continue

        val fill = when {
            cell.hasTransition -> Color(0x5539D9A9)
            cell.zoneType == ZoneType.SAFE -> Color(0x4039D9A9)
            cell.zoneType == ZoneType.ANOMALY -> Color(0x48E53935)
            cell.isDark -> Color(0x221E2220)
            else -> Color(0x2E73786C)
        }
        drawRect(fill, topLeft = Offset(x, y), size = Size(cellPx, cellPx))

        if (applyAnalogDistortion && (cell.zoneType == ZoneType.ANOMALY || cell.isDark)) {
            val stripeColor = if (cell.zoneType == ZoneType.ANOMALY) {
                Color(0x66FF4444)
            } else {
                Color(0x44888C84)
            }
            val shift = ((cell.gx * 7 + cell.gz * 13) % 5).toFloat()
            drawLine(stripeColor, Offset(x, y + cellPx * (0.2f + shift * 0.05f)), Offset(x + cellPx, y + cellPx * (0.2f + shift * 0.05f)), strokeWidth = 1.4f)
            drawLine(stripeColor, Offset(x, y + cellPx * (0.7f - shift * 0.04f)), Offset(x + cellPx, y + cellPx * (0.7f - shift * 0.04f)), strokeWidth = 1.4f)
        }

        val strokeW = (cellPx * 0.10f).coerceIn(1.2f, 3.0f)
        fun drawEdge(type: WallType, x0: Float, y0: Float, x1: Float, y1: Float) {
            when (type) {
                WallType.OPEN -> Unit
                WallType.SOLID, WallType.WINDOW_GRATE -> drawLine(wallColor, Offset(x0, y0), Offset(x1, y1), strokeWidth = strokeW)
                WallType.DOORWAY -> {
                    val mx1 = x0 + (x1 - x0) * 0.30f; val my1 = y0 + (y1 - y0) * 0.30f
                    val mx2 = x0 + (x1 - x0) * 0.70f; val my2 = y0 + (y1 - y0) * 0.70f
                    drawLine(wallColor, Offset(x0, y0), Offset(mx1, my1), strokeWidth = strokeW)
                    drawLine(wallColor, Offset(mx2, my2), Offset(x1, y1), strokeWidth = strokeW)
                    drawLine(doorColor, Offset(mx1, my1), Offset(mx2, my2), strokeWidth = strokeW * 0.6f)
                }

                WallType.GLITCH_PORTAL, WallType.ARMORED_EXIT -> {
                    drawLine(VhsColors.GlitchMint, Offset(x0, y0), Offset(x1, y1), strokeWidth = strokeW * 1.4f)
                }
            }
        }
        drawEdge(cell.north, x, y, x + cellPx, y)
        drawEdge(cell.south, x, y + cellPx, x + cellPx, y + cellPx)
        drawEdge(cell.west, x, y, x, y + cellPx)
        drawEdge(cell.east, x + cellPx, y, x + cellPx, y + cellPx)

        if (cell.hasSupply) {
            val boxSz = (cellPx * 0.34f).coerceIn(2.6f, 8.5f)
            drawRect(
                color = Color(0xFFF5D061),
                topLeft = Offset(x + (cellPx - boxSz) * 0.5f, y + (cellPx - boxSz) * 0.5f),
                size = Size(boxSz, boxSz)
            )
        }
        if (cell.hasDoor) {
            val doorR = (cellPx * 0.16f).coerceIn(1.8f, 4.2f)
            val doorColorIcon = Color(0xFFC48E54)
            if (cell.north == WallType.DOORWAY) {
                drawCircle(doorColorIcon, radius = doorR, center = Offset(x + cellPx * 0.5f, y))
            }
            if (cell.south == WallType.DOORWAY) {
                drawCircle(doorColorIcon, radius = doorR, center = Offset(x + cellPx * 0.5f, y + cellPx))
            }
            if (cell.west == WallType.DOORWAY) {
                drawCircle(doorColorIcon, radius = doorR, center = Offset(x, y + cellPx * 0.5f))
            }
            if (cell.east == WallType.DOORWAY) {
                drawCircle(doorColorIcon, radius = doorR, center = Offset(x + cellPx, y + cellPx * 0.5f))
            }
        }
        if (cell.hasTransition) {
            drawCircle(VhsColors.GlitchMint, radius = (cellPx * 0.22f).coerceAtLeast(3f), center = Offset(x + cellPx * 0.5f, y + cellPx * 0.5f))
        }
    }

    // Legacy cell markers, physical beacons, and discovery-gated note icons
    for (m in markers) {
        val mx = originX + (m.gx + 0.5f) * cellPx
        val my = originZ + (m.gz + 0.5f) * cellPx
        if (m.kind == MarkerKind.NOTE) {
            val halfW = (cellPx * 0.24f).coerceIn(3.5f, 7.5f)
            val halfH = halfW * 1.25f
            val tl = Offset(mx - halfW, my - halfH)
            val sz = Size(halfW * 2f, halfH * 2f)
            drawRect(color = Color(0xFFEAE2C4), topLeft = tl, size = sz)
            drawRect(
                color = Color(0xFF4A3D24),
                topLeft = tl,
                size = sz,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4f)
            )
            // Tiny amber tape strip at top & ink lines
            drawRect(
                color = Color(0xFFD8A84E),
                topLeft = Offset(mx - halfW * 0.45f, my - halfH - 1f),
                size = Size(halfW * 0.9f, (halfH * 0.30f).coerceAtLeast(1.8f))
            )
            drawLine(
                color = Color(0xAA3A3122),
                start = Offset(mx - halfW * 0.55f, my - halfH * 0.15f),
                end = Offset(mx + halfW * 0.55f, my - halfH * 0.15f),
                strokeWidth = 1.2f
            )
            drawLine(
                color = Color(0xAA3A3122),
                start = Offset(mx - halfW * 0.55f, my + halfH * 0.32f),
                end = Offset(mx + halfW * 0.35f, my + halfH * 0.32f),
                strokeWidth = 1.2f
            )
        } else {
            drawCircle(Color(m.kind.colorHex), radius = (cellPx * 0.24f).coerceIn(3f, 8f), center = Offset(mx, my))
        }
    }

    // Freehand strokes (above walls & cells, below player arrow)
    drawMapStrokes(
        strokes = strokes,
        originX = originX,
        originZ = originZ,
        cellPx = cellPx,
        zoom = zoom,
        isMiniMap = isMiniMap
    )

    // In-progress live stroke preview while dragging
    if (!isMiniMap && liveStrokePoints.size >= 2) {
        drawSmoothWorldStroke(
            points = liveStrokePoints,
            color = liveStrokeColor,
            strokeWidthPx = (3.0f * density * 0.9f * zoom.coerceIn(0.65f, 1.8f)).coerceIn(2.4f, 13.0f),
            originX = originX,
            originZ = originZ,
            cellPx = cellPx
        )
    }

    // Stickers & labels (above strokes & walls, below player arrow)
    drawMapStickers(
        stickers = stickers,
        originX = originX,
        originZ = originZ,
        cellPx = cellPx,
        zoom = zoom,
        showLabels = showLabels,
        isMiniMap = isMiniMap,
        textMeasurer = textMeasurer
    )

    // Player directional arrow (always on top)
    val px = originX + (playerX / Chunk.CELL_SIZE) * cellPx
    val py = originZ + (playerZ / Chunk.CELL_SIZE) * cellPx
    val fx = sin(playerYawRad); val fz = -cos(playerYawRad)
    val rx = cos(playerYawRad); val rz = sin(playerYawRad)
    val arrowSize = (cellPx * 0.42f).coerceIn(5f, 12f)
    val path = Path().apply {
        moveTo(px + fx * arrowSize, py + fz * arrowSize)
        lineTo(px - fx * arrowSize * 0.6f + rx * arrowSize * 0.55f, py - fz * arrowSize * 0.6f + rz * arrowSize * 0.55f)
        lineTo(px - fx * arrowSize * 0.6f - rx * arrowSize * 0.55f, py - fz * arrowSize * 0.6f - rz * arrowSize * 0.55f)
        close()
    }
    drawPath(path, color = VhsColors.PhosphorWhite)
}
