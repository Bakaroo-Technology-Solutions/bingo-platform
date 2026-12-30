package com.bakaroo.bingo.backend.feature.auth.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;

class DeploymentAdminBootstrapRunnerTest {
    private final DeploymentAdminBootstrapService service = mock(DeploymentAdminBootstrapService.class);

    @Test
    void completedBootstrapIgnoresRemovedOrChangedDeploymentConfiguration() {
        when(service.isInitialBootstrapCompleted()).thenReturn(true);

        runner(true, "invalid email,also invalid", false, "").run(null);

        verify(service).isInitialBootstrapCompleted();
        verify(service).reconcileInitialBootstrapAuthorization();
        verifyNoMoreInteractions(service);
    }

    @Test
    void disabledBootstrapDoesNothingOnOrdinaryStartup() {
        when(service.isInitialBootstrapCompleted()).thenReturn(false);

        runner(false, "", false).run(null);

        verify(service).isInitialBootstrapCompleted();
        verifyNoMoreInteractions(service);
    }

    @Test
    void explicitlyEnabledInitialBootstrapCreatesOnlyOneAccountWithAuthorizationEvidence() {
        when(service.isInitialBootstrapCompleted()).thenReturn(false);

        runner(true, " Admin@Example.test ", false).run(null);

        verify(service).isInitialBootstrapCompleted();
        verify(service).initializeInitialAdministrators(
                java.util.List.of("admin@example.test"), "bootstrap-operator", "security-approver", "IDV-1", "CHG-1");
        verifyNoMoreInteractions(service);
    }

    @Test
    void twoInitialAdministratorsUseTheSameIndependentlyAuthorizedBootstrap() {
        when(service.isInitialBootstrapCompleted()).thenReturn(false);

        runner(true, "first@example.test,second@example.test", false).run(null);

        verify(service).isInitialBootstrapCompleted();
        verify(service).initializeInitialAdministrators(
                java.util.List.of("first@example.test", "second@example.test"),
                "bootstrap-operator", "security-approver", "IDV-1", "CHG-1");
        verifyNoMoreInteractions(service);
    }

    @Test
    void malformedEmailIsRejectedBeforeBootstrapServiceWrites() {
        when(service.isInitialBootstrapCompleted()).thenReturn(false);

        assertThrows(IllegalArgumentException.class, () -> runner(true, "first@example.test,broken", false).run(null));

        verify(service).isInitialBootstrapCompleted();
        verifyNoMoreInteractions(service);
    }

    @Test
    void expiredInvitationRecoveryUsesItsOwnAuthorizedPath() {
        when(service.isInitialBootstrapCompleted()).thenReturn(true);

        runner(false, "", true).run(null);

        verify(service).isInitialBootstrapCompleted();
        verify(service).reconcileInitialBootstrapAuthorization();
        verify(service).resendExpiredInitialInvitation(
                "recovery-operator", "independent-approver", "IDV-2", "INC-2", "Expired initial invitation");
        verifyNoMoreInteractions(service);
    }

    @Test
    void bootstrapAndInvitationRecoveryCannotRunTogether() {
        assertThrows(IllegalStateException.class, () -> new DeploymentAdminBootstrapRunner(
                service, true, "admin@example.test", "bootstrap-operator", "security-approver",
                "IDV-1", "CHG-1", true, "recovery-operator", "independent-approver",
                "IDV-2", "INC-2", "Expired initial invitation", "prod").run(null));
        verifyNoInteractions(service);
    }

    @Test
    void testAllowsAuthorizedInitialBootstrapButRejectsRecoveryAndUnapprovedRecipients() {
        when(service.isInitialBootstrapCompleted()).thenReturn(false);

        runner(true, "admin@example.test", false, "test").run(null);

        verify(service).isInitialBootstrapCompleted();
        verify(service).initializeInitialAdministrators(
                java.util.List.of("admin@example.test"), "bootstrap-operator", "security-approver", "IDV-1", "CHG-1");
        verifyNoMoreInteractions(service);

        assertThrows(IllegalStateException.class,
                () -> runner(false, "", true, "test").run(null));
        assertThrows(IllegalStateException.class,
                () -> runner(false, "admin@example.test", false, "test").run(null));
        assertThrows(IllegalStateException.class,
                () -> runner(true, "admin@example.test", false, "").run(null));
    }

    private DeploymentAdminBootstrapRunner runner(boolean initialEnabled, String emails, boolean recoveryEnabled) {
        return runner(initialEnabled, emails, recoveryEnabled, "prod");
    }

    private DeploymentAdminBootstrapRunner runner(
            boolean initialEnabled, String emails, boolean recoveryEnabled, String deploymentEnvironment) {
        return new DeploymentAdminBootstrapRunner(
                service, initialEnabled, emails, "bootstrap-operator", "security-approver",
                "IDV-1", "CHG-1", recoveryEnabled, "recovery-operator", "independent-approver",
                "IDV-2", "INC-2", "Expired initial invitation", deploymentEnvironment);
    }
}
