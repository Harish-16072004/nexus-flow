# NexusFlow

**Transactional Inventory, Order & AI Operations Platform**

NexusFlow is a multi-warehouse operations platform built around strict transactional correctness, immutable inventory auditing, fault-tolerant supplier batch ingestion, and a read-only, warehouse-scoped AI triage assistant.

---

## Key Capabilities

- **Immutable Append-Only Stock Ledger (`stock_ledger_entries`)**
  - Every stock movement (`PO_RECEIPT`, `ORDER_RESERVE`, `ORDER_RELEASE_CANCEL`, `ORDER_SHIP_DEDUCT`, `BATCH_ADJUSTMENT`) appends a signed ledger row inside the same `@Transactional` boundary as `inventory_balances` updates.
  - Database triggers (`trg_prevent_ledger_update`, `trg_prevent_ledger_delete`), `CHECK (on_hand_qty >= reserved_qty)`, and a unique business-event constraint (`uq_ledger_idempotent_event`) enforce parity and immutability at the MySQL layer.
- **Deadlock-Free Concurrency Control (`DeterministicLockOrderer`)**
  - Multi-SKU checkouts, partial goods receipts, and batch writes sort lock keys deterministically by `(warehouse_id ASC, sku_id ASC)` before issuing `SELECT ... FOR UPDATE` under `READ COMMITTED` isolation.
- **Idempotent Mutating APIs (`@Idempotent` / `IdempotencyInterceptor`)**
  - Mutating endpoints require an `Idempotency-Key` header scoped by `(warehouse_id, endpoint_scope, idempotency_key)` and verify the request body SHA-256 digest (`422` on payload mismatch, `409` with `Retry-After: 2` while in flight, cached JSON replay once completed).
- **Release-Once Order Cancellation (`ReleaseOnceCancellationHandler`)**
  - Orders transition through `RESERVED` / `HELD_FOR_REVIEW` -> `ALLOCATED_FOR_PICK` -> `SHIPPED`, or atomically to `CANCELLED` via conditional compare-and-set updates so reserved stock is released back to `available_qty` exact-once.
  - Orders exceeding `nexusflow.ordering.high-value-hold-threshold` (default `15000.0000`) are automatically placed in `HELD_FOR_REVIEW`.
- **Procurement & Partial Goods Receipts**
  - Supports `DRAFT` -> `PENDING_APPROVAL` -> `APPROVED` -> `PARTIALLY_RECEIVED` -> `FULLY_RECEIVED` workflows, separation-of-duties enforcement against each warehouse's `po_approval_threshold`, over-receipt guards, and rejected/damaged line tracking.
- **Fault-Tolerant Spring Batch S3 Ingestion (`supplierCsvImportJob`)**
  - Streams supplier CSV drops from S3 through a `SHA-256` duplicate-file guard (`batch_file_registry`), processes chunks of 500 rows with row-level skip tolerance (up to 5,000 validation skips), and uploads skipped rows to an S3 dead-letter CSV with presigned download URLs.
- **Read-Only Warehouse-Scoped AI Triage (`OperationalTriageRagService`)**
  - Connects to MySQL via a dedicated read-only pool (`nexus_ai_ro`) granted `SELECT` access only on sanitized views (`v_ai_held_orders`, `v_ai_batch_failures`, `v_ai_sku_stock_summary`) and `ai_runbook_embeddings` (omitting supplier `unit_cost` and customer PII).
  - Enforces `authorized_warehouses` from verified JWT claims and calls Amazon Bedrock (`converse()` at `temperature = 0.0`, plus Titan Text Embeddings v2 with lexical fallback).
- **RFC 7807 Error Handling & Tracing**
  - Errors return `application/problem+json` payloads with `errorCode`, `timestamp`, and OpenTelemetry `correlationId`.

---

## Tech Stack

| Layer | Technologies |
| :--- | :--- |
| **Backend** | Java 21 (Virtual Threads), Spring Boot 3.3.6, Spring Data JPA, Spring JDBC, Spring Batch 5, Spring Security 6 (OAuth2 Resource Server / JWT), Flyway, Micrometer Tracing (OTel) |
| **Database & Storage** | MySQL 8.0 (InnoDB, `READ-COMMITTED`), AWS SDK for Java v2 (`2.29.24`: S3, S3 Presigner, Bedrock Runtime), LocalStack 3.8 |
| **Frontend** | React 18, TypeScript 5.6, Vite 5.4, TanStack Query 5, Tailwind CSS 3.4, Lucide React |
| **Testing & Quality** | JUnit 5, Testcontainers (`1.20.4`: MySQL & LocalStack), Awaitility, JaCoCo (`0.8.12`, 60% instruction minimum), ESLint 9, GitHub Actions |

