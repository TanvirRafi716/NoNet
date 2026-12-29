package com.nonet.messenger.bluetooth.mesh

import com.nonet.messenger.bluetooth.protocol.BleConstants
import com.nonet.messenger.bluetooth.protocol.MeshPacket
import com.nonet.messenger.bluetooth.protocol.PacketType
import com.nonet.messenger.security.ReplayGuard
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

sealed class RoutingDecision {
    data class DeliverLocally(val packet: MeshPacket) : RoutingDecision()
    data class ForwardToPeers(
        val packet: MeshPacket,
        val targetPeerIds: List<String>,
        val storedForCarry: Boolean
    ) : RoutingDecision()
    data class Drop(val reason: String) : RoutingDecision()
}

/**
 * Store-carry-forward multi-hop mesh routing engine.
 *
 * Responsibilities:
 * - Enforces replay & loop prevention via [ReplayGuard].
 * - Enforces TTL (> 0) and hopCount (< MAX_HOPS) limits.
 * - Routes directly to destination if connected; otherwise forwards to eligible authenticated peers
 *   (excluding sender and previous hop) and caches the opaque encrypted packet in [carryBuffer]
 *   until expiration so newly connected peers can carry it forward.
 * - Routes ACK delivery receipts back to the original sender over direct or multi-hop paths.
 */
class MeshRouter(
    private val localDeviceId: String,
    private val replayGuard: ReplayGuard = ReplayGuard(),
    private val maxCarryBufferSize: Int = 200
) {
    private val carryBuffer = ConcurrentHashMap<String, MeshPacket>()
    private val forwardedCounter = AtomicInteger(0)

    val messagesForwardedCount: Int
        get() = forwardedCounter.get()

    val carryBufferSize: Int
        get() = carryBuffer.size

    /**
     * Evaluates an incoming DATA or ACK packet from [fromPeerId].
     */
    fun handleIncomingPacket(
        packet: MeshPacket,
        fromPeerId: String,
        connectedTrustedPeerIds: Set<String>,
        relayEnabled: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): RoutingDecision {
        if (packet.type != PacketType.DATA && packet.type != PacketType.ACK) {
            return RoutingDecision.Drop("Non-routable packet type: ${packet.type}")
        }

        // Prevent replay, duplicate processing, and routing loops
        val dedupKey = if (packet.type == PacketType.ACK) "ack:${packet.ackMessageId}" else packet.messageId
        if (!replayGuard.acceptIfFresh(dedupKey, packet.timestamp, packet.expiresAt, nowMs)) {
            return RoutingDecision.Drop("Duplicate, expired, or invalid timestamp")
        }

        // Destination is this device!
        if (packet.receiverId == localDeviceId) {
            // If an ACK arrived for a message we were carrying, drop it from carry buffer
            if (packet.type == PacketType.ACK) {
                carryBuffer.remove(packet.ackMessageId)
            }
            return RoutingDecision.DeliverLocally(packet)
        }

        // Not for us -> check if we should relay
        if (!relayEnabled) {
            return RoutingDecision.Drop("Relay disabled by user")
        }
        if (packet.ttl <= 1) {
            return RoutingDecision.Drop("TTL exhausted")
        }
        if (packet.hopCount >= BleConstants.MAX_HOPS) {
            return RoutingDecision.Drop("Max hop count reached")
        }

        val relayedPacket = packet.copy(
            ttl = packet.ttl - 1,
            hopCount = packet.hopCount + 1,
            lastHopId = localDeviceId
        )

        // If the final destination is directly connected to us, forward directly to them!
        val directTarget = if (connectedTrustedPeerIds.contains(relayedPacket.receiverId)) {
            listOf(relayedPacket.receiverId)
        } else {
            // Otherwise forward to all connected trusted peers except origin & previous hop
            connectedTrustedPeerIds.filter { peerId ->
                peerId != fromPeerId &&
                    peerId != packet.senderId &&
                    peerId != packet.lastHopId &&
                    peerId != localDeviceId
            }
        }

        // Store-carry-forward: keep in carry buffer unless delivered directly to final recipient
        val deliveredToFinal = directTarget.size == 1 && directTarget.first() == relayedPacket.receiverId
        if (!deliveredToFinal) {
            storeForCarry(relayedPacket, nowMs)
        }

        if (directTarget.isNotEmpty()) {
            forwardedCounter.incrementAndGet()
        }

        return RoutingDecision.ForwardToPeers(
            packet = relayedPacket,
            targetPeerIds = directTarget,
            storedForCarry = !deliveredToFinal
        )
    }

    /**
     * Enqueues a locally originated packet for store-carry-forward when destination isn't directly connected.
     */
    fun enqueueForCarry(packet: MeshPacket, nowMs: Long = System.currentTimeMillis()) {
        replayGuard.markSeen(packet.messageId, packet.expiresAt)
        storeForCarry(packet, nowMs)
    }

    /**
     * Returns all non-expired carried packets eligible to be forwarded to [newlyConnectedPeerId].
     */
    fun getPacketsForNewlyConnectedPeer(
        newlyConnectedPeerId: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<MeshPacket> {
        pruneExpired(nowMs)
        return carryBuffer.values.filter { packet ->
            packet.senderId != newlyConnectedPeerId &&
                packet.lastHopId != newlyConnectedPeerId &&
                packet.ttl > 0 &&
                packet.expiresAt > nowMs
        }
    }

    /**
     * Called when an ACK confirms delivery of [messageId] so we can stop carrying it.
     */
    fun onMessageAcknowledged(messageId: String) {
        carryBuffer.remove(messageId)
    }

    fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        carryBuffer.entries.removeIf { it.value.expiresAt <= nowMs }
        replayGuard.pruneExpired(nowMs)
    }

    fun clear() {
        carryBuffer.clear()
        replayGuard.clear()
    }

    private fun storeForCarry(packet: MeshPacket, nowMs: Long) {
        pruneExpired(nowMs)
        if (carryBuffer.size >= maxCarryBufferSize) {
            val oldestKey = carryBuffer.entries.minByOrNull { it.value.timestamp }?.key
            if (oldestKey != null) carryBuffer.remove(oldestKey)
        }
        val key = if (packet.type == PacketType.ACK) "ack:${packet.ackMessageId}" else packet.messageId
        carryBuffer[key] = packet
    }
}
