import type { OrderStatus, OrderView } from '../../api/types';

const FLOW_STEPS: OrderStatus[] = ['HELD_FOR_REVIEW', 'RESERVED', 'ALLOCATED_FOR_PICK', 'SHIPPED'];

export function OrderTimeline({ order }: { order: OrderView }) {
  const activeIdx = FLOW_STEPS.indexOf(order.status);

  return (
    <div className="rounded-xl border border-slate-800 bg-slate-900/80 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="text-sm font-semibold text-white">{order.orderNumber}</h3>
          <p className="text-xs text-slate-400">
            Customer: {order.customerRef} · Total: {order.totalAmount.toFixed(2)}
          </p>
        </div>
        <span className="rounded-full bg-slate-800 px-2.5 py-1 text-xs font-medium text-sky-300">
          {order.status}
        </span>
      </div>

      {order.status === 'CANCELLED' ? (
        <p className="mt-3 rounded-lg border border-rose-800/50 bg-rose-950/40 px-3 py-2 text-xs text-rose-200">
          Terminal state CANCELLED ({order.cancelReason || 'Cancelled'}) — stock released exact-once.
        </p>
      ) : (
        <ol className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4" aria-label="Order lifecycle">
          {FLOW_STEPS.map((step, idx) => {
            const reached = activeIdx >= idx && !(order.status === 'RESERVED' && step === 'HELD_FOR_REVIEW');
            const isCurrent = order.status === step;
            return (
              <li
                key={step}
                aria-current={isCurrent ? 'step' : undefined}
                className={`rounded-md border px-2.5 py-1.5 text-xs font-medium ${
                  isCurrent
                    ? 'border-sky-500 bg-sky-950/60 text-sky-200'
                    : reached
                      ? 'border-emerald-800 bg-emerald-950/40 text-emerald-300'
                      : 'border-slate-800 bg-slate-950/50 text-slate-500'
                }`}
              >
                {step}
              </li>
            );
          })}
        </ol>
      )}

      {order.holdReasonCode && (
        <p className="mt-3 text-xs text-amber-300">
          Hold Reason: <span className="font-semibold">{order.holdReasonCode}</span>
          {order.holdNotes ? ` — ${order.holdNotes}` : ''}
        </p>
      )}

      <div className="mt-3 border-t border-slate-800 pt-2">
        <p className="text-xs font-medium text-slate-400">Order Lines ({order.lines.length})</p>
        <ul className="mt-1 space-y-1 text-xs text-slate-300">
          {order.lines.map((line) => (
            <li key={line.id}>
              SKU #{line.skuId}: qty {line.orderedQty} @ {line.unitPrice.toFixed(2)}
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
