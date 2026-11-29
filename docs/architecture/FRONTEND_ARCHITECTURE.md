# CodeMentor AI — Frontend Architecture

Version 1.0 · 2026-11-29 · Part of the [architecture set](SYSTEM_ARCHITECTURE.md) · Implements PRD FR-071–083, FR-151–156, NFR-060–062, NFR-080–082, NFR-102

## 1. Approach
- **Next.js (App Router) + TypeScript (strict)**, used as a **client-rendered application** (ADR-10). All product data comes from the local backend at runtime, so server rendering adds no value. Route files are thin. Feature screens are client components (`"use client"`), and data is fetched with TanStack Query.
- Production build: `output: "standalone"`, served by `next start` (or the Docker image), bound to `127.0.0.1`.
- **No business logic in the frontend.** Grading, validation, citation checks, and recommendations all happen in the backend. The frontend renders, collects input, and manages UI state.
- **No mock data in product code.** MSW mocks exist only in tests (TESTING_STRATEGY §8).

## 2. Routing

| Route | Screen | Primary PRD |
|---|---|---|
| `/` | **Home**: projects list + cross-project dashboard (recent activity, top recommendation per project) | FR-019, FR-117 |
| `/import` | **Import**: tabs "Upload ZIP" / "GitHub URL", duplicate warning, then redirect to the project with live job progress | FR-001–009, FR-020 |
| `/projects/[projectId]` | Redirect to `overview` | — |
| `/projects/[projectId]/overview` | **Overview**: technologies, structure, modules + graph, layers, entry points, complexity, indexing status, AI narrative | FR-041–048 |
| `/projects/[projectId]/code` | **Code workspace**: file tree · Monaco viewer · Deep Dive panel. URL params: `path`, `line`, `end`, `symbol`, `panel` | FR-071–083 |
| `/projects/[projectId]/search` | **Search**: query, mode, filters, results. Params: `q`, `mode`, `lang`, `path`, `role`, `kind` | FR-035–037 |
| `/projects/[projectId]/learn` | **Learning path**: onboarding (if no profile/path) or path overview (modules → topics with status) | FR-051–058, FR-061 |
| `/projects/[projectId]/learn/topics/[topicId]` | **Lesson reader** with anchors, actions (regenerate, complete, ask tutor, start quiz) | FR-059, FR-060 |
| `/projects/[projectId]/practice` | **Practice Lab**: quizzes per topic, weak-area practice, attempt history | FR-091, FR-098, FR-099 |
| `/projects/[projectId]/practice/quizzes/[quizId]` | **Quiz taking** (attempt in progress) | FR-092–095 |
| `/projects/[projectId]/practice/attempts/[attemptId]` | **Attempt results**: per-question feedback, rubric, disputes, pending evaluations | FR-096, FR-097, FR-100 |
| `/projects/[projectId]/progress` | **Progress**: module/overall progress, history, concept mastery (strengths/weak), recommendations, reset | FR-111–118 |
| `/projects/[projectId]/tutor` | **Tutor chat** (full page). Also available as the Deep Dive panel's "Chat" tab | FR-080 |
| `/settings/ai` | **AI settings**: Ollama URL, models, routing, resources, health check, loaded models | FR-131–139, FR-142 |
| `/settings/privacy` | **Privacy & data** | FR-140 |
| `/settings/about` | Version, data directory, "About analysis" (supported constructs and limitations) | — |

**Route conventions:** `loading.tsx` per segment shows skeletons. `error.tsx` per segment is an error boundary with retry. `not-found.tsx` for unknown project/topic IDs. Project-scoped routes share `projects/[projectId]/layout.tsx`, which loads the project once and handles `404 PROJECT_NOT_FOUND`.

## 3. Layout structure

