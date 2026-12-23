package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationResponse;
import java.time.Instant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentGatewayCredentialDtoTest {

    @Test
    void enrollmentTokensAndDevicePublicKeysAreRedactedFromRequestAndResponseStrings() {
        String enrollmentToken = "synthetic-enrollment-token";
        String publicKey = "synthetic-public-key";
        PaymentGatewayEnrollmentRequest request = new PaymentGatewayEnrollmentRequest(
                enrollmentToken, "Synthetic device", "0.1.0", publicKey);
        PaymentGatewayInvitationResponse response = new PaymentGatewayInvitationResponse(
                "synthetic-invitation", enrollmentToken, "TELEBIRR", 42L, Instant.EPOCH,
                "Synthetic device", null, true);

        assertFalse(request.toString().contains(enrollmentToken));
        assertFalse(request.toString().contains(publicKey));
        assertFalse(response.toString().contains(enrollmentToken));
        assertTrue(request.toString().contains("[REDACTED]"));
        assertTrue(response.toString().contains("[REDACTED]"));
    }
}
