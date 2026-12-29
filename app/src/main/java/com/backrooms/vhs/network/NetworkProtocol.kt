package com.backrooms.vhs.network

import com.backrooms.vhs.game.EntityBehavior
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Shared protocol used identically over LAN (TCP+UDP) and future Online relays.
 *
 * Reliable channel (TCP, newline-delimited JSON):
 *   JOIN, WELCOME_SNAPSHOT, PLAYER_JOINED, PLAYER_LEFT, DOOR_TOGGLE,
 *   STRUCTURE_PLACE, STRUCTURE_REMOVE, CONTAINER_LOOT, PLAYER_DAMAGE,
 *   LEVEL_CHANGE, RADIO_CHANNEL, HOST_CLOSING, JOIN_REJECTED
 *
 * Fast unreliable channel (UDP, compact binary header + payload):
 *   PLAYER_POSE (1), ENTITY_STATE (2), VOICE_FRAME (3)
 */
object NetworkProtocol {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_TCP_PORT = 49321
    const val DEFAULT_UDP_PORT = 49322
    const val NSD_SERVICE_TYPE = "_backroomsvhs._tcp."

    const val UDP_TYPE_PLAYER_POSE: Byte = 1
    const val UDP_TYPE_ENTITY_STATE: Byte = 2
    const val UDP_TYPE_VOICE_FRAME: Byte = 3

    // Compact room code encoding/decoding for IPv4 + port (e.g. "B4K-1A2B-C3D4-C0A9")
    fun encodeRoomCode(ipv4: String, port: Int): String {
        val parts = ipv4.split('.')
        if (parts.size != 4) return "$ipv4:$port"
        val nums = parts.mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (nums.size != 4) return "$ipv4:$port"
        val ipHex = nums.joinToString("") { "%02X".format(it) }
        val portHex = "%04X".format(port and 0xFFFF)
        return "${ipHex.substring(0, 4)}-${ipHex.substring(4, 8)}-$portHex"
    }

    fun decodeAddressOrRoomCode(raw: String, defaultPort: Int = DEFAULT_TCP_PORT): Pair<String, Int>? {
        val clean = raw.trim().uppercase()
        if (clean.isEmpty()) return null

        // Format 1: IPv4:port or bare IPv4
        if (clean.contains('.')) {
            val hostPart = clean.substringBefore(':').trim()
            val portPart = if (clean.contains(':')) clean.substringAfter(':').trim().toIntOrNull() else defaultPort
            if (hostPart.isBlank() || portPart == null || portPart !in 1..65535) return null
            return hostPart.lowercase() to portPart
        }

        // Format 2: Hex room code XXXX-XXXX-PPPP (or XXXX-XXXX)
        val hex = clean.replace("-", "").replace(" ", "")
        if (hex.length == 12 && hex.all { it in '0'..'9' || it in 'A'..'F' }) {
            val b0 = hex.substring(0, 2).toInt(16)
            val b1 = hex.substring(2, 4).toInt(16)
            val b2 = hex.substring(4, 6).toInt(16)
            val b3 = hex.substring(6, 8).toInt(16)
            val port = hex.substring(8, 12).toInt(16)
            if (port !in 1..65535) return null
            return "$b0.$b1.$b2.$b3" to port
        }
        if (hex.length == 8 && hex.all { it in '0'..'9' || it in 'A'..'F' }) {
            val b0 = hex.substring(0, 2).toInt(16)
            val b1 = hex.substring(2, 4).toInt(16)
            val b2 = hex.substring(4, 6).toInt(16)
            val b3 = hex.substring(6, 8).toInt(16)
            return "$b0.$b1.$b2.$b3" to defaultPort
        }
        return null
    }
}

sealed class TcpMessage {
    abstract val type: String

    data class Join(
        val playerId: String,
        val playerName: String,
        val udpPort: Int,
        val protocolVersion: Int = NetworkProtocol.PROTOCOL_VERSION
    ) : TcpMessage() {
        override val type = "JOIN"
    }

