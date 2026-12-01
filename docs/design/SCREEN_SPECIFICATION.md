# CodeMentor AI — Screen Specification

Version 1.0 (for owner review) · 2026-11-29 · Companions: [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) · [UX_SPECIFICATION.md](UX_SPECIFICATION.md) · [INTERACTION_SPECIFICATION.md](INTERACTION_SPECIFICATION.md) · APIs per [API_CONTRACTS.md](../api/API_CONTRACTS.md)

Wireframes are low-fidelity ASCII at the **1280×720 design target** with the sidebar expanded. Component names refer to DESIGN_SYSTEM §3. **[Proposal]** marks elements awaiting owner approval (DESIGN_SYSTEM §5).

---

## 1. Screen inventory

| ID | Screen | Route | Archetype | PRD | Milestone |
|---|---|---|---|---|---|
| S0 | App shell (sidebar, top bar, command palette, global indicators) | all | — | FR-136, FR-151, FR-157 | M1 |
| S1 | Dashboard | `/` | Overview | FR-117, FR-116 | M1 (shell + empty) → M9 (full) |
| S1a | My Projects | `/projects` | Index | FR-019 | M3 |
| S2 | Project Import (+ processing view) | `/projects/import` | Runner | FR-001–020 | M3 |
| S3 | Project Overview | `/projects/[id]/overview` | Overview | FR-041–048 | M4 (facts) → M6 (narrative) |
| S4 | Learning Map (+ onboarding) | `/projects/[id]/learn` | Overview/Workspace | FR-051–058, FR-061 | M7 |
| S4a | Learning Paths index | `/learning-paths` | Index | FR-157 [Proposal] | M7 |
| S5 | Code Deep Dive | `/projects/[id]/code` | Workspace | FR-071–083 | M3 (explorer) → M6 (explanations) |
| S5a | Search | `/projects/[id]/search` | Workspace | FR-035–037 | M5 |
| S5b | Tutor chat (full page) | `/projects/[id]/tutor` | Reading | FR-080, FR-081 | M6 |
| S6 | Lesson | `/projects/[id]/learn/topics/[topicId]` | Reading | FR-059, FR-060 | M7 |
| S6a | Lessons index / project lessons | `/lessons`, `/projects/[id]/lessons` | Index | FR-157 [Proposal] | M7 |
| S7 | Practice Lab | `/projects/[id]/practice` | Index | FR-091, FR-098, FR-099 | M8 |
| S7a | Quiz runner | `…/practice/quizzes/[quizId]` | Runner | FR-092–095, FR-102 | M8 |
| S7b | Attempt results | `…/practice/attempts/[attemptId]` | Reading | FR-096, FR-097, FR-100 | M8 |
| S7c | Practice Lab index | `/practice` | Index | FR-157 [Proposal] | M8 |
| S8 | Learning Progress | `/projects/[id]/progress` | Overview | FR-111–118 | M9 |
| S8a | Progress index | `/progress` | Index | FR-117 | M9 |
| S9 | AI Settings | `/settings/ai` | Form | FR-131–139, FR-142 | M2 |
| S9a | Privacy & data | `/settings/privacy` | Form | FR-140 | M2 |
| S9b | Appearance, About | `/settings/appearance`, `/settings/about` | Form | FR-156 | M1 / M4 |
| S10 | Empty / loading / error states (catalogue) | — | — | FR-152 | each milestone |

---

## S0. App shell
See UX_SPECIFICATION §3 for sidebar/top bar anatomy.
- **Command palette (⌘K):** sections *Go to* (screens), *Files* (fuzzy path), *Symbols*, *Search project for "…"*, *Actions* (Import project, Run health check, Toggle theme). Results are keyboard navigable, and `Enter` opens them.
- **Jobs popover:** list of `JobProgressRow` (project, stage, %, elapsed, Cancel). Failed jobs stay until dismissed.
- **AI status popover:** state, Ollama version, assigned models with ✓/✕, loaded models, "Run health check", "Open AI settings".
- **Global banners** (below the top bar, dismissible per session unless critical): non-loopback Ollama URL (persistent, warning), backend unreachable (danger, auto-retry countdown).

---

## S1. Dashboard
**Purpose:** pick up where you left off. No widget wall: five regions maximum.

```
┌ Top bar ────────────────────────────────────────────────────────────────────────┐
│ Good afternoon. Pick up where you left off.               [ + Import project ]  │
├──────────────────────────────────────────────────┬──────────────────────────────┤
│ CONTINUE LEARNING                                │ AI STATUS                    │
│ ┌──────────────────────────────────────────────┐ │ ● Ready · Ollama 0.x         │
│ │ spring-petshop · Module 2: Persistence       │ │ Tutor   qwen3:4b      ✓     │
│ │ ▸ JPA entity relationships   ◐ In progress    │ │ Grading qwen2.5:7b    ✓     │
│ │ Lesson · ~12 min left        [ Continue → ]  │ │ Embed   bge-m3        ✓     │
│ └──────────────────────────────────────────────┘ │ [Health check] [Settings]    │
│ RECOMMENDED NEXT                                 ├──────────────────────────────┤
│ • Transactions (review: needs review, 3 answers) │ LEARNING PROGRESS            │
│   Because your recent answers on this were weak  │ spring-petshop  ████░░ 9/24  │
│ • Spring Security filter chain   next in path    │ next-blog       █░░░░░ 2/18  │
│ • React effects   (next-blog)  next in path      │ (topics completed)           │
├──────────────────────────────────────────────────┴──────────────────────────────┤
│ RECENT PROJECTS                                                   View all →    │
│ spring-petshop  Java · Spring Boot   ● Ready     opened 2h ago   [Overview][Code]│
│ next-blog       TypeScript · Next.js ◐ Indexing 64%   …                          │
├─────────────────────────────────────────────────────────────────────────────────┤
│ RECENT ACTIVITY                                                                  │
│ 14:02  Completed quiz "Spring DI" · 4/5 · spring-petshop                        │
│ 13:40  Explained PetService.save(Pet)                                            │
└─────────────────────────────────────────────────────────────────────────────────┘
```
| Region | Content | Data | Notes |
|---|---|---|---|
| Welcome | Time-aware greeting, one line, primary action Import | — | No name (no accounts) |
| Continue learning | Most recent in-progress lesson (or next topic of the most recent project) | `GET /dashboard` | One item, not a carousel |
| Recommended next | Up to 3 `RecommendationItem`s across projects with reasons | `GET /dashboard` (FR-116 per project) | |
| AI status | Compact `HealthCheckPanel` summary | `GET /ai/status` | Degraded/unavailable → actionable message |
| Learning progress | Per-project topics completed / total (countable only) | `GET /dashboard` | No mastery percentages here |
| Recent projects | Up to 5 rows: name, stack, status, last opened, quick actions | `GET /projects?sort=lastOpenedAt,desc&size=5` | |
| Recent activity | Last 8 history entries across projects | `GET /dashboard` | Links to items |

