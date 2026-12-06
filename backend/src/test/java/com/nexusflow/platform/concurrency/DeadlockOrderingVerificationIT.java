package com.nexusflow.platform.concurrency;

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

class DeadlockOrderingVerificationIT extends AbstractMySqlIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SecretKey secretKey;

    private Long warehouseId;
    private Long skuA;
    private Long skuB;
    private Long skuC;

    @BeforeEach
    void seedSkus() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update("INSERT INTO warehouses (warehouse_code, name, region) VALUES (?, ?, ?)",
                "WH-DL-" + suffix, "Deadlock Free DC", "ap-south-1");
        warehouseId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        skuA = insertSku("SKU-A-" + suffix);
        skuB = insertSku("SKU-B-" + suffix);
        skuC = insertSku("SKU-C-" + suffix);
    }

    private Long insertSku(String code) {
        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)", code, code);
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update(
                "INSERT INTO inventory_balances (warehouse_id, sku_id, on_hand_qty, reserved_qty) VALUES (?, ?, 10000, 0)",
                warehouseId, id);
        return id;
    }

    @Test
    void oppositeOrderMultiSkuCheckoutsCompleteWithZeroDeadlocks() throws Exception {
        int threads = 200;
        String token = TestJwtHelper.signHs256(secretKey, "order-svc", List.of(warehouseId), "ORDER_SERVICE");
        HttpClient client = HttpClient.newHttpClient();
        CyclicBarrier barrier = new CyclicBarrier(threads);

        String orderCAB = """
                {
                  "customerRef": "CUST-CAB",
                  "lines": [
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 },
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 },
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 }
                  ]
                }
                """.formatted(skuC, skuA, skuB);

        String orderBCA = """
                {
                  "customerRef": "CUST-BCA",
                  "lines": [
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 },
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 },
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 10.00 }
                  ]
                }
                """.formatted(skuB, skuC, skuA);

        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                String payload = (i % 2 == 0) ? orderCAB : orderBCA;
                futures.add(executor.submit(() -> {
                    barrier.await();
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/api/v1/orders"))
                            .header("Authorization", "Bearer " + token)
                            .header("X-Warehouse-Id", String.valueOf(warehouseId))
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(payload))
                            .build();
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    return response.statusCode();
                }));
            }
        }

        for (Future<Integer> f : futures) {
            assertThat(f.get()).isEqualTo(201);
        }

        for (Long skuId : List.of(skuA, skuB, skuC)) {
            Integer reserved = jdbcTemplate.queryForObject(
                    "SELECT reserved_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                    Integer.class, warehouseId, skuId);
            Integer ledgerSum = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(reserved_delta), 0) FROM stock_ledger_entries WHERE warehouse_id = ? AND sku_id = ?",
                    Integer.class, warehouseId, skuId);
            assertThat(reserved).isEqualTo(200);
            assertThat(ledgerSum).isEqualTo(200);
        }
    }
}
