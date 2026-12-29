package com.nonet.messenger.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyPair
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Manages hardware-backed Android Keystore master key for:
 * 1. Encrypting local Room message payloads at rest (AES-256-GCM).
 * 2. Protecting the local EC P-256 identity private key in private app storage.
 *
 * NOTE: AndroidKeyStore AES-GCM keys with randomizedEncryptionRequired=true forbid
 * caller-provided IVs in ENCRYPT_MODE. We let AndroidKeyStore generate the 12-byte IV
 * internally and prepend `cipher.iv` to the ciphertext.
 */
class KeystoreManager(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val masterKey: SecretKey by lazy { getOrCreateMasterKey() }
    private val identityKeyPair: KeyPair by lazy { getOrCreateIdentityKeyPair() }

    val localPublicKeyEncoded: String
        get() = CryptoEngine.encodePublicKey(identityKeyPair.public)

    val localDeviceId: String
        get() = CryptoEngine.deriveDeviceId(localPublicKeyEncoded)

    val localPrivateKey: PrivateKey
        get() = identityKeyPair.private

    val localPublicKey: PublicKey
        get() = identityKeyPair.public

    /**
     * Encrypts plaintext for local SQLite/Room storage using the Android Keystore master key.
     * Uses Keystore-generated IV (required by AndroidKeyStore randomized encryption policy).
     */
    fun encryptForStorage(plaintext: String, associatedData: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        cipher.updateAAD(associatedData.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.getEncoder().encodeToString(combined)
    }

    /**
     * Decrypts a stored Room payload using the Android Keystore master key.
     */
    fun decryptFromStorage(encryptedPayload: String, associatedData: String): String {
        return runCatching {
            val bytes = CryptoEngine.decryptAesGcm(
                key = masterKey,
                encryptedBase64 = encryptedPayload,
                aad = associatedData.toByteArray(Charsets.UTF_8)
            )
            String(bytes, Charsets.UTF_8)
        }.getOrElse { "[Unable to decrypt message]" }
    }

    /**
     * Encrypts an outgoing payload end-to-end for a specific peer using ECDH + AES-256-GCM.
     */
    fun encryptForPeer(remotePublicKeyEncoded: String, plaintext: String, messageId: String): String {
        val remoteKey = CryptoEngine.decodePublicKey(remotePublicKeyEncoded)
        val sessionKey = CryptoEngine.deriveSharedAesKey(localPrivateKey, remoteKey)
        return CryptoEngine.encryptAesGcm(
            key = sessionKey,
            plaintext = plaintext.toByteArray(Charsets.UTF_8),
            aad = messageId.toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Decrypts an incoming end-to-end payload from a specific peer using ECDH + AES-256-GCM.
     */
    fun decryptFromPeer(remotePublicKeyEncoded: String, ciphertextBase64: String, messageId: String): String? {
        return runCatching {
            val remoteKey = CryptoEngine.decodePublicKey(remotePublicKeyEncoded)
            val sessionKey = CryptoEngine.deriveSharedAesKey(localPrivateKey, remoteKey)
            val bytes = CryptoEngine.decryptAesGcm(
                key = sessionKey,
                encryptedBase64 = ciphertextBase64,
                aad = messageId.toByteArray(Charsets.UTF_8)
            )
            String(bytes, Charsets.UTF_8)
        }.getOrNull()
    }

    fun signHandshake(payload: String): String =
        CryptoEngine.sign(localPrivateKey, payload.toByteArray(Charsets.UTF_8))

    private fun getOrCreateMasterKey(): SecretKey {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }.getOrElse { error ->
            Log.e(TAG, "AndroidKeyStore unavailable, falling back to app-private AES key", error)
            getOrCreateFallbackAesKey()
        }
    }

    private fun getOrCreateFallbackAesKey(): SecretKey {
        val existing = prefs.getString(KEY_FALLBACK_MASTER, null)
        if (existing != null) {
            val bytes = Base64.getDecoder().decode(existing)
            return javax.crypto.spec.SecretKeySpec(bytes, "AES")
        }
        val generated = CryptoEngine.generateRandomAesKey()
        prefs.edit()
            .putString(KEY_FALLBACK_MASTER, Base64.getEncoder().encodeToString(generated.encoded))
            .apply()
        return generated
    }

    private fun getOrCreateIdentityKeyPair(): KeyPair {
        val pubEncoded = prefs.getString(KEY_IDENTITY_PUBLIC, null)
        val privEncrypted = prefs.getString(KEY_IDENTITY_PRIVATE_ENC, null)
        if (pubEncoded != null && privEncrypted != null) {
            val privDecoded = runCatching {
                val privPlain = decryptFromStorage(privEncrypted, IDENTITY_AAD)
                KeyPair(
                    CryptoEngine.decodePublicKey(pubEncoded),
                    CryptoEngine.decodePrivateKey(privPlain)
                )
            }.getOrNull()
            if (privDecoded != null) return privDecoded
        }

        val generated = CryptoEngine.generateIdentityKeyPair()
        val newPub = CryptoEngine.encodePublicKey(generated.public)
        val newPriv = CryptoEngine.encodePrivateKey(generated.private)
        val encryptedPriv = encryptForStorage(newPriv, IDENTITY_AAD)
        prefs.edit()
            .putString(KEY_IDENTITY_PUBLIC, newPub)
            .putString(KEY_IDENTITY_PRIVATE_ENC, encryptedPriv)
            .apply()
        return generated
    }

    companion object {
        private const val TAG = "KeystoreManager"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val MASTER_KEY_ALIAS = "nonet_master_aes_gcm_key_v1"
        private const val PREFS_NAME = "nonet_secure_identity_prefs"
        private const val KEY_IDENTITY_PUBLIC = "identity_public_ec_p256"
        private const val KEY_IDENTITY_PRIVATE_ENC = "identity_private_ec_p256_enc"
        private const val KEY_FALLBACK_MASTER = "fallback_master_aes_256"
        private const val IDENTITY_AAD = "nonet_identity_key_v1"
    }
}