**States:** no projects → full-width `EmptyState` "Import your first project" with ZIP / GitHub buttons + AI status card + 3-step explainer (Import → Explore → Learn). No learning yet → Continue learning shows "Generate a learning path for spring-petshop". AI unavailable → AI card turns into a setup guide.

---

## S1a. My Projects
Table/list of projects: name (editable inline via menu), source (ZIP/GitHub icon + ref), languages, status badge (with job progress inline when processing), size on disk, topics completed, last opened. Row actions: Open, Rename, Re-analyze (S: incremental re-index), Delete (typed confirmation). Sort by last opened / name / created. Empty: same as the Dashboard empty state.

---

## S2. Project Import
**Purpose:** get a project in safely, with clear privacy and progress.

```
┌──────────────────────────────────────────────────────────────────────────────┐
│ Import a project                                                             │
│ Analyze a Java, JavaScript or TypeScript project. Nothing is executed.       │
│ [ Upload ZIP ] [ GitHub URL ]                          ← tabs                 │
│ ┌──────────────────────────────────────────────────────────────────────────┐ │
│ │                    ⇪  Drop a .zip here or browse                         │ │
│ │            Up to 200 MB · 1 GB uncompressed · 50,000 files                │ │
│ └──────────────────────────────────────────────────────────────────────────┘ │
│ Project name (optional) [ spring-petshop                ]                   │
│                                                         [ Import project ]  │
│ ┌ 🔒 Your code stays on this computer ─────────────────────────────────────┐ │
│ │ Files are extracted to ~/.codementor/data and analyzed locally.          │ │
│ │ Secrets (.env, keys, tokens) are detected and never sent to AI models.   │ │
│ │ AI runs through Ollama at http://localhost:11434.  Learn more →          │ │
│ └──────────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────────┘
```
**GitHub tab:** URL input with inline validation as you type (format only), then "Check repository" calls `POST /imports/github/resolve` and shows owner/repo, branch/ref, commit SHA (short), and approximate size. Then Import. Copy: "Public repositories only. Downloaded as an archive from GitHub. Nothing is cloned or run."

**Duplicate warning** (FR-020): inline warning card "You already imported this exact archive as *spring-petshop* (2 days ago). Importing again creates a separate project. Your existing progress is not affected." Actions: [Open existing] [Import anyway].

**Processing view** (after start, same route with `?job=`; also embedded in Overview while running):
```
spring-petshop                                       [ Cancel import ]
✓ Extract   ✓ Scan   ◐ Analyze   ○ Index
Analyzing source files…  612 / 1,034 files   ██████████░░░░░░  59%   0:41 elapsed
• 3 sensitive files detected: content hidden and excluded from AI   (details)
• 214 files ignored (node_modules, build output)                      (details)
You can leave this page. Processing continues in the background.
[ Open overview when ready ]  ← enabled after Analyze (explore while indexing)
```
| State | Presentation |
|---|---|
| Drag over | Dropzone border `primary`, background `primary-subtle`, text "Release to upload" |
| Invalid file (not ZIP / too big) | Inline error under the dropzone (danger), file chip with ✕. Import disabled |
| Uploading | Progress bar with bytes/total, Cancel |
| Validation failure after upload (zip slip, bomb, too many entries) | `ErrorState` in place of the processing view: title per error code, explanation, fix hint, [Choose another file] |
| GitHub errors | Inline under the URL: invalid format / not found or private / rate limited (with retry time) / unavailable |
| Processing | Stage stepper + counters + notes as above |
| Partial (indexing failed: AI down) | Warning: "Analysis complete. Semantic search unavailable until indexing finishes." [Resume indexing] [Open overview] |
| Failed | `ErrorState` with stage, reason, correlation ID, [Retry] / [Import another] |

---

## S3. Project Overview
**Purpose:** the map of the project, and the doorway into learning.

