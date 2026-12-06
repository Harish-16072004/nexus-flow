CREATE OR REPLACE VIEW v_ai_held_orders AS
SELECT
    o.id AS order_id,
    o.order_number,
    o.warehouse_id,
    o.status,
    o.hold_reason_code,
    o.hold_notes,
    o.created_at,
    ol.sku_id,
    s.sku_code,
    ol.ordered_qty
FROM customer_orders o
JOIN customer_order_lines ol ON ol.order_id = o.id
JOIN skus s ON s.id = ol.sku_id
WHERE o.status = 'HELD_FOR_REVIEW';

CREATE OR REPLACE VIEW v_ai_batch_failures AS
SELECT
    r.id AS registry_id,
    r.warehouse_id,
    r.s3_object_key,
    r.job_execution_id,
    r.status,
    r.total_rows,
    r.skipped_rows,
    r.dead_letter_s3_key,
    r.processed_at
FROM batch_file_registry r
WHERE r.status IN ('COMPLETED_WITH_SKIPS', 'FAILED', 'REJECTED_DUPLICATE');

CREATE OR REPLACE VIEW v_ai_sku_stock_summary AS
SELECT
    b.warehouse_id,
    b.sku_id,
    s.sku_code,
    b.on_hand_qty,
    b.reserved_qty,
    b.available_qty,
    b.updated_at
FROM inventory_balances b
JOIN skus s ON s.id = b.sku_id;

CREATE TABLE ai_runbook_embeddings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    doc_key VARCHAR(128) NOT NULL UNIQUE,
    category VARCHAR(64) NOT NULL,
    chunk_text TEXT NOT NULL,
    embedding_json JSON NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

GRANT SELECT ON v_ai_held_orders TO 'nexus_ai_ro'@'%';
GRANT SELECT ON v_ai_batch_failures TO 'nexus_ai_ro'@'%';
GRANT SELECT ON v_ai_sku_stock_summary TO 'nexus_ai_ro'@'%';
GRANT SELECT ON ai_runbook_embeddings TO 'nexus_ai_ro'@'%';
