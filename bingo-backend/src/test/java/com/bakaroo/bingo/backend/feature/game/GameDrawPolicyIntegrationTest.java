package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.game.config.GameDrawPolicyProperties;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoPrizeConfigRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.service.GameDrawPolicyService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class GameDrawPolicyIntegrationTest extends MySqlIntegrationTest {
    @Autowired private GameDrawPolicyService drawPolicies;
    @Autowired private UserRepository users;
    @Autowired private StaffRoleRepository staffRoles;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BingoGameService games;
    @Autowired private GameSessionRepository sessions;
    @Autowired private TicketRepository tickets;
    @Autowired private IdempotencyService idempotency;
    @Autowired private RequestHashService hashes;
    @Autowired private AuditLogService audit;
    @Autowired private GameDrawPolicyProperties validationBounds;
    @Autowired private com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService
            staffAuthorization;

    @Test
    void persistsFuturePolicyVersionsAndRecoversTheirActivationWithoutChangingSessionSnapshots() {
        User admin = User.create(
                "2519" + UUID.randomUUID().toString().replace("-", "").substring(0, 9),
                "Draw policy admin",
                "unused",
                AccountStatus.ACTIVE,                UserIdentityType.STAFF,
                Set.of(),
                Instant.now());
        admin.replaceStaffRoles(Set.copyOf(staffRoles.findAllById(Set.of("SYSTEM_ADMIN", "GAME_OPERATOR"))));
        admin = users.saveAndFlush(admin);
        BingoUserPrincipal principal = new BingoUserPrincipal(admin);
        Instant firstEffectiveAt = Instant.now().plusSeconds(600);
        GameDrawPolicyRequest firstRequest =
                request(7, true, 6, 19, firstEffectiveAt, "Start with a shorter cadence");

        var firstDraft = drawPolicies.createDraft(principal, firstRequest, UUID.randomUUID().toString()).body();
        var firstScheduled = drawPolicies.activate(
                principal, firstDraft.version(), UUID.randomUUID().toString()).body();
        assertThat(firstScheduled.status()).isEqualTo("SCHEDULED");
        assertThat(drawPolicies.current().current().version()).isEqualTo(1);

        GameSession beforeEffectiveTime = new GameSession();
        drawPolicies.snapshotForSession(beforeEffectiveTime, firstEffectiveAt.minusSeconds(1));
        assertThat(beforeEffectiveTime.getDrawPolicyVersion()).isEqualTo(1);

        Instant firstStart = firstEffectiveAt.plusSeconds(1);
        drawPolicies.activateDuePolicies(firstStart);
        GameSession activeSession = new GameSession();
        drawPolicies.snapshotForSession(activeSession, firstStart);
        assertThat(activeSession.getDrawPolicyVersion()).isEqualTo(firstDraft.version());
        assertThat(activeSession.getDrawIntervalSeconds()).isEqualTo(7);
        assertThat(activeSession.isPeriodicPauseEnabled()).isTrue();
        assertThat(activeSession.getCallsBetweenPauses()).isEqualTo(6);
        assertThat(activeSession.getPeriodicPauseIntervalSeconds()).isEqualTo(19);

        var room = games.createRoom(roomRequest("Draw policy " + UUID.randomUUID()));
        var createdSession = games.createSession(
                room.id(),
                sessionRequest(Instant.now().plusSeconds(1200)));
        games.updateSessionState(
                createdSession.id(),
                new GameSessionStateUpdateRequest(GameSessionState.OPEN));
        Ticket ticket = new Ticket();
        ticket.setSession(sessions.findById(createdSession.id()).orElseThrow());
        ticket.setOwner(admin);
        ticket.setPublicTicketCode("POLICY-" + UUID.randomUUID().toString().substring(0, 10));
        ticket.setOperationId(UUID.randomUUID().toString());
        ticket.setGridJson("[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]");
        tickets.saveAndFlush(ticket);
        games.updateSessionState(
                createdSession.id(),
                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
        GameSession persistedSession = sessions.findById(createdSession.id()).orElseThrow();
        drawPolicies.snapshotForSession(persistedSession, firstStart);
        persistedSession.setStartedAt(firstStart);
        persistedSession = sessions.saveAndFlush(persistedSession);

        Instant secondEffectiveAt = firstEffectiveAt.plusSeconds(900);
        var secondDraft = drawPolicies.createDraft(
                principal,
                request(15, false, 10, 30, secondEffectiveAt, "Disable periodic pauses"),
                UUID.randomUUID().toString()).body();
        drawPolicies.activate(principal, secondDraft.version(), UUID.randomUUID().toString());

        GameDrawPolicyService recoveredService = new GameDrawPolicyService(
                jdbc,
                idempotency,
                hashes,
                audit,
                validationBounds,
                staffAuthorization);
        recoveredService.activateDuePolicies(secondEffectiveAt.plusSeconds(1));

        assertThat(activeSession.getDrawPolicyVersion()).isEqualTo(firstDraft.version());
        assertThat(activeSession.getDrawIntervalSeconds()).isEqualTo(7);
        assertThat(activeSession.isPeriodicPauseEnabled()).isTrue();
        GameSession recoveredSession = sessions.findById(createdSession.id()).orElseThrow();
        assertThat(recoveredSession.getDrawPolicyVersion()).isEqualTo(firstDraft.version());
        assertThat(recoveredSession.getDrawIntervalSeconds()).isEqualTo(7);
        assertThat(recoveredSession.isPeriodicPauseEnabled()).isTrue();
        assertThat(drawPolicies.history())
                .filteredOn(item -> item.version() == secondDraft.version())
                .singleElement()
                .extracting(item -> item.status())
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject(
                "select count(*) from game_draw_policy_versions where status='ACTIVE'",
                Integer.class)).isEqualTo(1);
    }

    private BingoRoomRequest roomRequest(String name) {
        return new BingoRoomRequest(
                name,
                "Draw policy test room",
                new BigDecimal("4.00"),
                "ETB",
                "Africa/Addis_Ababa",
                "0 0/30 * * * *",
                10,
                10,
                true,
                true,
                true,
                List.of(BingoPatternType.LINE),
                List.of(new BingoPrizeConfigRequest(
                        BingoPatternType.LINE,
                        new BigDecimal("10.00"),
                        PrizeSettlementPath.PLAYER_WALLET)),
                null);
    }

    private GameSessionRequest sessionRequest(Instant scheduledStartAt) {
        return new GameSessionRequest(
                "Draw policy session",
                scheduledStartAt,
                GameSessionState.DRAFT,
                new BigDecimal("4.00"),
                "ETB",
                10,
                10,
                true,
                true,
                List.of(BingoPatternType.LINE),
                List.of(new BingoPrizeConfigRequest(
                        BingoPatternType.LINE,
                        new BigDecimal("10.00"),
                        PrizeSettlementPath.PLAYER_WALLET)));
    }

    private GameDrawPolicyRequest request(
            int standardSeconds,
            boolean pauseEnabled,
            int callsBetweenPauses,
            int pauseSeconds,
            Instant effectiveAt,
            String reason) {
        return new GameDrawPolicyRequest(
                standardSeconds,
                pauseEnabled,
                callsBetweenPauses,
                pauseSeconds,
                86400,
                effectiveAt,
                reason);
    }
}
