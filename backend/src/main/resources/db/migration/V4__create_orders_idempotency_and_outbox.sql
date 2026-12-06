CREATE TABLE customer_orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_number VARCHAR(36) NOT NULL UNIQUE,
    warehouse_id BIGINT NOT NULL,
    customer_ref VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    hold_reason_code VARCHAR(64) NULL,
    hold_notes VARCHAR(512) NULL,
    total_amount DECIMAL(19, 4) NOT NULL,
    cancelled_at TIMESTAMP(6) NULL,
    cancel_reason VARCHAR(255) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_orders_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id),
    INDEX idx_orders_wh_status (warehouse_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE customer_order_lines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    ordered_qty INT NOT NULL,
    unit_price DECIMAL(19, 4) NOT NULL,
    CONSTRAINT fk_col_order FOREIGN KEY (order_id) REFERENCES customer_orders(id),
    CONSTRAINT fk_col_sku FOREIGN KEY (sku_id) REFERENCES skus(id),
    CONSTRAINT uq_order_sku UNIQUE (order_id, sku_id),
    CONSTRAINT chk_col_qty_pos CHECK (ordered_qty > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE idempotency_records (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    endpoint_scope VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_sha256 CHAR(64) NOT NULL,
    execution_status VARCHAR(20) NOT NULL,
    lock_expires_at TIMESTAMP(6) NOT NULL,
    http_status INT NULL,
    response_json JSON NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT uq_idemp_scope_key UNIQUE (warehouse_id, endpoint_scope, idempotency_key),
    INDEX idx_idemp_expires_at (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE domain_outbox_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    aggregate_type VARCHAR(40) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload_json JSON NOT NULL,
    correlation_id VARCHAR(64) NULL,
    published_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_outbox_unpublished (published_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
