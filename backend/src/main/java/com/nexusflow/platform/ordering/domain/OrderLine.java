package com.nexusflow.platform.ordering.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "customer_order_lines")
public class OrderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "sku_id", nullable = false)
    private Long skuId;

    @Column(name = "ordered_qty", nullable = false)
    private int orderedQty;

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal unitPrice;

    protected OrderLine() {}

    public OrderLine(Long orderId, Long skuId, int orderedQty, BigDecimal unitPrice) {
        this.orderId = orderId;
        this.skuId = skuId;
        this.orderedQty = orderedQty;
        this.unitPrice = unitPrice;
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public Long getSkuId() { return skuId; }
    public int getOrderedQty() { return orderedQty; }
    public BigDecimal getUnitPrice() { return unitPrice; }
}