```
┌ spring-petshop  ● Ready   GitHub · main @ a1b2c3d · imported 2 days ago   [⋯]       ┐
│ [ Start learning → ]  [ Explore code ]  [ Search ]                                  │
├───────────────────────────────┬───────────────────────────┬─────────────────────────┤
│ TECHNOLOGIES                  │ LANGUAGES                 │ LEARNING PROGRESS       │
│ Frameworks  Spring Boot 3.3 ⓔ │ Java       ███████ 78%    │ 9 of 24 topics          │
│             Spring Data JPA ⓔ │ TypeScript ██      14%    │ ████████░░░░░░          │
│ Build       Maven ⓔ           │ YAML/other ▌        8%    │ Next: Transactions      │
│ Data        PostgreSQL drv ⓔ  │ 1,034 files · 48k LOC     │ [ Open learning map ]   │
│ Testing     JUnit 5, Mockito ⓔ│                           │                         │
├───────────────────────────────┴───────────────┬───────────┴─────────────────────────┤
│ ARCHITECTURE                     [Graph|Layers]│ WHERE TO START                      │
│ ┌──────────────────────────────────────────┐  │ Entry points                        │
│ │  web ──▶ service ──▶ repository ──▶ model│  │ ▸ PetshopApplication.main  (Boot)   │
│ │   (React Flow module graph, zoom/pan)    │  │ ▸ 12 HTTP routes  GET /pets …       │
│ └──────────────────────────────────────────┘  │ Key components                      │
│                                               │ ▸ PetService  (used by 9 files)     │
├───────────────────────────────────────────────┤ ▸ OwnerController                   │
│ PROJECT STRUCTURE                              │                                     │
│ src/main/java/…  source · 412 files            ├─────────────────────────────────────┤
│ src/test/java/…  tests · 96 files              │ ANALYSIS STATUS                     │
│ frontend/        source (TS) · 210 files       │ ✓ Analyzed · ✓ Indexed (bge-m3)     │
│ docs/            docs · 8 files                │ 3 sensitive · 214 ignored · 2 diag. │
├────────────────────────────────────────────────┴─────────────────────────────────────┤
│ ✦ AI SUMMARY · qwen3:4b                                            [ Regenerate ]   │
│ This is a Spring Boot REST API for a pet shop … [PetController.java:14–40] …         │
│ 3 sources ▾                                                                          │
└──────────────────────────────────────────────────────────────────────────────────────┘
```
| Region | Content | Data |
|---|---|---|
| Header | Name, status, source + commit, actions menu (rename, re-analyze, delete) | `GET /projects/{id}` |
| Primary actions | Start learning (→ onboarding or map), Explore code, Search | — |
| Technologies | Grouped by category, version, evidence `ⓔ` popover → open evidence line | `GET /projects/{id}/technologies` |
| Languages | Bar list by LOC share + totals | overview |
| Learning progress | Topics completed / total, next topic, open map. No path yet → "Generate a learning path" | `GET /projects/{id}/progress` |
| Architecture | Toggle **Graph** (React Flow module graph: nodes sized by files, edges weighted, click node → files drawer) / **Layers** (detected layer columns with modules) | `GET /projects/{id}/modules` |
| Where to start | Entry points, routes count (expand), key components by fan-in | entry-points, routes |
| Project structure | Top-level dirs with role, counts, languages | structure |
| Analysis status | Analysis/index state, counts with drill-down links (open filtered explorer), embedding model, last indexed, Re-index | `GET /projects/{id}/analysis/status` |
| AI summary | Streamed narrative with citations, Regenerate, sources | narrative endpoints |
| Complexity (S) | Collapsible panel below: largest files, longest methods, highest fan-in, labelled "Indicators, not quality scores" | complexity |

**States:** analysis running → panels show skeletons, header shows the stage stepper. Each panel renders independently. AI unavailable → AI summary shows `FeatureUnavailable`. Partial → warning in Analysis status.

---

## S4. Learning Map
**Purpose:** a readable roadmap: modules as lanes, topics as ordered nodes, prerequisites on demand. **Not** a free-form graph.

### Onboarding (no path yet)
A single-page form (not a wizard; ~1 minute):
1. Experience level: Beginner / Intermediate / Advanced (radio cards with one-line descriptions).
2. Familiarity with detected technologies: a row per technology with a segmented control None / Basic / Comfortable.
3. Goal (optional): text, with examples as placeholder chips ("Prepare for my project defence", "Understand the backend").
4. Focus area (optional): directory picker (tree checkboxes, top 2 levels).

[Generate learning path] → job progress (stages Analyzing concepts → Generating → Validating), cancel.

### Map layout
```
┌ Learning path · spring-petshop          9/24 topics · ~3h 10m left   [⋯ Regenerate]┐
│ Recommended next ▸ Transactions (Module 2) — you finished its prerequisites [Start]│
├────────────────────────────────────────────────────────────────┬───────────────────┤
│ Module 1 · Project foundations                       5/5 ✓     │ TOPIC DETAILS     │
│  ● Project structure ─ ● Spring Boot startup ─ ● DI basics …   │ Transactions      │
│ Module 2 · Persistence                                3/7      │ ▮▮▯ Intermediate  │
│  ● Entities ─ ● Repositories ─ ◐ Relationships ─ ○ Transactions★│ ~15 min · ○ Not   │
│                                    ─ ○ Queries ─ ○ Migrations   │   started         │
│ Module 3 · Web layer                                  1/6      │ You will:         │
│  ● Controllers ─ ○ Validation ─ ○ Error handling …  (Optional) │ • Explain …       │
│ Module 4 · Security                                   0/6      │ • Identify …      │
│  ○ Filter chain ─ ○ Authentication …                           │ Requires:         │
│                                                                │ ● Repositories    │
│                                                                │ ◐ Relationships   │
│                                                                │ In your code:     │
│                                                                │ PetService.java   │
│                                                                │ [ Start lesson ]  │
│                                                                │ [ Take quiz ]     │
└────────────────────────────────────────────────────────────────┴───────────────────┘
```
- **Lanes** (`ModuleLane`): one per module, collapsible, showing progress x/y. Topics flow left-to-right in path order and wrap. Nodes are `TopicNode`s (status icon, title, difficulty bars, optional tag, ★ recommended).
- **Prerequisites:** not drawn as a permanent graph. Hover/focus on a topic **highlights** its prerequisites (outline + connector lines within view) and dims unrelated topics. The details panel lists them with status.
- **Locked-advisory:** topics with incomplete prerequisites show a subtle lock-open icon and "Recommended after: …". They're still clickable (learners choose; the app advises).
- **Details panel** (right, 320 px): objectives, difficulty, time, status control (Mark complete / Skip / Reset), prerequisites, anchors ("In your code"), best quiz result band, actions.
- **Alternative view:** toggle `Map | List`. List = accessible outline (module headings, topic rows with all attributes), also the default below `lg`.
- **Archived paths:** a "Path history" menu shows archived paths (read-only, with their progress).

