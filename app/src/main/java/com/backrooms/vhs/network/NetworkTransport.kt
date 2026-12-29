package com.backrooms.vhs.network

/**
 * Role of this device inside a multiplayer session.
 */
enum class NetworkRole {
    NONE,
    HOST,
    CLIENT
}

/**
 * Transport mode selected in the Multiplayer overlay.
 */
enum class ConnectionMode(val label: String) {
    LAN("LAN Wi-Fi"),
    ONLINE("Online / IP")
}

/**
 * Connection lifecycle exposed to Compose UI.
 */
enum class MultiplayerConnectionState {
    IDLE,
    HOSTING,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR
}

/**
 * Room discovered on the local Wi-Fi network via NsdManager (mDNS) or returned by a SignalingClient.
 */
data class DiscoveredRoom(
    val id: String,
    val roomName: String,
    val hostAddress: String,
    val tcpPort: Int,
    val currentPlayers: Int = 1,
    val maxPlayers: Int = 4,
    val levelId: Int = 0
)

/**
 * Listener invoked by any [NetworkTransport] implementation when messages arrive.
 */
interface NetworkTransportListener {
    fun onTcpMessage(senderId: String?, message: TcpMessage)
    fun onUdpPacket(data: ByteArray, length: Int, senderIp: String, senderPort: Int)
    fun onClientConnected(clientId: String, tcpReply: (TcpMessage) -> Unit)
    fun onClientDisconnected(clientId: String, reason: String)
    fun onError(message: String)
}

/**
 * Transport abstraction decoupling game logic from LAN sockets vs. future Online relay/WebRTC.
 */
interface NetworkTransport {
    val role: NetworkRole
    val isRunning: Boolean
    val localTcpPort: Int
    val localUdpPort: Int
    val localIpAddress: String
    val roomCode: String

    fun startHost(
        roomName: String,
        maxPlayers: Int,
        mode: ConnectionMode,
        levelId: Int,
        listener: NetworkTransportListener
    ): Boolean

    fun connectClient(
        hostAddress: String,
        tcpPort: Int,
        joinMessage: TcpMessage.Join,
        listener: NetworkTransportListener
    )

    fun sendTcpToHost(message: TcpMessage)
    fun sendTcpToClient(clientId: String, message: TcpMessage)
    fun broadcastTcp(message: TcpMessage, excludeClientId: String? = null)

    fun sendUdpToHost(data: ByteArray)
    fun sendUdpToClient(clientId: String, data: ByteArray): Boolean
    fun broadcastUdp(data: ByteArray, excludeClientId: String? = null)

    fun bindClientUdpEndpoint(clientId: String, ip: String, udpPort: Int)
    fun bindHostUdpEndpoint(hostIp: String, hostUdpPort: Int)

    fun shutdown(reason: String = "")
}

/**
 * Decoupled signaling contract for future Online relay / Cloudflare Worker / WebRTC rooms
 * when Host is behind NAT. LAN discovery uses NsdManager directly and does not require this.
 */
interface SignalingClient {
    suspend fun registerRoom(roomName: String, localCode: String, maxPlayers: Int): Result<String>
    suspend fun resolveRoomCode(code: String): Result<DiscoveredRoom>
    suspend fun unregisterRoom(roomCode: String)
}

/**
 * Default local-mode signaling client that transparently supports direct IP:Port and hex room codes.
 * Swap with an HTTP/WebSocket relay client when deploying a backend server.
 */
class DirectSignalingClient : SignalingClient {
    override suspend fun registerRoom(roomName: String, localCode: String, maxPlayers: Int): Result<String> {
        return Result.success(localCode)
    }

    override suspend fun resolveRoomCode(code: String): Result<DiscoveredRoom> {
        val parsed = NetworkProtocol.decodeAddressOrRoomCode(code)
            ?: return Result.failure(IllegalArgumentException("Código o IP:Puerto inválido"))
        return Result.success(
            DiscoveredRoom(
                id = "${parsed.first}:${parsed.second}",
                roomName = "Sala directa",
                hostAddress = parsed.first,
                tcpPort = parsed.second
            )
        )
    }

    override suspend fun unregisterRoom(roomCode: String) = Unit
}
