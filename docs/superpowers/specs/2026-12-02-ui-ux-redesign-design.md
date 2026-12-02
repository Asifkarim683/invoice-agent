# UI and UX Redesign Specification (Approach A: Refined SaaS Polish and Usability Pass)

Date: 2026-12-02
Status: Draft pending user approval
Owner: Frontend (`frontend/`, `docs/design.md`)

## 1. Intent and Why

The application already delivers complete backend workflows, Gemini extraction/categorization/reporting, and role-based security, and has passed end-to-end live QA. However, the current frontend looks plain and utilitarian: text-only navigation without icons, flat uniform cards with minimal visual hierarchy, generic form-heavy filtering, and extra tab-switching friction during invoice triage.

This redesign upgrades both **visual professionalism** and **everyday workflow speed** across all screens so the product feels cohesive, scannable, and effortless to operate.

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- Replace the plain utility aesthetic with crisp SaaS typography, surface elevation, icon-assisted navigation, and clear visual hierarchy.
- Reduce clicks and cognitive load in the core daily tasks: logging in, filtering invoices, monitoring monthly spend, uploading batches, and resolving validation failures on Invoice Detail.
- Fulfill every layout commitment already documented in `docs/design.md` (including the tablet `768px-1024px` icon rail collapse).
- Keep all accessibility guarantees intact: WCAG AA contrast (>= 4.5:1), 2px visible focus rings, keyboard-only navigation, `prefers-reduced-motion`, and >= 44px mobile touch targets.

### Non-Goals
- No changes to backend Java controllers, services, DTOs, database schema, Flyway migrations, or Python agent endpoints.
- No new third-party npm packages (`package.json` dependencies stay unchanged).
- No theme switcher or dark mode in v1 (light theme only per `docs/design.md`).
- No layout shift to a dual-pane split inbox (Approach B) or dark-slate sidebar rebrand (Approach C).

### Anti-Goals
- Never break security rules: access tokens stay in memory only, zero `dangerouslySetInnerHTML`, no untrusted data in links or HTML, no hardcoded hex colors inside JSX components.
- Never hide or break existing form labels, button texts, or ARIA roles required by accessibility and existing tests (`App.test.tsx`, `Phase7.test.tsx`).
- Never introduce decorative illustrations, emojis, noisy animations, or cluttered gradients that reduce readability of financial numbers.

## 3. Hard Constraints

1. **Zero Backend or Agent Changes:** All API paths, query parameters, JSON payloads, and server validation rules remain identical.
2. **Zero New Dependencies:** Inline SVG icons live in one small shared module (`frontend/src/components/Icons.tsx`) using `currentColor` and matching stroke styling.
3. **Design Tokens Only:** All colors, shadows, radii, and spacing are defined in `frontend/src/styles/tokens.css` (and documented in `docs/design.md`). Components consume CSS classes/variables only.
4. **Strict Security and Plain Text:** No emojis in UI copy; literal escaping via React JSX everywhere.

## 4. Approaches Considered and Decision

- **Approach A: Refined SaaS Polish and Usability Pass (Selected):** Keeps the calm `#0F766E` teal and `#F8FAFC` light palette, refines tokens/surfaces, adds crisp inline SVG icons, tablet icon rail, auth usability helpers, quick filter/date chips, improved upload feedback, and a friction-free Invoice Detail review workspace. Zero dependency risk and preserves routes/tests cleanly.
- **Approach B: Dual-Pane Master-Detail Inbox (Rejected):** Crowds `1024px-1280px` screens when invoice list, PDF preview, and edit form compete horizontally, and requires breaking URL navigation/test flows.
- **Approach C: Full Visual Rebrand / External Component Library (Rejected):** Breaks light-calm consistency in `docs/design.md` and requires unapproved external packages.

## 5. Design System and Token Enhancements

### 5.1 Token Additions (`frontend/src/styles/tokens.css` and `docs/design.md`)
Preserve every existing hex token (`--color-primary: #0F766E`, etc.) and add a minimal set of semantic surface/depth tokens:
- `--color-surface-subtle: #F8FAFC` (nested summary tiles, table footers, inset headers)
- `--color-border-strong: #CBD5E1` (focused/interactive card hover border)
- `--shadow-card: 0 1px 2px rgba(15, 23, 42, 0.04)` (subtle card lift, flat feel preserved)
- `--shadow-card-hover: 0 4px 12px rgba(15, 23, 42, 0.06)` (interactive KPI cards and clickable rows)
- `--radius-card: 10px` (slightly softer card frame while keeping `--radius-control: 8px` for buttons/inputs)

### 5.2 Built-In SVG Icon Set (`frontend/src/components/Icons.tsx`)
Provide small, accessible 16px-20px (`strokeWidth={1.75}`, `aria-hidden="true"`) SVG icons with zero external packages:
- Navigation: `LayoutDashboard`, `UploadCloud`, `FileText`, `CheckSquare`, `BarChart2`, `Tag`, `Users`, `ShieldAlert`, `Menu`, `LogOut`
- Actions/Status: `ChevronLeft`, `ChevronRight`, `Eye`, `EyeOff`, `ExternalLink`, `Download`, `AlertTriangle`, `AlertCircle`, `CheckCircle`, `X`, `Search`, `Filter`

