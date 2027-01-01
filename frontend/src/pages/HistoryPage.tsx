import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api, type JobStatus } from '../api/client';
import { EmptyState, ErrorState, LoadingState } from '../components/StateNotice';
import { StatusBadge } from '../components/StatusBadge';
import {
  formatBytes,
  formatDateTime,
  formatErrorMessage,
  formatNumber,
  isJobExpired,
} from '../utils/format';

const JOB_STATUSES: Array<{ value: '' | JobStatus; label: string }> = [
  { value: '', label: 'All Statuses' },
  { value: 'QUEUED', label: 'QUEUED' },
  { value: 'RUNNING', label: 'RUNNING' },
  { value: 'READY', label: 'READY' },
  { value: 'FAILED', label: 'FAILED' },
  { value: 'EXPIRED', label: 'EXPIRED' },
];

export function HistoryPage() {
  const [status, setStatus] = useState<'' | JobStatus>('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [downloadingId, setDownloadingId] = useState<number | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);

  const historyQuery = useQuery({
    queryKey: ['exports', 'history', status, from, to, page, size],
    queryFn: () => api.listExports({ status, from, to, page, size }),
    refetchInterval: (query) => {
      const items = query.state.data?.items ?? [];
      return items.some((j) => j.status === 'QUEUED' || j.status === 'RUNNING') ? 2000 : false;
    },
  });

  const data = historyQuery.data;
  const items = data?.items ?? [];
  const totalPages = data ? Math.max(1, Math.ceil(data.total / size)) : 1;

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

  const resetFilters = () => {
    setStatus('');
    setFrom('');
    setTo('');
    setPage(0);
  };

  return (
    <div className="page">
      <div className="page-header">
        <div>
          <h1>Export History</h1>
          <p className="muted">
            Filter your past exports by status and date range.
          </p>
        </div>
      </div>

      <section className="card">
        <div className="history-filters">
          <label className="field">
            <span className="field-label">Status</span>
            <select
              aria-label="Filter by status"
              value={status}
              onChange={(e) => {
                setStatus(e.target.value as '' | JobStatus);
                setPage(0);
              }}
            >
              {JOB_STATUSES.map((opt) => (
                <option key={opt.label} value={opt.value}>
                  {opt.label}
                </option>
              ))}
            </select>
          </label>

          <label className="field">
            <span className="field-label">From Date</span>
            <input
              type="date"
              aria-label="From date"
              value={from}
              onChange={(e) => {
                setFrom(e.target.value);
                setPage(0);
              }}
            />
          </label>

          <label className="field">
            <span className="field-label">To Date</span>
            <input
              type="date"
              aria-label="To date"
              value={to}
              onChange={(e) => {
                setTo(e.target.value);
                setPage(0);
              }}
            />
          </label>

          <label className="field">
            <span className="field-label">Page Size</span>
            <select
              aria-label="Page size"
              value={size}
              onChange={(e) => {
                setSize(Number(e.target.value));
                setPage(0);
              }}
            >
              <option value={10}>10</option>
              <option value={20}>20</option>
              <option value={50}>50</option>
            </select>
          </label>

          <div className="filter-clear-wrap">
            <button type="button" className="btn btn-secondary" onClick={resetFilters}>
              Clear Filters
            </button>
          </div>
        </div>
      </section>

      {downloadError && (
        <div className="alert alert-error" role="alert">
          <span>{downloadError}</span>
        </div>
      )}

      <section className="card">
        {historyQuery.isLoading && <LoadingState message="Loading export history…" />}
        {historyQuery.isError && (
          <ErrorState
            message={formatErrorMessage(historyQuery.error)}
            onRetry={() => historyQuery.refetch()}
          />
        )}

        {!historyQuery.isLoading && !historyQuery.isError && items.length === 0 && (
          <EmptyState
            title="No matching exports"
            description="Try clearing or widening your status and date range filters."
            action={
              (status || from || to) ? (
                <button type="button" className="btn btn-secondary" onClick={resetFilters}>
                  Reset Filters
                </button>
              ) : undefined
            }
          />
        )}

        {!historyQuery.isLoading && !historyQuery.isError && items.length > 0 && (
          <>
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>ID</th>
                    <th>Def</th>
                    <th>Status</th>
                    <th>Rows</th>
                    <th>Size</th>
                    <th>Created</th>
                    <th>Expires</th>
                    <th>Action / Error</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((job) => {
                    const expired = isJobExpired(job.status, job.expiresAt);
                    const canDownload = job.status === 'READY' && !expired;
                    return (
                      <tr key={job.id}>
                        <td data-label="ID">#{job.id}</td>
                        <td data-label="Def">#{job.definitionId}</td>
                        <td data-label="Status">
                          <StatusBadge status={expired && job.status === 'READY' ? 'EXPIRED' : job.status} />
                        </td>
                        <td data-label="Rows">{formatNumber(job.rowCount)}</td>
                        <td data-label="Size">{formatBytes(job.fileSize)}</td>
                        <td data-label="Created">{formatDateTime(job.createdAt)}</td>
                        <td data-label="Expires">{formatDateTime(job.expiresAt)}</td>
                        <td data-label="Action / Error">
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

            <div className="pagination">
              <span className="muted-sm">
                Page {page + 1} of {totalPages} ({formatNumber(data?.total)} total)
              </span>
              <div className="button-row">
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={page + 1 >= totalPages}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </button>
              </div>
            </div>
          </>
        )}
      </section>
    </div>
  );
}