    data class WelcomeSnapshot(
        val assignedPlayerId: String,
        val roomName: String,
        val hostUdpPort: Int,
        val seed: Long,
        val levelId: Int,
        val structures: List<NetStructureRecord>,
        val openDoors: Map<String, Boolean>,
        val lootedContainers: List<String>,
        val peers: List<NetPeerSummary>
    ) : TcpMessage() {
        override val type = "WELCOME_SNAPSHOT"
    }

    data class JoinRejected(val reason: String) : TcpMessage() {
        override val type = "JOIN_REJECTED"
    }

    data class PlayerJoined(val peer: NetPeerSummary) : TcpMessage() {
        override val type = "PLAYER_JOINED"
    }

    data class PlayerLeft(val playerId: String, val reason: String = "") : TcpMessage() {
        override val type = "PLAYER_LEFT"
    }

    data class DoorToggle(val doorId: String, val levelId: Int, val isOpen: Boolean) : TcpMessage() {
        override val type = "DOOR_TOGGLE"
    }

    data class StructurePlace(val record: NetStructureRecord) : TcpMessage() {
        override val type = "STRUCTURE_PLACE"
    }

    data class StructureRemove(val structureId: String, val levelId: Int) : TcpMessage() {
        override val type = "STRUCTURE_REMOVE"
    }

    data class ContainerLoot(val containerId: String, val levelId: Int) : TcpMessage() {
        override val type = "CONTAINER_LOOT"
    }

    data class PlayerDamage(val playerId: String, val amount: Float, val x: Float, val z: Float) : TcpMessage() {
        override val type = "PLAYER_DAMAGE"
    }

    data class LevelChange(val playerId: String, val levelId: Int) : TcpMessage() {
        override val type = "LEVEL_CHANGE"
    }

    data class RadioChannelUpdate(val playerId: String, val channel: Int) : TcpMessage() {
        override val type = "RADIO_CHANNEL"
    }

    data class HostClosing(val reason: String = "El anfitrión cerró la sala") : TcpMessage() {
        override val type = "HOST_CLOSING"
    }

    fun toJsonLine(): String {
        val o = JSONObject()
        o.put("t", type)
        when (this) {
            is Join -> {
                o.put("id", playerId)
                o.put("n", playerName)
                o.put("up", udpPort)
                o.put("pv", protocolVersion)
            }
            is WelcomeSnapshot -> {
                o.put("id", assignedPlayerId)
                o.put("rn", roomName)
                o.put("hup", hostUdpPort)
                o.put("seed", seed)
                o.put("lvl", levelId)
                val sa = JSONArray()
                for (s in structures) {
                    sa.put(s.toJson())
                }
                o.put("st", sa)
                val doObj = JSONObject()
                for ((k, v) in openDoors) doObj.put(k, if (v) 1 else 0)
                o.put("ds", doObj)
                val la = JSONArray()
                for (cid in lootedContainers) la.put(cid)
                o.put("lc", la)
                val pa = JSONArray()
                for (p in peers) pa.put(p.toJson())
                o.put("peers", pa)
            }
            is JoinRejected -> o.put("r", reason)
            is PlayerJoined -> o.put("p", peer.toJson())
            is PlayerLeft -> {
                o.put("id", playerId)
                o.put("r", reason)
            }
            is DoorToggle -> {
                o.put("d", doorId)
                o.put("lvl", levelId)
                o.put("o", isOpen)
            }
            is StructurePlace -> o.put("s", record.toJson())
            is StructureRemove -> {
                o.put("id", structureId)
                o.put("lvl", levelId)
            }
            is ContainerLoot -> {
                o.put("c", containerId)
                o.put("lvl", levelId)
            }
            is PlayerDamage -> {
                o.put("id", playerId)
                o.put("a", amount.toDouble())
                o.put("x", x.toDouble())
                o.put("z", z.toDouble())
            }
            is LevelChange -> {
                o.put("id", playerId)
                o.put("lvl", levelId)
            }
            is RadioChannelUpdate -> {
                o.put("id", playerId)
                o.put("ch", channel)
            }
            is HostClosing -> o.put("r", reason)
        }
        return o.toString()
    }

