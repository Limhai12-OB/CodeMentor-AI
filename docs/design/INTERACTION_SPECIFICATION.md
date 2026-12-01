# CodeMentor AI — Interaction Specification

Version 1.0 (for owner review) · 2026-11-29 · Companions: [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) · [UX_SPECIFICATION.md](UX_SPECIFICATION.md) · [SCREEN_SPECIFICATION.md](SCREEN_SPECIFICATION.md) · Technical behaviour per [FRONTEND_ARCHITECTURE.md](../architecture/FRONTEND_ARCHITECTURE.md) and [AI_ARCHITECTURE.md](../architecture/AI_ARCHITECTURE.md) §12–13

## 1. Interaction principles
1. **Direct manipulation, reversible by default.** Selecting, opening, and navigating never destroy anything. Destructive actions are rare, explicit, and confirmed.
2. **Immediate acknowledgement (< 100 ms)** for every input: pressed state, optimistic selection, or a pending indicator.
3. **Never block the whole app.** Long work runs in the background with visible progress, and other screens stay usable.
4. **One focus of attention.** At most one modal at a time. Streaming happens in place, without stealing focus.
5. **URL is state.** Anything a user might want to return to or share (file, range, query, filters, tab) is in the URL.

## 2. Navigation behaviour

### 2.1 Sidebar & routing
| Interaction | Behaviour |
|---|---|
| Click sidebar item | Client-side navigation. Active state updates immediately. Focus moves to the page `h1` after render. Scroll resets to top (except returning via Back, which restores scroll) |
| Sidebar collapse `«` / `⌘\` | Toggles expanded ↔ rail (200 ms width transition, instant with reduced motion). Persisted |
| Project switcher | Combobox (type to filter). Selecting a project switches context and navigates to the **same section** in the new project if it exists (e.g. Code → Code), else Overview |
| Disabled item (project processing) | Not focusable as a link. Exposed as `aria-disabled` with a tooltip and screen-reader text explaining why ("Available after analysis finishes") |
| Mobile drawer | Hamburger opens a drawer over content with a backdrop. `Esc`, backdrop click, or navigation closes it. Focus trapped while open |
| Breadcrumb click | Navigates up. Last crumb is plain text |
| Browser back/forward | Restores route, workspace selection (file, range, tab), filters, and scroll |

### 2.2 Return paths
When navigating from a lesson, quiz result, or search to Code Deep Dive, a **"← Back to {Lesson title}"** pill appears in the editor toolbar for the session. It returns to the exact scroll position.

### 2.3 Keyboard shortcuts
Shown in the `?` sheet and in tooltips. Never override browser/OS-critical shortcuts. Disabled while typing in inputs (except `Esc`, `⌘K`, `⌘↵`).

| Shortcut | Action | Scope |
|---|---|---|
| `⌘K` / `Ctrl K` | Command palette | Global |
| `/` | Focus page search (Search screen, tree filter in workspace) | Global |
| `?` | Keyboard shortcut sheet | Global |
| `G` then `D` / `P` / `L` / `E` / `R` / `S` | Go to Dashboard / Projects / Learning map / Lessons / Progress / Settings (active project where relevant) | Global |
| `G` then `O` / `C` | Go to project Overview / Code | Project |
| `⌘B` | Toggle explorer pane | Code |
| `⌘J` | Toggle Deep Dive panel | Code |
| `⌘P` | Go to file (palette pre-filtered to files) | Code |
| `⌘⇧O` | Go to symbol in file | Code |
| `⌘↵` | Explain current target / submit current form (chat message, quiz answer step) | Code, Chat, Quiz |
| `Esc` | Stop streaming (when panel focused) · close popover/dialog/drawer · leave editor focus | Contextual |
| `Alt ↑/↓` | Previous/next citation in the current explanation (selects range in editor) | Code |
| `[` / `]` | Previous / next topic | Lesson, Map |
| `1`–`4` | Choose option A–D | Quiz (MCQ) |
| `N` / `P` | Next / previous question | Quiz |

(On Windows/Linux, `⌘` = `Ctrl`.)

## 3. Search

### 3.1 Command palette (global, ⌘K)
- Opens centred (max 640 px). Input focused. Recent items shown when empty.
- Groups: *Go to* · *Files* (fuzzy on paths, active project) · *Symbols* (server search, debounced 150 ms) · *Search "{query}" in project* (opens S5a) · *Actions*.
- `↑/↓` navigate, `Enter` open, `⌘Enter` open in background tab (where applicable), `Esc` closes and returns focus.
- Matches highlighted. Results update within 100 ms locally (files) and stream in for symbols.

### 3.2 Project search (S5a)
- Query submits on `Enter` (not on every keystroke, since semantic search needs a query embedding). Keyword mode can search-as-you-type (debounced 250 ms).
- Mode switch (`Hybrid | Keyword | Semantic`) re-runs the query. Filters apply immediately, and URL params update.
- Result selection with `↑/↓` updates the preview pane (debounced 100 ms). `Enter` focuses the preview. `⌘Enter` opens in Code Deep Dive at the range.
- Pagination: "Load more results" button (no infinite scroll, so position stays predictable).
- While loading, the previous results stay visible (dimmed) with a progress bar at the top of the list.

## 4. File selection & code interaction (Code Deep Dive)

| Interaction | Behaviour |
|---|---|
| Tree: click file | Opens in the editor (preview tab, italic title, replaced by the next preview, like common editors). Double-click or edit-free interaction for 2 s+ pins the tab. Deep Dive target = file |
| Tree: keyboard | `↑/↓` move, `→` expand / first child, `←` collapse / parent, `Enter` open, `Space` toggle folder, type-ahead jumps by name, `Home/End` |
| Tree: filter | Filters by path substring, auto-expands matching folders, highlights matches. `Esc` clears |
| Tree: lazy folders | Expanding an unloaded folder shows an inline spinner row. Errors show an inline retry row |
| Tree: sensitive/ignored files | Openable (to see the notice/metadata). Badge tooltips explain |
| Editor tabs | Max 10 open (LRU closes the oldest unpinned). Middle-click / `⌘W` closes. Tabs reorderable by drag |
| Outline / breadcrumb symbol click | Scrolls to the symbol, selects its declaration line, sets Deep Dive target = symbol |
| Code lens `✦ Explain` | Sets target = symbol **and** starts the explanation immediately |
| Line selection | Floating mini-toolbar appears 150 ms after selection settles, near the selection end: *Explain selection*, *Ask about this*, *Copy reference* (`path:start-end`). Disappears on deselect or `Esc` |
| Go to definition (S) | `⌘`-click / `F12` on an identifier → navigates if resolved. Otherwise a brief tooltip "Definition not found in this project" (no error dialog) |
| Citation hover/click | Hover chip → editor highlights the range (if the file is open) or shows a code preview popover. Click → opens/scrolls, selects the range, flashes the left marker once (none with reduced motion) |
| Panel resize | Drag handles (keyboard: focus handle, `←/→` by 16 px, `Shift` by 64 px). Double-click handle resets the default. Persisted |

**Target changes during streaming:** changing the selection doesn't cancel the current explanation. The target header shows the *new* target with the button "Explain this instead", and the running explanation keeps its own header until replaced.

## 5. Lesson selection & topic completion

### 5.1 Learning Map
| Interaction | Behaviour |
|---|---|
| Click/focus topic node | Selects the topic and shows the details panel (no navigation). Prerequisites highlight, unrelated topics dim to 50% |
| `Enter` on a selected topic / "Start lesson" | Opens the lesson |
| Keyboard | `Tab` enters the map. `←/→` move along the lane, `↑/↓` move between lanes (nearest position), `Enter` opens details' primary action, `Esc` clears the selection |
| Lane header | Toggles collapse. Progress label always visible |
| Recommended next | Banner button "Start" opens that lesson. The node shows ★ and "Recommended" text |
| Map/List toggle | Preserves the selected topic |

### 5.2 Topic status changes
| Action | Result | Feedback |
|---|---|---|
| Open a lesson for the first time | Status → In progress (automatic) | Status chip updates. No toast |
| **Mark complete** (lesson footer or details panel) | Status → Completed (`source: MANUAL`) | Chip animates to ✓ (no animation with reduced motion). Toast "Marked complete · Undo" (5 s). The next topic is highlighted |
| Pass the topic quiz ≥ 70% | Status → Completed (`AUTO`) | Shown on the results page: "Topic completed" |
| **Skip** (details panel menu) | Status → Skipped. Excluded from progress percentages | Toast with Undo |
| Reset status (menu) | → Not started | Toast with Undo |

**Undo** restores the previous status by calling `PUT /topics/{id}/progress` with the old value. Undo is offered only for status changes, never for deletes (those use confirmation instead).

## 6. Quiz submission
```mermaid
stateDiagram-v2
    [*] --> Generating: Start quiz
    Generating --> Answering: questions ready
    Generating --> GenFailed: < 3 valid questions
    GenFailed --> Generating: Try again
    Answering --> Review: last question → Review
    Review --> Answering: edit an answer
    Review --> Submitting: Submit answers (confirm if unanswered)
    Submitting --> Results: all objective
    Submitting --> Evaluating: has explanation answers
    Evaluating --> Results: graded
    Evaluating --> ResultsPending: AI unavailable/timeout
    ResultsPending --> Evaluating: Evaluate now
    Results --> Answering: Retry same quiz
    Results --> Generating: New questions
