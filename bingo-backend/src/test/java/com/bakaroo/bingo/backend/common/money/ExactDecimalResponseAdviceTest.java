package com.bakaroo.bingo.backend.common.money;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.core.ResolvableType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.http.MockHttpOutputMessage;
import tools.jackson.databind.json.JsonMapper;

class ExactDecimalResponseAdviceTest {

    private final ObjectMapper requestMapper = new ObjectMapper();
    private final tools.jackson.databind.ObjectMapper responseMapper = JsonMapper.builder().build();
    private final ExactDecimalResponseAdvice advice = new ExactDecimalResponseAdvice(responseMapper);

    @Test
    void preservesLegacyNumbersAndAddsExactDecimalStringsRecursively() throws Exception {
        Object transformed = transform(new WalletResponse(
                new BigDecimal("99999999999999999.99"),
                new BigDecimal("0.01"),
                List.of(new Transaction(new BigDecimal("125.10"))),
                Map.of("BINGO", new BigDecimal("9007199254740993.01"))));
        assertTrue(transformed instanceof tools.jackson.databind.JsonNode);
        String responseJson = responseMapper.writeValueAsString(transformed);
        assertTrue(responseJson.contains("\"availableBalance\":99999999999999999.99"));
        JsonNode response = requestMapper.readTree(responseJson);

        assertTrue(response.get("availableBalance").isNumber());
        assertEquals("99999999999999999.99", response.get("availableBalanceExact").asText());
        assertEquals("0.01", response.get("promotionalBalanceExact").asText());
        assertEquals("125.10", response.get("transactions").get(0).get("amountExact").asText());
        assertEquals("9007199254740993.01",
                response.get("winningPrizeAmountsExact").get("BINGO").asText());
    }

    @Test
    void serializesTransformedListsWithTheJackson3MvcConverter() throws Exception {
        Object transformed = transform(List.of(
                new RoomResponse("Friends", new BigDecimal("10.00")),
                new RoomResponse("Public", new BigDecimal("0.25"))));
        MockHttpOutputMessage output = new MockHttpOutputMessage();
        JacksonJsonHttpMessageConverter converter = new JacksonJsonHttpMessageConverter(
                (tools.jackson.databind.json.JsonMapper) responseMapper);

        converter.write(
                transformed,
                ResolvableType.forClassWithGenerics(List.class, RoomResponse.class),
                MediaType.APPLICATION_JSON,
                output,
                Map.of());

        JsonNode response = requestMapper.readTree(output.getBodyAsBytes());
        assertEquals(2, response.size());
        assertEquals("10.00", response.get(0).get("ticketPriceExact").asText());
        assertEquals("0.25", response.get(1).get("ticketPriceExact").asText());
    }

    @Test
    void doesNotAddExactFieldForEmptyDecimalMaps() throws Exception {
        Object transformed = transform(new WalletResponse(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(),
                Map.of()));
        String responseJson = responseMapper.writeValueAsString(transformed);
        JsonNode response = requestMapper.readTree(responseJson);

        assertFalse(response.has("winningPrizeAmountsExact"));
    }

    @Test
    void acceptsExactDecimalStringsOnExistingBigDecimalRequestFields() throws Exception {
        AmountRequest request = requestMapper.readValue("{\"amount\":\"0.01\"}", AmountRequest.class);

        assertEquals(new BigDecimal("0.01"), request.amount());
    }

    private Object transform(Object body) {
        return advice.beforeBodyWrite(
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

    private record RoomResponse(String name, BigDecimal ticketPrice) {
    }

    private record AmountRequest(BigDecimal amount) {
    }
}
