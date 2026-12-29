package com.nonet.messenger.data.repository

import com.nonet.messenger.data.local.ConversationDao
import com.nonet.messenger.data.local.ConversationEntity
import com.nonet.messenger.data.local.MessageDao
import com.nonet.messenger.data.local.MessageEntity
import com.nonet.messenger.data.local.PeerDao
import com.nonet.messenger.domain.model.ChatMessage
import com.nonet.messenger.domain.model.ConversationSummary
import com.nonet.messenger.domain.model.DeliveryRoute
import com.nonet.messenger.domain.model.DeliveryStatus
import com.nonet.messenger.domain.repository.MessagingRepository
import com.nonet.messenger.security.KeystoreManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class MessagingRepositoryImpl(
    private val messageDao: MessageDao,
    private val conversationDao: ConversationDao,
    private val peerDao: PeerDao,
    private val keystoreManager: KeystoreManager
) : MessagingRepository {

    override fun observeConversations(): Flow<List<ConversationSummary>> {
        return combine(
            conversationDao.observeConversations(),
            peerDao.observePeers()
        ) { conversations, peers ->
            val peerMap = peers.associateBy { it.peerId }
            conversations.map { conv ->
                val peer = peerMap[conv.participantId]
                val decryptedPreview = keystoreManager.decryptFromStorage(
                    encryptedPayload = conv.lastMessage,
                    associatedData = conv.conversationId
                )
                ConversationSummary(
                    conversationId = conv.conversationId,
                    participantId = conv.participantId,
                    participantName = peer?.username ?: "Node ${conv.participantId.take(6).uppercase()}",
                    participantAvatar = (peer?.username?.take(2) ?: conv.participantId.take(2)).uppercase(),
                    lastMessage = decryptedPreview,
                    updatedAt = conv.updatedAt,
                    lastDeliveryStatus = conv.lastDeliveryStatus?.let { parseDeliveryStatus(it) },
                    unreadCount = conv.unreadCount,
                    isPeerConnected = false,
                    isPeerNearby = false
                )
            }
        }
    }

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> {
        return messageDao.observeMessagesForConversation(conversationId).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observePendingMessageCount(): Flow<Int> = messageDao.observePendingCount()

    override fun observeDeliveredMessageCount(): Flow<Int> = messageDao.observeDeliveredCount()

    override suspend fun getMessageById(messageId: String): ChatMessage? =
        messageDao.getById(messageId)?.toDomain()

    override suspend fun getQueuedMessagesForRelay(): List<ChatMessage> =
        messageDao.getPendingMessages(System.currentTimeMillis()).map { it.toDomain() }

    override suspend fun saveOutgoingMessage(
        messageId: String,
        senderId: String,
        receiverId: String,
        plaintext: String,
        ttl: Int,
        expiresAt: Long
    ): ChatMessage {
        val now = System.currentTimeMillis()
        val conversationId = receiverId
        val encrypted = keystoreManager.encryptForStorage(plaintext, messageId)
        val entity = MessageEntity(
            messageId = messageId,
            conversationId = conversationId,
            senderId = senderId,
            receiverId = receiverId,
            encryptedPayload = encrypted,
            timestamp = now,
            deliveryStatus = DeliveryStatus.QUEUED.name,
            deliveryRoute = DeliveryRoute.PENDING.name,
            ttl = ttl,
            hopCount = 0,
            isOutgoing = true,
            expiresAt = expiresAt
        )
        messageDao.insertIfAbsent(entity)

        val existingConv = conversationDao.getById(conversationId)
        conversationDao.upsert(
            ConversationEntity(
                conversationId = conversationId,
                participantId = receiverId,
                lastMessage = keystoreManager.encryptForStorage(plaintext, conversationId),
                updatedAt = now,
                lastDeliveryStatus = DeliveryStatus.QUEUED.name,
                unreadCount = existingConv?.unreadCount ?: 0
            )
        )
        return entity.toDomain(decryptedOverride = plaintext)
    }

    override suspend fun saveIncomingMessage(
        messageId: String,
        senderId: String,
        receiverId: String,
        plaintext: String,
        timestamp: Long,
        hopCount: Int,
        ttl: Int,
        expiresAt: Long
    ): Boolean {
        val conversationId = senderId
        val encrypted = keystoreManager.encryptForStorage(plaintext, messageId)
        val route = if (hopCount > 0) DeliveryRoute.RELAYED else DeliveryRoute.DIRECT
        val entity = MessageEntity(
            messageId = messageId,
            conversationId = conversationId,
            senderId = senderId,
            receiverId = receiverId,
            encryptedPayload = encrypted,
            timestamp = timestamp,
            deliveryStatus = DeliveryStatus.DELIVERED.name,
            deliveryRoute = route.name,
            ttl = ttl,
            hopCount = hopCount,
            isOutgoing = false,
            expiresAt = expiresAt
        )
        val insertedId = messageDao.insertIfAbsent(entity)
        if (insertedId == -1L) return false // Duplicate prevented

        val existingConv = conversationDao.getById(conversationId)
        conversationDao.upsert(
            ConversationEntity(
                conversationId = conversationId,
                participantId = senderId,
                lastMessage = keystoreManager.encryptForStorage(plaintext, conversationId),
                updatedAt = maxOf(timestamp, existingConv?.updatedAt ?: 0L),
                lastDeliveryStatus = DeliveryStatus.DELIVERED.name,
                unreadCount = (existingConv?.unreadCount ?: 0) + 1
            )
        )
        return true
    }

    override suspend fun updateMessageStatus(
        messageId: String,
        status: DeliveryStatus,
        route: DeliveryRoute?,
        hopCount: Int?
    ) {
        val existing = messageDao.getById(messageId) ?: return
        // Never downgrade a DELIVERED message
        if (existing.deliveryStatus == DeliveryStatus.DELIVERED.name) return

        when {
            route != null && hopCount != null -> {
                messageDao.updateStatusRouteAndHops(messageId, status.name, route.name, hopCount)
            }
            route != null -> {
                messageDao.updateStatusAndRoute(messageId, status.name, route.name)
            }
            else -> {
                messageDao.updateStatus(messageId, status.name)
            }
        }
        conversationDao.updateLastDeliveryStatus(existing.conversationId, status.name)
    }

    override suspend fun markConversationRead(conversationId: String) {
        conversationDao.clearUnread(conversationId)
    }

    override suspend fun clearAllHistory() {
        messageDao.deleteAll()
        conversationDao.deleteAll()
    }

    private fun MessageEntity.toDomain(decryptedOverride: String? = null): ChatMessage = ChatMessage(
        messageId = messageId,
        conversationId = conversationId,
        senderId = senderId,
        receiverId = receiverId,
        text = decryptedOverride ?: keystoreManager.decryptFromStorage(encryptedPayload, messageId),
        timestamp = timestamp,
        deliveryStatus = parseDeliveryStatus(deliveryStatus),
        deliveryRoute = parseDeliveryRoute(deliveryRoute),
        ttl = ttl,
        hopCount = hopCount,
        isOutgoing = isOutgoing,
        expiresAt = expiresAt
    )

    private fun parseDeliveryStatus(raw: String): DeliveryStatus =
        runCatching { DeliveryStatus.valueOf(raw) }.getOrDefault(DeliveryStatus.QUEUED)

    private fun parseDeliveryRoute(raw: String): DeliveryRoute =
        runCatching { DeliveryRoute.valueOf(raw) }.getOrDefault(DeliveryRoute.PENDING)
}
