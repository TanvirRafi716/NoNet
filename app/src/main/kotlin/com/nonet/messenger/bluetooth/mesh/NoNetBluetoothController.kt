package com.nonet.messenger.bluetooth.mesh

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.util.Log
import com.nonet.messenger.bluetooth.ble.BleAdvertiserManager
import com.nonet.messenger.bluetooth.ble.BleDebugLog
import com.nonet.messenger.bluetooth.ble.BlePermissionHelper
import com.nonet.messenger.bluetooth.ble.BleScannerManager
import com.nonet.messenger.bluetooth.ble.GattClientManager
import com.nonet.messenger.bluetooth.ble.GattServerManager
import com.nonet.messenger.bluetooth.protocol.BleConstants
import com.nonet.messenger.bluetooth.protocol.MeshPacket
import com.nonet.messenger.bluetooth.protocol.PacketType
import com.nonet.messenger.bluetooth.service.MessageNotificationHelper
import com.nonet.messenger.data.local.SettingsStore
import com.nonet.messenger.domain.model.AppSettings
import com.nonet.messenger.domain.model.BluetoothHardwareState
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.DeliveryRoute
import com.nonet.messenger.domain.model.DeliveryStatus
import com.nonet.messenger.domain.model.DiscoveredDevice
import com.nonet.messenger.domain.model.MeshNode
import com.nonet.messenger.domain.model.PendingConnectionRequest
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.repository.MessagingRepository
import com.nonet.messenger.domain.repository.PeerRepository
import com.nonet.messenger.security.CryptoEngine
import com.nonet.messenger.security.KeystoreManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central coordinator for real BLE discovery, GATT transport, authenticated handshakes,
 * end-to-end AES-GCM encryption, and store-carry-forward multi-hop mesh routing.
 */
