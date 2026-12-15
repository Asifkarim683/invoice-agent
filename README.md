# Invoice and Expense Processing Agent System

A full-stack, multi-agent invoice automation platform that ingests PDF and image invoices, extracts structured financial data across varied vendor layouts, classifies line items, executes deterministic and LLM-backed validation checks, routes exceptions through a human review queue, and generates monthly executive spend reports and sanitized CSV exports.

> **Data handling notice:** Extracted invoice content is sent to the Gemini API for processing. On the Gemini free tier, submitted content may be used by Google to improve its products. Send synthetic or public sample invoices only.

---

## Key Engineering Highlights

- **Clear Polyglot Service Boundaries:** A Spring Boot 3.5 (Java 21) core API owns authentication, persistence, deterministic business rules, and auditability, while a stateless Python FastAPI microservice handles PDF text/raster rendering, OCR fallback, and structured Gemini inference behind a shared `X-Internal-Key` boundary.
- **Layout-Agnostic Multi-Agent Pipeline:** Specialized Extraction, Categorization, Semantic Validation, and Executive Reporting agents enforce strict JSON output schemas (`google-genai`), single-retry JSON recovery, HTTP 429 exponential backoff, human-correction feedback examples, and prompt-injection isolation (invoice text is treated strictly as untrusted data).
- **Security by Design:**
  - Short-lived JWT access tokens held **in memory only** paired with rotated `httpOnly` `refresh_token` cookies and token-reuse session revocation.
  - BCrypt password hashing, uniform login error responses, and 5-attempt lockout (`423 ACCOUNT_LOCKED`) with audit logging.
  - Server-enforced RBAC (`USER`, `REVIEWER`, `ADMIN`) with cross-owner isolation (`404` on foreign invoices) and reviewer self-approval prevention (`403`).
  - Magic-byte file signature checks, UUID-keyed storage outside the web root, authorized streaming with `X-Content-Type-Options: nosniff`, optimistic locking (`409 VERSION_CONFLICT`), formula-injection escaping (`=`, `+`, `-`, `@`) on CSV exports, and an append-only `audit_log` enforced by database privileges.
- **Responsive, Accessible Frontend:** React 18 + TypeScript (`strict`) SPA with built-in SVG iconography, `240px` desktop sidebar, `72px` tablet icon rail (`769px-1023px`), mobile drawer (`<= 768px`), optimistic dirty-edit bar, inline validation callouts, Recharts analytics, and zero runtime font/icon CDN dependencies.

---

## System Architecture

```mermaid
flowchart LR
    U["Browser (React 18 + TypeScript)"] -->|"HTTPS + Bearer JWT + httpOnly Refresh Cookie"| B["Spring Boot 3.5 API (:8080)"]
    B -->|"JPA / Flyway Migrations"| M[("MySQL 8.x")]
    B -->|"UUID Storage + Magic-Byte Validation"| S["Uploaded Files Volume"]
    B -->|"Private HTTP + X-Internal-Key"| A["FastAPI Agent Service (:8001)"]
    A -->|"Structured JSON Schema"| G["Gemini API"]
```

### Invoice Processing Workflow

```mermaid
flowchart TD
    UP["POST /api/v1/invoices (Up to 10 files)"] --> MB["Magic-Byte, Size & SHA-256 Check"]
    MB --> ST["Status: UPLOADED -> PROCESSING"]
    ST --> EX["Extraction Agent (PyMuPDF / OCR + Gemini)"]
    EX --> CAT["Categorization Agent (Taxonomy + Past Corrections)"]
    CAT --> VAL["Deterministic Rules + Semantic Validation Agent"]
    VAL -->|"Clean + High Confidence + Auto-Approve On"| AA["AUTO_APPROVED"]
    VAL -->|"Blocking Failure or Low Confidence"| NR["NEEDS_REVIEW (Human Queue)"]
    EX -->|"Exhausted Retries / Corrupt File"| FL["FAILED (Reprocessable or Editable)"]
    NR -->|"Reviewer Edit / Approve / Reject"| END["APPROVED or REJECTED"]
```

---

## Results

Evaluated on branch `eval/invoice-agent` against commit `f9d8831` (`2026-12-15`, Windows 11, 12th Gen Intel i5-12450H, 15.68 GB RAM, Java 22.0.1 / Spring Boot 3.5.16, Python 3.13.5, Node v22.20.0, MySQL 8.0.46, live Gemini model `gemini-3.5-flash-lite` unless noted otherwise). Raw logs are saved under `evaluation/results/`.

