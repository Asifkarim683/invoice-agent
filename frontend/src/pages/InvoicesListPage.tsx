import { useQuery } from '@tanstack/react-query';
import { useEffect, useId, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { categoriesApi, invoicesApi, reportsApi } from '../api/endpoints';
import type { InvoiceStatus } from '../api/types';
import { StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import { DownloadIcon, SearchIcon, UploadCloudIcon, XIcon } from '../components/Icons';
import { SelectInput, TextInput } from '../components/Input';
import { EmptyState, ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { datePresetRange, triggerBlobDownload } from '../utils/download';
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

const QUICK_STATUS_CHIPS: Array<{ value: InvoiceStatus | ''; label: string }> = [
  { value: '', label: 'All' },
  { value: 'NEEDS_REVIEW', label: 'Needs review' },
  { value: 'AUTO_APPROVED', label: 'Auto-approved' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'FAILED', label: 'Failed' },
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
  const searchInputId = useId();

  const [searchDraft, setSearchDraft] = useState(q);
  const [exporting, setExporting] = useState(false);

  useEffect(() => {
    setSearchDraft(q);
  }, [q]);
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

  const activeFilterCount = [status, q, categoryId, from || to ? 'date' : ''].filter(Boolean).length;
  const hasFilters = activeFilterCount > 0;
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
              <DownloadIcon size={16} />
              <span>Export CSV</span>
            </Button>
          ) : null}
          <Button variant="primary" onClick={() => navigate('/upload')}>
            <UploadCloudIcon size={16} />
            <span>Upload invoices</span>
          </Button>
        </div>
      </div>

      <div className="card stack">
        <div className="filter-chips" role="group" aria-label="Quick status filters">
          {QUICK_STATUS_CHIPS.map((chip) => {
            const active = status === chip.value;
            return (
              <button
                key={chip.label}
                type="button"
                aria-pressed={active}
                className={`filter-chip ${active ? 'active' : ''}`}
                onClick={() => updateFilter({ status: chip.value || null })}
              >
                {chip.label}
              </button>
            );
          })}
        </div>

        <form
          className="filter-grid"
          onSubmit={(e) => {
            e.preventDefault();
            updateFilter({ q: searchDraft });
          }}
        >
          <div className="field">
            <label className="field-label" htmlFor={searchInputId}>
              Search
            </label>
            <div className="search-input-wrap">
              <span className="search-leading-icon" aria-hidden="true">
                <SearchIcon size={15} />
              </span>
              <input
                id={searchInputId}
                className="input"
                placeholder="Vendor or invoice number"
                value={searchDraft}
                onChange={(e) => setSearchDraft(e.target.value)}
              />
              {searchDraft ? (
                <button
                  type="button"
                  className="search-clear-btn"
                  aria-label="Clear search"
                  title="Clear search"
                  onClick={() => {
                    setSearchDraft('');
                    if (q) updateFilter({ q: null });
                  }}
                >
                  <XIcon size={14} />
                </button>
              ) : null}
            </div>
          </div>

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
            <Button type="submit" variant="primary" className="btn-inline">
              Apply
            </Button>
            {hasFilters ? (
              <Button variant="secondary" className="btn-inline" onClick={clearFilters}>
                Clear filters
              </Button>
            ) : null}
          </div>
        </form>

        <div className="preset-row">
          <div className="row">
            <span className="text-small text-muted">Date presets:</span>
            <Button
              variant="ghost"
              onClick={() => updateFilter(datePresetRange('this-month'))}
            >
              This month
            </Button>
            <Button
              variant="ghost"
              onClick={() => updateFilter(datePresetRange('last-30-days'))}
            >
              Last 30 days
            </Button>
          </div>
          {hasFilters ? (
            <span className="text-small text-muted">
              {activeFilterCount} filter{activeFilterCount === 1 ? '' : 's'} active
            </span>
          ) : null}
        </div>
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
