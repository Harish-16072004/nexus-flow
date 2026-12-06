package com.nexusflow.platform.ordering.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.repository.CustomerOrderRepository;
import com.nexusflow.platform.ordering.repository.OrderLineRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class OrderHoldService {

    private final CustomerOrderRepository orderRepository;
    private final OrderLineRepository orderLineRepository;
    private final OutboxEventPublisher outboxEventPublisher;

    public OrderHoldService(CustomerOrderRepository orderRepository,
                            OrderLineRepository orderLineRepository,
                            OutboxEventPublisher outboxEventPublisher) {
        this.orderRepository = orderRepository;
        this.orderLineRepository = orderLineRepository;
        this.outboxEventPublisher = outboxEventPublisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderView releaseHold(Long warehouseId, Long orderId, String actor) {
        int updated = orderRepository.transitionHoldToReservedAtomically(orderId, warehouseId);
        CustomerOrder order = orderRepository.findByIdAndWarehouseId(orderId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order " + orderId + " not found in warehouse " + warehouseId));

        if (updated == 0) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "INVALID_ORDER_STATE",
                    "Order " + order.getOrderNumber() + " is not in HELD_FOR_REVIEW (current: " + order.getStatus() + ")");
        }

        outboxEventPublisher.publish(warehouseId, "CUSTOMER_ORDER", String.valueOf(orderId),
                "ORDER_HOLD_RELEASED", Map.of("orderNumber", order.getOrderNumber(), "actor", actor));

        return OrderView.from(order, orderLineRepository.findByOrderIdOrderBySkuIdAsc(orderId));
    }
}
