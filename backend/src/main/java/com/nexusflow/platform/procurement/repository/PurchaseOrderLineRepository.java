package com.nexusflow.platform.procurement.repository;

import com.nexusflow.platform.procurement.domain.PurchaseOrderLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PurchaseOrderLineRepository extends JpaRepository<PurchaseOrderLine, Long> {

    List<PurchaseOrderLine> findByPurchaseOrderIdOrderBySkuIdAsc(Long purchaseOrderId);

    @Query(value = """
            SELECT * FROM purchase_order_lines
            WHERE purchase_order_id = :purchaseOrderId
            ORDER BY sku_id ASC
            FOR UPDATE
            """, nativeQuery = true)
    List<PurchaseOrderLine> lockLinesByPoIdOrderedForUpdate(@Param("purchaseOrderId") Long purchaseOrderId);
}
