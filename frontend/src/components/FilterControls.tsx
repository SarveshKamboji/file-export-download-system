import type { ExportFilters, InvoiceStatus } from '../api/client';
import { INVOICE_STATUSES } from '../utils/format';

export function FilterControls({
  value,
  onChange,
  disabled = false,
}: {
  value: ExportFilters;
  onChange: (next: ExportFilters) => void;
  disabled?: boolean;
}) {
  const selectedStatuses = value.status ?? [];

  const toggleStatus = (status: InvoiceStatus) => {
    const exists = selectedStatuses.includes(status);
    const next = exists
      ? selectedStatuses.filter((s) => s !== status)
      : [...selectedStatuses, status];
    onChange({ ...value, status: next.length ? next : undefined });
  };

  return (
    <div className="filter-grid">
      <div className="field field-full">
        <span className="field-label">Invoice Status</span>
        <div className="chip-row" role="group" aria-label="Invoice status filter">
          {INVOICE_STATUSES.map((st) => {
            const active = selectedStatuses.includes(st);
            return (
              <button
                key={st}
                type="button"
                disabled={disabled}
                className={`chip ${active ? 'chip-active' : ''}`}
                onClick={() => toggleStatus(st)}
                aria-pressed={active}
              >
                {st}
              </button>
            );
          })}
        </div>
      </div>

      <label className="field">
        <span className="field-label">Issued From</span>
        <input
          type="date"
          disabled={disabled}
          value={value.issuedFrom ?? ''}
          onChange={(e) => onChange({ ...value, issuedFrom: e.target.value || undefined })}
        />
      </label>

      <label className="field">
        <span className="field-label">Issued To</span>
        <input
          type="date"
          disabled={disabled}
          value={value.issuedTo ?? ''}
          onChange={(e) => onChange({ ...value, issuedTo: e.target.value || undefined })}
        />
      </label>

      <label className="field">
        <span className="field-label">Amount Min</span>
        <input
          type="number"
          step="0.01"
          placeholder="0.00"
          disabled={disabled}
          value={value.amountMin ?? ''}
          onChange={(e) =>
            onChange({
              ...value,
              amountMin: e.target.value === '' ? undefined : Number(e.target.value),
            })
          }
        />
      </label>

      <label className="field">
        <span className="field-label">Amount Max</span>
        <input
          type="number"
          step="0.01"
          placeholder="100000.00"
          disabled={disabled}
          value={value.amountMax ?? ''}
          onChange={(e) =>
            onChange({
              ...value,
              amountMax: e.target.value === '' ? undefined : Number(e.target.value),
            })
          }
        />
      </label>
    </div>
  );
}
