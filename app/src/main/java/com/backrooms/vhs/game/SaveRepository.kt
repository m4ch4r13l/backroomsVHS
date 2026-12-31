package com.backrooms.vhs.game

import android.content.Context
import com.backrooms.vhs.world.LevelType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SaveSlotMeta(
    val id: String,
    val label: String,
    val seed: Long,
    val levelId: Int,
    val updatedAtMs: Long,
    val playTimeSec: Int,
    val exploredCount: Int,
    val creativeMode: Boolean,
    val exitChunkDistance: Int = 100
)

data class PlayerSaveSnapshot(
    val x: Float,
    val z: Float,
    val yawRad: Float,
    val pitchRad: Float,
    val health: Float,
    val sanity: Float,
    val battery: Float,
    val stamina: Float,
    val flashlightOn: Boolean,
    val isCrouching: Boolean,
    val inventory: InventoryState,
    val selectedHotbarIndex: Int,
    val respawnX: Float? = null,
    val respawnZ: Float? = null
)

data class SaveSlotData(
    val meta: SaveSlotMeta,
    val player: PlayerSaveSnapshot?,
    val worldStateJson: JSONObject?
)

/**
 * Dynamic multi-slot JSON save repository (schemaVersion = 3).
 * Gracefully migrates v2 saves by translating old ItemType names and stripping removed MAT/ELC/SUM slots.
 */
class SaveRepository(context: Context) {
    private val savesDir = File(context.filesDir, "saves").apply { mkdirs() }
    private val indexFile = File(savesDir, "index.json")

