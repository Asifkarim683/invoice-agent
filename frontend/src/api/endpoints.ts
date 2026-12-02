import { apiFetch, apiFetchBlob } from './client';
import type {
  CategoryDto,
  CorrectionRequest,
  InvoiceDetailDto,
  InvoiceHistoryItemDto,
  InvoicePageDto,
  InvoiceStatus,
  TokenResponse,
  UploadResultDto,
  UserDto,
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
