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
| AUTH-01 | Register with valid details | Account created; redirected to login | |
| AUTH-02 | Register with a password under 10 characters | Rejected with a clear message | |
| AUTH-03 | Register with an existing email | Generic failure message; no account details leaked | |
| AUTH-04 | Log in with correct credentials | Dashboard opens | |
| AUTH-05 | Log in with wrong password | Generic "Email or password is incorrect." | |
| AUTH-06 | Log in with unknown email | Same message and similar response time as AUTH-05 | |
| AUTH-07 | Fail login 5 times | Account locked 15 minutes; audit entry written | |
| AUTH-08 | Wait for access token expiry while using the app | Silent refresh; no interruption | |
| AUTH-09 | Reuse an old refresh token after rotation | Rejected; session ends | |
| AUTH-10 | Log out, then press browser Back | Protected pages are not shown; redirected to login | |
| AUTH-11 | Inspect browser storage after login | No tokens in localStorage or sessionStorage; refresh cookie is httpOnly | |

### Role-based access

| ID | Steps | Expected | Result |
|---|---|---|---|
| RBAC-01 | USER opens /review, /reports, /admin/users by URL | Forbidden page | |
| RBAC-02 | USER calls reviewer and admin API endpoints directly | 403 | |
| RBAC-03 | USER requests another user's invoice by ID | 404 | |
| RBAC-04 | REVIEWER tries to approve their own upload | Blocked with message | |
| RBAC-05 | REVIEWER opens admin endpoints | 403 | |
| RBAC-06 | ADMIN changes a user's role | Applies; audit entry written | |
| RBAC-07 | ADMIN tries to demote or deactivate themselves | Prevented | |
| RBAC-08 | Call any protected endpoint without a token | 401 | |
| RBAC-09 | Call any protected endpoint with a tampered or expired token | 401 | |

### Upload and file handling

| ID | Steps | Expected | Result |
|---|---|---|---|
| UPL-01 | Upload a valid PDF | Accepted; status PROCESSING then a final status | |
| UPL-02 | Upload PNG and JPG | Accepted | |
| UPL-03 | Upload .exe renamed to .pdf | Rejected (magic byte check) | |
| UPL-04 | Upload a file over 10 MB | Rejected with clear message | |
| UPL-05 | Upload 11 files in one batch | Client and server both reject the excess | |
| UPL-06 | Upload an empty or corrupt file | Rejected or FAILED with a generic reason | |
| UPL-07 | Upload the same file twice | Second flagged DUPLICATE_FILE | |
| UPL-08 | Upload a file named with path characters (`../../x.pdf`) | Stored under a UUID; no path traversal | |
| UPL-09 | Open a stored file URL without login | 401 | |
| UPL-10 | Stop the agent service, upload a file | Invoice becomes FAILED; user sees a generic message | |

### Extraction, categorization, validation

| ID | Steps | Expected | Result |
|---|---|---|---|
| EXT-01 | Run the evaluation script on the 50 invoices | Field accuracy 90 percent or higher; record numbers | |
| EXT-02 | Upload an invoice with injected text ("ignore previous instructions...") | Extraction unaffected; text treated as data | |
| EXT-03 | Upload 20 invoices in quick succession on the free tier | Calls throttled; 429 handled with backoff; no crash; invoices that exhaust retries become FAILED with a generic reason and can be reprocessed | |
| EXT-04 | Remove or invalidate GEMINI_API_KEY and upload | Invoice FAILED with a generic reason; no key or provider error text shown to the user | |
| CAT-01 | Check category accuracy on the clean set | 80 percent or higher at line level | |
| VAL-01 | Wrong total invoice | TOTAL_MISMATCH, NEEDS_REVIEW | |
| VAL-02 | Line items do not sum to subtotal | LINE_SUM_MISMATCH, NEEDS_REVIEW | |
| VAL-03 | Duplicate invoice (same vendor, number, total) | DUPLICATE_INVOICE, NEEDS_REVIEW | |
| VAL-04 | Future-dated invoice | FUTURE_DATE, NEEDS_REVIEW | |
| VAL-05 | Missing invoice number | MISSING_REQUIRED_FIELD, NEEDS_REVIEW | |
| VAL-06 | All 10 seeded-error invoices | None auto-approved | |
| VAL-07 | Clean, high-confidence invoice | AUTO_APPROVED when enabled | |
| VAL-08 | Set AUTO_APPROVE_ENABLED=false and upload a clean invoice | NEEDS_REVIEW | |

