import { useId, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, nexusApi } from '../../api/client';
import type { PoView } from '../../api/types';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';

export function PartialReceiptForm({ po, onDone }: { po: PoView; onDone: () => void }) {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const queryClient = useQueryClient();
  const dnId = useId();
  const [deliveryNoteRef, setDeliveryNoteRef] = useState(`DN-${po.poNumber}`);
  const [acceptedByLine, setAcceptedByLine] = useState<Record<number, number>>(() => {
    const initial: Record<number, number> = {};
    for (const line of po.lines) {
      const remaining = line.orderedQty - line.receivedQty;
      if (remaining > 0) initial[line.id] = remaining;
    }
    return initial;
  });
  const [rejectedByLine, setRejectedByLine] = useState<Record<number, number>>({});
  const [reasonByLine, setReasonByLine] = useState<Record<number, string>>({});
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const receiptMutation = useMutation({
    mutationFn: () => {
      const lines = po.lines
        .filter((l) => (acceptedByLine[l.id] || 0) > 0)
        .map((l) => ({
          poLineId: l.id,
          skuId: l.skuId,
          acceptedQty: acceptedByLine[l.id] || 0,
          rejectedQty: rejectedByLine[l.id] || 0,
          rejectionReason: reasonByLine[l.id] || undefined,
        }));
      return nexusApi.recordGoodsReceipt({ token, warehouseId: activeWarehouseId }, po.id, {
        deliveryNoteRef,
        lines,
      });
    },
    onSuccess: (res) => {
      setStatusMessage(`Recorded ${res.grnNumber} (${res.poStatus})`);
      queryClient.invalidateQueries({ queryKey: ['purchase-orders'] });
      queryClient.invalidateQueries({ queryKey: ['balances'] });
      onDone();
    },
    onError: (err) => {
      setStatusMessage(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Receipt failed');
    },
  });

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        receiptMutation.mutate();
      }}
      className="space-y-4 rounded-xl border border-slate-700 bg-slate-900 p-4"
    >
      <div className="flex items-center justify-between">
        <h3 className="text-sm font-semibold text-white">Record Partial / Full GRN for {po.poNumber}</h3>
        <button type="button" onClick={onDone} className="text-xs text-slate-400 hover:text-white">
          Close
        </button>
      </div>

      <div className="flex flex-col gap-1">
        <label htmlFor={dnId} className="text-xs font-medium text-slate-300">
          Delivery Note Reference
        </label>
        <input
          id={dnId}
          name="deliveryNoteRef"
          required
          value={deliveryNoteRef}
          onChange={(e) => setDeliveryNoteRef(e.target.value)}
          className="rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-white"
        />
      </div>

      <div className="space-y-3">
        {po.lines.map((line) => {
          const remaining = line.orderedQty - line.receivedQty;
          return (
            <div key={line.id} className="rounded-lg border border-slate-800 bg-slate-950/70 p-3 text-xs">
              <div className="flex justify-between font-medium text-slate-200">
                <span>SKU #{line.skuId}</span>
                <span>
                  Received {line.receivedQty} / {line.orderedQty} (Remaining: {remaining})
                </span>
              </div>
              {remaining > 0 && (
                <div className="mt-2 grid grid-cols-1 gap-2 sm:grid-cols-3">
                  <div>
                    <label htmlFor={`acc-${line.id}`} className="block text-[11px] text-slate-400">
                      Accepted Qty
                    </label>
                    <input
                      id={`acc-${line.id}`}
                      type="number"
                      min={0}
                      max={remaining}
                      value={acceptedByLine[line.id] ?? 0}
                      onChange={(e) =>
                        setAcceptedByLine((prev) => ({ ...prev, [line.id]: Number(e.target.value) }))
                      }
                      className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1.5 text-white"
                    />
                  </div>
                  <div>
                    <label htmlFor={`rej-${line.id}`} className="block text-[11px] text-slate-400">
                      Rejected Qty
                    </label>
                    <input
                      id={`rej-${line.id}`}
                      type="number"
                      min={0}
                      value={rejectedByLine[line.id] ?? 0}
                      onChange={(e) =>
                        setRejectedByLine((prev) => ({ ...prev, [line.id]: Number(e.target.value) }))
                      }
                      className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1.5 text-white"
                    />
                  </div>
                  <div>
                    <label htmlFor={`rsn-${line.id}`} className="block text-[11px] text-slate-400">
                      Rejection Reason
                    </label>
                    <input
                      id={`rsn-${line.id}`}
                      type="text"
                      value={reasonByLine[line.id] ?? ''}
                      onChange={(e) =>
                        setReasonByLine((prev) => ({ ...prev, [line.id]: e.target.value }))
                      }
                      className="mt-1 w-full rounded border border-slate-700 bg-slate-900 px-2 py-1.5 text-white"
                    />
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </div>

      {statusMessage && (
        <p role="status" aria-live="polite" className="text-xs text-amber-300">
          {statusMessage}
        </p>
      )}

      <button
        type="submit"
        disabled={receiptMutation.isPending}
        className="rounded-lg bg-emerald-600 px-4 py-2 text-xs font-semibold text-white hover:bg-emerald-500 disabled:opacity-50"
      >
        {receiptMutation.isPending ? 'Posting GRN...' : 'Post Goods Receipt'}
      </button>
    </form>
  );
}