| Metric | Value | Test set size | Date and commit |
|---|---|---|---|
| Extraction (`vendor_name`, `invoice_number`, `invoice_date`, `total_amount`, `tax_amount`, `line_item_count`) — unified run | **50/50 (100.0%)** (`evaluation/results/evaluation_report_live.json`) | 50 synthetic invoices | 2026-12-15 (`f9d8831`) |
| Extraction (`vendor_name`, `invoice_number`, `invoice_date`, `total_amount`, `line_item_count`) — standalone `tests.evaluate` | **49/50 (98.0%)** (1 HTTP 429 on `invoice_46.pdf`; `evaluation/results/repro_extract_evaluate.txt`) | 50 synthetic invoices | 2026-12-15 (`f9d8831`) |
| Extraction latency (`p50` / `p95`) | **3.069 s / 9.787 s** (standalone `tests.evaluate` median: **3.90 s**; `evaluation/results/evaluation_report_live.json`) | 50 synthetic invoices | 2026-12-15 (`f9d8831`) |
| Line-item categorization accuracy — unified run | **190/214 (88.79%)** (`22` lines dropped on HTTP 429; `2` misclassified; `evaluation/results/evaluation_report_live.json`) | 214 lines (40 clean invoices) | 2026-12-15 (`f9d8831`) |
| Line-item categorization accuracy — standalone `tests.evaluate_categories` | **200/214 (93.5%)** (`14` lines dropped on HTTP 429/503; `evaluation/results/repro_categorize_evaluate.txt`) | 214 lines (40 clean invoices) | 2026-12-15 (`f9d8831`) |
| Categorization latency (`p50` / `p95`) | **1.566 s / 8.593 s** (`evaluation/results/evaluation_report_live.json`) | 40 clean invoices | 2026-12-15 (`f9d8831`) |
| Combined AI pipeline latency (`extract + categorize` `p50` / `p95`) | **5.056 s / 12.489 s** (`evaluation/results/evaluation_report_live.json`) | 40 clean invoices | 2026-12-15 (`f9d8831`) |
| Seeded-error validation rules (`ValidationAndWorkflowUnitTests`) | **10/10 (100%)** detected, **0** auto-approved (`evaluation/results/clean_clone_backend_mvn_test.txt`) | 10 seeded-error invoices | 2026-12-15 (`f9d8831`) |
| Automated test suites | **55 passing** (`29` Maven + `13` pytest + `13` Vitest; `evaluation/results/clean_clone_*.txt`) | 3 suites | 2026-12-15 (`f9d8831`) |

### Per-Category Precision and Recall (`evaluation/results/evaluation_report_live.json`, 214 lines)

| Category | Support | Precision | Recall | F1 |
|---|---|---|---|---|
| Travel | 38 | 1.000 | 0.895 | 0.944 |
| Software and Subscriptions | 17 | 1.000 | 0.706 | 0.828 |
| Office Supplies | 17 | 1.000 | 0.941 | 0.970 |
| Utilities | 29 | 1.000 | 0.793 | 0.885 |
| Professional Services | 24 | 0.920 | 0.958 | 0.939 |
| Marketing | 31 | 1.000 | 0.935 | 0.967 |
| Meals and Entertainment | 11 | 1.000 | 0.818 | 0.900 |
| Equipment | 24 | 1.000 | 0.958 | 0.979 |
| Rent | 11 | 1.000 | 1.000 | 1.000 |
| Other | 12 | 1.000 | 0.833 | 0.909 |

### Reproduce Commands

```bash
# 1. Unified evaluation (live Gemini API: 90 calls = 50 extract + 40 categorize, fixed seed 42)
python evaluation/run_evaluation.py --mode live --model gemini-3.5-flash-lite

# Offline mocked dry run of the same evaluation pipeline (0 API calls; labeled mock in output)
python evaluation/run_evaluation.py --mode mock --seed 42

# 2. Standalone repo evaluation scripts (agents/)
cd agents
python -m tests.evaluate
python -m tests.evaluate_categories

# 3. Clean-clone test suites (export .env vars first; MySQL required for Maven integration tests)
MYSQL_TEST_ENABLED=true mvn -B -f backend/pom.xml test
pytest -v agents
npm --prefix frontend test
```

### Test Data

