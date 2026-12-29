package com.nonet.messenger.di

import android.content.Context
import android.os.Build
import com.nonet.messenger.bluetooth.ble.BlePermissionHelper
import com.nonet.messenger.bluetooth.mesh.NoNetBluetoothController
import com.nonet.messenger.data.local.NoNetDatabase
import com.nonet.messenger.data.local.SettingsStore
import com.nonet.messenger.data.repository.MessagingRepositoryImpl
import com.nonet.messenger.data.repository.PeerRepositoryImpl
import com.nonet.messenger.domain.repository.MessagingRepository
import com.nonet.messenger.domain.repository.PeerRepository
import com.nonet.messenger.security.KeystoreManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Application-scoped dependency container following Clean Architecture.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val keystoreManager: KeystoreManager = KeystoreManager(appContext)
    val database: NoNetDatabase = NoNetDatabase.build(appContext)
    val settingsStore: SettingsStore = SettingsStore(appContext)
    val permissionHelper: BlePermissionHelper = BlePermissionHelper(appContext)

    val peerRepository: PeerRepository = PeerRepositoryImpl(
        userDao = database.userDao(),
        peerDao = database.peerDao(),
        deviceDao = database.deviceDao()
    )

    val messagingRepository: MessagingRepository = MessagingRepositoryImpl(
        messageDao = database.messageDao(),
        conversationDao = database.conversationDao(),
        peerDao = database.peerDao(),
        keystoreManager = keystoreManager
    )

    val bluetoothController: NoNetBluetoothController = NoNetBluetoothController(
        context = appContext,
        permissionHelper = permissionHelper,
        keystoreManager = keystoreManager,
        messagingRepository = messagingRepository,
        peerRepository = peerRepository,
        settingsStore = settingsStore
    )

    init {
        initScope.launch {
            val defaultName = Build.MODEL
                ?.takeIf { it.isNotBlank() }
                ?.take(18)
                ?: "NoNet Node"
            peerRepository.getOrCreateLocalUser(
                defaultName = defaultName,
                publicKey = keystoreManager.localPublicKeyEncoded,
                deviceId = keystoreManager.localDeviceId
            )
        }
    }
}
