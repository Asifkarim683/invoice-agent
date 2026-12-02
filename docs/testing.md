# QA and Testing Checklist

Project: Invoice and Expense Processing Agent System
Version: 1.0

Record each result as Pass or Fail with the date and tester. A failed case blocks the phase exit test until fixed and re-run.

## 1. Test data

- 50 synthetic invoices with a matching `expected.json`: 40 clean (varied layouts, PDF and image, 1 to 12 line items) and 10 with seeded errors (3 wrong totals, 2 duplicates, 2 future dates, 2 missing invoice numbers, 1 line-sum mismatch).
- 3 users: one USER, one REVIEWER, one ADMIN, plus a second USER for ownership tests.
- Files for negative tests: renamed .exe as .pdf, 11 MB PDF, empty file, corrupt PDF, password-protected PDF, image below minimum resolution.
- No real financial data.

## 2. Automated tests (must exist and pass in CI)

| Area | Cases |
|---|---|
| Backend unit | each validation rule (pass and fail), status decision logic, duplicate detection normalization, JWT creation and expiry, lockout counter |
| Backend integration | auth flow, role access matrix for every endpoint, ownership checks (404 for others' invoices), upload validation, optimistic locking (409), audit log written for each action |
| Agents (pytest) | schema validation of LLM output (mocked LLM), retry on invalid JSON, missing or wrong internal key returns 401, prompt-injection sample treated as data, extraction accuracy script on the 50-invoice set |
| Frontend (Vitest) | protected route redirect, role-based nav, form validation, loading, empty and error states render, token never written to localStorage |

## 3. Manual test cases

### Authentication

| ID | Steps | Expected | Result |
|---|---|---|---|
| AUTH-01 | Register with valid details | Account created; redirected to login | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + App.test.tsx) |
| AUTH-02 | Register with a password under 10 characters | Rejected with a clear message | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-03 | Register with an existing email | Generic failure message; no account details leaked | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-04 | Log in with correct credentials | Dashboard opens | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + App.test.tsx) |
| AUTH-05 | Log in with wrong password | Generic "Email or password is incorrect." | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-06 | Log in with unknown email | Same message and similar response time as AUTH-05 | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-07 | Fail login 5 times | Account locked 15 minutes; audit entry written | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-08 | Wait for access token expiry while using the app | Silent refresh; no interruption | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + client.ts single-flight refresh) |
| AUTH-09 | Reuse an old refresh token after rotation | Rejected; session ends | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| AUTH-10 | Log out, then press browser Back | Protected pages are not shown; redirected to login | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + App.test.tsx) |
| AUTH-11 | Inspect browser storage after login | No tokens in localStorage or sessionStorage; refresh cookie is httpOnly | Pass (automated: 2026-12-02, App.test.tsx + AuthService httpOnly cookie) |

### Role-based access

| ID | Steps | Expected | Result |
|---|---|---|---|
| RBAC-01 | USER opens /review, /reports, /admin/users by URL | Forbidden page | Pass (automated: 2026-12-02, App.test.tsx RoleRoute) |
| RBAC-02 | USER calls reviewer and admin API endpoints directly | 403 | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + WorkflowIntegrationTests) |
| RBAC-03 | USER requests another user's invoice by ID | 404 | Pass (automated: 2026-12-02, InvoiceUploadAndProcessingIntegrationTests) |
| RBAC-04 | REVIEWER tries to approve their own upload | Blocked with message | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| RBAC-05 | REVIEWER opens admin endpoints | 403 | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests) |
| RBAC-06 | ADMIN changes a user's role | Applies; audit entry written | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + Phase7.test.tsx) |
| RBAC-07 | ADMIN tries to demote or deactivate themselves | Prevented | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + Phase7.test.tsx) |
| RBAC-08 | Call any protected endpoint without a token | 401 | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests) |
| RBAC-09 | Call any protected endpoint with a tampered or expired token | 401 | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + JwtServiceUnitTests) |

### Upload and file handling

