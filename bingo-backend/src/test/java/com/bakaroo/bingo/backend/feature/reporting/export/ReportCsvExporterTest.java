package com.bakaroo.bingo.backend.feature.reporting.export;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportColumnDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDataType;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportCategory;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReportCsvExporterTest {
    @Test
    void neutralizesFormulaCellsAndQuotesCsvValues() {
        var definition = new ReportDefinition("example", "Example", "Example report", ReportCategory.GAMES,
                List.of(new ReportColumnDefinition("value", "Value", ReportDataType.STRING, null, false, null)),
                List.of(), Set.of(), List.of(), Set.of(), Set.of(), Set.of(), Set.of("CSV"), Set.of("ADMIN"),
                Set.of(), null, null, true, 366, 100, Duration.ofSeconds(30));
        HashMap<String, Object> row = new HashMap<>();
        row.put("value", "=1+1,\"attack\"");
        var response = new ReportExecutionResponse("example", Instant.now(), "UTC", 0, 1, 1, 4,
                Map.of(), List.of(row));

        String csv = new String(new ReportCsvExporter().export(definition, response), java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(csv.contains("'=1+1,\"\"attack\"\""));
    }

    @Test
    void neutralizesFormulaAfterEmbeddedNewline() {
        var definition = new ReportDefinition("example", "Example", "Example report", ReportCategory.GAMES,
                List.of(new ReportColumnDefinition("value", "Value", ReportDataType.STRING, null, false, null)),
                List.of(), Set.of(), List.of(), Set.of(), Set.of(), Set.of(), Set.of("CSV"), Set.of("ADMIN"),
                Set.of(), null, null, true, 366, 100, Duration.ofSeconds(30));
        var response = new ReportExecutionResponse("example", Instant.now(), "UTC", 0, 1, 1, 4,
                Map.of(), List.of(Map.of("value", "safe\n=1+1")));
        String csv = new String(new ReportCsvExporter().export(definition, response), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("\"'safe\n=1+1\"") || csv.contains("\"'safe\r\n=1+1\""));
    }

    @Test
    void redactsColumnsMarkedSensitiveInEveryCsvExport() {
        var definition = new ReportDefinition("example", "Example", "Example report", ReportCategory.PLAYERS,
                List.of(new ReportColumnDefinition("playerId", "Player ID", ReportDataType.INTEGER, null, true, null)),
                List.of(), Set.of(), List.of(), Set.of(), Set.of(), Set.of(), Set.of("CSV"), Set.of("ADMIN"),
                Set.of("playerId"), null, null, true, 366, 100, Duration.ofSeconds(30));
        var response = new ReportExecutionResponse("example", Instant.now(), "UTC", 0, 1, 1, 4,
                Map.of(), List.of(Map.of("playerId", 42)));

        String csv = new String(new ReportCsvExporter().export(definition, response), java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(csv.contains("[REDACTED]"));
        assertFalse(csv.contains("42"));
    }

    @Test
    void includesReportPeriodTimezoneAndSummaryInExportMetadata() {
        var definition = new ReportDefinition("example", "Example", "Example report", ReportCategory.GAMES,
                List.of(new ReportColumnDefinition("value", "Value", ReportDataType.DECIMAL, null, false, null)),
                List.of(), Set.of(), List.of(), Set.of(), Set.of(), Set.of(), Set.of("CSV"), Set.of("ADMIN"),
                Set.of(), null, null, true, 366, 100, Duration.ofSeconds(30));
        var from=Instant.parse("2026-02-01T00:00:00Z");
        var to=Instant.parse("2026-02-02T00:00:00Z");
        var request=new ReportExecutionRequest(from,to,null,"Africa/Addis_Ababa",Map.of("status","PENDING"),0,10,null,null,null);
        var response=new ReportExecutionResponse("example",Instant.parse("2026-02-02T00:01:00Z"),"Africa/Addis_Ababa",0,10,1,2,
                Map.of("total","123.45"),List.of(Map.of("value",new java.math.BigDecimal("123.45"))));
        String csv=new String(new ReportCsvExporter().export(definition,response,request),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(csv.contains("\"Report name\",\"Example\""));
        assertTrue(csv.contains("\"Reporting timezone\",\"Africa/Addis_Ababa\""));
        assertTrue(csv.contains("\"Summary: total\",\"123.45\""));
        assertTrue(csv.contains("\"Value\""));
    }
}
