package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.List;
import org.junit.jupiter.api.Test;

class TelebirrValidationVectorsTest {
    private final EthiopianPhoneNormalizer phones = new EthiopianPhoneNormalizer();

    @Test
    void sharedPg09ValidationVectorsMatchBackendRules() throws Exception {
        for (String line : Files.readAllLines(fixture())) {
            if (line.isBlank() || line.startsWith("#")) continue;
            List<String> parts = List.of(line.split("\\|", -1));
            String type = parts.get(0), input = parts.get(1), expected = parts.get(2), result = parts.get(3);
            switch (type) {
                case "PHONE" -> {
                    if ("INVALID".equals(result)) {
                        assertThrows(RuntimeException.class, () -> phones.normalize(input), line);
                    } else assertEquals(expected, phones.normalize(input), line);
                }
                case "MASK" -> assertEquals(PayerPhoneValidationResult.valueOf(result),
                        MaskedPhoneNumber.validate(input.isEmpty() ? null : input, expected), line);
                case "REFERENCE" -> assertEquals(expected, TelebirrReferenceNormalizer.canonicalize(input), line);
                case "AMOUNT" -> {
                    if ("INVALID".equals(result)) {
                        assertThrows(RuntimeException.class, () -> parseAmount(input), line);
                    } else assertEquals(new BigDecimal(expected), parseAmount(input), line);
                }
                case "TIME" -> {
                    var parsed = java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm:ss")
                            .withResolverStyle(ResolverStyle.STRICT);
                    if ("INVALID".equals(result)) {
                        assertThrows(RuntimeException.class, () -> LocalDateTime.parse(input, parsed), line);
                    } else assertEquals(expected, LocalDateTime.parse(input, parsed)
                            .atZone(ZoneId.of("Africa/Addis_Ababa")).toInstant().toString(), line);
                }
                default -> throw new AssertionError("Unknown validation vector: " + type);
            }
        }
    }

    private static BigDecimal parseAmount(String input) {
        if (!input.matches("(?:[0-9]+|[1-9][0-9]{0,2}(?:,[0-9]{3})+)(?:\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("Invalid provider amount syntax");
        }
        BigDecimal amount = MoneyValues.requireMoneyPrecision(new BigDecimal(input.replace(",", "")));
        if (amount.signum() <= 0) throw new IllegalArgumentException("Amount must be positive");
        return amount;
    }

    private static Path fixture() throws Exception {
        Path current = Path.of("").toAbsolutePath();
        for (int depth = 0; depth < 5 && current != null; depth++, current = current.getParent()) {
            Path candidate = current.resolve("test-fixtures/telebirr/pg-09-validation-vectors.tsv");
            if (Files.exists(candidate)) return candidate;
        }
        throw new IllegalStateException("Shared Telebirr validation vectors were not found");
    }
}
