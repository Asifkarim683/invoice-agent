# Product Requirements Document

Project: Invoice and Expense Processing Agent System
Version: 1.0 (v1 scope)
Status: Draft

## 1. Problem

Small businesses and freelancers receive invoices as PDFs and images. Someone must read each one, type the vendor, date, line items, tax and total into a spreadsheet or accounting tool, choose an expense category, and check for mistakes and duplicates. This takes several minutes per invoice, is error-prone, and usually piles up until month end.

## 2. Product summary

A web application where users upload invoices. Cooperating AI agents extract the data, categorize the expense, and validate the result. Clean invoices are approved automatically. Uncertain or invalid invoices go to a human review queue. Approved data feeds a dashboard, a monthly report, and a CSV export.

## 3. Goals

- G1: Remove most manual data entry for standard invoices.
- G2: Catch arithmetic errors, duplicates, and suspicious values before they reach the books.
- G3: Keep a human in control of anything the system is unsure about.
- G4: Make every change traceable (who or which agent changed what, and when).

## 4. Success metrics

Measured on a test set of 50 synthetic invoices (see testing.md).

| Metric | Target |
|---|---|
| Field accuracy for vendor, invoice number, date, total | 90% or higher |
| Category accuracy at line-item level | 80% or higher |
| Seeded errors (wrong total, duplicate, future date) detected | 100% |
| Wrong auto-approvals on the seeded-error set | 0 |
| Median processing time per invoice (upload to status change) | Under 30 seconds |
| Invoices auto-approved on the clean set | 60% or higher |

## 5. Target users

| User | Description | Main need |
|---|---|---|
| Uploader (role USER) | Business owner, freelancer, or staff member who receives invoices | Upload quickly and see the status |
| Reviewer (role REVIEWER) | Bookkeeper or accountant | Fix and approve uncertain invoices fast, get reports |
| Admin (role ADMIN) | System owner | Manage users, categories, and audit history |

## 6. Core features (v1)

### F1 Accounts and roles
- Register with email and password; log in; log out.
- Three roles: USER, REVIEWER, ADMIN. New registrations are USER; only an admin can change roles.
- Acceptance: a USER cannot open reviewer or admin screens or call their endpoints (403).

### F2 Invoice upload
- Upload one or more files (up to 10 per batch). Types: PDF, PNG, JPG. Max 10 MB each.
- Acceptance: invalid type or size is rejected with a clear message; valid files appear in the list with status PROCESSING.

### F3 Extraction agent
- Reads each invoice and produces structured data: vendor, invoice number, invoice date, due date, currency, subtotal, tax, total, and line items.
- Returns a confidence score per invoice.
- Acceptance: meets the field accuracy target in section 4.

### F4 Categorization agent
- Assigns a category to each line item from the admin-managed category list, with a confidence score.
- Learns from reviewer corrections (corrections are stored and used as examples in later prompts).

### F5 Validation agent
- Runs rule checks and, where needed, an LLM check. Rules are listed in TRD.md.
- Each rule result is stored with severity BLOCKING, WARNING, or INFO.

### F6 Workflow and statuses
- Statuses: UPLOADED, PROCESSING, NEEDS_REVIEW, AUTO_APPROVED, APPROVED, REJECTED, FAILED.
- Auto-approve only when overall confidence meets the threshold and no BLOCKING validation failed. Auto-approval can be turned off by configuration.

### F7 Review queue and correction
- Reviewers see a queue of NEEDS_REVIEW invoices, with the file preview beside the extracted data.
- They can edit any field and line item, approve, or reject with a reason.
- A reviewer cannot approve an invoice they uploaded themselves (admins can).

### F8 Invoice list and detail
- Search by vendor or invoice number; filter by status, category, and date range; paginate.
- Detail page shows data, validation results, status history, and the original file.

### F9 Dashboard
- Totals by month and category, count of invoices by status, top vendors. Only approved and auto-approved invoices count toward spend.

### F10 Monthly report and export
- Generate a monthly summary with a short plain-language insights paragraph from the report agent.
- Export approved invoices to CSV for a date range.

### F11 Audit log
- Every create, update, approve, reject, login failure, and role change is recorded.
- Admins can view and filter the log.

### F12 Admin tools
- Manage users (role, active flag) and categories (add, rename, deactivate).

## 7. Out of scope for v1

- Multi-organization or multi-tenant accounts
- Email inbox ingestion and mobile native apps
- Integrations with accounting tools (QuickBooks, Xero, Tally)
- Payments, purchase-order matching, approval chains with multiple levels
- Currency conversion (currency is stored, not converted)
- Handwritten invoices and non-English invoices
- Email notifications
- SSO or social login
- Message broker (RabbitMQ or Redis); v1 uses in-process async jobs
- Model fine-tuning
- Dark mode

## 8. Constraints and assumptions

- Demo and testing use synthetic or public sample invoices only. No real financial data.
- Invoice content is sent to the Gemini API (free tier) for extraction. Google may use free-tier content to improve its products, so this must be stated in the README.
- Single organization; all reviewers see all invoices.
- English-language, typed invoices in common layouts.

## 9. Risks

| Risk | Mitigation |
|---|---|
| LLM extracts a wrong number confidently | Arithmetic validation, confidence threshold, human review, zero-wrong-auto-approval test |
| Prompt injection from text inside an invoice | Treat extracted text as data; strict JSON schema output; validate every field server-side |
| Gemini free-tier quota exhaustion, rate limits, or outage | Concurrency limit, backoff on 429, FAILED status with manual reprocess, upload limits, small demo batches |
| Poor OCR on low-quality scans | Reject files below a minimum resolution with a clear message; flag low confidence |

## 10. Definition of done for v1

- All F1 to F12 acceptance criteria pass in testing.md.
- Success metrics in section 4 are measured and recorded in the README.
- Deployed demo with seeded sample data and a demo video.
