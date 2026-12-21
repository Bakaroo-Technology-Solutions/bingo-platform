package com.bakaroo.bingogateway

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
}