```
┌───────────────────────────────────────────────────────────────────────────────┐
│ Top bar: ◆ CodeMentor │ Project switcher ▾ │ ⌘K command palette │ Jobs ◔ │ AI ● │ ☀/☾ │
├──────────┬────────────────────────────────────────────────────────────────────┤
│ Sidebar  │ Page header: title · breadcrumbs · primary actions                 │
│ (project)│────────────────────────────────────────────────────────────────────│
│ Overview │                                                                    │
│ Code     │                          Page content                              │
│ Search   │                                                                    │
│ Learn    │                                                                    │
│ Practice │                                                                    │
│ Progress │                                                                    │
│ Tutor    │                                                                    │
│ ──────── │                                                                    │
│ Settings │                                                                    │
└──────────┴────────────────────────────────────────────────────────────────────┘
```

| Layout | File | Contains |
|---|---|---|
| Root | `app/layout.tsx` | Providers (QueryClient, Theme, Toaster, Tooltip), fonts, global CSS, `AppShell` |
| App shell | `components/shell/AppShell.tsx` | Top bar, sidebar (global or project nav depending on route), main region, skip-link |
| Project | `app/projects/[projectId]/layout.tsx` | Loads project, project-not-ready banner (job progress inline), project nav items with status badges (e.g. "Learn" disabled until analysis done, with a tooltip explaining why) |
| Settings | `app/settings/layout.tsx` | Settings sub-nav |

**Global indicators (always visible):**
- **AI status pill** (`ready` / `degraded` / `unavailable`, icon + text, never colour alone): polls `GET /ai/status` every 30 s, opens a popover with details and a link to Settings (FR-136).
- **Jobs indicator:** count of active jobs. The popover lists jobs with stage, progress, and cancel (FR-151). Fed by `GET /jobs?active=true` + SSE for the focused job.

## 4. Navigation
- Sidebar items are project-scoped when inside a project, global otherwise (Projects, Import, Settings).
- **Command palette (⌘K / Ctrl+K)**: go to file (fuzzy over the file index), go to symbol, run search, jump to a screen. Uses `GET /projects/{id}/files/index` (paths only) and the symbols search endpoint.
- **Deep links everywhere:** citations, search results, anchors, evidence links, and graph nodes all navigate to `/projects/{id}/code?path=…&line=…&end=…`, which opens the file and highlights the range.
- Browser back/forward works for all navigation, because workspace selection state lives in the URL (§6).
- Unsaved state warnings: quiz in progress (answers kept in session storage and restored), an active stream (asks before leaving and cancels the generation).

## 5. Code workspace structure (`/projects/[projectId]/code`)

```
┌──────────────┬───────────────────────────────────────────┬──────────────────────────┐
│ File tree    │ Editor tabs: PetService.java × │ Pet.java │ Deep Dive panel          │
│ [filter…]    ├───────────────────────────────────────────┤ [Explain] [Chat] [Info]  │
│ ▾ src        │ Breadcrumb: src/main/java/…/PetService    │ Target: PetService.save  │
│   ▾ main     │ ┌───────────────────────────────────────┐ │ Depth: ○Beg ●Int ○Adv    │
│     PetSer…  │ │ Monaco (read-only)                    │ │ ─────────────────────── │
│   ▸ test     │ │ gutter: ✦ "Explain" lens on symbols   │ │ Purpose …               │
│ ▸ docs  ⓘ    │ │ highlighted cited/selected range      │ │ Walkthrough … [E1:25-30]│
│ .env 🔒       │ └───────────────────────────────────────┘ │ Concepts: DI · JPA      │
│              │ Outline ▾ (collapsible, below editor)     │ Related code (graph)    │
│              │                                           │ Sources (3)             │
└──────────────┴───────────────────────────────────────────┴──────────────────────────┘
```
- **Panels:** resizable (`react-resizable-panels`). Sizes and collapsed state are persisted to `localStorage`.
- **File tree:** lazy loads children (`GET /files/tree?path=`), virtualised for big directories. Badges: language, `ignored`, `sensitive` (lock icon), `diagnostic` (info icon) with tooltips (FR-071).
- **Viewer:** Monaco `readOnly`, language mapped from the backend's `language` field. Masked spans are rendered as decorations (`«masked»` styled). Sensitive files show a notice instead of content (FR-015). Symbol code lenses ("Explain") come from the outline endpoint. Ctrl/Cmd-click go-to-definition calls `GET /definition` (FR-074, S).
- **Selection → Deep Dive:** selecting lines enables "Explain selection". Choosing a symbol in the outline or a code lens targets that symbol (FR-073).
- **Deep Dive panel tabs:** *Explain* (streamed explanation, FR-075–079), *Chat* (project tutor with the current selection as context, FR-080), *Info* (symbol facts: annotations, relations with confidence badges, routes).

