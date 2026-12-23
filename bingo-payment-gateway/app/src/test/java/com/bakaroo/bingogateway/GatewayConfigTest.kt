package com.bakaroo.bingogateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayConfigTest {
    private val config = GatewayConfig(
        backendUrl = "https://gateway.example.test",
        deviceId = "gateway-test-01",
        credentialKeyId = "a".repeat(64),
        signingKeyAlias = "test-key",
        allowedSenderIds = setOf("TESTSENDER"),
        paymentProvider = "TELEBIRR",
        receivingBankAccountId = 42L,
    )

    @Test
    fun receivingSmsRequiresAnExplicitSingleSimOrSubscriptionAssignment() {
        assertFalse(config.acceptsReceivingSubscription(null))
        assertFalse(config.acceptsReceivingSubscription(7L))
        assertTrue(config.copy(singleSimAuthorized = true).acceptsReceivingSubscription(null))
        assertTrue(config.copy(singleSimAuthorized = true).acceptsReceivingSubscription(7L))
    }

    @Test
    fun configuredSubscriptionMustMatchExactlyAndTakesPrecedenceOverSingleSimMode() {
        val assigned = config.copy(authorizedSubscriptionId = 7L, singleSimAuthorized = true)

        assertTrue(assigned.acceptsReceivingSubscription(7L))
        assertFalse(assigned.acceptsReceivingSubscription(null))
        assertFalse(assigned.acceptsReceivingSubscription(8L))
    }

    @Test
    fun receivingAssignmentIsUsableOnlyWhenServerVersionAndMappingAreUnambiguous() {
        assertFalse(config.receivingAssignmentConfigured)
        assertTrue(config.copy(singleSimAuthorized = true, assignmentVersion = 1).receivingAssignmentConfigured)
        assertTrue(config.copy(authorizedSubscriptionId = 7L, assignmentVersion = 1)
            .receivingAssignmentConfigured)
        assertFalse(config.copy(
            authorizedSubscriptionId = 7L,
            singleSimAuthorized = true,
            assignmentVersion = 1,
        ).receivingAssignmentConfigured)
    }

    @Test
    fun olderAssignmentOrProviderConfigurationSnapshotsAreRejected() {
        val current = config.copy(assignmentVersion = 5, providerConfigurationVersion = 8)

        assertTrue(current.acceptsSnapshotVersions(5, 8))
        assertTrue(current.acceptsSnapshotVersions(6, 9))
        assertFalse(current.acceptsSnapshotVersions(4, 8))
        assertFalse(current.acceptsSnapshotVersions(5, 7))
    }

    @Test
    fun telebirrSenderMustMatchTheServerAllowlistExactlyWithoutPhoneNormalization() {
        val configured = config.copy(
            providerEnabled = true,
            providerCurrency = "ETB",
            providerTimezone = "Africa/Addis_Ababa",
            supportedParserVersion = AppContainer.TELEBIRR_PARSER_VERSION,
            providerConfigurationVersion = 1,
            allowedSenderIds = setOf("127"),
        )

        assertTrue(configured.acceptsSmsOriginatingAddress("127"))
        assertFalse(configured.acceptsSmsOriginatingAddress("1271"))
        assertFalse(configured.acceptsSmsOriginatingAddress("+127"))
        assertFalse(configured.acceptsSmsOriginatingAddress("00127"))
        assertFalse(configured.acceptsSmsOriginatingAddress("sender-127"))
        assertFalse(config.copy(allowedSenderIds = setOf("127")).acceptsSmsOriginatingAddress("127"))
    }

    @Test
    fun senderNormalizationPreservesAdditionalCharactersInsteadOfStrippingThem() {
        assertEquals("127", AppContainer.normalizeSender("127"))
        assertEquals(null, AppContainer.normalizeSender("+127"))
        assertEquals(null, AppContainer.normalizeSender("127-extra"))
        assertEquals(null, AppContainer.normalizeSender(" 127"))
    }

    @Test
    fun qaAndProductionVariantsOnlyAcceptTheirPinnedHttpsBackend() {
        if (BuildConfig.BACKEND_URL_LOCKED) {
            assertTrue(AppContainer.isBackendUrlAllowed(BuildConfig.DEFAULT_BACKEND_URL))
            assertTrue(AppContainer.isBackendUrlAllowed(BuildConfig.DEFAULT_BACKEND_URL + "/"))
            assertFalse(AppContainer.isBackendUrlAllowed("https://attacker.example"))
            assertFalse(AppContainer.isBackendUrlAllowed("http://${BuildConfig.DEFAULT_BACKEND_URL.removePrefix("https://")}"))
            assertFalse(AppContainer.isBackendUrlAllowed("https://user@${BuildConfig.DEFAULT_BACKEND_URL.removePrefix("https://")}"))
        } else {
            assertTrue(AppContainer.isBackendUrlAllowed("https://dev-api.example.test"))
            assertFalse(AppContainer.isBackendUrlAllowed("http://dev-api.example.test"))
        }
    }

    @Test
    fun disabledOrInvalidProviderConfigurationAndChangedAllowlistFailClosed() {
        val valid = config.copy(
            providerEnabled = true,
            providerCurrency = "ETB",
            providerTimezone = "Africa/Addis_Ababa",
            supportedParserVersion = AppContainer.TELEBIRR_PARSER_VERSION,
            providerConfigurationVersion = 2,
            allowedSenderIds = setOf("127"),
        )

        assertTrue(valid.acceptsSmsOriginatingAddress("127"))
        assertFalse(valid.copy(allowedSenderIds = setOf("128")).acceptsSmsOriginatingAddress("127"))
        assertFalse(valid.copy(providerEnabled = false).acceptsSmsOriginatingAddress("127"))
        assertFalse(valid.copy(providerCurrency = "USD").acceptsSmsOriginatingAddress("127"))
        assertFalse(valid.copy(providerTimezone = "Not/A_Timezone").acceptsSmsOriginatingAddress("127"))
        assertFalse(valid.copy(providerConfigurationVersion = 0).acceptsSmsOriginatingAddress("127"))
    }
}
