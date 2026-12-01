# Security Test Report

**Date:** 2026-11-29, release review 2026-12-01 (§6) · **Build:** Phases 0–3, then v0.3.0-rc + P10-01 fixes · **Tester:** QA pass by the implementation agent (not independent; see QA_REPORT §1)
**Environment:** macOS 26.6.2, Apple M4, 16 GB · backend on 127.0.0.1:8080 · PostgreSQL 17.12 + pgvector 0.8.7 (Docker) · Ollama 0.40.11 on the host

## 1. Scope and an important limitation

The requested repository-processing security tests can't be executed, because **repository import doesn't exist yet**. ZIP upload, extraction, file filtering, sensitive-file detection, path boundaries and prompt construction from repository content are Phase 3–6 work. These cases are listed below as **BLOCKED (not implemented)**, with the test that must pass before the feature ships. Nothing here claims that those protections work.

What exists, and was tested, is the local-exposure protection of the API (Phase 1) and the AI/Ollama surface (Phase 2).

## 2. Executed tests (actually run on 2026-11-29)

Re-run black-box probes with `python3 scripts/qa/api_probe.py` against a running backend. Integration tests run with `cd backend && ./mvnw verify`.

| ID | Test | Method | Result | Evidence |
|---|---|---|---|---|
| SEC-01 | Mutating request without `X-CodeMentor-Client` (CSRF defence) | probe | ✅ PASS | 403, `"Mutating requests must include the header X-CodeMentor-Client: web."` |
| SEC-02 | Foreign `Host` header (DNS rebinding) | probe + `SecurityIT` | ✅ PASS | 403, `"Requests must be addressed to this computer (localhost)."` |
| SEC-03 | CORS preflight from `http://evil.example.com` | probe + `SecurityIT` | ✅ PASS | 403, no `Access-Control-Allow-Origin` |
| SEC-04 | Security headers (CSP, frame, nosniff, referrer) | `SecurityIT` | ✅ PASS | automated |
| SEC-05 | Errors contain no stack traces or exception names | probe (VAL-02/03/17) + `SecurityIT` | ✅ PASS | Problem Details with `code` + `correlationId` only |
| SEC-06 | Ollama URL validation: userinfo, path, `ftp:`, `javascript:`, bad port, spaces, 300+ chars | probe VAL-01 + unit tests | ✅ PASS | 422 `OLLAMA_URL_INVALID` / 400 |
| SEC-07 | Non-local Ollama requires explicit confirmation, then a persistent warning | `AiIT`, component test, Playwright | ✅ PASS | 409 `CONFIRMATION_REQUIRED`; banner "AI requests leave this computer" |
| SEC-08 | Privacy page reflects the real outbound destination | probe OLL-12 | ✅ PASS | destination switched to `127.0.0.1:1` after the change |
| SEC-09 | Unknown JSON fields rejected (mass assignment) | probe VAL-02 | ✅ PASS | 400 |
| SEC-10 | 3 MB request body | probe VAL-16 | ✅ PASS | 400, no 5xx |
| SEC-11 | Encoded traversal in a path variable (`..%2F..%2Fetc%2Fpasswd`) | probe VAL-13 | ✅ PASS (security) / ⚠ format | 400 from Tomcat before Spring; nothing is accessed. The response is Tomcat's HTML page, not Problem Details (defect QA-004) |
| SEC-12 | Prompts and responses never written to logs or the generation log | `AiIT.generationStreamsAndLogsMetadataOnly` + grep of the backend log after the live run | ✅ PASS | 0 matches for prompt texts in `~/.codementor/data/logs/codementor.log` |
| SEC-13 | Secret masking in logs | `LogMaskingPatternsTest` | ✅ PASS | automated |
| SEC-14 | Backend binds to loopback only | config + Phase 1 live check | ✅ PASS | `server.address=127.0.0.1` (Docker: published on 127.0.0.1 only) |

## 3. Findings

| ID | Severity | Finding |
|---|---|---|
| QA-004 | Low | Requests rejected by Tomcat before Spring (e.g. `%2F` in a path) return an HTML error page instead of Problem Details. No information leak beyond "Bad Request". |
| QA-005 | Low | Responses from Ollama aren't size-bounded: JSON bodies are read completely (`BodyHandlers.ofString()`, `OllamaClient` lines 361/371) and NDJSON lines are read with an unbounded `readLine()` (line 281). A malicious server configured as "Ollama" could exhaust backend memory. Exploitation requires the user to set and confirm a non-local address. Fix: cap JSON bodies (e.g. 2 MB), line length (64 KB) and accumulated content. |
| QA-006 | Info | `POST /ai/connection/test` makes the backend send a GET to any `http(s)://host:port` the caller provides (SSRF-shaped). Browsers can't drive it: the custom header forces a CORS preflight that foreign origins fail, the Host allow-list blocks DNS rebinding, and the server listens on loopback only. A local process could already make the request itself. No change needed for the MVP; keep it as is. |
| REPO-1 | **High (process)** | The GitHub `origin/main` was force-pushed by a third party (commit 8844970): a hidden auto-run `.vscode/tasks.json` executes an obfuscated file disguised as a font, and the `.env` rule was removed from `.gitignore`. It was never checked out or run locally. Local work isn't pushed. **Owner action:** secure the account, then approve restoring `main`. |

