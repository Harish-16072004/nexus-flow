package com.nexusflow.platform.procurement.web;

import com.nexusflow.platform.common.idempotency.Idempotent;
import com.nexusflow.platform.procurement.service.PartialGoodsReceiptService;
import com.nexusflow.platform.procurement.service.SupplierPoApprovalService;
import com.nexusflow.platform.security.WarehouseContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/purchase-orders")
public class PurchaseOrderController {

    private final SupplierPoApprovalService poApprovalService;
    private final PartialGoodsReceiptService goodsReceiptService;

    public PurchaseOrderController(SupplierPoApprovalService poApprovalService,
                                   PartialGoodsReceiptService goodsReceiptService) {
        this.poApprovalService = poApprovalService;
        this.goodsReceiptService = goodsReceiptService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('BUYER','PROCUREMENT_MANAGER','WAREHOUSE_CLERK','WAREHOUSE_MANAGER','OPS_ANALYST','PLATFORM_ADMIN')")
    public List<SupplierPoApprovalService.PoView> listPurchaseOrders() {
        return poApprovalService.listWarehousePurchaseOrders(WarehouseContext.requireWarehouseId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('BUYER','PROCUREMENT_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "CREATE_PO")
    public SupplierPoApprovalService.PoView createPurchaseOrder(
            @Valid @RequestBody SupplierPoApprovalService.CreatePoRequest request) {
        return poApprovalService.createPurchaseOrder(
                WarehouseContext.requireWarehouseId(), request, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAnyRole('PROCUREMENT_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "APPROVE_PO")
    public SupplierPoApprovalService.PoView approvePurchaseOrder(@PathVariable Long id) {
        return poApprovalService.approvePurchaseOrder(
                WarehouseContext.requireWarehouseId(), id, WarehouseContext.currentActor());
    }

    @PostMapping("/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('WAREHOUSE_CLERK','WAREHOUSE_MANAGER','PLATFORM_ADMIN')")
    @Idempotent(scope = "RECEIVE_PO_GOODS")
    public PartialGoodsReceiptService.GoodsReceiptResponse recordReceipt(
            @PathVariable Long id,
            @Valid @RequestBody PartialGoodsReceiptService.RecordGoodsReceiptRequest request) {
        return goodsReceiptService.receiveGoods(
                WarehouseContext.requireWarehouseId(), id, request, WarehouseContext.currentActor());
    }
}
