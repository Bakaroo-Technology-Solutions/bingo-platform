package com.bakaroo.bingo.backend.feature.auth.security;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Validates current staff authorization after Flyway and explicit bootstrap complete. */
@Component
@Profile({"prod", "qa"})
@ConditionalOnExpression("'${app.qa.lane:standard}' != 'performance' && "
        + "'${app.qa.lane:standard}' != 'maven-integration' && "
        + "'${app.qa.lane:standard}' != 'local-functional'")
@Order(20)
public class StaffRbacInitializationValidationRunner implements ApplicationRunner {
    private final DataSource dataSource;
    private final StaffRbacMigrationSafetyCallback validator;

    public StaffRbacInitializationValidationRunner(
            DataSource dataSource,
            StaffRbacMigrationSafetyCallback validator) {
        this.dataSource = dataSource;
        this.validator = validator;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection connection = dataSource.getConnection()) {
            validator.validateProductionStartup(connection);
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to validate production staff RBAC initialization.", exception);
        }
    }
}
