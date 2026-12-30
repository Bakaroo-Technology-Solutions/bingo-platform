package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.config.GameDrawPolicyProperties;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyVersionResponse;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.Set;

class GameDrawPolicyServiceTest {
    private final GameDrawPolicyService service = new GameDrawPolicyService(
            mock(JdbcTemplate.class),
            mock(IdempotencyService.class),
            mock(RequestHashService.class),
            mock(AuditLogService.class),
            new GameDrawPolicyProperties(1, 300, 1, 75, 1, 3600, 1, 86400),
            mock(TransactionalStaffAuthorizationService.class));

    @Test
    void estimatesAllSeventyFiveCallsUsingTheConfiguredPauseSchedule() {
        var validation = service.validate(request(10, true, 10, 20, "Default cadence"));

        assertThat(validation.valid()).isTrue();
        assertThat(validation.estimatedDurationSeconds()).isEqualTo(810);
    }

    @Test
    void estimatesWithoutPeriodicPausesWhenDisabled() {
        var validation = service.validate(request(10, false, 10, 20, "No pauses"));

        assertThat(validation.valid()).isTrue();
        assertThat(validation.estimatedDurationSeconds()).isEqualTo(740);
    }

    @Test
    void rejectsIntervalsOutsideConfiguredBoundsAndMissingReasons() {
        var request = new GameDrawPolicyRequest(
                0,
                true,
                76,
                3601,
                86401,
                Instant.now().plusSeconds(60),
                " ");

        var validation = service.validate(request);

        assertThat(validation.valid()).isFalse();
        assertThat(validation.errors()).hasSize(5);
    }

    @Test
    void replaysAnExistingCreationBeforeRevalidatingAnExpiredEffectiveTime() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        RequestHashService hashes = mock(RequestHashService.class);
        AuditLogService audit = mock(AuditLogService.class);
        GameDrawPolicyService replayService = new GameDrawPolicyService(
                jdbc,
                idempotency,
                hashes,
                audit,
                new GameDrawPolicyProperties(1, 300, 1, 75, 1, 3600, 1, 86400),
                mock(TransactionalStaffAuthorizationService.class));
        User actor = mock(User.class);
        when(actor.getId()).thenReturn(7L);
        when(actor.getRoles()).thenReturn(Set.of());
        when(actor.isActive()).thenReturn(true);
        when(actor.isStaffIdentity()).thenReturn(true);
        when(actor.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_POLICY_MANAGE"));
        when(hashes.hash(anyString(), anyString(), any())).thenReturn("request-fingerprint");
        GameDrawPolicyVersionResponse originalResponse = new GameDrawPolicyVersionResponse(
                2, 10, true, 10, 20, 30, Instant.now().minusSeconds(60), "DRAFT", "Original request",
                7L, "Admin", Instant.now().minusSeconds(120), null, null, null, 7L, "Admin",
                Instant.now().minusSeconds(120));
        doReturn(new IdempotentResult<>(201, originalResponse))
                .when(idempotency)
                .execute(
                        eq(7L),
                        anyString(),
                        anyString(),
                        anyString(),
                        eq(201),
                        eq(GameDrawPolicyVersionResponse.class),
                        any());

        var result = replayService.createDraft(
                new BingoUserPrincipal(actor),
                new GameDrawPolicyRequest(
                        10, true, 10, 20, 30, Instant.now().minusSeconds(1), "Original request"),
                "existing-key");

        assertThat(result.body()).isSameAs(originalResponse);
        verifyNoInteractions(jdbc, audit);
    }

    private GameDrawPolicyRequest request(
            int standardSeconds,
            boolean pauseEnabled,
            int callsBetweenPauses,
            int pauseSeconds,
            String reason) {
        return new GameDrawPolicyRequest(
                standardSeconds,
                pauseEnabled,
                callsBetweenPauses,
                pauseSeconds,
                86400,
                Instant.now().plusSeconds(60),
                reason);
    }
}
