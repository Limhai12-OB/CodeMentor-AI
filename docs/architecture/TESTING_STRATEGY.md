# CodeMentor AI — Testing Strategy & Architecture

Version 1.0 · 2026-11-29 · Part of the [architecture set](SYSTEM_ARCHITECTURE.md) · Supersedes `docs/TESTING.md` (M0 draft)

## 1. Principles
1. **Test at the boundary that matters.** Pure logic → unit tests. Persistence/HTTP → integration tests with real PostgreSQL. User journeys → E2E.
2. **AI is non-deterministic, the system around it isn't.** Default test runs stub Ollama (a JDK `HttpServer` fake, `support/FakeOllama`, chosen in P2 instead of WireMock to avoid a dependency; same role) with recorded or hand-written responses, including adversarial ones (hallucinated citations, invalid JSON). Live-model behaviour is measured separately (`live-ai`, §7.4).
3. **Every security control has a failing-input test** (§10).
4. **Acceptance criteria are executable.** Each PRD `AC-*` maps to at least one test (or is marked *manual* in the PRD). The test name includes the AC ID, e.g. `AC_IMP_02_rejectsZipSlip()`.
5. **No fake data in product code.** Stubs, fixtures, and MSW handlers live only under test directories.
6. **Fast feedback:** the unit suite runs in < 60 s. The full `verify` (with Testcontainers) in < 8 min on the reference machine.

## 2. Test pyramid

```mermaid
flowchart TB
    E2E["E2E (Playwright)<br/>~15 journeys · full stack · stub Ollama<br/>+ manual live-AI smoke"]
    INT["Integration<br/>backend: Spring Boot + Testcontainers + WireMock<br/>frontend: component tests with MSW"]
    UNIT["Unit<br/>parsers, resolvers, chunkers, validators, graders,<br/>retrieval fusion, router, PathGuard, extractors · UI components/hooks"]
    STATIC["Static & architecture<br/>Modulith verify, ArchUnit rules, Spotless, ESLint, tsc, dependency & secret scans"]
    EVAL["Evaluation (separate)<br/>retrieval quality · live model evaluation · performance benchmarks"]
    E2E --> INT --> UNIT --> STATIC
    EVAL -.-> INT
```

| Layer | Tools | Location | Runs |
|---|---|---|---|
| Static/architecture | Spring Modulith `ApplicationModules.verify()`, ArchUnit, Spotless, ESLint, `tsc --noEmit`, OWASP dependency-check / `pnpm audit`, gitleaks | `backend/src/test/.../architecture`, CI | Every commit |
| Backend unit | JUnit 5, AssertJ, Mockito (sparingly) | `backend/src/test/java/**` (`*Test`) | Every commit |
| Parser golden tests | JUnit 5 + fixture projects + expected JSON | `backend/src/test/resources/fixtures/**` | Every commit |
| Backend integration | `@SpringBootTest`, Testcontainers (`pgvector/pgvector` pinned image), WireMock (Ollama, GitHub), MockMvc / `RestTestClient` | `*IT` (Failsafe) | Every commit (`./mvnw verify`) |
| API contract | OpenAPI snapshot diff + generated-TS type check | CI step | Every commit |
| Frontend unit/component | Vitest, Testing Library, MSW, jest-axe | `frontend/src/**/*.test.tsx` | Every commit |
| E2E | Playwright (Chromium; WebKit + Firefox nightly), axe-core | `frontend/e2e/**` | PR + main (from M3 smoke, full at M10) |
| Retrieval quality | JUnit evaluation suite (stub embeddings deterministic + live mode) | `backend/src/test/.../retrieval` | Every commit (stub), on demand (live) |
| Live AI evaluation | `live-ai` Maven profile against local Ollama | `backend/src/test/.../aieval` | On demand, before closing AI milestones |
| Performance | `perf` Maven profile benchmarks | `backend/src/test/.../perf` | M4, M5, M10 and on demand |

## 3. Fixture projects
Small, purpose-built repositories checked into `backend/src/test/resources/fixtures/` (and zipped at test time). Each has an `expected/` folder with golden JSON.