The evaluation dataset (`agents/tests/fixtures/invoices/expected.json`) consists of **50 synthetic invoices** generated deterministically by `agents/tests/generate_samples.py` using `random.Random(42)`:
- **40 clean invoices** (`214` line items across 10 categories; formats: `30 digital_pdf`, `7 scanned_pdf`, `8 png`, `5 jpg`, including `1` to `12` line items across varied visual layouts).
- **10 seeded-error invoices** (`3 TOTAL_MISMATCH`, `2 DUPLICATE_INVOICE`, `2 FUTURE_DATE`, `2 MISSING_REQUIRED_FIELD`, `1 LINE_SUM_MISMATCH`).
- No real customer or financial invoices are stored or transmitted.

### Limitations

- **Synthetic dataset:** Accuracy figures reflect synthetic invoices generated from predefined vendor/item templates (`generate_samples.py`) rather than real-world noisy vendor scans.
- **Free-tier Gemini rate limits (HTTP 429/503):** Bursting 90 sequential requests on the free tier triggered transient `429`/`503` failures after retry exhaustion (`5` categorization invoices / `22` lines in `evaluation_report_live.json`, `3` categorization invoices / `14` lines in `repro_categorize_evaluate.txt`, and `1` extraction invoice in `repro_extract_evaluate.txt`). Additionally, `GEMINI_MODEL=gemini-3.8-flash` timed out with HTTP 504 during clean-clone E2E verification whereas `gemini-3.5-flash-lite` succeeded.
- **Semantic categorization boundary:** `Express Document Courier Fee` (2 line items in `invoice_15.pdf`) was misclassified as `Professional Services` instead of `Other`.
- **Tesseract absent in local Windows run:** Because the `tesseract` binary was not installed locally (`Tesseract=False`), `7` scanned PDFs and `13` raster images used Gemini multimodal image fallback rather than local Tesseract OCR.
- **Local Docker unavailable:** Docker CLI was not installed on the local Windows host, so `docker compose up` was not run locally; container builds (`docker compose config -q`, `docker compose build`) and empty-database Flyway migrations are verified in `.github/workflows/ci.yml` (`ubuntu-latest`, `mysql:8.4`, run `46864013769` on `main` @ `f9d8831` green).

### Test & CI Coverage

| Layer | Suite | Verified Count | Scope Covered |
|---|---|---|---|
| Backend (`Maven + MySQL`) | `MYSQL_TEST_ENABLED=true mvn -B test` | **29 tests** | Flyway schema & restricted app-user checks, auth/lockout/refresh rotation/reuse, RBAC & ownership, multipart validation, agent error recovery, optimistic locking (`409`), CSV formula sanitization, CORS/security headers |
| AI Agents (`pytest`) | `pytest -v` | **13 tests** | `X-Internal-Key` auth, spoofed/corrupt/empty file rejection, schema normalization across varied vendor layouts, single-retry on invalid JSON, 429 backoff & safe 503 mapping, prompt-injection isolation, categorization & reporting |
| Frontend (`Vitest + RTL`) | `npm test` | **13 tests** | Memory-only token auth & session-expiry modal, RBAC route guards, login/register validation & toggles, month steppers & Dashboard card filters, quick filter chips, Review Queue badges, inline validation & sticky Save/Discard bar, Admin controls |
| CI Pipeline | `.github/workflows/ci.yml` | 4 jobs | Provisioning restricted `ci_app` MySQL privileges, Flyway migration validation on empty MySQL 8.4, Maven tests & JAR package, pytest, Vitest & Vite build, `docker compose config -q` & `docker compose build` (`main` @ `f9d8831`: green) |

---

## Tech Stack

| Layer | Technology |
|---|---|
| Backend API & Orchestration | Java 21, Spring Boot 3.5.16 (Web, Security, Data JPA, Validation, Actuator), JJWT 0.12.6, Flyway |
| AI Microservice | Python 3.12+, FastAPI, Pydantic v2, `google-genai`, PyMuPDF, Tesseract OCR (`pytesseract`), Pillow, `httpx` |
| Frontend SPA | React 18.3, TypeScript 5.7 (`strict`), Vite 6, React Router 6, TanStack Query 5, Recharts 2, custom CSS design tokens |
| Database & Storage | MySQL 8.x (11 normalized tables across `V1__initial_schema.sql` and `V2__seed_categories.sql`), UUID local/volume storage |
| Containerization & Hosting | Docker, Docker Compose, Vercel (frontend + CSP headers), Railway (backend, private agent service, MySQL, volume) |

