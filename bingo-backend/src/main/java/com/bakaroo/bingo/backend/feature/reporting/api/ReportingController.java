package com.bakaroo.bingo.backend.feature.reporting.api;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportCsvExporter;
import com.bakaroo.bingo.backend.feature.reporting.export.ReportDocumentExporter;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportCategory;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportDefinition;
import com.bakaroo.bingo.backend.feature.reporting.model.ReportFilterDefinition;
import com.bakaroo.bingo.backend.feature.reporting.registry.ReportRegistry;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportExecutionService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;
import java.util.TreeSet;

@RestController
@RequestMapping("/api/v1/admin/reporting")
@PreAuthorize("denyAll()")
public class ReportingController {
    private final ReportRegistry registry;
    private final ReportExecutionService executionService;
    private final ReportCsvExporter csvExporter;
    private final ReportDocumentExporter documentExporter;
    private final AuditLogService audit;

    public ReportingController(ReportRegistry registry, ReportExecutionService executionService,
            ReportCsvExporter csvExporter, ReportDocumentExporter documentExporter, AuditLogService audit) {
        this.registry = registry;
        this.executionService = executionService;
        this.csvExporter = csvExporter;
        this.documentExporter=documentExporter;
        this.audit = audit;
    }

    @GetMapping("/categories")
    @PreAuthorize("hasAnyAuthority('REPORT_VIEW', 'REPORT_SCHEDULE_MANAGE')")
    public List<ReportCategory> categories(Authentication authentication) {
        return registry.categoriesVisibleTo(authentication);
    }

    @GetMapping("/reports")
    @PreAuthorize("hasAnyAuthority('REPORT_VIEW', 'REPORT_SCHEDULE_MANAGE')")
    public List<ReportDefinition> catalog(Authentication authentication) {
        return registry.visibleTo(authentication);
    }

    @GetMapping("/reports/{reportId}")
    @PreAuthorize("hasAnyAuthority('REPORT_VIEW', 'REPORT_SCHEDULE_MANAGE')")
    public ReportDefinition metadata(@PathVariable String reportId, Authentication authentication) {
        return registry.getVisible(reportId, authentication);
    }

    @GetMapping("/reports/{reportId}/filters")
    @PreAuthorize("hasAnyAuthority('REPORT_VIEW', 'REPORT_SCHEDULE_MANAGE')")
    public List<ReportFilterDefinition> filters(@PathVariable String reportId, Authentication authentication) {
        return registry.getVisible(reportId, authentication).filters();
    }

    @PostMapping("/reports/{reportId}/execute")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ReportExecutionResponse execute(@PathVariable String reportId,
            @Valid @RequestBody ReportExecutionRequest request, Authentication authentication) {
        ReportExecutionResponse result = executionService.execute(reportId, request, authentication);
        recordReportAccess(authentication, "REPORT_EXECUTED", result, request, null);
        return result;
    }

    @PostMapping(value = "/reports/{reportId}/export")
    @PreAuthorize("hasAuthority('REPORT_EXPORT')")
    public ResponseEntity<byte[]> export(@PathVariable String reportId,@RequestParam(defaultValue="CSV") String format,
            @Valid @RequestBody ReportExecutionRequest request, Authentication authentication) {
        ReportDefinition definition = registry.getVisible(reportId, authentication);
        String selectedFormat=format.toUpperCase(java.util.Locale.ROOT);
        if (!definition.exportFormats().contains(selectedFormat)) {
            throw new NotFoundException("REPORT_EXPORT_NOT_FOUND", "This export format is not available for this report");
        }
        ReportExecutionResponse result = executionService.executeAll(reportId, request, authentication);
        ReportDocumentExporter.Exported export=documentExporter.export(selectedFormat,definition,result,request,csvExporter);
        byte[] body = export.bytes();
        recordReportAccess(authentication, "REPORT_EXPORTED", result, request, selectedFormat);
        ContentDisposition disposition=(selectedFormat.equals("PRINT")?ContentDisposition.inline():ContentDisposition.attachment())
                .filename(reportId+"."+export.extension()).build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(export.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentLength(body.length)
                .body(body);
    }

    private void recordReportAccess(Authentication authentication, String action,
            ReportExecutionResponse result, ReportExecutionRequest request, String exportFormat) {
        Object principal = authentication == null ? null : authentication.getPrincipal();
        User actor = principal instanceof BingoUserPrincipal userPrincipal ? userPrincipal.getUser() : null;
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        metadata.put("reportId", result.reportId());
        metadata.put("from", request.from());
        metadata.put("to", request.to());
        metadata.put("filterNames", new TreeSet<>(request.filters().keySet()));
        metadata.put("rowCount", result.rows().size());
        if (exportFormat != null) metadata.put("format", exportFormat);
        audit.record(actor, action, "REPORT", null, null, null, metadata);
    }
}