---

## Repository Layout

```text
nexus-flow/
├── .github/workflows/ci.yml            # Schema lint, Maven verify, frontend build, secret & npm audits
├── docker-compose.yml                  # Local MySQL 8.0 (port 3307) & LocalStack S3 (port 4566)
├── infra/
│   ├── localstack/init-s3.sh           # Creates local inbound & dead-letter S3 buckets
│   └── mysql/init/01-init-users.sql    # Creates nexus_app and read-only nexus_ai_ro MySQL users
├── backend/
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd
│   └── src/
│       ├── main/java/com/nexusflow/platform/
│       │   ├── ai/                     # Bedrock client, read-only datasource, RAG retriever & triage API
│       │   ├── batch/                  # S3 CSV reader, SHA-256 guard, chunk writer, dead-letter tasklet
│       │   ├── common/                 # Idempotency interceptor/service, lock orderer, outbox, ProblemDetail handler
│       │   ├── inventory/              # Balances, immutable stock ledger & inventory API
│       │   ├── ordering/               # Checkout, holds, fulfillment, release-once cancellation & orders API
│       │   ├── procurement/            # PO approval & partial goods receipt API
│       │   └── security/               # JWT conversion, X-Warehouse-Id filter & WarehouseContext
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/           # Flyway migrations V1 through V6
│       └── test/java/com/nexusflow/platform/
│           ├── ai/                     # WarehouseScopedBedrockRagSecurityIT
│           ├── batch/                  # SupplierCsvS3BatchPipelineIT
│           ├── common/                 # CommonLockAndExceptionTest, IdempotencyIntegrationTest
│           ├── concurrency/            # ConcurrentCheckoutOversellIT, DeadlockOrderingVerificationIT, ReleaseOnceConcurrentCancelIT
│           ├── procurement/            # PartialGoodsReceiptLedgerIT
│           └── security/               # SecurityWarehouseIsolationTest
├── frontend/
│   ├── package.json
│   ├── vite.config.ts                  # Dev server on :5173 with /api proxy -> http://localhost:8081
│   └── src/
│       ├── api/                        # Fetch client (injects Bearer JWT, X-Warehouse-Id, UUIDv7 Idempotency-Key)
│       ├── components/
│       │   ├── batch/                  # S3ImportRunTable, DeadLetterDownloadLink
│       │   ├── copilot/                # BedrockTriageDrawer
│       │   ├── orders/                 # HeldOrderQueue, OrderTimeline, CancelOrderModal
│       │   └── procurement/            # PoApprovalDrawer, PartialReceiptForm
│       └── context/                    # AuthWarehouseContext (JWT decode & active warehouse switcher)
├── project-documentation.md
├── nexusflow_architecture_specification.md
└── nexusflow_ai_agent_implementation_plan.md
```

---

## Prerequisites

- **Java 21** (JDK 21, e.g., Eclipse Temurin)
- **Docker & Docker Compose** (for local MySQL/LocalStack and Testcontainers integration tests)
- **Node.js 22+** and **npm** (for the frontend console)

---

## Quick Start (Local Development)

### 1. Start Local Infrastructure (MySQL 8.0 + LocalStack S3)

```bash
docker compose up -d
```

This starts:
- **MySQL 8.0** on `localhost:3307` (`nexusflow` database, `nexus_app` / `local_dev_pw`, and `nexus_ai_ro` / `local_ro_pw`)
- **LocalStack 3.8 (S3)** on `localhost:4566`, automatically provisioning `nexusflow-inbound-local` and `nexusflow-deadletter-local` via `infra/localstack/init-s3.sh`

### 2. Start the Spring Boot Backend

Flyway (`V1`–`V6`) automatically migrates the schema on startup:

```bash
cd backend
./mvnw spring-boot:run
```

On Windows PowerShell:

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

The API listens on `http://localhost:8081` (`GET /actuator/health` and `GET /actuator/info` are open without authentication).

To run Flyway migrations explicitly against the local Docker MySQL instance:

```bash
cd backend
./mvnw flyway:migrate compile
```

### 3. Start the Frontend Operations Console

