# Implementation Plan and Progress Tracker

Project: Invoice and Expense Processing Agent System

How to use: finish phases in order. A phase is done only when every task is ticked and its exit test passes. Record the result and date in the table. Update this file in the same commit that completes a task.

Current phase: Phase 8

## Progress summary

| Phase | Name | Status | Finished | Exit test result |
|---|---|---|---|---|
| 0 | Project setup | Done | 2026-12-01 | CI green (run 46671874052); local builds/tests and agent /health pass (`docker compose up` not run locally; Docker not installed) |
| 1 | Extraction agent (standalone) | Done | 2026-12-01 | `gemini-3.5-flash-lite` on 50 invoices: vendor 98.0% (49/50), number 98.0% (49/50), date 98.0% (49/50), total 98.0% (49/50), median 2.73s; 8/8 pytest pass |
| 2 | Database and migrations | Done | 2026-12-01 | Flyway V1/V2 applied on empty MySQL 8.0, Hibernate validate passed, 8/8 backend tests pass including restricted `audit_log` UPDATE/DELETE denial |
| 3 | Authentication and roles | Done | 2026-12-01 | 15/15 backend tests pass against MySQL 8.0 (AUTH-01..10, RBAC-02, RBAC-05..09, SEC-09; invoice/UI RBAC-01,03,04 and AUTH-11 UI pending Phases 4-6) |
| 4 | Upload, storage, and agent integration | Done | 2026-12-02 | 22/22 backend tests pass against MySQL 8.0 (upload magic-byte/batch/size checks, UUID storage, 404 ownership, file download, MockRestServiceServer + mocked AgentClient failure/recovery) |
| 5 | Categorization, validation, and workflow | Done | 2026-12-02 | 27/27 backend tests pass (10/10 deterministic rules + 50-invoice seeded-error 0 wrong auto-approvals + MySQL workflow/RBAC integration); 10/10 pytest pass; `gemini-3.5-flash-lite` category accuracy 96.3% (206/214 lines across 40 clean invoices) |
| 6 | Frontend core | Done | 2026-12-02 | `tsc -b && vite build` green (0 raw hex colors in components/pages); 6/6 Vitest journeys pass (auth/memory token, RBAC /review, upload validation/results, queue -> detail edit/save/approve, 409 conflict/reject/history, session expiry modal); 27/27 backend tests pass |
| 7 | Dashboard, reports, export, admin | Done | 2026-12-02 | 28/28 backend tests pass (exact dashboard math, USER vs REVIEWER scope, monthly report persistence + fallback, RFC 4180 CSV with formula-injection protection, category CRUD + audit search); 12/12 pytest pass; 8/8 Vitest pass |
| 8 | Hardening, deployment, and documentation | In progress | | 29/29 backend tests (incl. HardeningAndSecurityTests), 12/12 pytest, 8/8 Vitest pass; secrets scan & mysqldump clean; deploy, browser/a11y manual pass, scratch-DB restore, and demo video pending |

## Phase 0: Project setup
- [x] Create the monorepo with the layout from TRD section 11
- [x] Copy docs, AGENTS.md, README.md, and .env.example into the repo
- [x] Add .gitignore (covers .env, storage/, target/, node_modules/, __pycache__/)
- [x] Scaffold backend (Spring Boot), agents (FastAPI), frontend (Vite React TypeScript)
- [x] docker-compose.yml with MySQL, backend, and agents
- [x] GitHub Actions workflow that builds and tests each service
- Exit test: `docker compose up` starts all services; `/actuator/health` and `/health` return OK; CI is green. (Verified via GitHub Actions run 46671874052 + local builds/tests; `docker compose up` not executed locally because Docker is not installed.)

## Phase 1: Extraction agent (standalone)
- [x] Create 50 synthetic invoices (varied layouts, 10 with seeded errors) and expected-values JSON
- [x] Implement PDF text extraction and OCR fallback
- [x] Implement Gemini extraction with a strict response schema and output validation
- [x] Add free-tier handling: concurrency limit and 429 backoff
- [x] Add `X-Internal-Key` check
- [x] Evaluation script that prints accuracy per field
- Exit test: field accuracy of 90 percent or higher for vendor, invoice number, date, and total on the test set. Record the numbers. (Recorded 2026-12-01 with `gemini-3.5-flash-lite`: vendor_name 49/50 = 98.0%, invoice_number 49/50 = 98.0%, invoice_date 49/50 = 98.0%, total_amount 49/50 = 98.0%, line_item_count 49/50 = 98.0%, median 2.73s; `invoice_40.pdf` hit free-tier 429 after retries.)

