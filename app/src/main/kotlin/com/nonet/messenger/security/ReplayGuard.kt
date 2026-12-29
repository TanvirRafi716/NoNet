package com.nonet.messenger.security

import java.util.concurrent.ConcurrentHashMap

/**
 * Prevents replay attacks, duplicate message delivery, and mesh forwarding loops
 * by tracking seen message IDs using the local monotonic/wall clock for cache eviction.
 *
 * Because offline devices have no NTP/internet clock sync, we intentionally do NOT
 * reject packets based on cross-device wall-clock differences.
 */
class ReplayGuard(
    private val maxCacheEntries: Int = 5_000,
    private val localRetentionMs: Long = 24 * 60 * 60 * 1000L
) {
    private val seenIds = ConcurrentHashMap<String, Long>()

    /**
     * Returns true if [messageId] has not been seen before and records it locally.
     * Returns false if [messageId] is blank or a duplicate/replay.
     */
    fun acceptIfFresh(
        messageId: String,
        timestampMs: Long,
        expiresAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (messageId.isBlank()) return false
        // Only reject if the sender itself marked the packet already expired relative to its own timestamp
        if (expiresAtMs > 0L && timestampMs > 0L && expiresAtMs <= timestampMs) return false

        val previous = seenIds.putIfAbsent(messageId, nowMs + localRetentionMs)
        if (previous != null) return false

        if (seenIds.size > maxCacheEntries) {
            pruneExpired(nowMs)
        }
        return true
    }

    fun hasSeen(messageId: String): Boolean = seenIds.containsKey(messageId)

    fun markSeen(messageId: String, expiresAtMs: Long) {
        seenIds[messageId] = maxOf(expiresAtMs, System.currentTimeMillis() + localRetentionMs)
    }

    fun pruneExpired(nowMs: Long = System.currentTimeMillis()) {
        seenIds.entries.removeIf { it.value <= nowMs }
    }

    fun clear() {
        seenIds.clear()
    }
}
