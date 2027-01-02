package com.backrooms.vhs.network

import android.util.Base64
import android.util.Log
import com.backrooms.vhs.audio.ActiveSpeakerInfo
import com.backrooms.vhs.audio.ProximityVoiceManager
import com.backrooms.vhs.audio.RadioBand
import com.backrooms.vhs.audio.RadioFrequency
import com.backrooms.vhs.game.BuildModeManager
import com.backrooms.vhs.game.EntityAI
import com.backrooms.vhs.game.EntityBehavior
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.PlayerVisualState
import com.backrooms.vhs.map.PlacedStructureRecord
import com.backrooms.vhs.world.ChunkManager
import com.backrooms.vhs.world.Level1EntityKind
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import org.json.JSONArray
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
    fun onRemoteContainerState(level: LevelType, propId: String, state: Int) {}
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
    fun onRemoteFlareThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float, grounded: Boolean = false) {}
    fun onRemoteCanThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float = 18f, bounced: Boolean = false) {}
    fun onRemoteExtinguisherUsed(level: LevelType, ox: Float, oy: Float, oz: Float, fx: Float, fz: Float, blindEntity: Boolean) {}
    fun onRemoteSmokeCloud(level: LevelType, x: Float, y: Float, z: Float, radius: Float, maxRadius: Float, lifeLeft: Float, maxLife: Float) {}
    fun onRemoteChalkPlaced(level: LevelType, mark: com.backrooms.vhs.game.ChalkMark) {}
    fun onRemoteNotePlaced(level: LevelType, note: com.backrooms.vhs.game.WorldNote) {}
    fun onRemoteNoteRemoved(level: LevelType, noteId: String) {}
    fun onRemoteEntityBlind(level: LevelType, durationSec: Float) {}
    fun onServerDoorBang(level: LevelType, x: Float, z: Float) {}
    fun onServerPlayerCaught(level: LevelType, targetUserId: String, x: Float, z: Float) {}
    fun onServerHowlerHit(level: LevelType, targetUserId: String, damage: Float, x: Float, z: Float) {}
    fun onServerEntityBlinded(level: LevelType, durationSec: Float) {}
    fun onServerPowerCycle(state: com.backrooms.vhs.world.Level1PowerState, cycleId: Int, remainingSec: Float) {}
    fun onServerLevel1Entities(entities: List<com.backrooms.vhs.game.Level1EntityManager.ServerL1EntitySnap>) {}
    fun onServerLevel1Hit(targetUserId: String, kind: Level1EntityKind, damage: Float, sanityDrain: Float, x: Float, z: Float) {}
    fun onServerTradeResult(outpostKey: String, offerId: String, ok: Boolean, message: String, remainingStock: Int, cycleId: Int, stockJson: JSONObject?) {}
    fun onServerTradeStockSync(outpostKey: String, cycleId: Int, stockJson: JSONObject?) {}
    fun onServerBarricadeState(structureId: String, hp: Float, maxHp: Float, destroyed: Boolean) {}
    fun onNavGridUploadNeeded(level: LevelType) {}
    fun onEntityAuthorityChanged(isAuthoritative: Boolean) {}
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

    // Sincronización de entidad: autoritativa en servidor cuando SectorRoom envía serverAuth=true;
    // fallback automático a elección determinista de líder si el Worker desplegado aún es anterior.
    @Volatile var isServerAuthoritative: Boolean = false
        private set
    @Volatile private var isEntityLeader: Boolean = true
    @Volatile private var lastEntitySendMs: Long = 0L
    @Volatile private var lastClientNoiseSendMs: Long = 0L
    @Volatile private var localFloor: Int = 0
    @Volatile private var localHidden: Boolean = false
    @Volatile private var localInDark: Boolean = false
    @Volatile private var localCreative: Boolean = false
    private val uploadedNavKeys = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var remoteEntityInitialized: Boolean = false
    @Volatile private var remoteEntityLevelId: Int = 0
    @Volatile private var remoteEntityTargetX: Float = 0f
    @Volatile private var remoteEntityTargetZ: Float = 0f
    @Volatile private var remoteEntityTargetYaw: Float = 0f
    @Volatile private var remoteEntitySpeed: Float = 0f
    @Volatile private var remoteEntityHeadLookDeg: Float = 0f
    @Volatile private var remoteEntityDoorBreak: Float = 0f
    @Volatile private var remoteEntityBehavior: EntityBehavior = EntityBehavior.PATROL
    @Volatile private var remoteEntityBlinded: Boolean = false
    @Volatile private var remoteEntityL1Kind: Level1EntityKind? = null

    // Authoritative Level 0 Howler state received from SectorRoom
    @Volatile private var remoteHowlerActive: Boolean = false
    @Volatile private var remoteHowlerId: String = "howler_l0"
    @Volatile private var remoteHowlerState: String = "PATROL"
    @Volatile private var remoteHowlerX: Float = 0f
    @Volatile private var remoteHowlerZ: Float = 0f
    @Volatile private var remoteHowlerYaw: Float = 0f
    @Volatile private var remoteHowlerTargetX: Float = 0f
    @Volatile private var remoteHowlerTargetZ: Float = 0f
    @Volatile private var remoteHowlerBlindedUntil: Long = 0L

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
        remoteEntityInitialized = false
        isServerAuthoritative = false
        isEntityLeader = true
        uploadedNavKeys.clear()
        peers.clear()
        callbacks.onEntityAuthorityChanged(true)
        syncClient.disconnectSectorRoom()
    }

    private fun refreshEntityAuthority() {
        if (!active || !connected || localUserId.isBlank()) {
            if (!isEntityLeader) {
                isEntityLeader = true
                callbacks.onEntityAuthorityChanged(true)
            }
            return
        }
        if (isServerAuthoritative) {
            if (isEntityLeader) {
                isEntityLeader = false
                callbacks.onEntityAuthorityChanged(false)
            }
            return
        }
        val now = System.currentTimeMillis()
        var smallestId = localUserId
        for ((uid, peer) in peers) {
            if (peer.levelId == localLevelId && now - peer.lastHeardMs <= 18_000L && uid < smallestId) {
                smallestId = uid
            }
        }
        val shouldLead = (smallestId == localUserId)
        if (shouldLead != isEntityLeader) {
            isEntityLeader = shouldLead
            callbacks.onEntityAuthorityChanged(shouldLead)
        }
    }

    private fun applyEntityJson(obj: JSONObject) {
        val lvlId = obj.optInt("levelId", localLevelId)
        if (lvlId != localLevelId) return
        remoteEntityLevelId = lvlId
        remoteEntityTargetX = obj.optDouble("x", remoteEntityTargetX.toDouble()).toFloat()
        remoteEntityTargetZ = obj.optDouble("z", remoteEntityTargetZ.toDouble()).toFloat()
        remoteEntityTargetYaw = obj.optDouble("yaw", remoteEntityTargetYaw.toDouble()).toFloat()
        remoteEntitySpeed = obj.optDouble("speed", 0.0).toFloat()
        remoteEntityHeadLookDeg = obj.optDouble("headDeg", 0.0).toFloat()
        remoteEntityDoorBreak = obj.optDouble("doorBreak", 0.0).toFloat()
        val behOrd = obj.optInt("behavior", EntityBehavior.PATROL.ordinal)
        remoteEntityBehavior = EntityBehavior.entries.getOrElse(behOrd) { EntityBehavior.PATROL }
        remoteEntityBlinded = obj.optBoolean("blinded", false)
        val kindOrd = obj.optInt("l1Kind", -1)
        remoteEntityL1Kind = if (kindOrd >= 0) Level1EntityKind.entries.getOrNull(kindOrd) else null
        remoteEntityInitialized = true
    }

    private fun applyHowlerJson(obj: JSONObject) {
        if (localLevelId != LevelType.LEVEL_0.id) return
        val activeNow = obj.optBoolean("active", true)
        remoteHowlerActive = activeNow
        if (!activeNow) return
        val id = obj.optString("id")
        if (id.isNotBlank()) remoteHowlerId = id
        remoteHowlerState = obj.optString("state", "PATROL")
        remoteHowlerX = obj.optDouble("x", remoteHowlerX.toDouble()).toFloat()
        remoteHowlerZ = obj.optDouble("z", remoteHowlerZ.toDouble()).toFloat()
        remoteHowlerYaw = obj.optDouble("yaw", remoteHowlerYaw.toDouble()).toFloat()
        remoteHowlerTargetX = obj.optDouble("targetX", remoteHowlerX.toDouble()).toFloat()
        remoteHowlerTargetZ = obj.optDouble("targetZ", remoteHowlerZ.toDouble()).toFloat()
        remoteHowlerBlindedUntil = obj.optLong("blindedUntil", 0L)
    }

    private var hasSentPose = false
    private var lastSentPoseX = 0f
    private var lastSentPoseY = 0f
    private var lastSentPoseZ = 0f
    private var lastSentPoseYaw = 0f
    private var lastSentPosePitch = 0f
    private var lastSentPoseFlags = 0
    private var lastSentPoseLevel = -1
    private var lastSentPoseFloor = 0
    private var lastSentPoseEq = -2
    private var lastSentPosePosture = -1
    private var lastSentPoseHidden = false
    private var lastSentPoseDark = false
    private var lastSentPoseCreative = false

    private fun buildCurrentPoseFlags(st: PlayerVisualState): Int {
        var flags = 0
        if (st.isMoving) flags = flags or UdpPlayerPose.FLAG_MOVING
        if (st.isRunning) flags = flags or UdpPlayerPose.FLAG_RUNNING
        if (st.isCrouching) flags = flags or UdpPlayerPose.FLAG_CROUCHING
        if (st.isJumping) flags = flags or UdpPlayerPose.FLAG_JUMPING
        if (st.flashlightOn) flags = flags or UdpPlayerPose.FLAG_FLASHLIGHT
        if (lastLocalSpeaking && !lastLocalRadioTx) flags = flags or UdpPlayerPose.FLAG_SPEAKING
        // Never include FLAG_RADIO_TX in global pose broadcasts (protects private frequencies)
        return flags
    }

    private fun sendPoseIfNeeded(nowMs: Long) {
        if (!active || !connected) return
        val st = lastLocalState ?: return
        val elapsed = nowMs - lastPoseSendMs
        if (elapsed < 80L) return

        val flags = buildCurrentPoseFlags(st)
        val eqOrd = st.equippedItem?.ordinal ?: -1
        val postureOrd = st.posture.ordinal

        val shouldSend = if (!hasSentPose || elapsed >= 1000L) {
            true
        } else {
            val dx = st.x - lastSentPoseX
            val dy = st.y - lastSentPoseY
            val dz = st.z - lastSentPoseZ
            val distSq = dx * dx + dy * dy + dz * dz
            val dYaw = kotlin.math.abs(st.yaw - lastSentPoseYaw)
            val dPitch = kotlin.math.abs(st.pitch - lastSentPosePitch)
            distSq >= 0.0016f || // >= 4 cm movement
                dYaw >= 0.035f || // >= ~2 deg turn
                dPitch >= 0.035f ||
                flags != lastSentPoseFlags ||
                localLevelId != lastSentPoseLevel ||
                localFloor != lastSentPoseFloor ||
                eqOrd != lastSentPoseEq ||
                postureOrd != lastSentPosePosture ||
                localHidden != lastSentPoseHidden ||
                localInDark != lastSentPoseDark ||
                localCreative != lastSentPoseCreative
        }
        if (shouldSend) {
            sendPoseNow()
        }
    }

    private fun sendPoseNow() {
        if (!active || !connected) return
        val st = lastLocalState ?: return
        lastPoseSendMs = System.currentTimeMillis()
        val flags = buildCurrentPoseFlags(st)
        val eqOrd = st.equippedItem?.ordinal ?: -1
        val postureOrd = st.posture.ordinal

        hasSentPose = true
        lastSentPoseX = st.x
        lastSentPoseY = st.y
        lastSentPoseZ = st.z
        lastSentPoseYaw = st.yaw
        lastSentPosePitch = st.pitch
        lastSentPoseFlags = flags
        lastSentPoseLevel = localLevelId
        lastSentPoseFloor = localFloor
        lastSentPoseEq = eqOrd
        lastSentPosePosture = postureOrd
        lastSentPoseHidden = localHidden
        lastSentPoseDark = localInDark
        lastSentPoseCreative = localCreative

        val obj = JSONObject()
            .put("type", "pose")
            .put("levelId", localLevelId)
            .put("floor", localFloor)
            .put("x", st.x.toDouble())
            .put("y", st.y.toDouble())
            .put("z", st.z.toDouble())
            .put("yaw", st.yaw.toDouble())
            .put("pitch", st.pitch.toDouble())
            .put("flags", flags)
            .put("hidden", localHidden)
            .put("inDark", localInDark)
            .put("creative", localCreative)
            .put("eq", eqOrd)
            .put("posture", postureOrd)
            .put("seatY", st.seatY.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendNavGrid(snapshot: ChunkManager.ChunkNavSnapshot, force: Boolean = false) {
        if (!active || !connected || !isServerAuthoritative) return
        val key = "${snapshot.levelId}:${snapshot.floor}:${snapshot.chunkX}:${snapshot.chunkZ}"
        if (!force && !uploadedNavKeys.add(key)) return
        if (force) uploadedNavKeys.add(key)

        val doorsArr = JSONArray()
        for (d in snapshot.doors) {
            doorsArr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("mx", d.mx.toDouble())
                    .put("mz", d.mz.toDouble())
                    .put("open", d.open)
            )
        }
        val bitsB64 = Base64.encodeToString(snapshot.maskBytes, Base64.NO_WRAP)
        val obj = JSONObject()
            .put("type", "nav_grid")
            .put("levelId", snapshot.levelId)
            .put("floor", snapshot.floor)
            .put("cx", snapshot.chunkX)
            .put("cz", snapshot.chunkZ)
            .put("bits", bitsB64)
            .put("force", force)
            .put("doors", doorsArr)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendNoiseEvent(
        type: com.backrooms.vhs.game.NoiseType,
        x: Float,
        z: Float,
        radius: Float,
        priority: Int,
        ts: Long = System.currentTimeMillis()
    ) {
        if (!active || !connected || !isServerAuthoritative) return
        val now = System.currentTimeMillis()
        // High-priority impacts (empty_can, dismantle) bypass low-priority footstep throttle
        val minInterval = if (priority >= 4) 120L else 260L
        if (now - lastClientNoiseSendMs < minInterval) return
        lastClientNoiseSendMs = now
        val obj = JSONObject()
            .put("type", "noise_event")
            .put("noiseType", type.wireId)
            .put("x", x.toDouble())
            .put("z", z.toDouble())
            .put("radius", radius.toDouble())
            .put("priority", priority)
            .put("ts", ts)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendEntityBlind(entityId: String, x: Float, z: Float, dirX: Float, dirZ: Float) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "entity_blind")
            .put("entityId", entityId)
            .put("source", "extinguisher")
            .put("x", x.toDouble())
            .put("z", z.toDouble())
            .put("dirX", dirX.toDouble())
            .put("dirZ", dirZ.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun tickFrame(
        dt: Float,
        localState: PlayerVisualState,
        localLevel: LevelType,
        inAnomaly: Boolean,
        isSpeaking: Boolean,
        isRadioTx: Boolean,
        entityAI: EntityAI? = null,
        howlerAI: com.backrooms.vhs.game.HowlerAI? = null,
        floor: Int = 0,
        isHidden: Boolean = false,
        inDark: Boolean = false,
        isCreative: Boolean = false
    ): List<PlayerVisualState> {
        localLevelId = localLevel.id
        localFloor = floor
        localHidden = isHidden
        localInDark = inDark
        localCreative = isCreative
        localX = localState.x
        localZ = localState.z
        localInAnomaly = inAnomaly
        lastLocalState = localState
        lastLocalSpeaking = isSpeaking
        lastLocalRadioTx = isRadioTx

        if (!active) return emptyList()

        val now = System.currentTimeMillis()
        // Send pose up to ~12.5 Hz when moving/changing state, or 1 Hz keepalive when still
        if (connected) {
            sendPoseIfNeeded(now)
        }

        // Sync Level 0 Howler (server-authoritative SectorRoom) OR Level 1 EntityAI
        refreshEntityAuthority()
        if (localLevel == LevelType.LEVEL_0 && howlerAI != null && connected && isServerAuthoritative) {
            howlerAI.applyNetworkSnapshot(
                id = remoteHowlerId,
                activeOnServer = remoteHowlerActive,
                wireState = remoteHowlerState,
                nx = remoteHowlerX,
                nz = remoteHowlerZ,
                nyaw = remoteHowlerYaw,
                tX = remoteHowlerTargetX,
                tZ = remoteHowlerTargetZ,
                blindedUntil = remoteHowlerBlindedUntil,
                dt = dt
            )
        } else if (localLevel == LevelType.LEVEL_1 && entityAI != null && connected) {
            if (!isServerAuthoritative && isEntityLeader && now - lastEntitySendMs >= 80L) {
                lastEntitySendMs = now
                val eObj = JSONObject()
                    .put("type", "entity_state")
                    .put("levelId", localLevel.id)
                    .put("x", entityAI.x.toDouble())
                    .put("z", entityAI.z.toDouble())
                    .put("yaw", entityAI.yawRad.toDouble())
                    .put("speed", entityAI.currentSpeed.toDouble())
                    .put("headDeg", entityAI.headLookOffsetDeg.toDouble())
                    .put("doorBreak", entityAI.doorBreakProgress.toDouble())
                    .put("behavior", entityAI.behavior.ordinal)
                    .put("blinded", entityAI.blindedTimer > 0f)
                    .put("l1Kind", entityAI.level1Kind?.ordinal ?: -1)
                syncClient.sendSectorMessage(eObj.toString())
            } else if (!isEntityLeader && remoteEntityInitialized && remoteEntityLevelId == localLevel.id) {
                val distJump = kotlin.math.hypot(remoteEntityTargetX - entityAI.x, remoteEntityTargetZ - entityAI.z)
                val alpha = if (distJump > 12f) 1f else (dt * 12f).coerceIn(0f, 1f)
                val nx = entityAI.x + (remoteEntityTargetX - entityAI.x) * alpha
                val nz = entityAI.z + (remoteEntityTargetZ - entityAI.z) * alpha
                val nyaw = lerpAngle(entityAI.yawRad, remoteEntityTargetYaw, alpha)
                entityAI.applyNetworkState(
                    nx = nx,
                    nz = nz,
                    nyaw = nyaw,
                    nBehavior = remoteEntityBehavior,
                    nBlinded = remoteEntityBlinded,
                    nSpeed = remoteEntitySpeed,
                    nHeadLookDeg = remoteEntityHeadLookDeg,
                    nDoorBreakProgress = remoteEntityDoorBreak,
                    nLevel1Kind = remoteEntityL1Kind
                )
            }
        }

        // Prune stale peers and refresh HUD pills (~5 Hz)
        if (now - lastUiRefreshMs >= 200L) {
            lastUiRefreshMs = now
            peers.entries.removeIf { (_, p) -> now - p.lastHeardMs > 18_000L }
            refreshEntityAuthority()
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

    fun broadcastContainerState(level: LevelType, propId: String, state: Int) {
        if (!active || !connected) return
        val clamped = state.coerceIn(0, 2)
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "container_state")
            .put("levelId", level.id)
            .put("propId", propId)
            .put("state", clamped)
        syncClient.sendSectorMessage(obj.toString())
        if (clamped == 2) {
            broadcastContainerLooted(level, propId)
        }
    }

    // Sent as "voice_event" so it works immediately on already-deployed Cloudflare Workers
    // (which already relay both "voice_event" and "world_event" verbatim).
    fun broadcastFlareThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, lifeLeft: Float) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "flare")
            .put("levelId", level.id)
            .put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())
            .put("vx", vx.toDouble()).put("vy", vy.toDouble()).put("vz", vz.toDouble())
            .put("life", lifeLeft.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastCanThrown(level: LevelType, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "can")
            .put("levelId", level.id)
            .put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())
            .put("vx", vx.toDouble()).put("vy", vy.toDouble()).put("vz", vz.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastExtinguisherUsed(level: LevelType, ox: Float, oy: Float, oz: Float, fx: Float, fz: Float, blindEntity: Boolean) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "smoke")
            .put("levelId", level.id)
            .put("ox", ox.toDouble()).put("oy", oy.toDouble()).put("oz", oz.toDouble())
            .put("fx", fx.toDouble()).put("fz", fz.toDouble())
            .put("blind", blindEntity)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastChalkPlaced(level: LevelType, mark: com.backrooms.vhs.game.ChalkMark) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "chalk")
            .put("levelId", level.id)
            .put("id", mark.id)
            .put("x", mark.x.toDouble()).put("y", mark.y.toDouble()).put("z", mark.z.toDouble())
            .put("yaw", mark.yawRad.toDouble())
            .put("onWall", mark.onWall)
            .put("floor", mark.floor)
            .put("nx", mark.nx.toDouble()).put("ny", mark.ny.toDouble()).put("nz", mark.nz.toDouble())
            .put("rotDeg", mark.rotDeg.toDouble())
            .put("stickerId", mark.stickerId)
            .put("colorId", mark.colorId)
            .put("text", mark.text.take(22))
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastNotePlaced(level: LevelType, note: com.backrooms.vhs.game.WorldNote) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "note_placed")
            .put("levelId", level.id)
            .put("id", note.id)
            .put("floor", note.floor)
            .put("x", note.x.toDouble()).put("y", note.y.toDouble()).put("z", note.z.toDouble())
            .put("nx", note.nx.toDouble()).put("ny", note.ny.toDouble()).put("nz", note.nz.toDouble())
            .put("rotDeg", note.rotDeg.toDouble())
            .put("text", com.backrooms.vhs.game.NoteSanitizer.sanitize(note.text))
            .put("authorTag", note.authorTag.take(20))
            .put("isLore", note.isLore)
            .put("createdAt", note.createdAt)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastNoteRemoved(level: LevelType, noteId: String) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "note_removed")
            .put("levelId", level.id)
            .put("id", noteId)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun broadcastEntityBlind(level: LevelType, durationSec: Float) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "voice_event")
            .put("eventKind", "blind")
            .put("levelId", level.id)
            .put("dur", durationSec.toDouble())
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendTradeRequest(outpostKey: String, offerId: String) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "trade_request")
            .put("outpostKey", outpostKey)
            .put("offerId", offerId)
            .put("floor", localFloor)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendTradeStockQuery(outpostKey: String) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "trade_stock_query")
            .put("outpostKey", outpostKey)
            .put("floor", localFloor)
        syncClient.sendSectorMessage(obj.toString())
    }

    fun sendBarricadeState(structureId: String, hp: Float, maxHp: Float, destroyed: Boolean) {
        if (!active || !connected) return
        val obj = JSONObject()
            .put("type", "barricade_state")
            .put("levelId", localLevelId)
            .put("floor", localFloor)
            .put("structureId", structureId)
            .put("hp", hp.toDouble())
            .put("maxHp", maxHp.toDouble())
            .put("destroyed", destroyed)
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
                    val serverAuthNow = obj.optBoolean("serverAuth", false)
                    if (serverAuthNow != isServerAuthoritative) {
                        isServerAuthoritative = serverAuthNow
                        uploadedNavKeys.clear()
                    }
                    obj.optJSONArray("peers")?.let { arr ->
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
                    }
                    obj.optJSONObject("entity")?.let { applyEntityJson(it) }
                    obj.optJSONObject("howler")?.let { applyHowlerJson(it) }
                    obj.optJSONObject("powerCycle")?.let { parsePowerCycleJson(it) }
                    obj.optJSONArray("l1Entities")?.let { parseLevel1EntitiesArray(it) }
                    obj.optJSONArray("chalkMarks")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val cm = arr.optJSONObject(i) ?: continue
                            handleWorldEventJson(cm)
                        }
                    }
                    obj.optJSONArray("worldNotes")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val wn = arr.optJSONObject(i) ?: continue
                            handleWorldEventJson(wn)
                        }
                    }
                    obj.optJSONArray("activeFlares")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val fl = arr.optJSONObject(i) ?: continue
                            val lvl = LevelType.entries.firstOrNull { it.id == fl.optInt("levelId", localLevelId) } ?: continue
                            callbacks.onRemoteFlareThrown(
                                level = lvl,
                                x = fl.optDouble("x", 0.0).toFloat(),
                                y = fl.optDouble("y", 0.08).toFloat(),
                                z = fl.optDouble("z", 0.0).toFloat(),
                                vx = fl.optDouble("vx", 0.0).toFloat(),
                                vy = fl.optDouble("vy", 0.0).toFloat(),
                                vz = fl.optDouble("vz", 0.0).toFloat(),
                                lifeLeft = fl.optDouble("lifeLeft", 15.0).toFloat(),
                                grounded = fl.optBoolean("grounded", false)
                            )
                        }
                    }
                    obj.optJSONArray("activeCans")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val cn = arr.optJSONObject(i) ?: continue
                            val lvl = LevelType.entries.firstOrNull { it.id == cn.optInt("levelId", localLevelId) } ?: continue
                            callbacks.onRemoteCanThrown(
                                level = lvl,
                                x = cn.optDouble("x", 0.0).toFloat(),
                                y = cn.optDouble("y", 0.08).toFloat(),
                                z = cn.optDouble("z", 0.0).toFloat(),
                                vx = cn.optDouble("vx", 0.0).toFloat(),
                                vy = cn.optDouble("vy", 0.0).toFloat(),
                                vz = cn.optDouble("vz", 0.0).toFloat(),
                                lifeLeft = cn.optDouble("lifeLeft", 10.0).toFloat(),
                                bounced = cn.optBoolean("bounced", false)
                            )
                        }
                    }
                    obj.optJSONArray("activeSmoke")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val sm = arr.optJSONObject(i) ?: continue
                            val lvl = LevelType.entries.firstOrNull { it.id == sm.optInt("levelId", localLevelId) } ?: continue
                            callbacks.onRemoteSmokeCloud(
                                level = lvl,
                                x = sm.optDouble("x", 0.0).toFloat(),
                                y = sm.optDouble("y", 0.8).toFloat(),
                                z = sm.optDouble("z", 0.0).toFloat(),
                                radius = sm.optDouble("radius", 1.2).toFloat(),
                                maxRadius = sm.optDouble("maxRadius", 3.1).toFloat(),
                                lifeLeft = sm.optDouble("lifeLeft", 4.0).toFloat(),
                                maxLife = sm.optDouble("maxLife", 6.5).toFloat()
                            )
                        }
                    }
                    obj.optJSONArray("doors")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val d = arr.optJSONObject(i) ?: continue
                            val lvl = LevelType.entries.firstOrNull { it.id == d.optInt("levelId", localLevelId) } ?: continue
                            val dId = d.optString("doorId")
                            if (dId.isNotBlank()) callbacks.onRemoteDoorToggled(lvl, dId, d.optBoolean("isOpen", true))
                        }
                    }
                    refreshEntityAuthority()
                    sendPoseNow()
                    if (isServerAuthoritative) {
                        LevelType.entries.firstOrNull { it.id == localLevelId }?.let { callbacks.onNavGridUploadNeeded(it) }
                    }
                }
                "peer_joined" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val name = obj.optString("displayName", "Explorador")
                    peers.getOrPut(uid) { OnlinePeer(name = name, levelId = localLevelId) }.apply {
                        this.name = name
                        lastHeardMs = System.currentTimeMillis()
                    }
                    refreshEntityAuthority()
                    sendPoseNow()
                    callbacks.onToast("$name entró al sector")
                }
                "peer_left" -> {
                    val uid = obj.optString("userId")
                    if (uid.isNotBlank()) peers.remove(uid)
                    refreshEntityAuthority()
                }
                "pose" -> {
                    val uid = obj.optString("userId")
                    if (uid.isBlank() || uid == localUserId) return
                    val name = obj.optString("displayName", "Explorador")
                    val peer = peers.getOrPut(uid) { OnlinePeer(name = name, levelId = obj.optInt("levelId", localLevelId)) }
                    peer.name = name
                    peer.lastHeardMs = System.currentTimeMillis()
                    applyPoseToPeer(peer, obj)
                    refreshEntityAuthority()
                }
                "howler_state" -> {
                    if (obj.optBoolean("serverAuth", true) && !isServerAuthoritative) {
                        isServerAuthoritative = true
                        refreshEntityAuthority()
                        LevelType.entries.firstOrNull { it.id == localLevelId }?.let { callbacks.onNavGridUploadNeeded(it) }
                    }
                    applyHowlerJson(obj)
                }
                "entity_state" -> {
                    if (obj.optString("kind") == "howler") {
                        applyHowlerJson(obj)
                    } else if (obj.optBoolean("serverAuth", false)) {
                        if (!isServerAuthoritative) {
                            isServerAuthoritative = true
                            refreshEntityAuthority()
                            LevelType.entries.firstOrNull { it.id == localLevelId }?.let { callbacks.onNavGridUploadNeeded(it) }
                        }
                        applyEntityJson(obj)
                    } else {
                        val fromId = obj.optString("from")
                        if (fromId.isNotBlank() && fromId == localUserId) return
                        if (!isServerAuthoritative && !isEntityLeader) {
                            applyEntityJson(obj)
                        }
                    }
                }
                "entity_event" -> {
                    val kind = obj.optString("kind")
                    val lvl = LevelType.entries.firstOrNull { it.id == obj.optInt("levelId", localLevelId) } ?: return
                    when (kind) {
                        "door_bang" -> callbacks.onServerDoorBang(
                            lvl,
                            obj.optDouble("x", 0.0).toFloat(),
                            obj.optDouble("z", 0.0).toFloat()
                        )
                        "blinded" -> callbacks.onServerEntityBlinded(
                            lvl,
                            obj.optDouble("durationSec", 5.0).toFloat()
                        )
                        "howler_hit" -> callbacks.onServerHowlerHit(
                            lvl,
                            obj.optString("targetUserId"),
                            obj.optDouble("damage", 55.0).toFloat(),
                            obj.optDouble("x", 0.0).toFloat(),
                            obj.optDouble("z", 0.0).toFloat()
                        )
                        "player_caught" -> callbacks.onServerPlayerCaught(
                            lvl,
                            obj.optString("targetUserId"),
                            obj.optDouble("x", 0.0).toFloat(),
                            obj.optDouble("z", 0.0).toFloat()
                        )
                        "l1_hit" -> {
                            val kName = obj.optString("entityKind", "SKIN_STEALER")
                            val l1k = Level1EntityKind.entries.firstOrNull { it.name.equals(kName, ignoreCase = true) }
                                ?: Level1EntityKind.SKIN_STEALER
                            callbacks.onServerLevel1Hit(
                                targetUserId = obj.optString("targetUserId"),
                                kind = l1k,
                                damage = obj.optDouble("damage", 35.0).toFloat(),
                                sanityDrain = obj.optDouble("sanityDrain", 8.0).toFloat(),
                                x = obj.optDouble("x", 0.0).toFloat(),
                                z = obj.optDouble("z", 0.0).toFloat()
                            )
                        }
                    }
                }
                "power_cycle" -> parsePowerCycleJson(obj)
                "l1_entities" -> {
                    if (obj.optBoolean("serverAuth", true) && !isServerAuthoritative) {
                        isServerAuthoritative = true
                        refreshEntityAuthority()
                        LevelType.entries.firstOrNull { it.id == localLevelId }?.let { callbacks.onNavGridUploadNeeded(it) }
                    }
                    obj.optJSONArray("entities")?.let { parseLevel1EntitiesArray(it) }
                }
                "trade_result" -> {
                    callbacks.onServerTradeResult(
                        outpostKey = obj.optString("outpostKey"),
                        offerId = obj.optString("offerId"),
                        ok = obj.optBoolean("ok", false),
                        message = obj.optString("message", ""),
                        remainingStock = obj.optInt("remainingStock", 0),
                        cycleId = obj.optInt("cycleId", 1),
                        stockJson = obj.optJSONObject("stock")
                    )
                }
                "trade_stock_sync" -> {
                    callbacks.onServerTradeStockSync(
                        outpostKey = obj.optString("outpostKey"),
                        cycleId = obj.optInt("cycleId", 1),
                        stockJson = obj.optJSONObject("stock")
                    )
                }
                "barricade_state" -> {
                    val sid = obj.optString("structureId")
                    if (sid.isNotBlank()) {
                        callbacks.onServerBarricadeState(
                            structureId = sid,
                            hp = obj.optDouble("hp", 0.0).toFloat(),
                            maxHp = obj.optDouble("maxHp", 100.0).toFloat(),
                            destroyed = obj.optBoolean("destroyed", false)
                        )
                    }
                }
                "voice_event", "world_event" -> {
                    val senderId = obj.optString("userId")
                    if (senderId.isNotBlank() && senderId == localUserId) return
                    handleWorldEventJson(obj)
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

    private fun handleWorldEventJson(obj: JSONObject) {
        val kind = obj.optString("eventKind")
        if (kind.isBlank()) return
        val lvlId = obj.optInt("levelId", localLevelId)
        val lvl = LevelType.entries.firstOrNull { it.id == lvlId } ?: return
        when (kind) {
            "container_state" -> {
                val propId = obj.optString("propId")
                if (propId.isNotBlank()) {
                    callbacks.onRemoteContainerState(lvl, propId, obj.optInt("state", 2).coerceIn(0, 2))
                }
            }
            "flare" -> callbacks.onRemoteFlareThrown(
                level = lvl,
                x = obj.optDouble("x", 0.0).toFloat(),
                y = obj.optDouble("y", 1.0).toFloat(),
                z = obj.optDouble("z", 0.0).toFloat(),
                vx = obj.optDouble("vx", 0.0).toFloat(),
                vy = obj.optDouble("vy", 0.0).toFloat(),
                vz = obj.optDouble("vz", 0.0).toFloat(),
                lifeLeft = obj.optDouble("life", 28.0).toFloat()
            )
            "can" -> callbacks.onRemoteCanThrown(
                level = lvl,
                x = obj.optDouble("x", 0.0).toFloat(),
                y = obj.optDouble("y", 1.0).toFloat(),
                z = obj.optDouble("z", 0.0).toFloat(),
                vx = obj.optDouble("vx", 0.0).toFloat(),
                vy = obj.optDouble("vy", 0.0).toFloat(),
                vz = obj.optDouble("vz", 0.0).toFloat()
            )
            "smoke" -> callbacks.onRemoteExtinguisherUsed(
                level = lvl,
                ox = obj.optDouble("ox", 0.0).toFloat(),
                oy = obj.optDouble("oy", 1.0).toFloat(),
                oz = obj.optDouble("oz", 0.0).toFloat(),
                fx = obj.optDouble("fx", 0.0).toFloat(),
                fz = obj.optDouble("fz", -1.0).toFloat(),
                blindEntity = obj.optBoolean("blind", false)
            )
            "chalk" -> {
                val id = obj.optString("id")
                if (id.isNotBlank()) {
                    val onWall = obj.optBoolean("onWall", false)
                    val yaw = obj.optDouble("yaw", 0.0).toFloat()
                    val nx = if (obj.has("nx")) obj.optDouble("nx", 0.0).toFloat() else if (onWall) kotlin.math.sin(yaw) else 0f
                    val ny = if (obj.has("ny")) obj.optDouble("ny", if (onWall) 0.0 else 1.0).toFloat() else if (onWall) 0f else 1f
                    val nz = if (obj.has("nz")) obj.optDouble("nz", 0.0).toFloat() else if (onWall) kotlin.math.cos(yaw) else 0f
                    callbacks.onRemoteChalkPlaced(
                        level = lvl,
                        mark = com.backrooms.vhs.game.ChalkMark(
                            id = id,
                            x = obj.optDouble("x", 0.0).toFloat(),
                            y = obj.optDouble("y", 0.04).toFloat(),
                            z = obj.optDouble("z", 0.0).toFloat(),
                            yawRad = yaw,
                            onWall = onWall,
                            floor = obj.optInt("floor", 0),
                            nx = nx,
                            ny = ny,
                            nz = nz,
                            rotDeg = obj.optDouble("rotDeg", Math.toDegrees(yaw.toDouble())).toFloat(),
                            stickerId = obj.optString("stickerId", com.backrooms.vhs.game.ChalkStickerKind.ARROW.id),
                            colorId = obj.optString("colorId", com.backrooms.vhs.game.ChalkColorKind.YELLOW.id),
                            text = obj.optString("text", "").take(22)
                        )
                    )
                }
            }
            "note_placed" -> {
                val id = obj.optString("id")
                val cleanText = com.backrooms.vhs.game.NoteSanitizer.sanitize(obj.optString("text", ""))
                if (id.isNotBlank() && cleanText.isNotBlank()) {
                    callbacks.onRemoteNotePlaced(
                        level = lvl,
                        note = com.backrooms.vhs.game.WorldNote(
                            id = id,
                            levelId = lvl.id,
                            floor = obj.optInt("floor", 0),
                            x = obj.optDouble("x", 0.0).toFloat(),
                            y = obj.optDouble("y", 0.02).toFloat(),
                            z = obj.optDouble("z", 0.0).toFloat(),
                            nx = obj.optDouble("nx", 0.0).toFloat(),
                            ny = obj.optDouble("ny", 1.0).toFloat(),
                            nz = obj.optDouble("nz", 0.0).toFloat(),
                            rotDeg = obj.optDouble("rotDeg", 0.0).toFloat(),
                            text = cleanText,
                            authorTag = obj.optString("authorTag", "").take(20),
                            isLore = obj.optBoolean("isLore", false),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            "note_removed" -> {
                val id = obj.optString("id")
                if (id.isNotBlank()) {
                    callbacks.onRemoteNoteRemoved(lvl, id)
                }
            }
            "blind" -> callbacks.onRemoteEntityBlind(
                level = lvl,
                durationSec = obj.optDouble("dur", 5.5).toFloat()
            )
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

    private fun parsePowerCycleJson(obj: JSONObject) {
        val rawState = obj.optString("state", "LIGHT_ON")
        val parsed = com.backrooms.vhs.world.Level1PowerState.entries.firstOrNull {
            it.name.equals(rawState, ignoreCase = true)
        } ?: com.backrooms.vhs.world.Level1PowerState.LIGHT_ON
        val cycleId = obj.optInt("cycleId", 1)
        val remSec = obj.optDouble("remainingSec", 300.0).toFloat()
        callbacks.onServerPowerCycle(parsed, cycleId, remSec)
    }

    private fun parseLevel1EntitiesArray(arr: JSONArray) {
        val list = ArrayList<com.backrooms.vhs.game.Level1EntityManager.ServerL1EntitySnap>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val id = e.optString("id")
            if (id.isBlank()) continue
            val kindStr = e.optString("kind", "SKIN_STEALER")
            val kind = Level1EntityKind.entries.firstOrNull { it.name.equals(kindStr, ignoreCase = true) }
                ?: Level1EntityKind.SKIN_STEALER
            list.add(
                com.backrooms.vhs.game.Level1EntityManager.ServerL1EntitySnap(
                    id = id,
                    kind = kind,
                    floor = e.optInt("floor", 0),
                    stateName = e.optString("state", ""),
                    x = e.optDouble("x", 0.0).toFloat(),
                    z = e.optDouble("z", 0.0).toFloat(),
                    yawRad = e.optDouble("yaw", 0.0).toFloat(),
                    targetX = e.optDouble("targetX", e.optDouble("x", 0.0)).toFloat(),
                    targetZ = e.optDouble("targetZ", e.optDouble("z", 0.0)).toFloat(),
                    speed = e.optDouble("speed", 0.0).toFloat(),
                    blindedUntilMs = e.optLong("blindedUntil", 0L),
                    stunnedUntilMs = e.optLong("stunnedUntil", 0L)
                )
            )
        }
        callbacks.onServerLevel1Entities(list)
    }

    private fun lerpAngle(from: Float, to: Float, t: Float): Float {
        var diff = (to - from) % (2f * PI.toFloat())
        if (diff > PI.toFloat()) diff -= 2f * PI.toFloat()
        if (diff < -PI.toFloat()) diff += 2f * PI.toFloat()
        return from + diff * t
    }
}
