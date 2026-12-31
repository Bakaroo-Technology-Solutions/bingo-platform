package com.bakaroo.bingo.backend.common.idempotency;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class FlywayV7MigrationIntegrationTest extends MySqlIntegrationTest {

    @Test
    void v7CreatesActorScopedIdempotencyAndPayoutConstraintsOnMysql() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway latest = migration(dataSource, null);
        Flyway throughV7 = migration(dataSource, MigrationVersion.fromVersion("7"));

        try {
            latest.clean();
            throughV7.migrate();
            JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(distinct index_name)
                    from information_schema.statistics
                    where table_schema = database()
                      and table_name = 'idempotency_records'
                      and index_name = 'uk_idempotency_records_actor_key'
                      and non_unique = 0
                    """, Integer.class));
            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(*)
                    from information_schema.statistics
                    where table_schema = database()
                      and table_name = 'payout_verification_records'
                      and index_name = 'uk_payout_verification_records_operation_id'
                      and non_unique = 0
                    """, Integer.class));
            String referencedTable = jdbcTemplate.queryForObject("""
                    select referenced_table_name
                    from information_schema.key_column_usage
                    where table_schema = database()
                      and table_name = 'payout_verification_records'
                      and constraint_name = 'fk_payout_verification_entitlement'
                    """, String.class);
            assertNotNull(referencedTable);
            assertEquals("bingo_prize_entitlements", referencedTable);
        } finally {
            latest.clean();
            latest.migrate();
        }
    }

    private static Flyway migration(DataSource dataSource, MigrationVersion target) {
        var configuration = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false);
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }
}