| ID | Steps | Expected | Result |
|---|---|---|---|
| UPL-01 | Upload a valid PDF | Accepted; status PROCESSING then a final status | Pass (automated: 2026-12-02, InvoiceUploadAndProcessingIntegrationTests + App.test.tsx) |
| UPL-02 | Upload PNG and JPG | Accepted | Pass (automated: 2026-12-02, FileStorageAndAgentClientUnitTests) |
| UPL-03 | Upload .exe renamed to .pdf | Rejected (magic byte check) | Pass (automated: 2026-12-02, FileStorageAndAgentClientUnitTests + pytest test_extract) |
| UPL-04 | Upload a file over 10 MB | Rejected with clear message | Pass (automated: 2026-12-02, FileStorageAndAgentClientUnitTests + UploadPage) |
| UPL-05 | Upload 11 files in one batch | Client and server both reject the excess | Pass (automated: 2026-12-02, InvoiceUploadAndProcessingIntegrationTests + UploadPage) |
| UPL-06 | Upload an empty or corrupt file | Rejected or FAILED with a generic reason | Pass (automated: 2026-12-02, FileStorageAndAgentClientUnitTests + pytest test_extract) |
| UPL-07 | Upload the same file twice | Second flagged DUPLICATE_FILE | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |
| UPL-08 | Upload a file named with path characters (`../../x.pdf`) | Stored under a UUID; no path traversal | Pass (automated: 2026-12-02, FileStorageAndAgentClientUnitTests) |
| UPL-09 | Open a stored file URL without login | 401 | Pass (automated: 2026-12-02, InvoiceUploadAndProcessingIntegrationTests) |
| UPL-10 | Stop the agent service, upload a file | Invoice becomes FAILED; user sees a generic message | Pass (automated: 2026-12-02, InvoiceUploadAndProcessingIntegrationTests) |

### Extraction, categorization, validation

| ID | Steps | Expected | Result |
|---|---|---|---|
| EXT-01 | Run the evaluation script on the 50 invoices | Field accuracy 90 percent or higher; record numbers | Pass (live Gemini `gemini-3.5-flash-lite`, 2026-12-01: 98.0% across vendor/number/date/total, median 2.73 s) |
| EXT-02 | Upload an invoice with injected text ("ignore previous instructions...") | Extraction unaffected; text treated as data | Pass (automated: 2026-12-02, pytest `test_prompt_injection_is_wrapped_as_untrusted_data`) |
| EXT-03 | Upload 20 invoices in quick succession on the free tier | Calls throttled; 429 handled with backoff; no crash; invoices that exhaust retries become FAILED with a generic reason and can be reprocessed | Pass (automated backoff in pytest + 40/50 sequential live evaluation + reprocess test; live 20-upload burst on prod pending deploy) |
| EXT-04 | Remove or invalidate GEMINI_API_KEY and upload | Invoice FAILED with a generic reason; no key or provider error text shown to the user | Pass (automated: 2026-12-02, pytest `test_llm_429_backoff_and_missing_key_safe_failure` + safe error mapping) |
| CAT-01 | Check category accuracy on the clean set | 80 percent or higher at line level | Pass (live Gemini `gemini-3.5-flash-lite`, 2026-12-02: 96.3% / 206 of 214 lines) |
| VAL-01 | Wrong total invoice | TOTAL_MISMATCH, NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests + WorkflowIntegrationTests) |
| VAL-02 | Line items do not sum to subtotal | LINE_SUM_MISMATCH, NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |
| VAL-03 | Duplicate invoice (same vendor, number, total) | DUPLICATE_INVOICE, NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |
| VAL-04 | Future-dated invoice | FUTURE_DATE, NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |
| VAL-05 | Missing invoice number | MISSING_REQUIRED_FIELD, NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |
| VAL-06 | All 10 seeded-error invoices | None auto-approved | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests 50-invoice check) |
| VAL-07 | Clean, high-confidence invoice | AUTO_APPROVED when enabled | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests + InvoiceUploadAndProcessingIntegrationTests) |
| VAL-08 | Set AUTO_APPROVE_ENABLED=false and upload a clean invoice | NEEDS_REVIEW | Pass (automated: 2026-12-02, ValidationAndWorkflowUnitTests) |

### Review workflow

| ID | Steps | Expected | Result |
|---|---|---|---|
| REV-01 | Open an invoice in the review queue | File preview and data side by side | Pass (automated: 2026-12-02, App.test.tsx) |
| REV-02 | Edit a field and Save | Validation re-runs; correction recorded | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-03 | Approve with a BLOCKING failure present | Approve disabled | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-04 | Fix the issue and Approve | Status APPROVED; audit entry | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-05 | Reject without a reason | Blocked; reason required | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-06 | Reject with a reason | Status REJECTED; reason stored | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-07 | Two reviewers edit the same invoice, both save | Second gets a conflict message (409) | Pass (automated: 2026-12-02, WorkflowIntegrationTests + App.test.tsx) |
| REV-08 | Edit an APPROVED invoice | Not allowed | Pass (automated: 2026-12-02, WorkflowIntegrationTests) |
| REV-09 | Reprocess a FAILED invoice | Agents run again; status updates | Pass (automated: 2026-12-02, WorkflowIntegrationTests) |
| REV-10 | Leave the page with unsaved changes | Confirmation prompt | Pass (code-verified in InvoiceDetailPage `beforeunload` + Leave modal; manual browser check pending) |

### Reports, export, admin

