package com.nonet.messenger.ui.navigation

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nonet.messenger.ui.components.IncomingConnectionDialog
import com.nonet.messenger.ui.components.NoNetBottomNavBar
import com.nonet.messenger.ui.components.NoNetTab
import com.nonet.messenger.ui.screens.chat.ChatDetailScreen
import com.nonet.messenger.ui.screens.chats.ChatsScreen
import com.nonet.messenger.ui.screens.nearby.NearbyScreen
import com.nonet.messenger.ui.screens.network.NetworkScreen
import com.nonet.messenger.ui.screens.onboarding.OnboardingScreen
import com.nonet.messenger.ui.screens.profile.ProfileScreen
import com.nonet.messenger.ui.screens.splash.SplashScreen
import com.nonet.messenger.ui.theme.NoNetColors
import com.nonet.messenger.ui.viewmodel.NoNetViewModel

private enum class RootStage {
    SPLASH,
    ONBOARDING,
    MAIN
}

@Composable
fun NoNetApp(viewModel: NoNetViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val localUser by viewModel.localUser.collectAsStateWithLifecycle()
    val hardwareState by viewModel.hardwareState.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isAdvertising by viewModel.isAdvertising.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val networkStats by viewModel.networkStats.collectAsStateWithLifecycle()
    val meshNodes by viewModel.meshNodes.collectAsStateWithLifecycle()
    val pendingRequests by viewModel.pendingRequests.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var stage by rememberSaveable { mutableStateOf(RootStage.SPLASH) }
    var selectedTab by rememberSaveable { mutableStateOf(NoNetTab.CHATS) }
    var activeChatPeerId by rememberSaveable { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsResult()
    }

    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.onPermissionsResult()
    }

    val requestPermissions = {
        permissionLauncher.launch(viewModel.requiredBluetoothPermissions())
    }

    val requestEnableBluetooth = {
        runCatching {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        }
        Unit
    }

    // Incoming authenticated handshake approval prompt
    pendingRequests.firstOrNull()?.let { request ->
        IncomingConnectionDialog(
            request = request,
            onAccept = { viewModel.acceptRequest(request) },
            onReject = { viewModel.rejectRequest(request) }
        )
    }

    Scaffold(
        containerColor = NoNetColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = NoNetColors.CardElevated,
                    contentColor = NoNetColors.PrimaryText,
                    actionColor = NoNetColors.PrimaryAccent
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding().coerceAtMost(0.dp))
        ) {
            when (stage) {
                RootStage.SPLASH -> {
                    SplashScreen(
                        onFinished = {
                            stage = if (settings.onboardingCompleted) RootStage.MAIN else RootStage.ONBOARDING
                        }
                    )
                }

                RootStage.ONBOARDING -> {
                    OnboardingScreen(
                        onComplete = {
                            viewModel.completeOnboarding()
                            stage = RootStage.MAIN
                            requestPermissions()
                        }
                    )
                }

                RootStage.MAIN -> {
                    val chatPeerId = activeChatPeerId
                    if (chatPeerId != null) {
                        val messages by viewModel.observeMessages(chatPeerId)
                            .collectAsStateWithLifecycle(initialValue = emptyList())
                        val peer = peers.firstOrNull { it.peerId == chatPeerId }

                        LaunchedEffect(chatPeerId, messages.size) {
                            viewModel.markConversationRead(chatPeerId)
                        }

                        ChatDetailScreen(
                            peer = peer,
                            peerId = chatPeerId,
                            messages = messages,
                            activeConnectionsCount = networkStats.activeConnections,
                            onBack = { activeChatPeerId = null },
                            onSendMessage = { text -> viewModel.sendMessage(chatPeerId, text) },
                            onRetryMessage = { msgId -> viewModel.retryMessage(msgId) },
                            onBlockPeer = {
                                viewModel.blockPeer(chatPeerId)
                                activeChatPeerId = null
                            }
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AnimatedContent(
                                targetState = selectedTab,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "main_tab_transition"
                            ) { tab ->
                                when (tab) {
                                    NoNetTab.CHATS -> ChatsScreen(
                                        localUser = localUser,
                                        hardwareState = hardwareState,
                                        conversations = conversations,
                                        peers = peers,
                                        networkStats = networkStats,
                                        onOpenChat = { peerId -> activeChatPeerId = peerId },
                                        onOpenNearby = { selectedTab = NoNetTab.NEARBY },
                                        onOpenProfile = { selectedTab = NoNetTab.PROFILE }
                                    )

                                    NoNetTab.NEARBY -> NearbyScreen(
                                        hardwareState = hardwareState,
                                        isScanning = isScanning,
                                        isAdvertising = isAdvertising,
                                        discoveredDevices = discoveredDevices,
                                        onStartScan = { viewModel.startScanning() },
                                        onStopScan = { viewModel.stopScanning() },
                                        onRefresh = { viewModel.refreshDiscovery() },
                                        onRequestPermissions = requestPermissions,
                                        onEnableBluetooth = requestEnableBluetooth,
                                        onConnect = { addr -> viewModel.connectToDevice(addr) },
                                        onOpenChat = { peerId -> activeChatPeerId = peerId }
                                    )

                                    NoNetTab.NETWORK -> NetworkScreen(
                                        meshNodes = meshNodes,
                                        networkStats = networkStats
                                    )

                                    NoNetTab.PROFILE -> ProfileScreen(
                                        localUser = localUser,
                                        settings = settings,
                                        peers = peers,
                                        onUpdateUsername = { viewModel.updateUsername(it) },
                                        onToggleVisibility = { viewModel.setDeviceVisible(it) },
                                        onToggleBackgroundDiscovery = { enabled ->
                                            viewModel.setBackgroundDiscovery(context, enabled)
                                        },
                                        onToggleRequireApproval = { viewModel.setRequireConnectionApproval(it) },
                                        onToggleRelay = { viewModel.setRelayEnabled(it) },
                                        onUnblockPeer = { viewModel.unblockPeer(it) },
                                        onClearHistory = { viewModel.clearChatHistory() }
                                    )
                                }
                            }

                            NoNetBottomNavBar(
                                selectedTab = selectedTab,
                                nearbyCount = discoveredDevices.size,
                                unreadChatsCount = conversations.sumOf { it.unreadCount },
                                onSelectTab = { selectedTab = it },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }
                }
            }
        }
    }
}
