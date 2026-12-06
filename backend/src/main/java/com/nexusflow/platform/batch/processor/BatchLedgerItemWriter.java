package com.nexusflow.platform.batch.processor;

import com.nexusflow.platform.common.lock.DeterministicLockOrderer;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
@StepScope
public class BatchLedgerItemWriter implements ItemWriter<SupplierInventoryRowValidator.ValidatedSupplierRow> {

    private record BalanceRow(int onHandQty, int reservedQty) {}
    private record AggregatedChunkLine(Long warehouseId, Long skuId, int totalDelta, int minLineNumber) {}

    private final JdbcTemplate jdbcTemplate;
    private final Long warehouseId;
    private final Long jobExecutionId;
    private final String actor;
    private final String correlationId;

    public BatchLedgerItemWriter(
            JdbcTemplate jdbcTemplate,
            @Value("#{jobParameters['warehouseId']}") Long warehouseId,
            @Value("#{stepExecution.jobExecutionId}") Long jobExecutionId,
            @Value("#{jobParameters['actor']}") String actor,
            @Value("#{jobParameters['correlationId']}") String correlationId) {
        this.jdbcTemplate = jdbcTemplate;
        this.warehouseId = warehouseId;
        this.jobExecutionId = jobExecutionId;
        this.actor = (actor == null || actor.isBlank()) ? "batch-import" : actor;
        this.correlationId = correlationId;
    }

    @Override
    public void write(Chunk<? extends SupplierInventoryRowValidator.ValidatedSupplierRow> chunk) {
        if (chunk.isEmpty()) {
            return;
        }

        // Aggregate and sort deterministically by (warehouseId ASC, skuId ASC)
        Map<DeterministicLockOrderer.WarehouseSkuKey, AggregatedChunkLine> aggregated = new TreeMap<>();
        for (SupplierInventoryRowValidator.ValidatedSupplierRow row : chunk) {
            DeterministicLockOrderer.WarehouseSkuKey key =
                    new DeterministicLockOrderer.WarehouseSkuKey(row.warehouseId(), row.skuId());
            aggregated.merge(key,
                    new AggregatedChunkLine(row.warehouseId(), row.skuId(), row.deltaQty(), row.lineNumber()),
                    (a, b) -> new AggregatedChunkLine(
                            a.warehouseId(), a.skuId(),
                            a.totalDelta() + b.totalDelta(),
                            Math.min(a.minLineNumber(), b.minLineNumber())));
        }

        List<AggregatedChunkLine> sortedLines = new ArrayList<>(aggregated.values());
        List<Long> sortedSkuIds = sortedLines.stream().map(AggregatedChunkLine::skuId).toList();

        jdbcTemplate.batchUpdate(
                "INSERT IGNORE INTO inventory_balances (warehouse_id, sku_id, on_hand_qty, reserved_qty, version) VALUES (?, ?, 0, 0, 0)",
                sortedSkuIds,
                sortedSkuIds.size(),
                (ps, skuId) -> {
                    ps.setLong(1, warehouseId);
                    ps.setLong(2, skuId);
                });

        String placeholders = String.join(",", Collections.nCopies(sortedSkuIds.size(), "?"));
        List<Object> params = new ArrayList<>(sortedSkuIds.size() + 1);
        params.add(warehouseId);
        params.addAll(sortedSkuIds);

        Map<Long, BalanceRow> locked = new HashMap<>();
        jdbcTemplate.query(
                "SELECT sku_id, on_hand_qty, reserved_qty FROM inventory_balances " +
                        "WHERE warehouse_id = ? AND sku_id IN (" + placeholders + ") " +
                        "ORDER BY warehouse_id ASC, sku_id ASC FOR UPDATE",
                rs -> {
                    locked.put(rs.getLong("sku_id"),
                            new BalanceRow(rs.getInt("on_hand_qty"), rs.getInt("reserved_qty")));
                },
                params.toArray());

        List<Object[]> balanceUpdates = new ArrayList<>(sortedLines.size());
        List<Object[]> ledgerInserts = new ArrayList<>(sortedLines.size());

        for (AggregatedChunkLine line : sortedLines) {
            BalanceRow current = locked.get(line.skuId());
            int newOnHand = current.onHandQty() + line.totalDelta();
            balanceUpdates.add(new Object[]{newOnHand, warehouseId, line.skuId()});

            String referenceId = jobExecutionId + "-L" + line.minLineNumber();
            ledgerInserts.add(new Object[]{
                    warehouseId,
                    line.skuId(),
                    line.totalDelta(),
                    newOnHand,
                    current.reservedQty(),
                    referenceId,
                    correlationId,
                    actor
            });
        }

        jdbcTemplate.batchUpdate(
                "UPDATE inventory_balances SET on_hand_qty = ?, version = version + 1 WHERE warehouse_id = ? AND sku_id = ?",
                balanceUpdates);

        jdbcTemplate.batchUpdate("""
                INSERT INTO stock_ledger_entries
                (warehouse_id, sku_id, movement_type, on_hand_delta, reserved_delta,
                 resulting_on_hand, resulting_reserved, reference_type, reference_id, correlation_id, actor_subject)
                VALUES (?, ?, 'BATCH_ADJUSTMENT', ?, 0, ?, ?, 'BATCH_IMPORT', ?, ?, ?)
                """, ledgerInserts);
    }
}
