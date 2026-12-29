package com.backrooms.vhs.network

import android.content.Context
import com.backrooms.vhs.audio.ActiveSpeakerInfo
import com.backrooms.vhs.audio.ProximityVoiceManager
import com.backrooms.vhs.game.EntityAI
import com.backrooms.vhs.game.EntityBehavior
import com.backrooms.vhs.game.FurniturePosture
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.PlayerVisualState
import com.backrooms.vhs.game.SavedSettings
import com.backrooms.vhs.world.LevelType
import com.backrooms.vhs.world.PropType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI

/**
 * Callbacks linking [MultiplayerSessionManager] back to the game engine / ViewModel.
 */
interface MultiplayerGameBridge {
    fun getWorldSeed(): Long
    fun getCurrentLevel(): LevelType
    fun getRoomStructuresSnapshot(): List<NetStructureRecord>
    fun getDoorStatesSnapshot(): Map<String, Boolean>
    fun getLootedContainersSnapshot(): List<String>

    fun onWelcomeFromHost(snapshot: TcpMessage.WelcomeSnapshot)
    fun onRemoteDoorToggle(doorId: String, levelId: Int, isOpen: Boolean)
    fun onRemoteStructurePlace(record: NetStructureRecord)
    fun onRemoteStructureRemove(structureId: String, levelId: Int)
    fun onRemoteContainerLoot(containerId: String, levelId: Int)
    fun onRemotePlayerDamage(amount: Float, x: Float, z: Float)
    fun onHostClosing(reason: String)
    fun onVoiceNoiseAt(x: Float, z: Float, radius: Float)
    fun onToast(message: String)
}

/**
 * Immutable UI snapshot exposed to Jetpack Compose overlays & HUD.
 */
data class MultiplayerUiSnapshot(
    val role: NetworkRole = NetworkRole.NONE,
    val mode: ConnectionMode = ConnectionMode.LAN,
    val connectionState: MultiplayerConnectionState = MultiplayerConnectionState.IDLE,
    val roomName: String = "Refugio VHS",
    val roomCode: String = "",
    val hostIp: String = "",
    val tcpPort: Int = NetworkProtocol.DEFAULT_TCP_PORT,
    val maxPlayers: Int = 4,
    val playerName: String = "Explorador",
    val peerCount: Int = 1,
    val peers: List<NetPeerSummary> = emptyList(),
    val discoveredRooms: List<DiscoveredRoom> = emptyList(),
    val statusError: String? = null,
    val micEnabled: Boolean = false,
    val hasMicPermission: Boolean = false,
    val localSpeaking: Boolean = false,
    val radioPttHeld: Boolean = false,
    val radioChannel: Int = 1,
    val activeSpeakers: List<ActiveSpeakerInfo> = emptyList(),
    val isCloudSectorActive: Boolean = false,
    val isCloudWsConnected: Boolean = false
)

/**
 * Coordinates Host-Client state synchronization, smooth interpolation for remote players
 * and the stalker entity, LAN mDNS discovery, and native proximity/radio voice routing.
 */
