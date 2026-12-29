package com.nonet.messenger.bluetooth.protocol

import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * MTU-aware packet framer & reassembler for BLE GATT transfers.
 *
 * Frame layout (7-byte header + chunk payload):
 * [0]     : Magic byte (0x4E = 'N')
 * [1..2]  : Packet sequence ID (uint16)
 * [3..4]  : Chunk index (uint16, 0-based)
 * [5..6]  : Total chunk count (uint16, >= 1)
 * [7..N]  : Payload chunk bytes
 */
class PacketFramer {

    private val packetCounter = AtomicInteger((System.nanoTime() and 0x7FFF).toInt().coerceAtLeast(1))
    private val inFlightAssemblies = ConcurrentHashMap<String, AssemblyState>()

    fun fragment(payload: ByteArray, mtu: Int): List<ByteArray> {
        // Always use atomic 20-byte ATT frames (minimum mandatory BLE 4.0+ MTU = 23 -> 20B payload).
        // This guarantees ZERO MTU mismatch, ZERO preparedWrite, and ZERO Read Blob (offset > 0)
        // truncation across all Android OEMs (Samsung/Unisoc, Xiaomi/MediaTek, Pixel/Qualcomm).
        val maxAttPayload = MIN_ATT_PAYLOAD
        val maxChunkData = (maxAttPayload - HEADER_SIZE).coerceAtLeast(1)
        val totalChunks = ((payload.size + maxChunkData - 1) / maxChunkData).coerceAtLeast(1)
        require(totalChunks <= MAX_CHUNKS) { "Payload exceeds maximum frameable size" }

        val packetId = packetCounter.getAndIncrement() and 0xFFFF
        val frames = ArrayList<ByteArray>(totalChunks)

        for (chunkIndex in 0 until totalChunks) {
            val start = chunkIndex * maxChunkData
            val end = minOf(start + maxChunkData, payload.size)
            val chunkLen = (end - start).coerceAtLeast(0)
            val frame = ByteArray(HEADER_SIZE + chunkLen)
            val buf = ByteBuffer.wrap(frame)
            buf.put(MAGIC_BYTE)
            buf.putShort(packetId.toShort())
            buf.putShort(chunkIndex.toShort())
            buf.putShort(totalChunks.toShort())
            if (chunkLen > 0) {
                System.arraycopy(payload, start, frame, HEADER_SIZE, chunkLen)
            }
            frames.add(frame)
        }
        return frames
    }

    /**
     * Feeds a received GATT frame from [sourceKey] (e.g., Bluetooth MAC address).
     * Returns the complete reassembled payload when all chunks arrive, or null if still incomplete.
     */
    fun onFrameReceived(sourceKey: String, frame: ByteArray, nowMs: Long = System.currentTimeMillis()): ByteArray? {
        if (frame.size < HEADER_SIZE || frame[0] != MAGIC_BYTE) return null

        val buf = ByteBuffer.wrap(frame)
        buf.get() // magic
        val packetId = buf.short.toInt() and 0xFFFF
        val chunkIndex = buf.short.toInt() and 0xFFFF
        val totalChunks = buf.short.toInt() and 0xFFFF

        if (totalChunks == 0 || totalChunks > MAX_CHUNKS || chunkIndex >= totalChunks) return null

        val chunkData = frame.copyOfRange(HEADER_SIZE, frame.size)
        if (totalChunks == 1) return chunkData

        val assemblyKey = "$sourceKey:$packetId"
        val state = inFlightAssemblies.computeIfAbsent(assemblyKey) {
            AssemblyState(totalChunks = totalChunks, createdAtMs = nowMs)
        }

        synchronized(state) {
            if (state.totalChunks != totalChunks) {
                inFlightAssemblies.remove(assemblyKey)
                return null
            }
            state.chunks[chunkIndex] = chunkData
            if (state.chunks.size == totalChunks) {
                inFlightAssemblies.remove(assemblyKey)
                val totalSize = (0 until totalChunks).sumOf { state.chunks[it]?.size ?: 0 }
                val assembled = ByteArray(totalSize)
                var offset = 0
                for (i in 0 until totalChunks) {
                    val part = state.chunks[i] ?: return null
                    System.arraycopy(part, 0, assembled, offset, part.size)
                    offset += part.size
                }
                return assembled
            }
        }

        pruneStale(nowMs)
        return null
    }

    fun pruneStale(nowMs: Long = System.currentTimeMillis()) {
        inFlightAssemblies.entries.removeIf { nowMs - it.value.createdAtMs > ASSEMBLY_TIMEOUT_MS }
    }

    fun clearSource(sourceKey: String) {
        inFlightAssemblies.keys.removeIf { it.startsWith("$sourceKey:") }
    }

    private data class AssemblyState(
        val totalChunks: Int,
        val createdAtMs: Long,
        val chunks: MutableMap<Int, ByteArray> = HashMap()
    )

    companion object {
        private const val MAGIC_BYTE: Byte = 0x4E // 'N'
        private const val HEADER_SIZE = 7
        private const val ATT_OVERHEAD_BYTES = 3
        private const val MIN_ATT_PAYLOAD = 20
        private const val MAX_SAFE_ATT_PAYLOAD = 120
        private const val MAX_CHUNKS = 512
        private const val ASSEMBLY_TIMEOUT_MS = 20_000L
    }
}