    @Synchronized
    fun listSlots(): List<SaveSlotMeta> {
        val raw = readIndex() ?: return emptyList()
        if (raw.optInt("schemaVersion", 1) < MIN_MIGRATABLE_SCHEMA) {
            purgeLegacySaves()
            return emptyList()
        }
        val arr = raw.optJSONArray("slots") ?: return emptyList()
        val out = ArrayList<SaveSlotMeta>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                SaveSlotMeta(
                    id = o.optString("id"),
                    label = o.optString("label", "Expedición"),
                    seed = o.optLong("seed", 199807L),
                    levelId = o.optInt("levelId", 0),
                    updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                    playTimeSec = o.optInt("playTimeSec", 0),
                    exploredCount = o.optInt("exploredCount", 0),
                    creativeMode = o.optBoolean("creativeMode", false),
                    exitChunkDistance = o.optInt("exitChunkDistance", 100).coerceIn(1, 200)
                )
            )
        }
        return out.sortedByDescending { it.updatedAtMs }
    }

    @Synchronized
    fun getLastActiveSlotId(): String? = readIndex()
        ?.takeIf { it.optInt("schemaVersion", 1) >= MIN_MIGRATABLE_SCHEMA }
        ?.optString("lastActiveId")
        ?.takeIf { it.isNotBlank() }

    @Synchronized
    fun createSlot(
        label: String,
        seed: Long,
        creativeMode: Boolean,
        exitChunkDistance: Int = 100
    ): SaveSlotMeta {
        val cleanId = UUID.randomUUID().toString().replace("-", "").take(12)
        val meta = SaveSlotMeta(
            id = cleanId,
            label = label.ifBlank { "Partida #$seed" },
            seed = seed,
            levelId = LevelType.LEVEL_0.id,
            updatedAtMs = System.currentTimeMillis(),
            playTimeSec = 0,
            exploredCount = 0,
            creativeMode = creativeMode,
            exitChunkDistance = exitChunkDistance.coerceIn(1, 200)
        )
        val slots = listSlots().toMutableList().apply { add(0, meta) }
        writeIndex(slots, cleanId)
        return meta
    }

    @Synchronized
    fun deleteSlot(slotId: String) {
        val file = slotFile(slotId)
        if (file.exists()) file.delete()
        val remaining = listSlots().filter { it.id != slotId }
        val last = getLastActiveSlotId()?.takeIf { id -> remaining.any { it.id == id } } ?: remaining.firstOrNull()?.id
        writeIndex(remaining, last)
    }

    @Synchronized
    fun saveSlot(data: SaveSlotData) {
        val json = JSONObject()
        json.put("schemaVersion", SCHEMA_VERSION)
        json.put("meta", metaToJson(data.meta))
        data.player?.let { json.put("player", playerToJson(it)) }
        data.worldStateJson?.let { json.put("world", it) }
        atomicWrite(slotFile(data.meta.id), json.toString())

        val slots = listSlots().filter { it.id != data.meta.id }.toMutableList()
        slots.add(0, data.meta)
        writeIndex(slots, data.meta.id)
    }

    @Synchronized
    fun loadSlot(slotId: String): SaveSlotData? {
        val file = slotFile(slotId)
        val metaFromIndex = listSlots().firstOrNull { it.id == slotId }
        if (!file.exists()) {
            return metaFromIndex?.let { SaveSlotData(it, null, null) }
        }
        return try {
            val obj = JSONObject(file.readText())
            if (obj.optInt("schemaVersion", 1) < MIN_MIGRATABLE_SCHEMA) {
                file.delete()
                return metaFromIndex?.let { SaveSlotData(it, null, null) }
            }
            val metaObj = obj.optJSONObject("meta")
            val meta = if (metaObj != null) {
                SaveSlotMeta(
                    id = metaObj.optString("id", slotId),
                    label = metaObj.optString("label", metaFromIndex?.label ?: "Expedición"),
                    seed = metaObj.optLong("seed", metaFromIndex?.seed ?: 199807L),
                    levelId = metaObj.optInt("levelId", 0),
                    updatedAtMs = metaObj.optLong("updatedAtMs", System.currentTimeMillis()),
                    playTimeSec = metaObj.optInt("playTimeSec", 0),
                    exploredCount = metaObj.optInt("exploredCount", 0),
                    creativeMode = metaObj.optBoolean("creativeMode", false),
                    exitChunkDistance = metaObj.optInt(
                        "exitChunkDistance",
                        metaFromIndex?.exitChunkDistance ?: 100
                    ).coerceIn(1, 200)
                )
            } else {
                metaFromIndex ?: return null
            }
            val player = obj.optJSONObject("player")?.let { jsonToPlayer(it) }
            val world = obj.optJSONObject("world")
            SaveSlotData(meta, player, world)
        } catch (_: Throwable) {
            metaFromIndex?.let { SaveSlotData(it, null, null) }
        }
    }

    @Synchronized
    fun setLastActiveSlot(slotId: String) {
        markSlotAccessed(slotId)
    }

    @Synchronized
    fun markSlotAccessed(slotId: String): SaveSlotMeta? {
        val now = System.currentTimeMillis()
        val current = listSlots()
        val target = current.firstOrNull { it.id == slotId } ?: return null
        val updated = target.copy(updatedAtMs = now)
        val reordered = current.filter { it.id != slotId }.toMutableList()
        reordered.add(0, updated)
        writeIndex(reordered, slotId)
        return updated
    }

    private fun purgeLegacySaves() {
        savesDir.listFiles()?.forEach { f ->
            if (f.name.startsWith("slot_") && f.name.endsWith(".json")) f.delete()
        }
        writeIndex(emptyList(), null)
    }

    private fun slotFile(id: String): File = File(savesDir, "slot_$id.json")

    private fun readIndex(): JSONObject? {
        if (!indexFile.exists()) return null
        return try {
            JSONObject(indexFile.readText())
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeIndex(slots: List<SaveSlotMeta>, lastActiveId: String?) {
        val obj = JSONObject()
        obj.put("schemaVersion", SCHEMA_VERSION)
        if (lastActiveId != null) obj.put("lastActiveId", lastActiveId)
        val arr = JSONArray()
        for (s in slots) arr.put(metaToJson(s))
        obj.put("slots", arr)
        atomicWrite(indexFile, obj.toString())
    }

    private fun metaToJson(m: SaveSlotMeta): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("label", m.label)
        put("seed", m.seed)
        put("levelId", m.levelId)
        put("updatedAtMs", m.updatedAtMs)
        put("playTimeSec", m.playTimeSec)
        put("exploredCount", m.exploredCount)
        put("creativeMode", m.creativeMode)
        put("exitChunkDistance", m.exitChunkDistance)
    }

    private fun playerToJson(p: PlayerSaveSnapshot): JSONObject = JSONObject().apply {
        put("x", p.x.toDouble())
        put("z", p.z.toDouble())
        put("yaw", p.yawRad.toDouble())
        put("pitch", p.pitchRad.toDouble())
        put("health", p.health.toDouble())
        put("sanity", p.sanity.toDouble())
        put("battery", p.battery.toDouble())
        put("stamina", p.stamina.toDouble())
        put("flashOn", p.flashlightOn)
        put("crouch", p.isCrouching)
        put("hotbar", p.selectedHotbarIndex)
        put("hasInitRun", p.inventory.hasInitializedRun)
        if (p.respawnX != null && p.respawnZ != null) {
            put("respawnX", p.respawnX.toDouble())
            put("respawnZ", p.respawnZ.toDouble())
        }
        val slotsArr = JSONArray()
        for (s in p.inventory.slots) {
            val st = s.item ?: continue
            val so = JSONObject()
            so.put("i", s.index)
            so.put("t", st.type.id)
            so.put("c", st.count)
            if (st.batteryPct != null) {
                so.put("b", st.batteryPct.toDouble())
            }
            slotsArr.put(so)
        }
        put("slots", slotsArr)
        put("crowbar", p.inventory.hasCrowbar)
        put("vhsFound", JSONArray(p.inventory.vhsTapesFound.toList()))
        put("vhsPlayed", JSONArray(p.inventory.vhsTapesPlayed.toList()))
    }

    private fun jsonToPlayer(o: JSONObject): PlayerSaveSnapshot {
        var slots = InventoryState.emptySlotList(TOTAL_PLAYER_SLOTS).toMutableList()
        val sArr = o.optJSONArray("slots")
        if (sArr != null) {
            for (k in 0 until sArr.length()) {
                val so = sArr.optJSONObject(k) ?: continue
                val idx = so.optInt("i", -1)
                if (idx !in 0 until TOTAL_PLAYER_SLOTS) continue
                val type = ItemType.fromIdOrLegacy(so.optString("t")) ?: continue
                val count = so.optInt("c", 0).coerceIn(1, type.maxStack)
                val bat = when {
                    so.has("b") && !so.isNull("b") -> so.optDouble("b", 100.0).toFloat().coerceIn(0f, 100f)
                    type == ItemType.FLASHLIGHT -> o.optDouble("battery", 100.0).toFloat().coerceIn(0f, 100f)
                    else -> null
                }
                slots[idx] = InventorySlot(idx, ItemStack(type, count, type.maxStack, batteryPct = bat))
            }
        }
        // Migrate legacy hasCrowbar flag into an actual CROWBAR item slot if missing
        if (o.optBoolean("crowbar", false) && slots.none { it.item?.type == ItemType.CROWBAR }) {
            slots = SlotOps.insertStackFirst(slots, ItemType.CROWBAR, 1, preferBackpack = false).toMutableList()
        }
        val found = mutableSetOf<Int>()
        o.optJSONArray("vhsFound")?.let { arr ->
            for (i in 0 until arr.length()) found.add(arr.optInt(i))
        }
        val played = mutableSetOf<Int>()
        o.optJSONArray("vhsPlayed")?.let { arr ->
            for (i in 0 until arr.length()) played.add(arr.optInt(i))
        }
        val selHotbar = o.optInt("hotbar", 0).coerceIn(0, HOTBAR_SLOT_COUNT - 1)
        val hasInit = o.optBoolean("hasInitRun", true)
        return PlayerSaveSnapshot(
            x = o.optDouble("x", 20.0).toFloat(),
            z = o.optDouble("z", 20.0).toFloat(),
            yawRad = o.optDouble("yaw", 0.0).toFloat(),
            pitchRad = o.optDouble("pitch", 0.0).toFloat(),
            health = o.optDouble("health", 100.0).toFloat(),
            sanity = o.optDouble("sanity", 100.0).toFloat(),
            battery = o.optDouble("battery", 100.0).toFloat(),
            stamina = o.optDouble("stamina", 100.0).toFloat(),
            flashlightOn = o.optBoolean("flashOn", false),
            isCrouching = o.optBoolean("crouch", false),
            inventory = InventoryState(
                slots = slots,
                selectedHotbarIndex = selHotbar,
                hasInitializedRun = hasInit,
                vhsTapesFound = found,
                vhsTapesPlayed = played
            ),
            selectedHotbarIndex = selHotbar,
            respawnX = if (o.has("respawnX")) o.optDouble("respawnX").toFloat() else null,
            respawnZ = if (o.has("respawnZ")) o.optDouble("respawnZ").toFloat() else null
        )
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(savesDir, "${target.name}.tmp")
        tmp.writeText(content)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    companion object {
        const val MIN_MIGRATABLE_SCHEMA = 2
        const val SCHEMA_VERSION = 3
    }
}
