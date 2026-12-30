package com.backrooms.vhs.map

import android.content.Context
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemStack
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.ResourceType
import com.backrooms.vhs.game.STORAGE_CRATE_SLOTS
import com.backrooms.vhs.world.ArchitectureCell
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WallType
import com.backrooms.vhs.world.ZoneType
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.EnumMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class CellCoord(val gx: Int, val gz: Int)

data class ExploredCellSnapshot(
    val gx: Int,
    val gz: Int,
    val north: WallType,
    val south: WallType,
    val east: WallType,
    val west: WallType,
    val zoneType: ZoneType,
    val isDark: Boolean,
    val hasTransition: Boolean,
    val hasDoor: Boolean = false,
    val hasSupply: Boolean = false
)

enum class MarkerKind(val colorHex: Long, val label: String) {
    BASE(0xFF39D9A9, "REFUGIO"),
    BEACON(0xFFF5B041, "BALIZA"),
    WARNING(0xFFE53935, "PELIGRO"),
    NOTE(0xFFD9C35F, "MARCA")
}

data class MapMarker(
    val id: String,
    val level: LevelType,
    val gx: Int,
    val gz: Int,
    val kind: MarkerKind,
    val label: String,
    val isPhysicalBeacon: Boolean = false
)

data class PlacedStructureRecord(
    val id: String,
    val level: LevelType,
    val type: PropType,
    val x: Float,
    val z: Float,
    val alongX: Boolean,
    val rotYDeg: Float = if (alongX) 0f else 90f,
    val storedResources: MutableMap<ResourceType, Int> = EnumMap(ResourceType::class.java),
    val storedItems: MutableMap<ItemType, Int> = EnumMap(ItemType::class.java),
    val storedSlots: MutableList<InventorySlot> = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
)

/**
 * Manages the 2D Fog-of-War exploration map, manual & physical beacons,
 * player-built base structures, interactive door states, and looted containers,
 * persisted locally in SharedPreferences as compact JSON per world seed.
 */
class ExplorationMapManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("backrooms_vhs_map_v3", Context.MODE_PRIVATE)
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BackroomsMapSave").apply { isDaemon = true }
    }

    @Volatile
    var currentSeed: Long = 199807L
        private set

    private val visitedByLevel = EnumMap<LevelType, ConcurrentHashMap<CellCoord, ExploredCellSnapshot>>(LevelType::class.java)
    private val markersByLevel = EnumMap<LevelType, MutableList<MapMarker>>(LevelType::class.java)
    private val structuresByLevel = EnumMap<LevelType, MutableList<PlacedStructureRecord>>(LevelType::class.java)
    private val doorStatesByLevel = EnumMap<LevelType, ConcurrentHashMap<String, Boolean>>(LevelType::class.java)
    private val lootedContainersByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val dismantledPropsByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val chalkMarksByLevel = EnumMap<LevelType, MutableList<ChalkMark>>(LevelType::class.java)
    private val stickersByLevel = EnumMap<LevelType, MutableList<MapSticker>>(LevelType::class.java)
    private val strokesByLevel = EnumMap<LevelType, MutableList<MapStroke>>(LevelType::class.java)
    private val annotationUndoStack = Collections.synchronizedList(ArrayList<MapUndoEntry>())

    @Volatile
    var mapVersion: Int = 0
        private set

    private var saveDirty = false
    private var lastSaveMs = 0L

    init {
        for (lvl in LevelType.entries) {
            visitedByLevel[lvl] = ConcurrentHashMap()
            markersByLevel[lvl] = Collections.synchronizedList(ArrayList())
            structuresByLevel[lvl] = Collections.synchronizedList(ArrayList())
            doorStatesByLevel[lvl] = ConcurrentHashMap()
            lootedContainersByLevel[lvl] = Collections.synchronizedSet(HashSet())
            dismantledPropsByLevel[lvl] = Collections.synchronizedSet(HashSet())
            chalkMarksByLevel[lvl] = Collections.synchronizedList(ArrayList())
            stickersByLevel[lvl] = Collections.synchronizedList(ArrayList())
            strokesByLevel[lvl] = Collections.synchronizedList(ArrayList())
        }
    }

    fun resetForNewGame(seed: Long) {
        currentSeed = seed
        clearAll()
        mapVersion++
    }

    fun loadForSeed(seed: Long) {
        currentSeed = seed
        clearAll()
        mapVersion++
    }

    fun exportToJson(): JSONObject = serialize()

    fun importFromJson(seed: Long, root: JSONObject?) {
        currentSeed = seed
        clearAll()
        if (root != null) {
            try {
                deserialize(root)
            } catch (_: Throwable) {
                // Corrupt payload: start clean
            }
        }
        mapVersion++
    }

    /**
     * Guarda únicamente las celdas exploradas y marcas manuales del modo Online
     * separadas por usuario (las estructuras, puertas y cajas siempre vienen de la nube).
     */
    fun saveOnlineExploredMap(userId: String) {
        if (userId.isBlank()) return
        val key = "online_map_$userId"
        val snapshot = try {
            serializeOnlineExplored().toString()
        } catch (_: Throwable) {
            return
        }
        ioExecutor.execute {
            prefs.edit().putString(key, snapshot).apply()
        }
    }

    fun loadOnlineExploredMap(userId: String) {
        if (userId.isBlank()) return
        val raw = prefs.getString("online_map_$userId", null) ?: return
        try {
            val root = JSONObject(raw)
            deserialize(root)
            mapVersion++
        } catch (_: Throwable) {
            // Ignorar caché corrupto sin afectar la entrada Online
        }
    }

    private fun clearAll() {
        for (lvl in LevelType.entries) {
            visitedByLevel[lvl]?.clear()
            markersByLevel[lvl]?.clear()
            structuresByLevel[lvl]?.clear()
            doorStatesByLevel[lvl]?.clear()
            lootedContainersByLevel[lvl]?.clear()
            dismantledPropsByLevel[lvl]?.clear()
            chalkMarksByLevel[lvl]?.clear()
            stickersByLevel[lvl]?.clear()
            strokesByLevel[lvl]?.clear()
        }
        annotationUndoStack.clear()
    }

    fun getTotalExploredCount(): Int = visitedByLevel.values.sumOf { it.size }

    fun isPropDismantled(level: LevelType, persistentId: String): Boolean {
        return dismantledPropsByLevel[level]?.contains(persistentId) == true
    }

    fun markPropDismantled(level: LevelType, persistentId: String) {
        dismantledPropsByLevel[level]?.add(persistentId)
        saveDirty = true
    }

    fun addChalkMark(level: LevelType, mark: ChalkMark) {
        val list = chalkMarksByLevel[level] ?: return
        synchronized(list) {
            if (list.any { it.id == mark.id }) return
            list.add(mark)
        }
        val gx = Chunk.worldToCellCoord(mark.x)
        val gz = Chunk.worldToCellCoord(mark.z)
        markersByLevel[level]?.let { mList ->
            synchronized(mList) {
                if (mList.none { it.id == mark.id }) {
                    mList.add(MapMarker(mark.id, level, gx, gz, MarkerKind.NOTE, "TIZA", false))
                }
            }
        }
        mapVersion++
        saveDirty = true
    }

    fun getChalkMarks(level: LevelType): List<ChalkMark> {
        val list = chalkMarksByLevel[level] ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun getSavedDoorOpen(level: LevelType, doorId: String): Boolean? {
        return doorStatesByLevel[level]?.get(doorId)
    }

    fun setDoorOpen(level: LevelType, doorId: String, isOpen: Boolean) {
        doorStatesByLevel[level]?.put(doorId, isOpen)
        scheduleSave(force = true)
    }

    fun getDoorStatesSnapshot(level: LevelType): Map<String, Boolean> {
        val map = doorStatesByLevel[level] ?: return emptyMap()
        return HashMap(map)
    }

    fun isContainerLooted(level: LevelType, containerId: String): Boolean {
        return lootedContainersByLevel[level]?.contains(containerId) == true
    }

    fun markContainerLooted(level: LevelType, containerId: String) {
        lootedContainersByLevel[level]?.add(containerId)
        scheduleSave(force = true)
    }

    fun getLootedContainersSnapshot(level: LevelType): List<String> {
        val set = lootedContainersByLevel[level] ?: return emptyList()
        synchronized(set) { return set.toList() }
    }

    fun insertRemoteStructure(record: PlacedStructureRecord): Boolean {
        val list = structuresByLevel[record.level] ?: return false
        val added = synchronized(list) {
            if (list.any { it.id == record.id }) {
                false
            } else {
                list.add(record)
                true
            }
        }
        if (added) {
            val gx = Chunk.worldToCellCoord(record.x)
            val gz = Chunk.worldToCellCoord(record.z)
            when (record.type) {
                PropType.STABLE_LAMP -> markersByLevel[record.level]?.let { mList ->
                    synchronized(mList) {
                        if (mList.none { it.id == record.id }) mList.add(MapMarker(record.id, record.level, gx, gz, MarkerKind.BASE, "REFUGIO", true))
                    }
                }
                PropType.MAP_BEACON -> markersByLevel[record.level]?.let { mList ->
                    synchronized(mList) {
                        if (mList.none { it.id == record.id }) mList.add(MapMarker(record.id, record.level, gx, gz, MarkerKind.BEACON, "BALIZA", true))
                    }
                }
                PropType.CRT_DESK -> markersByLevel[record.level]?.let { mList ->
                    synchronized(mList) {
                        if (mList.none { it.id == record.id }) mList.add(MapMarker(record.id, record.level, gx, gz, MarkerKind.BASE, "CRT", true))
                    }
                }
                PropType.COT_BED -> markersByLevel[record.level]?.let { mList ->
                    synchronized(mList) {
                        if (mList.none { it.id == record.id }) mList.add(MapMarker(record.id, record.level, gx, gz, MarkerKind.BASE, "CATRE", true))
                    }
                }
                else -> Unit
            }
            if (record.type == PropType.WALL_PANEL || record.type == PropType.DOOR_WALL) {
                val wt = if (record.type == PropType.DOOR_WALL) WallType.DOORWAY else WallType.SOLID
                updateMapWallForStructure(record.level, record.x, record.z, record.alongX, wt)
            }
            mapVersion++
            scheduleSave(force = true)
        }
        return added
    }

    fun revealAround(playerX: Float, playerZ: Float, level: LevelType, getCell: (Int, Int) -> ArchitectureCell?, radiusCells: Int = 3): Boolean {
        val pcx = Chunk.worldToCellCoord(playerX)
        val pcz = Chunk.worldToCellCoord(playerZ)
        val map = visitedByLevel[level] ?: return false
        var added = false
        for (dx in -radiusCells..radiusCells) {
            for (dz in -radiusCells..radiusCells) {
                val gx = pcx + dx
                val gz = pcz + dz
                val coord = CellCoord(gx, gz)
                if (map.containsKey(coord)) continue
                val cell = getCell(gx, gz) ?: continue
                val hasTransition = cell.north == WallType.GLITCH_PORTAL || cell.south == WallType.GLITCH_PORTAL ||
                    cell.east == WallType.GLITCH_PORTAL || cell.west == WallType.GLITCH_PORTAL ||
                    cell.north == WallType.ARMORED_EXIT || cell.south == WallType.ARMORED_EXIT ||
                    cell.east == WallType.ARMORED_EXIT || cell.west == WallType.ARMORED_EXIT
                val hasDoor = cell.hasDoorFrame ||
                    cell.north == WallType.DOORWAY || cell.south == WallType.DOORWAY ||
                    cell.east == WallType.DOORWAY || cell.west == WallType.DOORWAY
                map[coord] = ExploredCellSnapshot(
                    gx = gx,
                    gz = gz,
                    north = cell.north,
                    south = cell.south,
                    east = cell.east,
                    west = cell.west,
                    zoneType = cell.zoneType,
                    isDark = cell.isDarkZone,
                    hasTransition = hasTransition,
                    hasDoor = hasDoor,
                    hasSupply = cell.hasSupplyContainer
                )
                added = true
            }
        }
        if (added) {
            mapVersion++
            scheduleSave(force = false)
        }
        return added
    }

    fun getVisitedSnapshot(level: LevelType): List<ExploredCellSnapshot> {
        return visitedByLevel[level]?.values?.toList() ?: emptyList()
    }

    fun getMarkers(level: LevelType): List<MapMarker> {
        val list = markersByLevel[level] ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun addManualMarker(level: LevelType, gx: Int, gz: Int, kind: MarkerKind, label: String): MapMarker {
        val marker = MapMarker(
            id = UUID.randomUUID().toString().take(8),
            level = level,
            gx = gx,
            gz = gz,
            kind = kind,
            label = label,
            isPhysicalBeacon = false
        )
        markersByLevel[level]?.add(marker)
        mapVersion++
        scheduleSave(force = true)
        return marker
    }

    fun removeMarker(level: LevelType, markerId: String) {
        val list = markersByLevel[level] ?: return
        synchronized(list) {
            list.removeAll { it.id == markerId }
        }
        mapVersion++
        scheduleSave(force = true)
    }

    // --- Annotatable Map Stickers & Freehand Strokes ---

    fun getStickers(level: LevelType): List<MapSticker> {
        val list = stickersByLevel[level] ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun getStrokes(level: LevelType): List<MapStroke> {
        val list = strokesByLevel[level] ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun addSticker(
        level: LevelType,
        worldX: Float,
        worldZ: Float,
        iconType: StickerIconType,
        color: MapAnnotationColor,
        label: String? = null
    ): MapSticker {
        val cleanLabel = label?.trim()?.take(28)?.takeIf { it.isNotEmpty() }
        val sticker = MapSticker(
            id = UUID.randomUUID().toString().take(8),
            level = level,
            worldX = worldX,
            worldZ = worldZ,
            iconType = iconType,
            color = color,
            label = cleanLabel
        )
        stickersByLevel[level]?.add(sticker)
        synchronized(annotationUndoStack) {
            annotationUndoStack.add(MapUndoEntry(level, MapUndoKind.STICKER, sticker.id))
            if (annotationUndoStack.size > 60) {
                annotationUndoStack.removeAt(0)
            }
        }
        mapVersion++
        scheduleSave(force = true)
        return sticker
    }

    fun removeSticker(level: LevelType, stickerId: String): Boolean {
        val list = stickersByLevel[level] ?: return false
        val removed = synchronized(list) { list.removeAll { it.id == stickerId } }
        if (removed) {
            synchronized(annotationUndoStack) {
                annotationUndoStack.removeAll { it.level == level && it.kind == MapUndoKind.STICKER && it.id == stickerId }
            }
            mapVersion++
            scheduleSave(force = true)
        }
        return removed
    }

    fun addStroke(
        level: LevelType,
        color: MapAnnotationColor,
        strokeWidth: Float = 2.8f,
        points: List<WorldPoint>
    ): MapStroke? {
        if (points.size < 2) return null
        val stroke = MapStroke(
            id = UUID.randomUUID().toString().take(8),
            level = level,
            color = color,
            strokeWidth = strokeWidth.coerceIn(1.2f, 8.0f),
            points = points.toList()
        )
        strokesByLevel[level]?.add(stroke)
        synchronized(annotationUndoStack) {
            annotationUndoStack.add(MapUndoEntry(level, MapUndoKind.STROKE, stroke.id))
            if (annotationUndoStack.size > 60) {
                annotationUndoStack.removeAt(0)
            }
        }
        mapVersion++
        scheduleSave(force = true)
        return stroke
    }

    fun removeStroke(level: LevelType, strokeId: String): Boolean {
        val list = strokesByLevel[level] ?: return false
        val removed = synchronized(list) { list.removeAll { it.id == strokeId } }
        if (removed) {
            synchronized(annotationUndoStack) {
                annotationUndoStack.removeAll { it.level == level && it.kind == MapUndoKind.STROKE && it.id == strokeId }
            }
            mapVersion++
            scheduleSave(force = true)
        }
        return removed
    }

    fun canUndoAnnotation(level: LevelType): Boolean {
        synchronized(annotationUndoStack) {
            return annotationUndoStack.any { it.level == level }
        }
    }

    fun undoLastAnnotation(level: LevelType): Boolean {
        val entry = synchronized(annotationUndoStack) {
            val idx = annotationUndoStack.indexOfLast { it.level == level }
            if (idx >= 0) annotationUndoStack.removeAt(idx) else null
        } ?: return false

        val removed = when (entry.kind) {
            MapUndoKind.STICKER -> {
                val list = stickersByLevel[level]
                if (list != null) synchronized(list) { list.removeAll { it.id == entry.id } } else false
            }
            MapUndoKind.STROKE -> {
                val list = strokesByLevel[level]
                if (list != null) synchronized(list) { list.removeAll { it.id == entry.id } } else false
            }
        }
        if (removed) {
            mapVersion++
            scheduleSave(force = true)
        }
        return removed
    }

    fun getStructures(level: LevelType): List<PlacedStructureRecord> {
        val list = structuresByLevel[level] ?: return emptyList()
        synchronized(list) { return list.toList() }
    }

    fun getStructuresInChunk(level: LevelType, chunkX: Int, chunkZ: Int): List<PlacedStructureRecord> {
        val list = structuresByLevel[level] ?: return emptyList()
        synchronized(list) {
            return list.filter {
                Chunk.worldToChunkCoord(it.x) == chunkX && Chunk.worldToChunkCoord(it.z) == chunkZ
            }
        }
    }

    fun isNearSafeLamp(level: LevelType, x: Float, z: Float, radiusMeters: Float = 20.0f): Boolean {
        val rSq = radiusMeters * radiusMeters
        val list = structuresByLevel[level] ?: return false
        synchronized(list) {
            for (st in list) {
                if (st.type == PropType.STABLE_LAMP) {
                    val dx = st.x - x
                    val dz = st.z - z
                    if (dx * dx + dz * dz <= rSq) return true
                }
            }
        }
        return false
    }

    fun recordPlacedStructure(
        type: PropType,
        level: LevelType,
        x: Float,
        z: Float,
        alongX: Boolean,
        rotYDeg: Float = if (alongX) 0f else 90f
    ): PlacedStructureRecord {
        val record = PlacedStructureRecord(
            id = UUID.randomUUID().toString().take(10),
            level = level,
            type = type,
            x = x,
            z = z,
            alongX = alongX,
            rotYDeg = rotYDeg
        )
        structuresByLevel[level]?.add(record)
        val gx = Chunk.worldToCellCoord(x)
        val gz = Chunk.worldToCellCoord(z)
        if (type == PropType.STABLE_LAMP) {
            markersByLevel[level]?.add(MapMarker(record.id, level, gx, gz, MarkerKind.BASE, "REFUGIO", true))
        } else if (type == PropType.MAP_BEACON) {
            markersByLevel[level]?.add(MapMarker(record.id, level, gx, gz, MarkerKind.BEACON, "BALIZA", true))
        } else if (type == PropType.CRT_DESK) {
            markersByLevel[level]?.add(MapMarker(record.id, level, gx, gz, MarkerKind.BASE, "CRT", true))
        } else if (type == PropType.COT_BED) {
            markersByLevel[level]?.add(MapMarker(record.id, level, gx, gz, MarkerKind.BASE, "CATRE", true))
        } else if (type == PropType.DEATH_CRATE) {
            markersByLevel[level]?.add(MapMarker(record.id, level, gx, gz, MarkerKind.WARNING, "EQUIPO", true))
        }
        if (type == PropType.WALL_PANEL || type == PropType.DOOR_WALL) {
            updateMapWallForStructure(level, x, z, alongX, if (type == PropType.DOOR_WALL) WallType.DOORWAY else WallType.SOLID)
        }
        mapVersion++
        scheduleSave(force = true)
        return record
    }

    fun updateMapWallForStructure(level: LevelType, x: Float, z: Float, alongX: Boolean, wallType: WallType) {
        val map = visitedByLevel[level] ?: return
        val cs = Chunk.CELL_SIZE
        if (alongX) {
            val gx = Chunk.worldToCellCoord(x)
            val edgeZ = kotlin.math.round(z / cs).toInt()
            val northKey = CellCoord(gx, edgeZ - 1)
            val southKey = CellCoord(gx, edgeZ)
            map[northKey]?.let { map[northKey] = it.copy(south = wallType, hasDoor = it.hasDoor || wallType == WallType.DOORWAY) }
            map[southKey]?.let { map[southKey] = it.copy(north = wallType, hasDoor = it.hasDoor || wallType == WallType.DOORWAY) }
        } else {
            val edgeX = kotlin.math.round(x / cs).toInt()
            val gz = Chunk.worldToCellCoord(z)
            val westKey = CellCoord(edgeX - 1, gz)
            val eastKey = CellCoord(edgeX, gz)
            map[westKey]?.let { map[westKey] = it.copy(east = wallType, hasDoor = it.hasDoor || wallType == WallType.DOORWAY) }
            map[eastKey]?.let { map[eastKey] = it.copy(west = wallType, hasDoor = it.hasDoor || wallType == WallType.DOORWAY) }
        }
        mapVersion++
    }

    fun recordDeathCrate(
        level: LevelType,
        x: Float,
        z: Float,
        resources: Map<ResourceType, Int>,
        items: Map<ItemType, Int>
    ): PlacedStructureRecord {
        val rec = recordPlacedStructure(PropType.DEATH_CRATE, level, x, z, true)
        rec.storedResources.putAll(resources.filterValues { it > 0 })
        rec.storedItems.putAll(items.filterValues { it > 0 })
        scheduleSave(force = true)
        return rec
    }

    fun isNearBeacon(level: LevelType, x: Float, z: Float, radiusMeters: Float = 14f): Boolean {
        val rSq = radiusMeters * radiusMeters
        val list = structuresByLevel[level] ?: return false
        synchronized(list) {
            return list.any {
                (it.type == PropType.MAP_BEACON || it.type == PropType.STABLE_LAMP) &&
                    ((it.x - x) * (it.x - x) + (it.z - z) * (it.z - z) <= rSq)
            }
        }
    }

    fun removeStructure(level: LevelType, structureId: String) {
        val list = structuresByLevel[level]
        if (list != null) {
            synchronized(list) { list.removeAll { it.id == structureId } }
        }
        val mList = markersByLevel[level]
        if (mList != null) {
            synchronized(mList) { mList.removeAll { it.id == structureId && it.isPhysicalBeacon } }
        }
        mapVersion++
        scheduleSave(force = true)
    }

    fun getStorageRecord(level: LevelType, structureId: String): PlacedStructureRecord? {
        val list = structuresByLevel[level] ?: return null
        synchronized(list) { return list.firstOrNull { it.id == structureId } }
    }

    fun updateStorageContents(level: LevelType, structureId: String, contents: Map<ResourceType, Int>) {
        val rec = getStorageRecord(level, structureId) ?: return
        rec.storedResources.clear()
        rec.storedResources.putAll(contents.filterValues { it > 0 })
        scheduleSave(force = true)
    }

    fun updateStorageSlots(level: LevelType, structureId: String, slots: List<InventorySlot>) {
        val rec = getStorageRecord(level, structureId) ?: return
        rec.storedSlots.clear()
        for (i in 0 until STORAGE_CRATE_SLOTS) {
            rec.storedSlots.add(slots.getOrNull(i)?.copy(index = i) ?: InventorySlot(i, null))
        }
        scheduleSave(force = true)
    }

    fun flushSave() {
        if (saveDirty) {
            scheduleSave(force = true)
        }
    }

    private fun scheduleSave(force: Boolean) {
        saveDirty = true
        if (!force) return
        saveDirty = false
    }

    private fun prefKey(seed: Long): String = "seed_$seed"

    private fun serializeOnlineExplored(): JSONObject {
        val root = JSONObject()
        val levelsObj = JSONObject()
        for (lvl in LevelType.entries) {
            val lObj = JSONObject()
            val visitedArr = JSONArray()
            val visited = visitedByLevel[lvl]?.values
            if (visited != null) {
                for (c in visited) {
                    val arr = JSONArray()
                    arr.put(c.gx); arr.put(c.gz)
                    arr.put(c.north.ordinal); arr.put(c.south.ordinal); arr.put(c.east.ordinal); arr.put(c.west.ordinal)
                    arr.put(c.zoneType.ordinal)
                    arr.put(if (c.isDark) 1 else 0)
                    arr.put(if (c.hasTransition) 1 else 0)
                    arr.put(if (c.hasDoor) 1 else 0)
                    arr.put(if (c.hasSupply) 1 else 0)
                    visitedArr.put(arr)
                }
            }
            lObj.put("v", visitedArr)

            val markersArr = JSONArray()
            for (m in getMarkers(lvl)) {
                if (m.isPhysicalBeacon) continue
                val mo = JSONObject()
                mo.put("id", m.id); mo.put("gx", m.gx); mo.put("gz", m.gz)
                mo.put("k", m.kind.ordinal); mo.put("l", m.label); mo.put("b", false)
                markersArr.put(mo)
            }
            lObj.put("m", markersArr)

            val chalkArr = JSONArray()
            for (cm in getChalkMarks(lvl)) {
                val co = JSONObject()
                co.put("id", cm.id); co.put("x", cm.x.toDouble()); co.put("y", cm.y.toDouble())
                co.put("z", cm.z.toDouble()); co.put("yaw", cm.yawRad.toDouble()); co.put("w", cm.onWall)
                chalkArr.put(co)
            }
            lObj.put("cm", chalkArr)

            val stickersArr = JSONArray()
            for (st in getStickers(lvl)) {
                val so = JSONObject()
                so.put("id", st.id)
                so.put("x", ((st.worldX * 100f).roundToInt() / 100.0))
                so.put("z", ((st.worldZ * 100f).roundToInt() / 100.0))
                so.put("ic", st.iconType.name)
                so.put("c", st.color.name)
                if (!st.label.isNullOrBlank()) {
                    so.put("l", st.label)
                }
                stickersArr.put(so)
            }
            lObj.put("st", stickersArr)

            val strokesArr = JSONArray()
            for (sk in getStrokes(lvl)) {
                if (sk.points.size < 2) continue
                val ko = JSONObject()
                ko.put("id", sk.id)
                ko.put("c", sk.color.name)
                ko.put("w", ((sk.strokeWidth * 10f).roundToInt() / 10.0))
                val ptsArr = JSONArray()
                for (pt in sk.points) {
                    ptsArr.put((pt.x * 100f).roundToInt() / 100.0)
                    ptsArr.put((pt.z * 100f).roundToInt() / 100.0)
                }
                ko.put("p", ptsArr)
                strokesArr.put(ko)
            }
            lObj.put("sk", strokesArr)

            levelsObj.put(lvl.id.toString(), lObj)
        }
        root.put("levels", levelsObj)
        return root
    }

    private fun serialize(): JSONObject {
        val root = JSONObject()
        val levelsObj = JSONObject()
        for (lvl in LevelType.entries) {
            val lObj = JSONObject()
            val visitedArr = JSONArray()
            val visited = visitedByLevel[lvl]?.values
            if (visited != null) {
                for (c in visited) {
                    val arr = JSONArray()
                    arr.put(c.gx); arr.put(c.gz)
                    arr.put(c.north.ordinal); arr.put(c.south.ordinal); arr.put(c.east.ordinal); arr.put(c.west.ordinal)
                    arr.put(c.zoneType.ordinal)
                    arr.put(if (c.isDark) 1 else 0)
                    arr.put(if (c.hasTransition) 1 else 0)
                    arr.put(if (c.hasDoor) 1 else 0)
                    arr.put(if (c.hasSupply) 1 else 0)
                    visitedArr.put(arr)
                }
            }
            lObj.put("v", visitedArr)

            val markersArr = JSONArray()
            for (m in getMarkers(lvl)) {
                val mo = JSONObject()
                mo.put("id", m.id); mo.put("gx", m.gx); mo.put("gz", m.gz)
                mo.put("k", m.kind.ordinal); mo.put("l", m.label); mo.put("b", m.isPhysicalBeacon)
                markersArr.put(mo)
            }
            lObj.put("m", markersArr)

            val structsArr = JSONArray()
            for (s in getStructures(lvl)) {
                val so = JSONObject()
                so.put("id", s.id); so.put("t", s.type.name)
                so.put("x", s.x.toDouble()); so.put("z", s.z.toDouble()); so.put("ax", s.alongX)
                so.put("rot", s.rotYDeg.toDouble())
                if (s.storedResources.isNotEmpty()) {
                    val rObj = JSONObject()
                    for ((res, amt) in s.storedResources) {
                        rObj.put(res.name, amt)
                    }
                    so.put("r", rObj)
                }
                if (s.storedItems.isNotEmpty()) {
                    val iObj = JSONObject()
                    for ((it, amt) in s.storedItems) {
                        iObj.put(it.name, amt)
                    }
                    so.put("i", iObj)
                }
                if (s.storedSlots.any { it.item != null }) {
                    val slArr = JSONArray()
                    for (slot in s.storedSlots) {
                        val st = slot.item ?: continue
                        val slo = JSONObject()
                        slo.put("i", slot.index); slo.put("t", st.type.name); slo.put("c", st.count)
                        slArr.put(slo)
                    }
                    so.put("sl", slArr)
                }
                structsArr.put(so)
            }
            lObj.put("s", structsArr)

            val doorObj = JSONObject()
            doorStatesByLevel[lvl]?.forEach { (id, open) ->
                doorObj.put(id, if (open) 1 else 0)
            }
            lObj.put("ds", doorObj)

            val lootedArr = JSONArray()
            val looted = lootedContainersByLevel[lvl]
            if (looted != null) {
                synchronized(looted) {
                    for (cid in looted) lootedArr.put(cid)
                }
            }
            lObj.put("lc", lootedArr)

            val dismArr = JSONArray()
            val dism = dismantledPropsByLevel[lvl]
            if (dism != null) {
                synchronized(dism) {
                    for (pid in dism) dismArr.put(pid)
                }
            }
            lObj.put("dp", dismArr)

            val chalkArr = JSONArray()
            for (cm in getChalkMarks(lvl)) {
                val co = JSONObject()
                co.put("id", cm.id); co.put("x", cm.x.toDouble()); co.put("y", cm.y.toDouble())
                co.put("z", cm.z.toDouble()); co.put("yaw", cm.yawRad.toDouble()); co.put("w", cm.onWall)
                chalkArr.put(co)
            }
            lObj.put("cm", chalkArr)

            val stickersArr = JSONArray()
            for (st in getStickers(lvl)) {
                val so = JSONObject()
                so.put("id", st.id)
                so.put("x", ((st.worldX * 100f).roundToInt() / 100.0))
                so.put("z", ((st.worldZ * 100f).roundToInt() / 100.0))
                so.put("ic", st.iconType.name)
                so.put("c", st.color.name)
                if (!st.label.isNullOrBlank()) {
                    so.put("l", st.label)
                }
                stickersArr.put(so)
            }
            lObj.put("st", stickersArr)

            val strokesArr = JSONArray()
            for (sk in getStrokes(lvl)) {
                if (sk.points.size < 2) continue
                val ko = JSONObject()
                ko.put("id", sk.id)
                ko.put("c", sk.color.name)
                ko.put("w", ((sk.strokeWidth * 10f).roundToInt() / 10.0))
                val ptsArr = JSONArray()
                for (pt in sk.points) {
                    ptsArr.put((pt.x * 100f).roundToInt() / 100.0)
                    ptsArr.put((pt.z * 100f).roundToInt() / 100.0)
                }
                ko.put("p", ptsArr)
                strokesArr.put(ko)
            }
            lObj.put("sk", strokesArr)

            levelsObj.put(lvl.id.toString(), lObj)
        }
        root.put("levels", levelsObj)
        return root
    }

    private fun deserialize(root: JSONObject) {
        val levelsObj = root.optJSONObject("levels") ?: return
        for (lvl in LevelType.entries) {
            val lObj = levelsObj.optJSONObject(lvl.id.toString()) ?: continue
            val vArr = lObj.optJSONArray("v")
            if (vArr != null) {
                val map = visitedByLevel[lvl]!!
                for (i in 0 until vArr.length()) {
                    val arr = vArr.optJSONArray(i) ?: continue
                    if (arr.length() < 9) continue
                    val gx = arr.getInt(0)
                    val gz = arr.getInt(1)
                    map[CellCoord(gx, gz)] = ExploredCellSnapshot(
                        gx = gx, gz = gz,
                        north = WallType.entries.getOrElse(arr.getInt(2)) { WallType.OPEN },
                        south = WallType.entries.getOrElse(arr.getInt(3)) { WallType.OPEN },
                        east = WallType.entries.getOrElse(arr.getInt(4)) { WallType.OPEN },
                        west = WallType.entries.getOrElse(arr.getInt(5)) { WallType.OPEN },
                        zoneType = ZoneType.entries.getOrElse(arr.getInt(6)) { ZoneType.LIMINAL },
                        isDark = arr.getInt(7) == 1,
                        hasTransition = arr.getInt(8) == 1,
                        hasDoor = arr.length() >= 10 && arr.getInt(9) == 1,
                        hasSupply = arr.length() >= 11 && arr.getInt(10) == 1
                    )
                }
            }
            val mArr = lObj.optJSONArray("m")
            if (mArr != null) {
                val list = markersByLevel[lvl]!!
                for (i in 0 until mArr.length()) {
                    val mo = mArr.optJSONObject(i) ?: continue
                    list.add(
                        MapMarker(
                            id = mo.optString("id", UUID.randomUUID().toString().take(8)),
                            level = lvl,
                            gx = mo.getInt("gx"),
                            gz = mo.getInt("gz"),
                            kind = MarkerKind.entries.getOrElse(mo.optInt("k", 1)) { MarkerKind.BEACON },
                            label = mo.optString("l", "MARCA"),
                            isPhysicalBeacon = mo.optBoolean("b", false)
                        )
                    )
                }
            }
            val sArr = lObj.optJSONArray("s")
            if (sArr != null) {
                val list = structuresByLevel[lvl]!!
                for (i in 0 until sArr.length()) {
                    val so = sArr.optJSONObject(i) ?: continue
                    val typeName = so.optString("t")
                    val type = runCatching { PropType.valueOf(typeName) }.getOrNull() ?: continue
                    val stored = EnumMap<ResourceType, Int>(ResourceType::class.java)
                    val rObj = so.optJSONObject("r")
                    if (rObj != null) {
                        val keys = rObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val res = runCatching { ResourceType.valueOf(k) }.getOrNull() ?: continue
                            val amt = rObj.optInt(k, 0)
                            if (amt > 0) stored[res] = amt
                        }
                    }
                    val storedItems = EnumMap<ItemType, Int>(ItemType::class.java)
                    val iObj = so.optJSONObject("i")
                    if (iObj != null) {
                        val keys = iObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val it = runCatching { ItemType.valueOf(k) }.getOrNull() ?: continue
                            val amt = iObj.optInt(k, 0)
                            if (amt > 0) storedItems[it] = amt
                        }
                    }
                    val storedSlots = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
                    val slArr = so.optJSONArray("sl")
                    if (slArr != null) {
                        for (k in 0 until slArr.length()) {
                            val slo = slArr.optJSONObject(k) ?: continue
                            val idx = slo.optInt("i", -1)
                            if (idx !in 0 until STORAGE_CRATE_SLOTS) continue
                            val itType = runCatching { ItemType.valueOf(slo.optString("t")) }.getOrNull() ?: continue
                            val cnt = slo.optInt("c", 0).coerceIn(1, itType.maxStack)
                            storedSlots[idx] = InventorySlot(idx, ItemStack(itType, cnt, itType.maxStack))
                        }
                    }
                    val alongX = so.optBoolean("ax", true)
                    list.add(
                        PlacedStructureRecord(
                            id = so.optString("id", UUID.randomUUID().toString().take(10)),
                            level = lvl,
                            type = type,
                            x = so.getDouble("x").toFloat(),
                            z = so.getDouble("z").toFloat(),
                            alongX = alongX,
                            rotYDeg = so.optDouble("rot", if (alongX) 0.0 else 90.0).toFloat(),
                            storedResources = stored,
                            storedItems = storedItems,
                            storedSlots = storedSlots
                        )
                    )
                }
            }
            val doorObj = lObj.optJSONObject("ds")
            if (doorObj != null) {
                val dMap = doorStatesByLevel[lvl]!!
                val keys = doorObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    dMap[k] = doorObj.optInt(k, 0) == 1
                }
            }
            val lcArr = lObj.optJSONArray("lc")
            if (lcArr != null) {
                val set = lootedContainersByLevel[lvl]!!
                for (i in 0 until lcArr.length()) {
                    val id = lcArr.optString(i)
                    if (id.isNotBlank()) set.add(id)
                }
            }
            val dpArr = lObj.optJSONArray("dp")
            if (dpArr != null) {
                val set = dismantledPropsByLevel[lvl]!!
                for (i in 0 until dpArr.length()) {
                    val id = dpArr.optString(i)
                    if (id.isNotBlank()) set.add(id)
                }
            }
            val cmArr = lObj.optJSONArray("cm")
            if (cmArr != null) {
                val list = chalkMarksByLevel[lvl]!!
                for (i in 0 until cmArr.length()) {
                    val co = cmArr.optJSONObject(i) ?: continue
                    list.add(
                        ChalkMark(
                            id = co.optString("id", UUID.randomUUID().toString().take(8)),
                            x = co.optDouble("x", 0.0).toFloat(),
                            y = co.optDouble("y", 0.05).toFloat(),
                            z = co.optDouble("z", 0.0).toFloat(),
                            yawRad = co.optDouble("yaw", 0.0).toFloat(),
                            onWall = co.optBoolean("w", false)
                        )
                    )
                }
            }
            val stArr = lObj.optJSONArray("st")
            if (stArr != null) {
                val list = stickersByLevel[lvl]!!
                for (i in 0 until stArr.length()) {
                    val so = stArr.optJSONObject(i) ?: continue
                    val icon = runCatching { StickerIconType.valueOf(so.optString("ic")) }.getOrNull()
                        ?: StickerIconType.BASE
                    val color = runCatching { MapAnnotationColor.valueOf(so.optString("c")) }.getOrNull()
                        ?: MapAnnotationColor.YELLOW
                    val rawLabel = so.optString("l", "").trim().take(28)
                    list.add(
                        MapSticker(
                            id = so.optString("id", UUID.randomUUID().toString().take(8)),
                            level = lvl,
                            worldX = so.optDouble("x", 0.0).toFloat(),
                            worldZ = so.optDouble("z", 0.0).toFloat(),
                            iconType = icon,
                            color = color,
                            label = rawLabel.ifEmpty { null }
                        )
                    )
                }
            }
            val skArr = lObj.optJSONArray("sk")
            if (skArr != null) {
                val list = strokesByLevel[lvl]!!
                for (i in 0 until skArr.length()) {
                    val ko = skArr.optJSONObject(i) ?: continue
                    val color = runCatching { MapAnnotationColor.valueOf(ko.optString("c")) }.getOrNull()
                        ?: MapAnnotationColor.CYAN
                    val ptsArr = ko.optJSONArray("p") ?: continue
                    val pts = ArrayList<WorldPoint>(ptsArr.length() / 2)
                    var idx = 0
                    while (idx + 1 < ptsArr.length()) {
                        pts.add(
                            WorldPoint(
                                x = ptsArr.optDouble(idx, 0.0).toFloat(),
                                z = ptsArr.optDouble(idx + 1, 0.0).toFloat()
                            )
                        )
                        idx += 2
                    }
                    if (pts.size >= 2) {
                        list.add(
                            MapStroke(
                                id = ko.optString("id", UUID.randomUUID().toString().take(8)),
                                level = lvl,
                                color = color,
                                strokeWidth = ko.optDouble("w", 2.8).toFloat().coerceIn(1.2f, 8.0f),
                                points = pts
                            )
                        )
                    }
                }
            }
        }
    }
}