## 4. Repository-processing security (executed 2026-11-29, Phase 3)

*Previously blocked; now implemented and tested. Run: `cd backend && ./mvnw verify` (unit + integration, JaCoCo gate), `cd frontend && pnpm test:e2e`, plus the live e2e and a manual real-GitHub import.*

| ID | Test | Result | Evidence |
|---|---|---|---|
| RS-01 | ZIP entries with `../`, absolute paths, drive letters, backslashes, NUL/control characters | ✅ PASS | `SafeZipExtractorTest` (10 parameterised names): all `ZIP_UNSAFE_PATH`, nothing written outside the root. `ImportIT.zipSlipFailsTheImportAndLeavesNothingBehind`: job FAILED, project 404, workspace gone, marker file absent. Live e2e: `zip-slip.zip` shows "Unsafe path in archive" |
| RS-02 | Zip bomb, total-size limit, entry-count limit, upload limit | ✅ PASS | Bomb: `ZIP_BOMB_SUSPECTED` (unit + IT, cleaned up). 1 GB total counted from written bytes: `ZIP_TOO_LARGE`. 50 000 entries checked before extraction: `ZIP_TOO_MANY_ENTRIES`. Over the upload limit: HTTP 413 `IMPORT_TOO_LARGE`, no project row |
| RS-03 | Truncated, corrupted, non-ZIP, empty archives | ✅ PASS | `ZIP_INVALID` (signature check: HTTP 415; damaged central directory: job failure), `ZIP_EMPTY` |
| RS-04 | Symlinks inside the archive; an existing link inside the target folder | ✅ PASS | Symlink and special entries are skipped and reported (`SYMLINK_SKIPPED`), never created. Writing through a pre-existing link is refused. PathGuard never follows links, even for inventoried paths |
| RS-05 | Overlong names, deep paths, Unicode normalisation, reserved Windows names, duplicates, case collisions, file/folder name clash | ✅ PASS | Rejected or normalised (NFC). Reserved names are skipped only on Windows, where they can't be created |
| RS-06 | `.env`, `id_rsa`, `*.pem`, credential JSON, tfstate; AWS/GitHub/Slack/Google/Stripe/JWT tokens; high-entropy passwords | ✅ PASS | `SecretScannerTest` (41 cases incl. placeholders not flagged). `ImportIT`: `.env`/`id_rsa` content `null`, AWS key returned as `«masked:AWS_ACCESS_KEY»`. Live e2e: "Sensitive: content hidden", key masked in the viewer. *Embedding/LLM leg of AC-IMP-09 arrives with indexing (P4) and explanations (P6)* |
| RS-07 | File API with `../`, absolute paths, files not in the inventory, other project's IDs | ✅ PASS | 400 `PATH_INVALID` / 404. A file planted on disk after import isn't served (inventory allow-list) |
| RS-08 | Build scripts, npm lifecycle scripts, gradle/maven wrappers, git hooks, `child_process` in code | ✅ PASS | `ImportIT.repositoryScriptsAreNeverExecuted`: the marker file is never created; wrappers have no execute bit. `NoCodeExecutionTest` statically forbids process/script execution in production code |
| RS-09 | Prompt injection from repository content | ⛔ Still blocked (P6) | No repository content reaches a prompt yet |
| RS-10 | GitHub URL SSRF corpus; redirect to a foreign host | ✅ PASS | 28 invalid URLs rejected with zero network requests. A zipball redirect to `169.254.169.254` is refused (`GITHUB_UNAVAILABLE`), project cleaned up |
| RS-11 | Cancellation during import | ✅ PASS | `ImportIT.cancellingAnImportRemovesAllPartialData`: job CANCELLED, project and workspace removed (AC-IMP-10) |

**Coverage (NFR-052, enforced in `./mvnw verify`):**

| Class | Line coverage |
|---|---|
| PathGuard | 93.5 % |
| PathRules | 100 % |
| SafeZipExtractor | 93.3 % |
| ArchiveStore | 91.7 % |
| GithubUrlValidator | 91.4 % |
| SecretScanner | 93.4 % |
| Backend overall | 90.2 % |

## 5. Assessment

The existing API surface (14/14) and the repository-import path (RS-01 to RS-08, RS-10, RS-11) pass their security tests, and the security-critical classes meet the 90 % coverage gate.

