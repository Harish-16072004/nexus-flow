import { useEffect, useId, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, nexusApi } from '../../api/client';
import type { OrderView } from '../../api/types';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';

interface CancelOrderModalProps {
  order: OrderView | null;
  onClose: () => void;
}

export function CancelOrderModal({ order, onClose }: CancelOrderModalProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  const reasonId = useId();
  const errorId = useId();
  const [reason, setReason] = useState('Customer requested cancellation');
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const { token, activeWarehouseId } = useAuthWarehouse();
  const queryClient = useQueryClient();

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (order && !dialog.open) {
      setErrorMessage(null);
      dialog.showModal();
    } else if (!order && dialog.open) {
      dialog.close();
    }
  }, [order]);

  const cancelMutation = useMutation({
    mutationFn: () => {
      if (!order) throw new Error('No order selected');
      return nexusApi.cancelOrder({ token, warehouseId: activeWarehouseId }, order.id, reason);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['orders'] });
      queryClient.invalidateQueries({ queryKey: ['balances'] });
      dialogRef.current?.close('confirmed');
      onClose();
    },
    onError: (err) => {
      setErrorMessage(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Failed to cancel order');
    },
  });

  const handleClose = () => {
    if (dialogRef.current) {
      dialogRef.current.returnValue = '';
    }
    onClose();
  };

  return (
    <dialog
      ref={dialogRef}
      aria-labelledby={titleId}
      onClose={handleClose}
      className="w-full max-w-md rounded-xl border border-slate-700 bg-slate-900 p-6 text-slate-100 shadow-2xl"
    >
      <h1 id={titleId} className="text-lg font-semibold text-white">
        Cancel Order {order?.orderNumber}
      </h1>
      <p className="mt-2 text-sm text-slate-300">
        Cancelling releases reserved stock back to available inventory once via atomic CAS state transition.
      </p>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          cancelMutation.mutate();
        }}
        className="mt-4 space-y-4"
      >
        <div className="flex flex-col gap-1.5">
          <label htmlFor={reasonId} className="text-sm font-medium text-slate-200">
            Cancellation reason
          </label>
          <input
            id={reasonId}
            name="cancelReason"
            type="text"
            required
            value={reason}
            onChange={(e) => {
              setReason(e.target.value);
              if (errorMessage) setErrorMessage(null);
            }}
            aria-invalid={errorMessage ? 'true' : undefined}
            aria-describedby={errorMessage ? errorId : undefined}
            className="min-h-[44px] rounded-lg border border-slate-600 bg-slate-950 px-3 py-2 text-sm text-white focus-visible:outline focus-visible:outline-2 focus-visible:outline-sky-400"
          />
        </div>

        {errorMessage && (
          <p id={errorId} role="alert" className="rounded-md bg-rose-950/70 px-3 py-2 text-xs text-rose-200">
            {errorMessage}
          </p>
        )}

        <div className="flex justify-end gap-3 pt-2">
          <button
            type="button"
            autoFocus
            onClick={() => dialogRef.current?.close('keep')}
            className="rounded-lg border border-slate-600 px-4 py-2 text-sm font-medium text-slate-200 hover:bg-slate-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-sky-400"
          >
            Keep Order
          </button>
          <button
            type="submit"
            disabled={cancelMutation.isPending}
            className="rounded-lg bg-rose-600 px-4 py-2 text-sm font-semibold text-white hover:bg-rose-500 disabled:opacity-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-rose-300"
          >
            {cancelMutation.isPending ? 'Cancelling...' : 'Confirm Cancel'}
          </button>
        </div>
      </form>
    </dialog>
  );
}
