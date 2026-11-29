# CodeMentor AI — Testing Strategy

Status: draft v1 (Milestone 0), 2026-11-29.

## Principles
- Test behaviour at the boundary that matters: pure logic with unit tests, persistence and HTTP with integration tests against a real PostgreSQL (Testcontainers, same `pgvector` image as Compose), user journeys with E2E.
- AI is non-deterministic, so tests split into: **deterministic tests** (always run, Ollama stubbed with WireMock) and **live AI tests** (tagged `live-ai`, run on demand against local Ollama).
- Security controls get dedicated adversarial fixtures. Every rule in ARCHITECTURE §6 has at least one test proving it rejects bad input.
- No feature is "done" without tests for its success path, main failure paths, and empty states.

## Layers

| Layer | Tools | Scope | When |
|---|---|---|---|
| Backend unit | JUnit 5, AssertJ, Mockito | Parsers, chunker, secret scanner, PathGuard, ZIP validator, URL validator, citation validator, RRF, grading, router | Every `./mvnw verify` |
| Module structure | Spring Modulith `ApplicationModules.verify()` | No illegal cross-module dependencies or cycles | Every `verify` |
| Backend integration | `@SpringBootTest`, Testcontainers (pgvector), MockMvc, WireMock (Ollama + GitHub) | Repositories, migrations, REST contracts, job pipeline, SSE | Every `verify` |
| Golden-file analysis | Fixture repos in `backend/src/test/resources/fixtures/` + expected JSON | Symbols, dependencies, technologies, entry points per language | Every `verify` |
| Retrieval quality | Query set + expected files, recall@k | Search tuning regression guard (M5+) | `verify` with stub embeddings; live run on demand |
| Live AI | Tag `live-ai`, real Ollama | JSON-schema compliance, latency, grounding rate per model | `./mvnw verify -Plive-ai`, before closing AI milestones |
| Frontend unit/component | Vitest, Testing Library, MSW | Components, hooks, loading/empty/error states, API client | `pnpm test` |
| Static | ESLint, `tsc --noEmit`, Checkstyle/Spotless (backend formatting) | Types and style | Every commit |
| E2E | Playwright against the full local stack (stubbed or live Ollama) | Import → overview → explore → deep dive → learn → quiz → progress | M10 (smoke from M3) |

## Security fixtures (M3)
`zip-slip.zip` (`../../evil`), `absolute-path.zip`, `symlink.zip`, `zip-bomb.zip` (high ratio), `too-many-entries.zip`, `oversized.zip`, `nested-zip-in-zip.zip` (not recursively extracted), `secrets-project.zip` (`.env`, PEM key, AWS key in source, GitHub token in YAML).

## AI quality evaluation
- `docs/MODEL_EVALUATION.md` records, per model and task: JSON validity rate, citation validity rate, median latency / tokens per second, and a small human-rated quality score on fixed prompts. It's the basis for the default model routing.
- Grounding invariant (automated): 100% of citations **displayed** to the user resolve to real files/ranges. Enforced by the validator, tested with hallucinated-reference fixtures.

## Definition of done (per feature)
1. Implemented against the PRD requirement IDs (`FR-xxx`), with the matching PRD acceptance criteria (`AC-*`) automated (or marked *manual* in the PRD).
2. Tests written and passing (unit + integration where applicable).
3. `./mvnw verify` and `pnpm lint && pnpm typecheck && pnpm test` green.
4. Loading/empty/error states present in the UI.
5. `IMPLEMENTATION_STATUS.md` and README updated.
