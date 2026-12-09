package com.example.sync

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.example.data.model.SyncRole
import com.example.data.model.SyncTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

data class DiscoveredSyncPeer(
    val id: String,
    val name: String,
    val transport: SyncTransport,
    val host: String? = null,
    val port: Int = 0,
    val bluetoothAddress: String? = null
)

data class RemoteTriggerEvent(
    val t0LocalElapsedRealtimeNs: Long,
    val sourceLabel: String,
    val rttMs: Double
)

data class SyncConnectionState(
    val role: SyncRole = SyncRole.FINISH_CAMERA,
    val transport: SyncTransport = SyncTransport.WIFI_NSD,
    val isServerActive: Boolean = false,
    val isDiscovering: Boolean = false,
    val localIpAddress: String? = null,
    val localPort: Int = 0,
    val discoveredWifiPeers: List<DiscoveredSyncPeer> = emptyList(),
    val pairedBluetoothPeers: List<DiscoveredSyncPeer> = emptyList(),
    val connectedPeerName: String? = null,
    val rttMs: Double? = null,
    val clockOffsetMs: Double = 0.0,
    val statusMessage: String = "Disconnected",
    val errorMessage: String? = null
)

class MultiDeviceSyncManager(private val context: Context) {

    companion object {
        private const val TAG = "MultiDeviceSyncManager"
        private const val NSD_SERVICE_TYPE = "_splitline._tcp."
        private const val NSD_SERVICE_NAME_PREFIX = "SplitLine-"
        private val SPP_UUID: UUID = UUID.fromString("9c4d1a20-6f7b-4e1a-9a3e-47f0a1234567")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val _state = MutableStateFlow(
        SyncConnectionState(localIpAddress = resolveLocalIpv4())
    )
    val state: StateFlow<SyncConnectionState> = _state.asStateFlow()

    private val _incomingTriggers = MutableSharedFlow<RemoteTriggerEvent>(extraBufferCapacity = 8)
    val incomingTriggers: SharedFlow<RemoteTriggerEvent> = _incomingTriggers.asSharedFlow()

    private var serverJob: Job? = null
    private var readerJob: Job? = null
    private var tcpServerSocket: ServerSocket? = null
    private var activeTcpSocket: Socket? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var activeBtSocket: BluetoothSocket? = null
    private var activeWriter: BufferedWriter? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null

    private val pingSamplesRttNs = mutableListOf<Long>()
    private val pingSamplesOffsetNs = mutableListOf<Long>()
    private var estimatedPeerToLocalOffsetNs: Long = 0L
    private var estimatedRttMs: Double = 0.0

    fun setRole(role: SyncRole) {
        disconnectAndStopAll()
        _state.value = _state.value.copy(
            role = role,
            localIpAddress = resolveLocalIpv4(),
            statusMessage = if (role == SyncRole.FINISH_CAMERA) {
                "Ready to host Finish Line listener"
            } else {
                "Ready to connect to Finish Line"
            },
            errorMessage = null
        )
    }

    fun setTransport(transport: SyncTransport) {
        disconnectAndStopAll()
        _state.value = _state.value.copy(
            transport = transport,
            localIpAddress = resolveLocalIpv4(),
            errorMessage = null
        )
    }

    fun startFinishHost() {
        disconnectAndStopAll()
        when (_state.value.transport) {
            SyncTransport.WIFI_NSD -> startWifiServerAndRegisterNsd()
            SyncTransport.BLUETOOTH_RFCOMM -> startBluetoothServer()
        }
    }

    fun startPeerDiscovery() {
        when (_state.value.transport) {
            SyncTransport.WIFI_NSD -> startNsdDiscovery()
            SyncTransport.BLUETOOTH_RFCOMM -> refreshPairedBluetoothDevices()
        }
    }

    fun stopPeerDiscovery() {
        stopNsdDiscovery()
        _state.value = _state.value.copy(isDiscovering = false)
    }

    private fun startWifiServerAndRegisterNsd() {
        serverJob = scope.launch {
            try {
                val server = ServerSocket(0)
                tcpServerSocket = server
                val port = server.localPort
                val ip = resolveLocalIpv4()

                _state.value = _state.value.copy(
                    isServerActive = true,
                    localIpAddress = ip,
                    localPort = port,
                    statusMessage = "Listening on ${ip ?: "Wi-Fi"}:$port",
                    errorMessage = null
                )

                registerNsdService(port)

                while (isActive && !server.isClosed) {
                    val client = server.accept()
                    attachTcpSocket(client, client.inetAddress.hostAddress ?: "Start Phone")
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "Wi-Fi server error", e)
                    _state.value = _state.value.copy(
                        isServerActive = false,
                        errorMessage = e.message ?: "Wi-Fi host failed"
                    )
                }
            }
        }
    }

