package com.nexusflow.platform.common.idempotency;

import com.nexusflow.platform.common.exception.NexusFlowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.Objects;

@Service
public class IdempotencyService {

    public record AcquisitionResult(boolean acquired, Long recordId, Integer replayStatus, String replayJson) {
        public static AcquisitionResult acquired(Long recordId) {
            return new AcquisitionResult(true, recordId, null, null);
        }

        public static AcquisitionResult replayed(int status, String json) {
            return new AcquisitionResult(false, null, status, json);
        }
    }

    private record ExistingRecord(
            Long id,
            String requestSha256,
            String executionStatus,
            Timestamp lockExpiresAt,
            Integer httpStatus,
            String responseJson
    ) {}

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate requiresNewTx;
    private final int lockTtlSeconds;
    private final int retentionHours;

    public IdempotencyService(
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager,
            @Value("${nexusflow.idempotency.lock-ttl-seconds:60}") int lockTtlSeconds,
            @Value("${nexusflow.idempotency.retention-hours:48}") int retentionHours) {
        this.jdbcTemplate = jdbcTemplate;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lockTtlSeconds = lockTtlSeconds;
        this.retentionHours = retentionHours;
    }

    public AcquisitionResult acquireOrReplay(Long warehouseId, String scope, String idempotencyKey, String requestSha256) {
        return requiresNewTx.execute(status -> {
            try {
                KeyHolder keyHolder = new GeneratedKeyHolder();
                jdbcTemplate.update(con -> {
                    PreparedStatement ps = con.prepareStatement("""
                            INSERT INTO idempotency_records
                            (warehouse_id, endpoint_scope, idempotency_key, request_sha256, execution_status, lock_expires_at, expires_at)
                            VALUES (?, ?, ?, ?, 'IN_PROGRESS', DATE_ADD(NOW(6), INTERVAL ? SECOND), DATE_ADD(NOW(6), INTERVAL ? HOUR))
                            """, Statement.RETURN_GENERATED_KEYS);
                    ps.setLong(1, warehouseId);
                    ps.setString(2, scope);
                    ps.setString(3, idempotencyKey);
                    ps.setString(4, requestSha256);
                    ps.setInt(5, lockTtlSeconds);
                    ps.setInt(6, retentionHours);
                    return ps;
                }, keyHolder);
                Long id = Objects.requireNonNull(keyHolder.getKey()).longValue();
                return AcquisitionResult.acquired(id);
            } catch (DuplicateKeyException ex) {
                ExistingRecord existing = jdbcTemplate.queryForObject("""
                        SELECT id, request_sha256, execution_status, lock_expires_at, http_status, response_json
                        FROM idempotency_records
                        WHERE warehouse_id = ? AND endpoint_scope = ? AND idempotency_key = ?
                        """,
                        (rs, rowNum) -> new ExistingRecord(
                                rs.getLong("id"),
                                rs.getString("request_sha256"),
                                rs.getString("execution_status"),
                                rs.getTimestamp("lock_expires_at"),
                                (Integer) rs.getObject("http_status"),
                                rs.getString("response_json")
                        ),
                        warehouseId, scope, idempotencyKey);

                if (existing == null) {
                    throw new NexusFlowException(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_FLIGHT",
                            "Idempotency lock contention detected; retry shortly");
                }
                if (!existing.requestSha256().equals(requestSha256)) {
                    throw new NexusFlowException(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_PAYLOAD_MISMATCH",
                            "Idempotency-Key reused with a different request payload");
                }
                if ("COMPLETED".equals(existing.executionStatus())) {
                    int httpStatus = existing.httpStatus() != null ? existing.httpStatus() : HttpStatus.OK.value();
                    return AcquisitionResult.replayed(httpStatus, existing.responseJson());
                }

                int reclaimed = jdbcTemplate.update("""
                        UPDATE idempotency_records
                        SET lock_expires_at = DATE_ADD(NOW(6), INTERVAL ? SECOND)
                        WHERE id = ? AND execution_status = 'IN_PROGRESS' AND lock_expires_at <= NOW(6)
                        """, lockTtlSeconds, existing.id());
                if (reclaimed == 1) {
                    return AcquisitionResult.acquired(existing.id());
                }
                throw new NexusFlowException(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_FLIGHT",
                        "A request with this Idempotency-Key is currently in flight");
            }
        });
    }

    public void markCompleted(Long recordId, int httpStatus, String responseJson) {
        if (recordId == null) {
            return;
        }
        String sanitizedJson = (responseJson == null || responseJson.isBlank()) ? null : responseJson;
        requiresNewTx.executeWithoutResult(status ->
                jdbcTemplate.update("""
                        UPDATE idempotency_records
                        SET execution_status = 'COMPLETED', http_status = ?, response_json = ?
                        WHERE id = ?
                        """, httpStatus, sanitizedJson, recordId)
        );
    }

    public void releaseInProgress(Long recordId) {
        if (recordId == null) {
            return;
        }
        requiresNewTx.executeWithoutResult(status ->
                jdbcTemplate.update("""
                        DELETE FROM idempotency_records
                        WHERE id = ? AND execution_status = 'IN_PROGRESS'
                        """, recordId)
        );
    }
}
