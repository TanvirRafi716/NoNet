package com.nonet.messenger.bluetooth.mesh

import com.nonet.messenger.bluetooth.protocol.MeshPacket
import com.nonet.messenger.bluetooth.protocol.PacketType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshRouterTest {

    @Test
    fun `packet addressed to local node delivers locally and rejects duplicate`() {
        val router = MeshRouter(localDeviceId = "node-b")
        val now = 10_000L
        val packet = MeshPacket(
            type = PacketType.DATA,
            messageId = "msg-1",
            senderId = "node-a",
            receiverId = "node-b",
            encryptedPayload = "ciphertext",
            timestamp = now,
            expiresAt = now + 60_000,
            ttl = 4,
            hopCount = 0
        )

        val first = router.handleIncomingPacket(packet, "node-a", setOf("node-a"), true, now)
        assertTrue(first is RoutingDecision.DeliverLocally)

        val duplicate = router.handleIncomingPacket(packet, "node-a", setOf("node-a"), true, now)
        assertTrue(duplicate is RoutingDecision.Drop)
    }

    @Test
    fun `intermediate relay node forwards to destination directly and decrements ttl`() {
        val router = MeshRouter(localDeviceId = "node-b")
        val now = 20_000L
        val packet = MeshPacket(
            type = PacketType.DATA,
            messageId = "msg-relay-1",
            senderId = "node-a",
            receiverId = "node-c",
            encryptedPayload = "e2e-ciphertext-for-c",
            timestamp = now,
            expiresAt = now + 60_000,
            ttl = 4,
            hopCount = 0,
            lastHopId = "node-a"
        )

        val decision = router.handleIncomingPacket(
            packet = packet,
            fromPeerId = "node-a",
            connectedTrustedPeerIds = setOf("node-a", "node-c"),
            relayEnabled = true,
            nowMs = now
        )

        assertTrue(decision is RoutingDecision.ForwardToPeers)
        val fwd = decision as RoutingDecision.ForwardToPeers
        assertEquals(listOf("node-c"), fwd.targetPeerIds)
        assertEquals(3, fwd.packet.ttl)
        assertEquals(1, fwd.packet.hopCount)
        assertEquals("node-b", fwd.packet.lastHopId)
        assertEquals(1, router.messagesForwardedCount)
    }

    @Test
    fun `store carry forward holds packet until destination connects later`() {
        val router = MeshRouter(localDeviceId = "node-b")
        val now = 30_000L
        val packet = MeshPacket(
            type = PacketType.DATA,
            messageId = "msg-carry-1",
            senderId = "node-a",
            receiverId = "node-c",
            encryptedPayload = "opaque-ciphertext",
            timestamp = now,
            expiresAt = now + 60_000,
            ttl = 4,
            hopCount = 0,
            lastHopId = "node-a"
        )

        // Only node-a is connected right now -> node-b stores packet in carry buffer
        val decision = router.handleIncomingPacket(
            packet = packet,
            fromPeerId = "node-a",
            connectedTrustedPeerIds = setOf("node-a"),
            relayEnabled = true,
            nowMs = now
        )
        assertTrue(decision is RoutingDecision.ForwardToPeers)
        assertTrue((decision as RoutingDecision.ForwardToPeers).storedForCarry)
        assertEquals(1, router.carryBufferSize)

        // Later node-c comes into BLE range -> carry buffer flushes to node-c
        val forC = router.getPacketsForNewlyConnectedPeer("node-c", now + 5_000)
        assertEquals(1, forC.size)
        assertEquals("msg-carry-1", forC.first().messageId)

        // Never echoes back to original sender node-a
        val forA = router.getPacketsForNewlyConnectedPeer("node-a", now + 5_000)
        assertTrue(forA.isEmpty())
    }

    @Test
    fun `packet with ttl 1 is dropped instead of forwarded`() {
        val router = MeshRouter(localDeviceId = "node-b")
        val now = 40_000L
        val packet = MeshPacket(
            type = PacketType.DATA,
            messageId = "msg-ttl-exhausted",
            senderId = "node-a",
            receiverId = "node-c",
            timestamp = now,
            expiresAt = now + 60_000,
            ttl = 1,
            hopCount = 3
        )

        val decision = router.handleIncomingPacket(
            packet = packet,
            fromPeerId = "node-a",
            connectedTrustedPeerIds = setOf("node-a", "node-c"),
            relayEnabled = true,
            nowMs = now
        )
        assertTrue(decision is RoutingDecision.Drop)
    }
}
