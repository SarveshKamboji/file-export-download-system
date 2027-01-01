import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, type Role } from '../api/client';
import { useAuth } from '../auth/AuthContext';
import { EmptyState, ErrorState, LoadingState } from '../components/StateNotice';
import { formatDateTime, formatErrorMessage } from '../utils/format';

export function UsersPage() {
  const { session } = useAuth();
  const queryClient = useQueryClient();

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState<Role>('VIEWER');
  const [feedback, setFeedback] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  const usersQuery = useQuery({
    queryKey: ['users'],
    queryFn: () => api.listUsers(),
  });

  const createMutation = useMutation({
    mutationFn: () => api.createUser({ username: username.trim(), password, role }),
    onSuccess: (created) => {
      queryClient.invalidateQueries({ queryKey: ['users'] });
      setUsername('');
      setPassword('');
      setRole('VIEWER');
      setFeedback({ type: 'success', text: `Created user "${created.username}" (${created.role}).` });
    },
    onError: (err) => {
      setFeedback({ type: 'error', text: formatErrorMessage(err) });
    },
  });

  const deleteMutation = useMutation({
    mutationFn: (targetUsername: string) => api.deleteUser(targetUsername),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['users'] });
      setFeedback({ type: 'success', text: 'User deleted.' });
    },
    onError: (err) => {
      setFeedback({ type: 'error', text: formatErrorMessage(err) });
    },
  });

  const handleCreate = (e: FormEvent) => {
    e.preventDefault();
    setFeedback(null);
    createMutation.mutate();
  };

  const users = usersQuery.data ?? [];

  return (
    <div className="page">
      <div className="page-header">
        <div>
          <h1>User Management</h1>
          <p className="muted">
            Create and manage ADMIN and VIEWER accounts.
          </p>
        </div>
      </div>

      {feedback && (
        <div
          className={`alert ${feedback.type === 'error' ? 'alert-error' : 'alert-success'}`}
          role={feedback.type === 'error' ? 'alert' : 'status'}
        >
          <span>{feedback.text}</span>
        </div>
      )}

      <div className="split-layout">
        <form onSubmit={handleCreate} className="card stack-md">
          <h2>Create User</h2>

          <label className="field">
            <span className="field-label">Username</span>
            <input
              type="text"
              required
              minLength={3}
              maxLength={64}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="e.g. ops-viewer"
            />
          </label>

          <label className="field">
            <span className="field-label">Password</span>
            <input
              type="password"
              required
              minLength={6}
              maxLength={100}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="At least 6 characters"
            />
          </label>

          <label className="field">
            <span className="field-label">Role</span>
            <select value={role} onChange={(e) => setRole(e.target.value as Role)}>
              <option value="VIEWER">VIEWER (preview &amp; run exports)</option>
              <option value="ADMIN">ADMIN (full access)</option>
            </select>
          </label>

          <button type="submit" className="btn btn-primary" disabled={createMutation.isPending}>
            {createMutation.isPending ? 'Creating…' : 'Create User'}
          </button>
        </form>

        <section className="card">
          <h2>Accounts ({users.length})</h2>
          {usersQuery.isLoading && <LoadingState message="Loading users…" />}
          {usersQuery.isError && (
            <ErrorState
              message={formatErrorMessage(usersQuery.error)}
              onRetry={() => usersQuery.refetch()}
            />
          )}
          {!usersQuery.isLoading && !usersQuery.isError && users.length === 0 && (
            <EmptyState title="No users found" description="Create a user account on the left." />
          )}
          {!usersQuery.isLoading && !usersQuery.isError && users.length > 0 && (
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Username</th>
                    <th>Role</th>
                    <th>Created</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {users.map((u) => {
                    const isSelf = u.username === session?.username;
                    return (
                      <tr key={u.id}>
                        <td data-label="Username">{u.username}</td>
                        <td data-label="Role">
                          <span className={`role-tag ${u.role === 'ADMIN' ? 'role-admin' : 'role-viewer'}`}>
                            {u.role}
                          </span>
                        </td>
                        <td data-label="Created">{formatDateTime(u.createdAt)}</td>
                        <td data-label="Action">
                          <button
                            type="button"
                            className="btn btn-danger btn-sm"
                            disabled={isSelf || deleteMutation.isPending}
                            title={isSelf ? 'Cannot delete your own account' : undefined}
                            onClick={() => {
                              if (window.confirm(`Delete user "${u.username}"?`)) {
                                deleteMutation.mutate(u.username);
                              }
                            }}
                          >
                            {isSelf ? 'Current' : 'Delete'}
                          </button>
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
    </div>
  );
}