```
- **Answering:** selections save instantly to session storage. Progress dots update. Changing an answer is allowed until submit.
- **Hint (FR-102):** "Show hint" → inline reveal (no modal). Button becomes "Hint shown" (disabled). Hint use is saved with the answer.
- **Review step:** lists all questions with answered/unanswered state. Submitting with unanswered questions asks "2 questions are unanswered. Submit anyway?" (AlertDialog).
- **Submitting:** the submit button shows a spinner and is disabled (no double submit). Objective results appear immediately. Explanation answers show per-question "Evaluating… (qwen2.5:7b)" with an indeterminate bar, and results fill in as they finish (job SSE).
- **Results:** focus moves to the summary heading. Screen readers hear "Results: 3 of 4 correct, 1 answer evaluated by AI".
- **Dispute:** "I disagree" → small dialog with an optional reason → item shows "Disputed · excluded from progress". It can be withdrawn.
- **Leaving mid-quiz:** a confirm dialog ("Your answers are saved on this device. You can resume later.") lets you leave or stay. Resume is offered on the Practice page.

## 7. Loading feedback

| Duration / type | Pattern |
|---|---|
| < 300 ms expected | No indicator (avoid flicker). Button pressed state only |
| Content fetch | Skeleton matching the layout, shown after 150 ms delay. Previous data kept while refetching (dimmed list + top progress line) |
| Button-triggered action | Inline spinner replaces the button icon, label unchanged, button disabled. Success → brief "✓ Saved" inline (2 s), not a toast |
| Measurable job | `JobProgress`: stage stepper + determinate bar + counters + elapsed. ETA after ~10% progress |
| Unmeasurable job | Indeterminate bar + stage text + elapsed time |
| Background completion | Toast (polite): "spring-petshop is ready · Open overview". Jobs indicator updates |
| Model cold load | Explicit text "Loading {model} into memory… this can take up to 30 s the first time." (from the `loading` event; cleared by the first token, the end or an error) |

## 8. AI streaming

### 8.1 Lifecycle (explanations, chat, lessons, narrative)
```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Queued: request sent
    Queued --> Loading: gate acquired, model loading
    Queued --> Streaming: first token (model warm)
    Loading --> Streaming: first token
    Streaming --> Done: done event
    Streaming --> Stopped: user stops
    Queued --> Cancelled: user cancels
    Streaming --> Failed: error event / disconnect
    Done --> Queued: Regenerate
    Stopped --> Queued: Continue (regenerate)
    Failed --> Queued: Try again