## 6. Component and Screen Specifications

### 6.1 Application Shell (`AppShell.tsx` + `app.css`)
- **Brand Header:** Brand mark tile (`--color-primary-soft` rounded square with small SVG invoice glyph) + `"Invoice Agent"` title inside sidebar header.
- **Navigation Links:** Each nav item renders its 18px icon alongside the label; active link shows a crisp left accent indicator (`3px` `--color-primary` pill) + `--color-primary-soft` fill + `--color-primary` text. Keep the existing `<NavLink>` text intact (`Dashboard`, `Upload`, `Invoices`, `Review queue`, `Reports`, `Users`, `Categories`, `Audit log`).
- **Tablet Icon Rail (`769px - 1024px`) — fulfills `docs/design.md` Section 5:**
  - Sidebar narrows from `240px` to `68px` rail showing centered icons + `title` / accessible text (`sr-only` or visually hidden label span on rail? Better: keep label in DOM with `.nav-label` hidden visually at `769px-1024px` via accessible CSS clip pattern so screen readers and unit tests still see exact link names while tablet displays a clean icon rail!). Wait: for `Review queue` count badge on tablet rail, show a compact corner dot/pill cleanly.
- **Mobile (`<= 768px`):** Header shows `Menu` button + compact `"Invoice Agent"` brand label on left; clicking `Menu` slides in full `240px` labeled drawer with backdrop and `Esc` close.
- **Top Header Right:** Clean user pill showing initials avatar circle (e.g., `AK`), user full name, role badge pill (`USER` neutral, `REVIEWER` info, `ADMIN` primary-soft), and `Log out` button with subtle icon.

### 6.2 Authentication (`LoginPage.tsx`, `RegisterPage.tsx`)
- Centered auth layout on a subtle slate canvas (`--color-bg` with faint top radial wash CSS gradient using existing soft teal token at low opacity) featuring:
  - Product mark (`Invoice Agent`) + brief tagline above/inside the card (`max-width: 440px`).
  - **Password visibility toggle (Builder Call):** Add an inline trailing `Show` / `Hide` toggle button (`aria-pressed={visible}`, `aria-label={visible ? 'Hide entered text' : 'Reveal entered text'}`) inside both password fields (`LoginPage` password, `RegisterPage` password and confirm password). Using `"Reveal entered text"` / `"Hide entered text"` keeps existing `getByLabelText(/Password/i)` queries unambiguously bound to the `<input>` while staying screen-reader clear.
  - **Registration checklist (`RegisterPage`, Builder Call):** Align helper copy with the real backend validation rule (`"Use 10 to 128 characters."`, removing the misleading uppercase/number claim that neither frontend nor `RegisterRequest` enforces) and render subtle live inline status indicators (`At least 10 characters`, `Passwords match` once confirm has input) turning `--color-success-text` when met.

### 6.3 Dashboard (`DashboardPage.tsx`)
- **Header Month Control:** Pair the native `<input type="month">` (`label="Month"`) with `Previous month` / `Next month` icon buttons (`ChevronLeft` / `ChevronRight`, `aria-label`) so switching months takes one click instead of opening the native picker.
- **KPI Stat Cards (`stat-grid`):** Give each interactive card a soft top/left icon badge (`DollarSign`/currency trend, `FileText`, `Clock`/review, `CheckCircle`), subtle hover lift (`--shadow-card-hover` + `--color-border-strong`), and a quiet helper subtitle (e.g. `"Approved spend"`, `"Click to filter"`, `"Go to review queue"`). For `Awaiting review > 0` (Reviewer/Admin), apply a subtle warning accent count pill so pending work stands out at a glance.
- **Charts & Recent Activity:** Align card headers with subtle subtitles (`Last 6 months`, `Category share`) and keep Recharts tooltips cleanly styled (`--color-surface`, `--color-border`, `--shadow-overlay`). Empty chart/vendor areas render clean compact messages inside padded subtle panels.

