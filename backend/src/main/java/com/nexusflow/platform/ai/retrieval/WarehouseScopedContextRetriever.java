package com.nexusflow.platform.ai.retrieval;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class WarehouseScopedContextRetriever {

    public record HeldOrderRow(
            Long orderId,
            String orderNumber,
            Long warehouseId,
            String holdReasonCode,
            String holdNotes,
            String skuCode,
            int orderedQty
    ) {}

    public record BatchFailureRow(
            Long registryId,
            Long warehouseId,
            String s3ObjectKey,
            Long jobExecutionId,
            String status,
            int totalRows,
            int skippedRows,
            String deadLetterS3Key
    ) {}

    public record SkuStockRow(
            Long warehouseId,
            Long skuId,
            String skuCode,
            int onHandQty,
            int reservedQty,
            int availableQty
    ) {}

    public record WarehouseOperationalContext(
            Long warehouseId,
            List<HeldOrderRow> heldOrders,
            List<BatchFailureRow> batchFailures,
            List<SkuStockRow> stockSummary
    ) {}

    private final JdbcTemplate aiReadOnlyJdbcTemplate;

    public WarehouseScopedContextRetriever(@Qualifier("aiReadOnlyJdbcTemplate") JdbcTemplate aiReadOnlyJdbcTemplate) {
        this.aiReadOnlyJdbcTemplate = aiReadOnlyJdbcTemplate;
    }

    public WarehouseOperationalContext retrieveForWarehouse(Long verifiedWarehouseId) {
        List<HeldOrderRow> heldOrders = aiReadOnlyJdbcTemplate.query("""
                SELECT order_id, order_number, warehouse_id, hold_reason_code, hold_notes, sku_code, ordered_qty
                FROM v_ai_held_orders
                WHERE warehouse_id = ?
                ORDER BY created_at DESC, order_id DESC
                LIMIT 25
                """,
                (rs, rn) -> new HeldOrderRow(
                        rs.getLong("order_id"),
                        rs.getString("order_number"),
                        rs.getLong("warehouse_id"),
                        rs.getString("hold_reason_code"),
                        rs.getString("hold_notes"),
                        rs.getString("sku_code"),
                        rs.getInt("ordered_qty")),
                verifiedWarehouseId);

        List<BatchFailureRow> batchFailures = aiReadOnlyJdbcTemplate.query("""
                SELECT registry_id, warehouse_id, s3_object_key, job_execution_id, status,
                       total_rows, skipped_rows, dead_letter_s3_key
                FROM v_ai_batch_failures
                WHERE warehouse_id = ?
                ORDER BY processed_at DESC, registry_id DESC
                LIMIT 15
                """,
                (rs, rn) -> new BatchFailureRow(
                        rs.getLong("registry_id"),
                        rs.getLong("warehouse_id"),
                        rs.getString("s3_object_key"),
                        (Long) rs.getObject("job_execution_id"),
                        rs.getString("status"),
                        rs.getInt("total_rows"),
                        rs.getInt("skipped_rows"),
                        rs.getString("dead_letter_s3_key")),
                verifiedWarehouseId);

        List<SkuStockRow> stockSummary = aiReadOnlyJdbcTemplate.query("""
                SELECT warehouse_id, sku_id, sku_code, on_hand_qty, reserved_qty, available_qty
                FROM v_ai_sku_stock_summary
                WHERE warehouse_id = ?
                ORDER BY available_qty ASC, sku_id ASC
                LIMIT 25
                """,
                (rs, rn) -> new SkuStockRow(
                        rs.getLong("warehouse_id"),
                        rs.getLong("sku_id"),
                        rs.getString("sku_code"),
                        rs.getInt("on_hand_qty"),
                        rs.getInt("reserved_qty"),
                        rs.getInt("available_qty")),
                verifiedWarehouseId);

        return new WarehouseOperationalContext(verifiedWarehouseId, heldOrders, batchFailures, stockSummary);
    }
}
