package com.nexusflow.platform.common;

import com.nexusflow.platform.common.exception.GlobalExceptionHandler;
import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.idempotency.PayloadHasher;
import com.nexusflow.platform.common.lock.DeterministicLockOrderer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class CommonLockAndExceptionTest {

    private record Line(long warehouseId, long skuId, int qty) {}

    @Test
    void deterministicLockOrdererAggregatesDuplicatesAndSortsAscending() {
        List<Line> lines = List.of(
                new Line(2L, 50L, 3),
                new Line(1L, 300L, 4),
                new Line(1L, 100L, 2),
                new Line(1L, 300L, 6),
                new Line(2L, 10L, 1)
        );

        List<DeterministicLockOrderer.AggregatedSkuQuantity> sorted =
                DeterministicLockOrderer.aggregateAndSort(lines, Line::warehouseId, Line::skuId, Line::qty);

        assertThat(sorted).containsExactly(
                new DeterministicLockOrderer.AggregatedSkuQuantity(1L, 100L, 2),
                new DeterministicLockOrderer.AggregatedSkuQuantity(1L, 300L, 10),
                new DeterministicLockOrderer.AggregatedSkuQuantity(2L, 10L, 1),
                new DeterministicLockOrderer.AggregatedSkuQuantity(2L, 50L, 3)
        );
    }

    @Test
    void payloadHasherIsDeterministic64CharHex() {
        PayloadHasher hasher = new PayloadHasher();
        String h1 = hasher.sha256Hex("{\"sku\":101}");
        String h2 = hasher.sha256Hex("{\"sku\":101}");
        String h3 = hasher.sha256Hex("{\"sku\":102}");

        assertThat(h1).hasSize(64).isEqualTo(h2).isNotEqualTo(h3);
    }

    @Test
    void globalExceptionHandlerFormatsRfc7807AndRetryAfter() {
        @SuppressWarnings("unchecked")
        ObjectProvider<io.micrometer.tracing.Tracer> emptyProvider = mock(ObjectProvider.class);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(emptyProvider);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/orders");
        NexusFlowException ex = new NexusFlowException(
                HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_FLIGHT", "In flight");

        ResponseEntity<ProblemDetail> resp = handler.handleNexusFlowException(ex, req);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(resp.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(resp.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("2");
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getProperties()).containsEntry("errorCode", "IDEMPOTENCY_REQUEST_IN_FLIGHT");
    }
}
