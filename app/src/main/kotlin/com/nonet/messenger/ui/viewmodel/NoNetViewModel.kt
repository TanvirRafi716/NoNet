package com.nonet.messenger.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.nonet.messenger.bluetooth.service.NoNetMeshService
import com.nonet.messenger.di.AppContainer
import com.nonet.messenger.domain.model.AppSettings
import com.nonet.messenger.domain.model.BluetoothHardwareState
import com.nonet.messenger.domain.model.ChatMessage
import com.nonet.messenger.domain.model.ConversationSummary
import com.nonet.messenger.domain.model.DiscoveredDevice
import com.nonet.messenger.domain.model.MeshNode
import com.nonet.messenger.domain.model.NetworkStats
import com.nonet.messenger.domain.model.Peer
import com.nonet.messenger.domain.model.PendingConnectionRequest
import com.nonet.messenger.domain.model.TrustStatus
import com.nonet.messenger.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NoNetViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val bluetooth = container.bluetoothController
    private val messagingRepo = container.messagingRepository
    private val peerRepo = container.peerRepository
    private val settingsStore = container.settingsStore

    val localUser: StateFlow<UserProfile?> = peerRepo.observeLocalUser()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val hardwareState: StateFlow<BluetoothHardwareState> = bluetooth.hardwareState
    val isScanning: StateFlow<Boolean> = bluetooth.isScanning
    val isAdvertising: StateFlow<Boolean> = bluetooth.isAdvertising
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = bluetooth.discoveredDevices
    val connectedPeerIds: StateFlow<Set<String>> = bluetooth.connectedPeerIds
    val pendingRequests: StateFlow<List<PendingConnectionRequest>> = bluetooth.pendingRequests
    val statusBanner: StateFlow<String?> = bluetooth.statusBanner

    val peers: StateFlow<List<Peer>> = combine(
        peerRepo.observePeers(),
        bluetooth.connectedPeerIds,
        bluetooth.discoveredDevices
    ) { savedPeers, connectedIds, discovered ->
        val discById = discovered.associateBy { it.deviceId }
        savedPeers.map { peer ->
            val disc = discById[peer.peerId]
            peer.copy(
                connectionStatus = when {
                    connectedIds.contains(peer.peerId) -> com.nonet.messenger.domain.model.ConnectionStatus.CONNECTED
                    disc != null -> com.nonet.messenger.domain.model.ConnectionStatus.DISCOVERABLE
                    else -> com.nonet.messenger.domain.model.ConnectionStatus.DISCONNECTED
                },
                rssi = disc?.rssi
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val conversations: StateFlow<List<ConversationSummary>> = combine(
        messagingRepo.observeConversations(),
        bluetooth.connectedPeerIds,
        bluetooth.discoveredDevices
    ) { convs, connectedIds, discovered ->
        val nearbyIds = discovered.map { it.deviceId }.toSet()
        convs.map { conv ->
            conv.copy(
                isPeerConnected = connectedIds.contains(conv.participantId),
                isPeerNearby = nearbyIds.contains(conv.participantId)
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val networkStats: StateFlow<NetworkStats> = combine(
        bluetooth.connectedPeerIds,
        bluetooth.discoveredDevices,
        bluetooth.messagesForwardedCount,
        messagingRepo.observeDeliveredMessageCount(),
        messagingRepo.observePendingMessageCount()
    ) { connected, discovered, forwarded, delivered, pending ->
        NetworkStats(
            activeConnections = connected.size,
            discoveredDevices = discovered.size,
            messagesForwarded = forwarded,
            messagesDelivered = delivered,
            pendingMessages = pending
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NetworkStats())

    val meshNodes: StateFlow<List<MeshNode>> = combine(
        localUser,
        bluetooth.connectedPeerIds,
        bluetooth.discoveredDevices,
        bluetooth.relayingPeerIds
    ) { user, _, _, _ ->
        bluetooth.buildMeshNodes(user?.username ?: "This Device")
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        messagingRepo.observeMessages(conversationId)

    fun requiredBluetoothPermissions(): Array<String> =
        bluetooth.permissionHelper.requiredPermissions()

    fun onPermissionsResult() {
        bluetooth.refreshBluetoothState()
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsStore.setOnboardingCompleted(true) }
    }

    fun startScanning() {
        bluetooth.startScanning()
    }

    fun stopScanning() {
        bluetooth.stopScanning()
    }

    fun refreshDiscovery() {
        bluetooth.refreshDiscovery()
    }

    fun connectToDevice(bluetoothAddress: String) {
        bluetooth.connectToDiscoveredDevice(bluetoothAddress)
    }

    fun acceptRequest(request: PendingConnectionRequest) {
        bluetooth.acceptConnectionRequest(request)
    }

    fun rejectRequest(request: PendingConnectionRequest) {
        bluetooth.rejectConnectionRequest(request)
    }

    fun sendMessage(peerId: String, text: String) {
        bluetooth.sendTextMessage(peerId, text)
    }

    fun retryMessage(messageId: String) {
        bluetooth.retryMessage(messageId)
    }

    fun markConversationRead(conversationId: String) {
        viewModelScope.launch { messagingRepo.markConversationRead(conversationId) }
    }

    fun updateUsername(newName: String) {
        viewModelScope.launch { peerRepo.updateLocalUsername(newName) }
    }

    fun setDeviceVisible(visible: Boolean) {
        viewModelScope.launch { settingsStore.setDeviceVisible(visible) }
    }

    fun setBackgroundDiscovery(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setBackgroundDiscoveryEnabled(enabled)
            if (enabled && bluetooth.permissionHelper.hasBlePermissions()) {
                NoNetMeshService.start(context)
            } else {
                NoNetMeshService.stop(context)
            }
        }
    }

    fun setRequireConnectionApproval(required: Boolean) {
        viewModelScope.launch { settingsStore.setRequireConnectionApproval(required) }
    }

    fun setRelayEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setRelayEnabled(enabled) }
    }

    fun blockPeer(peerId: String) {
        bluetooth.blockPeer(peerId)
    }

    fun unblockPeer(peerId: String) {
        bluetooth.unblockPeer(peerId)
    }

    fun clearChatHistory() {
        viewModelScope.launch { messagingRepo.clearAllHistory() }
    }

    fun dismissBanner() {
        bluetooth.clearBanner()
    }

    fun blockedPeers(): List<Peer> = peers.value.filter { it.trustStatus == TrustStatus.BLOCKED }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NoNetViewModel(container) as T
        }
    }
}
