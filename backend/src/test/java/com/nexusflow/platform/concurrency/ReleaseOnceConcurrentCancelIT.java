package com.nexusflow.platform.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexusflow.platform.support.AbstractMySqlIntegrationTest;
import com.nexusflow.platform.support.TestJwtHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.crypto.SecretKey;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseOnceConcurrentCancelIT extends AbstractMySqlIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SecretKey secretKey;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private Long warehouseId;
    private Long skuId;

    @BeforeEach
    void seedInventory() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update("INSERT INTO warehouses (warehouse_code, name, region) VALUES (?, ?, ?)",
                "WH-CXL-" + suffix, "Cancel DC", "ap-south-1");
        warehouseId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)",
                "SKU-CXL-" + suffix, "Cancelable SKU");
        skuId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update(
                "INSERT INTO inventory_balances (warehouse_id, sku_id, on_hand_qty, reserved_qty) VALUES (?, ?, 100, 0)",
                warehouseId, skuId);
    }

    @Test
    void releasesReservedStockExactOnceAcross50ConcurrentCancels() throws Exception {
        String token = TestJwtHelper.signHs256(secretKey, "ops-lead", List.of(warehouseId),
                "ORDER_SERVICE", "OPS_ANALYST", "WAREHOUSE_CLERK", "WAREHOUSE_MANAGER");
        HttpClient client = HttpClient.newHttpClient();

        // Reserve 10 units
        HttpRequest createReq = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/orders"))
                .header("Authorization", "Bearer " + token)
                .header("X-Warehouse-Id", String.valueOf(warehouseId))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {
                          "customerRef": "CUST-CXL",
                          "lines": [
                            { "skuId": %d, "orderedQty": 10, "unitPrice": 50.00 }
                          ]
                        }
                        """.formatted(skuId)))
                .build();
        HttpResponse<String> createRes = client.send(createReq, HttpResponse.BodyHandlers.ofString());
        assertThat(createRes.statusCode()).isEqualTo(201);
        long orderId = objectMapper.readTree(createRes.body()).get("id").asLong();

        Integer reservedBeforeCancel = jdbcTemplate.queryForObject(
                "SELECT reserved_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, skuId);
        assertThat(reservedBeforeCancel).isEqualTo(10);

        // Fire 50 concurrent cancel requests with distinct idempotency keys
        int threads = 50;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    barrier.await();
                    HttpRequest cancelReq = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/api/v1/orders/" + orderId + "/cancel"))
                            .header("Authorization", "Bearer " + token)
                            .header("X-Warehouse-Id", String.valueOf(warehouseId))
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"reason\":\"Customer cancelled\"}"))
                            .build();
                    return client.send(cancelReq, HttpResponse.BodyHandlers.ofString()).statusCode();
                }));
            }
        }

        for (Future<Integer> f : futures) {
            assertThat(f.get()).isEqualTo(200);
        }

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM customer_orders WHERE id = ?", String.class, orderId);
        assertThat(status).isEqualTo("CANCELLED");

        var bal = jdbcTemplate.queryForMap(
                "SELECT on_hand_qty, reserved_qty, available_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                warehouseId, skuId);
        assertThat(((Number) bal.get("on_hand_qty")).intValue()).isEqualTo(100);
        assertThat(((Number) bal.get("reserved_qty")).intValue()).isEqualTo(0);
        assertThat(((Number) bal.get("available_qty")).intValue()).isEqualTo(100);

        Integer releaseLedgerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM stock_ledger_entries WHERE warehouse_id = ? AND reference_type = 'CUSTOMER_ORDER' AND reference_id = ? AND movement_type = 'ORDER_RELEASE_CANCEL'",
                Integer.class, warehouseId, String.valueOf(orderId));
        assertThat(releaseLedgerCount).isEqualTo(1);
    }

    @Test
    void closesCancelWindowAfterAllocatePickAndDeductsStockOnShip() throws Exception {
        String token = TestJwtHelper.signHs256(secretKey, "ops-lead", List.of(warehouseId),
                "ORDER_SERVICE", "OPS_ANALYST", "WAREHOUSE_CLERK", "WAREHOUSE_MANAGER");
        HttpClient client = HttpClient.newHttpClient();

        // Create held order (HIGH_VALUE_MANUAL_REVIEW)
        HttpResponse<String> createRes = client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/v1/orders"))
                .header("Authorization", "Bearer " + token)
                .header("X-Warehouse-Id", String.valueOf(warehouseId))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {
                          "customerRef": "CUST-VIP",
                          "lines": [
                            { "skuId": %d, "orderedQty": 5, "unitPrice": 5000.00 }
                          ]
                        }
                        """.formatted(skuId)))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(createRes.statusCode()).isEqualTo(201);
        var createdJson = objectMapper.readTree(createRes.body());
        assertThat(createdJson.get("status").asText()).isEqualTo("HELD_FOR_REVIEW");
        long orderId = createdJson.get("id").asLong();

        // Release hold -> RESERVED
        assertThat(postEmpty(client, "/api/v1/orders/" + orderId + "/release-hold", token).statusCode()).isEqualTo(200);

        // Allocate pick -> ALLOCATED_FOR_PICK
        assertThat(postEmpty(client, "/api/v1/orders/" + orderId + "/allocate-pick", token).statusCode()).isEqualTo(200);

        // Cancel after allocate-pick -> 409 ORDER_CANCELLATION_WINDOW_CLOSED
        HttpResponse<String> cancelRes = postEmpty(client, "/api/v1/orders/" + orderId + "/cancel", token);
        assertThat(cancelRes.statusCode()).isEqualTo(409);
        assertThat(cancelRes.body()).contains("ORDER_CANCELLATION_WINDOW_CLOSED");

        // Ship -> SHIPPED & deducts both on_hand_qty and reserved_qty
        HttpResponse<String> shipRes = postEmpty(client, "/api/v1/orders/" + orderId + "/ship", token);
        assertThat(shipRes.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(shipRes.body()).get("status").asText()).isEqualTo("SHIPPED");

        var bal = jdbcTemplate.queryForMap(
                "SELECT on_hand_qty, reserved_qty, available_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                warehouseId, skuId);
        assertThat(((Number) bal.get("on_hand_qty")).intValue()).isEqualTo(95);
        assertThat(((Number) bal.get("reserved_qty")).intValue()).isEqualTo(0);
        assertThat(((Number) bal.get("available_qty")).intValue()).isEqualTo(95);
    }

    private HttpResponse<String> postEmpty(HttpClient client, String path, String token) throws Exception {
        return client.send(HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token)
                .header("X-Warehouse-Id", String.valueOf(warehouseId))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }
}
