package com.bakaroo.bingogateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayConfigTest {
    private val config = GatewayConfig(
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
    fun gatewayConfigurationIsBoundToTheBuildEnvironment() {
        assertTrue(config.configured)
        assertFalse(config.copy(deviceId = "").configured)
        assertFalse(config.copy(credentialKeyId = "ABC").configured)
        assertFalse(config.copy(signingKeyAlias = "").configured)
        assertFalse(config.copy(credentialRevoked = true).configured)
        assertFalse(config.copy(paymentProvider = "OTHER").configured)
        assertFalse(config.copy(receivingBankAccountId = 0).configured)
        assertFalse(config.copy(assignmentVersion = -1).configured)
        assertFalse(config.copy(environmentId = "another-environment").configured)
        assertFalse(config.copy(environmentConflict = true).configured)
    }

    @Test
    fun providerSettingsRequireEnabledSenderCurrencyTimezoneParserAndVersion() {
        val valid = config.copy(
            providerEnabled = true,
            providerCurrency = "ETB",
            providerTimezone = "Africa/Addis_Ababa",
            supportedParserVersion = AppContainer.TELEBIRR_PARSER_VERSION,
            providerConfigurationVersion = 2,
            supportedParserVersions = setOf(AppContainer.TELEBIRR_PARSER_VERSION),
        )

        assertTrue(valid.providerConfigurationValid)
        assertFalse(valid.copy(providerEnabled = false).providerConfigurationValid)
        assertFalse(valid.copy(allowedSenderIds = emptySet()).providerConfigurationValid)
        assertFalse(valid.copy(providerCurrency = "USD").providerConfigurationValid)
        assertFalse(valid.copy(providerTimezone = "bad-zone").providerConfigurationValid)
        assertFalse(valid.copy(supportedParserVersion = "unknown").providerConfigurationValid)
        assertFalse(valid.copy(supportedParserVersions = setOf("old-version")).providerConfigurationValid)
        assertFalse(valid.copy(providerConfigurationVersion = 0).providerConfigurationValid)
    }

    @Test
    fun backendProfileUsesOnlyTheSupportedEnvironmentEndpoint() {
        when (GatewayEnvironment.id) {
            "dev" -> {
                assertEquals("Development", GatewayEnvironment.name)
                assertTrue(GatewayEnvironment.backendBaseUrl.startsWith("http://10.0.2.2:"))
                assertTrue(BuildConfig.ALLOW_CLEARTEXT_BACKEND)
            }
            "qa" -> {
                assertEquals("QA", GatewayEnvironment.name)
                assertEquals(
                    if (BuildConfig.ALLOW_CLEARTEXT_BACKEND) "http://10.0.2.2:8080"
                    else "https://api.test.bingo.bakaroo.com",
                    GatewayEnvironment.backendBaseUrl,
                )
            }
            "prod" -> {
                assertEquals("Production", GatewayEnvironment.name)
                assertEquals("https://api.bingo.bakaroo.com", GatewayEnvironment.backendBaseUrl)
                assertFalse(BuildConfig.ALLOW_CLEARTEXT_BACKEND)
            }
            else -> throw AssertionError("Unsupported gateway profile: ${GatewayEnvironment.id}")
        }
    }

    @Test
    fun persistedConfigurationMustMatchItsProfileAndLegacyEndpoint() {
        assertTrue(
            GatewayEnvironment.persistedConfigurationMatches(
                GatewayEnvironment.id,
                GatewayEnvironment.backendBaseUrl,
            ),
        )
        assertTrue(
            GatewayEnvironment.persistedConfigurationMatches(
                null,
                GatewayEnvironment.backendBaseUrl + "/",
            ),
        )
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                "another-environment",
                GatewayEnvironment.backendBaseUrl,
            ),
        )
        assertTrue(
            GatewayEnvironment.persistedConfigurationMatches(
                GatewayEnvironment.id,
                null,
                GatewayEnvironment.backendBaseUrl,
            ),
        )
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                GatewayEnvironment.id,
                null,
                "https://different.example.test",
            ),
        )
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                GatewayEnvironment.id,
                "https://different.example.test",
                GatewayEnvironment.backendBaseUrl,
            ),
        )
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                null,
                null,
                GatewayEnvironment.backendBaseUrl,
            ),
        )
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                null,
                if (GatewayEnvironment.id == "prod") {
                    "https://api.test.bingo.bakaroo.com"
                } else {
                    "https://api.bingo.bakaroo.com"
                },
            ),
        )
        assertFalse(GatewayEnvironment.persistedConfigurationMatches(null, null))
    }

    @Test
    fun profileOnlyLegacyConfigurationRejectsChangedBackendOrigin() {
        assertTrue(GatewayEnvironment.legacyProfileMatchesOrigin("qa", "https://api.test.bingo.bakaroo.com"))
        assertFalse(GatewayEnvironment.legacyProfileMatchesOrigin("qa", "http://10.0.2.2:8080"))
        assertFalse(GatewayEnvironment.legacyProfileMatchesOrigin("qa", "https://api.bingo.bakaroo.com"))
        assertFalse(GatewayEnvironment.legacyProfileMatchesOrigin("unknown", "http://10.0.2.2:8080"))
        assertTrue(GatewayEnvironment.legacyProfileMatchesOrigin("development", "http://10.0.2.2:8080"))
        assertFalse(
            GatewayEnvironment.legacyProfileMatchesOrigin(
                "development",
                "https://api.test.bingo.bakaroo.com",
            ),
        )
        if (GatewayEnvironment.id == "prod") {
            assertTrue(GatewayEnvironment.persistedConfigurationMatches("production", null))
            assertFalse(
                GatewayEnvironment.persistedConfigurationMatches(
                    "production", null, "https://api.test.bingo.bakaroo.com",
                ),
            )
        }
    }

    @Test
    fun persistedLegacyEnvironmentNamesMapToTheirCanonicalBuildProfile() {
        val matchingLegacyNames = when (GatewayEnvironment.id) {
            "dev" -> listOf("local", "development")
            "qa" -> listOf("android-test", "test", "integration-test", "performance", "performance-test", "staging")
            "prod" -> listOf("production")
            else -> throw AssertionError("Unsupported gateway profile: ${GatewayEnvironment.id}")
        }

        matchingLegacyNames.forEach { legacyName ->
            assertTrue(
                "$legacyName should map to ${GatewayEnvironment.id}",
                GatewayEnvironment.persistedConfigurationMatches(
                    legacyName,
                    GatewayEnvironment.backendBaseUrl,
                ),
            )
        }
        assertFalse(
            GatewayEnvironment.persistedConfigurationMatches(
                if (GatewayEnvironment.id == "prod") "staging" else "production",
                GatewayEnvironment.backendBaseUrl,
            ),
        )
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