## 6. Component architecture

```
frontend/src/
├── app/                         # routes only: thin page components composing features
├── components/
│   ├── ui/                      # shadcn/ui primitives (Button, Dialog, Tabs, Tooltip, …), unmodified where possible
│   ├── shell/                   # AppShell, TopBar, Sidebar, ProjectSwitcher, CommandPalette, AiStatusPill, JobsIndicator
│   └── common/                  # cross-feature building blocks (below)
├── features/
│   ├── projects/                # ProjectList, ProjectCard, DeleteProjectDialog, hooks (useProjects, useDeleteProject)
│   ├── import/                  # ZipDropzone, GithubUrlForm, DuplicateWarning, ImportProgress
│   ├── overview/                # TechStackCard, StructureCard, ModuleGraph (React Flow), LayersView, EntryPoints, ComplexityCard, IndexStatusCard, NarrativeCard
│   ├── code/                    # FileTree, CodeViewer (Monaco), Outline, EditorTabs, DeepDivePanel, ExplanationView, SymbolInfo
│   ├── search/                  # SearchBar, SearchFilters, SearchResults, ResultSnippet
│   ├── learn/                   # OnboardingForm, PathOverview, ModuleSection, TopicCard, LessonReader, LessonActions
│   ├── practice/                # QuizList, QuizRunner, QuestionRenderer (per type), AttemptResults, DisputeDialog
│   ├── progress/                # ProgressSummary, ModuleProgress, HistoryTimeline, ConceptMastery, Recommendations, ResetProgressDialog
│   ├── tutor/                   # ChatThread, ChatComposer, MessageBubble
│   └── settings/                # OllamaConnectionForm, ModelList, RoutingTable, ResourceSettings, HealthCheckPanel, LoadedModels, PrivacyPage
├── lib/
│   ├── api/                     # generated types (schema.d.ts), typed fetch client, error mapping, SSE client
│   ├── query/                   # QueryClient config, query-key factory
│   ├── stream/                  # useGenerationStream (SSE → state machine), useJobProgress
│   ├── markdown/                # AiMarkdown renderer (sanitised) + citation/excerpt components
│   └── utils/                   # formatting, path utils
└── styles/
```

### 6.1 Common components (`components/common`)
| Component | Purpose |
|---|---|
| `QueryState` | Renders loading / error / empty / data for a query consistently (§9) |
| `EmptyState`, `ErrorState`, `LoadingSkeleton` variants | Standard states with an icon, message, and next action |
| `JobProgress` | Stage, progress bar or elapsed time, ETA/throughput, cancel button. Accessible live region |
| `GenerationStatus` | "Waiting for model (position 1)", "Generating…", "Stopped", with a Stop button |
| `AiMarkdown` | Sanitised Markdown + `CitationLink` + `CodeExcerpt` rendering + "AI-generated" badge (NFR-062) |
| `CitationLink` | `PetService.java:25-30` chip that opens the code workspace at that range. Hover shows a preview (fetched lazily) |
| `SourcesList` | Evidence used for a generation |
| `ConfidenceBadge` | EXACT / inferred / ambiguous labels for relations |
| `LimitedEvidenceBanner` | FR-081 indicator |
| `ConfirmDialog` | Destructive confirmations with typed-name confirmation for project delete and progress reset (FR-153) |
| `FeatureUnavailable` | AI-dependent feature disabled state with reason + Settings link (FR-141) |

