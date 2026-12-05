package com.bakaroo.bingo.backend.feature.game.controller;

import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyResponse;
import com.bakaroo.bingo.backend.feature.game.service.PrizeSettlementPolicyService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class PrizeSettlementPolicyController {
    private final PrizeSettlementPolicyService policy;
    public PrizeSettlementPolicyController(PrizeSettlementPolicyService policy) { this.policy = policy; }

    @GetMapping("/api/v1/admin/wallet/prize-settlement-policy")
    @PreAuthorize("hasRole('ADMIN')")
    public PrizeSettlementPolicyResponse admin(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return policy.current(principal);
    }

    @PostMapping("/api/v1/admin/wallet/prize-settlement-policy/pause")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PrizeSettlementPolicyResponse> pause(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PrizeSettlementPolicyRequest request, @RequestHeader("Idempotency-Key") String key) {
        IdempotentResult<PrizeSettlementPolicyResponse> result = policy.pause(principal, request, key);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/api/v1/admin/wallet/prize-settlement-policy/resume")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PrizeSettlementPolicyResponse> resume(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PrizeSettlementPolicyRequest request, @RequestHeader("Idempotency-Key") String key) {
        IdempotentResult<PrizeSettlementPolicyResponse> result = policy.resume(principal, request, key);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/api/v1/admin/wallet/prize-settlement-policy/resume/{requestId}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<PrizeSettlementPolicyResponse> approve(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable String requestId, @Valid @RequestBody PrizeSettlementPolicyRequest request,
            @RequestHeader("Idempotency-Key") String key) {
        IdempotentResult<PrizeSettlementPolicyResponse> result = policy.approveResume(principal, requestId, request, key);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping("/api/v1/prize-settlement-status")
    @PreAuthorize("hasRole('PLAYER')")
    public PlayerSettlementStatus player() { return new PlayerSettlementStatus(policy.isSettlementEnabled()); }

    public record PlayerSettlementStatus(boolean settlementEnabled) {}
}
