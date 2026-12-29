package com.nonet.messenger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users LIMIT 1")
    fun observeLocalUser(): Flow<UserEntity?>

    @Query("SELECT * FROM users LIMIT 1")
    suspend fun getLocalUser(): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(user: UserEntity)

    @Query("UPDATE users SET username = :username WHERE id = :id")
    suspend fun updateUsername(id: String, username: String)

    @Query("UPDATE users SET avatar = :avatar WHERE id = :id")
    suspend fun updateAvatar(id: String, avatar: String)
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY lastSeen DESC")
    fun observeDevices(): Flow<List<DeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: DeviceEntity)

    @Query("DELETE FROM devices WHERE lastSeen < :cutoffMs")
    suspend fun deleteStale(cutoffMs: Long)
}

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastConnected DESC")
    fun observePeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getPeer(peerId: String): PeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(peer: PeerEntity)

    @Query("UPDATE peers SET trustStatus = :trustStatus WHERE peerId = :peerId")
    suspend fun updateTrustStatus(peerId: String, trustStatus: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeMessagesForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getById(messageId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE deliveryStatus IN ('QUEUED', 'FAILED') AND expiresAt > :nowMs ORDER BY timestamp ASC")
    suspend fun getPendingMessages(nowMs: Long): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE deliveryStatus IN ('QUEUED', 'SENDING')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE deliveryStatus = 'DELIVERED'")
    fun observeDeliveredCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(message: MessageEntity): Long

    @Query("UPDATE messages SET deliveryStatus = :status WHERE messageId = :messageId")
    suspend fun updateStatus(messageId: String, status: String)

    @Query("UPDATE messages SET deliveryStatus = :status, deliveryRoute = :route WHERE messageId = :messageId")
    suspend fun updateStatusAndRoute(messageId: String, status: String, route: String)

    @Query("UPDATE messages SET deliveryStatus = :status, deliveryRoute = :route, hopCount = :hopCount WHERE messageId = :messageId")
    suspend fun updateStatusRouteAndHops(messageId: String, status: String, route: String, hopCount: Int)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE conversationId = :conversationId LIMIT 1")
    suspend fun getById(conversationId: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE conversationId = :conversationId")
    suspend fun clearUnread(conversationId: String)

    @Query("UPDATE conversations SET lastDeliveryStatus = :status WHERE conversationId = :conversationId")
    suspend fun updateLastDeliveryStatus(conversationId: String, status: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}