---

## Repository Structure

```text
.
├── .github/workflows/ci.yml        # Automated CI: MySQL privilege setup, Maven, pytest, Vitest, Docker builds
├── agents/                         # Stateless FastAPI AI service (port 8001, X-Internal-Key protected)
│   ├── app/
│   │   ├── agents/                 # Extractor, Categorizer, Validator, Executive Report agents
│   │   ├── core/                   # Settings, structured Gemini client with retry & 429 backoff, PDF/OCR parser
│   │   ├── routers/                # /health, /v1/extract, /v1/categorize, /v1/validate, /v1/report
│   │   └── schemas/                # Strict Pydantic request/response contracts
│   ├── tests/                      # pytest suites + 50-invoice benchmark fixtures & evaluate.py
│   └── Dockerfile
├── backend/                        # Spring Boot 3.5 REST API (port 8080)
│   ├── src/main/java/com/asifkarim/invoiceagent/
│   │   ├── agent/                  # Internal HTTP agent client & agent_runs tracking
│   │   ├── audit/                  # Append-only security & workflow audit service
│   │   ├── auth/                   # JWT service, refresh token rotation/reuse detection, lockout, RBAC filters
│   │   ├── category/               # Admin-managed expense taxonomy
│   │   ├── common/                 # Standard JSON error handler with traceId
│   │   ├── config/                 # Security, CORS, storage, async executor, admin seeding
│   │   ├── invoice/                # Upload, magic-byte check, processing state machine, validation, review workflow
│   │   ├── report/                 # Dashboard metrics, monthly Gemini executive reports, safe CSV export
│   │   └── user/                   # User management (Admin role/status updates with self-protection)
│   ├── src/main/resources/db/migration/
│   │   ├── V1__initial_schema.sql  # 11 tables: users, refresh_tokens, categories, invoices, invoice_data, ...
│   │   └── V2__seed_categories.sql # Default expense categories
│   └── Dockerfile
├── frontend/                       # React + TypeScript SPA (port 5173)
│   ├── src/
│   │   ├── api/                    # Memory-only token store, single-flight silent refresh client, typed endpoints
│   │   ├── components/             # AppShell (desktop/tablet rail/mobile drawer), Icons, Input/PasswordInput, Modal, Toast
│   │   ├── hooks/                  # AuthProvider, ProtectedRoute, PublicOnlyRoute, session-expiry recovery
│   │   ├── pages/                  # Dashboard, Upload, Invoices, InvoiceDetail, ReviewQueue, Reports, Admin screens
│   │   └── styles/                 # Design system CSS variables (tokens.css) and responsive rules (app.css)
│   └── vercel.json                 # Production SPA routing and Content-Security-Policy headers
├── docker/                         # MySQL initialization & local container support
├── scripts/seed_demo.py            # Synthetic demo invoice seeder CLI
├── docs/                           # Architecture, PRD/TRD, OpenAPI 3.1, schema, UX specs, testing matrix
└── docker-compose.yml              # Full local stack orchestration (MySQL, backend, agents, frontend)
```

---

## Role-Based Access & Data Model

### RBAC Matrix

| Capability | `USER` | `REVIEWER` | `ADMIN` |
|---|---|---|---|
| Upload invoices & monitor processing | Own uploads | All uploads | All uploads |
| View/download invoice list, detail, & original PDF/image | Own only (`404` otherwise) | All invoices | All invoices |
| Dashboard KPIs & analytics charts | Own scope | Organization-wide | Organization-wide |
| Review queue, manual field edits, approve/reject, reprocess | Forbidden (`403`) | Yes (cannot self-approve: `403`) | Yes |
| Monthly executive reports & CSV export | Forbidden (`403`) | Yes | Yes |
| Manage users, categories, audit logs, & delete invoices | Forbidden (`403`) | Forbidden (`403`) | Yes (cannot self-deactivate) |

### Database Schema (`11` Flyway-Managed Tables)
- **Identity & Access:** `users` (locked counters, roles), `refresh_tokens` (SHA-256 hashes, family revocation), `audit_log` (append-only security/workflow trail).
- **Invoice Core:** `invoices` (status state machine, file SHA-256, optimistic `@Version`), `invoice_data`, `line_items`, `categories`.
- **AI & Review:** `agent_runs` (model, latency, token/error tracking), `validation_results` (deterministic + semantic severity findings), `corrections` (reviewer feedback diffs), `monthly_reports`.

