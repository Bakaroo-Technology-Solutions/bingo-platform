package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PublicTicketCodeTest {

    @Test
    void generatesTwelveDigitPublicTicketCodes() {
        assertTrue(BingoGameService.generatePublicTicketCode().matches("[1-9]\\d{11}"));
    }
}
