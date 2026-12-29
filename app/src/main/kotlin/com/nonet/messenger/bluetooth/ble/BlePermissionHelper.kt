package com.nonet.messenger.bluetooth.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.nonet.messenger.domain.model.BluetoothHardwareState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Handles Android version differences (API 26–30 vs API 31+) for BLE permissions
 * and monitors real-time Bluetooth adapter state changes.
 */
class BlePermissionHelper(private val context: Context) {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _hardwareState = MutableStateFlow(evaluateState())
    val hardwareState: StateFlow<BluetoothHardwareState> = _hardwareState.asStateFlow()

    private var receiverRegistered = false

    private val adapterStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                refreshState()
            }
        }
    }

    fun startMonitoring() {
        if (!receiverRegistered) {
            runCatching {
                val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
                ContextCompat.registerReceiver(
                    context,
                    adapterStateReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                receiverRegistered = true
            }
        }
        refreshState()
    }

    fun stopMonitoring() {
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(adapterStateReceiver) }
            receiverRegistered = false
        }
    }

    fun refreshState(): BluetoothHardwareState {
        val state = evaluateState()
        _hardwareState.value = state
        return state
    }

    fun requiredPermissions(): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_SCAN
            perms += Manifest.permission.BLUETOOTH_ADVERTISE
            perms += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            perms += Manifest.permission.BLUETOOTH
            perms += Manifest.permission.BLUETOOTH_ADMIN
            perms += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        return perms.toTypedArray()
    }

    fun hasBlePermissions(): Boolean {
        val bleOnly = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
        return bleOnly.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isBleSupported(): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            bluetoothAdapter != null
    }

    private fun evaluateState(): BluetoothHardwareState {
        if (!isBleSupported()) return BluetoothHardwareState.UNSUPPORTED
        if (!hasBlePermissions()) return BluetoothHardwareState.MISSING_PERMISSIONS
        val adapter = bluetoothAdapter ?: return BluetoothHardwareState.UNSUPPORTED
        return if (adapter.isEnabled) {
            BluetoothHardwareState.READY
        } else {
            BluetoothHardwareState.DISABLED
        }
    }
}
