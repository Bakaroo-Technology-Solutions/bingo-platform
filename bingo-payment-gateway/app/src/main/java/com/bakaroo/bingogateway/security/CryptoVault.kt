package com.bakaroo.bingogateway.security

import com.bakaroo.bingogateway.BuildConfig
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts the minimal parsed payment payload; the original SMS is never persisted or logged. */
class CryptoVault {
    private val encryptionAlias = "sunset-gateway-aes-v1"
    private fun secret(alias: String, algorithm: String, purposes: Int): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(algorithm, "AndroidKeyStore")
        val builder = KeyGenParameterSpec.Builder(alias, purposes)
        if (algorithm == KeyProperties.KEY_ALGORITHM_AES) builder.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true)
        if (algorithm == "HmacSHA256") builder.setDigests(KeyProperties.DIGEST_SHA256)
        generator.init(builder.build())
        return generator.generateKey()
    }

    fun encrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret(encryptionAlias, KeyProperties.KEY_ALGORITHM_AES,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT))
        return byteArrayOf(1) + cipher.iv + cipher.doFinal(data)
    }

    fun decrypt(data: ByteArray): ByteArray {
        require(data.size > 13 && data[0].toInt() == 1) { "Unsupported encrypted event" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret(encryptionAlias, KeyProperties.KEY_ALGORITHM_AES,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT), GCMParameterSpec(128, data.copyOfRange(1, 13)))
        return cipher.doFinal(data.copyOfRange(13, data.size))
    }

    fun fingerprint(canonical: String): String {
        val key = secret("sunset-gateway-hmac-v1", "HmacSHA256", KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
        return Mac.getInstance("HmacSHA256").run {
            init(key)
            doFinal(canonical.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }

    fun createSigningKey(): SigningKey {
            val alias = "sunset-gateway-${BuildConfig.ENVIRONMENT_ID}-sign-v1-${UUID.randomUUID()}"
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
            val publicKey = generator.generateKeyPair().public.encoded
            val keyId = MessageDigest.getInstance("SHA-256").digest(publicKey)
                .joinToString("") { "%02x".format(it) }
            return SigningKey(keyId, alias, Base64.getEncoder().encodeToString(publicKey))
        }

    fun sign(alias: String, data: ByteArray): ByteArray {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val privateKey = store.getKey(alias, null) as? PrivateKey
                ?: throw IllegalStateException("GATEWAY_SIGNING_KEY_UNAVAILABLE")
            return Signature.getInstance("SHA256withECDSA").run {
                initSign(privateKey)
                update(data)
                sign()
            }
        }

    fun hasSigningKey(alias: String): Boolean {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return store.getCertificate(alias)?.publicKey is ECPublicKey
        }

    fun deleteSigningKey(alias: String) {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(alias)) store.deleteEntry(alias)
        }

    data class SigningKey(val keyId: String, val alias: String, val publicKeyBase64: String)
}
