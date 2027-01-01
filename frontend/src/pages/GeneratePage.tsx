import { useEffect, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, type ExportFilters } from '../api/client';
import { FilterControls } from '../components/FilterControls';
import { EmptyState, ErrorState, LoadingState } from '../components/StateNotice';
import { StatusBadge } from '../components/StatusBadge';
import {
  buildOverridePayload,
  formatBytes,
  formatDateTime,
  formatErrorMessage,
  formatNumber,
  isJobExpired,
} from '../utils/format';

export function GeneratePage() {
  const [searchParams] = useSearchParams();
  const queryClient = useQueryClient();

  const initialDefParam = Number(searchParams.get('definitionId'));
  const [selectedDefId, setSelectedDefId] = useState<number | null>(
    Number.isFinite(initialDefParam) && initialDefParam > 0 ? initialDefParam : null,
  );
  const [filters, setFilters] = useState<ExportFilters>({});
  const [activeJobId, setActiveJobId] = useState<number | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [downloading, setDownloading] = useState(false);

  const defsQuery = useQuery({
    queryKey: ['definitions'],
    queryFn: () => api.listDefinitions(0, 100),
  });

  const definitions = defsQuery.data?.items ?? [];
  const selectedDef = definitions.find((d) => d.id === selectedDefId) ?? null;

  useEffect(() => {
    if (definitions.length === 0) return;
    if (selectedDefId === null || !definitions.some((d) => d.id === selectedDefId)) {
      const first = definitions[0];
      setSelectedDefId(first.id);
      setFilters(first.filters || {});
    }
  }, [definitions, selectedDefId]);

  useEffect(() => {
    if (selectedDef) {
      setFilters(selectedDef.filters || {});
    }
  }, [selectedDef?.id]);

  const startMutation = useMutation({
    mutationFn: () => {
      if (!selectedDef) {
        return Promise.reject(new Error('Please select an export definition'));
      }
      const overrides = buildOverridePayload(selectedDef.filters || {}, filters);
      return api.createExport({
        definitionId: selectedDef.id,
        filters: Object.keys(overrides).length > 0 ? overrides : undefined,
      });
    },
    onSuccess: (created) => {
      setErrorMsg(null);
      setActiveJobId(created.id);
      queryClient.invalidateQueries({ queryKey: ['exports'] });
    },
    onError: (err) => {
      setErrorMsg(formatErrorMessage(err));
    },
  });

  const jobQuery = useQuery({
    queryKey: ['export', activeJobId],
    queryFn: () => api.getExport(activeJobId!),
    enabled: activeJobId !== null,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return !status || status === 'QUEUED' || status === 'RUNNING' ? 1000 : false;
    },
  });

  const activeJob = jobQuery.data;

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    setErrorMsg(null);
    startMutation.mutate();
  };

  const handleDownload = async () => {
    if (!activeJob) return;
    setErrorMsg(null);
    setDownloading(true);
    try {
      await api.triggerDownload(activeJob.id);
    } catch (err) {
      setErrorMsg(formatErrorMessage(err));
    } finally {
      setDownloading(false);
    }
  };

  return (
    <div className="page">
      <div className="page-header">
        <div>
          <h1>Generate Export Now</h1>
          <p className="muted">
            Pick a definition, optionally override filters for this run, and track progress to READY.
          </p>
        </div>
      </div>

      {defsQuery.isLoading && <LoadingState message="Loading export definitions…" />}
      {defsQuery.isError && (
        <ErrorState
          message={formatErrorMessage(defsQuery.error)}
          onRetry={() => defsQuery.refetch()}
        />
      )}

      {!defsQuery.isLoading && !defsQuery.isError && definitions.length === 0 && (
        <EmptyState
          title="No export definitions available"
          description="Create an export definition first before running an export."
          action={
            <Link to="/definitions" className="btn btn-primary">
              Go to Definitions
            </Link>
          }
        />
      )}

      {!defsQuery.isLoading && !defsQuery.isError && definitions.length > 0 && (
        <div className="stack-lg">
          <form onSubmit={handleSubmit} className="card stack-lg">
            {errorMsg && (
              <div className="alert alert-error" role="alert">
                <span>{errorMsg}</span>
              </div>
            )}

            <label className="field">
              <span className="field-label">Export Definition</span>
              <select
                value={selectedDefId ?? ''}
                onChange={(e) => setSelectedDefId(Number(e.target.value))}
              >
                {definitions.map((def) => (
                  <option key={def.id} value={def.id}>
                    {def.name} ({def.columns.length} columns)
                  </option>
                ))}
              </select>
            </label>

            {selectedDef && (
              <div className="stack-sm">
                <span className="field-label">Columns Included</span>
                <div className="chip-row">
                  {selectedDef.columns.map((col) => (
                    <span key={col} className="chip chip-readonly">
                      {col}
                    </span>
                  ))}
                </div>
              </div>
            )}

            <div className="stack-sm">
              <div className="card-header">
                <span className="field-label">Filter Overrides (for this run)</span>
                {selectedDef && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-xs"
                    onClick={() => setFilters(selectedDef.filters || {})}
                  >
                    Reset to Definition Defaults
                  </button>
                )}
              </div>
              <FilterControls value={filters} onChange={setFilters} />
            </div>

            <div className="button-row">
              <button
                type="submit"
                className="btn btn-primary"
                disabled={startMutation.isPending}
              >
                {startMutation.isPending ? 'Starting Export…' : 'Start Export'}
              </button>
            </div>
          </form>

          {activeJobId !== null && (
            <section className="card stack-md" aria-live="polite">
              <div className="card-header">
                <h2>Export Job #{activeJobId}</h2>
                {activeJob && <StatusBadge status={activeJob.status} />}
              </div>

              {jobQuery.isLoading && <LoadingState message="Checking export job status…" />}
              {jobQuery.isError && (
                <ErrorState
                  message={formatErrorMessage(jobQuery.error)}
                  onRetry={() => jobQuery.refetch()}
                />
              )}

              {activeJob && (
                <div className="stack-md">
                  <div className="job-summary-grid">
                    <div>
                      <span className="stat-label">Row Count</span>
                      <div className="summary-val">{formatNumber(activeJob.rowCount)}</div>
                    </div>
                    <div>
                      <span className="stat-label">Compressed Size</span>
                      <div className="summary-val">{formatBytes(activeJob.fileSize)}</div>
                    </div>
                    <div>
                      <span className="stat-label">Created</span>
                      <div className="summary-val">{formatDateTime(activeJob.createdAt)}</div>
                    </div>
                    <div>
                      <span className="stat-label">Expires</span>
                      <div className="summary-val">{formatDateTime(activeJob.expiresAt)}</div>
                    </div>
                  </div>

                  {activeJob.status === 'FAILED' && (
                    <div className="alert alert-error" role="alert">
                      <span>Export failed: {activeJob.lastError || 'Unknown error'}</span>
                    </div>
                  )}

                  {activeJob.status === 'READY' && !isJobExpired(activeJob.status, activeJob.expiresAt) && (
                    <div className="button-row">
                      <button
                        type="button"
                        className="btn btn-primary"
                        disabled={downloading}
                        onClick={handleDownload}
                      >
                        {downloading ? 'Preparing Download…' : 'Download CSV'}
                      </button>
                      <Link to="/history" className="btn btn-secondary">
                        View in History
                      </Link>
                    </div>
                  )}
                </div>
              )}
            </section>
          )}
        </div>
      )}
    </div>
  );
}
