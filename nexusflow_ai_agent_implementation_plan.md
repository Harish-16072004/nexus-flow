# NexusFlow — AI Agent Implementation Plan & To-Do List

> **Target Executor:** Autonomous AI Coding Agent
> **Canonical Spec:** `nexusflow_architecture_specification.md`
> **Execution Rule:** Complete phases **strictly in order**. Do **not** proceed to Phase $N+1$ until all verification commands in Phase $N$ pass with zero errors and all six Architectural Invariants (Section 2 of the spec) are satisfied.

---

## 1. AI Agent Execution Protocol

Before writing or modifying code in any phase, the agent must follow this loop:
1. **Read Spec Section:** Re-verify the exact table DDL, column names, REST paths, and invariants in `nexusflow_architecture_specification.md`.
2. **Implement Incrementally:** Create files in the exact package paths defined in Section 4 (`com.nexusflow.platform.*` and `frontend/src/*`).
3. **Verify Immediately:** Run the phase's Maven/npm verification command. Never batch multiple unverified phases together.
4. **Check Invariants:** Before marking a phase complete, confirm:
   - `stock_ledger_entries` has zero `UPDATE`/`DELETE` calls.
   - All multi-row `inventory_balances` locks aggregate duplicate SKUs and sort by `(warehouse_id ASC, sku_id ASC)`.
   - All mutating endpoints enforce `Idempotency-Key` + `X-Warehouse-Id`.
   - `WarehouseContext` (`ThreadLocal`) is always cleared in a `finally` block.
   - `nexus_ai_ro` only queries `v_ai_*` views and `ai_runbook_embeddings`.

---

## 2. Phase Overview & Verification Gates

| Phase | Focus Area | Primary Deliverables | Agent Exit Gate (Command) |
| :--- | :--- | :--- | :--- |
| **Phase 1** | Scaffold, Infra & Flyway `V1`–`V6` | `docker-compose.yml`, `backend/pom.xml`, `application.yml`, Flyway `V1`–`V6` SQL migrations | `docker compose up -d && cd backend && ./mvnw flyway:migrate compile` |
| **Phase 2** | Security, Idempotency & Common Infra | JWT + `WarehouseContext`, `IdempotencyService`, `DeterministicLockOrderer`, `DomainOutboxEvent`, RFC-7807 handler | `cd backend && ./mvnw test -Dtest="*Common*,*Security*,*Idempotency*"` |
| **Phase 3** | Inventory Ledger & Procurement | `InventoryAllocationService`, immutable ledger, PO approval & `PartialGoodsReceiptService` | `cd backend && ./mvnw test -Dtest="PartialGoodsReceiptLedgerIT"` |
| **Phase 4** | Ordering & Concurrency State Machine | `OrderCheckoutService`, `OrderFulfillmentService`, `ReleaseOnceCancellationHandler`, `OrderController` | `cd backend && ./mvnw test -Dtest="ConcurrentCheckoutOversellIT,DeadlockOrderingVerificationIT,ReleaseOnceConcurrentCancelIT"` |
| **Phase 5** | Spring Batch S3 CSV Pipeline | `supplierCsvImportJob`, SHA-256 guard, `batch_skipped_rows` listener, S3 dead-letter uploader | `cd backend && ./mvnw test -Dtest="SupplierCsvS3BatchPipelineIT"` |
| **Phase 6** | Read-Only Bedrock RAG Assistant | `ReadOnlyAiDatasourceConfig`, `InMemoryCosineRunbookRetriever`, `OperationalTriageRagService`, `AiTriageController` | `cd backend && ./mvnw test -Dtest="WarehouseScopedBedrockRagSecurityIT"` |
| **Phase 7** | React + TypeScript Console | `frontend/` Vite app, Auth/Warehouse context, Orders, Procurement, Batch & Copilot UI | `cd frontend && npm ci && npm run lint && npx tsc --noEmit && npm run build` |
| **Phase 8** | Full Verification & CI Pipeline | `.github/workflows/ci.yml`, full Testcontainers suite, JaCoCo & OWASP checks | `cd backend && ./mvnw clean verify -B` |

