package com.nexusflow.platform.procurement.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.inventory.domain.Warehouse;
import com.nexusflow.platform.inventory.repository.SkuRepository;
import com.nexusflow.platform.inventory.repository.WarehouseRepository;
import com.nexusflow.platform.procurement.domain.PoStatus;
import com.nexusflow.platform.procurement.domain.PurchaseOrder;
import com.nexusflow.platform.procurement.domain.PurchaseOrderLine;
import com.nexusflow.platform.procurement.repository.PurchaseOrderLineRepository;
import com.nexusflow.platform.procurement.repository.PurchaseOrderRepository;
import com.nexusflow.platform.procurement.repository.SupplierRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class SupplierPoApprovalService {

    public record CreatePoLineRequest(Long skuId, int orderedQty, BigDecimal unitCost) {}
    public record CreatePoRequest(Long supplierId, boolean submitForApproval, List<CreatePoLineRequest> lines) {}
    public record PoLineView(Long id, Long skuId, int orderedQty, int receivedQty, BigDecimal unitCost) {}
    public record PoView(Long id, String poNumber, Long supplierId, Long warehouseId, PoStatus status,
                         String createdBy, String approvedBy, Instant approvedAt, BigDecimal totalAmount,
                         List<PoLineView> lines) {}

    private final PurchaseOrderRepository poRepository;
    private final PurchaseOrderLineRepository poLineRepository;
    private final SupplierRepository supplierRepository;
    private final WarehouseRepository warehouseRepository;
    private final SkuRepository skuRepository;
    private final OutboxEventPublisher outboxEventPublisher;

    public SupplierPoApprovalService(PurchaseOrderRepository poRepository,
                                     PurchaseOrderLineRepository poLineRepository,
                                     SupplierRepository supplierRepository,
                                     WarehouseRepository warehouseRepository,
                                     SkuRepository skuRepository,
                                     OutboxEventPublisher outboxEventPublisher) {
        this.poRepository = poRepository;
        this.poLineRepository = poLineRepository;
        this.supplierRepository = supplierRepository;
        this.warehouseRepository = warehouseRepository;
        this.skuRepository = skuRepository;
        this.outboxEventPublisher = outboxEventPublisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PoView createPurchaseOrder(Long warehouseId, CreatePoRequest request, String actor) {
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "EMPTY_PO_LINES", "PO must contain at least one line");
        }
        warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "WAREHOUSE_NOT_FOUND",
                        "Warehouse " + warehouseId + " not found"));
        supplierRepository.findById(request.supplierId())
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "SUPPLIER_NOT_FOUND",
                        "Supplier " + request.supplierId() + " not found"));

        Set<Long> seenSkus = new HashSet<>();
        for (CreatePoLineRequest line : request.lines()) {
            if (line.orderedQty() <= 0 || line.unitCost() == null || line.unitCost().compareTo(BigDecimal.ZERO) < 0) {
                throw new NexusFlowException(HttpStatus.BAD_REQUEST, "INVALID_PO_LINE",
                        "Ordered quantity must be positive and unit cost non-negative");
            }
            if (!seenSkus.add(line.skuId())) {
                throw new NexusFlowException(HttpStatus.BAD_REQUEST, "DUPLICATE_PO_SKU",
                        "Duplicate SKU " + line.skuId() + " in PO lines");
            }
            skuRepository.findById(line.skuId())
                    .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "SKU_NOT_FOUND",
                            "SKU " + line.skuId() + " not found"));
        }

        PoStatus initialStatus = request.submitForApproval() ? PoStatus.PENDING_APPROVAL : PoStatus.DRAFT;
        String poNumber = "PO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        PurchaseOrder po = poRepository.save(new PurchaseOrder(poNumber, request.supplierId(), warehouseId, initialStatus, actor));

        List<PurchaseOrderLine> savedLines = request.lines().stream()
                .sorted(Comparator.comparing(CreatePoLineRequest::skuId))
                .map(l -> poLineRepository.save(new PurchaseOrderLine(po.getId(), l.skuId(), l.orderedQty(), l.unitCost())))
                .toList();

        outboxEventPublisher.publish(warehouseId, "PURCHASE_ORDER", String.valueOf(po.getId()),
                "PO_CREATED", Map.of("poNumber", po.getPoNumber(), "status", po.getStatus().name()));

        return toView(po, savedLines);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PoView approvePurchaseOrder(Long warehouseId, Long poId, String actor) {
        PurchaseOrder po = poRepository.lockByIdAndWarehouseIdForUpdate(poId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "PO_NOT_FOUND",
                        "Purchase order " + poId + " not found in warehouse " + warehouseId));

        if (po.getStatus() != PoStatus.DRAFT && po.getStatus() != PoStatus.PENDING_APPROVAL) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "INVALID_PO_STATE",
                    "Purchase order " + po.getPoNumber() + " cannot be approved in status " + po.getStatus());
        }

        List<PurchaseOrderLine> lines = poLineRepository.lockLinesByPoIdOrderedForUpdate(poId);
        BigDecimal totalValue = computeTotalAmount(lines);

        Warehouse warehouse = warehouseRepository.findById(warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "WAREHOUSE_NOT_FOUND",
                        "Warehouse " + warehouseId + " not found"));

        if (totalValue.compareTo(warehouse.getPoApprovalThreshold()) > 0
                && po.getCreatedBy().equalsIgnoreCase(actor)) {
            throw new NexusFlowException(HttpStatus.FORBIDDEN, "PO_APPROVAL_SEPARATION_OF_DUTIES",
                    "PO value " + totalValue + " exceeds threshold " + warehouse.getPoApprovalThreshold()
                            + "; creator cannot self-approve",
                    Map.of("poId", poId, "totalValue", totalValue, "threshold", warehouse.getPoApprovalThreshold()));
        }

        po.setStatus(PoStatus.APPROVED);
        po.setApprovedBy(actor);
        po.setApprovedAt(Instant.now());
        poRepository.save(po);

        outboxEventPublisher.publish(warehouseId, "PURCHASE_ORDER", String.valueOf(po.getId()),
                "PO_APPROVED", Map.of("poNumber", po.getPoNumber(), "approvedBy", actor));

        return toView(po, lines);
    }

    @Transactional(readOnly = true)
    public List<PoView> listWarehousePurchaseOrders(Long warehouseId) {
        return poRepository.findByWarehouseIdOrderByCreatedAtDescIdDesc(warehouseId).stream()
                .map(po -> toView(po, poLineRepository.findByPurchaseOrderIdOrderBySkuIdAsc(po.getId())))
                .toList();
    }

    private BigDecimal computeTotalAmount(List<PurchaseOrderLine> lines) {
        return lines.stream()
                .map(l -> l.getUnitCost().multiply(BigDecimal.valueOf(l.getOrderedQty())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private PoView toView(PurchaseOrder po, List<PurchaseOrderLine> lines) {
        List<PoLineView> lineViews = lines.stream()
                .map(l -> new PoLineView(l.getId(), l.getSkuId(), l.getOrderedQty(), l.getReceivedQty(), l.getUnitCost()))
                .toList();
        return new PoView(po.getId(), po.getPoNumber(), po.getSupplierId(), po.getWarehouseId(),
                po.getStatus(), po.getCreatedBy(), po.getApprovedBy(), po.getApprovedAt(),
                computeTotalAmount(lines), lineViews);
    }
}
