package com.bakaroo.bingo.backend.feature.auth.security;

import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Runs only explicitly authorized initial provisioning or expired-invitation recovery. */
@Component
@Profile("prod")
@Order(10)
public class DeploymentAdminBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DeploymentAdminBootstrapRunner.class);
    private final DeploymentAdminBootstrapService service;
    private final boolean initialBootstrapEnabled;
    private final String emails;
    private final String initialOperator;
    private final String initialApprover;
    private final String initialIdentityVerificationReference;
    private final String initialApprovalReference;
    private final boolean recoveryEnabled;
    private final String recoveryOperator;
    private final String recoveryApprover;
    private final String recoveryIdentityVerificationReference;
    private final String recoveryApprovalReference;
    private final String recoveryReason;
    private final String deploymentEnvironment;

    public DeploymentAdminBootstrapRunner(DeploymentAdminBootstrapService service,
            @Value("${ADMIN_INITIAL_BOOTSTRAP_ENABLED:false}") boolean initialBootstrapEnabled,
            @Value("${ADMIN_BOOTSTRAP_EMAILS:}") String emails,
            @Value("${ADMIN_BOOTSTRAP_OPERATOR:}") String initialOperator,
            @Value("${ADMIN_BOOTSTRAP_APPROVER:}") String initialApprover,
            @Value("${ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE:}") String initialIdentityVerificationReference,
            @Value("${ADMIN_BOOTSTRAP_APPROVAL_REFERENCE:}") String initialApprovalReference,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_ENABLED:false}") boolean recoveryEnabled,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_OPERATOR:}") String recoveryOperator,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_APPROVER:}") String recoveryApprover,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_IDENTITY_VERIFICATION_REFERENCE:}") String recoveryIdentityVerificationReference,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_APPROVAL_REFERENCE:}") String recoveryApprovalReference,
            @Value("${ADMIN_BOOTSTRAP_RECOVERY_REASON:}") String recoveryReason,
            @Value("${DEPLOY_ENVIRONMENT:}") String deploymentEnvironment) {
        this.service = service;
        this.initialBootstrapEnabled = initialBootstrapEnabled;
        this.emails = emails;
        this.initialOperator = initialOperator;
        this.initialApprover = initialApprover;
        this.initialIdentityVerificationReference = initialIdentityVerificationReference;
        this.initialApprovalReference = initialApprovalReference;
        this.recoveryEnabled = recoveryEnabled;
        this.recoveryOperator = recoveryOperator;
        this.recoveryApprover = recoveryApprover;
        this.recoveryIdentityVerificationReference = recoveryIdentityVerificationReference;
        this.recoveryApprovalReference = recoveryApprovalReference;
        this.recoveryReason = recoveryReason;
        this.deploymentEnvironment = deploymentEnvironment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (initialBootstrapEnabled && recoveryEnabled) {
            throw new IllegalStateException("Initial administrator bootstrap and invitation recovery are separate operations.");
        }
        // Existing immutable bootstrap evidence is authoritative. Reconcile it before
        // examining one-time provisioning controls, which may have been removed after setup.
        if (service.isInitialBootstrapCompleted()) {
            int repairedRecipients = service.reconcileInitialBootstrapAuthorization();
            log.info("Initial administrator authorization verified: repairedRecipients={}", repairedRecipients);
            if (recoveryEnabled) {
                boolean resent = service.resendExpiredInitialInvitation(
                        recoveryOperator, recoveryApprover, recoveryIdentityVerificationReference,
                        recoveryApprovalReference, recoveryReason);
                log.info("Initial administrator invitation recovery completed: resent={}", resent);
            }
            return;
        }
        if (!List.of("test", "prod").contains(deploymentEnvironment.trim().toLowerCase())
                && (initialBootstrapEnabled || recoveryEnabled || !emails.isBlank())) {
            throw new IllegalStateException(
                    "Administrator bootstrap controls require DEPLOY_ENVIRONMENT=test or prod.");
        }
        if ("test".equalsIgnoreCase(deploymentEnvironment.trim()) && recoveryEnabled) {
            throw new IllegalStateException(
                    "Initial administrator invitation recovery is production-only.");
        }
        if ("test".equalsIgnoreCase(deploymentEnvironment.trim()) && !emails.isBlank()
                && !initialBootstrapEnabled && !recoveryEnabled) {
            throw new IllegalStateException(
                    "Test ADMIN_BOOTSTRAP_EMAILS requires the one-time bootstrap or recovery control to be enabled.");
        }
        if (!initialBootstrapEnabled && !recoveryEnabled) {
            return;
        }
        if (recoveryEnabled) {
            service.resendExpiredInitialInvitation(
                    recoveryOperator, recoveryApprover, recoveryIdentityVerificationReference,
                    recoveryApprovalReference, recoveryReason);
            return;
        }

        List<String> identities = Arrays.stream(emails.split(",", -1))
                .map(DeploymentAdminBootstrapService::normalizeEmail)
                .toList();
        if (identities.isEmpty() || identities.size() > 2
                || identities.stream().distinct().count() != identities.size()) {
            throw new IllegalStateException(
                    "Initial administrator bootstrap requires one or two distinct configured email addresses.");
        }
        boolean created = service.initializeInitialAdministrators(
                identities, initialOperator, initialApprover,
                initialIdentityVerificationReference, initialApprovalReference);
        log.info("Initial administrator bootstrap completed: created={}, recipients={}", created, identities.size());
    }
}
