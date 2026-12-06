export type OrderStatus =
  | 'RESERVED'
  | 'HELD_FOR_REVIEW'
  | 'ALLOCATED_FOR_PICK'
  | 'SHIPPED'
  | 'CANCELLED';

export type HoldReasonCode =
  | 'CREDIT_LIMIT_EXCEEDED'
  | 'ADDRESS_VERIFICATION_FAILED'
  | 'HIGH_VALUE_MANUAL_REVIEW'
  | 'FRAUD_VELOCITY_FLAG';

export interface OrderLineView {
  id: number;
  skuId: number;
  orderedQty: number;
  unitPrice: number;
}

export interface OrderView {
  id: number;
  orderNumber: string;
  warehouseId: number;
  customerRef: string;
  status: OrderStatus;
  holdReasonCode: HoldReasonCode | null;
  holdNotes: string | null;
  totalAmount: number;
  cancelledAt: string | null;
  cancelReason: string | null;
  createdAt: string;
  lines: OrderLineView[];
}

export type PoStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'PARTIALLY_RECEIVED'
  | 'FULLY_RECEIVED'
  | 'CLOSED'
  | 'CANCELLED';

export interface PoLineView {
  id: number;
  skuId: number;
  orderedQty: number;
  receivedQty: number;
  unitCost: number;
}

export interface PoView {
  id: number;
  poNumber: string;
  supplierId: number;
  warehouseId: number;
  status: PoStatus;
  createdBy: string;
  approvedBy: string | null;
  approvedAt: string | null;
  totalAmount: number;
  lines: PoLineView[];
}

export interface GoodsReceiptResponse {
  receiptId: number;
  grnNumber: string;
  purchaseOrderId: number;
  poStatus: PoStatus;
  totalAcceptedQty: number;
  totalRejectedQty: number;
}

export interface BatchImportRunView {
  registryId: number | null;
  warehouseId: number;
  s3ObjectKey: string;
  jobExecutionId: number | null;
  status: string;
  totalRows: number;
  validRows: number;
  skippedRows: number;
  deadLetterS3Key: string | null;
  processedAt: string;
}

export interface DeadLetterUrlResponse {
  registryId: number;
  deadLetterS3Key: string;
  presignedUrl: string;
  expiresAt: string;
}

export interface AiTriageResponse {
  answer: string;
  warehouseId: number;
  readOnlyMode: boolean;
  referencedOrderNumbers: string[];
  referencedBatchJobIds: number[];
  recommendedNextStep: string;
}

export interface BalanceResponse {
  skuId: number;
  onHandQty: number;
  reservedQty: number;
  availableQty: number;
  updatedAt: string;
}

export interface ProblemDetailError {
  status: number;
  title?: string;
  detail?: string;
  errorCode?: string;
  correlationId?: string;
}
