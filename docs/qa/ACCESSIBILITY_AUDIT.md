# Accessibility and responsive audit (P10-04, P10-05)

**Date:** 2026-12-01 · **Build:** v0.3.0-rc + Phase 10 fixes · **Tooling:** Playwright 1.65 + axe-core 4.14 (WCAG 2.1 A/AA tags) at 1280 × 720, 1024 and 768 px, dark theme by default. Run with `cd frontend && pnpm test:e2e`.

## 1. Automated page scans (axe, WCAG 2.1 AA, colour contrast included)

Every scan also checks that the page doesn't scroll horizontally at 768 px and wider (UX_SPECIFICATION §8).

| Page | Spec | States scanned | Result at 1280 / 1024 / 768 |
|---|---|---|---|
| Dashboard (S1) | shell, dashboard | facts, empty learning, populated learning | ✅ 0 violations |
| Import (S2), My Projects (S1a) | import | form, progress, errors | ✅ |
| Overview (S3) | overview | facts, running analysis | ✅ |
| Learning Map (S4) | learn | onboarding, map | ✅ |
| Code Deep Dive (S5), Tutor (S5b) | code | viewer, explanation, chat | ✅ |
| Search (S5a) | search | keyword and semantic results | ✅ |
| Lesson (S6) | lesson | lesson with code and checks | ✅ |
| Practice home (S7) | practice | topic quizzes, weak areas, attempts | ✅ (added in P10-04) |
| Quiz runner (S7a), Results (S7b) | practice | answering, review, results, dispute | ✅ |
| Progress (S8) | progress | bands, details popover, history, reset dialog | ✅ |
| AI settings (S9), Privacy (S9a), Appearance (S9b) | ai-settings, shell | forms, health check, warnings | ✅ |
| Not found, backend unreachable (E23) | shell | — | ✅ |
| Component gallery (dev only) | gallery | every component state | ✅ |

## 2. Keyboard

| Flow | Check | Result |
|---|---|---|
| Skip link → main content | shell.spec | ✅ |
| Focus moves to the new page heading after navigation | shell.spec (repeated 3× per viewport) | ✅ after a fix: the retry window was about 0.5 s, which failed on slow CI runners. It is now up to 5 s and stops if the user moves focus |
| Sidebar rail tooltips reachable by focus (1024 px) | shell.spec | ✅ |
| Answer a quiz with the keyboard only: select (Space), Next, write, Review, Submit (Enter) | practice.spec (added in P10-04) | ✅ |
| Dialogs: focus starts on Cancel, Escape closes (confirmations, reset) | component tests (ConfirmDialog), progress.spec | ✅ |

## 3. Manual checks still to do (owner, before v1.0)

- **VoiceOver pass:** the primary flows (import → overview → learn → lesson → quiz → progress) with VoiceOver on macOS. Automated tools can't judge reading order and announcement quality.
- **Full keyboard walkthrough:** the same flows with the keyboard alone (AC-X-03, manual part). The quiz flow above is automated; the code workspace's Monaco editor relies on Monaco's own keyboard support.

## 4. Findings

| # | Finding | Status |
|---|---|---|
| A11Y-1 | Focus didn't always reach the new page heading on slow machines (CI failure at 1024 px) | Fixed (AppShell `RouteFocus`) |
| A11Y-2 | Practice home wasn't covered by an axe scan | Fixed (new e2e) |
| A11Y-3 | Progress page card titles weren't headings, so band headings skipped a level | Fixed in P9-07 (card titles are level-2 headings) |
