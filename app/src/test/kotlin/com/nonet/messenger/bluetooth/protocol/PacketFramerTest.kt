package com.nonet.messenger.bluetooth.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketFramerTest {

    @Test
    fun `fragment and reassemble works across minimum BLE 23 byte MTU`() {
        val framer = PacketFramer()
        val payload = ("NoNet offline BLE mesh payload ".repeat(25)).toByteArray(Charsets.UTF_8)

        val frames = framer.fragment(payload, mtu = BleConstants.DEFAULT_MTU)
        assertTrue("Expected multiple frames for small MTU", frames.size > 10)

        var assembled: ByteArray? = null
        frames.forEachIndexed { index, frame ->
            val result = framer.onFrameReceived("AA:BB:CC:DD:EE:FF", frame)
            if (index < frames.lastIndex) {
                assertNull(result)
            } else {
                assembled = result
            }
        }

        assertNotNull(assembled)
        assertArrayEquals(payload, assembled)
    }

    @Test
    fun `fragment and reassemble handles out of order chunks`() {
        val framer = PacketFramer()
        val payload = "Out-of-order GATT chunk reassembly test payload!".repeat(8).toByteArray(Charsets.UTF_8)

        val frames = framer.fragment(payload, mtu = 64).reversed()
        var assembled: ByteArray? = null
        for (frame in frames) {
            val res = framer.onFrameReceived("11:22:33:44:55:66", frame)
            if (res != null) assembled = res
        }

        assertArrayEquals(payload, assembled)
    }
}