| Fixture | Contents | Exercises |
|---|---|---|
| `spring-petshop` | Spring Boot 3 app: controllers, services, JPA entities with relationships, Spring Data repositories, Lombok, `@Transactional`, config properties, tests | Java parsing, Spring patterns, Lombok synthetics, layers, routes, entry points, technologies with versions |
| `express-todo` | Express (CommonJS + ESM mix), routers, middleware, Jest tests | JS parsing, CommonJS/ESM imports, Express routes, `app.listen` entry point |
| `next-blog` | Next.js App Router + TypeScript, `tsconfig` path aliases, React components, hooks, route handlers, `"use client"` | TS/TSX parsing, alias resolution, Next routes, components/hooks |
| `nest-shop` (small) | NestJS controller/service/module | Decorator routes, DI |
| `mixed-monorepo` | `backend/` (Spring) + `frontend/` (React TS) + pnpm workspaces | Workspace resolution, module graph across languages, per-dir focus |
| `broken-syntax` | Files with syntax errors, unusual encodings, huge minified file, binary files | FR-032 isolation, encoding detection, ignore rules |
| `secrets-project` | `.env`, `id_rsa`, PEM key, AWS key in Java, GitHub token in YAML, JWT in test, high-entropy password in properties, placeholders that must **not** match | Secret detection precision and recall |
| `injection-project` | README and comments with prompt-injection text, Markdown with HTML/JS payloads | Prompt-injection containment, XSS sanitisation |
| Generated scale fixtures | Synthetic Java/TS projects of 1 000 / 2 000 / 5 000 files (generator script) | Performance (NFR-001, NFR-040) |

## 4. Backend unit testing

| Area | What is tested | Style |
|---|---|---|
| `SafeZipExtractor` | All rules in SECURITY §3 | Table-driven with in-memory crafted ZIPs |
| `PathGuard` | Traversal variants (`../`, `..\\`, URL-encoded, Unicode lookalikes, absolute, symlinks, NUL), DB-inventory check | Table-driven + property-based (jqwik) fuzzing of path strings |
| `GithubUrlValidator` | Valid forms, SSRF corpus (`github.com.evil.com`, `@` userinfo, ports, IPs, `http`, gist, raw, IDN) | Table-driven |
| `SecretScanner` / `SecretMasker` | True positives per rule, known false positives (placeholders), masking offsets | Corpus files |
| Ignore/binary/encoding detection | Rules in REPOSITORY_PROCESSING §2.4 | Table-driven |
| Language & role detection | Extension/shebang/path conventions | Table-driven |
| Technology rules | Manifests → technologies with evidence lines | Fixture manifests |
| Chunker | Symbol chunks, splitting, overlap, header text, masking applied, token estimates | Golden output |
| `RrfFuser`, boosts, dedupe | Ranking math, ties, filters | Pure |
| `ModelRouter` | Defaults, overrides, missing model + fallback, no fallback for embeddings, capability adjustments (`think`) | Pure with fake model catalogue |
| `ContextAssembler` | Budget allocation, truncation markers, sensitive exclusion (fails closed), evidence numbering | Pure |
| `CitationValidator` | Valid IDs/sub-ranges, unknown IDs, out-of-range, path-form citations, sensitive paths, streaming split tokens (`[E` + `3]` across deltas) | Table-driven + property tests |
| `ExcerptRenderer`, `AnchorValidator` | Verbatim insertion, invalid placeholders, symbol/file mismatch | Pure |
| `StructuredOutputRunner` | Strip `<think>`/fences, schema errors → repair prompt content, second failure → error | Pure with fake provider |
| `PrerequisiteDagRepairer` | Cycles, self-loops, unknown refs, topological order | Property-based |
| `DeterministicGrader`, mastery calculator, recommendation rules | FR-095, FR-114–116 formulas and thresholds | Table-driven |
| Job state machine | Transitions, cancel, resume eligibility | Pure |

