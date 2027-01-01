import type { JobStatus } from '../api/client';

export function StatusBadge({ status }: { status: JobStatus }) {
  return <span className={`badge badge-${status.toLowerCase()}`}>{status}</span>;
}
