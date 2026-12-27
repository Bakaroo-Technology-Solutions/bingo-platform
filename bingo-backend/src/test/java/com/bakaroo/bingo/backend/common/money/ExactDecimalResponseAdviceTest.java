package com.bakaroo.bingo.backend.common.money;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class ExactDecimalResponseAdviceTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ExactDecimalResponseAdvice advice = new ExactDecimalResponseAdvice(mapper);

    @Test
    void preservesLegacyNumbersAndAddsExactDecimalStringsRecursively() {
        JsonNode response = transform(new WalletResponse(
                new BigDecimal("99999999999999999.99"),
                new BigDecimal("0.01"),
                List.of(new Transaction(new BigDecimal("125.10"))),
                Map.of("BINGO", new BigDecimal("9007199254740993.01"))));

        assertTrue(response.get("availableBalance").isNumber());
        assertEquals("99999999999999999.99", response.get("availableBalanceExact").asText());
        assertEquals("0.01", response.get("promotionalBalanceExact").asText());
        assertEquals("125.10", response.get("transactions").get(0).get("amountExact").asText());
        assertEquals("9007199254740993.01",
                response.get("winningPrizeAmountsExact").get("BINGO").asText());
    }

    @Test
    void acceptsExactDecimalStringsOnExistingBigDecimalRequestFields() throws Exception {
        AmountRequest request = mapper.readValue("{\"amount\":\"0.01\"}", AmountRequest.class);

        assertEquals(new BigDecimal("0.01"), request.amount());
    }

    private JsonNode transform(Object body) {
        return (JsonNode) advice.beforeBodyWrite(
                body,
                null,
                MediaType.APPLICATION_JSON,
                null,
                null,
                null);
    }

    private record WalletResponse(
            BigDecimal availableBalance,
            BigDecimal promotionalBalance,
            List<Transaction> transactions,
            Map<String, BigDecimal> winningPrizeAmounts) {
    }

    private record Transaction(BigDecimal amount) {
    }

    private record AmountRequest(BigDecimal amount) {
    }
}