    companion object {
        fun fromJsonLine(line: String): TcpMessage? {
            return try {
                val o = JSONObject(line)
                when (o.optString("t")) {
                    "JOIN" -> Join(
                        playerId = o.getString("id"),
                        playerName = o.optString("n", "Explorador").take(18),
                        udpPort = o.optInt("up", NetworkProtocol.DEFAULT_UDP_PORT),
                        protocolVersion = o.optInt("pv", 1)
                    )
                    "WELCOME_SNAPSHOT" -> {
                        val sa = o.optJSONArray("st") ?: JSONArray()
                        val structs = ArrayList<NetStructureRecord>(sa.length())
                        for (i in 0 until sa.length()) {
                            NetStructureRecord.fromJson(sa.getJSONObject(i))?.let { structs.add(it) }
                        }
                        val doors = HashMap<String, Boolean>()
                        val dsObj = o.optJSONObject("ds")
                        if (dsObj != null) {
                            val keys = dsObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                doors[k] = dsObj.optInt(k, 0) == 1
                            }
                        }
                        val la = o.optJSONArray("lc") ?: JSONArray()
                        val loot = ArrayList<String>(la.length())
                        for (i in 0 until la.length()) loot.add(la.optString(i))
                        val pa = o.optJSONArray("peers") ?: JSONArray()
                        val peers = ArrayList<NetPeerSummary>(pa.length())
                        for (i in 0 until pa.length()) {
                            NetPeerSummary.fromJson(pa.getJSONObject(i))?.let { peers.add(it) }
                        }
                        WelcomeSnapshot(
                            assignedPlayerId = o.getString("id"),
                            roomName = o.optString("rn", "Sala Backrooms"),
                            hostUdpPort = o.optInt("hup", NetworkProtocol.DEFAULT_UDP_PORT),
                            seed = o.getLong("seed"),
                            levelId = o.optInt("lvl", 0),
                            structures = structs,
                            openDoors = doors,
                            lootedContainers = loot,
                            peers = peers
                        )
                    }
                    "JOIN_REJECTED" -> JoinRejected(o.optString("r", "Conexión rechazada"))
                    "PLAYER_JOINED" -> NetPeerSummary.fromJson(o.getJSONObject("p"))?.let { PlayerJoined(it) }
                    "PLAYER_LEFT" -> PlayerLeft(o.getString("id"), o.optString("r", ""))
                    "DOOR_TOGGLE" -> DoorToggle(o.getString("d"), o.optInt("lvl", 0), o.optBoolean("o", false))
                    "STRUCTURE_PLACE" -> NetStructureRecord.fromJson(o.getJSONObject("s"))?.let { StructurePlace(it) }
                    "STRUCTURE_REMOVE" -> StructureRemove(o.getString("id"), o.optInt("lvl", 0))
                    "CONTAINER_LOOT" -> ContainerLoot(o.getString("c"), o.optInt("lvl", 0))
                    "PLAYER_DAMAGE" -> PlayerDamage(
                        o.getString("id"),
                        o.optDouble("a", 0.0).toFloat(),
                        o.optDouble("x", 0.0).toFloat(),
                        o.optDouble("z", 0.0).toFloat()
                    )
                    "LEVEL_CHANGE" -> LevelChange(o.getString("id"), o.optInt("lvl", 0))
                    "RADIO_CHANNEL" -> RadioChannelUpdate(o.getString("id"), o.optInt("ch", 1).coerceIn(1, 4))
                    "HOST_CLOSING" -> HostClosing(o.optString("r", "El anfitrión cerró la sala"))
                    else -> null
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}

data class NetPeerSummary(
    val id: String,
    val name: String,
    val levelId: Int,
    val radioChannel: Int = 1
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("n", name)
        put("lvl", levelId)
        put("ch", radioChannel)
    }

    companion object {
        fun fromJson(o: JSONObject?): NetPeerSummary? {
            if (o == null) return null
            val id = o.optString("id")
            if (id.isBlank()) return null
            return NetPeerSummary(
                id = id,
                name = o.optString("n", "Explorador").take(18),
                levelId = o.optInt("lvl", 0),
                radioChannel = o.optInt("ch", 1).coerceIn(1, 4)
            )
        }
    }
}

data class NetStructureRecord(
    val id: String,
    val levelId: Int,
    val propType: PropType,
    val x: Float,
    val z: Float,
    val alongX: Boolean,
    val rotYDeg: Float
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("lvl", levelId)
        put("t", propType.name)
        put("x", x.toDouble())
        put("z", z.toDouble())
        put("ax", alongX)
        put("rot", rotYDeg.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject?): NetStructureRecord? {
            if (o == null) return null
            val type = runCatching { PropType.valueOf(o.optString("t")) }.getOrNull() ?: return null
            return NetStructureRecord(
                id = o.optString("id"),
                levelId = o.optInt("lvl", 0),
                propType = type,
                x = o.optDouble("x", 0.0).toFloat(),
                z = o.optDouble("z", 0.0).toFloat(),
                alongX = o.optBoolean("ax", true),
                rotYDeg = o.optDouble("rot", 0.0).toFloat()
            )
        }
    }
}

// --- UDP Fast Binary Packets ---

data class UdpPlayerPose(
    val playerId: String,
    val levelId: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val yaw: Float,
    val pitch: Float,
    val flags: Int,
    val equippedItemOrdinal: Int, // -1 if none
    val postureOrdinal: Int,
    val seatY: Float
) {
    companion object {
        const val FLAG_MOVING = 1
        const val FLAG_RUNNING = 2
        const val FLAG_CROUCHING = 4
        const val FLAG_JUMPING = 8
        const val FLAG_FLASHLIGHT = 16
        const val FLAG_SPEAKING = 32
        const val FLAG_RADIO_TX = 64
    }
}

data class UdpEntityState(
    val levelId: Int,
    val x: Float,
    val z: Float,
    val yaw: Float,
    val behaviorOrdinal: Int,
    val blinded: Boolean,
    val speed: Float
)

data class UdpVoiceFrame(
    val senderId: String,
    val levelId: Int,
    val x: Float,
    val z: Float,
    val isRadio: Boolean,
    val radioChannel: Int,
    val inAnomaly: Boolean,
    val sequence: Int,
    val pcmBytes: ByteArray
)

object UdpPacketCodec {