```bash
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Vite proxies `/api/*` requests to `http://localhost:8081` (configurable via `VITE_API_TARGET`).

---

## Configuration & Authentication

### Environment Variables

All defaults are defined in `backend/src/main/resources/application.yml`, `docker-compose.yml`, and `frontend/vite.config.ts`:

| Variable | Default | Description |
| :--- | :--- | :--- |
| `SERVER_PORT` | `8081` | Spring Boot HTTP port |
| `MYSQL_HOST` | `localhost` | MySQL host |
| `MYSQL_PORT` | `3307` | MySQL port |
| `MYSQL_DATABASE` | `nexusflow` | MySQL database name |
| `MYSQL_APP_USER` | `nexus_app` | Application read/write DB user |
| `MYSQL_APP_PASSWORD` | `local_dev_pw` | Application DB password |
| `MYSQL_ROOT_PASSWORD` | `root_pw` | MySQL root password (Docker Compose) |
| `MYSQL_AI_RO_USER` | `nexus_ai_ro` | Read-only AI datasource user |
| `MYSQL_AI_RO_PASSWORD` | `local_ro_pw` | Read-only AI datasource password |
| `HIKARI_MAX_POOL_SIZE` | `25` | Primary HikariCP max pool size |
| `AWS_REGION` | `ap-south-1` | AWS region for S3 and Bedrock |
| `LOCALSTACK_PORT` | `4566` | LocalStack port (Docker Compose) |
| `NEXUS_S3_ENDPOINT` | `http://localhost:4566` | S3 endpoint override |
| `NEXUS_S3_PATH_STYLE` | `true` | S3 path-style access flag |
| `NEXUS_S3_INBOUND_BUCKET` | `nexusflow-inbound-local` | Inbound supplier CSV bucket |
| `NEXUS_S3_DEADLETTER_BUCKET` | `nexusflow-deadletter-local` | Dead-letter CSV output bucket |
| `NEXUS_BEDROCK_ENDPOINT` | *(empty)* | Optional Bedrock endpoint override |
| `NEXUS_BEDROCK_MODEL_ID` | `apac.anthropic.claude-3-5-sonnet-20241022-v2:0` | Bedrock Converse model ID |
| `NEXUS_BEDROCK_EMBED_MODEL_ID` | `amazon.titan-embed-text-v2:0` | Bedrock Titan embedding model ID |
| `NEXUS_JWT_ISSUER_URI` | *(empty)* | External OIDC issuer URI |
| `NEXUS_JWT_JWK_SET_URI` | *(empty)* | External JWKS URI (takes precedence if set) |
| `NEXUS_JWT_LOCAL_SECRET` | *(empty)* | Optional >= 32-byte HMAC-SHA256 secret for local dev JWTs |
| `VITE_API_TARGET` | `http://localhost:8081` | Vite `/api` proxy target |

### JWT & Required Request Headers

- **JWT Verification:** Configured in `SecurityConfig` in priority order: `NEXUS_JWT_JWK_SET_URI` -> `NEXUS_JWT_ISSUER_URI` -> local HMAC-SHA256 (`NEXUS_JWT_LOCAL_SECRET`, or an auto-generated ephemeral key if omitted).
- **JWT Claims:**
  - Roles are read from `roles`, `realm_access.roles`, or `scope`.
  - Warehouse access is read from the numeric array claim `authorized_warehouses` (e.g., `[1, 2]`).
- **Required Headers for `/api/v1/**`:**
  - `Authorization: Bearer <JWT>`
  - `X-Warehouse-Id: <warehouseId>` (must appear in `authorized_warehouses`)
  - `Idempotency-Key: <UUID>` (required on all `@Idempotent` mutating endpoints; automatically generated as UUIDv7 by `frontend/src/api/client.ts`)

---

## REST API Reference

All `/api/v1/**` endpoints require `Authorization: Bearer <JWT>` and `X-Warehouse-Id`.

| Method & Endpoint | Allowed Roles | Idempotent | Purpose |
| :--- | :--- | :--- | :--- |
| `GET /api/v1/orders` | `ORDER_SERVICE`, `OPS_ANALYST`, `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | List warehouse orders (optional `?status=` filter) |
| `GET /api/v1/orders/{id}` | `ORDER_SERVICE`, `OPS_ANALYST`, `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | Fetch single order and lines |
| `POST /api/v1/orders` | `ORDER_SERVICE`, `OPS_ANALYST`, `PLATFORM_ADMIN` | Yes | Checkout and reserve stock atomically |
| `POST /api/v1/orders/{id}/release-hold` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Release `HELD_FOR_REVIEW` -> `RESERVED` |
| `POST /api/v1/orders/{id}/allocate-pick` | `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Transition `RESERVED` -> `ALLOCATED_FOR_PICK` |
| `POST /api/v1/orders/{id}/ship` | `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Transition `ALLOCATED_FOR_PICK` -> `SHIPPED` and deduct stock |
| `POST /api/v1/orders/{id}/cancel` | `ORDER_SERVICE`, `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Release-once cancel and restore `available_qty` |
| `GET /api/v1/purchase-orders` | `BUYER`, `PROCUREMENT_MANAGER`, `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `OPS_ANALYST`, `PLATFORM_ADMIN` | — | List warehouse purchase orders |
| `POST /api/v1/purchase-orders` | `BUYER`, `PROCUREMENT_MANAGER`, `PLATFORM_ADMIN` | Yes | Create supplier PO (`DRAFT` or `PENDING_APPROVAL`) |
| `POST /api/v1/purchase-orders/{id}/approve` | `PROCUREMENT_MANAGER`, `PLATFORM_ADMIN` | Yes | Approve PO (enforces separation of duties above threshold) |
| `POST /api/v1/purchase-orders/{id}/receipts` | `WAREHOUSE_CLERK`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Record partial/full GRN and append `PO_RECEIPT` ledger rows |
| `GET /api/v1/inventory/balances` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `WAREHOUSE_CLERK`, `PROCUREMENT_MANAGER`, `BUYER`, `PLATFORM_ADMIN` | — | List warehouse SKU stock snapshots |
| `GET /api/v1/inventory/{skuId}/ledger` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | Paginated immutable `stock_ledger_entries` history |
| `GET /api/v1/batch/supplier-imports` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | List S3 CSV batch runs from `batch_file_registry` |
| `POST /api/v1/batch/supplier-imports/trigger` | `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | Yes | Trigger `supplierCsvImportJob` for an S3 object key |
| `GET /api/v1/batch/supplier-imports/{id}/dead-letter-url` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | Generate short-lived S3 presigned URL for skipped-row CSV |
| `POST /api/v1/ai/triage` | `OPS_ANALYST`, `WAREHOUSE_MANAGER`, `PLATFORM_ADMIN` | — | Run read-only warehouse-scoped Bedrock RAG triage |
| `GET /actuator/health`, `/actuator/info` | Public | — | Health and service metadata |

### Supplier CSV Format (`supplierCsvImportJob`)

The Spring Batch reader skips the header line (`linesToSkip = 1`) and validates 6 comma-separated columns per row:

```csv
supplier_code,sku_code,warehouse_code,delta_qty,unit_cost,lot_expiry
SUP-001,SKU-100,WH-01,25,14.50,2027-06-30
```

- `delta_qty` must be a positive integer (`> 0`).
- `unit_cost` must be non-negative (`>= 0`).
- `lot_expiry` is optional; when present, it must be an ISO-8601 date (`YYYY-MM-DD`).

---

## Testing & CI

### Backend Test Suites (requires Docker for Testcontainers)

```bash
cd backend
./mvnw clean verify -B
```

This runs Maven Surefire (`*Test`), Maven Failsafe (`*IT` using Testcontainers MySQL 8.0 and LocalStack S3), and the JaCoCo 60% instruction coverage gate:

- **Unit & Security:** `CommonLockAndExceptionTest`, `SecurityWarehouseIsolationTest`
- **Idempotency & Procurement:** `IdempotencyIntegrationTest`, `PartialGoodsReceiptLedgerIT`
- **Concurrency & State Machine:** `ConcurrentCheckoutOversellIT`, `DeadlockOrderingVerificationIT`, `ReleaseOnceConcurrentCancelIT`
- **Batch & AI Guardrails:** `SupplierCsvS3BatchPipelineIT`, `WarehouseScopedBedrockRagSecurityIT`

Run just the concurrency stress suite:

```bash
cd backend
./mvnw test -Dtest="ConcurrentCheckoutOversellIT,DeadlockOrderingVerificationIT,ReleaseOnceConcurrentCancelIT"
```

### Frontend Lint, Typecheck & Build

```bash
cd frontend
npm ci
npm run lint
npx tsc -p tsconfig.app.json --noEmit
npm run build
```

### GitHub Actions CI (`.github/workflows/ci.yml`)

Every push or pull request targeting `main` runs four jobs:
1. `schema-and-migration-lint`: validates Flyway `V<N>__<name>.sql` naming and verifies ledger immutability triggers remain intact.
2. `backend-unit-and-concurrency-it`: runs `./mvnw clean verify -B` on JDK 21 (Temurin).
3. `frontend-build-and-typecheck`: runs `npm ci`, `npm run lint`, `tsc`, and `npm run build` on Node 22.
4. `security-scan`: checks for hardcoded AWS keys in source and runs `npm audit`.

---

## Additional Documentation

- [project-documentation.md](project-documentation.md) — System context, schema contracts, and AI agent invariants
- [nexusflow_architecture_specification.md](nexusflow_architecture_specification.md) — Detailed architecture specification
- [nexusflow_ai_agent_implementation_plan.md](nexusflow_ai_agent_implementation_plan.md) — Phased implementation plan and verification gates
