package com.bakaroo.bingo.backend.feature.auth.security;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Revalidates the database-backed administrator after Flyway and explicit bootstrap complete. */
@Component
@Profile({"prod", "qa"})
@Order(20)
public class StaffRbacInitializationValidationRunner implements ApplicationRunner {
    private final DataSource dataSource;
    private final StaffRbacMigrationSafetyCallback validator;
    private final String bootstrapEmails;

    public StaffRbacInitializationValidationRunner(
            DataSource dataSource,
            StaffRbacMigrationSafetyCallback validator,
            @Value("${ADMIN_BOOTSTRAP_EMAILS:}") String bootstrapEmails) {
        this.dataSource = dataSource;
        this.validator = validator;
        this.bootstrapEmails = bootstrapEmails;
    }

    @Override
    public void run(ApplicationArguments args) {
        Set<String> normalizedEmails = bootstrapEmails.isBlank()
                ? Set.of()
                : Arrays.stream(bootstrapEmails.split(",", -1))
                        .map(DeploymentAdminBootstrapService::normalizeEmail)
                        .collect(Collectors.toUnmodifiableSet());
        try (Connection connection = dataSource.getConnection()) {
            validator.validateProductionStartup(connection, normalizedEmails);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to validate production staff RBAC initialization.", exception);
        }
    }
}
