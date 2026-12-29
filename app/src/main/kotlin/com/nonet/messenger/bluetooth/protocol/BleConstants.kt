package com.nonet.messenger.bluetooth.protocol

import java.util.UUID

/**
 * Custom BLE GATT service and characteristic UUIDs for the NoNet offline mesh protocol.
 */
object BleConstants {
    // Primary NoNet Mesh Service UUID advertised in BLE packets and hosted on GattServer
    val SERVICE_UUID: UUID = UUID.fromString("8b4f0001-3c9e-4d2b-a7e1-9c5f2b6a0001")

    // Client -> Server write characteristic (incoming framed MeshPackets)
    val RX_CHAR_UUID: UUID = UUID.fromString("8b4f0002-3c9e-4d2b-a7e1-9c5f2b6a0001")

    // Server -> Client notify characteristic (outgoing framed MeshPackets)
    val TX_CHAR_UUID: UUID = UUID.fromString("8b4f0003-3c9e-4d2b-a7e1-9c5f2b6a0001")

    // Standard Bluetooth Client Characteristic Configuration Descriptor (CCCD)
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Compact 2-byte Manufacturer ID ("NN") for scan-response metadata (fits easily inside 31-byte BLE limit)
    const val MANUFACTURER_ID = 0x4E4E

    // Preferred BLE MTU (Android supports up to 517; ATT header uses 3 bytes -> 514 payload)
    const val REQUESTED_MTU = 517
    const val DEFAULT_MTU = 23

    // Mesh protocol limits
    const val DEFAULT_TTL = 4
    const val MAX_HOPS = 5
    const val MESSAGE_EXPIRATION_MS = 24 * 60 * 60 * 1000L // 24 hours
    const val DEVICE_STALE_TIMEOUT_MS = 25_000L
    const val CONNECTION_TIMEOUT_MS = 30_000L
    const val WRITE_TIMEOUT_MS = 2_000L
}
