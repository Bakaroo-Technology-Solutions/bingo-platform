package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class BatchManagementExceptionHandlerTest {

    private final BatchManagementExceptionHandler handler = new BatchManagementExceptionHandler();

    @Test
    void returnsStructuredBatchError() {
        var response = handler.handleBatchManagement(
                new BatchManagementException(HttpStatus.CONFLICT, "DUPLICATE", "Already processed"));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("DUPLICATE", body(response).get("code"));
        assertEquals(409, body(response).get("status"));
        assertTrue(body(response).containsKey("timestamp"));
    }

    @Test
    void mapsIllegalArgumentsToBadRequest() {
        var response = handler.handleIllegalArgument(new IllegalArgumentException("Invalid job"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("INVALID_BATCH_REQUEST", body(response).get("code"));
        assertEquals("Invalid job", body(response).get("message"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> body(org.springframework.http.ResponseEntity<Map<String, Object>> response) {
        return response.getBody();
    }
}
