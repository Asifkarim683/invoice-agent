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
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[initialPath]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

describe('Phase 7 Dashboard, Reports, Export, and Admin', () => {
  const adminUser = {
    id: 'admin-1',
    fullName: 'Ada Admin',
    email: 'admin@example.com',
    role: 'ADMIN',
    isActive: true,
    createdAt: '2026-12-01T00:00:00Z',
  };

  beforeEach(() => {
    setAccessToken(null);
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:csv-download'),
      revokeObjectURL: vi.fn(),
    });
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('renders Dashboard stats, top vendors, and Reports fallback on missing narrative', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-adm', expiresInSeconds: 900, user: adminUser });
      }
      if (url.includes('/dashboard/summary')) {
        return jsonResponse({
          month: '2026-12',
          totalSpend: 1450.5,
          invoicesProcessed: 4,
          awaitingReview: 1,
          autoApprovedRate: 0.5,
          spendByCategory: [{ categoryId: 'cat-1', category: 'Software', amount: 1450.5 }],
          spendByMonth: [{ month: '2026-12', amount: 1450.5 }],
          topVendors: [{ vendor: 'Northwind Cloud', amount: 1450.5, invoiceCount: 2 }],
        });
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 5, totalElements: 4, totalPages: 1 });
      }
      if (url.includes('/reports/monthly/') && (!init?.method || init.method === 'GET')) {
        return jsonResponse({ code: 'NOT_FOUND', message: 'Not generated' }, 404);
      }
      if (url.includes('/reports/monthly/') && init?.method === 'POST') {
        return jsonResponse({
          period: '2026-12',
          summary: {
            period: '2026-12',
            currency: 'USD',
            totalSpend: 1450.5,
            previousMonthSpend: 900.0,
            approvedCount: 1,
            autoApprovedCount: 1,
            needsReviewCount: 1,
            rejectedCount: 0,
            byCategory: [{ category: 'Software', amount: 1450.5, invoiceCount: 2 }],
            topVendors: [],
          },
          narrative: null,
          createdAt: '2026-12-02T00:00:00Z',
        });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/');

    const totals = await screen.findAllByText('USD 1450.50');
    expect(totals.length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('50%')).toBeInTheDocument();
    expect(screen.getByText('Northwind Cloud')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Previous month' }));
    await waitFor(() => {
      expect(
        fetchMock.mock.calls.some(([input]) =>
          String(input).includes('/dashboard/summary?month=')
        )
      ).toBe(true);
    });

    fireEvent.click(screen.getByRole('link', { name: 'Reports' }));
    await screen.findByRole('heading', { name: 'Monthly reports' });
    fireEvent.click(screen.getAllByRole('button', { name: 'Generate report' })[0]);

    await screen.findByText('Insights are unavailable right now.');
    expect(screen.getByText('Software')).toBeInTheDocument();
  });

  it('supports Admin Users self-protection, Categories add/duplicate check, and Audit Log filters', async () => {
    let categories: Array<{ id: string; name: string; description: string | null; isActive: boolean }> = [
      { id: 'cat-1', name: 'Travel', description: 'Trips', isActive: true },
    ];

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-adm', expiresInSeconds: 900, user: adminUser });
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({ content: [], page: 0, size: 1, totalElements: 0, totalPages: 0 });
      }
      if (url.includes('/admin/users?')) {
        return jsonResponse([
          adminUser,
          {
            id: 'user-9',
            fullName: 'Ben Staff',
            email: 'ben@example.com',
            role: 'USER',
            isActive: true,
            createdAt: '2026-12-01T00:00:00Z',
          },
        ]);
      }
      if (url.endsWith('/admin/users/user-9') && init?.method === 'PATCH') {
        return jsonResponse({
          id: 'user-9',
          fullName: 'Ben Staff',
          email: 'ben@example.com',
          role: 'REVIEWER',
          isActive: true,
          createdAt: '2026-12-01T00:00:00Z',
        });
      }
      if (url.endsWith('/categories') && (!init?.method || init.method === 'GET')) {
        return jsonResponse(categories);
      }
      if (url.endsWith('/categories') && init?.method === 'POST') {
        const body = JSON.parse(String(init.body)) as { name: string };
        if (body.name === 'Travel') {
          return jsonResponse({ code: 'CATEGORY_EXISTS', message: 'A category with this name already exists.' }, 409);
        }
        const created = { id: 'cat-2', name: body.name, description: null, isActive: true };
        categories = [...categories, created];
        return jsonResponse(created, 201);
      }
      if (url.includes('/admin/audit-log?')) {
        if (url.includes('action=NONE')) {
          return jsonResponse([]);
        }
        return jsonResponse([
          {
            id: 42,
            actorType: 'USER',
            actorId: 'admin-1',
            action: 'CATEGORY_CREATED',
            entityType: 'category',
            entityId: 'cat-2',
            details: { name: 'Freight' },
            createdAt: '2026-12-02T01:00:00Z',
          },
        ]);
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/admin/users');

    await screen.findByText('ben@example.com');
    const selfSelect = screen.getByLabelText('Role for admin@example.com');
    expect(selfSelect).toBeDisabled();

    fireEvent.change(screen.getByLabelText('Role for ben@example.com'), {
      target: { value: 'REVIEWER' },
    });
    const dialog = await screen.findByRole('dialog');
    fireEvent.click(dialog.querySelector('button.btn-primary') as HTMLButtonElement);
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('link', { name: 'Categories' }));
    await screen.findByText('Travel');
    fireEvent.click(screen.getByRole('button', { name: 'Add category' }));
    fireEvent.change(screen.getByLabelText(/Name/i), { target: { value: 'Travel' } });
    const addDialog = await screen.findByRole('dialog');
    fireEvent.click(addDialog.querySelector('button.btn-primary') as HTMLButtonElement);
    await screen.findByText('A category with this name already exists.');

    fireEvent.change(screen.getByLabelText(/Name/i), { target: { value: 'Freight' } });
    fireEvent.click(addDialog.querySelector('button.btn-primary') as HTMLButtonElement);
    await screen.findByText('Freight');

    fireEvent.click(screen.getByRole('link', { name: 'Audit log' }));
    await screen.findByText('CATEGORY_CREATED');
    fireEvent.change(screen.getByLabelText(/Action/i), { target: { value: 'NONE' } });
    await screen.findByText('No events match your filters.');
  });

  it('shows Jump to latest invoice month when selected month has 0 processed invoices and scopes Auto-approved click', async () => {
    const requestedUrls: string[] = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      requestedUrls.push(url);
      if (url.endsWith('/auth/refresh')) {
        return jsonResponse({ accessToken: 'tok-adm', expiresInSeconds: 900, user: adminUser });
      }
      if (url.includes('/dashboard/summary?month=2026-01')) {
        return jsonResponse({
          month: '2026-01',
          totalSpend: 505.64,
          invoicesProcessed: 1,
          awaitingReview: 0,
          autoApprovedRate: 1.0,
          spendByCategory: [],
          spendByMonth: [],
          topVendors: [],
        });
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
      if (url.includes('/categories')) {
        return jsonResponse([]);
      }
      if (url.includes('/invoices?')) {
        return jsonResponse({
          content: [
            {
              id: 'inv-jan',
              originalFilename: 'jan.pdf',
              status: 'AUTO_APPROVED',
              statusReason: null,
              vendorName: 'Northwind Cloud',
              invoiceNumber: 'INV-1',
              invoiceDate: '2026-01-17',
              totalAmount: 505.64,
              currency: 'USD',
              overallConfidence: 0.99,
              categoryName: 'Software',
              uploadedByName: 'Ada Admin',
              blockingIssuesCount: 0,
              createdAt: '2026-12-02T00:00:00Z',
            },
          ],
          page: 0,
          size: 5,
          totalElements: 1,
          totalPages: 1,
        });
      }
      return jsonResponse({}, 404);
    });
    vi.stubGlobal('fetch', fetchMock);

    renderApp('/');
    const jumpBtn = await screen.findByRole('button', { name: 'Jump to 2026-01' });
    fireEvent.click(jumpBtn);

    await screen.findByText('Total spend (2026-01)');
    fireEvent.click(await screen.findByRole('button', { name: /Auto-approved rate/i }));

    await waitFor(() => {
      expect(
        requestedUrls.some(
          (u) => u.includes('status=AUTO_APPROVED') && u.includes('from=2026-01-01') && u.includes('to=2026-01-31')
        )
      ).toBe(true);
    });
  });
});