class MultiplayerSessionManager(
    context: Context,
    private val bridge: MultiplayerGameBridge
) : NetworkTransportListener {

    private class InterpolatedPeer(
        var name: String,
        var levelId: Int,
        var radioChannel: Int,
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

    val localPlayerId: String = "p_${UUID.randomUUID().toString().take(8)}"
    private val transport: LanTransport = LanTransport(context.applicationContext)
    val signalingClient: SignalingClient = DirectSignalingClient()

    private val peers = ConcurrentHashMap<String, InterpolatedPeer>()
    private val _uiState = MutableStateFlow(MultiplayerUiSnapshot())
    val uiState: StateFlow<MultiplayerUiSnapshot> = _uiState.asStateFlow()

    @Volatile var localPlayerName: String = "Explorador"
    @Volatile private var roomName: String = "Refugio VHS"
    @Volatile private var maxPlayers: Int = 4
    @Volatile private var localInAnomaly: Boolean = false
    @Volatile private var localX: Float = 0f
    @Volatile private var localZ: Float = 0f
    @Volatile private var localLevelId: Int = 0
    @Volatile private var lastPoseSendMs: Long = 0L
    @Volatile private var lastEntitySendMs: Long = 0L
    @Volatile private var lastSpeakerUiMs: Long = 0L

    // Remote entity interpolation (active when role == CLIENT)
    @Volatile private var remoteEntityLevelId: Int = 0
    @Volatile private var remoteEntityTargetX: Float = 0f
    @Volatile private var remoteEntityTargetZ: Float = 0f
    @Volatile private var remoteEntityTargetYaw: Float = 0f
    @Volatile private var remoteEntityBehavior: EntityBehavior = EntityBehavior.PATROL
    @Volatile private var remoteEntityBlinded: Boolean = false
    @Volatile private var remoteEntityInitialized: Boolean = false

    val isSessionActive: Boolean
        get() = transport.isRunning && _uiState.value.role != NetworkRole.NONE

    val isHostOrOffline: Boolean
        get() = _uiState.value.role != NetworkRole.CLIENT

    @Volatile private var externalVoiceSender: ((pcm: ByteArray, isRadio: Boolean, channel: Int, seq: Int) -> Unit)? = null
    @Volatile private var externalSessionActive: Boolean = false

    val voiceManager = ProximityVoiceManager(
        onSendVoiceFrame = { pcm, isRadio, channel, seq ->
            val ext = externalVoiceSender
            if (ext != null && externalSessionActive) {
                ext(pcm, isRadio, channel, seq)
            } else {
                handleOutgoingVoice(pcm, isRadio, channel, seq)
            }
        },
        onLocalVoiceActivity = { talking, isRadio ->
            _uiState.update { it.copy(localSpeaking = talking, radioPttHeld = isRadio && talking) }
            if (talking && _uiState.value.role == NetworkRole.HOST) {
                bridge.onVoiceNoiseAt(localX, localZ, if (isRadio) 12f else 15f)
            }
        }
    )

    fun startExternalVoiceSession(
        sender: (pcm: ByteArray, isRadio: Boolean, channel: Int, seq: Int) -> Unit
    ) {
        externalVoiceSender = sender
        externalSessionActive = true
        voiceManager.start(_uiState.value.hasMicPermission)
        _uiState.update { it.copy(isCloudSectorActive = true) }
    }

    fun stopExternalVoiceSession() {
        externalSessionActive = false
        externalVoiceSender = null
        if (!isSessionActive) {
            voiceManager.stop()
        }
        _uiState.update {
            it.copy(
                isCloudSectorActive = false,
                isCloudWsConnected = false,
                localSpeaking = false,
                radioPttHeld = false,
                activeSpeakers = if (isSessionActive) it.activeSpeakers else emptyList(),
                peerCount = if (isSessionActive) it.peerCount else 1
            )
        }
    }

    fun updateCloudVoiceUi(
        peerCount: Int,
        activeSpeakers: List<ActiveSpeakerInfo>,
        wsConnected: Boolean = false
    ) {
        if (!externalSessionActive) return
        _uiState.update {
            it.copy(
                isCloudSectorActive = true,
                isCloudWsConnected = wsConnected,
                peerCount = peerCount.coerceAtLeast(1),
                activeSpeakers = activeSpeakers
            )
        }
    }

    fun applyMicSettings(settings: SavedSettings) {
        val sourceChanged = voiceManager.micSourceMode != settings.micSourceMode
        voiceManager.micSourceMode = settings.micSourceMode
        voiceManager.micGain = settings.micGain
        voiceManager.voicePlaybackGain = settings.voicePlaybackGain
        voiceManager.micVadThreshold = settings.micVadThreshold
        voiceManager.micAlwaysTransmit = settings.micAlwaysTransmit
        if (sourceChanged) {
            voiceManager.restartCaptureForSettings(_uiState.value.hasMicPermission)
        }
    }

    fun startMicTest(enableLoopback: Boolean) {
        voiceManager.startMicTest(enableLoopback)
    }

    fun stopMicTest() {
        voiceManager.stopMicTest()
    }

    fun getMicInputLevel(): Float = voiceManager.lastInputLevel

    // --- Room Lifecycle ---

    fun startHostRoom(
        roomName: String,
        playerName: String,
        mode: ConnectionMode,
        maxPlayers: Int
    ): Boolean {
        this.roomName = roomName.trim().ifBlank { "Refugio VHS" }.take(22)
        this.localPlayerName = playerName.trim().ifBlank { "Host" }.take(16)
        this.maxPlayers = maxPlayers.coerceIn(2, 4)
        peers.clear()
        remoteEntityInitialized = false

        val ok = transport.startHost(
            roomName = this.roomName,
            maxPlayers = this.maxPlayers,
            mode = mode,
            levelId = bridge.getCurrentLevel().id,
            listener = this
        )
        if (ok) {
            voiceManager.start(_uiState.value.hasMicPermission)
            _uiState.update {
                it.copy(
                    role = NetworkRole.HOST,
                    mode = mode,
                    connectionState = MultiplayerConnectionState.HOSTING,
                    roomName = this.roomName,
                    playerName = this.localPlayerName,
                    roomCode = transport.roomCode,
                    hostIp = transport.localIpAddress,
                    tcpPort = transport.localTcpPort,
                    maxPlayers = this.maxPlayers,
                    peerCount = 1,
                    peers = emptyList(),
                    statusError = null
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    connectionState = MultiplayerConnectionState.ERROR,
                    statusError = "No se pudo abrir la sala en la red."
                )
            }
        }
        return ok
    }

    fun startLanScan() {
        _uiState.update {
            it.copy(
                connectionState = MultiplayerConnectionState.SCANNING,
                statusError = null,
                discoveredRooms = emptyList()
            )
        }
        transport.startLanDiscovery { list ->
            _uiState.update { it.copy(discoveredRooms = list) }
        }
    }

    fun stopLanScan() {
        transport.stopLanDiscovery()
        _uiState.update {
            if (it.connectionState == MultiplayerConnectionState.SCANNING) {
                it.copy(connectionState = MultiplayerConnectionState.IDLE)
            } else it
        }
    }

    fun joinRoom(hostIp: String, tcpPort: Int, playerName: String) {
        transport.stopLanDiscovery()
        this.localPlayerName = playerName.trim().ifBlank { "Explorador" }.take(16)
        peers.clear()
        remoteEntityInitialized = false
        _uiState.update {
            it.copy(
                role = NetworkRole.CLIENT,
                connectionState = MultiplayerConnectionState.CONNECTING,
                playerName = this.localPlayerName,
                hostIp = hostIp,
                tcpPort = tcpPort,
                statusError = null
            )
        }
        transport.connectClient(
            hostAddress = hostIp,
            tcpPort = tcpPort,
            joinMessage = TcpMessage.Join(
                playerId = localPlayerId,
                playerName = this.localPlayerName,
                udpPort = 0
            ),
            listener = this
        )
    }

    fun joinByCodeOrAddress(raw: String, playerName: String): Boolean {
        val parsed = NetworkProtocol.decodeAddressOrRoomCode(raw)
        if (parsed == null) {
            _uiState.update {
                it.copy(
                    connectionState = MultiplayerConnectionState.ERROR,
                    statusError = "Usa IP:Puerto o código válido"
                )
            }
            return false
        }
        joinRoom(parsed.first, parsed.second, playerName)
        return true
    }

    fun leaveSession(reason: String = "El anfitrión cerró la sala") {
        voiceManager.stop()
        transport.shutdown(reason)
        peers.clear()
        remoteEntityInitialized = false
        _uiState.update {
            it.copy(
                role = NetworkRole.NONE,
                connectionState = MultiplayerConnectionState.IDLE,
                roomCode = "",
                peerCount = 1,
                peers = emptyList(),
                statusError = null,
                localSpeaking = false,
                radioPttHeld = false,
                activeSpeakers = emptyList()
            )
        }
    }

    // --- Voice & Radio Controls ---

    fun setMicPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
        if (granted && (isSessionActive || externalSessionActive)) {
            voiceManager.ensureCaptureStarted(true)
        }
    }

    fun toggleMic() {
        val next = !voiceManager.micEnabled
        voiceManager.micEnabled = next
        _uiState.update { it.copy(micEnabled = next) }
    }

    fun setRadioPtt(held: Boolean) {
        voiceManager.radioPttHeld = held
        _uiState.update { it.copy(radioPttHeld = held && it.hasMicPermission) }
    }

    fun cycleRadioChannel() {
        val next = (voiceManager.radioChannel % 4) + 1
        voiceManager.radioChannel = next
        _uiState.update { it.copy(radioChannel = next) }
        if (isSessionActive) {
            val msg = TcpMessage.RadioChannelUpdate(localPlayerId, next)
            if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
            else transport.sendTcpToHost(msg)
        }
    }

    fun setHasRadioItem(hasRadio: Boolean) {
        voiceManager.hasRadioItem = hasRadio
        if (!hasRadio && voiceManager.radioPttHeld) {
            voiceManager.radioPttHeld = false
            _uiState.update { it.copy(radioPttHeld = false) }
        }
    }

    // --- Reliable World Event Broadcasts ---

    fun notifyDoorToggled(doorId: String, level: LevelType, isOpen: Boolean) {
        if (!isSessionActive) return
        val msg = TcpMessage.DoorToggle(doorId, level.id, isOpen)
        if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
        else transport.sendTcpToHost(msg)
    }

    fun notifyStructurePlaced(record: NetStructureRecord) {
        if (!isSessionActive) return
        val msg = TcpMessage.StructurePlace(record)
        if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
        else transport.sendTcpToHost(msg)
    }

    fun notifyStructureRemoved(structureId: String, level: LevelType) {
        if (!isSessionActive) return
        val msg = TcpMessage.StructureRemove(structureId, level.id)
        if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
        else transport.sendTcpToHost(msg)
    }

    fun notifyContainerLooted(containerId: String, level: LevelType) {
        if (!isSessionActive) return
        val msg = TcpMessage.ContainerLoot(containerId, level.id)
        if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
        else transport.sendTcpToHost(msg)
    }

    fun notifyLevelChanged(level: LevelType) {
        localLevelId = level.id
        if (!isSessionActive) return
        val msg = TcpMessage.LevelChange(localPlayerId, level.id)
        if (transport.role == NetworkRole.HOST) transport.broadcastTcp(msg)
        else transport.sendTcpToHost(msg)
    }

    // --- Per-Frame Tick: Outbound Poses, Entity Sync & Smooth Interpolation ---

    fun tickFrame(
        dt: Float,
        localState: PlayerVisualState,
        localLevel: LevelType,
        inAnomaly: Boolean,
        entity: EntityAI
    ): List<PlayerVisualState> {
        localX = localState.x
        localZ = localState.z
        localLevelId = localLevel.id
        localInAnomaly = inAnomaly

        // Keep voice engine spatial listener aligned with camera
        voiceManager.listenerX = localState.x
        voiceManager.listenerZ = localState.z
        voiceManager.listenerYawRad = localState.yaw
        voiceManager.listenerLevelId = localLevel.id
        voiceManager.listenerInAnomaly = inAnomaly
        voiceManager.entityDistanceToListener = entity.distanceTo(localState.x, localState.z)

        if (!isSessionActive) return emptyList()

        val now = System.currentTimeMillis()
        // Send local pose ~20 Hz over UDP
        if (now - lastPoseSendMs >= 50L) {
            lastPoseSendMs = now
            var flags = 0
            if (localState.isMoving) flags = flags or UdpPlayerPose.FLAG_MOVING
            if (localState.isRunning) flags = flags or UdpPlayerPose.FLAG_RUNNING
            if (localState.isCrouching) flags = flags or UdpPlayerPose.FLAG_CROUCHING
            if (localState.isJumping) flags = flags or UdpPlayerPose.FLAG_JUMPING
            if (localState.flashlightOn) flags = flags or UdpPlayerPose.FLAG_FLASHLIGHT
            if (_uiState.value.localSpeaking) flags = flags or UdpPlayerPose.FLAG_SPEAKING
            if (_uiState.value.radioPttHeld) flags = flags or UdpPlayerPose.FLAG_RADIO_TX

            val pkt = UdpPacketCodec.encodePose(
                UdpPlayerPose(
                    playerId = localPlayerId,
                    levelId = localLevel.id,
                    x = localState.x,
                    y = localState.y,
                    z = localState.z,
                    yaw = localState.yaw,
                    pitch = localState.pitch,
                    flags = flags,
                    equippedItemOrdinal = localState.equippedItem?.ordinal ?: -1,
                    postureOrdinal = localState.posture.ordinal,
                    seatY = localState.seatY
                )
            )
            if (transport.role == NetworkRole.HOST) transport.broadcastUdp(pkt)
            else transport.sendUdpToHost(pkt)
        }

        // Host broadcasts authoritative EntityAI ~15 Hz over UDP
        if (transport.role == NetworkRole.HOST && now - lastEntitySendMs >= 66L) {
            lastEntitySendMs = now
            val ePkt = UdpPacketCodec.encodeEntity(
                UdpEntityState(
                    levelId = localLevel.id,
                    x = entity.x,
                    z = entity.z,
                    yaw = entity.yawRad,
                    behaviorOrdinal = entity.behavior.ordinal,
                    blinded = entity.blindedTimer > 0f,
                    speed = entity.currentSpeed
                )
            )
            transport.broadcastUdp(ePkt)
        } else if (transport.role == NetworkRole.CLIENT && remoteEntityInitialized) {
            val alpha = (dt * 10f).coerceIn(0f, 1f)
            entity.x += (remoteEntityTargetX - entity.x) * alpha
            entity.z += (remoteEntityTargetZ - entity.z) * alpha
            entity.yawRad = lerpAngle(entity.yawRad, remoteEntityTargetYaw, alpha)
            entity.behavior = remoteEntityBehavior
            entity.blindedTimer = if (remoteEntityBlinded) 1.5f else 0f
        }

        // Periodically refresh active speaker pills (~6 Hz)
        if (now - lastSpeakerUiMs >= 160L) {
            lastSpeakerUiMs = now
            val list = voiceManager.getActiveSpeakers { id -> peers[id]?.name ?: "Explorador" }
            if (list != _uiState.value.activeSpeakers) {
                _uiState.update { it.copy(activeSpeakers = list) }
            }
        }

        // Smooth interpolation for remote player avatars in the same level
        val lerpT = (dt * 12f).coerceIn(0f, 1f)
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

    private fun handleOutgoingVoice(pcm: ByteArray, isRadio: Boolean, channel: Int, seq: Int) {
        if (!isSessionActive) return
        val pkt = UdpPacketCodec.encodeVoice(
            UdpVoiceFrame(
                senderId = localPlayerId,
                levelId = localLevelId,
                x = localX,
                z = localZ,
                isRadio = isRadio,
                radioChannel = channel,
                inAnomaly = localInAnomaly,
                sequence = seq,
                pcmBytes = pcm
            )
        )
        if (transport.role == NetworkRole.HOST) {
            transport.broadcastUdp(pkt)
        } else {
            transport.sendUdpToHost(pkt)
        }
    }

    // --- NetworkTransportListener ---

    override fun onClientConnected(clientId: String, tcpReply: (TcpMessage) -> Unit) {
        // Welcome snapshot is sent as soon as we process the Join message (with playerName + udpPort).
    }

    override fun onTcpMessage(senderId: String?, message: TcpMessage) {
        when (message) {
            is TcpMessage.Join -> {
                if (transport.role != NetworkRole.HOST) return
                val cid = senderId ?: return
                if (peers.size + 1 >= maxPlayers) {
                    transport.sendTcpToClient(cid, TcpMessage.JoinRejected("La sala está llena ($maxPlayers/$maxPlayers)"))
                    return
                }
                val newPeer = InterpolatedPeer(
                    name = message.playerName,
                    levelId = bridge.getCurrentLevel().id,
                    radioChannel = 1
                )
                peers[cid] = newPeer
                transport.bindClientUdpEndpoint(cid, "", message.udpPort)

                // Send complete authoritative world snapshot to the joining client
                val existingSummaries = ArrayList<NetPeerSummary>(peers.size + 1)
                existingSummaries.add(NetPeerSummary(localPlayerId, localPlayerName, bridge.getCurrentLevel().id, voiceManager.radioChannel))
                for ((pid, p) in peers) {
                    if (pid != cid) {
                        existingSummaries.add(NetPeerSummary(pid, p.name, p.levelId, p.radioChannel))
                    }
                }
                val welcome = TcpMessage.WelcomeSnapshot(
                    assignedPlayerId = cid,
                    roomName = roomName,
                    hostUdpPort = transport.localUdpPort,
                    seed = bridge.getWorldSeed(),
                    levelId = bridge.getCurrentLevel().id,
                    structures = bridge.getRoomStructuresSnapshot(),
                    openDoors = bridge.getDoorStatesSnapshot(),
                    lootedContainers = bridge.getLootedContainersSnapshot(),
                    peers = existingSummaries
                )
                transport.sendTcpToClient(cid, welcome)

                // Announce new player to everyone else
                val summary = NetPeerSummary(cid, message.playerName, bridge.getCurrentLevel().id, 1)
                transport.broadcastTcp(TcpMessage.PlayerJoined(summary), excludeClientId = cid)
                refreshPeerUi()
                bridge.onToast("${message.playerName} se unió a la sala")
            }

            is TcpMessage.WelcomeSnapshot -> {
                if (transport.role != NetworkRole.CLIENT) return
                transport.bindHostUdpEndpoint(_uiState.value.hostIp, message.hostUdpPort)
                peers.clear()
                for (summary in message.peers) {
                    if (summary.id == localPlayerId) continue
                    peers[summary.id] = InterpolatedPeer(summary.name, summary.levelId, summary.radioChannel)
                }
                voiceManager.start(_uiState.value.hasMicPermission)
                _uiState.update {
                    it.copy(
                        connectionState = MultiplayerConnectionState.CONNECTED,
                        roomName = message.roomName,
                        statusError = null
                    )
                }
                refreshPeerUi()
                bridge.onWelcomeFromHost(message)
            }

            is TcpMessage.JoinRejected -> {
                _uiState.update {
                    it.copy(
                        role = NetworkRole.NONE,
                        connectionState = MultiplayerConnectionState.ERROR,
                        statusError = message.reason
                    )
                }
                transport.shutdown()
            }

            is TcpMessage.PlayerJoined -> {
                if (message.peer.id == localPlayerId) return
                peers[message.peer.id] = InterpolatedPeer(message.peer.name, message.peer.levelId, message.peer.radioChannel)
                refreshPeerUi()
                bridge.onToast("${message.peer.name} se unió")
            }

            is TcpMessage.PlayerLeft -> {
                val removed = peers.remove(message.playerId)
                refreshPeerUi()
                if (removed != null) bridge.onToast("${removed.name} salió")
            }

            is TcpMessage.DoorToggle -> {
                bridge.onRemoteDoorToggle(message.doorId, message.levelId, message.isOpen)
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
            }

            is TcpMessage.StructurePlace -> {
                bridge.onRemoteStructurePlace(message.record)
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
            }

            is TcpMessage.StructureRemove -> {
                bridge.onRemoteStructureRemove(message.structureId, message.levelId)
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
            }

            is TcpMessage.ContainerLoot -> {
                bridge.onRemoteContainerLoot(message.containerId, message.levelId)
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
            }

            is TcpMessage.PlayerDamage -> {
                if (message.playerId == localPlayerId) {
                    bridge.onRemotePlayerDamage(message.amount, message.x, message.z)
                }
            }

            is TcpMessage.LevelChange -> {
                peers[message.playerId]?.levelId = message.levelId
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
                refreshPeerUi()
            }

            is TcpMessage.RadioChannelUpdate -> {
                peers[message.playerId]?.radioChannel = message.channel
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
                refreshPeerUi()
            }

            is TcpMessage.HostClosing -> {
                leaveSession()
                bridge.onHostClosing(message.reason)
            }
        }
    }

    override fun onUdpPacket(data: ByteArray, length: Int, senderIp: String, senderPort: Int) {
        if (length < 2) return
        when (data[0]) {
            NetworkProtocol.UDP_TYPE_PLAYER_POSE -> {
                val pose = UdpPacketCodec.decodePose(data, length) ?: return
                if (pose.playerId == localPlayerId) return
                val peer = peers[pose.playerId] ?: return
                if (transport.role == NetworkRole.HOST) {
                    transport.bindClientUdpEndpoint(pose.playerId, senderIp, senderPort)
                    // Relay pose to other clients
                    transport.broadcastUdp(data.copyOf(length), excludeClientId = pose.playerId)
                }
                peer.levelId = pose.levelId
                peer.targetX = pose.x
                peer.targetY = pose.y
                peer.targetZ = pose.z
                peer.targetYaw = pose.yaw
                peer.targetPitch = pose.pitch
                peer.targetSeatY = pose.seatY
                peer.flags = pose.flags
                peer.equippedItem = UdpPacketCodec.ordinalToItem(pose.equippedItemOrdinal)
                peer.posture = UdpPacketCodec.ordinalToPosture(pose.postureOrdinal)
                peer.lastHeardMs = System.currentTimeMillis()
                if (!peer.initialized) {
                    peer.curX = pose.x; peer.curY = pose.y; peer.curZ = pose.z
                    peer.curYaw = pose.yaw; peer.curPitch = pose.pitch; peer.curSeatY = pose.seatY
                    peer.initialized = true
                }
            }

            NetworkProtocol.UDP_TYPE_ENTITY_STATE -> {
                if (transport.role != NetworkRole.CLIENT) return
                val es = UdpPacketCodec.decodeEntity(data, length) ?: return
                remoteEntityLevelId = es.levelId
                remoteEntityTargetX = es.x
                remoteEntityTargetZ = es.z
                remoteEntityTargetYaw = es.yaw
                remoteEntityBehavior = UdpPacketCodec.ordinalToEntityBehavior(es.behaviorOrdinal)
                remoteEntityBlinded = es.blinded
                remoteEntityInitialized = true
            }

            NetworkProtocol.UDP_TYPE_VOICE_FRAME -> {
                val vf = UdpPacketCodec.decodeVoice(data, length) ?: return
                if (vf.senderId == localPlayerId) return
                if (transport.role == NetworkRole.HOST) {
                    // Relay voice packet to other connected clients
                    transport.broadcastUdp(data.copyOf(length), excludeClientId = vf.senderId)
                    // Emit AI sound event on Host so stalker EntityAI investigates voices/radio!
                    bridge.onVoiceNoiseAt(vf.x, vf.z, if (vf.isRadio) 12f else 15f)
                }
                voiceManager.enqueueRemoteVoice(
                    senderId = vf.senderId,
                    levelId = vf.levelId,
                    x = vf.x,
                    z = vf.z,
                    isRadio = vf.isRadio,
                    channel = vf.radioChannel,
                    senderInAnomaly = vf.inAnomaly,
                    pcmBytes = vf.pcmBytes
                )
            }
        }
    }

    override fun onClientDisconnected(clientId: String, reason: String) {
        if (clientId == "host" && _uiState.value.role == NetworkRole.CLIENT) {
            leaveSession()
            bridge.onHostClosing(reason.ifBlank { "Conexión perdida con el anfitrión" })
            return
        }
        val removed = peers.remove(clientId)
        if (transport.role == NetworkRole.HOST) {
            transport.broadcastTcp(TcpMessage.PlayerLeft(clientId, reason))
        }
        refreshPeerUi()
        if (removed != null) bridge.onToast("${removed.name} se desconectó")
    }

    override fun onError(message: String) {
        _uiState.update {
            it.copy(
                connectionState = MultiplayerConnectionState.ERROR,
                statusError = message
            )
        }
    }

    private fun refreshPeerUi() {
        val list = peers.map { (id, p) -> NetPeerSummary(id, p.name, p.levelId, p.radioChannel) }
        _uiState.update { it.copy(peers = list, peerCount = list.size + 1) }
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var diff = b - a
        while (diff > PI.toFloat()) diff -= (PI * 2.0).toFloat()
        while (diff < -PI.toFloat()) diff += (PI * 2.0).toFloat()
        return a + diff * t
    }
}