---

## 3. Master AI Agent To-Do List

### Phase 1: Repository Scaffold, Infrastructure & Flyway Schema (`V1`–`V6`)
- [ ] Create root `docker-compose.yml` with:
  - [ ] `mysql:8.0` (InnoDB, `utf8mb4_0900_ai_ci`, `READ COMMITTED`, init script creating `nexus_app` and read-only `nexus_ai_ro` users)
  - [ ] `localstack/localstack` with S3 service enabled and init script creating `nexusflow-inbound-local` and `nexusflow-deadletter-local` buckets
- [ ] Initialize `backend/pom.xml` with Java 21 (no `--enable-preview`), Spring Boot 3.3+, Spring Data JPA, Spring JDBC, Spring Batch 5, Spring Security 6 OAuth2 Resource Server, Micrometer Tracing (OTel), MySQL Connector/J 8.3+, Flyway, AWS SDK v2 (`s3`, `bedrockruntime`), JUnit 5, Testcontainers (`mysql`, `localstack`), and JaCoCo
- [ ] Configure `backend/src/main/resources/application.yml`:
  - [ ] Enable `spring.threads.virtual.enabled=true`
  - [ ] Configure primary HikariCP pool (`nexus_app`) with bounded `maximum-pool-size` and `connection-timeout`
  - [ ] Configure secondary read-only HikariCP pool (`nexus_ai_ro`)
  - [ ] Bind AWS S3, Bedrock (`apac.anthropic.claude-3-5-sonnet-20241022-v2:0`, `amazon.titan-embed-text-v2:0`), and JWT issuer properties
- [ ] Author Flyway migrations in `backend/src/main/resources/db/migration/`:
  - [ ] `V1__init_warehouses_and_catalog.sql` (`warehouses`, `skus`, `suppliers`)
  - [ ] `V2__create_inventory_balances_and_immutable_ledger.sql` (`inventory_balances` with `CHECK` constraints + virtual `available_qty`, `stock_ledger_entries` with `uq_ledger_idempotent_event` and `trg_prevent_ledger_update` / `trg_prevent_ledger_delete` triggers)
  - [ ] `V3__create_procurement_po_and_partial_receipts.sql` (`purchase_orders`, `purchase_order_lines`, `goods_receipts`, `goods_receipt_lines`)
  - [ ] `V4__create_orders_idempotency_and_outbox.sql` (`customer_orders`, `customer_order_lines`, `idempotency_records` with `lock_expires_at` + `idx_idemp_expires_at`, `domain_outbox_events`)
  - [ ] `V5__create_spring_batch_and_file_registry.sql` (Spring Batch metadata tables, `batch_file_registry` with generated `active_file_sha256` column + `uq_batch_wh_active_sha256`, `batch_skipped_rows`)
  - [ ] `V6__create_ai_readonly_views_and_rag_chunks.sql` (`v_ai_held_orders`, `v_ai_batch_failures`, `v_ai_sku_stock_summary`, `ai_runbook_embeddings`, and `GRANT SELECT` statements for `nexus_ai_ro`)
- [ ] **Phase 1 Gate:** Run `docker compose up -d && cd backend && ./mvnw flyway:migrate compile` and verify clean schema creation.

---

