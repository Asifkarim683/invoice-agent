# App Flow and User Journey

Project: Invoice and Expense Processing Agent System
Version: 1.0

## 1. Screen inventory

| ID | Screen | Route | Roles |
|---|---|---|---|
| S1 | Login | /login | public |
| S2 | Register | /register | public |
| S3 | Dashboard | / | all |
| S4 | Upload | /upload | all |
| S5 | Invoices list | /invoices | all (USER sees own only) |
| S6 | Invoice detail and review | /invoices/:id | all (USER read-only, own only) |
| S7 | Review queue | /review | REVIEWER, ADMIN |
| S8 | Reports | /reports | REVIEWER, ADMIN |
| S9 | Admin: Users | /admin/users | ADMIN |
| S10 | Admin: Categories | /admin/categories | ADMIN |
| S11 | Admin: Audit log | /admin/audit-log | ADMIN |
| S12 | Forbidden | /403 | any |
| S13 | Not found | * | any |

## 2. Navigation

Layout: left sidebar (collapses to a top menu button below 768 px) plus a top bar with the user's name and a Log out button.

| Sidebar item | USER | REVIEWER | ADMIN |
|---|---|---|---|
| Dashboard | yes | yes | yes |
| Upload | yes | yes | yes |
| Invoices | yes | yes | yes |
| Review queue (with count badge) | no | yes | yes |
| Reports | no | yes | yes |
| Admin (Users, Categories, Audit log) | no | no | yes |

Rules:
- Unauthenticated access to any protected route redirects to /login and returns to the original route after login.
- Authenticated access to /login or /register redirects to /.
- Navigating to a route the role cannot use shows S12. Hidden menu items are only a convenience; the server enforces access.
- Session expiry (refresh fails) shows a modal "Your session has expired" with a Log in button, then redirects to /login.

## 3. Global states

| State | Behavior |
|---|---|
| Loading | Skeleton placeholders for tables and cards; spinner inside buttons during submit; button disabled while loading |
| Network error | Inline error banner with a Retry button; data already on screen stays visible |
| Server error (5xx) | Banner: "Something went wrong. Please try again." plus the trace ID in small text |
| 401 | Silent refresh once; if it fails, show the session-expired modal |
| 403 | Redirect to S12 |
| Success | Toast at top right for 4 seconds |

## 4. Screens

### S1 Login
Elements: email, password, Log in button, link to Register.
- Log in: validates fields (required, email format), disables itself, calls login.
- Success: go to the remembered route or /.
- Wrong credentials: error "Email or password is incorrect." (same message for unknown email).
- Locked account: error "Too many attempts. Try again in 15 minutes."
- Network error: banner with Retry.

### S2 Register
Elements: full name, email, password (with rules hint), confirm password, Create account button, link to Login.
- Create account: client validation (password at least 10 characters, matches confirm); server validation is authoritative.
- Success: redirect to /login with toast "Account created. Please log in."
- Email already registered: error "Could not create account with these details." (generic).

### S3 Dashboard
Elements: month selector (default current month); stat cards (total spend, invoices processed, awaiting review, auto-approved rate); spend by category chart; spend by month chart (last 6 months); top vendors table; recent invoices list (last 5).
- Clicking a stat card or chart bar navigates to /invoices with the matching filter.
- Empty: "No invoices yet" with an Upload invoices button.
- Loading: skeleton cards and chart placeholders.
- Error: banner with Retry; cards show a dash.

### S4 Upload
Elements: drag-and-drop area, Choose files button, list of selected files (name, size, type, remove icon), Upload button, Clear button.
- Selecting or dropping files: client checks type (PDF, PNG, JPG), size (10 MB), and count (10). Invalid files are listed with a reason and are not added.
- Upload: sends valid files; shows per-file progress.
- Per-file result: Accepted (link to invoice) or Rejected (reason). Accepted files show a status chip that updates by polling.
- Empty: the drop area with helper text.
- Error: failed files show Retry per file.
- When all files finish: toast and a View invoices button.