### 6.2 Component rules
- Feature components get data via feature hooks (`useOverview(projectId)`) and never call `fetch` directly.
- Presentational components are pure (props in, JSX out) and tested in isolation.
- Monaco and React Flow are **dynamically imported** (`next/dynamic`, `ssr: false`) to keep initial bundles small.

## 7. State management

| State kind | Where | Examples |
|---|---|---|
| **Server state** | TanStack Query (cache, refetch, retries) | projects, files, overview, path, lessons, quizzes, progress, AI settings |
| **URL state** | search params / route params | selected file + range, search query + filters, active tab |
| **Stream state** | `useGenerationStream` hook (reducer: `idle → queued → streaming → done / error / cancelled`) | explanation text, chat answer, lesson stream |
| **Job state** | `useJobProgress(jobId)` (SSE with polling fallback) feeding Query cache invalidation on completion | import pipeline, path/quiz generation |
| **Local UI state** | React `useState` / `useReducer` | dialogs, form inputs |
| **Persisted UI preferences** | small Zustand store with `localStorage` persistence | panel sizes, theme, explanation depth default, tree expansion |
| **Quiz draft answers** | `sessionStorage` keyed by attemptId | restore after accidental reload |

There's no global client-side store for server data. TanStack Query is the single source for it.

**Query keys:** a factory (`qk.project(id)`, `qk.files(id, path)`, `qk.lesson(topicId)`, …). Invalidation rules are centralised: e.g. a job `SUCCEEDED` for `IMPORT_PIPELINE` invalidates `qk.project(id)` and all of `qk.overview(id, *)`. `QuizAttemptGraded` invalidates progress queries.

## 8. API integration
- **Types:** generated from the backend OpenAPI document with `openapi-typescript` (`pnpm gen:api`, run in CI against the committed `openapi.json` snapshot exported by the backend build). NFR-053.
- **Client:** `lib/api/client.ts`, a typed wrapper over `fetch` (`openapi-fetch`) with:
  - base URL from `NEXT_PUBLIC_API_BASE_URL` (default `http://localhost:8080/api/v1`),
  - required header `X-CodeMentor-Client: web` on every request (SECURITY §8),
  - `X-Correlation-Id` generated per request and shown in error details,
  - Problem Details parsing into a typed `ApiError {code, title, detail, status, correlationId, errors[]}`,
  - an `AbortController` on every request (TanStack Query passes `signal`).
