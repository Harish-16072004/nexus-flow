package com.nexusflow.platform.procurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "purchase_order_lines")
public class PurchaseOrderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "purchase_order_id", nullable = false)
    private Long purchaseOrderId;

    @Column(name = "sku_id", nullable = false)
    private Long skuId;

    @Column(name = "ordered_qty", nullable = false)
    private int orderedQty;

    @Column(name = "received_qty", nullable = false)
    private int receivedQty;

    @Column(name = "unit_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitCost;

    protected PurchaseOrderLine() {}

    public PurchaseOrderLine(Long purchaseOrderId, Long skuId, int orderedQty, BigDecimal unitCost) {
        this.purchaseOrderId = purchaseOrderId;
        this.skuId = skuId;
        this.orderedQty = orderedQty;
        this.receivedQty = 0;
        this.unitCost = unitCost;
    }

    public Long getId() { return id; }
    public Long getPurchaseOrderId() { return purchaseOrderId; }
    public Long getSkuId() { return skuId; }
    public int getOrderedQty() { return orderedQty; }
    public int getReceivedQty() { return receivedQty; }
    public void setReceivedQty(int receivedQty) { this.receivedQty = receivedQty; }
    public BigDecimal getUnitCost() { return unitCost; }
}
