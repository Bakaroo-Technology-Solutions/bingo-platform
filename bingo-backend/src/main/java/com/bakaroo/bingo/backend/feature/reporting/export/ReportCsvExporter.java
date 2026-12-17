package com.bakaroo.bingo.backend.feature.reporting.export;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportColumnDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ReportCsvExporter {
    public byte[] export(ReportDefinition definition, ReportExecutionResponse response, ReportExecutionRequest request) {
        StringBuilder csv = new StringBuilder();
        appendRow(csv,List.of("Report name",definition.name()));
        appendRow(csv,List.of("Description",definition.description()));
        appendRow(csv,List.of("Reporting period from",request.from().toString()));
        appendRow(csv,List.of("Reporting period to (exclusive)",request.to().toString()));
        appendRow(csv,List.of("Reporting timezone",response.reportingTimezone()));
        appendRow(csv,List.of("Generated at",response.generatedAt().toString()));
        appendRow(csv,List.of("Data as of",response.generatedAt().toString()));
        if(request.groupBy()!=null && !request.groupBy().isBlank()) appendRow(csv,List.of("Grouped by",request.groupBy()));
        String currencies=definition.columns().stream().filter(c->c.key().equalsIgnoreCase("currency"))
                .flatMap(c->response.rows().stream().map(row->row.get(c.key()))).filter(java.util.Objects::nonNull)
                .map(String::valueOf).distinct().sorted().collect(java.util.stream.Collectors.joining(", "));
        if(!currencies.isBlank()) appendRow(csv,List.of("Currency",currencies));
        if(request.filters()!=null) request.filters().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry->appendRow(csv,List.of("Filter: "+entry.getKey(),entry.getValue())));
        response.summary().forEach((key,value)->appendRow(csv,List.of("Summary: "+key,String.valueOf(value))));
        csv.append("\r\n");
        appendTable(csv,definition,response);
        return csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    public byte[] export(ReportDefinition definition, ReportExecutionResponse response) {
        StringBuilder csv = new StringBuilder();
        appendTable(csv,definition,response);
        return csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private void appendTable(StringBuilder csv, ReportDefinition definition, ReportExecutionResponse response) {
        List<ReportColumnDefinition> columns = definition.columns();
        appendRow(csv, columns.stream().map(ReportColumnDefinition::label).toList());
        for (var row : response.rows()) {
            appendRow(csv, columns.stream().map(column -> {
                if (column.sensitive()) return "[REDACTED]";
                Object value = row.get(column.key());
                return value == null ? "" : String.valueOf(value);
            }).toList());
        }
    }

    private void appendRow(StringBuilder csv, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) csv.append(',');
            String value = values.get(i);
            String formulaCheck = value.replaceAll("^[\\s\\u0000-\\u001f]+", "");
            if (!formulaCheck.isEmpty() && "=+-@".indexOf(formulaCheck.charAt(0)) >= 0) value = "'" + value;
            else if (value.matches("(?s).*\\n[\\t ]*[=+@-].*")) value = "'" + value;
            csv.append('"').append(value.replace("\"", "\"\"")).append('"');
        }
        csv.append("\r\n");
    }
}
