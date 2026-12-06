package com.nexusflow.platform.inventory.web;

import com.nexusflow.platform.inventory.domain.InventoryBalance;
import com.nexusflow.platform.inventory.domain.MovementType;
import com.nexusflow.platform.inventory.domain.StockLedgerEntry;
import com.nexusflow.platform.inventory.repository.InventoryBalanceRepository;
import com.nexusflow.platform.inventory.repository.LedgerRepository;
import com.nexusflow.platform.security.WarehouseContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

    public record LedgerEntryResponse(
            Long id,
            Long warehouseId,
            Long skuId,
            MovementType movementType,
            int onHandDelta,
            int reservedDelta,
            int resultingOnHand,
            int resultingReserved,
            String referenceType,
            String referenceId,
            String correlationId,
            String actorSubject,
            Instant createdAt
    ) {
        static LedgerEntryResponse from(StockLedgerEntry e) {
            return new LedgerEntryResponse(
                    e.getId(), e.getWarehouseId(), e.getSkuId(), e.getMovementType(),
                    e.getOnHandDelta(), e.getReservedDelta(), e.getResultingOnHand(), e.getResultingReserved(),
                    e.getReferenceType(), e.getReferenceId(), e.getCorrelationId(), e.getActorSubject(),
                    e.getCreatedAt()
            );
        }
    }

    public record BalanceResponse(Long skuId, int onHandQty, int reservedQty, int availableQty, Instant updatedAt) {
        static BalanceResponse from(InventoryBalance b) {
            return new BalanceResponse(b.getSkuId(), b.getOnHandQty(), b.getReservedQty(),
                    b.getAvailableQty(), b.getUpdatedAt());
        }
    }

    private final LedgerRepository ledgerRepository;
    private final InventoryBalanceRepository balanceRepository;

    public InventoryController(LedgerRepository ledgerRepository, InventoryBalanceRepository balanceRepository) {
        this.ledgerRepository = ledgerRepository;
        this.balanceRepository = balanceRepository;
    }

    @GetMapping("/{skuId}/ledger")
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public Page<LedgerEntryResponse> getLedgerEntries(
            @PathVariable Long skuId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Long warehouseId = WarehouseContext.requireWarehouseId();
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size)));
        return ledgerRepository
                .findByWarehouseIdAndSkuIdOrderByCreatedAtDescIdDesc(warehouseId, skuId, pageable)
                .map(LedgerEntryResponse::from);
    }

    @GetMapping("/balances")
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','WAREHOUSE_CLERK','PROCUREMENT_MANAGER','BUYER','PLATFORM_ADMIN')")
    public List<BalanceResponse> getWarehouseBalances() {
        Long warehouseId = WarehouseContext.requireWarehouseId();
        return balanceRepository.findByWarehouseIdOrderBySkuIdAsc(warehouseId).stream()
                .map(BalanceResponse::from)
                .toList();
    }
}