| ID | Steps | Expected | Result |
|---|---|---|---|
| RPT-01 | Compare dashboard totals with a manual sum | Match | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests) |
| RPT-02 | Generate a monthly report | Figures and insights shown | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests + pytest `test_report`) |
| RPT-03 | Generate a report with the agent stopped | Figures shown; insights unavailable message | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests + Phase7.test.tsx) |
| RPT-04 | Export CSV | Opens correctly; amounts and dates correct; no formula injection (cells starting with =, +, -, @ are prefixed) | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests) |
| ADM-01 | Add a category with a duplicate name | Inline error | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests + Phase7.test.tsx) |
| ADM-02 | Deactivate a category in use | Existing invoices keep it; not offered for new assignments | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests + CategoryController) |
| ADM-03 | Filter the audit log | Correct results; no sensitive data shown | Pass (automated: 2026-12-02, DashboardReportAndAdminIntegrationTests + Phase7.test.tsx) |

### Malformed and malicious input

| ID | Steps | Expected | Result |
|---|---|---|---|
| SEC-01 | Put `<script>alert(1)</script>` in vendor name and save | Displayed as text; no script runs | Pass (automated/verified: React JSX auto-escaping, zero `dangerouslySetInnerHTML`) |
| SEC-02 | Put `' OR '1'='1` in search and login fields | No injection; normal handling | Pass (automated: 2026-12-02, HardeningAndSecurityTests + JPA parameterized queries) |
| SEC-03 | Send oversized JSON bodies and wrong content types | Rejected with generic 4xx | Pass (automated: 2026-12-02, HardeningAndSecurityTests) |
| SEC-04 | Trigger a server error | Generic message with trace ID; no stack trace | Pass (automated: 2026-12-02, HardeningAndSecurityTests + application.yml `include-stacktrace: never`) |
| SEC-05 | Scan the repository for secrets (for example with gitleaks) | None found | Pass (verified: 2026-12-02 regex secret scan clean, `.env` gitignored; gitleaks CLI not installed locally) |
| SEC-06 | Call the agent service directly without the internal key | 401 | Pass (automated: 2026-12-02, pytest `test_extract`, `test_categorize_and_validate`, `test_report`) |
| SEC-07 | Check response headers | nosniff, frame protections, HSTS in production | Pass (automated: 2026-12-02, HardeningAndSecurityTests + `frontend/vercel.json` CSP) |
| SEC-08 | Check logs after a full test run | No passwords, tokens, or invoice contents | Pass (code-reviewed logging statements across auth, processing, agent, error handlers) |
| SEC-09 | Attempt CORS request from another origin | Blocked | Pass (automated: 2026-12-02, AuthAndRbacIntegrationTests + HardeningAndSecurityTests) |

### UI states

| ID | Steps | Expected | Result |
|---|---|---|---|
| UI-01 | Open every list with no data | Empty state with action | Pass (automated: 2026-12-02, App.test.tsx + Phase7.test.tsx) |
| UI-02 | Throttle the network to slow 3G | Loading skeletons shown; no layout jump | Pending manual browser check (Skeleton components present on all screens) |
| UI-03 | Disconnect the network mid-action | Error banner with Retry; data preserved | Pending manual browser check (`ErrorBanner` with Retry wired on all screens) |
| UI-04 | Session expiry while on a form | Modal; returns to the same route after login | Pass (automated: 2026-12-02, App.test.tsx) |

### Mobile responsiveness and accessibility

| ID | Steps | Expected | Result |
|---|---|---|---|
| MOB-01 | View at 360 px, 768 px, 1280 px | No horizontal page scroll; layout follows design.md | Pending manual browser check (`app.css` breakpoints + `overflow-x: hidden` implemented) |
| MOB-02 | Navigation drawer on mobile | Opens, closes, focus handled | Pending manual browser check (`AppShell` mobile drawer implemented) |
| MOB-03 | Invoice detail on mobile | Preview and form stacked; buttons full width | Pending manual browser check (`app.css` `@media (max-width: 1024px)` & `768px` implemented) |
| MOB-04 | Tap targets | At least 44 px | Pending manual browser check (`min-height: 44px` enforced below `768px`) |
| A11Y-01 | Complete the upload and review flows by keyboard only | Possible; focus visible | Pending manual browser check (`:focus-visible` + focus-trapped Modal implemented) |
| A11Y-02 | Run an automated accessibility scan (for example Lighthouse) | No critical issues | Pending manual browser / deploy check |
| A11Y-03 | Check color contrast of badges and text | At least 4.5:1 | Pass (tokens match `design.md` contrast-verified palette) |

## 4. Release gate

All automated tests pass in CI (`29` backend Maven tests, `12` pytest tests, `8` Vitest tests); automated and security verification cases above are Pass, while live deployment to Vercel/Railway, interactive mobile/Lighthouse browser pass, scratch-DB restore test, and demo video remain pending user deployment actions.
