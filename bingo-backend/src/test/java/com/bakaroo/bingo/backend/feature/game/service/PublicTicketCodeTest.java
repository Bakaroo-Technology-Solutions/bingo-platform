package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class PublicTicketCodeTest {

    @Test
    void generatesTwelveDigitPublicTicketCodes() {
        assertTrue(BingoGameService.generatePublicTicketCode().matches("[1-9]\\d{11}"));
    }

    @Test
    void retriesCandidatesWhenTheDatabaseReportsAReservationCollision() {
        TicketRepository repository = mock(TicketRepository.class);
        when(repository.reservePublicTicketCodeIfAvailable("123456789012")).thenReturn(0);
        when(repository.reservePublicTicketCodeIfAvailable("123456789013")).thenReturn(1);
        Iterator<String> candidates = List.of("123456789012", "123456789013").iterator();

        String result = BingoGameService.reservePublicTicketCode(repository, candidates::next);

        assertEquals("123456789013", result);
    }

    @Test
    void failsClearlyWhenNoPublicTicketCodeCanBeReserved() {
        TicketRepository repository = mock(TicketRepository.class);
        when(repository.reservePublicTicketCodeIfAvailable(Mockito.anyString())).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> BingoGameService.reservePublicTicketCode(
                repository, () -> "123456789012"));
    }
}