class NoNetBluetoothController(
    context: Context,
    val permissionHelper: BlePermissionHelper,
    private val keystoreManager: KeystoreManager,
    private val messagingRepository: MessagingRepository,
    private val peerRepository: PeerRepository,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val advertiserManager = BleAdvertiserManager(permissionHelper)
    private val scannerManager = BleScannerManager(context, permissionHelper, scope)
    private val meshRouter = MeshRouter(localDeviceId = keystoreManager.localDeviceId)
    private val notificationHelper = MessageNotificationHelper(context)

    private data class ActivePeerLink(
        val peerId: String,
        val username: String,
        val publicKey: String,
        val clientAddress: String?,
        val serverAddress: String?,
        val connectedAtMs: Long = System.currentTimeMillis()
    ) {
        val primaryAddress: String
            get() = clientAddress ?: serverAddress.orEmpty()
    }

    // peerId -> ActivePeerLink
    private val activeLinks = ConcurrentHashMap<String, ActivePeerLink>()
    // bluetoothAddress -> peerId
    private val addressToPeerId = ConcurrentHashMap<String, String>()
    // bluetoothAddress -> BluetoothDevice (captured from incoming GATT Server writes for reverse GATT Client link)
    private val remoteDevices = ConcurrentHashMap<String, BluetoothDevice>()
    // bluetoothAddress -> pending HANDSHAKE_ACCEPT to send as soon as reverse GATT Client channel is ready
    private val pendingAcceptPackets = ConcurrentHashMap<String, MeshPacket>()
    // bluetoothAddress -> currently attempting connection
    private val _connectingAddresses = MutableStateFlow<Set<String>>(emptySet())

    private val _connectedPeerIds = MutableStateFlow<Set<String>>(emptySet())
    val connectedPeerIds: StateFlow<Set<String>> = _connectedPeerIds.asStateFlow()

    private val _relayingPeerIds = MutableStateFlow<Set<String>>(emptySet())
    val relayingPeerIds: StateFlow<Set<String>> = _relayingPeerIds.asStateFlow()

    private val _pendingRequests = MutableStateFlow<List<PendingConnectionRequest>>(emptyList())
    val pendingRequests: StateFlow<List<PendingConnectionRequest>> = _pendingRequests.asStateFlow()

    private val _messagesForwardedCount = MutableStateFlow(0)
    val messagesForwardedCount: StateFlow<Int> = _messagesForwardedCount.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    val hardwareState: StateFlow<BluetoothHardwareState> = permissionHelper.hardwareState
    val isScanning: StateFlow<Boolean> = scannerManager.isScanning
    val isAdvertising: StateFlow<Boolean> = advertiserManager.isAdvertising

    private var currentSettings: AppSettings = AppSettings()

    private val gattServerManager = GattServerManager(
        context = context,
        permissionHelper = permissionHelper,
        onPacketReceived = { device, packet ->
            scope.launch { handleIncomingPacket(device, packet, fromGattClient = false) }
        },
        onClientDisconnected = { address ->
            scope.launch { handleDisconnectedAddress(address) }
        }
    )

    private val gattClientManager = GattClientManager(
        context = context,
        permissionHelper = permissionHelper,
        onChannelReady = { device ->
            scope.launch { onClientChannelReady(device) }
        },
        onPacketReceived = { device, packet ->
            scope.launch { handleIncomingPacket(device, packet, fromGattClient = true) }
        },
        onDisconnected = { address ->
            scope.launch { handleDisconnectedAddress(address) }
        },
        onError = { address, message ->
            _connectingAddresses.value = _connectingAddresses.value - address
            _statusBanner.value = message
        }
    )

    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = combine(
        scannerManager.discoveredDevices,
        peerRepository.observePeers(),
        _connectedPeerIds,
        _relayingPeerIds,
        _connectingAddresses
    ) { rawList, knownPeers, connectedIds, relayingIds, connectingSet ->
        val peerByAddress = knownPeers.filter { it.bluetoothAddress != null }
            .associateBy { it.bluetoothAddress!! }
        val peerByPrefix = knownPeers.associateBy { it.peerId.take(8) }

        val fromScan = rawList.map { raw ->
            val matchedPeer = peerByAddress[raw.bluetoothAddress]
                ?: peerByPrefix[raw.advertisedDeviceId.take(8)]
            val resolvedId = matchedPeer?.peerId ?: raw.advertisedDeviceId
            val status = when {
                relayingIds.contains(resolvedId) -> ConnectionStatus.RELAYING
                connectedIds.contains(resolvedId) -> ConnectionStatus.CONNECTED
                connectingSet.contains(raw.bluetoothAddress) -> ConnectionStatus.CONNECTING
                else -> ConnectionStatus.DISCOVERABLE
            }
            DiscoveredDevice(
                deviceId = resolvedId,
                deviceName = matchedPeer?.username ?: raw.advertisedName,
                bluetoothAddress = raw.bluetoothAddress,
                rssi = raw.rssi,
                lastSeen = raw.lastSeenMs,
                connectionStatus = status,
                trustStatus = matchedPeer?.trustStatus ?: TrustStatus.UNKNOWN,
                publicKey = matchedPeer?.publicKey
            )
        }.filter { it.trustStatus != TrustStatus.BLOCKED }

        // Always include currently connected peers even if this device is not actively scanning
        val scannedIds = fromScan.map { it.deviceId }.toSet()
        val connectedNotInScan = activeLinks.values
            .filter { it.peerId !in scannedIds }
            .map { link ->
                DiscoveredDevice(
                    deviceId = link.peerId,
                    deviceName = link.username,
                    bluetoothAddress = link.primaryAddress,
                    rssi = -55,
                    lastSeen = link.connectedAtMs,
                    connectionStatus = if (relayingIds.contains(link.peerId)) {
                        ConnectionStatus.RELAYING
                    } else {
                        ConnectionStatus.CONNECTED
                    },
                    trustStatus = TrustStatus.TRUSTED,
                    publicKey = link.publicKey
                )
            }

        (connectedNotInScan + fromScan).sortedByDescending {
            it.connectionStatus == ConnectionStatus.CONNECTED || it.connectionStatus == ConnectionStatus.RELAYING
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        BleDebugLog.init(context)
        BleDebugLog.log(TAG, "Controller init localId=${keystoreManager.localDeviceId}")
        permissionHelper.startMonitoring()
        scope.launch {
            settingsStore.settingsFlow.collect { settings ->
                currentSettings = settings
                if (hardwareState.value == BluetoothHardwareState.READY) {
                    if (settings.deviceVisible) {
                        ensureRadioServerAndAdvertising()
                    } else {
                        advertiserManager.stopAdvertising()
                    }
                }
            }
        }
        scope.launch {
            advertiserManager.lastError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _statusBanner.value = err
                }
            }
        }
        scope.launch {
            hardwareState.collect { hw ->
                if (hw == BluetoothHardwareState.READY) {
                    ensureRadioServerAndAdvertising()
                } else {
                    stopScanning()
                    advertiserManager.stopAdvertising()
                    gattServerManager.stop()
                    gattClientManager.disconnectAll()
                    activeLinks.clear()
                    addressToPeerId.clear()
                    _connectedPeerIds.value = emptySet()
                }
            }
        }
    }

    fun refreshBluetoothState() {
        permissionHelper.refreshState()
        if (hardwareState.value == BluetoothHardwareState.READY) {
            scope.launch {
                ensureRadioServerAndAdvertising()
                reconnectTrustedPeers()
            }
        }
    }

    /**
     * Re-establishes BLE GATT links to known trusted peers (e.g., after a phone wakes from sleep).
     */
    fun reconnectTrustedPeers() {
        if (hardwareState.value != BluetoothHardwareState.READY) return
        scope.launch {
            val trustedPeers = peerRepository.observePeers().first()
                .filter { it.trustStatus == TrustStatus.TRUSTED && !it.bluetoothAddress.isNullOrBlank() }
            for (peer in trustedPeers) {
                val addr = peer.bluetoothAddress ?: continue
                if (activeLinks.containsKey(peer.peerId)) continue
                if (gattClientManager.isConnected(addr)) continue
                val dev = remoteDevices[addr]
                    ?: runCatching { permissionHelper.bluetoothAdapter?.getRemoteDevice(addr) }.getOrNull()
                if (dev != null) {
                    gattClientManager.connect(dev, isRetry = true, autoConnect = true)
                }
            }
        }
    }

    fun startScanning(): Boolean {
        val hw = permissionHelper.refreshState()
        if (hw != BluetoothHardwareState.READY) {
            _statusBanner.value = when (hw) {
                BluetoothHardwareState.DISABLED -> "Turn on Bluetooth to scan for nearby devices."
                BluetoothHardwareState.MISSING_PERMISSIONS -> "Grant Bluetooth permissions to discover peers."
                BluetoothHardwareState.UNSUPPORTED -> "Bluetooth Low Energy is not supported on this device."
                BluetoothHardwareState.READY -> null
            }
            return false
        }
        scope.launch { ensureRadioServerAndAdvertising() }
        val started = scannerManager.startScanning()
        if (!started) {
            _statusBanner.value = scannerManager.lastError.value
        } else {
            _statusBanner.value = null
        }
        return started
    }

    fun stopScanning() {
        scannerManager.stopScanning()
    }

    fun refreshDiscovery() {
        scannerManager.stopScanning()
        scannerManager.clearDiscovered()
        // Restart advertising as well so peripheral slots paused by OEM BLE chips recover
        advertiserManager.stopAdvertising()
        scope.launch {
            delay(200L)
            ensureRadioServerAndAdvertising()
        }
        startScanning()
    }

    fun connectToDiscoveredDevice(bluetoothAddress: String) {
        // If already connected via GATT server or client, do not tear down the active link
        if (gattClientManager.isConnected(bluetoothAddress) || gattServerManager.hasConnectedClient(bluetoothAddress)) {
            _connectingAddresses.value = _connectingAddresses.value - bluetoothAddress
            return
        }

        val raw = scannerManager.discoveredDevices.value.firstOrNull { it.bluetoothAddress == bluetoothAddress }
            ?: run {
                _statusBanner.value = "Device is no longer in range"
                return
            }

        // Pause active low-latency scanning briefly during connectGatt to avoid GATT 133 collisions
        val wasScanning = scannerManager.isScanning.value
        if (wasScanning) {
            scannerManager.stopScanning()
        }

        _connectingAddresses.value = _connectingAddresses.value + bluetoothAddress
        scope.launch {
            delay(200L)
            val ok = gattClientManager.connect(raw.bluetoothDevice)
            if (!ok) {
                _connectingAddresses.value = _connectingAddresses.value - bluetoothAddress
                _statusBanner.value = "Could not open Bluetooth connection"
                if (wasScanning) scannerManager.startScanning()
                return@launch
            }
            // Connection timeout guard (only disconnects if GATT link itself never established)
            delay(BleConstants.CONNECTION_TIMEOUT_MS)
            if (_connectingAddresses.value.contains(bluetoothAddress)) {
                _connectingAddresses.value = _connectingAddresses.value - bluetoothAddress
                if (!gattClientManager.isConnected(bluetoothAddress)) {
                    gattClientManager.disconnect(bluetoothAddress)
                    _statusBanner.value = "Connection timed out. Move closer and try again."
                }
                if (wasScanning && !scannerManager.isScanning.value) {
                    scannerManager.startScanning()
                }
            }
        }
    }

    fun acceptConnectionRequest(request: PendingConnectionRequest) {
        scope.launch {
            _pendingRequests.value = _pendingRequests.value.filterNot { it.peerId == request.peerId }
            peerRepository.upsertPeer(
                peerId = request.peerId,
                username = request.username,
                publicKey = request.publicKey,
                bluetoothAddress = request.bluetoothAddress,
                trustStatus = TrustStatus.TRUSTED
            )
            registerAuthenticatedLink(
                peerId = request.peerId,
                username = request.username,
                publicKey = request.publicKey,
                bluetoothAddress = request.bluetoothAddress,
                viaGattClient = gattClientManager.isConnected(request.bluetoothAddress)
            )
            val localUser = peerRepository.observeLocalUser().first()
            val acceptPacket = buildSignedHandshake(
                type = PacketType.HANDSHAKE_ACCEPT,
                receiverId = request.peerId,
                localName = localUser?.username ?: "NoNet Node"
            )
            // Path 1: Enqueue in GATT Server outbox (read-pull + wake-notify)
            sendRawToAddress(request.bluetoothAddress, acceptPacket)

            // Path 2: Reverse GATT Client writeCharacteristic(RX) — guarantees HANDSHAKE_ACCEPT
            // and bidirectional messaging even on devices (like Samsung Unisoc) where Server->Client fails
            val remoteDevice = remoteDevices[request.bluetoothAddress]
                ?: runCatching { permissionHelper.bluetoothAdapter?.getRemoteDevice(request.bluetoothAddress) }.getOrNull()
            if (remoteDevice != null && !gattClientManager.isConnected(request.bluetoothAddress)) {
                pendingAcceptPackets[request.bluetoothAddress] = acceptPacket
                gattClientManager.connect(remoteDevice)
            }

            _statusBanner.value = "Connected to ${request.username}"
            flushPendingAndCarryBufferToPeer(request.peerId)
        }
    }

    fun rejectConnectionRequest(request: PendingConnectionRequest) {
        scope.launch {
            _pendingRequests.value = _pendingRequests.value.filterNot { it.peerId == request.peerId }
            val rejectPacket = MeshPacket(
                type = PacketType.HANDSHAKE_REJECT,
                messageId = UUID.randomUUID().toString(),
                senderId = keystoreManager.localDeviceId,
                receiverId = request.peerId
            )
            sendRawToAddress(request.bluetoothAddress, rejectPacket)
        }
    }

    fun blockPeer(peerId: String) {
        scope.launch {
            peerRepository.updatePeerTrust(peerId, TrustStatus.BLOCKED)
            val link = activeLinks.remove(peerId)
            if (link != null) {
                link.clientAddress?.let {
                    addressToPeerId.remove(it)
                    gattClientManager.disconnect(it)
                }
                link.serverAddress?.let {
                    addressToPeerId.remove(it)
                    gattClientManager.disconnect(it)
                }
                _connectedPeerIds.value = activeLinks.keys.toSet()
            }
            _pendingRequests.value = _pendingRequests.value.filterNot { it.peerId == peerId }
        }
    }

    fun unblockPeer(peerId: String) {
        scope.launch {
            peerRepository.updatePeerTrust(peerId, TrustStatus.UNKNOWN)
        }
    }

    /**
     * Encrypts and sends a real message to [receiverId]:
     * - If directly connected via GATT: sends directly (SENDING -> SENT_TO_PEER, then DELIVERED only upon receiver ACK).
     * - If not directly connected but trusted relay peers are connected & relayEnabled:
     *   forwards E2E-encrypted packet via mesh (RELAYED) and keeps in carry buffer.
     * - Otherwise: persists locally as QUEUED for store-carry-forward delivery when a path appears.
     */
    fun sendTextMessage(receiverId: String, plaintext: String) {
        val trimmed = plaintext.trim()
        if (trimmed.isEmpty()) return

        scope.launch {
            val peer = peerRepository.getPeer(receiverId)
            if (peer == null || peer.publicKey.isBlank()) {
                _statusBanner.value = "Connect with this peer first to exchange encryption keys."
                return@launch
            }
            if (peer.trustStatus == TrustStatus.BLOCKED) {
                _statusBanner.value = "Cannot message a blocked device."
                return@launch
            }

            val messageId = UUID.randomUUID().toString()
            val expiresAt = System.currentTimeMillis() + BleConstants.MESSAGE_EXPIRATION_MS

            messagingRepository.saveOutgoingMessage(
                messageId = messageId,
                senderId = keystoreManager.localDeviceId,
                receiverId = receiverId,
                plaintext = trimmed,
                ttl = BleConstants.DEFAULT_TTL,
                expiresAt = expiresAt
            )

            dispatchOutgoingMessage(
                messageId = messageId,
                receiverId = receiverId,
                receiverPublicKey = peer.publicKey,
                plaintext = trimmed,
                expiresAt = expiresAt
            )
        }
    }

    fun retryMessage(messageId: String) {
        scope.launch {
            val msg = messagingRepository.getMessageById(messageId) ?: return@launch
            val peer = peerRepository.getPeer(msg.receiverId) ?: return@launch
            if (peer.publicKey.isBlank()) return@launch
            dispatchOutgoingMessage(
                messageId = msg.messageId,
                receiverId = msg.receiverId,
                receiverPublicKey = peer.publicKey,
                plaintext = msg.text,
                expiresAt = System.currentTimeMillis() + BleConstants.MESSAGE_EXPIRATION_MS
            )
        }
    }

    fun buildMeshNodes(localLabel: String): List<MeshNode> {
        val selfId = keystoreManager.localDeviceId
        val connectedIds = activeLinks.keys.toList()
        val nodes = mutableListOf(
            MeshNode(
                nodeId = selfId,
                label = localLabel,
                isSelf = true,
                status = if (connectedIds.isNotEmpty()) ConnectionStatus.CONNECTED else ConnectionStatus.DISCOVERABLE,
                rssi = null,
                hopDistance = 0,
                connectedToIds = connectedIds
            )
        )

        val discoveredById = discoveredDevices.value.associateBy { it.deviceId }

        // Connected peers
        activeLinks.values.forEach { link ->
            val disc = discoveredById[link.peerId]
            val status = if (_relayingPeerIds.value.contains(link.peerId)) {
                ConnectionStatus.RELAYING
            } else {
                ConnectionStatus.CONNECTED
            }
            nodes.add(
                MeshNode(
                    nodeId = link.peerId,
                    label = link.username,
                    isSelf = false,
                    status = status,
                    rssi = disc?.rssi,
                    hopDistance = 1,
                    connectedToIds = listOf(selfId)
                )
            )
        }

        // Discoverable (not yet connected) nearby peers
        discoveredDevices.value
            .filter { !activeLinks.containsKey(it.deviceId) }
            .forEach { disc ->
                nodes.add(
                    MeshNode(
                        nodeId = disc.deviceId,
                        label = disc.deviceName,
                        isSelf = false,
                        status = ConnectionStatus.DISCOVERABLE,
                        rssi = disc.rssi,
                        hopDistance = 1,
                        connectedToIds = emptyList()
                    )
                )
            }

        return nodes
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun shutdown() {
        stopScanning()
        advertiserManager.stopAdvertising()
        gattClientManager.disconnectAll()
        gattServerManager.stop()
        permissionHelper.stopMonitoring()
    }

    private suspend fun ensureRadioServerAndAdvertising() {
        if (hardwareState.value != BluetoothHardwareState.READY) return
        gattServerManager.start()
        if (currentSettings.deviceVisible) {
            val localUser = peerRepository.observeLocalUser().first()
            advertiserManager.startAdvertising(
                deviceId = keystoreManager.localDeviceId,
                displayName = localUser?.username ?: "NoNet"
            )
        }
    }

    private suspend fun onClientChannelReady(device: BluetoothDevice) {
        val pendingAccept = pendingAcceptPackets.remove(device.address)
        if (pendingAccept != null) {
            val peerId = addressToPeerId[device.address] ?: pendingAccept.receiverId.takeIf { it.isNotBlank() }
            if (peerId != null) {
                val existing = activeLinks[peerId]
                if (existing != null) {
                    activeLinks[peerId] = existing.copy(clientAddress = device.address)
                    addressToPeerId[device.address] = peerId
                }
            }
            gattClientManager.sendPacket(device.address, pendingAccept)
            if (peerId != null) {
                flushPendingAndCarryBufferToPeer(peerId)
            }
            return
        }
        sendHandshakeHello(device)
    }

    private suspend fun sendHandshakeHello(device: BluetoothDevice) {
        val localUser = peerRepository.observeLocalUser().first()
        val hello = buildSignedHandshake(
            type = PacketType.HELLO,
            receiverId = "",
            localName = localUser?.username ?: "NoNet Node"
        )
        val ok = gattClientManager.sendPacket(device.address, hello)
        if (!ok) {
            _connectingAddresses.value = _connectingAddresses.value - device.address
            _statusBanner.value = "Handshake failed"
        } else {
            _statusBanner.value = "Request sent — waiting for peer to accept"
        }
    }

    private fun buildSignedHandshake(type: PacketType, receiverId: String, localName: String): MeshPacket {
        val unsigned = MeshPacket(
            type = type,
            messageId = UUID.randomUUID().toString(),
            senderId = keystoreManager.localDeviceId,
            receiverId = receiverId,
            senderName = localName,
            senderPublicKey = keystoreManager.localPublicKeyEncoded,
            timestamp = System.currentTimeMillis()
        )
        val sig = keystoreManager.signHandshake(unsigned.handshakeSigningMaterial())
        return unsigned.copy(signature = sig)
    }

    private suspend fun handleIncomingPacket(
        device: BluetoothDevice,
        packet: MeshPacket,
        fromGattClient: Boolean
    ) {
        val address = device.address ?: return
        remoteDevices[address] = device
        BleDebugLog.log(TAG, "RX type=${packet.type} id=${packet.messageId.take(8)} from=${packet.senderId.take(8)} to=${packet.receiverId.take(8)} viaClient=$fromGattClient addr=$address")
        when (packet.type) {
            PacketType.HELLO -> handleHandshakeHello(address, packet, fromGattClient)
            PacketType.HANDSHAKE_ACCEPT -> handleHandshakeAccept(address, packet, fromGattClient)
            PacketType.HANDSHAKE_REJECT -> {
                _connectingAddresses.value = _connectingAddresses.value - address
                gattClientManager.disconnect(address)
                _statusBanner.value = "Connection request declined"
            }
            PacketType.DATA, PacketType.ACK -> handleRoutablePacket(address, packet)
            PacketType.PING -> Unit
        }
    }

    private suspend fun handleHandshakeHello(address: String, packet: MeshPacket, fromGattClient: Boolean) {
        if (!verifyHandshakeIdentity(packet)) {
            Log.w(TAG, "Rejected HELLO with invalid cryptographic identity from $address")
            return
        }

        val existingPeer = peerRepository.getPeer(packet.senderId)
        if (existingPeer?.trustStatus == TrustStatus.BLOCKED) {
            Log.i(TAG, "Ignored HELLO from blocked peer ${packet.senderId}")
            return
        }

        val alreadyTrusted = existingPeer?.trustStatus == TrustStatus.TRUSTED
        if (alreadyTrusted || !currentSettings.requireConnectionApproval) {
            peerRepository.upsertPeer(
                peerId = packet.senderId,
                username = packet.senderName,
                publicKey = packet.senderPublicKey,
                bluetoothAddress = address,
                trustStatus = TrustStatus.TRUSTED
            )
            registerAuthenticatedLink(
                peerId = packet.senderId,
                username = packet.senderName,
                publicKey = packet.senderPublicKey,
                bluetoothAddress = address,
                viaGattClient = fromGattClient
            )
            val localUser = peerRepository.observeLocalUser().first()
            val accept = buildSignedHandshake(
                type = PacketType.HANDSHAKE_ACCEPT,
                receiverId = packet.senderId,
                localName = localUser?.username ?: "NoNet Node"
            )
            sendRawToAddress(address, accept)
            val remoteDevice = remoteDevices[address]
            if (remoteDevice != null && !gattClientManager.isConnected(address)) {
                pendingAcceptPackets[address] = accept
                gattClientManager.connect(remoteDevice)
            }
            flushPendingAndCarryBufferToPeer(packet.senderId)
        } else {
            val req = PendingConnectionRequest(
                peerId = packet.senderId,
                username = packet.senderName.ifBlank { "Node ${packet.senderId.take(6).uppercase()}" },
                publicKey = packet.senderPublicKey,
                bluetoothAddress = address
            )
            val current = _pendingRequests.value.filterNot { it.peerId == req.peerId }
            _pendingRequests.value = current + req
            notificationHelper.showConnectionRequest(req.username, req.peerId)
        }
    }

    private suspend fun handleHandshakeAccept(address: String, packet: MeshPacket, fromGattClient: Boolean) {
        _connectingAddresses.value = _connectingAddresses.value - address
        if (!verifyHandshakeIdentity(packet)) {
            Log.w(TAG, "Rejected HANDSHAKE_ACCEPT with invalid signature from $address")
            return
        }
        val alreadyConnected = activeLinks.containsKey(packet.senderId)
        // Preserve our existing outbound GATT Client address if we initiated Connect to a different RPA
        val existingClientAddr = activeLinks[packet.senderId]?.clientAddress
            ?: _connectingAddresses.value.firstOrNull { gattClientManager.isConnected(it) }
            ?: scannerManager.discoveredDevices.value
                .firstOrNull { it.advertisedDeviceId.take(8).equals(packet.senderId.take(8), ignoreCase = true) }
                ?.bluetoothAddress
                ?.takeIf { gattClientManager.isConnected(it) }

        peerRepository.upsertPeer(
            peerId = packet.senderId,
            username = packet.senderName,
            publicKey = packet.senderPublicKey,
            bluetoothAddress = existingClientAddr ?: address,
            trustStatus = TrustStatus.TRUSTED
        )
        registerAuthenticatedLink(
            peerId = packet.senderId,
            username = packet.senderName,
            publicKey = packet.senderPublicKey,
            bluetoothAddress = address,
            viaGattClient = fromGattClient || gattClientManager.isConnected(address),
            explicitClientAddress = existingClientAddr
        )
        _connectingAddresses.value = emptySet()
        if (!alreadyConnected) {
            _statusBanner.value = "Connected to ${packet.senderName}"
        }
        flushPendingAndCarryBufferToPeer(packet.senderId)
    }

    private fun verifyHandshakeIdentity(packet: MeshPacket): Boolean {
        if (packet.senderPublicKey.isBlank() || packet.signature.isBlank()) return false
        val derivedId = runCatching { CryptoEngine.deriveDeviceId(packet.senderPublicKey) }.getOrNull()
        if (derivedId != packet.senderId) return false
        val pubKey = runCatching { CryptoEngine.decodePublicKey(packet.senderPublicKey) }.getOrNull() ?: return false
        return CryptoEngine.verify(
            publicKey = pubKey,
            data = packet.handshakeSigningMaterial().toByteArray(Charsets.UTF_8),
            signatureBase64 = packet.signature
        )
    }

    private suspend fun handleRoutablePacket(fromAddress: String, packet: MeshPacket) {
        val fromPeerId = addressToPeerId[fromAddress]
            ?: packet.lastHopId.takeIf { it.isNotBlank() }
            ?: packet.senderId.takeIf { it.isNotBlank() }
            ?: return
        addressToPeerId.putIfAbsent(fromAddress, fromPeerId)
        val fromPeer = peerRepository.getPeer(fromPeerId)
        if (fromPeer?.trustStatus == TrustStatus.BLOCKED) return

        val decision = meshRouter.handleIncomingPacket(
            packet = packet,
            fromPeerId = fromPeerId,
            connectedTrustedPeerIds = activeLinks.keys.toSet(),
            relayEnabled = currentSettings.relayEnabled
        )
        BleDebugLog.log(TAG, "ROUTE type=${packet.type} id=${packet.messageId.take(8)} decision=${decision::class.simpleName} ${(decision as? RoutingDecision.Drop)?.reason.orEmpty()}")

        when (decision) {
            is RoutingDecision.DeliverLocally -> {
                if (packet.type == PacketType.DATA) {
                    deliverDataLocally(packet, fromPeerId)
                } else if (packet.type == PacketType.ACK) {
                    val route = if (packet.hopCount > 0) DeliveryRoute.RELAYED else DeliveryRoute.DIRECT
                    meshRouter.onMessageAcknowledged(packet.ackMessageId)
                    messagingRepository.updateMessageStatus(
                        messageId = packet.ackMessageId,
                        status = DeliveryStatus.DELIVERED,
                        route = route,
                        hopCount = packet.hopCount
                    )
                }
            }

            is RoutingDecision.ForwardToPeers -> {
                if (decision.targetPeerIds.isNotEmpty()) {
                    _messagesForwardedCount.value = meshRouter.messagesForwardedCount
                    markPeerRelayingBriefly(fromPeerId)
                    for (targetId in decision.targetPeerIds) {
                        markPeerRelayingBriefly(targetId)
                        sendPacketToPeer(targetId, decision.packet)
                    }
                }
            }

            is RoutingDecision.Drop -> {
                Log.d(TAG, "Dropped packet ${packet.messageId}: ${decision.reason}")
            }
        }
    }

    private suspend fun deliverDataLocally(packet: MeshPacket, fromPeerId: String) {
        val senderPubKey = packet.senderPublicKey.ifBlank {
            peerRepository.getPeer(packet.senderId)?.publicKey.orEmpty()
        }
        if (senderPubKey.isBlank()) {
            Log.w(TAG, "Cannot decrypt message ${packet.messageId}: unknown sender public key")
            return
        }
        val plaintext = keystoreManager.decryptFromPeer(
            remotePublicKeyEncoded = senderPubKey,
            ciphertextBase64 = packet.encryptedPayload,
            messageId = packet.messageId
        ) ?: run {
            BleDebugLog.log(TAG, "DECRYPT_FAIL id=${packet.messageId.take(8)} from=${packet.senderId.take(8)}")
            Log.w(TAG, "AES-GCM decryption failed for message ${packet.messageId}")
            return
        }
        BleDebugLog.log(TAG, "DECRYPT_OK id=${packet.messageId.take(8)} len=${plaintext.length}")

        // Ensure sender exists in peers table for conversation display
        if (peerRepository.getPeer(packet.senderId) == null) {
            peerRepository.upsertPeer(
                peerId = packet.senderId,
                username = packet.senderName.ifBlank { "Node ${packet.senderId.take(6).uppercase()}" },
                publicKey = senderPubKey,
                bluetoothAddress = null,
                trustStatus = TrustStatus.TRUSTED
            )
        }

        val now = System.currentTimeMillis()
        val safeTimestamp = if (kotlin.math.abs(packet.timestamp - now) > 10 * 60 * 1000L) now else packet.timestamp
        val inserted = messagingRepository.saveIncomingMessage(
            messageId = packet.messageId,
            senderId = packet.senderId,
            receiverId = packet.receiverId,
            plaintext = plaintext,
            timestamp = safeTimestamp,
            hopCount = packet.hopCount,
            ttl = packet.ttl,
            expiresAt = now + BleConstants.MESSAGE_EXPIRATION_MS
        )

        if (inserted) {
            val senderDisplayName = peerRepository.getPeer(packet.senderId)?.username
                ?: packet.senderName.ifBlank { "NoNet" }
            notificationHelper.showIncomingMessage(
                senderName = senderDisplayName,
                messageText = plaintext,
                senderId = packet.senderId
            )
        }

        // Send explicit ACK receipt back to original sender (directly or via relay)
        val ackPacket = MeshPacket(
            type = PacketType.ACK,
            messageId = UUID.randomUUID().toString(),
            ackMessageId = packet.messageId,
            senderId = keystoreManager.localDeviceId,
            receiverId = packet.senderId,
            ttl = BleConstants.DEFAULT_TTL,
            hopCount = 0,
            lastHopId = keystoreManager.localDeviceId
        )

        val directSent = sendPacketToPeer(packet.senderId, ackPacket)
        if (!directSent) {
            // Send ACK back through the relay peer that delivered this packet
            sendPacketToPeer(fromPeerId, ackPacket)
        }
    }

    private suspend fun dispatchOutgoingMessage(
        messageId: String,
        receiverId: String,
        receiverPublicKey: String,
        plaintext: String,
        expiresAt: Long
    ) {
        val encrypted = keystoreManager.encryptForPeer(receiverPublicKey, plaintext, messageId)
        val localUser = peerRepository.observeLocalUser().first()
        val isDirect = activeLinks.containsKey(receiverId)
        val packet = MeshPacket(
            type = PacketType.DATA,
            messageId = messageId,
            senderId = keystoreManager.localDeviceId,
            receiverId = receiverId,
            senderName = if (isDirect) "" else (localUser?.username ?: "NoNet Node"),
            // Direct peers already exchanged public keys during handshake; omit 124B key for fast compact packets
            senderPublicKey = if (isDirect) "" else keystoreManager.localPublicKeyEncoded,
            encryptedPayload = encrypted,
            timestamp = System.currentTimeMillis(),
            expiresAt = expiresAt,
            ttl = BleConstants.DEFAULT_TTL,
            hopCount = 0,
            lastHopId = keystoreManager.localDeviceId
        )

        // 1. Direct path if recipient is directly connected via GATT
        if (activeLinks.containsKey(receiverId)) {
            messagingRepository.updateMessageStatus(messageId, DeliveryStatus.SENDING, DeliveryRoute.DIRECT)
            val sent = sendPacketToPeer(receiverId, packet)
            if (sent) {
                // Important: NEVER mark DELIVERED here — wait for receiver's ACK!
                messagingRepository.updateMessageStatus(messageId, DeliveryStatus.SENT_TO_PEER, DeliveryRoute.DIRECT)
            } else {
                meshRouter.enqueueForCarry(packet)
                messagingRepository.updateMessageStatus(messageId, DeliveryStatus.FAILED, DeliveryRoute.PENDING)
            }
            return
        }

        // 2. Store-carry-forward relay path if other trusted peers are connected
        meshRouter.enqueueForCarry(packet)
        if (currentSettings.relayEnabled && activeLinks.isNotEmpty()) {
            messagingRepository.updateMessageStatus(messageId, DeliveryStatus.SENDING, DeliveryRoute.RELAYED)
            var forwardedAny = false
            for (relayPeerId in activeLinks.keys) {
                if (sendPacketToPeer(relayPeerId, packet)) {
                    forwardedAny = true
                    markPeerRelayingBriefly(relayPeerId)
                }
            }
            if (forwardedAny) {
                messagingRepository.updateMessageStatus(messageId, DeliveryStatus.RELAYED, DeliveryRoute.RELAYED)
            } else {
                messagingRepository.updateMessageStatus(messageId, DeliveryStatus.QUEUED, DeliveryRoute.PENDING)
            }
        } else {
            // 3. No peers currently linked -> stays genuinely QUEUED locally, and trigger auto-reconnect to recipient if known
            messagingRepository.updateMessageStatus(messageId, DeliveryStatus.QUEUED, DeliveryRoute.PENDING)
            val peer = peerRepository.getPeer(receiverId)
            val addr = peer?.bluetoothAddress
            if (peer?.trustStatus == TrustStatus.TRUSTED && !addr.isNullOrBlank()) {
                val dev = remoteDevices[addr]
                    ?: runCatching { permissionHelper.bluetoothAdapter?.getRemoteDevice(addr) }.getOrNull()
                if (dev != null && !gattClientManager.isConnected(addr)) {
                    gattClientManager.connect(dev, isRetry = true, autoConnect = true)
                }
            }
        }
    }

    private suspend fun flushPendingAndCarryBufferToPeer(peerId: String) {
        // 1. Flush any locally queued outgoing messages
        val queued = messagingRepository.getQueuedMessagesForRelay()
        for (msg in queued) {
            if (msg.receiverId == peerId || currentSettings.relayEnabled) {
                val peer = peerRepository.getPeer(msg.receiverId) ?: continue
                if (peer.publicKey.isNotBlank()) {
                    dispatchOutgoingMessage(
                        messageId = msg.messageId,
                        receiverId = msg.receiverId,
                        receiverPublicKey = peer.publicKey,
                        plaintext = msg.text,
                        expiresAt = msg.expiresAt
                    )
                }
            }
        }

        // 2. Flush store-carry-forward relay buffer packets from other users
        if (currentSettings.relayEnabled) {
            val carried = meshRouter.getPacketsForNewlyConnectedPeer(peerId)
            for (packet in carried) {
                if (sendPacketToPeer(peerId, packet)) {
                    _messagesForwardedCount.value = meshRouter.messagesForwardedCount + 1
                    markPeerRelayingBriefly(peerId)
                }
            }
        }
    }

    private fun registerAuthenticatedLink(
        peerId: String,
        username: String,
        publicKey: String,
        bluetoothAddress: String,
        viaGattClient: Boolean,
        explicitClientAddress: String? = null
    ) {
        val prev = activeLinks[peerId]
        val clientAddr = explicitClientAddress
            ?: (if (viaGattClient || gattClientManager.isConnected(bluetoothAddress)) bluetoothAddress else null)
            ?: prev?.clientAddress
        val serverAddr = (if (!viaGattClient || gattServerManager.hasConnectedClient(bluetoothAddress)) bluetoothAddress else null)
            ?: prev?.serverAddress

        activeLinks[peerId] = ActivePeerLink(
            peerId = peerId,
            username = username,
            publicKey = publicKey,
            clientAddress = clientAddr,
            serverAddress = serverAddr
        )
        clientAddr?.let { addressToPeerId[it] = peerId }
        serverAddr?.let { addressToPeerId[it] = peerId }
        _connectedPeerIds.value = activeLinks.keys.toSet()
        scope.launch {
            peerRepository.upsertDiscoveredDevice(
                deviceId = peerId,
                deviceName = username,
                lastSeen = System.currentTimeMillis(),
                status = ConnectionStatus.CONNECTED
            )
        }
    }

    private fun handleDisconnectedAddress(address: String) {
        _connectingAddresses.value = _connectingAddresses.value - address
        val peerId = addressToPeerId.remove(address)
        if (peerId != null) {
            val link = activeLinks[peerId]
            if (link != null) {
                val remainingClient = if (link.clientAddress == address) null else link.clientAddress
                val remainingServer = if (link.serverAddress == address) null else link.serverAddress
                val stillAlive = (remainingClient != null && gattClientManager.isConnected(remainingClient)) ||
                    (remainingServer != null && gattServerManager.hasConnectedClient(remainingServer))
                if (stillAlive) {
                    activeLinks[peerId] = link.copy(clientAddress = remainingClient, serverAddress = remainingServer)
                } else {
                    activeLinks.remove(peerId)
                }
            }
            _connectedPeerIds.value = activeLinks.keys.toSet()
        }
        // Restart BLE advertising after disconnect (budget BLE chips often pause advertising on disconnect)
        if (currentSettings.deviceVisible && hardwareState.value == BluetoothHardwareState.READY) {
            scope.launch {
                advertiserManager.stopAdvertising()
                delay(300L)
                ensureRadioServerAndAdvertising()
            }
        }
    }

    private suspend fun sendPacketToPeer(peerId: String, packet: MeshPacket): Boolean {
        val link = activeLinks[peerId] ?: run {
            BleDebugLog.log(TAG, "TX_NO_LINK peer=${peerId.take(8)} type=${packet.type}")
            return false
        }
        BleDebugLog.log(TAG, "TX_TRY peer=${peerId.take(8)} type=${packet.type} cAddr=${link.clientAddress} cConn=${link.clientAddress?.let { gattClientManager.isConnected(it) }} sAddr=${link.serverAddress} sConn=${link.serverAddress?.let { gattServerManager.hasConnectedClient(it) }}")
        // 1. Prefer proven outbound GATT Client writeCharacteristic(RX)
        link.clientAddress?.let { addr ->
            if (gattClientManager.isConnected(addr) && gattClientManager.sendPacket(addr, packet)) {
                BleDebugLog.log(TAG, "TX_OK_CLIENT_1 addr=$addr type=${packet.type}")
                return true
            }
        }
        // 2. Try serverAddress via GATT Client if reverse client is connected on that address
        link.serverAddress?.let { addr ->
            if (gattClientManager.isConnected(addr) && gattClientManager.sendPacket(addr, packet)) {
                BleDebugLog.log(TAG, "TX_OK_CLIENT_2 addr=$addr type=${packet.type}")
                return true
            }
        }
        // 3. Fall back to GATT Server outbox (Read-Pull + Wake-Notify)
        link.serverAddress?.let { addr ->
            if (gattServerManager.hasConnectedClient(addr) && gattServerManager.sendPacketToClient(addr, packet)) {
                BleDebugLog.log(TAG, "TX_OK_SERVER_OUTBOX_1 addr=$addr type=${packet.type}")
                return true
            }
        }
        link.clientAddress?.let { addr ->
            if (gattServerManager.hasConnectedClient(addr) && gattServerManager.sendPacketToClient(addr, packet)) {
                BleDebugLog.log(TAG, "TX_OK_SERVER_OUTBOX_2 addr=$addr type=${packet.type}")
                return true
            }
        }
        BleDebugLog.log(TAG, "TX_ALL_FAILED peer=${peerId.take(8)} type=${packet.type}")
        return false
    }

    private suspend fun sendRawToAddress(address: String, packet: MeshPacket): Boolean {
        if (gattClientManager.isConnected(address)) {
            if (gattClientManager.sendPacket(address, packet)) return true
        }
        if (gattServerManager.hasConnectedClient(address)) {
            if (gattServerManager.sendPacketToClient(address, packet)) return true
        }
        return false
    }

    private fun markPeerRelayingBriefly(peerId: String) {
        _relayingPeerIds.value = _relayingPeerIds.value + peerId
        scope.launch {
            delay(3_500L)
            _relayingPeerIds.value = _relayingPeerIds.value - peerId
        }
    }

    companion object {
        private const val TAG = "NoNetBluetoothCtrl"
    }
}
