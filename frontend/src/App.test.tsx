import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { setAccessToken } from './api/client';
import { App } from './App';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function renderApp(initialPath: string) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {
        retry: false,
      },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[initialPath]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('Phase 6 Frontend Core', () => {
  beforeEach(() => {
    setAccessToken(null);
    localStorage.clear();
    sessionStorage.clear();
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock-preview'),
      revokeObjectURL: vi.fn(),
    });
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('redirects unauthenticated users to login, signs in with memory-only token, and enforces RBAC on /review', async () => {
    const userPayload = {
      id: 'user-1',
      fullName: 'Sam Uploader',
      email: 'sam@example.com',
      role: 'USER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ code: 'UNAUTHORIZED', message: 'No session' }, 401);
      }
      if (url.endsWith('/auth/login') && init?.method === 'POST') {
        return jsonResponse({
          accessToken: 'mem-jwt-token',
          expiresInSeconds: 900,
          user: userPayload,
        });
      }
      if (url.includes('/invoices')) {
        return jsonResponse({
          content: [],
          page: 0,
          size: 20,
          totalElements: 0,
          totalPages: 0,
        });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/review');

    await screen.findByRole('heading', { name: 'Log in' });
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'sam@example.com' } });
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'CorrectPass#2026' } });
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }));

    await screen.findByText('You do not have access to this page.');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    expect(screen.queryByRole('link', { name: /Review queue/i })).not.toBeInTheDocument();
    expect(screen.getByTestId('user-avatar')).toHaveTextContent('SU');
    expect(screen.getByTestId('user-role-pill')).toHaveTextContent('USER');
  });

  it('validates invalid upload files and displays per-file upload results', async () => {
    const reviewer = {
      id: 'rev-1',
      fullName: 'Rita Reviewer',
      email: 'rita@example.com',
      role: 'REVIEWER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-rev', expiresInSeconds: 900, user: reviewer });
      }
      if (url.endsWith('/invoices') && init?.method === 'POST') {
        return jsonResponse(
          [
            { filename: 'valid.pdf', accepted: true, invoiceId: 'inv-100', reason: null },
            { filename: 'bad.png', accepted: false, invoiceId: null, reason: 'Resolution is too low.' },
          ],
          207
        );
      }
      if (url.endsWith('/invoices/inv-100')) {
        return jsonResponse({
          id: 'inv-100',
          status: 'NEEDS_REVIEW',
          vendorName: 'Acme Corp',
          invoiceNumber: 'INV-100',
          invoiceDate: '2026-12-01',
          totalAmount: 120.0,
          currency: 'USD',
          categoryName: 'Software and Subscriptions',
          overallConfidence: 0.94,
          uploadedByName: 'Rita Reviewer',
          uploadedById: 'rev-1',
          createdAt: '2026-12-01T10:00:00Z',
          blockingIssuesCount: 0,
          dueDate: '2026-12-31',
          subtotal: 100.0,
          taxAmount: 20.0,
          fieldConfidence: {},
          statusReason: null,
          lineItems: [],
          validationResults: [],
          version: 1,
          mimeType: 'application/pdf',
          originalFilename: 'valid.pdf',
        });
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/upload');

    await screen.findByRole('heading', { name: 'Upload invoices' });
    const fileInput = screen.getByLabelText('Choose invoice files');

    const badExe = new File(['MZ'], 'payload.exe', { type: 'application/octet-stream' });
    const goodPdf = new File(['%PDF-1.7'], 'valid.pdf', { type: 'application/pdf' });
    fireEvent.change(fileInput, { target: { files: [badExe, goodPdf] } });

    expect(screen.getByText(/payload\.exe: Unsupported file type/i)).toBeInTheDocument();
    expect(screen.getByText('Selected files (1)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Upload' }));

    await screen.findByText('Upload results');
    expect(screen.getByText('Accepted')).toBeInTheDocument();
    expect(screen.getByText('Resolution is too low.')).toBeInTheDocument();
    await screen.findByText('NEEDS_REVIEW');
  });

  it('supports reviewer queue -> detail edit/save -> self-approval block and approve flow', async () => {
    const reviewer = {
      id: 'rev-1',
      fullName: 'Rita Reviewer',
      email: 'rita@example.com',
      role: 'REVIEWER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };

    const invoiceDetail = {
      id: 'inv-200',
      status: 'NEEDS_REVIEW',
      vendorName: 'Northwind Cloud',
      invoiceNumber: 'INV-200',
      invoiceDate: '2026-12-01',
      totalAmount: 160.0,
      currency: 'USD',
      categoryName: 'Travel',
      overallConfidence: 0.85,
      uploadedByName: 'Sam Uploader',
      uploadedById: 'user-other',
      createdAt: '2026-12-01T08:00:00Z',
      blockingIssuesCount: 1,
      dueDate: '2026-12-31',
      subtotal: 100.0,
      taxAmount: 10.0,
      fieldConfidence: { total_amount: 0.72 },
      statusReason: null,
      lineItems: [
        {
          lineNo: 1,
          description: 'Cloud Hosting',
          quantity: 1,
          unitPrice: 100,
          lineTotal: 100,
          categoryId: 'cat-1',
          categoryConfidence: 0.8,
        },
      ],
      validationResults: [
        {
          ruleCode: 'TOTAL_MISMATCH',
          severity: 'BLOCKING',
          passed: false,
          message: 'Subtotal plus tax (110.00) differs from total (160.00).',
        },
      ],
      version: 1,
      mimeType: 'application/pdf',
      originalFilename: 'inv-200.pdf',
    };

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-rev', expiresInSeconds: 900, user: reviewer });
      }
      if (url.endsWith('/categories')) {
        return jsonResponse([
          { id: 'cat-1', name: 'Travel', description: null, isActive: true },
          { id: 'cat-2', name: 'Software and Subscriptions', description: null, isActive: true },
        ]);
      }
      if (url.endsWith('/invoices/inv-200/file')) {
        return new Response(new Blob(['%PDF-1.7'], { type: 'application/pdf' }), {
          status: 200,
          headers: { 'Content-Type': 'application/pdf' },
        });
      }
      if (url.endsWith('/invoices/inv-200/data') && init?.method === 'PATCH') {
        return jsonResponse({
          ...invoiceDetail,
          totalAmount: 110.0,
          validationResults: [
            {
              ruleCode: 'TOTAL_MISMATCH',
              severity: 'BLOCKING',
              passed: true,
              message: 'Subtotal plus tax matches total.',
            },
          ],
          version: 2,
        });
      }
      if (url.endsWith('/invoices/inv-200/approve') && init?.method === 'POST') {
        return jsonResponse({
          ...invoiceDetail,
          status: 'APPROVED',
          totalAmount: 110.0,
          validationResults: [
            {
              ruleCode: 'TOTAL_MISMATCH',
              severity: 'BLOCKING',
              passed: true,
              message: 'Subtotal plus tax matches total.',
            },
          ],
          version: 3,
        });
      }
      if (url.endsWith('/invoices/inv-200')) {
        return jsonResponse(invoiceDetail);
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({
          content: [
            {
              id: 'inv-200',
              status: 'NEEDS_REVIEW',
              vendorName: 'Northwind Cloud',
              invoiceNumber: 'INV-200',
              invoiceDate: '2026-12-01',
              totalAmount: 160.0,
              currency: 'USD',
              categoryName: 'Travel',
              overallConfidence: 0.85,
              uploadedByName: 'Sam Uploader',
              createdAt: '2026-12-01T08:00:00Z',
              blockingIssuesCount: 1,
            },
          ],
          page: 0,
          size: 50,
          totalElements: 1,
          totalPages: 1,
        });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/review');

    await screen.findByRole('heading', { name: 'Review queue' });
    fireEvent.click(await screen.findByRole('button', { name: 'Open next' }));

    await screen.findByRole('heading', { name: 'Northwind Cloud' });
    const approveBtn = screen.getByRole('button', { name: 'Approve' });
    expect(approveBtn).toBeDisabled();

    const totalInput = screen.getByLabelText(/Total amount/i);
    expect(totalInput).toHaveClass('input-warning');
    fireEvent.change(totalInput, { target: { value: '110' } });

    const saveBtn = screen.getByRole('button', { name: 'Save changes' });
    expect(saveBtn).toBeEnabled();
    fireEvent.click(saveBtn);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Approve' })).toBeEnabled();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Approve' }));
    const confirmDialog = await screen.findByRole('dialog');
    fireEvent.click(
      confirmDialog.querySelector('button.btn-primary') as HTMLButtonElement
    );

    await screen.findByText('APPROVED');
  });

  it('shows session-expired modal when refresh fails after an active session', async () => {
    const userPayload = {
      id: 'user-1',
      fullName: 'Sam Uploader',
      email: 'sam@example.com',
      role: 'USER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };
    let refreshedOnce = false;

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        if (!refreshedOnce) {
          refreshedOnce = true;
          return jsonResponse({ accessToken: 'initial-tok', expiresInSeconds: 900, user: userPayload });
        }
        return jsonResponse({ code: 'SESSION_EXPIRED', message: 'Expired' }, 401);
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ code: 'UNAUTHORIZED', message: 'Expired access token' }, 401);
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/invoices');

    await screen.findByText('Your session has expired');
    expect(screen.getByRole('dialog')).toBeInTheDocument();
  });

  it('registers a new account and handles invoices list filter empty state', async () => {
    const userPayload = {
      id: 'user-2',
      fullName: 'Alex User',
      email: 'alex@example.com',
      role: 'USER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };
    let loggedIn = false;

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return loggedIn
          ? jsonResponse({ accessToken: 'tok-user', expiresInSeconds: 900, user: userPayload })
          : jsonResponse({ code: 'UNAUTHORIZED', message: 'No session' }, 401);
      }
      if (url.endsWith('/auth/register') && init?.method === 'POST') {
        return new Response(null, { status: 201 });
      }
      if (url.endsWith('/auth/login') && init?.method === 'POST') {
        loggedIn = true;
        return jsonResponse({ accessToken: 'tok-user', expiresInSeconds: 900, user: userPayload });
      }
      if (url.endsWith('/categories')) {
        return jsonResponse([]);
      }
      if (url.includes('/dashboard/summary')) {
        return jsonResponse({
          month: '2026-12',
          totalSpend: 0,
          invoicesProcessed: 0,
          awaitingReview: 0,
          autoApprovedRate: 0,
          spendByCategory: [],
          spendByMonth: [],
          topVendors: [],
        });
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/register');
    await screen.findByRole('heading', { name: 'Create account' });

    fireEvent.change(screen.getByLabelText(/Full name/i), { target: { value: 'Alex User' } });
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'alex@example.com' } });
    fireEvent.change(screen.getByLabelText(/^Password/i), { target: { value: 'ValidPass#2026' } });
    fireEvent.change(screen.getByLabelText(/Confirm password/i), { target: { value: 'ValidPass#2026' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create account' }));

    await screen.findByRole('heading', { name: 'Log in' });
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'alex@example.com' } });
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'ValidPass#2026' } });
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }));

    await screen.findByRole('heading', { name: 'Dashboard' });
    fireEvent.click(screen.getByRole('link', { name: 'Invoices' }));
    await screen.findByText('No invoices yet');

    fireEvent.change(screen.getByPlaceholderText('Vendor or invoice number'), { target: { value: 'MISSING-INV' } });
    fireEvent.click(screen.getByRole('button', { name: 'Apply' }));
    await screen.findByText('No invoices match your filters');
  });

  it('blocks reviewer self-approval, handles 409 version conflict, reject validation, and history tab', async () => {
    const reviewer = {
      id: 'rev-1',
      fullName: 'Rita Reviewer',
      email: 'rita@example.com',
      role: 'REVIEWER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };

    const detail = {
      id: 'inv-self',
      status: 'NEEDS_REVIEW',
      vendorName: 'Self Uploaded Co',
      invoiceNumber: 'INV-SELF-1',
      invoiceDate: '2026-12-01',
      totalAmount: 100.0,
      currency: 'USD',
      categoryName: 'Travel',
      overallConfidence: 0.96,
      uploadedByName: 'Rita Reviewer',
      uploadedById: 'rev-1',
      createdAt: '2026-12-01T08:00:00Z',
      blockingIssuesCount: 0,
      dueDate: '2026-12-31',
      subtotal: 90.0,
      taxAmount: 10.0,
      fieldConfidence: {},
      statusReason: null,
      lineItems: [],
      validationResults: [],
      version: 1,
      mimeType: 'image/png',
      originalFilename: 'self.png',
    };

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-rev', expiresInSeconds: 900, user: reviewer });
      }
      if (url.endsWith('/categories')) {
        return jsonResponse([]);
      }
      if (url.endsWith('/invoices/inv-self/file')) {
        return new Response(new Blob(['png'], { type: 'image/png' }), {
          status: 200,
          headers: { 'Content-Type': 'image/png' },
        });
      }
      if (url.endsWith('/invoices/inv-self/history')) {
        return jsonResponse([
          {
            timestamp: '2026-12-01T08:00:00Z',
            source: 'AUDIT',
            actor: 'USER',
            title: 'INVOICE_UPLOADED',
            details: 'mimeType: image/png',
          },
        ]);
      }
      if (url.endsWith('/invoices/inv-self/data') && init?.method === 'PATCH') {
        return jsonResponse({ code: 'VERSION_CONFLICT', message: 'Conflict' }, 409);
      }
      if (url.endsWith('/invoices/inv-self/reject') && init?.method === 'POST') {
        return jsonResponse({
          ...detail,
          status: 'REJECTED',
          statusReason: 'Incorrect billing period',
        });
      }
      if (url.endsWith('/invoices/inv-self')) {
        return jsonResponse(detail);
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/invoices/inv-self');

    await screen.findByRole('heading', { name: 'Self Uploaded Co' });
    const approveBtn = screen.getByRole('button', { name: 'Approve' });
    expect(approveBtn).toBeDisabled();
    expect(approveBtn.parentElement).toHaveAttribute('title', 'You cannot approve your own upload.');

    fireEvent.click(screen.getByRole('tab', { name: 'History' }));
    await screen.findByText('INVOICE_UPLOADED');

    fireEvent.click(screen.getByRole('tab', { name: 'Data' }));
    fireEvent.change(screen.getByLabelText(/Vendor name/i), { target: { value: 'Updated Co' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save changes' }));
    await screen.findByText('This invoice was changed by someone else. Reload to continue.');

    fireEvent.click(screen.getByRole('button', { name: 'Reject' }));
    const dialog = await screen.findByRole('dialog');
    fireEvent.change(screen.getByLabelText(/Rejection reason/i), { target: { value: 'no' } });
    fireEvent.click(dialog.querySelector('button.btn-danger') as HTMLButtonElement);
    await screen.findByText('Reason must be at least 5 characters.');

    fireEvent.change(screen.getByLabelText(/Rejection reason/i), {
      target: { value: 'Incorrect billing period' },
    });
    fireEvent.click(dialog.querySelector('button.btn-danger') as HTMLButtonElement);
    await screen.findByText('REJECTED');
  });

  it('shows popup error toasts and inline errors on wrong credentials and 423 lockout', async () => {
    let attempts = 0;
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ code: 'UNAUTHORIZED', message: 'No session' }, 401);
      }
      if (url.endsWith('/auth/login') && init?.method === 'POST') {
        attempts += 1;
        if (attempts >= 2) {
          return jsonResponse(
            { code: 'ACCOUNT_LOCKED', message: 'Too many attempts. Try again in 15 minutes.' },
            423
          );
        }
        return jsonResponse(
          { code: 'AUTH_FAILED', message: 'Email or password is incorrect.' },
          401
        );
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/login');

    await screen.findByRole('heading', { name: 'Log in' });
    fireEvent.change(screen.getByLabelText(/Email/i), { target: { value: 'user@example.com' } });
    fireEvent.change(screen.getByLabelText(/Password/i), { target: { value: 'WrongPass#1' } });
    fireEvent.click(screen.getByRole('button', { name: 'Log in' }));

    const badCreds = await screen.findAllByText('Email or password is incorrect.');
    expect(badCreds.length).toBeGreaterThanOrEqual(2);

    fireEvent.click(screen.getByRole('button', { name: 'Log in' }));
    const lockedMsgs = await screen.findAllByText('Too many attempts. Try again in 15 minutes.');
    expect(lockedMsgs.length).toBeGreaterThanOrEqual(2);
  });

  it('toggles password visibility on login and updates live registration password checklist', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      if (String(input).endsWith('/auth/refresh')) {
        return jsonResponse({ code: 'UNAUTHORIZED', message: 'No session' }, 401);
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/login');
    const pwInput = (await screen.findByLabelText(/Password/i)) as HTMLInputElement;
    expect(pwInput.type).toBe('password');

    const toggleBtn = screen.getByRole('button', { name: 'Reveal entered text' });
    fireEvent.click(toggleBtn);
    expect(pwInput.type).toBe('text');
    fireEvent.click(screen.getByRole('button', { name: 'Hide entered text' }));
    expect(pwInput.type).toBe('password');

    fireEvent.click(screen.getByRole('link', { name: 'Register' }));
    await screen.findByRole('heading', { name: 'Create account' });

    const lenReq = screen.getByText('At least 10 characters').closest('li');
    const matchReq = screen.getByText('Passwords match').closest('li');
    expect(lenReq).toHaveAttribute('data-met', 'false');
    expect(matchReq).toHaveAttribute('data-met', 'false');

    fireEvent.change(screen.getByLabelText(/^Password/i), { target: { value: 'SecurePass#2026' } });
    fireEvent.change(screen.getByLabelText(/Confirm password/i), {
      target: { value: 'SecurePass#2026' },
    });

    expect(lenReq).toHaveAttribute('data-met', 'true');
    expect(matchReq).toHaveAttribute('data-met', 'true');
  });

  it('supports Invoices status filter chips, date presets, and Review Queue Ready/blocking pills', async () => {
    const reviewer = {
      id: 'rev-1',
      fullName: 'Rita Reviewer',
      email: 'rita@example.com',
      role: 'REVIEWER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };
    const requestedUrls: string[] = [];

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      requestedUrls.push(url);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-rev', expiresInSeconds: 900, user: reviewer });
      }
      if (url.endsWith('/categories')) {
        return jsonResponse([]);
      }
      if (url.includes('/invoices?') && url.includes('status=NEEDS_REVIEW') && url.includes('sort=asc')) {
        return jsonResponse({
          content: [
            {
              id: 'inv-ready',
              originalFilename: 'ready.pdf',
              status: 'NEEDS_REVIEW',
              statusReason: null,
              vendorName: 'Ready Vendor',
              invoiceNumber: 'R-1',
              invoiceDate: '2026-12-01',
              totalAmount: 50,
              currency: 'USD',
              overallConfidence: 0.96,
              categoryName: 'Software',
              uploadedByName: 'Alex',
              blockingIssuesCount: 0,
              createdAt: '2026-12-01T10:00:00Z',
            },
            {
              id: 'inv-blocked',
              originalFilename: 'blocked.pdf',
              status: 'NEEDS_REVIEW',
              statusReason: null,
              vendorName: 'Blocked Vendor',
              invoiceNumber: 'B-1',
              invoiceDate: '2026-12-01',
              totalAmount: 90,
              currency: 'USD',
              overallConfidence: 0.81,
              categoryName: 'Software',
              uploadedByName: 'Alex',
              blockingIssuesCount: 2,
              createdAt: '2026-12-01T10:00:00Z',
            },
          ],
          page: 0,
          size: 50,
          totalElements: 2,
          totalPages: 1,
        });
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/invoices');
    await screen.findByRole('heading', { name: 'Invoices' });

    fireEvent.click(screen.getByRole('button', { name: 'Needs review' }));
    await waitFor(() => {
      expect(requestedUrls.some((u) => u.includes('status=NEEDS_REVIEW'))).toBe(true);
    });

    fireEvent.click(screen.getByRole('button', { name: 'Last 30 days' }));
    await waitFor(() => {
      expect(requestedUrls.some((u) => u.includes('from=') && u.includes('to='))).toBe(true);
    });

    fireEvent.click(screen.getByRole('link', { name: /Review queue/i }));
    await screen.findByText('Ready');
    expect(screen.getByText('2 blocking')).toBeInTheDocument();
  });

  it('shows inline validation jump and single sticky Save/Discard bar on InvoiceDetailPage', async () => {
    const reviewer = {
      id: 'rev-1',
      fullName: 'Rita Reviewer',
      email: 'rita@example.com',
      role: 'REVIEWER',
      isActive: true,
      createdAt: '2026-12-01T10:00:00Z',
    };

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-rev', expiresInSeconds: 900, user: reviewer });
      }
      if (url.endsWith('/categories')) {
        return jsonResponse([]);
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
      }
      if (url.endsWith('/invoices/inv-det/file')) {
        return new Response(new Blob(['%PDF-1.7'], { type: 'application/pdf' }), {
          status: 200,
          headers: { 'Content-Type': 'application/pdf' },
        });
      }
      if (url.endsWith('/invoices/inv-det')) {
        return jsonResponse({
          id: 'inv-det',
          uploadedById: 'user-other',
          uploadedByName: 'Sam Uploader',
          originalFilename: 'inv.pdf',
          mimeType: 'application/pdf',
          fileSizeBytes: 100,
          status: 'NEEDS_REVIEW',
          statusReason: null,
          overallConfidence: 0.85,
          reviewedByName: null,
          reviewedAt: null,
          version: 1,
          createdAt: '2026-12-01T10:00:00Z',
          vendorName: 'Vendor One',
          invoiceNumber: 'INV-1',
          invoiceDate: '2026-12-01',
          dueDate: '2026-12-31',
          currency: 'USD',
          subtotal: 100,
          taxAmount: 0,
          totalAmount: 120,
          categoryId: null,
          categoryName: null,
          fieldConfidence: {},
          lineItems: [],
          validationResults: [
            {
              ruleCode: 'TOTAL_MISMATCH',
              severity: 'BLOCKING',
              passed: false,
              message: 'Total differs from subtotal plus tax.',
            },
          ],
        });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/invoices/inv-det');
    await screen.findByText('Total differs from subtotal plus tax.');

    fireEvent.click(screen.getByRole('button', { name: 'View all validation details' }));
    expect(screen.getByRole('tab', { name: /Validation/i })).toHaveAttribute('aria-selected', 'true');

    fireEvent.click(screen.getByRole('tab', { name: 'Data' }));
    const vendorInput = screen.getByLabelText(/Vendor name/i) as HTMLInputElement;
    fireEvent.change(vendorInput, { target: { value: 'Changed Vendor' } });

    await screen.findByText('Unsaved changes');
    expect(screen.getAllByRole('button', { name: 'Save changes' })).toHaveLength(1);

    fireEvent.click(screen.getByRole('button', { name: 'Discard changes' }));
    expect(vendorInput.value).toBe('Vendor One');
    expect(screen.queryByText('Unsaved changes')).not.toBeInTheDocument();
  });
});
