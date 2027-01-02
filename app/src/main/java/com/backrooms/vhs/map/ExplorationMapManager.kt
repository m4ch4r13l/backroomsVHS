package com.backrooms.vhs.map

import android.content.Context
import com.backrooms.vhs.game.CORPSE_BACKPACK_SLOTS
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemStack
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.NoteSanitizer
import com.backrooms.vhs.game.STORAGE_CRATE_SLOTS
import com.backrooms.vhs.game.SlotOps
import com.backrooms.vhs.game.WorldNote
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
    val storedSlots: MutableList<InventorySlot> = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
)

data class CorpseRecord(
    val id: String,
    val level: LevelType,
    val floor: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawRad: Float,
    val backpackX: Float,
    val backpackZ: Float,
    val slots: MutableList<InventorySlot>,
    val createdAtMs: Long,
    val expiresAtMs: Long
) {
    fun remainingMs(nowMs: Long = System.currentTimeMillis()): Long = (expiresAtMs - nowMs).coerceAtLeast(0L)
    fun isEmpty(): Boolean = slots.none { it.item != null }
}

data class WorldDropRecord(
    val id: String,
    val level: LevelType,
    val floor: Int,
    val x: Float,
    val z: Float,
    val itemType: ItemType,
    val count: Int,
    val batteryPct: Float? = null
)

