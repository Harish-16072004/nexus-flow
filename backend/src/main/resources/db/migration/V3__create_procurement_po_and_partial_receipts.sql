CREATE TABLE purchase_orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    po_number VARCHAR(32) NOT NULL UNIQUE,
    supplier_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    approved_by VARCHAR(128) NULL,
    approved_at TIMESTAMP(6) NULL,
    created_by VARCHAR(128) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_po_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers(id),
    CONSTRAINT fk_po_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE purchase_order_lines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    purchase_order_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    ordered_qty INT NOT NULL,
    received_qty INT NOT NULL DEFAULT 0,
    unit_cost DECIMAL(19, 4) NOT NULL,
    CONSTRAINT fk_pol_po FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id),
    CONSTRAINT fk_pol_sku FOREIGN KEY (sku_id) REFERENCES skus(id),
    CONSTRAINT uq_po_sku UNIQUE (purchase_order_id, sku_id),
    CONSTRAINT chk_po_qty_bounds CHECK (ordered_qty > 0 AND received_qty >= 0 AND received_qty <= ordered_qty)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE goods_receipts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    grn_number VARCHAR(40) NOT NULL UNIQUE,
    purchase_order_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    delivery_note_ref VARCHAR(64) NOT NULL,
    received_by VARCHAR(128) NOT NULL,
    received_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_gr_po FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders(id),
    CONSTRAINT fk_gr_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouses(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE goods_receipt_lines (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    goods_receipt_id BIGINT NOT NULL,
    po_line_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    accepted_qty INT NOT NULL,
    rejected_qty INT NOT NULL DEFAULT 0,
    rejection_reason VARCHAR(255) NULL,
    CONSTRAINT fk_grl_gr FOREIGN KEY (goods_receipt_id) REFERENCES goods_receipts(id),
    CONSTRAINT fk_grl_pol FOREIGN KEY (po_line_id) REFERENCES purchase_order_lines(id),
    CONSTRAINT fk_grl_sku FOREIGN KEY (sku_id) REFERENCES skus(id),
    CONSTRAINT chk_grl_accepted_pos CHECK (accepted_qty > 0 AND rejected_qty >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
