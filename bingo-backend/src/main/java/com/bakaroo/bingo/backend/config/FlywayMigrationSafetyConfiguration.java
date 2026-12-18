package com.bakaroo.bingo.backend.config;

import org.flywaydb.core.api.callback.Callback;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FlywayMigrationSafetyConfiguration {

    @Bean
    Callback v59MigrationSafetyCallback() {
        return new V59MigrationSafetyCallback();
    }

    @Bean
    FlywayConfigurationCustomizer flywayMigrationSafetyCustomizer(Callback v59MigrationSafetyCallback) {
        return configuration -> configuration.callbacks(v59MigrationSafetyCallback);
    }
}