### S5 Invoices list
Elements: search box (vendor or invoice number), filters (status, category, date range), table (Vendor, Invoice number, Date, Total, Currency, Category, Status badge, Uploaded by, Uploaded at), pagination (20 per page), Export CSV button (REVIEWER and ADMIN).
- Row click opens S6.
- Filters and search update the URL query string, so links are shareable.
- Export CSV: downloads approved invoices in the selected date range; disabled when the range is empty.
- Empty (no invoices): "No invoices yet" with Upload button.
- Empty (filters match nothing): "No invoices match your filters" with Clear filters button.
- PROCESSING rows show a spinner in the badge and refresh automatically.

### S6 Invoice detail and review
Layout: left, file preview (PDF viewer or image); right, tabs: Data, Line items, Validation, History.
- Data tab: editable form for REVIEWER and ADMIN; read-only for USER. Fields with confidence below the threshold are highlighted in amber.
- Line items tab: editable table with category dropdown; Add line and Remove line buttons (reviewers).
- Validation tab: list of rule results with severity badges; blocking failures are shown first.
- History tab: status changes, edits, and agent runs from the audit log.
- Buttons (REVIEWER and ADMIN):
  - Save changes: saves edits, re-runs deterministic validation, shows updated results; disabled until something changes.
  - Approve: enabled only when no BLOCKING failure remains; asks confirmation; sets APPROVED.
  - Reject: opens a modal that requires a reason (at least 5 characters); sets REJECTED.
  - Reprocess: shown when status is FAILED or NEEDS_REVIEW; re-runs the agents after confirmation.
  - Delete (ADMIN only): confirmation modal; returns to S5.
- Approve disabled for a reviewer's own uploads, with tooltip "You cannot approve your own upload."
- Edge states: PROCESSING shows a progress banner and a read-only form; FAILED shows "Processing failed. You can reprocess or enter data manually."; file preview unavailable shows a message but the data tab still works.
- 404 for a missing invoice or one the USER does not own (the same response, to avoid revealing existence).
- Unsaved changes: leaving the page prompts for confirmation.
- Concurrent edit: save fails with 409 and the message "This invoice was changed by someone else. Reload to continue."

### S7 Review queue
Elements: table of NEEDS_REVIEW invoices sorted oldest first (Vendor, Total, Confidence, Blocking issues count, Uploaded by, Age); Open next button.
- Open next opens the oldest unreviewed invoice in S6.
- Empty: "All caught up. Nothing needs review."
- Error: banner with Retry.

### S8 Reports
Elements: month picker, summary cards, category breakdown table, insights paragraph, Generate report button, Export CSV button.
- Generate report: calls the report agent with aggregated numbers only; shows a loading state; the result is saved per month.
- If the agent fails: figures are still shown; insights area says "Insights are unavailable right now" with a Retry button.
- Empty month: "No approved invoices for this month."

### S9 Admin: Users
Elements: users table (name, email, role, active, created), role dropdown, active toggle.
- Changing role or active flag asks confirmation and saves immediately.
- An admin cannot deactivate or demote themselves (control disabled with tooltip).
- Empty: not applicable (the admin always exists).

### S10 Admin: Categories
Elements: categories table, Add category button, inline rename, Deactivate toggle.
- Add: modal with name (unique, 2 to 60 characters).
- Duplicate name: inline error.
- Deactivating a category in use is allowed; existing invoices keep it, new assignments exclude it.

### S11 Admin: Audit log
Elements: table (time, actor, action, entity, details), filters (actor type, action, date range), pagination (50 per page).
- Details column shows a short summary; no sensitive data is stored or shown.
- Empty: "No events match your filters."

### S12 Forbidden
Message "You do not have access to this page." with a Back to dashboard button.

### S13 Not found
Message "Page not found." with a Back to dashboard button.

## 5. Primary journeys

Uploader:
1. Register, log in.
2. Upload invoices (S4).
3. Watch statuses change; open an invoice to see data (S6, read-only).

Reviewer:
1. Log in; dashboard shows the awaiting-review count.
2. Open the review queue (S7), then Open next.
3. Compare the file with the data, fix fields, Save changes.
4. Approve or Reject; the next invoice is offered.
5. At month end, open Reports (S8), generate the report, export CSV.

Admin:
1. Log in; manage users and categories.
2. Check the audit log for unusual events.
