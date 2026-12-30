package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.game.controller.AdminGameController;
import com.bakaroo.bingo.backend.feature.game.dto.HistoricalClaimRecoveryProcessRequest;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.HashSet;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminGameAuthorizationTest {

    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(TestConfig.class);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    @Test
    void staffWithViewPermissionsCanReadGameDetailsNeededForClaimReview() throws Exception {
        authenticate("STAFF_IDENTITY", "GAME_SESSION_VIEW", "GAME_TICKET_VIEW");
        AdminGameController controller = context.getBean(AdminGameController.class);
        BingoGameService service = context.getBean(BingoGameService.class);
        GameSessionRepository sessions = context.getBean(GameSessionRepository.class);
        TicketRepository tickets = context.getBean(TicketRepository.class);
        UserRepository users = context.getBean(UserRepository.class);

        when(sessions.existsById(17L)).thenReturn(true);
        when(users.findById(88L)).thenReturn(Optional.of(User.create(
                "+251911000088", "Player", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.now())));
        when(tickets.findByOwnerIdOrderByPurchasedAtDesc(88L, Pageable.unpaged())).thenReturn(Page.empty());
        when(tickets.searchBySessionId(17L, null, null, null, Pageable.unpaged())).thenReturn(Page.empty());

        // Support can use the scoped player/session ticket lookup workflows.
        assertThat(service.getAdminPlayerTickets(88L, Pageable.unpaged()).getContent()).isEmpty();
        assertThat(service.getAdminSessionTickets(17L, null, Pageable.unpaged()).getContent()).isEmpty();

        when(sessions.findById(17L)).thenReturn(Optional.empty());
        when(tickets.findById(23L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.session(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> controller.sessionWinners(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> controller.ticket(23L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> service.getSession(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> service.getSessionWinners(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> service.getAdminTicket(23L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThat(AdminGameController.class.getMethod("winClaim", Long.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('GAME_CLAIM_REVIEW')");
        assertThat(AdminGameController.class.getMethod("prizeEntitlement", Long.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('GAME_CLAIM_REVIEW')");

    }

    @Test
    void adminPassesBothApiAndServiceAuthorizationChecks() {
        authenticate("STAFF_IDENTITY", "GAME_SESSION_VIEW", "GAME_TICKET_VIEW");
        AdminGameController controller = context.getBean(AdminGameController.class);
        GameSessionRepository sessions = context.getBean(GameSessionRepository.class);
        TicketRepository tickets = context.getBean(TicketRepository.class);
        when(sessions.findById(17L)).thenReturn(Optional.empty());
        when(tickets.findById(23L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.session(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> controller.sessionWinners(17L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
        assertThatThrownBy(() -> controller.ticket(23L))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class);
    }

    @Test
    void supportCannotReadAdminOnlyGameDrawPolicySettings() throws NoSuchMethodException {
        authenticate("STAFF_IDENTITY");
        AdminGameController controller = context.getBean(AdminGameController.class);

        assertThatThrownBy(controller::gameDrawPolicy)
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThat(AdminGameController.class.getMethod("gameDrawPolicy")
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('GAME_POLICY_MANAGE')");
    }

    @Test
    void supportCannotReadOrChangePrizeCreditControl() throws NoSuchMethodException {
        authenticate("STAFF_IDENTITY");
        AdminGameController controller = context.getBean(AdminGameController.class);

        assertThatThrownBy(controller::prizeCreditControl)
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.updatePrizeCreditControl(null, null))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.settlementReconciliation(17L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThat(AdminGameController.class.getMethod("prizeCreditControl")
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')");
        assertThat(AdminGameController.class.getMethod("settlementReconciliation", Long.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('FINANCE_LEDGER_VIEW')");
        assertThat(AdminGameController.class.getMethod("updatePrizeCreditControl",
                BingoUserPrincipal.class,
                com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditControlRequest.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')");
        assertThat(AdminGameController.class.getMethod("recoverHistoricalPrizeCredit", Long.class,
                BingoUserPrincipal.class,
                com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditRecoveryRequest.class, String.class)
                .getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value())
                .isEqualTo("hasAuthority('FINANCE_PRIZE_CREDIT_CONTROL')");
    }

    @Test
    void playerCannotReadAdminGameRecordsAtApiOrServiceBoundaries() {
        authenticate("ROLE_PLAYER");
        AdminGameController controller = context.getBean(AdminGameController.class);
        BingoGameService service = context.getBean(BingoGameService.class);
        GameSessionRepository sessions = context.getBean(GameSessionRepository.class);
        TicketRepository tickets = context.getBean(TicketRepository.class);

        assertThatThrownBy(() -> controller.session(17L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.sessionWinners(17L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.ticket(23L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.assessHistoricalWinClaims(principal(UserIdentityType.PLAYER), 0, 20))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.historicalWinClaimAssessment(1L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> controller.processHistoricalWinClaimAssessment(
                1L, principal(UserIdentityType.PLAYER),
                new HistoricalClaimRecoveryProcessRequest("a".repeat(64))))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> service.getSession(17L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> service.getSessionWinners(17L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> service.getAdminTicket(23L))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        assertThatThrownBy(() -> service.getAdminPlayerTickets(88L, Pageable.unpaged()))
                .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);

        verify(sessions, never()).findById(17L);
        verify(tickets, never()).findById(23L);
        verify(tickets, never()).findByOwnerIdOrderByPurchasedAtDesc(88L, Pageable.unpaged());
    }

    @Test
    void adminMutationServiceBoundaryRejectsAnonymousPlayerAndSupport() {
        BingoGameService service = context.getBean(BingoGameService.class);
        assertThatThrownBy(() -> service.createRoomForAdmin(null, null))
                .isInstanceOf(AccessDeniedException.class);
        for (UserIdentityType identityType : List.of(UserIdentityType.PLAYER, UserIdentityType.STAFF)) {
            var user = principal(identityType);
            assertThatThrownBy(() -> service.createRoomForAdmin(user, null))
                    .as("%s without permissions cannot create game rooms", identityType).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.updateRoomForAdmin(user, 1L, null))
                    .as("%s without permissions cannot edit game rooms", identityType).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.createSessionForAdmin(user, 1L, null, "test-key"))
                    .as("%s without permissions cannot create game sessions", identityType).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.updateSessionForAdmin(user, 1L, null, "test-key"))
                    .as("%s without permissions cannot edit game sessions", identityType).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.updateSessionStateForAdmin(user, 1L,
                    new GameSessionStateUpdateRequest(GameSessionState.OPEN, 1L), "test-key"))
                    .as("%s without permissions cannot change game session state", identityType).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.triggerAutomaticDraw(1L, user, "test-key"))
                    .as("%s without permissions cannot trigger game draws", identityType).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void adminIdentityPassesAdminMutationServiceBoundary() {
        BingoGameService service = context.getBean(BingoGameService.class);
        // Null request reaches the existing request validation after role authorization.
        assertThatThrownBy(() -> service.createRoomForAdmin(principal(UserIdentityType.STAFF, "GAME_ROOM_MANAGE"), null))
                .isNotInstanceOf(AccessDeniedException.class);
    }

    @Test
    void roomMutationApiRoleMatrixIsAnonymousPlayerSupportDeniedAndAdminAllowed() {
        AdminGameController controller = context.getBean(AdminGameController.class);
        assertThatThrownBy(() -> controller.createRoom(null, null))
                .isInstanceOf(org.springframework.security.core.AuthenticationException.class);

        for (UserIdentityType identityType : List.of(UserIdentityType.PLAYER, UserIdentityType.STAFF)) {
            authenticate(identityType == UserIdentityType.PLAYER ? "ROLE_PLAYER" : "STAFF_IDENTITY");
            assertThatThrownBy(() -> controller.createRoom(principal(identityType), null))
                    .as("%s without permissions cannot use staff room mutations", identityType)
                    .isInstanceOf(org.springframework.security.authorization.AuthorizationDeniedException.class);
        }

        authenticate("STAFF_IDENTITY", "GAME_ROOM_MANAGE");
        assertThatThrownBy(() -> controller.createRoom(principal(UserIdentityType.STAFF, "GAME_ROOM_MANAGE"), null))
                .isNotInstanceOf(AccessDeniedException.class);
    }

    private static BingoUserPrincipal principal(UserIdentityType identityType, String... permissionKeys) {
        Set<UserRole> roles = identityType == UserIdentityType.PLAYER ? Set.of(UserRole.PLAYER) : Set.of();
        User user = User.create("+251911000000", "Test", "hash", AccountStatus.ACTIVE,
                identityType, roles, Instant.now());
        Set<StaffPermission> permissions = new HashSet<>();
        for (String permissionKey : permissionKeys) {
            permissions.add(StaffPermission.valueOf(permissionKey));
        }
        if (!permissions.isEmpty()) {
            user.replaceStaffRoles(Set.of(new StaffRole(
                    "TEST_ROLE", "Test role", "Role used in authorization tests", false, permissions, Instant.now())));
        }
        return new BingoUserPrincipal(user);
    }

    private static void authenticate(String... authorities) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated("test", null,
                java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
        var securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(securityContext);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class TestConfig {
        @Bean
        GameSessionRepository sessions() {
            return mock(GameSessionRepository.class);
        }

        @Bean
        TicketRepository tickets() {
            return mock(TicketRepository.class);
        }

        @Bean
        UserRepository users() {
            return mock(UserRepository.class);
        }

        @Bean
        BingoGameService bingoGameService(
                GameSessionRepository sessions, TicketRepository tickets, UserRepository users) {
            return new BingoGameService(
                    null, sessions, tickets,
                    null, null, null, users, null, null,
                    null, null, null, null, null,
                    null, null, null,
                    null, null, null,
                    null, null,
                    mock(org.springframework.transaction.PlatformTransactionManager.class), null,
                    mock(com.bakaroo.bingo.backend.feature.audit.service.AuditLogService.class), null,
                    mock(com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService.class), null,
                    null, null, null, null,
                    mock(com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService.class));
        }

        @Bean
        AdminGameController adminGameController(BingoGameService gameService) {
            return new AdminGameController(gameService, null, null);
        }
    }
}
