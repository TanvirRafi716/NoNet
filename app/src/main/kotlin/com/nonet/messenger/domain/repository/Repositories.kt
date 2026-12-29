package com.nonet.messenger.domain.repository

import com.nonet.messenger.domain.model.ChatMessage
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.ConversationSummary
import com.nonet.messenger.domain.model.DeliveryRoute
import com.nonet.messenger.domain.model.DeliveryStatus
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow

interface MessagingRepository {
    fun observeConversations(): Flow<List<ConversationSummary>>
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    fun observePendingMessageCount(): Flow<Int>
    fun observeDeliveredMessageCount(): Flow<Int>
    suspend fun getMessageById(messageId: String): ChatMessage?
    suspend fun getQueuedMessagesForRelay(): List<ChatMessage>
    suspend fun saveOutgoingMessage(
        messageId: String,
        senderId: String,
        receiverId: String,
        plaintext: String,
        ttl: Int,
        expiresAt: Long
    ): ChatMessage

    suspend fun saveIncomingMessage(
        messageId: String,
        senderId: String,
        receiverId: String,
        plaintext: String,
        timestamp: Long,
        hopCount: Int,
        ttl: Int,
        expiresAt: Long
    ): Boolean

    suspend fun updateMessageStatus(
        messageId: String,
        status: DeliveryStatus,
        route: DeliveryRoute? = null,
        hopCount: Int? = null
    )

    suspend fun markConversationRead(conversationId: String)
    suspend fun clearAllHistory()
}

interface PeerRepository {
    fun observeLocalUser(): Flow<UserProfile?>
    suspend fun getOrCreateLocalUser(defaultName: String, publicKey: String, deviceId: String): UserProfile
    suspend fun updateLocalUsername(username: String)
    suspend fun updateLocalAvatar(avatar: String)

    fun observePeers(): Flow<List<Peer>>
    suspend fun getPeer(peerId: String): Peer?
    suspend fun upsertPeer(
        peerId: String,
        username: String,
        publicKey: String,
        bluetoothAddress: String?,
        trustStatus: TrustStatus
    )

    suspend fun updatePeerTrust(peerId: String, trustStatus: TrustStatus)
    suspend fun upsertDiscoveredDevice(
        deviceId: String,
        deviceName: String,
        lastSeen: Long,
        status: ConnectionStatus
    )
}
