import type { InvoiceStatus, ValidationSeverity } from '../api/types';

const STATUS_CLASS: Record<InvoiceStatus, string> = {
  PROCESSING: 'badge-info',
  NEEDS_REVIEW: 'badge-warning',
  AUTO_APPROVED: 'badge-success',
  APPROVED: 'badge-success',
  REJECTED: 'badge-danger',
  FAILED: 'badge-danger',
  UPLOADED: 'badge-neutral',
};

const SEVERITY_CLASS: Record<ValidationSeverity, string> = {
  BLOCKING: 'badge-danger',
  WARNING: 'badge-warning',
  INFO: 'badge-info',
};

export function StatusBadge({ status }: { status: InvoiceStatus }) {
  return (
    <span className={`badge ${STATUS_CLASS[status]}`}>
      {status === 'PROCESSING' ? <span className="spinner" aria-hidden="true" /> : null}
      <span>{status}</span>
    </span>
  );
}

export function SeverityBadge({ severity }: { severity: ValidationSeverity }) {
  return <span className={`badge ${SEVERITY_CLASS[severity]}`}>{severity}</span>;
}

export function ConfidenceIndicator({ value }: { value: number | null | undefined }) {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return <span className="text-muted">--</span>;
  }
  const pct = Math.max(0, Math.min(100, Math.round(value * 100)));
  const fillClass =
    value >= 0.9 ? 'confidence-high' : value >= 0.7 ? 'confidence-med' : 'confidence-low';

  return (
    <span className="confidence-cell" title={`Confidence ${value.toFixed(2)}`}>
      <span className="confidence-bar" aria-hidden="true">
        <span
          className={`confidence-bar-fill ${fillClass}`}
          style={{ width: `${pct}%`, display: 'block' }}
        />
      </span>
      <span>{value.toFixed(2)}</span>
    </span>
  );
}
