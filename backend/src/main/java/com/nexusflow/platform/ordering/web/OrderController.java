package com.nexusflow.platform.ordering.web;

import com.nexusflow.platform.common.idempotency.Idempotent;
import com.nexusflow.platform.ordering.domain.OrderStatus;
import com.nexusflow.platform.ordering.service.OrderCheckoutService;
import com.nexusflow.platform.ordering.service.OrderFulfillmentService;
import com.nexusflow.platform.ordering.service.OrderHoldService;
import com.nexusflow.platform.ordering.service.OrderView;
import com.nexusflow.platform.ordering.statemachine.ReleaseOnceCancellationHandler;
import com.nexusflow.platform.security.WarehouseContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    public record CancelOrderRequest(String reason) {}

    private final OrderCheckoutService checkoutService;
    private final OrderHoldService holdService;
    private final OrderFulfillmentService fulfillmentService;
    private final ReleaseOnceCancellationHandler cancellationHandler;

    public OrderController(OrderCheckoutService checkoutService,
                           OrderHoldService holdService,
                           OrderFulfillmentService fulfillmentService,
                           ReleaseOnceCancellationHandler cancellationHandler) {
        this.checkoutService = checkoutService;
        this.holdService = holdService;
        this.fulfillmentService = fulfillmentService;
        this.cancellationHandler = cancellationHandler;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ORDER_SERVICE','OPS_ANALYST','WAREHOUSE_CLERK','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public List<OrderView> listOrders(@RequestParam(required = false) OrderStatus status) {
        return checkoutService.listOrders(WarehouseContext.requireWarehouseId(), status);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ORDER_SERVICE','OPS_ANALYST','WAREHOUSE_CLERK','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    public OrderView getOrder(@PathVariable Long id) {
        return checkoutService.getOrder(WarehouseContext.requireWarehouseId(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ORDER_SERVICE','OPS_ANALYST','PLATFORM_ADMIN')")
    @Idempotent(scope = "CREATE_ORDER")
    public OrderView createOrder(@Valid @RequestBody OrderCheckoutService.CreateOrderRequest request) {
        return checkoutService.checkout(
                WarehouseContext.requireWarehouseId(), request, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/release-hold")
    @PreAuthorize("hasAnyRole('OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "RELEASE_ORDER_HOLD")
    public OrderView releaseHold(@PathVariable Long id) {
        return holdService.releaseHold(
                WarehouseContext.requireWarehouseId(), id, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/allocate-pick")
    @PreAuthorize("hasAnyRole('WAREHOUSE_CLERK','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "ALLOCATE_PICK")
    public OrderView allocatePick(@PathVariable Long id) {
        return fulfillmentService.allocatePick(
                WarehouseContext.requireWarehouseId(), id, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/ship")
    @PreAuthorize("hasAnyRole('WAREHOUSE_CLERK','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "SHIP_ORDER")
    public OrderView shipOrder(@PathVariable Long id) {
        return fulfillmentService.shipOrder(
                WarehouseContext.requireWarehouseId(), id, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ORDER_SERVICE','OPS_ANALYST','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "CANCEL_ORDER")
    public OrderView cancelOrder(@PathVariable Long id,
                                 @RequestBody(required = false) CancelOrderRequest request) {
        String reason = request != null ? request.reason() : null;
        return cancellationHandler.cancelOrder(
                WarehouseContext.requireWarehouseId(), id, reason, WarehouseContext.currentActor());
    }
}
