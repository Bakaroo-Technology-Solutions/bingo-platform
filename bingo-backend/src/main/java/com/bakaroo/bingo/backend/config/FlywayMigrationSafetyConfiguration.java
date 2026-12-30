package com.bakaroo.bingo.backend.config;

import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacMigrationSafetyCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FlywayMigrationSafetyConfiguration {

    @Bean
    V59MigrationSafetyCallback v59MigrationSafetyCallback() {
        return new V59MigrationSafetyCallback();
    }

    @Bean
    StaffRbacMigrationSafetyCallback staffRbacMigrationSafetyCallback(
            @Value("${app.rbac.migration-preflight.require-active-administrator:false}")
                    boolean requireActiveAdministrator,
            @Value("${ADMIN_INITIAL_BOOTSTRAP_ENABLED:false}") boolean initialBootstrapEnabled,
            @Value("${ADMIN_BOOTSTRAP_EMAILS:}") String bootstrapEmails,
            @Value("${ADMIN_BOOTSTRAP_OPERATOR:}") String authorizedOperator,
            @Value("${ADMIN_BOOTSTRAP_APPROVER:}") String approvingOperator,
            @Value("${ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE:}") String identityVerificationReference,
            @Value("${ADMIN_BOOTSTRAP_APPROVAL_REFERENCE:}") String approvalReference) {
        return new StaffRbacMigrationSafetyCallback(requireActiveAdministrator, initialBootstrapEnabled,
                bootstrapEmails, authorizedOperator, approvingOperator,
                identityVerificationReference, approvalReference);
    }

    @Bean
    FlywayConfigurationCustomizer flywayMigrationSafetyCustomizer(
            V59MigrationSafetyCallback v59MigrationSafetyCallback,
            StaffRbacMigrationSafetyCallback staffRbacMigrationSafetyCallback) {
        return configuration -> configuration.callbacks(v59MigrationSafetyCallback, staffRbacMigrationSafetyCallback);
    }
}
