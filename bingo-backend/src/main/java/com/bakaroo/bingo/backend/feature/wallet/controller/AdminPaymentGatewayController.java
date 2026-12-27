package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceDetailsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceStatusRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceAuditResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayExceptionActionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRecoveryResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayAssignmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOverviewResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDailyReconciliationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOperationalAlertResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProcessingRunResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderReportImportRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderReportImportResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayReviewCaseResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderSettingsRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderSettingsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderCatalogEntry;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsResponse;
import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayAdminQueryService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayEnrollmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayExceptionReviewService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayFinancialReconciliationService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayHealthMonitor;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProviderReportImportService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProviderSettingsService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProviderCatalogService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayHealthSettingsService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayReconciliationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/payment-gateway")
@PreAuthorize("denyAll()")
public class AdminPaymentGatewayController {
    @Value("${app.business-timezone:Africa/Addis_Ababa}")
    private String businessTimezone = "Africa/Addis_Ababa";
    private final PaymentGatewayEnrollmentService service;
    private final PaymentGatewayExceptionReviewService exceptionReviewService;
    private final PaymentGatewayAdminQueryService queryService;
    private final PaymentGatewayReconciliationService reconciliation;
    private final PaymentGatewayFinancialReconciliationService financialReconciliation;
    private final PaymentGatewayHealthMonitor healthMonitor;
    private final PaymentGatewayProviderReportImportService providerReportImport;
    private final PaymentGatewayProviderSettingsService providerSettings;
    private final PaymentGatewayProviderCatalogService providerCatalog;
    private final PaymentGatewayHealthSettingsService healthSettings;

    public AdminPaymentGatewayController(PaymentGatewayEnrollmentService service,
            PaymentGatewayExceptionReviewService exceptionReviewService,
            PaymentGatewayAdminQueryService queryService,
            PaymentGatewayReconciliationService reconciliation,
            PaymentGatewayFinancialReconciliationService financialReconciliation,
            PaymentGatewayHealthMonitor healthMonitor,
            PaymentGatewayProviderReportImportService providerReportImport,
            PaymentGatewayProviderSettingsService providerSettings,
            PaymentGatewayProviderCatalogService providerCatalog,
            PaymentGatewayHealthSettingsService healthSettings) {
        this.service = service;
        this.exceptionReviewService = exceptionReviewService;
        this.queryService = queryService;
        this.reconciliation = reconciliation;
        this.financialReconciliation = financialReconciliation;
        this.healthMonitor = healthMonitor;
        this.providerReportImport = providerReportImport;
        this.providerSettings = providerSettings;
        this.providerCatalog = providerCatalog;
        this.healthSettings = healthSettings;
    }

    @GetMapping("/provider-settings")
    @PreAuthorize("hasAuthority('GATEWAY_PROVIDER_VIEW')")
    public PaymentGatewayProviderSettingsResponse providerSettings() {
        return providerSettings.get();
    }

    @GetMapping("/providers")
    @PreAuthorize("hasAuthority('GATEWAY_PROVIDER_VIEW')")
    public List<PaymentGatewayProviderCatalogEntry> providers() {
        return providerCatalog.list();
    }

    @GetMapping("/providers/{providerCode}")
    @PreAuthorize("hasAuthority('GATEWAY_PROVIDER_VIEW')")
    public PaymentGatewayProviderCatalogEntry provider(@PathVariable String providerCode) {
        return providerCatalog.get(providerCode);
    }

    @PostMapping("/provider-settings")
    @PreAuthorize("hasAuthority('GATEWAY_PROVIDER_MANAGE')")
    public PaymentGatewayProviderSettingsResponse updateProviderSettings(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PaymentGatewayProviderSettingsRequest request) {
        return providerSettings.update(principal, request);
    }

    @GetMapping("/health-settings") @PreAuthorize("hasAuthority('GATEWAY_DEVICE_MANAGE')")
    public PaymentGatewayHealthSettingsResponse healthSettings() { return healthSettings.get(); }

    @PostMapping("/health-settings")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_MANAGE')")
    public PaymentGatewayHealthSettingsResponse updateHealthSettings(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PaymentGatewayHealthSettingsRequest request) {
        return healthSettings.update(principal, request);
    }

