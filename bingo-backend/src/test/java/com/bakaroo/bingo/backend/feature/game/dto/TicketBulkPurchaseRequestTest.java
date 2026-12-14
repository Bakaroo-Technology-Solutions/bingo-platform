package com.bakaroo.bingo.backend.feature.game.dto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

class TicketBulkPurchaseRequestTest {
    @Test
    void acceptsCountsAboveTenButRejectsNonPositiveCounts() {
        var validatorFactory = Validation.buildDefaultValidatorFactory();
        try {
            var validator = validatorFactory.getValidator();

            assertTrue(validator.validate(new TicketBulkPurchaseRequest(11)).isEmpty());
            assertFalse(validator.validate(new TicketBulkPurchaseRequest(0)).isEmpty());
        } finally {
            validatorFactory.close();
        }
    }
}
