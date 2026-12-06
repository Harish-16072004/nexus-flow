import { useId, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, nexusApi } from '../../api/client';
import type { PoView } from '../../api/types';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';
import { PartialReceiptForm } from './PartialReceiptForm';

export function PoApprovalDrawer() {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const queryClient = useQueryClient();
  const tableTitleId = useId();
  const [receiptPo, setReceiptPo] = useState<PoView | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const session = { token, warehouseId: activeWarehouseId };

  const poQuery = useQuery({
    queryKey: ['purchase-orders', activeWarehouseId],
    queryFn: () => nexusApi.listPurchaseOrders(session),
    enabled: Boolean(token && activeWarehouseId !== null),
  });

  const approveMutation = useMutation({
    mutationFn: (poId: number) => nexusApi.approvePurchaseOrder(session, poId),
    onSuccess: (po) => {
      setFeedback(`PO ${po.poNumber} approved by ${po.approvedBy}`);
      queryClient.invalidateQueries({ queryKey: ['purchase-orders'] });
    },
    onError: (err) => {
      setFeedback(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Approval failed');
    },
  });

  return (
    <section className="space-y-4">
      <div>
        <h2 id={tableTitleId} className="text-base font-semibold text-white">
          Procurement &amp; Partial Goods Receipts
        </h2>
        <p className="text-xs text-slate-400">
          Separation-of-duties approval above warehouse threshold and incremental GRN posting
        </p>
      </div>

      {feedback && (
        <div role="status" aria-live="polite" className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-xs text-amber-200">
          {feedback}
        </div>
      )}

      <div
        tabIndex={0}
        role="region"
        aria-labelledby={tableTitleId}
        className="table-wrapper rounded-xl border border-slate-800 bg-slate-900/60"
      >
        <table className="nexus-table text-left text-xs">
          <thead className="bg-slate-900 text-slate-300">
            <tr>
              <th scope="col" className="px-4 py-3 font-semibold">PO Number</th>
              <th scope="col" className="px-4 py-3 font-semibold">Status</th>
              <th scope="col" className="px-4 py-3 font-semibold">Created By</th>
              <th scope="col" className="px-4 py-3 font-semibold">Total Value</th>
              <th scope="col" className="px-4 py-3 font-semibold">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-800">
            {poQuery.data?.map((po) => (
              <tr key={po.id} className="hover:bg-slate-800/40">
                <th scope="row" className="px-4 py-3 font-medium text-white">{po.poNumber}</th>
                <td data-label="Status" className="px-4 py-3 text-sky-300">{po.status}</td>
                <td data-label="Created By" className="px-4 py-3 text-slate-300">{po.createdBy}</td>
                <td data-label="Total Value" className="px-4 py-3 text-slate-200">{po.totalAmount.toFixed(2)}</td>
                <td data-label="Actions" className="px-4 py-3">
                  <div className="flex gap-2">
                    {(po.status === 'DRAFT' || po.status === 'PENDING_APPROVAL') && (
                      <button
                        type="button"
                        disabled={approveMutation.isPending}
                        onClick={() => approveMutation.mutate(po.id)}
                        className="rounded bg-sky-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-sky-600"
                      >
                        Approve
                      </button>
                    )}
                    {(po.status === 'APPROVED' || po.status === 'PARTIALLY_RECEIVED') && (
                      <button
                        type="button"
                        onClick={() => setReceiptPo(po)}
                        className="rounded bg-emerald-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-emerald-600"
                      >
                        Record GRN
                      </button>
                    )}
                  </div>
                </td>
              </tr>
            ))}
            {!poQuery.isLoading && (!poQuery.data || poQuery.data.length === 0) && (
              <tr>
                <td colSpan={5} className="px-4 py-6 text-center text-slate-400">
                  No purchase orders loaded for this warehouse.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {receiptPo && <PartialReceiptForm po={receiptPo} onDone={() => setReceiptPo(null)} />}
    </section>
  );
}
