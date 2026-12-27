package com.bakaroo.bingo.backend.feature.support.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportAssigneeResponse;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketMessageRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketResponse;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketStatusUpdateRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketSummaryResponse;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketCategory;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketPriority;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.service.SupportService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/admin/support/tickets")
@PreAuthorize("denyAll()")
public class AdminSupportController {

    private final SupportService supportService;

    public AdminSupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_VIEW')")
    public PageResponse<SupportTicketSummaryResponse> search(@RequestParam(required = false) String query,
            @RequestParam(required = false) SupportTicketStatus status,
            @RequestParam(required = false) SupportTicketCategory category,
            @RequestParam(required = false) SupportTicketPriority priority,
            @RequestParam(required = false) Long assignedToUserId,
            @PageableDefault(size = 20) Pageable pageable) {
        return PageResponse.from(supportService.searchTickets(query, status, category, priority, assignedToUserId,
                pageable));
    }

    @GetMapping("/report")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_VIEW')")
    public PageResponse<SupportTicketSummaryResponse> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) SupportTicketStatus status,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return PageResponse.from(supportService.reportTickets(from, to, query, status, pageable));
    }

    @GetMapping("/assignees")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_VIEW')")
    public java.util.List<SupportAssigneeResponse> assignees() {
        return supportService.listAssignees();
    }

    @GetMapping("/{ticketId}")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_VIEW')")
    public SupportTicketResponse detail(@PathVariable Long ticketId) {
        return supportService.getTicket(ticketId);
    }

    @PostMapping("/{ticketId}/assign")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_RESPOND')")
    public ResponseEntity<SupportTicketResponse> assign(@PathVariable Long ticketId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody SupportTicketAssignmentRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<SupportTicketResponse> result = supportService.assignTicket(ticketId, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/{ticketId}/messages")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_RESPOND')")
    public ResponseEntity<SupportTicketResponse> reply(@PathVariable Long ticketId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody SupportTicketMessageRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<SupportTicketResponse> result = supportService.addAdminReply(ticketId, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PostMapping("/{ticketId}/notes")
    @PreAuthorize("hasAuthority('SUPPORT_TICKET_RESPOND')")
    public ResponseEntity<SupportTicketResponse> note(@PathVariable Long ticketId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody SupportTicketMessageRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<SupportTicketResponse> result = supportService.addInternalNote(ticketId, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }

    @PutMapping("/{ticketId}/status")
    @PreAuthorize("hasAnyAuthority('SUPPORT_TICKET_RESPOND','SUPPORT_TICKET_RESOLVE')")
    public ResponseEntity<SupportTicketResponse> status(@PathVariable Long ticketId,
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody SupportTicketStatusUpdateRequest request,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        IdempotentResult<SupportTicketResponse> result = supportService.updateStatus(ticketId, principal, request, idempotencyKey);
        return ResponseEntity.status(result.statusCode()).body(result.body());
    }
}
