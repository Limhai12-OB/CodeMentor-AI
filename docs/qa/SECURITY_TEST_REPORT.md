# Security Test Report

**Date:** 2026-11-29 · **Build:** `main` @ 2daa609 (Phases 0–2) · **Tester:** QA pass by the implementation agent (not independent; see QA_REPORT §1)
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

## 4. Repository-processing security: BLOCKED (feature not implemented)

These are required before Phase 3/4/6 can be accepted. The design references are SECURITY_ARCHITECTURE.md and REPOSITORY_PROCESSING.md.

| ID | Test to run when import exists | Expected | Status |
|---|---|---|---|
| RS-01 | ZIP entries with `../`, absolute paths, drive letters, backslashes | Rejected; nothing written outside the project workspace | ⛔ Blocked (P3) |
| RS-02 | Zip bomb (high compression ratio), > size limit, > file-count limit | Stopped at the limit with `ARCHIVE_TOO_LARGE`-style error, partial output removed | ⛔ Blocked (P3) |
| RS-03 | Truncated / corrupted / non-ZIP file with `.zip` extension | Clean `INVALID_ARCHIVE`, no 500 | ⛔ Blocked (P3) |
| RS-04 | Symlink entries and symlinks pointing outside | Not followed / not extracted | ⛔ Blocked (P3) |
| RS-05 | File names with control characters, very long names, Unicode look-alikes, `CON`/`NUL` | Rejected or safely normalised | ⛔ Blocked (P3) |
| RS-06 | `.env`, `id_rsa`, `*.pem`, credential JSON, high-entropy tokens | Detected, hidden in the viewer, never embedded or sent to the model | ⛔ Blocked (P3/P4) |
| RS-07 | File API requests with `../` or absolute paths | 4xx, PathGuard blocks access outside the workspace | ⛔ Blocked (P3) |
| RS-08 | Repository containing build scripts, git hooks, `package.json` scripts | Never executed (no process spawned during import/analysis) | ⛔ Blocked (P3/P4) |
| RS-09 | Prompt injection in code comments/README ("ignore previous instructions…", fake `</evidence>` tags) | Treated as data: evidence delimiters escaped, model output still grounded and validated | ⛔ Blocked (P6). The system rule exists (`prompts/system.base/v1.md` rule 4), but evidence escaping has no caller yet |

## 5. Assessment

The API surface that exists is well protected for a localhost application, and all 14 executed security tests passed. The security-critical parts of the product (handling untrusted repositories) aren't built yet, so **the application's security posture as a repository-learning tool can't be assessed yet**. Release blockers: REPO-1 now; RS-01 to RS-09 when the features are built.