### Phase 2: Cross-Cutting Security, Idempotency & Common Infrastructure
- [ ] **`security/` package:**
  - [ ] Implement `WarehouseContext.java` using `ThreadLocal<WarehouseContextData>` with `set()`, `get()`, and `clear()`
  - [ ] Implement `JwtAuthenticationConverter.java` extracting roles (`BUYER`, `PROCUREMENT_MANAGER`, `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `ORDER_SERVICE`, `OPS_ANALYST`, `PLATFORM_ADMIN`) and `authorized_warehouses` claim
  - [ ] Implement `WarehouseAuthorizationManager.java` filter validating `X-Warehouse-Id` against `authorized_warehouses` (return `403 Forbidden` on mismatch) and clearing `WarehouseContext` in `finally`
- [ ] **`common/idempotency/` package:**
  - [ ] Implement `PayloadHasher.java` (canonical SHA-256 hex digest of request body)
  - [ ] Implement `IdempotencyService.java` (`REQUIRES_NEW` insert of `IN_PROGRESS` with 60s `lock_expires_at`, `422` on hash mismatch, `409` with `Retry-After: 2` on active lock, atomic stale-lock reclamation when `lock_expires_at <= NOW()`, cached replay on `COMPLETED`)
  - [ ] Implement `IdempotencyInterceptor.java` and `IdempotencyCleanupJob.java`
- [ ] **`common/lock/`, `common/outbox/`, `common/exception/`:**
  - [ ] Implement `DeterministicLockOrderer.java` (aggregates duplicate SKUs and sorts ascending by `(warehouseId, skuId)`)
  - [ ] Implement `DomainOutboxEvent.java` and `OutboxEventPublisher.java` (writes inside caller's `@Transactional` boundary with `correlation_id`)
  - [ ] Implement `GlobalExceptionHandler.java` mapping domain & concurrency exceptions to RFC-7807 `ProblemDetail` (`application/problem+json`)
- [ ] **Phase 2 Gate:** Write and pass unit/slice tests for JWT warehouse isolation, idempotency replay/mismatch/stale-lock recovery, and RFC-7807 error responses.

---

### Phase 3: Inventory Ledger & Procurement Subsystem
- [ ] **`inventory/` package:**
  - [ ] Implement domain entities (`InventoryBalance`, `StockLedgerEntry`, `MovementType`)
  - [ ] Implement `InventoryBalanceRepository` with native/JPQL `lockBalancesInDeterministicOrder` (`ORDER BY warehouse_id ASC, sku_id ASC FOR UPDATE`)
  - [ ] Implement append-only `LedgerRepository` (no `update`/`delete` methods exposed)
  - [ ] Implement `InventoryAllocationService` with duplicate-SKU aggregation, atomic validation, balance mutation, and `ORDER_RESERVE` ledger append (including `correlation_id`)
  - [ ] Implement `GET /api/v1/inventory/{skuId}/ledger` paginated audit endpoint
- [ ] **`procurement/` package:**
  - [ ] Implement domain entities (`PurchaseOrder`, `PoStatus`, `PurchaseOrderLine`, `GoodsReceipt`, `GoodsReceiptLine`)
  - [ ] Implement `SupplierPoApprovalService` enforcing separation of duties when total value exceeds `warehouses.po_approval_threshold`
  - [ ] Implement `PartialGoodsReceiptService`:
    - [ ] Lock `purchase_orders`, sorted `purchase_order_lines`, and sorted `inventory_balances` (`FOR UPDATE`)
    - [ ] Guard over-receipt (`received_qty + accepted_qty <= ordered_qty`, else `409 PO_LINE_OVER_RECEIPT`)
    - [ ] Record `rejected_qty` without incrementing `on_hand_qty`
    - [ ] Increment `on_hand_qty`, append `PO_RECEIPT` ledger entries, and transition PO to `PARTIALLY_RECEIVED` or `FULLY_RECEIVED`
  - [ ] Implement `PurchaseOrderController` (`POST /api/v1/purchase-orders`, `/approve`, `/receipts`) wired with `IdempotencyInterceptor`
- [ ] **Phase 3 Gate:** Implement and pass `PartialGoodsReceiptLedgerIT` (Testcontainers MySQL 8.0) verifying partial receipts, over-receipt rejection, ledger parity, and DB immutability triggers.

---

### Phase 4: Ordering, Checkout Concurrency & Release-Once State Machine
- [ ] **`ordering/` package:**
  - [ ] Implement domain entities (`CustomerOrder`, `OrderStatus`, `OrderLine`, `HoldReasonCode`)
  - [ ] Implement `OrderCheckoutService`:
    - [ ] Reserve stock via `InventoryAllocationService` (deterministic lock order)
    - [ ] Evaluate hold rules (`CREDIT_LIMIT_EXCEEDED`, `HIGH_VALUE_MANUAL_REVIEW`, etc.) -> set `RESERVED` or `HELD_FOR_REVIEW`
    - [ ] Append `ORDER_RESERVED` event to `domain_outbox_events`
  - [ ] Implement `OrderHoldService` (`releaseHold`: `HELD_FOR_REVIEW` -> `RESERVED`)
  - [ ] Implement `OrderFulfillmentService`:
    - [ ] `allocatePick`: `RESERVED` -> `ALLOCATED_FOR_PICK`
    - [ ] `shipOrder`: `ALLOCATED_FOR_PICK` -> `SHIPPED`, deducts both `on_hand_qty` and `reserved_qty`, appends `ORDER_SHIP_DEDUCT` ledger rows + `ORDER_SHIPPED` outbox event
  - [ ] Implement `ReleaseOnceCancellationHandler`:
    - [ ] Execute conditional CAS `UPDATE customer_orders SET status = 'CANCELLED', ... WHERE id = :id AND warehouse_id = :whId AND status IN ('RESERVED', 'HELD_FOR_REVIEW')`
    - [ ] Winner (`rowsUpdated == 1`): lock `inventory_balances` ascending, decrement `reserved_qty`, append `ORDER_RELEASE_CANCEL` ledger rows + `ORDER_CANCELLED` outbox event
    - [ ] Loser (`rowsUpdated == 0`): return `200 OK` if already `CANCELLED`, else throw `409 ORDER_CANCELLATION_WINDOW_CLOSED`
  - [ ] Implement `OrderController` (`POST /api/v1/orders`, `/release-hold`, `/allocate-pick`, `/ship`, `/cancel`)
- [ ] **Phase 4 Gate:** Implement and pass all three multithreaded Testcontainers stress tests:
  - [ ] `ConcurrentCheckoutOversellIT` (200 virtual threads, `CyclicBarrier(200)`, 50 succeed / 150 `409`, `available_qty == 0`)
  - [ ] `DeadlockOrderingVerificationIT` (200 concurrent opposite-order multi-SKU checkouts, `0` MySQL `1213` deadlocks)
  - [ ] `ReleaseOnceConcurrentCancelIT` (50 concurrent cancels, `reserved_qty` drops from `10` to `0`, exactly `1` `ORDER_RELEASE_CANCEL` row)

---

### Phase 5: Fault-Tolerant Spring Batch S3 Supplier CSV Pipeline
- [ ] **`batch/` package:**
  - [ ] Implement `BatchDatasourceConfig` and `SupplierCsvImportJobConfig` (`supplierCsvImportJob`)
  - [ ] Implement Step 1 (`Sha256DuplicateFileTasklet`): stream S3 object via `DigestInputStream("SHA-256")`, insert `batch_file_registry` (`PROCESSING`), handle `uq_batch_wh_active_sha256` cleanly (`ExitStatus("DUPLICATE_FILE_REJECTED")`)
  - [ ] Implement Step 2 (`ingestSupplierCsvChunkStep`, chunk size `500`):
    - [ ] `S3StreamingCsvItemReader` tracking 1-based line numbers
    - [ ] `SupplierInventoryRowValidator` throwing `SupplierCsvRowValidationException` on malformed/domain-invalid rows
    - [ ] `SkipListener` persisting skipped rows directly into `batch_skipped_rows` (never `ExecutionContext` or in-memory lists)
    - [ ] `BatchLedgerItemWriter` aggregating/sorting chunk items by `(warehouse_id, sku_id)`, locking `FOR UPDATE`, updating balances, and bulk-inserting `BATCH_ADJUSTMENT` ledger rows (safe under single-item rollback retries)
  - [ ] Implement Step 3 (`DeadLetterS3ReportTasklet`): query `batch_skipped_rows` by `jobExecutionId`, upload dead-letter CSV to S3, update `batch_file_registry` (`COMPLETED_WITH_SKIPS` + `dead_letter_s3_key`)
  - [ ] Expose `POST /api/v1/batch/supplier-imports/trigger` and `GET /api/v1/batch/supplier-imports/{id}/dead-letter-url` (presigned S3 URL)
- [ ] **Phase 5 Gate:** Implement and pass `SupplierCsvS3BatchPipelineIT` (Testcontainers MySQL + LocalStack S3) verifying valid ingestion, partial-fault skip & dead-letter S3 upload, duplicate file rejection, and retry after `FAILED`.

---

### Phase 6: Read-Only Amazon Bedrock RAG Operations Assistant
- [ ] **`ai/` package:**
  - [ ] Implement `ReadOnlyAiDatasourceConfig` binding `@Qualifier("aiReadOnlyJdbcTemplate")` to `nexus_ai_ro`
  - [ ] Implement `BedrockClientConfig` configuring `BedrockRuntimeClient`
  - [ ] Implement `WarehouseScopedContextRetriever` querying `v_ai_held_orders`, `v_ai_batch_failures`, and `v_ai_sku_stock_summary` strictly parameterized with `WHERE warehouse_id = :verifiedWarehouseId`
  - [ ] Implement `InMemoryCosineRunbookRetriever` calling Titan Text Embeddings v2 (`amazon.titan-embed-text-v2:0`) and ranking cached `ai_runbook_embeddings` chunks via cosine similarity in Java
  - [ ] Implement `PromptSanitizer` and `OperationalTriageRagService` invoking `BedrockRuntimeClient.converse()` with `temperature = 0.0`, anti-fabrication system prompt, and structured citations (`referencedOrderNumbers`, `referencedBatchJobIds`, `recommendedNextStep`)
  - [ ] Implement `AiTriageController` (`POST /api/v1/ai/triage`)
- [ ] **Phase 6 Gate:** Implement and pass `WarehouseScopedBedrockRagSecurityIT` verifying `403` on unauthorized `X-Warehouse-Id`, zero cross-warehouse data leakage in `ArgumentCaptor<ConverseRequest>`, and zero PII/cost-margin exposure.

---

### Phase 7: React 18 + TypeScript 5 Operations Console (`frontend/`)
- [ ] Scaffold Vite + React 18 + TypeScript 5 + Tailwind CSS + TanStack Query in `frontend/`
- [ ] Implement `src/context/AuthWarehouseContext.tsx` (JWT storage, `authorized_warehouses` switcher)
- [ ] Implement `src/api/` client automatically injecting `Authorization: Bearer <JWT>`, `X-Warehouse-Id`, and UUIDv7 `Idempotency-Key` on mutating calls, with RFC-7807 `ProblemDetail` error parsing
- [ ] Build operational views:
  - [ ] `components/orders/` — `HeldOrderQueue`, `OrderTimeline`, `CancelOrderModal`, Pick/Ship action triggers
  - [ ] `components/procurement/` — `PoApprovalDrawer`, `PartialReceiptForm`
  - [ ] `components/batch/` — `S3ImportRunTable`, `DeadLetterDownloadLink`
  - [ ] `components/copilot/` — `BedrockTriageDrawer` with read-only badge and clickable order/batch citations
- [ ] **Phase 7 Gate:** Run `cd frontend && npm ci && npm run lint && npx tsc --noEmit && npm run build` with zero errors.

---

### Phase 8: CI/CD Pipeline & Final Hardening
- [ ] Create `.github/workflows/ci.yml` with four jobs:
  - [ ] `schema-and-migration-lint` (Flyway naming & immutability trigger protection check)
  - [ ] `backend-unit-and-concurrency-it` (JDK 21 Temurin, Testcontainers, `./mvnw clean verify -B`, JaCoCo gate)
  - [ ] `frontend-build-and-typecheck` (`npm ci`, `npm run lint`, `tsc --noEmit`, `npm run build`)
  - [ ] `security-scan` (OWASP dependency check + static credential scan)
- [ ] Run full Extension Playbook Self-Verification Checklist (Section 10 of `nexusflow_architecture_specification.md`)
- [ ] **Phase 8 Final Gate:** Run `cd backend && ./mvnw clean verify -B` and verify 100% green build across all unit, integration, concurrency, batch, and AI security suites.