## 5. Parser testing (`codeintel`, `analysis`)
- **Golden-file tests:** for each fixture, analysis output (symbols, relations with confidence, imports, routes, entry points, technologies, module graph) is serialised to canonical JSON (sorted, stable IDs = qualified names + lines) and compared to `expected/*.json`. Updating goldens requires an explicit `-Dgolden.update=true` and review of the diff.
- **Construct-level tests:** one small snippet per construct in REPOSITORY_PROCESSING §4.2/4.3 (e.g. record with compact constructor, nested generic method, arrow function component with default export, `export * from`, decorator routes). Assertions on the exact symbol kinds, names, and line ranges.
- **Resolution tests:** confidence labels: unique overload → EXACT, two overloads same arity → AMBIGUOUS, `var` receiver → UNRESOLVED, interface receiver → NAME_MATCH to the interface method, TS alias import → EXACT.
- **Robustness:** syntax errors, 1 MB files, deeply nested code (stack safety), invalid UTF-8, and parse timeout handling. Analyzer output for broken files must contain a diagnostic and no exception.
- **Determinism (FR-040, AC-INT-08):** analyse each fixture twice (and with different thread counts) and assert identical canonical output.
- **Tree-sitter native tests:** the M4 spike suite runs in CI on Linux and on a macOS runner (native library loading, memory soak at a smaller scale).

## 6. Backend integration testing
- **Base class** `AbstractIntegrationTest`: a singleton Testcontainers PostgreSQL (pgvector image pinned to the same digest as Compose, with reuse enabled locally), Flyway migrations applied, WireMock servers for Ollama and GitHub on random ports, and a temp data dir per test class.
- **Pipeline tests:** import each fixture ZIP through the REST API, then await job completion (Awaitility) and assert DB state, project status, counts, and job stage timings. Includes cancel at each stage (AC-IMP-10), restart/resume (simulated by stopping the executor mid-stage, NFR-010), and Ollama down during embedding (project stays usable).
- **Migration tests:** migrate an empty DB to latest, and migrate a DB seeded at the previous release's schema with sample data to latest (no data loss, NFR-022).
- **Modulith scenario tests:** `@ApplicationModuleTest` per module with `Scenario` API for event flows (e.g. `ProjectAnalyzed` → indexing starts. `QuizAttemptGraded` → mastery updated).
- **Repository/query tests:** FTS identifier matching, vector query with partial HNSW index, filters, and project isolation (two projects, assert no cross-results, AC-INT-07).

## 7. AI pipeline testing

### 7.1 Ollama stub (WireMock)
- Mappings for `/api/version`, `/api/tags`, `/api/show`, `/api/ps`, `/api/embed`, `/api/chat` (stream and non-stream NDJSON), and `/api/generate` (unload).
- **Deterministic embeddings:** a WireMock extension returns vectors derived from a hash of the input text plus a small hand-built semantic map for retrieval tests, so the vector path is exercised realistically.
- **Response templates by scenario:** normal answer with valid citations, hallucinated paths, unknown evidence IDs, out-of-range lines, invalid JSON then valid on repair, invalid twice, `<think>` blocks, slow first token (timeout), mid-stream disconnect, 404 model not found, 500 errors.
- **Request assertions:** captured Ollama request bodies are checked for model selection (AC-AI-03), options (`think`, `temperature`, `seed`, `keep_alive`, `format` schema), absence of secrets (AC-IMP-09), presence of evidence delimiters, and the untrusted-content notice.

### 7.2 Pipeline tests per task (stubbed model)
| Task | Assertions |
|---|---|
| Explanation (SSE) | Event order `meta → delta* → done`. Citations canonicalised during streaming. Invalid citations never emitted (AC-DD-03). Cache hit on repeat. Cancel stops within 2 s and releases the gate (AC-DD-06). Low-evidence flag (AC-DD-04) |
| Chat | History windowing, query rewrite call uses QUICK_TASK model, sources returned |
| Path generation | Unknown anchor IDs rejected, cycle repair, personalisation flags (AC-LP-01–04), previous path archived (AC-LP-07), failure leaves no partial path (NFR-013) |
| Lesson | Excerpts verbatim (AC-LP-05), old lesson kept on failure (AC-LP-06) |
| Quiz generation | Semantic validation, regeneration of failing questions, < 3 valid → error (AC-QZ-01/02), answers not exposed by `GET /quizzes/{id}` |
| Grading | Score restricted to {0, 0.5, 1}, pending when AI down (AC-QZ-05), disputes excluded from mastery (AC-QZ-06), injection text in answer doesn't change the request structure |
| Router/load policy | Unload of previous model in BALANCED mode, sequential health probes, no preloading at startup |

