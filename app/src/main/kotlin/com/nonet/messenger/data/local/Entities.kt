package com.nonet.messenger.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val username: String,
    val publicKey: String,
    val avatar: String
)

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val lastSeen: Long,
    val connectionStatus: String
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId", "timestamp"]),
        Index(value = ["deliveryStatus"])
    ]
)
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderId: String,
    val receiverId: String,
    val encryptedPayload: String,
    val timestamp: Long,
    val deliveryStatus: String,
    val deliveryRoute: String,
    val ttl: Int,
    val hopCount: Int,
    val isOutgoing: Boolean,
    val expiresAt: Long
)

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val username: String,
    val publicKey: String,
    val bluetoothAddress: String?,
    val lastConnected: Long,
    val trustStatus: String
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    val participantId: String,
    val lastMessage: String,
    val updatedAt: Long,
    val lastDeliveryStatus: String?,
    val unreadCount: Int
)
