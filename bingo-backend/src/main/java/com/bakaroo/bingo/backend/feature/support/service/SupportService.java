package com.bakaroo.bingo.backend.feature.support.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.support.dto.*;
import com.bakaroo.bingo.backend.feature.support.entity.*;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaim;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class SupportService {

    private final SupportTicketRepository supportTicketRepository;
    private final SupportMessageRepository supportMessageRepository;
    private final InternalNoteRepository internalNoteRepository;
    private final UserRepository userRepository;
    private final DepositClaimRepository depositClaimRepository;
    private final WalletRepository walletRepository;
    private final TicketRepository ticketRepository;
    private final PrizeEntitlementRepository prizeEntitlementRepository;
    private final ObjectMapper objectMapper;
    private final IdempotencyService idempotencyService;
    private final RequestHashService requestHashService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private PlayerNotificationWriter playerNotifications;

    @Autowired
    void setPlayerNotifications(PlayerNotificationWriter playerNotifications) {
        this.playerNotifications = playerNotifications;
    }

    public SupportService(SupportTicketRepository supportTicketRepository,
            SupportMessageRepository supportMessageRepository,
            InternalNoteRepository internalNoteRepository,
            UserRepository userRepository,
            DepositClaimRepository depositClaimRepository,
            WalletRepository walletRepository,
            TicketRepository ticketRepository,
            PrizeEntitlementRepository prizeEntitlementRepository,
            ObjectMapper objectMapper,
            IdempotencyService idempotencyService,
            RequestHashService requestHashService,
            ApplicationEventPublisher eventPublisher,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.supportTicketRepository = supportTicketRepository;
        this.supportMessageRepository = supportMessageRepository;
        this.internalNoteRepository = internalNoteRepository;
        this.userRepository = userRepository;
        this.depositClaimRepository = depositClaimRepository;
        this.walletRepository = walletRepository;
        this.ticketRepository = ticketRepository;
        this.prizeEntitlementRepository = prizeEntitlementRepository;
        this.objectMapper = objectMapper;
        this.idempotencyService = idempotencyService;
        this.requestHashService = requestHashService;
        this.eventPublisher = eventPublisher;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> createTicket(
            BingoUserPrincipal principal, SupportTicketCreateRequest request, String idempotencyKey) {
        User requester = principal.getUser();
        ensureRequesterRole(requester);
        validateLinkedEntityOwnership(requester, request.linkedEntityType(), request.linkedEntityId());
        String requestHash = requestHashService.hash("POST", "/api/v1/support/tickets", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(requester.getId(), idempotencyKey, requestHash,
                operationId, HttpStatus.CREATED.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = SupportTicket.create(requester, request.subject().trim(),
                            request.description().trim(), request.category(), request.priority(),
                            request.linkedEntityType(), request.linkedEntityId(), request.linkedEntityReference(),
                            operationId);
                    ticket = supportTicketRepository.save(ticket);
                    supportMessageRepository.save(
                            SupportMessage.create(ticket, requester, request.description().trim(), operationId));
                    notifyPlayer(ticket, "SUPPORT_TICKET_CREATED", operationId);
                    return toResponse(ticket, false);
                });
    }

    @Transactional(readOnly = true)
    public PageResponse<SupportTicketSummaryResponse> getMyTickets(BingoUserPrincipal principal, Pageable pageable) {
        User requester = principal.getUser();
        ensureRequesterRole(requester);
        return PageResponse
                .from(supportTicketRepository.findByRequesterIdOrderByCreatedAtDesc(requester.getId(), pageable)
                        .map(this::toSummaryResponse));
    }

    @Transactional(readOnly = true)
    public Page<SupportTicketSummaryResponse> getAdminPlayerTickets(Long playerId, Pageable pageable) {
        userRepository.findById(playerId)
                .filter(User::isPlayerIdentity)
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
        return supportTicketRepository.findByRequesterIdOrderByCreatedAtDesc(playerId, pageable)
                .map(this::toSummaryResponse);
    }

    @Transactional(readOnly = true)
    public SupportTicketResponse getMyTicket(BingoUserPrincipal principal, Long ticketId) {
        User requester = principal.getUser();
        ensureRequesterRole(requester);
        SupportTicket ticket = supportTicketRepository.findById(ticketId)
                .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
        if (!ticket.getRequester().getId().equals(requester.getId())) {
            throw new AccessDeniedException("You can only view your own ticket");
        }
        return toResponse(ticket, false);
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> addMessage(BingoUserPrincipal principal, Long ticketId,
            SupportTicketMessageRequest request, String idempotencyKey) {
        User requester = principal.getUser();
        ensureRequesterRole(requester);
        String requestHash = requestHashService.hash("POST", "/api/v1/support/tickets/" + ticketId + "/messages", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(requester.getId(), idempotencyKey, requestHash, operationId,
                HttpStatus.OK.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = supportTicketRepository.findByIdForUpdate(ticketId)
                            .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
                    if (!ticket.getRequester().getId().equals(requester.getId())) {
                        throw new AccessDeniedException("You can only reply to your own ticket");
                    }
                    requireNotClosed(ticket);
                    SupportTicketStatus previousStatus = ticket.getStatus();
                    supportMessageRepository.save(SupportMessage.create(ticket, requester, request.body().trim(), operationId));
                    ticket.setStatus(ticket.getAssignedTo() == null ? SupportTicketStatus.OPEN : SupportTicketStatus.IN_PROGRESS);
                    if (previousStatus == SupportTicketStatus.RESOLVED) {
                        notifyPlayer(ticket, "SUPPORT_TICKET_REOPENED", operationId);
                    }
                    publishStaffReplyNotifications(ticket, request.body().trim());
                    return toResponse(ticket, false);
                });
    }

    @Transactional(readOnly = true)
    public Page<SupportTicketSummaryResponse> searchTickets(String query, SupportTicketStatus status,
            SupportTicketCategory category, SupportTicketPriority priority, Long assignedToUserId, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(java.util.Locale.ROOT);
        return supportTicketRepository.searchTickets(normalizedQuery, status, category, priority, assignedToUserId, pageable)
                .map(this::toSummaryResponse);
    }

    @Transactional(readOnly = true)
    public Page<SupportTicketSummaryResponse> reportTickets(
            Instant from, Instant to, String query, SupportTicketStatus status, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long numericQuery = null;
        if (normalizedQuery != null) {
            try {
                numericQuery = Long.valueOf(normalizedQuery);
            } catch (NumberFormatException ignored) {
                numericQuery = null;
            }
        }
        return supportTicketRepository
                .searchReport(from, to, normalizedQuery, numericQuery, status,
                        StableReportPageable.withDefault(pageable, "createdAt"))
                .map(this::toSummaryResponse);
    }

    @Transactional(readOnly = true)
    public List<SupportAssigneeResponse> listAssignees() {
        return userRepository.findActiveStaffWithPermission(UserIdentityType.STAFF, AccountStatus.ACTIVE,
                        StaffPermission.SUPPORT_TICKET_VIEW).stream()
                .map(user -> new SupportAssigneeResponse(user.getId(), user.getDisplayName(), user.getStaffRoleKeys()))
                .toList();
    }

    @Transactional(readOnly = true)
    public SupportTicketResponse getTicket(Long ticketId) {
        SupportTicket ticket = supportTicketRepository.findById(ticketId)
                .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
        return toResponse(ticket, true);
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> assignTicket(Long ticketId, BingoUserPrincipal principal,
            SupportTicketAssignmentRequest request, String idempotencyKey) {
        User admin = requireCurrentSupportPermission(principal, StaffPermission.SUPPORT_TICKET_RESPOND);
        String hash = requestHashService.hash("POST", "/api/v1/admin/support/tickets/" + ticketId + "/assign", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(admin.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = supportTicketRepository.findByIdForUpdate(ticketId)
                            .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
                    User assignee = userRepository.findByIdForUpdate(request.assignedToUserId())
                            .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Assignee not found"));
                    if (!assignee.isActive() || !assignee.hasStaffPermission(StaffPermission.SUPPORT_TICKET_VIEW)) {
                        throw new BadRequestException("SUPPORT_ASSIGNEE_REQUIRED",
                                "Tickets can only be assigned to active admin or support accounts");
                    }
                    requireNotClosed(ticket);
                    Long previousAssigneeId = ticket.getAssignedTo() == null ? null : ticket.getAssignedTo().getId();
                    ticket.setAssignedTo(assignee);
                    ticket.setStatus(SupportTicketStatus.IN_PROGRESS);
                    supportTicketRepository.save(ticket);
                    if (!assignee.getId().equals(previousAssigneeId)) {
                        notifyPlayer(ticket, "SUPPORT_TICKET_ASSIGNED", operationId);
                    }
                    return toResponse(ticket, true);
                });
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> addAdminReply(Long ticketId, BingoUserPrincipal principal,
            SupportTicketMessageRequest request, String idempotencyKey) {
        User admin = requireCurrentSupportPermission(principal, StaffPermission.SUPPORT_TICKET_RESPOND);
        String hash = requestHashService.hash("POST", "/api/v1/admin/support/tickets/" + ticketId + "/messages", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(admin.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = supportTicketRepository.findByIdForUpdate(ticketId)
                            .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
                    requireNotClosed(ticket);
                    supportMessageRepository.save(SupportMessage.create(ticket, admin, request.body().trim(), operationId));
                    ticket.setStatus(SupportTicketStatus.WAITING_FOR_CUSTOMER);
                    notifyPlayer(ticket, "SUPPORT_TICKET_REPLIED", operationId);
                    eventPublisher.publishEvent(new SupportTicketNotificationEvent(ticket.getRequester().getEmail(),
                            ticket.getTicketNumber(), ticket.getSubject(), "A support specialist replied to your ticket.",
                            request.body().trim()));
                    return toResponse(ticket, true);
                });
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> addInternalNote(Long ticketId, BingoUserPrincipal principal,
            SupportTicketMessageRequest request, String idempotencyKey) {
        User admin = requireCurrentSupportPermission(principal, StaffPermission.SUPPORT_TICKET_RESPOND);
        String hash = requestHashService.hash("POST", "/api/v1/admin/support/tickets/" + ticketId + "/notes", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(admin.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = supportTicketRepository.findByIdForUpdate(ticketId)
                            .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
                    requireNotClosed(ticket);
                    internalNoteRepository.save(InternalNote.create(ticket, admin, request.body().trim(), operationId));
                    return toResponse(ticket, true);
                });
    }

    @Transactional
    public IdempotentResult<SupportTicketResponse> updateStatus(Long ticketId, BingoUserPrincipal principal,
            SupportTicketStatusUpdateRequest request, String idempotencyKey) {
        Set<String> permissions = staffAuthorization.lockCurrentPermissions(principal);
        Set<String> authenticatedPermissions = principal.getEffectivePermissions();
        if (!authenticatedPermissions.contains(StaffPermission.SUPPORT_TICKET_RESPOND.name())
                && !authenticatedPermissions.contains(StaffPermission.SUPPORT_TICKET_RESOLVE.name())) {
            throw new AccessDeniedException("Current support ticket permission is required");
        }
        if (!permissions.contains(StaffPermission.SUPPORT_TICKET_RESPOND.name())
                && !permissions.contains(StaffPermission.SUPPORT_TICKET_RESOLVE.name())) {
            throw new AccessDeniedException("Current support ticket permission is required");
        }
        User admin = principal.getUser();
        String hash = requestHashService.hash("PUT", "/api/v1/admin/support/tickets/" + ticketId + "/status", request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(admin.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), SupportTicketResponse.class, () -> {
                    SupportTicket ticket = supportTicketRepository.findByIdForUpdate(ticketId)
                            .orElseThrow(() -> new NotFoundException("SUPPORT_TICKET_NOT_FOUND", "Support ticket not found"));
                    requireNotClosed(ticket);
                    if ((request.status() == SupportTicketStatus.RESOLVED || request.status() == SupportTicketStatus.CLOSED)
                            && (request.resolutionSummary() == null || request.resolutionSummary().isBlank())) {
                        throw new BadRequestException("RESOLUTION_SUMMARY_REQUIRED",
                                "Resolution summary is required when closing a ticket");
                    }
                    SupportTicketStatus previousStatus = ticket.getStatus();
                    ticket.setStatus(request.status());
                    if (request.status() == SupportTicketStatus.WAITING_FOR_CUSTOMER
                            && previousStatus != SupportTicketStatus.WAITING_FOR_CUSTOMER) {
                        notifyPlayer(ticket, "SUPPORT_TICKET_WAITING_FOR_CUSTOMER", operationId);
                    }
                    if (request.status() == SupportTicketStatus.RESOLVED || request.status() == SupportTicketStatus.CLOSED) {
                        ticket.setResolutionSummary(request.resolutionSummary());
                    }
                    if (request.status() == SupportTicketStatus.RESOLVED && previousStatus != SupportTicketStatus.RESOLVED) {
                        ticket.setResolvedAt(Instant.now());
                    }
                    if (request.status() == SupportTicketStatus.CLOSED && previousStatus != SupportTicketStatus.CLOSED) {
                        ticket.setClosedAt(Instant.now());
                    }
                    if (request.status() != SupportTicketStatus.RESOLVED
                            && request.status() != SupportTicketStatus.CLOSED) {
                        // The audit aspect records the prior resolution and this
                        // transition; these columns describe only current state.
                        ticket.setResolvedAt(null);
                        ticket.setClosedAt(null);
                        ticket.setResolutionSummary(null);
                    }
                    if ((request.status() == SupportTicketStatus.RESOLVED || request.status() == SupportTicketStatus.CLOSED)
                            && previousStatus != SupportTicketStatus.RESOLVED && previousStatus != SupportTicketStatus.CLOSED) {
                        notifyPlayer(ticket, request.status() == SupportTicketStatus.RESOLVED
                                ? "SUPPORT_TICKET_RESOLVED" : "SUPPORT_TICKET_CLOSED", operationId);
                        eventPublisher.publishEvent(new SupportTicketNotificationEvent(ticket.getRequester().getEmail(),
                                ticket.getTicketNumber(), ticket.getSubject(), "Your support ticket was resolved.",
                                request.resolutionSummary()));
                    }
                    if (previousStatus == SupportTicketStatus.RESOLVED && request.status() != SupportTicketStatus.RESOLVED
                            && request.status() != SupportTicketStatus.CLOSED) {
                        notifyPlayer(ticket, "SUPPORT_TICKET_REOPENED", operationId);
                    }
                    return toResponse(ticket, true);
                });
    }

    private void notifyPlayer(SupportTicket ticket, String eventType, String operationId) {
        if (playerNotifications != null && ticket.getRequester().isPlayerIdentity()) {
            playerNotifications.send("support:" + ticket.getId() + ":" + operationId + ":" + eventType,
                    eventType, NotificationCategory.SUPPORT, ticket.getRequester().getId(),
                    "/support/tickets/" + ticket.getId(),
                    java.util.Map.of("supportTicketNumber", ticket.getTicketNumber()));
        }
    }

    private void publishStaffReplyNotifications(SupportTicket ticket, String detail) {
        userRepository.findActiveStaffWithPermission(UserIdentityType.STAFF, AccountStatus.ACTIVE,
                        StaffPermission.SUPPORT_TICKET_VIEW).stream()
                .filter(staff -> staff.getEmail() != null && !staff.getEmail().isBlank())
                .forEach(staff -> eventPublisher.publishEvent(new SupportTicketNotificationEvent(staff.getEmail(),
                        ticket.getTicketNumber(), ticket.getSubject(), "A player replied to a support ticket.", detail,
                        ticket.getId())));
    }

    private SupportTicketResponse toResponse(SupportTicket ticket, boolean includeInternalNotes) {
        return new SupportTicketResponse(ticket.getId(), ticket.getTicketNumber(), ticket.getRequester().getId(),
                ticket.getRequester().getDisplayName(), ticket.getSubject(), ticket.getDescription(),
                ticket.getCategory(),
                ticket.getPriority(), ticket.getStatus(),
                ticket.getLinkedEntityType() == null ? null : ticket.getLinkedEntityType().name(),
                ticket.getLinkedEntityId(),
                ticket.getLinkedEntityReference(),
                ticket.getAssignedTo() == null ? null : ticket.getAssignedTo().getId(),
                ticket.getResolutionSummary(), ticket.getCreatedAt(), ticket.getUpdatedAt(),
                supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(ticket.getId()).stream()
                        .map(message -> new SupportMessageResponse(message.getId(), message.getAuthor().getId(),
                                message.getBody(), message.getCreatedAt()))
                        .toList(),
                includeInternalNotes
                        ? internalNoteRepository.findByTicketIdOrderByCreatedAtAsc(ticket.getId()).stream()
                                .map(note -> new InternalNoteResponse(note.getId(), note.getAuthor().getId(),
                                        note.getBody(),
                                        note.getCreatedAt()))
                                .toList()
                        : List.of());
    }

    private SupportTicketSummaryResponse toSummaryResponse(SupportTicket ticket) {
        return new SupportTicketSummaryResponse(ticket.getId(), ticket.getTicketNumber(), ticket.getRequester().getId(),
                ticket.getSubject(), ticket.getCategory(), ticket.getPriority(), ticket.getStatus(),
                ticket.getAssignedTo() == null ? null : ticket.getAssignedTo().getId(),
                ticket.getLinkedEntityType() == null ? null : ticket.getLinkedEntityType().name(),
                ticket.getLinkedEntityId(),
                ticket.getCreatedAt(), ticket.getUpdatedAt());
    }

    private void ensureRequesterRole(User user) {
        if (!user.isPlayerIdentity()) {
            throw new BadRequestException("SUPPORT_ROLE_REQUIRED",
                    "Only player accounts can create support tickets");
        }
    }

    private User requireCurrentSupportPermission(BingoUserPrincipal principal, StaffPermission permission) {
        principal.requirePermission(permission.name());
        staffAuthorization.requireCurrentPermission(principal, permission.name());
        return principal.getUser();
    }

    private void requireNotClosed(SupportTicket ticket) {
        if (ticket.getStatus() == SupportTicketStatus.CLOSED) {
            throw new ConflictException("CLOSED_TICKET_TERMINAL", "A closed ticket cannot be changed");
        }
    }

    private void validateLinkedEntityOwnership(User requester, SupportLinkedEntityType type, Long id) {
        if (type == null && id == null) {
            return;
        }
        if (type == null || id == null || id <= 0) {
            throw new BadRequestException("LINKED_ENTITY_REFERENCE_REQUIRED",
                    "A valid linked record type and ID must be provided together");
        }
        switch (type) {
            case USER -> {
                if (!requester.getId().equals(id)) {
                    throw new BadRequestException("LINKED_ENTITY_OWNERSHIP_REQUIRED",
                            "Linked user reference must point to the current account");
                }
            }
            case WALLET -> walletRepository.findById(id)
                    .filter(wallet -> wallet.getOwner().getId().equals(requester.getId()))
                    .orElseThrow(() -> new BadRequestException("LINKED_ENTITY_OWNERSHIP_REQUIRED",
                            "Linked wallet must belong to the current account"));
            case DEPOSIT_CLAIM -> depositClaimRepository.findById(id)
                    .filter(claim -> claim.getPlayer().getId().equals(requester.getId()))
                    .orElseThrow(() -> new BadRequestException("LINKED_ENTITY_OWNERSHIP_REQUIRED",
                            "Linked deposit must belong to the current account"));
            case GAME_SESSION -> requireLinkedRelationship(ticketRepository.existsBySessionIdAndOwnerId(id, requester.getId()));
            case GAME_TICKET -> requireLinkedRelationship(ticketRepository.existsByIdAndOwnerId(id, requester.getId()));
            case PRIZE_ENTITLEMENT -> requireLinkedRelationship(prizeEntitlementRepository.existsByIdAndClaimantId(id, requester.getId()));
            case SUPPORT_TICKET -> requireLinkedRelationship(supportTicketRepository.existsByIdAndRequesterId(id, requester.getId()));
        }
    }

    private void requireLinkedRelationship(boolean eligible) {
        if (!eligible) {
            throw new BadRequestException("LINKED_ENTITY_OWNERSHIP_REQUIRED",
                    "Linked record must belong to the current account");
        }
    }
}
