package com.nexusflow.platform.procurement.repository;

import com.nexusflow.platform.procurement.domain.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

    List<PurchaseOrder> findByWarehouseIdOrderByCreatedAtDescIdDesc(Long warehouseId);

    Optional<PurchaseOrder> findByIdAndWarehouseId(Long id, Long warehouseId);

    @Query(value = """
            SELECT * FROM purchase_orders
            WHERE id = :id AND warehouse_id = :warehouseId
            FOR UPDATE
            """, nativeQuery = true)
    Optional<PurchaseOrder> lockByIdAndWarehouseIdForUpdate(@Param("id") Long id, @Param("warehouseId") Long warehouseId);
}
