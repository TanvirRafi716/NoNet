package com.nonet.messenger.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.os.ParcelUuid
import android.util.Log
import com.nonet.messenger.bluetooth.protocol.BleConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages BLE advertising so nearby NoNet devices can discover this node
 * without needing internet, Wi-Fi, or cellular networks.
 *
 * Packet budget (strictly <= 31 bytes per BLE legacy advertising spec):
 * - Primary ADV: Flags (3B) + 128-bit Service UUID (18B) = 21 bytes.
 * - Scan Response: Manufacturer Data header (4B) + "id8|name" (<= 24B UTF-8) <= 28 bytes.
 */
class BleAdvertiserManager(
    private val permissionHelper: BlePermissionHelper
) {
    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var advertiser: BluetoothLeAdvertiser? = null

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            Log.i(TAG, "BLE advertising started successfully")
            _isAdvertising.value = true
            _lastError.value = null
        }

        override fun onStartFailure(errorCode: Int) {
            val reason = when (errorCode) {
                ADVERTISE_FAILED_DATA_TOO_LARGE -> "Advertising payload too large"
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "Too many active BLE advertisers"
                ADVERTISE_FAILED_ALREADY_STARTED -> "Advertising already active"
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "BLE peripheral mode unsupported on this device"
                else -> "Advertising failed (code $errorCode)"
            }
            Log.w(TAG, reason)
            _isAdvertising.value = errorCode == ADVERTISE_FAILED_ALREADY_STARTED
            _lastError.value = if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) null else reason
        }
    }

    @SuppressLint("MissingPermission")
    fun startAdvertising(deviceId: String, displayName: String): Boolean {
        if (!permissionHelper.hasBlePermissions()) {
            _lastError.value = "Bluetooth permissions required"
            return false
        }
        val adapter = permissionHelper.bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _lastError.value = "Bluetooth is turned off"
            return false
        }
        val bleAdvertiser = adapter.bluetoothLeAdvertiser
        if (bleAdvertiser == null) {
            _lastError.value = "This device does not support BLE advertising"
            return false
        }

        if (_isAdvertising.value) return true

        advertiser = bleAdvertiser
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .build()

        val serviceUuid = ParcelUuid(BleConstants.SERVICE_UUID)
        // Primary ADV packet: 3B flags + 18B 128-bit UUID = 21 bytes (<= 31B limit)
        val advertiseData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(serviceUuid)
            .build()

        // Scan Response packet: 4B Manufacturer header + <= 24B UTF-8 payload = <= 28 bytes (<= 31B limit)
        val compactMeta = buildCompactMetaBytes(deviceId, displayName, maxBytes = 24)
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addManufacturerData(BleConstants.MANUFACTURER_ID, compactMeta)
            .build()

        return try {
            bleAdvertiser.startAdvertising(settings, advertiseData, scanResponse, advertiseCallback)
            true
        } catch (e: SecurityException) {
            _lastError.value = "Missing BLUETOOTH_ADVERTISE permission"
            false
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Failed to start BLE advertising"
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopAdvertising() {
        try {
            advertiser?.stopAdvertising(advertiseCallback)
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission error stopping advertising", e)
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping advertising", e)
        } finally {
            _isAdvertising.value = false
        }
    }

    private fun buildCompactMetaBytes(deviceId: String, displayName: String, maxBytes: Int): ByteArray {
        val prefix = "${deviceId.take(8)}|"
        val prefixBytes = prefix.toByteArray(Charsets.UTF_8)
        val remaining = (maxBytes - prefixBytes.size).coerceAtLeast(0)
        val sb = StringBuilder()
        var used = 0
        for (ch in displayName.trim()) {
            val chBytes = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + chBytes > remaining) break
            sb.append(ch)
            used += chBytes
        }
        return (prefix + sb.toString()).toByteArray(Charsets.UTF_8)
    }

    companion object {
        private const val TAG = "BleAdvertiserManager"
    }
}
