package com.nexusflow.platform.procurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "goods_receipts")
public class GoodsReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "grn_number", nullable = false, unique = true, length = 40)
    private String grnNumber;

    @Column(name = "purchase_order_id", nullable = false)
    private Long purchaseOrderId;

    @Column(name = "warehouse_id", nullable = false)
    private Long warehouseId;

    @Column(name = "delivery_note_ref", nullable = false, length = 64)
    private String deliveryNoteRef;

    @Column(name = "received_by", nullable = false, length = 128)
    private String receivedBy;

    @Column(name = "received_at", nullable = false, updatable = false, insertable = false)
    private Instant receivedAt;

    protected GoodsReceipt() {}

    public GoodsReceipt(String grnNumber, Long purchaseOrderId, Long warehouseId, String deliveryNoteRef, String receivedBy) {
        this.grnNumber = grnNumber;
        this.purchaseOrderId = purchaseOrderId;
        this.warehouseId = warehouseId;
        this.deliveryNoteRef = deliveryNoteRef;
        this.receivedBy = receivedBy;
    }

    public Long getId() { return id; }
    public String getGrnNumber() { return grnNumber; }
    public Long getPurchaseOrderId() { return purchaseOrderId; }
    public Long getWarehouseId() { return warehouseId; }
    public String getDeliveryNoteRef() { return deliveryNoteRef; }
    public String getReceivedBy() { return receivedBy; }
    public Instant getReceivedAt() { return receivedAt; }
}
