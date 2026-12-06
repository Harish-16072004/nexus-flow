package com.nexusflow.platform.ordering.service;

import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.domain.HoldReasonCode;
import com.nexusflow.platform.ordering.domain.OrderLine;
import com.nexusflow.platform.ordering.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderView(
        Long id,
        String orderNumber,
        Long warehouseId,
        String customerRef,
        OrderStatus status,
        HoldReasonCode holdReasonCode,
        String holdNotes,
        BigDecimal totalAmount,
        Instant cancelledAt,
        String cancelReason,
        Instant createdAt,
        List<OrderLineView> lines
) {
    public record OrderLineView(Long id, Long skuId, int orderedQty, BigDecimal unitPrice) {}

    public static OrderView from(CustomerOrder order, List<OrderLine> lines) {
        return new OrderView(
                order.getId(),
                order.getOrderNumber(),
                order.getWarehouseId(),
                order.getCustomerRef(),
                order.getStatus(),
                order.getHoldReasonCode(),
                order.getHoldNotes(),
                order.getTotalAmount(),
                order.getCancelledAt(),
                order.getCancelReason(),
                order.getCreatedAt(),
                lines.stream()
                        .map(l -> new OrderLineView(l.getId(), l.getSkuId(), l.getOrderedQty(), l.getUnitPrice()))
                        .toList()
        );
    }
}
