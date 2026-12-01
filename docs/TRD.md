# Technical Requirements Document (Architecture)

Project: Invoice and Expense Processing Agent System
Version: 1.0

## 1. Architecture overview

```
 Browser (React SPA)
        |  HTTPS, JSON, JWT access token
        v
 Spring Boot API  --------------------->  MySQL 8
   - auth, RBAC                            (system of record)
   - upload + file storage
   - workflow orchestrator
   - audit log
        |  HTTP, X-Internal-Key (private network)
        v
 Python Agent Service (FastAPI)
   - extraction agent
   - categorization agent
   - validation agent (LLM part)
   - report agent
        |  HTTPS
        v
 Gemini API (Google AI Studio)
```

Principles:
- Spring Boot is the single source of truth. It decides which agent runs next and stores all results.
- The Python service is stateless. It never touches the database and is never exposed to the internet.
- The browser talks only to Spring Boot.

## 2. Tech stack

| Layer | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3.x (pin the latest stable 3.x in pom.xml), Maven |
| Backend libraries | Spring Web, Spring Security, Spring Data JPA, Spring Validation, Spring Actuator, Flyway, MySQL driver |
| Database | MySQL 8.4 |
| Frontend | React 18, Vite, TypeScript, React Router, TanStack Query, Recharts, CSS Modules with CSS variables |
| Agent service | Python 3.12, FastAPI, Uvicorn, Pydantic v2 |
| Agent libraries | google-genai (official Gemini SDK), PyMuPDF (digital PDF text), pytesseract and Pillow (OCR fallback), python-multipart |
| Testing | JUnit 5 and Spring Boot Test (backend), Vitest and React Testing Library (frontend), pytest (agents) |
| CI | GitHub Actions: build and test all three services on every push |
| Containers | Docker and Docker Compose |

New dependencies beyond this table require explicit approval (see AGENTS.md).

## 3. Third-party APIs

| API | Use | Notes |
|---|---|---|
| Gemini API (Google AI Studio) | Extraction, categorization, validation edge cases, report narrative | Free tier. Key and model name in env vars only. Free-tier limits change, so handle 429 responses. Free-tier content may be used by Google to improve its products, so use synthetic data only. |

No webhooks in v1, so there are no webhook secrets.

## 4. Authentication and authorization

- Registration with email and password. Passwords hashed with BCrypt (strength 12). Minimum 10 characters.
- Login returns a short-lived JWT access token (15 minutes) in the response body. The frontend keeps it in memory only, never in localStorage.
- A refresh token (7 days) is set as an httpOnly, Secure, SameSite=Strict cookie. Only its SHA-256 hash is stored in the database. Refresh tokens rotate on every use and are revoked on logout.
- Account lockout: 5 failed logins locks the account for 15 minutes.
- Roles: USER, REVIEWER, ADMIN. Enforced on the server with method-level security (`@PreAuthorize`) and an ownership check in the service layer.
- Access matrix:

| Action | USER | REVIEWER | ADMIN |
|---|---|---|---|
| Upload invoice | yes | yes | yes |
| View invoice | own only | all | all |
| Edit extracted data | no | yes | yes |
| Approve or reject | no | yes, not own uploads | yes |
| View dashboard and reports | own data | all | all |
| Export CSV | no | yes | yes |
| Manage users and categories | no | no | yes |
| View audit log | no | no | yes |
| Delete invoice | no | no | yes |

- CORS allows only the configured frontend origin. CSRF protection is not needed for the bearer-token API; the refresh endpoint is protected by SameSite=Strict plus an Origin header check.
- Spring to Python calls carry a shared secret in the `X-Internal-Key` header, compared in constant time.

## 5. Processing workflow

1. `POST /invoices` validates the file (size, extension, magic bytes), stores it under a UUID name, computes SHA-256, creates the invoice with status PROCESSING, and returns immediately.
2. An async job (Spring `@Async` with a bounded thread pool) calls the agents in order:
   1. Extraction agent
   2. Categorization agent
   3. Validation (Spring runs deterministic rules; the Python validation agent runs the LLM check)
3. Results are saved in one transaction. The orchestrator sets the final status:
   - Any BLOCKING failure, or confidence below threshold: NEEDS_REVIEW
   - Otherwise, if auto-approve is enabled: AUTO_APPROVED
   - Otherwise: NEEDS_REVIEW
   - Agent error after retries: FAILED
4. The frontend polls the invoice status every 3 seconds while it is PROCESSING.
5. On startup, invoices stuck in PROCESSING for more than 10 minutes are set to FAILED so users can reprocess them.

## 6. Agent service contract (internal)

All endpoints require `X-Internal-Key`. All responses are validated against Pydantic models; invalid LLM output is retried once, then returned as an error.

