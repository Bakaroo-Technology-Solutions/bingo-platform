package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MaskedPhoneNumberTest {

    @Test
    void parsesVisibleComponentsAndOnlyReportsConsistencyForMatchingVisibleDigits() {
        MaskedPhoneNumber masked = MaskedPhoneNumber.parse("2519 **** 2426").orElseThrow();

        assertEquals("2519", masked.visiblePrefix());
        assertEquals("****", masked.maskedPortion());
        assertEquals("2426", masked.visibleSuffix());
        assertEquals("2519****2426", masked.canonical());
        assertTrue(masked.isConsistentWith("251912342426"));
        assertFalse(masked.isConsistentWith("251912342427"));
    }

    @Test
    void returnsDistinctResultsWithoutReconstructingHiddenDigits() {
        assertEquals(PayerPhoneValidationResult.MASKED_NUMBER_CONSISTENT,
                MaskedPhoneNumber.validate("2519****2426", "251912342426"));
        assertEquals(PayerPhoneValidationResult.NUMBER_MISMATCH,
                MaskedPhoneNumber.validate("2519****2426", "251912342427"));
        assertEquals(PayerPhoneValidationResult.NUMBER_UNAVAILABLE,
                MaskedPhoneNumber.validate(null, "251912342426"));
        assertEquals(PayerPhoneValidationResult.NUMBER_UNAVAILABLE,
                MaskedPhoneNumber.validate("2519****2426", null));
        assertEquals(PayerPhoneValidationResult.INVALID_MASKED_NUMBER,
                MaskedPhoneNumber.validate("2519****", "251912342426"));
    }
}
