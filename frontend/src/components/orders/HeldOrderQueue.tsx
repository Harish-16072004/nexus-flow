import { useId, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, nexusApi } from '../../api/client';
import type { OrderStatus, OrderView } from '../../api/types';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';
import { CancelOrderModal } from './CancelOrderModal';
import { OrderTimeline } from './OrderTimeline';

export function HeldOrderQueue({ highlightedOrderNumber }: { highlightedOrderNumber?: string | null }) {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const queryClient = useQueryClient();
  const tableTitleId = useId();
  const [statusFilter, setStatusFilter] = useState<OrderStatus | 'ALL'>('ALL');
  const [selectedOrder, setSelectedOrder] = useState<OrderView | null>(null);
  const [cancelTarget, setCancelTarget] = useState<OrderView | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const session = { token, warehouseId: activeWarehouseId };

  const ordersQuery = useQuery({
    queryKey: ['orders', activeWarehouseId, statusFilter],
    queryFn: () => nexusApi.listOrders(session, statusFilter === 'ALL' ? undefined : statusFilter),
    enabled: Boolean(token && activeWarehouseId !== null),
  });

  const transitionMutation = useMutation({
    mutationFn: ({ action, orderId }: { action: 'release' | 'pick' | 'ship'; orderId: number }) => {
      if (action === 'release') return nexusApi.releaseOrderHold(session, orderId);
      if (action === 'pick') return nexusApi.allocatePick(session, orderId);
      return nexusApi.shipOrder(session, orderId);
    },
    onSuccess: (updated) => {
      setFeedback(`Order ${updated.orderNumber} transitioned to ${updated.status}`);
      setSelectedOrder(updated);
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      queryClient.invalidateQueries({ queryKey: ['balances'] });
    },
    onError: (err) => {
      setFeedback(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Transition failed');
    },
  });

  return (
    <section className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 id={tableTitleId} className="text-base font-semibold text-white">
            Order Fulfillment &amp; Hold Queue
          </h2>
          <p className="text-xs text-slate-400">
            Warehouse-scoped state machine with UUIDv7 Idempotency-Key protection
          </p>
        </div>

        <div className="flex items-center gap-2">
          <label htmlFor="order-status-filter" className="text-xs font-medium text-slate-300">
            Status
          </label>
          <select
            id="order-status-filter"
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as OrderStatus | 'ALL')}
            className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs text-slate-100"
          >
            <option value="ALL">All Orders</option>
            <option value="HELD_FOR_REVIEW">HELD_FOR_REVIEW</option>
            <option value="RESERVED">RESERVED</option>
            <option value="ALLOCATED_FOR_PICK">ALLOCATED_FOR_PICK</option>
            <option value="SHIPPED">SHIPPED</option>
            <option value="CANCELLED">CANCELLED</option>
          </select>
        </div>
      </div>

      {feedback && (
        <div role="status" aria-live="polite" className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-xs text-sky-200">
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
              <th scope="col" className="px-4 py-3 font-semibold">Order</th>
              <th scope="col" className="px-4 py-3 font-semibold">Customer</th>
              <th scope="col" className="px-4 py-3 font-semibold">Status</th>
              <th scope="col" className="px-4 py-3 font-semibold">Hold Reason</th>
              <th scope="col" className="px-4 py-3 font-semibold">Total</th>
              <th scope="col" className="px-4 py-3 font-semibold">Actions</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-800">
            {ordersQuery.data?.map((order) => {
              const highlighted = highlightedOrderNumber === order.orderNumber;
              return (
                <tr key={order.id} className={highlighted ? 'bg-amber-950/30' : 'hover:bg-slate-800/40'}>
                  <th scope="row" className="px-4 py-3 font-medium text-white">
                    <button
                      type="button"
                      onClick={() => setSelectedOrder(order)}
                      className="text-left text-sky-400 underline-offset-2 hover:underline"
                    >
                      {order.orderNumber}
                    </button>
                  </th>
                  <td data-label="Customer" className="px-4 py-3 text-slate-300">{order.customerRef}</td>
                  <td data-label="Status" className="px-4 py-3">
                    <span className="rounded bg-slate-800 px-2 py-0.5 text-[11px] font-medium text-slate-200">
                      {order.status}
                    </span>
                  </td>
                  <td data-label="Hold Reason" className="px-4 py-3 text-amber-300">
                    {order.holdReasonCode || '—'}
                  </td>
                  <td data-label="Total" className="px-4 py-3 text-slate-200">
                    {order.totalAmount.toFixed(2)}
                  </td>
                  <td data-label="Actions" className="px-4 py-3">
                    <div className="flex flex-wrap gap-1.5">
                      {order.status === 'HELD_FOR_REVIEW' && (
                        <button
                          type="button"
                          disabled={transitionMutation.isPending}
                          onClick={() => transitionMutation.mutate({ action: 'release', orderId: order.id })}
                          className="rounded bg-emerald-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-emerald-600"
                        >
                          Release Hold
                        </button>
                      )}
                      {order.status === 'RESERVED' && (
                        <button
                          type="button"
                          disabled={transitionMutation.isPending}
                          onClick={() => transitionMutation.mutate({ action: 'pick', orderId: order.id })}
                          className="rounded bg-sky-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-sky-600"
                        >
                          Allocate Pick
                        </button>
                      )}
                      {order.status === 'ALLOCATED_FOR_PICK' && (
                        <button
                          type="button"
                          disabled={transitionMutation.isPending}
                          onClick={() => transitionMutation.mutate({ action: 'ship', orderId: order.id })}
                          className="rounded bg-indigo-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-indigo-600"
                        >
                          Ship Order
                        </button>
                      )}
                      {(order.status === 'RESERVED' || order.status === 'HELD_FOR_REVIEW') && (
                        <button
                          type="button"
                          onClick={() => setCancelTarget(order)}
                          className="rounded bg-rose-700 px-2.5 py-1 text-[11px] font-medium text-white hover:bg-rose-600"
                        >
                          Cancel
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              );
            })}
            {!ordersQuery.isLoading && (!ordersQuery.data || ordersQuery.data.length === 0) && (
              <tr>
                <td colSpan={6} className="px-4 py-6 text-center text-slate-400">
                  {token ? 'No orders found in this warehouse.' : 'Enter a JWT bearer token above to load orders.'}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      {selectedOrder && <OrderTimeline order={selectedOrder} />}
      <CancelOrderModal order={cancelTarget} onClose={() => setCancelTarget(null)} />
    </section>
  );
}