```

### 8.2 Presentation rules
- `StreamingStatus` row at the top of the AI block: icon (`sparkles` pulsing subtly in the `ai` colour; static with reduced motion) + state text ("Waiting for model…", "Loading qwen3:4b…", "Generating · 6 s") + **Stop** button.
- Text appears progressively with a thin caret at the end. Markdown renders incrementally (headings/lists rendered as they complete. Code fences render as code once closed, plain monospace before).
- **Citations** appear as chips the moment they're validated (canonical markers only, AI_ARCHITECTURE §11). Invalid ones never appear, so no flicker or removal.
- **Auto-scroll:** the panel follows the stream **only if** the user is at the bottom. Scrolling up pauses following and shows a "↓ Follow" button.
- **Focus:** streaming never moves keyboard focus. Screen readers get "Generating explanation" at start and "Explanation complete" at end (polite). Tokens aren't announced.
- **Done:** caret disappears. Footer shows sources count, model, duration, and actions (Regenerate, Copy, Ask follow-up).
- **Thinking output** (only if enabled for chat): collapsed "Model reasoning" disclosure above the answer, muted.

## 9. Cancellation

| What | Control | Behaviour | Result |
|---|---|---|---|
| Streaming generation | **Stop** button, `Esc` in panel, navigating away (with confirm if > 10 s generated) | Client aborts the stream + `POST /generations/{id}/cancel` | ≤ 2 s. Explanation keeps partial text labelled "Stopped". Lesson regeneration discards the partial and keeps the old version |
| Queued generation | "Cancel" in status row | Removed from queue | Panel returns to idle |
| Import / indexing job | Cancel in `JobProgress` / jobs popover | AlertDialog for imports during extract/scan ("This removes the partially imported files."). No confirm for indexing (resumable) | Status → Cancelled / Partial with Resume |
| Path / quiz generation job | Cancel in progress view | No confirm (nothing lost) | Returns to the previous state (old path stays active) |
| Upload in progress | Cancel next to the progress bar | Aborts XHR | Dropzone reset |

Cancel buttons always say what they cancel ("Cancel import", "Stop generating").

## 10. Modals, popovers, drawers

| Layer | Use | Rules |
|---|---|---|
| **AlertDialog** | Destructive/irreversible confirmation | Title states the action ("Delete spring-petshop?"). Body lists what's lost. Destructive button on the right, **not** default-focused (focus starts on Cancel). Typed confirmation for project delete and progress reset |
| **Dialog** | Short focused tasks: dispute, rename, non-loopback URL confirmation, re-index warning, keyboard sheet | Max width 480–560. `Esc` and ✕ close (unless a submission is in flight). Focus trapped. Returns focus to the trigger. Never stacked (a dialog may not open another dialog) |
| **Sheet / drawer** | Secondary panels: files drawer (`lg`), module files from the graph, job details, mobile nav | Slides from the edge (200 ms). Non-modal on desktop when space allows (workspace drawers), modal on mobile |
| **Popover** | Contextual detail: evidence for a technology, citation preview, AI status, concept quick-explanation | Opens on click (or focus + `Enter`). Closes on outside click / `Esc`. Can contain links/buttons |
| **Tooltip** | Labels for icon buttons, truncated text, disabled reasons, shortcuts | Hover delay 400 ms, focus shows immediately, hides on `Esc`. Text only, ≤ 1 line (≤ 80 chars). Never contains essential information that isn't available elsewhere for touch users (disabled reasons are also shown inline where space allows) |
| **Toast** | Background completions, undo, non-blocking errors | Bottom-right, max 3 visible, 5 s (errors 8 s, persistent when actionable). Pause on hover/focus. Polite live region (errors assertive). Never the only place an error is shown for a user action (inline error first) |

## 11. Forms & validation
- Labels above fields. Help text below in muted. Errors below in danger with an icon and `aria-describedby`.
- Validate on blur and on submit (not on every keystroke), except format hints such as the GitHub URL (live, after 500 ms idle).
- Server 422/400 field errors map to fields. Others show in an inline error summary at the top of the form with links to fields.
- Save buttons per settings section. Unsaved changes are indicated ("Unsaved changes" + dot on section), and navigating away warns.
- Typed confirmation fields compare case-sensitively and enable the destructive button only on match.
- Inputs never lose user-entered text on error.

## 12. Drag & drop
- **ZIP dropzone:** drag-over state (primary border + subtle bg). Invalid type → "Only .zip files" while dragging (if the type is detectable) and inline error on drop. The keyboard alternative is the "browse" button (always present). The whole Import page accepts drops, not just the box.
- **Editor tab reorder:** pointer drag. Keyboard alternative `⌘⇧←/→` when a tab is focused.
- **Panel resizing:** see §4.

## 13. Copy & clipboard
- `CopyCommand`, code blocks, and "Copy reference" show "Copied" inline for 2 s (and announce politely). Copying never includes masked secret values (masked placeholders are copied as-is).

## 14. Tooltips & help
- Every icon-only control has a tooltip with its name and shortcut (e.g. "Toggle explorer ⌘B").
- `ⓘ` help popovers for concepts users may misread: knowledge estimate, relation confidence, memory modes, semantic coverage, sensitive files.
- Settings › About › "About analysis" explains what static analysis can and can't detect (REPOSITORY_PROCESSING §5.3).

## 15. Responsive interaction differences

| Behaviour | Desktop (≥ 1024) | Tablet (768–1023) | Phone (< 768) |
|---|---|---|---|
| Sidebar | Expanded / rail | Drawer | Drawer |
| Code workspace | Resizable panes, hover previews | Segmented `Files · Code · Explain`, tap previews open popovers | Same as tablet, plus a notice |
| Selection toolbar | Floating near selection | Bottom action bar | Bottom action bar |
| Learning Map | Map view default | List view default (map available) | List view only |
| Tooltips | Hover/focus | Long-press shows tooltip text; disabled reasons shown inline | Same |
| Tables (projects, history) | Full columns | Secondary columns collapse into row details | Card-style rows |
| Dialogs | Centred | Centred | Full-screen sheets |

## 16. Error interaction patterns
- **Inline first:** errors appear where the action happened (field, panel, row). Toasts complement them for background tasks.
- **Retry** is offered when the operation is safe to repeat, and **Details** (correlation ID, error code, copy button) is always available but collapsed.
- **Degraded mode:** when AI goes unavailable mid-session, AI buttons switch to disabled with the reason within one status poll (≤ 30 s) or immediately on a failed request. Running streams end with an error state offering Retry once AI is back. The global pill turns to "Unavailable".
- **Backend unreachable:** global banner with an auto-retry countdown (5 s, 10 s, 30 s…). Cached data stays visible and read-only. Mutations are disabled with the tooltip "Reconnecting…".
