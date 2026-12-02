import { useQuery } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { invoicesApi } from '../api/endpoints';
import { ConfidenceIndicator } from '../components/Badge';
import { Button } from '../components/Button';
import { EmptyState, ErrorBanner, Skeleton } from '../components/StateBlocks';
import { formatAge, formatCurrency } from '../utils/format';

export function ReviewQueuePage() {
  const navigate = useNavigate();

  const queueQuery = useQuery({
    queryKey: ['review-queue'],
    queryFn: () =>
      invoicesApi.list({
        page: 0,
        size: 50,
        status: 'NEEDS_REVIEW',
        sort: 'asc',
      }),
  });

  const err = queueQuery.error as ApiClientError | null;
  const items = queueQuery.data?.content ?? [];
  const nextInvoice = items[0];

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Review queue</h1>
          <p className="text-muted">Oldest invoices awaiting review appear first.</p>
        </div>
        {nextInvoice ? (
          <Button
            variant="primary"
            onClick={() => navigate(`/invoices/${nextInvoice.id}?queue=1`)}
          >
            Open next
          </Button>
        ) : null}
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void queueQuery.refetch()}
        />
      ) : null}

      <div className="card">
        {queueQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="44px" />
            <Skeleton height="44px" />
            <Skeleton height="44px" />
          </div>
        ) : items.length === 0 ? (
          <EmptyState
            title="All caught up"
            description="All caught up. Nothing needs review."
            actionLabel="View all invoices"
            onAction={() => navigate('/invoices')}
          />
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Vendor</th>
                  <th className="num">Total</th>
                  <th>Confidence</th>
                  <th className="num">Blocking issues</th>
                  <th>Uploaded by</th>
                  <th className="num">Age</th>
                </tr>
              </thead>
              <tbody>
                {items.map((inv) => (
                  <tr
                    key={inv.id}
                    className="clickable"
                    onClick={() => navigate(`/invoices/${inv.id}?queue=1`)}
                  >
                    <td>{inv.vendorName || inv.invoiceNumber || inv.id}</td>
                    <td className="num">{formatCurrency(inv.totalAmount, inv.currency)}</td>
                    <td>
                      <ConfidenceIndicator value={inv.overallConfidence} />
                    </td>
                    <td className="num">{inv.blockingIssuesCount}</td>
                    <td>{inv.uploadedByName}</td>
                    <td className="num">{formatAge(inv.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