---

## API Overview (`/api/v1`)

Full OpenAPI contract: [docs/openapi.yaml](docs/openapi.yaml).

| Group | Key Endpoints |
|---|---|
| Authentication | `POST /auth/register`, `POST /auth/login`, `POST /auth/refresh`, `POST /auth/logout`, `GET /auth/me` |
| Invoices & Processing | `POST /invoices` (multipart batch `207`), `GET /invoices` (search/status/category/date/sort pagination), `GET /invoices/{id}`, `GET /invoices/{id}/file`, `GET /invoices/{id}/history`, `DELETE /invoices/{id}` |
| Review Workflow | `PATCH /invoices/{id}/data` (version-checked edits + validation refresh), `POST /invoices/{id}/approve`, `POST /invoices/{id}/reject`, `POST /invoices/{id}/reprocess` |
| Analytics & Reporting | `GET /dashboard/summary?month=YYYY-MM`, `GET /reports/monthly/{period}`, `POST /reports/monthly/{period}`, `GET /reports/export?from=...&to=...` |
| Administration | `GET/POST/PATCH /categories`, `GET/PATCH /admin/users`, `GET /admin/audit-log` |

---

## Project Documentation

| Document | Purpose |
|---|---|
| [docs/PRD.md](docs/PRD.md) | Product requirements, personas, acceptance criteria, and scope boundaries |
| [docs/TRD.md](docs/TRD.md) | Technical architecture, security controls, environment matrix, and hosting topology |
| [docs/schema.md](docs/schema.md) | Relational schema, indexes, state transitions, and privilege model |
| [docs/app-flow.md](docs/app-flow.md) | User flows, screen states (loading/empty/error), and role routing |
| [docs/design.md](docs/design.md) | UI design tokens, typography, component specs, and accessibility targets |
| [docs/openapi.yaml](docs/openapi.yaml) | Complete REST API contract |
| [docs/testing.md](docs/testing.md) | Automated + manual QA matrix and verification log |
| [docs/tracker.md](docs/tracker.md) | Phased delivery roadmap and completion log |
| [AGENTS.md](AGENTS.md) | Security-by-design rules and repository coding conventions |

---

## Getting Started

### Prerequisites
- Docker and Docker Compose (recommended for one-command startup)
- Or for local development without Docker: Java 21 + Maven, Node.js 20+, Python 3.12+ (with Tesseract OCR and Poppler for image/PDF processing), and MySQL 8.x
- A Gemini API key from Google AI Studio (`https://aistudio.google.com/apikey`)

### Option 1: Quick Start with Docker

```bash
cp .env.example .env
# Populate DB passwords, JWT_SECRET, AGENT_INTERNAL_KEY, and GEMINI_API_KEY in .env
docker compose up --build
```

Services started by `docker-compose.yml`:
- **MySQL:** `localhost:3306`
- **Backend API:** `http://localhost:8080/api/v1` (health: `http://localhost:8080/actuator/health`)
- **Agent Service (internal):** `http://localhost:8001/health`

Note: `docker-compose.yml` does not include a `frontend` container; run `cd frontend && npm ci && npm run dev` locally to serve the UI at `http://localhost:5173`.

To bootstrap an initial Admin account in development, temporarily set `SEED_ADMIN_EMAIL` and `SEED_ADMIN_PASSWORD` in `.env` for the first startup, then remove them.

### Option 2: Local Development Without Docker

Export `.env` variables into your shell before starting `backend` or `agents` (and set `GEMINI_MODEL=gemini-3.5-flash-lite`).

```bash
# 1. Start MySQL (via Docker or local MySQL 8.x instance)
docker compose up mysql

# 2. Backend API (port 8080; load .env vars first)
cd backend && mvn spring-boot:run

# 3. AI Agent Service (port 8001; load .env vars first)
cd agents && python -m venv .venv
# Windows: .venv\Scripts\activate  |  Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --port 8001 --reload

# 4. Frontend SPA (port 5173)
cd frontend && npm ci && npm run dev
```

### Seeding Demo Invoices

```bash
python scripts/seed_demo.py --api-url http://localhost:8080/api/v1 --email <user-email> --password <password> --count 5
```

---

## Running Tests & Accuracy Evaluation