    private fun registerNsdService(port: Int) {
        val manager = nsdManager ?: return
        val deviceName = "${NSD_SERVICE_NAME_PREFIX}${Build.MODEL.take(12).replace(" ", "")}"
        val info = NsdServiceInfo().apply {
            serviceName = deviceName
            serviceType = NSD_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = serviceInfo.serviceName
                _state.value = _state.value.copy(
                    statusMessage = "Hosting '${serviceInfo.serviceName}' on port $port"
                )
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun startNsdDiscovery() {
        val manager = nsdManager
        if (manager == null) {
            _state.value = _state.value.copy(errorMessage = "NSD service unavailable")
            return
        }
        stopNsdDiscovery()
        _state.value = _state.value.copy(
            isDiscovering = true,
            discoveredWifiPeers = emptyList(),
            statusMessage = "Scanning Wi-Fi for Finish Line devices...",
            errorMessage = null
        )

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_splitline")) return
                if (serviceInfo.serviceName == registeredServiceName) return

                @Suppress("DEPRECATION")
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "Resolve failed $errorCode")
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = info.host?.hostAddress ?: return
                        val peer = DiscoveredSyncPeer(
                            id = "$host:${info.port}",
                            name = info.serviceName,
                            transport = SyncTransport.WIFI_NSD,
                            host = host,
                            port = info.port
                        )
                        val existing = _state.value.discoveredWifiPeers.filterNot { it.id == peer.id }
                        _state.value = _state.value.copy(
                            discoveredWifiPeers = existing + peer
                        )
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val filtered = _state.value.discoveredWifiPeers.filterNot {
                    it.name == serviceInfo.serviceName
                }
                _state.value = _state.value.copy(discoveredWifiPeers = filtered)
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _state.value = _state.value.copy(isDiscovering = false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _state.value = _state.value.copy(
                    isDiscovering = false,
                    errorMessage = "Wi-Fi scan error ($errorCode)"
                )
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _state.value = _state.value.copy(isDiscovering = false)
            }
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { e ->
            _state.value = _state.value.copy(
                isDiscovering = false,
                errorMessage = e.message ?: "Could not start Wi-Fi discovery"
            )
        }
    }

    private fun stopNsdDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
    }

