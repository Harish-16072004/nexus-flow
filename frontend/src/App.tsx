import { useId, useState } from 'react';
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { Boxes, FileSpreadsheet, PackageCheck, Warehouse } from 'lucide-react';
import { nexusApi } from './api/client';
import { AuthWarehouseProvider, useAuthWarehouse } from './context/AuthWarehouseContext';
import { HeldOrderQueue } from './components/orders/HeldOrderQueue';
import { PoApprovalDrawer } from './components/procurement/PoApprovalDrawer';
import { S3ImportRunTable } from './components/batch/S3ImportRunTable';
import { BedrockTriageDrawer } from './components/copilot/BedrockTriageDrawer';

const queryClient = new QueryClient();

type TabKey = 'orders' | 'procurement' | 'batch';

function ConsoleShell() {
  const {
    token,
    setToken,
    subject,
    roles,
    authorizedWarehouses,
    activeWarehouseId,
    setActiveWarehouseId,
  } = useAuthWarehouse();

  const [activeTab, setActiveTab] = useState<TabKey>('orders');
  const [highlightedOrder, setHighlightedOrder] = useState<string | null>(null);
  const [highlightedJobId, setHighlightedJobId] = useState<number | null>(null);
  const jwtInputId = useId();
  const whSelectId = useId();

  const balancesQuery = useQuery({
    queryKey: ['balances', activeWarehouseId],
    queryFn: () => nexusApi.listBalances({ token, warehouseId: activeWarehouseId }),
    enabled: Boolean(token && activeWarehouseId !== null),
  });

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      <header className="border-b border-slate-800 bg-slate-900/90 px-6 py-4">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <Boxes className="h-6 w-6 text-sky-400" aria-hidden="true" />
            <div>
              <h1 className="text-lg font-bold tracking-tight text-white">NexusFlow Operations Console</h1>
              <p className="text-xs text-slate-400">
                Transactional Inventory, Procurement, Batch S3 &amp; Read-Only Bedrock Triage
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <div className="flex items-center gap-2">
              <Warehouse className="h-4 w-4 text-slate-400" aria-hidden="true" />
              <label htmlFor={whSelectId} className="text-xs text-slate-300">
                Warehouse
              </label>
              <select
                id={whSelectId}
                value={activeWarehouseId ?? ''}
                onChange={(e) => setActiveWarehouseId(Number(e.target.value))}
                className="rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-white"
              >
                {authorizedWarehouses.map((wh) => (
                  <option key={wh} value={wh}>
                    Warehouse #{wh}
                  </option>
                ))}
              </select>
            </div>

            <div className="flex items-center gap-2">
              <label htmlFor={jwtInputId} className="text-xs text-slate-300">
                JWT
              </label>
              <input
                id={jwtInputId}
                type="password"
                placeholder="Paste Bearer JWT..."
                value={token}
                onChange={(e) => setToken(e.target.value)}
                className="w-44 rounded-lg border border-slate-700 bg-slate-950 px-2.5 py-1.5 text-xs text-white"
              />
            </div>
          </div>
        </div>

        {subject && (
          <div className="mx-auto mt-2 flex max-w-7xl flex-wrap items-center gap-2 text-[11px] text-slate-400">
            <span>Operator: <strong className="text-slate-200">{subject}</strong></span>
            <span>·</span>
            <span>Roles: {roles.join(', ') || 'none'}</span>
          </div>
        )}
      </header>

      <main className="mx-auto grid max-w-7xl grid-cols-1 gap-6 px-6 py-6 lg:grid-cols-3">
        <div className="space-y-6 lg:col-span-2">
          <nav aria-label="Operations Modules" className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => setActiveTab('orders')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-2 text-xs font-semibold ${
                activeTab === 'orders'
                  ? 'bg-sky-600 text-white'
                  : 'border border-slate-800 bg-slate-900 text-slate-300 hover:bg-slate-800'
              }`}
            >
              <PackageCheck className="h-4 w-4" aria-hidden="true" />
              Orders &amp; Holds
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('procurement')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-2 text-xs font-semibold ${
                activeTab === 'procurement'
                  ? 'bg-sky-600 text-white'
                  : 'border border-slate-800 bg-slate-900 text-slate-300 hover:bg-slate-800'
              }`}
            >
              <Boxes className="h-4 w-4" aria-hidden="true" />
              POs &amp; Partial GRNs
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('batch')}
              className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-2 text-xs font-semibold ${
                activeTab === 'batch'
                  ? 'bg-sky-600 text-white'
                  : 'border border-slate-800 bg-slate-900 text-slate-300 hover:bg-slate-800'
              }`}
            >
              <FileSpreadsheet className="h-4 w-4" aria-hidden="true" />
              Batch S3 Imports
            </button>
          </nav>

          {activeTab === 'orders' && <HeldOrderQueue highlightedOrderNumber={highlightedOrder} />}
          {activeTab === 'procurement' && <PoApprovalDrawer />}
          {activeTab === 'batch' && <S3ImportRunTable highlightedJobId={highlightedJobId} />}
        </div>

        <div className="space-y-6">
          <BedrockTriageDrawer
            onSelectOrderCitation={(orderNumber) => {
              setHighlightedOrder(orderNumber);
              setActiveTab('orders');
            }}
            onSelectBatchCitation={(jobId) => {
              setHighlightedJobId(jobId);
              setActiveTab('batch');
            }}
          />

          <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
            <h2 className="text-sm font-semibold text-white">Warehouse #{activeWarehouseId} Stock Snapshot</h2>
            <ul className="mt-3 space-y-2 text-xs">
              {balancesQuery.data?.map((bal) => (
                <li
                  key={bal.skuId}
                  className="flex items-center justify-between rounded-lg border border-slate-800 bg-slate-950 px-3 py-2"
                >
                  <span className="font-medium text-slate-200">SKU #{bal.skuId}</span>
                  <span className="text-slate-400">
                    OnHand {bal.onHandQty} · Reserved {bal.reservedQty} ·{' '}
                    <strong className="text-emerald-400">Avail {bal.availableQty}</strong>
                  </span>
                </li>
              ))}
              {(!balancesQuery.data || balancesQuery.data.length === 0) && (
                <li className="text-slate-500">No inventory balances loaded.</li>
              )}
            </ul>
          </section>
        </div>
      </main>
    </div>
  );
}

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <AuthWarehouseProvider>
        <ConsoleShell />
      </AuthWarehouseProvider>
    </QueryClientProvider>
  );
}