    @PostMapping("/enrollments")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_ENROLL')")
    public PaymentGatewayInvitationResponse createInvitation(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 200) String idempotencyKey,
            @Valid @RequestBody PaymentGatewayInvitationRequest request) {
        return service.makeInvitation(principal, request, idempotencyKey);
    }

    @GetMapping("/enrollments/recovery")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_ENROLL')")
    public PaymentGatewayInvitationRecoveryResponse recoverInvitation(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 200) String idempotencyKey) {
        return service.recoverInvitation(principal, idempotencyKey);
    }

    @PostMapping("/enrollments/{invitationIdentifier}/replace")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_ENROLL')")
    public PaymentGatewayInvitationResponse replaceInvitation(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String invitationIdentifier,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 200) String idempotencyKey) {
        return service.replaceInvitation(principal, invitationIdentifier, idempotencyKey);
    }

    @GetMapping("/devices")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_VIEW')")
    public List<PaymentGatewayDeviceResponse> devices() {
        return service.listDevices();
    }

    @GetMapping("/devices/{deviceIdentifier}")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_VIEW')")
    public PaymentGatewayDeviceDetailsResponse deviceDetails(@PathVariable String deviceIdentifier) {
        PaymentGatewayDeviceResponse device = service.getDevice(deviceIdentifier);
        return new PaymentGatewayDeviceDetailsResponse(
                device,
                queryService.deviceActivitySummary(deviceIdentifier),
                healthMonitor.alertsForDevice(deviceIdentifier, 100));
    }

    @GetMapping("/exceptions")
    @PreAuthorize("hasAuthority('GATEWAY_EXCEPTION_REVIEW')")
    public List<PaymentGatewayReviewCaseResponse> openExceptions() {
        return exceptionReviewService.listOpenCases();
    }

    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('GATEWAY_PAYMENT_VIEW')")
    public PaymentGatewayOverviewResponse overview() {
        return queryService.overview();
    }

    @GetMapping("/events")
    @PreAuthorize("hasAuthority('GATEWAY_PAYMENT_VIEW')")
    public PageResponse<PaymentGatewayEventResponse> events(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) Long receivingAccountId,
            @RequestParam(required = false) String deviceIdentifier,
            @RequestParam(required = false) String matchingStatus,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(required = false) String parsingStatus,
            @RequestParam(required = false) String processingState,
            @RequestParam(defaultValue = "false") boolean duplicateOnly,
            @RequestParam(defaultValue = "false") boolean conflictingOnly,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "receivedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        return queryService.events(query, provider, receivingAccountId, deviceIdentifier,
                matchingStatus, verificationStatus, parsingStatus,
                processingState, duplicateOnly, conflictingOnly, from, to, page, size, sort, direction);
    }

    @GetMapping("/devices/{deviceIdentifier}/audit")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_VIEW')")
    public List<PaymentGatewayDeviceAuditResponse> deviceAudit(@PathVariable String deviceIdentifier) {
        return queryService.deviceAudit(deviceIdentifier);
    }

    @PostMapping("/exceptions/{caseType}/{caseId}/resolve")
    @PreAuthorize("hasAuthority('GATEWAY_EXCEPTION_REVIEW')")
    public void resolveException(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String caseType, @PathVariable long caseId,
            @Valid @RequestBody PaymentGatewayExceptionActionRequest request) {
        queryService.resolveException(principal, caseType, caseId, request.action(), request.reason());
    }

    @PostMapping("/events/{paymentEventId}/retry-matching")
    @PreAuthorize("hasAuthority('GATEWAY_EXCEPTION_REVIEW')")
    public void retryMatching(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable long paymentEventId) {
        queryService.retryMatching(principal, paymentEventId);
    }

    @GetMapping("/reconciliation/runs")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_VIEW')")
    public List<PaymentGatewayProcessingRunResponse> reconciliationRuns(
            @RequestParam(required = false) String processKey,
            @RequestParam(defaultValue = "20") int limit) {
        return reconciliation.recentRuns(processKey, limit);
    }

    @PostMapping("/reconciliation/run")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_MANAGE')")
    public PaymentGatewayProcessingRunResponse runMatchingReconciliation(
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return reconciliation.runManualMatching(principal.getUser());
    }

    @GetMapping("/reconciliation/daily-report")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_VIEW')")
    public PaymentGatewayDailyReconciliationResponse dailyReconciliation(
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) String reportTimezone) {
        String timezone = reportTimezone == null || reportTimezone.isBlank()
                ? businessTimezone : reportTimezone;
        LocalDate reportDate = date == null ? LocalDate.now(ZoneId.of(timezone)).minusDays(1) : date;
        return financialReconciliation.get(reportDate, timezone);
    }

    @PostMapping("/reconciliation/daily-report/run")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_MANAGE')")
    public PaymentGatewayProcessingRunResponse runDailyReconciliation(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestParam(required = false) LocalDate date) {
        LocalDate reportDate = date == null ? LocalDate.now(ZoneId.of(businessTimezone)).minusDays(1) : date;
        return reconciliation.runManualDailyReport(principal.getUser(), reportDate);
    }

    @GetMapping("/reconciliation/alerts")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_VIEW')")
    public List<PaymentGatewayOperationalAlertResponse> reconciliationAlerts(
            @RequestParam(defaultValue = "OPEN") String status,
            @RequestParam(defaultValue = "100") int limit) {
        return healthMonitor.alerts(status, limit);
    }

    @PostMapping("/provider-reports/import")
    @PreAuthorize("hasAuthority('GATEWAY_RECONCILIATION_MANAGE')")
    public ResponseEntity<PaymentGatewayProviderReportImportResponse> importProviderReport(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody PaymentGatewayProviderReportImportRequest request) {
        IdempotentResult<PaymentGatewayProviderReportImportResponse> result =
                providerReportImport.importReport(principal.getUser(), request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/devices/{deviceIdentifier}/suspend")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_MANAGE')")
    public void suspend(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayDeviceStatusRequest request) {
        service.setDeviceStatus(principal, deviceIdentifier, "DISABLED", request.reason());
    }

    @PostMapping("/devices/{deviceIdentifier}/activate")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_MANAGE')")
    public void activate(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayDeviceStatusRequest request) {
        service.setDeviceStatus(principal, deviceIdentifier, "ACTIVE", request.reason());
    }

    @PostMapping("/devices/{deviceIdentifier}/assignment")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_MANAGE')")
    public void updateAssignment(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayAssignmentRequest request) {
        service.updateAssignment(principal, deviceIdentifier, request);
    }

    @PostMapping("/devices/{deviceIdentifier}/revoke")
    @PreAuthorize("hasAuthority('GATEWAY_DEVICE_REVOKE')")
    public void revoke(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayDeviceStatusRequest request) {
        service.setDeviceStatus(principal, deviceIdentifier, "REVOKED", request.reason());
    }
}
