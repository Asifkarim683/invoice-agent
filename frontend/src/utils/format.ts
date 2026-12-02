const MONTH_NAMES = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
];

export function formatCurrency(amount: number | null | undefined, currency?: string | null): string {
  if (amount === null || amount === undefined || Number.isNaN(amount)) {
    return '--';
  }
  const code = (currency || 'USD').toUpperCase();
  return `${code} ${amount.toFixed(2)}`;
}

export function formatDate(value: string | null | undefined): string {
  if (!value) {
    return '--';
  }
  const datePart = value.includes('T') ? value.slice(0, 10) : value;
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(datePart);
  if (!match) {
    const parsed = new Date(value);
    if (Number.isNaN(parsed.getTime())) {
      return value;
    }
    const day = String(parsed.getUTCDate()).padStart(2, '0');
    const month = MONTH_NAMES[parsed.getUTCMonth()];
    const year = parsed.getUTCFullYear();
    return `${day} ${month} ${year}`;
  }
  const year = Number(match[1]);
  const monthIdx = Number(match[2]) - 1;
  const day = match[3];
  const month = MONTH_NAMES[monthIdx] ?? match[2];
  return `${day} ${month} ${year}`;
}

export function formatAge(isoTimestamp: string | null | undefined): string {
  if (!isoTimestamp) {
    return '--';
  }
  const created = new Date(isoTimestamp).getTime();
  if (Number.isNaN(created)) {
    return '--';
  }
  const diffMinutes = Math.max(0, Math.floor((Date.now() - created) / 60000));
  if (diffMinutes < 60) {
    return `${diffMinutes}m`;
  }
  const diffHours = Math.floor(diffMinutes / 60);
  if (diffHours < 48) {
    return `${diffHours}h`;
  }
  const diffDays = Math.floor(diffHours / 24);
  return `${diffDays}d`;
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}
