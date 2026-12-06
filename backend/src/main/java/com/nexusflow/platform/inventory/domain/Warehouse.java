package com.nexusflow.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "warehouses")
public class Warehouse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "warehouse_code", nullable = false, unique = true, length = 32)
    private String warehouseCode;

    @Column(name = "name", nullable = false, length = 128)
    private String name;

    @Column(name = "region", nullable = false, length = 64)
    private String region;

    @Column(name = "po_approval_threshold", nullable = false, precision = 19, scale = 4)
    private BigDecimal poApprovalThreshold;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    protected Warehouse() {}

    public Long getId() { return id; }
    public String getWarehouseCode() { return warehouseCode; }
    public String getName() { return name; }
    public String getRegion() { return region; }
    public BigDecimal getPoApprovalThreshold() { return poApprovalThreshold; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
