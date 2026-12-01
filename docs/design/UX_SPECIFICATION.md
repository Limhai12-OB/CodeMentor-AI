# CodeMentor AI — UX Specification

Version 1.0 (for owner review) · 2026-11-29 · Companions: [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) · [SCREEN_SPECIFICATION.md](SCREEN_SPECIFICATION.md) · [INTERACTION_SPECIFICATION.md](INTERACTION_SPECIFICATION.md) · Personas: [USER_PERSONAS.md](../product/USER_PERSONAS.md)

## 1. Experience goals

| Goal | Persona emphasis | Design response |
|---|---|---|
| **Orient in minutes**: "what is this project?" | B (junior dev), A | Overview is the landing page of every project. Facts first, narrative second |
| **Understand any piece of code on demand** | C (AI-assisted), A | Code Deep Dive is one click from anywhere (citations, search, anchors, map) |
| **Know what to learn next** | A (student) | Learning Map with a single "Recommended next" topic. Dashboard "Continue learning" |
| **Trust what you read** | All | Citations, sources, confidence, AI labels, limited-evidence banners. Bands, not fake-precise scores |
| **Stay in flow while waiting for local AI** | All | Streaming, queue visibility, cancel, and other work stays usable during generation |
| **Feel like a developer tool** | All | IDE-like workspace, keyboard shortcuts, command palette, dense calm UI |

Anti-goals (per the design brief): LMS look, badges/streaks/points, chat-first home screen, decorative widgets, heavy gradients and animation.

## 2. Information architecture

```mermaid
flowchart TB
    root[CodeMentor AI]
    root --> dash[Dashboard /]
    root --> projects[My Projects /projects]
    projects --> import[Import /projects/import]
    projects --> proj[Project /projects/:id]
    proj --> ov[Overview]
    proj --> code[Code Deep Dive]
    proj --> search[Search]
    proj --> tutor[Tutor]
    proj --> map[Learning Map]
    map --> lesson[Lesson /learn/topics/:topicId]
    proj --> lessons[Lessons list]
    proj --> practice[Practice Lab]
    practice --> quiz[Quiz]
    quiz --> results[Attempt results]
    proj --> progress[Progress]
    root --> lp[Learning Paths /learning-paths]
    root --> ls[Lessons /lessons]
    root --> pl[Practice Lab /practice]
    root --> pg[Progress /progress]
    lp -.->|opens project's| map
    ls -.->|opens| lesson
    pl -.->|opens project's| practice
    pg -.->|opens project's| progress
    root --> settings[Settings]
    settings --> sai[AI & models /settings/ai]
    settings --> spriv[Privacy & data /settings/privacy]
    settings --> sapp[Appearance /settings/appearance]
    settings --> sabout[About /settings/about]
```

### 2.1 Two navigation scopes
Learning always happens **inside a project**, but the brief asks for global sections. The model:

