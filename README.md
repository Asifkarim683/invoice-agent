# Invoice and Expense Processing Agent System

A full-stack, multi-agent application that extracts, categorizes, and validates invoices, with a human review queue, dashboard, monthly report, and CSV export.

Stack: Spring Boot (API and orchestration), React (UI), Python FastAPI (AI agents), MySQL.

Data notice: invoice content is sent to the Gemini API for processing. On the free tier, Google may use submitted content to improve its products. Use synthetic or public sample invoices only.

## Architecture

```mermaid
flowchart LR
    U[Browser / React UI] -->|HTTPS + JWT + httpOnly Cookie| B[Spring Boot API]
    B -->|JDBC / Flyway| M[(MySQL 8.4)]
    B -->|Local / Volume| S[UUID File Storage]
    B -->|Private HTTP + X-Internal-Key| A[FastAPI Agent Service]
    A -->|Structured JSON| G[Gemini API]
```

## Documentation

| File | Purpose |
|---|---|
| docs/PRD.md | Problem, users, features, out of scope |
| docs/TRD.md | Architecture, stack, auth, hosting, security |
| docs/app-flow.md | Screens, navigation, states |
| docs/design.md | Design tokens and components |
| docs/schema.md | Database schema and access rules |
| docs/tracker.md | Phases and progress |
| docs/testing.md | QA checklist |
| docs/openapi.yaml | API specification (view in Swagger Editor or Swagger UI) |
| AGENTS.md | Rules for AI coding assistants |

## Prerequisites

- Docker and Docker Compose
- Java 21 and Maven (for local backend development)
- Node.js 20 or later (frontend)
- Python 3.12 (agents), plus Tesseract OCR and Poppler installed locally if running agents outside Docker
- A free Gemini API key from Google AI Studio (https://aistudio.google.com/apikey)

## Quick start (Docker)

```
cp .env.example .env
# fill in the empty values in .env (see comments in the file)
docker compose up --build
```

- Frontend: http://localhost:5173
- API: http://localhost:8080/api/v1
- Agent service (internal): http://localhost:8001/health

For the first admin account in development, set `SEED_ADMIN_EMAIL` and `SEED_ADMIN_PASSWORD` in `.env` for the first start only, then remove them.

## Local development without Docker

```
# database
docker compose up mysql

# backend
cd backend && mvn spring-boot:run

# agents
cd agents && python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --port 8001 --reload

# frontend
cd frontend && npm install && npm run dev
```

## Running tests

```
cd backend && mvn test
cd agents && pytest
cd frontend && npm test
```

Extraction accuracy on the sample set: `cd agents && python -m tests.evaluate`

## Production build

```
cd backend && mvn -DskipTests package        # produces the JAR
cd frontend && npm ci && npm run build        # produces dist/
docker build -t invoice-agent-backend ./backend
docker build -t invoice-agent-agents ./agents
```

Deployment targets (see TRD section 9):
- Frontend: Vercel, with `VITE_API_BASE_URL` set to the production API URL.
- Backend and agents: Railway, two services on private networking; only the backend has a public domain.
- Database: Railway MySQL. Uploads: a persistent volume mounted at `UPLOAD_DIR`.

Production settings to confirm before release: `COOKIE_SECURE=true`, strong `JWT_SECRET` and `AGENT_INTERNAL_KEY`, `CORS_ALLOWED_ORIGIN` set to the real frontend URL, `SEED_ADMIN_*` unset.

## Releasing

1. All CI checks green on the main branch.
2. Take a database backup (below).
3. Deploy the backend (migrations run on startup), then the agents, then the frontend.
4. Check `/actuator/health`, log in, upload a sample invoice, confirm the status changes.

## Rolling back a failed deployment

- Frontend: in Vercel, promote the previous deployment.
- Backend or agents: in Railway, redeploy the previous successful deployment.
- Database: Flyway migrations are forward-only. If a migration caused the failure, either ship a new corrective migration or restore the pre-deploy backup (below). Always back up before deploying a migration.

## Database backup and restore

Provide the password through an environment variable or a protected options file, not on the command line.

```
export MYSQL_PWD="<password>"

# backup (daily, keep 14 days)
mysqldump --single-transaction --routines -h <host> -u <user> <database> | gzip > backup_$(date +%F).sql.gz

# restore into an empty or recreated database
gunzip < backup_YYYY-MM-DD.sql.gz | mysql -h <host> -u <user> <database>

unset MYSQL_PWD
```

Also back up the uploads volume (for example, a nightly archive of `UPLOAD_DIR`). Test a restore on a scratch database at least once before release.

## Troubleshooting

| Symptom | Check |
|---|---|
| Invoices stay in PROCESSING | Agent service running; `AGENT_BASE_URL`; `AGENT_INTERNAL_KEY` matches in both services |
| Invoices become FAILED | Agent logs (look up the trace ID); `GEMINI_API_KEY` and `GEMINI_MODEL`; free-tier quota or rate limit (429); provider outage |
| Login works but refresh fails | `COOKIE_SECURE` must be false on plain http local; CORS origin must match exactly |
| Upload rejected unexpectedly | File type by content, size limit, `MAX_UPLOAD_MB` |
| OCR returns empty text | Tesseract and Poppler installed; image resolution |

## Results

Measured on the 50-invoice synthetic dataset (`agents/tests/fixtures/invoices/`) and Phase 1-8 automated verification suites (`gemini-3.5-flash-lite` for live Gemini runs):

| Metric | Target | Measured |
|---|---|---|
| Field accuracy (vendor, number, date, total) | 90% | 98.0% (49/50 on each key field) |
| Category accuracy | 80% | 96.3% (206/214 lines across 40 clean invoices) |
| Seeded errors detected | 100% | 100% (10/10 seeded-error cases caught in `ValidationAndWorkflowUnitTests`) |
| Wrong auto-approvals | 0 | 0 (0/10 seeded errors auto-approved) |
| Median processing time | under 30 s | 2.73 s (extraction step) |

## Demo data

To seed synthetic demo invoices into a running environment:

```
python scripts/seed_demo.py --api-url http://localhost:8080/api/v1 --email <user-email> --password <password> --count 5
```

## Release checklist

- [x] All automated tests pass (Backend: Maven + MySQL, Agents: pytest, Frontend: Vite build + Vitest)
- [ ] All cases in docs/testing.md are Pass (automated/security/backup-dump cases passed; live browser/mobile/Lighthouse and production deploy checks pending)
- [x] Secrets scan clean; `.env` not committed
- [ ] Production environment variables reviewed (set in Vercel and Railway on deploy)
- [ ] Backup and restore verified (`mysqldump --single-transaction --no-tablespaces` verified on all 12 tables; scratch-DB restore to be tested during deployment setup)
- [x] Metrics recorded above
- [ ] Demo data and demo video ready (`scripts/seed_demo.py` ready; demo video pending live recording)