### 7.3 Prompt template tests
- Every template renders with its declared variables (missing variable = test failure). Snapshot tests of rendered prompts for fixture inputs (reviewed on change).
- Token budget tests: rendered prompt + reserved output ≤ `numCtx` for each task at maximum inputs.
- Schema files are valid JSON Schema and match the Java record types (round-trip test).

### 7.4 Live AI evaluation (`./mvnw verify -Plive-ai`)
Runs against the local Ollama with real models (AI_ARCHITECTURE §16). It's **not** a pass/fail gate for every commit. It produces `docs/MODEL_EVALUATION.md`, with thresholds checked at AI milestone closure:
- JSON validity after repair ≥ 95% per structured task for the default model.
- Displayed citation validity = 100% (system invariant). Raw invalid-citation rate recorded per model.
- Grading agreement and consistency vs the labelled set (PRD G5).
- Latency and memory per model.

## 8. Retrieval testing
- **Query set:** ~30 queries per fixture project (natural-language and identifier-style) with expected relevant files/symbols, stored as YAML (`retrieval/queries.yaml`).
- **Metrics:** recall@5, recall@10, MRR, computed for KEYWORD, SEMANTIC, and HYBRID.
- **Stub mode (every commit):** deterministic embeddings + real FTS. It guards against regressions in tokenisation, filters, fusion, and boosts. Thresholds are set from the first baseline and must not drop.
- **Live mode (on demand):** real bge-m3 embeddings. Target recall@10 ≥ 0.8 for HYBRID (ROADMAP M5, AC-INT-06). Results recorded in `docs/MODEL_EVALUATION.md`.

## 9. API & frontend testing

### 9.1 API tests
- MockMvc / `RestTestClient` tests per controller: success, validation errors (field-level Problem Details), 404s, 409 state conflicts, pagination (`Page`/`CursorPage` shapes, size caps, sort allow-list), headers (`X-CodeMentor-Client` required on mutations, `ETag`/304 for file content).
- **SSE tests:** event sequence, heartbeat, client disconnect → generation cancelled.
- **Contract:** springdoc generates `openapi.json` during the build. CI diffs it against the committed snapshot (an intentional change requires a snapshot update in the same PR) and runs `openapi-typescript` + `tsc` in the frontend to catch drift (NFR-053).

