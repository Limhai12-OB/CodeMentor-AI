# CodeMentor AI — Development Standards

Version 1.0 · 2026-11-29 · Task P0-04. Applies to all code in this repository. Complements [DEFINITION_OF_DONE.md](roadmap/DEFINITION_OF_DONE.md) and the architecture docs.

## 1. General
- **Specs first.** Every change maps to a backlog task and requirement IDs. If the code must deviate from a spec, update the spec in the same commit.
- **Small, verifiable changes.** One concern per commit. `main` stays green.
- **No placeholders in product code.** No fake data, mock responses, "coming soon" UI, or hard-coded AI output outside tests.
- **Security by default.** Imported repositories are untrusted. Never execute them. All file access goes through `PathGuard`. Never log file contents, prompts, answers, or secrets.
- **Formatting is automated.** Don't hand-format: run `./mvnw spotless:apply` (backend) and `pnpm format` (frontend).

## 2. Backend (Java 21, Spring Boot 4)

### 2.1 Structure
- Package root `com.codementor`. Each top-level package is a Spring Modulith module (BACKEND_ARCHITECTURE §2).
- **Public API of a module** = types in the module's root package (facades, records, events, enums). Everything else goes in `…internal…` sub-packages. Allowed dependencies are declared in each module's `package-info.java` (`@ApplicationModule(allowedDependencies = …)`).
- `shared` is the only module every other module may use. Keep it small (IDs, errors, pagination, config).
- Inside a module: `internal.web` (controllers, request/response DTOs), `internal.app` (use-case services, transactions), `internal.domain` (pure logic), `internal.persistence` (JPA/JDBC).

### 2.2 Code conventions
- **Records** for DTOs, events, value objects. **Final classes** with constructor injection for Spring beans. No field injection.
- **Visibility:** package-private by default. `public` only for module API and Spring entry points that require it.
- **Nullability:** don't return `null` from public methods. Use `Optional` for "may be absent" lookups. Validate inputs at boundaries with Bean Validation.
- **Exceptions:** throw `ApiException(ErrorCode, detail)` for expected failures. Let unexpected exceptions reach the global handler (it logs once and returns `INTERNAL_ERROR`). Never swallow exceptions silently.
- **Time & IDs:** inject `Clock`. Use `Ids.newId()` (UUIDv7) for new primary keys.
- **Persistence:** Spring Data JPA for aggregates. `JdbcClient` for bulk, JSONB, FTS, and vector queries. Always use bind parameters. Never concatenate user input into SQL.
- **Migrations:** Flyway, `V{NNN}__{module}_{description}.sql`. Never edit an applied migration (DATABASE_DESIGN §12).
- **Configuration:** typed `@ConfigurationProperties` under `codementor.*`, validated with `@Validated`.
- **Logging:** SLF4J with parameterised messages. INFO for lifecycle and state changes. WARN for recoverable problems. ERROR once, where an error is finally handled. Never log content or secrets (SYSTEM_ARCHITECTURE §7.1).
- **Concurrency:** use the provided executors (`jobs`, generation gate). Don't create unmanaged threads.

### 2.3 REST conventions
- Base path `/api/v1` (constant `ApiPaths.V1`). Follow `api/API_CONTRACTS.md` exactly: paths, DTO shapes, status codes, error codes.
- Errors are Problem Details with a stable `code` from `ErrorCode`.
- Mutating endpoints require `X-CodeMentor-Client: web` (enforced by a filter).

### 2.4 Tests
- Unit tests: `*Test.java` (Surefire). Integration tests: `*IT.java` (Failsafe, Testcontainers with the pinned pgvector image).
- Acceptance-criteria tests are named after the AC: `AC_IMP_02_rejectsZipSlip()`.
- AssertJ for assertions. Mockito only at external boundaries (prefer fakes and WireMock).
- Every bug fix comes with a regression test.

## 3. Frontend (Next.js 16, React 19, TypeScript strict)

### 3.1 Structure
- `src/app/` holds route files only (thin). Features live in `src/features/<feature>/` (components, hooks, API calls). Cross-feature UI goes in `src/components/common`. shadcn primitives go in `src/components/ui`. Shell components go in `src/components/shell`.
- Server state goes through TanStack Query hooks only. URL state goes in search params. A small persisted UI store only for preferences (FRONTEND_ARCHITECTURE §7).