- **Global sections** (Dashboard, My Projects, Learning Paths, Lessons, Practice Lab, Progress, Settings) are always in the sidebar. The four learning sections are **cross-project indexes** that open into the corresponding project-scoped page. **[Proposal: FR-157 — declined at G9, 2026-12-01. The sidebar keeps Dashboard, My Projects and Settings; learning lives in each project's tabs.]**
- **Active project** = the project the user last opened (persisted locally, also visible in the URL of project pages). When there's an active project, the sidebar shows a **Project section** under the switcher: Overview · Code · Search · Tutor.
- Clicking **Learning Paths / Lessons / Practice Lab / Progress**:
  - with exactly one project, or an active project: opens the global index with the active project's card expanded first (one click to its page). A keyboard shortcut goes straight to the active project's page (`G L`, `G E`, `G P`, `G R`; see INTERACTION §2.3),
  - with no projects: shows the section's empty state, which points to Import.

### 2.2 Route map (supersedes FRONTEND_ARCHITECTURE §2 where different)

| Route | Screen | Sidebar highlight |
|---|---|---|
| `/` | Dashboard (S1) | Dashboard |
| `/projects` | My Projects list | My Projects |
| `/projects/import` | Project Import (S2) | My Projects |
| `/projects/[id]/overview` | Project Overview (S3) | Project › Overview |
| `/projects/[id]/code` | Code Deep Dive (S5) | Project › Code |
| `/projects/[id]/search` | Search | Project › Search |
| `/projects/[id]/tutor` | Tutor chat | Project › Tutor |
| `/learning-paths` | Learning Paths index (all projects) | Learning Paths |
| `/projects/[id]/learn` | Learning Map (S4) / onboarding | Learning Paths |
| `/projects/[id]/learn/topics/[topicId]` | Lesson (S6) | Lessons |
| `/lessons` | Lessons index (continue reading, all projects) | Lessons |
| `/projects/[id]/lessons` | Lessons list for a project | Lessons |
| `/practice` | Practice Lab index (all projects) | Practice Lab |
| `/projects/[id]/practice` | Practice Lab (S7) | Practice Lab |
| `/projects/[id]/practice/quizzes/[quizId]` | Quiz runner | Practice Lab |
| `/projects/[id]/practice/attempts/[attemptId]` | Attempt results | Practice Lab |
| `/progress` | Progress index (all projects) | Progress |
| `/projects/[id]/progress` | Learning Progress (S8) | Progress |
| `/settings/ai` | AI Settings (S9) | Settings |
| `/settings/privacy`, `/settings/appearance`, `/settings/about` | Settings sub-pages | Settings |

## 3. Navigation model

### 3.1 Sidebar anatomy (expanded, 240 px)
```
┌──────────────────────────────┐
│ ◆ CodeMentor          [«]    │  logo + collapse
├──────────────────────────────┤
│ ▦  Dashboard                 │
│ ⎇  My Projects               │
│ ⤳  Learning Paths            │
│ 📖 Lessons                    │
│ ⚗  Practice Lab              │
│ ▮▮ Progress                  │
├──────────────────────────────┤
│ PROJECT                      │  overline label
│ [spring-petshop      ▾]  ●   │  switcher + status dot
│   ⌂  Overview                │
│   </> Code                   │
│   ⌕  Search                  │
│   ☰  Tutor                   │
├──────────────────────────────┤
│ (spacer)                     │
│ ⚙  Settings                  │
│ ● AI ready · qwen3:4b        │  compact AI status (mirrors top bar)
└──────────────────────────────┘
```
- Active item: `primary-subtle` background + primary text + 2 px left indicator. Icons 20 px.
- Items that need a READY project (Search, Tutor, and the learning sections for that project) show a muted state + tooltip ("Available after analysis finishes") while processing. They're never hidden, so the layout doesn't jump.
- Collapsed rail (56 px): icons only, tooltips on hover/focus, and the project switcher becomes a square avatar with the project's initials.

### 3.2 Top bar (48 px)
`[☰ mobile] Breadcrumbs (Project › Code › PetService.java)` … `⌘K Search or jump to…` · `Jobs ◔ 1` · `AI ● Ready` · `☾/☀`.

### 3.3 Wayfinding rules
- Breadcrumbs on every page below the top level. The last crumb isn't a link.
- Page title = the `<title>` ("Overview · spring-petshop · CodeMentor").
- Back/forward always works (selection and filters live in the URL).
- Every citation, anchor, search result, and graph node is a link into Code Deep Dive at the exact range. A "Back to lesson" pill appears in Code Deep Dive when you arrived from a lesson or quiz (return path).

## 4. Core user flows

### 4.1 First run → first insight
```mermaid
flowchart LR
    A[Open app] --> B{Projects exist?}
    B -- no --> C[Dashboard empty state<br/>Import your first project<br/>+ AI status check]
    C --> D{AI ready?}
    D -- no --> E[Inline setup card:<br/>start Ollama / pull models<br/>link to AI Settings]
    D -- yes --> F[Import: ZIP or GitHub]
    E --> F
    F --> G[Processing view<br/>stages + privacy note]
    G --> H[Overview renders as soon as<br/>analysis completes; indexing continues]
    H --> I[CTA: Start learning → onboarding<br/>or Explore code]
```
AI isn't required to import and explore. The flow never blocks on Ollama except for AI features (PRD FR-141).

### 4.2 Understand a piece of code
`Overview / Search / Lesson citation` → **Code Deep Dive** with the file open and the range highlighted → select a symbol (outline, code lens, or click) or lines → **Explain** (depth preset) → stream → follow citations / open related symbols / ask a follow-up in Chat → optionally "Find in learning path" (concept → topic).

### 4.3 Learn a topic
`Dashboard: Continue learning` or `Learning Map: Recommended next` → **Lesson** (objectives, prerequisites check, explanation, code from your project, analogy, mistakes, knowledge checks) → **Mark complete** or **Take quiz** → **Results** (feedback, evidence) → back to the map, where the next topic is highlighted.

### 4.4 Practice & review
`Practice Lab` → pick a topic quiz (or weak-areas practice) → answer (hints optional) → submit → feedback per question → dispute if needed → retry same quiz / new questions → Progress updates bands with evidence counts.

### 4.5 Configure AI
`AI status pill → popover → "Open AI settings"` → connection test → model discovery (installed list) → routing per task → health check → fix hints (`ollama pull …` copy) → resource mode.

## 5. Screen archetypes

| Archetype | Structure | Screens |
|---|---|---|
| **Index** | Page header (title, description, primary action) → filter/sort row → list or table (cards only when there's real visual content) | My Projects, Learning Paths / Lessons / Practice / Progress indexes |
| **Overview** | Header with status → 12-column grid of panels (max ~6 panels above the fold at 1280×720) | Dashboard, Project Overview, Progress |
| **Workspace** | Full-bleed resizable panes, toolbars, minimal chrome, no page header (breadcrumb in top bar) | Code Deep Dive, Search (results + preview split) |
| **Reading** | Centred 760 px column, right rail for on-page navigation and sources, sticky lesson footer navigation | Lesson, Attempt results |
| **Form/settings** | Left sub-nav, sections with headings and descriptions, inline validation, explicit Save per section | AI Settings, Privacy, Appearance |
| **Runner** | Focused single-task layout, progress indicator, sticky actions | Quiz runner, Import processing |

## 6. Honest presentation of AI and learning data
- **AI labelling:** every AI-generated block has `AiLabel` (model name, fallback flag) and a sources footer. Deterministic facts (technologies, structure, relations) carry no AI label. They show evidence links instead. This contrast teaches users what to verify.
- **Mastery is a band, not a grade.** Concepts show `Needs review` / `Developing` / `Strong` / `Not enough data`, plus "based on N answers" and the date of the latest evidence. The numeric score appears only in a details popover, rounded to one decimal place and labelled "estimate". Free-text grades are labelled "AI-evaluated". Disputed answers are visibly excluded.
- **Progress percentages** are only for countable facts (topics completed / total). They're never used for "knowledge".
- **Relations** show confidence. "Inferred" and "Ambiguous" are visually weaker (DESIGN_SYSTEM §2.1).
- **Limited evidence** is a visible banner, never a footnote.
- **Fallback models** are disclosed ("Generated with llama3.2:3b because qwen3:4b isn't installed").
- **Data locality:** the Import screen and Privacy page state plainly where code goes. A non-loopback Ollama URL produces a persistent top-bar warning.

## 7. Content hierarchy per screen (priority order)
1. **Dashboard:** continue where I left off → what to do next → status of my projects → AI readiness → recent activity.
2. **Overview:** what the project is (stack, structure) → where to start (entry points, modules) → learning progress + start learning → analysis/index status → AI narrative.
3. **Code Deep Dive:** the code → the explanation → evidence/relations → learning connections.
4. **Lesson:** objectives → content → code from the project → checks → next step.
5. **Progress:** what's done → where I'm weak (with evidence) → what to do next → history.

## 8. Responsive strategy

| Breakpoint | Sidebar | Workspace (Code Deep Dive) | Reading | Overview grids |
|---|---|---|---|---|
| ≥ 1440 (`2xl`) | Expanded 240 | Tree 260 · Editor flex · Deep Dive 420 (all resizable) | 760 column + 240 rail | 3 columns |
| 1280–1439 (`xl`, **design target 1280×720**) | Expanded (user can collapse) | Tree 240 (collapsible) · Editor flex · Deep Dive 380 | 760 + rail | 3 columns, dense |
| 1024–1279 (`lg`) | Collapsed rail 56 by default | Tree as overlay drawer (toggle `⌘B`) · Editor · Deep Dive 360 | 720, rail moves to top "On this page" menu | 2 columns |
| 768–1023 (`md`, tablet) | Hidden. Hamburger → drawer | Single pane + segmented control `Files · Code · Explain` | Full width, 24 px gutters | 1–2 columns |
| < 768 | Drawer | Single pane, notice "Best on a larger screen", still functional | Full width, 16 px gutters | 1 column |

Rules: no horizontal page scrolling at ≥ 768 px (code scrolls inside Monaco). Panel sizes persist per breakpoint class. At 1280×720, the Code Deep Dive must show ≥ 30 lines of code and a readable explanation side by side without scrolling the page.

## 9. Accessibility requirements (WCAG 2.1 AA)

| Area | Requirement |
|---|---|
| Contrast | Tokens verified (DESIGN_SYSTEM §2.1). Text ≥ 4.5:1, UI boundaries & focus ≥ 3:1. Automated test guards tokens |
| Keyboard | All functionality operable by keyboard. Logical tab order following visual order. No keyboard traps (Monaco: `Esc` then `Tab` leaves the editor, announced via its built-in accessibility help, plus a visible "Press Esc to leave the editor" hint on first focus) |
| Focus | 2 px `focus-ring` + 2 px offset on all interactive elements (`:focus-visible`). Focus moves to the dialog on open and returns to the trigger on close. On route change, focus moves to the page `h1` |
| Skip links | "Skip to main content" and, in the workspace, "Skip to code" / "Skip to explanation" |
| Landmarks & headings | `nav` (sidebar), `header` (top bar), `main`, `aside` (Deep Dive, lesson rail). One `h1` per page. Headings nested correctly |
| Tree | WAI-ARIA tree pattern (`role=tree/treeitem`, `aria-expanded`, arrow keys, type-ahead, Home/End) |
| Forms | Visible labels (not placeholders), `aria-describedby` for help and errors, errors announced (`aria-live=assertive` for submit errors), error summary at the top of long forms with links to fields, required fields marked in text |
| Live regions | Job progress (polite, throttled to stage changes and every 25%), streaming status ("Generating explanation…", "Explanation complete"; the streamed text itself isn't announced token by token), quiz grading results, toasts |
| Status | Never colour alone: icon + text (DESIGN_SYSTEM §2.1) |
| Motion | `prefers-reduced-motion` honoured |
| Zoom/reflow | Usable at 200% zoom on 1280 px (reflows to the `lg` layout). Text spacing overrides don't break layouts |
| Readability | Prose 16 px / 1.6. Code 13 px / 20 px with a user setting up to 16 px. Max 72ch lines |
| Screen readers | Citation chips read as "Source: PetService.java lines 25 to 30, link". Confidence badges read the full word. AI label reads "AI-generated by qwen3:4b" |
| Testing | jest-axe per component, axe in Playwright per page, manual VoiceOver pass on core flows at M10 (TESTING_STRATEGY §9) |

## 10. Performance perception
- Skeletons that match final layouts (no layout shift). Show cached data immediately and refresh in the background (TanStack Query `staleWhileRevalidate`).
- Streaming text starts as soon as the first token arrives. Before that, show queue/load stage ("Loading qwen3:4b into memory…" when Ollama reports a load).
- Long jobs show ETA only once throughput is stable (after ~10% of work), otherwise elapsed time.
- Monaco and React Flow lazy-load with skeletons sized to their panes.
