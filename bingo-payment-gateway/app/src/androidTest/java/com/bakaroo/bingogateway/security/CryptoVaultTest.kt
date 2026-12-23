package com.bakaroo.bingogateway.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

@RunWith(AndroidJUnit4::class)
class CryptoVaultTest {
    @Test
    fun encryptedPayloadAndFingerprintKeysRemainUsableAcrossVaultInstances() {
        val payload = """{"providerReference":"SYNTHETIC-123","amount":"25.00"}"""
            .toByteArray(Charsets.UTF_8)
        val firstVault = CryptoVault()
        val encrypted = firstVault.encrypt(payload)
        val fingerprint = firstVault.fingerprint("TELEBIRR|SYNTHETIC123|25.00")

        assertNotEquals(payload.toList(), encrypted.toList())
        assertEquals(64, fingerprint.length)

        val restartedVault = CryptoVault()
        assertArrayEquals(payload, restartedVault.decrypt(encrypted))
        assertEquals(fingerprint, restartedVault.fingerprint("TELEBIRR|SYNTHETIC123|25.00"))
    }

    @Test
    fun signingKeyStaysInKeystoreAndVerifiesWithItsPublicKey() {
        val vault = CryptoVault()
        val key = vault.createSigningKey()
        val request = "POST\n/api/v1/payment-gateway/heartbeat\n1700000000000".toByteArray()
        try {
            assertTrue(vault.hasSigningKey(key.alias))
            assertTrue(key.alias.startsWith("sunset-gateway-${com.bakaroo.bingogateway.BuildConfig.ENVIRONMENT_ID}-sign-v1-"))
            val publicKey = KeyFactory.getInstance("EC").generatePublic(
                X509EncodedKeySpec(Base64.getDecoder().decode(key.publicKeyBase64)),
            )
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(request)
            assertTrue(verifier.verify(vault.sign(key.alias, request)))
        } finally {
            vault.deleteSigningKey(key.alias)
        }
        assertFalse(vault.hasSigningKey(key.alias))
    }
}
