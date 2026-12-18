package com.paymentsim;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaAndContextTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void contextLoadsAndFlywayAppliesInnoDbSchema() {
        List<String> engines = jdbcTemplate.queryForList(
                "SELECT ENGINE FROM information_schema.TABLES " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'transactions'",
                String.class
        );
        assertThat(engines).containsExactly("InnoDB");

        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.TABLES " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN (" +
                "'transactions', 'idempotency_keys', 'webhook_events', " +
                "'dead_letter_queue', 'provider_transactions', " +
                "'reconciliation_reports', 'reconciliation_mismatches')",
                Integer.class
        );
        assertThat(tableCount).isEqualTo(7);
    }
}
