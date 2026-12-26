package com.bakaroo.bingo.backend.feature.reporting.api;

import com.bakaroo.bingo.backend.feature.reporting.service.ReportManagementService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;

@RestController
@RequestMapping("/api/v1/admin/reporting")
@PreAuthorize("denyAll()")
public class ReportManagementController {
    private final ReportManagementService service;
    private final AuditLogService audit;
    public ReportManagementController(ReportManagementService service,AuditLogService audit) { this.service = service; this.audit=audit; }

    @GetMapping("/saved-configurations")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public List<SavedReportResponse> saved(Authentication auth) { return service.savedReports(auth); }
    @PostMapping("/saved-configurations")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public SavedReportResponse createSaved(@Valid @RequestBody SavedReportRequest request, Authentication auth) { return service.save(null,request,auth); }
    @PutMapping("/saved-configurations/{id}")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public SavedReportResponse updateSaved(@PathVariable String id,@Valid @RequestBody SavedReportRequest request,Authentication auth) { return service.save(id,request,auth); }
    @DeleteMapping("/saved-configurations/{id}")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public ResponseEntity<Void> deleteSaved(@PathVariable String id,Authentication auth) { service.deleteSaved(id,auth); return ResponseEntity.noContent().build(); }
    @PostMapping("/saved-configurations/{id}/duplicate")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public SavedReportResponse duplicate(@PathVariable String id,Authentication auth) { return service.duplicateSaved(id,auth); }
    @PostMapping("/saved-configurations/{id}/execute")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ReportExecutionResponse executeSaved(@PathVariable String id,Authentication auth) {
        SavedReportResponse saved=service.savedConfiguration(id,auth);
        ReportExecutionResponse result=service.executeSaved(id,auth);
        Object principal=auth==null?null:auth.getPrincipal();
        User actor=principal instanceof BingoUserPrincipal userPrincipal?userPrincipal.getUser():null;
        Map<String,Object> metadata=new java.util.LinkedHashMap<>();
        metadata.put("reportId",result.reportId());
        metadata.put("savedConfigurationId",id);
        metadata.put("rowCount",result.totalRows());
        metadata.put("from",saved.configuration().from());
        metadata.put("to",saved.configuration().to());
        metadata.put("filterNames",new TreeSet<>(saved.configuration().filters().keySet()));
        audit.record(actor,"REPORT_EXECUTED","SAVED_REPORT",null,null,null,metadata);
        return result;
    }

    @GetMapping("/schedules")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public List<ReportScheduleResponse> schedules(Authentication auth) { return service.schedules(auth); }
    @PostMapping("/schedules")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public ReportScheduleResponse createSchedule(@Valid @RequestBody ScheduledReportRequest request,Authentication auth) { return service.saveSchedule(null,request,auth); }
    @PutMapping("/schedules/{id}")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public ReportScheduleResponse updateSchedule(@PathVariable String id,@Valid @RequestBody ScheduledReportRequest request,Authentication auth) { return service.saveSchedule(id,request,auth); }
    @DeleteMapping("/schedules/{id}")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public ResponseEntity<Void> deleteSchedule(@PathVariable String id,Authentication auth) { service.deleteSchedule(id,auth); return ResponseEntity.noContent().build(); }
    @PutMapping("/schedules/{id}/enabled")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public ReportScheduleResponse setEnabled(@PathVariable String id,@RequestParam boolean enabled,Authentication auth) { return service.setEnabled(id,enabled,auth); }
    @PostMapping("/schedules/{id}/run")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public Map<String,String> run(@PathVariable String id,Authentication auth) { return Map.of("executionId",service.queueManual(id,auth)); }
    @GetMapping("/schedules/{id}/executions")
    @PreAuthorize("hasAuthority('REPORT_SCHEDULE_MANAGE')")
    public List<Map<String,Object>> history(@PathVariable String id,Authentication auth) { return service.history(id,auth); }
    @GetMapping("/executions/{executionId}/download")
    @PreAuthorize("hasAuthority('REPORT_EXPORT')")
    public ResponseEntity<ByteArrayResource> download(@PathVariable String executionId,Authentication auth) {
        byte[] body=service.download(executionId,auth);
        String name=service.downloadName(executionId,auth);
        String contentType=service.downloadContentType(executionId,auth);
        Object principal=auth.getPrincipal();
        User actor=principal instanceof BingoUserPrincipal userPrincipal?userPrincipal.getUser():null;
        audit.record(actor,"REPORT_EXPORT_DOWNLOADED","REPORT_EXECUTION",null,null,executionId,Map.of("executionId",executionId));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(name).build().toString())
                .contentLength(body.length).body(new ByteArrayResource(body));
    }
}