/**
 * Manages the 2D Fog-of-War exploration map, manual & physical beacons,
 * player-built base structures, player corpses + 5-min TTL backpacks,
 * 3D world dropped items, interactive door states, and looted containers.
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
    private val corpsesByLevel = EnumMap<LevelType, MutableList<CorpseRecord>>(LevelType::class.java)
    private val worldDropsByLevel = EnumMap<LevelType, MutableList<WorldDropRecord>>(LevelType::class.java)
    private val doorStatesByLevel = EnumMap<LevelType, ConcurrentHashMap<String, Boolean>>(LevelType::class.java)
    private val lootedContainersByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val openedContainersByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val inspectedEmptyContainersByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val worldContainerSlotsByLevel = EnumMap<LevelType, ConcurrentHashMap<String, MutableList<InventorySlot>>>(LevelType::class.java)
    private val dismantledPropsByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val chalkMarksByLevel = EnumMap<LevelType, MutableList<ChalkMark>>(LevelType::class.java)
    private val worldNotesByLevel = EnumMap<LevelType, MutableList<WorldNote>>(LevelType::class.java)
    private val discoveredNoteIdsByLevel = EnumMap<LevelType, MutableSet<String>>(LevelType::class.java)
    private val stickersByLevel = EnumMap<LevelType, MutableList<MapSticker>>(LevelType::class.java)
    private val strokesByLevel = EnumMap<LevelType, MutableList<MapStroke>>(LevelType::class.java)
    private val annotationUndoStack = Collections.synchronizedList(ArrayList<MapUndoEntry>())

    @Volatile
    var mapVersion: Int = 0
        private set

    private var saveDirty = false

    init {
        for (lvl in LevelType.entries) {
            visitedByLevel[lvl] = ConcurrentHashMap()
            markersByLevel[lvl] = Collections.synchronizedList(ArrayList())
            structuresByLevel[lvl] = Collections.synchronizedList(ArrayList())
            corpsesByLevel[lvl] = Collections.synchronizedList(ArrayList())
            worldDropsByLevel[lvl] = Collections.synchronizedList(ArrayList())
            doorStatesByLevel[lvl] = ConcurrentHashMap()
            lootedContainersByLevel[lvl] = Collections.synchronizedSet(HashSet())
            openedContainersByLevel[lvl] = Collections.synchronizedSet(HashSet())
            inspectedEmptyContainersByLevel[lvl] = Collections.synchronizedSet(HashSet())
            worldContainerSlotsByLevel[lvl] = ConcurrentHashMap()
            dismantledPropsByLevel[lvl] = Collections.synchronizedSet(HashSet())
            chalkMarksByLevel[lvl] = Collections.synchronizedList(ArrayList())
            worldNotesByLevel[lvl] = Collections.synchronizedList(ArrayList())
            discoveredNoteIdsByLevel[lvl] = Collections.synchronizedSet(HashSet())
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
            // Ignore corrupt cache
        }
    }

    private fun clearAll() {
        for (lvl in LevelType.entries) {
            visitedByLevel[lvl]?.clear()
            markersByLevel[lvl]?.clear()
            structuresByLevel[lvl]?.clear()
            corpsesByLevel[lvl]?.clear()
            worldDropsByLevel[lvl]?.clear()
            doorStatesByLevel[lvl]?.clear()
            lootedContainersByLevel[lvl]?.clear()
            openedContainersByLevel[lvl]?.clear()
            inspectedEmptyContainersByLevel[lvl]?.clear()
            worldContainerSlotsByLevel[lvl]?.clear()
            dismantledPropsByLevel[lvl]?.clear()
            chalkMarksByLevel[lvl]?.clear()
            worldNotesByLevel[lvl]?.clear()
            discoveredNoteIdsByLevel[lvl]?.clear()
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
        val kind = com.backrooms.vhs.game.ChalkStickerKind.fromId(mark.stickerId)
        val mapKind = when (kind) {
            com.backrooms.vhs.game.ChalkStickerKind.ALERT,
            com.backrooms.vhs.game.ChalkStickerKind.CROSS -> MarkerKind.WARNING
            com.backrooms.vhs.game.ChalkStickerKind.REFUGE -> MarkerKind.BASE
            com.backrooms.vhs.game.ChalkStickerKind.EXIT -> MarkerKind.BEACON
            else -> MarkerKind.NOTE
        }
        val markerLabel = when {
            mark.text.isNotBlank() -> mark.text.trim().take(18)
            else -> "${kind.shortBadge} ${kind.label.uppercase()}"
        }
        markersByLevel[level]?.let { mList ->
            synchronized(mList) {
                if (mList.none { it.id == mark.id }) {
                    mList.add(MapMarker(mark.id, level, gx, gz, mapKind, markerLabel, false))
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

    // --- 3D World Notes (Player-written + Discovered Lore markers) ---

    fun pruneExpiredPlayerNotes(nowMs: Long = System.currentTimeMillis()): Int {
        var removed = 0
        for (lvl in LevelType.entries) {
            val list = worldNotesByLevel[lvl] ?: continue
            val expiredIds = synchronized(list) {
                val due = list.filter { !it.isLore && it.createdAt > 0L && (nowMs - it.createdAt) >= NoteSanitizer.PLAYER_NOTE_TTL_MS }
                if (due.isNotEmpty()) {
                    list.removeAll { it in due }
                }
                due.map { it.id }
            }
            if (expiredIds.isNotEmpty()) {
                removed += expiredIds.size
                markersByLevel[lvl]?.let { mList ->
                    synchronized(mList) { mList.removeAll { it.id in expiredIds } }
                }
            }
        }
        if (removed > 0) {
            mapVersion++
            scheduleSave(force = true)
        }
        return removed
    }

    /**
     * Adds a player or synced note. Enforces the 7-day TTL and max 8 player notes per chunk.
     * Returns false if the chunk cap was reached.
     */
    fun addWorldNote(
        level: LevelType,
        note: WorldNote,
        enforceChunkCap: Boolean = true,
        addAutoMapMarker: Boolean = false
    ): Boolean {
        val list = worldNotesByLevel[level] ?: return false
        val nowMs = System.currentTimeMillis()
        if (!note.isLore && note.createdAt > 0L && (nowMs - note.createdAt) >= NoteSanitizer.PLAYER_NOTE_TTL_MS) {
            return false
        }
        val cx = Chunk.worldToChunkCoord(note.x)
        val cz = Chunk.worldToChunkCoord(note.z)
        synchronized(list) {
            list.removeAll { !it.isLore && it.createdAt > 0L && (nowMs - it.createdAt) >= NoteSanitizer.PLAYER_NOTE_TTL_MS }
            if (list.any { it.id == note.id }) return true
            if (enforceChunkCap && !note.isLore) {
                val chunkCount = list.count {
                    !it.isLore &&
                        it.floor == note.floor &&
                        Chunk.worldToChunkCoord(it.x) == cx &&
                        Chunk.worldToChunkCoord(it.z) == cz
                }
                if (chunkCount >= NoteSanitizer.MAX_PLAYER_NOTES_PER_CHUNK) {
                    return false
                }
            }
            list.add(note)
        }
        if (addAutoMapMarker) {
            markNoteDiscovered(level, note)
        }
        mapVersion++
        saveDirty = true
        return true
    }

    /**
     * Removes a player-placed note (`isLore == false`). Lore notes are immutable and cannot be removed.
     */
    fun removeWorldNote(level: LevelType, noteId: String): WorldNote? {
        val list = worldNotesByLevel[level] ?: return null
        val removed = synchronized(list) {
            val found = list.firstOrNull { it.id == noteId && !it.isLore } ?: return@synchronized null
            list.remove(found)
            found
        } ?: return null
        markersByLevel[level]?.let { mList ->
            synchronized(mList) { mList.removeAll { it.id == noteId } }
        }
        discoveredNoteIdsByLevel[level]?.remove(noteId)
        mapVersion++
        saveDirty = true
        return removed
    }

    fun getWorldNotes(level: LevelType): List<WorldNote> {
        val list = worldNotesByLevel[level] ?: return emptyList()
        val nowMs = System.currentTimeMillis()
        synchronized(list) {
            return list.filter { it.isLore || it.createdAt <= 0L || (nowMs - it.createdAt) < NoteSanitizer.PLAYER_NOTE_TTL_MS }
        }
    }

    /**
     * Discovery-gated Auto-Map marker for a note: never spoils unvisited lore notes or NPC trails,
     * only adds a subtle NOTE marker once the player approaches or reads it.
     */
    fun markNoteDiscovered(level: LevelType, note: WorldNote): Boolean {
        val set = discoveredNoteIdsByLevel[level] ?: return false
        val added = synchronized(set) { set.add(note.id) }
        if (!added) return false
        val gx = Chunk.worldToCellCoord(note.x)
        val gz = Chunk.worldToCellCoord(note.z)
        val label = if (note.isLore) "NOTA" else (note.authorTag.take(10).ifBlank { "NOTA" })
        markersByLevel[level]?.let { mList ->
            synchronized(mList) {
                if (mList.none { it.id == note.id }) {
                    mList.add(MapMarker(note.id, level, gx, gz, MarkerKind.NOTE, label, false))
                }
            }
        }
        mapVersion++
        saveDirty = true
        return true
    }

    /**
     * Discovery-gated Auto-Map marker for procedural TrailEvent chalk marks:
     * only records subtle icon when the player physically sees/approaches the mark.
     */
    fun markProceduralTrailDiscovered(level: LevelType, mark: ChalkMark): Boolean {
        val set = discoveredNoteIdsByLevel[level] ?: return false
        val added = synchronized(set) { set.add(mark.id) }
        if (!added) return false
        val gx = Chunk.worldToCellCoord(mark.x)
        val gz = Chunk.worldToCellCoord(mark.z)
        val kind = com.backrooms.vhs.game.ChalkStickerKind.fromId(mark.stickerId)
        val mapKind = when (kind) {
            com.backrooms.vhs.game.ChalkStickerKind.ALERT,
            com.backrooms.vhs.game.ChalkStickerKind.CROSS -> MarkerKind.WARNING
            com.backrooms.vhs.game.ChalkStickerKind.REFUGE -> MarkerKind.BASE
            com.backrooms.vhs.game.ChalkStickerKind.EXIT -> MarkerKind.BEACON
            else -> MarkerKind.NOTE
        }
        markersByLevel[level]?.let { mList ->
            synchronized(mList) {
                if (mList.none { it.id == mark.id }) {
                    mList.add(MapMarker(mark.id, level, gx, gz, mapKind, kind.shortBadge, false))
                }
            }
        }
        mapVersion++
        saveDirty = true
        return true
    }

    fun getOrInitWorldContainerSlots(
        level: LevelType,
        containerId: String,
        initialItems: List<ItemStack>
    ): List<InventorySlot> {
        val wcMap = worldContainerSlotsByLevel[level] ?: return InventoryState.emptySlotList(STORAGE_CRATE_SLOTS)
        wcMap[containerId]?.let { return it.toList() }
        if (isContainerLooted(level, containerId)) {
            return InventoryState.emptySlotList(STORAGE_CRATE_SLOTS)
        }
        val normalized = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
        var slotIdx = 0
        for (st in initialItems) {
            if (slotIdx >= STORAGE_CRATE_SLOTS) break
            normalized[slotIdx] = InventorySlot(slotIdx, st)
            slotIdx++
        }
        wcMap[containerId] = normalized
        return normalized.toList()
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

    fun isContainerOpened(level: LevelType, containerId: String): Boolean {
        return openedContainersByLevel[level]?.contains(containerId) == true ||
            lootedContainersByLevel[level]?.contains(containerId) == true ||
            inspectedEmptyContainersByLevel[level]?.contains(containerId) == true
    }

    fun isContainerInspectedEmpty(level: LevelType, containerId: String): Boolean {
        return inspectedEmptyContainersByLevel[level]?.contains(containerId) == true
    }

    fun markContainerOpened(level: LevelType, containerId: String) {
        openedContainersByLevel[level]?.add(containerId)
        scheduleSave(force = true)
    }

    fun setContainerOpenedState(level: LevelType, containerId: String, isOpened: Boolean) {
        val set = openedContainersByLevel[level] ?: return
        if (isOpened) set.add(containerId) else set.remove(containerId)
        scheduleSave(force = true)
    }

    fun markContainerInspectedEmpty(level: LevelType, containerId: String) {
        inspectedEmptyContainersByLevel[level]?.add(containerId)
        openedContainersByLevel[level]?.add(containerId)
        lootedContainersByLevel[level]?.add(containerId)
        scheduleSave(force = true)
    }

    fun markContainerLooted(level: LevelType, containerId: String) {
        openedContainersByLevel[level]?.add(containerId)
        lootedContainersByLevel[level]?.add(containerId)
        scheduleSave(force = true)
    }

    fun setContainerLootedState(level: LevelType, containerId: String, isEmpty: Boolean) {
        val set = lootedContainersByLevel[level] ?: return
        openedContainersByLevel[level]?.add(containerId)
        if (isEmpty) {
            set.add(containerId)
        } else {
            set.remove(containerId)
            inspectedEmptyContainersByLevel[level]?.remove(containerId)
        }
        scheduleSave(force = true)
    }

    fun setContainerVisualState(level: LevelType, containerId: String, state: Int) {
        when (state) {
            0 -> {
                openedContainersByLevel[level]?.remove(containerId)
                lootedContainersByLevel[level]?.remove(containerId)
                inspectedEmptyContainersByLevel[level]?.remove(containerId)
            }
            1 -> {
                openedContainersByLevel[level]?.add(containerId)
                lootedContainersByLevel[level]?.remove(containerId)
                inspectedEmptyContainersByLevel[level]?.remove(containerId)
            }
            else -> {
                openedContainersByLevel[level]?.add(containerId)
                lootedContainersByLevel[level]?.add(containerId)
            }
        }
        scheduleSave(force = true)
    }

    fun getWorldContainerSlots(level: LevelType, containerId: String): List<InventorySlot>? {
        return worldContainerSlotsByLevel[level]?.get(containerId)?.toList()
    }

    fun setWorldContainerSlots(level: LevelType, containerId: String, slots: List<InventorySlot>) {
        val normalized = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
        for (i in 0 until STORAGE_CRATE_SLOTS) {
            normalized[i] = slots.getOrNull(i)?.copy(index = i) ?: InventorySlot(i, null)
        }
        worldContainerSlotsByLevel[level]?.put(containerId, normalized)
        val isEmpty = normalized.none { it.item != null }
        openedContainersByLevel[level]?.add(containerId)
        val set = lootedContainersByLevel[level]
        if (isEmpty) {
            set?.add(containerId)
        } else {
            set?.remove(containerId)
            inspectedEmptyContainersByLevel[level]?.remove(containerId)
        }
        scheduleSave(force = true)
    }

    fun getLootedContainersSnapshot(level: LevelType): List<String> {
        val set = lootedContainersByLevel[level] ?: return emptyList()
        synchronized(set) { return set.toList() }
    }

    fun getOpenedContainersSnapshot(level: LevelType): List<String> {
        val set = openedContainersByLevel[level] ?: return emptyList()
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
            if (annotationUndoStack.size > 60) annotationUndoStack.removeAt(0)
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
            if (annotationUndoStack.size > 60) annotationUndoStack.removeAt(0)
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
        synchronized(annotationUndoStack) { return annotationUndoStack.any { it.level == level } }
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

    // --- Player Structures ---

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

    fun isNearCraftingTable(level: LevelType, x: Float, z: Float, radiusMeters: Float = 3.8f): Boolean {
        val rSq = radiusMeters * radiusMeters
        val list = structuresByLevel[level] ?: return false
        synchronized(list) {
            for (st in list) {
                if (st.type == PropType.CRAFTING_BENCH) {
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

    // --- Death Corpses + Interactable Backpacks (5-minute TTL) ---

    fun recordCorpse(
        level: LevelType,
        floor: Int,
        x: Float,
        y: Float,
        z: Float,
        yawRad: Float,
        backpackX: Float,
        backpackZ: Float,
        slots: List<InventorySlot>,
        customId: String? = null,
        createdAtMs: Long = System.currentTimeMillis(),
        expiresAtMs: Long = createdAtMs + CORPSE_TTL_MS
    ): CorpseRecord {
        val normalized = InventoryState.emptySlotList(CORPSE_BACKPACK_SLOTS).toMutableList()
        for (i in 0 until CORPSE_BACKPACK_SLOTS) {
            normalized[i] = slots.getOrNull(i)?.copy(index = i) ?: InventorySlot(i, null)
        }
        val rec = CorpseRecord(
            id = customId ?: "corpse_${UUID.randomUUID().toString().take(8)}",
            level = level,
            floor = floor,
            x = x,
            y = y,
            z = z,
            yawRad = yawRad,
            backpackX = backpackX,
            backpackZ = backpackZ,
            slots = normalized,
            createdAtMs = createdAtMs,
            expiresAtMs = expiresAtMs
        )
        val list = corpsesByLevel[level]
        if (list != null) {
            synchronized(list) {
                list.removeAll { it.id == rec.id }
                list.add(rec)
            }
        }
        val gx = Chunk.worldToCellCoord(backpackX)
        val gz = Chunk.worldToCellCoord(backpackZ)
        markersByLevel[level]?.let { mList ->
            synchronized(mList) {
                mList.removeAll { it.id == rec.id }
                mList.add(MapMarker(rec.id, level, gx, gz, MarkerKind.WARNING, "MOCHILA", true))
            }
        }
        mapVersion++
        scheduleSave(force = true)
        return rec
    }

    fun getCorpses(level: LevelType, floor: Int? = null): List<CorpseRecord> {
        val list = corpsesByLevel[level] ?: return emptyList()
        synchronized(list) {
            return if (floor == null) list.toList() else list.filter { it.floor == floor }
        }
    }

    fun getCorpsesInChunk(level: LevelType, floor: Int, chunkX: Int, chunkZ: Int): List<CorpseRecord> {
        val list = corpsesByLevel[level] ?: return emptyList()
        synchronized(list) {
            return list.filter {
                it.floor == floor &&
                    Chunk.worldToChunkCoord(it.backpackX) == chunkX &&
                    Chunk.worldToChunkCoord(it.backpackZ) == chunkZ
            }
        }
    }

    fun getCorpse(level: LevelType, corpseId: String): CorpseRecord? {
        val list = corpsesByLevel[level] ?: return null
        synchronized(list) { return list.firstOrNull { it.id == corpseId } }
    }

    /**
     * Updates corpse backpack slots. Returns true if the backpack became empty and was removed.
     */
    fun updateCorpseSlots(level: LevelType, corpseId: String, slots: List<InventorySlot>): Boolean {
        val rec = getCorpse(level, corpseId) ?: return false
        rec.slots.clear()
        for (i in 0 until CORPSE_BACKPACK_SLOTS) {
            rec.slots.add(slots.getOrNull(i)?.copy(index = i) ?: InventorySlot(i, null))
        }
        if (rec.isEmpty()) {
            removeCorpse(level, corpseId)
            return true
        }
        scheduleSave(force = true)
        return false
    }

    fun removeCorpse(level: LevelType, corpseId: String) {
        corpsesByLevel[level]?.let { list ->
            synchronized(list) { list.removeAll { it.id == corpseId } }
        }
        markersByLevel[level]?.let { mList ->
            synchronized(mList) { mList.removeAll { it.id == corpseId } }
        }
        mapVersion++
        scheduleSave(force = true)
    }

    /**
     * Removes any corpse + backpack older than 5 minutes (expiresAtMs <= nowMs) to free resources.
     * Returns list of (level, corpseId) removed so ChunkManager can remove the 3D backpack props.
     */
    fun pruneExpiredCorpses(nowMs: Long = System.currentTimeMillis()): List<Pair<LevelType, String>> {
        val expired = ArrayList<Pair<LevelType, String>>()
        for (lvl in LevelType.entries) {
            val list = corpsesByLevel[lvl] ?: continue
            val ids = synchronized(list) {
                val due = list.filter { it.expiresAtMs <= nowMs || it.isEmpty() }
                if (due.isNotEmpty()) {
                    list.removeAll { it.expiresAtMs <= nowMs || it.isEmpty() }
                }
                due.map { it.id }
            }
            if (ids.isNotEmpty()) {
                markersByLevel[lvl]?.let { mList ->
                    synchronized(mList) { mList.removeAll { it.id in ids } }
                }
                for (id in ids) expired.add(lvl to id)
            }
        }
        if (expired.isNotEmpty()) {
            mapVersion++
            scheduleSave(force = true)
        }
        return expired
    }

    // --- 3D Dropped World Items (SOLTAR) ---

    fun recordWorldDrop(
        level: LevelType,
        floor: Int,
        x: Float,
        z: Float,
        itemType: ItemType,
        count: Int,
        batteryPct: Float? = null,
        customId: String? = null
    ): WorldDropRecord {
        val rec = WorldDropRecord(
            id = customId ?: "drop_${UUID.randomUUID().toString().take(8)}",
            level = level,
            floor = floor,
            x = x,
            z = z,
            itemType = itemType,
            count = count.coerceIn(1, itemType.maxStack),
            batteryPct = if (itemType == ItemType.FLASHLIGHT) (batteryPct ?: 100f).coerceIn(0f, 100f) else null
        )
        worldDropsByLevel[level]?.let { list ->
            synchronized(list) {
                list.removeAll { it.id == rec.id }
                list.add(rec)
            }
        }
        scheduleSave(force = true)
        return rec
    }

    fun getWorldDropsInChunk(level: LevelType, floor: Int, chunkX: Int, chunkZ: Int): List<WorldDropRecord> {
        val list = worldDropsByLevel[level] ?: return emptyList()
        synchronized(list) {
            return list.filter {
                it.floor == floor &&
                    Chunk.worldToChunkCoord(it.x) == chunkX &&
                    Chunk.worldToChunkCoord(it.z) == chunkZ
            }
        }
    }

    fun removeWorldDrop(level: LevelType, dropId: String) {
        worldDropsByLevel[level]?.let { list ->
            synchronized(list) { list.removeAll { it.id == dropId } }
        }
        scheduleSave(force = true)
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
                co.put("f", cm.floor)
                co.put("nx", cm.nx.toDouble()); co.put("ny", cm.ny.toDouble()); co.put("nz", cm.nz.toDouble())
                co.put("rot", cm.rotDeg.toDouble())
                co.put("sid", cm.stickerId); co.put("col", cm.colorId)
                if (cm.text.isNotBlank()) co.put("txt", cm.text)
                if (cm.alpha < 0.93f) co.put("a", cm.alpha.toDouble())
                chalkArr.put(co)
            }
            lObj.put("cm", chalkArr)

            val dnotesArr = JSONArray()
            discoveredNoteIdsByLevel[lvl]?.let { dset ->
                synchronized(dset) { for (id in dset) dnotesArr.put(id) }
            }
            lObj.put("dnotes", dnotesArr)

            val stickersArr = JSONArray()
            for (st in getStickers(lvl)) {
                val so = JSONObject()
                so.put("id", st.id)
                so.put("x", ((st.worldX * 100f).roundToInt() / 100.0))
                so.put("z", ((st.worldZ * 100f).roundToInt() / 100.0))
                so.put("ic", st.iconType.name)
                so.put("c", st.color.name)
                if (!st.label.isNullOrBlank()) so.put("l", st.label)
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
        val nowMs = System.currentTimeMillis()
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
                if (s.storedSlots.any { it.item != null }) {
                    val slArr = JSONArray()
                    for (slot in s.storedSlots) {
                        val st = slot.item ?: continue
                        val slo = JSONObject()
                        slo.put("i", slot.index); slo.put("t", st.type.id); slo.put("c", st.count)
                        if (st.batteryPct != null) slo.put("b", st.batteryPct.toDouble())
                        slArr.put(slo)
                    }
                    so.put("sl", slArr)
                }
                structsArr.put(so)
            }
            lObj.put("s", structsArr)

            val corpsesArr = JSONArray()
            for (c in getCorpses(lvl)) {
                if (c.expiresAtMs <= nowMs || c.isEmpty()) continue
                val co = JSONObject()
                co.put("id", c.id)
                co.put("f", c.floor)
                co.put("x", c.x.toDouble()); co.put("y", c.y.toDouble()); co.put("z", c.z.toDouble())
                co.put("yaw", c.yawRad.toDouble())
                co.put("bx", c.backpackX.toDouble()); co.put("bz", c.backpackZ.toDouble())
                co.put("cat", c.createdAtMs); co.put("exp", c.expiresAtMs)
                co.put("sl", SlotOps.slotsToJsonArray(c.slots))
                corpsesArr.put(co)
            }
            lObj.put("corpses", corpsesArr)

            val dropsArr = JSONArray()
            worldDropsByLevel[lvl]?.let { list ->
                synchronized(list) {
                    for (d in list) {
                        val dob = JSONObject()
                        dob.put("id", d.id)
                        dob.put("f", d.floor)
                        dob.put("x", d.x.toDouble()); dob.put("z", d.z.toDouble())
                        dob.put("t", d.itemType.id)
                        dob.put("c", d.count)
                        if (d.batteryPct != null) dob.put("b", d.batteryPct.toDouble())
                        dropsArr.put(dob)
                    }
                }
            }
            lObj.put("drops", dropsArr)

            val doorObj = JSONObject()
            doorStatesByLevel[lvl]?.forEach { (id, open) ->
                doorObj.put(id, if (open) 1 else 0)
            }
            lObj.put("ds", doorObj)

            val lootedArr = JSONArray()
            lootedContainersByLevel[lvl]?.let { looted ->
                synchronized(looted) { for (cid in looted) lootedArr.put(cid) }
            }
            lObj.put("lc", lootedArr)

            val openedArr = JSONArray()
            openedContainersByLevel[lvl]?.let { opened ->
                synchronized(opened) { for (cid in opened) openedArr.put(cid) }
            }
            lObj.put("oc", openedArr)

            val iecArr = JSONArray()
            inspectedEmptyContainersByLevel[lvl]?.let { iec ->
                synchronized(iec) { for (cid in iec) iecArr.put(cid) }
            }
            lObj.put("iec", iecArr)

            val wcObj = JSONObject()
            worldContainerSlotsByLevel[lvl]?.forEach { (cid, slotList) ->
                val sArr = JSONArray()
                for (slot in slotList) {
                    val st = slot.item ?: continue
                    val so = JSONObject()
                    so.put("i", slot.index)
                    so.put("t", st.type.id)
                    so.put("c", st.count)
                    if (st.batteryPct != null) so.put("b", st.batteryPct.toDouble())
                    sArr.put(so)
                }
                wcObj.put(cid, sArr)
            }
            lObj.put("wc", wcObj)

            val dismArr = JSONArray()
            dismantledPropsByLevel[lvl]?.let { dism ->
                synchronized(dism) { for (pid in dism) dismArr.put(pid) }
            }
            lObj.put("dp", dismArr)

            val chalkArr = JSONArray()
            for (cm in getChalkMarks(lvl)) {
                val co = JSONObject()
                co.put("id", cm.id); co.put("x", cm.x.toDouble()); co.put("y", cm.y.toDouble())
                co.put("z", cm.z.toDouble()); co.put("yaw", cm.yawRad.toDouble()); co.put("w", cm.onWall)
                co.put("f", cm.floor)
                co.put("nx", cm.nx.toDouble()); co.put("ny", cm.ny.toDouble()); co.put("nz", cm.nz.toDouble())
                co.put("rot", cm.rotDeg.toDouble())
                co.put("sid", cm.stickerId); co.put("col", cm.colorId)
                if (cm.text.isNotBlank()) co.put("txt", cm.text)
                if (cm.alpha < 0.93f) co.put("a", cm.alpha.toDouble())
                chalkArr.put(co)
            }
            lObj.put("cm", chalkArr)

            val notesArr = JSONArray()
            for (n in getWorldNotes(lvl)) {
                val no = JSONObject()
                no.put("id", n.id)
                no.put("f", n.floor)
                no.put("x", n.x.toDouble()); no.put("y", n.y.toDouble()); no.put("z", n.z.toDouble())
                no.put("nx", n.nx.toDouble()); no.put("ny", n.ny.toDouble()); no.put("nz", n.nz.toDouble())
                no.put("rot", n.rotDeg.toDouble())
                no.put("txt", n.text)
                if (n.authorTag.isNotBlank()) no.put("au", n.authorTag)
                no.put("lore", n.isLore)
                no.put("cat", n.createdAt)
                notesArr.put(no)
            }
            lObj.put("notes", notesArr)

            val dnotesArr = JSONArray()
            discoveredNoteIdsByLevel[lvl]?.let { dset ->
                synchronized(dset) { for (id in dset) dnotesArr.put(id) }
            }
            lObj.put("dnotes", dnotesArr)

            val stickersArr = JSONArray()
            for (st in getStickers(lvl)) {
                val so = JSONObject()
                so.put("id", st.id)
                so.put("x", ((st.worldX * 100f).roundToInt() / 100.0))
                so.put("z", ((st.worldZ * 100f).roundToInt() / 100.0))
                so.put("ic", st.iconType.name)
                so.put("c", st.color.name)
                if (!st.label.isNullOrBlank()) so.put("l", st.label)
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
        val nowMs = System.currentTimeMillis()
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
                    if (typeName == "DEATH_CRATE") continue // purge legacy death crates
                    val type = runCatching { PropType.valueOf(typeName) }.getOrNull() ?: continue
                    val storedSlots = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
                    val slArr = so.optJSONArray("sl")
                    if (slArr != null) {
                        for (k in 0 until slArr.length()) {
                            val slo = slArr.optJSONObject(k) ?: continue
                            val idx = slo.optInt("i", -1)
                            if (idx !in 0 until STORAGE_CRATE_SLOTS) continue
                            val itType = ItemType.fromIdOrLegacy(slo.optString("t")) ?: continue
                            val cnt = slo.optInt("c", 0).coerceIn(1, itType.maxStack)
                            val bat = if (slo.has("b") && !slo.isNull("b")) {
                                slo.optDouble("b", 100.0).toFloat().coerceIn(0f, 100f)
                            } else if (itType == ItemType.FLASHLIGHT) 100f else null
                            storedSlots[idx] = InventorySlot(idx, ItemStack(itType, cnt, itType.maxStack, batteryPct = bat))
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
                            storedSlots = storedSlots
                        )
                    )
                }
            }
            val cArr = lObj.optJSONArray("corpses")
            if (cArr != null) {
                val list = corpsesByLevel[lvl]!!
                for (i in 0 until cArr.length()) {
                    val co = cArr.optJSONObject(i) ?: continue
                    val exp = co.optLong("exp", 0L)
                    if (exp <= nowMs) continue
                    val sl = SlotOps.slotsFromJsonArray(co.optJSONArray("sl"), CORPSE_BACKPACK_SLOTS).toMutableList()
                    if (sl.none { it.item != null }) continue
                    list.add(
                        CorpseRecord(
                            id = co.optString("id", "corpse_${UUID.randomUUID().toString().take(8)}"),
                            level = lvl,
                            floor = co.optInt("f", 0),
                            x = co.optDouble("x", 0.0).toFloat(),
                            y = co.optDouble("y", 0.0).toFloat(),
                            z = co.optDouble("z", 0.0).toFloat(),
                            yawRad = co.optDouble("yaw", 0.0).toFloat(),
                            backpackX = co.optDouble("bx", co.optDouble("x", 0.0)).toFloat(),
                            backpackZ = co.optDouble("bz", co.optDouble("z", 0.0)).toFloat(),
                            slots = sl,
                            createdAtMs = co.optLong("cat", nowMs),
                            expiresAtMs = exp
                        )
                    )
                }
            }
            val dArr = lObj.optJSONArray("drops")
            if (dArr != null) {
                val list = worldDropsByLevel[lvl]!!
                for (i in 0 until dArr.length()) {
                    val dob = dArr.optJSONObject(i) ?: continue
                    val itType = ItemType.fromIdOrLegacy(dob.optString("t")) ?: continue
                    val cnt = dob.optInt("c", 1).coerceIn(1, itType.maxStack)
                    val bat = if (dob.has("b") && !dob.isNull("b")) {
                        dob.optDouble("b", 100.0).toFloat().coerceIn(0f, 100f)
                    } else if (itType == ItemType.FLASHLIGHT) 100f else null
                    list.add(
                        WorldDropRecord(
                            id = dob.optString("id", "drop_${UUID.randomUUID().toString().take(8)}"),
                            level = lvl,
                            floor = dob.optInt("f", 0),
                            x = dob.optDouble("x", 0.0).toFloat(),
                            z = dob.optDouble("z", 0.0).toFloat(),
                            itemType = itType,
                            count = cnt,
                            batteryPct = bat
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
            val ocArr = lObj.optJSONArray("oc")
            if (ocArr != null) {
                val set = openedContainersByLevel[lvl]!!
                for (i in 0 until ocArr.length()) {
                    val id = ocArr.optString(i)
                    if (id.isNotBlank()) set.add(id)
                }
            }
            val iecArr = lObj.optJSONArray("iec")
            if (iecArr != null) {
                val set = inspectedEmptyContainersByLevel[lvl]!!
                for (i in 0 until iecArr.length()) {
                    val id = iecArr.optString(i)
                    if (id.isNotBlank()) set.add(id)
                }
            }
            val wcObj = lObj.optJSONObject("wc")
            if (wcObj != null) {
                val wcMap = worldContainerSlotsByLevel[lvl]!!
                val keys = wcObj.keys()
                while (keys.hasNext()) {
                    val cid = keys.next()
                    val sArr = wcObj.optJSONArray(cid) ?: continue
                    val loaded = InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
                    for (j in 0 until sArr.length()) {
                        val so = sArr.optJSONObject(j) ?: continue
                        val idx = so.optInt("i", -1)
                        if (idx !in 0 until STORAGE_CRATE_SLOTS) continue
                        val itType = ItemType.fromIdOrLegacy(so.optString("t", "")) ?: continue
                        val cnt = so.optInt("c", 0).coerceIn(1, itType.maxStack)
                        val bat = when {
                            so.has("b") && !so.isNull("b") -> so.optDouble("b", 100.0).toFloat().coerceIn(0f, 100f)
                            itType == ItemType.FLASHLIGHT || itType == ItemType.EXTINGUISHER -> 100f
                            else -> null
                        }
                        loaded[idx] = InventorySlot(idx, ItemStack(itType, cnt, itType.maxStack, batteryPct = bat))
                    }
                    wcMap[cid] = loaded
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
                    val onWall = co.optBoolean("w", false)
                    val yaw = co.optDouble("yaw", 0.0).toFloat()
                    val nx = if (co.has("nx")) co.optDouble("nx", 0.0).toFloat() else if (onWall) kotlin.math.sin(yaw) else 0f
                    val ny = if (co.has("ny")) co.optDouble("ny", if (onWall) 0.0 else 1.0).toFloat() else if (onWall) 0f else 1f
                    val nz = if (co.has("nz")) co.optDouble("nz", 0.0).toFloat() else if (onWall) kotlin.math.cos(yaw) else 0f
                    list.add(
                        ChalkMark(
                            id = co.optString("id", UUID.randomUUID().toString().take(8)),
                            x = co.optDouble("x", 0.0).toFloat(),
                            y = co.optDouble("y", 0.05).toFloat(),
                            z = co.optDouble("z", 0.0).toFloat(),
                            yawRad = yaw,
                            onWall = onWall,
                            floor = co.optInt("f", 0),
                            nx = nx,
                            ny = ny,
                            nz = nz,
                            rotDeg = co.optDouble("rot", Math.toDegrees(yaw.toDouble())).toFloat(),
                            stickerId = co.optString("sid", com.backrooms.vhs.game.ChalkStickerKind.ARROW.id),
                            colorId = co.optString("col", com.backrooms.vhs.game.ChalkColorKind.YELLOW.id),
                            text = co.optString("txt", "").take(22),
                            alpha = co.optDouble("a", 0.94).toFloat().coerceIn(0.15f, 1.0f)
                        )
                    )
                }
            }
            val notesArr = lObj.optJSONArray("notes")
            if (notesArr != null) {
                val list = worldNotesByLevel[lvl]!!
                for (i in 0 until notesArr.length()) {
                    val no = notesArr.optJSONObject(i) ?: continue
                    val isLore = no.optBoolean("lore", false)
                    val cat = no.optLong("cat", nowMs)
                    if (!isLore && cat > 0L && (nowMs - cat) >= NoteSanitizer.PLAYER_NOTE_TTL_MS) continue
                    val txt = NoteSanitizer.sanitize(no.optString("txt", ""))
                    if (txt.isBlank()) continue
                    list.add(
                        WorldNote(
                            id = no.optString("id", "note_${UUID.randomUUID().toString().take(8)}"),
                            levelId = lvl.id,
                            floor = no.optInt("f", 0),
                            x = no.optDouble("x", 0.0).toFloat(),
                            y = no.optDouble("y", 0.02).toFloat(),
                            z = no.optDouble("z", 0.0).toFloat(),
                            nx = no.optDouble("nx", 0.0).toFloat(),
                            ny = no.optDouble("ny", 1.0).toFloat(),
                            nz = no.optDouble("nz", 0.0).toFloat(),
                            rotDeg = no.optDouble("rot", 0.0).toFloat(),
                            text = txt,
                            authorTag = no.optString("au", "").take(20),
                            isLore = isLore,
                            createdAt = cat
                        )
                    )
                }
            }
            val dnotesArr = lObj.optJSONArray("dnotes")
            if (dnotesArr != null) {
                val set = discoveredNoteIdsByLevel[lvl]!!
                for (i in 0 until dnotesArr.length()) {
                    val id = dnotesArr.optString(i)
                    if (id.isNotBlank()) set.add(id)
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

    companion object {
        const val CORPSE_TTL_MS = 300_000L // 5 minutes
    }
}
