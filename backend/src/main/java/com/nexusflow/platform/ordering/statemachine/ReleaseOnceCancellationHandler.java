package com.nexusflow.platform.ordering.statemachine;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.inventory.service.InventoryAllocationService;
import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.domain.OrderLine;
import com.nexusflow.platform.ordering.domain.OrderStatus;
import com.nexusflow.platform.ordering.repository.CustomerOrderRepository;
import com.nexusflow.platform.ordering.repository.OrderLineRepository;
import com.nexusflow.platform.ordering.service.OrderView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Component
public class ReleaseOnceCancellationHandler {

    private final CustomerOrderRepository orderRepository;
    private final OrderLineRepository orderLineRepository;
    private final InventoryAllocationService inventoryAllocationService;
    private final OutboxEventPublisher outboxEventPublisher;

    public ReleaseOnceCancellationHandler(CustomerOrderRepository orderRepository,
                                          OrderLineRepository orderLineRepository,
                                          InventoryAllocationService inventoryAllocationService,
                                          OutboxEventPublisher outboxEventPublisher) {
        this.orderRepository = orderRepository;
        this.orderLineRepository = orderLineRepository;
        this.inventoryAllocationService = inventoryAllocationService;
        this.outboxEventPublisher = outboxEventPublisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderView cancelOrder(Long warehouseId, Long orderId, String reason, String actor) {
        String effectiveReason = (reason == null || reason.isBlank()) ? "Cancelled by operator" : reason.trim();
        int rowsUpdated = orderRepository.transitionToCancelledAtomically(orderId, warehouseId, effectiveReason);

        CustomerOrder order = orderRepository.findByIdAndWarehouseId(orderId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order " + orderId + " not found in warehouse " + warehouseId));
        List<OrderLine> lines = orderLineRepository.findByOrderIdOrderBySkuIdAsc(orderId);

        if (rowsUpdated == 1) {
            List<InventoryAllocationService.OrderLineCommand> commands = lines.stream()
                    .map(l -> new InventoryAllocationService.OrderLineCommand(l.getSkuId(), l.getOrderedQty()))
                    .toList();
            inventoryAllocationService.releaseReservedStockOnCancel(warehouseId, orderId, commands, actor);

            outboxEventPublisher.publish(warehouseId, "CUSTOMER_ORDER", String.valueOf(orderId),
                    "ORDER_CANCELLED", Map.of("orderNumber", order.getOrderNumber(), "reason", effectiveReason));
            return OrderView.from(order, lines);
        }

        if (order.getStatus() == OrderStatus.CANCELLED) {
            return OrderView.from(order, lines);
        }

        throw new NexusFlowException(HttpStatus.CONFLICT, "ORDER_CANCELLATION_WINDOW_CLOSED",
                "Order " + order.getOrderNumber() + " cannot be cancelled in status " + order.getStatus());
    }
}
