import { apiFetch, apiFetchBlob } from './client';
import type {
  AuditActorType,
  AuditEntryDto,
  CategoryDto,
  CorrectionRequest,
  DashboardSummaryDto,
  InvoiceDetailDto,
  InvoiceHistoryItemDto,
  InvoicePageDto,
  InvoiceStatus,
  MonthlyReportDto,
  TokenResponse,
  UploadResultDto,
  UserDto,
  UserRole,
} from './types';

export interface InvoiceListParams {
  page?: number;
  size?: number;
  status?: InvoiceStatus | '';
  q?: string;
  categoryId?: string;
  from?: string;
  to?: string;
  sort?: 'asc' | 'desc';
}

export const authApi = {
  login(email: string, password: string): Promise<TokenResponse> {
    return apiFetch<TokenResponse>('/auth/login', {
      method: 'POST',
      skipAuth: true,
      skipRefreshOn401: true,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password }),
    });
  },
  register(fullName: string, email: string, password: string): Promise<void> {
    return apiFetch<void>('/auth/register', {
      method: 'POST',
      skipAuth: true,
      skipRefreshOn401: true,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ fullName, email, password }),
    });
  },
  logout(): Promise<void> {
    return apiFetch<void>('/auth/logout', {
      method: 'POST',
      skipRefreshOn401: true,
    });
  },
  me(): Promise<UserDto> {
    return apiFetch<UserDto>('/auth/me');
  },
};

export const categoriesApi = {
  list(): Promise<CategoryDto[]> {
    return apiFetch<CategoryDto[]>('/categories');
  },
  create(body: { name: string; description?: string | null }): Promise<CategoryDto> {
    return apiFetch<CategoryDto>('/categories', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
  },
  update(
    id: string,
    body: { name?: string; description?: string | null; isActive?: boolean }
  ): Promise<CategoryDto> {
    return apiFetch<CategoryDto>(`/categories/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
  },
};

export const dashboardApi = {
  summary(month?: string): Promise<DashboardSummaryDto> {
    const query = month ? `?month=${encodeURIComponent(month)}` : '';
    return apiFetch<DashboardSummaryDto>(`/dashboard/summary${query}`);
  },
};

export const reportsApi = {
  getMonthly(period: string): Promise<MonthlyReportDto> {
    return apiFetch<MonthlyReportDto>(`/reports/monthly/${encodeURIComponent(period)}`);
  },
  generateMonthly(period: string): Promise<MonthlyReportDto> {
    return apiFetch<MonthlyReportDto>(`/reports/monthly/${encodeURIComponent(period)}`, {
      method: 'POST',
    });
  },
  exportCsv(from: string, to: string): Promise<{ blob: Blob; contentType: string }> {
    const query = new URLSearchParams({ from, to });
    return apiFetchBlob(`/reports/export?${query.toString()}`);
  },
};

export const adminApi = {
  listUsers(page = 0, size = 50): Promise<UserDto[]> {
    return apiFetch<UserDto[]>(`/admin/users?page=${page}&size=${size}`);
  },
  updateUser(id: string, body: { role?: UserRole; isActive?: boolean }): Promise<UserDto> {
    return apiFetch<UserDto>(`/admin/users/${encodeURIComponent(id)}`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
  },
  listAuditLog(params: {
    page?: number;
    size?: number;
    actorType?: AuditActorType | '';
    action?: string;
    from?: string;
    to?: string;
  }): Promise<AuditEntryDto[]> {
    const query = new URLSearchParams();
    query.set('page', String(params.page ?? 0));
    query.set('size', String(params.size ?? 50));
    if (params.actorType) query.set('actorType', params.actorType);
    if (params.action?.trim()) query.set('action', params.action.trim());
    if (params.from) query.set('from', params.from);
    if (params.to) query.set('to', params.to);
    return apiFetch<AuditEntryDto[]>(`/admin/audit-log?${query.toString()}`);
  },
};

export const invoicesApi = {
  list(params: InvoiceListParams): Promise<InvoicePageDto> {
    const query = new URLSearchParams();
    query.set('page', String(params.page ?? 0));
    query.set('size', String(params.size ?? 20));
    if (params.status) query.set('status', params.status);
    if (params.q?.trim()) query.set('q', params.q.trim());
    if (params.categoryId) query.set('categoryId', params.categoryId);
    if (params.from) query.set('from', params.from);
    if (params.to) query.set('to', params.to);
    if (params.sort) query.set('sort', params.sort);
    return apiFetch<InvoicePageDto>(`/invoices?${query.toString()}`);
  },
  upload(files: File[]): Promise<UploadResultDto[]> {
    const formData = new FormData();
    for (const file of files) {
      formData.append('files', file);
    }
    return apiFetch<UploadResultDto[]>('/invoices', {
      method: 'POST',
      body: formData,
    });
  },
  detail(id: string): Promise<InvoiceDetailDto> {
    return apiFetch<InvoiceDetailDto>(`/invoices/${encodeURIComponent(id)}`);
  },
  history(id: string): Promise<InvoiceHistoryItemDto[]> {
    return apiFetch<InvoiceHistoryItemDto[]>(`/invoices/${encodeURIComponent(id)}/history`);
  },
  fileBlob(id: string): Promise<{ blob: Blob; contentType: string }> {
    return apiFetchBlob(`/invoices/${encodeURIComponent(id)}/file`);
  },
  updateData(id: string, body: CorrectionRequest): Promise<InvoiceDetailDto> {
    return apiFetch<InvoiceDetailDto>(`/invoices/${encodeURIComponent(id)}/data`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
  },
  approve(id: string): Promise<InvoiceDetailDto> {
    return apiFetch<InvoiceDetailDto>(`/invoices/${encodeURIComponent(id)}/approve`, {
      method: 'POST',
    });
  },
  reject(id: string, reason: string): Promise<InvoiceDetailDto> {
    return apiFetch<InvoiceDetailDto>(`/invoices/${encodeURIComponent(id)}/reject`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ reason }),
    });
  },
  reprocess(id: string): Promise<void> {
    return apiFetch<void>(`/invoices/${encodeURIComponent(id)}/reprocess`, {
      method: 'POST',
    });
  },
  remove(id: string): Promise<void> {
    return apiFetch<void>(`/invoices/${encodeURIComponent(id)}`, {
      method: 'DELETE',
    });
  },
};
