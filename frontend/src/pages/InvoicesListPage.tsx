import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { categoriesApi, invoicesApi, reportsApi } from '../api/endpoints';
import type { InvoiceStatus } from '../api/types';
import { StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import { SelectInput, TextInput } from '../components/Input';
import { EmptyState, ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { triggerBlobDownload } from '../utils/download';
import { formatCurrency, formatDate } from '../utils/format';

const ALL_STATUSES: InvoiceStatus[] = [
  'UPLOADED',
  'PROCESSING',
  'NEEDS_REVIEW',
  'AUTO_APPROVED',
  'APPROVED',
  'REJECTED',
  'FAILED',
];

export function InvoicesListPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const page = Math.max(0, Number(searchParams.get('page') ?? '0') || 0);
  const status = (searchParams.get('status') ?? '') as InvoiceStatus | '';
  const q = searchParams.get('q') ?? '';
  const categoryId = searchParams.get('categoryId') ?? '';
  const from = searchParams.get('from') ?? '';
  const to = searchParams.get('to') ?? '';

  const [searchDraft, setSearchDraft] = useState(q);
  const [exporting, setExporting] = useState(false);
  const { showToast } = useToast();
  const isReviewerOrAdmin = user?.role === 'REVIEWER' || user?.role === 'ADMIN';

  const categoriesQuery = useQuery({
    queryKey: ['categories'],
    queryFn: () => categoriesApi.list(),
  });

  const listQuery = useQuery({
    queryKey: ['invoices', { page, status, q, categoryId, from, to }],
    queryFn: () =>
      invoicesApi.list({
        page,
        size: 20,
        status,
        q,
        categoryId,
        from,
        to,
      }),
    refetchInterval: (query) => {
      const content = query.state.data?.content;
      if (!content) return false;
      const anyProcessing = content.some(
        (item) => item.status === 'PROCESSING' || item.status === 'UPLOADED'
      );
      return anyProcessing ? 3000 : false;
    },
  });

  const updateFilter = (updates: Record<string, string | null>) => {
    const next = new URLSearchParams(searchParams);
    next.set('page', '0');
    for (const [key, value] of Object.entries(updates)) {
      if (value && value.trim()) {
        next.set(key, value.trim());
      } else {
        next.delete(key);
      }
    }
    setSearchParams(next);
  };

  const setPage = (nextPage: number) => {
    const next = new URLSearchParams(searchParams);
    next.set('page', String(Math.max(0, nextPage)));
    setSearchParams(next);
  };

  const clearFilters = () => {
    setSearchDraft('');
    setSearchParams(new URLSearchParams());
  };

  const hasFilters = Boolean(status || q || categoryId || from || to);
  const err = listQuery.error as ApiClientError | null;
  const pageData = listQuery.data;

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Invoices</h1>
          <p className="text-muted">
            {isReviewerOrAdmin
              ? 'Search, filter, and inspect all uploaded invoices.'
              : 'Track and inspect invoices you uploaded.'}
          </p>
        </div>
        <div className="row">
          {isReviewerOrAdmin ? (
            <Button
              variant="secondary"
              disabled={!from || !to}
              loading={exporting}
              tooltip={!from || !to ? 'Select both From and To dates to export CSV.' : undefined}
              onClick={async () => {
                if (!from || !to) return;
                setExporting(true);
                try {
                  const { blob } = await reportsApi.exportCsv(from, to);
                  triggerBlobDownload(blob, `invoices-${from}-to-${to}.csv`);
                  showToast('success', 'CSV export downloaded.');
                } catch (err) {
                  if (err instanceof ApiClientError) {
                    showToast('error', err.message);
                  }
                } finally {
                  setExporting(false);
                }
              }}
            >
              Export CSV
            </Button>
          ) : null}
          <Button variant="primary" onClick={() => navigate('/upload')}>
            Upload invoices
          </Button>
        </div>
      </div>

      <div className="card">
        <form
          className="filter-grid"
          onSubmit={(e) => {
            e.preventDefault();
            updateFilter({ q: searchDraft });
          }}
        >
          <TextInput
            label="Search"
            placeholder="Vendor or invoice number"
            value={searchDraft}
            onChange={(e) => setSearchDraft(e.target.value)}
          />

          <SelectInput
            label="Status"
            value={status}
            onChange={(e) => updateFilter({ status: e.target.value })}
          >
            <option value="">All statuses</option>
            {ALL_STATUSES.map((st) => (
              <option key={st} value={st}>
                {st}
              </option>
            ))}
          </SelectInput>

          <SelectInput
            label="Category"
            value={categoryId}
            onChange={(e) => updateFilter({ categoryId: e.target.value })}
          >
            <option value="">All categories</option>
            {(categoriesQuery.data ?? []).map((cat) => (
              <option key={cat.id} value={cat.id}>
                {cat.name}
              </option>
            ))}
          </SelectInput>

          <TextInput
            label="From date"
            type="date"
            value={from}
            onChange={(e) => updateFilter({ from: e.target.value })}
          />

          <TextInput
            label="To date"
            type="date"
            value={to}
            onChange={(e) => updateFilter({ to: e.target.value })}
          />

          <div className="row">
            <Button type="submit" variant="primary">
              Apply
            </Button>
            {hasFilters ? (
              <Button variant="secondary" onClick={clearFilters}>
                Clear filters
              </Button>
            ) : null}
          </div>
        </form>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void listQuery.refetch()}
        />
      ) : null}

      <div className="card stack">
        {listQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="44px" />
            <Skeleton height="44px" />
            <Skeleton height="44px" />
            <Skeleton height="44px" />
          </div>
        ) : pageData && pageData.content.length === 0 ? (
          hasFilters ? (
            <EmptyState
              title="No invoices match your filters"
              description="Try adjusting your search or date filters."
              actionLabel="Clear filters"
              onAction={clearFilters}
            />
          ) : (
            <EmptyState
              title="No invoices yet"
              description="Upload PDF, PNG, or JPG invoices to start automated extraction."
              actionLabel="Upload invoices"
              onAction={() => navigate('/upload')}
            />
          )
        ) : pageData ? (
          <>
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Vendor</th>
                    <th>Invoice number</th>
                    <th>Date</th>
                    <th className="num">Total</th>
                    <th>Currency</th>
                    <th>Category</th>
                    <th>Status</th>
                    <th>Uploaded by</th>
                    <th>Uploaded at</th>
                  </tr>
                </thead>
                <tbody>
                  {pageData.content.map((inv) => (
                    <tr
                      key={inv.id}
                      className="clickable"
                      onClick={() => navigate(`/invoices/${inv.id}`)}
                    >
                      <td>{inv.vendorName || '--'}</td>
                      <td className="mono">{inv.invoiceNumber || '--'}</td>
                      <td>{formatDate(inv.invoiceDate)}</td>
                      <td className="num">{formatCurrency(inv.totalAmount, inv.currency)}</td>
                      <td>{inv.currency || '--'}</td>
                      <td>{inv.categoryName || '--'}</td>
                      <td>
                        <StatusBadge status={inv.status} />
                      </td>
                      <td>{inv.uploadedByName}</td>
                      <td>{formatDate(inv.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="pagination">
              <span className="text-muted">
                Page {pageData.page + 1} of {Math.max(1, pageData.totalPages)} ({pageData.totalElements} total)
              </span>
              <div className="row">
                <Button
                  variant="secondary"
                  disabled={pageData.page <= 0}
                  onClick={() => setPage(pageData.page - 1)}
                >
                  Previous
                </Button>
                <Button
                  variant="secondary"
                  disabled={pageData.page + 1 >= pageData.totalPages}
                  onClick={() => setPage(pageData.page + 1)}
                >
                  Next
                </Button>
              </div>
            </div>
          </>
        ) : null}
      </div>
    </div>
  );
}
