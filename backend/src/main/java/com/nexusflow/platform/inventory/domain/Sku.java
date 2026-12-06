package com.nexusflow.platform.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "skus")
public class Sku {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku_code", nullable = false, unique = true, length = 64)
    private String skuCode;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "uom", nullable = false, length = 16)
    private String uom = "EACH";

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    protected Sku() {}

    public Long getId() { return id; }
    public String getSkuCode() { return skuCode; }
    public String getName() { return name; }
    public String getUom() { return uom; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
