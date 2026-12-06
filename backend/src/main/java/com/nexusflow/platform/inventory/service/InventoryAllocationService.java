package com.nexusflow.platform.inventory.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.lock.DeterministicLockOrderer;
import com.nexusflow.platform.common.outbox.TraceCorrelationProvider;
import com.nexusflow.platform.inventory.domain.InventoryBalance;
import com.nexusflow.platform.inventory.domain.MovementType;
import com.nexusflow.platform.inventory.domain.StockLedgerEntry;
import com.nexusflow.platform.inventory.repository.InventoryBalanceRepository;
import com.nexusflow.platform.inventory.repository.LedgerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InventoryAllocationService {

    public record OrderLineCommand(Long skuId, int qty) {}

    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final LedgerRepository ledgerRepository;
    private final TraceCorrelationProvider traceCorrelationProvider;

    public InventoryAllocationService(InventoryBalanceRepository inventoryBalanceRepository,
                                      LedgerRepository ledgerRepository,
                                      TraceCorrelationProvider traceCorrelationProvider) {
        this.inventoryBalanceRepository = inventoryBalanceRepository;
        this.ledgerRepository = ledgerRepository;
        this.traceCorrelationProvider = traceCorrelationProvider;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reserveStockForOrder(Long warehouseId, Long orderId, List<OrderLineCommand> rawLines, String actor) {
        List<DeterministicLockOrderer.AggregatedSkuQuantity> sortedLines = aggregateAndSort(warehouseId, rawLines);
        List<Long> sortedSkuIds = sortedLines.stream().map(DeterministicLockOrderer.AggregatedSkuQuantity::skuId).toList();

        Map<Long, InventoryBalance> balanceBySku = lockAndValidatePresence(warehouseId, sortedSkuIds);

        for (DeterministicLockOrderer.AggregatedSkuQuantity line : sortedLines) {
            InventoryBalance bal = balanceBySku.get(line.skuId());
            int available = bal.getOnHandQty() - bal.getReservedQty();
            if (available < line.quantity()) {
                throw new NexusFlowException(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
                        "Insufficient stock for SKU " + line.skuId() + " in warehouse " + warehouseId,
                        Map.of("warehouseId", warehouseId, "skuId", line.skuId(),
                                "requestedQty", line.quantity(), "availableQty", available));
            }
        }

        String correlationId = traceCorrelationProvider.currentCorrelationId();
        for (DeterministicLockOrderer.AggregatedSkuQuantity line : sortedLines) {
            InventoryBalance bal = balanceBySku.get(line.skuId());
            bal.setReservedQty(bal.getReservedQty() + line.quantity());
            inventoryBalanceRepository.save(bal);

            ledgerRepository.append(StockLedgerEntry.builder()
                    .warehouseId(warehouseId)
                    .skuId(line.skuId())
                    .movementType(MovementType.ORDER_RESERVE)
                    .onHandDelta(0)
                    .reservedDelta(line.quantity())
                    .resultingOnHand(bal.getOnHandQty())
                    .resultingReserved(bal.getReservedQty())
                    .referenceType("CUSTOMER_ORDER")
                    .referenceId(String.valueOf(orderId))
                    .correlationId(correlationId)
                    .actorSubject(actor)
                    .build());
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void releaseReservedStockOnCancel(Long warehouseId, Long orderId, List<OrderLineCommand> rawLines, String actor) {
        List<DeterministicLockOrderer.AggregatedSkuQuantity> sortedLines = aggregateAndSort(warehouseId, rawLines);
        List<Long> sortedSkuIds = sortedLines.stream().map(DeterministicLockOrderer.AggregatedSkuQuantity::skuId).toList();

        Map<Long, InventoryBalance> balanceBySku = lockAndValidatePresence(warehouseId, sortedSkuIds);

        String correlationId = traceCorrelationProvider.currentCorrelationId();
        for (DeterministicLockOrderer.AggregatedSkuQuantity line : sortedLines) {
            InventoryBalance bal = balanceBySku.get(line.skuId());
            if (bal.getReservedQty() < line.quantity()) {
                throw new NexusFlowException(HttpStatus.CONFLICT, "INVENTORY_RESERVED_UNDERFLOW",
                        "Reserved quantity underflow while cancelling order " + orderId);
            }
            bal.setReservedQty(bal.getReservedQty() - line.quantity());
            inventoryBalanceRepository.save(bal);

            ledgerRepository.append(StockLedgerEntry.builder()
                    .warehouseId(warehouseId)
                    .skuId(line.skuId())
                    .movementType(MovementType.ORDER_RELEASE_CANCEL)
                    .onHandDelta(0)
                    .reservedDelta(-line.quantity())
                    .resultingOnHand(bal.getOnHandQty())
                    .resultingReserved(bal.getReservedQty())
                    .referenceType("CUSTOMER_ORDER")
                    .referenceId(String.valueOf(orderId))
                    .correlationId(correlationId)
                    .actorSubject(actor)
                    .build());
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deductReservedStockOnShip(Long warehouseId, Long orderId, List<OrderLineCommand> rawLines, String actor) {
        List<DeterministicLockOrderer.AggregatedSkuQuantity> sortedLines = aggregateAndSort(warehouseId, rawLines);
        List<Long> sortedSkuIds = sortedLines.stream().map(DeterministicLockOrderer.AggregatedSkuQuantity::skuId).toList();

        Map<Long, InventoryBalance> balanceBySku = lockAndValidatePresence(warehouseId, sortedSkuIds);

        String correlationId = traceCorrelationProvider.currentCorrelationId();
        for (DeterministicLockOrderer.AggregatedSkuQuantity line : sortedLines) {
            InventoryBalance bal = balanceBySku.get(line.skuId());
            if (bal.getOnHandQty() < line.quantity() || bal.getReservedQty() < line.quantity()) {
                throw new NexusFlowException(HttpStatus.CONFLICT, "INVENTORY_SHIP_UNDERFLOW",
                        "On-hand or reserved quantity insufficient to ship order " + orderId);
            }
            bal.setOnHandQty(bal.getOnHandQty() - line.quantity());
            bal.setReservedQty(bal.getReservedQty() - line.quantity());
            inventoryBalanceRepository.save(bal);

            ledgerRepository.append(StockLedgerEntry.builder()
                    .warehouseId(warehouseId)
                    .skuId(line.skuId())
                    .movementType(MovementType.ORDER_SHIP_DEDUCT)
                    .onHandDelta(-line.quantity())
                    .reservedDelta(-line.quantity())
                    .resultingOnHand(bal.getOnHandQty())
                    .resultingReserved(bal.getReservedQty())
                    .referenceType("CUSTOMER_ORDER")
                    .referenceId(String.valueOf(orderId))
                    .correlationId(correlationId)
                    .actorSubject(actor)
                    .build());
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void creditStockOnGoodsReceipt(Long warehouseId, String grnNumber, List<OrderLineCommand> rawLines, String actor) {
        List<DeterministicLockOrderer.AggregatedSkuQuantity> sortedLines = aggregateAndSort(warehouseId, rawLines);
        List<Long> sortedSkuIds = sortedLines.stream().map(DeterministicLockOrderer.AggregatedSkuQuantity::skuId).toList();

        for (Long skuId : sortedSkuIds) {
            inventoryBalanceRepository.ensureBalanceRowExists(warehouseId, skuId);
        }

        Map<Long, InventoryBalance> balanceBySku = lockAndValidatePresence(warehouseId, sortedSkuIds);
        String correlationId = traceCorrelationProvider.currentCorrelationId();

        for (DeterministicLockOrderer.AggregatedSkuQuantity line : sortedLines) {
            InventoryBalance bal = balanceBySku.get(line.skuId());
            bal.setOnHandQty(bal.getOnHandQty() + line.quantity());
            inventoryBalanceRepository.save(bal);

            ledgerRepository.append(StockLedgerEntry.builder()
                    .warehouseId(warehouseId)
                    .skuId(line.skuId())
                    .movementType(MovementType.PO_RECEIPT)
                    .onHandDelta(line.quantity())
                    .reservedDelta(0)
                    .resultingOnHand(bal.getOnHandQty())
                    .resultingReserved(bal.getReservedQty())
                    .referenceType("GOODS_RECEIPT")
                    .referenceId(grnNumber)
                    .correlationId(correlationId)
                    .actorSubject(actor)
                    .build());
        }
    }

    private List<DeterministicLockOrderer.AggregatedSkuQuantity> aggregateAndSort(Long warehouseId, List<OrderLineCommand> rawLines) {
        if (rawLines == null || rawLines.isEmpty()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "EMPTY_LINE_ITEMS",
                    "At least one SKU line item is required");
        }
        return DeterministicLockOrderer.aggregateAndSort(rawLines, l -> warehouseId, OrderLineCommand::skuId, OrderLineCommand::qty);
    }

    private Map<Long, InventoryBalance> lockAndValidatePresence(Long warehouseId, List<Long> sortedSkuIds) {
        List<InventoryBalance> lockedBalances =
                inventoryBalanceRepository.lockBalancesInDeterministicOrder(warehouseId, sortedSkuIds);
        if (lockedBalances.size() != sortedSkuIds.size()) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "SKU_NOT_PROVISIONED_IN_WAREHOUSE",
                    "One or more SKUs are not provisioned in warehouse " + warehouseId,
                    Map.of("warehouseId", warehouseId, "skuIds", sortedSkuIds));
        }
        return lockedBalances.stream().collect(Collectors.toMap(InventoryBalance::getSkuId, Function.identity()));
    }
}
