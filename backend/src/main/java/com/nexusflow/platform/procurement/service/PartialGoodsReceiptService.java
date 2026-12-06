package com.nexusflow.platform.procurement.service;

import com.nexusflow.platform.common.exception.NexusFlowException;
import com.nexusflow.platform.common.outbox.OutboxEventPublisher;
import com.nexusflow.platform.inventory.service.InventoryAllocationService;
import com.nexusflow.platform.procurement.domain.GoodsReceipt;
import com.nexusflow.platform.procurement.domain.GoodsReceiptLine;
import com.nexusflow.platform.procurement.domain.PoStatus;
import com.nexusflow.platform.procurement.domain.PurchaseOrder;
import com.nexusflow.platform.procurement.domain.PurchaseOrderLine;
import com.nexusflow.platform.procurement.repository.GoodsReceiptLineRepository;
import com.nexusflow.platform.procurement.repository.GoodsReceiptRepository;
import com.nexusflow.platform.procurement.repository.PurchaseOrderLineRepository;
import com.nexusflow.platform.procurement.repository.PurchaseOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PartialGoodsReceiptService {

    public record ReceiptLineRequest(Long poLineId, Long skuId, int acceptedQty, int rejectedQty, String rejectionReason) {}
    public record RecordGoodsReceiptRequest(String deliveryNoteRef, List<ReceiptLineRequest> lines) {}
    public record GoodsReceiptResponse(Long receiptId, String grnNumber, Long purchaseOrderId, PoStatus poStatus,
                                       int totalAcceptedQty, int totalRejectedQty) {}

    private record AggregatedReceipt(int acceptedQty, int rejectedQty, String rejectionReason) {}

    private final PurchaseOrderRepository poRepository;
    private final PurchaseOrderLineRepository poLineRepository;
    private final GoodsReceiptRepository grnRepository;
    private final GoodsReceiptLineRepository grnLineRepository;
    private final InventoryAllocationService inventoryAllocationService;
    private final OutboxEventPublisher outboxEventPublisher;

    public PartialGoodsReceiptService(PurchaseOrderRepository poRepository,
                                      PurchaseOrderLineRepository poLineRepository,
                                      GoodsReceiptRepository grnRepository,
                                      GoodsReceiptLineRepository grnLineRepository,
                                      InventoryAllocationService inventoryAllocationService,
                                      OutboxEventPublisher outboxEventPublisher) {
        this.poRepository = poRepository;
        this.poLineRepository = poLineRepository;
        this.grnRepository = grnRepository;
        this.grnLineRepository = grnLineRepository;
        this.inventoryAllocationService = inventoryAllocationService;
        this.outboxEventPublisher = outboxEventPublisher;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GoodsReceiptResponse receiveGoods(Long warehouseId, Long poId, RecordGoodsReceiptRequest request, String actor) {
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "EMPTY_RECEIPT_LINES",
                    "Goods receipt must include at least one line");
        }
        if (request.deliveryNoteRef() == null || request.deliveryNoteRef().isBlank()) {
            throw new NexusFlowException(HttpStatus.BAD_REQUEST, "MISSING_DELIVERY_NOTE",
                    "deliveryNoteRef is required");
        }

        PurchaseOrder po = poRepository.lockByIdAndWarehouseIdForUpdate(poId, warehouseId)
                .orElseThrow(() -> new NexusFlowException(HttpStatus.NOT_FOUND, "PO_NOT_FOUND",
                        "Purchase order " + poId + " not found in warehouse " + warehouseId));

        if (po.getStatus() != PoStatus.APPROVED && po.getStatus() != PoStatus.PARTIALLY_RECEIVED) {
            throw new NexusFlowException(HttpStatus.CONFLICT, "INVALID_PO_STATE",
                    "PO " + po.getPoNumber() + " cannot receive goods in status " + po.getStatus());
        }

        List<PurchaseOrderLine> poLines = poLineRepository.lockLinesByPoIdOrderedForUpdate(poId);
        Map<Long, PurchaseOrderLine> byPoLineId = poLines.stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getId, Function.identity()));
        Map<Long, PurchaseOrderLine> bySkuId = poLines.stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getSkuId, Function.identity()));

        // Aggregate receipt lines deterministically by PurchaseOrderLine ID (sorted by skuId ASC)
        Map<Long, AggregatedReceipt> aggregatedByLineId = new TreeMap<>();
        for (ReceiptLineRequest reqLine : request.lines()) {
            if (reqLine.acceptedQty() <= 0 || reqLine.rejectedQty() < 0) {
                throw new NexusFlowException(HttpStatus.BAD_REQUEST, "INVALID_RECEIPT_QTY",
                        "acceptedQty must be > 0 and rejectedQty must be >= 0");
            }
            PurchaseOrderLine target = reqLine.poLineId() != null
                    ? byPoLineId.get(reqLine.poLineId())
                    : bySkuId.get(reqLine.skuId());
            if (target == null) {
                throw new NexusFlowException(HttpStatus.NOT_FOUND, "PO_LINE_NOT_FOUND",
                        "Matching PO line not found on PO " + po.getPoNumber());
            }
            aggregatedByLineId.merge(target.getId(),
                    new AggregatedReceipt(reqLine.acceptedQty(), reqLine.rejectedQty(), reqLine.rejectionReason()),
                    (a, b) -> new AggregatedReceipt(
                            a.acceptedQty() + b.acceptedQty(),
                            a.rejectedQty() + b.rejectedQty(),
                            a.rejectionReason() != null ? a.rejectionReason() : b.rejectionReason()));
        }

        List<PurchaseOrderLine> targetLines = aggregatedByLineId.keySet().stream()
                .map(byPoLineId::get)
                .sorted(Comparator.comparing(PurchaseOrderLine::getSkuId))
                .toList();

        for (PurchaseOrderLine line : targetLines) {
            AggregatedReceipt rec = aggregatedByLineId.get(line.getId());
            int newReceived = line.getReceivedQty() + rec.acceptedQty();
            if (newReceived > line.getOrderedQty()) {
                throw new NexusFlowException(HttpStatus.CONFLICT, "PO_LINE_OVER_RECEIPT",
                        "Accepted qty exceeds remaining ordered qty for SKU " + line.getSkuId(),
                        Map.of("poLineId", line.getId(), "orderedQty", line.getOrderedQty(),
                                "alreadyReceivedQty", line.getReceivedQty(), "attemptedAcceptedQty", rec.acceptedQty()));
            }
        }

        String grnNumber = "GRN-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        GoodsReceipt grn = grnRepository.save(new GoodsReceipt(
                grnNumber, poId, warehouseId, request.deliveryNoteRef().trim(), actor));

        List<InventoryAllocationService.OrderLineCommand> stockCredits = new ArrayList<>();
        int totalAccepted = 0;
        int totalRejected = 0;

        for (PurchaseOrderLine line : targetLines) {
            AggregatedReceipt rec = aggregatedByLineId.get(line.getId());
            line.setReceivedQty(line.getReceivedQty() + rec.acceptedQty());
            poLineRepository.save(line);

            grnLineRepository.save(new GoodsReceiptLine(
                    grn.getId(), line.getId(), line.getSkuId(),
                    rec.acceptedQty(), rec.rejectedQty(), rec.rejectionReason()));

            stockCredits.add(new InventoryAllocationService.OrderLineCommand(line.getSkuId(), rec.acceptedQty()));
            totalAccepted += rec.acceptedQty();
            totalRejected += rec.rejectedQty();
        }

        inventoryAllocationService.creditStockOnGoodsReceipt(warehouseId, grnNumber, stockCredits, actor);

        boolean allReceived = poLines.stream().allMatch(l -> l.getReceivedQty() == l.getOrderedQty());
        po.setStatus(allReceived ? PoStatus.FULLY_RECEIVED : PoStatus.PARTIALLY_RECEIVED);
        poRepository.save(po);

        outboxEventPublisher.publish(warehouseId, "GOODS_RECEIPT", String.valueOf(grn.getId()),
                "GOODS_RECEIPT_RECORDED", Map.of(
                        "grnNumber", grnNumber,
                        "purchaseOrderId", poId,
                        "poStatus", po.getStatus().name(),
                        "totalAcceptedQty", totalAccepted,
                        "totalRejectedQty", totalRejected));

        return new GoodsReceiptResponse(grn.getId(), grnNumber, poId, po.getStatus(), totalAccepted, totalRejected);
    }
}
