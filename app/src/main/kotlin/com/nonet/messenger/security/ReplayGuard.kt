package com.nonet.messenger.security

import java.util.concurrent.ConcurrentHashMap

/**
 * Prevents replay attacks, duplicate message delivery, and mesh forwarding loops
 * by tracking seen message IDs and validating message expiration windows.
 */
class ReplayGuard(
    private val maxCacheEntries: Int = 5_000,
    // Generous clock-skew tolerance for offline devices without NTP/internet clock sync
    private val maxClockSkewMs: Long = 24 * 60 * 60 * 1000L
) {
    private val seenIds = ConcurrentHashMap<String, Long>()

    /**
     * Returns true if the message is fresh (not seen before and not expired) and records it.
     * Returns false if it is a duplicate, expired, or has an implausible future timestamp.
     */
    fun acceptIfFresh(
        messageId: String,
        timestampMs: Long,
        expiresAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (messageId.isBlank()) return false
        if (expiresAtMs <= nowMs) return false
        if (timestampMs > nowMs + maxClockSkewMs) return false

        val previous = seenIds.putIfAbsent(messageId, expiresAtMs)
        if (previous != null) return false

        if (seenIds.size > maxCacheEntries) {
            pruneExpired(nowMs)
        }
        return true
    }

    fun hasSeen(messageId: String): Boolean = seenIds.containsKey(messageId)

    fun markSeen(messageId: String, expiresAtMs: Long) {
        seenIds[messageId] = expiresAtMs
    }

    fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        seenIds.entries.removeIf { it.value <= nowMs }
    }

    fun clear() {
        seenIds.clear()
    }
}