---

## S5. Code Deep Dive
**Purpose:** the primary learning workspace. Select any file, class, method, or block, and get a grounded explanation.

```
┌ Top bar: spring-petshop › Code › service/PetService.java                       ⌘K  AI ● ┐
├──────────────┬──────────────────────────────────────────────────┬────────────────────────┤
│ EXPLORER  ⌕  │ PetService.java ×  Pet.java ×                    │ [Explain] Chat  Info   │
│ [filter… ]   │ src › main › java › … › PetService › save(Pet)   │ Target                 │
│ ▾ src        ├──────────────────────────────────────────────────┤ ƒ PetService.save(Pet) │
│  ▾ main/java │ 22   @Service                                    │ Depth [Beg|Int|Adv]    │
│   ▾ service  │ 23   public class PetService {                   │ [ Explain ▸ ] (⌘↵)     │
│     PetSer…  │      ✦ Explain                                   │────────────────────────│
│     Owner…   │ 24     private final PetRepository repo;          │ ✦ AI · qwen3:4b        │
│   ▸ web      │ …                                                │ PURPOSE                │
│   ▸ model    │ 31     @Transactional          ▌ cited range     │ Saves a pet and …      │
│  ▸ test      │ 32     public Pet save(Pet pet) {▌               │ [PetService.java:31–40]│
│ ▸ frontend   │ 33       validate(pet);        ▌                 │ WALKTHROUGH            │
│ .env 🔒       │ …                                                │ 1. Line 33 calls …     │
│              │──────────────────────────────────────────────────│ CONCEPTS               │
│ OUTLINE      │ (status bar) Java · 140 lines · UTF-8 · 3 relations│ [Transactions] [DI]   │
│ ƒ save(Pet)  │                                                  │ RELATED CODE           │
│ ƒ findAll()  │                                                  │ ← Called by            │
│              │                                                  │   PetController.create │
│              │                                                  │ → Calls PetRepository. │
│              │                                                  │   save  (inferred)     │
│              │                                                  │ WATCH OUT FOR          │
│              │                                                  │ 3 sources ▾  ↻  ⧉      │
│              │                                                  │ [Ask follow-up…      ] │
└──────────────┴──────────────────────────────────────────────────┴────────────────────────┘
```
**Panel arrangement:** three resizable panes (UX §8 widths): **Explorer** (tabs: Files / Outline, or stacked with Outline collapsible below Files), **Editor** (tabs for open files, breadcrumb with symbol path, Monaco, status bar), **Deep Dive panel** (tabs Explain / Chat / Info). Pane toggles: `⌘B` explorer, `⌘J` Deep Dive panel. Double-click a tab to maximise the editor.

