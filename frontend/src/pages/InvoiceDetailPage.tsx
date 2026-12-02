import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { categoriesApi, invoicesApi } from '../api/endpoints';
import type {
  CorrectionLineItemRequest,
  InvoiceDetailDto,
  ValidationResultDto,
} from '../api/types';
import { ConfidenceIndicator, SeverityBadge, StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import { AlertCircleIcon, DownloadIcon, ExternalLinkIcon } from '../components/Icons';
import { TextInput } from '../components/Input';
import { Modal } from '../components/Modal';
import { EmptyState, ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';
import { useAuth } from '../hooks/useAuth';
import { formatCurrency, formatDate } from '../utils/format';

type DetailTab = 'data' | 'lines' | 'validation' | 'history';

interface DraftForm {
  vendorName: string;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string;
  currency: string;
  subtotal: string;
  taxAmount: string;
  totalAmount: string;
  lineItems: Array<{
    lineNo: number;
    description: string;
    quantity: string;
    unitPrice: string;
    lineTotal: string;
    categoryId: string;
    categoryConfidence: number | null;
  }>;
}

const CONFIDENCE_THRESHOLD = 0.9;

function toDraft(detail: InvoiceDetailDto): DraftForm {
  return {
    vendorName: detail.vendorName ?? '',
    invoiceNumber: detail.invoiceNumber ?? '',
    invoiceDate: detail.invoiceDate ?? '',
    dueDate: detail.dueDate ?? '',
    currency: detail.currency ?? 'USD',
    subtotal: detail.subtotal !== null && detail.subtotal !== undefined ? String(detail.subtotal) : '',
    taxAmount: detail.taxAmount !== null && detail.taxAmount !== undefined ? String(detail.taxAmount) : '',
    totalAmount: detail.totalAmount !== null && detail.totalAmount !== undefined ? String(detail.totalAmount) : '',
    lineItems: (detail.lineItems ?? []).map((item) => ({
      lineNo: item.lineNo,
      description: item.description,
      quantity: item.quantity !== null && item.quantity !== undefined ? String(item.quantity) : '',
      unitPrice: item.unitPrice !== null && item.unitPrice !== undefined ? String(item.unitPrice) : '',
      lineTotal: item.lineTotal !== null && item.lineTotal !== undefined ? String(item.lineTotal) : '0',
      categoryId: item.categoryId ?? '',
      categoryConfidence: item.categoryConfidence ?? null,
    })),
  };
}

function parseOptionalNumber(val: string): number | null {
  const trimmed = val.trim();
  if (!trimmed) return null;
  const num = Number(trimmed);
  return Number.isNaN(num) ? null : num;
}

function sortValidationResults(results: ValidationResultDto[]): ValidationResultDto[] {
  const rank = (r: ValidationResultDto): number => {
    if (!r.passed && r.severity === 'BLOCKING') return 0;
    if (!r.passed && r.severity === 'WARNING') return 1;
    if (r.severity === 'BLOCKING') return 2;
    if (r.severity === 'WARNING') return 3;
    return 4;
  };
  return [...results].sort((a, b) => rank(a) - rank(b));
}

export function InvoiceDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { user } = useAuth();
  const { showToast } = useToast();

  const [activeTab, setActiveTab] = useState<DetailTab>('data');
  const [draft, setDraft] = useState<DraftForm | null>(null);
  const [baselineJson, setBaselineJson] = useState('');
  const [previewOpen, setPreviewOpen] = useState(true);
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);
  const [previewMime, setPreviewMime] = useState<string>('');
  const [previewFailed, setPreviewFailed] = useState(false);

  const [conflictBanner, setConflictBanner] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [approving, setApproving] = useState(false);
  const [rejecting, setRejecting] = useState(false);
  const [reprocessing, setReprocessing] = useState(false);
  const [deleting, setDeleting] = useState(false);

  const [confirmModal, setConfirmModal] = useState<null | 'approve' | 'reprocess' | 'delete' | 'leave'>(null);
  const [rejectModalOpen, setRejectModalOpen] = useState(false);
  const [rejectReason, setRejectReason] = useState('');
  const [rejectError, setRejectError] = useState<string | null>(null);
  const [nextReviewId, setNextReviewId] = useState<string | null>(null);

  const isReviewerOrAdmin = user?.role === 'REVIEWER' || user?.role === 'ADMIN';
  const isAdmin = user?.role === 'ADMIN';

  const detailQuery = useQuery({
    queryKey: ['invoice-detail', id],
    queryFn: () => invoicesApi.detail(id),
    enabled: Boolean(id),
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'PROCESSING' || status === 'UPLOADED' ? 2000 : false;
    },
  });

  const categoriesQuery = useQuery({
    queryKey: ['categories'],
    queryFn: () => categoriesApi.list(),
  });

  const historyQuery = useQuery({
    queryKey: ['invoice-history', id],
    queryFn: () => invoicesApi.history(id),
    enabled: Boolean(id) && activeTab === 'history',
  });

  const detail = detailQuery.data;

  useEffect(() => {
    if (!detail) return;
    const nextDraft = toDraft(detail);
    const nextSerialized = JSON.stringify(nextDraft);
    setDraft(nextDraft);
    setBaselineJson(nextSerialized);
    setConflictBanner(null);
  }, [detail]);

  useEffect(() => {
    if (!id || !detail) return;
    let revoked = false;
    let createdUrl: string | null = null;
    setPreviewFailed(false);

    (async () => {
      try {
        const { blob, contentType } = await invoicesApi.fileBlob(id);
        if (revoked) return;
        createdUrl = URL.createObjectURL(blob);
        setPreviewUrl(createdUrl);
        setPreviewMime(detail.mimeType || contentType);
      } catch {
        if (!revoked) {
          setPreviewUrl(null);
          setPreviewFailed(true);
        }
      }
    })();

    return () => {
      revoked = true;
      if (createdUrl && typeof URL.revokeObjectURL === 'function') {
        URL.revokeObjectURL(createdUrl);
      }
    };
  }, [id, detail?.id]);

  const isDirty = useMemo(() => {
    if (!draft || !baselineJson) return false;
    return JSON.stringify(draft) !== baselineJson;
  }, [draft, baselineJson]);

  useEffect(() => {
    if (!isDirty) return;
    const handler = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, [isDirty]);

  const isLockedStatus =
    detail?.status === 'PROCESSING' ||
    detail?.status === 'UPLOADED' ||
    detail?.status === 'APPROVED' ||
    detail?.status === 'REJECTED';

  const canEdit = Boolean(isReviewerOrAdmin && detail && !isLockedStatus);
  const hasBlockingFailure = Boolean(
    detail?.validationResults.some((r) => r.severity === 'BLOCKING' && !r.passed)
  );
  const isSelfUploadedReviewer = Boolean(
    detail && user?.role === 'REVIEWER' && detail.uploadedById === user.id
  );
  const canApprove = Boolean(
    isReviewerOrAdmin &&
      detail &&
      (detail.status === 'NEEDS_REVIEW' || detail.status === 'FAILED') &&
      !hasBlockingFailure &&
      !isSelfUploadedReviewer &&
      !isDirty
  );

  const approveTooltip = isSelfUploadedReviewer
    ? 'You cannot approve your own upload.'
    : hasBlockingFailure
      ? 'Resolve all BLOCKING validation issues before approving.'
      : isDirty
        ? 'Save your changes before approving.'
        : undefined;

  const fetchNextReviewSuggestion = async () => {
    try {
      const queue = await invoicesApi.list({
        page: 0,
        size: 5,
        status: 'NEEDS_REVIEW',
        sort: 'asc',
      });
      const candidate = queue.content.find((item) => item.id !== id);
      setNextReviewId(candidate ? candidate.id : null);
    } catch {
      setNextReviewId(null);
    }
  };

  const handleSave = async () => {
    if (!detail || !draft) return;
    setActionError(null);
    setConflictBanner(null);

    if (draft.currency && !/^[A-Z]{3}$/.test(draft.currency.trim())) {
      setActionError('Currency must be a 3-letter uppercase code (e.g. USD).');
      return;
    }

    const lineItems: CorrectionLineItemRequest[] = [];
    for (let i = 0; i < draft.lineItems.length; i += 1) {
      const item = draft.lineItems[i];
      if (!item.description.trim()) {
        setActionError(`Line item ${i + 1} requires a description.`);
        setActiveTab('lines');
        return;
      }
      const lineTotal = parseOptionalNumber(item.lineTotal);
      if (lineTotal === null) {
        setActionError(`Line item ${i + 1} requires a numeric line total.`);
        setActiveTab('lines');
        return;
      }
      lineItems.push({
        lineNo: i + 1,
        description: item.description.trim(),
        quantity: parseOptionalNumber(item.quantity),
        unitPrice: parseOptionalNumber(item.unitPrice),
        lineTotal,
        categoryId: item.categoryId || null,
      });
    }

    setSaving(true);
    try {
      const updated = await invoicesApi.updateData(detail.id, {
        version: detail.version,
        vendorName: draft.vendorName.trim() || null,
        invoiceNumber: draft.invoiceNumber.trim() || null,
        invoiceDate: draft.invoiceDate || null,
        dueDate: draft.dueDate || null,
        currency: draft.currency.trim() || null,
        subtotal: parseOptionalNumber(draft.subtotal),
        taxAmount: parseOptionalNumber(draft.taxAmount),
        totalAmount: parseOptionalNumber(draft.totalAmount),
        lineItems,
      });
      queryClient.setQueryData(['invoice-detail', id], updated);
      await queryClient.invalidateQueries({ queryKey: ['invoices'] });
      await queryClient.invalidateQueries({ queryKey: ['review-queue'] });
      await queryClient.invalidateQueries({ queryKey: ['review-queue-count'] });
      showToast('success', 'Changes saved and validation refreshed.');
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 409 && err.code === 'VERSION_CONFLICT') {
        setConflictBanner('This invoice was changed by someone else. Reload to continue.');
      } else if (err instanceof ApiClientError) {
        setActionError(err.message);
      } else {
        setActionError('Failed to save changes.');
      }
    } finally {
      setSaving(false);
    }
  };

  const handleApprove = async () => {
    if (!detail) return;
    setApproving(true);
    setActionError(null);
    try {
      const updated = await invoicesApi.approve(detail.id);
      queryClient.setQueryData(['invoice-detail', id], updated);
      setConfirmModal(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['invoices'] }),
        queryClient.invalidateQueries({ queryKey: ['review-queue'] }),
        queryClient.invalidateQueries({ queryKey: ['review-queue-count'] }),
        fetchNextReviewSuggestion(),
      ]);
      showToast('success', 'Invoice approved.');
    } catch (err) {
      setConfirmModal(null);
      if (err instanceof ApiClientError) {
        setActionError(err.message);
      } else {
        setActionError('Approval failed.');
      }
    } finally {
      setApproving(false);
    }
  };

  const handleReject = async () => {
    if (!detail) return;
    const trimmed = rejectReason.trim();
    if (trimmed.length < 5) {
      setRejectError('Reason must be at least 5 characters.');
      return;
    }
    setRejecting(true);
    setRejectError(null);
    setActionError(null);
    try {
      const updated = await invoicesApi.reject(detail.id, trimmed);
      queryClient.setQueryData(['invoice-detail', id], updated);
      setRejectModalOpen(false);
      setRejectReason('');
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['invoices'] }),
        queryClient.invalidateQueries({ queryKey: ['review-queue'] }),
        queryClient.invalidateQueries({ queryKey: ['review-queue-count'] }),
        fetchNextReviewSuggestion(),
      ]);
      showToast('success', 'Invoice rejected.');
    } catch (err) {
      if (err instanceof ApiClientError) {
        setRejectError(err.message);
      } else {
        setRejectError('Unable to reject invoice.');
      }
    } finally {
      setRejecting(false);
    }
  };

  const handleReprocess = async () => {
    if (!detail) return;
    setReprocessing(true);
    setActionError(null);
    try {
      await invoicesApi.reprocess(detail.id);
      setConfirmModal(null);
      showToast('success', 'Reprocessing started.');
      await detailQuery.refetch();
      await queryClient.invalidateQueries({ queryKey: ['review-queue-count'] });
    } catch (err) {
      setConfirmModal(null);
      if (err instanceof ApiClientError) {
        setActionError(err.message);
      } else {
        setActionError('Unable to start reprocessing.');
      }
    } finally {
      setReprocessing(false);
    }
  };

  const handleDelete = async () => {
    if (!detail) return;
    setDeleting(true);
    try {
      await invoicesApi.remove(detail.id);
      setConfirmModal(null);
      await queryClient.invalidateQueries({ queryKey: ['invoices'] });
      await queryClient.invalidateQueries({ queryKey: ['review-queue-count'] });
      showToast('success', 'Invoice deleted.');
      navigate('/invoices', { replace: true });
    } catch (err) {
      setConfirmModal(null);
      if (err instanceof ApiClientError) {
        setActionError(err.message);
      }
    } finally {
      setDeleting(false);
    }
  };

  const detailErr = detailQuery.error as ApiClientError | null;
  if (detailErr?.status === 404) {
    return (
      <div className="card">
        <EmptyState
          title="Invoice not found"
          description="This invoice does not exist or you do not have access to it."
          actionLabel="Back to invoices"
          onAction={() => navigate('/invoices')}
        />
      </div>
    );
  }

  if (detailQuery.isLoading || !detail || !draft) {
    return (
      <div className="stack">
        <Skeleton height="40px" width="300px" />
        <div className="detail-grid">
          <div className="card">
            <Skeleton height="420px" />
          </div>
          <div className="card">
            <Skeleton height="420px" />
          </div>
        </div>
      </div>
    );
  }

  const fieldConf = detail.fieldConfidence ?? {};
  const isLowConf = (key: string): boolean => {
    const val = fieldConf[key];
    return typeof val === 'number' && val < CONFIDENCE_THRESHOLD;
  };
  const sortedValidations = sortValidationResults(detail.validationResults);
  const failingValidations = sortedValidations.filter((r) => !r.passed);
  const categoryNameById = new Map(
    (categoriesQuery.data ?? []).map((cat) => [cat.id, cat.name])
  );

  const handleDiscard = () => {
    if (!baselineJson) return;
    setDraft(JSON.parse(baselineJson) as DraftForm);
    setActionError(null);
    setConflictBanner(null);
  };

  return (
    <div className="stack">
      <div className="page-header">
        <div className="stack-sm">
          <div className="row">
            <Button
              variant="secondary"
              onClick={() => {
                if (isDirty) {
                  setConfirmModal('leave');
                } else {
                  navigate('/invoices');
                }
              }}
            >
              Back
            </Button>
            <h1 className="h1">{detail.vendorName || detail.originalFilename}</h1>
            <StatusBadge status={detail.status} />
            <ConfidenceIndicator value={detail.overallConfidence} />
          </div>
          <span className="text-small text-muted">
            Uploaded by {detail.uploadedByName} on {formatDate(detail.createdAt)} | File: {detail.originalFilename}
          </span>
        </div>

        {isReviewerOrAdmin ? (
          <div className="row">
            {canEdit && !isDirty ? (
              <Button
                variant="primary"
                disabled
                loading={saving}
                onClick={() => void handleSave()}
              >
                Save changes
              </Button>
            ) : null}

            {(detail.status === 'NEEDS_REVIEW' || detail.status === 'FAILED') ? (
              <>
                <Button
                  variant="primary"
                  disabled={!canApprove}
                  tooltip={approveTooltip}
                  onClick={() => setConfirmModal('approve')}
                >
                  Approve
                </Button>
                <Button
                  variant="danger"
                  onClick={() => {
                    setRejectReason('');
                    setRejectError(null);
                    setRejectModalOpen(true);
                  }}
                >
                  Reject
                </Button>
                <Button
                  variant="secondary"
                  onClick={() => setConfirmModal('reprocess')}
                >
                  Reprocess
                </Button>
              </>
            ) : null}

            {isAdmin ? (
              <Button variant="danger" onClick={() => setConfirmModal('delete')}>
                Delete
              </Button>
            ) : null}
          </div>
        ) : null}
      </div>

      {detailErr ? (
        <ErrorBanner
          message={detailErr.message}
          traceId={detailErr.traceId}
          onRetry={() => void detailQuery.refetch()}
        />
      ) : null}

      {nextReviewId ? (
        <div className="banner banner-info">
          <span>Another invoice is waiting in the review queue.</span>
          <Button
            variant="primary"
            onClick={() => {
              setNextReviewId(null);
              navigate(`/invoices/${nextReviewId}?queue=1`);
            }}
          >
            Open next invoice
          </Button>
        </div>
      ) : null}

      {detail.status === 'PROCESSING' || detail.status === 'UPLOADED' ? (
        <div className="banner banner-info" role="status">
          <span>Processing invoice with AI agents. Editing is disabled until processing completes.</span>
        </div>
      ) : null}

      {detail.status === 'FAILED' ? (
        <div className="banner banner-error" role="alert">
          <span>
            Processing failed. You can reprocess or enter data manually.
            {detail.statusReason ? ` (${detail.statusReason})` : ''}
          </span>
        </div>
      ) : null}

      {detail.status === 'REJECTED' && detail.statusReason ? (
        <div className="banner banner-warning">
          <span>Rejection reason: {detail.statusReason}</span>
        </div>
      ) : null}

      {conflictBanner ? (
        <div className="banner banner-error" role="alert">
          <span>{conflictBanner}</span>
          <Button variant="secondary" onClick={() => void detailQuery.refetch()}>
            Reload
          </Button>
        </div>
      ) : null}

      {actionError ? (
        <ErrorBanner message={actionError} />
      ) : null}

      {(detail.status === 'NEEDS_REVIEW' || detail.status === 'FAILED') &&
      failingValidations.length > 0 ? (
        <div
          className={`validation-callout ${hasBlockingFailure ? 'blocking' : ''}`}
          role="region"
          aria-label="Validation summary"
        >
          <div className="stack-sm">
            <div className="row">
              <AlertCircleIcon size={18} />
              <strong>
                {failingValidations.length} validation{' '}
                {failingValidations.length === 1 ? 'finding' : 'findings'}
              </strong>
            </div>
            <ul className="validation-callout-list">
              {failingValidations.slice(0, 3).map((rule, idx) => (
                <li key={`${rule.ruleCode}-${idx}`}>{rule.message}</li>
              ))}
            </ul>
          </div>
          <Button variant="secondary" onClick={() => setActiveTab('validation')}>
            View all validation details
          </Button>
        </div>
      ) : null}

      <div className="detail-grid">
        <section className="card stack" aria-label="Invoice file preview">
          <div className="page-header">
            <h2 className="h2">File preview</h2>
            <div className="preview-toolbar">
              {previewUrl ? (
                <>
                  <a
                    className="btn btn-secondary"
                    href={previewUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                  >
                    <ExternalLinkIcon size={15} />
                    <span>Open</span>
                  </a>
                  <a
                    className="btn btn-secondary"
                    href={previewUrl}
                    download={detail.originalFilename}
                  >
                    <DownloadIcon size={15} />
                    <span>Download</span>
                  </a>
                </>
              ) : null}
              <Button
                variant="ghost"
                onClick={() => setPreviewOpen((prev) => !prev)}
              >
                {previewOpen ? 'Hide preview' : 'Show preview'}
              </Button>
            </div>
          </div>
          {previewOpen ? (
            previewFailed ? (
              <p className="text-muted">
                File preview is unavailable, but extracted data can still be reviewed.
              </p>
            ) : !previewUrl ? (
              <Skeleton height="420px" />
            ) : previewMime.startsWith('image/') ? (
              <img
                src={previewUrl}
                alt={`Preview of ${detail.originalFilename}`}
                className="preview-image"
              />
            ) : (
              <iframe
                src={previewUrl}
                title={`Preview of ${detail.originalFilename}`}
                className="preview-frame"
              />
            )
          ) : null}
        </section>

        <section className="card stack" aria-label="Invoice review workspace">
          <div className="tabs" role="tablist">
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'data'}
              className={`tab-btn ${activeTab === 'data' ? 'active' : ''}`}
              onClick={() => setActiveTab('data')}
            >
              Data
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'lines'}
              className={`tab-btn ${activeTab === 'lines' ? 'active' : ''}`}
              onClick={() => setActiveTab('lines')}
            >
              Line items ({draft.lineItems.length})
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'validation'}
              className={`tab-btn ${activeTab === 'validation' ? 'active' : ''}`}
              onClick={() => setActiveTab('validation')}
            >
              Validation ({detail.validationResults.length})
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'history'}
              className={`tab-btn ${activeTab === 'history' ? 'active' : ''}`}
              onClick={() => setActiveTab('history')}
            >
              History
            </button>
          </div>

          {activeTab === 'data' ? (
            <div className="form-grid-2">
              <TextInput
                label="Vendor name"
                disabled={!canEdit}
                lowConfidence={isLowConf('vendor_name')}
                helperText={
                  typeof fieldConf.vendor_name === 'number'
                    ? `Confidence: ${fieldConf.vendor_name.toFixed(2)}`
                    : undefined
                }
                value={draft.vendorName}
                onChange={(e) => setDraft({ ...draft, vendorName: e.target.value })}
              />
              <TextInput
                label="Invoice number"
                disabled={!canEdit}
                lowConfidence={isLowConf('invoice_number')}
                helperText={
                  typeof fieldConf.invoice_number === 'number'
                    ? `Confidence: ${fieldConf.invoice_number.toFixed(2)}`
                    : undefined
                }
                value={draft.invoiceNumber}
                onChange={(e) => setDraft({ ...draft, invoiceNumber: e.target.value })}
              />
              <TextInput
                label="Invoice date"
                type="date"
                disabled={!canEdit}
                lowConfidence={isLowConf('invoice_date')}
                value={draft.invoiceDate}
                onChange={(e) => setDraft({ ...draft, invoiceDate: e.target.value })}
              />
              <TextInput
                label="Due date"
                type="date"
                disabled={!canEdit}
                value={draft.dueDate}
                onChange={(e) => setDraft({ ...draft, dueDate: e.target.value })}
              />
              <TextInput
                label="Currency"
                maxLength={3}
                disabled={!canEdit}
                value={draft.currency}
                onChange={(e) => setDraft({ ...draft, currency: e.target.value.toUpperCase() })}
              />
              <TextInput
                label="Subtotal"
                type="number"
                step="0.01"
                disabled={!canEdit}
                value={draft.subtotal}
                onChange={(e) => setDraft({ ...draft, subtotal: e.target.value })}
              />
              <TextInput
                label="Tax amount"
                type="number"
                step="0.01"
                disabled={!canEdit}
                value={draft.taxAmount}
                onChange={(e) => setDraft({ ...draft, taxAmount: e.target.value })}
              />
              <TextInput
                label="Total amount"
                type="number"
                step="0.01"
                disabled={!canEdit}
                lowConfidence={isLowConf('total_amount')}
                helperText={
                  typeof fieldConf.total_amount === 'number'
                    ? `Confidence: ${fieldConf.total_amount.toFixed(2)}`
                    : undefined
                }
                value={draft.totalAmount}
                onChange={(e) => setDraft({ ...draft, totalAmount: e.target.value })}
              />
            </div>
          ) : null}

          {activeTab === 'lines' ? (
            <div className="stack">
              {canEdit ? (
                <div className="row">
                  <Button
                    variant="secondary"
                    onClick={() =>
                      setDraft({
                        ...draft,
                        lineItems: [
                          ...draft.lineItems,
                          {
                            lineNo: draft.lineItems.length + 1,
                            description: '',
                            quantity: '1',
                            unitPrice: '0.00',
                            lineTotal: '0.00',
                            categoryId: '',
                            categoryConfidence: null,
                          },
                        ],
                      })
                    }
                  >
                    Add line
                  </Button>
                </div>
              ) : null}

              {draft.lineItems.length === 0 ? (
                <p className="text-muted">No line items recorded.</p>
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Description</th>
                        <th className="num">Qty</th>
                        <th className="num">Unit price</th>
                        <th className="num">Line total</th>
                        <th>Category</th>
                        {canEdit ? <th>Action</th> : null}
                      </tr>
                    </thead>
                    <tbody>
                      {draft.lineItems.map((line, index) => (
                        <tr key={index}>
                          <td>
                            {canEdit ? (
                              <input
                                aria-label={`Line ${index + 1} description`}
                                className="input"
                                value={line.description}
                                onChange={(e) => {
                                  const next = [...draft.lineItems];
                                  next[index] = { ...next[index], description: e.target.value };
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              />
                            ) : (
                              <span>{line.description}</span>
                            )}
                          </td>
                          <td className={canEdit ? undefined : 'num'}>
                            {canEdit ? (
                              <input
                                aria-label={`Line ${index + 1} quantity`}
                                className="input num"
                                type="number"
                                step="0.01"
                                value={line.quantity}
                                onChange={(e) => {
                                  const next = [...draft.lineItems];
                                  next[index] = { ...next[index], quantity: e.target.value };
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              />
                            ) : (
                              <span>{line.quantity || '--'}</span>
                            )}
                          </td>
                          <td className={canEdit ? undefined : 'num'}>
                            {canEdit ? (
                              <input
                                aria-label={`Line ${index + 1} unit price`}
                                className="input num"
                                type="number"
                                step="0.01"
                                value={line.unitPrice}
                                onChange={(e) => {
                                  const next = [...draft.lineItems];
                                  next[index] = { ...next[index], unitPrice: e.target.value };
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              />
                            ) : (
                              <span>
                                {line.unitPrice
                                  ? formatCurrency(Number(line.unitPrice), detail.currency)
                                  : '--'}
                              </span>
                            )}
                          </td>
                          <td className={canEdit ? undefined : 'num'}>
                            {canEdit ? (
                              <input
                                aria-label={`Line ${index + 1} total`}
                                className="input num"
                                type="number"
                                step="0.01"
                                value={line.lineTotal}
                                onChange={(e) => {
                                  const next = [...draft.lineItems];
                                  next[index] = { ...next[index], lineTotal: e.target.value };
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              />
                            ) : (
                              <span>{formatCurrency(Number(line.lineTotal), detail.currency)}</span>
                            )}
                          </td>
                          <td>
                            {canEdit ? (
                              <select
                                aria-label={`Line ${index + 1} category`}
                                className="select"
                                value={line.categoryId}
                                onChange={(e) => {
                                  const next = [...draft.lineItems];
                                  next[index] = { ...next[index], categoryId: e.target.value };
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              >
                                <option value="">Uncategorized</option>
                                {(categoriesQuery.data ?? []).map((cat) => (
                                  <option key={cat.id} value={cat.id}>
                                    {cat.name}
                                  </option>
                                ))}
                              </select>
                            ) : (
                              <span>
                                {categoryNameById.get(line.categoryId) ||
                                  detail.categoryName ||
                                  'Uncategorized'}
                              </span>
                            )}
                          </td>
                          {canEdit ? (
                            <td>
                              <Button
                                variant="ghost"
                                onClick={() => {
                                  const next = draft.lineItems.filter((_, i) => i !== index);
                                  setDraft({ ...draft, lineItems: next });
                                }}
                              >
                                Remove line
                              </Button>
                            </td>
                          ) : null}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          ) : null}

          {activeTab === 'validation' ? (
            <div className="stack-sm">
              {sortedValidations.length === 0 ? (
                <p className="text-muted">No validation results yet.</p>
              ) : (
                sortedValidations.map((rule, idx) => (
                  <div
                    key={`${rule.ruleCode}-${idx}`}
                    className={`banner ${!rule.passed && rule.severity === 'BLOCKING' ? 'banner-error' : !rule.passed && rule.severity === 'WARNING' ? 'banner-warning' : ''}`}
                  >
                    <div className="stack-sm">
                      <div className="row">
                        <SeverityBadge severity={rule.severity} />
                        <strong className="mono">{rule.ruleCode}</strong>
                        <span className="badge badge-neutral">
                          {rule.passed ? 'Passed' : 'Failed'}
                        </span>
                      </div>
                      <span>{rule.message}</span>
                    </div>
                  </div>
                ))
              )}
            </div>
          ) : null}

          {activeTab === 'history' ? (
            <div className="stack-sm">
              {historyQuery.isLoading ? (
                <Skeleton height="120px" />
              ) : historyQuery.error ? (
                <ErrorBanner
                  message={(historyQuery.error as ApiClientError).message}
                  onRetry={() => void historyQuery.refetch()}
                />
              ) : (historyQuery.data ?? []).length === 0 ? (
                <p className="text-muted">No history events recorded yet.</p>
              ) : (
                <div className="table-wrap">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Date</th>
                        <th>Source</th>
                        <th>Actor</th>
                        <th>Event</th>
                        <th>Details</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(historyQuery.data ?? []).map((entry, idx) => (
                        <tr key={`${entry.source}-${idx}`}>
                          <td>{formatDate(entry.timestamp)}</td>
                          <td>{entry.source}</td>
                          <td>{entry.actor}</td>
                          <td>{entry.title}</td>
                          <td className="text-muted">{entry.details || '--'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          ) : null}

          {canEdit && isDirty ? (
            <div className="sticky-save-bar" role="region" aria-label="Pending edits">
              <span className="sticky-save-label">
                <AlertCircleIcon size={16} />
                <span>Unsaved changes</span>
              </span>
              <div className="row">
                <Button variant="secondary" disabled={saving} onClick={handleDiscard}>
                  Discard changes
                </Button>
                <Button variant="primary" loading={saving} onClick={() => void handleSave()}>
                  Save changes
                </Button>
              </div>
            </div>
          ) : null}
        </section>
      </div>

      <Modal
        open={confirmModal === 'approve'}
        title="Approve invoice"
        onClose={() => setConfirmModal(null)}
        onConfirm={() => void handleApprove()}
        confirmLabel="Approve"
        confirmLoading={approving}
      >
        <p>Confirm approval for this invoice? Approved invoices cannot be edited later.</p>
      </Modal>

      <Modal
        open={confirmModal === 'reprocess'}
        title="Reprocess invoice"
        onClose={() => setConfirmModal(null)}
        onConfirm={() => void handleReprocess()}
        confirmLabel="Reprocess"
        confirmLoading={reprocessing}
      >
        <p>Re-run extraction, categorization, and validation on the uploaded file?</p>
      </Modal>

      <Modal
        open={confirmModal === 'delete'}
        title="Delete invoice"
        onClose={() => setConfirmModal(null)}
        onConfirm={() => void handleDelete()}
        confirmLabel="Delete"
        confirmVariant="danger"
        confirmLoading={deleting}
      >
        <p>Delete this invoice and its uploaded file permanently?</p>
      </Modal>

      <Modal
        open={confirmModal === 'leave'}
        title="Discard unsaved changes"
        onClose={() => setConfirmModal(null)}
        onConfirm={() => {
          setConfirmModal(null);
          navigate('/invoices');
        }}
        confirmLabel="Discard changes"
        confirmVariant="danger"
      >
        <p>You have unsaved edits. Leave this page without saving?</p>
      </Modal>

      <Modal
        open={rejectModalOpen}
        title="Reject invoice"
        onClose={() => setRejectModalOpen(false)}
        onConfirm={() => void handleReject()}
        confirmLabel="Reject"
        confirmVariant="danger"
        confirmLoading={rejecting}
      >
        <TextInput
          label="Rejection reason"
          requiredLabel
          placeholder="Explain why this invoice is rejected"
          value={rejectReason}
          onChange={(e) => setRejectReason(e.target.value)}
          error={rejectError}
          helperText="Enter at least 5 characters."
        />
      </Modal>
    </div>
  );
}
