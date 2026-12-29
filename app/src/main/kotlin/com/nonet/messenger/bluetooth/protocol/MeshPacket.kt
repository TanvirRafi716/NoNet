package com.nonet.messenger.bluetooth.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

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
 * Uses a compact binary wire encoding (magic 0x02) inspired by bitchat-android
 * to cut BLE payload size by ~60% compared to JSON, while keeping JSON fallback
 * for backward compatibility.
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
    /**
     * Compact binary wire format:
     * [0]      : Magic byte 0x02
     * [1]      : PacketType ordinal (1B)
     * [2]      : ttl (1B)
     * [3]      : hopCount (1B)
     * [4..11]  : timestamp (8B)
     * [12..19] : expiresAt (8B)
     * [20..N]  : 9 length-prefixed UTF-8 strings (uint16 len + bytes)
     */
    fun toWireBytes(): ByteArray {
        val baos = ByteArrayOutputStream(160)
        val out = DataOutputStream(baos)
        out.writeByte(BINARY_MAGIC.toInt())
        out.writeByte(type.ordinal)
        out.writeByte(ttl.coerceIn(0, 255))
        out.writeByte(hopCount.coerceIn(0, 255))
        out.writeLong(timestamp)
        out.writeLong(expiresAt)
        out.writeShortString(messageId)
        out.writeShortString(senderId)
        out.writeShortString(receiverId)
        out.writeShortString(senderName)
        out.writeShortString(senderPublicKey)
        out.writeShortString(encryptedPayload)
        out.writeShortString(signature)
        out.writeShortString(lastHopId)
        out.writeShortString(ackMessageId)
        out.flush()
        return baos.toByteArray()
    }

    fun toJsonBytes(): ByteArray = json.encodeToString(this).toByteArray(Charsets.UTF_8)

    fun handshakeSigningMaterial(): String = "$type|$senderId|$senderName|$senderPublicKey|$timestamp"

    companion object {
        private const val BINARY_MAGIC: Byte = 0x02

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        fun fromWireBytes(bytes: ByteArray): MeshPacket? {
            if (bytes.isEmpty()) return null
            return if (bytes[0] == BINARY_MAGIC) {
                fromBinaryBytes(bytes)
            } else {
                fromJsonBytes(bytes)
            }
        }

        fun fromJsonBytes(bytes: ByteArray): MeshPacket? = runCatching {
            json.decodeFromString<MeshPacket>(String(bytes, Charsets.UTF_8))
        }.getOrNull()

        private fun fromBinaryBytes(bytes: ByteArray): MeshPacket? = runCatching {
            val input = DataInputStream(ByteArrayInputStream(bytes))
            val magic = input.readByte()
            if (magic != BINARY_MAGIC) return null
            val typeOrd = input.readUnsignedByte()
            val packetType = PacketType.entries.getOrNull(typeOrd) ?: return null
            val ttl = input.readUnsignedByte()
            val hopCount = input.readUnsignedByte()
            val timestamp = input.readLong()
            val expiresAt = input.readLong()
            MeshPacket(
                type = packetType,
                ttl = ttl,
                hopCount = hopCount,
                timestamp = timestamp,
                expiresAt = expiresAt,
                messageId = input.readShortString(),
                senderId = input.readShortString(),
                receiverId = input.readShortString(),
                senderName = input.readShortString(),
                senderPublicKey = input.readShortString(),
                encryptedPayload = input.readShortString(),
                signature = input.readShortString(),
                lastHopId = input.readShortString(),
                ackMessageId = input.readShortString()
            )
        }.getOrNull()

        private fun DataOutputStream.writeShortString(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            writeShort(bytes.size)
            if (bytes.isNotEmpty()) write(bytes)
        }

        private fun DataInputStream.readShortString(): String {
            val len = readUnsignedShort()
            if (len == 0) return ""
            val buf = ByteArray(len)
            readFully(buf)
            return String(buf, Charsets.UTF_8)
        }
    }
}
