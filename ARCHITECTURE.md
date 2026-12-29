# NoNet Architecture Documentation

NoNet follows **MVVM + Clean Architecture** with strict separation between UI, domain models, cryptographic primitives, Room persistence, and Android BLE hardware managers.

---

## 1. Layer Breakdown

```
com.nonet.messenger/
├── domain/
│   ├── model/         # Pure Kotlin domain models (UserProfile, Peer, DiscoveredDevice, ChatMessage, MeshNode, ...)
│   └── repository/    # Repository interfaces (MessagingRepository, PeerRepository)
├── security/
│   ├── CryptoEngine.kt     # Pure JVM/Android EC P-256, ECDH, HKDF-SHA256, ECDSA, AES-256-GCM
│   ├── KeystoreManager.kt  # AndroidKeyStore master AES-256-GCM key & encrypted identity key storage
│   └── ReplayGuard.kt      # Seen-message cache, duplicate/loop prevention, expiration checks
├── data/
│   ├── local/         # Room Entities (User, Device, Message, Peer, Conversation), DAOs, NoNetDatabase, SettingsStore
│   └── repository/    # Encrypted Room repository implementations
├── bluetooth/
│   ├── protocol/      # BleConstants, MeshPacket (JSON wire envelopes), PacketFramer (MTU chunking)
│   ├── ble/           # BlePermissionHelper, BleAdvertiserManager, BleScannerManager, GattServerManager, GattClientManager
│   ├── mesh/          # MeshRouter (store-carry-forward engine), NoNetBluetoothController
│   └── service/       # NoNetMeshService (connectedDevice foreground service)
├── di/
│   └── AppContainer.kt     # Application-scoped dependency graph
└── ui/
    ├── theme/         # NoNet color palette, typography, dark Material3 theme
    ├── components/    # NoNetLogoMark, AvatarBadge, StatusPill, QrCodeView, BottomNavBar, Dialogs
    ├── screens/       # 7 screens (Splash, Onboarding, Chats, Nearby, ChatDetail, Network, Profile)
    ├── navigation/    # NoNetApp navigation state machine & permission/BT launchers
    └── viewmodel/     # NoNetViewModel
```

---

## 2. BLE Discovery & GATT Transport Protocol

### Service & Characteristics
| Role | UUID | Properties |
|---|---|---|
| **NoNet Mesh Service** | `8b4f0001-3c9e-4d2b-a7e1-9c5f2b6a0001` | Primary Service (advertised in BLE packets) |
| **RX Characteristic** | `8b4f0002-3c9e-4d2b-a7e1-9c5f2b6a0001` | `WRITE`, `WRITE_NO_RESPONSE` (Client → Server) |
| **TX Characteristic** | `8b4f0003-3c9e-4d2b-a7e1-9c5f2b6a0001` | `NOTIFY`, `READ` + CCCD `0x2902` (Server → Client) |

### Packet Framing (`PacketFramer`)
BLE ATT payloads are bounded by `MTU - 3` bytes (20 bytes default, up to 514 bytes after `requestMtu(517)`). Every serialized `MeshPacket` is split into frames with a 7-byte header:
- Byte `0`: Magic `0x4E` (`'N'`)
- Bytes `1..2`: `packetId` (`uint16`)
- Bytes `3..4`: `chunkIndex` (`uint16`, 0-based)
- Bytes `5..6`: `totalChunks` (`uint16`, `>= 1`)
- Bytes `7..N`: Payload slice

Both `GattClientManager` and `GattServerManager` serialize writes/notifications with a `Mutex` + callback `CompletableDeferred` and 5-second timeout per frame.

### Authenticated Handshake
1. Client connects via `device.connectGatt(ctx, false, cb, TRANSPORT_LE)`, negotiates MTU, discovers `SERVICE_UUID`, and enables notifications on `TX_CHAR_UUID`.
2. Client sends a `HELLO` packet containing `senderId`, `senderName`, `senderPublicKey`, `timestamp`, and an `ECDSA-SHA256` signature over `type|senderId|senderName|senderPublicKey|timestamp`.
3. Server verifies `SHA-256(senderPublicKey)[0..7] == senderId` and verifies the ECDSA signature.
4. If the peer is already `TRUSTED` (or approval is disabled), the server replies with a signed `HANDSHAKE_ACCEPT`. Otherwise, the user receives an `IncomingConnectionDialog` to Trust & Connect or Decline.

---

## 3. Store-Carry-Forward Mesh Routing (`MeshRouter`)

When Device **A** sends a message to Device **C**:
1. **End-to-End Encryption**: **A** derives `ECDH(A_priv, C_pub) -> HKDF-SHA256 -> AES-256` and encrypts the message plaintext with `AES-256-GCM` (`AAD = messageId`). Any intermediate relay node **B** only sees opaque ciphertext.
2. **Direct Path**: If **C** is directly connected over GATT, **A** transmits directly (`SENDING -> SENT_TO_PEER`).
3. **Relay Path**: If **C** is not directly connected, **A** stores the packet in its carry buffer and forwards it (`ttl = 4`, `hopCount = 0`) to connected trusted peers (e.g., **B**).
4. **Intermediate Node B**:
   - Checks `ReplayGuard` (rejects duplicates/expired packets).
   - Decrements `ttl` (`ttl - 1`), increments `hopCount` (`hopCount + 1`), sets `lastHopId = B`.
   - If **C** is connected to **B**, forwards directly to **C**. Otherwise caches in **B**'s carry buffer and flushes to **C** when **C** connects later.
5. **Delivery Receipt (`ACK`)**: Upon decrypting and saving the message, **C** emits an `ACK` packet back to **A** (directly or via **B**). **A** transitions the message to `DELIVERED` **only** when this `ACK` arrives.

---

## 4. Room Database Schema

| Table | Primary Key | Fields |
|---|---|---|
| `users` | `id` | `username`, `publicKey`, `avatar` |
| `devices` | `deviceId` | `deviceName`, `lastSeen`, `connectionStatus` |
| `peers` | `peerId` | `username`, `publicKey`, `bluetoothAddress`, `lastConnected`, `trustStatus` |
| `messages` | `messageId` | `conversationId`, `senderId`, `receiverId`, `encryptedPayload`, `timestamp`, `deliveryStatus`, `deliveryRoute`, `ttl`, `hopCount`, `isOutgoing`, `expiresAt` |
| `conversations` | `conversationId` | `participantId`, `lastMessage`, `updatedAt`, `lastDeliveryStatus`, `unreadCount` |
