package com.bakaroo.bingo.backend.feature.support.service;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketMessageRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketCreateRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketResponse;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketStatusUpdateRequest;
import com.bakaroo.bingo.backend.feature.support.entity.InternalNote;
import com.bakaroo.bingo.backend.feature.support.entity.SupportMessage;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicket;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketCategory;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketPriority;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.entity.SupportLinkedEntityType;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class SupportServiceTest {

    @Mock
    SupportTicketRepository supportTicketRepository;

    @Mock
    SupportMessageRepository supportMessageRepository;

    @Mock
    InternalNoteRepository internalNoteRepository;

    @Mock
    UserRepository userRepository;

    @Mock
    DepositClaimRepository depositClaimRepository;

    @Mock
    WalletRepository walletRepository;
    @Mock TicketRepository ticketRepository;
    @Mock PrizeEntitlementRepository prizeEntitlementRepository;
    @Mock IdempotencyService idempotencyService;
    @Mock RequestHashService requestHashService;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock TransactionalStaffAuthorizationService staffAuthorization;
    @Mock PlayerNotificationWriter playerNotifications;

    ObjectMapper objectMapper = new ObjectMapper();

    SupportService service;

    User player;
    User otherPlayer;
    User admin;
    SupportTicket ticket;

    @BeforeEach
    void setUp() {
        service = new SupportService(supportTicketRepository, supportMessageRepository, internalNoteRepository,
                userRepository, depositClaimRepository, walletRepository, ticketRepository, prizeEntitlementRepository,
                objectMapper, idempotencyService,
                requestHashService, eventPublisher, staffAuthorization);
        lenient().when(staffAuthorization.lockCurrentPermissions(any())).thenReturn(Set.of(
                StaffPermission.SUPPORT_TICKET_RESPOND.name(), StaffPermission.SUPPORT_TICKET_RESOLVE.name()));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "playerNotifications", playerNotifications);
        lenient().when(idempotencyService.execute(any(), any(), any(), any(), any(Integer.class),
                eq(SupportTicketResponse.class), any())).thenAnswer(invocation ->
                        new IdempotentResult<>(invocation.getArgument(4),
                                ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get()));
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        player = User.create("251911000001", "Player One", "pw", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        otherPlayer = User.create("251911000002", "Player Two", "pw", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        admin = User.create("251911000003", "Admin", "pw", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), now);
        admin.replaceStaffRoles(Set.of(supportStaffRole(now)));
        ReflectionTestUtils.setField(player, "id", 1L);
        ReflectionTestUtils.setField(otherPlayer, "id", 2L);
        ReflectionTestUtils.setField(admin, "id", 3L);

        ticket = SupportTicket.create(player, "Wallet stuck", "Need help", SupportTicketCategory.WALLET,
                SupportTicketPriority.HIGH, null, null, null, UUID.randomUUID().toString());
        ReflectionTestUtils.setField(ticket, "id", 11L);
    }

    @Test
    void requiresResolutionSummaryWhenClosing() {
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));

        assertThrows(BadRequestException.class,
                () -> service.updateStatus(11L, new BingoUserPrincipal(admin), new SupportTicketStatusUpdateRequest(
                        SupportTicketStatus.CLOSED, null), "close-key"));
    }

    @Test
    void adminPlayerActivityDoesNotReturnTicketsForStaffIdentities() {
        when(userRepository.findById(admin.getId())).thenReturn(Optional.of(admin));

        assertThrows(NotFoundException.class,
                () -> service.getAdminPlayerTickets(admin.getId(), PageRequest.of(0, 20)));

        verify(supportTicketRepository, org.mockito.Mockito.never())
                .findByRequesterIdOrderByCreatedAtDesc(admin.getId(), PageRequest.of(0, 20));
    }

    @Test
    void hidesInternalNotesFromRequesterResponses() {
        SupportMessage message = SupportMessage.create(ticket, player, "Initial message", "op-1");
        InternalNote note = InternalNote.create(ticket, admin, "Internal note", "op-2");
        ReflectionTestUtils.setField(message, "id", 21L);
        ReflectionTestUtils.setField(note, "id", 22L);
        ReflectionTestUtils.setField(message, "createdAt", Instant.parse("2026-01-01T00:01:00Z"));
        ReflectionTestUtils.setField(note, "createdAt", Instant.parse("2026-01-01T00:02:00Z"));

        when(supportTicketRepository.findById(11L)).thenReturn(Optional.of(ticket));
        when(supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(11L)).thenReturn(List.of(message));

        SupportTicketResponse response = service.getMyTicket(new BingoUserPrincipal(player), 11L);

        assertEquals(1, response.messages().size());
        assertEquals(0, response.internalNotes().size());
    }

    @Test
    void rejectsRepliesFromNonOwners() {
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        when(requestHashService.hash(any(), any(), any())).thenReturn("hash");
        when(idempotencyService.execute(any(), any(), any(), any(), any(Integer.class),
                eq(SupportTicketResponse.class), any())).thenAnswer(invocation ->
                        new IdempotentResult<>(invocation.getArgument(4),
                                ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get()));

        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.addMessage(new BingoUserPrincipal(otherPlayer), 11L,
                        new SupportTicketMessageRequest("help"), "reply-key"));
    }

    @Test
    void rejectsCrossPlayerGameAndSupportLinks() {
        when(ticketRepository.existsBySessionIdAndOwnerId(100L, player.getId())).thenReturn(false);
        when(ticketRepository.existsByIdAndOwnerId(101L, player.getId())).thenReturn(false);
        when(prizeEntitlementRepository.existsByIdAndClaimantId(102L, player.getId())).thenReturn(false);
        when(supportTicketRepository.existsByIdAndRequesterId(103L, player.getId())).thenReturn(false);
        for (var link : List.of(
                new Object[] { SupportLinkedEntityType.GAME_SESSION, 100L },
                new Object[] { SupportLinkedEntityType.GAME_TICKET, 101L },
                new Object[] { SupportLinkedEntityType.PRIZE_ENTITLEMENT, 102L },
                new Object[] { SupportLinkedEntityType.SUPPORT_TICKET, 103L })) {
            var request = new SupportTicketCreateRequest("Help", "Details", SupportTicketCategory.OTHER,
                    SupportTicketPriority.NORMAL, (SupportLinkedEntityType) link[0], (Long) link[1], null);
            assertThrows(BadRequestException.class,
                    () -> service.createTicket(new BingoUserPrincipal(player), request, "link-key"));
        }
    }

    @Test
    void sameKeyPlayerReplyReplaysWithoutCreatingAnotherMessage() {
        when(requestHashService.hash(any(), any(), any())).thenReturn("reply-hash");
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        when(userRepository.findActiveStaffWithPermission(any(), any(), any())).thenReturn(List.of());
        when(supportMessageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(11L)).thenReturn(List.of());
        final IdempotentResult<?>[] cached = { null };
        when(idempotencyService.execute(any(), any(), any(), any(), any(Integer.class),
                eq(SupportTicketResponse.class), any())).thenAnswer(invocation -> {
                    if (cached[0] == null) {
                        var response = ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get();
                        cached[0] = new IdempotentResult<>(200, response);
                    }
                    return cached[0];
                });

        var principal = new BingoUserPrincipal(player);
        var request = new SupportTicketMessageRequest("  Still need help  ");
        service.addMessage(principal, 11L, request, "stable-reply-key");
        service.addMessage(principal, 11L, request, "stable-reply-key");

        verify(supportMessageRepository, times(1)).save(any());
        verify(idempotencyService, times(2)).execute(eq(player.getId()), eq("stable-reply-key"), eq("reply-hash"),
                any(), eq(HttpStatus.OK.value()), eq(SupportTicketResponse.class), any());
    }

    @Test
    void playerReplyPublishesStaffNotificationForAfterCommitDelivery() {
        User support = User.create("251911000004", "Support", "pw", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
        support.replaceStaffRoles(Set.of(supportStaffRole(Instant.parse("2026-01-01T00:00:00Z"))));
        support.setEmail("support@example.test");
        ReflectionTestUtils.setField(support, "id", 4L);
        when(requestHashService.hash(any(), any(), any())).thenReturn("reply-hash");
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        when(userRepository.findActiveStaffWithPermission(any(), any(), any())).thenReturn(List.of(support));
        when(supportMessageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(11L)).thenReturn(List.of());
        when(idempotencyService.execute(any(), any(), any(), any(), any(Integer.class),
                eq(SupportTicketResponse.class), any())).thenAnswer(invocation ->
                        new IdempotentResult<>(200,
                                ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get()));

        service.addMessage(new BingoUserPrincipal(player), 11L,
                new SupportTicketMessageRequest("Need help"), "reply-notification-key");

        org.mockito.ArgumentCaptor<SupportTicketNotificationEvent> event =
                org.mockito.ArgumentCaptor.forClass(SupportTicketNotificationEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertEquals("support@example.test", event.getValue().email());
        assertEquals(11L, event.getValue().ticketId());
        assertEquals("A player replied to a support ticket.", event.getValue().headline());
    }

    @Test
    void closedTicketsRejectPlayerRepliesAndReopeningClearsCurrentResolution() {
        ticket.setStatus(SupportTicketStatus.CLOSED);
        when(requestHashService.hash(any(), any(), any())).thenReturn("hash");
        when(idempotencyService.execute(any(), any(), any(), any(), any(Integer.class),
                eq(SupportTicketResponse.class), any())).thenAnswer(invocation ->
                        new IdempotentResult<>(invocation.getArgument(4),
                                ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get()));
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        assertThrows(com.bakaroo.bingo.backend.common.exception.ConflictException.class,
                () -> service.addMessage(new BingoUserPrincipal(player), 11L,
                        new SupportTicketMessageRequest("Reply"), "closed-key"));
        verify(supportMessageRepository, times(0)).save(any());

        ticket.setStatus(SupportTicketStatus.RESOLVED);
        ticket.setResolutionSummary("Original resolution");
        Instant resolvedAt = Instant.parse("2026-01-02T00:00:00Z");
        ticket.setResolvedAt(resolvedAt);
        Instant previousUpdatedAt = Instant.parse("2026-01-01T00:00:00Z");
        ReflectionTestUtils.setField(ticket, "updatedAt", previousUpdatedAt);
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        service.updateStatus(11L, new BingoUserPrincipal(admin),
                new SupportTicketStatusUpdateRequest(SupportTicketStatus.OPEN, null), "open-key");
        ReflectionTestUtils.invokeMethod(ticket, "preUpdate");
        assertEquals(SupportTicketStatus.OPEN, ticket.getStatus());
        assertEquals(null, ticket.getResolutionSummary());
        assertEquals(null, ticket.getResolvedAt());
        assertEquals(null, ticket.getClosedAt());
        org.junit.jupiter.api.Assertions.assertTrue(ticket.getUpdatedAt().isAfter(previousUpdatedAt));
    }

    @Test
    void staffSearchUsesDatabasePagination() {
        PageRequest page = PageRequest.of(2, 10);
        when(supportTicketRepository.searchTickets("wallet", null, null, null, null, page))
                .thenReturn(new PageImpl<>(java.util.Collections.nCopies(10, ticket), page, 25));
        var result = service.searchTickets(" Wallet ", null, null, null, null, page);
        assertEquals(2, result.getNumber());
        assertEquals(30, result.getTotalElements());
        verify(supportTicketRepository, times(1)).searchTickets("wallet", null, null, null, null, page);
    }

    @Test
    void createsTicketsAndListsThemForTheRequester() {
                SupportMessage initialMessage = SupportMessage.create(ticket, player, "Need help", "op-1");
                ReflectionTestUtils.setField(initialMessage, "id", 23L);
                when(supportTicketRepository.save(any())).thenAnswer(invocation -> {
                        SupportTicket saved = invocation.getArgument(0);
                        ReflectionTestUtils.setField(saved, "id", 12L);
                        return saved;
                });
                when(supportMessageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
                when(supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(12L)).thenReturn(List.of(initialMessage));
        when(supportTicketRepository.findByRequesterIdOrderByCreatedAtDesc(player.getId(), PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(ticket)));

        var request = new SupportTicketCreateRequest("Wallet issue", "Need help", SupportTicketCategory.WALLET,
                SupportTicketPriority.HIGH, null, null, null);
        when(requestHashService.hash(any(), any(), any())).thenReturn("hash");
        when(idempotencyService.execute(eq(player.getId()), eq("create-key"), eq("hash"),
                any(), eq(HttpStatus.CREATED.value()), eq(SupportTicketResponse.class), any()))
                .thenAnswer(invocation -> new IdempotentResult<>(201,
                        ((java.util.function.Supplier<SupportTicketResponse>) invocation.getArgument(6)).get()));
        SupportTicketResponse response = service.createTicket(new BingoUserPrincipal(player), request, "create-key").body();

        assertEquals("Wallet issue", response.subject());
        assertEquals(1, response.messages().size());
        assertEquals(1, service.getMyTickets(new BingoUserPrincipal(player), PageRequest.of(0, 20)).content().size());
    }

    @Test
    void supportStaffCanAssignReplyAndCloseTickets() {
        User support = User.create("251911000004", "Support", "pw", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(),
                Instant.parse("2026-01-01T00:00:00Z"));
        support.replaceStaffRoles(Set.of(supportStaffRole(Instant.parse("2026-01-01T00:00:00Z"))));
        ReflectionTestUtils.setField(support, "id", 4L);

        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        when(userRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(support));
        SupportMessage firstReply = SupportMessage.create(ticket, player, "Initial", "op-3");
        ReflectionTestUtils.setField(firstReply, "id", 31L);
        SupportMessage secondReply = SupportMessage.create(ticket, support, "Working on it", "op-4");
        ReflectionTestUtils.setField(secondReply, "id", 32L);
        InternalNote note = InternalNote.create(ticket, support, "Internal only", "op-5");
        ReflectionTestUtils.setField(note, "id", 33L);

        when(supportMessageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(supportMessageRepository.findByTicketIdOrderByCreatedAtAsc(11L)).thenReturn(List.of(firstReply, secondReply));
        when(internalNoteRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(internalNoteRepository.findByTicketIdOrderByCreatedAtAsc(11L)).thenReturn(List.of(note));

        SupportTicketResponse assigned = service.assignTicket(11L, new BingoUserPrincipal(support),
                new SupportTicketAssignmentRequest(4L), "assign-key").body();
        assertEquals(SupportTicketStatus.IN_PROGRESS, assigned.status());

        SupportTicketResponse replied = service.addAdminReply(11L, new BingoUserPrincipal(support),
                new SupportTicketMessageRequest("Working on it"), "reply-key").body();
        assertEquals(2, replied.messages().size());
        assertEquals(SupportTicketStatus.WAITING_FOR_CUSTOMER, replied.status());

        SupportTicketResponse noted = service.addInternalNote(11L, new BingoUserPrincipal(support),
                new SupportTicketMessageRequest("Internal only"), "note-key").body();
        assertEquals(1, noted.internalNotes().size());

        SupportTicketResponse closed = service.updateStatus(11L, new BingoUserPrincipal(support),
                new SupportTicketStatusUpdateRequest(SupportTicketStatus.CLOSED, "Fixed"), "status-key").body();
        assertEquals(SupportTicketStatus.CLOSED, closed.status());
        verify(eventPublisher, times(2)).publishEvent(any(SupportTicketNotificationEvent.class));
        verify(playerNotifications).send(any(), eq("SUPPORT_TICKET_ASSIGNED"), any(), eq(player.getId()), any(), any());
        verify(playerNotifications).send(any(), eq("SUPPORT_TICKET_REPLIED"), any(), eq(player.getId()), any(), any());
        verify(playerNotifications).send(any(), eq("SUPPORT_TICKET_CLOSED"), any(), eq(player.getId()), any(), any());
        verify(playerNotifications, org.mockito.Mockito.never()).send(any(), eq("SUPPORT_TICKET_INTERNAL_NOTE"), any(), any(), any(), any());
    }

    private static StaffRole supportStaffRole(Instant now) {
        return new StaffRole("CUSTOMER_SUPPORT", "Customer support", "Support ticket access",
                true, Set.of(StaffPermission.SUPPORT_TICKET_VIEW, StaffPermission.SUPPORT_TICKET_RESPOND,
                        StaffPermission.SUPPORT_TICKET_RESOLVE), now);
    }

    @Test
    void rejectsAssignmentToPlayerAccounts() {
        when(supportTicketRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(ticket));
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(player));

        assertThrows(BadRequestException.class,
                () -> service.assignTicket(11L, new BingoUserPrincipal(admin),
                        new SupportTicketAssignmentRequest(1L), "bad-assign-key"));
    }
}
