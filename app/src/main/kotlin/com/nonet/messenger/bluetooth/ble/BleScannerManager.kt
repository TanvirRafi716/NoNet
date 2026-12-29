package com.nonet.messenger.bluetooth.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.BatteryManager
import android.os.ParcelUuid
import android.util.Log
import com.nonet.messenger.bluetooth.protocol.BleConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class RawBleDiscovery(
    val bluetoothDevice: BluetoothDevice,
    val bluetoothAddress: String,
    val advertisedDeviceId: String,
    val advertisedName: String,
    val rssi: Int,
    val lastSeenMs: Long
)

/**
 * Scans for real nearby NoNet BLE devices advertising [BleConstants.SERVICE_UUID]
 * or [BleConstants.MANUFACTURER_ID].
 *
 * Uses aggressive software-side UUID/manufacturer matching to avoid known OEM
 * Bluetooth chipset bugs with hardware 128-bit UUID scan filters, while still
 * displaying ONLY real NoNet devices. Never generates mock or simulated devices.
 */
class BleScannerManager(
    private val context: Context,
    private val permissionHelper: BlePermissionHelper,
    private val scope: CoroutineScope
) {
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _discoveredMap = ConcurrentHashMap<String, RawBleDiscovery>()
    private val _discoveredDevices = MutableStateFlow<List<RawBleDiscovery>>(emptyList())
    val discoveredDevices: StateFlow<List<RawBleDiscovery>> = _discoveredDevices.asStateFlow()

    private val targetParcelUuid = ParcelUuid(BleConstants.SERVICE_UUID)
    private var scanner: BluetoothLeScanner? = null
    private var pruneJob: Job? = null

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            val reason = when (errorCode) {
                SCAN_FAILED_ALREADY_STARTED -> "BLE scan already active"
                SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "BLE scanner registration failed"
                SCAN_FAILED_FEATURE_UNSUPPORTED -> "BLE scanning unsupported on this hardware"
                else -> "BLE scan failed (code $errorCode)"
            }
            Log.w(TAG, reason)
            _isScanning.value = errorCode == SCAN_FAILED_ALREADY_STARTED
            _lastError.value = if (errorCode == SCAN_FAILED_ALREADY_STARTED) null else reason
        }
    }

    @SuppressLint("MissingPermission")
    fun startScanning(): Boolean {
        if (!permissionHelper.hasBlePermissions()) {
            _lastError.value = "Bluetooth scan permission required"
            return false
        }
        val adapter = permissionHelper.bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _lastError.value = "Bluetooth is disabled"
            return false
        }
        val bleScanner = adapter.bluetoothLeScanner
        if (bleScanner == null) {
            _lastError.value = "BLE scanner unavailable"
            return false
        }

        if (_isScanning.value) return true

        scanner = bleScanner
        val adaptiveScanMode = resolveAdaptiveScanMode()
        val settings = ScanSettings.Builder()
            .setScanMode(adaptiveScanMode)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()

        return try {
            // Unfiltered hardware scan + strict NoNet UUID/Manufacturer filtering in handleResult()
            // avoids broken 128-bit UUID hardware scan filters on many Android chipsets.
            bleScanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
            _lastError.value = null
            startPruningLoop()
            Log.i(TAG, "BLE scanning started (aggressive mode)")
            true
        } catch (e: SecurityException) {
            _lastError.value = "Missing BLUETOOTH_SCAN permission"
            false
        } catch (e: Exception) {
            _lastError.value = e.message ?: "Failed to start BLE scan"
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() {
        pruneJob?.cancel()
        pruneJob = null
        try {
            scanner?.stopScan(scanCallback)
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission error stopping scan", e)
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping scan", e)
        } finally {
            _isScanning.value = false
        }
    }

    fun clearDiscovered() {
        _discoveredMap.clear()
        _discoveredDevices.value = emptyList()
    }

    @SuppressLint("MissingPermission")
    private fun handleResult(result: ScanResult) {
        val scanRecord = result.scanRecord ?: return
        val hasNoNetUuid = scanRecord.serviceUuids?.contains(targetParcelUuid) == true
        val mfgData = scanRecord.getManufacturerSpecificData(BleConstants.MANUFACTURER_ID)
        val serviceData = scanRecord.getServiceData(targetParcelUuid)

        // Strictly accept ONLY real NoNet devices
        if (!hasNoNetUuid && mfgData == null && serviceData == null) return

        val device = result.device ?: return
        val address = device.address ?: return
        val now = System.currentTimeMillis()

        val metaBytes = mfgData ?: serviceData
        val parsedMeta = metaBytes?.let { String(it, Charsets.UTF_8) }.orEmpty()
        val parts = parsedMeta.split("|", limit = 2)
        val advertisedId = parts.getOrNull(0)?.takeIf { it.isNotBlank() }
            ?: address.replace(":", "").lowercase()
        val advertisedName = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "NoNet-${advertisedId.take(4).uppercase()}"

        val existing = _discoveredMap[address]
        val smoothedRssi = if (existing != null) {
            ((existing.rssi * 0.65f) + (result.rssi * 0.35f)).toInt()
        } else {
            result.rssi
        }

        _discoveredMap[address] = RawBleDiscovery(
            bluetoothDevice = device,
            bluetoothAddress = address,
            advertisedDeviceId = advertisedId,
            advertisedName = advertisedName,
            rssi = smoothedRssi,
            lastSeenMs = now
        )
        publishList()
    }

    private fun startPruningLoop() {
        pruneJob?.cancel()
        pruneJob = scope.launch {
            while (isActive && _isScanning.value) {
                delay(5_000L)
                val cutoff = System.currentTimeMillis() - BleConstants.DEVICE_STALE_TIMEOUT_MS
                val removed = _discoveredMap.entries.removeIf { it.value.lastSeenMs < cutoff }
                if (removed) publishList()
            }
        }
    }

    private fun resolveAdaptiveScanMode(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            ?: return ScanSettings.SCAN_MODE_LOW_LATENCY
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return when {
            charging || level >= 40 || level < 0 -> ScanSettings.SCAN_MODE_LOW_LATENCY
            level >= 20 -> ScanSettings.SCAN_MODE_BALANCED
            else -> ScanSettings.SCAN_MODE_LOW_POWER
        }
    }

    private fun publishList() {
        _discoveredDevices.value = _discoveredMap.values.sortedByDescending { it.rssi }
    }

    companion object {
        private const val TAG = "BleScannerManager"
    }
}
