# NoNet Testing Guide

## 1. Automated JVM Unit Tests

Run the unit test suite (covers ECDH/ECDSA/AES-256-GCM cryptography, ReplayGuard, BLE MTU PacketFramer chunking/reassembly, and MeshRouter store-carry-forward/TTL/loop prevention):

```bash
./gradlew testDebugUnitTest
```

Test files:
- `app/src/test/kotlin/com/nonet/messenger/security/CryptoEngineTest.kt`
- `app/src/test/kotlin/com/nonet/messenger/bluetooth/protocol/PacketFramerTest.kt`
- `app/src/test/kotlin/com/nonet/messenger/bluetooth/mesh/MeshRouterTest.kt`

---

## 2. Physical 2-Device Direct BLE Messaging Test

> **Note**: Android Emulators do not emulate physical BLE advertising/GATT connections. Use two physical Android devices (Android 8.0+ / API 26+).

1. **Enable Airplane Mode** on both Phone A and Phone B, then turn **Bluetooth ON** (Wi-Fi and Cellular remain OFF).
2. Install and launch **NoNet** on both phones. Complete onboarding and grant Bluetooth permissions.
3. On **Profile & Settings**, set distinct usernames (e.g., `Alpha` on Phone A, `Bravo` on Phone B) and verify **Device Visibility** is ON.
4. Open the **Nearby** tab on Phone A and tap **Start Scanning**.
   - **Expected**: Phone B appears on the live circular radar with a real RSSI value (e.g., `-55 dBm`) and an animated device card showing its public ID.
5. Tap **Connect** on Phone B's card from Phone A.
   - **Expected**: Phone B displays the **Peer Connection Request** dialog with Phone A's ECDSA-verified public identity fingerprint.
6. Tap **Trust & Connect** on Phone B.
   - **Expected**: Both phones show `CONNECTED`, and the **Network** tab draws a live solid link between the two nodes.
7. Tap **Message** on Phone A and send `"Offline BLE test 1"`.
   - **Expected**:
     - Phone A transitions `Sending` → `Sent` → `Delivered` (`DIRECT`) once Phone B receives, decrypts, and returns an `ACK`.
     - Phone B displays the message in real time and persists it encrypted in Room.
8. Close and relaunch NoNet on both phones.
   - **Expected**: Conversation and decrypted message history persist intact from Room.

---

## 3. Physical 3-Device Store-Carry-Forward Relay Test

1. Pair Phone A ↔ Phone B and Phone B ↔ Phone C (and exchange keys between A and C once so A knows C's public key).
2. Move Phone A and Phone C **out of direct Bluetooth range** (e.g., >30m apart or separated by walls), with Phone B in the middle or walking between them.
3. On Phone A, send a message to Phone C.
   - **Expected**:
     - If Phone B is connected to A, Phone A shows `Relayed` (`RELAY`) while Phone B carries the opaque encrypted packet.
     - If Phone B is not yet in range, Phone A shows `Queued`.
4. Bring Phone B into BLE range of Phone C (connected).
   - **Expected**:
     - Phone B automatically flushes its carry buffer to Phone C (`Forwarded` counter increments in **Network** tab).
     - Phone C decrypts and displays the message marked `RELAY (1h)`.
     - Phone C sends an `ACK` back through Phone B to Phone A; when Phone A receives the `ACK`, the message updates to `Delivered`.

---

## 4. Disconnection, Permissions & Edge-Case Checks

- **Bluetooth Disabled**: Turn off Bluetooth on Phone A → **Nearby** immediately stops scanning and displays the red **Bluetooth is Disabled** action card with an **Enable Bluetooth** button.
- **Failed Delivery & Retry**: Send a message while walking out of range mid-write → message marks `Failed` with a **Retry transmission** button.
- **Blocked Device**: Tap the Block icon in Chat header → peer is disconnected and moved to **Profile → Blocked Devices**; incoming handshakes/packets from that peer are ignored until unblocked.
- **Background Discovery**: Enable **Background Discovery** in **Profile & Settings** → persistent Android foreground service notification appears (`NoNet Offline Mesh Active`) with live peer count and a **Stop** action.
