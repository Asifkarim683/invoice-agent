import { useQuery } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { invoicesApi } from '../api/endpoints';
import { ConfidenceIndicator } from '../components/Badge';
import { Button } from '../components/Button';
import { ChevronRightIcon } from '../components/Icons';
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
  const blockedCount = items.filter((item) => item.blockingIssuesCount > 0).length;
  const readyCount = items.length - blockedCount;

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

      <div className="card stack">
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
          <>
            <div className="queue-summary-bar">
              <span className="text-muted">
                <strong>{items.length}</strong> awaiting review
              </span>
              <div className="row">
                <span className="badge badge-success">{readyCount} ready</span>
                <span className="badge badge-danger">{blockedCount} blocked</span>
              </div>
            </div>

            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Vendor</th>
                    <th className="num">Total</th>
                    <th>Confidence</th>
                    <th>Validation</th>
                    <th>Uploaded by</th>
                    <th className="num">Age</th>
                    <th>Action</th>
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
                      <td>
                        {inv.blockingIssuesCount > 0 ? (
                          <span className="badge badge-danger">
                            {inv.blockingIssuesCount} blocking
                          </span>
                        ) : (
                          <span className="badge badge-success">Ready</span>
                        )}
                      </td>
                      <td>{inv.uploadedByName}</td>
                      <td className="num">{formatAge(inv.createdAt)}</td>
                      <td>
                        <Button
                          variant="ghost"
                          onClick={(e) => {
                            e.stopPropagation();
                            navigate(`/invoices/${inv.id}?queue=1`);
                          }}
                        >
                          <span>Review</span>
                          <ChevronRightIcon size={14} />
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}
      </div>
    </div>
  );
}
