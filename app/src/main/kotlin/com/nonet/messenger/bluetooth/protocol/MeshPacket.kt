package com.nonet.messenger.bluetooth.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class PacketType {
    HELLO,
    HANDSHAKE_ACCEPT,
    HANDSHAKE_REJECT,
    DATA,
    ACK,
    PING
}

/**
 * Wire envelope exchanged over the BLE GATT channel.
 *
 * - For HELLO / HANDSHAKE_ACCEPT: senderId, senderName, senderPublicKey, timestamp, signature
 * - For DATA: messageId, senderId, receiverId, senderPublicKey, encryptedPayload, timestamp, expiresAt, ttl, hopCount, lastHopId
 * - For ACK: ackMessageId, senderId (original receiver), receiverId (original sender), hopCount, ttl, timestamp, expiresAt
 */
@Serializable
data class MeshPacket(
    val type: PacketType,
    val messageId: String,
    val senderId: String,
    val receiverId: String = "",
    val senderName: String = "",
    val senderPublicKey: String = "",
    val encryptedPayload: String = "",
    val signature: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + BleConstants.MESSAGE_EXPIRATION_MS,
    val ttl: Int = BleConstants.DEFAULT_TTL,
    val hopCount: Int = 0,
    val lastHopId: String = "",
    val ackMessageId: String = ""
) {
    fun toJsonBytes(): ByteArray = json.encodeToString(this).toByteArray(Charsets.UTF_8)

    fun handshakeSigningMaterial(): String = "$type|$senderId|$senderName|$senderPublicKey|$timestamp"

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        fun fromJsonBytes(bytes: ByteArray): MeshPacket? = runCatching {
            json.decodeFromString<MeshPacket>(String(bytes, Charsets.UTF_8))
        }.getOrNull()
    }
}
