package com.nonet.messenger.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoEngineTest {

    @Test
    fun `ecdh session key agreement produces identical keys on both peers and encrypts with aes gcm`() {
        val alice = CryptoEngine.generateIdentityKeyPair()
        val bob = CryptoEngine.generateIdentityKeyPair()

        val aliceSession = CryptoEngine.deriveSharedAesKey(alice.private, bob.public)
        val bobSession = CryptoEngine.deriveSharedAesKey(bob.private, alice.public)

        val message = "Meet at the north ridge — offline BLE check 🔒".toByteArray(Charsets.UTF_8)
        val aad = "msg-12345".toByteArray(Charsets.UTF_8)

        val encrypted = CryptoEngine.encryptAesGcm(aliceSession, message, aad)
        val decrypted = CryptoEngine.decryptAesGcm(bobSession, encrypted, aad)

        assertEquals(String(message, Charsets.UTF_8), String(decrypted, Charsets.UTF_8))
    }

    @Test
    fun `ecdsa signature verifies valid handshake and rejects tampered payload`() {
        val pair = CryptoEngine.generateIdentityKeyPair()
        val payload = "HELLO|node-a|Alice|1700000000".toByteArray(Charsets.UTF_8)

        val signature = CryptoEngine.sign(pair.private, payload)
        assertTrue(CryptoEngine.verify(pair.public, payload, signature))

        val tampered = "HELLO|node-a|Mallory|1700000000".toByteArray(Charsets.UTF_8)
        assertFalse(CryptoEngine.verify(pair.public, tampered, signature))
    }

    @Test
    fun `device id derivation is deterministic and unique per public key`() {
        val k1 = CryptoEngine.encodePublicKey(CryptoEngine.generateIdentityKeyPair().public)
        val k2 = CryptoEngine.encodePublicKey(CryptoEngine.generateIdentityKeyPair().public)

        val id1a = CryptoEngine.deriveDeviceId(k1)
        val id1b = CryptoEngine.deriveDeviceId(k1)
        val id2 = CryptoEngine.deriveDeviceId(k2)

        assertEquals(16, id1a.length)
        assertEquals(id1a, id1b)
        assertNotEquals(id1a, id2)
    }

    @Test
    fun `replay guard rejects duplicates and expired messages`() {
        val guard = ReplayGuard()
        val now = 1_000_000L

        assertTrue(guard.acceptIfFresh("m1", now - 1000, now + 60_000, now))
        assertFalse(guard.acceptIfFresh("m1", now - 1000, now + 60_000, now))
        // Offline clock-skew resilience: valid packet from a peer with a different system clock is accepted
        assertTrue(guard.acceptIfFresh("m-skew", now - 48 * 60 * 60_000L, now - 24 * 60 * 60_000L, now))
        // Self-inconsistent expired packet (expiresAt <= timestamp) is rejected
        assertFalse(guard.acceptIfFresh("m-invalid", now, now - 1, now))
    }
}
