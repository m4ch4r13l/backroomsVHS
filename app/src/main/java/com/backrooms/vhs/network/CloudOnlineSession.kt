package com.backrooms.vhs.network

import android.util.Base64
import android.util.Log
import com.backrooms.vhs.audio.ActiveSpeakerInfo
import com.backrooms.vhs.audio.ProximityVoiceManager
import com.backrooms.vhs.audio.RadioBand
import com.backrooms.vhs.audio.RadioFrequency
import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.PlayerVisualState
import com.backrooms.vhs.map.PlacedStructureRecord
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI

/**
 * Callbacks invoked when real-time Online events arrive from the Cloudflare SectorRoom WebSocket.
 */
interface CloudOnlineCallbacks {
    fun onRemoteStructurePlaced(record: PlacedStructureRecord, chunkX: Int, chunkZ: Int)
    fun onRemoteStructureRemoved(level: LevelType, structureId: String)
    fun onRemoteDoorToggled(level: LevelType, doorId: String, isOpen: Boolean)
    fun onRemoteContainerLooted(level: LevelType, propId: String)
    fun onRemoteVoiceFrame(
        senderId: String,
        levelId: Int,
        x: Float,
        z: Float,
        isRadio: Boolean,
        alsoOnRadio: Boolean,
        inAnomaly: Boolean,
        seq: Int,
        timestampMs: Long,
        pcmBytes: ByteArray
    )
    fun onVoiceNoiseAt(x: Float, z: Float, radius: Float)
    fun onPeerUiUpdate(
        peerCount: Int,
        peers: List<NetPeerSummary>,
        activeSpeakers: List<ActiveSpeakerInfo>,
        wsConnected: Boolean
    )
    fun onToast(message: String)
}

/**
 * Manages real-time Online player avatars, structure/door/loot sync, and compressed mu-law
 * proximity/radio voice over Cloudflare Durable Object SectorRoom WebSockets (level-wide).
 */