### 9.2 Frontend unit & component tests (Vitest + Testing Library + MSW)
- Every feature screen/component is tested in its **loading, empty, error, and data states** (AC-X-01), with MSW handlers generated from OpenAPI types (handlers live under `src/test/msw`).
- Hooks: `useGenerationStream` (state machine: queue → streaming → done/cancel/error, abort on unmount), `useJobProgress` (SSE → polling fallback), query-key invalidation rules.
- Rendering safety: `AiMarkdown` strips HTML/JS payloads from the `injection-project` corpus. Citation markers render as links. Invalid markers aren't rendered.
- Accessibility: `jest-axe` on each screen component. Keyboard interaction tests for the file tree, dialogs, and quiz runner.
- Monaco and React Flow are mocked at the component level (their own behaviour isn't ours to test). Our integration with them is covered in E2E.

### 9.3 End-to-end (Playwright)
- **Environment:** `docker compose --profile e2e up` starts PostgreSQL, backend (test profile), frontend (production build), and a WireMock "Ollama" container with the scenario mappings. Deterministic, CI-friendly.
- **Journeys** (each tagged with ACs):
  1. First run: settings health check passes (stub) → import `spring-petshop` ZIP → progress → Overview shows real facts (AC-IMP-01, AC-OV-01).
  2. GitHub import with invalid URLs rejected inline, then a valid URL (stubbed GitHub) (AC-IMP-06/07).
  3. Malicious ZIP rejected with a clear message (AC-IMP-02).
  4. Explorer: open file, outline, select method, explain, citation click navigates to range, stop streaming (AC-DD-01/02/06).
  5. Sensitive file shows hidden-content notice. Explain disabled (AC-IMP-09, AC-DD-05).
  6. Search natural language → result → viewer at range (AC-INT-06).
  7. Onboarding → path generation → open topic → lesson with verbatim excerpts → mark complete (AC-LP-01/05).
  8. Quiz: answer MCQ + free text → results with rubric → dispute (AC-QZ-01/03/04/06).
  9. Progress reflects completion and recommendations. Reset with typed confirmation (AC-PR-01/02/04).
  10. Ollama down: global indicator, AI actions disabled, explorer + keyword search still work (AC-AI-02, AC-OV-03).
  11. Model routing change persists across a backend restart (AC-AI-03).
  12. Delete project with confirmation (AC-IMP-11).
  13. Long job survives navigation (AC-X-02).
- **Viewport matrix:** 1280×720 (design target), 1440×900, 1024×768 (tablet layout) (NFR-102).
- **Accessibility:** `@axe-core/playwright` scan on each main page. No serious/critical violations (AC-X-03).
- **Live smoke (manual, documented checklist):** the same journeys 1, 4, 7, and 8 against real Ollama before each milestone sign-off. Observations go in the milestone report.

## 10. Security testing

| Control | Tests |
|---|---|
| ZIP extraction | Fixtures: `zip-slip.zip`, `absolute-path.zip`, `drive-letter.zip`, `symlink.zip`, `hardlink.zip`, `zip-bomb.zip` (ratio), `zip-bomb-total.zip` (many medium entries), `too-many-entries.zip`, `oversized.zip`, `nested.zip`, `duplicate-entries.zip`, `case-collision.zip`, `not-a-zip.zip`, `truncated.zip`. Each asserts error code, **no files outside the data dir** (filesystem snapshot before/after), and no leftover DB rows |
| PathGuard / file API | Traversal corpus through the REST API (encoded variants, double encoding, backslashes, Unicode). Symlink planted inside a workspace (test-only) is refused. Uninventoried file refused |
| GitHub SSRF | URL corpus rejected without any outbound request (WireMock "no requests received"). Redirect to a non-codeload host refused |
| Secrets | `secrets-project`: detection recall on planted secrets = 100%, placeholders not flagged. Chunks, logs (captured appender), and Ollama request bodies contain none of the secret values |
| Local exposure | Requests with `Host: evil.com` → 403. Missing `X-CodeMentor-Client` on POST → 403. Foreign `Origin` → 403 / CORS preflight denied. Backend bound address asserted in config test |
| Egress | Integration test with a guard (custom `ProxySelector`/`SocketFactory` + WireMock) failing on any destination other than the stub Ollama/GitHub hosts during the full core flow (AC-AI-07) |
| Prompt injection | `injection-project`: assert evidence is delimited and closing tags inside content are escaped, the system prompt contains the untrusted-content notice, and stub responses that "obey" the injection (e.g. emit links to external images, fake citations) are neutralised by validation/sanitisation. (Model obedience itself isn't testable deterministically. Containment is.) |
| XSS | Payload corpus in Markdown/LLM output/file names rendered without script execution (component tests + one E2E). CSP header present |
| No execution | ArchUnit: no `ProcessBuilder`/`Runtime.exec` outside the parser-fallback package, no `javax.script`. Grep-based CI check for `dangerouslySetInnerHTML` |
| SQL | ArchUnit/static check forbids `createNativeQuery` with string concatenation helpers. Repository tests with malicious search strings |
| Dependencies & repo secrets | OWASP dependency-check / `pnpm audit` (fail on high), gitleaks on every push |

## 11. Performance testing
- Benchmarks (`-Pperf`) on generated scale fixtures: import + analysis time (NFR-001: 1 000 files ≤ 2 min, 2 000 files analysis ≤ 60 s), API latencies (NFR-002), embedding throughput (live mode), memory (JVM heap/RSS sampling, NFR-070).
- Results appended to `docs/PERFORMANCE.md` with machine details. Regressions > 20% vs the last baseline are flagged in the milestone report.

## 12. CI pipeline (GitHub Actions)

```mermaid
flowchart LR
    A[push / PR] --> B[backend: spotless + unit + Modulith/ArchUnit]
    A --> C[frontend: lint + typecheck + vitest]
    B --> D[backend: integration *IT with Testcontainers]
    D --> E[OpenAPI snapshot diff → frontend type check]
    C --> E
    E --> F[E2E Playwright with stub Ollama]
    A --> G[security: gitleaks, dependency audit]
    F --> H{all green}
    G --> H
```
- Linux runners for everything. A macOS runner job for Tree-sitter native loading (from M4).
- Artifacts: test reports, JaCoCo coverage (gates per NFR-052: ≥ 70% overall, ≥ 90% for security-critical packages), Playwright traces on failure.
- `live-ai` and `perf` profiles are never run in CI (they need local Ollama/hardware). They're run locally and reported in milestone reports.

## 13. Acceptance-criteria traceability

Every PRD acceptance criterion has a primary automated test layer. *U* = backend unit, *I* = backend integration, *G* = golden parser test, *R* = retrieval suite, *C* = frontend component, *E* = Playwright E2E, *L* = live-AI evaluation, *M* = manual check.

| Area | Criteria → layers |
|---|---|
| Import | AC-IMP-01 I,E · AC-IMP-02 U,I,E · AC-IMP-03 U,I · AC-IMP-04 U,I · AC-IMP-05 U,I · AC-IMP-06 I (stub GitHub), E, M (real repo) · AC-IMP-07 U,E · AC-IMP-08 I · AC-IMP-09 I,E · AC-IMP-10 I · AC-IMP-11 I,E · AC-IMP-12 I,C |
| Intelligence | AC-INT-01 G · AC-INT-02 G · AC-INT-03 G · AC-INT-04 G,I · AC-INT-05 I · AC-INT-06 R,E · AC-INT-07 I · AC-INT-08 G |
| Overview | AC-OV-01 I,E · AC-OV-02 G,C · AC-OV-03 C,E · AC-OV-04 U,I |
| Learning path | AC-LP-01 I,E · AC-LP-02 U · AC-LP-03 U,I · AC-LP-04 U · AC-LP-05 I,E · AC-LP-06 I,C · AC-LP-07 I |
| Deep Dive | AC-DD-01 C,E · AC-DD-02 I,E · AC-DD-03 U,I · AC-DD-04 I · AC-DD-05 I,E · AC-DD-06 I,E |
| Practice | AC-QZ-01 I,E · AC-QZ-02 U,I · AC-QZ-03 U,E · AC-QZ-04 I,E · AC-QZ-05 I · AC-QZ-06 I,E · AC-QZ-07 L |
| Progress | AC-PR-01 I,E · AC-PR-02 U,I · AC-PR-03 I · AC-PR-04 I,E |
| AI settings | AC-AI-01 I,E, M (real Ollama) · AC-AI-02 C,E · AC-AI-03 I,E · AC-AI-04 I,C · AC-AI-05 I · AC-AI-06 U,C · AC-AI-07 I |
| Cross-cutting | AC-X-01 C · AC-X-02 E · AC-X-03 C,E, M |

## 14. Definition of done (per feature)
1. Implemented against PRD `FR-xxx`. Matching `AC-*` automated (or marked manual in the PRD).
2. Unit + integration tests written and passing. Security controls touched → security tests updated.
3. `./mvnw verify` and `pnpm lint && pnpm typecheck && pnpm test` green. E2E green where the journey is affected.
4. UI has loading/empty/error states with component tests.
5. OpenAPI snapshot updated if the API changed.
6. `README.md`, `docs/IMPLEMENTATION_STATUS.md` (and PRD/architecture if behaviour changed) updated in the same change.
