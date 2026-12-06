import { useId, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ApiError, nexusApi } from '../../api/client';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';
import { DeadLetterDownloadLink } from './DeadLetterDownloadLink';

export function S3ImportRunTable({ highlightedJobId }: { highlightedJobId?: number | null }) {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const queryClient = useQueryClient();
  const tableTitleId = useId();
  const s3KeyId = useId();
  const [s3ObjectKey, setS3ObjectKey] = useState('warehouse-1/2026-12-06/supplier-feed.csv');
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  const session = { token, warehouseId: activeWarehouseId };

  const runsQuery = useQuery({
    queryKey: ['batch-imports', activeWarehouseId],
    queryFn: () => nexusApi.listBatchImports(session),
    enabled: Boolean(token && activeWarehouseId !== null),
  });

  const triggerMutation = useMutation({
    mutationFn: () => nexusApi.triggerBatchImport(session, s3ObjectKey),
    onSuccess: (res) => {
      setStatusMessage(`Batch run ${res.status} (valid: ${res.validRows}, skipped: ${res.skippedRows})`);
      queryClient.invalidateQueries({ queryKey: ['batch-imports'] });
      queryClient.invalidateQueries({ queryKey: ['balances'] });
    },
    onError: (err) => {
      setStatusMessage(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Batch trigger failed');
    },
  });

  return (
    <section className="space-y-4">
      <div>
        <h2 id={tableTitleId} className="text-base font-semibold text-white">
          Spring Batch S3 Supplier CSV Imports
        </h2>
        <p className="text-xs text-slate-400">
          SHA-256 warehouse-scoped file idempotency with chunk fault isolation &amp; S3 dead-letter reports
        </p>
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          triggerMutation.mutate();
        }}
        className="flex flex-wrap items-end gap-3 rounded-xl border border-slate-800 bg-slate-900/70 p-4"
      >
        <div className="flex min-w-[260px] flex-1 flex-col gap-1">
          <label htmlFor={s3KeyId} className="text-xs font-medium text-slate-300">
            Inbound S3 Object Key
          </label>
          <input
            id={s3KeyId}
            name="s3ObjectKey"
            required
            autoCorrect="off"
            autoCapitalize="none"
            spellCheck={false}
            value={s3ObjectKey}
            onChange={(e) => setS3ObjectKey(e.target.value)}
            className="min-h-[40px] rounded-lg border border-slate-700 bg-slate-950 px-3 text-xs text-white"
          />
        </div>
        <button
          type="submit"
          disabled={triggerMutation.isPending}
          className="min-h-[40px] rounded-lg bg-sky-600 px-4 text-xs font-semibold text-white hover:bg-sky-500 disabled:opacity-50"
        >
          {triggerMutation.isPending ? 'Running Job...' : 'Trigger S3 Ingestion'}
        </button>
      </form>

      {statusMessage && (
        <div role="status" aria-live="polite" className="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-xs text-sky-200">
          {statusMessage}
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
              <th scope="col" className="px-4 py-3 font-semibold">S3 Object Key</th>
              <th scope="col" className="px-4 py-3 font-semibold">Job ID</th>
              <th scope="col" className="px-4 py-3 font-semibold">Status</th>
              <th scope="col" className="px-4 py-3 font-semibold">Rows (Valid / Skipped)</th>
              <th scope="col" className="px-4 py-3 font-semibold">Dead-Letter Report</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-800">
            {runsQuery.data?.map((run) => {
              const highlighted = highlightedJobId !== null && run.jobExecutionId === highlightedJobId;
              return (
                <tr key={run.registryId ?? `${run.jobExecutionId}-${run.s3ObjectKey}`} className={highlighted ? 'bg-amber-950/30' : 'hover:bg-slate-800/40'}>
                  <th scope="row" className="px-4 py-3 font-medium text-white">{run.s3ObjectKey}</th>
                  <td data-label="Job ID" className="px-4 py-3 text-slate-300">{run.jobExecutionId ?? '—'}</td>
                  <td data-label="Status" className="px-4 py-3 text-sky-300">{run.status}</td>
                  <td data-label="Rows" className="px-4 py-3 text-slate-200">
                    {run.totalRows} ({run.validRows} / {run.skippedRows})
                  </td>
                  <td data-label="Dead-Letter" className="px-4 py-3">
                    {run.registryId && run.deadLetterS3Key ? (
                      <DeadLetterDownloadLink registryId={run.registryId} />
                    ) : (
                      <span className="text-slate-500">None</span>
                    )}
                  </td>
                </tr>
              );
            })}
            {!runsQuery.isLoading && (!runsQuery.data || runsQuery.data.length === 0) && (
              <tr>
                <td colSpan={5} className="px-4 py-6 text-center text-slate-400">
                  No supplier batch runs recorded for this warehouse.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}
