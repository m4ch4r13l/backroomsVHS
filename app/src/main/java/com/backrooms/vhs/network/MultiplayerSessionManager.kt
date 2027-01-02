package com.backrooms.vhs.network

import android.content.Context
import android.util.Log
import com.backrooms.vhs.audio.ActiveSpeakerInfo
import com.backrooms.vhs.audio.ProximityVoiceManager
import com.backrooms.vhs.audio.RadioBand
import com.backrooms.vhs.audio.RadioFrequency
import com.backrooms.vhs.audio.RadioPreferences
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
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * Callbacks linking [MultiplayerSessionManager] back to the game engine / ViewModel.
 */
interface MultiplayerGameBridge {
    fun getWorldSeed(): Long
    fun getCurrentLevel(): LevelType
    fun getRoomStructuresSnapshot(): List<NetStructureRecord>
    fun getDoorStatesSnapshot(): Map<String, Boolean>
    fun getLootedContainersSnapshot(): List<String>
    fun getOpenedContainersSnapshot(): List<String> = emptyList()

    fun onWelcomeFromHost(snapshot: TcpMessage.WelcomeSnapshot)
    fun onRemoteDoorToggle(doorId: String, levelId: Int, isOpen: Boolean)
    fun onRemoteStructurePlace(record: NetStructureRecord)
    fun onRemoteStructureRemove(structureId: String, levelId: Int)
    fun onRemoteContainerLoot(containerId: String, levelId: Int)
    fun onRemoteContainerState(containerId: String, levelId: Int, state: Int) {}
    fun onRemotePlayerDamage(amount: Float, x: Float, z: Float)
    fun onHostClosing(reason: String)
    fun onVoiceNoiseAt(x: Float, z: Float, radius: Float)
    fun onRemoteWorldEvent(eventKind: String, levelId: Int, payloadJson: String) {}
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
    val radioEnabled: Boolean = true,
    val radioFrequency: RadioFrequency = RadioFrequency(),
    val radioFavorites: List<RadioFrequency?> = listOf(null, null, null),
    val mutedPeerIds: Set<String> = emptySet(),
    val activeSpeakers: List<ActiveSpeakerInfo> = emptyList(),
    val isCloudSectorActive: Boolean = false,
    val isCloudWsConnected: Boolean = false
)

