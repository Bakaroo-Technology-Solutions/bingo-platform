package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicInteger;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class PublicTicketCodeTest {

    @Test
    void generatesTwelveDigitPublicTicketCodes() {
        assertTrue(BingoGameService.generatePublicTicketCode().matches("[1-9]\\d{11}"));
    }

    @Test
    void retriesOnlyPublicTicketCodeCollisions() {
        ConstraintViolationException duplicateCode = mock(ConstraintViolationException.class);
        when(duplicateCode.getConstraintName()).thenReturn("uk_bingo_tickets_code");
        AtomicInteger attempts = new AtomicInteger();

        String result = BingoGameService.retryPublicTicketCodeCollision(() -> {
            if (attempts.getAndIncrement() == 0) {
                throw new DataIntegrityViolationException("duplicate public ticket code", duplicateCode);
            }
            return "123456789012";
        });

        assertEquals("123456789012", result);
        assertEquals(2, attempts.get());
    }

    @Test
    void doesNotRetryOtherUniqueConstraintFailures() {
        ConstraintViolationException duplicateOperation = mock(ConstraintViolationException.class);
        when(duplicateOperation.getConstraintName()).thenReturn("uk_ticket_operation");
        AtomicInteger attempts = new AtomicInteger();

        assertThrows(DataIntegrityViolationException.class, () ->
                BingoGameService.retryPublicTicketCodeCollision(() -> {
                    attempts.incrementAndGet();
                    throw new DataIntegrityViolationException("duplicate operation", duplicateOperation);
                }));

        assertEquals(1, attempts.get());
    }
}