    fun encodePose(pose: UdpPlayerPose): ByteArray {
        val idBytes = pose.playerId.toByteArray(Charsets.UTF_8).let {
            if (it.size > 24) it.copyOf(24) else it
        }
        val cap = 1 + 1 + idBytes.size + 1 + 4 * 6 + 2 + 2 + 1
        val buf = ByteBuffer.allocate(cap).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(NetworkProtocol.UDP_TYPE_PLAYER_POSE)
        buf.put(idBytes.size.toByte())
        buf.put(idBytes)
        buf.put(pose.levelId.toByte())
        buf.putFloat(pose.x)
        buf.putFloat(pose.y)
        buf.putFloat(pose.z)
        buf.putFloat(pose.yaw)
        buf.putFloat(pose.pitch)
        buf.putFloat(pose.seatY)
        buf.putShort(pose.flags.toShort())
        buf.putShort(pose.equippedItemOrdinal.toShort())
        buf.put(pose.postureOrdinal.toByte())
        return buf.array()
    }

    fun decodePose(data: ByteArray, length: Int): UdpPlayerPose? {
        if (length < 2) return null
        return try {
            val buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.get() != NetworkProtocol.UDP_TYPE_PLAYER_POSE) return null
            val idLen = buf.get().toInt() and 0xFF
            if (idLen == 0 || buf.remaining() < idLen + 30) return null
            val idBytes = ByteArray(idLen)
            buf.get(idBytes)
            val levelId = buf.get().toInt()
            val x = buf.float
            val y = buf.float
            val z = buf.float
            val yaw = buf.float
            val pitch = buf.float
            val seatY = buf.float
            val flags = buf.short.toInt() and 0xFFFF
            val eqOrd = buf.short.toInt()
            val postOrd = buf.get().toInt() and 0xFF
            UdpPlayerPose(
                playerId = String(idBytes, Charsets.UTF_8),
                levelId = levelId,
                x = x,
                y = y,
                z = z,
                yaw = yaw,
                pitch = pitch,
                flags = flags,
                equippedItemOrdinal = eqOrd,
                postureOrdinal = postOrd,
                seatY = seatY
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun encodeEntity(state: UdpEntityState): ByteArray {
        val buf = ByteBuffer.allocate(1 + 1 + 4 * 4 + 1 + 1).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(NetworkProtocol.UDP_TYPE_ENTITY_STATE)
        buf.put(state.levelId.toByte())
        buf.putFloat(state.x)
        buf.putFloat(state.z)
        buf.putFloat(state.yaw)
        buf.putFloat(state.speed)
        buf.put(state.behaviorOrdinal.toByte())
        buf.put(if (state.blinded) 1.toByte() else 0.toByte())
        return buf.array()
    }

    fun decodeEntity(data: ByteArray, length: Int): UdpEntityState? {
        if (length < 20) return null
        return try {
            val buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.get() != NetworkProtocol.UDP_TYPE_ENTITY_STATE) return null
            val levelId = buf.get().toInt()
            val x = buf.float
            val z = buf.float
            val yaw = buf.float
            val speed = buf.float
            val behOrd = buf.get().toInt() and 0xFF
            val blinded = buf.get().toInt() == 1
            UdpEntityState(
                levelId = levelId,
                x = x,
                z = z,
                yaw = yaw,
                behaviorOrdinal = behOrd,
                blinded = blinded,
                speed = speed
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun encodeVoice(frame: UdpVoiceFrame): ByteArray {
        val idBytes = frame.senderId.toByteArray(Charsets.UTF_8).let {
            if (it.size > 24) it.copyOf(24) else it
        }
        val cap = 1 + 1 + idBytes.size + 1 + 4 * 2 + 1 + 1 + 2 + 2 + frame.pcmBytes.size
        val buf = ByteBuffer.allocate(cap).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(NetworkProtocol.UDP_TYPE_VOICE_FRAME)
        buf.put(idBytes.size.toByte())
        buf.put(idBytes)
        buf.put(frame.levelId.toByte())
        buf.putFloat(frame.x)
        buf.putFloat(frame.z)
        val flags = (if (frame.isRadio) 1 else 0) or (if (frame.inAnomaly) 2 else 0)
        buf.put(flags.toByte())
        buf.put(frame.radioChannel.coerceIn(1, 4).toByte())
        buf.putShort((frame.sequence and 0xFFFF).toShort())
        buf.putShort(frame.pcmBytes.size.toShort())
        buf.put(frame.pcmBytes)
        return buf.array()
    }

    fun decodeVoice(data: ByteArray, length: Int): UdpVoiceFrame? {
        if (length < 18) return null
        return try {
            val buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.get() != NetworkProtocol.UDP_TYPE_VOICE_FRAME) return null
            val idLen = buf.get().toInt() and 0xFF
            if (idLen == 0 || buf.remaining() < idLen + 15) return null
            val idBytes = ByteArray(idLen)
            buf.get(idBytes)
            val levelId = buf.get().toInt()
            val x = buf.float
            val z = buf.float
            val flags = buf.get().toInt() and 0xFF
            val channel = buf.get().toInt().coerceIn(1, 4)
            val seq = buf.short.toInt() and 0xFFFF
            val pcmLen = buf.short.toInt() and 0xFFFF
            if (pcmLen <= 0 || pcmLen > 4096 || buf.remaining() < pcmLen) return null
            val pcm = ByteArray(pcmLen)
            buf.get(pcm)
            UdpVoiceFrame(
                senderId = String(idBytes, Charsets.UTF_8),
                levelId = levelId,
                x = x,
                z = z,
                isRadio = (flags and 1) != 0,
                radioChannel = channel,
                inAnomaly = (flags and 2) != 0,
                sequence = seq,
                pcmBytes = pcm
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun ordinalToItem(ord: Int): ItemType? {
        if (ord < 0) return null
        return ItemType.entries.getOrNull(ord)
    }

    fun ordinalToPosture(ord: Int): FurniturePosture {
        return FurniturePosture.entries.getOrElse(ord) { FurniturePosture.NONE }
    }

    fun ordinalToLevel(id: Int): LevelType {
        return LevelType.entries.firstOrNull { it.id == id } ?: LevelType.LEVEL_0
    }

    fun ordinalToEntityBehavior(ord: Int): EntityBehavior {
        return EntityBehavior.entries.getOrElse(ord) { EntityBehavior.PATROL }
    }
}
