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

class ConcurrentCheckoutOversellIT extends AbstractMySqlIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SecretKey secretKey;

    private Long warehouseId;
    private Long skuId;

    @BeforeEach
    void seedInventory() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update("INSERT INTO warehouses (warehouse_code, name, region) VALUES (?, ?, ?)",
                "WH-" + suffix, "Concurrency DC", "ap-south-1");
        warehouseId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)",
                "SKU-100-" + suffix, "Flash Sale SKU");
        skuId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update(
                "INSERT INTO inventory_balances (warehouse_id, sku_id, on_hand_qty, reserved_qty) VALUES (?, ?, 50, 0)",
                warehouseId, skuId);
    }

    @Test
    void preventsOversellingAcross200ConcurrentVirtualThreads() throws Exception {
        int threads = 200;
        String token = TestJwtHelper.signHs256(secretKey, "order-svc", List.of(warehouseId), "ORDER_SERVICE");
        HttpClient client = HttpClient.newHttpClient();
        CyclicBarrier barrier = new CyclicBarrier(threads);

        String body = """
                {
                  "customerRef": "CUST-FLASH",
                  "lines": [
                    { "skuId": %d, "orderedQty": 1, "unitPrice": 100.00 }
                  ]
                }
                """.formatted(skuId);

        List<Future<Integer>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    barrier.await();
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/api/v1/orders"))
                            .header("Authorization", "Bearer " + token)
                            .header("X-Warehouse-Id", String.valueOf(warehouseId))
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();
                    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    return response.statusCode();
                }));
            }
        }

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get());
        }

        long created = statuses.stream().filter(s -> s == 201).count();
        long conflicts = statuses.stream().filter(s -> s == 409).count();

        assertThat(created).isEqualTo(50);
        assertThat(conflicts).isEqualTo(150);

        var row = jdbcTemplate.queryForMap(
                "SELECT on_hand_qty, reserved_qty, available_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                warehouseId, skuId);
        assertThat(((Number) row.get("on_hand_qty")).intValue()).isEqualTo(50);
        assertThat(((Number) row.get("reserved_qty")).intValue()).isEqualTo(50);
        assertThat(((Number) row.get("available_qty")).intValue()).isEqualTo(0);

        Integer ledgerCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM stock_ledger_entries WHERE warehouse_id = ? AND sku_id = ? AND movement_type = 'ORDER_RESERVE'",
                Integer.class, warehouseId, skuId);
        assertThat(ledgerCount).isEqualTo(50);
    }
}
