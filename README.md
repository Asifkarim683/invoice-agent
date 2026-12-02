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

## Measured Accuracy & Verification

Measured against the 50-invoice synthetic benchmark (`agents/tests/fixtures/invoices/`: 40 varied clean layouts across 1-12 line items plus 10 seeded-error invoices) and verified by CI + live end-to-end QA (`gemini-3.5-flash-lite` for live Gemini runs):

| Metric | Target | Measured Result |
|---|---|---|
| Key-field extraction accuracy (vendor, invoice #, date, total) | >= 90% | **98.0%** (49/50 on each key field) |
| Line-item categorization accuracy | >= 80% | **96.3%** (206/214 lines across 40 clean invoices) |
| Seeded-error detection rate | 100% | **100%** (10/10 caught in `ValidationAndWorkflowUnitTests`) |
| Wrong auto-approvals on seeded errors | 0 | **0** (0/10 auto-approved) |
| Median extraction latency | < 30 s | **2.73 s** (extraction step) |

### Test & CI Coverage

| Layer | Suite | Verified Count | Scope Covered |
|---|---|---|---|
| Backend (`Maven + MySQL`) | `mvn -B test` | **29 tests** | Flyway schema & restricted app-user checks, auth/lockout/refresh rotation/reuse, RBAC & ownership, multipart validation, agent error recovery, optimistic locking (`409`), CSV formula sanitization, CORS/security headers |
| AI Agents (`pytest`) | `pytest` | **13 tests** | `X-Internal-Key` auth, spoofed/corrupt/empty file rejection, schema normalization across varied vendor layouts, single-retry on invalid JSON, 429 backoff & safe 503 mapping, prompt-injection isolation, categorization & reporting |
| Frontend (`Vitest + RTL`) | `npm test` | **13 tests** | Memory-only token auth & session-expiry modal, RBAC route guards, login/register validation & toggles, month steppers & Dashboard card filters, quick filter chips, Review Queue badges, inline validation & sticky Save/Discard bar, Admin controls |
| CI Pipeline | `.github/workflows/ci.yml` | 4 jobs | Provisioning restricted `ci_app` MySQL privileges, Flyway migration validation, Maven tests & JAR package, pytest, Vitest & Vite build, `docker compose config` & image builds |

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

Services started:
- **Frontend:** `http://localhost:5173`
- **Backend API:** `http://localhost:8080/api/v1` (health: `http://localhost:8080/actuator/health`)
- **Agent Service (internal):** `http://localhost:8001/health`

To bootstrap an initial Admin account in development, temporarily set `SEED_ADMIN_EMAIL` and `SEED_ADMIN_PASSWORD` in `.env` for the first startup, then remove them.

### Option 2: Local Development Without Docker

```bash
# 1. Start MySQL
docker compose up mysql

# 2. Backend API (port 8080)
cd backend && mvn spring-boot:run

# 3. AI Agent Service (port 8001)
cd agents && python -m venv .venv
# Windows: .venv\Scripts\activate  |  Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --port 8001 --reload

# 4. Frontend SPA (port 5173)
cd frontend && npm install && npm run dev
```

### Seeding Demo Invoices

```bash
python scripts/seed_demo.py --api-url http://localhost:8080/api/v1 --email <user-email> --password <password> --count 5
```

---

## Running Tests & Accuracy Evaluation

```bash
# Backend unit & MySQL integration tests (requires MYSQL_TEST_ENABLED=true and configured DB env vars)
cd backend && mvn -B test

# FastAPI agent suite
cd agents && pytest -v

# 50-invoice synthetic extraction & categorization benchmark
cd agents && python -m tests.evaluate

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
- [x] Extraction & categorization accuracy benchmarks measured and documented (`98.0%` field accuracy, `96.3%` category accuracy, `0` false auto-approvals)
- [x] Secrets scan clean; `.env` excluded from Git
- [ ] Live production deploy to Vercel/Railway, slow-3G/offline (`UI-02`/`UI-03`) & Lighthouse (`A11Y-02`) pass, scratch-DB restore drill, and demo recording