data class RadioAuditStats(
    val sentRadioFrames: Long,
    val sentProximityFrames: Long,
    val droppedFreqMismatch: Long,
    val dedupedAsProximity: Long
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

    private class HostRadioPeerState(
        @Volatile var radioEnabled: Boolean = false,
        @Volatile var hasRadioItem: Boolean = false,
        @Volatile var band: RadioBand = RadioBand.OPEN,
        @Volatile var channelKey: String = "",
        var lastTuneOpenMs: Long = 0L,
        var openWindowStartMs: Long = 0L,
        var openWindowCount: Int = 0,
        var lastTunePrivateMs: Long = 0L,
        var privateWindowStartMs: Long = 0L,
        var privateWindowCount: Int = 0
    )

    val localPlayerId: String = "p_${UUID.randomUUID().toString().take(8)}"
    private val radioPrefs = RadioPreferences(context.applicationContext)
    private val transport: LanTransport = LanTransport(context.applicationContext)
    val signalingClient: SignalingClient = DirectSignalingClient()

    private val peers = ConcurrentHashMap<String, InterpolatedPeer>()
    private val hostRadioStates = ConcurrentHashMap<String, HostRadioPeerState>()
    private val pairProximityMode = ConcurrentHashMap<String, Boolean>()
    private val sentRadioFrames = AtomicLong(0L)
    private val sentProximityFrames = AtomicLong(0L)
    private val droppedFreqMismatch = AtomicLong(0L)
    private val dedupedAsProximity = AtomicLong(0L)
    private val hostSessionSalt: String = ByteArray(24).let { buf ->
        SecureRandom().nextBytes(buf)
        buf.joinToString("") { "%02x".format(it) }
    }
    private val lastNoiseByPeerMs = ConcurrentHashMap<String, Long>()

    @Volatile private var cloudRadioTuneSender: ((enabled: Boolean, freq: RadioFrequency) -> Unit)? = null
    @Volatile private var cloudRadioActivitySender: ((isSpeakingOnRadio: Boolean) -> Unit)? = null

    private val _uiState = MutableStateFlow(
        MultiplayerUiSnapshot(
            radioEnabled = radioPrefs.loadLastEnabled(),
            radioFrequency = radioPrefs.loadLastFrequency(),
            radioFavorites = radioPrefs.loadFavorites()
        )
    )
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

    @Volatile private var externalVoiceSender: ((pcm: ByteArray, isRadioTx: Boolean, seq: Int, timestampMs: Long) -> Unit)? = null
    @Volatile private var externalSessionActive: Boolean = false

    val voiceManager = ProximityVoiceManager(
        onSendVoiceFrame = { pcm, isRadioTx, seq, ts ->
            val ext = externalVoiceSender
            if (ext != null && externalSessionActive) {
                ext(pcm, isRadioTx, seq, ts)
            } else {
                handleOutgoingVoice(pcm, isRadioTx, seq, ts)
            }
        },
        onLocalVoiceActivity = { talking, isRadioTx ->
            _uiState.update { it.copy(localSpeaking = talking, radioPttHeld = isRadioTx && talking) }
            if (externalSessionActive) {
                cloudRadioActivitySender?.invoke(talking && isRadioTx)
            } else if (isSessionActive) {
                if (transport.role == NetworkRole.HOST) {
                    relayHostRadioActivity(localPlayerId, talking && isRadioTx)
                } else {
                    transport.sendTcpToHost(TcpMessage.RadioActivity(localPlayerId, talking && isRadioTx))
                }
            }
            if (talking && _uiState.value.role == NetworkRole.HOST) {
                bridge.onVoiceNoiseAt(localX, localZ, if (isRadioTx) 12f else 15f)
            }
        },
        context = context.applicationContext
    ).apply {
        localPlayerId = this@MultiplayerSessionManager.localPlayerId
        radioEnabled = _uiState.value.radioEnabled
    }

    fun getRadioAuditStats(): RadioAuditStats = RadioAuditStats(
        sentRadioFrames = sentRadioFrames.get(),
        sentProximityFrames = sentProximityFrames.get(),
        droppedFreqMismatch = droppedFreqMismatch.get(),
        dedupedAsProximity = dedupedAsProximity.get()
    )

    fun startExternalVoiceSession(
        sender: (pcm: ByteArray, isRadioTx: Boolean, seq: Int, timestampMs: Long) -> Unit,
        onRadioTune: ((enabled: Boolean, freq: RadioFrequency) -> Unit)? = null,
        onRadioActivity: ((isSpeakingOnRadio: Boolean) -> Unit)? = null
    ) {
        externalVoiceSender = sender
        cloudRadioTuneSender = onRadioTune
        cloudRadioActivitySender = onRadioActivity
        externalSessionActive = true
        voiceManager.radioEnabled = _uiState.value.radioEnabled
        voiceManager.start(_uiState.value.hasMicPermission)
        onRadioTune?.invoke(_uiState.value.radioEnabled, _uiState.value.radioFrequency)
        _uiState.update { it.copy(isCloudSectorActive = true) }
    }

    fun stopExternalVoiceSession() {
        externalSessionActive = false
        externalVoiceSender = null
        cloudRadioTuneSender = null
        cloudRadioActivitySender = null
        voiceManager.localPlayerId = localPlayerId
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
        wsConnected: Boolean = false,
        cloudPeers: List<NetPeerSummary> = emptyList()
    ) {
        if (!externalSessionActive) return
        _uiState.update {
            it.copy(
                isCloudSectorActive = true,
                isCloudWsConnected = wsConnected,
                peerCount = peerCount.coerceAtLeast(1),
                peers = cloudPeers,
                activeSpeakers = activeSpeakers
            )
        }
    }

    fun applyMicSettings(settings: SavedSettings) {
        val sourceChanged = voiceManager.micSourceMode != settings.micSourceMode
        val echoChanged = voiceManager.micEchoCancel != settings.micEchoCancel
        voiceManager.micSourceMode = settings.micSourceMode
        voiceManager.micGain = settings.micGain
        voiceManager.voicePlaybackGain = settings.voicePlaybackGain
        voiceManager.micVadThreshold = settings.micVadThreshold
        voiceManager.micAlwaysTransmit = settings.micAlwaysTransmit
        voiceManager.micEchoCancel = settings.micEchoCancel
        if (sourceChanged || echoChanged) {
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

    fun onAppBackgrounded() {
        voiceManager.pauseCaptureForBackground()
    }

    fun onAppForegrounded() {
        voiceManager.resumeCaptureFromBackground(_uiState.value.hasMicPermission)
    }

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
        hostRadioStates.clear()
        pairProximityMode.clear()
        remoteEntityInitialized = false
        voiceManager.localPlayerId = localPlayerId
        syncLocalHostRadioState()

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
        val active = held && _uiState.value.radioEnabled && voiceManager.hasRadioItem
        voiceManager.radioPttHeld = active
        _uiState.update { it.copy(radioPttHeld = active && it.hasMicPermission) }
    }

    fun toggleRadioPower() {
        val nextEnabled = !_uiState.value.radioEnabled
        radioPrefs.saveLastEnabled(nextEnabled)
        voiceManager.radioEnabled = nextEnabled
        if (!nextEnabled) {
            voiceManager.radioPttHeld = false
        }
        _uiState.update { it.copy(radioEnabled = nextEnabled, radioPttHeld = if (!nextEnabled) false else it.radioPttHeld) }
        dispatchRadioTune(nextEnabled, _uiState.value.radioFrequency)
    }

    fun tuneRadio(freq: RadioFrequency) {
        val normalized = when (freq.band) {
            RadioBand.OPEN -> freq.copy(openMhz = RadioFrequency.normalizeOpenMhz(freq.openMhz))
            RadioBand.PRIVATE -> {
                val clean = RadioFrequency.normalizePrivateCode(freq.privateCode)
                if (!RadioFrequency.isValidPrivateCode(clean)) {
                    bridge.onToast("El código privado debe tener 6 dígitos")
                    return
                }
                freq.copy(privateCode = clean)
            }
        }
        radioPrefs.saveLastFrequency(normalized)
        _uiState.update { it.copy(radioFrequency = normalized) }
        dispatchRadioTune(_uiState.value.radioEnabled, normalized)
    }

    fun saveRadioFavorite(slot: Int) {
        if (slot !in 0 until RadioPreferences.FAVORITE_SLOTS) return
        val current = _uiState.value.radioFrequency
        radioPrefs.saveFavorite(slot, current)
        val updated = radioPrefs.loadFavorites()
        _uiState.update { it.copy(radioFavorites = updated) }
        bridge.onToast("Favorito ${slot + 1} guardado: ${current.shortLabel()}")
    }

    fun applyRadioFavorite(slot: Int) {
        val fav = _uiState.value.radioFavorites.getOrNull(slot) ?: run {
            bridge.onToast("Favorito ${slot + 1} vacío")
            return
        }
        if (!_uiState.value.radioEnabled) {
            radioPrefs.saveLastEnabled(true)
            voiceManager.radioEnabled = true
            _uiState.update { it.copy(radioEnabled = true) }
        }
        tuneRadio(fav)
        bridge.onToast("Sintonizado: ${fav.shortLabel()}")
    }

    fun toggleMutePeer(peerId: String) {
        if (peerId.isBlank() || peerId == localPlayerId) return
        val next = _uiState.value.mutedPeerIds.toMutableSet()
        val muted = if (next.contains(peerId)) {
            next.remove(peerId)
            false
        } else {
            next.add(peerId)
            true
        }
        voiceManager.setMutedPeers(next)
        _uiState.update { it.copy(mutedPeerIds = next) }
        val name = peers[peerId]?.name ?: "Jugador"
        bridge.onToast(if (muted) "$name silenciado" else "$name desilenciado")
    }

    fun setHasRadioItem(hasRadio: Boolean) {
        voiceManager.hasRadioItem = hasRadio
        if (!hasRadio && voiceManager.radioPttHeld) {
            voiceManager.radioPttHeld = false
            _uiState.update { it.copy(radioPttHeld = false) }
        }
        if (isSessionActive) {
            dispatchRadioTune(_uiState.value.radioEnabled, _uiState.value.radioFrequency)
        }
    }

    private fun dispatchRadioTune(enabled: Boolean, freq: RadioFrequency) {
        if (externalSessionActive) {
            cloudRadioTuneSender?.invoke(enabled, freq)
        }
        if (!isSessionActive) return
        if (transport.role == NetworkRole.HOST) {
            syncLocalHostRadioState()
        } else {
            transport.sendTcpToHost(
                TcpMessage.RadioTune(
                    playerId = localPlayerId,
                    enabled = enabled,
                    band = freq.band.wire,
                    openMhz = freq.openMhz,
                    privateCode = if (freq.band == RadioBand.PRIVATE) freq.privateCode else "",
                    hasRadioItem = voiceManager.hasRadioItem
                )
            )
        }
    }

    private fun syncLocalHostRadioState() {
        val freq = _uiState.value.radioFrequency
        val enabled = _uiState.value.radioEnabled && voiceManager.hasRadioItem
        val canonical = when (freq.band) {
            RadioBand.OPEN -> "%.1f".format(RadioFrequency.normalizeOpenMhz(freq.openMhz))
            RadioBand.PRIVATE -> RadioFrequency.normalizePrivateCode(freq.privateCode)
        }
        val state = hostRadioStates.getOrPut(localPlayerId) { HostRadioPeerState() }
        state.radioEnabled = enabled
        state.hasRadioItem = voiceManager.hasRadioItem
        state.band = freq.band
        state.channelKey = if (canonical.isNotEmpty()) computeChannelKey(freq.band, canonical) else ""
    }

    private fun computeChannelKey(band: RadioBand, canonicalValue: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("$hostSessionSalt|${band.wire}|$canonicalValue".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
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

    fun notifyContainerState(containerId: String, level: LevelType, state: Int) {
        if (!isSessionActive) return
        val msg = TcpMessage.ContainerState(containerId, level.id, state.coerceIn(0, 2))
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

    fun notifyWorldEvent(eventKind: String, level: LevelType, payloadJson: String) {
        if (!isSessionActive) return
        val msg = TcpMessage.WorldEvent(eventKind, level.id, payloadJson)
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
            if (_uiState.value.localSpeaking && !_uiState.value.radioPttHeld) flags = flags or UdpPlayerPose.FLAG_SPEAKING
            // Never leak FLAG_RADIO_TX inside global pose broadcasts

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

    private fun handleOutgoingVoice(pcm: ByteArray, isRadioTx: Boolean, seq: Int, timestampMs: Long) {
        if (!isSessionActive) return
        if (transport.role == NetworkRole.HOST) {
            syncLocalHostRadioState()
            relayVoiceFromHost(
                senderId = localPlayerId,
                levelId = localLevelId,
                x = localX,
                z = localZ,
                isRadioTx = isRadioTx,
                inAnomaly = localInAnomaly,
                seq = seq,
                timestampMs = timestampMs,
                pcmBytes = pcm
            )
        } else {
            val pkt = UdpPacketCodec.encodeVoice(
                UdpVoiceFrame(
                    senderId = localPlayerId,
                    levelId = localLevelId,
                    x = localX,
                    z = localZ,
                    isRadioTx = isRadioTx,
                    delivery = if (isRadioTx) VoiceDelivery.RADIO else VoiceDelivery.PROXIMITY,
                    alsoOnRadio = false,
                    inAnomaly = localInAnomaly,
                    sequence = seq,
                    timestampMs = timestampMs,
                    pcmBytes = pcm
                )
            )
            transport.sendUdpToHost(pkt)
        }
    }

    private fun relayVoiceFromHost(
        senderId: String,
        levelId: Int,
        x: Float,
        z: Float,
        isRadioTx: Boolean,
        inAnomaly: Boolean,
        seq: Int,
        timestampMs: Long,
        pcmBytes: ByteArray
    ) {
        val senderMeta = hostRadioStates[senderId]
        val senderCanRadio = isRadioTx && senderMeta != null && senderMeta.hasRadioItem &&
            senderMeta.radioEnabled && senderMeta.channelKey.isNotEmpty()

        // 1. Deliver to every connected client with strict server-side filtering + hysteresis dedup
        for ((rxId, rxPeer) in peers) {
            if (rxId == senderId) continue
            val rxMeta = hostRadioStates[rxId]
            val sameLevel = rxPeer.levelId == levelId
            val pairKey = "$senderId->$rxId"
            val wasInProx = pairProximityMode[pairKey] ?: false
            val inProximity = if (sameLevel && rxPeer.initialized) {
                val dx = rxPeer.targetX - x
                val dz = rxPeer.targetZ - z
                val dist = sqrt(dx * dx + dz * dz)
                if (wasInProx) dist <= ProximityVoiceManager.PROXIMITY_HYSTERESIS_EXIT
                else dist <= ProximityVoiceManager.PROXIMITY_RADIUS
            } else false
            pairProximityMode[pairKey] = inProximity

            val sameFreq = senderCanRadio && rxMeta != null && rxMeta.hasRadioItem &&
                rxMeta.radioEnabled && rxMeta.channelKey.isNotEmpty() &&
                rxMeta.channelKey == senderMeta!!.channelKey

            if (inProximity) {
                val pkt = UdpPacketCodec.encodeVoice(
                    UdpVoiceFrame(
                        senderId = senderId,
                        levelId = levelId,
                        x = x,
                        z = z,
                        isRadioTx = false,
                        delivery = VoiceDelivery.PROXIMITY,
                        alsoOnRadio = sameFreq,
                        inAnomaly = inAnomaly,
                        sequence = seq,
                        timestampMs = timestampMs,
                        pcmBytes = pcmBytes
                    )
                )
                if (transport.sendUdpToClient(rxId, pkt)) {
                    sentProximityFrames.incrementAndGet()
                    if (senderCanRadio) dedupedAsProximity.incrementAndGet()
                }
            } else if (senderCanRadio) {
                if (sameFreq) {
                    val pkt = UdpPacketCodec.encodeVoice(
                        UdpVoiceFrame(
                            senderId = senderId,
                            levelId = levelId,
                            x = x,
                            z = z,
                            isRadioTx = true,
                            delivery = VoiceDelivery.RADIO,
                            alsoOnRadio = false,
                            inAnomaly = inAnomaly,
                            sequence = seq,
                            timestampMs = timestampMs,
                            pcmBytes = pcmBytes
                        )
                    )
                    if (transport.sendUdpToClient(rxId, pkt)) {
                        sentRadioFrames.incrementAndGet()
                    }
                } else {
                    droppedFreqMismatch.incrementAndGet()
                }
            }
        }

        // 2. Host itself as receiver (never loopback to self!)
        if (senderId != localPlayerId) {
            val hostMeta = hostRadioStates[localPlayerId]
            val sameLevel = localLevelId == levelId
            val pairKey = "$senderId->$localPlayerId"
            val wasInProx = pairProximityMode[pairKey] ?: false
            val inProximity = if (sameLevel) {
                val dx = localX - x
                val dz = localZ - z
                val dist = sqrt(dx * dx + dz * dz)
                if (wasInProx) dist <= ProximityVoiceManager.PROXIMITY_HYSTERESIS_EXIT
                else dist <= ProximityVoiceManager.PROXIMITY_RADIUS
            } else false
            pairProximityMode[pairKey] = inProximity

            val sameFreq = senderCanRadio && hostMeta != null && hostMeta.hasRadioItem &&
                hostMeta.radioEnabled && hostMeta.channelKey.isNotEmpty() &&
                hostMeta.channelKey == senderMeta!!.channelKey

            if (inProximity) {
                sentProximityFrames.incrementAndGet()
                if (senderCanRadio) dedupedAsProximity.incrementAndGet()
                voiceManager.enqueueRemoteVoice(
                    senderId = senderId,
                    levelId = levelId,
                    x = x,
                    z = z,
                    isRadio = false,
                    alsoOnRadio = sameFreq,
                    senderInAnomaly = inAnomaly,
                    pcmBytes = pcmBytes,
                    seq = seq,
                    timestampMs = timestampMs
                )
            } else if (senderCanRadio) {
                if (sameFreq) {
                    sentRadioFrames.incrementAndGet()
                    voiceManager.enqueueRemoteVoice(
                        senderId = senderId,
                        levelId = levelId,
                        x = x,
                        z = z,
                        isRadio = true,
                        alsoOnRadio = false,
                        senderInAnomaly = inAnomaly,
                        pcmBytes = pcmBytes,
                        seq = seq,
                        timestampMs = timestampMs
                    )
                } else {
                    droppedFreqMismatch.incrementAndGet()
                }
            }
        }

        // Lightweight audit log every ~100 drops or radio frames
        val dropped = droppedFreqMismatch.get()
        if (dropped > 0 && dropped % 100L == 0L) {
            Log.d("RadioAudit", "LAN Host stats=${getRadioAuditStats()}")
        }
    }

    private fun relayHostRadioActivity(senderId: String, speakingOnRadio: Boolean) {
        val senderMeta = hostRadioStates[senderId] ?: return
        if (!senderMeta.radioEnabled || senderMeta.channelKey.isEmpty()) return
        val msg = TcpMessage.RadioActivity(senderId, speakingOnRadio)
        for ((rxId, _) in peers) {
            if (rxId == senderId) continue
            val rxMeta = hostRadioStates[rxId] ?: continue
            if (!rxMeta.radioEnabled || rxMeta.channelKey != senderMeta.channelKey) continue
            transport.sendTcpToClient(rxId, msg)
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
                    levelId = bridge.getCurrentLevel().id
                )
                peers[cid] = newPeer
                hostRadioStates[cid] = HostRadioPeerState(
                    radioEnabled = false,
                    hasRadioItem = false,
                    band = RadioBand.OPEN,
                    channelKey = computeChannelKey(RadioBand.OPEN, "92.5")
                )
                transport.bindClientUdpEndpoint(cid, "", message.udpPort)

                // Send complete authoritative world snapshot to the joining client (no channelKey/freq)
                val existingSummaries = ArrayList<NetPeerSummary>(peers.size + 1)
                existingSummaries.add(NetPeerSummary(localPlayerId, localPlayerName, bridge.getCurrentLevel().id))
                for ((pid, p) in peers) {
                    if (pid != cid) {
                        existingSummaries.add(NetPeerSummary(pid, p.name, p.levelId))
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
                    peers = existingSummaries,
                    openedContainers = bridge.getOpenedContainersSnapshot()
                )
                transport.sendTcpToClient(cid, welcome)

                // Announce new player to everyone else
                val summary = NetPeerSummary(cid, message.playerName, bridge.getCurrentLevel().id)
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
                    peers[summary.id] = InterpolatedPeer(summary.name, summary.levelId)
                }
                voiceManager.localPlayerId = localPlayerId
                voiceManager.start(_uiState.value.hasMicPermission)
                dispatchRadioTune(_uiState.value.radioEnabled, _uiState.value.radioFrequency)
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
                peers[message.peer.id] = InterpolatedPeer(message.peer.name, message.peer.levelId)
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

            is TcpMessage.ContainerState -> {
                bridge.onRemoteContainerState(message.containerId, message.levelId, message.state)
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

            is TcpMessage.RadioTune -> {
                if (transport.role != NetworkRole.HOST) return
                val cid = senderId ?: message.playerId
                val st = hostRadioStates.getOrPut(cid) { HostRadioPeerState() }
                val now = System.currentTimeMillis()
                val band = RadioBand.fromWire(message.band)

                if (band == RadioBand.PRIVATE && message.enabled) {
                    if (now - st.lastTunePrivateMs < 1000L) {
                        transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(false, st.radioEnabled, st.band.wire, code = "RATE_LIMITED", retryAfterMs = 1000L - (now - st.lastTunePrivateMs)))
                        return
                    }
                    if (now - st.privateWindowStartMs > 15_000L) {
                        st.privateWindowStartMs = now
                        st.privateWindowCount = 0
                    }
                    if (st.privateWindowCount >= 4) {
                        transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(false, st.radioEnabled, st.band.wire, code = "RATE_LIMITED", retryAfterMs = 15_000L - (now - st.privateWindowStartMs)))
                        return
                    }
                    st.lastTunePrivateMs = now
                    st.privateWindowCount++
                } else {
                    if (now - st.lastTuneOpenMs < 250L) {
                        transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(false, st.radioEnabled, st.band.wire, code = "RATE_LIMITED", retryAfterMs = 250L - (now - st.lastTuneOpenMs)))
                        return
                    }
                    if (now - st.openWindowStartMs > 5_000L) {
                        st.openWindowStartMs = now
                        st.openWindowCount = 0
                    }
                    if (st.openWindowCount >= 8) {
                        transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(false, st.radioEnabled, st.band.wire, code = "RATE_LIMITED", retryAfterMs = 5_000L - (now - st.openWindowStartMs)))
                        return
                    }
                    st.lastTuneOpenMs = now
                    st.openWindowCount++
                }

                st.hasRadioItem = message.hasRadioItem
                if (!message.enabled) {
                    st.radioEnabled = false
                    transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(true, false, st.band.wire))
                    return
                }
                if (band == RadioBand.PRIVATE) {
                    val code = RadioFrequency.normalizePrivateCode(message.privateCode)
                    if (!RadioFrequency.isValidPrivateCode(code)) {
                        transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(false, st.radioEnabled, st.band.wire, code = "INVALID_CODE"))
                        return
                    }
                    st.band = RadioBand.PRIVATE
                    st.radioEnabled = true
                    st.channelKey = computeChannelKey(RadioBand.PRIVATE, code)
                    transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(true, true, RadioBand.PRIVATE.wire))
                } else {
                    val mhz = RadioFrequency.normalizeOpenMhz(message.openMhz)
                    st.band = RadioBand.OPEN
                    st.radioEnabled = true
                    st.channelKey = computeChannelKey(RadioBand.OPEN, "%.1f".format(mhz))
                    transport.sendTcpToClient(cid, TcpMessage.RadioTuneAck(true, true, RadioBand.OPEN.wire, openMhz = mhz))
                }
            }

            is TcpMessage.RadioTuneAck -> {
                if (!message.ok) {
                    val msg = when (message.code) {
                        "RATE_LIMITED" -> "Espera un momento antes de cambiar de frecuencia"
                        "INVALID_CODE" -> "Código privado inválido (6 dígitos)"
                        else -> "Sintonía rechazada"
                    }
                    bridge.onToast(msg)
                }
            }

            is TcpMessage.RadioActivity -> {
                if (transport.role == NetworkRole.HOST) {
                    val cid = senderId ?: message.playerId
                    relayHostRadioActivity(cid, message.isSpeakingOnRadio)
                }
            }

            is TcpMessage.WorldEvent -> {
                bridge.onRemoteWorldEvent(message.eventKind, message.levelId, message.payloadJson)
                if (transport.role == NetworkRole.HOST) {
                    transport.broadcastTcp(message, excludeClientId = senderId)
                }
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
                val sanitizedFlags = pose.flags and UdpPlayerPose.FLAG_RADIO_TX.inv()
                if (transport.role == NetworkRole.HOST) {
                    transport.bindClientUdpEndpoint(pose.playerId, senderIp, senderPort)
                    val safeBytes = UdpPacketCodec.encodePose(pose.copy(flags = sanitizedFlags))
                    transport.broadcastUdp(safeBytes, excludeClientId = pose.playerId)
                }
                peer.levelId = pose.levelId
                peer.targetX = pose.x
                peer.targetY = pose.y
                peer.targetZ = pose.z
                peer.targetYaw = pose.yaw
                peer.targetPitch = pose.pitch
                peer.targetSeatY = pose.seatY
                peer.flags = sanitizedFlags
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
                    // Rate-limited AI noise event on Host so stalker EntityAI investigates voices/radio
                    val now = System.currentTimeMillis()
                    val prev = lastNoiseByPeerMs[vf.senderId] ?: 0L
                    if (now - prev >= 650L) {
                        lastNoiseByPeerMs[vf.senderId] = now
                        bridge.onVoiceNoiseAt(vf.x, vf.z, if (vf.isRadioTx) 12f else 15f)
                    }
                    relayVoiceFromHost(
                        senderId = vf.senderId,
                        levelId = vf.levelId,
                        x = vf.x,
                        z = vf.z,
                        isRadioTx = vf.isRadioTx,
                        inAnomaly = vf.inAnomaly,
                        seq = vf.sequence,
                        timestampMs = vf.timestampMs,
                        pcmBytes = vf.pcmBytes
                    )
                } else {
                    // Client simply plays what Host already filtered (plus client safety-net dedup)
                    voiceManager.enqueueRemoteVoice(
                        senderId = vf.senderId,
                        levelId = vf.levelId,
                        x = vf.x,
                        z = vf.z,
                        isRadio = vf.delivery == VoiceDelivery.RADIO,
                        alsoOnRadio = vf.alsoOnRadio,
                        senderInAnomaly = vf.inAnomaly,
                        pcmBytes = vf.pcmBytes,
                        seq = vf.sequence,
                        timestampMs = vf.timestampMs
                    )
                }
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
        hostRadioStates.remove(clientId)
        pairProximityMode.keys.removeIf { it.startsWith("$clientId->") || it.endsWith("->$clientId") }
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
        val list = peers.map { (id, p) -> NetPeerSummary(id, p.name, p.levelId) }
        _uiState.update { it.copy(peers = list, peerCount = list.size + 1) }
    }

    private fun lerpAngle(a: Float, b: Float, t: Float): Float {
        var diff = b - a
        while (diff > PI.toFloat()) diff -= (PI * 2.0).toFloat()
        while (diff < -PI.toFloat()) diff += (PI * 2.0).toFloat()
        return a + diff * t
    }
}
