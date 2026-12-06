package com.nexusflow.platform.procurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "goods_receipt_lines")
public class GoodsReceiptLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "goods_receipt_id", nullable = false)
    private Long goodsReceiptId;

    @Column(name = "po_line_id", nullable = false)
    private Long poLineId;

    @Column(name = "sku_id", nullable = false)
    private Long skuId;

    @Column(name = "accepted_qty", nullable = false)
    private int acceptedQty;

    @Column(name = "rejected_qty", nullable = false)
    private int rejectedQty;

    @Column(name = "rejection_reason", length = 255)
    private String rejectionReason;

    protected GoodsReceiptLine() {}

    public GoodsReceiptLine(Long goodsReceiptId, Long poLineId, Long skuId,
                            int acceptedQty, int rejectedQty, String rejectionReason) {
        this.goodsReceiptId = goodsReceiptId;
        this.poLineId = poLineId;
        this.skuId = skuId;
        this.acceptedQty = acceptedQty;
        this.rejectedQty = rejectedQty;
        this.rejectionReason = rejectionReason;
    }

    public Long getId() { return id; }
    public Long getGoodsReceiptId() { return goodsReceiptId; }
    public Long getPoLineId() { return poLineId; }
    public Long getSkuId() { return skuId; }
    public int getAcceptedQty() { return acceptedQty; }
    public int getRejectedQty() { return rejectedQty; }
    public String getRejectionReason() { return rejectionReason; }
}
