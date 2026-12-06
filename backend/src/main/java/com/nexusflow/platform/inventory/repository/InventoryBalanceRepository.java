package com.nexusflow.platform.inventory.repository;

import com.nexusflow.platform.inventory.domain.InventoryBalance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InventoryBalanceRepository extends JpaRepository<InventoryBalance, Long> {

    Optional<InventoryBalance> findByWarehouseIdAndSkuId(Long warehouseId, Long skuId);

    List<InventoryBalance> findByWarehouseIdOrderBySkuIdAsc(Long warehouseId);

    @Query(value = """
            SELECT * FROM inventory_balances
            WHERE warehouse_id = :warehouseId AND sku_id IN (:skuIds)
            ORDER BY warehouse_id ASC, sku_id ASC
            FOR UPDATE
            """, nativeQuery = true)
    List<InventoryBalance> lockBalancesInDeterministicOrder(
            @Param("warehouseId") Long warehouseId,
            @Param("skuIds") Collection<Long> skuIds);

    @Modifying
    @Query(value = """
            INSERT IGNORE INTO inventory_balances (warehouse_id, sku_id, on_hand_qty, reserved_qty, version)
            VALUES (:warehouseId, :skuId, 0, 0, 0)
            """, nativeQuery = true)
    void ensureBalanceRowExists(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId);
}
