import type {
  AiTriageResponse,
  BalanceResponse,
  BatchImportRunView,
  DeadLetterUrlResponse,
  GoodsReceiptResponse,
  OrderStatus,
  OrderView,
  PoView,
  ProblemDetailError,
} from './types';

export class ApiError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly correlationId?: string;

  constructor(problem: ProblemDetailError) {
    super(problem.detail || problem.title || `HTTP ${problem.status}`);
    this.status = problem.status;
    this.errorCode = problem.errorCode || problem.title || 'HTTP_ERROR';
    this.correlationId = problem.correlationId;
  }
}

/**
 * Generates an RFC 9562 UUIDv7 string for Idempotency-Key headers.
 */
export function generateUuidV7(): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  const now = BigInt(Date.now());
  bytes[0] = Number((now >> 40n) & 0xffn);
  bytes[1] = Number((now >> 32n) & 0xffn);
  bytes[2] = Number((now >> 24n) & 0xffn);
  bytes[3] = Number((now >> 16n) & 0xffn);
  bytes[4] = Number((now >> 8n) & 0xffn);
  bytes[5] = Number(now & 0xffn);
  bytes[6] = (bytes[6] & 0x0f) | 0x70;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

export interface ApiSession {
  token: string;
  warehouseId: number | null;
}

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

export async function apiRequest<T>(
  path: string,
  session: ApiSession,
  options: RequestInit & { idempotencyKey?: string } = {},
): Promise<T> {
  const method = (options.method || 'GET').toUpperCase();
  const headers = new Headers(options.headers);
  if (session.token) {
    headers.set('Authorization', `Bearer ${session.token}`);
  }
  if (session.warehouseId !== null) {
    headers.set('X-Warehouse-Id', String(session.warehouseId));
  }
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (MUTATING_METHODS.has(method) && !path.startsWith('/api/v1/ai/')) {
    headers.set('Idempotency-Key', options.idempotencyKey || generateUuidV7());
  }

  const response = await fetch(path, { ...options, method, headers });
  const text = await response.text();
  if (!response.ok) {
    let parsed: ProblemDetailError = { status: response.status, detail: response.statusText };
    if (text) {
      try {
        parsed = { status: response.status, ...JSON.parse(text) };
      } catch {
        parsed.detail = text;
      }
    }
    throw new ApiError(parsed);
  }
  return (text ? JSON.parse(text) : undefined) as T;
}

export const nexusApi = {
  listOrders: (session: ApiSession, status?: OrderStatus) =>
    apiRequest<OrderView[]>(status ? `/api/v1/orders?status=${status}` : '/api/v1/orders', session),

  releaseOrderHold: (session: ApiSession, orderId: number) =>
    apiRequest<OrderView>(`/api/v1/orders/${orderId}/release-hold`, session, { method: 'POST' }),

  allocatePick: (session: ApiSession, orderId: number) =>
    apiRequest<OrderView>(`/api/v1/orders/${orderId}/allocate-pick`, session, { method: 'POST' }),

  shipOrder: (session: ApiSession, orderId: number) =>
    apiRequest<OrderView>(`/api/v1/orders/${orderId}/ship`, session, { method: 'POST' }),

  cancelOrder: (session: ApiSession, orderId: number, reason: string) =>
    apiRequest<OrderView>(`/api/v1/orders/${orderId}/cancel`, session, {
      method: 'POST',
      body: JSON.stringify({ reason }),
    }),

  listPurchaseOrders: (session: ApiSession) =>
    apiRequest<PoView[]>('/api/v1/purchase-orders', session),

  approvePurchaseOrder: (session: ApiSession, poId: number) =>
    apiRequest<PoView>(`/api/v1/purchase-orders/${poId}/approve`, session, { method: 'POST' }),

  recordGoodsReceipt: (
    session: ApiSession,
    poId: number,
    payload: {
      deliveryNoteRef: string;
      lines: Array<{ poLineId: number; skuId: number; acceptedQty: number; rejectedQty: number; rejectionReason?: string }>;
    },
  ) =>
    apiRequest<GoodsReceiptResponse>(`/api/v1/purchase-orders/${poId}/receipts`, session, {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  listBalances: (session: ApiSession) =>
    apiRequest<BalanceResponse[]>('/api/v1/inventory/balances', session),

  listBatchImports: (session: ApiSession) =>
    apiRequest<BatchImportRunView[]>('/api/v1/batch/supplier-imports', session),

  triggerBatchImport: (session: ApiSession, s3ObjectKey: string) =>
    apiRequest<BatchImportRunView>('/api/v1/batch/supplier-imports/trigger', session, {
      method: 'POST',
      body: JSON.stringify({ s3ObjectKey }),
    }),

  getDeadLetterUrl: (session: ApiSession, registryId: number) =>
    apiRequest<DeadLetterUrlResponse>(`/api/v1/batch/supplier-imports/${registryId}/dead-letter-url`, session),

  triageOperations: (session: ApiSession, question: string) =>
    apiRequest<AiTriageResponse>('/api/v1/ai/triage', session, {
      method: 'POST',
      body: JSON.stringify({ question }),
    }),
};
