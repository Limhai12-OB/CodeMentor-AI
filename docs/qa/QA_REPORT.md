# QA Report: CodeMentor AI

**Date:** 2026-11-29 · **Build:** `main` @ 2daa609 (Phases 0–2 implemented) · **Environment:** macOS 26.6.2, Apple M4, 16 GB · PostgreSQL 17.12 + pgvector 0.8.7 (Docker) · Ollama 0.40.11 with qwen3:4b, qwen2.5:7b, gemma3:4b, llama3.2:3b, bge-m3

Related: [TEST_CASES.md](TEST_CASES.md) · [AI_EVALUATION_RESULTS.md](AI_EVALUATION_RESULTS.md) · [SECURITY_TEST_REPORT.md](SECURITY_TEST_REPORT.md)

## 1. Summary and MVP verdict

**Verdict: NOT ready for MVP release.** Not a close call: the product's core features don't exist yet.

- **Implemented (2 of 10 roadmap phases, 44 of 183 tasks):**
  - the application foundation (shell, design system, backend platform, jobs, security);
  - local-AI integration (Ollama connection, model discovery, routing, health, settings UI, privacy page).
- **Not implemented:** everything a learner uses. That is project import, file filtering, language detection, parsing, indexing, semantic search, project overview, file explorer, code viewer, learning paths, lessons, code explanations, quizzes, answer evaluation and progress (Phases 3–9). These were **not tested, because there is nothing to test**. They are listed as blocked in TEST_CASES.md, not as passed.
- **What exists works well.** Every automated suite passes, and 35 of 36 adversarial API probes passed against the real stack. The defects found are medium or low severity, plus one high-severity product risk in the default model routing (QA-007).
- **Independence caveat.** This QA pass was performed by the same agent that implemented Phases 1–2. Black-box probes were written fresh and found real defects, but an independent reviewer and human usability testing are still needed before release (PRD pilot, decision D3).

## 2. What was executed

| Suite | Command | Executed | Result |
|---|---|---|---|
| Backend unit tests | `./mvnw verify` (Surefire) | 2026-11-29 | ✅ 44 passed, 0 failed |
| Backend integration (Testcontainers + fake Ollama) | `./mvnw verify` (Failsafe) | 2026-11-29 | ✅ 49 passed, 0 failed (with Spotless, Modulith, OpenAPI snapshot) |
| Live tests against real Ollama | `./mvnw verify -Plive-ai` | 2026-11-29 | ✅ 6 passed (`OllamaLiveAiIT` 5, `ModelEvaluationLiveAiIT` 1), in the same run: 55 ITs total, 0 skipped |
| Frontend typecheck + lint | `pnpm typecheck && pnpm lint` | 2026-11-29 | ✅ clean |
| Frontend unit/component (incl. axe) | `pnpm test` | 2026-11-29 | ✅ 94 passed (10 files) |
| Frontend e2e (Playwright, 3 viewports, axe) | `pnpm test:e2e` | 2026-11-29 | ✅ 35 passed, 10 skipped by design (screenshot-only cases at non-target sizes; live specs need `CODEMENTOR_LIVE_URL`). The live spec was run separately against the real stack: 2/2 passed |
| Black-box API probe against running backend + real Ollama | `python3 scripts/qa/api_probe.py` | 2026-11-29 | **35 passed, 1 failed** (QA-001) |
| Manual checks (curl, browser) | see defects | 2026-11-29 | 3 additional defects (QA-002, QA-003, QA-004) |
| Static review of the Ollama client and prompt handling | — | 2026-11-29 | QA-005 |

**Regression:** Phase 2 changed Phase 1 code: shell, dashboard, navigation, system info, OpenAPI typing. All Phase 1 tests still pass, and Phase 1 e2e specs were updated only where behaviour intentionally changed (Settings now opens AI & models). A Phase 1 focus bug (skip link not the first Tab stop after load) was found and fixed during Phase 2.

## 3. Coverage by requested area

| Area | Status |
|---|---|
| 1. Functional | Ollama integration and model configuration tested. All other functions: ⛔ not implemented |
| 2. Frontend | Navigation, AI settings, privacy, status, loading/empty/error states, responsive, keyboard: ✅ tested. Import, overview, explorer, viewer, learning screens: ⛔ not implemented |
| 3. Backend | Validation, persistence (AI settings, jobs), error handling, processing status (jobs), contracts, pagination: ✅. Entity relationships for projects/learning: ⛔ tables don't exist. Authorization: n/a (single local user, ADR-6) |
| 4. Repository processing security | ⛔ Entirely blocked (no import). API exposure protections: ✅ 14/14 |
| 5. AI quality | Robustness: ✅ (1 failure, QA-003). Explanation/lesson/quiz/retrieval quality: ⛔ no producer |
| 6. Ollama | ✅ unavailable, missing, loading, timeout, invalid config, embeddings, failures, switching, resources. 2 defects (QA-001, QA-003) |
| 7. Performance | AI and API measurements taken (real numbers). Import/indexing/search/generation features: ⛔ |
| 8. Regression | ✅ (see §2) |

## 4. Defects

