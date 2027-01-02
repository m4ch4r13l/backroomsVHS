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
 *   LEVEL_CHANGE, RADIO_TUNE, RADIO_TUNE_ACK, RADIO_ACTIVITY, HOST_CLOSING, JOIN_REJECTED
 *
 * Fast unreliable channel (UDP, compact binary header + payload):
 *   PLAYER_POSE (1), ENTITY_STATE (2), VOICE_FRAME (3)
 */
enum class VoiceDelivery(val code: Byte) {
    PROXIMITY(0),
    RADIO(1);

    companion object {
        fun fromCode(code: Int): VoiceDelivery = if (code == 1) RADIO else PROXIMITY
        fun fromWire(raw: String?): VoiceDelivery =
            if (raw.equals("RADIO", ignoreCase = true)) RADIO else PROXIMITY
    }
}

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
        val peers: List<NetPeerSummary>,
        val openedContainers: List<String> = emptyList()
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

    data class ContainerState(val containerId: String, val levelId: Int, val state: Int) : TcpMessage() {
        override val type = "CONTAINER_STATE"
    }

    data class PlayerDamage(val playerId: String, val amount: Float, val x: Float, val z: Float) : TcpMessage() {
        override val type = "PLAYER_DAMAGE"
    }

    data class LevelChange(val playerId: String, val levelId: Int) : TcpMessage() {
        override val type = "LEVEL_CHANGE"
    }

    data class RadioTune(
        val playerId: String,
        val enabled: Boolean,
        val band: String,
        val openMhz: Float = 92.5f,
        val privateCode: String = "",
        val hasRadioItem: Boolean = false
    ) : TcpMessage() {
        override val type = "RADIO_TUNE"
    }

    data class RadioTuneAck(
        val ok: Boolean,
        val enabled: Boolean,
        val band: String,
        val openMhz: Float? = null,
        val code: String? = null,
        val retryAfterMs: Long = 0L
    ) : TcpMessage() {
        override val type = "RADIO_TUNE_ACK"
    }

    data class RadioActivity(
        val playerId: String,
        val isSpeakingOnRadio: Boolean
    ) : TcpMessage() {
        override val type = "RADIO_ACTIVITY"
    }

    data class WorldEvent(
        val eventKind: String,
        val levelId: Int,
        val payloadJson: String
    ) : TcpMessage() {
        override val type = "WORLD_EVENT"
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
                val oa = JSONArray()
                for (cid in openedContainers) oa.put(cid)
                o.put("oc", oa)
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
            is ContainerState -> {
                o.put("c", containerId)
                o.put("lvl", levelId)
                o.put("st", state)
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
            is RadioTune -> {
                o.put("id", playerId)
                o.put("en", enabled)
                o.put("b", band)
                o.put("mhz", openMhz.toDouble())
                if (privateCode.isNotEmpty()) o.put("pc", privateCode)
                o.put("hr", hasRadioItem)
            }
            is RadioTuneAck -> {
                o.put("ok", ok)
                o.put("en", enabled)
                o.put("b", band)
                if (openMhz != null) o.put("mhz", openMhz.toDouble())
                if (code != null) o.put("c", code)
                if (retryAfterMs > 0L) o.put("ra", retryAfterMs)
            }
            is RadioActivity -> {
                o.put("id", playerId)
                o.put("tx", isSpeakingOnRadio)
            }
            is WorldEvent -> {
                o.put("k", eventKind)
                o.put("lvl", levelId)
                o.put("p", payloadJson)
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
                        val opened = ArrayList<String>()
                        val oArr = o.optJSONArray("oc")
                        if (oArr != null) {
                            for (i in 0 until oArr.length()) opened.add(oArr.getString(i))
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
                            peers = peers,
                            openedContainers = opened
                        )
                    }
                    "JOIN_REJECTED" -> JoinRejected(o.optString("r", "Conexión rechazada"))
                    "PLAYER_JOINED" -> NetPeerSummary.fromJson(o.getJSONObject("p"))?.let { PlayerJoined(it) }
                    "PLAYER_LEFT" -> PlayerLeft(o.getString("id"), o.optString("r", ""))
                    "DOOR_TOGGLE" -> DoorToggle(o.getString("d"), o.optInt("lvl", 0), o.optBoolean("o", false))
                    "STRUCTURE_PLACE" -> NetStructureRecord.fromJson(o.getJSONObject("s"))?.let { StructurePlace(it) }
                    "STRUCTURE_REMOVE" -> StructureRemove(o.getString("id"), o.optInt("lvl", 0))
                    "CONTAINER_LOOT" -> ContainerLoot(o.getString("c"), o.optInt("lvl", 0))
                    "CONTAINER_STATE" -> ContainerState(o.getString("c"), o.optInt("lvl", 0), o.optInt("st", 2))
                    "PLAYER_DAMAGE" -> PlayerDamage(
                        o.getString("id"),
                        o.optDouble("a", 0.0).toFloat(),
                        o.optDouble("x", 0.0).toFloat(),
                        o.optDouble("z", 0.0).toFloat()
                    )
                    "LEVEL_CHANGE" -> LevelChange(o.getString("id"), o.optInt("lvl", 0))
                    "RADIO_TUNE" -> RadioTune(
                        playerId = o.getString("id"),
                        enabled = o.optBoolean("en", false),
                        band = o.optString("b", "OPEN"),
                        openMhz = o.optDouble("mhz", 92.5).toFloat(),
                        privateCode = o.optString("pc", ""),
                        hasRadioItem = o.optBoolean("hr", false)
                    )
                    "RADIO_TUNE_ACK" -> RadioTuneAck(
                        ok = o.optBoolean("ok", false),
                        enabled = o.optBoolean("en", false),
                        band = o.optString("b", "OPEN"),
                        openMhz = if (o.has("mhz")) o.optDouble("mhz", 92.5).toFloat() else null,
                        code = o.optString("c").takeIf { it.isNotBlank() },
                        retryAfterMs = o.optLong("ra", 0L)
                    )
                    "RADIO_ACTIVITY" -> RadioActivity(
                        playerId = o.getString("id"),
                        isSpeakingOnRadio = o.optBoolean("tx", false)
                    )
                    "WORLD_EVENT" -> WorldEvent(
                        eventKind = o.optString("k"),
                        levelId = o.optInt("lvl", 0),
                        payloadJson = o.optString("p", "{}")
                    )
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
    val levelId: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("n", name)
        put("lvl", levelId)
    }

    companion object {
        fun fromJson(o: JSONObject?): NetPeerSummary? {
            if (o == null) return null
            val id = o.optString("id")
            if (id.isBlank()) return null
            return NetPeerSummary(
                id = id,
                name = o.optString("n", "Explorador").take(18),
                levelId = o.optInt("lvl", 0)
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
    val isRadioTx: Boolean,
    val delivery: VoiceDelivery,
    val alsoOnRadio: Boolean,
    val inAnomaly: Boolean,
    val sequence: Int,
    val timestampMs: Long,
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

    const val MAX_UDP_VOICE_PACKET_BYTES = 1400
    const val MAX_VOICE_PCM_BYTES = 1280

    fun encodeVoice(frame: UdpVoiceFrame): ByteArray {
        val idBytes = frame.senderId.toByteArray(Charsets.UTF_8).let {
            if (it.size > 24) it.copyOf(24) else it
        }
        val safePcm = if (frame.pcmBytes.size > MAX_VOICE_PCM_BYTES) {
            frame.pcmBytes.copyOf(MAX_VOICE_PCM_BYTES)
        } else frame.pcmBytes
        // Header: type(1)+idLen(1)+id+level(1)+x(4)+z(4)+flags(1)+delivery(1)+seq(2)+ts(8)+pcmLen(2)+pcm
        val cap = 1 + 1 + idBytes.size + 1 + 4 * 2 + 1 + 1 + 2 + 8 + 2 + safePcm.size
        val buf = ByteBuffer.allocate(cap).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(NetworkProtocol.UDP_TYPE_VOICE_FRAME)
        buf.put(idBytes.size.toByte())
        buf.put(idBytes)
        buf.put(frame.levelId.toByte())
        buf.putFloat(frame.x)
        buf.putFloat(frame.z)
        val flags = (if (frame.isRadioTx) 1 else 0) or
            (if (frame.inAnomaly) 2 else 0) or
            (if (frame.alsoOnRadio) 4 else 0)
        buf.put(flags.toByte())
        buf.put(frame.delivery.code)
        buf.putShort((frame.sequence and 0xFFFF).toShort())
        buf.putLong(frame.timestampMs)
        buf.putShort(safePcm.size.toShort())
        buf.put(safePcm)
        return buf.array()
    }

    fun decodeVoice(data: ByteArray, length: Int): UdpVoiceFrame? {
        if (length < 26 || length > MAX_UDP_VOICE_PACKET_BYTES) return null
        return try {
            val buf = ByteBuffer.wrap(data, 0, length).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.get() != NetworkProtocol.UDP_TYPE_VOICE_FRAME) return null
            val idLen = buf.get().toInt() and 0xFF
            if (idLen == 0 || idLen > 24 || buf.remaining() < idLen + 23) return null
            val idBytes = ByteArray(idLen)
            buf.get(idBytes)
            val levelId = buf.get().toInt()
            val x = buf.float
            val z = buf.float
            if (!x.isFinite() || !z.isFinite()) return null
            val flags = buf.get().toInt() and 0xFF
            val deliveryCode = buf.get().toInt() and 0xFF
            val seq = buf.short.toInt() and 0xFFFF
            val ts = buf.long
            val pcmLen = buf.short.toInt() and 0xFFFF
            if (pcmLen <= 0 || pcmLen > MAX_VOICE_PCM_BYTES || buf.remaining() < pcmLen) return null
            val pcm = ByteArray(pcmLen)
            buf.get(pcm)
            UdpVoiceFrame(
                senderId = String(idBytes, Charsets.UTF_8),
                levelId = levelId,
                x = x,
                z = z,
                isRadioTx = (flags and 1) != 0,
                delivery = VoiceDelivery.fromCode(deliveryCode),
                alsoOnRadio = (flags and 4) != 0,
                inAnomaly = (flags and 2) != 0,
                sequence = seq,
                timestampMs = ts,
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
