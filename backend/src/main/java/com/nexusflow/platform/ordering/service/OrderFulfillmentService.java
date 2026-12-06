package com.nexusflow.platform.ordering.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.inventory.service.InventoryAllocationService;
import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.domain.OrderLine;
import com.nexusflow.platform.ordering.repository.CustomerOrderRepository;
import com.nexusflow.platform.ordering.repository.OrderLineRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class OrderFulfillmentService {

    private final CustomerOrderRepository orderRepository;
    private final OrderLineRepository orderLineRepository;
    private final InventoryAllocationService inventoryAllocationService;
    private final OutboxEventPublisher outboxEventPublisher;

    public OrderFulfillmentService(CustomerOrderRepository orderRepository,
                                   OrderLineRepository orderLineRepository,
                                   InventoryAllocationService inventoryAllocationService,
                                   OutboxEventPublisher outboxEventPublisher) {
        this.orderRepository = orderRepository;
        this.orderLineRepository = orderLineRepository;
        this.inventoryAllocationService = inventoryAllocationService;
        this.outboxEventPublisher = outboxEventPublisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderView allocatePick(Long warehouseId, Long orderId, String actor) {
        int updated = orderRepository.transitionReservedToAllocatedForPickAtomically(orderId, warehouseId);
        CustomerOrder order = orderRepository.findByIdAndWarehouseId(orderId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order " + orderId + " not found in warehouse " + warehouseId));

        if (updated == 0) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "INVALID_ORDER_STATE",
                    "Order " + order.getOrderNumber() + " must be RESERVED to allocate pick (current: " + order.getStatus() + ")");
        }

        outboxEventPublisher.publish(warehouseId, "CUSTOMER_ORDER", String.valueOf(orderId),
                "ORDER_ALLOCATED_FOR_PICK", Map.of("orderNumber", order.getOrderNumber(), "actor", actor));

        return OrderView.from(order, orderLineRepository.findByOrderIdOrderBySkuIdAsc(orderId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderView shipOrder(Long warehouseId, Long orderId, String actor) {
        int updated = orderRepository.transitionAllocatedToShippedAtomically(orderId, warehouseId);
        CustomerOrder order = orderRepository.findByIdAndWarehouseId(orderId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order " + orderId + " not found in warehouse " + warehouseId));

        if (updated == 0) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "INVALID_ORDER_STATE",
                    "Order " + order.getOrderNumber() + " must be ALLOCATED_FOR_PICK to ship (current: " + order.getStatus() + ")");
        }

        List<OrderLine> lines = orderLineRepository.findByOrderIdOrderBySkuIdAsc(orderId);
        List<InventoryAllocationService.OrderLineCommand> commands = lines.stream()
                .map(l -> new InventoryAllocationService.OrderLineCommand(l.getSkuId(), l.getOrderedQty()))
                .toList();

        inventoryAllocationService.deductReservedStockOnShip(warehouseId, orderId, commands, actor);

        outboxEventPublisher.publish(warehouseId, "CUSTOMER_ORDER", String.valueOf(orderId),
                "ORDER_SHIPPED", Map.of("orderNumber", order.getOrderNumber(), "actor", actor));

        return OrderView.from(order, lines);
    }
}
