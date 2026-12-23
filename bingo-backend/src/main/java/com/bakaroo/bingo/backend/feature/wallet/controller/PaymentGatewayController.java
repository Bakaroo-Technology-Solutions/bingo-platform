package com.bakaroo.bingo.backend.feature.wallet.controller;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayCredentialRotationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEnrollmentResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventBatchRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventBatchResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResult;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventSubmissionResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHeartbeatRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHeartbeatResponse;
import com.bakaroo.bingo.backend.feature.wallet.security.GatewayDevicePrincipal;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayEnrollmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayEventService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payment-gateway")
public class PaymentGatewayController {
    private final PaymentGatewayEnrollmentService enrollmentService;
    private final PaymentGatewayEventService eventService;

    public PaymentGatewayController(PaymentGatewayEnrollmentService enrollmentService,
            PaymentGatewayEventService eventService) {
        this.enrollmentService = enrollmentService;
        this.eventService = eventService;
    }

    @PostMapping("/enrollments")
    public PaymentGatewayEnrollmentResponse enroll(
            @Valid @RequestBody PaymentGatewayEnrollmentRequest request) {
        return enrollmentService.completeEnrollment(request);
    }

    @PostMapping("/devices/{deviceIdentifier}/events:batch")
    @PreAuthorize("hasRole('PAYMENT_GATEWAY')")
    public PaymentGatewayEventBatchResponse events(
            @AuthenticationPrincipal GatewayDevicePrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayEventBatchRequest request) {
        requirePathDevice(principal, deviceIdentifier);
        return eventService.acceptEvents(principal, request);
    }

    @PostMapping("/devices/{deviceIdentifier}/events")
    @PreAuthorize("hasRole('PAYMENT_GATEWAY')")
    public PaymentGatewayEventSubmissionResponse event(
            @AuthenticationPrincipal GatewayDevicePrincipal principal,
            @PathVariable String deviceIdentifier,
            @RequestBody PaymentGatewayEventRequest request) {
        requirePathDevice(principal, deviceIdentifier);
        PaymentGatewayEventResult result = eventService.acceptEvent(principal, request);
        return new PaymentGatewayEventSubmissionResponse(result);
    }

    @PostMapping("/devices/{deviceIdentifier}/heartbeat")
    @PreAuthorize("hasRole('PAYMENT_GATEWAY')")
    public PaymentGatewayHeartbeatResponse heartbeat(
            @AuthenticationPrincipal GatewayDevicePrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayHeartbeatRequest request) {
        requirePathDevice(principal, deviceIdentifier);
        return eventService.acceptHeartbeat(principal, request);
    }

    @PostMapping("/devices/{deviceIdentifier}/credential:rotate")
    @PreAuthorize("hasRole('PAYMENT_GATEWAY')")
    public CredentialRotationResponse rotateCredential(
            @AuthenticationPrincipal GatewayDevicePrincipal principal,
            @PathVariable String deviceIdentifier,
            @Valid @RequestBody PaymentGatewayCredentialRotationRequest request) {
        requirePathDevice(principal, deviceIdentifier);
        String keyId = enrollmentService.replaceCredential(principal, deviceIdentifier, request.publicKeyBase64());
        return new CredentialRotationResponse(deviceIdentifier, keyId, "ACTIVE");
    }

    private void requirePathDevice(GatewayDevicePrincipal principal, String deviceIdentifier) {
        if (principal == null || !principal.deviceIdentifier().equals(deviceIdentifier)) {
            throw new org.springframework.security.access.AccessDeniedException("Gateway device scope mismatch");
        }
    }

    public record CredentialRotationResponse(String deviceIdentifier, String credentialKeyId, String status) {
    }
}
