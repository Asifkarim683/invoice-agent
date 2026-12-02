import { useQuery } from '@tanstack/react-query';
import { Link, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { invoicesApi } from '../api/endpoints';
import { StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import { EmptyState, ErrorBanner, Skeleton } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { formatCurrency, formatDate } from '../utils/format';

export function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const isReviewerOrAdmin = user?.role === 'REVIEWER' || user?.role === 'ADMIN';

  const recentQuery = useQuery({
    queryKey: ['dashboard-recent-invoices'],
    queryFn: () => invoicesApi.list({ page: 0, size: 5 }),
  });

  const reviewQuery = useQuery({
    queryKey: ['dashboard-review-count'],
    queryFn: () => invoicesApi.list({ page: 0, size: 1, status: 'NEEDS_REVIEW' }),
    enabled: isReviewerOrAdmin,
  });

  const err = recentQuery.error as ApiClientError | null;

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Dashboard</h1>
          <p className="text-muted">Overview of your recent invoice activity.</p>
        </div>
        <div className="row">
          <Button variant="primary" onClick={() => navigate('/upload')}>
            Upload invoices
          </Button>
          {isReviewerOrAdmin ? (
            <Button variant="secondary" onClick={() => navigate('/review')}>
              Open review queue
            </Button>
          ) : null}
        </div>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void recentQuery.refetch()}
        />
      ) : null}

      <div className="filter-grid">
        <div className="card">
          <div className="text-small text-muted">Total invoices</div>
          <div className="h1" style={{ marginTop: 'var(--space-2)' }}>
            {recentQuery.isLoading ? '--' : (recentQuery.data?.totalElements ?? '--')}
          </div>
        </div>
        {isReviewerOrAdmin ? (
          <div className="card">
            <div className="text-small text-muted">Awaiting review</div>
            <div className="h1" style={{ marginTop: 'var(--space-2)' }}>
              {reviewQuery.isLoading ? '--' : (reviewQuery.data?.totalElements ?? '--')}
            </div>
          </div>
        ) : null}
      </div>

      <div className="card stack">
        <div className="page-header">
          <h2 className="h2">Recent invoices</h2>
          <Link to="/invoices">View all</Link>
        </div>

        {recentQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="40px" />
            <Skeleton height="40px" />
            <Skeleton height="40px" />
          </div>
        ) : recentQuery.data && recentQuery.data.content.length === 0 ? (
          <EmptyState
            title="No invoices yet"
            description="Upload your first PDF, PNG, or JPG invoice to start processing."
            actionLabel="Upload invoices"
            onAction={() => navigate('/upload')}
          />
        ) : recentQuery.data ? (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Vendor</th>
                  <th>Invoice number</th>
                  <th>Date</th>
                  <th className="num">Total</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {recentQuery.data.content.map((inv) => (
                  <tr
                    key={inv.id}
                    className="clickable"
                    onClick={() => navigate(`/invoices/${inv.id}`)}
                  >
                    <td>{inv.vendorName || '--'}</td>
                    <td className="mono">{inv.invoiceNumber || '--'}</td>
                    <td>{formatDate(inv.invoiceDate)}</td>
                    <td className="num">{formatCurrency(inv.totalAmount, inv.currency)}</td>
                    <td>
                      <StatusBadge status={inv.status} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : null}
      </div>
    </div>
  );
}