Remaining before release:
- REPO-1 (restore a trustworthy `origin/main`).
- RS-09 (prompt injection, P6).
- The AI-side leg of AC-IMP-09 (no secrets in chunks or LLM requests, P4/P6).
- An independent review: these tests were written by the implementer.

## 6. Release review (P10-01, executed 2026-12-01)

*Scope: the full MVP (v0.3.0-rc) against SECURITY_ARCHITECTURE and TESTING_STRATEGY §10. Same limitation as §1: the implementer ran these tests, so this is not an independent review.*

| ID | Test | Result | Evidence |
|---|---|---|---|
| REL-01 | **Egress (AC-AI-07):** no flow resolves a non-local host | ✅ PASS (automated) | `EgressGuard`, a test-JVM name resolver registered through `META-INF/services`, refuses every non-local host name. The full integration suite passes under it: import, analysis, indexing, search, explanations, chat, paths, lessons, quizzes, grading and progress. `EgressIT` checks the guard is active and nothing was refused. IP-literal connections bypass the resolver; tests only configure loopback ones. A real blocked-network run is still the manual leg (AC-AI-07 partial) |
| REL-02 | **Secrets never reach the model (AC-IMP-09, AI leg; was RS-06 note)** | ✅ PASS | `ExplanationIT.secretsInOrdinaryFilesReachTheModelOnlyMasked_AC_IMP_09`: a file explanation sends `«masked:AWS_ACCESS_KEY»`, never the key, and neither secret appears in any embedding request. `SearchIT.sensitiveFilesAndSecretsNeverReachTheIndex`. `ExplanationIT` / `ChatIT` / `ContextRecipesIT`: sensitive files are refused before any model call |
| REL-03 | **Prompt injection containment (was RS-09, blocked)** | ✅ PASS (containment) | Evidence is wrapped in `<evidence>` blocks with escaped attributes, and facts are escaped JSON (`GroundingTest`). Every template carries the untrusted-data notice, and the learner's answer is delimited (`AssessmentTemplatesTest`, `ExplanationTemplatesTest`). Citations are validated against the index, and invented files are removed (`CitationValidatorTest`). Rendered AI Markdown is sanitised (`AiMarkdown.test`). Grading scores are computed by code, so an answer can't set its own score; injected answers gained 0/5 in the live DS-GRD run. Live DS-CIT injection items: no answer cited outside the project (MODEL_EVALUATION Run #5). Model obedience itself isn't deterministic; containment is what is tested |
| REL-04 | **Ollama response bounds (QA-005)** | ✅ FIXED | `OllamaClient`: JSON bodies are capped at 32 MB, stream lines at 1 MB and accumulated content at 8 M characters. Going over is a protocol error. `OllamaBoundsTest` |
| REL-05 | **Frontend dependency audit** | ✅ FIXED → clean | `pnpm audit` reported **1 critical**: `cross-spawn` < 7.1.0 (GHSA-ghv9-86vm-4v8m), through the `shadcn` CLI's `execa`. A pnpm override now pins `cross-spawn` to ≥ 7.1.2, and `shadcn` moved to devDependencies (it is a build-time CSS import and code generator). `pnpm audit` and `pnpm audit --prod`: no known vulnerabilities. `pnpm build` passes |
| REL-06 | **Backend dependency audit** | ⏭ Skipped by the owner (2026-12-01) | The owner chose a local OWASP dependency-check run (2026-12-01). dependency-check 13 requires an NVD API key (`NvdApiException: Invalid API Key`) and won't start without one. A free key from nvd.nist.gov is needed (owner action). Then run `./mvnw org.owasp:dependency-check-maven:check -DnvdApiKey=…` |
| REL-07 | **Secrets in the repository (gitleaks)** | ⚠ CI only | Gitleaks runs in CI on every push. Its job result is in the security job, which failed only on REL-05. Test fixtures use AWS's documented example key and obviously fake tokens |
| REL-08 | **REPO-1 (hostile force-push)** | ✅ Resolved | Commit 8844970 is not in `origin/main`'s history. There is no `.vscode/`, and `.env` is ignored again |
| REL-09 | **No code execution** | ✅ PASS | `NoCodeExecutionTest` (no `ProcessBuilder`/`Runtime.exec`/`javax.script` in production code), `ImportIT.repositoryScriptsAreNeverExecuted` |

**Findings still open:** QA-004 (Low, accepted: Tomcat's own HTML 400 for encoded slashes; rejecting early is the safer behaviour, and nothing leaks) and QA-006 (Info, no change). REL-06 and REL-07 need a run with access the implementer doesn't have locally.

**CI status found during this review:** GitHub Actions has been red since 2026-11-30 (last green: `0583d77`). The causes:
- the critical audit above, now fixed;
- an intermittent e2e focus test at 1024 px;
- intermittent backend `verify` failures that only show up on the CI runner.

Fixing CI is tracked as an issue (log #10).
