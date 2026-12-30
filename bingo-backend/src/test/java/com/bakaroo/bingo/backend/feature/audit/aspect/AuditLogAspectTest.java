package com.bakaroo.bingo.backend.feature.audit.aspect;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayExceptionReviewService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AuditLogAspectTest {

    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final AuditLogAspect aspect = new AuditLogAspect(auditLogService, new ObjectMapper(), userRepository);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void recordsSanitizedArgumentsAndResultForSuccessfulMutation() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("updateSessionState", Long.class, ChangeRequest.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { 91L, new ChangeRequest("CLOSED", "do-not-store") });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "sessionId", "request" });
        when(joinPoint.proceed()).thenReturn(new ChangeResult(91L, "CLOSED"));

        Object result = aspect.recordMutations(joinPoint);

        assertThat(result).isEqualTo(new ChangeResult(91L, "CLOSED"));
        ArgumentCaptor<Map<String, Object>> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(isNull(), eq("UPDATE_SESSION_STATE"), eq("ChangeResult"), eq(91L), isNull(), any(),
                metadataCaptor.capture());
        Map<String, Object> metadata = metadataCaptor.getValue();
        assertThat(metadata).containsEntry("outcome", "SUCCESS").containsEntry("method", "updateSessionState");

        String json = new ObjectMapper().writeValueAsString(metadata);
        assertThat(json).contains("CLOSED").contains("password").contains("[REDACTED]");
        assertThat(json).doesNotContain("do-not-store");
    }

    @Test
    void recordsWalletAdjustmentsAsAuditedMutations() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("adjustPlayerWallet", Long.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { 91L });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "playerId" });
        when(joinPoint.proceed()).thenReturn(new ChangeResult(91L, "1.25"));

        aspect.recordMutations(joinPoint);

        verify(auditLogService).record(isNull(), eq("ADJUST_PLAYER_WALLET"), eq("ChangeResult"), eq(91L), isNull(),
                any(), any());
    }

    @Test
    void doesNotAuditListingOpenGatewayExceptions() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = PaymentGatewayExceptionReviewService.class.getMethod("listOpenCases");
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new PaymentGatewayExceptionReviewService(mock(JdbcTemplate.class)));
        when(joinPoint.getArgs()).thenReturn(new Object[0]);
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[0]);
        when(joinPoint.proceed()).thenReturn(java.util.List.of());

        aspect.recordMutations(joinPoint);

        verifyNoInteractions(auditLogService);
    }

    @Test
    void doesNotAuditExplicitlyExcludedScheduledPollers() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("activateDuePolicies", Instant.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { Instant.now() });
        when(signature.getMethod()).thenReturn(method);
        when(joinPoint.proceed()).thenReturn(null);

        aspect.recordMutations(joinPoint);

        verifyNoInteractions(auditLogService);
    }

    @Test
    void doesNotAuditInMemoryAutomaticClaimHealthSnapshots() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = ScheduledProcessHealthRegistry.class.getMethod(
                "recordAutomaticClaimSweep", int.class, int.class, int.class, int.class,
                long.class, Long.class, int.class, int.class, long.class, Instant.class, Instant.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new ScheduledProcessHealthRegistry());
        when(joinPoint.getArgs()).thenReturn(new Object[] {
                1, 1, 0, 0, 0L, 0L, 0, 0, 1L, Instant.now(), Instant.now()
        });
        when(signature.getMethod()).thenReturn(method);
        when(joinPoint.proceed()).thenReturn(null);

        aspect.recordMutations(joinPoint);

        verifyNoInteractions(auditLogService);
    }

    @Test
    void doesNotLogCommittedSuccessWhenTransactionRollsBack() throws Throwable {
        Logger logger = (Logger) LoggerFactory.getLogger(AuditLogAspect.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("adjustPlayerWallet", Long.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { 91L });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "playerId" });
        when(joinPoint.proceed()).thenReturn(new ChangeResult(91L, "1.25"));

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            aspect.recordMutations(joinPoint);
            assertThat(appender.list).noneMatch(event -> "Business operation committed".equals(event.getMessage()));
            for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
            assertThat(appender.list).noneMatch(event -> "Business operation committed".equals(event.getMessage()));
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void recordsSignupRewardGrants() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("grantForNewPlayer");
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[0]);
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[0]);
        when(joinPoint.proceed()).thenReturn(null);

        aspect.recordMutations(joinPoint);

        verify(auditLogService).record(
                isNull(),
                eq("GRANT_FOR_NEW_PLAYER"),
                any(),
                isNull(),
                isNull(),
                any(),
                any());
    }

    @Test
    void recordsBatchExecutionRestartsAsAuditedMutations() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("restartJob", Long.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { 91L });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "executionId" });
        when(joinPoint.proceed()).thenReturn(new ChangeResult(91L, "STARTING"));

        aspect.recordMutations(joinPoint);

        verify(auditLogService).record(
                isNull(),
                eq("RESTART_JOB"),
                eq("ChangeResult"),
                eq(91L),
                isNull(),
                any(),
                any());
    }

    @Test
    void recordsFailureOutcomeAndRethrowsTheOriginalFailure() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("deleteSession", Long.class);
        IllegalStateException failure = new IllegalStateException("operation rejected");
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { 91L });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "sessionId" });
        when(joinPoint.proceed()).thenThrow(failure);

        assertThatThrownBy(() -> aspect.recordMutations(joinPoint)).isSameAs(failure);

        ArgumentCaptor<Map<String, Object>> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordFailure(isNull(), eq("DELETE_SESSION"), eq("MutationService"), eq(91L), isNull(),
                any(), metadataCaptor.capture());
        Map<String, Object> metadata = metadataCaptor.getValue();
        assertThat(metadata).containsEntry("outcome", "FAILURE").containsEntry("errorType", "IllegalStateException");
    }

    @Test
    void attributesSuccessfulLoginToTheReturnedUserAndRedactsTheToken() throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        Method method = MutationService.class.getMethod("login", LoginRequest.class);
        User actor = mock(User.class);
        when(actor.getId()).thenReturn(7L);
        when(actor.getDisplayName()).thenReturn("Admin Example");
        when(actor.getRoles()).thenReturn(java.util.Set.of());
        when(actor.getIdentityType()).thenReturn(UserIdentityType.STAFF);
        when(actor.isStaffIdentity()).thenReturn(true);
        StaffRole systemAdmin = mock(StaffRole.class);
        when(systemAdmin.getRoleKey()).thenReturn("SYSTEM_ADMIN");
        when(actor.getStaffRoles()).thenReturn(java.util.Set.of(systemAdmin));
        when(userRepository.findById(7L)).thenReturn(java.util.Optional.of(actor));
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getTarget()).thenReturn(new MutationService());
        when(joinPoint.getArgs()).thenReturn(new Object[] { new LoginRequest("admin@example.test", "hidden-password") });
        when(signature.getMethod()).thenReturn(method);
        when(signature.getParameterNames()).thenReturn(new String[] { "request" });
        when(joinPoint.proceed()).thenReturn(new AuthResult("hidden-token", new UserProfile(7L, "Admin Example")));

        aspect.recordMutations(joinPoint);

        ArgumentCaptor<Map<String, Object>> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(eq(actor), eq("LOGIN"), eq("User"), eq(7L), isNull(), any(),
                metadataCaptor.capture());
        String json = new ObjectMapper().writeValueAsString(metadataCaptor.getValue());
        assertThat(json).contains("Admin Example").contains("[REDACTED]").doesNotContain("hidden-token")
                .doesNotContain("hidden-password").contains("SYSTEM_ADMIN");
    }

    public static class MutationService {
        public ChangeResult updateSessionState(Long sessionId, ChangeRequest request) {
            return new ChangeResult(sessionId, request.getState());
        }

        public void deleteSession(Long sessionId) {
        }

        @AuditLogExcluded
        public void activateDuePolicies(Instant now) {
        }

        public ChangeResult adjustPlayerWallet(Long playerId) {
            return new ChangeResult(playerId, "1.25");
        }

        public AuthResult login(LoginRequest request) {
            return null;
        }

        public void grantForNewPlayer() {
        }

        public ChangeResult restartJob(Long executionId) {
            return new ChangeResult(executionId, "STARTING");
        }
    }

    public static class ChangeRequest {
        private final String state;
        private final String password;

        public ChangeRequest(String state, String password) {
            this.state = state;
            this.password = password;
        }

        public String getState() {
            return state;
        }

        public String getPassword() {
            return password;
        }
    }

    public record ChangeResult(Long id, String state) {
    }

    public record LoginRequest(String email, String password) {
    }

    public record UserProfile(Long id, String displayName) {
    }

    public record AuthResult(String accessToken, UserProfile user) {
    }
}
