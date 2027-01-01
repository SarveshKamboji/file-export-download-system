export type Role = 'ADMIN' | 'VIEWER';

export type JobStatus = 'QUEUED' | 'RUNNING' | 'READY' | 'FAILED' | 'EXPIRED';

export type InvoiceStatus = 'DRAFT' | 'SENT' | 'PAID' | 'OVERDUE';

export interface FieldError {
  field: string;
  message: string;
}

export interface ApiErrorPayload {
  timestamp?: string;
  status: number;
  error?: string;
  code: string;
  message: string;
  path?: string;
  fieldErrors?: FieldError[];
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: FieldError[];

  constructor(status: number, code: string, message: string, fieldErrors: FieldError[] = []) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }
}

export interface AuthSession {
  token: string;
  expiresAt: string;
  username: string;
  role: Role;
}

export interface UserInfo {
  username: string;
  role: Role;
}

export interface ExportFilters {
  status?: InvoiceStatus[];
  issuedFrom?: string;
  issuedTo?: string;
  amountMin?: number;
  amountMax?: number;
}

export interface ExportDefinition {
  id: number;
  name: string;
  columns: string[];
  filters: ExportFilters;
  format: 'CSV';
  createdAt: string;
  updatedAt: string;
}

export interface CreateExportDefinitionRequest {
  name: string;
  columns: string[];
  filters: ExportFilters;
  format: 'CSV';
}

export interface PreviewRequest {
  columns?: string[];
  filters?: ExportFilters;
}

export interface PreviewResponse {
  columns: string[];
  rows: string[][];
}

export interface CreateExportRequest {
  definitionId: number;
  filters?: Record<string, unknown>;
}

export interface CreateExportResponse {
  id: number;
  status: JobStatus;
}

export interface ExportJob {
  id: number;
  definitionId: number;
  status: JobStatus;
  rowCount: number | null;
  fileSize: number | null;
  createdAt: string;
  finishedAt: string | null;
  expiresAt: string | null;
  lastError: string | null;
}

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

export interface DownloadUrlResponse {
  url: string;
  urlExpiresAt: string;
}

export interface AppUser {
  id: number;
  username: string;
  role: Role;
  createdAt: string;
}

export interface CreateUserRequest {
  username: string;
  password: string;
  role: Role;
}

const STORAGE_KEY = 'growfin.export.auth';
const API_BASE = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/$/, '');

let onUnauthorizedHandler: (() => void) | null = null;

export function setOnUnauthorized(handler: (() => void) | null): void {
  onUnauthorizedHandler = handler;
}

export function getStoredSession(): AuthSession | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as AuthSession;
    if (!parsed?.token || !parsed?.username || !parsed?.role) return null;
    if (parsed.expiresAt && new Date(parsed.expiresAt).getTime() <= Date.now()) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function saveStoredSession(session: AuthSession): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
}

export function clearStoredSession(): void {
  localStorage.removeItem(STORAGE_KEY);
}

async function request<T>(
  path: string,
  options: RequestInit & { skipAuth?: boolean } = {},
): Promise<T> {
  const headers = new Headers(options.headers);
  if (!options.skipAuth) {
    const session = getStoredSession();
    if (session?.token) {
      headers.set('Authorization', `Bearer ${session.token}`);
    }
  }
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }

  const response = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers,
  });

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  let json: unknown = null;
  if (text) {
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
  }

  if (!response.ok) {
    const payload = json as Partial<ApiErrorPayload> | null;
    if (response.status === 401 && !options.skipAuth) {
      clearStoredSession();
      onUnauthorizedHandler?.();
    }
    throw new ApiError(
      response.status,
      payload?.code || `HTTP_${response.status}`,
      payload?.message || response.statusText || 'Request failed',
      payload?.fieldErrors || [],
    );
  }

  return json as T;
}

export const api = {
  login(username: string, password: string): Promise<AuthSession> {
    return request<AuthSession>('/api/auth/login', {
      method: 'POST',
      skipAuth: true,
      body: JSON.stringify({ username, password }),
    });
  },

  me(): Promise<UserInfo> {
    return request<UserInfo>('/api/auth/me');
  },

  listDefinitions(page = 0, size = 50): Promise<Page<ExportDefinition>> {
    return request<Page<ExportDefinition>>(`/api/export-definitions?page=${page}&size=${size}`);
  },

  getDefinition(id: number): Promise<ExportDefinition> {
    return request<ExportDefinition>(`/api/export-definitions/${id}`);
  },

  createDefinition(body: CreateExportDefinitionRequest): Promise<ExportDefinition> {
    return request<ExportDefinition>('/api/export-definitions', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  },

  updateDefinition(id: number, body: CreateExportDefinitionRequest): Promise<ExportDefinition> {
    return request<ExportDefinition>(`/api/export-definitions/${id}`, {
      method: 'PUT',
      body: JSON.stringify(body),
    });
  },

  deleteDefinition(id: number): Promise<void> {
    return request<void>(`/api/export-definitions/${id}`, {
      method: 'DELETE',
    });
  },

  previewDefinition(id: number, body?: PreviewRequest): Promise<PreviewResponse> {
    return request<PreviewResponse>(`/api/export-definitions/${id}/preview`, {
      method: 'POST',
      body: JSON.stringify(body ?? {}),
    });
  },

  createExport(body: CreateExportRequest): Promise<CreateExportResponse> {
    return request<CreateExportResponse>('/api/exports', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  },

  listExports(params: {
    status?: JobStatus | '';
    from?: string;
    to?: string;
    page?: number;
    size?: number;
  }): Promise<Page<ExportJob>> {
    const query = new URLSearchParams();
    if (params.status) query.set('status', params.status);
    if (params.from) query.set('from', params.from);
    if (params.to) query.set('to', params.to);
    query.set('page', String(params.page ?? 0));
    query.set('size', String(params.size ?? 20));
    return request<Page<ExportJob>>(`/api/exports?${query.toString()}`);
  },

  getExport(id: number): Promise<ExportJob> {
    return request<ExportJob>(`/api/exports/${id}`);
  },

  getDownloadUrl(id: number): Promise<DownloadUrlResponse> {
    return request<DownloadUrlResponse>(`/api/exports/${id}/download-url`);
  },

  async triggerDownload(id: number): Promise<void> {
    const { url } = await api.getDownloadUrl(id);
    if (url.startsWith('http://') || url.startsWith('https://')) {
      const link = document.createElement('a');
      link.href = url;
      link.rel = 'noopener noreferrer';
      document.body.appendChild(link);
      link.click();
      link.remove();
      return;
    }

    // Fallback for local storage mode where presign returns a file:// URI
    const session = getStoredSession();
    const res = await fetch(`${API_BASE}/api/exports/${id}/download`, {
      headers: session?.token ? { Authorization: `Bearer ${session.token}` } : {},
    });
    if (!res.ok) {
      throw new ApiError(res.status, `HTTP_${res.status}`, 'Download failed');
    }
    const blob = await res.blob();
    const blobUrl = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = blobUrl;
    link.download = `export-${id}.csv.gz`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(blobUrl);
  },

  listUsers(): Promise<AppUser[]> {
    return request<AppUser[]>('/api/users');
  },

  createUser(body: CreateUserRequest): Promise<AppUser> {
    return request<AppUser>('/api/users', {
      method: 'POST',
      body: JSON.stringify(body),
    });
  },

  deleteUser(username: string): Promise<void> {
    return request<void>(`/api/users/${encodeURIComponent(username)}`, {
      method: 'DELETE',
    });
  },
};