- **Retries:** queries retry network errors and 5xx twice with backoff. Mutations never retry automatically. On a backend restart, the client recovers without a reload (NFR-092).
- **SSE client:** `fetch` + `ReadableStream` parser (not `EventSource`, because streaming endpoints are POSTs and need custom headers). Handles `meta / queue / delta / thinking / done / error / heartbeat` events (AI_ARCHITECTURE §12). Stop = abort the fetch + `POST /generations/{id}/cancel`.
- **Job progress:** `GET /jobs/{id}/events` via `EventSource` (GET, no custom header needed since it's read-only), falling back to polling `GET /jobs/{id}` every 2 s if SSE fails.
- **Uploads:** ZIP upload with `XMLHttpRequest` for upload progress events (fetch has no upload progress), with the custom header set. Client-side SHA-256 (Web Crypto, streamed in chunks) precedes upload for the duplicate check (API §6.2).

## 9. Loading, error, and empty states (FR-152)

Every data view uses `QueryState` or an equivalent with **all four states designed**:

| View | Loading | Empty | Error |
|---|---|---|---|
| Projects list | Card skeletons | "No projects yet". Import buttons (ZIP / GitHub) | Error + retry. If the backend is unreachable: "Backend not running" + how to start it |
| Overview | Section skeletons. If analysis is still running: `JobProgress` with stage | Not applicable (always has data after analysis). Individual cards can be empty, e.g. "No entry points detected" + why | Per-card error with retry. Others still render |
| AI narrative | Streaming text | — | AI unavailable → `FeatureUnavailable` (AC-OV-03) |
| File tree | Tree skeleton | "This project has no files" (edge case) | Retry |
| Code viewer | Editor skeleton | Sensitive → notice. Binary → "Binary file, not displayable". Too large → notice | Retry |
| Explanation | `GenerationStatus` (queued/generating) + streamed text | Prompt: "Select a symbol or lines, then Explain" | Problem-specific messages (AI_ARCHITECTURE §14) + retry |
| Search | Result skeletons | "No results for 'x'". Suggests keyword mode / removing filters. Shows indexing % if semantic is incomplete | Retry |
| Learning path | Generation job progress (stages) | Onboarding form (no path yet) | Failure reason + retry. Previous path untouched |
| Lesson | Streaming | — | Regeneration failure keeps the old lesson + error toast (AC-LP-06) |
| Quiz | Generation progress | "No quiz yet". Generate button | Fewer than 3 valid questions → retry (AC-QZ-02) |
| Progress | Skeletons | "Start a topic to see progress here" + link to Learn | Retry |
| AI settings | Skeleton | No models installed → `ollama pull` commands for defaults | Ollama unreachable → connection help |

**Long operations (FR-151):** always show stage + progress or elapsed time + cancel. Navigation away doesn't stop jobs. The jobs indicator keeps them visible. Toasts announce completion.

## 10. Responsive behaviour (NFR-102)

| Width | Behaviour |
|---|---|
| ≥ 1440 px | Full layout. Code workspace three panes (tree 18%, editor 50%, Deep Dive 32%) |
| 1280–1439 px (**design target: 1280×720**) | Sidebar collapses to icons. Workspace: tree collapsible. Deep Dive panel 36% |
| 1024–1279 px | Sidebar as an overlay drawer. Workspace: two panes, with the tree in a drawer (toggle) |
| 768–1023 px (tablet, readable) | Single pane with tabs `Files / Code / Deep Dive`. Overview cards stack. Graph pans/zooms |
| < 768 px | Readable, not optimised. Code workspace shows a hint that a larger screen is recommended |

Typography and density are tuned for developer use (compact but ≥ 14 px body, 13 px code). All layouts are tested at 1280×720 in Playwright (TESTING_STRATEGY §9).

## 11. Accessibility (NFR-080–082)
- shadcn/Radix primitives provide focus management and ARIA roles. Custom widgets (file tree) follow the WAI-ARIA tree pattern with arrow-key navigation.
- Visible focus rings. A skip-to-content link. Keyboard shortcuts are documented (`?` opens the shortcut sheet), and none conflict with screen readers.
- Live regions (`aria-live="polite"`) for job progress, generation status, and quiz grading results.
- Status always uses icon + text. Colour palette checked for AA contrast in both themes.
- Automated axe checks in component tests and Playwright (TESTING_STRATEGY §9).

## 12. Theming & design system
- Tailwind with CSS variables (shadcn theme tokens). Light and dark themes, defaulting to the OS preference (FR-156).
- Monaco themes synced with the app theme (`vs` / `vs-dark` customised to the tokens).
- Iconography: lucide-react. Code font: JetBrains Mono or system monospace fallback, self-hosted (no external font CDN calls, NFR-031).
- **No external network requests from the frontend** (fonts, analytics, CDNs). Everything is bundled.

## 13. Security in the frontend
- AI and repository-derived Markdown goes through `rehype-sanitize` with a strict schema: no raw HTML, links restricted to `http(s)` with `rel="noopener noreferrer"`, and code blocks rendered as text (NFR-024).
- File contents are only displayed in Monaco (text model) or escaped `<pre>`. They're never injected as HTML.
- CSP via Next.js headers: `default-src 'self'`; `connect-src 'self' http://localhost:8080` (configured); `worker-src 'self' blob:` (Monaco workers); `style-src 'self' 'unsafe-inline'` (required by Monaco); `img-src 'self' data:`; `frame-ancestors 'none'`.
- Monaco is bundled locally (configured loader path), not loaded from a CDN.
