package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceAuditResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayExceptionActionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayInvitationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOverviewResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayReviewCaseResponse;
import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayAdminQueryService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayEnrollmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayExceptionReviewService;
import jakarta.validation.Valid;
import java.util.List;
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
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentGatewayController {
    private final PaymentGatewayEnrollmentService service;
    private final PaymentGatewayExceptionReviewService exceptionReviewService;
    private final PaymentGatewayAdminQueryService queryService;

    public AdminPaymentGatewayController(PaymentGatewayEnrollmentService service,
            PaymentGatewayExceptionReviewService exceptionReviewService,
            PaymentGatewayAdminQueryService queryService) {
        this.service = service;
        this.exceptionReviewService = exceptionReviewService;
        this.queryService = queryService;
    }

    @PostMapping("/enrollments")
    public PaymentGatewayInvitationResponse createInvitation(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PaymentGatewayInvitationRequest request) {
        return service.makeInvitation(principal, request);
    }

    @GetMapping("/devices")
    public List<PaymentGatewayDeviceResponse> devices() {
        return service.listDevices();
    }

    @GetMapping("/exceptions")
    public List<PaymentGatewayReviewCaseResponse> openExceptions() {
        return exceptionReviewService.openCases();
    }

    @GetMapping("/overview")
    public PaymentGatewayOverviewResponse overview() {
        return queryService.overview();
    }

    @GetMapping("/events")
    public PageResponse<PaymentGatewayEventResponse> events(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String matchingStatus,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "receivedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction) {
        return queryService.events(query, provider, matchingStatus, verificationStatus,
                page, size, sort, direction);
    }

    @GetMapping("/devices/{deviceIdentifier}/audit")
    public List<PaymentGatewayDeviceAuditResponse> deviceAudit(@PathVariable String deviceIdentifier) {
        return queryService.deviceAudit(deviceIdentifier);
    }

    @PostMapping("/exceptions/{caseType}/{caseId}/resolve")
    public void resolveException(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String caseType, @PathVariable long caseId,
            @Valid @RequestBody PaymentGatewayExceptionActionRequest request) {
        queryService.resolveException(principal, caseType, caseId, request.action(), request.reason());
    }

    @PostMapping("/events/{paymentEventId}/retry-matching")
    public void retryMatching(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable long paymentEventId) {
        queryService.retryMatching(principal, paymentEventId);
    }

    @PostMapping("/devices/{deviceIdentifier}/suspend")
    public void suspend(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier) {
        service.setDeviceStatus(principal, deviceIdentifier, "DISABLED");
    }

    @PostMapping("/devices/{deviceIdentifier}/activate")
    public void activate(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier) {
        service.setDeviceStatus(principal, deviceIdentifier, "ACTIVE");
    }

    @PostMapping("/devices/{deviceIdentifier}/revoke")
    public void revoke(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String deviceIdentifier) {
        service.setDeviceStatus(principal, deviceIdentifier, "REVOKED");
    }
}
