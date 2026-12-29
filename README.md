<div align="center">

# NoNet

**Stay Connected. Stay Offline.**

An Android-first, offline-only peer-to-peer Bluetooth messenger with end-to-end encryption and store-carry-forward mesh relaying — requiring **no internet, no Wi-Fi, no SIM card, and no central server**.

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%E2%80%9335)-B6F36A?style=flat-square&labelColor=111512)
![Language](https://img.shields.io/badge/Language-Kotlin-75D6A0?style=flat-square&labelColor=111512)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-F4F7F2?style=flat-square&labelColor=111512)
![Transport](https://img.shields.io/badge/Transport-BLE%20%2B%20GATT-B6F36A?style=flat-square&labelColor=111512)
![Version](https://img.shields.io/badge/Version-1.3.1-75D6A0?style=flat-square&labelColor=111512)
[![Download APK](https://img.shields.io/badge/Download-NoNet%20v1.3.1%20APK-B6F36A?style=flat-square&labelColor=111512)](https://github.com/TanvirRafi716/NoNet/releases/latest)

</div>

---

## Overview

**NoNet** turns nearby Android smartphones into an encrypted, serverless local communication network using **Bluetooth Low Energy (BLE)** discovery and a **Symmetric Dual-GATT** transport layer. Messages are encrypted end-to-end before leaving the device, persisted locally in encrypted SQLite via Room, and can be relayed across intermediate trusted devices using store-carry-forward routing when peers are out of direct Bluetooth range.

---

## Features

### Real Offline Bluetooth Layer
- **BLE Discovery (`BleAdvertiserManager` & `BleScannerManager`)**: Custom 128-bit Service UUID (`8b4f0001-3c9e-4d2b-a7e1-9c5f2b6a0001`), compact 28-byte scan-response metadata, RSSI smoothing, duplicate deduplication, and automatic stale-node pruning. Only real nearby NoNet devices are shown.
- **Symmetric Dual-GATT Transport (`GattServerManager` & `GattClientManager`)**: Both peers exchange framed packets over ATT-confirmed `writeCharacteristic` (`RX_CHAR_UUID`) with an Outbox Read-Pull fallback on `TX_CHAR_UUID` and atomic 20-byte BLE frames (`PacketFramer`) for broad compatibility across Android OEMs (Samsung, Xiaomi, Pixel, etc.).
- **Store-Carry-Forward Mesh Relay (`MeshRouter`)**: Routes directly when a peer is connected, or forwards opaque end-to-end encrypted packets through connected trusted peers with `TTL`, `hopCount`, replay/loop protection, and automatic carry-buffer flushing when new peers enter range.
- **Honest Delivery Receipts**: Clearly distinguishes `Queued`, `Sending`, `Sent`, `Relayed`, `Delivered` (marked only after the recipient returns an explicit `ACK`), and `Failed` (with manual retry).
- **Optional Background Service (`NoNetMeshService`)**: User-controlled `connectedDevice` foreground service for background discovery and relay.

### Security & Privacy
- **Cryptographic Identity**: Local EC P-256 (`secp256r1`) keypair; deterministic 16-hex-char device ID derived from `SHA-256(publicKey)`.
- **Authenticated Handshakes**: Signed `HELLO` / `HANDSHAKE_ACCEPT` packets verified via `SHA256withECDSA` with optional user approval prompts and peer blocking.
- **End-to-End Encryption**: Per-peer `ECDH` + `HKDF-SHA256` session keys with `AES-256-GCM` authenticated encryption (`AAD = messageId`). Relay nodes cannot read forwarded messages.
- **Encrypted Local Storage**: Room SQLite message payloads encrypted at rest using an `AndroidKeyStore` AES-256-GCM master key (`android:allowBackup="false"`).
- **Replay & Loop Protection**: `ReplayGuard` prevents duplicate delivery, routing loops, and expired packets.

### Interface & Screens
Dark-first visual system (`#090B0A` background, `#171C19` cards, `#B6F36A` primary accent, `#75D6A0` secondary accent):
1. **Splash** — Animated geometric NoNet emblem and tagline.
2. **Onboarding** — 3-slide introduction with Skip, Next, and Get Started.
3. **Chats** — Search, online nearby peers strip, queued message banner, delivery status icons, unread counts, and quick compose.
4. **Nearby** — Live circular BLE radar, RSSI distance plotting, Start/Stop/Refresh controls, Bluetooth/permission prompts, and connection cards.
5. **Chat** — Real-time encrypted messaging, direct vs. relay route indicator, emoji bar, delivery status badges, and local message notifications.
6. **Network** — Interactive mesh topology canvas with live node states (`Connected`, `Discoverable`, `Relaying`) and telemetry counters (`Links`, `Forwarded`, `Delivered`, `Pending`).
7. **Profile** — Editable display name, device fingerprint, offline scannable QR code, visibility/background/relay toggles, blocked devices, battery settings shortcut, and history wipe.

---

## Architecture

```text
app/src/main/kotlin/com/nonet/messenger/
├── domain/          # Models & Repository interfaces
├── security/        # CryptoEngine (ECDH/ECDSA/AES-GCM), KeystoreManager, ReplayGuard
├── data/
│   ├── local/       # Room Entities (User, Device, Message, Peer, Conversation), DAOs, SettingsStore
│   └── repository/  # Encrypted Room repository implementations
├── bluetooth/
│   ├── protocol/    # BleConstants, MeshPacket, PacketFramer
│   ├── ble/         # BlePermissionHelper, Advertiser, Scanner, GattServer, GattClient
│   ├── mesh/        # MeshRouter (store-carry-forward), NoNetBluetoothController
│   └── service/     # NoNetMeshService (Foreground Service), MessageNotificationHelper
├── di/              # AppContainer
└── ui/              # Theme, Components, Navigation, ViewModel, 7 Compose Screens
```

For full protocol details, see [ARCHITECTURE.md](ARCHITECTURE.md).

---

## Getting Started

### Requirements
- **Android Studio** (JDK 17+, Android SDK 35)
- **2+ physical Android devices** running **Android 8.0 (API 26) or higher** with BLE support *(Android emulators do not emulate physical BLE radios)*

### Build & Test
```bash
# Run JVM unit tests (Crypto, PacketFramer, MeshRouter)
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug
```

The APK is output to:
```text
app/build/outputs/apk/debug/app-debug.apk
```

### Install on Physical Devices
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

See [TESTING.md](TESTING.md) for step-by-step 2-device direct and 3-device multi-hop relay testing guides.

---

## Hardware Limitations

- **Android Only**: Built natively for Android (API 26–35). iOS is not implemented.
- **Bluetooth LE Range**: Real indoor range is typically **10–30 meters** depending on walls and device radios (longer outdoors with line of sight).
- **No Cloud Fallback**: If no direct peer or intermediate relay node is in Bluetooth range, messages remain `Queued` locally until a physical Bluetooth path becomes available.

---

## License

Built as an open offline-first Android BLE mesh messaging project.
