package com.bakaroo.bingogateway

import com.bakaroo.bingogateway.sync.GatewayHttpException
import java.io.IOException
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentErrorMessageTest {
    @Test
    fun invitationErrorCodeIsNeverShownAsTheStatusMessage() {
        val message = gatewayMessageForDisplay("GATEWAY_INVITATION_INVALID")

        assertTrue(message.contains("invitation"))
        assertTrue(message.contains("ask an Admin"))
        assertTrue(!message.contains("GATEWAY_INVITATION_INVALID"))
    }

    @Test
    fun invalidInvitationExplainsAdminRecovery() {
        val message = enrollmentFailureMessage(
            GatewayHttpException(409, "GATEWAY_INVITATION_INVALID"),
        )

        assertTrue(message.contains("expired"))
        assertTrue(message.contains("ask an Admin"))
    }

    @Test
    fun networkFailureExplainsRetryAndPreservedEnrollment() {
        val message = enrollmentFailureMessage(IOException("connection timed out"))

        assertTrue(message.contains("internet connection"))
        assertTrue(message.contains("same saved invitation"))
        assertTrue(message.contains("Do not reset"))
    }

    @Test
    fun serverFailureWarnsThatRegistrationMayHaveCompleted() {
        val message = enrollmentFailureMessage(
            GatewayHttpException(503, "GATEWAY_HTTP_503"),
        )

        assertTrue(message.contains("may have completed registration"))
        assertTrue(message.contains("before resetting"))
    }
}