**Selecting a target** (any of these sets the panel's *Target* header):
- Click a file in the tree → target = file (until something narrower is chosen).
- Click a symbol in Outline / breadcrumb, or the `✦ Explain` code lens above a declaration → target = symbol.
- Select lines in the editor → a floating mini-toolbar appears at the selection: `✦ Explain selection · Ask about this · Copy reference`. Target = range (max 400 lines; beyond that the toolbar shows "Selection too large. Choose a symbol").
- Context menu in the editor: "Explain this symbol", "Explain selection", "Show relations", "Find references in search".

**Explain tab:**
- Depth control (segmented; default from the learner profile) + Explain button (`⌘↵`).
- Streaming `ExplanationView` with sections Purpose (incl. *why it exists*), Walkthrough (numbered, line-referenced), Concepts (chips → concept popover with "Go to topic"), Related code (from facts, with `ConfidenceBadge`), Watch out for.
- **Learning controls** (panel footer): `Ask follow-up` (switches to Chat with context), `Regenerate`, `Copy`, `Find in learning path` (if concept → topic exists).
- Hovering a citation chip highlights the range in the editor. Clicking scrolls and selects it (opening the file in a new tab if needed).
- Sources (evidence used) collapsed list. `LimitedEvidenceBanner` when flagged.

**Chat tab:** project tutor thread with the current target/selection as a context chip (removable). Streaming answers with citations.
**Info tab (deterministic, no AI):** symbol facts: signature, annotations, modifiers, roles (e.g. Spring Service), routes, relations grouped by kind with confidence, implementations/subclasses.

**Editor decorations:** current target range (subtle primary bg), cited ranges (warning-subtle + left marker), masked secrets (`«masked»` token), diagnostics (info squiggle on lines with parse diagnostics, hover explains).

**States:** no file open → editor shows "Select a file from the explorer" + recent files. Sensitive file → lock notice "Content hidden: this file looks like it contains secrets (.env). It's excluded from AI processing." Binary/too large → notice. AI unavailable → Explain button disabled with reason + Info tab still works. Queue → "Waiting for model (another AI task is running)…". Stopped → partial explanation with "Stopped" label + [Continue generating] (regenerates).

**Responsive:** `lg`: explorer becomes a drawer. `md`: segmented `Files · Code · Explain`, and selecting "Explain" in the code view switches to the Explain segment automatically.

---

## S5a. Search (summary)
Split view: left = query bar (mode `Hybrid | Keyword | Semantic`, filters: language, path prefix, role, symbol kind), results list (path, lines, symbol, highlighted snippet, match type badge). Right = read-only preview (Monaco) of the selected result with "Open in Code". Banner when semantic indexing is incomplete ("Semantic index 64%: showing keyword results for unindexed files"). Keyboard: `↑/↓` results, `Enter` open preview, `⌘Enter` open in Code.

## S5b. Tutor (summary)
Reading-width thread, composer pinned at the bottom with a context chip selector (file/symbol/topic), and answers with `AiLabel`, citations, sources, and limited-evidence banners. Clear conversation (confirm). Same streaming/cancel behaviour as explanations.

---

## S6. Lesson
**Purpose:** a focused reading experience that teaches a concept through the learner's own code.

```
┌ Learning Paths › spring-petshop › Persistence › Transactions                           ┐
├──────────────────────────────────────────────────────────────┬─────────────────────────┤
│ Transactions                                     ✦ AI · qwen3:4b   ON THIS PAGE        │
│ ▮▮▯ Intermediate · ~15 min · ◐ In progress                    │ Objectives              │
│ ┌ YOU WILL BE ABLE TO ─────────────────────────────────────┐ │ Concept                 │
│ │ • Explain what @Transactional guarantees                 │ │ Analogy                 │
│ │ • Identify transaction boundaries in PetService          │ │ In your project         │
│ └──────────────────────────────────────────────────────────┘ │ Walkthrough             │
│ Before you start: ● Repositories  ◐ Relationships (review?)  │ Common mistakes         │
│                                                              │ Check yourself          │
│ ## The concept (beginner-friendly)                            │─────────────────────────│
│ A transaction groups database changes so they …              │ SOURCES (4)             │
│ ## Real-world analogy                                         │ PetService.java:31–40   │
│ Like a bank transfer: both steps happen or neither …         │ OwnerService.java:…     │
│ ## In your project                                           │─────────────────────────│
│ ┌ src/main/java/…/PetService.java  31–40    [Open in code] ┐ │ [ Ask tutor ]           │
│ │ 31  @Transactional                                       │ │ [ Regenerate lesson ]   │
│ │ 32  public Pet save(Pet pet) { …                         │ │                         │
│ └──────────────────────────────────────────────────────────┘ │                         │
│ ## Step-by-step walkthrough                                   │                         │
│ 1. Spring starts a transaction when save() is called [E…]    │                         │
│ ## Common mistakes                                            │                         │
│ • Calling a @Transactional method from the same class …      │                         │
│ ## Check yourself                                             │                         │
│ ▸ What happens if validate() throws?   [Reveal answer]       │                         │
├──────────────────────────────────────────────────────────────┴─────────────────────────┤
│ ← Relationships           [ Mark complete ]  [ Take quiz → ]            Queries →     │
└────────────────────────────────────────────────────────────────────────────────────────┘
```
| Part | Spec |
|---|---|
| Header | Title, difficulty, time, status, `AiLabel` (model, generated date) |
| Objectives | Bulleted list of the topic's learning objectives (display only, no self-ticking) |
| Prerequisites | Inline status chips. Incomplete → "Review first?" link (advisory) |
| Concept | Beginner-level explanation (depth follows the profile, switchable `Simpler / Deeper` → regenerate at another depth) |
| Real-world analogy | Short analogy, visually de-emphasised (secondary text, `quote` style) |
| In your project | `CodeExcerpt` blocks inserted verbatim from anchors, with path header and Open in code |
| Walkthrough | Numbered steps with citations |
| Common mistakes | Bullet list, each optionally citing project code where the risk applies |
| Check yourself | `KnowledgeCheck` items: reveal answer, not graded (quizzes are graded) |
| Right rail | On-page nav (scroll-spy), sources, Ask tutor (opens Chat with the topic context), Regenerate |
| Footer (sticky) | Previous / next topic in path order, Mark complete, Take quiz |

**States:** not generated → "Generating your lesson…" with section skeletons filling as the stream progresses, plus Cancel. Regeneration in progress → the existing lesson stays visible with a top banner "Generating a new version… [Cancel]". Regeneration failed → toast + banner with Retry, and the old lesson is kept. AI unavailable and no cached lesson → `FeatureUnavailable` with objectives + anchors still shown (deterministic).

---

## S7. Practice Lab
**Purpose:** check understanding with questions grounded in the project.

### S7 Practice home (project)
```
┌ Practice Lab · spring-petshop                                       ┐
│ [ Practice weak areas (3 concepts) ]  (S)                          │
│ TOPIC QUIZZES                     filter: [All modules ▾] [Status ▾]│
│ Module 2 · Persistence                                              │
│  Entities           ▮▯▯  Best: Strong (5 answers)    [Retake] [New] │
│  Relationships      ▮▮▯  Best: Developing            [Retake] [New] │
│  Transactions       ▮▮▯  Not attempted               [Start quiz]   │
│ RECENT ATTEMPTS                                                     │
│  Spring DI · 4/5 · 14:02 · 1 pending evaluation   [View results]    │
└─────────────────────────────────────────────────────────────────────┘
```
"Start quiz" → generation job (stages, cancel) → runner. Exercise types are shown on each quiz card (icons: MCQ, True/False, Code reading, Explain) with the question count and difficulty. **Coding exercises are not shown anywhere** (Phase 2, FR-101).

### S7a Quiz runner
```
┌ Transactions quiz · Question 3 of 5        ●●◐○○       [ Exit ]  ┐
│ CODE READING · ▮▮▯                                                │
│ What does save() return when validate(pet) throws?                │
│ ┌ PetService.java 31–40 ───────────────────────── [Open in code] ┐│
│ │ 31 @Transactional …                                            ││
│ └────────────────────────────────────────────────────────────────┘│
│ ( ) The saved pet                                                 │
│ (•) Nothing: the exception propagates and the transaction rolls…  │
│ ( ) null                                                          │
│ ( ) An empty Optional                                             │
│ [ 💡 Show hint ]                                                   │
│                                   [ ← Previous ]  [ Next → ]       │
│                         On the last question: [ Submit answers ]  │
└───────────────────────────────────────────────────────────────────┘
```
- One question per screen (focus), with a progress dots row (answered/unanswered, clickable). The `Review` step before submit lists unanswered questions.
- Explanation questions: textarea with a character counter (≤ 4 000) and the guidance "Explain in your own words. 2–5 sentences is enough."
- **Hint (FR-102):** reveals one hint. The button changes to "Hint shown". Use is recorded and shown in feedback.
- Answers autosave to session storage. Leaving prompts confirmation.

### S7b Attempt results
Summary header: score for objective questions (e.g. "3 of 4 correct") + AI-evaluated answers listed separately ("1 answer evaluated by qwen2.5:7b"). Per question, a `FeedbackPanel`: your answer, correct answer or rubric + model answer, feedback, misconception (if any), source evidence (`CitationChip`s), "Hint used" tag, and **[I disagree]** (dispute dialog with an optional reason; the item is then marked "Disputed: excluded from your progress"). Pending evaluations: "Waiting for AI evaluation" + [Evaluate now] when AI is available. Actions: **Retry this quiz** (same questions), **New questions**, **Back to lesson**, **Next topic**.

---

## S8. Learning Progress
**Purpose:** where you stand, honestly, and what to do next.

```
┌ Progress · spring-petshop                                     [⋯ Reset progress] ┐
├──────────────────────────────────┬───────────────────────────────────────────────┤
│ TOPIC PROGRESS                   │ RECOMMENDED                                   │
│ 9 of 24 topics completed         │ ▸ Review Transactions: needs review            │
│ ███████░░░░░░░░░                 │   based on 3 answers (2 incorrect)   [Go]     │
│ Foundations   5/5 ✓              │ ▸ Next: Queries (prerequisites done) [Go]     │
│ Persistence   3/7                │ ▸ Revisit Entities: completed 9 days [Go]     │
│ Web layer     1/6                │   ago, not reviewed since                     │
│ Security      0/6                ├───────────────────────────────────────────────┤
├──────────────────────────────────┤ ASSESSMENT HISTORY                            │
│ KNOWLEDGE ESTIMATE  ⓘ            │ 14:02 Spring DI      4/5 · 1 AI-evaluated     │
│ Strong                           │ Yesterday Entities   5/5                      │
│  Dependency injection · 6 answers│ …                              View all →     │
│  Entity mapping       · 5 answers├───────────────────────────────────────────────┤
│ Developing                       │ LEARNING HISTORY                              │
│  Repositories · 4 answers        │ Today                                         │
│ Needs review                     │ 14:02 Completed quiz Spring DI                │
│  Transactions · 3 answers        │ 13:40 Explained PetService.save               │
│ Not enough data                  │ 13:10 Opened lesson Relationships             │
│  Security filters                │ [Filter: all ▾]                Load more      │
└──────────────────────────────────┴───────────────────────────────────────────────┘
```
- **Knowledge estimate** (`MasteryBandBar` rows) grouped by band. Each row shows evidence count, and the details popover shows contributing answers (links), the latest evidence date, excluded disputed answers, and the estimate value labelled "approximate". An `ⓘ` explains: "Estimated from your quiz answers. AI-evaluated answers can be wrong. Treat this as a guide, not a grade."
- **Topic progress:** countable completion per module.
- **Assessment history:** attempts with objective score + AI-evaluated count, link to results.
- **Learning history:** grouped by day, filter by type, cursor "Load more".
- **Reset progress** (S): danger-zone menu item → typed confirmation dialog.
- No streaks, points, or badges.

---

## S9. AI Settings
**Purpose:** make local AI configurable, observable, and resource-conscious.

```
┌ Settings ──────────┬───────────────────────────────────────────────────────────────┐
│ AI & models  ◀     │ OLLAMA CONNECTION                                             │
│ Privacy & data     │ Endpoint [ http://localhost:11434        ] [Test connection]  │
│ Appearance         │ ● Connected · Ollama 0.x · 12 ms                    [ Save ]  │
│ About              ├───────────────────────────────────────────────────────────────┤
│                    │ INSTALLED MODELS                                  ↻ Refresh   │
│                    │ qwen3:4b      2.6 GB  4B  Q4_K_M  thinking   ● loaded (3.9GB) │
│                    │ qwen2.5:7b    4.7 GB  7B  Q4_K_M                              │
│                    │ gemma3:4b     3.3 GB  4B  Q4_K_M                              │
│                    │ llama3.2:3b   2.0 GB  3B  Q4_K_M                              │
│                    │ bge-m3        1.2 GB  embedding                               │
│                    ├───────────────────────────────────────────────────────────────┤
│                    │ MODEL ROUTING                                                 │
│                    │ Task               Model            Status                    │
│                    │ Tutor chat         [qwen3:4b    ▾]  ✓ 1.8 s first token       │
│                    │ Explanations       [qwen3:4b    ▾]  ✓                         │
│                    │ Lessons & paths    [qwen3:4b    ▾]  ✓                         │
│                    │ Quiz generation    [qwen3:4b    ▾]  ✓                         │
│                    │ Answer evaluation  [qwen2.5:7b  ▾]  ✓                         │
│                    │ Quick tasks        [llama3.2:3b ▾]  ✓                         │
│                    │ Embeddings         [bge-m3      ▾]  ✓ 1024 dims               │
│                    │ Fallback model     [llama3.2:3b ▾]          [ Reset defaults ]│
│                    ├───────────────────────────────────────────────────────────────┤
│                    │ HEALTH CHECK                         [ Run health check ]     │
│                    │ Last run 2 min ago · PASS · probes run one model at a time    │
│                    ├───────────────────────────────────────────────────────────────┤
│                    │ RESOURCES                                                     │
│                    │ Memory mode (•) Balanced  ( ) Low memory  ( ) Performance     │
│                    │   Balanced keeps one chat model + embeddings loaded.          │
│                    │ Keep models loaded for [5 min ▾] · Concurrent generations [1] │
│                    │ Context window per task (advanced ▸)                          │
│                    │ LOADED NOW  qwen3:4b 3.9 GB · expires 4 min  [Unload]         │
└────────────────────┴───────────────────────────────────────────────────────────────┘
```
| Section | Behaviour |
|---|---|
| Connection | Edit URL → Test (no save) → Save. Non-loopback host → confirmation dialog "Your code will be sent to {host}" + persistent warning after saving |
| Installed models | From `/ai/models`: size, parameters, quantisation, capabilities, loaded state. Empty → `ollama pull` commands for defaults (`CopyCommand`) |
| Routing | Select per task, listing only compatible installed models (embedding models only for Embeddings). Missing assigned model → row warning + pull command. Changing Embeddings → `REINDEX_REQUIRED` dialog explaining re-indexing and that the old index remains usable until done |
| Health check | Runs sequentially with a per-row spinner. Results with latency and hints. Shows an "unloads probed models afterwards" note |
| Resources | Memory mode (explained), keep-alive, concurrency (1–4, warning above 1 on 16 GB), advanced per-task context sizes and the thinking toggle (only for capable models) |
| Loaded models (S) | `/ai/models/loaded` with Unload |
| Save model | Each section saves independently with inline success ("Saved") and validation errors from 422 responses mapped to fields |

### S9a Privacy & data (summary)
Statements (FR-140): where data is stored (data dir path with "Reveal in Finder" copy-path), database location, "No telemetry", list of network destinations and when they're used, secret handling explanation (best-effort detection), disk encryption recommendation, clear caches (analysis/embedding caches) with confirmation, per-project data size.

---

## S10. Empty, loading, and error states catalogue

Every state uses `EmptyState` / `ErrorState` / skeleton components (DESIGN_SYSTEM §3.2) with: icon, title, one-sentence explanation, a primary action, and an optional secondary link/details.

| # | Situation | Where | Title / message | Primary action | Secondary |
|---|---|---|---|---|---|
| E1 | **No projects** | Dashboard, My Projects, learning indexes | "Import your first project" · "CodeMentor turns a Java, JavaScript or TypeScript project into lessons and explanations, locally." | Upload ZIP | Import from GitHub · How it works |
| E2 | **Project importing** | Import, Overview, project nav | Stage stepper "Extracting files… 1,204 of 3,310" | Cancel import | "You can keep using CodeMentor meanwhile" |
| E3 | **Project analysis running** | Overview panels, Learn, Search | Skeletons + "Analyzing source files (59%)" in header | — | Explore files (available once extracted) |
| E4 | **Indexing (semantic not ready)** | Search, Deep Dive | Info banner "Semantic search is 64% ready. Keyword results are shown for the rest." | — | View progress |
| E5 | **Ollama unavailable** | AI status pill, AI features, Settings | "Ollama isn't running" · "AI explanations and lessons need Ollama. Everything else still works." | How to start Ollama (copy `ollama serve`) | Retry · Open AI settings |
| E6 | **Model missing** | Routing row, AI actions | "qwen3:4b isn't installed" · "Install it or choose another model for this task." | Copy `ollama pull qwen3:4b` | Choose model |
| E7 | **Model loading (cold start)** | Streaming panels | "Loading qwen3:4b into memory… this can take up to 30 s the first time" | Cancel | — |
| E8 | **Waiting for model (queue)** | Streaming panels, jobs | "Another AI task is running. Yours starts next." | Cancel | — |
| E9 | **Lesson generating** | Lesson | Section skeletons filling with streamed content | Cancel | — |
| E10 | **Learning path generating** | Learn | Stages: Finding concepts → Writing the path → Checking references | Cancel | — |
| E11 | **Search empty** | Search | "No matches for “payment gateway”" · "Try keyword mode, fewer filters, or different words." | Clear filters | Switch to keyword |
| E12 | **Search failed** | Search | "Search failed" · reason (e.g. index unavailable) | Retry | Details (correlation ID) |
| E13 | **Quiz generation failed** | Practice | "Couldn't create a reliable quiz" · "The model produced only 2 valid questions. Try again or choose another model for quiz generation." | Try again | Open AI settings |
| E14 | **Invalid repository** (bad URL / not found / private / not a ZIP / unsafe archive / too large) | Import | Specific per code (S2 table), e.g. "Repository not found or private" · "Only public repositories can be imported. Check the URL or upload a ZIP." | Fix input / choose another file | Learn about limits |
| E15 | **Project processing failure** | Import, Overview, My Projects | "Import failed during Analyze" · reason + hint | Retry | Delete project · Details |
| E16 | **Partial project** (indexing failed) | Overview, Search | Warning "Analysis complete. Semantic search unavailable until indexing finishes." | Resume indexing | — |
| E17 | **Generation failed / timed out** | Deep Dive, Lesson, Tutor | "The model took too long to respond" / "The model's answer couldn't be verified" | Try again | Use a smaller selection · AI settings |
| E18 | **Limited evidence** | Deep Dive, Tutor | Banner (not an error) | — | Search the project |
| E19 | **Sensitive file** | Code viewer, Deep Dive | "Content hidden: possible secrets detected" | — | Why? (Privacy page) |
| E20 | **No learning path yet** | Learn, Lessons, Practice, Progress | "No learning path yet" · "Answer three quick questions and CodeMentor builds a path from this project." | Start onboarding | — |
| E21 | **No quiz attempts yet** | Practice, Progress | "No practice yet" | Start a quiz for the next topic | — |
| E22 | **Not enough data (mastery)** | Progress | "Answer a few quiz questions to see estimates" | Go to Practice Lab | — |
| E23 | **Backend unreachable** | Global banner, any query | "Can't reach the CodeMentor backend" · how to start it · auto-retry countdown | Retry now | — |
| E24 | **Pending evaluation** | Attempt results | "Waiting for AI evaluation" | Evaluate now (when AI ready) | — |
| E25 | **Archived path (read-only)** | Learn | Info banner "You're viewing an archived path" | Go to active path | — |
| E26 | **404 project/topic** | Any project route | "This project doesn't exist anymore" | Go to My Projects | — |

**Loading patterns:** skeletons for content regions (matching layout). Spinners only inside buttons and small status icons. Progress bars for measurable work. Indeterminate bars + elapsed time for unmeasurable work. Never a full-screen blocking spinner.

---

## 2. Implementation checklist

Use per screen when implementing (each line ticks only when verified by tests or the manual check named in TESTING_STRATEGY).

### 2.1 Foundation (M1, after this spec is approved)
- [ ] Tokens in `globals.css` (dark default + light), Tailwind mapping, radii, type scale, fonts self-hosted
- [ ] Automated contrast test for token pairs + syntax colours (DESIGN_SYSTEM §2.1)
- [ ] shadcn primitives installed and themed. Button/Input/Badge variants per DESIGN_SYSTEM §3.1
- [ ] App shell: sidebar (expanded / rail / drawer), top bar, breadcrumbs, theme toggle without flash, skip link, focus management on route change
- [ ] Common components: `EmptyState`, `ErrorState`, skeletons, `StatusBadge`, `ConfirmDialog`, `CopyCommand`, `JobProgress` (static states), `AiLabel`
- [ ] Dev-only component gallery (`/__gallery`) with every component state in both themes. Playwright screenshot + axe checks
- [ ] Command palette shell, keyboard shortcut sheet

### 2.2 Per-screen checklist
| Screen | Layout | All states (S10) | Keyboard | a11y (axe + labels) | Responsive (1280/1024/768) | Real API (no mocks) | Tests |
|---|---|---|---|---|---|---|---|
| S0 Shell | ☐ | ☐ E23 | ☐ | ☐ | ☐ | ☐ | ☐ |
| S1 Dashboard | ☑ (installation facts and privacy share one card below the five regions) | ☑ E1, E5, E20 | ☑ | ☑ | ☑ | ☑ (`GET /dashboard`, AssessmentIT) | ☑ |
| S1a My Projects | ☐ | ☐ E1, E2, E15 | ☐ | ☐ | ☐ | ☐ | ☐ |
| S2 Import | ☐ | ☐ E2, E14, E15, E16 | ☐ | ☐ | ☐ | ☐ | ☐ |
| S3 Overview | ☑ (learning + AI summary panels arrive with P5/P6) | ☑ E3, E16, E26 (+ E2 stepper); E5 applies to the AI summary (P6) | ☑ | ☑ | ☑ | ☑ (live e2e) | ☑ |
| S4 Learning Map | ☑ | ☑ E10, E20 (onboarding), E25 | ☑ | ☑ | ☑ | ☑ | ☑ |
| S5 Code Deep Dive | ☑ | ☑ E4–E8, E17–E19 (E19 queue = “Waiting for model”) | ☑ | ☑ | ☑ | ☑ | ☑ |
| S5a Search | ☑ (preview is a plain viewer until Monaco, P6-10) | ☑ E4, E11, E12 (+ E16, E26, not-ready) | ☑ | ☑ | ☑ | ☑ (live e2e) | ☑ |
| S5b Tutor | ☑ | ☑ E5, E8, E17, E18 | ☑ | ☑ | ☑ | ☑ | ☑ |
| S6 Lesson | ☑ | ☑ E9, E17 | ☑ | ☑ | ☑ | ☑ | ☑ |
| S7/S7a/S7b Practice | ☑ (weak-areas section appears when a concept needs review or is developing, P9-08) | ☑ E13, E20, E21, E24 | ☑ | ☑ | ☑ | ☑ (live e2e with P8-17) | ☑ |
| S8 Progress | ☑ (details popover links to the topic; contributing answers aren't listed individually) | ☑ E20–E22 | ☑ | ☑ | ☑ | ☑ (progress APIs, AssessmentIT) | ☑ |
| S9/S9a Settings | ☐ | ☐ E5, E6 | ☐ | ☐ | ☐ | ☐ | ☐ |

### 2.3 Cross-cutting checks (each milestone)
- [ ] No placeholder buttons or mock data in product routes (MVP_SCOPE §1.4)
- [ ] Every AI block has `AiLabel` + sources. No invalid citations rendered
- [ ] Mastery shown only as bands with evidence counts
- [ ] Destructive actions confirmed (typed name for project delete/reset)
- [ ] `prefers-reduced-motion` and both themes verified
- [ ] 1280×720 layouts verified in Playwright screenshots
