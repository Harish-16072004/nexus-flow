package com.nexusflow.platform.ordering.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "customer_orders")
public class CustomerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_number", nullable = false, unique = true, length = 36)
    private String orderNumber;

    @Column(name = "warehouse_id", nullable = false)
    private Long warehouseId;

    @Column(name = "customer_ref", nullable = false, length = 64)
    private String customerRef;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "hold_reason_code", length = 64)
    private HoldReasonCode holdReasonCode;

    @Column(name = "hold_notes", length = 512)
    private String holdNotes;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 255)
    private String cancelReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected CustomerOrder() {}

    public CustomerOrder(String orderNumber,
                         Long warehouseId,
                         String customerRef,
                         OrderStatus status,
                         HoldReasonCode holdReasonCode,
                         String holdNotes,
                         BigDecimal totalAmount) {
        this.orderNumber = orderNumber;
        this.warehouseId = warehouseId;
        this.customerRef = customerRef;
        this.status = status;
        this.holdReasonCode = holdReasonCode;
        this.holdNotes = holdNotes;
        this.totalAmount = totalAmount;
    }

    public Long getId() { return id; }
    public String getOrderNumber() { return orderNumber; }
    public Long getWarehouseId() { return warehouseId; }
    public String getCustomerRef() { return customerRef; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public HoldReasonCode getHoldReasonCode() { return holdReasonCode; }
    public String getHoldNotes() { return holdNotes; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public Instant getCancelledAt() { return cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
