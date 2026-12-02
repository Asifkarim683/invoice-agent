import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { ApiClientError } from '../api/client';
import { dashboardApi, invoicesApi } from '../api/endpoints';
import { StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import {
  CheckCircleIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ClockIcon,
  DollarIcon,
  InvoicesIcon,
  ReviewIcon,
  UploadCloudIcon,
} from '../components/Icons';
import { TextInput } from '../components/Input';
import { EmptyState, ErrorBanner, Skeleton } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { monthDateRange, shiftYearMonth } from '../utils/download';
import { formatCurrency, formatDate } from '../utils/format';

function currentYearMonth(): string {
  const now = new Date();
  const y = now.getUTCFullYear();
  const m = String(now.getUTCMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [month, setMonth] = useState(currentYearMonth);

  const isReviewerOrAdmin = user?.role === 'REVIEWER' || user?.role === 'ADMIN';

  const summaryQuery = useQuery({
    queryKey: ['dashboard-summary', month],
    queryFn: () => dashboardApi.summary(month),
  });

  const recentQuery = useQuery({
    queryKey: ['dashboard-recent-invoices'],
    queryFn: () => invoicesApi.list({ page: 0, size: 5 }),
  });

  const err = (summaryQuery.error || recentQuery.error) as ApiClientError | null;
  const summary = summaryQuery.data;
  const hasAnyInvoices =
    (recentQuery.data?.totalElements ?? 0) > 0 ||
    (summary?.invoicesProcessed ?? 0) > 0 ||
    (summary?.awaitingReview ?? 0) > 0;
  const latestInvoiceMonth = (() => {
    const items = recentQuery.data?.content ?? [];
    for (const item of items) {
      const dateStr = item.invoiceDate || item.createdAt;
      if (dateStr && /^\d{4}-\d{2}/.test(dateStr)) {
        return dateStr.slice(0, 7);
      }
    }
    return null;
  })();

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Dashboard</h1>
          <p className="text-muted">Monthly spend, review workload, and vendor trends.</p>
        </div>
        <div className="row">
          <div className="month-stepper">
            <Button
              variant="secondary"
              aria-label="Previous month"
              title="Previous month"
              onClick={() => setMonth((prev) => shiftYearMonth(prev, -1))}
            >
              <ChevronLeftIcon size={16} />
            </Button>
            <TextInput
              label="Month"
              type="month"
              value={month}
              onChange={(e) => {
                if (e.target.value) setMonth(e.target.value);
              }}
            />
            <Button
              variant="secondary"
              aria-label="Next month"
              title="Next month"
              onClick={() => setMonth((prev) => shiftYearMonth(prev, 1))}
            >
              <ChevronRightIcon size={16} />
            </Button>
          </div>
          <Button variant="primary" onClick={() => navigate('/upload')}>
            <UploadCloudIcon size={16} />
            <span>Upload invoices</span>
          </Button>
          {isReviewerOrAdmin ? (
            <Button variant="secondary" onClick={() => navigate('/review')}>
              <ReviewIcon size={16} />
              <span>Open review queue</span>
            </Button>
          ) : null}
        </div>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => {
            void summaryQuery.refetch();
            void recentQuery.refetch();
          }}
        />
      ) : null}

      {!summaryQuery.isLoading &&
      !recentQuery.isLoading &&
      !err &&
      summary &&
      summary.invoicesProcessed === 0 &&
      latestInvoiceMonth &&
      latestInvoiceMonth !== month ? (
        <div className="banner banner-info" role="status">
          <span>
            No processed invoices are dated in {month}. Your latest invoice is from{' '}
            {latestInvoiceMonth}.
          </span>
          <Button variant="secondary" onClick={() => setMonth(latestInvoiceMonth)}>
            Jump to {latestInvoiceMonth}
          </Button>
        </div>
      ) : null}

      {summaryQuery.isLoading ? (
        <div className="stat-grid">
          <div className="card"><Skeleton height="72px" /></div>
          <div className="card"><Skeleton height="72px" /></div>
          <div className="card"><Skeleton height="72px" /></div>
          <div className="card"><Skeleton height="72px" /></div>
        </div>
      ) : (
        <div className="stat-grid">
          <button
            type="button"
            className="card stat-card stat-card-btn"
            onClick={() => {
              const range = monthDateRange(month);
              navigate(`/invoices?from=${range.from}&to=${range.to}`);
            }}
          >
            <div className="stat-card-head">
              <div className="text-small text-muted">Total spend ({month})</div>
              <span className="stat-icon-chip" aria-hidden="true">
                <DollarIcon size={16} />
              </span>
            </div>
            <div className="stat-value">
              {err || !summary ? '--' : formatCurrency(summary.totalSpend, 'USD')}
            </div>
            <div className="stat-sub">Approved spend in selected period</div>
          </button>

          <button
            type="button"
            className="card stat-card stat-card-btn"
            onClick={() => {
              const range = monthDateRange(month);
              navigate(`/invoices?from=${range.from}&to=${range.to}`);
            }}
          >
            <div className="stat-card-head">
              <div className="text-small text-muted">Invoices processed</div>
              <span className="stat-icon-chip" aria-hidden="true">
                <InvoicesIcon size={16} />
              </span>
            </div>
            <div className="stat-value">
              {err || !summary ? '--' : summary.invoicesProcessed}
            </div>
            <div className="stat-sub">Click to view invoices</div>
          </button>

          <button
            type="button"
            className="card stat-card stat-card-btn"
            onClick={() => navigate(isReviewerOrAdmin ? '/review' : '/invoices?status=NEEDS_REVIEW')}
          >
            <div className="stat-card-head">
              <div className="text-small text-muted">Awaiting review</div>
              <span
                className={`stat-icon-chip ${(summary?.awaitingReview ?? 0) > 0 ? 'warning' : ''}`}
                aria-hidden="true"
              >
                <ClockIcon size={16} />
              </span>
            </div>
            <div className="stat-value">
              {err || !summary ? '--' : summary.awaitingReview}
            </div>
            <div className="stat-sub">
              {isReviewerOrAdmin ? 'Open review queue' : 'Pending manual review'}
            </div>
          </button>

          <button
            type="button"
            className="card stat-card stat-card-btn"
            onClick={() => {
              const range = monthDateRange(month);
              navigate(`/invoices?status=AUTO_APPROVED&from=${range.from}&to=${range.to}`);
            }}
          >
            <div className="stat-card-head">
              <div className="text-small text-muted">Auto-approved rate</div>
              <span className="stat-icon-chip" aria-hidden="true">
                <CheckCircleIcon size={16} />
              </span>
            </div>
            <div className="stat-value">
              {err || !summary ? '--' : `${Math.round(summary.autoApprovedRate * 100)}%`}
            </div>
            <div className="stat-sub">Passed all checks in {month}</div>
          </button>
        </div>
      )}

      {!summaryQuery.isLoading && !recentQuery.isLoading && !err && !hasAnyInvoices ? (
        <div className="card">
          <EmptyState
            title="No invoices yet"
            description="Upload your first PDF, PNG, or JPG invoice to start processing."
            actionLabel="Upload invoices"
            onAction={() => navigate('/upload')}
          />
        </div>
      ) : (
        <>
          <div className="chart-grid">
            <div className="card stack">
              <h2 className="h2">Spend by category</h2>
              {summaryQuery.isLoading ? (
                <Skeleton height="240px" />
              ) : !summary || summary.spendByCategory.length === 0 ? (
                <p className="text-muted">No approved spend in {month}.</p>
              ) : (
                <div style={{ width: '100%', height: 240 }}>
                  <ResponsiveContainer>
                    <BarChart data={summary.spendByCategory}>
                      <CartesianGrid strokeDasharray="3 3" stroke="var(--color-border)" />
                      <XAxis dataKey="category" stroke="var(--color-text-muted)" />
                      <YAxis stroke="var(--color-text-muted)" />
                      <Tooltip />
                      <Bar
                        dataKey="amount"
                        fill="var(--chart-1)"
                        onClick={(entry) => {
                          const catId = (entry as unknown as { categoryId?: string | null })?.categoryId;
                          if (catId) {
                            navigate(`/invoices?categoryId=${encodeURIComponent(catId)}`);
                          } else {
                            navigate('/invoices');
                          }
                        }}
                      />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </div>

            <div className="card stack">
              <h2 className="h2">Spend by month (last 6 months)</h2>
              {summaryQuery.isLoading ? (
                <Skeleton height="240px" />
              ) : !summary ? (
                <p className="text-muted">Unavailable.</p>
              ) : (
                <div style={{ width: '100%', height: 240 }}>
                  <ResponsiveContainer>
                    <BarChart data={summary.spendByMonth}>
                      <CartesianGrid strokeDasharray="3 3" stroke="var(--color-border)" />
                      <XAxis dataKey="month" stroke="var(--color-text-muted)" />
                      <YAxis stroke="var(--color-text-muted)" />
                      <Tooltip />
                      <Bar
                        dataKey="amount"
                        fill="var(--chart-2)"
                        onClick={(entry) => {
                          const m = (entry as unknown as { month?: string })?.month;
                          if (m) {
                            const range = monthDateRange(m);
                            navigate(`/invoices?from=${range.from}&to=${range.to}`);
                          }
                        }}
                      />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              )}
            </div>
          </div>

          <div className="chart-grid">
            <div className="card stack">
              <h2 className="h2">Top vendors ({month})</h2>
              {summaryQuery.isLoading ? (
                <Skeleton height="160px" />
              ) : !summary || summary.topVendors.length === 0 ? (
                <p className="text-muted">No vendor spend recorded in {month}.</p>
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Vendor</th>
                        <th className="num">Invoices</th>
                        <th className="num">Amount</th>
                      </tr>
                    </thead>
                    <tbody>
                      {summary.topVendors.map((v) => (
                        <tr
                          key={v.vendor}
                          className="clickable"
                          onClick={() => navigate(`/invoices?q=${encodeURIComponent(v.vendor)}`)}
                        >
                          <td>{v.vendor}</td>
                          <td className="num">{v.invoiceCount}</td>
                          <td className="num">{formatCurrency(v.amount, 'USD')}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>

            <div className="card stack">
              <div className="page-header">
                <h2 className="h2">Recent invoices</h2>
                <Link to="/invoices">View all</Link>
              </div>
              {recentQuery.isLoading ? (
                <Skeleton height="160px" />
              ) : recentQuery.data && recentQuery.data.content.length > 0 ? (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Vendor</th>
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
              ) : (
                <p className="text-muted">No recent invoices.</p>
              )}
            </div>
          </div>
        </>
      )}
    </div>
  );
}
