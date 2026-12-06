import { useId, useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { ShieldCheck, Sparkles } from 'lucide-react';
import { ApiError, nexusApi } from '../../api/client';
import type { AiTriageResponse } from '../../api/types';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';

interface BedrockTriageDrawerProps {
  onSelectOrderCitation: (orderNumber: string) => void;
  onSelectBatchCitation: (jobId: number) => void;
}

export function BedrockTriageDrawer({
  onSelectOrderCitation,
  onSelectBatchCitation,
}: BedrockTriageDrawerProps) {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const promptId = useId();
  const [question, setQuestion] = useState(
    'Why are orders currently held for review in this warehouse, and did any supplier CSV imports skip rows?',
  );
  const [result, setResult] = useState<AiTriageResponse | null>(null);
  const [error, setError] = useState<string | null>(null);

  const triageMutation = useMutation({
    mutationFn: () => nexusApi.triageOperations({ token, warehouseId: activeWarehouseId }, question),
    onSuccess: (data) => {
      setError(null);
      setResult(data);
    },
    onError: (err) => {
      setError(err instanceof ApiError ? `${err.errorCode}: ${err.message}` : 'Bedrock triage failed');
    },
  });

  return (
    <aside className="rounded-xl border border-slate-800 bg-slate-900/90 p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Sparkles className="h-4 w-4 text-sky-400" aria-hidden="true" />
          <h2 className="text-sm font-semibold text-white">Bedrock Operations Triage Copilot</h2>
        </div>
        <span className="inline-flex items-center gap-1 rounded-full border border-emerald-700 bg-emerald-950/60 px-2.5 py-0.5 text-[11px] font-medium text-emerald-300">
          <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
          READ-ONLY · WH #{activeWarehouseId}
        </span>
      </div>
      <p className="mt-1 text-xs text-slate-400">
        Backed by dedicated MySQL user <code className="text-slate-200">nexus_ai_ro</code> on sanitized views only.
      </p>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          triageMutation.mutate();
        }}
        className="mt-3 space-y-2.5"
      >
        <label htmlFor={promptId} className="block text-xs font-medium text-slate-300">
          Operational Question
        </label>
        <textarea
          id={promptId}
          name="question"
          rows={3}
          required
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
              e.preventDefault();
              if (question.trim()) triageMutation.mutate();
            }
          }}
          className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-xs text-white focus-visible:outline focus-visible:outline-2 focus-visible:outline-sky-400"
        />
        <button
          type="submit"
          disabled={triageMutation.isPending || !token}
          className="rounded-lg bg-sky-600 px-3.5 py-2 text-xs font-semibold text-white hover:bg-sky-500 disabled:opacity-50"
        >
          {triageMutation.isPending ? 'Analyzing Warehouse Views...' : 'Ask Triage Copilot'}
        </button>
      </form>

      {error && (
        <p role="alert" className="mt-3 rounded-lg bg-rose-950/60 px-3 py-2 text-xs text-rose-200">
          {error}
        </p>
      )}

      {result && (
        <div className="mt-4 space-y-3 rounded-lg border border-slate-800 bg-slate-950 p-3 text-xs">
          <p className="whitespace-pre-wrap text-slate-200">{result.answer}</p>

          <div className="border-t border-slate-800 pt-2">
            <p className="font-semibold text-slate-300">Recommended Next Step</p>
            <p className="text-slate-400">{result.recommendedNextStep}</p>
          </div>

          {result.referencedOrderNumbers.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-slate-400">Order Citations:</span>
              {result.referencedOrderNumbers.map((ord) => (
                <button
                  key={ord}
                  type="button"
                  onClick={() => onSelectOrderCitation(ord)}
                  className="rounded bg-amber-950/70 px-2 py-0.5 text-[11px] font-medium text-amber-300 hover:bg-amber-900"
                >
                  {ord}
                </button>
              ))}
            </div>
          )}

          {result.referencedBatchJobIds.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-slate-400">Batch Job Citations:</span>
              {result.referencedBatchJobIds.map((jobId) => (
                <button
                  key={jobId}
                  type="button"
                  onClick={() => onSelectBatchCitation(jobId)}
                  className="rounded bg-sky-950/70 px-2 py-0.5 text-[11px] font-medium text-sky-300 hover:bg-sky-900"
                >
                  Job #{jobId}
                </button>
              ))}
            </div>
          )}
        </div>
      )}
    </aside>
  );
}
