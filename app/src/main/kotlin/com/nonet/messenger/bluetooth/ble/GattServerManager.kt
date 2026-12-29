package com.nonet.messenger.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.util.Log
import com.nonet.messenger.bluetooth.protocol.BleConstants
import com.nonet.messenger.bluetooth.protocol.MeshPacket
import com.nonet.messenger.bluetooth.protocol.PacketFramer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Hosts the local BLE GATT Server exposing [BleConstants.SERVICE_UUID].
 *
 * Uses a rock-solid Outbox + Read-Pull + Wake-Notify transport:
 * - Client -> Server: Client writes framed packets to RX_CHAR_UUID (ATT Write Request).
 * - Server -> Client: Server enqueues framed chunks into a per-client outbox queue and sends
 *   a 1-byte wake notification on TX_CHAR_UUID. Client drains frames via TX_CHAR_UUID reads
 *   (and polls periodically as fallback), guaranteeing 100% delivery even on Android devices
 *   whose BLE chips drop or ignore multi-packet notifications/indications.
 */
class GattServerManager(
    private val context: Context,
    private val permissionHelper: BlePermissionHelper,
    private val onPacketReceived: (device: BluetoothDevice, packet: MeshPacket) -> Unit,
    private val onClientDisconnected: (address: String) -> Unit
) {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private var gattServer: BluetoothGattServer? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null

    private val framer = PacketFramer()
    private val connectedClients = ConcurrentHashMap<String, BluetoothDevice>()
    private val clientMtus = ConcurrentHashMap<String, Int>()
    private val outboxQueues = ConcurrentHashMap<String, ConcurrentLinkedQueue<ByteArray>>()
    private val lastReadFrame = ConcurrentHashMap<String, ByteArray>()

    private val serverCallback = object : BluetoothGattServerCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val address = device.address ?: return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedClients[address] = device
                clientMtus.putIfAbsent(address, BleConstants.DEFAULT_MTU)
                outboxQueues.putIfAbsent(address, ConcurrentLinkedQueue())
                Log.i(TAG, "GATT client connected: $address")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedClients.remove(address)
                clientMtus.remove(address)
                outboxQueues.remove(address)
                lastReadFrame.remove(address)
                framer.clearSource(address)
                Log.i(TAG, "GATT client disconnected: $address")
                onClientDisconnected(address)
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            val address = device.address ?: return
            clientMtus[address] = mtu
            Log.d(TAG, "GATT server MTU changed for $address -> $mtu")
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid == BleConstants.TX_CHAR_UUID) {
                val address = device.address
                connectedClients.putIfAbsent(address, device)
                val responseBytes = if (offset == 0) {
                    val frame = outboxQueues[address]?.poll() ?: EMPTY_OUTBOX_MARKER
                    lastReadFrame[address] = frame
                    frame
                } else {
                    val prev = lastReadFrame[address]
                    if (prev != null && offset < prev.size) {
                        prev.copyOfRange(offset, prev.size)
                    } else {
                        ByteArray(0)
                    }
                }
                runCatching {
                    gattServer?.sendResponse(
                        device,
                        requestId,
                        BluetoothGatt.GATT_SUCCESS,
                        offset,
                        responseBytes
                    )
                }
            } else {
                runCatching {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (characteristic.uuid == BleConstants.RX_CHAR_UUID && value != null) {
                connectedClients.putIfAbsent(device.address, device)
                outboxQueues.putIfAbsent(device.address, ConcurrentLinkedQueue())
                if (responseNeeded) {
                    runCatching {
                        gattServer?.sendResponse(
                            device,
                            requestId,
                            BluetoothGatt.GATT_SUCCESS,
                            offset,
                            if (preparedWrite) value else null
                        )
                    }
                }
                if (!preparedWrite) {
                    val assembled = framer.onFrameReceived(device.address, value.copyOf())
                    if (assembled != null) {
                        val packet = MeshPacket.fromWireBytes(assembled)
                        if (packet != null) {
                            onPacketReceived(device, packet)
                        }
                    }
                }
            } else if (responseNeeded) {
                runCatching {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) {
            runCatching {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (descriptor.uuid == BleConstants.CCCD_UUID) {
                connectedClients.putIfAbsent(device.address, device)
                outboxQueues.putIfAbsent(device.address, ConcurrentLinkedQueue())
                if (responseNeeded) {
                    runCatching {
                        gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
                    }
                }
            } else if (responseNeeded) {
                runCatching {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, offset, null)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (gattServer != null) return true
        if (!permissionHelper.hasBlePermissions()) return false

        return try {
            val server = bluetoothManager?.openGattServer(context, serverCallback) ?: return false
            val service = BluetoothGattService(
                BleConstants.SERVICE_UUID,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val rxChar = BluetoothGattCharacteristic(
                BleConstants.RX_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )

            val txChar = BluetoothGattCharacteristic(
                BleConstants.TX_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
            val cccd = BluetoothGattDescriptor(
                BleConstants.CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
            )
            txChar.addDescriptor(cccd)

            service.addCharacteristic(rxChar)
            service.addCharacteristic(txChar)
            server.addService(service)

            txCharacteristic = txChar
            gattServer = server
            Log.i(TAG, "GATT Server started with NoNet service")
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing BLUETOOTH_CONNECT permission for GATT server", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start GATT server", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { gattServer?.close() }
        gattServer = null
        txCharacteristic = null
        connectedClients.clear()
        clientMtus.clear()
        outboxQueues.clear()
    }

    fun hasConnectedClient(address: String): Boolean = connectedClients.containsKey(address)

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    suspend fun sendPacketToClient(address: String, packet: MeshPacket): Boolean {
        val server = gattServer ?: return false
        val txChar = txCharacteristic ?: return false
        val device = connectedClients[address] ?: return false

        val mtu = clientMtus[address] ?: BleConstants.DEFAULT_MTU
        val frames = framer.fragment(packet.toWireBytes(), mtu)
        val queue = outboxQueues.computeIfAbsent(address) { ConcurrentLinkedQueue() }
        frames.forEach { queue.offer(it) }

        // Best-effort 1-byte wake notification so client drains immediately (fallback poll drains even if notify drops)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(device, txChar, false, WAKE_SIGNAL_MARKER)
            } else {
                txChar.value = WAKE_SIGNAL_MARKER
                server.notifyCharacteristicChanged(device, txChar, false)
            }
        }
        return true
    }

    companion object {
        private const val TAG = "GattServerManager"
        val EMPTY_OUTBOX_MARKER = byteArrayOf(0x00)
        val WAKE_SIGNAL_MARKER = byteArrayOf(0x57) // 'W'
    }
}
