CREATE TABLE inventory_balances (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    on_hand_qty INT NOT NULL DEFAULT 0,
    reserved_qty INT NOT NULL DEFAULT 0,
    available_qty INT GENERATED ALWAYS AS (on_hand_qty - reserved_qty) VIRTUAL,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_inv_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id),
    CONSTRAINT fk_inv_sku FOREIGN KEY (sku_id) REFERENCES skus(id),
    CONSTRAINT uq_inv_warehouse_sku UNIQUE (warehouse_id, sku_id),
    CONSTRAINT chk_on_hand_non_negative CHECK (on_hand_qty >= 0),
    CONSTRAINT chk_reserved_non_negative CHECK (reserved_qty >= 0),
    CONSTRAINT chk_available_non_negative CHECK (on_hand_qty >= reserved_qty)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE stock_ledger_entries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    warehouse_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    movement_type VARCHAR(40) NOT NULL,
    on_hand_delta INT NOT NULL DEFAULT 0,
    reserved_delta INT NOT NULL DEFAULT 0,
    resulting_on_hand INT NOT NULL,
    resulting_reserved INT NOT NULL,
    reference_type VARCHAR(40) NOT NULL,
    reference_id VARCHAR(64) NOT NULL,
    correlation_id VARCHAR(64) NULL,
    actor_subject VARCHAR(128) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_ledger_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id),
    CONSTRAINT fk_ledger_sku FOREIGN KEY (sku_id) REFERENCES skus(id),
    CONSTRAINT uq_ledger_idempotent_event UNIQUE (warehouse_id, sku_id, movement_type, reference_type, reference_id),
    INDEX idx_ledger_wh_sku_time (warehouse_id, sku_id, created_at),
    INDEX idx_ledger_correlation (correlation_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER trg_prevent_ledger_update
BEFORE UPDATE ON stock_ledger_entries
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'IMMUTABLE_LEDGER_VIOLATION: stock_ledger_entries is append-only';

CREATE TRIGGER trg_prevent_ledger_delete
BEFORE DELETE ON stock_ledger_entries
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'IMMUTABLE_LEDGER_VIOLATION: stock_ledger_entries cannot be deleted';