    fun connectWifiDirect(host: String, port: Int, peerLabel: String = "$host:$port") {
        scope.launch {
            try {
                _state.value = _state.value.copy(
                    statusMessage = "Connecting to $peerLabel...",
                    errorMessage = null
                )
                val socket = Socket()
                socket.connect(InetSocketAddress(host.trim(), port), 4500)
                socket.tcpNoDelay = true
                attachTcpSocket(socket, peerLabel)
                calibrateClockSync()
            } catch (e: Exception) {
                Log.e(TAG, "Wi-Fi connect failed", e)
                _state.value = _state.value.copy(
                    connectedPeerName = null,
                    errorMessage = "Connection failed: ${e.message ?: "Unreachable"}"
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedBluetoothDevices() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _state.value = _state.value.copy(errorMessage = "Bluetooth is not supported on this device")
            return
        }
        if (!adapter.isEnabled) {
            _state.value = _state.value.copy(errorMessage = "Please enable Bluetooth in system settings")
            return
        }
        try {
            val bonded: Set<BluetoothDevice> = adapter.bondedDevices.orEmpty()
            val peers = bonded.map { dev ->
                DiscoveredSyncPeer(
                    id = dev.address,
                    name = dev.name ?: dev.address,
                    transport = SyncTransport.BLUETOOTH_RFCOMM,
                    bluetoothAddress = dev.address
                )
            }
            _state.value = _state.value.copy(
                pairedBluetoothPeers = peers,
                statusMessage = if (peers.isEmpty()) {
                    "No paired Bluetooth phones found. Pair devices in Android Settings first."
                } else {
                    "Select a paired Finish Line phone"
                },
                errorMessage = null
            )
        } catch (e: SecurityException) {
            _state.value = _state.value.copy(errorMessage = "Bluetooth permission required")
        }
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothServer() {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _state.value = _state.value.copy(
                errorMessage = if (adapter == null) "Bluetooth unavailable" else "Enable Bluetooth first"
            )
            return
        }
        serverJob = scope.launch {
            try {
                val server = adapter.listenUsingRfcommWithServiceRecord("SplitLineSync", SPP_UUID)
                btServerSocket = server
                _state.value = _state.value.copy(
                    isServerActive = true,
                    statusMessage = "Waiting for Bluetooth Start-Line connection...",
                    errorMessage = null
                )
                while (isActive) {
                    val socket = server.accept()
                    val remoteName = runCatching { socket.remoteDevice.name }.getOrNull()
                        ?: socket.remoteDevice.address
                    attachBluetoothSocket(socket, remoteName)
                }
            } catch (e: SecurityException) {
                _state.value = _state.value.copy(
                    isServerActive = false,
                    errorMessage = "Bluetooth permission required"
                )
            } catch (e: Exception) {
                if (isActive) {
                    _state.value = _state.value.copy(
                        isServerActive = false,
                        errorMessage = e.message ?: "Bluetooth listen failed"
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectBluetoothPeer(peer: DiscoveredSyncPeer) {
        val address = peer.bluetoothAddress ?: return
        val adapter = bluetoothAdapter ?: return
        scope.launch {
            try {
                _state.value = _state.value.copy(
                    statusMessage = "Connecting Bluetooth to ${peer.name}...",
                    errorMessage = null
                )
                val device = adapter.getRemoteDevice(address)
                val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                runCatching { adapter.cancelDiscovery() }
                socket.connect()
                attachBluetoothSocket(socket, peer.name)
                calibrateClockSync()
            } catch (e: SecurityException) {
                _state.value = _state.value.copy(errorMessage = "Bluetooth permission required")
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    connectedPeerName = null,
                    errorMessage = "Bluetooth connect failed: ${e.message ?: "Host not listening"}"
                )
            }
        }
    }

    private fun attachTcpSocket(socket: Socket, peerName: String) {
        closeActiveConnectionOnly()
        activeTcpSocket = socket
        activeWriter = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        startReaderLoop(reader, peerName)
    }

    private fun attachBluetoothSocket(socket: BluetoothSocket, peerName: String) {
        closeActiveConnectionOnly()
        activeBtSocket = socket
        activeWriter = BufferedWriter(OutputStreamWriter(socket.outputStream))
        val reader = BufferedReader(InputStreamReader(socket.inputStream))
        startReaderLoop(reader, peerName)
    }

    private fun startReaderLoop(reader: BufferedReader, peerName: String) {
        pingSamplesRttNs.clear()
        pingSamplesOffsetNs.clear()
        _state.value = _state.value.copy(
            connectedPeerName = peerName,
            statusMessage = "Connected to $peerName",
            errorMessage = null
        )

        readerJob = scope.launch {
            try {
                while (isActive) {
                    val line = reader.readLine() ?: break
                    handleIncomingLine(line)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Sync reader ended", e)
            } finally {
                _state.value = _state.value.copy(
                    connectedPeerName = null,
                    statusMessage = "Peer disconnected"
                )
            }
        }
    }

    private fun handleIncomingLine(line: String) {
        val parts = line.split("|")
        if (parts.isEmpty()) return
        when (parts[0]) {
            "PING" -> {
                val senderNs = parts.getOrNull(1)?.toLongOrNull() ?: return
                val recvNs = SystemClock.elapsedRealtimeNanos()
                sendRawLine("PONG|$senderNs|$recvNs")
            }
            "PONG" -> {
                val t1 = parts.getOrNull(1)?.toLongOrNull() ?: return
                val t2 = parts.getOrNull(2)?.toLongOrNull() ?: return
                val t3 = SystemClock.elapsedRealtimeNanos()
                val rtt = (t3 - t1).coerceAtLeast(0L)
                // localClock ≈ peerClock + offset  =>  offset = ((t1 + t3)/2) - t2
                val offset = ((t1 + t3) / 2L) - t2
                pingSamplesRttNs.add(rtt)
                pingSamplesOffsetNs.add(offset)
                if (pingSamplesRttNs.isNotEmpty()) {
                    val sortedRtt = pingSamplesRttNs.sorted()
                    val sortedOff = pingSamplesOffsetNs.sorted()
                    estimatedRttMs = sortedRtt[sortedRtt.size / 2] / 1_000_000.0
                    estimatedPeerToLocalOffsetNs = sortedOff[sortedOff.size / 2]
                    _state.value = _state.value.copy(
                        rttMs = estimatedRttMs,
                        clockOffsetMs = estimatedPeerToLocalOffsetNs / 1_000_000.0,
                        statusMessage = String.format(
                            java.util.Locale.US,
                            "Synced • RTT %.1f ms",
                            estimatedRttMs
                        )
                    )
                }
            }
            "SYNC_INFO" -> {
                val rttMs = parts.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                val offsetNs = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                estimatedRttMs = rttMs
                estimatedPeerToLocalOffsetNs = -offsetNs
                _state.value = _state.value.copy(
                    rttMs = rttMs,
                    clockOffsetMs = estimatedPeerToLocalOffsetNs / 1_000_000.0,
                    statusMessage = String.format(
                        java.util.Locale.US,
                        "Synced • RTT %.1f ms",
                        rttMs
                    )
                )
            }
            "START_TRIGGER" -> {
                val senderTriggerNs = parts.getOrNull(1)?.toLongOrNull() ?: SystemClock.elapsedRealtimeNanos()
                val sourceLabel = parts.getOrNull(2) ?: "Remote Start"
                // Convert sender's elapsedRealtimeNanos into local elapsedRealtimeNanos
                val estimatedLocalTriggerNs = if (estimatedPeerToLocalOffsetNs != 0L) {
                    senderTriggerNs + estimatedPeerToLocalOffsetNs
                } else {
                    SystemClock.elapsedRealtimeNanos() - ((estimatedRttMs / 2.0) * 1_000_000.0).toLong()
                }
                _incomingTriggers.tryEmit(
                    RemoteTriggerEvent(
                        t0LocalElapsedRealtimeNs = estimatedLocalTriggerNs,
                        sourceLabel = sourceLabel,
                        rttMs = estimatedRttMs
                    )
                )
                _state.value = _state.value.copy(
                    statusMessage = "Start Trigger Received ($sourceLabel)"
                )
            }
        }
    }

    fun calibrateClockSync() {
        scope.launch {
            repeat(5) {
                val now = SystemClock.elapsedRealtimeNanos()
                sendRawLine("PING|$now")
                delay(90)
            }
            delay(120)
            sendRawLine("SYNC_INFO|$estimatedRttMs|$estimatedPeerToLocalOffsetNs")
        }
    }

    fun sendStartTrigger(sourceLabel: String = "Remote Manual", triggerNs: Long = SystemClock.elapsedRealtimeNanos()) {
        scope.launch {
            sendRawLine("START_TRIGGER|$triggerNs|$sourceLabel")
            _state.value = _state.value.copy(
                statusMessage = "Sent Start Trigger ($sourceLabel)"
            )
        }
    }

    private fun sendRawLine(line: String) {
        val writer = activeWriter ?: return
        runCatching {
            writer.write(line)
            writer.newLine()
            writer.flush()
        }.onFailure { e ->
            Log.w(TAG, "Send failed", e)
        }
    }

    fun disconnectAndStopAll() {
        stopNsdDiscovery()
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
        registeredServiceName = null

        serverJob?.cancel()
        serverJob = null
        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
        runCatching { btServerSocket?.close() }
        btServerSocket = null

        closeActiveConnectionOnly()

        _state.value = _state.value.copy(
            isServerActive = false,
            isDiscovering = false,
            connectedPeerName = null,
            localPort = 0,
            rttMs = null
        )
    }

    private fun closeActiveConnectionOnly() {
        readerJob?.cancel()
        readerJob = null
        runCatching { activeWriter?.close() }
        activeWriter = null
        runCatching { activeTcpSocket?.close() }
        activeTcpSocket = null
        runCatching { activeBtSocket?.close() }
        activeBtSocket = null
    }

    private fun resolveLocalIpv4(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()
                .orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
