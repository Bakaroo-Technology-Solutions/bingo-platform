package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.TooManyRequestsException;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionResponse;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import java.time.Instant;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportExecutionService {
    private static final int MAX_EXPORT_ROWS = 100_000;
    private final ReportRegistry registry;
    private final Map<String, ReportHandler> handlers;
    private final Semaphore executionSlots;

    public ReportExecutionService(
            ReportRegistry registry,
            List<ReportHandler> handlers,
            @Value("${app.reporting.max-concurrent-executions:8}") int maxConcurrentExecutions) {
        if (maxConcurrentExecutions < 1) {
            throw new IllegalArgumentException("app.reporting.max-concurrent-executions must be positive");
        }
        this.registry = registry;
        this.handlers = handlers.stream().collect(Collectors.toUnmodifiableMap(
                ReportHandler::reportId,
                Function.identity(),
                (first, duplicate) -> {
                    throw new IllegalStateException("Duplicate handler for report: " + first.reportId());
                }));
        this.executionSlots = new Semaphore(maxConcurrentExecutions);
    }

    @Transactional(readOnly = true, timeout = 30)
    public ReportExecutionResponse execute(
            String reportId, ReportExecutionRequest request, Authentication authentication) {
        return executeInternal(reportId, request, authentication, false);
    }

    @Transactional(readOnly = true, timeout = 30)
    public ReportExecutionResponse executeAll(
            String reportId, ReportExecutionRequest request, Authentication authentication) {
        return executeInternal(reportId, request, authentication, true);
    }

    private ReportExecutionResponse executeInternal(
            String reportId, ReportExecutionRequest request, Authentication authentication, boolean allRows) {
        ReportDefinition definition = registry.getVisible(reportId, authentication);
        ReportHandler handler = handlers.get(reportId);
        if (!definition.executable() || handler == null) {
            throw new ConflictException("REPORT_EXECUTION_NOT_AVAILABLE",
                    "This report is still provided by its existing endpoint and is not available through the reporting executor");
        }
        validateRequest(definition, request);
        if (!executionSlots.tryAcquire()) {
            throw new TooManyRequestsException("REPORT_CAPACITY_REACHED", "Reporting capacity is temporarily full");
        }
        long started = System.nanoTime();
        try {
            ReportExecutionRequest firstPageRequest = allRows ? withPage(request, 0) : request;
            ReportHandler.ReportPage page = handler.execute(firstPageRequest);
            List<Map<String, Object>> rows = new java.util.ArrayList<>(page.rows());
            if (allRows) {
                if (page.totalRows() > MAX_EXPORT_ROWS) {
                    throw new BadRequestException("REPORT_EXPORT_TOO_LARGE",
                            "The report exceeds the 100000 row export limit; narrow the date range or add a filter");
                }
                int size = request.pageSize() == null ? 50 : request.pageSize();
                int pages = (int) ((page.totalRows() + size - 1) / size);
                for (int index = 1; index < pages; index++) {
                    ReportHandler.ReportPage next = handler.execute(withPage(request, index));
                    if (next.totalRows() != page.totalRows()) {
                        throw new ConflictException("REPORT_RESULT_CHANGED",
                                "The report result changed during export; run the export again");
                    }
                    rows.addAll(next.rows());
                }
            }
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            Instant generatedAt = Instant.now();
            return new ReportExecutionResponse(
                    reportId,
                    generatedAt,
                    request.timezone() == null || request.timezone().isBlank() ? "UTC" : request.timezone(),
                    request.page() == null ? 0 : request.page(),
                    request.pageSize() == null ? 50 : request.pageSize(),
                    page.totalRows(),
                    elapsedMillis,
                    page.summary(),
                    rows);
        } finally {
            executionSlots.release();
        }
    }

    private static ReportExecutionRequest withPage(ReportExecutionRequest request, int page) {
        return new ReportExecutionRequest(request.from(), request.to(), request.dateField(), request.timezone(),
                request.filters(), page, request.pageSize(), request.sortBy(), request.sortDirection(), request.groupBy());
    }

    public void validateRequest(ReportDefinition definition, ReportExecutionRequest request) {
        if (request == null) throw new BadRequestException("INVALID_REPORT_CONFIGURATION", "Report configuration is required");
        ReportRangeValidator.validate(request.from(), request.to());
        if (request.to().isAfter(request.from().plusSeconds(definition.maximumPeriodDays() * 24L * 60 * 60))) {
            throw new BadRequestException("REPORT_RANGE_TOO_LARGE", "Report range exceeds the configured maximum");
        }
        String dateField = request.dateField();
        if (dateField != null && !definition.supportedDateFields().contains(dateField)) {
            throw new BadRequestException("INVALID_REPORT_DATE_FIELD", "Unsupported report date field");
        }
        try {
            ZoneId.of(request.timezone() == null || request.timezone().isBlank() ? "UTC" : request.timezone());
        } catch (DateTimeException exception) {
            throw new BadRequestException("INVALID_REPORT_TIMEZONE", "Unsupported reporting timezone");
        }
        Set<String> allowedFilters = definition.filters().stream()
                .map(filter -> filter.key()).collect(Collectors.toUnmodifiableSet());
        if (!allowedFilters.containsAll(request.filters().keySet())) {
            throw new BadRequestException("INVALID_REPORT_FILTER", "One or more report filters are not supported");
        }
        request.filters().forEach((key, value) -> {
            if (value == null || value.length() > 200) {
                throw new BadRequestException("INVALID_REPORT_FILTER", "Report filter value is invalid");
            }
            definition.filters().stream().filter(filter -> filter.key().equals(key)).findFirst()
                    .filter(filter -> !filter.allowedValues().isEmpty() && !filter.allowedValues().contains(value))
                    .ifPresent(filter -> {
                        throw new BadRequestException("INVALID_REPORT_FILTER", "Unsupported value for report filter");
                    });
        });
        int page = request.page() == null ? 0 : request.page();
        int size = request.pageSize() == null ? 50 : request.pageSize();
        if (page < 0 || size < 1 || size > definition.maximumPageSize()) {
            throw new BadRequestException("INVALID_REPORT_PAGE", "Report page or page size is outside the allowed range");
        }
        if (request.sortBy() != null && !request.sortBy().isBlank()
                && !definition.sortableColumns().contains(request.sortBy())) {
            throw new BadRequestException("INVALID_REPORT_SORT", "Unsupported report sort column");
        }
        if (request.sortDirection() != null && !Set.of("ASC", "DESC").contains(request.sortDirection().toUpperCase())) {
            throw new BadRequestException("INVALID_REPORT_SORT", "Sort direction must be ASC or DESC");
        }
        if (request.groupBy() != null && !definition.groupableColumns().contains(request.groupBy())) {
            throw new BadRequestException("INVALID_REPORT_GROUPING", "Unsupported report grouping");
        }
    }
}
