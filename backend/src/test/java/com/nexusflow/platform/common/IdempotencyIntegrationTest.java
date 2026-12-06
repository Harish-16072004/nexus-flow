package com.nexusflow.platform.common;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.idempotency.IdempotencyService;
import com.nexusflow.platform.common.idempotency.Idempotent;
import com.nexusflow.platform.common.idempotency.PayloadHasher;
import com.nexusflow.platform.support.AbstractMySqlIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@Import(IdempotencyIntegrationTest.ProbeController.class)
class IdempotencyIntegrationTest extends AbstractMySqlIntegrationTest {

    @RestController
    static class ProbeController {
        static final AtomicInteger EXECUTIONS = new AtomicInteger(0);

        @PostMapping("/api/v1/test-idemp-probe")
        @ResponseStatus(HttpStatus.CREATED)
        @Idempotent(scope = "TEST_PROBE")
        public Map<String, Object> probe(@RequestBody Map<String, Object> body) {
            int count = EXECUTIONS.incrementAndGet();
            return Map.of("execution", count, "echo", body.get("item"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private PayloadHasher payloadHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void replaysCompletedResponseAndRejectsMismatchedPayload() throws Exception {
        ProbeController.EXECUTIONS.set(0);
        String key = UUID.randomUUID().toString();
        String payload = "{\"item\":\"SKU-100\"}";

        mockMvc.perform(post("/api/v1/test-idemp-probe")
                        .with(jwt().jwt(j -> j.subject("tester").claim("authorized_warehouses", List.of(101))))
                        .header("X-Warehouse-Id", "101")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.execution").value(1));

        // Replay with identical key and payload
        mockMvc.perform(post("/api/v1/test-idemp-probe")
                        .with(jwt().jwt(j -> j.subject("tester").claim("authorized_warehouses", List.of(101))))
                        .header("X-Warehouse-Id", "101")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.execution").value(1));

        assertThat(ProbeController.EXECUTIONS.get()).isEqualTo(1);

        // Reuse key with different payload -> 422
        mockMvc.perform(post("/api/v1/test-idemp-probe")
                        .with(jwt().jwt(j -> j.subject("tester").claim("authorized_warehouses", List.of(101))))
                        .header("X-Warehouse-Id", "101")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"item\":\"SKU-999\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    }

    @Test
    void rejectsActiveInFlightLockAndReclaimsStaleLock() throws Exception {
        String key = UUID.randomUUID().toString();
        String hash = payloadHasher.sha256Hex("{\"item\":\"stale\"}");

        IdempotencyService.AcquisitionResult first =
                idempotencyService.acquireOrReplay(101L, "STALE_TEST", key, hash);
        assertThat(first.acquired()).isTrue();

        // Active in-flight lock returns 409
        assertThatThrownBy(() -> idempotencyService.acquireOrReplay(101L, "STALE_TEST", key, hash))
                .isInstanceOf(NexusFlowException.class)
                .extracting("errorCode")
                .isEqualTo("IDEMPOTENCY_REQUEST_IN_FLIGHT");

        // Also verify HTTP 409 + Retry-After: 2 header via MockMvc when scope matches
        String httpKey = UUID.randomUUID().toString();
        String httpPayload = "{\"item\":\"inflight\"}";
        idempotencyService.acquireOrReplay(101L, "TEST_PROBE", httpKey, payloadHasher.sha256Hex(httpPayload));

        mockMvc.perform(post("/api/v1/test-idemp-probe")
                        .with(jwt().jwt(j -> j.subject("tester").claim("authorized_warehouses", List.of(101))))
                        .header("X-Warehouse-Id", "101")
                        .header("Idempotency-Key", httpKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(httpPayload))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_REQUEST_IN_FLIGHT"));

        // Force lock_expires_at into the past and verify atomic reclamation
        jdbcTemplate.update("UPDATE idempotency_records SET lock_expires_at = DATE_SUB(NOW(6), INTERVAL 10 SECOND) WHERE id = ?",
                first.recordId());

        IdempotencyService.AcquisitionResult reclaimed =
                idempotencyService.acquireOrReplay(101L, "STALE_TEST", key, hash);
        assertThat(reclaimed.acquired()).isTrue();
        assertThat(reclaimed.recordId()).isEqualTo(first.recordId());
    }
}