### QA-001 · Medium · Connection test misreports a non-Ollama server as a missing model
- **Steps:** `POST /api/v1/ai/connection/test {"baseUrl":"http://127.0.0.1:8080"}`, or in Settings › AI & models enter any HTTP server that isn't Ollama and click *Test connection*.
- **Expected:** "No Ollama server answered at this address" (unreachable/not Ollama).
- **Actual:** `{"reachable":false,"error":{"code":"MODEL_NOT_INSTALLED","detail":"Ollama doesn't have this model: {\"detail\":\"Resource not found\"…"}}`. This is misleading: the user is told to install a model.
- **Evidence:** probe OLL-02.
- **Suggested fix:** in `AiSettingsService.testConnection` (and `OllamaStatusService`), treat any non-2xx from `/api/version`, or a body without `version`, as "not an Ollama server" (`AI_UNAVAILABLE` with a specific detail). Map 404 → `MODEL_NOT_INSTALLED` only for model-scoped calls.

### QA-002 · Medium · Per-task routing update silently clears unspecified options, removing the output cap
- **Steps:** `PUT /api/v1/ai/routing/QUICK_TASK {"model":"llama3.2:3b"}` (with a current `If-Match`).
- **Expected:** only the model changes, or the API rejects incomplete input. Temperature 0.20, `num_ctx` 4096, `num_predict` 400 and the fallback should be kept.
- **Actual:** the route is saved as `llama3.2:3b|||` (temperature, num_ctx, num_predict, fallback, seed all `NULL`). Later requests use `num_ctx` 8192, Ollama's default temperature and **no `num_predict` limit** (bounded only by the 30 s total timeout).
- **Evidence:** API response with `"temperature":null,"numCtx":null,"numPredict":null`; DB row `QUICK_TASK|llama3.2:3b|||`.
- **Impact:** the settings UI always sends the full route, so UI users aren't affected; API clients and future code are.
- **Suggested fix:** merge omitted fields with the current route (PATCH semantics), or require all fields. Document it in API_CONTRACTS §10 and add an IT.

### QA-003 · Low-Medium · Health check reports OK for a model that produced no answer
- **Steps:** run the health check with qwen3:4b assigned (default).
- **Expected:** the probe confirms the model can answer; otherwise WARN "model reasons beyond the probe budget".
- **Actual:** "OK · 2.3 s" with only the generic "always reasons" warning. The probe's 8-token budget is spent on reasoning: `content=''`, `done_reason=length`.
- **Evidence:** direct call with the same probe parameters, `content= '' thinking_len= 32 done_reason= length`.
- **Suggested fix:** for ALWAYS-thinking models, give the probe the thinking allowance and require non-empty content, or report the probe as "loads; answer not verified".

### QA-004 · Low · Some 400 responses are Tomcat HTML instead of Problem Details
- **Steps:** `POST /api/v1/ai/models/..%2F..%2Fetc%2Fpasswd/unload`.
- **Expected:** `application/problem+json` with `code` and `correlationId` (API_CONTRACTS §2.4).
- **Actual:** `400`, `text/html`, Tomcat "HTTP Status 400 – Bad Request" page. Nothing is accessed; it's a format inconsistency only.
- **Suggested fix:** register a Tomcat error page or `ErrorReportValve` that forwards to Spring's error handling, or configure `encodedSolidusHandling`, so all errors use the Problem format.

### QA-005 · Low · Ollama responses are not size-bounded
- **Evidence:** `OllamaClient` reads JSON with `BodyHandlers.ofString()` (lines 361, 371) and NDJSON with unbounded `readLine()` (line 281).
- **Risk:** a malicious server configured as Ollama (non-local addresses need explicit confirmation) could exhaust backend memory.
- **Suggested fix:** cap body size, line length and accumulated output.

### QA-006 · Info · Connection test can reach arbitrary hosts (SSRF-shaped)
Mitigated by loopback binding, the Host allow-list, and the required custom header that browsers can't send cross-origin. No action is needed for the MVP. Details: SECURITY_TEST_REPORT §3.

### QA-007 · High (product) · Default model for structured tasks can't produce structured output
- **Evidence:** qwen3:4b JSON validity 0/3 within the routed budget (`done_reason=length`, empty content). With 4 000 tokens it's valid, but takes 55 s per question (MODEL_EVALUATION run #1).
- **Impact:** quiz generation (and any JSON lesson output) would fail or be very slow with the shipped defaults.
- **Fix:** owner decision G2a (proposal: qwen2.5:7b for quiz generation). Tracked as decision D5.

### QA-008 · Medium (product) · First answer token 15.5 s with the default chat/explanation model
- **Evidence:** qwen3:4b warm first *answer* token 15.5 s, total 24.4 s, vs 39–82 ms for non-reasoning models. NFR-003 (≤ 5 s) is met only if visible reasoning counts as output.
- **Fix:** G2a decision (proposal: gemma3:4b, quality to be confirmed with DS-EXP).

### REPO-1 · High (process) · GitHub `main` compromised
See SECURITY_TEST_REPORT §3. Local work isn't pushed until the owner secures the account and approves restoring `main`.

## 5. Release blockers (MVP)

1. Phases 3–9 not implemented: import, intelligence, overview, learning path, Deep Dive, lessons, Practice Lab, progress (139 of 183 tasks open).
2. Repository-processing security tests RS-01 to RS-09 must pass once import exists.
3. AI quality evaluation (DS-EXP, DS-LES, DS-QZ, retrieval recall@10 ≥ 0.80) must be run and meet AI_EVALUATION targets.
4. QA-007 / QA-008 routing decision (G2a).
5. REPO-1: restore a trustworthy `origin/main`.
6. Pilot / usability testing with learners (PRD; open decision D3).

## 6. Recommended next steps

1. Fix QA-001 to QA-004 (small, contained) before starting Phase 3. QA-005 can go with P3 hardening.
2. The owner decides G2a and G2, and secures GitHub.
3. Implement Phase 3 with RS-01 to RS-08 as acceptance tests from day one.
