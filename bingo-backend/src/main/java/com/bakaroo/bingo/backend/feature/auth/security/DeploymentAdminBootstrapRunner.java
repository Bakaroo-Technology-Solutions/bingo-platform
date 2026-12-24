package com.bakaroo.bingo.backend.feature.auth.security;

import java.util.Arrays;
import java.util.List;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;

@Component
@Profile("prod")
@Order(10)
public class DeploymentAdminBootstrapRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DeploymentAdminBootstrapRunner.class);
    private final DeploymentAdminBootstrapService service;
    private final String emails;

    public DeploymentAdminBootstrapRunner(DeploymentAdminBootstrapService service,
            @Value("${ADMIN_BOOTSTRAP_EMAILS:}") String emails) {
        this.service = service;
        this.emails = emails;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (emails.isBlank()) {
            throw new IllegalStateException("ADMIN_BOOTSTRAP_EMAILS is required for test and production deployments.");
        }
        // Validate the complete list before creating any accounts.
        List<String> identities = Arrays.stream(emails.split(",", -1))
                .map(DeploymentAdminBootstrapService::normalizeEmail).distinct().toList();
        log.info("Checking {} configured Admin bootstrap email address(es).", identities.size());
        int created = 0;
        for (String email : identities) {
            if (service.bootstrap(email)) created++;
        }
        log.info("Deployment admin bootstrap completed: {} created, {} existing identities skipped.",
                created, identities.size() - created);
    }
}
