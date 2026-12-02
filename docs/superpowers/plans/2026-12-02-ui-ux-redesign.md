# UI and UX Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade the frontend's visual polish, navigation clarity, and daily workflow usability across all screens while keeping backend APIs, security controls, and dependencies unchanged.

**Architecture:** Introduce minimal depth/surface tokens (`tokens.css`) and a zero-dependency SVG icon module (`Icons.tsx`), enhance the responsive `AppShell` (sidebar icons, tablet icon rail, topbar user chip), and layer usability shortcuts (password visibility toggles, month steppers, quick filter pills/presets, inline validation banner, sticky dirty save bar, and PDF preview controls) onto existing React Query pages without changing routes, backend contracts, or existing ARIA/test labels.

**Tech Stack:** React 18, TypeScript (`strict`), React Router 6, TanStack Query v5, Recharts, Vitest + React Testing Library, plain CSS custom properties.

**Spec:** [2026-12-02-ui-ux-redesign-design.md](file:///d:/SELF/Invoice%20and%20Expense%20Processing%20Agent%20System/docs/superpowers/specs/2026-12-02-ui-ux-redesign-design.md)

## Global Constraints

- Zero backend Java (`backend/`) or Python agent (`agents/`) modifications.
- Zero new third-party npm packages (`frontend/package.json` stays untouched).
- Light theme only using CSS variables from `frontend/src/styles/tokens.css` (no raw hex values inside TSX files).
- Zero `dangerouslySetInnerHTML`, zero tokens in `localStorage`/`sessionStorage`, no emojis in UI copy or docs.
- Keep all existing accessible form labels, button texts, and ARIA semantics used by `App.test.tsx` and `Phase7.test.tsx`.

## Review Focus

- `getByLabelText(/Password/i)` collision: password visibility toggle buttons must use `aria-label="Reveal entered text"` / `"Hide entered text"` so Testing Library queries match only the `<input>`.
- Duplicate `"Save changes"` button collision: when `isDirty` is true on `InvoiceDetailPage`, render `"Save changes"` only inside the sticky bottom bar and hide the header Save button.
- Blob preview cleanup: `<a href={previewUrl} target="_blank" download={...}>` in `InvoiceDetailPage` must render only when `previewUrl` is an authorized non-null `blob:` URL created from `invoicesApi.fileBlob(id)`.
- Year boundary rollover in `shiftYearMonth`: `2026-01` stepped `-1` must produce `2025-12`, and `2026-12` stepped `+1` must produce `2027-01`.
- Mobile (`<= 768px`) and tablet (`769px-1024px`) layout: tablet rail must keep nav text accessible (`sr-only` style) without horizontal overflow, and mobile touch targets remain >= 44px.

---

### Task 1: Design Tokens, Built-In Icons, and Shell Upgrade

**Files:**
- Modify: `frontend/src/styles/tokens.css`
- Create: `frontend/src/components/Icons.tsx`
- Modify: `frontend/src/components/AppShell.tsx`
- Modify: `frontend/src/styles/app.css`
- Modify: `docs/design.md`
- Test: `frontend/src/App.test.tsx`

**Interfaces:**
- Produces: `Icons.tsx` exports (`NavIcon`, `DashboardIcon`, `UploadIcon`, `InvoicesIcon`, `ReviewIcon`, `ReportsIcon`, `CategoriesIcon`, `UsersIcon`, `AuditIcon`, `MenuIcon`, `LogoutIcon`, `ChevronLeftIcon`, `ChevronRightIcon`, `EyeIcon`, `EyeOffIcon`, `ExternalLinkIcon`, `DownloadIcon`, `AlertCircleIcon`, `CheckCircleIcon`, `XIcon`, `SearchIcon`, `DollarIcon`, `ClockIcon`).

- [ ] **Step 1: Add UI shell & avatar assertion in `frontend/src/App.test.tsx`**

Verify topbar user initials/role pill (`Sam Uploader` -> initials `SU`, role badge `USER`) and sidebar brand mark render in `AppShell`.

- [ ] **Step 2: Run Vitest to confirm new assertion fails before implementation**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: FAIL on missing initials/brand elements.

- [ ] **Step 3: Add surface/elevation tokens to `tokens.css` and `docs/design.md`**

Add `--color-surface-subtle: #F8FAFC`, `--color-border-strong: #CBD5E1`, `--shadow-card`, `--shadow-card-hover`, and `--radius-card: 10px` (preserving all existing tokens).

- [ ] **Step 4: Create `frontend/src/components/Icons.tsx` and upgrade `AppShell.tsx` + `app.css`**

- Render crisp `18px` SVG icons (`aria-hidden="true"`) beside every sidebar link and mobile `Menu` / `Log out`.
- Add branded sidebar header, active left accent indicator, tablet `769px-1024px` icon rail (`.nav-label` visually hidden cleanly without removing accessible link text), mobile topbar brand label, and topbar user chip with initials avatar + styled role badge.
- Apply refined `.card`, `.banner`, `.badge`, `.data-table`, and `.btn` styling in `app.css`.

- [ ] **Step 5: Run Vitest and build to verify Task 1 passes**

Run: `cd frontend; npm run build; npx vitest run src/App.test.tsx`
Expected: PASS.

---

### Task 2: Auth Framing, Password Visibility Toggles, and Registration Checklist

**Files:**
- Modify: `frontend/src/pages/LoginPage.tsx`
- Modify: `frontend/src/pages/RegisterPage.tsx`
- Modify: `frontend/src/styles/app.css`
- Test: `frontend/src/App.test.tsx`

**Interfaces:**
- Consumes: `EyeIcon`, `EyeOffIcon`, `InvoicesIcon`, `CheckCircleIcon` from `frontend/src/components/Icons.tsx`.

- [ ] **Step 1: Write failing unit tests in `frontend/src/App.test.tsx`**

Test:
1. Clicking `"Reveal entered text"` on `LoginPage` switches `#password` (or `getByLabelText(/Password/i)`) from `type="password"` to `type="text"`, and clicking `"Hide entered text"` reverts it.
2. On `RegisterPage`, typing a 10+ char matching password turns `"At least 10 characters"` and `"Passwords match"` requirements into met state (`data-met="true"`).

- [ ] **Step 2: Run Vitest to verify failure**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Update `LoginPage.tsx`, `RegisterPage.tsx`, and auth CSS in `app.css`**

- Add subtle top canvas tint, `Invoice Agent` brand badge above `Log in` / `Create account`.
- Wrap password inputs in `.password-field-wrap` with trailing toggle button (`aria-pressed`, `aria-label="Reveal entered text"` / `"Hide entered text"`).
- Update `RegisterPage` helper text to `"Use 10 to 128 characters."` and add the 2-item live checklist.

- [ ] **Step 4: Run Vitest to verify pass**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: PASS.

---

### Task 3: Month Stepper Helpers, Dashboard KPI Cards, and Reports Polish

**Files:**
- Modify: `frontend/src/utils/download.ts`
- Modify: `frontend/src/pages/DashboardPage.tsx`
- Modify: `frontend/src/pages/ReportsPage.tsx`
- Modify: `frontend/src/styles/app.css`
- Test: `frontend/src/Phase7.test.tsx`

**Interfaces:**
- Produces: `shiftYearMonth(period: string, deltaMonths: number): string` and `datePresetRange(preset: 'this-month' | 'last-30-days'): { from: string; to: string }` in `frontend/src/utils/download.ts`.
- Consumes: `ChevronLeftIcon`, `ChevronRightIcon`, `DollarIcon`, `InvoicesIcon`, `ClockIcon`, `CheckCircleIcon` from `Icons.tsx`.

- [ ] **Step 1: Write failing tests in `frontend/src/Phase7.test.tsx`**

Test `shiftYearMonth('2026-01', -1) === '2025-12'`, `shiftYearMonth('2026-12', 1) === '2027-01'`, and clicking `"Previous month"` on `DashboardPage` triggers a `/dashboard/summary?month=...` fetch for the prior month.

- [ ] **Step 2: Run Vitest to verify failure**

Run: `cd frontend; npx vitest run src/Phase7.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement `shiftYearMonth`, `datePresetRange`, and polish `DashboardPage.tsx` & `ReportsPage.tsx`**

- Add Previous/Next month icon buttons cleanly aligned beside `<TextInput label="Month" type="month" />` on Dashboard and Reports.
- Add KPI icon chips, subtle accent bars, and helpful context subtitles on Dashboard stat cards.
- Add subtle left teal accent framing on `Executive insights` in `ReportsPage`.

- [ ] **Step 4: Run Vitest to verify pass**

Run: `cd frontend; npx vitest run src/Phase7.test.tsx`
Expected: PASS.

---

### Task 4: Invoices Quick Filter Pills, Date Presets, and Review Queue Triage

**Files:**
- Modify: `frontend/src/pages/InvoicesListPage.tsx`
- Modify: `frontend/src/pages/ReviewQueuePage.tsx`
- Modify: `frontend/src/styles/app.css`
- Test: `frontend/src/App.test.tsx`

**Interfaces:**
- Consumes: `datePresetRange` from `utils/download.ts`, `SearchIcon`, `XIcon`, `ChevronRightIcon` from `Icons.tsx`.

- [ ] **Step 1: Write failing tests in `frontend/src/App.test.tsx`**

Test:
1. Clicking `"Needs review"` quick status chip on `/invoices` updates filter query to include `status=NEEDS_REVIEW`, and clicking `"Last 30 days"` populates `from`/`to` dates.
2. On `/review`, items with `blockingIssuesCount === 0` show a `"Ready"` badge while items with blocking failures show `"N blocking"`.

- [ ] **Step 2: Run Vitest to verify failure**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement filter chips, presets, search clear, and review queue pills**

- Keep `<SelectInput label="Status" />` synchronized with URL `status`, add status pill strip (`All`, `Needs review`, `Auto-approved`, `Approved`, `Rejected`, `Failed`), `"This month"` / `"Last 30 days"` quick preset buttons, inline `"Clear search"` button, and active filter count label.
- Add summary strip and semantic `Ready` / `N blocking` pills plus row-end `Review` button in `ReviewQueuePage.tsx`.

- [ ] **Step 4: Run Vitest to verify pass**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: PASS.

---

### Task 5: Upload Ergonomics, Invoice Detail Workspace, and Admin Polish

**Files:**
- Modify: `frontend/src/pages/UploadPage.tsx`
- Modify: `frontend/src/pages/InvoiceDetailPage.tsx`
- Modify: `frontend/src/pages/AdminCategoriesPage.tsx`
- Modify: `frontend/src/pages/AdminAuditLogPage.tsx`
- Modify: `frontend/src/styles/app.css`
- Test: `frontend/src/App.test.tsx`, `frontend/src/Phase7.test.tsx`

**Interfaces:**
- Consumes: `UploadCloudIcon`, `ExternalLinkIcon`, `DownloadIcon`, `AlertCircleIcon`, `XIcon` from `Icons.tsx`.

- [ ] **Step 1: Write failing tests in `frontend/src/App.test.tsx`**

Test:
1. On `InvoiceDetailPage` with a failing blocking validation rule, an inline validation banner appears above the workspace; clicking `"View all validation details"` switches to the `Validation` tab.
2. Editing a field reveals the sticky dirty bar with `"Unsaved changes"`, `"Discard changes"`, and exactly ONE `"Save changes"` button in the DOM; clicking `"Discard changes"` reverts the edit cleanly.

- [ ] **Step 2: Run Vitest to verify failure**

Run: `cd frontend; npx vitest run src/App.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement Upload, Invoice Detail, and Admin upgrades**

- `UploadPage`: icon-badged dropzone with format/limit pills, `"Clear all"` queued button, processing count progress banner (`Processing X of Y invoices...`), and row `"Open"` link when settled.
- `InvoiceDetailPage`: inline failed-validation callout above grid with `"View all validation details"` button; PDF preview `"Open in new tab"` and `"Download"` actions bound strictly to safe authorized `blob:` `previewUrl`; single `"Save changes"` button moving cleanly into the sticky bottom dirty bar alongside `"Discard changes"` when `isDirty` is true.
- `AdminCategoriesPage` & `AdminAuditLogPage`: header count badge and `"Clear filters"` action on Audit Log.

- [ ] **Step 4: Run full frontend build + Vitest + live verification**

Run:
1. `cd frontend; npm run build; npm test`
2. Verify all 5 tasks in live Chromium (`http://localhost:5173`) across desktop (`1280x800`), tablet (`768x1024`), and mobile (`360x780`).
Expected: Build clean (`0` TS errors), all Vitest tests pass (`0` failures), live browser verification passes with zero console/layout issues.
