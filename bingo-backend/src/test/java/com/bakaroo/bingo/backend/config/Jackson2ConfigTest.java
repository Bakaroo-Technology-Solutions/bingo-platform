package com.bakaroo.bingo.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Jackson2ConfigTest {
    @Test
    void serializesBigDecimalAsAnUnquotedJsonNumberWithoutRoundingItsDigits() throws Exception {
        ObjectMapper mapper = new Jackson2Config().objectMapper();

        assertEquals("{\"amount\":99999999999999999.99}",
                mapper.writeValueAsString(Map.of("amount", new BigDecimal("99999999999999999.99"))));
    }
}
