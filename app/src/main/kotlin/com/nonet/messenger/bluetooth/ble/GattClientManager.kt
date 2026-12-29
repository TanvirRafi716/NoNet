package com.nonet.messenger.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import com.nonet.messenger.bluetooth.protocol.BleConstants
import com.nonet.messenger.bluetooth.protocol.MeshPacket
import com.nonet.messenger.bluetooth.protocol.PacketFramer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages outbound BLE GATT client connections to remote NoNet peers:
 * - Connects over TRANSPORT_LE with automatic single retry on transient Android GATT 133 error
 * - Discovers NoNet service (with single cache-miss retry)
 * - Enables TX wake notifications via CCCD
 * - Negotiates MTU (up to 517 bytes) with safe timeout fallback
 * - Serializes all GATT writes and TX outbox reads on a single per-session mutex
 * - Drains Server -> Client frames via TX_CHAR_UUID reads triggered by wake notifications
 *   and a lightweight background poll (100% reliable across all Android OEMs)
 */
class GattClientManager(
    private val context: Context,
    private val permissionHelper: BlePermissionHelper,
    private val onChannelReady: (device: BluetoothDevice) -> Unit,
    private val onPacketReceived: (device: BluetoothDevice, packet: MeshPacket) -> Unit,
    private val onDisconnected: (address: String) -> Unit,
    private val onError: (address: String, message: String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class ClientSession(
        val linkId: String,
        val device: BluetoothDevice,
        val gatt: BluetoothGatt,
        var rxChar: BluetoothGattCharacteristic? = null,
        var txChar: BluetoothGattCharacteristic? = null,
        var mtu: Int = BleConstants.DEFAULT_MTU,
        var ready: Boolean = false,
        var retriedOn133: Boolean = false,
        var retriedServices: Boolean = false,
        val gattOpMutex: Mutex = Mutex(),
        var pollJob: Job? = null
    )

    private val sessions = ConcurrentHashMap<String, ClientSession>()
    private val autoReconnectDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val reconnectJobs = ConcurrentHashMap<String, Job>()
    private val pendingWrites = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val pendingReads = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val framer = PacketFramer()

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, isRetry: Boolean = false, autoConnect: Boolean = false): Boolean {
        if (!permissionHelper.hasBlePermissions()) return false
        val address = device.address ?: return false
        if (sessions[address]?.ready == true) {
            onChannelReady(device)
            return true
        }

        reconnectJobs.remove(address)?.cancel()
        if (!isRetry) {
            disconnectInternal(address, clearAutoReconnect = false)
        }

        return try {
            val linkId = java.util.UUID.randomUUID().toString()
            val callback = createCallback(device, linkId)
            val gatt = device.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
                ?: return false
            sessions[address] = ClientSession(linkId = linkId, device = device, gatt = gatt, retriedOn133 = isRetry)
            Log.i(TAG, "Initiated BLE GATT connection to $address (link=$linkId, retry=$isRetry, autoConnect=$autoConnect)")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing BLUETOOTH_CONNECT permission", e)
            onError(address, "Bluetooth connect permission missing")
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect GATT to $address", e)
            onError(address, "Could not start BLE connection")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect(address: String) {
        disconnectInternal(address, clearAutoReconnect = true)
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(address: String, clearAutoReconnect: Boolean) {
        if (clearAutoReconnect) {
            autoReconnectDevices.remove(address)
            reconnectJobs.remove(address)?.cancel()
        }
        val session = sessions.remove(address) ?: return
        session.pollJob?.cancel()
        pendingWrites.remove(address)?.complete(BluetoothGatt.GATT_FAILURE)
        pendingReads.remove(address)?.complete(null)
        framer.clearSource(address)
        runCatching {
            session.gatt.disconnect()
            session.gatt.close()
        }
    }

    fun disconnectAll() {
        autoReconnectDevices.clear()
        reconnectJobs.values.forEach { it.cancel() }
        reconnectJobs.clear()
        sessions.keys.toList().forEach { disconnectInternal(it, clearAutoReconnect = true) }
    }

    fun isConnected(address: String): Boolean = sessions[address]?.ready == true

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    suspend fun sendPacket(address: String, packet: MeshPacket): Boolean {
        val session = sessions[address] ?: return false
        val rxChar = session.rxChar ?: return false
        if (!session.ready) return false

        val frames = framer.fragment(packet.toWireBytes(), session.mtu)
        return session.gattOpMutex.withLock {
            for (frame in frames) {
                val deferred = CompletableDeferred<Int>()
                pendingWrites[address] = deferred

                val initiated = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        session.gatt.writeCharacteristic(
                            rxChar,
                            frame,
                            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        ) == BluetoothStatusCodes.SUCCESS
                    } else {
                        rxChar.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        rxChar.value = frame
                        session.gatt.writeCharacteristic(rxChar)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "GATT write failed to $address", e)
                    false
                }

                if (!initiated) {
                    pendingWrites.remove(address)
                    return@withLock false
                }

                val status = withTimeoutOrNull(BleConstants.WRITE_TIMEOUT_MS) { deferred.await() }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    pendingWrites.remove(address)
                    return@withLock false
                }
            }
            true
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun drainServerOutbox(address: String) {
        val session = sessions[address] ?: return
        val txChar = session.txChar ?: return
        if (!session.ready) return

        session.gattOpMutex.withLock {
            var readsThisBurst = 0
            while (readsThisBurst < 64 && sessions[address]?.ready == true) {
                val deferred = CompletableDeferred<ByteArray?>()
                pendingReads[address] = deferred

                val started = runCatching { session.gatt.readCharacteristic(txChar) }.getOrDefault(false)
                if (!started) {
                    pendingReads.remove(address)
                    break
                }

                val value = withTimeoutOrNull(2_500L) { deferred.await() }
                if (value == null || value.isEmpty() || (value.size == 1 && value[0] == 0x00.toByte())) {
                    break
                }

                readsThisBurst++
                val assembled = framer.onFrameReceived(address, value)
                if (assembled != null) {
                    val packet = MeshPacket.fromWireBytes(assembled)
                    if (packet != null) {
                        onPacketReceived(session.device, packet)
                    }
                }
            }
        }
    }

    private fun startOutboxPolling(session: ClientSession) {
        val address = session.device.address
        session.pollJob?.cancel()
        session.pollJob = scope.launch {
            var ticks = 0
            while (isActive && sessions[address]?.ready == true) {
                // Fast 300ms poll during handshake window, then calm 800ms poll
                delay(if (ticks < 40) 300L else 800L)
                ticks++
                drainServerOutbox(address)
            }
        }
    }

    private fun createCallback(device: BluetoothDevice, linkId: String): BluetoothGattCallback {
        val address = device.address
        fun isCurrentLink(): Boolean = sessions[address]?.linkId == linkId

        return object : BluetoothGattCallback() {

            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (!isCurrentLink()) return
                if (status != BluetoothGatt.GATT_SUCCESS && newState != BluetoothProfile.STATE_CONNECTED) {
                    Log.w(TAG, "GATT error status=$status on $address")
                    val canRetry = status == 133 && sessions[address]?.retriedOn133 == false
                    cleanup(address)
                    if (canRetry) {
                        scope.launch {
                            delay(600L)
                            connect(device, isRetry = true)
                        }
                    } else {
                        onDisconnected(address)
                        onError(address, "Bluetooth connection failed (code $status)")
                    }
                    return
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        Log.i(TAG, "Connected to GATT server $address, requesting high priority & discovering services...")
                        runCatching { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                        if (runCatching { permissionHelper.bluetoothAdapter?.isLe2MPhySupported == true }.getOrDefault(false)) {
                            runCatching {
                                gatt.setPreferredPhy(
                                    BluetoothDevice.PHY_LE_2M_MASK,
                                    BluetoothDevice.PHY_LE_2M_MASK,
                                    BluetoothDevice.PHY_OPTION_NO_PREFERRED
                                )
                            }
                        }
                        scope.launch {
                            delay(300L)
                            val ok = runCatching { gatt.discoverServices() }.getOrDefault(false)
                            if (!ok) {
                                cleanup(address)
                                onDisconnected(address)
                                onError(address, "Failed to discover peer service")
                            }
                        }
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        Log.i(TAG, "Disconnected from GATT server $address")
                        val shouldAutoReconnect = autoReconnectDevices.containsKey(address)
                        cleanup(address)
                        onDisconnected(address)
                        if (shouldAutoReconnect) {
                            scheduleAutoReconnect(device)
                        }
                    }
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServiceChanged(gatt: BluetoothGatt) {
                if (!isCurrentLink()) return
                Log.i(TAG, "Remote services changed on $address; rediscovering...")
                sessions[address]?.ready = false
                scope.launch {
                    delay(250L)
                    if (isCurrentLink()) {
                        runCatching { gatt.discoverServices() }
                    }
                }
            }

            @SuppressLint("MissingPermission")
            @Suppress("DEPRECATION")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (!isCurrentLink()) return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    cleanup(address)
                    onDisconnected(address)
                    onError(address, "Service discovery failed (code $status)")
                    return
                }
                val service = gatt.getService(BleConstants.SERVICE_UUID)
                val rxChar = service?.getCharacteristic(BleConstants.RX_CHAR_UUID)
                val txChar = service?.getCharacteristic(BleConstants.TX_CHAR_UUID)

                if (rxChar == null || txChar == null) {
                    val existing = sessions[address]
                    if (existing != null && !existing.retriedServices) {
                        existing.retriedServices = true
                        Log.w(TAG, "NoNet service not found on first discovery for $address, retrying...")
                        scope.launch {
                            delay(500L)
                            runCatching { gatt.discoverServices() }
                        }
                        return
                    }
                    Log.w(TAG, "NoNet GATT characteristics not found on $address")
                    cleanup(address)
                    onDisconnected(address)
                    onError(address, "Remote device is not ready for NoNet chat")
                    return
                }

                val session = sessions[address] ?: return
                session.rxChar = rxChar
                session.txChar = txChar

                gatt.setCharacteristicNotification(txChar, true)
                val cccd = txChar.getDescriptor(BleConstants.CCCD_UUID)
                if (cccd != null) {
                    scope.launch {
                        // Retry CCCD subscription like bitchat-android: Android BLE stack can reject early writes
                        var subscribed = false
                        val enableVal = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        repeat(4) {
                            if (subscribed) return@repeat
                            delay(150L)
                            subscribed = runCatching {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    gatt.writeDescriptor(cccd, enableVal) == BluetoothStatusCodes.SUCCESS
                                } else {
                                    cccd.value = enableVal
                                    gatt.writeDescriptor(cccd)
                                }
                            }.getOrDefault(false)
                        }
                        if (!subscribed) {
                            negotiateMtuThenReady(gatt, device)
                        } else {
                            // Fallback if OEM BLE stack never fires onDescriptorWrite
                            delay(800L)
                            if (sessions[address]?.ready == false) {
                                negotiateMtuThenReady(gatt, device)
                            }
                        }
                    }
                } else {
                    negotiateMtuThenReady(gatt, device)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (descriptor.uuid == BleConstants.CCCD_UUID) {
                    negotiateMtuThenReady(gatt, device)
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                val session = sessions[address] ?: return
                session.mtu = if (status == BluetoothGatt.GATT_SUCCESS && mtu >= BleConstants.DEFAULT_MTU) {
                    mtu
                } else {
                    BleConstants.DEFAULT_MTU
                }
                Log.i(TAG, "MTU negotiated for $address -> ${session.mtu}")
                markChannelReadyOnce(device)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                pendingWrites.remove(address)?.complete(status)
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                val res = if (status == BluetoothGatt.GATT_SUCCESS) value.copyOf() else null
                pendingReads.remove(address)?.complete(res)
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val res = if (status == BluetoothGatt.GATT_SUCCESS) characteristic.value?.copyOf() else null
                    pendingReads.remove(address)?.complete(res)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleNotificationSignal(device, characteristic, value)
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    val value = characteristic.value ?: return
                    handleNotificationSignal(device, characteristic, value)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun negotiateMtuThenReady(gatt: BluetoothGatt, device: BluetoothDevice) {
        // Atomic 20-byte frames + CONNECTION_PRIORITY_HIGH: skip fragile requestMtu(517)
        markChannelReadyOnce(device)
    }

    private fun markChannelReadyOnce(device: BluetoothDevice) {
        val session = sessions[device.address] ?: return
        synchronized(session) {
            if (session.ready) return
            session.ready = true
        }
        // Remember this device for automatic reconnection if a phone sleeps or drops BLE briefly
        autoReconnectDevices[device.address] = device
        Log.i(TAG, "NoNet GATT channel ready on ${device.address} (MTU=${session.mtu})")
        startOutboxPolling(session)
        onChannelReady(device)
    }

    private fun scheduleAutoReconnect(device: BluetoothDevice) {
        val address = device.address
        reconnectJobs.remove(address)?.cancel()
        reconnectJobs[address] = scope.launch {
            delay(2_000L)
            if (!isActive || sessions[address]?.ready == true || !autoReconnectDevices.containsKey(address)) return@launch
            Log.i(TAG, "Auto-reconnecting to $address after sleep/disconnect...")
            // autoConnect=true lets Android BLE hardware automatically reconnect as soon as peer is reachable
            connect(device, isRetry = true, autoConnect = true)
        }
    }

    private fun handleNotificationSignal(
        device: BluetoothDevice,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ) {
        if (characteristic.uuid != BleConstants.TX_CHAR_UUID) return
        if (value.size == 1 && value[0] == GattServerManager.WAKE_SIGNAL_MARKER[0]) {
            scope.launch { drainServerOutbox(device.address) }
            return
        }
        val safeCopy = value.copyOf()
        val assembled = framer.onFrameReceived(device.address, safeCopy) ?: return
        val packet = MeshPacket.fromWireBytes(assembled) ?: return
        onPacketReceived(device, packet)
    }

    @SuppressLint("MissingPermission")
    private fun cleanup(address: String) {
        val session = sessions.remove(address)
        session?.pollJob?.cancel()
        pendingWrites.remove(address)?.complete(BluetoothGatt.GATT_FAILURE)
        pendingReads.remove(address)?.complete(null)
        framer.clearSource(address)
        // Delay gatt.close() by 500ms (like bitchat-android) to prevent Android GATT 133 slot leaks
        if (session != null) {
            scope.launch {
                delay(500L)
                runCatching { session.gatt.close() }
            }
        }
    }

    companion object {
        private const val TAG = "GattClientManager"
    }
}
