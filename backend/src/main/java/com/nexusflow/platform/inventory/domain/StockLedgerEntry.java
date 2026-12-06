package com.nexusflow.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "stock_ledger_entries")
public class StockLedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "warehouse_id", nullable = false, updatable = false)
    private Long warehouseId;

    @Column(name = "sku_id", nullable = false, updatable = false)
    private Long skuId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, updatable = false, length = 40)
    private MovementType movementType;

    @Column(name = "on_hand_delta", nullable = false, updatable = false)
    private int onHandDelta;

    @Column(name = "reserved_delta", nullable = false, updatable = false)
    private int reservedDelta;

    @Column(name = "resulting_on_hand", nullable = false, updatable = false)
    private int resultingOnHand;

    @Column(name = "resulting_reserved", nullable = false, updatable = false)
    private int resultingReserved;

    @Column(name = "reference_type", nullable = false, updatable = false, length = 40)
    private String referenceType;

    @Column(name = "reference_id", nullable = false, updatable = false, length = 64)
    private String referenceId;

    @Column(name = "correlation_id", updatable = false, length = 64)
    private String correlationId;

    @Column(name = "actor_subject", nullable = false, updatable = false, length = 128)
    private String actorSubject;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected StockLedgerEntry() {}

    private StockLedgerEntry(Builder b) {
        this.warehouseId = b.warehouseId;
        this.skuId = b.skuId;
        this.movementType = b.movementType;
        this.onHandDelta = b.onHandDelta;
        this.reservedDelta = b.reservedDelta;
        this.resultingOnHand = b.resultingOnHand;
        this.resultingReserved = b.resultingReserved;
        this.referenceType = b.referenceType;
        this.referenceId = b.referenceId;
        this.correlationId = b.correlationId;
        this.actorSubject = b.actorSubject;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Long getId() { return id; }
    public Long getWarehouseId() { return warehouseId; }
    public Long getSkuId() { return skuId; }
    public MovementType getMovementType() { return movementType; }
    public int getOnHandDelta() { return onHandDelta; }
    public int getReservedDelta() { return reservedDelta; }
    public int getResultingOnHand() { return resultingOnHand; }
    public int getResultingReserved() { return resultingReserved; }
    public String getReferenceType() { return referenceType; }
    public String getReferenceId() { return referenceId; }
    public String getCorrelationId() { return correlationId; }
    public String getActorSubject() { return actorSubject; }
    public Instant getCreatedAt() { return createdAt; }

    public static final class Builder {
        private Long warehouseId;
        private Long skuId;
        private MovementType movementType;
        private int onHandDelta;
        private int reservedDelta;
        private int resultingOnHand;
        private int resultingReserved;
        private String referenceType;
        private String referenceId;
        private String correlationId;
        private String actorSubject;

        public Builder warehouseId(Long warehouseId) { this.warehouseId = warehouseId; return this; }
        public Builder skuId(Long skuId) { this.skuId = skuId; return this; }
        public Builder movementType(MovementType movementType) { this.movementType = movementType; return this; }
        public Builder onHandDelta(int onHandDelta) { this.onHandDelta = onHandDelta; return this; }
        public Builder reservedDelta(int reservedDelta) { this.reservedDelta = reservedDelta; return this; }
        public Builder resultingOnHand(int resultingOnHand) { this.resultingOnHand = resultingOnHand; return this; }
        public Builder resultingReserved(int resultingReserved) { this.resultingReserved = resultingReserved; return this; }
        public Builder referenceType(String referenceType) { this.referenceType = referenceType; return this; }
        public Builder referenceId(String referenceId) { this.referenceId = referenceId; return this; }
        public Builder correlationId(String correlationId) { this.correlationId = correlationId; return this; }
        public Builder actorSubject(String actorSubject) { this.actorSubject = actorSubject; return this; }

        public StockLedgerEntry build() {
            return new StockLedgerEntry(this);
        }
    }
}