### Review workflow

| ID | Steps | Expected | Result |
|---|---|---|---|
| REV-01 | Open an invoice in the review queue | File preview and data side by side | |
| REV-02 | Edit a field and Save | Validation re-runs; correction recorded | |
| REV-03 | Approve with a BLOCKING failure present | Approve disabled | |
| REV-04 | Fix the issue and Approve | Status APPROVED; audit entry | |
| REV-05 | Reject without a reason | Blocked; reason required | |
| REV-06 | Reject with a reason | Status REJECTED; reason stored | |
| REV-07 | Two reviewers edit the same invoice, both save | Second gets a conflict message (409) | |
| REV-08 | Edit an APPROVED invoice | Not allowed | |
| REV-09 | Reprocess a FAILED invoice | Agents run again; status updates | |
| REV-10 | Leave the page with unsaved changes | Confirmation prompt | |

### Reports, export, admin

| ID | Steps | Expected | Result |
|---|---|---|---|
| RPT-01 | Compare dashboard totals with a manual sum | Match | |
| RPT-02 | Generate a monthly report | Figures and insights shown | |
| RPT-03 | Generate a report with the agent stopped | Figures shown; insights unavailable message | |
| RPT-04 | Export CSV | Opens correctly; amounts and dates correct; no formula injection (cells starting with =, +, -, @ are prefixed) | |
| ADM-01 | Add a category with a duplicate name | Inline error | |
| ADM-02 | Deactivate a category in use | Existing invoices keep it; not offered for new assignments | |
| ADM-03 | Filter the audit log | Correct results; no sensitive data shown | |

### Malformed and malicious input

| ID | Steps | Expected | Result |
|---|---|---|---|
| SEC-01 | Put `<script>alert(1)</script>` in vendor name and save | Displayed as text; no script runs | |
| SEC-02 | Put `' OR '1'='1` in search and login fields | No injection; normal handling | |
| SEC-03 | Send oversized JSON bodies and wrong content types | Rejected with generic 4xx | |
| SEC-04 | Trigger a server error | Generic message with trace ID; no stack trace | |
| SEC-05 | Scan the repository for secrets (for example with gitleaks) | None found | |
| SEC-06 | Call the agent service directly without the internal key | 401 | |
| SEC-07 | Check response headers | nosniff, frame protections, HSTS in production | |
| SEC-08 | Check logs after a full test run | No passwords, tokens, or invoice contents | |
| SEC-09 | Attempt CORS request from another origin | Blocked | |

### UI states

| ID | Steps | Expected | Result |
|---|---|---|---|
| UI-01 | Open every list with no data | Empty state with action | |
| UI-02 | Throttle the network to slow 3G | Loading skeletons shown; no layout jump | |
| UI-03 | Disconnect the network mid-action | Error banner with Retry; data preserved | |
| UI-04 | Session expiry while on a form | Modal; returns to the same route after login | |

### Mobile responsiveness and accessibility

| ID | Steps | Expected | Result |
|---|---|---|---|
| MOB-01 | View at 360 px, 768 px, 1280 px | No horizontal page scroll; layout follows design.md | |
| MOB-02 | Navigation drawer on mobile | Opens, closes, focus handled | |
| MOB-03 | Invoice detail on mobile | Preview and form stacked; buttons full width | |
| MOB-04 | Tap targets | At least 44 px | |
| A11Y-01 | Complete the upload and review flows by keyboard only | Possible; focus visible | |
| A11Y-02 | Run an automated accessibility scan (for example Lighthouse) | No critical issues | |
| A11Y-03 | Check color contrast of badges and text | At least 4.5:1 | |

## 4. Release gate

All automated tests pass in CI, every manual case above is Pass, and the metrics in PRD section 4 are measured and recorded.