### 3.2 Code conventions
- TypeScript `strict`, no `any` (use `unknown` + narrowing). API types come from the generated OpenAPI schema (`pnpm gen:api`). Never hand-write duplicates.
- Function components with named exports. One component per file for exported components. File names `PascalCase.tsx` for components, `camelCase.ts` for utilities and hooks (`useThing.ts`).
- **Styling:** Tailwind with design tokens only (`bg-surface-1`, `text-foreground-secondary`, …). No raw hex colours or arbitrary pixel values outside `globals.css`.
- **Accessibility:** semantic elements first. Every interactive element is keyboard reachable with a visible focus ring. Icon-only buttons have `aria-label`. Status always uses icon + text.
- **States:** every data view handles loading, empty, and error (use `QueryState`, `EmptyState`, `ErrorState`).
- **Security:** never use `dangerouslySetInnerHTML` (lint-enforced). Render Markdown only through the sanitising renderer.
- **Requests:** go through `lib/api/client.ts` (adds `X-CodeMentor-Client` and correlation IDs, maps Problem Details).

### 3.3 Tests
- Vitest + Testing Library for components/hooks (`*.test.tsx` next to the code). MSW handlers only under `src/test/`.
- Accessibility checks (`vitest-axe`) on every screen-level component.
- Playwright (`e2e/`) for shell/layout and user journeys at 1280×720, 1024×768, 768×1024.

## 4. Git & commits
- Trunk-based on `main`. Push small commits. Fix a red build before continuing feature work.
- **Conventional Commits:** `type(scope): summary [TASK-ID] FR-…`
  - types: `feat`, `fix`, `test`, `docs`, `refactor`, `perf`, `chore`, `ci`, `security`, `build`
  - scope: backend module (`jobs`, `ingestion`, …), `frontend/<feature>`, `infra`, `docs`
  - example: `feat(jobs): persistent job registry with SSE progress [P1-13]`
- Tags: `phase-N-done` at approved gates. Release tags per the roadmap.
- Never commit secrets, `.env`, the data directory, `node_modules`, or build output.

## 5. Review checklist (self-review before every push)
- [ ] Matches the task scope and the referenced specs. Specs updated if behaviour changed
- [ ] Module boundaries respected (Modulith test green). No new forbidden APIs
- [ ] Inputs validated. Errors use `ErrorCode`. No stack traces or content in responses or logs
- [ ] Tests added (unit / IT / component / e2e as appropriate). All checks green locally
- [ ] UI: tokens only, all states, keyboard + focus, both themes, 1280×720
- [ ] Docs: README / IMPLEMENTATION_STATUS / STATUS_TRACKER updated
- [ ] Commit message follows the convention

## API records and nullability (added in Phase 2)

- Jackson writes every record component (nulls included), so the OpenAPI document marks every component of a `com.codementor` record as **required** (`RecordNullabilityConverter`).
- Annotate components that can be `null` with JSpecify `@org.jspecify.annotations.Nullable`. They become `T | null` in the generated TypeScript.
- In request bodies (`*Input` records), `@Nullable` components are **optional** instead (the client may omit them).
- Name response/request schemas after the contract types with `@Schema(name = "...")` (e.g. `AiStatus`, `ModelRoute`), and enumerate string enums with `allowableValues`.

## Live AI tests (added in Phase 2)

- Tests that need a real Ollama are named `*LiveAiIT` and annotated `@EnabledIfSystemProperty(named = "live-ai", matches = "true")`. Run them with `./mvnw verify -Plive-ai`.
- Regular tests use `support/FakeOllama` (a JDK `HttpServer` speaking the documented Ollama API); it's test-only. Product code always talks to a real Ollama.

## Import & security tests (added in Phase 3)

- Adversarial archives are built in code with `support/ZipFixtures` (traversal names, unix modes for symlinks and special files, duplicates, bombs). Don't commit binary attack archives to backend tests. The two small e2e fixtures in `frontend/e2e/archives/` are documented in their README.
- GitHub is faked by `support/FakeGithub` (loopback `HttpServer`). The importer never contacts github.com in automated tests.
- Security-critical classes have a 90 % line-coverage gate (JaCoCo `check` in `./mvnw verify`). Add new security-critical classes to the gate in `pom.xml`.
- Production code must never start processes or script engines (`NoCodeExecutionTest`).

