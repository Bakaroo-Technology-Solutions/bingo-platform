package com.bakaroo.bingo.batch.management;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class BatchManagementExceptionHandler {

    @ExceptionHandler(BatchManagementException.class)
    ResponseEntity<Map<String, Object>> handleBatchManagement(BatchManagementException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of(
                "timestamp", Instant.now(),
                "status", exception.status().value(),
                "code", exception.code(),
                "message", exception.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of(
                "timestamp", Instant.now(),
                "status", 400,
                "code", "INVALID_BATCH_REQUEST",
                "message", exception.getMessage()));
    }
}
