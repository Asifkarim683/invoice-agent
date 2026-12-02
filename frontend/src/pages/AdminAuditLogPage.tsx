import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { ApiClientError } from '../api/client';
import { adminApi } from '../api/endpoints';
import type { AuditActorType } from '../api/types';
import { Button } from '../components/Button';
import { SelectInput, TextInput } from '../components/Input';
import { EmptyState, ErrorBanner, Skeleton } from '../components/StateBlocks';
import { formatDate } from '../utils/format';

const PAGE_SIZE = 50;

export function AdminAuditLogPage() {
  const [page, setPage] = useState(0);
  const [actorType, setActorType] = useState<AuditActorType | ''>('');
  const [action, setAction] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');

  const auditQuery = useQuery({
    queryKey: ['admin-audit-log', { page, actorType, action, from, to }],
    queryFn: () =>
      adminApi.listAuditLog({
        page,
        size: PAGE_SIZE,
        actorType,
        action,
        from,
        to,
      }),
  });

  const clearFilters = () => {
    setPage(0);
    setActorType('');
    setAction('');
    setFrom('');
    setTo('');
  };

  const err = auditQuery.error as ApiClientError | null;
  const entries = auditQuery.data ?? [];

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Audit log</h1>
          <p className="text-muted">Security and workflow events recorded by users and agents.</p>
        </div>
      </div>

      <div className="card">
        <div className="filter-grid">
          <SelectInput
            label="Actor type"
            value={actorType}
            onChange={(e) => {
              setPage(0);
              setActorType(e.target.value as AuditActorType | '');
            }}
          >
            <option value="">All actors</option>
            <option value="USER">USER</option>
            <option value="AGENT">AGENT</option>
            <option value="SYSTEM">SYSTEM</option>
          </SelectInput>

          <TextInput
            label="Action"
            placeholder="e.g. INVOICE_APPROVED"
            value={action}
            onChange={(e) => {
              setPage(0);
              setAction(e.target.value);
            }}
          />

          <TextInput
            label="From date"
            type="date"
            value={from}
            onChange={(e) => {
              setPage(0);
              setFrom(e.target.value);
            }}
          />

          <TextInput
            label="To date"
            type="date"
            value={to}
            onChange={(e) => {
              setPage(0);
              setTo(e.target.value);
            }}
          />

          <div className="row">
            <Button variant="secondary" onClick={clearFilters}>
              Clear filters
            </Button>
          </div>
        </div>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void auditQuery.refetch()}
        />
      ) : null}

      <div className="card stack">
        {auditQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="40px" />
            <Skeleton height="40px" />
            <Skeleton height="40px" />
          </div>
        ) : entries.length === 0 ? (
          <EmptyState
            title="No matching audit events"
            description="No events match your filters."
            actionLabel="Clear filters"
            onAction={clearFilters}
          />
        ) : (
          <>
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Time</th>
                    <th>Actor</th>
                    <th>Action</th>
                    <th>Entity</th>
                    <th>Details</th>
                  </tr>
                </thead>
                <tbody>
                  {entries.map((entry) => (
                    <tr key={entry.id}>
                      <td>{formatDate(entry.createdAt)}</td>
                      <td>
                        {entry.actorType}
                        {entry.actorId ? ` (${entry.actorId.slice(0, 8)})` : ''}
                      </td>
                      <td className="mono">{entry.action}</td>
                      <td>
                        {entry.entityType ? `${entry.entityType}` : '--'}
                        {entry.entityId ? `:${entry.entityId.slice(0, 8)}` : ''}
                      </td>
                      <td className="text-muted">
                        {entry.details ? JSON.stringify(entry.details) : '--'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="pagination">
              <span className="text-muted">Page {page + 1}</span>
              <div className="row">
                <Button
                  variant="secondary"
                  disabled={page === 0}
                  onClick={() => setPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <Button
                  variant="secondary"
                  disabled={entries.length < PAGE_SIZE}
                  onClick={() => setPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
