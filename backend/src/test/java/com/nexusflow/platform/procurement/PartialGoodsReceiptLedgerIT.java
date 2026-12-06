package com.nexusflow.platform.procurement;

import com.nexusflow.platform.support.AbstractMySqlIntegrationTest;
import com.nexusflow.platform.support.TestJwtHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class PartialGoodsReceiptLedgerIT extends AbstractMySqlIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long warehouseId;
    private Long supplierId;
    private Long skuId;

    @BeforeEach
    void seedCatalog() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update(
                "INSERT INTO warehouses (warehouse_code, name, region, po_approval_threshold) VALUES (?, ?, ?, ?)",
                "WH-" + suffix, "Chennai DC", "ap-south-1", 10000.0000);
        warehouseId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update("INSERT INTO suppliers (supplier_code, name) VALUES (?, ?)",
                "SUP-" + suffix, "Apex Components");
        supplierId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update("INSERT INTO skus (sku_code, name) VALUES (?, ?)",
                "SKU-" + suffix, "Precision Valve");
        skuId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Test
    void enforcesSeparationOfDutiesPartialReceiptsOverReceiptGuardAndImmutableLedger() throws Exception {
        String createBody = """
                {
                  "supplierId": %d,
                  "submitForApproval": true,
                  "lines": [
                    { "skuId": %d, "orderedQty": 100, "unitCost": 250.0000 }
                  ]
                }
                """.formatted(supplierId, skuId);

        MvcResult createRes = mockMvc.perform(post("/api/v1/purchase-orders")
                        .with(TestJwtHelper.bearer("buyer-1", List.of(warehouseId), "BUYER", "PROCUREMENT_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andReturn();

        long poId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(createRes.getResponse().getContentAsString()).get("id").asLong();

        // Creator tries to self-approve above 10,000 threshold -> 403
        mockMvc.perform(post("/api/v1/purchase-orders/" + poId + "/approve")
                        .with(TestJwtHelper.bearer("buyer-1", List.of(warehouseId), "PROCUREMENT_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PO_APPROVAL_SEPARATION_OF_DUTIES"));

        // Different procurement manager approves -> 200
        mockMvc.perform(post("/api/v1/purchase-orders/" + poId + "/approve")
                        .with(TestJwtHelper.bearer("mgr-2", List.of(warehouseId), "PROCUREMENT_MANAGER"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        // Partial GRN #1: 40 accepted, 5 rejected
        mockMvc.perform(post("/api/v1/purchase-orders/" + poId + "/receipts")
                        .with(TestJwtHelper.bearer("clerk-1", List.of(warehouseId), "WAREHOUSE_CLERK"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deliveryNoteRef": "DN-1001",
                                  "lines": [
                                    { "skuId": %d, "acceptedQty": 40, "rejectedQty": 5, "rejectionReason": "Damaged carton" }
                                  ]
                                }
                                """.formatted(skuId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.poStatus").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.totalAcceptedQty").value(40))
                .andExpect(jsonPath("$.totalRejectedQty").value(5));

        Integer onHandAfterPartial = jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, skuId);
        assertThat(onHandAfterPartial).isEqualTo(40);

        // Over-receipt attempt (61 > 60 remaining) -> 409
        mockMvc.perform(post("/api/v1/purchase-orders/" + poId + "/receipts")
                        .with(TestJwtHelper.bearer("clerk-1", List.of(warehouseId), "WAREHOUSE_CLERK"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deliveryNoteRef": "DN-1002",
                                  "lines": [
                                    { "skuId": %d, "acceptedQty": 61, "rejectedQty": 0 }
                                  ]
                                }
                                """.formatted(skuId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PO_LINE_OVER_RECEIPT"));

        // Final GRN #2: 60 accepted -> FULLY_RECEIVED
        mockMvc.perform(post("/api/v1/purchase-orders/" + poId + "/receipts")
                        .with(TestJwtHelper.bearer("clerk-1", List.of(warehouseId), "WAREHOUSE_CLERK"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "deliveryNoteRef": "DN-1003",
                                  "lines": [
                                    { "skuId": %d, "acceptedQty": 60, "rejectedQty": 0 }
                                  ]
                                }
                                """.formatted(skuId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.poStatus").value("FULLY_RECEIVED"));

        Integer finalOnHand = jdbcTemplate.queryForObject(
                "SELECT on_hand_qty FROM inventory_balances WHERE warehouse_id = ? AND sku_id = ?",
                Integer.class, warehouseId, skuId);
        assertThat(finalOnHand).isEqualTo(100);

        // Verify ledger audit endpoint returns 2 PO_RECEIPT entries
        mockMvc.perform(get("/api/v1/inventory/" + skuId + "/ledger")
                        .with(TestJwtHelper.bearer("analyst-1", List.of(warehouseId), "OPS_ANALYST"))
                        .header("X-Warehouse-Id", String.valueOf(warehouseId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // Verify DB triggers prevent UPDATE and DELETE on stock_ledger_entries
        Long ledgerId = jdbcTemplate.queryForObject(
                "SELECT id FROM stock_ledger_entries WHERE warehouse_id = ? AND sku_id = ? LIMIT 1",
                Long.class, warehouseId, skuId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE stock_ledger_entries SET on_hand_delta = 999 WHERE id = ?", ledgerId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("IMMUTABLE_LEDGER_VIOLATION");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM stock_ledger_entries WHERE id = ?", ledgerId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("IMMUTABLE_LEDGER_VIOLATION");
    }
}
