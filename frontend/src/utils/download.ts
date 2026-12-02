export function triggerBlobDownload(blob: Blob, filename: string): void {
  const url = typeof URL.createObjectURL === 'function' ? URL.createObjectURL(blob) : null;
  if (!url) {
    return;
  }
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  if (typeof URL.revokeObjectURL === 'function') {
    window.setTimeout(() => URL.revokeObjectURL(url), 100);
  }
}

export function monthDateRange(period: string): { from: string; to: string } {
  const [yearStr, monthStr] = period.split('-');
  const year = Number(yearStr);
  const month = Number(monthStr);
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return {
    from: `${period}-01`,
    to: `${period}-${String(lastDay).padStart(2, '0')}`,
  };
}

/** Shifts a `YYYY-MM` period string by `deltaMonths` across year boundaries. */
export function shiftYearMonth(period: string, deltaMonths: number): string {
  const [yearStr, monthStr] = period.split('-');
  const year = Number(yearStr);
  const month = Number(monthStr);
  if (!Number.isFinite(year) || !Number.isFinite(month)) {
    return period;
  }
  const shifted = new Date(Date.UTC(year, month - 1 + deltaMonths, 1));
  const nextY = shifted.getUTCFullYear();
  const nextM = String(shifted.getUTCMonth() + 1).padStart(2, '0');
  return `${nextY}-${nextM}`;
}

/** Returns ISO `from`/`to` date strings for common quick filter presets in UTC. */
export function datePresetRange(preset: 'this-month' | 'last-30-days'): { from: string; to: string } {
  const now = new Date();
  const toIso = (d: Date) =>
    `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, '0')}-${String(
      d.getUTCDate()
    ).padStart(2, '0')}`;
  if (preset === 'this-month') {
    const period = `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, '0')}`;
    return monthDateRange(period);
  }
  const start = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() - 29));
  return { from: toIso(start), to: toIso(now) };
}
