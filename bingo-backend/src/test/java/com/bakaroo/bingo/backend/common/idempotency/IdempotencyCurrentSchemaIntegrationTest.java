package com.bakaroo.bingo.backend.common.idempotency;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ActiveProfiles("test")
class IdempotencyCurrentSchemaIntegrationTest extends MySqlIntegrationTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void currentSchemaKeepsActorScopedIdempotencyAfterAgentRemoval() {
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*)
                from information_schema.table_constraints
                where table_schema = database()
                  and table_name = 'idempotency_records'
                  and constraint_type = 'PRIMARY KEY'
                """, Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*)
                from information_schema.key_column_usage
                where table_schema = database()
                  and table_name = 'idempotency_records'
                  and constraint_name = 'PRIMARY'
                  and column_name = 'id'
                """, Integer.class));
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
                from flyway_schema_history
                where version = '59' and success = 1
                """, Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("""
                select count(*)
                from information_schema.tables
                where table_schema = database()
                  and table_name = 'payout_verification_records'
                """, Integer.class));
    }
}
