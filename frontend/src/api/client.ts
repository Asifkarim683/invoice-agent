import type { ApiErrorBody, TokenResponse } from './types';

const API_BASE = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/+$/, '') || '/api/v1';

// In-memory token store only (never localStorage/sessionStorage per security rules).
let inMemoryAccessToken: string | null = null;
let sessionExpiredHandler: (() => void) | null = null;
let forbiddenHandler: (() => void) | null = null;
let inflightRefresh: Promise<TokenResponse | null> | null = null;

export function getAccessToken(): string | null {
  return inMemoryAccessToken;
}

export function setAccessToken(token: string | null): void {
  inMemoryAccessToken = token;
}

export function registerAuthHandlers(handlers: {
  onSessionExpired: () => void;
  onForbidden: () => void;
}): void {
  sessionExpiredHandler = handlers.onSessionExpired;
  forbiddenHandler = handlers.onForbidden;
}

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;
  readonly traceId: string | null;
  readonly isNetworkError: boolean;

  constructor(
    message: string,
    status: number,
    code: string,
    traceId: string | null = null,
    isNetworkError = false
  ) {
    super(message);
    this.name = 'ApiClientError';
    this.status = status;
    this.code = code;
    this.traceId = traceId;
    this.isNetworkError = isNetworkError;
  }
}

export async function refreshAccessToken(triggerExpiryOnFail: boolean): Promise<TokenResponse | null> {
  if (inflightRefresh) {
    return inflightRefresh;
  }

  inflightRefresh = (async () => {
    try {
      const response = await fetch(`${API_BASE}/auth/refresh`, {
        method: 'POST',
        credentials: 'include',
      });
      if (!response.ok) {
        setAccessToken(null);
        if (triggerExpiryOnFail && sessionExpiredHandler) {
          sessionExpiredHandler();
        }
        return null;
      }
      const data = (await response.json()) as TokenResponse;
      setAccessToken(data.accessToken);
      return data;
    } catch {
      setAccessToken(null);
      return null;
    } finally {
      inflightRefresh = null;
    }
  })();

  return inflightRefresh;
}

interface ApiRequestOptions extends RequestInit {
  skipAuth?: boolean;
  skipRefreshOn401?: boolean;
}

async function rawFetch(path: string, options: ApiRequestOptions): Promise<Response> {
  const headers = new Headers(options.headers);
  if (!options.skipAuth && inMemoryAccessToken) {
    headers.set('Authorization', `Bearer ${inMemoryAccessToken}`);
  }
  const url = path.startsWith('http') ? path : `${API_BASE}${path}`;
  try {
    return await fetch(url, {
      ...options,
      headers,
      credentials: 'include',
    });
  } catch {
    throw new ApiClientError(
      'Unable to reach the server. Check your connection and try again.',
      0,
      'NETWORK_ERROR',
      null,
      true
    );
  }
}

async function parseErrorResponse(response: Response): Promise<ApiClientError> {
  let body: ApiErrorBody | null = null;
  try {
    body = (await response.json()) as ApiErrorBody;
  } catch {
    body = null;
  }
  const traceId = body?.traceId ?? null;
  const code = body?.code ?? `HTTP_${response.status}`;
  if (response.status >= 500) {
    return new ApiClientError(
      'Something went wrong. Please try again.',
      response.status,
      code,
      traceId
    );
  }
  const message = body?.message || 'Request could not be completed.';
  return new ApiClientError(message, response.status, code, traceId);
}

export async function apiFetch<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  let response = await rawFetch(path, options);

  if (response.status === 401 && !options.skipRefreshOn401) {
    const refreshed = await refreshAccessToken(Boolean(inMemoryAccessToken));
    if (refreshed?.accessToken) {
      response = await rawFetch(path, options);
    }
  }

  if (response.status === 403 && !options.skipAuth && forbiddenHandler) {
    // Let callers inspect specific 403 error codes (e.g. SELF_APPROVAL_FORBIDDEN) if they catch,
    // while navigation-level 403s can redirect via handler if desired.
  }

  if (!response.ok) {
    throw await parseErrorResponse(response);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}

export async function apiFetchBlob(path: string): Promise<{ blob: Blob; contentType: string }> {
  let response = await rawFetch(path, {});
  if (response.status === 401) {
    const refreshed = await refreshAccessToken(Boolean(inMemoryAccessToken));
    if (refreshed?.accessToken) {
      response = await rawFetch(path, {});
    }
  }
  if (!response.ok) {
    throw await parseErrorResponse(response);
  }
  const blob = await response.blob();
  const contentType = response.headers.get('Content-Type') || blob.type || 'application/octet-stream';
  return { blob, contentType };
}
