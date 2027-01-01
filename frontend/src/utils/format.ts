import { ApiError, type ExportFilters, type InvoiceStatus } from '../api/client';

export interface ColumnOption {
  key: string;
  label: string;
}

export const ALL_COLUMNS: ColumnOption[] = [
  { key: 'id', label: 'ID' },
  { key: 'invoiceNo', label: 'Invoice No' },
  { key: 'customerName', label: 'Customer Name' },
  { key: 'amount', label: 'Amount' },
  { key: 'currency', label: 'Currency' },
  { key: 'status', label: 'Status' },
  { key: 'issuedOn', label: 'Issued On' },
  { key: 'dueOn', label: 'Due On' },
];

export const INVOICE_STATUSES: InvoiceStatus[] = ['DRAFT', 'SENT', 'PAID', 'OVERDUE'];

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes == null) return '—';
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB'];
  let val = bytes / 1024;
  let idx = 0;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val.toFixed(val >= 100 ? 0 : 1)} ${units[idx]}`;
}

export function formatNumber(n: number | null | undefined): string {
  if (n == null) return '—';
  return n.toLocaleString();
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return date.toLocaleString(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
}

export function isJobExpired(status: string, expiresAt: string | null): boolean {
  if (status === 'EXPIRED') return true;
  if (!expiresAt) return false;
  return new Date(expiresAt).getTime() <= Date.now();
}

export function formatErrorMessage(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.fieldErrors.length > 0) {
      return `${err.message} (${err.fieldErrors.map((f) => `${f.field}: ${f.message}`).join(', ')})`;
    }
    return err.message;
  }
  if (err instanceof Error) return err.message;
  return 'Unexpected error occurred';
}

export function cleanFilters(filters: ExportFilters): ExportFilters {
  const out: ExportFilters = {};
  if (filters.status && filters.status.length > 0) out.status = filters.status;
  if (filters.issuedFrom) out.issuedFrom = filters.issuedFrom;
  if (filters.issuedTo) out.issuedTo = filters.issuedTo;
  if (filters.amountMin !== undefined && !Number.isNaN(filters.amountMin)) {
    out.amountMin = filters.amountMin;
  }
  if (filters.amountMax !== undefined && !Number.isNaN(filters.amountMax)) {
    out.amountMax = filters.amountMax;
  }
  return out;
}

export function buildOverridePayload(
  base: ExportFilters,
  draft: ExportFilters,
): Record<string, unknown> {
  const payload: Record<string, unknown> = {};
  const cleanedDraft = cleanFilters(draft);

  if (cleanedDraft.status) payload.status = cleanedDraft.status;
  else if (base.status?.length) payload.status = null;

  if (cleanedDraft.issuedFrom) payload.issuedFrom = cleanedDraft.issuedFrom;
  else if (base.issuedFrom) payload.issuedFrom = null;

  if (cleanedDraft.issuedTo) payload.issuedTo = cleanedDraft.issuedTo;
  else if (base.issuedTo) payload.issuedTo = null;

  if (cleanedDraft.amountMin !== undefined) payload.amountMin = cleanedDraft.amountMin;
  else if (base.amountMin !== undefined) payload.amountMin = null;

  if (cleanedDraft.amountMax !== undefined) payload.amountMax = cleanedDraft.amountMax;
  else if (base.amountMax !== undefined) payload.amountMax = null;

  return payload;
}
