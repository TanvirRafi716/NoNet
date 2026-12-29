package com.nonet.messenger.security

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives for NoNet offline peer-to-peer security.
 *
 * - Identity: EC P-256 (secp256r1) key pair. Device ID is derived from SHA-256 of the X.509 public key.
 * - Peer Session Key: ECDH (secp256r1) + HKDF-SHA256 -> 256-bit AES key.
 * - Authenticated Encryption: AES-256-GCM with 96-bit random IV and 128-bit auth tag.
 * - Peer Authentication: ECDSA-SHA256 signatures over handshake challenges.
 */
object CryptoEngine {

    private const val EC_CURVE = "secp256r1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val HKDF_INFO = "NoNet-BLE-Mesh-v1-SessionKey"

    private val secureRandom = SecureRandom()

    fun generateIdentityKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(EC_CURVE), secureRandom)
        return generator.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String =
        Base64.getEncoder().encodeToString(publicKey.encoded)

    fun decodePublicKey(encoded: String): PublicKey {
        val bytes = Base64.getDecoder().decode(encoded)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun encodePrivateKey(privateKey: PrivateKey): String =
        Base64.getEncoder().encodeToString(privateKey.encoded)

    fun decodePrivateKey(encoded: String): PrivateKey {
        val bytes = Base64.getDecoder().decode(encoded)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    /**
     * Deterministic 16-hex-char device ID derived from SHA-256(publicKey).
     */
    fun deriveDeviceId(publicKeyEncoded: String): String {
        val bytes = Base64.getDecoder().decode(publicKeyEncoded)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * Derives a shared 256-bit AES key between local EC private key and remote EC public key.
     */
    fun deriveSharedAesKey(localPrivateKey: PrivateKey, remotePublicKey: PublicKey): SecretKey {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(localPrivateKey)
        agreement.doPhase(remotePublicKey, true)
        val sharedSecret = agreement.generateSecret()
        val derived = hkdfSha256(
            ikm = sharedSecret,
            salt = "NoNet-Salt-v1".toByteArray(Charsets.UTF_8),
            info = HKDF_INFO.toByteArray(Charsets.UTF_8),
            length = 32
        )
        return SecretKeySpec(derived, "AES")
    }

    /**
     * Signs arbitrary data with ECDSA-SHA256 for peer identity verification.
     */
    fun sign(privateKey: PrivateKey, data: ByteArray): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey, secureRandom)
        signature.update(data)
        return Base64.getEncoder().encodeToString(signature.sign())
    }

    /**
     * Verifies an ECDSA-SHA256 signature against a peer's public key.
     */
    fun verify(publicKey: PublicKey, data: ByteArray, signatureBase64: String): Boolean {
        return runCatching {
            val sigBytes = Base64.getDecoder().decode(signatureBase64)
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(publicKey)
            signature.update(data)
            signature.verify(sigBytes)
        }.getOrDefault(false)
    }

    /**
     * Encrypts plaintext with AES-GCM. Output format: Base64(12-byte IV || ciphertext || 16-byte tag).
     */
    fun encryptAesGcm(key: SecretKey, plaintext: ByteArray, aad: ByteArray? = null): String {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    /**
     * Decrypts Base64(12-byte IV || ciphertext || 16-byte tag) with AES-GCM.
     */
    fun decryptAesGcm(key: SecretKey, encryptedBase64: String, aad: ByteArray? = null): ByteArray {
        val combined = Base64.getDecoder().decode(encryptedBase64)
        require(combined.size > GCM_IV_LENGTH_BYTES) { "Invalid AES-GCM payload length" }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        if (aad != null) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }

    fun generateRandomAesKey(): SecretKey {
        val bytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        return SecretKeySpec(bytes, "AES")
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extractMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        val output = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            expandMac.reset()
            expandMac.update(t)
            expandMac.update(info)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, output, offset, copyLen)
            offset += copyLen
            counter++
        }
        return output
    }
}
