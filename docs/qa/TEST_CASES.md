# Test Cases

**Build:** `main` @ 2daa609 · **Executed:** 2026-11-29

**Status legend:**
- ✅ Executed, passed.
- ❌ Executed, failed (defect ID).
- ⛔ Blocked: the feature isn't implemented yet (phase in brackets). These rows are the test plan for that phase.

**How executed:**
- **Auto:** the automated suites. Backend `./mvnw verify` (+ `-Plive-ai` for real Ollama); frontend `pnpm test` and `pnpm test:e2e`.
- **Probe:** `python3 scripts/qa/api_probe.py` against the running backend with real Ollama.
- **Manual:** browser check against the real stack.

## 1. Functional

| ID | Area | Case | Req. | How | Status |
|---|---|---|---|---|---|
| F-01 | Project import | Upload ZIP, import public GitHub repo, progress, cancel | FR-001–020 (§7.1) | — | ⛔ (P3) |
| F-02 | ZIP validation | Size/file-count limits, corrupt archive, traversal entries | FR-001–020 (§7.1), SECURITY_ARCHITECTURE | — | ⛔ (P3) |
| F-03 | Processing | Pipeline stages, job progress, failure + retry, resume | FR-001–020 (§7.1) | Jobs platform only: Auto (`JobsIT`, 10 cases) | ⛔ feature (P3) · ✅ platform |
| F-04 | File filtering | Ignore build output, vendored deps, binaries, secrets | FR-001–020 (§7.1) | — | ⛔ (P3) |
| F-05 | Language detection | Java / JS / TS detection, frameworks | FR-021–040 (§7.2) | — | ⛔ (P4) |
| F-06 | Code parsing | Symbols, relations, Tree-sitter or fallback | FR-021–040 (§7.2) | — | ⛔ (P4) |
| F-07 | Code indexing | Chunking, embeddings, index versions | FR-021–040 (§7.2) | Embedding call only: Auto + live (`bge-m3` 1024-dim) | ⛔ feature (P4) · ✅ embed API |
| F-08 | Semantic search | Hybrid/keyword/semantic modes, recall@10 | FR-021–048 (§7.2–7.3) | — | ⛔ (P4) |
| F-09 | Learning path | Generation, onboarding, archive | FR-051–063 (§7.4) | — | ⛔ (P5) |
| F-10 | Lessons | Generation, sections, citations | FR-051–063, FR-071–083 | — | ⛔ (P7) |
| F-11 | Explanations | Deep Dive explain symbol/selection, streaming, cancel | FR-071–083 (§7.5) | Gateway streaming + cancel: Auto (`AiIT`) | ⛔ feature (P6) · ✅ gateway |
| F-12 | Quiz generation / submission / evaluation | Generate, verify, submit, grade, consistency | FR-091–102 (§7.6) | Structured output path: Auto (`AiIT`) | ⛔ feature (P8) |
| F-13 | Learning progress | Mastery bands, evidence counts | FR-111–119 (§7.7) | — | ⛔ (P9) |
| F-14 | Ollama integration | Status, discovery, routing, fallback, health, memory modes, cancel | FR-131–139 | Auto (`AiIT` 22, `OllamaClientTest` 9, `AiUnitTest` 18) + live (`OllamaLiveAiIT` 5) + Probe | ✅ (see §6) |
| F-15 | Model configuration | Connection, routing, runtime, reset, versions | FR-131, 133, 137, 138, 142 | Auto + Probe VAL-*, OLL-04/05/13 | ❌ QA-002 (partial PUT wipes options) · others ✅ |

## 2. Frontend

| ID | Screen / behaviour | How | Status |
|---|---|---|---|
| UI-01 | Navigation: sidebar (expanded, rail, drawer), breadcrumbs, focus to heading after navigation | Auto (Playwright `shell.spec`, 3 viewports) | ✅ |
| UI-02 | Skip link is the first Tab stop | Auto (Playwright) | ✅ (regression found and fixed in P2) |
| UI-03 | Project import, overview, file explorer, code viewer | — | ⛔ (P3–P6) |
| UI-04 | Learning path, lessons, Practice Lab, progress | — | ⛔ (P5–P9) |
| UI-05 | AI settings: all sections render from the API, a11y | Auto (component + Playwright axe, 3 viewports) + Manual live | ✅ |
| UI-06 | Connection test/save, non-local confirmation dialog, 422 on the field | Auto (component) | ✅ |
| UI-07 | Routing offers only compatible installed models; embedding change explains re-index | Auto (component) | ✅ |
| UI-08 | Loading states (skeletons with `role=status`) | Auto (component) | ✅ |
| UI-09 | Empty states: no models (pull commands), no loaded models | Auto (component) | ✅ |
| UI-10 | Error states: Ollama unavailable (E5), model missing (E6), backend unreachable (E23), settings conflict (412) | Auto (component + Playwright) | ✅ |
| UI-11 | AI status pill: ready / degraded (fallback vs missing) / unavailable; keyboard open/close, focus return | Auto (component + Playwright) | ✅ |
| UI-12 | Non-local banner is persistent | Auto (component + Playwright) | ✅ |
| UI-13 | Privacy page shows real facts incl. local/remote destinations | Auto + Manual live | ✅ |
| UI-14 | Responsive 1280 / 1024 / 768 | Auto (Playwright projects) | ✅ |
| UI-15 | Keyboard: popover Enter/Escape, radio groups, native selects, dialogs focus Cancel first | Auto (Playwright + component) | ✅ |
| UI-16 | Live UI against real backend + Ollama | Auto (`e2e/live.spec.ts`, 2 cases) | ✅ |