### 6.4 Invoices List (`InvoicesListPage.tsx`)
- **Quick Status Filter Bar:** Above or integrated inside the filter card, add one-click segmented filter pills (`All`, `Needs review`, `Auto-approved`, `Approved`, `Rejected`, `Failed`) synchronized with the URL `status` query parameter (while keeping the `<SelectInput label="Status">` OR replacing/keeping select synced—decision: keep `<SelectInput label="Status">` or pill-buttons cleanly without breaking label access; keeping `<SelectInput label="Status">` AND adding clickable status filter chips synced to the same URL param satisfies both visual quick-filtering and any `getByLabelText('Status')` usage!).
- **Quick Date Presets:** Small secondary/ghost preset buttons next to `From` / `To` (`This month`, `Last 30 days`) that set `from` & `to` query params in one click so CSV export becomes effortless.
- **Active Filters Summary & Search Bar (Builder Call):** Keep `Search` submitting explicitly via `Apply` / `Enter` (no debounced typing API chatter, matching current URL history behavior), add an inline search icon plus an instant clear-input button when search text is non-empty, and show an active filter count / `"Reset filters"` ghost button when `hasFilters` is true.
- **Table Refinements:** Format invoice numbers/filenames with clean hierarchy (Primary bold Vendor/Filename + secondary muted Invoice # mono subtitle inside Vendor cell where appropriate, or clean scannable column widths) and subtle row hover state.

### 6.5 Review Queue (`ReviewQueuePage.tsx`)
- Add a compact queue summary strip in the card/header (count of pending invoices + count with blocking failures vs ready-to-approve).
- Format `Blocking issues` column as a semantic pill (`0 blocking` -> success badge `"Ready"`, `N blocking` -> danger badge `"N blocking"`) rather than a raw integer, making triage instantaneous.
- Add an explicit row-end `Review` action button/indicator alongside full-row click.

### 6.6 Upload Workspace (`UploadPage.tsx`)
- Enhance `.dropzone`: add `UploadCloud` icon badge, format pills (`PDF`, `PNG`, `JPG`, `Max 10 MB`, `Up to 10 files`), stronger drag-over visual border (`--color-primary`) + soft teal wash (`--color-primary-soft`).
- In **Selected files** list: add `"Clear all"` ghost action alongside individual `Remove` buttons cleanly.
- In **Upload results** table: show a compact summary banner when polling (`"Processing X of Y invoices..."`) -> `"All uploaded invoices finished processing."`, add an explicit `"Open"` / `"Review"` link/button once settled (preserving filename link), and keep per-file `Retry` clean for failed uploads.

### 6.7 Invoice Detail Review Workspace (`InvoiceDetailPage.tsx`)
- **Inline Validation Callout (`NEEDS_REVIEW` / `FAILED`):** Directly above the two-column grid when blocking or warning validation issues exist (instead of requiring a click to the `Validation` tab), render a compact summary banner listing up to 2–3 failed rule messages with a `"View all validation details"` button that switches straight to the `Validation` tab.
- **File Preview Toolbar:** Alongside `Hide preview` / `Show preview`, add `Open in new tab` (using existing authorized `blob:` `previewUrl` or authorized fetch—note: `previewUrl` is an in-memory `blob:` URL already fetched with Bearer auth, safe for `<a href={previewUrl} target="_blank" rel="noopener noreferrer">` and `<a href={previewUrl} download={detail.originalFilename}>`!). Wait: confirm with `AGENTS.md` — `previewUrl` comes strictly from `URL.createObjectURL(blob)` after authorized `invoicesApi.fileBlob(id)`, never untrusted API URLs. Still, also allow toggling preview cleanly on mobile.
- **Sticky Dirty Save Bar (Builder Call):** Keep **one** `"Save changes"` button in the DOM at all times so `getByRole('button', { name: 'Save changes' })` never matches duplicates: when `!isDirty`, show the disabled `"Save changes"` button in the page header; when `isDirty` is true for Reviewer/Admin, omit the header Save button and render the clean sticky bottom action bar containing `"Unsaved changes"`, `"Discard changes"` (resets draft back to baseline), and `"Save changes"`.
- **Field Clarity:** Align financial summary inputs (`Subtotal`, `Tax amount`, `Total amount`) cleanly with currency prefix/helper cues and subtle warning tint + `"Low confidence"` helper tag for fields below threshold.

### 6.8 Reports & Admin Pages (`ReportsPage.tsx`, `AdminCategoriesPage.tsx`, `AdminUsersPage.tsx`, `AdminAuditLogPage.tsx`)
- **ReportsPage:** Add `Previous month` / `Next month` stepper buttons alongside `Month`, style the `Executive insights` block as a distinct highlighted summary card (subtle left teal border + clean bullet formatting if multi-sentence/line, using safe plain React rendering without HTML injection).
- **AdminCategoriesPage & AdminUsersPage:** Clean card headers with counts (e.g., `Categories (10)`), crisp badge alignment, and verified non-overflowing table layout at `1280px` and mobile scroll inside `.table-wrap`.
- **AdminAuditLogPage:** Compact filter grid with clear `"Clear filters"` action when filters are active, plus formatted monospace event/target IDs.

## 7. Left to the Builder

- Exact pixel dimensions of SVG icon paths inside `Icons.tsx`.
- Minor CSS transition timings (`150ms-200ms`, disabled under `prefers-reduced-motion`).
- Exact helper/utility functions for `This month` / `Last 30 days` and month stepping in `utils/download.ts` or `utils/format.ts`.
- Updating `docs/design.md` with the new token names and writing/updating unit tests in `App.test.tsx` / `Phase7.test.tsx` for new interactive controls (password toggle, month steppers, quick filter pills, sticky save bar).
