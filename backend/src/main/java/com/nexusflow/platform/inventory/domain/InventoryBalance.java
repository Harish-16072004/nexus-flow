package com.nexusflow.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "inventory_balances")
public class InventoryBalance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "warehouse_id", nullable = false)
    private Long warehouseId;

    @Column(name = "sku_id", nullable = false)
    private Long skuId;

    @Column(name = "on_hand_qty", nullable = false)
    private int onHandQty;

    @Column(name = "reserved_qty", nullable = false)
    private int reservedQty;

    @Column(name = "available_qty", insertable = false, updatable = false)
    private Integer availableQty;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;

    protected InventoryBalance() {}

    public InventoryBalance(Long warehouseId, Long skuId, int onHandQty, int reservedQty) {
        this.warehouseId = warehouseId;
        this.skuId = skuId;
        this.onHandQty = onHandQty;
        this.reservedQty = reservedQty;
    }

    public Long getId() { return id; }
    public Long getWarehouseId() { return warehouseId; }
    public Long getSkuId() { return skuId; }
    public int getOnHandQty() { return onHandQty; }
    public void setOnHandQty(int onHandQty) { this.onHandQty = onHandQty; }
    public int getReservedQty() { return reservedQty; }
    public void setReservedQty(int reservedQty) { this.reservedQty = reservedQty; }
    public int getAvailableQty() { return onHandQty - reservedQty; }
    public long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
