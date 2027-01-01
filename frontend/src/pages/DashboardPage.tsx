import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { EmptyState, ErrorState, LoadingState } from '../components/StateNotice';
import { StatusBadge } from '../components/StatusBadge';
import {
  formatBytes,
  formatDateTime,
  formatErrorMessage,
  formatNumber,
  isJobExpired,
} from '../utils/format';

export function DashboardPage() {
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [downloadingId, setDownloadingId] = useState<number | null>(null);

  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['exports', 'recent'],
    queryFn: () => api.listExports({ page: 0, size: 10 }),
    refetchInterval: (query) => {
      const items = query.state.data?.items ?? [];
      const hasActive = items.some((j) => j.status === 'QUEUED' || j.status === 'RUNNING');
      return hasActive ? 1500 : false;
    },
  });

  const handleDownload = async (id: number) => {
    setDownloadError(null);
    setDownloadingId(id);
    try {
      await api.triggerDownload(id);
    } catch (err) {
      setDownloadError(formatErrorMessage(err));
    } finally {
      setDownloadingId(null);
    }
  };

  const items = data?.items ?? [];
  const activeCount = items.filter((j) => j.status === 'QUEUED' || j.status === 'RUNNING').length;
  const readyCount = items.filter((j) => j.status === 'READY' && !isJobExpired(j.status, j.expiresAt)).length;

  return (
    <div className="page">
      <div className="page-header">
        <div>
          <h1>Dashboard</h1>
          <p className="muted">
            Recent export jobs update automatically while queued or running.
          </p>
        </div>
        <div className="header-actions">
          <Link to="/definitions" className="btn btn-secondary">
            Definitions
          </Link>
          <Link to="/generate" className="btn btn-primary">
            Generate Now
          </Link>
        </div>
      </div>

      <div className="stats-grid">
        <div className="stat-card">
          <span className="stat-label">Total Exports</span>
          <span className="stat-value">{data ? formatNumber(data.total) : '—'}</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Active (Recent)</span>
          <span className="stat-value">{data ? activeCount : '—'}</span>
        </div>
        <div className="stat-card">
          <span className="stat-label">Ready to Download (Recent)</span>
          <span className="stat-value">{data ? readyCount : '—'}</span>
        </div>
      </div>

      {downloadError && (
        <div className="alert alert-error" role="alert">
          <span>{downloadError}</span>
        </div>
      )}

      <section className="card">
        <div className="card-header">
          <h2>Recent Exports</h2>
          <Link to="/history" className="link">
            View all history →
          </Link>
        </div>

        {isLoading && <LoadingState message="Loading recent exports…" />}
        {isError && <ErrorState message={formatErrorMessage(error)} onRetry={() => refetch()} />}

        {!isLoading && !isError && items.length === 0 && (
          <EmptyState
            title="No exports yet"
            description="Pick an export definition and run your first CSV export."
            action={
              <Link to="/generate" className="btn btn-primary">
                Generate Now
              </Link>
            }
          />
        )}

        {!isLoading && !isError && items.length > 0 && (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Definition</th>
                  <th>Status</th>
                  <th>Rows</th>
                  <th>Size</th>
                  <th>Created</th>
                  <th>Expires</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {items.map((job) => {
                  const expired = isJobExpired(job.status, job.expiresAt);
                  const canDownload = job.status === 'READY' && !expired;
                  return (
                    <tr key={job.id}>
                      <td data-label="ID">#{job.id}</td>
                      <td data-label="Definition">Def #{job.definitionId}</td>
                      <td data-label="Status">
                        <StatusBadge status={expired && job.status === 'READY' ? 'EXPIRED' : job.status} />
                      </td>
                      <td data-label="Rows">{formatNumber(job.rowCount)}</td>
                      <td data-label="Size">{formatBytes(job.fileSize)}</td>
                      <td data-label="Created">{formatDateTime(job.createdAt)}</td>
                      <td data-label="Expires">{formatDateTime(job.expiresAt)}</td>
                      <td data-label="Action">
                        {canDownload ? (
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            disabled={downloadingId === job.id}
                            onClick={() => handleDownload(job.id)}
                          >
                            {downloadingId === job.id ? 'Preparing…' : 'Download CSV'}
                          </button>
                        ) : job.status === 'FAILED' ? (
                          <span className="muted-sm" title={job.lastError ?? undefined}>
                            {job.lastError || 'Failed'}
                          </span>
                        ) : (
                          <span className="muted-sm">—</span>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
