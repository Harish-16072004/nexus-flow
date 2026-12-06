package com.nexusflow.platform.common.idempotency;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class IdempotencyCleanupJob {

    private final JdbcTemplate jdbcTemplate;

    public IdempotencyCleanupJob(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(fixedDelayString = "PT1H")
    @Transactional
    public int purgeExpiredRecords() {
        return jdbcTemplate.update("DELETE FROM idempotency_records WHERE expires_at < NOW(6) LIMIT 5000");
    }
}
