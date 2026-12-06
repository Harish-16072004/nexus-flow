package com.nexusflow.platform.ordering.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.inventory.service.InventoryAllocationService;
import com.nexusflow.platform.ordering.domain.CustomerOrder;
import com.nexusflow.platform.ordering.domain.HoldReasonCode;
import com.nexusflow.platform.ordering.domain.OrderLine;
import com.nexusflow.platform.ordering.domain.OrderStatus;
import com.nexusflow.platform.ordering.repository.CustomerOrderRepository;
import com.nexusflow.platform.ordering.repository.OrderLineRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class OrderCheckoutService {

    public record CreateOrderLineRequest(Long skuId, int orderedQty, BigDecimal unitPrice) {}
    public record CreateOrderRequest(
            String customerRef,
            HoldReasonCode requestedHoldReason,
            String holdNotes,
            List<CreateOrderLineRequest> lines
    ) {}

    private record MergedLine(int qty, BigDecimal unitPrice) {}

    private final CustomerOrderRepository orderRepository;
    private final OrderLineRepository orderLineRepository;
    private final InventoryAllocationService inventoryAllocationService;
    private final OutboxEventPublisher outboxEventPublisher;
    private final BigDecimal highValueHoldThreshold;

    public OrderCheckoutService(
            CustomerOrderRepository orderRepository,
            OrderLineRepository orderLineRepository,
            InventoryAllocationService inventoryAllocationService,
            OutboxEventPublisher outboxEventPublisher,
            @Value("${nexusflow.ordering.high-value-hold-threshold:15000.0000}") BigDecimal highValueHoldThreshold) {
        this.orderRepository = orderRepository;
        this.orderLineRepository = orderLineRepository;
        this.inventoryAllocationService = inventoryAllocationService;
        this.outboxEventPublisher = outboxEventPublisher;
        this.highValueHoldThreshold = highValueHoldThreshold;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderView checkout(Long warehouseId, CreateOrderRequest request, String actor) {
        if (request.customerRef() == null || request.customerRef().isBlank()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "MISSING_CUSTOMER_REF",
                    "customerRef is required");
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "EMPTY_ORDER_LINES",
                    "Order must contain at least one line item");
        }

        // Aggregate duplicate SKUs deterministically by skuId ASC
        Map<Long, MergedLine> mergedBySku = new TreeMap<>();
        for (CreateOrderLineRequest reqLine : request.lines()) {
            if (reqLine.skuId() == null || reqLine.orderedQty() <= 0
                    || reqLine.unitPrice() == null || reqLine.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new NexusFlowException(HttpStatus.BAD_REQUEST, "INVALID_ORDER_LINE",
                        "Order line requires positive orderedQty and non-negative unitPrice");
            }
            mergedBySku.merge(reqLine.skuId(), new MergedLine(reqLine.orderedQty(), reqLine.unitPrice()),
                    (a, b) -> {
                        if (a.unitPrice().compareTo(b.unitPrice()) != 0) {
                            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "CONFLICTING_SKU_UNIT_PRICE",
                                    "Duplicate SKU " + reqLine.skuId() + " has conflicting unit prices");
                        }
                        return new MergedLine(a.qty() + b.qty(), a.unitPrice());
                    });
        }

        BigDecimal totalAmount = mergedBySku.values().stream()
                .map(l -> l.unitPrice().multiply(BigDecimal.valueOf(l.qty())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        HoldReasonCode holdReason = request.requestedHoldReason();
        String holdNotes = request.holdNotes();
        if (holdReason == null && totalAmount.compareTo(highValueHoldThreshold) > 0) {
            holdReason = HoldReasonCode.HIGH_VALUE_MANUAL_REVIEW;
            holdNotes = holdNotes != null ? holdNotes : "Order total exceeds manual review threshold " + highValueHoldThreshold;
        }
        OrderStatus initialStatus = holdReason != null ? OrderStatus.HELD_FOR_REVIEW : OrderStatus.RESERVED;

        String orderNumber = "ORD-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        CustomerOrder order = orderRepository.save(new CustomerOrder(
                orderNumber,
                warehouseId,
                request.customerRef().trim(),
                initialStatus,
                holdReason,
                holdNotes,
                totalAmount
        ));

        List<OrderLine> savedLines = new ArrayList<>();
        List<InventoryAllocationService.OrderLineCommand> commands = new ArrayList<>();
        for (Map.Entry<Long, MergedLine> entry : mergedBySku.entrySet()) {
            Long skuId = entry.getKey();
            MergedLine ml = entry.getValue();
            savedLines.add(orderLineRepository.save(new OrderLine(order.getId(), skuId, ml.qty(), ml.unitPrice())));
            commands.add(new InventoryAllocationService.OrderLineCommand(skuId, ml.qty()));
        }

        inventoryAllocationService.reserveStockForOrder(warehouseId, order.getId(), commands, actor);

        outboxEventPublisher.publish(warehouseId, "CUSTOMER_ORDER", String.valueOf(order.getId()),
                "ORDER_RESERVED", Map.of(
                        "orderNumber", order.getOrderNumber(),
                        "status", order.getStatus().name(),
                        "totalAmount", totalAmount));

        return OrderView.from(order, savedLines);
    }

    @Transactional(readOnly = true)
    public List<OrderView> listOrders(Long warehouseId, OrderStatus status) {
        List<CustomerOrder> orders = status == null
                ? orderRepository.findByWarehouseIdOrderByCreatedAtDescIdDesc(warehouseId)
                : orderRepository.findByWarehouseIdAndStatusOrderByCreatedAtDescIdDesc(warehouseId, status);
        return orders.stream()
                .map(o -> OrderView.from(o, orderLineRepository.findByOrderIdOrderBySkuIdAsc(o.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderView getOrder(Long warehouseId, Long orderId) {
        CustomerOrder order = orderRepository.findByIdAndWarehouseId(orderId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order " + orderId + " not found in warehouse " + warehouseId));
        return OrderView.from(order, orderLineRepository.findByOrderIdOrderBySkuIdAsc(orderId));
    }
}
