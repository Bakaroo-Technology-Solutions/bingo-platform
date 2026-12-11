package com.bakaroo.bingo.backend.feature.support.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketCreateRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketMessageRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketResponse;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketSummaryResponse;
import com.bakaroo.bingo.backend.feature.support.service.SupportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1/support/tickets")
@PreAuthorize("hasRole('PLAYER')")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping
    public ResponseEntity<SupportTicketResponse> create(@AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 120) String idempotencyKey,
            @Valid @RequestBody SupportTicketCreateRequest request) {
        var result = supportService.createTicket(principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @GetMapping
    public PageResponse<SupportTicketSummaryResponse> myTickets(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return supportService.getMyTickets(principal, pageable);
    }

    @GetMapping("/{ticketId}")
    public SupportTicketResponse myTicket(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long ticketId) {
        return supportService.getMyTicket(principal, ticketId);
    }

    @PostMapping("/{ticketId}/messages")
    public ResponseEntity<SupportTicketResponse> reply(@AuthenticationPrincipal BingoUserPrincipal principal,
            @PathVariable Long ticketId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 120) String idempotencyKey,
            @Valid @RequestBody SupportTicketMessageRequest request) {
        var result = supportService.addMessage(principal, ticketId, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }
}
