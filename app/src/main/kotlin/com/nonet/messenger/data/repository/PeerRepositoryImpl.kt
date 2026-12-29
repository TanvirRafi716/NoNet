package com.nonet.messenger.data.repository

import com.nonet.messenger.data.local.DeviceDao
import com.nonet.messenger.data.local.DeviceEntity
import com.nonet.messenger.data.local.PeerDao
import com.nonet.messenger.data.local.PeerEntity
import com.nonet.messenger.data.local.UserDao
import com.nonet.messenger.data.local.UserEntity
import com.nonet.messenger.domain.model.ConnectionStatus
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.model.UserProfile
import com.nonet.messenger.domain.repository.PeerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PeerRepositoryImpl(
    private val userDao: UserDao,
    private val peerDao: PeerDao,
    private val deviceDao: DeviceDao
) : PeerRepository {

    override fun observeLocalUser(): Flow<UserProfile?> =
        userDao.observeLocalUser().map { it?.toDomain() }

    override suspend fun getOrCreateLocalUser(
        defaultName: String,
        publicKey: String,
        deviceId: String
    ): UserProfile {
        val existing = userDao.getLocalUser()
        if (existing != null) return existing.toDomain()

        val initialAvatar = defaultName.take(2).uppercase()
        val created = UserEntity(
            id = deviceId,
            username = defaultName,
            publicKey = publicKey,
            avatar = initialAvatar
        )
        userDao.upsert(created)
        return created.toDomain()
    }

    override suspend fun updateLocalUsername(username: String) {
        val existing = userDao.getLocalUser() ?: return
        val sanitized = username.trim().take(24).ifBlank { existing.username }
        userDao.updateUsername(existing.id, sanitized)
    }

    override suspend fun updateLocalAvatar(avatar: String) {
        val existing = userDao.getLocalUser() ?: return
        userDao.updateAvatar(existing.id, avatar.trim().take(2).uppercase().ifBlank { existing.avatar })
    }

    override fun observePeers(): Flow<List<Peer>> =
        peerDao.observePeers().map { list -> list.map { it.toDomain() } }

    override suspend fun getPeer(peerId: String): Peer? =
        peerDao.getPeer(peerId)?.toDomain()

    override suspend fun upsertPeer(
        peerId: String,
        username: String,
        publicKey: String,
        bluetoothAddress: String?,
        trustStatus: TrustStatus
    ) {
        val existing = peerDao.getPeer(peerId)
        // Preserve BLOCKED status unless explicitly changed via updatePeerTrust
        val effectiveTrust = if (existing?.trustStatus == TrustStatus.BLOCKED.name) {
            TrustStatus.BLOCKED
        } else {
            trustStatus
        }
        peerDao.upsert(
            PeerEntity(
                peerId = peerId,
                username = username.ifBlank { existing?.username ?: "Node ${peerId.take(6).uppercase()}" },
                publicKey = publicKey.ifBlank { existing?.publicKey.orEmpty() },
                bluetoothAddress = bluetoothAddress ?: existing?.bluetoothAddress,
                lastConnected = System.currentTimeMillis(),
                trustStatus = effectiveTrust.name
            )
        )
    }

    override suspend fun updatePeerTrust(peerId: String, trustStatus: TrustStatus) {
        peerDao.updateTrustStatus(peerId, trustStatus.name)
    }

    override suspend fun upsertDiscoveredDevice(
        deviceId: String,
        deviceName: String,
        lastSeen: Long,
        status: ConnectionStatus
    ) {
        deviceDao.upsert(
            DeviceEntity(
                deviceId = deviceId,
                deviceName = deviceName,
                lastSeen = lastSeen,
                connectionStatus = status.name
            )
        )
    }

    private fun UserEntity.toDomain() = UserProfile(
        id = id,
        username = username,
        publicKey = publicKey,
        avatar = avatar
    )

    private fun PeerEntity.toDomain() = Peer(
        peerId = peerId,
        username = username,
        publicKey = publicKey,
        bluetoothAddress = bluetoothAddress,
        lastConnected = lastConnected,
        trustStatus = runCatching { TrustStatus.valueOf(trustStatus) }.getOrDefault(TrustStatus.UNKNOWN)
    )
}
