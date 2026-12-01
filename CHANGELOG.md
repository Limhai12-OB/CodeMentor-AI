# Changelog

All notable changes to CodeMentor AI. Release notes with details: [`docs/releases/`](docs/releases/).

## Unreleased

UI refresh after v1.0.0, requested by the owner. No API or data changes.

**Changed**
- **One project header on every project tab:** name, status, source and size, with tabs that have icons and never move.
- **Visual refresh:** deeper dark surfaces, softer card shadows, rounder corners, a top glow; empty states with a tinted icon.
- **Learning Map topics are numbered cards** with full titles and difficulty, prerequisites and "Recommended" written out, instead of truncated chips with icon-only cues.
- **Architecture graph:** layer column headers, one module width, lines attached on facing sides; hover or focus a module to trace what it uses and what uses it.
- **Dropdowns** look the same on every OS and follow the theme; inputs and dropdowns share one height.
- **Tutor** suggests example questions; the Code editor suggests entry points to start reading; the Dashboard is rebalanced with clickable recommendations.

**Fixed**
- **The whole page could scroll on long pages** (sidebar and top bar scrolled away): hidden screen-reader text escaped the scroll area. Every browser test now checks the page never scrolls.
- Practice tab had no page margins; Learn showed its intro twice; history times wrapped; the AI summary said "facts above" for facts below.

## v1.0.0 — MVP (2026-12-01)

Hardening and release (Phase 10). See [`docs/releases/v1.0.0.md`](docs/releases/v1.0.0.md).

**Added**
- **Settings → About:** what static analysis can and can't detect.
- **Privacy:** data size per project, cache sizes and a confirmed **Clear caches**.
- **"Loading {model} into memory…" notice** while Ollama loads a model, on every streaming screen.
- **Scheduled retention:** jobs (30 days, keep the latest 10 per project), generation log (90 days), cached explanations (90 days unused), and failed or abandoned learning paths (24 h).
- **User guide** (`docs/USER_GUIDE.md`).

**Fixed**
- **Stop during a cold model load:** it now stops immediately (it used to wait up to ~10 s for the model to load).
- **Docker:** a saved `localhost` Ollama address now works from the containers (`CODEMENTOR_AI_LOOPBACK_ALIAS`).
- **Focus after navigation:** it reliably moves to the new page heading on slow machines.
- **Ollama responses are size-bounded** (QA-005).
- **Critical `cross-spawn` advisory** in the frontend build tooling (pinned to ≥ 7.1.2).

**Changed**
- **NFR-073 restated** at gate G10: index storage ≤ 12× source size (was ≤ 3×; measured 9.7×).
- **Default models are final:** gemma3:4b, qwen2.5:7b, llama3.2:3b and bge-m3; qwen3:4b only as a fallback.
- **Backend memory:** the JVM heap is capped at 1 GB, both locally and in Docker.
- **Tooling:** `shadcn` moved to devDependencies (build-time only).

**Verified**
- **Security:** a test-wide egress guard, secrets reach the model only masked, prompt-injection containment.
- **Accessibility:** every page scanned with axe at 3 viewports, plus a keyboard-only quiz.
- **Error states:** all 26 states verified.
- **Performance:** Run #2.
- **AI evaluation:** full re-run with the final default models (MODEL_EVALUATION Run #8), with no regression from the gate runs.
- **Upgrade:** from the v0.1.0-alpha schema.
- **Journeys:** all 13 mapped to tests, and a live smoke run of journeys 1, 4, 7 and 8 on the Docker stack.

## v0.3.0-rc — Release candidate (2026-12-01)
Learning analytics: dashboard, progress tab, knowledge-estimate bands, recommendations, weak-areas quiz, optional coach note. [Notes](docs/releases/v0.3.0-rc.md)

## v0.2.0-beta — Learn & practise beta (2026-12-01)
Lessons, quizzes with blind verification, rubric grading with confidence, disputes. [Notes](docs/releases/v0.2.0-beta.md)

## v0.1.0-alpha — Explore alpha (2026-11-30)
Secure import, repository analysis, search, Code Deep Dive with grounded explanations, tutor, learning paths. [Notes](docs/releases/v0.1.0-alpha.md)