```bash
# Backend unit & MySQL integration tests (load .env and set MYSQL_TEST_ENABLED=true)
cd backend && MYSQL_TEST_ENABLED=true mvn -B test

# FastAPI agent suite
cd agents && pytest -v

# Unified reproducible evaluation suite (live Gemini or offline mock)
python evaluation/run_evaluation.py --mode live --model gemini-3.5-flash-lite
python evaluation/run_evaluation.py --mode mock --seed 42

# Standalone repo evaluation scripts (50-invoice extraction & 40-invoice categorization)
cd agents && python -m tests.evaluate && python -m tests.evaluate_categories

# Frontend build & Vitest suite
cd frontend && npm run build && npm test
```

---

## Production Build, Deployment & Operations

### Build Artifacts

```bash
cd backend && mvn -DskipTests package
cd frontend && npm ci && npm run build
docker build -t invoice-agent-backend ./backend
docker build -t invoice-agent-agents ./agents
```

### Deployment Topology (Vercel + Railway)
- **Frontend (Vercel):** Deploy `frontend/` with `VITE_API_BASE_URL` pointing to the public backend `/api/v1` URL. Strict CSP and security headers are configured in [frontend/vercel.json](frontend/vercel.json).
- **Backend & Agents (Railway):** Deploy `backend/` and `agents/` as separate services over private networking; expose only the backend publicly so `agents/` stays unreachable without `X-Internal-Key`.
- **Database & Uploads:** Railway MySQL + persistent volume mounted at `UPLOAD_DIR`.
- **Pre-release checklist:** Verify `COOKIE_SECURE=true`, strong unique `JWT_SECRET` and `AGENT_INTERNAL_KEY`, exact `CORS_ALLOWED_ORIGIN` matching the Vercel domain, and `SEED_ADMIN_*` unset.

### Release & Rollback Procedure
1. Confirm all CI jobs pass on `main` and take a database backup before schema migrations.
2. Deploy **Backend** (Flyway runs forward-only migrations on startup), then **Agents**, then **Frontend**.
3. Verify `/actuator/health`, sign in, upload a synthetic invoice, and confirm status transition.
4. **Rollback:** Promote the prior Vercel deployment for frontend or redeploy the prior Railway image for backend/agents; for database schema rollbacks, ship a corrective migration or restore from the pre-deploy dump.

### Database Backup & Restore

```bash
export MYSQL_PWD="<password>"

# Backup (without passing password on CLI args)
mysqldump --single-transaction --routines -h <host> -u <user> <database> | gzip > backup_$(date +%F).sql.gz

# Restore into an empty/recreated database
gunzip < backup_YYYY-MM-DD.sql.gz | mysql -h <host> -u <user> <database>

unset MYSQL_PWD
```

---

## Troubleshooting

| Symptom | What to Check |
|---|---|
| Invoices remain in `PROCESSING` | Verify `agents` service is running, `AGENT_BASE_URL` resolves, and `AGENT_INTERNAL_KEY` matches in both services |
| Invoices transition to `FAILED` | Correlate `traceId` in backend/agent logs; check `GEMINI_API_KEY`, `GEMINI_MODEL`, and Gemini quota/429 limits |
| Login succeeds but session refresh fails | Keep `COOKIE_SECURE=false` on local HTTP (`http://localhost`); ensure `CORS_ALLOWED_ORIGIN` matches frontend origin exactly |
| Upload rejected immediately | Validate actual file magic bytes (PDF/PNG/JPG), non-empty payload, <= 10 files per batch, and size <= `MAX_UPLOAD_MB` |
| OCR returns empty text on scans | Ensure Tesseract OCR and Poppler binaries are installed on PATH and image resolution meets minimum threshold |

---

## Release Readiness Checklist

- [x] Automated test suites passing (`29` Maven tests against MySQL 8.0, `13` pytest tests, `13` Vitest UI/workflow tests, clean `tsc -b && vite build`)
- [x] Live end-to-end API and multi-viewport (`360px` / `768px` / `820px` / `1280px`) browser verification completed on local stack
- [x] Extraction & categorization accuracy benchmarks measured and documented (`50/50 = 100.0%` unified / `49/50 = 98.0%` standalone extraction; `190/214 = 88.79%` unified / `200/214 = 93.5%` standalone categorization; `10/10` seeded errors detected, `0` false auto-approvals)
- [x] Secrets scan clean; `.env` excluded from Git
- [ ] Live production deploy to Vercel/Railway, slow-3G/offline (`UI-02`/`UI-03`) & Lighthouse (`A11Y-02`) pass, scratch-DB restore drill, and demo recording