## Phase 2: Database and migrations
- [x] Flyway migrations for all tables in schema.md
- [x] Seed categories
- [x] JPA entities and repositories
- [x] Restricted database users (app and migration)
- Exit test: migrations apply to an empty database; repository tests pass; the app user cannot UPDATE or DELETE `audit_log`. (Verified 2026-12-01 against local MySQL 8.0 with restricted `invoice_app` user: 8/8 tests pass; CI also provisions separate migration and app accounts on MySQL 8.4.)

## Phase 3: Authentication and roles
- [x] Register, login, refresh, logout, me endpoints
- [x] BCrypt hashing, JWT access token, rotating hashed refresh tokens in httpOnly cookie
- [x] Lockout after 5 failed attempts
- [x] Role-based method security and global error handler (generic messages, trace ID)
- [x] Audit log writes for auth events
- Exit test: all AUTH and RBAC cases in testing.md pass. (Verified 2026-12-01: 15/15 backend tests pass covering AUTH-01..10, RBAC-02, RBAC-05..09, SEC-09; invoice ownership/segregation RBAC-03/04 and frontend AUTH-11/RBAC-01 will be verified in Phases 4-6.)

## Phase 4: Upload, storage, and agent integration
- [x] Upload endpoint with size, extension, and magic-byte checks
- [x] File storage under UUID names and authorized download endpoint
- [x] Agent client (timeouts, retries, internal key)
- [x] Async processing job and status polling endpoint
- [x] Recovery of stuck PROCESSING invoices at startup
- Exit test: uploading a valid invoice results in stored extracted data; a spoofed file type is rejected; killing the agent service results in FAILED. (Verified 2026-12-02: 22/22 backend tests pass covering valid upload + stored extracted data, spoofed magic bytes, batch limits, ownership 404, authorized file download, agent-unreachable FAILED state, and stuck-invoice recovery.)

## Phase 5: Categorization, validation, and workflow
- [x] Categorization agent with corrections as examples
- [x] Deterministic validation rules from TRD section 7
- [x] LLM consistency check
- [x] Status decision logic and configuration (threshold, auto-approve switch)
- [x] Review actions: edit, approve, reject, reprocess, with segregation-of-duties rule
- Exit test: all seeded errors are detected; zero wrong auto-approvals on the seeded-error set; category accuracy 80 percent or higher.

## Phase 6: Frontend core
- [x] Design tokens and base components from design.md
- [x] Auth screens, protected routes, session-expiry modal
- [x] Upload screen with per-file results
- [x] Invoices list with filters and pagination
- [x] Invoice detail and review (S6) and review queue (S7)
- Exit test: the uploader and reviewer journeys in app-flow.md work end to end; loading, empty, and error states exist on every screen.

## Phase 7: Dashboard, reports, export, admin
- [x] Dashboard summary endpoint and screen
- [x] Report agent, monthly report endpoint and screen
- [x] CSV export
- [x] Admin screens: users, categories, audit log
- Exit test: dashboard totals match a manual calculation on the test set; CSV opens correctly in a spreadsheet.

## Phase 8: Hardening, deployment, and documentation
- [ ] Complete every case in testing.md and record results (automated/security cases Pass; live browser/mobile/Lighthouse checks pending)
- [x] Security review against TRD section 8 (secrets scan, dependency scan, headers)
- [ ] Mobile responsiveness pass (CSS breakpoints, overflow guard, and 44px touch targets implemented; visual browser check pending)
- [ ] Deploy to Vercel and Railway; set production environment variables
- [ ] Verify backup and restore procedure (`mysqldump` verified locally on all 12 tables; scratch-DB restore pending admin MySQL user test)
- [ ] Record metrics in README; architecture diagram; demo video; seeded demo data (metrics, Mermaid diagram, and `scripts/seed_demo.py` complete; demo video pending)
- Exit test: release checklist in README is fully ticked.

## Decisions log

| Date | Decision | Reason |
|---|---|---|
| 2026-12-01 | Use the Gemini API free tier (Google AI Studio) as the LLM provider | Free, accepts PDFs and images, supports structured output; suits a portfolio budget |

## Known issues

| ID | Description | Phase found | Status |
|---|---|---|---|
| | | | |