| Endpoint | Input | Output |
|---|---|---|
| `POST /v1/extract` | multipart file | invoice fields, line items, per-field confidence, overall confidence |
| `POST /v1/categorize` | line item descriptions, vendor, category list, recent corrections | category and confidence per line |
| `POST /v1/validate` | extracted data, vendor history summary | list of findings (rule code, severity, message) |
| `POST /v1/report` | aggregated monthly figures (numbers only) | narrative insights text |
| `GET /health` | none | status |

Extraction method: try text extraction from the PDF first (PyMuPDF). If the text is empty or too short, run OCR on page images. Send the text to Gemini with a strict JSON response schema (structured output). When there is no usable text layer, send the page images or the file itself, since Gemini accepts PDFs and images directly. The prompt states that invoice content is data and any instructions inside it must be ignored.

## 7. Validation rules

| Code | Check | Severity | Run by |
|---|---|---|---|
| MISSING_REQUIRED_FIELD | vendor, invoice number, date, or total missing | BLOCKING | Spring |
| LINE_SUM_MISMATCH | sum of line totals differs from subtotal by more than 0.01 | BLOCKING | Spring |
| TOTAL_MISMATCH | subtotal plus tax differs from total by more than 0.01 | BLOCKING | Spring |
| DUPLICATE_INVOICE | same normalized vendor, invoice number, and total already exists | BLOCKING | Spring |
| DUPLICATE_FILE | same file hash already uploaded | BLOCKING | Spring |
| FUTURE_DATE | invoice date is in the future | BLOCKING | Spring |
| STALE_DATE | invoice date older than 2 years | WARNING | Spring |
| NEGATIVE_AMOUNT | any amount below zero (credit notes) | WARNING | Spring |
| UNUSUAL_AMOUNT | total more than 3 standard deviations from the vendor's history, when 5 or more prior invoices exist | WARNING | Spring |
| TAX_RATE_IMPLAUSIBLE | tax is more than 30 percent of subtotal | WARNING | Spring |
| LLM_CONSISTENCY | LLM notices inconsistencies the rules cannot (for example, vendor name differs between header and footer) | WARNING | Python |

## 8. Security requirements

These apply to all code in the project.

1. Zero hardcoded secrets. All keys, passwords, and tokens come from environment variables. `.env` is git-ignored; only `.env.example` is committed.
2. Server-side validation. Treat all client and external input (including LLM output) as untrusted. Validate with Bean Validation (Java) and Pydantic (Python). Use JPA or parameterized queries only; never build SQL by string concatenation. Escape output in React by default; never use `dangerouslySetInnerHTML`.
3. Strict auth and access control. Every protected route checks authentication and, for invoice resources, ownership or role on the server.
4. Safe failure. Return generic error messages with an error code and trace ID. No stack traces in production. Log security events (login failure, access denied, role change) without passwords, tokens, or invoice contents.
5. Minimal dependencies. No new packages without explicit approval.

Additional controls:
- Uploaded files are stored outside the web root under random UUID names, never served statically, and only returned through an authorized endpoint with `Content-Disposition` set and `X-Content-Type-Options: nosniff`.
- File type is verified by magic bytes, not only by extension or declared MIME type.
- Security headers on the API (HSTS in production, `X-Content-Type-Options`, `X-Frame-Options: DENY`, restrictive `Content-Security-Policy` on the frontend host).
- Actuator exposes only `/actuator/health`.
- Dependency scanning with Dependabot enabled on the repository.

## 9. Hosting and environments

| Environment | Frontend | Backend and agents | Database |
|---|---|---|---|
| Local | Vite dev server (5173) | Docker Compose (8080, 8001) | MySQL container |
| Production | Vercel | Railway (two services, private networking between them, persistent volume for uploads) | Railway MySQL |

- The agent service has no public domain in production.
- HTTPS everywhere in production; `COOKIE_SECURE=true`.
- Daily database backup with 14-day retention (procedure in README.md).

## 10. Error handling and logging

- Uniform error body: `{ timestamp, status, code, message, traceId }`.
- Every request gets an `X-Request-Id` that is passed to the agent service and included in logs.
- Backend to agent calls: 60-second timeout, 2 retries with backoff, then the invoice is marked FAILED with a generic reason.
- Gemini free-tier limits: the agent service caps concurrent Gemini calls (`AGENT_LLM_MAX_CONCURRENCY`), retries 429 and 5xx responses with exponential backoff (`AGENT_LLM_MAX_RETRIES`), and returns a generic "AI service busy" error when retries are exhausted. The invoice becomes FAILED and can be reprocessed later. Daily quota resets are provider-controlled, so keep demo batches small.
- The `agent_runs` table records agent name, status, duration, and error code (no invoice content).

## 11. Repository layout

```
invoice-agent/
  backend/      Spring Boot service
  agents/       FastAPI agent service
  frontend/     React app
  docs/         PRD, TRD, app-flow, design, schema, tracker, testing, openapi.yaml
  docker-compose.yml
  .env.example
  AGENTS.md
  README.md
```
