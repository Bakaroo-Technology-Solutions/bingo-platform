package com.bakaroo.bingo.backend.feature.reporting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

class ReportExecutionServiceTest {
    private final ReportRegistry registry = new ReportRegistry(new com.bakaroo.bingo.backend.feature.reporting.registry
            .ReportingDefinitionsConfiguration());
    private final RecordingHandler handler = new RecordingHandler();
    private final TestingAuthenticationToken admin = new TestingAuthenticationToken(
            "admin", "ignored", "REPORT_VIEW", "GAME_SESSION_VIEW");
    private final ReportDefinition definition = new com.bakaroo.bingo.backend.feature.reporting.registry
            .ReportingDefinitionsConfiguration().reportDefinitions().stream()
            .filter(item -> item.id().equals("game-session-activity")).findFirst().orElseThrow();
    private final ReportExecutionService service = new ReportExecutionService(registry, List.of(handler), 1);

    @Test
    void rejectsUnknownFiltersBeforeExecutingHandler() {
        var request = request(Map.of("arbitraryColumn", "anything"), 20);

        assertThrows(BadRequestException.class, () -> service.execute(definition.id(), request, admin));
        assertEquals(null, handler.lastRequest);
    }

    @Test
    void rejectsOversizedPageAndInvalidSortColumn() {
        assertThrows(BadRequestException.class,
                () -> service.execute(definition.id(), request(Map.of(), 101), admin));
        var invalidSort = new ReportExecutionRequest(Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"), "scheduledStartAt", "UTC", Map.of(), 0, 20,
                "untrustedSql", "ASC", null);
        assertThrows(BadRequestException.class, () -> service.execute(definition.id(), invalidSort, admin));
    }

    @Test
    void rejectsUnsupportedTimezoneAndExcessiveDateRange() {
        var invalidTimezone = new ReportExecutionRequest(Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"), "scheduledStartAt", "Not/A_Zone", Map.of(),
                0, 20, null, null, null);
        assertThrows(BadRequestException.class, () -> service.execute(definition.id(), invalidTimezone, admin));
        var excessiveRange = new ReportExecutionRequest(Instant.parse("2025-01-01T00:00:00Z"),
                Instant.parse("2026-02-01T00:00:00Z"), "scheduledStartAt", "UTC", Map.of(),
                0, 20, null, null, null);
        assertThrows(BadRequestException.class, () -> service.execute(definition.id(), excessiveRange, admin));
    }

    @Test
    void executesAuthorizedHandlerAndPreservesNullProjectionValues() {
        HashMap<String, Object> row = new HashMap<>();
        row.put("roomName", null);
        handler.result = new ReportHandler.ReportPage(List.of(row), 1, Map.of("rowCount", 1));

        var response = service.execute(definition.id(), request(Map.of("state", "STARTED"), 20), admin);

        assertEquals(1, response.totalRows());
        assertEquals(1, response.rows().size());
        assertEquals(null, response.rows().getFirst().get("roomName"));
        assertEquals("UTC", response.reportingTimezone());
    }

    @Test
    void exportExecutionCollectsEveryPageWithinTheBoundedResult() {
        ReportHandler paged = new ReportHandler() {
            @Override
            public String reportId() {
                return "game-session-activity";
            }

            @Override
            public ReportPage execute(ReportExecutionRequest request) {
                return new ReportPage(List.of(Map.of("id", request.page())), 3, Map.of("rowCount", 3));
            }
        };
        var allRowsService = new ReportExecutionService(registry, List.of(paged), 1);

        var response = allRowsService.executeAll(definition.id(), request(Map.of(), 1), admin);

        assertEquals(3, response.totalRows());
        assertEquals(List.of(Map.of("id", 0), Map.of("id", 1), Map.of("id", 2)), response.rows());
    }

    @Test
    void exportRejectsResultsAboveTheConfiguredSafetyLimit() {
        handler.result = new ReportHandler.ReportPage(List.of(), 100_001, Map.of("rowCount", 100_001));

        assertThrows(BadRequestException.class,
                () -> service.executeAll(definition.id(), request(Map.of(), 100), admin));
    }

    private static final class RecordingHandler implements ReportHandler {
        private ReportExecutionRequest lastRequest;
        private ReportPage result = new ReportPage(List.of(), 0, Map.of("rowCount", 0));

        @Override
        public String reportId() {
            return "game-session-activity";
        }

        @Override
        public ReportPage execute(ReportExecutionRequest request) {
            lastRequest = request;
            return result;
        }
    }

    private static ReportExecutionRequest request(Map<String, String> filters, int pageSize) {
        return new ReportExecutionRequest(Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"), "scheduledStartAt", "UTC", filters,
                0, pageSize, "scheduledStartAt", "DESC", null);
    }
}
