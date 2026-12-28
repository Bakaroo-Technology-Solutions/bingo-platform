package com.bakaroo.bingo.backend.feature.auth.security;

import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Runs the audited initial-admin invitation flow only against the local bingotest database. */
@Component
@Profile("dev & !prod")
@Order(10)
public class LocalAdminBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(LocalAdminBootstrapRunner.class);
    private final DataSource dataSource;
    private final DeploymentAdminBootstrapService bootstrap;
    private final boolean enabled;
    private final boolean developmentSeedEnabled;
    private final String emails;
    private final String operator;
    private final String approver;
    private final String identityReference;
    private final String approvalReference;

    public LocalAdminBootstrapRunner(
            DataSource dataSource,
            DeploymentAdminBootstrapService bootstrap,
            @Value("${app.dev.admin-bootstrap-enabled:false}") boolean enabled,
            @Value("${app.dev.seed-enabled:false}") boolean developmentSeedEnabled,
            @Value("${ADMIN_BOOTSTRAP_EMAILS:}") String emails,
            @Value("${ADMIN_BOOTSTRAP_OPERATOR:local-development-operator}") String operator,
            @Value("${ADMIN_BOOTSTRAP_APPROVER:local-development-approver}") String approver,
            @Value("${ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE:local-bingotest-bootstrap}")
                    String identityReference,
            @Value("${ADMIN_BOOTSTRAP_APPROVAL_REFERENCE:local-bingotest-bootstrap}") String approvalReference) {
        this.dataSource = dataSource;
        this.bootstrap = bootstrap;
        this.enabled = enabled;
        this.developmentSeedEnabled = developmentSeedEnabled;
        this.emails = emails;
        this.operator = operator;
        this.approver = approver;
        this.identityReference = identityReference;
        this.approvalReference = approvalReference;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) return;
        if (developmentSeedEnabled) {
            throw new IllegalStateException("Local admin bootstrap and development account seeding cannot both be enabled.");
        }
        try (Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            if (!url.matches("jdbc:mysql://(localhost|127\\.0\\.0\\.1):3307/bingotest(?:[?].*)?")) {
                throw new IllegalStateException("Local admin bootstrap is restricted to localhost:3307/bingotest.");
            }
        }
        List<String> recipients = Arrays.stream(emails.split(",", -1))
                .map(DeploymentAdminBootstrapService::normalizeEmail)
                .toList();
        if (recipients.isEmpty() || recipients.size() > 2
                || recipients.stream().distinct().count() != recipients.size()) {
            throw new IllegalStateException("Local admin bootstrap requires one or two distinct ADMIN_BOOTSTRAP_EMAILS.");
        }
        boolean created = bootstrap.initializeInitialAdministrators(
                recipients, operator, approver, identityReference, approvalReference);
        log.info("Local admin bootstrap complete: created={}, recipients={}", created, recipients.size());
    }
}
