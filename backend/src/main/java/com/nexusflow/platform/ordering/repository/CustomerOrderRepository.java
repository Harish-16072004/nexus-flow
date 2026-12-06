package com.nexusflow.platform.ordering.repository;

import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.domain.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {

    Optional<CustomerOrder> findByIdAndWarehouseId(Long id, Long warehouseId);

    List<CustomerOrder> findByWarehouseIdOrderByCreatedAtDescIdDesc(Long warehouseId);

    List<CustomerOrder> findByWarehouseIdAndStatusOrderByCreatedAtDescIdDesc(Long warehouseId, OrderStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE customer_orders
            SET status = 'CANCELLED',
                cancelled_at = CURRENT_TIMESTAMP(6),
                cancel_reason = :reason,
                version = version + 1
            WHERE id = :orderId
              AND warehouse_id = :warehouseId
              AND status IN ('RESERVED', 'HELD_FOR_REVIEW')
            """, nativeQuery = true)
    int transitionToCancelledAtomically(@Param("orderId") Long orderId,
                                        @Param("warehouseId") Long warehouseId,
                                        @Param("reason") String reason);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE customer_orders
            SET status = 'RESERVED',
                version = version + 1
            WHERE id = :orderId
              AND warehouse_id = :warehouseId
              AND status = 'HELD_FOR_REVIEW'
            """, nativeQuery = true)
    int transitionHoldToReservedAtomically(@Param("orderId") Long orderId,
                                           @Param("warehouseId") Long warehouseId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE customer_orders
            SET status = 'ALLOCATED_FOR_PICK',
                version = version + 1
            WHERE id = :orderId
              AND warehouse_id = :warehouseId
              AND status = 'RESERVED'
            """, nativeQuery = true)
    int transitionReservedToAllocatedForPickAtomically(@Param("orderId") Long orderId,
                                                       @Param("warehouseId") Long warehouseId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE customer_orders
            SET status = 'SHIPPED',
                version = version + 1
            WHERE id = :orderId
              AND warehouse_id = :warehouseId
              AND status = 'ALLOCATED_FOR_PICK'
            """, nativeQuery = true)
    int transitionAllocatedToShippedAtomically(@Param("orderId") Long orderId,
                                               @Param("warehouseId") Long warehouseId);
}
