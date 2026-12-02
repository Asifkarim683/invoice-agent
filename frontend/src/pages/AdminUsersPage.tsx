import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { ApiClientError } from '../api/client';
import { adminApi } from '../api/endpoints';
import type { UserDto, UserRole } from '../api/types';
import { Button } from '../components/Button';
import { Modal } from '../components/Modal';
import { ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { formatDate } from '../utils/format';

interface PendingChange {
  user: UserDto;
  role?: UserRole;
  isActive?: boolean;
  summary: string;
}

export function AdminUsersPage() {
  const { user: currentUser } = useAuth();
  const queryClient = useQueryClient();
  const { showToast } = useToast();

  const [pending, setPending] = useState<PendingChange | null>(null);
  const [saving, setSaving] = useState(false);

  const usersQuery = useQuery({
    queryKey: ['admin-users'],
    queryFn: () => adminApi.listUsers(0, 100),
  });

  const handleConfirmChange = async () => {
    if (!pending) return;
    setSaving(true);
    try {
      await adminApi.updateUser(pending.user.id, {
        role: pending.role,
        isActive: pending.isActive,
      });
      setPending(null);
      await queryClient.invalidateQueries({ queryKey: ['admin-users'] });
      showToast('success', 'User updated.');
    } catch (err) {
      setPending(null);
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setSaving(false);
    }
  };

  const err = usersQuery.error as ApiClientError | null;
  const users = usersQuery.data ?? [];

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Users</h1>
          <p className="text-muted">Manage user roles and account access.</p>
        </div>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void usersQuery.refetch()}
        />
      ) : null}

      <div className="card">
        {usersQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="44px" />
            <Skeleton height="44px" />
            <Skeleton height="44px" />
          </div>
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Email</th>
                  <th>Role</th>
                  <th>Status</th>
                  <th>Created</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {users.map((row) => {
                  const isSelf = row.id === currentUser?.id;
                  const selfTooltip = isSelf
                    ? 'You cannot change your own role or active status.'
                    : undefined;
                  return (
                    <tr key={row.id}>
                      <td>{row.fullName}</td>
                      <td className="cell-email">{row.email}</td>
                      <td>
                        <select
                          aria-label={`Role for ${row.email}`}
                          className="select select-compact"
                          disabled={isSelf}
                          title={selfTooltip}
                          value={row.role}
                          onChange={(e) => {
                            const nextRole = e.target.value as UserRole;
                            if (nextRole !== row.role) {
                              setPending({
                                user: row,
                                role: nextRole,
                                summary: `Change ${row.fullName}'s role from ${row.role} to ${nextRole}?`,
                              });
                            }
                          }}
                        >
                          <option value="USER">USER</option>
                          <option value="REVIEWER">REVIEWER</option>
                          <option value="ADMIN">ADMIN</option>
                        </select>
                      </td>
                      <td>
                        <span className={`badge ${row.isActive ? 'badge-success' : 'badge-danger'}`}>
                          {row.isActive ? 'Active' : 'Inactive'}
                        </span>
                      </td>
                      <td>{formatDate(row.createdAt)}</td>
                      <td>
                        <Button
                          variant={row.isActive ? 'danger' : 'secondary'}
                          disabled={isSelf}
                          tooltip={selfTooltip}
                          onClick={() =>
                            setPending({
                              user: row,
                              isActive: !row.isActive,
                              summary: row.isActive
                                ? `Deactivate ${row.fullName}? Active sessions will be revoked.`
                                : `Reactivate ${row.fullName}?`,
                            })
                          }
                        >
                          {row.isActive ? 'Deactivate' : 'Activate'}
                        </Button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <Modal
        open={Boolean(pending)}
        title="Confirm user change"
        onClose={() => setPending(null)}
        onConfirm={() => void handleConfirmChange()}
        confirmLabel="Confirm"
        confirmVariant={pending?.isActive === false ? 'danger' : 'primary'}
        confirmLoading={saving}
      >
        <p>{pending?.summary}</p>
      </Modal>
    </div>
  );
}
