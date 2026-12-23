package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaymentGatewayProviderSettingsServiceTest {
    @Test
    void preservesShortcodeAsAnExactIdentifierAndNormalizesOnlyAsciiCase() {
        assertEquals(List.of("127", "TELEBIRR"),
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(
                        List.of("127", "teleBIRR")));
    }

    @Test
    void rejectsPhoneFormattingCharactersAndDuplicateIdentifiers() {
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("+127")));
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("127-extra")));
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("telebirr", "TELEBIRR")));
    }
}