## 3. Backend / API

| ID | Case | How | Status |
|---|---|---|---|
| API-01 | AI status READY with real Ollama | Probe | ✅ |
| VAL-01 | Invalid Ollama URLs → 422/400 (8 variants) | Probe | ✅ |
| VAL-02/03 | Unknown field, malformed JSON → 400 Problem Details | Probe | ✅ |
| VAL-04/05 | Unknown task type, body/path mismatch → 400 | Probe | ✅ |
| VAL-06/07/08 | Uninstalled model 422, incompatible 422, embedding fallback 400 | Probe | ✅ |
| VAL-09 | Runtime value bounds (7 variants) → 400 | Probe | ✅ |
| VAL-10/11 | Stale `If-Match` 412; malformed `If-Match` 400 | Probe | ✅ |
| VAL-12 | Cancel: bad id 400, unknown id 404 | Probe | ✅ |
| VAL-13 | Unload not-loaded model 404; encoded traversal name 4xx | Probe | ✅ (format: ❌ QA-004) |
| VAL-14/15 | Reset needs confirmation; health check unknown task 400 | Probe | ✅ |
| VAL-16/17 | 3 MB body 400; wrong method 405 | Probe | ✅ |
| DB-01 | Persistence of AI settings, versions, generation log (metadata only) | Auto (`AiIT`) | ✅ |
| DB-02 | Migrations apply on empty DB (V001, V002, V010) | Auto (Testcontainers) | ✅ |
| DB-03 | Entity relationships (projects, symbols, learning data) | — | ⛔ (P3+: tables don't exist yet) |
| PAG-01 | Cursor pagination (job log) | Auto (`JobsIT`) | ✅ |
| ERR-01 | Problem Details: `code`, `correlationId`, `retryable`, no stack traces | Auto (`SecurityIT`, `PlatformIT`) + Probe | ✅ |
| CON-01 | OpenAPI snapshot matches implementation | Auto (`OpenApiSnapshotIT`) | ✅ |
| MOD-01 | Module boundaries (Spring Modulith) | Auto (`ModularityTest`) | ✅ |
| AUTH-01 | Authorization | n/a: single local user by design (ADR-6); local-exposure protections instead (SEC-*) | n/a |

## 4. Security

See [SECURITY_TEST_REPORT.md](SECURITY_TEST_REPORT.md): SEC-01 to SEC-14 executed (all passed), RS-01 to RS-09 blocked.

## 5. AI quality

See [AI_EVALUATION_RESULTS.md](AI_EVALUATION_RESULTS.md): AIQ-01 to AIQ-06 passed, AIQ-07 failed (QA-003), AIQ-08 and AIQ-09 blocked.

## 6. Ollama

| ID | Case | How | Status |
|---|---|---|---|
| OLL-01 | Connection test to a closed port → unreachable within 10 ms | Probe | ✅ |
| OLL-02 | Connection test to a non-Ollama HTTP server | Probe | ❌ QA-001 |
| OLL-03 | Unroutable host bounded by the 2 s connect timeout | Probe (2.01 s) | ✅ |
| OLL-04/05 | Model switching with optimistic version; stale version 412 | Probe (real Ollama) | ✅ (side effect: QA-002) |
| OLL-06/07 | Two concurrent health checks serialised; nothing left loaded | Probe (5.3 s / 8.4 s) | ✅ |
| OLL-08–11 | Ollama unavailable: status, models 503 + hint, routing still readable, health FAIL fast | Probe | ✅ |
| OLL-12/13 | Privacy facts follow the address; reset restores READY | Probe | ✅ |
| OLL-14 | Model missing → fallback used and disclosed; no fallback → 422 | Auto (`AiIT`) | ✅ |
| OLL-15 | Model loading: cold load measured; CPU-offload warning | Live eval (1.5–3.6 s cold) / Auto | ✅ |
| OLL-16 | Model timeout: idle and total | Auto (`OllamaClientTest`) | ✅ |
| OLL-17 | Generation failures: 404 re-route, 503/5xx retry once, OOM message | Auto (`AiIT`) | ✅ |
| OLL-18 | Embedding generation | Auto + live | ✅ |
| OLL-19 | Resource usage: BALANCED unloads previous own model, never other tools' models | Auto (`AiIT`) | ✅ |
| OLL-20 | Health probe validates an actual answer | Live | ❌ QA-003 |

## 7. Performance (measured, not benchmarked)

| ID | Measurement | Result | Status |
|---|---|---|---|
| PERF-01 | Cached `GET /ai/status` | 1 ms (5 calls, after the first) | ✅ |
| PERF-02 | Model refresh with 5 known models | 0.02 s | ✅ |
| PERF-03 | Full health check (5 distinct models, sequential) | 8.9 s, 0 models left loaded | ✅ |
| PERF-04 | Model latency / memory / tok/s | See AI_EVALUATION_RESULTS §2 | ✅ |
| PERF-05 | Embedding throughput (bge-m3, batch 32) | 15.1 chunks/s | ✅ |
| PERF-06 | Repository import, indexing, search, lesson/quiz generation timings | — | ⛔ (P3–P8) |
