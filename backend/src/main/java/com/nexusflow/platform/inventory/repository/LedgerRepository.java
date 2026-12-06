package com.nexusflow.platform.inventory.repository;

import com.nexusflow.platform.inventory.domain.StockLedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.List;

public interface LedgerRepository extends Repository<StockLedgerEntry, Long> {

    StockLedgerEntry save(StockLedgerEntry entry);

    default StockLedgerEntry append(StockLedgerEntry entry) {
        return save(entry);
    }

    Page<StockLedgerEntry> findByWarehouseIdAndSkuIdOrderByCreatedAtDescIdDesc(
            Long warehouseId, Long skuId, Pageable pageable);

    List<StockLedgerEntry> findByWarehouseIdAndReferenceTypeAndReferenceId(
            Long warehouseId, String referenceType, String referenceId);
}
