package com.backrooms.vhs.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LAN & Direct IP transport backed by TCP (reliable control) + UDP (poses, entity, voice).
 * Also provides automatic zero-config Wi-Fi room discovery via Android [NsdManager] (mDNS).
 */
class LanTransport(private val context: Context) : NetworkTransport {

    private class ClientConnection(
        val id: String,
        val socket: Socket,
        val writer: BufferedWriter,
        val writeLock: Any = Any(),
        var remoteIp: String = socket.inetAddress?.hostAddress ?: "",
        var udpPort: Int = 0
    )

    private val running = AtomicBoolean(false)
    private val sendExecutor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "BackroomsNetSend").apply { isDaemon = true }
    }

    override var role: NetworkRole = NetworkRole.NONE
        private set
    override val isRunning: Boolean get() = running.get()
    override var localTcpPort: Int = 0
        private set
    override var localUdpPort: Int = 0
        private set
    override var localIpAddress: String = "0.0.0.0"
        private set
    override var roomCode: String = ""
        private set

    private var listener: NetworkTransportListener? = null
    private var serverSocket: ServerSocket? = null
    private var clientTcpSocket: Socket? = null
    private var clientTcpWriter: BufferedWriter? = null
    private val clientWriteLock = Any()

    private var udpSocket: DatagramSocket? = null
    private var hostUdpAddr: InetAddress? = null
    private var hostUdpPort: Int = 0

    private val clients = ConcurrentHashMap<String, ClientConnection>()
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val discoveredMap = ConcurrentHashMap<String, DiscoveredRoom>()
    private var onRoomsUpdated: ((List<DiscoveredRoom>) -> Unit)? = null
    private var registeredServiceName: String? = null

    override fun startHost(
        roomName: String,
        maxPlayers: Int,
        mode: ConnectionMode,
        levelId: Int,
        listener: NetworkTransportListener
    ): Boolean {
        shutdown()
        this.listener = listener
        this.role = NetworkRole.HOST

        return try {
            // Try preferred port first, fall back to ephemeral OS port if busy.
            val tcp = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(NetworkProtocol.DEFAULT_TCP_PORT))
                }
            } catch (_: Throwable) {
                ServerSocket(0).apply { reuseAddress = true }
            }
            val udp = try {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(NetworkProtocol.DEFAULT_UDP_PORT))
                }
            } catch (_: Throwable) {
                DatagramSocket(0)
            }

            serverSocket = tcp
            udpSocket = udp
            localTcpPort = tcp.localPort
            localUdpPort = udp.localPort
            localIpAddress = resolveLocalIpv4()
            roomCode = NetworkProtocol.encodeRoomCode(localIpAddress, localTcpPort)
            running.set(true)

            startUdpReceiveLoop()
            startHostAcceptLoop(tcp)

            if (mode == ConnectionMode.LAN) {
                registerNsdService(roomName, localTcpPort, maxPlayers, levelId)
            }
            true
        } catch (t: Throwable) {
            running.set(false)
            role = NetworkRole.NONE
            listener.onError("No se pudo iniciar la sala: ${t.message ?: "error de red"}")
            false
        }
    }

    override fun connectClient(
        hostAddress: String,
        tcpPort: Int,
        joinMessage: TcpMessage.Join,
        listener: NetworkTransportListener
    ) {
        shutdown()
        this.listener = listener
        this.role = NetworkRole.CLIENT

        Thread({
            try {
                val udp = DatagramSocket(0)
                udpSocket = udp
                localUdpPort = udp.localPort
                localIpAddress = resolveLocalIpv4()

                val socket = Socket()
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(hostAddress, tcpPort), 5000)
                clientTcpSocket = socket
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                clientTcpWriter = writer
                localTcpPort = socket.localPort
                hostUdpAddr = InetAddress.getByName(hostAddress)
                running.set(true)

                startUdpReceiveLoop()

                // Send JOIN with our actual bound UDP port so Host knows where to send poses/voice
                val joinWithPort = joinMessage.copy(udpPort = localUdpPort)
                sendTcpToHost(joinWithPort)

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                while (running.get()) {
                    val line = reader.readLine() ?: break
                    val msg = TcpMessage.fromJsonLine(line) ?: continue
                    listener.onTcpMessage(senderId = "host", message = msg)
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    listener.onError("Conexión perdida: ${t.message ?: "sin respuesta"}")
                } else {
                    listener.onError("No se pudo conectar a $hostAddress:$tcpPort")
                }
            } finally {
                if (running.get()) {
                    running.set(false)
                    listener.onClientDisconnected("host", "Conexión cerrada")
                }
            }
        }, "BackroomsClientTcp").apply { isDaemon = true; start() }
    }

    override fun sendTcpToHost(message: TcpMessage) {
        val writer = clientTcpWriter ?: return
        val line = message.toJsonLine()
        sendExecutor.execute {
            try {
                synchronized(clientWriteLock) {
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun sendTcpToClient(clientId: String, message: TcpMessage) {
        val conn = clients[clientId] ?: return
        val line = message.toJsonLine()
        sendExecutor.execute {
            try {
                synchronized(conn.writeLock) {
                    conn.writer.write(line)
                    conn.writer.newLine()
                    conn.writer.flush()
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun broadcastTcp(message: TcpMessage, excludeClientId: String?) {
        val line = message.toJsonLine()
        sendExecutor.execute {
            for ((id, conn) in clients) {
                if (id == excludeClientId) continue
                try {
                    synchronized(conn.writeLock) {
                        conn.writer.write(line)
                        conn.writer.newLine()
                        conn.writer.flush()
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    override fun sendUdpToHost(data: ByteArray) {
        val sock = udpSocket ?: return
        val addr = hostUdpAddr ?: return
        val port = hostUdpPort
        if (port <= 0) return
        sendExecutor.execute {
            try {
                sock.send(DatagramPacket(data, data.size, addr, port))
            } catch (_: Throwable) {
            }
        }
    }

    override fun sendUdpToClient(clientId: String, data: ByteArray): Boolean {
        val sock = udpSocket ?: return false
        val conn = clients[clientId] ?: return false
        if (conn.udpPort !in 1..65535 || conn.remoteIp.isBlank()) return false
        val ip = conn.remoteIp
        val port = conn.udpPort
        sendExecutor.execute {
            try {
                val addr = InetAddress.getByName(ip)
                sock.send(DatagramPacket(data, data.size, addr, port))
            } catch (_: Throwable) {
            }
        }
        return true
    }

    override fun broadcastUdp(data: ByteArray, excludeClientId: String?) {
        val sock = udpSocket ?: return
        sendExecutor.execute {
            for ((id, conn) in clients) {
                if (id == excludeClientId || conn.udpPort <= 0) continue
                try {
                    val addr = InetAddress.getByName(conn.remoteIp)
                    sock.send(DatagramPacket(data, data.size, addr, conn.udpPort))
                } catch (_: Throwable) {
                }
            }
        }
    }

    override fun bindClientUdpEndpoint(clientId: String, ip: String, udpPort: Int) {
        clients[clientId]?.let {
            if (ip.isNotBlank()) it.remoteIp = ip
            if (udpPort in 1..65535) it.udpPort = udpPort
        }
    }

    override fun bindHostUdpEndpoint(hostIp: String, hostUdpPort: Int) {
        try {
            if (hostIp.isNotBlank()) {
                hostUdpAddr = InetAddress.getByName(hostIp)
            }
            if (hostUdpPort in 1..65535) {
                this.hostUdpPort = hostUdpPort
            }
        } catch (_: Throwable) {
        }
    }

    // --- NSD (mDNS) Room Discovery & Registration ---

    fun startLanDiscovery(onUpdated: (List<DiscoveredRoom>) -> Unit) {
        stopLanDiscovery()
        onRoomsUpdated = onUpdated
        discoveredMap.clear()
        onUpdated(emptyList())

        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("BackroomsVhsNsd")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
        }

        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = manager

        val discListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                stopLanDiscovery()
            }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType != NetworkProtocol.NSD_SERVICE_TYPE) return
                if (service.serviceName == registeredServiceName) return
                resolveService(manager, service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val removed = discoveredMap.entries.removeAll { it.value.roomName == decodeServiceName(service.serviceName).first || it.key == service.serviceName }
                if (removed) {
                    onRoomsUpdated?.invoke(discoveredMap.values.toList())
                }
            }
        }
        discoveryListener = discListener
        try {
            manager.discoverServices(NetworkProtocol.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener)
        } catch (_: Throwable) {
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(manager: NsdManager, service: NsdServiceInfo) {
        try {
            manager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
                override fun onServiceResolved(info: NsdServiceInfo) {
                    val ip = info.host?.hostAddress ?: return
                    val port = info.port
                    val (cleanName, levelId, maxP) = decodeServiceName(info.serviceName)
                    val room = DiscoveredRoom(
                        id = info.serviceName,
                        roomName = cleanName,
                        hostAddress = ip,
                        tcpPort = port,
                        currentPlayers = 1,
                        maxPlayers = maxP,
                        levelId = levelId
                    )
                    discoveredMap[info.serviceName] = room
                    onRoomsUpdated?.invoke(discoveredMap.values.sortedBy { it.roomName })
                }
            })
        } catch (_: Throwable) {
        }
    }

    fun stopLanDiscovery() {
        val manager = nsdManager
        val dl = discoveryListener
        if (manager != null && dl != null) {
            try {
                manager.stopServiceDiscovery(dl)
            } catch (_: Throwable) {
            }
        }
        discoveryListener = null
        try {
            multicastLock?.takeIf { it.isHeld }?.release()
        } catch (_: Throwable) {
        }
        multicastLock = null
    }

    private fun registerNsdService(roomName: String, tcpPort: Int, maxPlayers: Int, levelId: Int) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsdManager = manager
        val safeName = roomName.replace("|", "").replace(":", "").take(20).ifBlank { "Backrooms" }
        val serviceName = "BVHS|$safeName|$levelId|$maxPlayers"
        registeredServiceName = serviceName

        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = NetworkProtocol.NSD_SERVICE_TYPE
            this.port = tcpPort
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                info.setAttribute("lvl", levelId.toString())
                info.setAttribute("max", maxPlayers.toString())
            } catch (_: Throwable) {
            }
        }

        val regListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = serviceInfo.serviceName
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo?) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = Unit
        }
        registrationListener = regListener
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener)
        } catch (_: Throwable) {
        }
    }

    private fun unregisterNsdService() {
        val manager = nsdManager
        val rl = registrationListener
        if (manager != null && rl != null) {
            try {
                manager.unregisterService(rl)
            } catch (_: Throwable) {
            }
        }
        registrationListener = null
        registeredServiceName = null
    }

    private fun decodeServiceName(raw: String): Triple<String, Int, Int> {
        val parts = raw.split('|')
        return if (parts.size >= 4 && parts[0] == "BVHS") {
            Triple(
                parts[1].ifBlank { "Sala Backrooms" },
                parts[2].toIntOrNull() ?: 0,
                (parts[3].toIntOrNull() ?: 4).coerceIn(2, 4)
            )
        } else {
            Triple(raw.take(24), 0, 4)
        }
    }

    // --- Socket Loops ---

    private fun startHostAcceptLoop(tcp: ServerSocket) {
        Thread({
            while (running.get()) {
                val clientSock = try {
                    tcp.accept()
                } catch (_: Throwable) {
                    break
                }
                clientSock.tcpNoDelay = true
                handleHostClient(clientSock)
            }
        }, "BackroomsHostAccept").apply { isDaemon = true; start() }
    }

    private fun handleHostClient(socket: Socket) {
        Thread({
            var assignedId: String? = null
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                val remoteIp = socket.inetAddress?.hostAddress ?: ""

                while (running.get()) {
                    val line = reader.readLine() ?: break
                    val msg = TcpMessage.fromJsonLine(line) ?: continue
                    if (msg is TcpMessage.Join && assignedId == null) {
                        val cid = msg.playerId.take(24).ifBlank { "p_${System.nanoTime() and 0xFFFF}" }
                        assignedId = cid
                        val conn = ClientConnection(cid, socket, writer, remoteIp = remoteIp, udpPort = msg.udpPort)
                        clients[cid] = conn
                        listener?.onClientConnected(cid) { reply -> sendTcpToClient(cid, reply) }
                        listener?.onTcpMessage(senderId = cid, message = msg)
                    } else if (assignedId != null) {
                        listener?.onTcpMessage(senderId = assignedId, message = msg)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                val cid = assignedId
                if (cid != null) {
                    clients.remove(cid)
                    if (running.get()) {
                        listener?.onClientDisconnected(cid, "Desconectado")
                    }
                }
                try { socket.close() } catch (_: Throwable) {}
            }
        }, "BackroomsHostClient").apply { isDaemon = true; start() }
    }

    private fun startUdpReceiveLoop() {
        val sock = udpSocket ?: return
        Thread({
            val buf = ByteArray(4096)
            while (running.get()) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    sock.receive(packet)
                    val ip = packet.address?.hostAddress ?: ""
                    val port = packet.port
                    listener?.onUdpPacket(packet.data, packet.length, ip, port)
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }, "BackroomsUdpRecv").apply { isDaemon = true; start() }
    }

    override fun shutdown(reason: String) {
        val wasRunning = running.getAndSet(false)
        if (wasRunning && reason.isNotBlank() && role == NetworkRole.HOST) {
            val line = TcpMessage.HostClosing(reason).toJsonLine()
            for (conn in clients.values) {
                try {
                    synchronized(conn.writeLock) {
                        conn.writer.write(line)
                        conn.writer.newLine()
                        conn.writer.flush()
                    }
                } catch (_: Throwable) {}
            }
        }
        unregisterNsdService()
        stopLanDiscovery()
        for (conn in clients.values) {
            try { conn.socket.close() } catch (_: Throwable) {}
        }
        clients.clear()
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        try { clientTcpSocket?.close() } catch (_: Throwable) {}
        clientTcpSocket = null
        clientTcpWriter = null
        try { udpSocket?.close() } catch (_: Throwable) {}
        udpSocket = null
        hostUdpAddr = null
        hostUdpPort = 0
        role = NetworkRole.NONE
        localTcpPort = 0
        localUdpPort = 0
        roomCode = ""
    }

    private fun resolveLocalIpv4(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            var fallback: String? = null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (intf.name.startsWith("wlan", true) || ip.startsWith("192.168.") || ip.startsWith("10.")) {
                            return ip
                        }
                        if (fallback == null) fallback = ip
                    }
                }
            }
            return fallback ?: "127.0.0.1"
        } catch (_: Throwable) {
            return "127.0.0.1"
        }
    }
}
