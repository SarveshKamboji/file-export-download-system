import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  api,
  type ExportDefinition,
  type ExportFilters,
  type PreviewResponse,
} from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { FilterControls } from '../components/FilterControls';
import { EmptyState, ErrorState, LoadingState } from '../components/StateNotice';
import { ALL_COLUMNS, cleanFilters, formatDateTime, formatErrorMessage } from '../utils/format';

const DEFAULT_COLUMNS = ['invoiceNo', 'customerName', 'amount', 'status', 'issuedOn'];

export function DefinitionsPage() {
  const { isAdmin } = useAuth();
  const queryClient = useQueryClient();

  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [isCreatingNew, setIsCreatingNew] = useState(false);
  const [name, setName] = useState('');
  const [columns, setColumns] = useState<string[]>(DEFAULT_COLUMNS);
  const [filters, setFilters] = useState<ExportFilters>({});
  const [preview, setPreview] = useState<PreviewResponse | null>(null);
  const [feedback, setFeedback] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  const defsQuery = useQuery({
    queryKey: ['definitions'],
    queryFn: () => api.listDefinitions(0, 100),
  });

  const definitions = defsQuery.data?.items ?? [];

  useEffect(() => {
    if (isCreatingNew) return;
    if (definitions.length > 0 && selectedId === null) {
      loadIntoForm(definitions[0]);
    }
  }, [definitions, selectedId, isCreatingNew]);

  function loadIntoForm(def: ExportDefinition) {
    setIsCreatingNew(false);
    setSelectedId(def.id);
    setName(def.name);
    setColumns(def.columns);
    setFilters(def.filters || {});
    setPreview(null);
    setFeedback(null);
  }

  function startNew() {
    setIsCreatingNew(true);
    setSelectedId(null);
    setName('');
    setColumns(DEFAULT_COLUMNS);
    setFilters({});
    setPreview(null);
    setFeedback(null);
  }

  const saveMutation = useMutation({
    mutationFn: async () => {
      const payload = {
        name: name.trim(),
        columns,
        filters: cleanFilters(filters),
        format: 'CSV' as const,
      };
      if (isCreatingNew || selectedId === null) {
        return api.createDefinition(payload);
      }
      return api.updateDefinition(selectedId, payload);
    },
    onSuccess: (saved) => {
      queryClient.invalidateQueries({ queryKey: ['definitions'] });
      loadIntoForm(saved);
      setFeedback({ type: 'success', text: `Saved definition "${saved.name}".` });
    },
    onError: (err) => {
      setFeedback({ type: 'error', text: formatErrorMessage(err) });
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (id: number) => api.deleteDefinition(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['definitions'] });
      setSelectedId(null);
      setIsCreatingNew(false);
      setPreview(null);
      setFeedback({ type: 'success', text: 'Definition deleted.' });
    },
    onError: (err) => {
      setFeedback({ type: 'error', text: formatErrorMessage(err) });
    },
  });

  const previewMutation = useMutation({
    mutationFn: () => {
      if (selectedId === null) {
        return Promise.reject(new Error('Save or select a definition before previewing.'));
      }
      return api.previewDefinition(selectedId, {
        columns,
        filters: cleanFilters(filters),
      });
    },
    onSuccess: (res) => {
      setPreview(res);
      setFeedback(null);
    },
    onError: (err) => {
      setFeedback({ type: 'error', text: formatErrorMessage(err) });
    },
  });

  const toggleColumn = (key: string) => {
    if (!isAdmin && selectedId === null) return;
    setColumns((prev) => {
      if (prev.includes(key)) {
        return prev.length > 1 ? prev.filter((c) => c !== key) : prev;
      }
      return [...prev, key];
    });
  };

  const moveColumn = (index: number, direction: -1 | 1) => {
    const target = index + direction;
    if (target < 0 || target >= columns.length) return;
    setColumns((prev) => {
      const next = [...prev];
      const [item] = next.splice(index, 1);
      next.splice(target, 0, item);
      return next;
    });
  };

  const handleSave = (e: FormEvent) => {
    e.preventDefault();
    setFeedback(null);
    saveMutation.mutate();
  };

  return (
    <div className="page">
      <div className="page-header">
        <div>
          <h1>Export Definitions</h1>
          <p className="muted">
            Choose and order columns, set invoice filters, and preview the first 10 rows.
          </p>
        </div>
        {isAdmin && (
          <button type="button" className="btn btn-primary" onClick={startNew}>
            + New Definition
          </button>
        )}
      </div>

      {!isAdmin && (
        <div className="alert alert-info">
          <span>
            Viewer mode: you can inspect, preview, and run exports from shared definitions. Only
            admins can create, edit, or delete definitions.
          </span>
        </div>
      )}

      {defsQuery.isLoading && <LoadingState message="Loading export definitions…" />}
      {defsQuery.isError && (
        <ErrorState
          message={formatErrorMessage(defsQuery.error)}
          onRetry={() => defsQuery.refetch()}
        />
      )}

      {!defsQuery.isLoading && !defsQuery.isError && (
        <div className="split-layout">
          <aside className="card def-list-card">
            <div className="card-header">
              <h2>Saved ({definitions.length})</h2>
            </div>

            {definitions.length === 0 ? (
              <EmptyState
                title="No definitions yet"
                description={
                  isAdmin
                    ? 'Create your first export definition using the editor.'
                    : 'Ask an admin to create an export definition.'
                }
              />
            ) : (
              <ul className="def-list">
                {definitions.map((def) => {
                  const active = !isCreatingNew && selectedId === def.id;
                  return (
                    <li key={def.id}>
                      <button
                        type="button"
                        className={`def-item ${active ? 'def-item-active' : ''}`}
                        onClick={() => loadIntoForm(def)}
                      >
                        <div className="def-item-title">{def.name}</div>
                        <div className="def-item-meta">
                          {def.columns.length} cols · Updated {formatDateTime(def.updatedAt)}
                        </div>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </aside>

          <section className="card editor-card">
            {definitions.length === 0 && !isCreatingNew ? (
              <EmptyState
                title="Select or create a definition"
                description="Your export configuration and 10-row preview will appear here."
                action={
                  isAdmin ? (
                    <button type="button" className="btn btn-primary" onClick={startNew}>
                      + New Definition
                    </button>
                  ) : undefined
                }
              />
            ) : (
              <form onSubmit={handleSave} className="stack-lg">
                <div className="card-header">
                  <h2>{isCreatingNew ? 'New Export Definition' : `Edit: ${name || `#${selectedId}`}`}</h2>
                  {!isCreatingNew && selectedId !== null && (
                    <Link to={`/generate?definitionId=${selectedId}`} className="btn btn-secondary btn-sm">
                      Run Export →
                    </Link>
                  )}
                </div>

                {feedback && (
                  <div
                    className={`alert ${feedback.type === 'error' ? 'alert-error' : 'alert-success'}`}
                    role={feedback.type === 'error' ? 'alert' : 'status'}
                  >
                    <span>{feedback.text}</span>
                  </div>
                )}

                <label className="field">
                  <span className="field-label">Definition Name</span>
                  <input
                    type="text"
                    required
                    maxLength={100}
                    disabled={!isAdmin}
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    placeholder="e.g. Overdue Q1 Invoices"
                  />
                </label>

                <div className="stack-sm">
                  <span className="field-label">Available Columns</span>
                  <div className="chip-row">
                    {ALL_COLUMNS.map((col) => {
                      const active = columns.includes(col.key);
                      return (
                        <button
                          key={col.key}
                          type="button"
                          disabled={!isAdmin}
                          className={`chip ${active ? 'chip-active' : ''}`}
                          onClick={() => toggleColumn(col.key)}
                          aria-pressed={active}
                        >
                          {col.label}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="stack-sm">
                  <span className="field-label">Selected Column Order ({columns.length})</span>
                  <ol className="order-list">
                    {columns.map((colKey, idx) => {
                      const label = ALL_COLUMNS.find((c) => c.key === colKey)?.label ?? colKey;
                      return (
                        <li key={colKey} className="order-item">
                          <span>
                            {idx + 1}. {label} <code className="muted-sm">({colKey})</code>
                          </span>
                          {isAdmin && (
                            <div className="order-actions">
                              <button
                                type="button"
                                className="btn btn-secondary btn-xs"
                                disabled={idx === 0}
                                onClick={() => moveColumn(idx, -1)}
                                aria-label={`Move ${colKey} up`}
                              >
                                Up
                              </button>
                              <button
                                type="button"
                                className="btn btn-secondary btn-xs"
                                disabled={idx === columns.length - 1}
                                onClick={() => moveColumn(idx, 1)}
                                aria-label={`Move ${colKey} down`}
                              >
                                Down
                              </button>
                            </div>
                          )}
                        </li>
                      );
                    })}
                  </ol>
                </div>

                <div className="stack-sm">
                  <span className="field-label">Filters (optional)</span>
                  <FilterControls value={filters} onChange={setFilters} disabled={!isAdmin && selectedId === null} />
                </div>

                <div className="button-row">
                  {isAdmin && (
                    <button
                      type="submit"
                      className="btn btn-primary"
                      disabled={saveMutation.isPending}
                    >
                      {saveMutation.isPending
                        ? 'Saving…'
                        : isCreatingNew
                          ? 'Create Definition'
                          : 'Save Changes'}
                    </button>
                  )}

                  {!isCreatingNew && selectedId !== null && (
                    <button
                      type="button"
                      className="btn btn-secondary"
                      disabled={previewMutation.isPending}
                      onClick={() => previewMutation.mutate()}
                    >
                      {previewMutation.isPending ? 'Loading Preview…' : 'Preview (10 rows)'}
                    </button>
                  )}

                  {isAdmin && !isCreatingNew && selectedId !== null && (
                    <button
                      type="button"
                      className="btn btn-danger"
                      disabled={deleteMutation.isPending}
                      onClick={() => {
                        if (window.confirm(`Delete definition "${name}"?`)) {
                          deleteMutation.mutate(selectedId);
                        }
                      }}
                    >
                      {deleteMutation.isPending ? 'Deleting…' : 'Delete'}
                    </button>
                  )}
                </div>
              </form>
            )}

            {preview && (
              <div className="preview-block">
                <h3>10-Row Preview ({preview.rows.length} rows)</h3>
                {preview.rows.length === 0 ? (
                  <EmptyState
                    title="No matching invoices"
                    description="Adjust the filters and preview again."
                  />
                ) : (
                  <div className="table-wrap">
                    <table className="data-table">
                      <thead>
                        <tr>
                          {preview.columns.map((col) => (
                            <th key={col}>{col}</th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {preview.rows.map((row, rIdx) => (
                          <tr key={rIdx}>
                            {row.map((cell, cIdx) => (
                              <td key={cIdx} data-label={preview.columns[cIdx]}>
                                {cell ?? ''}
                              </td>
                            ))}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
