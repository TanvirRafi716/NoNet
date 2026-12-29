package com.nonet.messenger.domain.model

enum class ConnectionStatus {
    DISCONNECTED,
    DISCOVERABLE,
    CONNECTING,
    CONNECTED,
    RELAYING
}

enum class TrustStatus {
    UNKNOWN,
    PENDING_OUTGOING,
    PENDING_INCOMING,
    TRUSTED,
    BLOCKED
}

enum class DeliveryStatus {
    QUEUED,
    SENDING,
    SENT_TO_PEER,
    RELAYED,
    DELIVERED,
    FAILED
}

enum class DeliveryRoute {
    DIRECT,
    RELAYED,
    PENDING
}

data class UserProfile(
    val id: String,
    val username: String,
    val publicKey: String,
    val avatar: String
) {
    val shortFingerprint: String
        get() = if (id.length >= 12) {
            "${id.take(4)}-${id.substring(4, 8)}-${id.substring(8, 12)}".uppercase()
        } else {
            id.uppercase()
        }
}

data class DiscoveredDevice(
    val deviceId: String,
    val deviceName: String,
    val bluetoothAddress: String,
    val rssi: Int,
    val lastSeen: Long,
    val connectionStatus: ConnectionStatus,
    val trustStatus: TrustStatus = TrustStatus.UNKNOWN,
    val publicKey: String? = null
) {
    val signalQualityPercent: Int
        get() = ((rssi + 100).coerceIn(0, 60) * 100) / 60

    val signalLabel: String
        get() = when {
            rssi >= -60 -> "Excellent"
            rssi >= -75 -> "Good"
            rssi >= -88 -> "Fair"
            else -> "Weak"
        }
}

data class Peer(
    val peerId: String,
    val username: String,
    val publicKey: String,
    val bluetoothAddress: String?,
    val lastConnected: Long,
    val trustStatus: TrustStatus,
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val rssi: Int? = null
)

data class ChatMessage(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val receiverId: String,
    val text: String,
    val timestamp: Long,
    val deliveryStatus: DeliveryStatus,
    val deliveryRoute: DeliveryRoute,
    val ttl: Int,
    val hopCount: Int,
    val isOutgoing: Boolean,
    val expiresAt: Long
)

data class ConversationSummary(
    val conversationId: String,
    val participantId: String,
    val participantName: String,
    val participantAvatar: String,
    val lastMessage: String,
    val updatedAt: Long,
    val lastDeliveryStatus: DeliveryStatus?,
    val unreadCount: Int,
    val isPeerConnected: Boolean,
    val isPeerNearby: Boolean
)

data class PendingConnectionRequest(
    val peerId: String,
    val username: String,
    val publicKey: String,
    val bluetoothAddress: String,
    val receivedAt: Long = System.currentTimeMillis()
)

data class MeshNode(
    val nodeId: String,
    val label: String,
    val isSelf: Boolean,
    val status: ConnectionStatus,
    val rssi: Int?,
    val hopDistance: Int,
    val connectedToIds: List<String>
)

data class NetworkStats(
    val activeConnections: Int = 0,
    val discoveredDevices: Int = 0,
    val messagesForwarded: Int = 0,
    val messagesDelivered: Int = 0,
    val pendingMessages: Int = 0
)

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val deviceVisible: Boolean = true,
    val backgroundDiscoveryEnabled: Boolean = false,
    val requireConnectionApproval: Boolean = true,
    val relayEnabled: Boolean = true
)

enum class BluetoothHardwareState {
    UNSUPPORTED,
    DISABLED,
    MISSING_PERMISSIONS,
    READY
}
