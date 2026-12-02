import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { ApiClientError } from '../api/client';
import { reportsApi } from '../api/endpoints';
import { Button } from '../components/Button';
import { ChevronLeftIcon, ChevronRightIcon, DownloadIcon } from '../components/Icons';
import { TextInput } from '../components/Input';
import { EmptyState, ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';
import { monthDateRange, shiftYearMonth, triggerBlobDownload } from '../utils/download';
import { formatCurrency, formatDate } from '../utils/format';

function currentYearMonth(): string {
  const now = new Date();
  return `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}`;
}

export function ReportsPage() {
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [period, setPeriod] = useState(currentYearMonth);
  const [generating, setGenerating] = useState(false);
  const [exporting, setExporting] = useState(false);

  const reportQuery = useQuery({
    queryKey: ['monthly-report', period],
    queryFn: async () => {
      try {
        return await reportsApi.getMonthly(period);
      } catch (err) {
        if (err instanceof ApiClientError && err.status === 404) {
          return null;
        }
        throw err;
      }
    },
  });

  const handleGenerate = async () => {
    setGenerating(true);
    try {
      const updated = await reportsApi.generateMonthly(period);
      queryClient.setQueryData(['monthly-report', period], updated);
      showToast('success', `Monthly report generated for ${period}.`);
    } catch (err) {
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setGenerating(false);
    }
  };

  const handleExport = async () => {
    const range = monthDateRange(period);
    setExporting(true);
    try {
      const { blob } = await reportsApi.exportCsv(range.from, range.to);
      triggerBlobDownload(blob, `invoices-${range.from}-to-${range.to}.csv`);
      showToast('success', 'CSV export downloaded.');
    } catch (err) {
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setExporting(false);
    }
  };

  const err = reportQuery.error as ApiClientError | null;
  const report = reportQuery.data;
  const summary = report?.summary;
  const approvedTotalCount = (summary?.approvedCount ?? 0) + (summary?.autoApprovedCount ?? 0);

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Monthly reports</h1>
          <p className="text-muted">Review aggregated monthly spend, executive insights, and CSV exports.</p>
        </div>
        <div className="row">
          <div className="month-stepper">
            <Button
              variant="secondary"
              aria-label="Previous month"
              title="Previous month"
              onClick={() => setPeriod((prev) => shiftYearMonth(prev, -1))}
            >
              <ChevronLeftIcon size={16} />
            </Button>
            <TextInput
              label="Month"
              type="month"
              value={period}
              onChange={(e) => {
                if (e.target.value) setPeriod(e.target.value);
              }}
            />
            <Button
              variant="secondary"
              aria-label="Next month"
              title="Next month"
              onClick={() => setPeriod((prev) => shiftYearMonth(prev, 1))}
            >
              <ChevronRightIcon size={16} />
            </Button>
          </div>
          <Button variant="primary" loading={generating} onClick={() => void handleGenerate()}>
            Generate report
          </Button>
          <Button variant="secondary" loading={exporting} onClick={() => void handleExport()}>
            <DownloadIcon size={16} />
            <span>Export CSV</span>
          </Button>
        </div>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void reportQuery.refetch()}
        />
      ) : null}

      {reportQuery.isLoading ? (
        <div className="stack">
          <Skeleton height="120px" />
          <Skeleton height="220px" />
        </div>
      ) : !report ? (
        <div className="card">
          <EmptyState
            title={`No report saved for ${period}`}
            description="Generate a monthly report to aggregate approved expenses and executive insights."
            actionLabel="Generate report"
            onAction={() => void handleGenerate()}
          />
        </div>
      ) : approvedTotalCount === 0 && (summary?.totalSpend ?? 0) === 0 ? (
        <div className="card">
          <EmptyState
            title={`No approved invoices for ${period}`}
            description="No approved invoices for this month."
          />
        </div>
      ) : (
        <>
          <div className="stat-grid">
            <div className="card">
              <div className="text-small text-muted">Total approved spend</div>
              <div className="stat-value">
                {formatCurrency(summary?.totalSpend, summary?.currency)}
              </div>
            </div>
            <div className="card">
              <div className="text-small text-muted">Previous month spend</div>
              <div className="stat-value">
                {formatCurrency(summary?.previousMonthSpend, summary?.currency)}
              </div>
            </div>
            <div className="card">
              <div className="text-small text-muted">Approved / auto-approved</div>
              <div className="stat-value">{approvedTotalCount}</div>
            </div>
            <div className="card">
              <div className="text-small text-muted">Needs review / rejected</div>
              <div className="stat-value">
                {(summary?.needsReviewCount ?? 0) + (summary?.rejectedCount ?? 0)}
              </div>
            </div>
          </div>

          <div className="card stack">
            <div className="page-header">
              <h2 className="h2">Executive insights</h2>
              <span className="text-small text-muted">
                Generated on {formatDate(report.createdAt)}
              </span>
            </div>
            {report.narrative ? (
              <div className="insights-panel">
                <p style={{ margin: 0 }}>{report.narrative}</p>
              </div>
            ) : (
              <div className="banner banner-warning">
                <span>Insights are unavailable right now.</span>
                <Button variant="secondary" loading={generating} onClick={() => void handleGenerate()}>
                  Retry
                </Button>
              </div>
            )}
          </div>

          <div className="card stack">
            <h2 className="h2">Category breakdown</h2>
            {(summary?.byCategory ?? []).length === 0 ? (
              <p className="text-muted">No categories recorded for this month.</p>
            ) : (
              <div className="table-wrap">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>Category</th>
                      <th className="num">Invoices</th>
                      <th className="num">Amount</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(summary?.byCategory ?? []).map((item) => (
                      <tr key={item.category}>
                        <td>{item.category}</td>
                        <td className="num">{item.invoiceCount}</td>
                        <td className="num">{formatCurrency(item.amount, summary?.currency)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
}