class CloudOnlineSession(
    private val syncClient: WorldSyncClient,
    private val voiceManager: ProximityVoiceManager,
    private val callbacks: CloudOnlineCallbacks
) : SectorRoomListener {

    private class OnlinePeer(
        var name: String,
        var levelId: Int,
        var targetX: Float = 0f,
        var targetY: Float = 0f,
        var targetZ: Float = 0f,
        var targetYaw: Float = 0f,
        var targetPitch: Float = 0f,
        var targetSeatY: Float = 0f,
        var curX: Float = 0f,
        var curY: Float = 0f,
        var curZ: Float = 0f,
        var curYaw: Float = 0f,
        var curPitch: Float = 0f,
        var curSeatY: Float = 0f,
        var initialized: Boolean = false,
        var flags: Int = 0,
        var equippedItem: ItemType? = null,
        var posture: FurniturePosture = FurniturePosture.NONE,
        var lastHeardMs: Long = System.currentTimeMillis()
    )

    private val peers = ConcurrentHashMap<String, OnlinePeer>()

    @Volatile private var active: Boolean = false
    @Volatile private var connected: Boolean = false
    @Volatile var localUserId: String = ""
    @Volatile var localDisplayName: String = "Explorador"
    @Volatile var currentRoomKey: String = ""
    @Volatile private var localLevelId: Int = 0
    @Volatile private var localX: Float = 0f
    @Volatile private var localZ: Float = 0f
    @Volatile private var localInAnomaly: Boolean = false
    @Volatile private var lastPoseSendMs: Long = 0L
    @Volatile private var lastUiRefreshMs: Long = 0L
    @Volatile private var lastConnectAttemptMs: Long = 0L
    @Volatile private var lastDisconnectToastMs: Long = 0L
    @Volatile private var lastLocalState: PlayerVisualState? = null
    @Volatile private var lastLocalSpeaking: Boolean = false
    @Volatile private var lastLocalRadioTx: Boolean = false
    @Volatile private var pendingRadioEnabled: Boolean = true
    @Volatile private var pendingRadioFreq: RadioFrequency = RadioFrequency()
    @Volatile private var lastLocalNoiseMs: Long = 0L
    private val lastPeerNoiseMs = ConcurrentHashMap<String, Long>()
    private val filteredRadioSpeakers = ConcurrentHashMap<String, Long>()
    @Volatile private var voiceSeq: Int = 0

    val isActive: Boolean get() = active
    val isConnected: Boolean get() = connected

    fun connect(
        token: String,
        userId: String,
        displayName: String,
        level: LevelType,
        chunkX: Int,
        chunkZ: Int
    ) {
        val targetRoom = "level:${level.id}"
        active = true
        localUserId = userId
        localDisplayName = displayName
        localLevelId = level.id
        voiceManager.localPlayerId = userId
        if (connected && currentRoomKey == targetRoom) return

        currentRoomKey = targetRoom
        lastConnectAttemptMs = System.currentTimeMillis()
        connected = false
        peers.clear()
        Log.i("CloudOnline", "Connecting SectorRoom $targetRoom as $displayName ($userId)")
        callbacks.onPeerUiUpdate(peerCount = 1, peers = emptyList(), activeSpeakers = emptyList(), wsConnected = false)
        syncClient.connectSectorRoom(token, level.id.toString(), chunkX, chunkZ, this)
    }

    fun maybeReconnect(
        token: String,
        level: LevelType,
        chunkX: Int,
        chunkZ: Int
    ) {
        if (!active) return
        val targetRoom = "level:${level.id}"
        val now = System.currentTimeMillis()
        if (targetRoom != currentRoomKey) {
            connect(token, localUserId, localDisplayName, level, chunkX, chunkZ)
        } else if (!connected && now - lastConnectAttemptMs >= 4500L) {
            connect(token, localUserId, localDisplayName, level, chunkX, chunkZ)
        }
    }

    fun disconnect() {
        active = false
        connected = false
        currentRoomKey = ""
        lastLocalState = null
        peers.clear()
        syncClient.disconnectSectorRoom()
    }

    private fun sendPoseNow() {
        if (!active || !connected) return
        val st = lastLocalState ?: return
        lastPoseSendMs = System.currentTimeMillis()
        var flags = 0
        if (st.isMoving) flags = flags or UdpPlayerPose.FLAG_MOVING
        if (st.isRunning) flags = flags or UdpPlayerPose.FLAG_RUNNING
        if (st.isCrouching) flags = flags or UdpPlayerPose.FLAG_CROUCHING
        if (st.isJumping) flags = flags or UdpPlayerPose.FLAG_JUMPING
        if (st.flashlightOn) flags = flags or UdpPlayerPose.FLAG_FLASHLIGHT
        if (lastLocalSpeaking && !lastLocalRadioTx) flags = flags or UdpPlayerPose.FLAG_SPEAKING
        // Never include FLAG_RADIO_TX in global pose broadcasts (protects private frequencies)

        val obj = JSONObject()
            .put("type", "pose")
            .put("levelId", localLevelId)
            .put("x", st.x.toDouble())
            .put("y", st.y.toDouble())
            .put("z", st.z.toDouble())
            .put("yaw", st.yaw.toDouble())
            .put("pitch", st.pitch.toDouble())
            .put("flags", flags)
            .put("eq", st.equippedItem?.ordinal ?: -1)
            .put("posture", st.posture.ordinal)
            .put("seatY", st.seatY.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun tickFrame(
        dt: Float,
        localState: PlayerVisualState,
        localLevel: LevelType,
        inAnomaly: Boolean,
        isSpeaking: Boolean,
        isRadioTx: Boolean
    ): List<PlayerVisualState> {
        localLevelId = localLevel.id
        localX = localState.x
        localZ = localState.z
        localInAnomaly = inAnomaly
        lastLocalState = localState
        lastLocalSpeaking = isSpeaking
        lastLocalRadioTx = isRadioTx

        if (!active) return emptyList()

        val now = System.currentTimeMillis()
        // Send pose ~12.5 Hz while connected to Cloudflare SectorRoom
        if (connected && now - lastPoseSendMs >= 80L) {
            sendPoseNow()
        }

        // Prune stale peers and refresh HUD pills (~5 Hz)
        if (now - lastUiRefreshMs >= 200L) {
            lastUiRefreshMs = now
            peers.entries.removeIf { (_, p) -> now - p.lastHeardMs > 18_000L }
            val speakers = voiceManager.getActiveSpeakers { id -> peers[id]?.name ?: "Explorador" }
            val summaries = peers.map { (id, p) -> NetPeerSummary(id, p.name, p.levelId) }
            callbacks.onPeerUiUpdate(
                peerCount = 1 + peers.size,
                peers = summaries,
                activeSpeakers = speakers,
                wsConnected = connected
            )
        }

        val lerpT = (dt * 10f).coerceIn(0f, 1f)
        val out = ArrayList<PlayerVisualState>(peers.size)
        for ((id, p) in peers) {
            if (!p.initialized) continue
            p.curX += (p.targetX - p.curX) * lerpT
            p.curY += (p.targetY - p.curY) * lerpT
            p.curZ += (p.targetZ - p.curZ) * lerpT
            p.curYaw = lerpAngle(p.curYaw, p.targetYaw, lerpT)
            p.curPitch += (p.targetPitch - p.curPitch) * lerpT
            p.curSeatY += (p.targetSeatY - p.curSeatY) * lerpT
            if (p.levelId != localLevel.id) continue
            out.add(
                PlayerVisualState(
                    id = id,
                    x = p.curX,
                    y = p.curY,
                    z = p.curZ,
                    yaw = p.curYaw,
                    pitch = p.curPitch,
                    isMoving = (p.flags and UdpPlayerPose.FLAG_MOVING) != 0,
                    isRunning = (p.flags and UdpPlayerPose.FLAG_RUNNING) != 0,
                    isCrouching = (p.flags and UdpPlayerPose.FLAG_CROUCHING) != 0,
                    isJumping = (p.flags and UdpPlayerPose.FLAG_JUMPING) != 0,
                    flashlightOn = (p.flags and UdpPlayerPose.FLAG_FLASHLIGHT) != 0,
                    equippedItem = p.equippedItem,
                    posture = p.posture,
                    seatY = p.curSeatY
                )
            )
        }
        return out
    }

    // --- Outbound real-time broadcasts ---

    fun sendRadioTune(enabled: Boolean, freq: RadioFrequency) {
        pendingRadioEnabled = enabled
        pendingRadioFreq = freq
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "radio_tune")
            .put("enabled", enabled)
            .put("band", freq.band.wire)
        if (freq.band == RadioBand.OPEN) {
            obj.put("openMhz", RadioFrequency.normalizeOpenMhz(freq.openMhz).toDouble())
        } else {
            obj.put("privateCode", RadioFrequency.normalizePrivateCode(freq.privateCode))
        }
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendRadioActivity(isSpeakingOnRadio: Boolean) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "radio_activity")
            .put("isSpeakingOnRadio", isSpeakingOnRadio)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastVoiceFrame(pcmBytes: ByteArray, isRadioTx: Boolean, seq: Int, timestampMs: Long) {
        if (!active || !connected) return
        val muLaw = ProximityVoiceManager.encodeMuLaw(pcmBytes)
        val b64 = Base64.encodeToString(muLaw, Base64.NO_WRAP)
        val obj = JSONObject()
            .put("type", "voice_frame")
            .put("levelId", localLevelId)
            .put("x", localX.toDouble())
            .put("z", localZ.toDouble())
            .put("isRadio", isRadioTx)
            .put("inAnomaly", localInAnomaly)
            .put("seq", seq)
            .put("timestampMs", timestampMs)
            .put("data", b64)
        syncClient.sendSectorMessage(obj.toString())

        // Rate-limited entity noise at local emitter position (no duplicate spam per 30 ms frame)
        val now = System.currentTimeMillis()
        if (now - lastLocalNoiseMs >= 650L) {
            lastLocalNoiseMs = now
            callbacks.onVoiceNoiseAt(localX, localZ, if (isRadioTx) 12f else 15f)
        }
    }

    fun broadcastStructurePlaced(record: PlacedStructureRecord, chunkX: Int, chunkZ: Int) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "structure_placed")
            .put("id", record.id)
            .put("levelId", record.level.id)
            .put("propType", record.type.name)
            .put("x", record.x.toDouble())
            .put("z", record.z.toDouble())
            .put("alongX", record.alongX)
            .put("rotY", record.rotYDeg.toDouble())
            .put("chunkX", chunkX)
            .put("chunkZ", chunkZ)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastStructureRemoved(level: LevelType, structureId: String) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "structure_removed")
            .put("levelId", level.id)
            .put("structureId", structureId)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastDoorState(level: LevelType, doorId: String, isOpen: Boolean) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "door_state")
            .put("levelId", level.id)
            .put("doorId", doorId)
            .put("isOpen", isOpen)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastContainerLooted(level: LevelType, propId: String) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "container_looted")
            .put("levelId", level.id)
            .put("propId", propId)
        syncClient.sendSectorMessage(obj.toString())
    }

    // --- SectorRoomListener ---

    override fun onSectorConnected(roomKey: String) {
        connected = true
        currentRoomKey = roomKey
        Log.i("CloudOnline", "SectorRoom connected: $roomKey")
        sendRadioTune(pendingRadioEnabled, pendingRadioFreq)
        sendPoseNow()
        val summaries = peers.map { (id, p) -> NetPeerSummary(id, p.name, p.levelId) }
        callbacks.onPeerUiUpdate(peerCount = 1 + peers.size, peers = summaries, activeSpeakers = emptyList(), wsConnected = true)
        callbacks.onToast("Online conectado: $roomKey")
    }

    override fun onSectorDisconnected(reason: String) {
        connected = false
        Log.w("CloudOnline", "SectorRoom disconnected: $reason")
        val summaries = peers.map { (id, p) -> NetPeerSummary(id, p.name, p.levelId) }
        callbacks.onPeerUiUpdate(peerCount = 1 + peers.size, peers = summaries, activeSpeakers = emptyList(), wsConnected = false)
        val now = System.currentTimeMillis()
        if (active && now - lastDisconnectToastMs >= 10_000L) {
            lastDisconnectToastMs = now
            callbacks.onToast("Sala Online reconectando... ($reason)")
        }
    }

    override fun onSectorMessage(jsonPayload: String) {
        if (!active) return
        try {
            val obj = JSONObject(jsonPayload)
            when (obj.optString("type")) {
                "sector_welcome" -> {
                    val arr = obj.optJSONArray("peers") ?: return
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONObject(i) ?: continue
                        val uid = p.optString("userId")
                        if (uid.isBlank() || uid == localUserId) continue
                        val name = p.optString("displayName", "Explorador")
                        val peer = peers.getOrPut(uid) { OnlinePeer(name = name, levelId = localLevelId) }
                        peer.name = name
                        peer.lastHeardMs = System.currentTimeMillis()
                        p.optJSONObject("pose")?.let { applyPoseToPeer(peer, it) }
                    }
                    sendPoseNow()
                }
                "peer_joined" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val name = obj.optString("displayName", "Explorador")
                    peers.getOrPut(uid) { OnlinePeer(name = name, levelId = localLevelId) }.apply {
                        this.name = name
                        lastHeardMs = System.currentTimeMillis()
                    }
                    sendPoseNow()
                    callbacks.onToast("$name entró al sector")
                }
                "peer_left" -> {
                    val uid = obj.optString("userId")
                    if (uid.isNotBlank()) peers.remove(uid)
                }
                "pose" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val name = obj.optString("displayName", "Explorador")
                    val peer = peers.getOrPut(uid) { OnlinePeer(name = name, levelId = obj.optInt("levelId", localLevelId)) }
                    peer.name = name
                    peer.lastHeardMs = System.currentTimeMillis()
                    applyPoseToPeer(peer, obj)
                }
                "structure_placed" -> {
                    val lvlId = obj.optInt("levelId", localLevelId)
                    val lvl = LevelType.entries.firstOrNull { it.id == lvlId } ?: return
                    val rawType = obj.optString("propType")
                    val propType = when {
                        rawType == "BARRICADE" || rawType == "WOOD_BARRICADE" -> PropType.WOOD_BARRICADE
                        else -> PropType.entries.firstOrNull { it.name == rawType }
                            ?: ItemType.entries.firstOrNull { it.name == rawType }?.let { BuildModeManager.itemToPropType(it) }
                    } ?: return
                    val id = obj.optString("id")
                    if (id.isBlank()) return
                    val record = PlacedStructureRecord(
                        id = id,
                        level = lvl,
                        type = propType,
                        x = obj.optDouble("x", 0.0).toFloat(),
                        z = obj.optDouble("z", 0.0).toFloat(),
                        alongX = obj.optBoolean("alongX", true),
                        rotYDeg = obj.optDouble("rotY", 0.0).toFloat()
                    )
                    val cx = obj.optInt("chunkX", 0)
                    val cz = obj.optInt("chunkZ", 0)
                    callbacks.onRemoteStructurePlaced(record, cx, cz)
                }
                "structure_removed" -> {
                    val lvlId = obj.optInt("levelId", localLevelId)
                    val lvl = LevelType.entries.firstOrNull { it.id == lvlId } ?: return
                    val id = obj.optString("structureId")
                    if (id.isNotBlank()) callbacks.onRemoteStructureRemoved(lvl, id)
                }
                "door_state" -> {
                    val lvlId = obj.optInt("levelId", localLevelId)
                    val lvl = LevelType.entries.firstOrNull { it.id == lvlId } ?: return
                    val doorId = obj.optString("doorId")
                    if (doorId.isNotBlank()) {
                        callbacks.onRemoteDoorToggled(lvl, doorId, obj.optBoolean("isOpen", false))
                    }
                }
                "container_looted" -> {
                    val lvlId = obj.optInt("levelId", localLevelId)
                    val lvl = LevelType.entries.firstOrNull { it.id == lvlId } ?: return
                    val propId = obj.optString("propId")
                    if (propId.isNotBlank()) callbacks.onRemoteContainerLooted(lvl, propId)
                }
                "radio_tune_ack" -> {
                    val ok = obj.optBoolean("ok", false)
                    val code = obj.optString("c", obj.optString("code", ""))
                    if (!ok) {
                        val msg = when (code) {
                            "RATE_LIMITED" -> "Espera un momento antes de cambiar de frecuencia"
                            "INVALID_CODE" -> "Código privado inválido (6 dígitos)"
                            else -> "Sintonía rechazada por el servidor"
                        }
                        callbacks.onToast(msg)
                    }
                }
                "radio_activity" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val speaking = obj.optBoolean("isSpeakingOnRadio", false)
                    if (speaking) {
                        filteredRadioSpeakers[uid] = System.currentTimeMillis()
                    } else {
                        filteredRadioSpeakers.remove(uid)
                    }
                }
                "voice_frame" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val name = obj.optString("displayName", "Explorador")
                    val px = obj.optDouble("x", 0.0).toFloat()
                    val pz = obj.optDouble("z", 0.0).toFloat()
                    val lvlId = obj.optInt("levelId", localLevelId)
                    peers.getOrPut(uid) { OnlinePeer(name = name, levelId = lvlId) }.apply {
                        this.name = name
                        lastHeardMs = System.currentTimeMillis()
                    }
                    val b64 = obj.optString("data")
                    if (b64.isBlank() || b64.length > 1600) return
                    val muLaw = Base64.decode(b64, Base64.DEFAULT)
                    val pcm = ProximityVoiceManager.decodeMuLaw(muLaw)
                    val delivery = VoiceDelivery.fromWire(obj.optString("delivery"))
                    val isRadioDelivery = delivery == VoiceDelivery.RADIO
                    val alsoOnRadio = obj.optBoolean("alsoOnRadio", false)
                    val seq = obj.optInt("seq", -1)
                    val ts = obj.optLong("timestampMs", System.currentTimeMillis())

                    // Rate-limited entity noise if speaker is nearby in same level
                    if (lvlId == localLevelId) {
                        val now = System.currentTimeMillis()
                        val prev = lastPeerNoiseMs[uid] ?: 0L
                        if (now - prev >= 650L) {
                            lastPeerNoiseMs[uid] = now
                            callbacks.onVoiceNoiseAt(px, pz, if (isRadioDelivery) 12f else 15f)
                        }
                    }

                    callbacks.onRemoteVoiceFrame(
                        senderId = uid,
                        levelId = lvlId,
                        x = px,
                        z = pz,
                        isRadio = isRadioDelivery,
                        alsoOnRadio = alsoOnRadio,
                        inAnomaly = obj.optBoolean("inAnomaly", false),
                        seq = seq,
                        timestampMs = ts,
                        pcmBytes = pcm
                    )
                }
            }
        } catch (e: Exception) {
            Log.w("CloudOnline", "Error parsing sector message: ${e.message}")
        }
    }

    private fun applyPoseToPeer(peer: OnlinePeer, obj: JSONObject) {
        val x = obj.optDouble("x", peer.targetX.toDouble()).toFloat()
        val y = obj.optDouble("y", peer.targetY.toDouble()).toFloat()
        val z = obj.optDouble("z", peer.targetZ.toDouble()).toFloat()
        val yaw = obj.optDouble("yaw", peer.targetYaw.toDouble()).toFloat()
        val pitch = obj.optDouble("pitch", peer.targetPitch.toDouble()).toFloat()
        val seatY = obj.optDouble("seatY", peer.targetSeatY.toDouble()).toFloat()
        peer.levelId = obj.optInt("levelId", peer.levelId)
        peer.targetX = x
        peer.targetY = y
        peer.targetZ = z
        peer.targetYaw = yaw
        peer.targetPitch = pitch
        peer.targetSeatY = seatY
        peer.flags = obj.optInt("flags", peer.flags)
        val eqOrd = obj.optInt("eq", -1)
        peer.equippedItem = ItemType.entries.getOrNull(eqOrd)
        val postOrd = obj.optInt("posture", 0)
        peer.posture = FurniturePosture.entries.getOrNull(postOrd) ?: FurniturePosture.NONE
        if (!peer.initialized) {
            peer.curX = x
            peer.curY = y
            peer.curZ = z
            peer.curYaw = yaw
            peer.curPitch = pitch
            peer.curSeatY = seatY
            peer.initialized = true
        }
    }

    private fun lerpAngle(from: Float, to: Float, t: Float): Float {
        var diff = (to - from) % (2f * PI.toFloat())
        if (diff > PI.toFloat()) diff -= 2f * PI.toFloat()
        if (diff < -PI.toFloat()) diff += 2f * PI.toFloat()
        return from + diff * t
    }
}
