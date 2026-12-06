import { useState } from 'react';
import { ApiError, nexusApi } from '../../api/client';
import { useAuthWarehouse } from '../../context/AuthWarehouseContext';

export function DeadLetterDownloadLink({ registryId }: { registryId: number }) {
  const { token, activeWarehouseId } = useAuthWarehouse();
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const handleDownload = async () => {
    setError(null);
    setLoading(true);
    try {
      const res = await nexusApi.getDeadLetterUrl({ token, warehouseId: activeWarehouseId }, registryId);
      window.open(res.presignedUrl, '_blank', 'noopener,noreferrer');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Unable to generate presigned URL');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="inline-flex flex-col">
      <button
        type="button"
        disabled={loading}
        onClick={handleDownload}
        className="text-left text-xs font-medium text-amber-300 underline underline-offset-2 hover:text-amber-200 disabled:opacity-50"
      >
        {loading ? 'Generating URL...' : 'Download Dead-Letter CSV'}
      </button>
      {error && <span className="text-[11px] text-rose-400">{error}</span>}
    </div>
  );
}
